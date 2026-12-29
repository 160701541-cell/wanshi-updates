package com.wanshi.game.text

/**
 * 《万世》文字版 · 超高自由度自由输入意图解析（纯 Kotlin，无 Android 依赖）。
 *
 * 定位：玩家随便打一句话 → 结构化意图 → 映射引擎真指令，或明示未开放。
 * 本文件只解析与校验，绝不结算世界状态；结算仍由引擎
 * WorldEngine.perform(state, command) 完成（batch2 核真）。
 *
 * 指令真实性三档（batch2/files 只读核真，2026-12-29）：
 * - VERIFIED_COMMAND：触发词在 batch2 WorldEngine.perform 内联分支、
 *   Combat.isCombatCommand、FamilyActions.patterns、
 *   DialogueConsequences.findGiftCommand 中逐字可见，或子路B
 *   GameplayRegistry 已标 OPEN_COMMAND 的真指令。
 * - ROUTED_UNVERIFIED：WorldEngine.perform 确有路由到对应子系统
 *   （Consequences 犯罪/黑市、Business 经营、Sect 拜师/宗门、
 *   Territory 领地、Court 朝堂、Professions 职业等），但子系统
 *   源码不在 batch2/files 内，确切触发词未经核实。此时给出候选
 *   指令并明示「需引擎确认」，不冒充已结算。
 * - UNAVAILABLE：batch2 无对应路由，明示未开放并给最接近的可执行
 *   动作建议，不装懂、不假结算。
 *
 * 大模型接口：模型只能提议意图 JSON（[LlmIntentProposal]），
 * [TextIntentParser.validateProposal] 做置信/对象存在/规则门禁校验后
 * 才允许送引擎结算；离线规则解析 [TextIntentParser.parse] 独立可用，
 * 不依赖任何模型或网络。
 */

/** 后果预览标签：供 UI 在执行前明示，玩家知情再确认。 */
enum class ConsequenceTag(val label: String) {
    LAW_WANTED("法律·通缉"),
    RELATION("关系"),
    ECONOMY("经济"),
    FACTION("势力"),
    KARMA("业障"),
}

enum class IntentStatus(val label: String) {
    VERIFIED_COMMAND("真指令已核实"),
    ROUTED_UNVERIFIED("引擎有路由·触发词未核实·需引擎确认"),
    UNAVAILABLE("未开放"),
    UNPARSED("解析不了"),
    NEGATED("已否定·不执行"),
}

/** 程度修饰：轻/常/重，外加隐秘标记（悄悄/偷偷）。 */
enum class Degree(val label: String) { LIGHT("轻"), NORMAL("常"), HEAVY("重") }

/** 对象词表：由宿主从当前世界状态传入（在场/已知 NPC、地点、物品）。 */
data class IntentVocab(
    val npcs: List<String> = emptyList(),
    val places: List<String> = DEFAULT_PLACES,
    val items: List<String> = DEFAULT_ITEMS,
) {
    companion object {
        // batch2 WorldEngine 旅行分支逐字列出的可前往地点。
        val DEFAULT_PLACES = listOf(
            "柳溪镇", "集市", "镇外田地", "溪边", "山林", "医馆", "作坊",
            "书斋", "静室", "住处", "青河县", "临江府", "北境边塞",
            "南疆药谷", "东海渔港",
        )
        val DEFAULT_ITEMS = listOf(
            "鸡", "白米", "止血散", "铁锄", "鲜鱼", "草药", "清水", "木料",
            "兽肉", "兽皮", "铁矿石", "毒药", "酒", "赃物", "银子", "灵石",
        )
    }
}

data class VerbDef(
    val id: String,
    val canonical: String,
    val synonyms: List<String>,
    val status: IntentStatus,
    /** 指令模板，{target}/{place}/{item} 为槽位；UNAVAILABLE 为 null。 */
    val commandTemplate: String?,
    /** 路由/核实依据，写清出处，不含糊。 */
    val routeNote: String,
    val consequences: Set<ConsequenceTag>,
    /** 解析不了/未开放时给玩家的最接近可执行动作示例。 */
    val example: String,
)

data class ParsedIntent(
    val raw: String,
    val verbId: String?,
    val verbLabel: String?,
    val matchedWord: String?,
    val targetNpc: String?,
    val place: String?,
    val item: String?,
    val negated: Boolean,
    val degree: Degree,
    val stealth: Boolean,
    /** 0.0..0.98；解析不了为 0.0。 */
    val confidence: Double,
    val status: IntentStatus,
    /** 可送引擎的指令；未开放/解析不了/已否定/缺槽位时为 null。 */
    val engineCommand: String?,
    /** 未开放/缺槽位/需引擎确认的明示文案；无则 null。 */
    val notice: String?,
    val consequences: Set<ConsequenceTag>,
    /** 最接近的可执行动作建议（未开放/解析不了时必非空）。 */
    val suggestions: List<String>,
) {
    /** UI 一行明示：状态+指令/未开放+后果标签。 */
    fun render(): String = buildString {
        append("「").append(raw).append("」→ ")
        append(verbLabel ?: "未识别动作")
        targetNpc?.let { append(" 对象=").append(it) }
        place?.let { append(" 地点=").append(it) }
        item?.let { append(" 物品=").append(it) }
        if (degree != Degree.NORMAL) append(" 程度=").append(degree.label)
        if (stealth) append(" 隐秘")
        append(" 置信=").append("%.2f".format(confidence))
        append(" [").append(status.label).append("]")
        engineCommand?.let { append(" 指令=「").append(it).append("」") }
        notice?.let { append(" ").append(it) }
        if (consequences.isNotEmpty()) {
            append(" 后果预览：")
            append(consequences.joinToString("、") { it.label })
        }
        if (suggestions.isNotEmpty()) {
            append(" 建议：").append(suggestions.joinToString("；"))
        }
    }
}

object TextIntentParser {

    private fun v(
        id: String, canonical: String, synonyms: List<String>,
        status: IntentStatus, template: String?, note: String,
        cons: Set<ConsequenceTag>, example: String,
    ) = VerbDef(id, canonical, synonyms, status, template, note, cons, example)

    private val LAW = ConsequenceTag.LAW_WANTED
    private val REL = ConsequenceTag.RELATION
    private val ECO = ConsequenceTag.ECONOMY
    private val FAC = ConsequenceTag.FACTION
    private val KAR = ConsequenceTag.KARMA
    private val VER = IntentStatus.VERIFIED_COMMAND
    private val ROU = IntentStatus.ROUTED_UNVERIFIED
    private val UNA = IntentStatus.UNAVAILABLE

    /** 动词库：canonical + 同义词。匹配取最长同义词，避免「打」吞「打听」。 */
    val verbs: List<VerbDef> = listOf(
        // ---- 社交 ----
        v("SAY", "说话", listOf("说话", "交谈", "聊天", "告诉", "说"), VER,
            "询问{target}", "WorldEngine 内联「聊天」；GameplayRegistry 互动=询问{target}",
            setOf(REL), "询问张三"),
        v("ASK", "打听", listOf("打听消息", "打听", "询问", "问问", "打探"), VER,
            "询问{target}", "WorldEngine 内联「打听/询问」；无对象时用「打听消息」",
            setOf(REL), "打听消息"),
        v("GIFT", "赠礼", listOf("赠礼", "送礼", "赠送", "送给", "送", "赠"), VER,
            "送{item}给{target}", "DialogueConsequences.findGiftCommand：送/赠+人名+物品",
            setOf(REL, ECO), "送白米给张三"),
        v("VISIT", "拜访", listOf("拜访", "探望", "看望"), VER,
            "探望{target}", "WorldEngine 内联「拜访」；GameplayRegistry 探望{target}",
            setOf(REL), "探望张三"),
        v("APOLOGIZE", "道歉", listOf("道歉", "赔不是", "赔罪"), VER,
            "向{target}道歉", "FamilyActions.patterns 逐字可见（须家人名/称谓）",
            setOf(REL), "向母亲道歉"),
        v("BORROW", "借钱", listOf("借钱", "借银", "借些银"), VER,
            "向{target}借钱", "FamilyActions.patterns 逐字可见（须家人名/称谓）",
            setOf(REL, ECO), "向母亲借钱"),
        v("REPAY", "还钱", listOf("还钱", "还银", "还债"), VER,
            "向{target}还钱", "FamilyActions.patterns 逐字可见（须家人名/称谓）",
            setOf(REL, ECO), "向母亲还钱"),
        v("MARRY", "娶亲", listOf("娶亲", "成亲", "结婚", "提亲", "嫁给", "娶", "嫁"), UNA,
            null, "batch2 无婚嫁路由；GameplayRegistry 关系/姻亲为页面待接线",
            setOf(REL, FAC), "先探望对方、赠礼拉近关系"),
        v("WRITE_LETTER", "写信", listOf("写信", "寄信", "传书", "捎信"), UNA,
            null, "batch2 无书信路由",
            setOf(REL), "当面询问对方，或去对方所在地探望"),
        v("RUMOR", "传谣", listOf("传假消息", "散布谣言", "传谣", "造谣", "放出风声"), UNA,
            null, "batch2 无传谣指令路由（流言回响在 TextEvents 统计层，未接玩家指令）",
            setOf(REL, FAC, KAR), "打听消息（先摸清真流言）"),
        v("PRAY", "祭拜", listOf("祭拜", "上香", "扫墓"), UNA,
            null, "FamilyInteractions.memorialise 为私有，无玩家指令路由",
            setOf(REL), "探望家人"),
        // ---- 犯罪/暴力 ----
        v("STEAL", "偷窃", listOf("偷窃", "窃取", "顺手牵羊", "偷"), ROU,
            "偷{item}", "WorldEngine 路由 Consequences.isCrimeCommand，触发词未在 batch2 核实",
            setOf(LAW, REL, KAR), "买白米（合法取得）"),
        v("ROB", "抢劫", listOf("抢劫", "打劫", "劫道", "抢"), ROU,
            "抢劫{target}", "WorldEngine 路由 Consequences.isCrimeCommand，触发词未核实",
            setOf(LAW, REL, KAR), "搏斗（正面交手）"),
        v("KILL", "杀人", listOf("毒杀", "刺杀", "谋害", "杀死", "杀掉", "杀"), ROU,
            "杀{target}", "WorldEngine 路由 Consequences 犯罪 + Karma 因果，触发词未核实",
            setOf(LAW, REL, FAC, KAR), "攻击对方（战斗结算，不直接判死）"),
        v("POISON", "下毒", listOf("下毒", "投毒", "下药"), ROU,
            "给{target}下毒", "WorldEngine 路由 Consequences 犯罪 + Karma，触发词未核实",
            setOf(LAW, REL, KAR), "攻击对方（明刀明枪）"),
        v("FENCE", "销赃", listOf("销赃", "卖赃物", "出手赃物"), ROU,
            "销赃{item}", "WorldEngine 路由 Consequences.isBlackMarketCommand，触发词未核实",
            setOf(LAW, ECO, KAR), "卖鲜鱼（合法卖货）"),
        v("ATTACK", "攻击", listOf("攻击", "袭击", "揍", "打"), VER,
            "攻击{target}", "Combat 逐字「攻击/袭击」；GameplayRegistry 攻击{target}",
            setOf(LAW, REL, KAR), "攻击张三"),
        v("FIGHT", "搏斗", listOf("搏斗", "交手", "迎战", "强攻", "游斗"), VER,
            "搏斗", "Combat.isCombatCommand 逐字可见",
            setOf(REL, KAR), "搏斗"),
        v("FLEE", "逃跑", listOf("逃跑", "逃走", "开溜"), VER,
            "逃跑", "Combat.isCombatCommand 逐字可见",
            setOf(LAW), "逃跑"),
        v("SURRENDER", "投降", listOf("投降", "求饶", "束手就擒"), VER,
            "投降", "Combat.isCombatCommand 逐字可见",
            setOf(LAW, REL), "投降"),
        v("RESCUE", "救人", listOf("救人", "救助", "搭救", "救下", "救"), ROU,
            "救{target}", "WorldEngine 路由 HumanNature.isHumanNatureCommand，触发词未核实",
            setOf(REL, KAR), "探望对方确认安危"),
        v("FIRE_RESCUE", "救火", listOf("救火", "灭火"), UNA,
            null, "batch2 无救火路由",
            setOf(REL, FAC), "去溪边打水（备水），或打听消息确认火情"),
        v("SUE", "告状", listOf("告状", "状告", "报官", "申冤", "喊冤"), ROU,
            "向{target}告状", "WorldEngine 路由 Court.isCourtCommand，触发词未核实",
            setOf(LAW, REL, FAC), "打听消息（先收集证据）"),
        // ---- 门派/势力/领地 ----
        v("APPRENTICE", "拜师", listOf("拜师", "拜入门下", "求师", "拜"), ROU,
            "拜{target}为师", "WorldEngine 路由 Sect.isMentorCommand，触发词未核实",
            setOf(REL, FAC), "做宗门任务（先入门攒贡献）"),
        v("DEFECT_SECT", "叛门", listOf("叛出师门", "叛门", "退出门派", "叛逃"), ROU,
            "叛出师门", "WorldEngine 路由 Sect.isSectCommand，触发词未核实",
            setOf(REL, FAC, KAR), "做宗门任务"),
        v("SECT_TASK", "宗门任务", listOf("做宗门任务", "宗门任务", "门派任务"), VER,
            "做宗门任务", "GameplayRegistry 宗门/秘境 OPEN_COMMAND",
            setOf(FAC, ECO), "做宗门任务"),
        v("CLAIM_LAND", "占地", listOf("占无主之地", "占地", "占领", "圈地", "占下", "占"), ROU,
            "占地{place}", "WorldEngine 路由 Territory.isTerritoryCommand，触发词未核实",
            setOf(FAC, LAW, ECO), "去无主之地实地查看"),
        v("FOUND_VILLAGE", "建村", listOf("建立村庄", "建村", "建镇", "建城"), ROU,
            "建村{place}", "WorldEngine 路由 Territory/Nations；TextWorld.canFoundOrUpgrade 有人口/无主地门槛",
            setOf(FAC, ECO), "先占地并招揽人口"),
        v("WAR", "宣战", listOf("宣战", "攻城", "出兵"), ROU,
            "宣战{target}", "WorldEngine 路由 War.isWarCommand，触发词未核实",
            setOf(FAC, LAW, KAR), "打听消息（先探军情）"),
        v("DIPLOMACY", "结盟", listOf("结盟", "外交", "议和"), ROU,
            "与{target}结盟", "WorldEngine 路由 Diplomacy.isDiplomacyCommand，触发词未核实",
            setOf(FAC, REL), "拜访对方势力首领"),
        // ---- 经济/营生 ----
        v("OPEN_SHOP", "开店", listOf("开铺子", "开酒楼", "开店", "开张"), ROU,
            "在{place}开店", "WorldEngine 路由 Business.isBusinessCommand，触发词未核实",
            setOf(ECO, FAC), "去集市看物价（先摸行情）"),
        v("STALL", "摆摊", listOf("摆摊", "出摊", "摆地摊"), ROU,
            "在{place}摆摊", "WorldEngine 路由 Business.isBusinessCommand，触发词未核实",
            setOf(ECO), "卖鲜鱼（集市直接卖货）"),
        v("BUY", "买", listOf("购买", "买下", "买"), VER,
            "买{item}", "WorldEngine 内联 startsWith「买/购买」",
            setOf(ECO), "买白米"),
        v("SELL", "卖", listOf("出售", "卖掉", "卖"), VER,
            "卖{item}", "WorldEngine 内联 startsWith「卖/出售」",
            setOf(ECO), "卖鲜鱼"),
        v("PRICE", "看物价", listOf("看物价", "查价", "问价"), VER,
            "看物价", "GameplayRegistry 经济/生态 OPEN_COMMAND",
            setOf(ECO), "看物价"),
        v("WORK", "打工", listOf("打工", "帮工", "干活", "做工"), ROU,
            "打工", "WorldEngine 路由 Professions.isJobCommand，触发词未核实",
            setOf(ECO, REL), "去集市找活"),
        v("GAMBLE", "赌博", listOf("赌博", "赌钱", "押注"), UNA,
            null, "batch2 无赌博指令路由",
            setOf(ECO, KAR), "去集市看物价做买卖"),
        // ---- 修炼/生活 ----
        v("CULTIVATE", "修炼", listOf("修炼", "打坐", "吐纳", "闭关"), VER,
            "修炼", "WorldEngine 内联「修炼/吐纳/打坐」（大街集市有地点门禁）",
            setOf(KAR), "修炼"),
        v("BREAKTHROUGH", "突破", listOf("突破", "冲关"), VER,
            "突破", "GameplayRegistry 修炼 OPEN_COMMAND；Cultivation 路由",
            setOf(KAR), "突破"),
        v("PROBE", "探查", listOf("神识探查", "探查", "查探"), ROU,
            "探查{target}", "WorldEngine 路由 SenseProbe.isProbeCommand，触发词未核实",
            setOf(REL), "询问对方"),
        v("ALCHEMY", "炼丹", listOf("炼丹", "炼药"), ROU,
            "炼丹", "WorldEngine 路由 Alchemy.isAlchemyCommand，触发词未核实",
            setOf(ECO), "采药（先备药材）"),
        v("STUDY", "读书", listOf("读书", "看书", "学习", "温习"), VER,
            "读书", "WorldEngine 内联逐字可见",
            setOf(REL), "读书"),
        v("TRAVEL", "旅行", listOf("前往", "旅行", "雇车", "搭车", "乘车", "骑马", "去", "到"), VER,
            "去{place}", "WorldEngine 内联 startsWith 前往/去/到/雇车/骑马 + 目的地表",
            setOf(ECO), "去集市"),
        v("TELEPORT", "传送", listOf("传送", "传送阵"), ROU,
            "传送至{place}", "WorldEngine 路由 Teleport.isTeleportCommand，触发词未核实",
            setOf(FAC, ECO), "去集市（步行/雇车）"),
        v("GATHER_HERB", "采药", listOf("采集草药", "采药", "挖药"), VER,
            "采药", "WorldEngine 内联逐字可见（限山林/镇外田地/南疆药谷）",
            setOf(ECO), "采药"),
        v("FETCH_WATER", "打水", listOf("打水", "取水", "汲水"), VER,
            "打水", "WorldEngine 内联逐字可见",
            setOf(ECO), "打水"),
        v("FISH", "钓鱼", listOf("钓鱼", "捕鱼"), VER,
            "钓鱼", "WorldEngine 内联逐字可见（限溪边/东海渔港）",
            setOf(ECO), "钓鱼"),
        v("CHOP", "砍柴", listOf("砍柴", "伐木"), VER,
            "砍柴", "WorldEngine 内联逐字可见（限山林）",
            setOf(ECO), "砍柴"),
        v("MINE", "采矿", listOf("开采矿脉", "采矿", "挖矿"), VER,
            "开采矿脉", "WorldEngine 内联采矿委托 Resources「开采矿脉」",
            setOf(ECO, FAC), "开采矿脉"),
        v("HUNT", "狩猎", listOf("狩猎", "打猎"), VER,
            "狩猎", "WorldEngine 内联逐字可见（限山林/北境边塞）",
            setOf(ECO, KAR), "狩猎"),
        v("MAKE", "制作", listOf("制作", "加工"), VER,
            "制作{item}", "WorldEngine 内联 startsWith「制作/加工/做」",
            setOf(ECO), "制作木料"),
        v("EAT", "吃饭", listOf("吃饭", "吃东西", "用餐", "吃"), VER,
            "吃饭", "WorldEngine 内联逐字可见",
            setOf(ECO), "吃饭"),
        v("DRINK", "喝水", listOf("喝水", "饮水"), VER,
            "喝水", "WorldEngine 内联逐字可见",
            setOf(ECO), "喝水"),
        v("SEEK_HEAL", "看病", listOf("看病", "求医", "请郎中", "抓药"), VER,
            "看病", "WorldEngine 内联逐字可见（须去医馆）",
            setOf(ECO), "看病"),
        v("REST", "休息", listOf("休息", "睡觉", "歇息"), VER,
            "休息", "WorldEngine 内联逐字可见",
            emptySet(), "休息"),
        v("EXAM", "科举", listOf("科举", "赶考", "参加考试"), ROU,
            "参加科举", "WorldEngine 路由 Civics.isExamCommand，触发词未核实",
            setOf(FAC, REL), "读书（先攒学识）"),
        v("TAX", "交税", listOf("交税", "纳税", "缴税"), ROU,
            "交税", "WorldEngine 路由 Civics.isTaxCommand，触发词未核实",
            setOf(ECO, LAW), "看物价（先算银钱）"),
    )

    init {
        require(verbs.size >= 40) { "动词库须≥40，实为 ${verbs.size}" }
        require(verbs.map { it.id }.toSet().size == verbs.size) { "动词 id 重复" }
        verbs.forEach { d ->
            if (d.status == UNA) require(d.commandTemplate == null) {
                "未开放动词 ${d.id} 不得带指令模板冒充真指令"
            } else require(!d.commandTemplate.isNullOrBlank()) {
                "动词 ${d.id} 缺指令模板"
            }
        }
    }

    private val NEGATIONS = listOf("不要", "不想", "不打算", "没打算", "别", "取消", "不")
    private val HEAVY_WORDS = listOf("拼命", "全力", "狠狠", "往死里", "不惜一切")
    private val LIGHT_WORDS = listOf("轻轻", "稍微", "一点点", "试探")
    private val STEALTH_WORDS = listOf("悄悄", "偷偷", "暗中", "秘密", "神不知鬼不觉")

    private fun longestIn(input: String, vocab: List<String>): String? =
        vocab.filter { it.isNotEmpty() && input.contains(it) }.maxByOrNull { it.length }

    /** 离线规则解析：独立可用，不依赖大模型。解析不了明示+建议，绝不假结算。 */
    fun parse(rawInput: String, vocab: IntentVocab = IntentVocab()): ParsedIntent {
        val input = rawInput.trim()
        if (input.isEmpty()) return unparsed(rawInput, "输入为空。")
        // 最长同义词优先；等长取出现位置靠前者。
        val match = verbs.flatMap { d ->
            d.synonyms.filter { input.contains(it) }
                .map { Triple(d, it, input.indexOf(it)) }
        }.sortedWith(
            compareByDescending<Triple<VerbDef, String, Int>> { it.second.length }
                .thenBy { it.third }
        ).firstOrNull() ?: return unparsed(rawInput, "没有识别出可执行的动作。")

        val (def, word, verbPos) = match
        // 否定：否定词出现在动词之前（窗口内）→ 不执行，明示。
        val negated = NEGATIONS.any { n ->
            val p = input.indexOf(n)
            p in 0 until verbPos && verbPos - p <= 6
        }
        val degree = when {
            HEAVY_WORDS.any { input.contains(it) } -> Degree.HEAVY
            LIGHT_WORDS.any { input.contains(it) } -> Degree.LIGHT
            else -> Degree.NORMAL
        }
        val stealth = STEALTH_WORDS.any { input.contains(it) } ||
            (def.id == "STEAL" && input.contains("偷偷"))
        val target = longestIn(input, vocab.npcs)
        val place = longestIn(input, vocab.places)
        val item = longestIn(input, vocab.items)

        var confidence = 0.60
        if (word == def.canonical) confidence += 0.10
        if (word.length >= 2) confidence += 0.05
        if (target != null) confidence += 0.10
        if (place != null) confidence += 0.05
        if (item != null) confidence += 0.08
        confidence = confidence.coerceAtMost(0.98)

        if (negated) return ParsedIntent(
            rawInput, def.id, def.canonical, word, target, place, item,
            true, degree, stealth, confidence, IntentStatus.NEGATED, null,
            "已识别为否定「${def.canonical}」，不执行、不结算。",
            def.consequences, listOf(def.example),
        )
        if (def.status == UNA) return ParsedIntent(
            rawInput, def.id, def.canonical, word, target, place, item,
            false, degree, stealth, confidence, UNA, null,
            "未开放：「${def.canonical}」暂无引擎指令（${def.routeNote}），未结算。",
            def.consequences, listOf(def.example),
        )
        // 填槽位；缺槽位不拼假指令，明示缺什么。
        var cmd = def.commandTemplate!!
        val missing = mutableListOf<String>()
        fun fill(slot: String, value: String?, label: String) {
            if (cmd.contains(slot)) {
                if (value == null) missing += label else cmd = cmd.replace(slot, value)
            }
        }
        // ASK 无对象走已核实真指令「打听消息」。
        if (def.id == "ASK" && target == null) cmd = "打听消息"
        // SUE/APPRENTICE 无具名对象时用通用候选指令，仍属需引擎确认档。
        if (def.id == "SUE" && target == null) cmd = "告状"
        if (def.id == "APPRENTICE" && target == null) cmd = "拜师"
        if (def.id == "ROB" && target == null) cmd = "抢劫"
        if (def.id == "POISON" && target == null) cmd = "下毒"
        if (def.id == "CLAIM_LAND" && place == null) cmd = "占地"
        if (def.id == "FOUND_VILLAGE" && place == null) cmd = "建村"
        if (def.id == "OPEN_SHOP" && place == null) cmd = "开店"
        if (def.id == "STALL" && place == null) cmd = "摆摊"
        if (def.id == "STEAL" && item == null) cmd = "偷窃"
        if (def.id == "FENCE" && item == null) cmd = "销赃"
        fill("{target}", target, "对象（人名）")
        fill("{place}", place, "地点")
        fill("{item}", item, "物品")
        if (missing.isNotEmpty()) return ParsedIntent(
            rawInput, def.id, def.canonical, word, target, place, item,
            false, degree, stealth, confidence * 0.7, def.status, null,
            "已识别「${def.canonical}」，但缺${missing.joinToString("、")}，未发送指令。示例：${def.example}",
            def.consequences, listOf(def.example),
        )
        val notice = if (def.status == ROU)
            "候选指令需引擎确认（${def.routeNote}）；确认前不宣称已结算。"
        else null
        return ParsedIntent(
            rawInput, def.id, def.canonical, word, target, place, item,
            false, degree, stealth, confidence, def.status, cmd, notice,
            def.consequences, emptyList(),
        )
    }

    private fun unparsed(raw: String, why: String): ParsedIntent {
        // 最接近建议：与输入共享汉字最多的已核实动词示例，取前 3。
        val chars = raw.toSet()
        val near = verbs.filter { it.status == VER }
            .map { d -> d to d.synonyms.maxOf { s -> s.count { it in chars } } }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(3).map { it.first.example }
        val suggestions = (near + listOf("打听消息", "去集市", "修炼")).distinct().take(3)
        return ParsedIntent(
            raw, null, null, null, null, null, null,
            false, Degree.NORMAL, false, 0.0, IntentStatus.UNPARSED, null,
            "解析不了：$why 未结算，也没有虚构结果。可以试试下面的可执行动作，或换个说法（动作+对象，如「询问张三」「买白米」）。",
            emptySet(), suggestions,
        )
    }

    // ---------- 大模型提议接口：模型只提议，引擎校验后才结算 ----------

    /** 模型提议的意图 JSON 结构（模型无权直接改世界状态）。 */
    data class LlmIntentProposal(
        val verbId: String,
        val targetNpc: String? = null,
        val place: String? = null,
        val item: String? = null,
        val confidence: Double = 0.0,
    )

    data class ValidationResult(
        /** true 才允许把 intent.engineCommand 送引擎结算。 */
        val acceptedForSettlement: Boolean,
        val intent: ParsedIntent?,
        /** 拒绝/降级原因逐条明示。 */
        val reasons: List<String>,
    )

    fun proposalToJson(p: LlmIntentProposal): String = buildString {
        append("{\"verbId\":\"").append(escapeJson(p.verbId)).append("\"")
        p.targetNpc?.let { append(",\"targetNpc\":\"").append(escapeJson(it)).append("\"") }
        p.place?.let { append(",\"place\":\"").append(escapeJson(it)).append("\"") }
        p.item?.let { append(",\"item\":\"").append(escapeJson(it)).append("\"") }
        append(",\"confidence\":").append(p.confidence).append("}")
    }

    /** 极简 JSON 字段提取（无第三方库）；字段缺失/类型不对返回 null，不猜。 */
    fun parseProposalJson(json: String): LlmIntentProposal? {
        fun strField(name: String): String? =
            Regex("\"$name\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1)
        val verbId = strField("verbId") ?: return null
        val conf = Regex("\"confidence\"\\s*:\\s*([0-9]*\\.?[0-9]+)")
            .find(json)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        return LlmIntentProposal(
            verbId, strField("targetNpc"), strField("place"), strField("item"), conf,
        )
    }

    private fun escapeJson(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"")

    /**
     * 引擎侧校验门禁：动词存在、置信≥0.5、对象/地点/物品须在词表内
     * （模型不得编造 NPC）、未开放动词拒绝、规则门禁 [ruleGate]
     * （宿主注入，如地点门禁/惩罚区/业障绝慧）返回非空即拒绝。
     * ROUTED_UNVERIFIED 档校验通过也只算候选，须引擎确认触发词后结算。
     */
    fun validateProposal(
        p: LlmIntentProposal,
        vocab: IntentVocab = IntentVocab(),
        ruleGate: (ParsedIntent) -> String? = { null },
    ): ValidationResult {
        val reasons = mutableListOf<String>()
        val def = verbs.firstOrNull { it.id == p.verbId }
            ?: return ValidationResult(false, null,
                listOf("拒绝：动词「${p.verbId}」不在动词库，模型不得自创动作。"))
        if (p.confidence < 0.5) reasons += "拒绝：置信 ${p.confidence} < 0.5。"
        if (p.targetNpc != null && p.targetNpc !in vocab.npcs)
            reasons += "拒绝：对象「${p.targetNpc}」不在已知 NPC 词表，疑似编造。"
        if (p.place != null && p.place !in vocab.places)
            reasons += "拒绝：地点「${p.place}」不在已知地点词表。"
        if (p.item != null && p.item !in vocab.items)
            reasons += "拒绝：物品「${p.item}」不在已知物品词表。"
        if (def.status == UNA)
            reasons += "拒绝：「${def.canonical}」未开放，模型提议也不能结算。建议：${def.example}"
        if (reasons.isNotEmpty()) return ValidationResult(false, null, reasons)

        // 用规范说法重走离线解析，槽位/指令拼装与规则引擎同一条路。
        val synthetic = buildString {
            append(def.canonical)
            p.targetNpc?.let { append(it) }
            p.place?.let { append(it) }
            p.item?.let { append(it) }
        }
        val parsed = parse(synthetic, vocab).copy(
            raw = "模型提议:${p.verbId}",
            targetNpc = p.targetNpc, place = p.place, item = p.item,
            confidence = p.confidence.coerceIn(0.0, 0.98),
        )
        // 模板槽位以提议为准重填（synthetic 顺序可能影响最长匹配）。
        var cmd = def.commandTemplate
        if (cmd != null) {
            if (def.id == "ASK" && p.targetNpc == null) cmd = "打听消息"
            cmd = cmd.replace("{target}", p.targetNpc ?: "")
                .replace("{place}", p.place ?: "")
                .replace("{item}", p.item ?: "")
            if (cmd.contains("{") || cmd.endsWith("给") || cmd == "送给")
                return ValidationResult(false, parsed.copy(engineCommand = null),
                    listOf("拒绝：提议缺指令槽位，未拼假指令。示例：${def.example}"))
        }
        val intent = parsed.copy(engineCommand = cmd)
        ruleGate(intent)?.let { gate ->
            return ValidationResult(false, intent, listOf("规则门禁拒绝：$gate"))
        }
        return if (def.status == VER) {
            ValidationResult(true, intent, listOf("校验通过，可送引擎结算：$cmd"))
        } else {
            ValidationResult(false, intent,
                listOf("候选意图校验通过，但触发词未核实，须引擎确认后才结算：$cmd"))
        }
    }
}
