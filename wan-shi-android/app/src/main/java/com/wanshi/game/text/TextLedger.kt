package com.wanshi.game.text

/**
 * 账本可见 + 惩罚区 + 玩法 16 项入口注册表（纯 Kotlin，无 Android 依赖）。
 * 原则：数值明码 + 档位文案，玩家看得见自己为何被罚/被亲近；
 * 入口要么真指令（batch2 grep 核实），要么明示未开放/待接线，假按钮零容忍。
 */

// ---------- 账本 ----------

/** 对某 NPC 的关系账：好感/旧怨/信任明码。 */
data class RelationLedger(
    val npcName: String,
    val favor: Int,    // 好感 -100..100
    val grudge: Int,   // 旧怨 0..100
    val trust: Int,    // 信任 0..100
) {
    init {
        require(favor in -100..100) { "好感须 -100..100" }
        require(grudge in 0..100 && trust in 0..100) { "旧怨/信任须 0..100" }
    }
    fun render(): String =
        "$npcName：好感 $favor（${TextLedger.favorTier(favor)}）· " +
            "旧怨 $grudge（${TextLedger.grudgeTier(grudge)}）· " +
            "信任 $trust（${TextLedger.trustTier(trust)}）"
}

/** 自身账：业障/恶名/伤势明码。 */
data class SelfLedger(
    val karma: Int,      // 业障 0..100（到顶绝慧，无法突破）
    val notoriety: Int,  // 恶名 0..100
    val injury: Int,     // 伤势 0..100
    val wanted: Boolean = false, // 是否被官府通缉/待捕
) {
    init { require(karma in 0..100 && notoriety in 0..100 && injury in 0..100) { "业障/恶名/伤势须 0..100" } }
    fun render(): String =
        "业障 $karma（${TextLedger.karmaTier(karma)}）· " +
            "恶名 $notoriety（${TextLedger.notorietyTier(notoriety)}）· " +
            "伤势 $injury（${TextLedger.injuryTier(injury)}）" +
            if (wanted) " · 官府通缉中" else ""
}

object TextLedger {
    fun favorTier(v: Int): String = when {
        v >= 80 -> "生死之交"; v >= 50 -> "亲近"; v >= 20 -> "友善"
        v > -20 -> "平淡"; v > -50 -> "冷淡"; v > -80 -> "厌恶"; else -> "势同水火"
    }
    fun grudgeTier(v: Int): String = when {
        v >= 80 -> "血海深仇"; v >= 50 -> "积怨深重"; v >= 20 -> "心存芥蒂"; v > 0 -> "小有龃龉"; else -> "无怨"
    }
    fun trustTier(v: Int): String = when {
        v >= 80 -> "托付性命"; v >= 50 -> "深信"; v >= 20 -> "可信"; v > 0 -> "将信将疑"; else -> "毫不信任"
    }
    fun karmaTier(v: Int): String = when {
        v >= 100 -> "业障到顶·绝慧（无法突破）"; v >= 80 -> "业障缠身·心魔将至"
        v >= 50 -> "业障渐重"; v >= 20 -> "沾染因果"; v > 0 -> "微有业障"; else -> "清净"
    }
    fun notorietyTier(v: Int): String = when {
        v >= 80 -> "恶贯满盈·官府缉拿"; v >= 50 -> "恶名远播"; v >= 20 -> "劣迹斑斑"; v > 0 -> "小有恶名"; else -> "清白"
    }
    fun injuryTier(v: Int): String = when {
        v >= 90 -> "濒死"; v >= 70 -> "重伤·须养伤"; v >= 40 -> "中伤"; v >= 10 -> "轻伤"; v > 0 -> "皮外伤"; else -> "无伤"
    }

    /** 账本页全文：自身账 + 各 NPC 关系账，全部明码。 */
    fun renderLedger(self: SelfLedger, relations: List<RelationLedger>): String = buildString {
        appendLine("【账本】")
        appendLine(self.render())
        relations.forEach { appendLine(it.render()) }
        val zones = PenaltyZones.evaluate(self)
        if (zones.isNotEmpty()) {
            appendLine("【惩罚区】")
            zones.forEach { appendLine("${it.zone.label}：${it.reason}（脱离：${it.exitCondition}）") }
        }
    }.trimEnd()

    /** 回响落账说明：态度/物价/流言回响抵达时给玩家的明码反馈。 */
    fun echoFeedback(echo: ConsequenceEcho): String = when (echo.kind) {
        EchoKind.ATTITUDE -> "旧事回响（态度 ${if (echo.magnitude >= 0) "+" else ""}${echo.magnitude}）：${echo.text}"
        EchoKind.PRICE -> "旧事回响（物价波动 ${echo.magnitude}）：${echo.text}"
        EchoKind.RUMOR -> "流言传至${echo.targetLocation}（源自${echo.sourceRegion}·${echo.sourceLocation}，${echo.delayDays}天前）：${echo.text}"
    }
}

// ---------- 惩罚区 ----------

enum class PenaltyZone(val label: String) { PRISON("大牢"), RECOVERY("养伤"), INNER_DEMON("心魔") }

data class PenaltyStatus(
    val zone: PenaltyZone,
    val reason: String,
    val exitCondition: String,
    /** 惩罚区内允许的真指令（其余行动由宿主拦截并明示）。 */
    val allowedCommands: List<String>,
)

object PenaltyZones {
    const val PRISON_NOTORIETY = 80
    const val RECOVERY_INJURY = 70
    const val INNER_DEMON_KARMA = 80

    /**
     * 惩罚区判定（可叠加，如重伤入狱）：
     * 大牢：恶名≥80 或被通缉；养伤：伤势≥70；心魔：业障≥80（100 到顶绝慧）。
     */
    fun evaluate(self: SelfLedger): List<PenaltyStatus> = buildList {
        if (self.notoriety >= PRISON_NOTORIETY || self.wanted) add(
            PenaltyStatus(
                PenaltyZone.PRISON,
                if (self.wanted) "官府通缉，缉拿入狱" else "恶名 ${self.notoriety}≥$PRISON_NOTORIETY，官府缉拿",
                "刑满释放或恶名降至 $PRISON_NOTORIETY 以下且通缉解除",
                listOf("休息", "打听消息"),
            )
        )
        if (self.injury >= RECOVERY_INJURY) add(
            PenaltyStatus(
                PenaltyZone.RECOVERY,
                "伤势 ${self.injury}≥$RECOVERY_INJURY，重伤须静养",
                "伤势降至 $RECOVERY_INJURY 以下（看病/休息/服药）",
                listOf("休息", "看病", "吃饭", "喝水"),
            )
        )
        if (self.karma >= INNER_DEMON_KARMA) add(
            PenaltyStatus(
                PenaltyZone.INNER_DEMON,
                if (self.karma >= 100) "业障到顶绝慧，无法突破，心魔盘踞"
                else "业障 ${self.karma}≥$INNER_DEMON_KARMA，心魔将至",
                "以天地灵宝抵消业障降至 $INNER_DEMON_KARMA 以下（滥杀无辜积业障，杀人夺宝不算滥杀）",
                listOf("修炼", "休息"),
            )
        )
    }

    fun isInPenalty(self: SelfLedger): Boolean = evaluate(self).isNotEmpty()

    /** 惩罚区内指令是否放行；不放行时返回明示文案（不静默吞按钮）。 */
    fun gate(self: SelfLedger, command: String): String? {
        val zones = evaluate(self)
        if (zones.isEmpty()) return null
        val allowed = zones.flatMap { it.allowedCommands }.toSet()
        return if (allowed.any { command.startsWith(it) }) null
        else "身处${zones.joinToString("、") { it.zone.label }}，此行动未开放（可做：${allowed.joinToString("、")}）。"
    }
}

// ---------- 玩法 16 项入口注册表 ----------

enum class EntryStatus(val label: String) {
    OPEN_COMMAND("真指令已接线"),
    HOST_PAGE_PENDING("宿主页面待接线·按钮明示未开放"),
    UNAVAILABLE("未开放"),
}

/**
 * 玩法入口：入口名/打开方式/真指令或未开放明示/结算反馈。
 * OPEN_COMMAND 必有真指令；其余必有含「未开放」的明示，构造期校验。
 */
data class GameplayEntry(
    val index: Int,
    val name: String,
    val openMethod: String,
    val status: EntryStatus,
    val command: String? = null,
    val unavailableReason: String? = null,
    val settlementFeedback: String,
) {
    init {
        require(name.isNotBlank() && openMethod.isNotBlank() && settlementFeedback.isNotBlank())
        when (status) {
            EntryStatus.OPEN_COMMAND -> {
                require(!command.isNullOrBlank()) { "玩法「$name」标真指令却无指令" }
                require(unavailableReason == null) { "玩法「$name」真指令与未开放明示不可并存" }
            }
            else -> {
                require(command == null) { "玩法「$name」未接线不得冒充真指令" }
                require(unavailableReason?.contains("未开放") == true) {
                    "玩法「$name」须明示未开放"
                }
            }
        }
    }

    fun execute(executor: TextCommandExecutor, params: Map<String, String> = emptyMap()): TextOutcome {
        if (status != EntryStatus.OPEN_COMMAND) return TextOutcome(unavailableReason!!, 0, false)
        var cmd = command!!
        for ((k, v) in params) cmd = cmd.replace("{$k}", v)
        if (cmd.contains("{")) return TextOutcome("未开放：玩法「$name」缺少目标参数，未发送指令。", 0, false)
        return executor.execute(cmd)
    }
}

object GameplayRegistry {
    /** 16 项全登记（text-npc-expansion.md 玩法不砍清单逐项）。 */
    val entries: List<GameplayEntry> = listOf(
        GameplayEntry(1, "移动/旅途", "世界页地点选项+文字舆图（17详细层地点起，百州远行走统计层纪事）",
            EntryStatus.OPEN_COMMAND, command = "去{location}",
            settlementFeedback = "引擎结算路程耗时/路况天气/旅途遭遇，结果文本+耗时分钟回显"),
        GameplayEntry(2, "互动/对话", "场景在场名单点选（交谈/打听/赠礼/探望/祭拜）",
            EntryStatus.OPEN_COMMAND, command = "询问{target}",
            settlementFeedback = "关系档与记忆决定回应；赠礼走「送{item}给{target}」、探望走「探望{target}」，账本好感/信任明码变化"),
        GameplayEntry(3, "任务", "纪事页+机会牌（主线9/支线16/调查11）",
            EntryStatus.HOST_PAGE_PENDING,
            unavailableReason = "未开放：纪事页/任务接取页面待宿主接线（机会牌抽取已在 TextCards，前往目标可用「去{location}」）",
            settlementFeedback = "接线后：任务进度/导航距离方向路况/完成奖励文本回显"),
        GameplayEntry(4, "战斗", "遭遇选项进战斗（66招选招、游斗/搏斗、部位伤势）",
            EntryStatus.OPEN_COMMAND, command = "搏斗",
            settlementFeedback = "引擎结算胜负/体力/伤势/关系/恶名；具名目标用「攻击{target}」、周旋用「游斗」、脱身用「逃跑」"),
        GameplayEntry(5, "修炼", "世界页修炼选项（原位，境界10境×12层/功法14/闭关/突破）",
            EntryStatus.OPEN_COMMAND, command = "修炼",
            settlementFeedback = "修为增长回显；突破用「突破」，业障到顶绝慧无法突破并在账本明示"),
        GameplayEntry(6, "买卖/商队", "集市/米行等场景选项（缺货定价/商队差价/跨州价差）",
            EntryStatus.OPEN_COMMAND, command = "买{item}",
            settlementFeedback = "成交价/银钱/库存回显；卖货用「卖{item}」、查价用「看物价」、去集市用「去集市」"),
        GameplayEntry(7, "背包/装备", "行囊页（物品311件/装备/药品/关键物品保护）",
            EntryStatus.HOST_PAGE_PENDING,
            unavailableReason = "未开放：行囊页待宿主接线（物品使用指令语法未经 batch2 核实，不冒充真指令）",
            settlementFeedback = "接线后：使用效果/装备属性/数量变化明码回显"),
        GameplayEntry(8, "宗门/秘境", "据点场景+舆图（宗门7+门派6+旁门14；秘境23层，秘境/小千/大千/星球程序化）",
            EntryStatus.OPEN_COMMAND, command = "做宗门任务",
            settlementFeedback = "贡献/奖励回显；门派任务用「门派任务」、前往秘境入口用「去{location}」，跨界大千/星球未开放须另行明示"),
        GameplayEntry(9, "关系/姻亲", "人物页双栏（亲族/人际，五类五档/雾规则/婚嫁姻亲）",
            EntryStatus.HOST_PAGE_PENDING,
            unavailableReason = "未开放：人物页双栏待宿主接线（关系数值已在 TextLedger 明码可读）",
            settlementFeedback = "接线后：关系档/姻亲边/阈值事件回显，未探查只露公开类"),
        GameplayEntry(10, "死亡/轮回", "结算页（寿元/轮回转世/记忆保留/世代传承）",
            EntryStatus.HOST_PAGE_PENDING,
            unavailableReason = "未开放：死亡结算/轮回页面待宿主接线",
            settlementFeedback = "接线后：寿元结算/传承清单/新世身份回显，户与镇继续运转"),
        GameplayEntry(11, "极端事件", "机会牌+纪事征兆（6类隐患积攒爆发，跨州连锁回响）",
            EntryStatus.OPEN_COMMAND, command = "打听消息",
            settlementFeedback = "征兆/隐患阶段回显；个人无法阻止爆发，只能囤积物资（「买{item}」）减轻损失，回响队列延迟抵达"),
        GameplayEntry(12, "经济/生态", "集市叙事+纪事（物价供需/生态耦合/日结算26系统，跨州贸易价差）",
            EntryStatus.OPEN_COMMAND, command = "看物价",
            settlementFeedback = "物价账本明码回显；缺货涨价/丰收跌价/跨州贸易断绝的价格回响带来源州与延迟天数"),
        GameplayEntry(13, "身份/出身", "开局选择（身份11种/童年事件32/家庭境况/人生事件10）",
            EntryStatus.HOST_PAGE_PENDING,
            unavailableReason = "未开放：开局身份选择页待宿主接线（童年/人生模板已在 TextEvents 注册）",
            settlementFeedback = "接线后：出身/家境/初始银钱物品/出生地（柳溪镇只是出生地之一）回显"),
        GameplayEntry(14, "犯罪/后果", "场景选项+惩罚区（犯罪5/偷袭处置5/恶名业障伤势涨满进大牢养伤心魔）",
            EntryStatus.OPEN_COMMAND, command = "逃跑",
            settlementFeedback = "恶名/业障/伤势明码涨落；束手就擒用「休息」、反抗用「搏斗」，惩罚区判定见 PenaltyZones"),
        GameplayEntry(15, "时间/天气", "顶栏+叙事（双轨时钟现实5分钟=1天/时辰/天气5/季节4/节日节气）",
            EntryStatus.HOST_PAGE_PENDING,
            unavailableReason = "未开放：顶栏时钟/天气显示待宿主接线（机会牌已按时辰天气加权）",
            settlementFeedback = "接线后：时辰/天气/季节明码显示，行动耗时分钟推进时钟"),
        GameplayEntry(16, "存档/设置", "设置页（存档读档/清档墓碑/字号叙事详略自动推进）",
            EntryStatus.HOST_PAGE_PENDING,
            unavailableReason = "未开放：存档/设置页待宿主接线，不摆假开关",
            settlementFeedback = "接线后：存档槽位/读档结果/设置生效回显"),
    )

    init {
        require(entries.size == 16) { "玩法须 16 项全登记，实为 ${entries.size}" }
        require(entries.map { it.index } == (1..16).toList()) { "玩法序号须 1..16 连续" }
        require(entries.map { it.name }.toSet().size == 16) { "玩法名重复" }
    }

    fun byIndex(index: Int): GameplayEntry = entries.first { it.index == index }
    fun openEntries(): List<GameplayEntry> = entries.filter { it.status == EntryStatus.OPEN_COMMAND }
    fun pendingEntries(): List<GameplayEntry> = entries.filter { it.status != EntryStatus.OPEN_COMMAND }
}
