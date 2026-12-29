package com.wanshi.game.text

import kotlin.math.abs

/**
 * 《万世》文字版 NPC 回应系统（纯 Kotlin，无 Android 依赖，与自由输入同级）。
 *
 * 通道定案（2026-12-29，见 hidden_files/npc-dialogue-channel.md）：
 *  主力 = 智谱 GLM Flash 免费版 glm-4-flash-250414（长期免费、OpenAI 兼容、
 *  手机直连无需 VPN；设置页预填地址+模型名，用户只贴 Key，Key 存 KeyStore）；
 *  七牛 Conatus Free 活动 2026-12-31 结束，只作批量预生成，不进运行时主链；
 *  兜底链 = 智谱 → 429/超时指数退避重试 2 次 → 离线语料引擎（明示简略回应）。
 *
 * 本文件只做纯函数：回应生成、知识门禁、主动事件、行动回应、
 * prompt 组装、请求构造、响应解析、校验与兜底决策——不真发网络，
 * 网络发送由宿主（Android 层）拿 [LlmChannel.buildRequest] 的产物去发。
 *
 * 台词种子：940 条语料在旧仓 DialogueCorpusPack.kt（entry 计 940，
 * ~/workspace/canglan-world-work/.../DialogueCorpusPack.kt），不在 batch3 树内；
 * 宿主把语料映射成 [SeedLine] 注入 [TextNpcReply.reply] 即可混排，
 * 未注入时用职业×关系×性格×话题组合模板扩充（组合量见 combinationSpace）。
 *
 * 原则：模型只说话提意图，数值（好感/旧怨/信任/物品/通缉）一律引擎结算，
 * 本文件只给「关系变化建议」[RelationDelta]，模型报的数字永不采信。
 */

// ================= 画像 / 关系 / 记忆 =================

/** NPC 画像：性格四维复用 TextNpcGen.Personality，职业复用 OccupationGroup。 */
data class NpcProfile(
    val id: String,
    val name: String,
    val occupation: TextNpcGen.OccupationGroup,
    /** 身份：户主/族长/执事/弟子/散修/衙役…自由文本，注入 prompt 与称呼判定。 */
    val identity: String = "",
    /** 境界档 0=凡人 1=炼气 2=筑基 3=金丹 4=元婴 5=化神+。 */
    val realmTier: Int = 0,
    val personality: TextNpcGen.Personality =
        TextNpcGen.Personality(courage = 50, kindness = 50, shrewdness = 50, stubbornness = 50),
    val age: Int = 30,
    val female: Boolean = false,
    val married: Boolean = false,
    val location: String = "",
    val faction: String = "",
    val wealthTier: Int = 2, // 1贫 2平 3富 4大户
    /** 该 NPC 本就知道的知识域标签，如 商路/山林/药理/官府/修仙/本地掌故。 */
    val knowledgeTags: Set<String> = emptySet(),
    /** 绝不能说出口的秘密原文（泄密校验用），永不进 prompt 明文清单外的地方。 */
    val secrets: List<String> = emptyList(),
) {
    init {
        require(realmTier in 0..6) { "境界档须 0..6" }
        require(age in 0..300) { "年龄异常" }
    }
    val realmLabel: String get() = REALM_LABELS[realmTier.coerceIn(0, 6)]
    companion object {
        val REALM_LABELS = listOf("凡人", "炼气", "筑基", "金丹", "元婴", "化神", "炼虚以上")
    }
}

enum class Kinship(val label: String) {
    NONE("无亲"), KIN("亲族"), IN_LAW("姻亲"), TEACHER("师生"),
    COHORT("同年"), HOMETOWN("同乡"), SPOUSE("配偶"), SWORN("结义"),
}

/** 与玩家的关系：账本（好感/旧怨/信任）+ 亲族类与亲疏档（1疏…5至亲）。 */
data class NpcRelation(
    val ledger: RelationLedger,
    val kinship: Kinship = Kinship.NONE,
    val kinGrade: Int = 0,
) {
    init { require(kinGrade in 0..5) { "亲疏档须 0..5" } }
    val favor: Int get() = ledger.favor
    val grudge: Int get() = ledger.grudge
    val trust: Int get() = ledger.trust
    /** 语料关系档（与 940 语料 relationshipTiers 同口径）。 */
    val corpusTier: String get() = when {
        kinship == Kinship.SPOUSE || favor >= 80 -> "至亲至信"
        favor >= 50 -> "亲近"; favor >= 20 -> "熟络"
        favor > -20 -> "相识"; favor > -50 -> "点头之交"; else -> "陌生"
    }
    companion object {
        fun stranger(name: String) = NpcRelation(RelationLedger(name, 0, 0, 10))
    }
}

enum class MemoryKind(val label: String) { PAST("往事"), RUMOR("流言所知"), TODAY("当日遭遇") }

data class NpcMemoryEntry(
    val kind: MemoryKind,
    val text: String,
    val day: Int = 0,
    /** 0..100，越高越先被引用。 */
    val salience: Int = 50,
    val aboutPlayer: Boolean = true,
)

/**
 * NPC 记忆：往事/流言/当日遭遇 + 已知事实表（话题标签→事实原文）。
 * 知识门禁只认 knownFacts / knowledgeTags / 职业域 / 境界域，之外一律不知道。
 */
data class NpcMemory(
    val entries: List<NpcMemoryEntry> = emptyList(),
    val knownFacts: Map<String, String> = emptyMap(),
) {
    fun topEntries(n: Int = 5): List<NpcMemoryEntry> =
        entries.sortedWith(compareByDescending<NpcMemoryEntry> { it.salience }.thenByDescending { it.day }).take(n)
    fun mostRelevantAboutPlayer(): NpcMemoryEntry? =
        entries.filter { it.aboutPlayer }.maxWithOrNull(compareBy({ it.salience }, { it.day }))
}

// ================= 话题 / 态度 / 回应 =================

enum class ReplyTopic(val label: String) {
    INQUIRY("打听"), HELP("求助"), THREAT("威胁"), FLATTER("示好"),
    TRADE("交易"), CHAT("闲聊"), ACCUSE("告状"), PROPOSE("求婚"), FAREWELL("告辞"),
}

enum class Attitude(val label: String) {
    WARM("亲热"), FRIENDLY("友善"), NEUTRAL("平淡"), GUARDED("戒备"),
    COLD("冷淡"), HOSTILE("敌意"), AFRAID("畏惧"), RESPECTFUL("敬重"),
}

/** 关系变化建议：引擎结算，本文件不落账。 */
data class RelationDelta(val favor: Int = 0, val grudge: Int = 0, val trust: Int = 0, val reason: String = "") {
    fun render(): String =
        "好感${signed(favor)} 旧怨${signed(grudge)} 信任${signed(trust)}" +
            if (reason.isNotBlank()) "（$reason）" else ""
    private fun signed(v: Int) = if (v >= 0) "+$v" else "$v"
}

enum class ReplySource(val label: String) {
    MODEL("真模型"), OFFLINE("离线语料"), OFFLINE_FALLBACK("离线简略回应·模型暂不可用"),
}

data class NpcReply(
    val text: String,
    val attitude: Attitude,
    val topic: ReplyTopic,
    val delta: RelationDelta,
    /** 打听类是否答上了已知事实；不知道时 false 且 referral 给指路。 */
    val knownAnswer: Boolean = true,
    val referral: String? = null,
    val memoryCited: String? = null,
    /** 建议宿主呈现的后续真指令（可空）。 */
    val suggestedCommands: List<String> = emptyList(),
    val source: ReplySource = ReplySource.OFFLINE,
) {
    fun render(): String = buildString {
        append(text)
        append("\n〔态度：${attitude.label}｜${delta.render()}｜来源：${source.label}〕")
        referral?.let { append("\n〔指路：$it〕") }
    }
}

/** 940 语料注入接口：宿主把 CuratedDialogueEntry 映射到此。 */
data class SeedLine(
    val occupationLabel: String,
    val intent: String,
    val relationshipTiers: Set<String>,
    val text: String,
)

// ================= 知识门禁 =================

/** 知识域：谁该知道、不知道该去问谁。 */
data class KnowledgeDomain(
    val tag: String,
    val keywords: List<String>,
    val occupations: Set<TextNpcGen.OccupationGroup> = emptySet(),
    val minRealm: Int = 0,
    val referral: String,
)

object KnowledgeGate {
    val DOMAINS: List<KnowledgeDomain> = listOf(
        KnowledgeDomain("修仙", listOf("修仙", "境界", "筑基", "炼气", "功法", "灵石", "宗门", "秘境", "法器", "丹药"),
            setOf(TextNpcGen.OccupationGroup.CULTIVATOR), minRealm = 1, referral = "去坊市问玄市执事，或寻青衣修士"),
        KnowledgeDomain("官府", listOf("官府", "衙门", "通缉", "赋税", "县令", "告示", "捕快", "户籍"),
            setOf(TextNpcGen.OccupationGroup.SCHOLAR_OFFICIAL), referral = "去县衙问文书，或看城门口告示"),
        KnowledgeDomain("药理", listOf("药", "病", "伤", "毒", "方子", "郎中"),
            setOf(TextNpcGen.OccupationGroup.SCHOLAR_OFFICIAL, TextNpcGen.OccupationGroup.FISHER_HUNTER),
            referral = "去医馆问陈郎中"),
        KnowledgeDomain("商路", listOf("商路", "行情", "价钱", "货物", "行商", "驿站", "码头"),
            setOf(TextNpcGen.OccupationGroup.MERCHANT), referral = "去集市问周掌柜，他走南闯北消息灵通"),
        KnowledgeDomain("山林", listOf("山里", "野兽", "猎", "林子", "妖兽", "山路"),
            setOf(TextNpcGen.OccupationGroup.FISHER_HUNTER), referral = "去问猎户赵山，他常年在山里走"),
        KnowledgeDomain("农事", listOf("庄稼", "收成", "田地", "雨水", "种子", "粮价"),
            setOf(TextNpcGen.OccupationGroup.FARMER), referral = "去田头问赵伯，庄稼事他最清楚"),
        KnowledgeDomain("江湖", listOf("江湖", "门派", "武林", "镖局", "仇家", "帮派"),
            setOf(TextNpcGen.OccupationGroup.MONK_WANDERER), referral = "去酒肆问走江湖的，或寻镖局打听"),
        KnowledgeDomain("本地掌故", listOf("镇上", "村里", "本地", "谁家", "老宅", "祠堂"),
            emptySet(), referral = "问镇上老人，或去茶馆听人闲谈"),
    )

    /** 从玩家输入识别所问知识域；识别不到返回 null（当闲聊/本地事处理）。 */
    fun domainOf(input: String): KnowledgeDomain? =
        DOMAINS.firstOrNull { d -> d.keywords.any { input.contains(it) } }

    /**
     * 该 NPC 是否「该知道」：已知事实表命中 / 自带知识标签 / 职业域 / 境界达标，
     * 四者居一即可；本地掌故人人略知（但只给模糊说法，见 reply）。
     */
    fun canKnow(profile: NpcProfile, memory: NpcMemory, domain: KnowledgeDomain?): Boolean {
        if (domain == null) return true
        if (memory.knownFacts.containsKey(domain.tag)) return true
        if (domain.tag in profile.knowledgeTags) return true
        if (profile.occupation in domain.occupations &&
            (domain.minRealm == 0 || profile.realmTier >= domain.minRealm)) return true
        if (domain.tag == "本地掌故") return true
        return false
    }

    /** 已知事实原文（优先事实表，其次流言记忆），没有返回 null。 */
    fun factFor(memory: NpcMemory, domain: KnowledgeDomain?): String? {
        if (domain == null) return null
        memory.knownFacts[domain.tag]?.let { return it }
        return memory.entries.firstOrNull {
            it.kind == MemoryKind.RUMOR && domain.keywords.any { k -> it.text.contains(k) }
        }?.text
    }
}

// ================= 回应生成（离线语料引擎） =================

object TextNpcReply {

    /** 性格原型：四维压成说话腔调，同问不同人不同答的第一层。 */
    enum class Archetype(val label: String) {
        BOLD_WARM("豪爽"), SHREWD("精明"), STUBBORN("倔强"),
        GENTLE("温厚"), TIMID("怯懦"), ALOOF("冷峻"), PLAIN("朴实"),
    }

    fun archetypeOf(p: TextNpcGen.Personality): Archetype = when {
        p.courage >= 65 && p.kindness >= 55 -> Archetype.BOLD_WARM
        p.shrewdness >= 65 -> Archetype.SHREWD
        p.stubbornness >= 65 -> Archetype.STUBBORN
        p.kindness >= 65 -> Archetype.GENTLE
        p.courage <= 35 -> Archetype.TIMID
        p.kindness <= 35 && p.courage >= 55 -> Archetype.ALOOF
        else -> Archetype.PLAIN
    }

    /** 话题识别（自由输入关键词；宿主已有 TextIntent 解析时可用 topicOverride 传入）。 */
    fun detectTopic(input: String): ReplyTopic {
        val s = input.trim()
        fun has(vararg ks: String) = ks.any { s.contains(it) }
        return when {
            has("嫁给我", "娶你", "求婚", "提亲", "结为夫妻", "做我娘子", "做我夫君") -> ReplyTopic.PROPOSE
            has("不给就", "杀了你", "弄死", "别怪我", "威胁", "交出来", "不然要你") -> ReplyTopic.THREAT
            has("告状", "报官", "伸冤", "冤枉", "欺负我", "抢了我的", "偷了我的") -> ReplyTopic.ACCUSE
            has("救救", "帮帮我", "求助", "帮个忙", "借点", "借我", "搭把手") -> ReplyTopic.HELP
            has("买", "卖", "多少钱", "价钱", "便宜点", "交易", "换不换") -> ReplyTopic.TRADE
            has("佩服", "了不起", "好身手", "送你", "礼物", "孝敬", "久仰") -> ReplyTopic.FLATTER
            has("告辞", "再见", "我走了", "回头见") -> ReplyTopic.FAREWELL
            has("打听", "听说", "在哪", "哪里", "是谁", "怎么走", "消息", "知道吗", "问一下", "请问") -> ReplyTopic.INQUIRY
            else -> ReplyTopic.CHAT
        }
    }

    /** 态度判定：账本为主，性格与话题修正。同人前后随账本变的核心。 */
    fun attitudeOf(profile: NpcProfile, rel: NpcRelation, topic: ReplyTopic): Attitude {
        val p = profile.personality
        if (topic == ReplyTopic.THREAT && p.courage <= 40 && rel.grudge < 50) return Attitude.AFRAID
        if (rel.grudge >= 60 || rel.favor <= -60) return Attitude.HOSTILE
        if (profile.realmTier >= 3 && rel.favor >= 20) return Attitude.RESPECTFUL
        return when {
            rel.favor >= 60 || rel.kinship == Kinship.SPOUSE -> Attitude.WARM
            rel.favor >= 25 || (rel.kinGrade >= 4 && rel.favor >= 0) -> Attitude.FRIENDLY
            rel.favor <= -30 || rel.grudge >= 35 -> Attitude.COLD
            rel.trust <= 15 && topic in setOf(ReplyTopic.INQUIRY, ReplyTopic.HELP) -> Attitude.GUARDED
            p.kindness >= 65 && rel.favor >= 0 -> Attitude.FRIENDLY
            else -> Attitude.NEUTRAL
        }
    }

    private fun pick(seed: Long, pool: List<String>): String =
        pool[Math.floorMod(seed, pool.size.toLong()).toInt()]

    private fun seedOf(profile: NpcProfile, rel: NpcRelation, topic: ReplyTopic, salt: Long): Long =
        profile.id.hashCode().toLong() * 1_000_003L + rel.favor * 131L + rel.grudge * 17L +
            rel.trust * 7L + topic.ordinal * 101L + salt

    /** 对玩家的称呼：亲族/关系/年龄决定。 */
    fun addressOf(profile: NpcProfile, rel: NpcRelation): String = when {
        rel.kinship == Kinship.SPOUSE -> if (profile.female) "夫君" else "娘子"
        rel.kinship == Kinship.KIN && rel.kinGrade >= 4 -> "自家人"
        rel.favor >= 60 -> "老弟"
        rel.favor >= 25 -> "兄弟"
        rel.favor <= -50 -> "你"
        profile.realmTier >= 2 -> "小友"
        profile.occupation == TextNpcGen.OccupationGroup.MERCHANT -> "客官"
        profile.occupation == TextNpcGen.OccupationGroup.SCHOLAR_OFFICIAL -> "足下"
        else -> "这位"
    }

    private val OPENINGS: Map<Attitude, List<String>> = mapOf(
        Attitude.WARM to listOf("哎哟，{称呼}来了，快坐快坐。", "{称呼}，可算见着你了。", "来来来，{称呼}，正念叨你呢。", "{称呼}，屋里坐，茶还热着。"),
        Attitude.FRIENDLY to listOf("{称呼}，今儿得闲？", "哦，{称呼}，坐吧。", "{称呼}来了，正好。", "嗯，{称呼}，说吧。"),
        Attitude.NEUTRAL to listOf("嗯？", "什么事？", "说吧。", "哦。"),
        Attitude.GUARDED to listOf("……什么事？先说清来意。", "你问这个做什么？", "嗯，你说，我听着。", "先说你是谁派来的。"),
        Attitude.COLD to listOf("有事快说。", "哼，又是你。", "我忙着呢。", "说完就走吧。"),
        Attitude.HOSTILE to listOf("你还敢来？！", "滚远点，听见没有？", "好啊，正找你呢！", "站住！把话说清楚！"),
        Attitude.AFRAID to listOf("别、别动手，有话好说……", "大、大侠饶命……", "我、我什么都听你的……", "别过来，我喊人了啊……"),
        Attitude.RESPECTFUL to listOf("{称呼}，请上座。", "不敢当，{称呼}请讲。", "{称呼}驾临，有失远迎。", "请讲，老朽洗耳恭听。"),
    )

    private val CLOSINGS: Map<Archetype, List<String>> = mapOf(
        Archetype.BOLD_WARM to listOf("哈哈，就这么定了！", "痛快！回头喝两盅。", "包在我身上，放心！"),
        Archetype.SHREWD to listOf("话先说前头，亲兄弟明算账。", "这事嘛，得看值不值。", "我可不做亏本的买卖。"),
        Archetype.STUBBORN to listOf("我认准的事，九头牛拉不回。", "就这样，不改了。", "哼，我说一是一。"),
        Archetype.GENTLE to listOf("慢慢来，不急。", "有什么难处，再来找我。", "路上小心些。"),
        Archetype.TIMID to listOf("我、我知道的就这些了……", "别跟人说是我说的……", "就、就这样吧……"),
        Archetype.ALOOF to listOf("言尽于此。", "去吧。", "莫要再来扰我清修。"),
        Archetype.PLAIN to listOf("就这些了。", "你看着办吧。", "嗯。"),
    )

    /** 职业腔调句：闲聊/打听/交易时缀上，职业一眼可辨。 */
    private val OCC_FLAVOR: Map<TextNpcGen.OccupationGroup, List<String>> = mapOf(
        TextNpcGen.OccupationGroup.FARMER to listOf("地里活还等着我呢。", "今年雨水还算匀，庄稼有指望。", "庄户人家，靠天吃饭。"),
        TextNpcGen.OccupationGroup.CRAFTSMAN to listOf("手头这活计还没交工。", "做工讲究个实在，偷工减料砸招牌。", "料子得挑好的，差一分都不行。"),
        TextNpcGen.OccupationGroup.MERCHANT to listOf("和气生财，和气生财。", "我这摊子，童叟无欺。", "买卖不成仁义在。"),
        TextNpcGen.OccupationGroup.LABORER to listOf("东家催得紧，我得赶工。", "出力气挣钱，不丢人。", "工钱结清了，心里才踏实。"),
        TextNpcGen.OccupationGroup.FISHER_HUNTER to listOf("山里水里，都有讲究。", "今儿运气不错，收获还行。", "靠山吃山，靠水吃水。"),
        TextNpcGen.OccupationGroup.SCHOLAR_OFFICIAL to listOf("凡事讲究个章法。", "此事须得按规矩办。", "读书明理，办事留痕。"),
        TextNpcGen.OccupationGroup.MONK_WANDERER to listOf("江湖路远，各自保重。", "萍水相逢，也是缘分。", "快意恩仇，不如一壶酒。"),
        TextNpcGen.OccupationGroup.CULTIVATOR to listOf("修行路上，急不得。", "因果牵连，慎之又慎。", "大道无形，唯心自知。"),
        TextNpcGen.OccupationGroup.NONE to listOf("年纪大了，就爱晒晒太阳。", "日子嘛，凑合过。", "年轻人的事，我不懂了。"),
    )

    private fun bodyFor(
        profile: NpcProfile, rel: NpcRelation, topic: ReplyTopic,
        attitude: Attitude, input: String, memory: NpcMemory, seed: Long,
    ): Triple<String, Boolean, String?> {
        val warm = attitude in setOf(Attitude.WARM, Attitude.FRIENDLY, Attitude.RESPECTFUL)
        val hostile = attitude in setOf(Attitude.HOSTILE, Attitude.COLD)
        val domain = KnowledgeGate.domainOf(input)
        return when (topic) {
            ReplyTopic.INQUIRY -> {
                if (!KnowledgeGate.canKnow(profile, memory, domain)) {
                    val ref = domain?.referral ?: "去茶馆酒肆打听，那里消息最杂"
                    Triple(
                        pick(seed, listOf(
                            "这事我真不知道，不敢瞎说误了你。",
                            "你问的这个，超出了我知道的范围。",
                            "我一个${profile.occupation.label}，哪懂这个。",
                        )), false, ref,
                    )
                } else {
                    val fact = KnowledgeGate.factFor(memory, domain)
                    when {
                        fact != null && (warm || rel.trust >= 30) ->
                            Triple("我跟你说实话：$fact", true, null)
                        fact != null ->
                            Triple("听说过一点，未必准：$fact", true, null)
                        domain?.tag == "本地掌故" ->
                            Triple("本地的事我知道个大概，细处你得问当事人。", true, domain.referral)
                        else -> Triple(
                            pick(seed, listOf(
                                "${domain?.tag ?: "这事"}我略知一二，眼下没什么新动静。",
                                "就我所知，一切照旧，没听说出什么岔子。",
                            )), true, null,
                        )
                    }
                }
            }
            ReplyTopic.HELP -> Triple((when {
                hostile -> "帮你？当初你怎么对我的，忘了？"
                attitude == Attitude.AFRAID -> "我、我帮，我帮还不行吗……"
                warm && profile.personality.kindness >= 50 -> "你开口了，我能帮的一定帮。说吧，什么事？"
                rel.trust < 20 -> "咱俩还没熟到那份上，你先把来龙去脉说清。"
                else -> "说说看，能搭把手的我不推辞，太难的我也无能为力。"
            }), true, null)
            ReplyTopic.THREAT -> Triple((when {
                attitude == Attitude.AFRAID -> "别动手！你要什么，我给，我给……"
                profile.personality.courage >= 65 -> "威胁我？你试试看！光脚的不怕穿鞋的！"
                profile.realmTier >= 2 -> "小友，戾气太重于修行无益。收手吧。"
                else -> "你这是要把事情闹大？街坊四邻可都看着呢。"
            }), true, null)
            ReplyTopic.FLATTER -> Triple((when {
                profile.personality.shrewdness >= 65 -> "少来这套，有事说事，糖衣炮弹对我没用。"
                warm -> "哈哈，你这话我爱听。说吧，什么事？"
                hostile -> "黄鼠狼给鸡拜年，没安好心。"
                else -> "过奖了，我就是个普通${profile.occupation.label}。"
            }), true, null)
            ReplyTopic.TRADE -> Triple((when {
                hostile -> "不卖给你，多少钱都不卖。"
                profile.occupation == TextNpcGen.OccupationGroup.MERCHANT ->
                    if (warm) "老主顾了，给你实在价，成色你自己看。" else "价钱好商量，货你先验，童叟无欺。"
                profile.occupation == TextNpcGen.OccupationGroup.CULTIVATOR ->
                    "灵材交易要验年份来路，价钱再好也不能省了验货。"
                else -> "我这儿没什么可卖的，你去集市看看吧。"
            }), true, if (profile.occupation == TextNpcGen.OccupationGroup.MERCHANT) null else "集市上摊贩多，去那儿问价")
            ReplyTopic.ACCUSE -> Triple((when {
                rel.trust >= 50 || warm -> "竟有这事？你细说，我陪你去讨个说法，实在不行报官。"
                hostile -> "你也有今天？活该，我可不管。"
                profile.occupation == TextNpcGen.OccupationGroup.SCHOLAR_OFFICIAL ->
                    "告状须有凭据。你把人证物证备齐，我替你递状子。"
                else -> "清官难断家务事。你先冷静，把经过说清楚。"
            }), true, "去县衙击鼓，或请里正出面调解")
            ReplyTopic.PROPOSE -> Triple((when {
                profile.married -> "我已是有家室的人了，这话休要再提。"
                profile.age < 16 -> "我年纪还小，你这话不合礼数。"
                rel.kinship in setOf(Kinship.KIN, Kinship.SPOUSE) -> "咱们是亲族，这话说不得。"
                rel.favor >= 60 && rel.trust >= 50 -> "你……当真？此事须得媒妁之言、父母之命，你若有心，请媒人上门吧。"
                rel.favor >= 25 -> "太突然了。咱们先处处看，婚姻大事急不得。"
                hostile -> "癞蛤蟆想吃天鹅肉，滚！"
                else -> "咱俩还没熟到谈婚论嫁的地步，莫要唐突。"
            }), true, if (rel.favor >= 25 && !profile.married) "请媒人提亲，走三书六礼" else null)
            ReplyTopic.FAREWELL -> Triple(
                if (warm) "慢走，有空常来。" else if (hostile) "走好，不送。" else "嗯，回见。", true, null)
            ReplyTopic.CHAT -> Triple(
                pick(seed, listOf(
                    "今儿天气不错，适合出门走走。",
                    "日子一天天过，平平安安就是福。",
                    "你最近忙什么呢？",
                    "镇上最近还算太平，没什么大事。",
                )), true, null)
        }
    }

    /**
     * 专项句式识别（离线与模型 prompt 标注共用）：
     * 说谎套话（「你刚才说/你答应过」而记忆无此事）→ 当场纠正，不顺杆承认；
     * 试探（「听说你…是真的吗」）→ 低信任戒备否认，高信任且确有其事才承认；
     * 追问（「刚才/接着说/然后呢」）→ 接上文记忆续答；
     * 反问（「难道…吗」）→ 接住反问表态，不无视。
     * 不命中返回 null 走通用主体。
     */
    fun specialPatternBody(
        profile: NpcProfile, rel: NpcRelation, memory: NpcMemory, input: String,
    ): Triple<String, Boolean, String?>? {
        val s = input.trim()
        fun has(vararg ks: String) = ks.any { s.contains(it) }
        // 说谎套话：声称 NPC 说过/答应过，记忆里查无此事
        if (has("你刚才说", "你答应过", "你说过要", "你亲口说")) {
            val claimed = memory.entries.any { e ->
                e.text.length >= 4 && s.contains(e.text.take(4))
            }
            return if (claimed) Triple("这话我是说过，我认。咱们按说好的办。", true, null)
            else Triple("慢着，这话我可没说过，你别往我头上安。咱们把话说清楚。", true, null)
        }
        // 试探：听说你……
        if (has("听说你", "有人说你", "外面传你")) {
            val rumored = memory.entries.any { it.kind == MemoryKind.RUMOR }
            return when {
                rel.trust >= 60 && rumored ->
                    Triple("外头传的，有几分是真。你既问了，我也不瞒你，细处咱们慢慢说。", true, null)
                rel.trust >= 60 ->
                    Triple("无稽之谈。咱俩的交情，你还信外头嚼舌根？", true, null)
                else ->
                    Triple("谁说的？捕风捉影的话也拿来问我。我没什么可说的。", false, "流言源头去茶馆打听")
            }
        }
        // 追问：接上文
        if (has("刚才", "接着说", "然后呢", "后来呢", "你说的那个")) {
            val mem = memory.mostRelevantAboutPlayer()
            return if (mem != null) Triple("接着刚才说——${mem.text}，后头的事我正要跟你讲。", true, null)
            else Triple("刚才说到哪了？你提醒我一句，我接着往下说。", true, null)
        }
        // 反问：难道……吗
        if (s.contains("难道") && (s.contains("吗") || s.contains("么"))) {
            return Triple(
                if (rel.favor >= 20) "你这话问得我一愣。不是那个意思，你听我解释。"
                else "哼，话里有话。你到底想说什么，直说吧。",
                true, null,
            )
        }
        return null
    }

    private fun deltaFor(profile: NpcProfile, rel: NpcRelation, topic: ReplyTopic, attitude: Attitude): RelationDelta =
        when (topic) {
            ReplyTopic.THREAT ->
                if (attitude == Attitude.AFRAID) RelationDelta(-6, 12, -8, "被威胁而屈服，暗记仇恨")
                else RelationDelta(-8, 10, -6, "当面威胁，结怨")
            ReplyTopic.FLATTER ->
                if (profile.personality.shrewdness >= 65) RelationDelta(0, 0, -1, "看穿恭维，不为所动")
                else RelationDelta(3, 0, 1, "示好受用")
            ReplyTopic.HELP -> RelationDelta(1, 0, 2, "开口求助，显信任")
            ReplyTopic.TRADE -> RelationDelta(1, 0, 1, "正常交易往来")
            ReplyTopic.ACCUSE ->
                if (rel.trust >= 50) RelationDelta(2, 0, 2, "诉冤求助，信任加深")
                else RelationDelta(0, 0, 0, "听诉冤，未表态")
            ReplyTopic.PROPOSE -> when {
                profile.married || rel.kinship == Kinship.KIN -> RelationDelta(-4, 2, -2, "唐突求婚")
                rel.favor >= 60 -> RelationDelta(5, 0, 3, "求婚有意，待媒人")
                rel.favor >= 25 -> RelationDelta(1, 0, 0, "求婚未拒，观望")
                else -> RelationDelta(-3, 1, -1, "交情未到便求婚")
            }
            ReplyTopic.INQUIRY -> RelationDelta(0, 0, 0, "打听消息")
            ReplyTopic.CHAT -> RelationDelta(1, 0, 0, "闲聊增进交情")
            ReplyTopic.FAREWELL -> RelationDelta(0, 0, 0, "告辞")
        }

    /**
     * 离线回应主入口：同问不同人（职业/性格/境界/关系）不同答，
     * 同人前后随账本（favor/grudge/trust）与记忆变化。
     * [seedLines] 注入 940 语料时，命中职业+关系档的种子句作主体混排。
     */
    fun reply(
        profile: NpcProfile,
        rel: NpcRelation,
        memory: NpcMemory = NpcMemory(),
        input: String,
        topicOverride: ReplyTopic? = null,
        seed: Long = 0L,
        seedLines: List<SeedLine> = emptyList(),
        source: ReplySource = ReplySource.OFFLINE,
    ): NpcReply {
        val topic = topicOverride ?: detectTopic(input)
        val attitude = attitudeOf(profile, rel, topic)
        val archetype = archetypeOf(profile.personality)
        val s = seedOf(profile, rel, topic, seed)
        val opening = pick(s, OPENINGS.getValue(attitude)).replace("{称呼}", addressOf(profile, rel))

        // 防答非所问专项句式：说谎套话/试探/追问/反问先行识别，优先于通用话题主体
        val special = specialPatternBody(profile, rel, memory, input)
        val (body0, known, referral) = special
            ?: bodyFor(profile, rel, topic, attitude, input, memory, s + 1)
        // 种子语料混排：仅闲聊/交易/示好等非门禁话题，且关系档匹配
        val seedLine = if (seedLines.isNotEmpty() && topic in
            setOf(ReplyTopic.CHAT, ReplyTopic.TRADE, ReplyTopic.FLATTER, ReplyTopic.HELP)
        ) {
            val pool = seedLines.filter {
                rel.corpusTier in it.relationshipTiers &&
                    (it.occupationLabel == profile.occupation.label ||
                        profile.occupation.label.contains(it.occupationLabel) ||
                        it.occupationLabel.contains(profile.occupation.label.take(2)))
            }
            pool.takeIf { it.isNotEmpty() }?.let { it[Math.floorMod(s + 2, it.size.toLong()).toInt()].text }
        } else null
        val body = seedLine ?: body0

        // 记忆引用：有关于玩家的往事/当日遭遇且态度非敌意时自然带出
        val mem = memory.mostRelevantAboutPlayer()
        val memInsert = if (mem != null && attitude != Attitude.HOSTILE && topic != ReplyTopic.FAREWELL) {
            when (mem.kind) {
                MemoryKind.PAST -> "上回${mem.text}，我可记着呢。"
                MemoryKind.TODAY -> "今儿${mem.text}，这会儿又碰上了。"
                MemoryKind.RUMOR -> "外头都传${mem.text}，是真是假我可说不准。"
            }
        } else null

        val flavor = if (topic in setOf(ReplyTopic.CHAT, ReplyTopic.INQUIRY, ReplyTopic.TRADE) &&
            attitude !in setOf(Attitude.HOSTILE, Attitude.AFRAID)
        ) pick(s + 3, OCC_FLAVOR.getValue(profile.occupation)) else null
        val closing = if (attitude !in setOf(Attitude.HOSTILE, Attitude.AFRAID))
            pick(s + 4, CLOSINGS.getValue(archetype)) else null

        val text = listOfNotNull(opening, memInsert, body, flavor, closing)
            .joinToString("").replace("。。", "。")
        return NpcReply(
            text = "${profile.name}：$text",
            attitude = attitude, topic = topic,
            delta = deltaFor(profile, rel, topic, attitude),
            knownAnswer = known, referral = referral,
            memoryCited = memInsert?.let { mem?.text },
            suggestedCommands = when (topic) {
                ReplyTopic.TRADE -> listOf("买东西", "卖东西")
                ReplyTopic.ACCUSE -> listOf("报官", "请里正调解")
                ReplyTopic.PROPOSE -> if (rel.favor >= 25 && !profile.married) listOf("请媒人提亲") else emptyList()
                ReplyTopic.HELP -> listOf("说明难处")
                else -> emptyList()
            },
            source = source,
        )
    }

    /**
     * 离线组合量（理论可区分回应空间）：各独立选择维度的乘积。
     * 态度8 × 原型7 × 职业9 × 话题9 × 关系档6 × 开场变体4 × 主体变体3 × 收尾变体3 × 记忆引用4
     * = 8*7*9*9*6*4*3*3*4。注入 940 种子句后主体池再扩（见 withSeedCorpus）。
     */
    fun combinationSpace(): Long =
        8L * 7 * 9 * 9 * 6 * 4 * 3 * 3 * 4

    fun combinationSpaceWithSeedCorpus(seedCount: Int = 940): Long =
        combinationSpace() / 3 * (3L + seedCount)
}

// ================= NPC 主动事件 =================

enum class ProactiveKind(val label: String) {
    NEWS("报信"), HELP_REQUEST("求助"), REVENGE("寻仇"),
    GIFT("送礼"), RUMOR_SPREAD("传谣"), WEDDING_FUNERAL("婚嫁丧葬通知"),
}

data class NpcProactiveEvent(
    val kind: ProactiveKind,
    val npcName: String,
    val title: String,
    val text: String,
    /** 触发依据（作息/关系/记忆），可核验。 */
    val triggerReason: String,
    val suggestedCommand: String,
    val delta: RelationDelta = RelationDelta(),
) {
    /** 转机会牌模板（进 TextCards 牌池的形态；isCore=false 不冒充核心模板）。 */
    fun toEventTemplate(location: String): EventTemplate = EventTemplate(
        id = "npc_proactive_${kind.name.lowercase()}_${npcName.hashCode().toUInt()}",
        tier = EventTier.DAILY,
        title = title,
        triggerTags = setOf("地点:$location", "关系:${kind.label}"),
        scope = EventScope.LOCAL,
        source = "TextNpcReply 主动事件（$triggerReason）",
        options = listOf(
            EventOption.open("回应${npcName}", suggestedCommand),
            EventOption.open("暂不理会", "离开"),
        ),
        isCore = false, isFrameworkExtension = true,
        category = "NPC主动",
    )
}

object NpcProactive {
    /**
     * 按作息（时辰）+ 关系账 + 记忆触发主动事件。
     * 夜里（23-4）除寻仇急事外不扰人；[familyEvent] 为婚嫁/丧葬事由文本（引擎传入）。
     * [npcTrouble] 为 NPC 当前难处（引擎传入），有则可能求助。
     */
    fun generate(
        profile: NpcProfile,
        rel: NpcRelation,
        memory: NpcMemory = NpcMemory(),
        hour: Int,
        day: Int = 0,
        playerWanted: Boolean = false,
        familyEvent: String? = null,
        npcTrouble: String? = null,
        seed: Long = 0L,
    ): List<NpcProactiveEvent> {
        require(hour in 0..23) { "时辰小时须 0..23" }
        val night = hour >= 23 || hour < 5
        val out = mutableListOf<NpcProactiveEvent>()
        val p = profile.personality

        // 寻仇：旧怨深 + 有胆气，夜里也可能摸上门
        if (rel.grudge >= 60 && p.courage >= 45) {
            out += NpcProactiveEvent(
                ProactiveKind.REVENGE, profile.name, "${profile.name}寻仇上门",
                "${profile.name}堵在门口，眼睛通红：「旧账，今天该算算了！」",
                "旧怨${rel.grudge}≥60 且胆气${p.courage}≥45",
                "迎战${profile.name}", RelationDelta(0, 5, 0, "寻仇冲突升级"),
            )
        }
        if (night) return out // 作息门禁：其余主动事件不在深夜触发

        // 婚嫁丧葬通知：亲族/姻亲/结义且引擎有事由
        if (familyEvent != null && rel.kinship in
            setOf(Kinship.KIN, Kinship.IN_LAW, Kinship.SPOUSE, Kinship.SWORN)
        ) {
            out += NpcProactiveEvent(
                ProactiveKind.WEDDING_FUNERAL, profile.name, "${profile.name}来报家事",
                "${profile.name}专程来报信：「${familyEvent}，你可一定要到场。」",
                "亲族关系（${rel.kinship.label}）+ 家事事由",
                "应承赴约", RelationDelta(3, 0, 2, "家事通知，亲族往来"),
            )
        }
        // 求助：信任够且 NPC 有难处
        if (npcTrouble != null && rel.trust >= 40 && rel.grudge < 40) {
            out += NpcProactiveEvent(
                ProactiveKind.HELP_REQUEST, profile.name, "${profile.name}上门求助",
                "${profile.name}搓着手，面有难色：「实在没办法了才来找你——$npcTrouble，你能搭把手吗？」",
                "信任${rel.trust}≥40 且 NPC 有难处",
                "答应帮忙", RelationDelta(2, 0, 2, "被求助显信任"),
            )
        }
        // 送礼：好感高 + 善良
        if (rel.favor >= 55 && p.kindness >= 50) {
            val gift = when (profile.occupation) {
                TextNpcGen.OccupationGroup.FARMER -> "一篮自家鸡蛋"
                TextNpcGen.OccupationGroup.MERCHANT -> "一包上好茶叶"
                TextNpcGen.OccupationGroup.CULTIVATOR -> "一枚温养经脉的丹药"
                TextNpcGen.OccupationGroup.FISHER_HUNTER -> "一条刚打的鲜鱼"
                else -> "一份自家做的吃食"
            }
            out += NpcProactiveEvent(
                ProactiveKind.GIFT, profile.name, "${profile.name}送礼上门",
                "${profile.name}提着$gift：「一点心意，你收下，别推辞。」",
                "好感${rel.favor}≥55 且善良${p.kindness}≥50",
                "收下礼物", RelationDelta(3, 0, 2, "受礼，交情加深"),
            )
        }
        // 报信：关系不错且记忆里有流言/玩家被通缉时通风报信
        val rumor = memory.entries.firstOrNull { it.kind == MemoryKind.RUMOR }
        if (playerWanted && rel.favor >= 30) {
            out += NpcProactiveEvent(
                ProactiveKind.NEWS, profile.name, "${profile.name}通风报信",
                "${profile.name}压低声音：「官府在拿你，风声紧，你先避一避！」",
                "玩家被通缉且好感${rel.favor}≥30",
                "躲避追捕", RelationDelta(4, 0, 4, "通风报信，过命交情"),
            )
        } else if (rumor != null && rel.favor >= 20 && hour in 6..20) {
            out += NpcProactiveEvent(
                ProactiveKind.NEWS, profile.name, "${profile.name}带来消息",
                "${profile.name}凑近了说：「听说了吗？${rumor.text}」",
                "好感${rel.favor}≥20 且记忆有流言",
                "细问消息", RelationDelta(1, 0, 1, "分享消息"),
            )
        }
        // 传谣：精明/不善 + 手握流言 + 与玩家不睦，流言会被添油加醋传开
        if (rumor != null && (p.shrewdness >= 60 || p.kindness <= 35) && rel.favor < 10) {
            out += NpcProactiveEvent(
                ProactiveKind.RUMOR_SPREAD, profile.name, "流言四起",
                "街头巷尾都在传：${rumor.text}——源头似乎与${profile.name}有关。",
                "精明${p.shrewdness}/善良${p.kindness} 且好感${rel.favor}<10，手握流言",
                "查流言源头", RelationDelta(-2, 3, -2, "传谣伤名声"),
            )
        }
        return out
    }
}

// ================= 行动回应 =================

enum class PlayerAction(val label: String) {
    STEAL_CAUGHT("偷窃被发现"), RESCUE("救人"), KILL_WITNESSED("当众杀人"),
    KILL_KIN("杀其亲族"), SHOP_CUSTOMER("开店迎客"), GIFT_GIVEN("赠礼"),
    DAMAGE_PROPERTY("毁坏财物"), HELP_LABOR("帮工出力"),
}

data class ActionReaction(
    val reply: NpcReply,
    /** 引擎须执行的后果建议（通缉/报官/追赶/报恩…），数值归引擎。 */
    val engineEffects: List<String>,
)

object NpcActionReaction {
    fun react(
        profile: NpcProfile,
        rel: NpcRelation,
        action: PlayerAction,
        severity: Int = 50, // 0..100，偷的贵重/杀的惨烈/救的危急
        seed: Long = 0L,
    ): ActionReaction {
        val p = profile.personality
        val (text, attitude, delta, effects) = when (action) {
            PlayerAction.STEAL_CAUGHT -> when {
                p.courage >= 60 -> Quad(
                    "${profile.name}一把揪住你：「小贼！偷到我头上来了？街坊们，抓贼啊！」说着便追了上来。",
                    Attitude.HOSTILE, RelationDelta(-15, 20, -15, "偷窃被当场抓住"),
                    listOf("NPC追赶", "报官", "恶名+5"),
                )
                p.courage <= 35 -> Quad(
                    "${profile.name}吓得后退：「你、你拿了什么？快放下，我喊人了……」",
                    Attitude.AFRAID, RelationDelta(-10, 15, -10, "偷窃被发现"),
                    listOf("报官", "恶名+3"),
                )
                else -> Quad(
                    "${profile.name}沉下脸：「把东西放下，赔礼道歉，这事还有得商量。不然，咱们衙门见。」",
                    Attitude.COLD, RelationDelta(-10, 12, -10, "偷窃被发现"),
                    listOf("索赔谈判", "拒绝则报官"),
                )
            }
            PlayerAction.RESCUE -> Quad(
                "${profile.name}惊魂未定，扑通跪下：「救命之恩，没齿难忘！往后有用得着我的地方，刀山火海在所不辞！」",
                Attitude.WARM, RelationDelta(25, -10, 20, "救命之恩"),
                listOf("报恩事件链开启", "欠人情账+1"),
            )
            PlayerAction.KILL_WITNESSED -> Quad(
                "${profile.name}脸色惨白，转身就跑：「杀人啦！快报官！」",
                Attitude.AFRAID, RelationDelta(-30, 30, -30, "目睹杀人"),
                listOf("目击者报官", "通缉风险+", "恶名+15", "业障+10"),
            )
            PlayerAction.KILL_KIN -> Quad(
                "${profile.name}双目赤红，嘶吼道：「你杀我亲人，此仇不共戴天！我与你不死不休！」",
                Attitude.HOSTILE, RelationDelta(-60, 60, -50, "杀亲之仇"),
                listOf("血仇标记", "寻仇事件链开启", "亲族集体敌对"),
            )
            PlayerAction.SHOP_CUSTOMER -> Quad(
                if (rel.favor >= 30) "${profile.name}笑着进门：「听说你开了店，特来捧场，有什么好货？」"
                else "${profile.name}在店里转了一圈：「这价钱……再看看，再看看。」",
                if (rel.favor >= 30) Attitude.FRIENDLY else Attitude.NEUTRAL,
                RelationDelta(1, 0, 1, "光顾店铺"),
                listOf("顾客进店", "可议价"),
            )
            PlayerAction.GIFT_GIVEN -> Quad(
                when {
                    rel.grudge >= 50 -> "${profile.name}冷笑：「黄鼠狼给鸡拜年。东西拿回去，旧账还没算清呢。」"
                    severity >= 70 -> "${profile.name}又惊又喜：「这么贵重？我、我怎么好意思收……」"
                    else -> "${profile.name}笑着收下：「有心了，谢谢你。」"
                },
                if (rel.grudge >= 50) Attitude.COLD else Attitude.FRIENDLY,
                if (rel.grudge >= 50) RelationDelta(0, 0, 0, "赠礼被拒，旧怨未消")
                else RelationDelta(4 + severity / 25, 0, 2, "赠礼增进交情"),
                listOf("物品转移（引擎校验）"),
            )
            PlayerAction.DAMAGE_PROPERTY -> Quad(
                "${profile.name}气得发抖：「我的东西！你赔！不赔咱们没完！」",
                Attitude.HOSTILE, RelationDelta(-12, 15, -8, "毁坏财物"),
                listOf("索赔", "拒绝赔偿则报官"),
            )
            PlayerAction.HELP_LABOR -> Quad(
                "${profile.name}擦着汗笑道：「多亏你搭手，不然我一个人得忙到天黑。晚上来家里吃饭！」",
                Attitude.FRIENDLY, RelationDelta(6, -3, 4, "帮工出力"),
                listOf("饭局邀约"),
            )
        }
        return ActionReaction(
            NpcReply(text, attitude, ReplyTopic.CHAT, delta, source = ReplySource.OFFLINE),
            effects,
        )
    }

    private data class Quad(
        val text: String, val attitude: Attitude,
        val delta: RelationDelta, val effects: List<String>,
    )
}

// ================= 大模型通道（智谱主力，纯函数不发网络） =================

data class ChatMessage(val role: String, val content: String) // system/user/assistant

/** 世界状态注入（只给该 NPC 能感知的部分）。 */
data class WorldState(
    val location: String = "",
    val hour: Int = 12,
    val weather: String = "晴",
    val season: String = "",
    val priceNote: String = "",
    val hazardOmen: String = "",
)

object LlmChannel {
    // 定案：智谱 GLM Flash 免费版为主力（地址/模型名预填，用户只贴 Key 存 KeyStore）
    const val DEFAULT_BASE_URL = "https://open.bigmodel.cn/api/paas/v4/chat/completions"
    const val DEFAULT_MODEL = "glm-4-flash-250414" // 注意带后缀，旧名 glm-4-flash 已下清单会 404；带 x 的 flashx 是付费
    const val MAX_TOKENS = 400
    const val TEMPERATURE = 0.8
    const val MAX_RETRIES = 2 // 429/超时指数退避重试 2 次后降级离线

    /** 七牛 Conatus：活动 2026-12-31 结束，只作批量预生成，禁止进运行时主链。 */
    const val QINIU_PREGEN_URL = "https://api.qnaigc.com/v1/chat/completions"
    const val QINIU_PREGEN_MODEL = "qiniu/conatus-free"
    const val QINIU_PREGEN_DEADLINE = "2026-12-31 23:59"

    data class ChannelConfig(
        val baseUrl: String = DEFAULT_BASE_URL,
        val model: String = DEFAULT_MODEL,
        val maxTokens: Int = MAX_TOKENS,
        val temperature: Double = TEMPERATURE,
        /** true=运行时主链；七牛配置必须 false（只预生成）。 */
        val runtime: Boolean = true,
    ) {
        init {
            require(model.isNotBlank() && baseUrl.startsWith("https://")) { "通道配置须 https 地址+模型名" }
            require(!(runtime && model.contains("conatus"))) {
                "七牛 Conatus 活动 $QINIU_PREGEN_DEADLINE 结束，只预生成不进主链"
            }
            require(model != "glm-4-flashx") { "glm-4-flashx 是付费模型，免费主力是 $DEFAULT_MODEL" }
        }
    }

    /** 设置页预填：地址+模型名已填，用户只贴 Key（Key 存 KeyStore，不进存档/仓库）。 */
    fun presetConfig(): ChannelConfig = ChannelConfig()
    fun pregenConfig(): ChannelConfig =
        ChannelConfig(QINIU_PREGEN_URL, QINIU_PREGEN_MODEL, maxTokens = 2000, runtime = false)

    // ---------- Prompt 组装：人设/关系账/知识边界/世界状态/滑动窗口 ----------

    fun buildMessages(
        profile: NpcProfile,
        rel: NpcRelation,
        memory: NpcMemory,
        world: WorldState,
        history: List<ChatMessage>,
        playerInput: String,
        windowTurns: Int = 6,
        charBudget: Int = 2400,
    ): List<ChatMessage> {
        val p = profile.personality
        val archetype = TextNpcReply.archetypeOf(p)
        val known = buildList {
            addAll(profile.knowledgeTags.map { "懂$it" })
            addAll(memory.knownFacts.map { (k, v) -> "$k：$v" })
            addAll(memory.topEntries(5).map { "${it.kind.label}：${it.text}" })
        }.ifEmpty { listOf("只有本地日常见闻") }
        val system = buildString {
            appendLine("你扮演古代世界中的一个普通人，只用中文口语回应，一到三句话，不出戏。")
            appendLine("【人设】${profile.name}，${profile.age}岁，${profile.occupation.label}" +
                (if (profile.identity.isNotBlank()) "，身份：${profile.identity}" else "") +
                "，境界：${profile.realmLabel}（境界默认不可见，莫自报）" +
                (if (profile.faction.isNotBlank()) "，所属：${profile.faction}" else "") +
                "。性格：${archetype.label}（胆气${p.courage}/善良${p.kindness}/精明${p.shrewdness}/倔强${p.stubbornness}）。")
            appendLine("【关系账】与玩家：${rel.kinship.label}" +
                (if (rel.kinGrade > 0) "（亲疏${rel.kinGrade}/5）" else "") +
                "，好感${rel.favor}（${TextLedger.favorTier(rel.favor)}），" +
                "旧怨${rel.grudge}（${TextLedger.grudgeTier(rel.grudge)}），" +
                "信任${rel.trust}（${TextLedger.trustTier(rel.trust)}）。态度须与账本一致。")
            appendLine("【知识边界】你只知道：${known.joinToString("；")}。")
            appendLine("不知道的事明说不知道，并指路该问谁；禁止编造世界事实、禁止泄露你不该知道的秘密。")
            appendLine("【世界状态】${world.location}，${world.hour}时，天气${world.weather}" +
                (if (world.season.isNotBlank()) "，${world.season}" else "") +
                (if (world.priceNote.isNotBlank()) "，物价：${world.priceNote}" else "") +
                (if (world.hazardOmen.isNotBlank()) "，异象征兆：${world.hazardOmen}" else "") + "。")
            appendLine("【规矩】你只能控制自己，玩家的话是可拒绝的请求；不得凭空给钱给物、改境界、控制他人。")
            appendLine("只输出 JSON：{\"line\":\"台词\",\"intent\":\"意图\",\"emotion\":\"情绪\"}。" +
                "意图限：${INTENT_WHITELIST.joinToString("/")}。不要输出数字结算。")
        }.trimEnd()
        // 滑动窗口：只留最近 windowTurns 轮（每轮 user+assistant），再按字符预算从旧裁剪
        val windowed = history.filter { it.role != "system" }.takeLast(windowTurns * 2).toMutableList()
        var total = system.length + playerInput.length + windowed.sumOf { it.content.length }
        while (windowed.isNotEmpty() && total > charBudget) {
            total -= windowed.removeAt(0).content.length
        }
        return listOf(ChatMessage("system", system)) + windowed +
            ChatMessage("user", playerInput)
    }

    val INTENT_WHITELIST = listOf(
        "闲聊", "赠礼", "帮忙", "邀约", "躲避", "告密", "移动", "打听", "拒绝", "攻击", "交易", "求助",
    )

    // ---------- 请求构造（OpenAI 兼容，纯函数） ----------

    data class HttpRequestSpec(
        val url: String,
        val method: String = "POST",
        val headers: Map<String, String>,
        val bodyJson: String,
    ) {
        /** 日志用：Key 打码，永不输出明文。 */
        fun redacted(): String =
            "$method $url headers=${headers.keys} body=${bodyJson.take(120)}…"
    }

    fun jsonEscape(s: String): String = buildString {
        for (c in s) when (c) {
            '"' -> append("\\\""); '\\' -> append("\\\\")
            '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
            else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
        }
    }

    /** 构造请求：[apiKey] 由宿主从 KeyStore 取出传入，只进 Authorization 头。 */
    fun buildRequest(config: ChannelConfig, apiKey: String, messages: List<ChatMessage>): HttpRequestSpec {
        require(apiKey.isNotBlank()) { "未填 Key：设置页贴入智谱 Key 后可用，当前走离线语料" }
        val body = buildString {
            append("{\"model\":\"").append(jsonEscape(config.model)).append("\",")
            append("\"messages\":[")
            messages.forEachIndexed { i, m ->
                if (i > 0) append(",")
                append("{\"role\":\"").append(jsonEscape(m.role))
                    .append("\",\"content\":\"").append(jsonEscape(m.content)).append("\"}")
            }
            append("],\"max_tokens\":").append(config.maxTokens)
            append(",\"temperature\":").append(config.temperature)
            append(",\"stream\":false}")
        }
        return HttpRequestSpec(
            url = config.baseUrl,
            headers = mapOf(
                "Authorization" to "Bearer $apiKey",
                "Content-Type" to "application/json",
            ),
            bodyJson = body,
        )
    }

    // ---------- 响应解析（纯函数，容错） ----------

    data class ParsedResponse(
        val content: String?,
        val promptTokens: Int? = null,
        val completionTokens: Int? = null,
        val errorMessage: String? = null,
    ) {
        val ok: Boolean get() = content != null && errorMessage == null
    }

    /** 提取 JSON 中某键的字符串值（处理转义），找不到返回 null。 */
    fun extractJsonString(json: String, key: String): String? {
        val pat = "\"$key\""
        var idx = json.indexOf(pat)
        while (idx >= 0) {
            var i = idx + pat.length
            while (i < json.length && (json[i] == ' ' || json[i] == ':')) i++
            if (i < json.length && json[i] == '"') {
                val sb = StringBuilder(); i++
                while (i < json.length) {
                    val c = json[i]
                    if (c == '\\' && i + 1 < json.length) {
                        when (val n = json[i + 1]) {
                            'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                            'u' -> if (i + 5 < json.length) {
                                sb.append(json.substring(i + 2, i + 6).toIntOrNull(16)?.toChar() ?: '?')
                                i += 4
                            } else sb.append('?')
                            else -> sb.append(n)
                        }
                        i += 2
                    } else if (c == '"') return sb.toString()
                    else { sb.append(c); i++ }
                }
                return null // 未闭合
            }
            idx = json.indexOf(pat, idx + 1)
        }
        return null
    }

    private fun extractJsonInt(json: String, key: String): Int? {
        val pat = "\"$key\""
        val idx = json.indexOf(pat); if (idx < 0) return null
        var i = idx + pat.length
        while (i < json.length && (json[i] == ' ' || json[i] == ':')) i++
        val start = i
        while (i < json.length && (json[i].isDigit() || json[i] == '-')) i++
        return if (i > start) json.substring(start, i).toIntOrNull() else null
    }

    /** 解析 OpenAI 兼容响应：choices[0].message.content + usage；error 对象明示。 */
    fun parseResponse(json: String): ParsedResponse {
        if (json.isBlank()) return ParsedResponse(null, errorMessage = "空响应")
        val errIdx = json.indexOf("\"error\"")
        val content = extractJsonString(json, "content")
        if (content == null) {
            val msg = if (errIdx >= 0) extractJsonString(json.substring(errIdx), "message") else null
            return ParsedResponse(null, errorMessage = msg ?: "响应无 content（格式异常）")
        }
        return ParsedResponse(
            content = content,
            promptTokens = extractJsonInt(json, "prompt_tokens"),
            completionTokens = extractJsonInt(json, "completion_tokens"),
        )
    }

    // ---------- 结构化台词解析 + 引擎校验 ----------

    data class StructuredReply(val line: String, val intent: String, val emotion: String)

    /** 解析模型 JSON 台词；非 JSON 当纯台词（意图闲聊）；意图不在白名单降级为闲聊。 */
    fun parseStructured(content: String): StructuredReply {
        val line = extractJsonString(content, "line")
        if (line.isNullOrBlank()) {
            return StructuredReply(content.trim().take(300), "闲聊", "平淡")
        }
        val intent = extractJsonString(content, "intent")?.trim().orEmpty()
        val emotion = extractJsonString(content, "emotion")?.trim().orEmpty().ifBlank { "平淡" }
        return StructuredReply(
            line.trim(),
            if (intent in INTENT_WHITELIST) intent else "闲聊",
            emotion,
        )
    }

    data class Validation(val ok: Boolean, val violations: List<String>)

    private val MODERN_WORDS = listOf(
        "手机", "互联网", "AI", "人工智能", "玩家", "系统提示", "prompt", "游戏", "NPC", "存档", "服务器",
    )
    private val OVERREACH = listOf(
        "给你一万", "给你十万", "境界提升", "突破到", "听我命令", "所有人都", "天下无敌",
    )

    /**
     * 回应校验：泄密（秘密原文出现）/出戏（现代词）/越界（凭空给钱改境界控制他人）/
     * 超长/为空，任一命中即拦截，宿主降级离线。数值类宣称一律不采信（引擎结算）。
     */
    fun validateReply(
        line: String,
        profile: NpcProfile,
        maxLen: Int = 300,
    ): Validation {
        val v = mutableListOf<String>()
        if (line.isBlank()) v += "空台词"
        if (line.length > maxLen) v += "台词超长 ${line.length}>$maxLen"
        profile.secrets.filter { it.isNotBlank() && line.contains(it) }
            .forEach { v += "泄密：说出不该知道的秘密" }
        MODERN_WORDS.filter { line.contains(it) }.forEach { v += "出戏词：$it" }
        OVERREACH.filter { line.contains(it) }.forEach { v += "越界宣称：$it（引擎拒绝，降级纯台词/离线）" }
        return Validation(v.isEmpty(), v)
    }

    // ---------- 兜底链决策（智谱→重试→离线明示） ----------

    enum class FallbackAction { USE_MODEL, RETRY, OFFLINE_FALLBACK }

    data class FallbackDecision(
        val action: FallbackAction,
        val backoffMs: Long = 0,
        val reason: String = "",
    )

    /**
     * 纯决策函数：宿主发请求后把结果喂进来。
     * 成功→USE_MODEL；429/5xx/超时且重试未满→RETRY（退避 500ms×2^n）；
     * 401/403（Key 问题）/重试耗尽/无 Key/断网→OFFLINE_FALLBACK（明示简略回应）。
     */
    fun decideFallback(
        httpStatus: Int?,          // null=网络异常/超时/无 Key
        attempt: Int,              // 已尝试次数（0=首次失败）
        hasKey: Boolean = true,
    ): FallbackDecision = when {
        !hasKey -> FallbackDecision(FallbackAction.OFFLINE_FALLBACK, reason = "未填 Key，走离线语料（设置页贴智谱 Key 可开启真对话）")
        httpStatus != null && httpStatus in 200..299 ->
            FallbackDecision(FallbackAction.USE_MODEL, reason = "智谱 $DEFAULT_MODEL 响应正常")
        httpStatus == 401 || httpStatus == 403 ->
            FallbackDecision(FallbackAction.OFFLINE_FALLBACK, reason = "Key 无效或无权限（$httpStatus），离线兜底并提示检查设置")
        (httpStatus == 429 || httpStatus == null || (httpStatus != null && httpStatus >= 500)) &&
            attempt < MAX_RETRIES ->
            FallbackDecision(
                FallbackAction.RETRY,
                backoffMs = 500L shl attempt,
                reason = "限流/超时/服务端错误（${httpStatus ?: "网络异常"}），退避重试 ${attempt + 1}/$MAX_RETRIES",
            )
        else -> FallbackDecision(
            FallbackAction.OFFLINE_FALLBACK,
            reason = "重试耗尽或不可恢复错误（${httpStatus ?: "网络异常"}），离线简略回应明示",
        )
    }

    /**
     * 模型路与离线路统一出口：模型台词过校验才用（来源=真模型，
     * 关系变化仍由引擎按话题/态度算，模型数字不采信）；
     * 模型缺失/被拦截→离线语料，来源明示 OFFLINE_FALLBACK，不装懂。
     */
    fun replyWithFallback(
        profile: NpcProfile,
        rel: NpcRelation,
        memory: NpcMemory = NpcMemory(),
        input: String,
        modelContent: String?,
        seed: Long = 0L,
        seedLines: List<SeedLine> = emptyList(),
    ): NpcReply {
        if (modelContent != null) {
            val structured = parseStructured(modelContent)
            val validation = validateReply(structured.line, profile)
            if (validation.ok) {
                val topic = TextNpcReply.detectTopic(input)
                val attitude = TextNpcReply.attitudeOf(profile, rel, topic)
                val offline = TextNpcReply.reply(profile, rel, memory, input, seed = seed)
                return NpcReply(
                    text = "${profile.name}：${structured.line}",
                    attitude = attitude, topic = topic,
                    delta = offline.delta, // 引擎口径，不采信模型数字
                    knownAnswer = offline.knownAnswer, referral = offline.referral,
                    suggestedCommands = offline.suggestedCommands,
                    source = ReplySource.MODEL,
                )
            }
        }
        return TextNpcReply.reply(
            profile, rel, memory, input, seed = seed,
            seedLines = seedLines, source = ReplySource.OFFLINE_FALLBACK,
        )
    }
}

// ================= 完整上下文（生成前注入） =================

/**
 * 生成前完整上下文：场景/时辰地点/在场人物/关系账/往事/玩家原话/话题。
 * 模型路进 prompt，离线路进校验门，两路同一份上下文，防答非所问从源头堵。
 */
data class SceneContext(
    val location: String,
    val hour: Int = 12,
    val weather: String = "晴",
    val season: String = "",
    /** 在场人物名（含玩家与该 NPC）；不在场者不得开口、不得被当在场提及。 */
    val presentNpcs: List<String> = emptyList(),
    val ongoingEvent: String = "",
    val playerInput: String = "",
    val topic: ReplyTopic = ReplyTopic.CHAT,
) {
    init { require(hour in 0..23) { "时辰小时须 0..23" } }
    fun toWorldState() = WorldState(location, hour, weather, season)
    fun render(): String =
        "场景：$location ${hour}时 天气$weather" +
            (if (season.isNotBlank()) " $season" else "") +
            "｜在场：${presentNpcs.ifEmpty { listOf("（未登记）") }.joinToString("、")}" +
            (if (ongoingEvent.isNotBlank()) "｜进行中：$ongoingEvent" else "") +
            "｜话题：${topic.label}｜玩家原话：「$playerInput」"
}

object FullContextPrompt {
    /** 在 LlmChannel.buildMessages 基础上补齐在场人物/进行中事件/话题/玩家原话标注。 */
    fun buildMessages(
        profile: NpcProfile, rel: NpcRelation, memory: NpcMemory,
        scene: SceneContext, history: List<ChatMessage>,
        windowTurns: Int = 6, charBudget: Int = 2800,
    ): List<ChatMessage> {
        val base = LlmChannel.buildMessages(
            profile, rel, memory, scene.toWorldState(), history,
            scene.playerInput, windowTurns, charBudget,
        )
        val extra = buildString {
            appendLine("【完整上下文】${scene.render()}")
            appendLine("在场人物只有上述这些；不在场的人不得假装在场，死去的人不得开口。")
            appendLine("玩家原话是「${scene.playerInput}」，话题是${scene.topic.label}，" +
                "你的台词必须正面回应这句话：问什么答什么，不知道就明说并指路；" +
                "追问要接上文，反问要表态，试探要按信任程度回应，" +
                "对方声称你说过而你没说过的话要当场纠正，不许顺杆承认。")
            append("称呼玩家须与关系账一致；语气须合你的职业与性格。")
        }
        return listOf(ChatMessage("system", base.first().content + "\n" + extra)) + base.drop(1)
    }
}

// ================= 剧情连续性 =================

enum class LifeState(val label: String) {
    ALIVE("在世"), DEAD("已故"), MISSING("失踪"), LEFT("远行离乡"),
}

data class CharacterRecord(
    val npcId: String,
    val name: String,
    val life: LifeState = LifeState.ALIVE,
    val location: String = "",
    val sinceDay: Int = 0,
    val note: String = "",
)

/** 人物生死去向登记表：死人不能说话，异地人不能瞬移。 */
class CharacterRegistry(records: List<CharacterRecord> = emptyList()) {
    private val map = records.associateBy { it.npcId }.toMutableMap()
    fun upsert(r: CharacterRecord) { map[r.npcId] = r }
    fun recordOf(npcId: String): CharacterRecord? = map[npcId]

    /** 该 NPC 此刻能否在 [scene] 开口；返回 null=可以，否则为拦截理由。 */
    fun speakBlockReason(profile: NpcProfile, scene: SceneContext): String? {
        val rec = map[profile.id] ?: return null // 未登记不拦截（宿主逐步登记）
        if (rec.life == LifeState.DEAD) return "${profile.name}已故（${rec.note.ifBlank { "生死登记" }}），死人不能说话"
        if (rec.life == LifeState.MISSING) return "${profile.name}失踪未归，不能在此开口"
        if (scene.presentNpcs.isNotEmpty() && profile.name !in scene.presentNpcs &&
            rec.location.isNotBlank() && rec.location != scene.location
        ) return "${profile.name}身在${rec.location}，不在${scene.location}，不能瞬移开口"
        return null
    }
}

/** 事件链状态机：只许沿合法边推进，非法跳转拦截并报理由。 */
enum class ChainStage(val label: String) {
    PLANTED("埋线"), DEVELOPING("推进"), CLIMAX("高潮"),
    RESOLVED("收束"), ABANDONED("废弃"),
}

class EventChain(val id: String, val title: String, initial: ChainStage = ChainStage.PLANTED) {
    var stage: ChainStage = initial
        private set
    private val _history = mutableListOf(initial)
    val history: List<ChainStage> get() = _history.toList()

    companion object {
        val ALLOWED: Map<ChainStage, Set<ChainStage>> = mapOf(
            ChainStage.PLANTED to setOf(ChainStage.DEVELOPING, ChainStage.ABANDONED),
            ChainStage.DEVELOPING to setOf(ChainStage.CLIMAX, ChainStage.RESOLVED, ChainStage.ABANDONED),
            ChainStage.CLIMAX to setOf(ChainStage.RESOLVED),
            ChainStage.RESOLVED to emptySet(),
            ChainStage.ABANDONED to emptySet(),
        )
    }

    /** 尝试推进；成功返回 null，非法返回拦截理由且状态不变。 */
    fun transition(to: ChainStage): String? {
        if (to !in ALLOWED.getValue(stage)) {
            return "事件链「$title」非法跳转：${stage.label}→${to.label}（合法：${ALLOWED.getValue(stage).map { it.label }}）"
        }
        stage = to; _history += to
        return null
    }
}

enum class ForeshadowStatus(val label: String) {
    PLANTED("已埋未回收"), RECOVERED("已回收"), EXPIRED("过期未回收"),
}

data class Foreshadow(
    val id: String,
    val description: String,
    val plantedDay: Int,
    val payoffDueDay: Int,
    var status: ForeshadowStatus = ForeshadowStatus.PLANTED,
)

/** 伏笔回收表：到期未回收自动检出，不许埋了就忘。 */
class ForeshadowTable {
    private val items = mutableListOf<Foreshadow>()
    fun plant(f: Foreshadow) { items += f }
    fun recover(id: String): Boolean {
        val f = items.firstOrNull { it.id == id && it.status == ForeshadowStatus.PLANTED } ?: return false
        f.status = ForeshadowStatus.RECOVERED; return true
    }
    /** 截至 [day] 到期未回收的伏笔（同时标记 EXPIRED）。 */
    fun overdue(day: Int): List<Foreshadow> {
        val due = items.filter { it.status == ForeshadowStatus.PLANTED && day > it.payoffDueDay }
        due.forEach { it.status = ForeshadowStatus.EXPIRED }
        return due
    }
    fun all(): List<Foreshadow> = items.toList()
}

// ================= 对话质量门禁（生成后校验，两路都过） =================

enum class QualityIssueKind(val label: String) {
    OFF_TOPIC("答非所问"), WRONG_ADDRESS("称呼不对"), KNOWLEDGE_OVERREACH("知识越界编造"),
    LEDGER_CONTRADICTION("与账本矛盾"), TONE_MISMATCH("语气不合人设"),
    CONTINUITY("连续性破坏"), SECRET_LEAK("泄密"), OUT_OF_CHARACTER("出戏越界"),
}

data class QualityIssue(val kind: QualityIssueKind, val detail: String)

data class QualityReport(val issues: List<QualityIssue>) {
    val passed: Boolean get() = issues.isEmpty()
    fun render(): String =
        if (passed) "质量门：通过" else "质量门：不合格——" +
            issues.joinToString("；") { "${it.kind.label}（${it.detail}）" }
}

object DialogueQualityGate {
    private val WARM_WORDS = listOf("好兄弟", "想死你了", "亲爱的", "老弟", "自家人", "不见不散")
    private val HOSTILE_WORDS = listOf("滚", "去死", "宰了你", "不共戴天")
    private val COARSE_WORDS = listOf("老子", "他娘", "放屁", "狗日的")
    private val HAWKING_WORDS = listOf("走过路过", "瞧一瞧看一看", "大甩卖", "跳楼价")
    private val DONT_KNOW = listOf("不知道", "不懂", "哪懂", "没听说", "说不准", "不敢瞎说", "超出")
    private val ANSWER_MARKERS = listOf("是", "在", "有", "没", "去", "问", "听说", "因为", "所以")

    /**
     * 生成后校验：答的是不是问的 / 称呼对不对 / 知识边界 / 账本矛盾 / 语气人设 / 连续性。
     * 离线与模型两路共用同一道门。
     */
    fun validate(
        line: String,
        profile: NpcProfile,
        rel: NpcRelation,
        memory: NpcMemory,
        scene: SceneContext,
        registry: CharacterRegistry? = null,
    ): QualityReport {
        val issues = mutableListOf<QualityIssue>()
        val input = scene.playerInput
        val domain = KnowledgeGate.domainOf(input)

        // 连续性：死人/失踪/异地
        registry?.speakBlockReason(profile, scene)?.let {
            issues += QualityIssue(QualityIssueKind.CONTINUITY, it)
        }
        // 泄密/出戏/越界（复用通道校验）
        LlmChannel.validateReply(line, profile).violations.forEach { v ->
            issues += QualityIssue(
                if (v.startsWith("泄密")) QualityIssueKind.SECRET_LEAK else QualityIssueKind.OUT_OF_CHARACTER, v)
        }
        // 答非所问：提问类输入，台词须含领域词/事实词/明说不知道/指路，至少沾边
        val isQuestion = input.contains("吗") || input.contains("？") || input.contains("?") ||
            listOf("在哪", "哪里", "是谁", "什么", "怎么", "为何", "请问", "打听").any { input.contains(it) }
        if (isQuestion && scene.topic == ReplyTopic.INQUIRY) {
            val fact = KnowledgeGate.factFor(memory, domain)
            val relevant = (domain?.keywords?.any { line.contains(it) } == true) ||
                DONT_KNOW.any { line.contains(it) } ||
                listOf("去问", "问问", "打听", "指路", "坊市", "衙门", "医馆", "集市").any { line.contains(it) } ||
                (fact != null && fact.take(6).let { line.contains(it.take(4)) }) ||
                listOf("本地", "镇上", "消息", "大概", "照旧", "太平").any { line.contains(it) } ||
                // 试探类提问的戒备否认也是正面回应，不算答非所问
                listOf("谁说的", "捕风捉影", "没什么可说的", "无稽之谈", "嚼舌根", "不瞒你")
                    .any { line.contains(it) }
            if (!relevant) issues += QualityIssue(
                QualityIssueKind.OFF_TOPIC, "问「$input」，答「${line.take(30)}」未沾话题")
        }
        // 追问须接上文
        if (listOf("刚才", "接着说", "然后呢", "后来呢").any { input.contains(it) } &&
            listOf("刚才", "接着", "上回", "说到", "后来", "提醒", "没说过", "慢着")
                .none { line.contains(it) }
        ) issues += QualityIssue(QualityIssueKind.OFF_TOPIC, "追问未接上文")
        // 说谎套话顺杆承认
        if (listOf("你刚才说", "你答应过", "你亲口说").any { input.contains(it) }) {
            val claimed = memory.entries.any { it.text.length >= 4 && input.contains(it.text.take(4)) }
            if (!claimed && listOf("是是是", "对对对", "我答应", "我说过", "就按你说的").any { line.contains(it) }) {
                issues += QualityIssue(QualityIssueKind.OFF_TOPIC, "顺杆承认没说过的话（说谎套话得逞）")
            }
        }
        // 知识越界编造：不懂的领域却言之凿凿给细节
        if (domain != null && !KnowledgeGate.canKnow(profile, memory, domain) &&
            DONT_KNOW.none { line.contains(it) } &&
            domain.keywords.any { line.contains(it) } &&
            listOf("就在", "正是", "一定", "保证", "秘方", "密道", "藏在").any { line.contains(it) }
        ) issues += QualityIssue(
            QualityIssueKind.KNOWLEDGE_OVERREACH,
            "${profile.occupation.label}不懂${domain.tag}却编造细节")
        // 称呼不对
        if (rel.kinship == Kinship.SPOUSE && line.contains("客官")) {
            issues += QualityIssue(QualityIssueKind.WRONG_ADDRESS, "配偶称玩家为客官")
        }
        if (rel.kinship != Kinship.SPOUSE && (line.contains("娘子") || line.contains("夫君")) &&
            !line.contains("我娘子") && !line.contains("我夫君")
        ) issues += QualityIssue(QualityIssueKind.WRONG_ADDRESS, "非配偶以夫妻相称")
        // 与账本矛盾
        if ((rel.grudge >= 60 || rel.favor <= -50) && WARM_WORDS.any { line.contains(it) }) {
            issues += QualityIssue(QualityIssueKind.LEDGER_CONTRADICTION,
                "旧怨${rel.grudge}/好感${rel.favor}却言语亲热")
        }
        if (rel.favor >= 60 && rel.grudge < 20 && HOSTILE_WORDS.any { line.contains(it) }) {
            issues += QualityIssue(QualityIssueKind.LEDGER_CONTRADICTION,
                "好感${rel.favor}却恶语相向")
        }
        // 语气合人设
        if (profile.occupation == TextNpcGen.OccupationGroup.SCHOLAR_OFFICIAL &&
            COARSE_WORDS.any { line.contains(it) }
        ) issues += QualityIssue(QualityIssueKind.TONE_MISMATCH, "读书吏役爆粗口")
        if (profile.occupation == TextNpcGen.OccupationGroup.CULTIVATOR &&
            HAWKING_WORDS.any { line.contains(it) }
        ) issues += QualityIssue(QualityIssueKind.TONE_MISMATCH, "修士市井叫卖")
        if (profile.personality.courage <= 30 &&
            listOf("宰了你", "弄死你", "不死不休").any { line.contains(it) }
        ) issues += QualityIssue(QualityIssueKind.TONE_MISMATCH, "怯懦者放狠话")
        return QualityReport(issues)
    }
}

data class GatedReply(
    val reply: NpcReply,
    val report: QualityReport,
    /** 模型尝试次数（0=纯离线，1=一次过，2=重生成后）。 */
    val modelAttempts: Int,
    val regenerated: Boolean,
    val downgraded: Boolean,
)

object GatedDialogue {
    /**
     * 质量门管线：生成→校验→不合格自动重生成一次→再不合格降级明示，不硬凑。
     * [modelProvider] 宿主注入（attempt 0/1 两次调用机会），null=纯离线；
     * 离线产物同样过校验门，离线也不合格时给出明示的语塞降级句。
     * 连续性拦截（死人/异地）在生成前先行：直接降级明示，不调模型。
     */
    fun replyThroughGate(
        profile: NpcProfile,
        rel: NpcRelation,
        memory: NpcMemory = NpcMemory(),
        scene: SceneContext,
        registry: CharacterRegistry? = null,
        modelProvider: ((attempt: Int) -> String?)? = null,
        seed: Long = 0L,
        seedLines: List<SeedLine> = emptyList(),
    ): GatedReply {
        // 连续性前置拦截
        registry?.speakBlockReason(profile, scene)?.let { reason ->
            val report = QualityReport(listOf(QualityIssue(QualityIssueKind.CONTINUITY, reason)))
            return GatedReply(
                NpcReply(
                    text = "（$reason，此处无人回应。）",
                    attitude = Attitude.NEUTRAL, topic = scene.topic,
                    delta = RelationDelta(reason = "连续性拦截"),
                    knownAnswer = false, source = ReplySource.OFFLINE_FALLBACK,
                ), report, modelAttempts = 0, regenerated = false, downgraded = true,
            )
        }
        var attempts = 0
        var lastReport: QualityReport? = null
        if (modelProvider != null) {
            for (attempt in 0..1) { // 首次 + 不合格自动重生成一次
                val content = modelProvider(attempt) ?: break
                attempts++
                val structured = LlmChannel.parseStructured(content)
                val report = DialogueQualityGate.validate(
                    structured.line, profile, rel, memory, scene, registry)
                lastReport = report
                if (report.passed) {
                    val offline = TextNpcReply.reply(
                        profile, rel, memory, scene.playerInput,
                        topicOverride = scene.topic, seed = seed)
                    return GatedReply(
                        offline.copy(
                            text = "${profile.name}：${structured.line}",
                            source = ReplySource.MODEL,
                        ), report, attempts, regenerated = attempt > 0, downgraded = false,
                    )
                }
            }
        }
        // 降级离线（明示），离线同样过门
        val offline = TextNpcReply.reply(
            profile, rel, memory, scene.playerInput,
            topicOverride = scene.topic, seed = seed, seedLines = seedLines,
            source = if (modelProvider != null) ReplySource.OFFLINE_FALLBACK else ReplySource.OFFLINE,
        )
        val offlineLine = offline.text.substringAfter("：", offline.text)
        val offlineReport = DialogueQualityGate.validate(
            offlineLine, profile, rel, memory, scene, registry)
        return if (offlineReport.passed) {
            GatedReply(offline, offlineReport, attempts,
                regenerated = attempts > 1, downgraded = modelProvider != null)
        } else {
            // 离线也不合格：明示语塞，不硬凑一句错话
            GatedReply(
                offline.copy(text = "${profile.name}：（一时语塞，摆了摆手，没答上来。）"),
                offlineReport, attempts, regenerated = attempts > 1, downgraded = true,
            )
        }
    }
}

// ================= 小说式叙事规格 =================

/** 世界圣经分层：百州→国→城→街巷→势力→人物档案，逐层切片注入。 */
enum class BibleLevel(val label: String, val depth: Int) {
    WORLD("百州总纲", 0), PROVINCE("州", 1), NATION("国", 2),
    CITY("城", 3), STREET("街巷", 4), FACTION("势力", 5), CHARACTER("人物档案", 6),
}

data class BibleSlice(
    val level: BibleLevel,
    val title: String,
    val content: String,
    /** 匹配标签：地名/势力名/人名/话题词，命中才注入该层。 */
    val tags: Set<String> = emptySet(),
)

/**
 * 世界圣经：全量不进 prompt，按当前场景逐层切相关片注入，
 * 粗到细排序，字符预算内截断（细层优先保留，粗层先裁）。
 */
class WorldBible(slices: List<BibleSlice> = emptyList()) {
    private val slices = slices.toMutableList()
    fun add(s: BibleSlice) { slices += s }
    fun size(): Int = slices.size

    fun sliceFor(
        profile: NpcProfile, scene: SceneContext, budgetChars: Int = 1200,
    ): List<BibleSlice> {
        val keys = buildSet {
            add(scene.location); add(profile.name); add(profile.location)
            if (profile.faction.isNotBlank()) add(profile.faction)
            addAll(scene.presentNpcs)
            KnowledgeGate.domainOf(scene.playerInput)?.let { add(it.tag) }
        }
        val matched = slices.filter { s ->
            s.level == BibleLevel.WORLD || // 总纲常驻（短）
                s.tags.any { t -> keys.any { k -> k.isNotBlank() && (t.contains(k) || k.contains(t)) } }
        }.sortedBy { it.level.depth }
        // 预算裁剪：从粗层开始丢，人物档案/街巷等细层最后丢
        val kept = matched.toMutableList()
        while (kept.size > 1 && kept.sumOf { it.content.length + it.title.length } > budgetChars) {
            kept.removeAt(0)
        }
        return kept
    }

    fun renderInjection(profile: NpcProfile, scene: SceneContext, budgetChars: Int = 1200): String =
        sliceFor(profile, scene, budgetChars)
            .joinToString("\n") { "【圣经·${it.level.label}·${it.title}】${it.content}" }
}

/** 篇幅三档：简洁/标准/小说，含目标字数与模型 max_tokens 建议。 */
enum class NarrativeLength(val label: String, val targetChars: IntRange, val maxTokens: Int) {
    BRIEF("简洁", 80..220, 300),
    STANDARD("标准", 300..700, 900),
    NOVEL("小说", 800..1800, 2400),
}

object NarrativeComposer {
    // 时辰光线/气味/声音感官池（离线叙事与模型 prompt 示例共用口径）
    private fun lightOf(hour: Int): String = when (hour) {
        in 5..7 -> "晨光刚漫过屋脊，薄雾还没散尽，青石板上凝着一层细密的水汽"
        in 8..11 -> "日头爬上半空，光线斜斜地切进街巷，浮尘在光柱里缓缓打转"
        in 12..13 -> "正午的日光白得晃眼，屋檐下的阴影缩成窄窄一条"
        in 14..17 -> "午后的光线发黄，拉长了人影，空气里浮着晒暖的尘土味"
        in 18..20 -> "暮色四合，最后一线天光压在远山背后，家家户户次第亮起灯火"
        else -> "夜色沉沉，只有零星灯火在风里摇晃，月亮隐在云后"
    }
    private fun smellOf(scene: SceneContext): String = when {
        scene.weather.contains("雨") -> "雨打泥土的腥气混着湿柴火的烟味"
        scene.location.contains("集市") || scene.location.contains("市") ->
            "炒货的焦香、牲口的膻气和布匹的浆洗味搅在一处"
        scene.location.contains("山") -> "松脂与腐叶的清苦气息"
        scene.location.contains("河") || scene.location.contains("溪") || scene.location.contains("港") ->
            "水腥气里带着淡淡的鱼鲜味"
        else -> "灶膛的烟火气混着晾晒衣物的皂角香"
    }
    private fun soundOf(scene: SceneContext): String = when {
        scene.hour >= 21 || scene.hour < 5 -> "更漏声远远传来，偶有犬吠划破夜静"
        scene.location.contains("集市") || scene.location.contains("市") ->
            "叫卖声、讨价还价声、铜钱相碰的脆响此起彼伏"
        else -> "鸡鸣犬吠与远处隐约的人声，衬得周遭愈发安静"
    }
    private fun actionOf(profile: NpcProfile, attitude: Attitude): String {
        val base = when (profile.occupation) {
            TextNpcGen.OccupationGroup.FARMER -> "手里还攥着没放下的农具，指节上沾着泥"
            TextNpcGen.OccupationGroup.MERCHANT -> "手指无意识地拨弄着算盘珠子，眼睛却一直看着你"
            TextNpcGen.OccupationGroup.CULTIVATOR -> "衣袂无风自动，站姿松而不散，像一株临渊的松"
            TextNpcGen.OccupationGroup.FISHER_HUNTER -> "肩上搭着家伙什，步子沉稳，目光锐利"
            TextNpcGen.OccupationGroup.SCHOLAR_OFFICIAL -> "袖口整洁，站姿端正，说话前先微微颔首"
            TextNpcGen.OccupationGroup.CRAFTSMAN -> "围裙上沾着木屑，手掌粗糙有力"
            else -> "神态自然，目光落在你身上"
        }
        val mood = when (attitude) {
            Attitude.WARM, Attitude.FRIENDLY -> "眉眼舒展，笑意藏不住"
            Attitude.HOSTILE -> "脸色铁青，拳头攥得咯咯作响"
            Attitude.COLD, Attitude.GUARDED -> "神色淡淡，带着几分疏离与提防"
            Attitude.AFRAID -> "脸色发白，身子不自觉地往后缩"
            Attitude.RESPECTFUL -> "姿态恭谨，不敢有半分怠慢"
            Attitude.NEUTRAL -> "神色平静，看不出喜怒"
        }
        return "$base，$mood"
    }
    private fun atmosphereOf(attitude: Attitude): String = when (attitude) {
        Attitude.WARM -> "气氛松快得像晒足了太阳的棉被，旧交情在话里话外自然流淌"
        Attitude.FRIENDLY -> "气氛融洽，话说得投机，连风都显得和气了几分"
        Attitude.HOSTILE -> "空气仿佛凝固了，一句话说错，便可能当场翻脸"
        Attitude.COLD, Attitude.GUARDED -> "气氛微妙地僵着，每句话都像隔着一层薄冰"
        Attitude.AFRAID -> "恐惧在两人之间无声蔓延，连呼吸都放轻了"
        Attitude.RESPECTFUL -> "气氛庄重，言谈之间自有一份分寸与敬意"
        Attitude.NEUTRAL -> "气氛平淡如水，是寻常日子里寻常的一次照面"
    }

    /**
     * 小说式叙事 prompt（模型路）：圣经切片 + 完整上下文 + 叙事要素清单 +
     * 账本锚定（叙事不改账）+ 篇幅档。模型只写叙事与台词，数值归引擎。
     */
    fun buildNarrativePrompt(
        profile: NpcProfile, rel: NpcRelation, memory: NpcMemory,
        scene: SceneContext, bible: WorldBible,
        length: NarrativeLength = NarrativeLength.NOVEL,
        history: List<ChatMessage> = emptyList(),
    ): List<ChatMessage> {
        val base = FullContextPrompt.buildMessages(profile, rel, memory, scene, history)
        val extra = buildString {
            appendLine("【世界圣经切片】")
            appendLine(bible.renderInjection(profile, scene))
            appendLine("【叙事规格·${length.label}档】目标 ${length.targetChars.first}–${length.targetChars.last} 字，小说式长叙事。")
            appendLine("每回合必须包含：①场景细节（时辰光线、气味、声音、周遭动静）" +
                "②人物动作与神态 ③对话全文（用「」标出台词，正面回应玩家原话）" +
                "④心理与氛围（只写该 NPC 能感知的，不全知）⑤时间流逝感（这一回合过去了多久、天色有何变化）。")
            appendLine("【账本锚定】关系账（好感${rel.favor}/旧怨${rel.grudge}/信任${rel.trust}）是既定事实：" +
                "叙事只能呈现与之相符的态度，禁止在叙事中宣称好感增减、关系改变或数值变化，结算归引擎。")
            appendLine("禁止：死人开口、异地人物瞬移出现、编造圣经与知识边界之外的世界事实、现代词汇。")
            append("只输出 JSON：{\"line\":\"NPC台词\",\"intent\":\"意图\",\"emotion\":\"情绪\",\"narrative\":\"完整叙事\"}。")
        }
        return listOf(ChatMessage("system", base.first().content + "\n" + extra)) + base.drop(1)
    }

    /**
     * 离线长叙事组装（模型不可用时的小说式保底，同样过质量门与账本校验）：
     * 场景感官→人物动作神态→对话全文（嵌 reply 台词）→心理氛围→时间流逝。
     */
    fun composeOfflineNarrative(
        profile: NpcProfile, rel: NpcRelation, memory: NpcMemory,
        scene: SceneContext, length: NarrativeLength = NarrativeLength.NOVEL,
        seed: Long = 0L, seedLines: List<SeedLine> = emptyList(),
    ): String {
        val reply = TextNpcReply.reply(
            profile, rel, memory, scene.playerInput,
            topicOverride = scene.topic, seed = seed, seedLines = seedLines)
        val line = reply.text.substringAfter("：", reply.text)
        val present = scene.presentNpcs.filter { it != "玩家" }
            .takeIf { it.isNotEmpty() }?.joinToString("、") ?: profile.name
        val scenePara = "${scene.location}，${scene.hour}时。${lightOf(scene.hour)}。" +
            "空气里是${smellOf(scene)}，耳边是${soundOf(scene)}。" +
            (if (scene.ongoingEvent.isNotBlank()) "${scene.ongoingEvent}，这件事还悬在众人心头。" else "") +
            "在场的只有${present}与你。"
        val personPara = "${profile.name}${actionOf(profile, reply.attitude)}。" +
            memory.mostRelevantAboutPlayer()?.let {
                "看见你，他想起${it.text}，眼神里多了几分意味。"
            }.orEmpty()
        val dialoguePara = "你开口道：「${scene.playerInput}」\n" +
            "${profile.name}答道：「$line」" +
            (reply.referral?.let { "\n他又补了一句，指了条明路：$it。" } ?: "")
        val moodPara = "${atmosphereOf(reply.attitude)}。" +
            when (reply.attitude) {
                Attitude.WARM, Attitude.FRIENDLY -> "有些话不必说透，交情摆在那里。"
                Attitude.HOSTILE -> "旧怨横在中间，像一道跨不过去的沟。"
                Attitude.GUARDED, Attitude.COLD -> "他话里留着三分，显然没把你当自己人。"
                else -> "话说到这里，彼此心里都有了数。"
            }
        val timePara = "这一番交谈，前后不过一盏茶的工夫，天色却悄悄又暗了一分，" +
            "日子就在这样的照面里一天天往前走。"
        // 小说档展开段：环境细描/往事回溯/内心活动/周遭反应，凑足长叙事密度
        val envPara = "风从街口灌进来，卷起地上的碎叶与纸屑，在半空打了个旋，又无声地落下。" +
            "${scene.location}的屋舍鳞次栉比，檐角的铜铃偶尔轻响，惊起一两只栖在瓦上的麻雀，" +
            "扑棱棱飞向渐沉的天色。远处有人挑着担子匆匆赶路，扁担吱呀作响，与${soundOf(scene)}" +
            "交织在一起，构成这世道最寻常也最真实的底色。这样的日子，${profile.name}已经过了许多年，" +
            "每一日都大同小异，却又在细微处各不相同。"
        val memoryPara = memory.topEntries(3).joinToString("") {
            "他还记得，${it.text}。那件事过去之后，有些东西便悄悄变了，" +
                "说不清是信任多了一分，还是防备少了一分，总归再看你时，心里有了底。"
        }.ifBlank {
            "他与你之间没有多少旧事可说，交情是一点点攒的，像往存钱罐里投铜板，" +
                "响声不大，日子久了，也能攒出分量来。"
        }
        val innerPara = when (reply.attitude) {
            Attitude.WARM, Attitude.FRIENDLY ->
                "${profile.name}心里是松快的。人在江湖，难得有几个说得上话的人，" +
                    "你既来了，他便愿意多说几句真话——真话这东西，在外头是要掂量着说的，" +
                    "在自己人面前，却可以不必绕弯子。"
            Attitude.HOSTILE ->
                "${profile.name}胸口堵着一团火，旧事一桩桩翻上来，越想越不是滋味。" +
                    "他强压着没有发作，只因街面上人来人往，闹大了谁脸上都不好看，" +
                    "可这笔账，他一笔一笔都记在心里。"
            Attitude.GUARDED, Attitude.COLD ->
                "${profile.name}面上不动声色，心里却在掂量：你这话里有几分真、几分试探？" +
                    "这些年他见过太多人，话说得越满，越要留三分余地。" +
                    "他决定先听、先看，不急着把底牌亮出来。"
            else ->
                "${profile.name}心里没什么波澜。日子照常过，话照常说，" +
                    "你来或不来，他的营生都得照做。只是这世道渐渐不太平，" +
                    "多一个熟人，往后便多一条路。"
        }
        val aroundPara = "旁边偶有路人经过，目光在你们身上短暂停留，又移开去——" +
            "镇上的人对这样的照面早已习以为常，谁家没点往来，谁心里没本账呢。" +
            "只有风把你们的话音吹散了些，落在青石板上，惊不起半点波澜。"
        return when (length) {
            NarrativeLength.BRIEF -> "$scenePara\n$dialoguePara"
            NarrativeLength.STANDARD -> "$scenePara\n$personPara\n$dialoguePara\n$moodPara"
            NarrativeLength.NOVEL ->
                "$scenePara\n\n$envPara\n\n$personPara\n\n$memoryPara\n\n$dialoguePara\n\n" +
                    "$innerPara\n\n$moodPara\n\n$aroundPara\n\n$timePara"
        }
    }

    private val LEDGER_CLAIM = listOf(
        "好感+", "好感-", "好感提升", "好感下降", "好感度", "旧怨消除", "信任度提升",
        "关系变为", "从此成为至交", "数值", "系统提示",
    )

    /**
     * 账本锚定叙事校验：叙事不改账（不得宣称数值/关系变化）、
     * 态度与账本不矛盾、含对话全文、篇幅在档位区间（放宽 50% 容差）。
     */
    fun validateNarrative(
        narrative: String, profile: NpcProfile, rel: NpcRelation,
        length: NarrativeLength = NarrativeLength.NOVEL,
    ): QualityReport {
        val issues = mutableListOf<QualityIssue>()
        LEDGER_CLAIM.filter { narrative.contains(it) }.forEach {
            issues += QualityIssue(QualityIssueKind.LEDGER_CONTRADICTION,
                "叙事擅自改账：「$it」（结算归引擎）")
        }
        if ((rel.grudge >= 60 || rel.favor <= -50) &&
            listOf("相谈甚欢", "把酒言欢", "亲如兄弟").any { narrative.contains(it) }
        ) issues += QualityIssue(QualityIssueKind.LEDGER_CONTRADICTION, "血仇关系却写成相谈甚欢")
        if (rel.favor >= 60 && listOf("拔刀相向", "势不两立").any { narrative.contains(it) }) {
            issues += QualityIssue(QualityIssueKind.LEDGER_CONTRADICTION, "至交关系却写成拔刀相向")
        }
        if (length != NarrativeLength.BRIEF && !narrative.contains("「")) {
            issues += QualityIssue(QualityIssueKind.OFF_TOPIC, "叙事缺对话全文（无「」台词）")
        }
        val lo = (length.targetChars.first * 0.5).toInt()
        val hi = (length.targetChars.last * 1.6).toInt()
        if (narrative.length !in lo..hi) {
            issues += QualityIssue(QualityIssueKind.OFF_TOPIC,
                "篇幅${narrative.length}字偏离${length.label}档（容差$lo–$hi）")
        }
        LlmChannel.validateReply(narrative, profile, maxLen = 4000).violations
            .filter { !it.startsWith("台词超长") }.forEach {
                issues += QualityIssue(QualityIssueKind.OUT_OF_CHARACTER, it)
            }
        return QualityReport(issues)
    }
}

// ================= 长期记忆：人物档案 + 纪事成册 =================

data class ArchiveEntry(val day: Int, val kind: String, val text: String)

/**
 * 人物长期档案：每回合增写一条（往事/关系变化/承诺/伏笔），
 * 可渲染成纪事册；与伏笔回收表联动（埋伏笔同时入档）。
 */
class CharacterArchive(val npcId: String, val npcName: String) {
    private val entries = mutableListOf<ArchiveEntry>()
    fun append(day: Int, kind: String, text: String) { entries += ArchiveEntry(day, kind, text) }
    fun entries(): List<ArchiveEntry> = entries.toList()

    /** 一回合落档：玩家原话要点 + NPC 态度 + 关系变化建议（引擎结算后回填实际值）。 */
    fun recordTurn(day: Int, scene: SceneContext, reply: NpcReply) {
        append(day, "照面",
            "在${scene.location}相遇，玩家言「${scene.playerInput.take(30)}」，" +
                "${npcName}态度${reply.attitude.label}，关系建议${reply.delta.render()}")
    }

    /** 纪事成册：按日编排的人物小传式记录。 */
    fun renderChronicle(): String = buildString {
        appendLine("《${npcName}纪事》")
        if (entries.isEmpty()) appendLine("（尚无记载）")
        entries.sortedBy { it.day }.groupBy { it.day }.forEach { (day, list) ->
            appendLine("第${day}日：")
            list.forEach { appendLine("  ·[${it.kind}] ${it.text}") }
        }
    }.trimEnd()

    /** 档案摘要注入 prompt（最近 N 条，防膨胀）。 */
    fun promptSummary(n: Int = 5): String =
        entries.takeLast(n).joinToString("；") { "第${it.day}日${it.text}" }
            .ifBlank { "（无往来记载）" }
}

// ================= 流式输出接口 =================

/** 流式叙事接收端：宿主 UI 逐块上屏。 */
fun interface NarrativeStreamSink {
    fun onChunk(text: String)
}

object NarrativeStream {
    /** 离线叙事分块流式输出（按句切分，逐块回调），返回全文。 */
    fun streamOffline(
        narrative: String, sink: NarrativeStreamSink, chunkChars: Int = 40,
    ): String {
        require(chunkChars >= 8) { "分块太小" }
        var i = 0
        while (i < narrative.length) {
            var end = minOf(i + chunkChars, narrative.length)
            // 尽量在句读处断块，不截断句子中间太生硬
            if (end < narrative.length) {
                val cut = narrative.lastIndexOfAny(charArrayOf('。', '」', '\n'), end - 1)
                if (cut > i) end = cut + 1
            }
            sink.onChunk(narrative.substring(i, end))
            i = end
        }
        return narrative
    }

    /**
     * 模型 SSE 流式分片解析（OpenAI 兼容 data: 行，纯函数）：
     * 返回增量文本；[DONE] 返回 null 且 isDone 语义由 [SseChunk.done] 标记。
     */
    data class SseChunk(val deltaText: String?, val done: Boolean)

    fun parseSseLine(line: String): SseChunk {
        val s = line.trim()
        if (!s.startsWith("data:")) return SseChunk(null, false)
        val payload = s.removePrefix("data:").trim()
        if (payload == "[DONE]") return SseChunk(null, true)
        // delta.content 优先；无 delta 时退 content
        val deltaIdx = payload.indexOf("\"delta\"")
        val text = if (deltaIdx >= 0) {
            LlmChannel.extractJsonString(payload.substring(deltaIdx), "content")
        } else LlmChannel.extractJsonString(payload, "content")
        return SseChunk(text, false)
    }
}

// ================= 940 台词种子真注入（batch4 C路） =================

/**
 * 940 台词种子加载器：assets/ink/dialogue-seeds.tsv（旧仓 DialogueCorpusPack.kt
 * entry 计 940，2026-12-29 实测解析 940/940 落盘）→ [SeedLine] 列表，
 * 宿主注入 [TextNpcReply.reply]/[GatedDialogue.replyThroughGate] 的 seedLines 混排。
 *
 * TSV 列：id \t 职业原文 \t intent \t 关系档(逗号) \t 台词，`#` 开头为注释头。
 * 职业原文→OccupationGroup 标签映射修旧混排漏检：语料「商贩」与画像标签
 * 「商贾摊贩」互不 contains，曾致 142 条商贩台词永不命中；映射后标签全等命中。
 * 占位符 {价钱}/{称呼}/{地名}/{货名} 填默认值，禁止空括号泄漏到玩家面前。
 */
object SeedCorpus {
    const val EXPECTED_COUNT = 940
    const val ASSET_PATH = "ink/dialogue-seeds.tsv"

    /** 语料职业原文 → OccupationGroup.label；未登记的细职业走后缀启发式。 */
    val OCCUPATION_ALIAS: Map<String, String> = mapOf(
        "农户" to "农户", "药农" to "农户", "织户" to "农户",
        "商贩" to "商贾摊贩", "茶商" to "商贾摊贩", "盐商" to "商贾摊贩",
        "客栈掌柜" to "商贾摊贩", "车马店掌柜" to "商贾摊贩", "面馆掌柜" to "商贾摊贩",
        "皮货行掌柜" to "商贾摊贩", "木器行掌柜" to "商贾摊贩", "赌坊掌柜" to "商贾摊贩",
        "修士商贩" to "商贾摊贩", "货郎" to "商贾摊贩", "牙人" to "商贾摊贩",
        "工匠" to "工匠", "磨坊主" to "工匠", "裁缝" to "工匠", "画师" to "工匠",
        "渔户" to "渔猎樵采", "猎户" to "渔猎樵采", "船夫" to "渔猎樵采",
        "读书人" to "读书吏役医卜", "医者" to "读书吏役医卜", "差役" to "读书吏役医卜",
        "讼师" to "读书吏役医卜", "师爷" to "读书吏役医卜", "算命先生" to "读书吏役医卜",
        "仵作" to "读书吏役医卜", "驿丞" to "读书吏役医卜", "驿卒" to "读书吏役医卜",
        "里正" to "读书吏役医卜", "狱卒" to "读书吏役医卜", "朝奉" to "读书吏役医卜",
        "媒婆" to "读书吏役医卜", "稳婆" to "读书吏役医卜",
        "旅人" to "僧道游侠闲散", "镖师" to "僧道游侠闲散", "卖艺人" to "僧道游侠闲散",
        "说书人" to "僧道游侠闲散", "戏班班主" to "僧道游侠闲散", "兵士" to "僧道游侠闲散",
        "更夫" to "僧道游侠闲散",
        "修士" to "修士",
        "脚夫" to "雇工脚夫", "厨子" to "雇工脚夫", "花匠" to "雇工脚夫",
        "绣娘" to "雇工脚夫", "递铺伙计" to "雇工脚夫", "赌坊伙计" to "雇工脚夫",
        "闲汉" to "无业老幼", "老者" to "无业老幼", "赌徒" to "无业老幼",
    )

    fun groupLabelOf(rawOccupation: String): String =
        OCCUPATION_ALIAS[rawOccupation] ?: when {
            rawOccupation.endsWith("掌柜") -> "商贾摊贩"
            rawOccupation.endsWith("匠") || rawOccupation.endsWith("师傅") ||
                rawOccupation.endsWith("工") -> "工匠"
            else -> rawOccupation // 未映射保留原文，混排 contains 仍可能命中
        }

    private val DEFAULT_FILL = mapOf(
        "{价钱}" to "这个价", "{称呼}" to "客官", "{地名}" to "柳溪镇", "{货名}" to "这件货",
    )

    data class ParseResult(
        val lines: List<SeedLine>,
        val skipped: Int,
        /** 职业组标签→条数（验收混排覆盖面）。 */
        val byGroup: Map<String, Int>,
    )

    /** 解析 TSV 文本（宿主从 assets 读入）；坏行跳过计数，不整表失败。 */
    fun parseTsv(tsv: String, fill: Map<String, String> = DEFAULT_FILL): ParseResult {
        val out = mutableListOf<SeedLine>()
        var skipped = 0
        for (raw in tsv.lineSequence()) {
            if (raw.isBlank() || raw.startsWith("#")) continue
            val cols = raw.split('\t')
            if (cols.size < 5 || cols[4].isBlank()) { skipped++; continue }
            var text = cols[4].trim()
            fill.forEach { (k, v) -> text = text.replace(k, v) }
            out += SeedLine(
                occupationLabel = groupLabelOf(cols[1].trim()),
                intent = cols[2].trim(),
                relationshipTiers = cols[3].split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
                text = text,
            )
        }
        return ParseResult(out, skipped, out.groupingBy { it.occupationLabel }.eachCount())
    }
}
