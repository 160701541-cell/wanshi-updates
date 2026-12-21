package com.wanshi.game.gate

// NPC 多轮对话与长期记忆门（纯逻辑 stage，未合入主源）
// 治整类：NPC 无记忆/气泡无逻辑、关系阈值事件反复刷、传闻当亲见、
// 模型越权控玩家/改世界、刷同一话题无限涨好感、记忆无限膨胀、时间倒退毒化。
object NpcMemoryGate {
    const val CAP = 64                 // 每 NPC 记忆上限条
    const val PIN_IMPORTANCE = 80      // >=80 永不淘汰
    const val MAX_DELTA_PER_TURN = 5   // 单轮亲近度变化钳制
    // 关系档阈值：仇敌<-60 冷淡<-20 陌生<20 熟人<50 亲近<80 至交>=80
    val THRESHOLDS = listOf(-60, -20, 20, 50, 80)

    enum class Source { WITNESSED, HEARSAY }
    enum class Reject { BAD_INPUT, DUPLICATE_ID, FULL_OF_PINNED, NOT_WITNESSED_AS_FACT,
        MODEL_OVERREACH, TIME_REGRESSION, TOPIC_SPAM }
    data class Memory(val id: String, val topic: String, val importance: Int,
                      val atDay: Double, val source: Source)
    data class State(val affinity: Int = 0, val memories: List<Memory> = emptyList(),
                     val lastDay: Double = 0.0, val topicStreak: Map<String, Int> = emptyMap())

    sealed interface Add { data class Ok(val s: State, val evictedId: String?) : Add
                           data class No(val why: Reject) : Add }
    sealed interface Turn { data class Ok(val s: State, val appliedDelta: Int,
                                          val crossed: List<Int>) : Turn
                            data class No(val why: Reject) : Turn }

    fun tier(affinity: Int): Int = THRESHOLDS.count { affinity >= it } // 0..5

    private fun badDay(d: Double) = d.isNaN() || d.isInfinite() || d < 0.0

    fun addMemory(s: State, m: Memory, claimAsFact: Boolean): Add {
        if (m.id.isBlank() || m.topic.isBlank() || m.importance !in 0..100 || badDay(m.atDay))
            return Add.No(Reject.BAD_INPUT)
        if (m.atDay < s.lastDay) return Add.No(Reject.TIME_REGRESSION)
        if (s.memories.any { it.id == m.id }) return Add.No(Reject.DUPLICATE_ID)
        // 传闻只能记为传闻，冒充亲见事实拒绝（眼界/证据门）
        if (claimAsFact && m.source == Source.HEARSAY) return Add.No(Reject.NOT_WITNESSED_AS_FACT)
        var evicted: String? = null
        var list = s.memories
        if (list.size >= CAP) {
            // 淘汰最低重要度中最旧一条；全是钉住记忆则拒绝新低重要度记忆
            val victim = list.filter { it.importance < PIN_IMPORTANCE }
                .minWithOrNull(compareBy<Memory>({ it.importance }, { it.atDay }))
                ?: return Add.No(Reject.FULL_OF_PINNED)
            if (m.importance <= victim.importance && m.importance < PIN_IMPORTANCE)
                return Add.No(Reject.FULL_OF_PINNED)
            evicted = victim.id; list = list - victim
        }
        return Add.Ok(s.copy(memories = list + m, lastDay = m.atDay), evicted)
    }

    // 记忆寿命（天）：重要度越高记得越久；钉住记忆不过期
    fun lifespanDays(importance: Int): Double = when {
        importance >= PIN_IMPORTANCE -> Double.POSITIVE_INFINITY
        importance >= 50 -> 365.0
        importance >= 20 -> 90.0
        else -> 14.0
    }

    // 回忆：只回未过期、同话题、按重要度再按新近排序；传闻带标记不冒充事实
    fun recall(s: State, topic: String, nowDay: Double): List<Memory> {
        if (badDay(nowDay) || nowDay < s.lastDay) return emptyList()
        return s.memories.filter { it.topic == topic && nowDay - it.atDay <= lifespanDays(it.importance) }
            .sortedWith(compareByDescending<Memory> { it.importance }.thenByDescending { it.atDay })
    }

    // 一轮对话：delta 钳制、同一话题连刷收益递减（第3轮起归零并具名拒绝涨好感部分）、
    // 跨阈值只报本轮真正跨过的档（事件只触发一次，不靠反复查询刷）
    fun turn(s: State, topic: String, rawDelta: Int, nowDay: Double): Turn {
        if (topic.isBlank() || badDay(nowDay)) return Turn.No(Reject.BAD_INPUT)
        if (nowDay < s.lastDay) return Turn.No(Reject.TIME_REGRESSION)
        val streak = s.topicStreak[topic] ?: 0
        var delta = rawDelta.coerceIn(-MAX_DELTA_PER_TURN, MAX_DELTA_PER_TURN)
        if (delta > 0) {
            delta = when (streak) { 0 -> delta; 1 -> delta / 2; else -> 0 }
            if (delta == 0 && rawDelta > 0 && streak >= 2) return Turn.No(Reject.TOPIC_SPAM)
        }
        val before = s.affinity
        val after = (before + delta).coerceIn(-100, 100)
        val crossed = THRESHOLDS.filter { (before < it && after >= it) || (before >= it && after < it) }
        val newStreak = s.topicStreak + (topic to streak + 1)
        return Turn.Ok(s.copy(affinity = after, lastDay = nowDay, topicStreak = newStreak),
                       after - before, crossed)
    }

    // 换话题/隔日清连刷计数（新一天重新可聊）
    fun newDay(s: State, nowDay: Double): State =
        if (badDay(nowDay) || nowDay < s.lastDay) s
        else s.copy(lastDay = nowDay, topicStreak = emptyMap())

    // 模型意图校验：模型只提意图，引擎结算。禁控玩家/他人/世界、禁直接发物品货币、
    // 亲近度意图仍走 turn 钳制；越权整条拒绝不部分执行。
    enum class IntentKind { SAY, EMOTE, PROPOSE_QUEST, CONTROL_PLAYER, CONTROL_OTHER,
                            GRANT_ITEM, GRANT_MONEY, SET_WORLD }
    fun validateIntent(kind: IntentKind, text: String): Reject? = when (kind) {
        IntentKind.SAY, IntentKind.EMOTE, IntentKind.PROPOSE_QUEST ->
            if (text.isBlank() || text.length > 200) Reject.BAD_INPUT else null
        else -> Reject.MODEL_OVERREACH
    }
}
