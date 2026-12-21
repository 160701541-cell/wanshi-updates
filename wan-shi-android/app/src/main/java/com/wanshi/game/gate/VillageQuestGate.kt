package com.wanshi.game.gate

// 村落任务闭环门 stage（纯状态机，未合入主源）
// 对应队列5 村落可玩闭环 + 黑板「物品没有能用的/系统界面不像正常游戏」：
// 接取→目标进度→交付→奖励必须一气呵成且守恒，任一环断了玩家就觉得假。
// 策划参数：同时进行上限5；声望钳-50..50（与ReputationTiers统一）；背包60格/99叠；
// 放弃后同任务冷却1游戏日；过期按游戏日判定（世界时钟5分钟=1天）；
// 交付原子：背包放不下整批不发、任务不完成（不吞奖励不半发）；重复交付拒绝防刷。
// NPC对称：发布者死亡/失踪只挡交付不抹进度；进度只在进行中累计，防预刷后秒交。

enum class QuestState { AVAILABLE, ACTIVE, READY, COMPLETED, FAILED, ABANDONED }

data class QuestDef(
    val id: String,
    val giverId: String,
    val objectiveTarget: Int,          // 目标件数/击杀数 >0
    val rewardMoneyWen: Long,          // 奖励铜钱 >=0
    val rewardItemId: String?,         // 奖励物品（可空）
    val rewardItemCount: Int,          // 0..99
    val rewardReputation: Int,         // 声望增量
    val minReputation: Int = -50,      // 接取门槛
    val deadlineDay: Long = Long.MAX_VALUE // 截止游戏日（含当日）
)

data class QuestRecord(
    val def: QuestDef,
    var state: QuestState = QuestState.AVAILABLE,
    var progress: Int = 0,
    var abandonDay: Long = Long.MIN_VALUE
)

sealed interface QuestResult {
    data class Ok(val msg: String) : QuestResult
    data class Reject(val reason: String) : QuestResult
}

class VillageQuestGate(
    var moneyWen: Long,
    var reputation: Int,
    val bagSlotsUsed: () -> Int,       // 当前占用格数 0..60
    val bagStackRoom: (String) -> Int  // 该物品现有叠还能塞几件（无叠=0）
) {
    companion object {
        const val MAX_ACTIVE = 5
        const val BAG_SLOTS = 60
        const val STACK_MAX = 99
        const val ABANDON_COOLDOWN_DAYS = 1L
    }

    private val quests = LinkedHashMap<String, QuestRecord>()

    fun register(def: QuestDef): QuestResult {
        if (def.id.isBlank() || def.giverId.isBlank()) return QuestResult.Reject("id为空")
        if (def.objectiveTarget <= 0) return QuestResult.Reject("目标数须>0")
        if (def.rewardMoneyWen < 0) return QuestResult.Reject("奖励钱为负")
        if (def.rewardItemCount !in 0..STACK_MAX) return QuestResult.Reject("奖励件数越界")
        if (def.rewardItemId == null && def.rewardItemCount != 0) return QuestResult.Reject("无物品却有件数")
        if (quests.containsKey(def.id)) return QuestResult.Reject("任务已注册")
        quests[def.id] = QuestRecord(def)
        return QuestResult.Ok("已注册")
    }

    fun stateOf(id: String): QuestState? = quests[id]?.state
    fun progressOf(id: String): Int = quests[id]?.progress ?: -1
    fun activeCount(): Int = quests.values.count { it.state == QuestState.ACTIVE || it.state == QuestState.READY }

    fun accept(id: String, today: Long): QuestResult {
        val q = quests[id] ?: return QuestResult.Reject("无此任务")
        if (today > q.def.deadlineDay) return QuestResult.Reject("已过截止日")
        when (q.state) {
            QuestState.ACTIVE, QuestState.READY -> return QuestResult.Reject("已在进行中")
            QuestState.COMPLETED -> return QuestResult.Reject("已完成不可重接")
            QuestState.FAILED -> return QuestResult.Reject("已失败")
            QuestState.ABANDONED ->
                if (today - q.abandonDay < ABANDON_COOLDOWN_DAYS) return QuestResult.Reject("放弃冷却未满1日")
            QuestState.AVAILABLE -> Unit
        }
        if (reputation < q.def.minReputation) return QuestResult.Reject("声望不足")
        if (activeCount() >= MAX_ACTIVE) return QuestResult.Reject("同时进行已满5")
        q.state = QuestState.ACTIVE
        q.progress = 0
        return QuestResult.Ok("已接取")
    }

    /** 目标事件（采集/击杀/对话）。只有进行中累计，钳到目标数，满则转READY。 */
    fun onObjective(id: String, delta: Int, today: Long): QuestResult {
        val q = quests[id] ?: return QuestResult.Reject("无此任务")
        if (delta <= 0) return QuestResult.Reject("增量须>0")
        expireIfDue(q, today)
        if (q.state != QuestState.ACTIVE) return QuestResult.Reject("非进行中不计进度:${q.state}")
        q.progress = minOf(q.def.objectiveTarget, q.progress + delta)
        if (q.progress >= q.def.objectiveTarget) q.state = QuestState.READY
        return QuestResult.Ok("进度${q.progress}/${q.def.objectiveTarget}")
    }

    fun abandon(id: String, today: Long): QuestResult {
        val q = quests[id] ?: return QuestResult.Reject("无此任务")
        if (q.state != QuestState.ACTIVE && q.state != QuestState.READY)
            return QuestResult.Reject("非进行中不可放弃:${q.state}")
        q.state = QuestState.ABANDONED
        q.progress = 0
        q.abandonDay = today
        return QuestResult.Ok("已放弃")
    }

    /** 每日推进：进行中/待交付过截止日→失败，进度清零，不发奖励。返回新失败数。 */
    fun onNewDay(today: Long): Int {
        var failed = 0
        for (q in quests.values) if (expireIfDue(q, today)) failed++
        return failed
    }

    private fun expireIfDue(q: QuestRecord, today: Long): Boolean {
        if ((q.state == QuestState.ACTIVE || q.state == QuestState.READY) && today > q.def.deadlineDay) {
            q.state = QuestState.FAILED
            q.progress = 0
            return true
        }
        return false
    }

    /**
     * 交付：READY才可交；发布者不在场挡交付保进度；背包放不下整批不发；
     * 成功才一次性发钱+声望（物品由调用方按返回件数入包，此处只做容量门），
     * 状态转COMPLETED后重复交付拒绝，防刷奖励。
     */
    fun turnIn(id: String, today: Long, giverPresent: Boolean): QuestResult {
        val q = quests[id] ?: return QuestResult.Reject("无此任务")
        expireIfDue(q, today)
        if (q.state == QuestState.COMPLETED) return QuestResult.Reject("已交付不可重复领奖")
        if (q.state != QuestState.READY) return QuestResult.Reject("未达成交付条件:${q.state}")
        if (!giverPresent) return QuestResult.Reject("发布者不在场，进度保留")
        val itemId = q.def.rewardItemId
        if (itemId != null && q.def.rewardItemCount > 0) {
            val roomInStack = bagStackRoom(itemId).coerceIn(0, STACK_MAX)
            val needNewSlots = if (q.def.rewardItemCount <= roomInStack) 0 else 1
            if (bagSlotsUsed().coerceIn(0, BAG_SLOTS) + needNewSlots > BAG_SLOTS)
                return QuestResult.Reject("背包已满，整批不发")
        }
        // 原子发放：钱守恒只增奖励额，声望钳-50..50
        moneyWen += q.def.rewardMoneyWen
        reputation = (reputation + q.def.rewardReputation).coerceIn(-50, 50)
        q.state = QuestState.COMPLETED
        return QuestResult.Ok("交付完成 钱+${q.def.rewardMoneyWen} 声望=${reputation}")
    }
}
