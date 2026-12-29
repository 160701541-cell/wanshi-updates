package com.wanshi.game.text

/**
 * 《万世》文字版 · 超高自由度自由输入意图解析（纯 Kotlin，无 Android 依赖）。
 *
 * 定位：玩家随便打一句话 → 结构化意图 → 映射引擎真指令，或明示未开放。
 * 本文件只解析与校验，绝不结算世界状态；结算仍由引擎
 * WorldEngine.perform(state, command) 完成（batch2 核真）。
 *
 * 指令真实性三档（batch4 A路全核，2026-12-29）：
 * - VERIFIED_COMMAND：触发词逐字核实。来源：batch2 WorldEngine.perform
 *   内联分支/路由表 + Combat/FamilyInteraction/DialogueConsequences/
 *   QuestGraph/Origins（batch2/files）+ 子系统源码 Consequences/Sect/
 *   Territory/Business(FreeWorld)/Diplomacy/War/Civics/Alchemy/
 *   HumanNature/Succession/RelationshipConsequences（完整工程副本
 *   canglan-world-work，路由与 batch2 perform 对表一致）+ batch2
 *   QuestLogScreen/BagGallery 用法（接委托/交付委托/使用物品:）。
 *   买卖须带数量（买白米1），旧模板「买{item}」已被引擎正则拒绝，已修正。
 * - ROUTED_UNVERIFIED：仅剩 PROBE 探查——batch6 定案仍保留待核：
 *   WorldEngine.perform:854-855 有 SenseProbe.isProbeCommand 路由、
 *   MainActivity 有 SenseProbe.knownText(state,"vis:"+name) 用法、
 *   GameState 有 knownRealms/probeStrikes 字段，但 SenseProbe.kt
 *   定义在 batch2/batch4 副本及 feed-exec 全树均不存在（grep
 *   "object SenseProbe"/"fun isProbeCommand" 零命中），触发词表
 *   无从逐字核实，故不升 VERIFIED；缺 SenseProbe.kt 源码即定案。
 * - UNAVAILABLE：batch6 后无动词留在此档——原六动词（下毒/告状/
 *   写信/传谣/救火/赌博）已由 VerbActions.kt 真结算接通，升
 *   VERIFIED_COMMAND；枚举保留供未来未开放动词使用。
 *   娶亲（成婚{target}，Succession）与祭拜（祭拜{target}，
 *   FamilyInteractions.visitVerbs）本批核实开放。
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
            "拜访{target}", "WorldEngine 对话分支逐字「拜访」+人名（探望仅家人 visitVerbs，非家人会被漏接，已修正）",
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
        v("MARRY", "娶亲", listOf("娶亲", "成亲", "结婚", "提亲", "嫁给", "娶", "嫁"), VER,
            "成婚{target}", "Succession.isSuccessionCommand 逐字「成婚」+人名（batch2 perform 路由 Succession）；须成年/亲近50无怨/聘礼银，引擎拒绝文案明示",
            setOf(REL, FAC), "成婚林婶"),
        v("WRITE_LETTER", "写信", listOf("写信", "寄信", "传书", "捎信"), VER,
            "写信给{target}", "batch6 VerbActions.writeLetter 真结算：耗宣纸1（无纸银2购纸墨）、学识<5代笔+3两、邮程按收信人所在地计天、verb6账本到期送达回信落亲近",
            setOf(REL, ECO), "写信给张三"),
        v("RUMOR", "传谣", listOf("传假消息", "散布谣言", "传谣", "造谣", "放出风声"), VER,
            "传谣{target}", "batch6 VerbActions.rumor 真结算：在场听众定扩散面、目标心绪/家财受损、业障+3、反噬查源头扣名声、次日账本再扩散一轮；与 Diplomacy「传话」势力斡旋不同指令",
            setOf(REL, FAC, KAR), "传谣张三"),
        v("PRAY", "祭拜", listOf("祭拜", "上香", "扫墓"), VER,
            "祭拜{target}", "FamilyInteractions.visitVerbs 逐字「祭拜」+家人称谓/姓名（batch2 FamilyInteraction.kt:18）；须亲至牌位所在，引擎明示地点",
            setOf(REL), "祭拜母亲"),
        // ---- 犯罪/暴力 ----
        v("STEAL", "偷窃", listOf("偷窃", "窃取", "顺手牵羊", "偷"), VER,
            "偷窃", "Consequences.isCrimeCommand 触发表逐字「偷窃/行窃」（旧模板「偷{item}」不含触发词会被漏接，已修正）；抽象作恶结算：收益/揭发/悬赏/业力，指定物品不保证偷到该物",
            setOf(LAW, REL, KAR), "偷窃"),
        v("ROB", "抢劫", listOf("抢劫", "打劫", "劫道", "抢"), VER,
            "打劫", "Consequences.isCrimeCommand 触发表逐字「打劫/劫掠」（「抢劫」不在触发表，已修正）；抽象作恶结算，不指定受害人",
            setOf(LAW, REL, KAR), "打劫"),
        v("KILL", "杀人", listOf("毒杀", "刺杀", "谋害", "杀死", "杀掉", "杀"), VER,
            "杀人", "Consequences.isCrimeCommand 触发表逐字「杀人/行凶」（「杀{target}」不含触发词，已修正）；抽象作恶结算（收益/揭发/悬赏/业力），具名目标生死走「攻击{target}」战斗结算",
            setOf(LAW, REL, FAC, KAR), "杀人"),
        v("POISON", "下毒", listOf("下毒", "投毒", "下药"), VER,
            "下毒{target}", "batch6 VerbActions.poison 真结算（perform 在 Consequences 犯罪路由前分发）：须毒药+目标在场、成效看药理、揭发落恶名/悬赏令/治安、业障+8；PersonState 无血条故落疲劳/心绪，不直接杀人",
            setOf(LAW, REL, KAR), "下毒张三"),
        v("FENCE", "销赃", listOf("销赃", "卖赃物", "出手赃物"), VER,
            "销赃", "Consequences.isBlackMarketCommand 触发表逐字「销赃」；引擎取行囊首件出售（一日一市/黑吃黑风险/恶名+3），指定物品不保证卖该件",
            setOf(LAW, ECO, KAR), "销赃"),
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
        v("RESCUE", "救人", listOf("救人", "救助", "搭救", "救下", "救"), VER,
            "救助{target}", "HumanNature.isHumanNatureCommand 逐字 startsWith「救助」+人名（旧模板「救{target}」不以救助开头会被漏接，已修正）",
            setOf(REL, KAR), "救助赵伯"),
        v("FIRE_RESCUE", "救火", listOf("救火", "灭火"), VER,
            "救火", "batch6 VerbActions.fireRescue 真结算：本地火情火势seed定、同地同日一次防刷、清水泼水增效耗1、体力-25、烧伤落气血/伤势、成功落名声/治安/在场亲近/赏银",
            setOf(REL, FAC), "救火"),
        v("SUE", "告状", listOf("告状", "状告", "报官", "申冤", "喊冤"), VER,
            "告状{target}", "batch6 VerbActions.sue 真结算：须柳溪镇/青河县/临江府、讼费2两、凭据=查过此人+学识+名声、无凭据不受理、受理判赔目标家财一成上限50两转归玩家；与 Court 朝堂指令不同路由",
            setOf(LAW, REL, FAC), "告状张三"),
        // ---- 门派/势力/领地 ----
        v("APPRENTICE", "拜师", listOf("拜师", "拜入门下", "求师", "拜"), VER,
            "拜师{target}", "Sect.isMentorCommand 逐字「拜师」+人名（旧模板「拜{target}为师」不含拜师二字，已修正）；可拜者青衣修士/玄市执事，交情/资质门槛引擎拒绝文案明示；无对象「拜师」回可拜名单",
            setOf(REL, FAC), "拜师青衣修士"),
        v("DEFECT_SECT", "叛门", listOf("叛出师门", "叛门", "退出门派", "叛逃"), VER,
            "叛师", "Sect.isMentorCommand 逐字「叛师」（旧模板「叛出师门」不在触发表，已修正）；退宗门另有「退出宗门」（Sect.isSectCommand）",
            setOf(REL, FAC, KAR), "叛师"),
        v("SECT_TASK", "宗门任务", listOf("做宗门任务", "宗门任务", "门派任务"), VER,
            "做宗门任务", "GameplayRegistry 宗门/秘境 OPEN_COMMAND",
            setOf(FAC, ECO), "做宗门任务"),
        v("CLAIM_LAND", "占地", listOf("占无主之地", "占地", "占领", "圈地", "占下", "占"), VER,
            "开拓", "Territory.isTerritoryCommand 逐字「开拓/攻占/领地」（旧模板「占地{place}」不在触发表，已修正）；开拓须带无主地名且亲至其近旁、耗银300，无地名时引擎回无主地清单",
            setOf(FAC, LAW, ECO), "开拓"),
        v("FOUND_VILLAGE", "建村", listOf("建立村庄", "建村", "建镇", "建城"), VER,
            "开拓", "Territory.pioneer：开拓无主之地即建村（耗银300/流民30户，建设/招揽流民/升级逐级镇城国）；「建村」本身不在触发表，已修正为开拓，无地名回清单",
            setOf(FAC, ECO), "开拓"),
        v("WAR", "宣战", listOf("宣战", "攻城", "出兵"), VER,
            "国战", "War.isWarCommand 触发表（布阵/战术/雇护卫/警戒/征兵/粮草/军团/国战/战争推演/赎金/逃脱）无宣战/攻城/出兵，已修正为国战推演结算；征兵/粮草/布阵另有真指令",
            setOf(FAC, LAW, KAR), "国战"),
        v("DIPLOMACY", "结盟", listOf("结盟", "外交", "议和"), VER,
            "外交", "Diplomacy.isDiplomacyCommand 逐字「外交/斡旋/调停/传话/站队/势力关系」（「结盟」不在触发表，已修正）；外交回势力关系总览，斡旋须两势力名+声望/身份凭据",
            setOf(FAC, REL), "外交"),
        // ---- 经济/营生 ----
        v("OPEN_SHOP", "开店", listOf("开铺子", "开酒楼", "开店", "开张"), VER,
            "开店", "Business.isBusinessCommand 触发表逐字「开店/摆摊/租商铺/开酒楼/经营/雇人/进货/定价/升级产业」；产业逐级升级（摆摊起步），地点不入指令",
            setOf(ECO, FAC), "开店"),
        v("STALL", "摆摊", listOf("摆摊", "出摊", "摆地摊"), VER,
            "摆摊", "Business.isBusinessCommand 触发表逐字「摆摊」；产业第一级，耗银升级产业",
            setOf(ECO), "摆摊"),
        v("BUY", "买", listOf("购买", "买下", "买"), VER,
            "买{item}1", "WorldEngine 内联正则 ^(购买|买)\\s*(.+?)\\s*(\\d+)$ 须带数量（旧模板「买{item}」被引擎拒绝，已修正为买1份）",
            setOf(ECO), "买白米1"),
        v("SELL", "卖", listOf("出售", "卖掉", "卖"), VER,
            "卖{item}1", "WorldEngine 内联正则 ^(出售|卖)\\s*(.+?)\\s*(\\d+)$ 须带数量（旧模板「卖{item}」被引擎拒绝，已修正为卖1份）",
            setOf(ECO), "卖鲜鱼1"),
        v("PRICE", "看物价", listOf("看物价", "查价", "问价"), VER,
            "看物价", "GameplayRegistry 经济/生态 OPEN_COMMAND",
            setOf(ECO), "看物价"),
        v("WORK", "打工", listOf("打工", "帮工", "干活", "做工"), VER,
            "打工", "RelationshipConsequences.findCommand 触发表逐字「讨活计/接活计/找活计/做工/打工」（batch2 perform 有此分支，Professions 路由在前亦接职业活）；须在场雇主且信任/亲近达标，引擎拒绝文案明示",
            setOf(ECO, REL), "打工"),
        v("GAMBLE", "赌博", listOf("赌博", "赌钱", "押注"), VER,
            "赌博10", "batch6 VerbActions.gamble 真结算：须有赌摊之地、注额引擎解析数字（模板默认10两、上限200；自由输入暂无注额槽位）、胜率45%赔1.9倍庄家抽水、累计5局名声-2成瘾隐患、大注查赌罚款",
            setOf(ECO, KAR), "赌博10"),
        // ---- 修炼/生活 ----
        v("CULTIVATE", "修炼", listOf("修炼", "打坐", "吐纳", "闭关"), VER,
            "修炼", "WorldEngine 内联「修炼/吐纳/打坐」（大街集市有地点门禁）",
            setOf(KAR), "修炼"),
        v("BREAKTHROUGH", "突破", listOf("突破", "冲关"), VER,
            "突破", "GameplayRegistry 修炼 OPEN_COMMAND；Cultivation 路由",
            setOf(KAR), "突破"),
        v("PROBE", "探查", listOf("神识探查", "探查", "查探"), ROU,
            "探查{target}", "batch6定案保留待核：perform:854-855 路由 SenseProbe.isProbeCommand→command、MainActivity:2121 knownText(state,\"vis:\"+name)、GameState knownRealms/probeStrikes 字段俱在，但 SenseProbe.kt 定义 feed-exec 全树零命中，触发词（探查/查探/神识探查）无从逐字核实；缺该文件源码，补到即核词表升 VERIFIED",
            setOf(REL), "询问对方"),
        v("ALCHEMY", "炼丹", listOf("炼丹", "炼药"), VER,
            "炼丹", "Alchemy.isAlchemyCommand 触发表逐字「炼丹/丹方/丹炉/丹毒/法宝/祭炼/温养/炼制<丹名>」",
            setOf(ECO), "炼丹"),
        v("STUDY", "读书", listOf("读书", "看书", "学习", "温习"), VER,
            "读书", "WorldEngine 内联逐字可见",
            setOf(REL), "读书"),
        v("TRAVEL", "旅行", listOf("前往", "旅行", "雇车", "搭车", "乘车", "骑马", "去", "到"), VER,
            "去{place}", "WorldEngine 内联 startsWith 前往/去/到/雇车/骑马 + 目的地表",
            setOf(ECO), "去集市"),
        v("TELEPORT", "传送", listOf("传送", "传送阵"), VER,
            "传送至{place}", "batch2 perform 注释逐字「传送至X」走 Teleport 路由（防跨界商队借名拦截）；阵点须已点亮，引擎拒绝文案明示",
            setOf(FAC, ECO), "传送至集市"),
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
        v("EXAM", "科举", listOf("科举", "赶考", "参加考试"), VER,
            "参加科举", "Civics.isExamCommand 触发表逐字「参加科举/赶考/应试/考功名」",
            setOf(FAC, REL), "参加科举"),
        v("TAX", "交税", listOf("交税", "纳税", "缴税"), VER,
            "交税", "Civics.isTaxCommand 触发表逐字「缴税/补税/纳税/交税」",
            setOf(ECO, LAW), "交税"),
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
        // APPRENTICE 无具名对象时「拜师」回可拜名单（引擎真结算文案）。
        if (def.id == "APPRENTICE" && target == null) cmd = "拜师"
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
