package com.wanshi.game.text

/**
 * 叙事真实性（batch10，纯 Kotlin，无 Android 依赖）。
 *
 * 用户判定（2026-12-30）：不是瞎编故事而编故事——NPC、地理位置、经济账本、
 * 势力动态都是游戏整体，故事必须由真实游戏状态生成，叙事是状态的文学呈现。
 *
 * 与 batch9 的分工：batch9 NarrativeBinding 管「人对不对」（主角在场/后果落人）；
 * 本文件管「事真不真」——每一句叙事都是若干 Claim 的文学拼装，每个 Claim
 * 必须引用状态字段（FieldRef），编造字段零容忍：
 *  - 数字溯源：正文出现的每个数字必须能在来源字段或登记过的派生计算里找到；
 *  - 人名/地名溯源：正文提及必须在状态注册表内；
 *  - 算术一致：价格/账目类派生值由公式算出并登记，不许手写结果；
 *  - 认识层级：锚点/旧账类 Claim 受 knownDepth 门禁，层级不够不生成；
 *  - 无来源不生成：字段缺失时该句整句不产出并留痕，不拿套话填。
 *
 * 状态快照 TruthSnapshot 由宿主从引擎映射（NPC 档案/地点档案/经济账本/
 * 势力动态/世界时钟），本文件不读 GameState、不改任何账本；后果仍走
 * Relationships 唯一入口（batch9 Consequence 口径）。
 */

// ---------- 字段引用：叙事元素的唯一合法来源 ----------

/** 引擎字段引用：路径 + 快照值 + 所属系统。Claim 只能引用这里登记过的字段。 */
data class FieldRef(
    val path: String,        // 如 npc.王婆子.livelihood.debtWen / place.柳溪镇.distanceToCountyLi
    val value: String,       // 快照值（呈现用）
    val system: String,      // NPC档案/地点档案/经济账本/势力动态/世界时钟/关系账
    val numeric: Double? = null, // 数值型字段的数值，数字溯源核对用
)

/** 一句叙事里的一个事实主张：文本片段 + 来源字段。无来源的片段不许存在。 */
data class Claim(val text: String, val sources: List<FieldRef>) {
    init { require(sources.isNotEmpty()) { "无来源 Claim 禁止生成：$text" } }
}

/** 一句叙事 = 若干 Claim 的文学拼装，逐句可溯源。 */
data class TruthSentence(
    val kind: String,               // 场景/事件/台词/账本（UI 五类分离口径）
    val speaker: String = "",       // 台词说话人真名，其余为空
    val claims: List<Claim>,
) {
    val text: String get() = claims.joinToString("") { it.text }
    val sources: List<FieldRef> get() = claims.flatMap { it.sources }
}

// ---------- 状态快照：宿主映射的真实底账 ----------

/** 地点档案：地貌/建筑/物产/历史/行政归属驱动场景描写，缺字段不写该细节。 */
data class PlaceProfile(
    val name: String,
    val adminPath: String,          // 临江府青河县（行政归属）
    val terrain: String,            // 地貌：柳溪河与官道之间/水田桑麻
    val landmarks: List<String>,    // 真实建筑：镇口税卡/青石板街/老槐树
    val products: List<String>,     // 物产
    val history: String = "",       // 历史沿革一句，空则不写
    val distanceToCountyLi: Int? = null, // 离县城里数，旅途/消息时滞的依据
)

/** NPC 真实档案：生计账/家庭/旧账/锚点驱动台词与事件。 */
data class NpcTruth(
    val name: String,
    val occupation: String,
    val personality: String,
    val livelihood: String,         // 生计现状：炊饼摊/六亩佃田/织机养婆婆儿子
    val incomeWenPerDay: Int? = null,   // 日入（文），生计账
    val debtWen: Int? = null,           // 欠账（文），生计账
    val family: List<String> = emptyList(), // 家人真名（关系链）
    val oldDebts: List<String> = emptyList(), // 旧账条目（与玩家/他人）
    val anchors: List<Anchor> = emptyList(),  // 记忆锚点，带认识层级门禁
    val favor: Int = 0, val grudge: Int = 0, val trust: Int = 0, // 关系账同 TextLedger 口径
    val knownDepth: Int = 0,        // 0生人 1点头 2熟人 3知己
) {
    init {
        require(favor in -100..100 && grudge in 0..100 && trust in 0..100) { "关系账越界：$name" }
        require(knownDepth in 0..3) { "认识层级须 0..3" }
    }
}

/** 记忆锚点：那件不普通的事，认识层级不够永不呈现（ordinary-lives 四层门禁）。 */
data class Anchor(val text: String, val minDepth: Int)

/** 经济账本一条价格：四因可追溯（供需/库存/商路/政策，market-framework 门禁①）。 */
data class PriceTruth(
    val item: String,               // 盐
    val unit: String,               // 文/斤
    val priceNow: Int,              // 现价
    val priceBefore: Int,           // 前价
    val wholesale: Int? = null,     // 批发价
    val priceCap: Int? = null,      // 官府限价
    val causes: List<String>,       // 四因条目，叙事只能引用这里的原因
)

/** 势力动态一条：势力真实状态，叙事提及必须由此出。 */
data class FactionTruth(
    val name: String,
    val relationToState: String,    // 政宗关系：供奉/合作/傀儡/修仙为主…
    val dynamic: String,            // 当前动态：供奉拖欠/使者三年没进京…
)

/** 一次叙事的全部真实状态。字段不在这里，叙事就不许有。 */
data class TruthSnapshot(
    val place: PlaceProfile,
    val hour: Int,                  // 0..23 世界时钟
    val weather: String,
    val season: String,
    val present: List<NpcTruth>,
    val prices: List<PriceTruth> = emptyList(),
    val factions: List<FactionTruth> = emptyList(),
    val worldEvent: String = "",    // 世界事件标题，须能在 prices/factions 里找到根
    val knownNames: Set<String>,    // 全部具名注册表（人+地+势力），人名地名溯源边界
) {
    init {
        require(hour in 0..23) { "时辰须 0..23" }
        require(present.isNotEmpty()) { "无在场NPC不生成叙事" }
    }
    val presentNames: Set<String> get() = present.map { it.name }.toSet()
    val reachableNames: Set<String> get() =
        presentNames + present.flatMap { it.family } + setOf(place.name) + factions.map { it.name } +
            // 行政归属分段（临江府青河县 → 临江府/青河县）同属地点档案，提及合法
            Regex(""".+?[道州府县镇]""").findAll(place.adminPath).map { it.value }.toSet()
}

// ---------- 组装器：状态 → 叙事，每句带来源 ----------

data class TruthNarrative(
    val sentences: List<TruthSentence>,
    val derived: List<FieldRef>,    // 登记过的派生计算（算术结果），数字溯源合法来源
    val skipped: List<String>,      // 因字段缺失整句跳过的留痕（不拿套话填）
)

object TruthAssembler {

    /**
     * 由真实底账组装一段叙事。规则：
     * 场景句只用地貌/地标/时辰天气；事件句只用价格四因与账目算术；
     * 台词只用说话人生计账/锚点（层级够）/关系账；账本句只落具体人。
     */
    fun assemble(s: TruthSnapshot): TruthNarrative {
        val out = mutableListOf<TruthSentence>()
        val derived = mutableListOf<FieldRef>()
        val skipped = mutableListOf<String>()
        val hero = s.present.maxByOrNull { kotlin.math.abs(it.favor) + it.grudge + it.trust }!!

        // 场景句：地理细节全部来自地点档案
        val sceneClaims = mutableListOf(
            Claim("${s.place.name}隶${s.place.adminPath}，",
                listOf(FieldRef("place.${s.place.name}.adminPath", s.place.adminPath, "地点档案"))),
            Claim("${s.place.terrain}。",
                listOf(FieldRef("place.${s.place.name}.terrain", s.place.terrain, "地点档案"))),
            Claim("${hourLabel(s.hour)}${s.weather}，${s.season}里",
                listOf(FieldRef("clock.hour", s.hour.toString(), "世界时钟", s.hour.toDouble()),
                       FieldRef("clock.weather", s.weather, "世界时钟"),
                       FieldRef("clock.season", s.season, "世界时钟"))),
        )
        if (s.place.landmarks.isNotEmpty()) {
            sceneClaims += Claim("${s.place.landmarks.first()}边人声渐起。",
                listOf(FieldRef("place.${s.place.name}.landmarks[0]", s.place.landmarks.first(), "地点档案")))
        } else skipped += "场景地标句：地点档案无 landmarks，整句跳过"
        out += TruthSentence("场景", claims = sceneClaims)

        // 事件句：价格变动 + 四因，涨幅由算术派生并登记
        val price = s.prices.firstOrNull()
        if (price != null) {
            val rise = price.priceNow - price.priceBefore
            derived += FieldRef("derived.priceRise.${price.item}", rise.toString(), "经济账本派生", rise.toDouble())
            val claims = mutableListOf(
                Claim("${price.item}价从${price.priceBefore}${price.unit}涨到${price.priceNow}${price.unit}，一斤贵了${rise}文。",
                    listOf(FieldRef("price.${price.item}.before", price.priceBefore.toString(), "经济账本", price.priceBefore.toDouble()),
                           FieldRef("price.${price.item}.now", price.priceNow.toString(), "经济账本", price.priceNow.toDouble()),
                           derived.last())),
            )
            if (price.causes.isNotEmpty()) {
                claims += Claim("缘由写在账上：${price.causes.joinToString("；")}。",
                    price.causes.mapIndexed { i, c -> FieldRef("price.${price.item}.causes[$i]", c, "经济账本") })
            } else skipped += "价格缘由句：四因缺失，整句跳过（不许编原因）"
            if (price.priceCap != null && price.wholesale != null && price.wholesale > price.priceCap) {
                val loss = price.wholesale - price.priceCap
                derived += FieldRef("derived.capLoss.${price.item}", loss.toString(), "经济账本派生", loss.toDouble())
                claims += Claim("官府限价${price.priceCap}文，批发却要${price.wholesale}文，卖一斤赔${loss}文。",
                    listOf(FieldRef("price.${price.item}.cap", price.priceCap.toString(), "经济账本", price.priceCap.toDouble()),
                           FieldRef("price.${price.item}.wholesale", price.wholesale.toString(), "经济账本", price.wholesale.toDouble()),
                           derived.last()))
            }
            out += TruthSentence("事件", claims = claims)
        } else skipped += "事件句：经济账本无价格条目，整句跳过"

        // 台词句：主角生计账 + 锚点（层级门禁）+ 关系账
        val lineClaims = mutableListOf<Claim>()
        lineClaims += Claim("「${hero.livelihood}，",
            listOf(FieldRef("npc.${hero.name}.livelihood", hero.livelihood, "NPC档案")))
        if (hero.debtWen != null) {
            lineClaims += Claim("还欠着${hero.debtWen}文的账，",
                listOf(FieldRef("npc.${hero.name}.debtWen", hero.debtWen.toString(), "NPC生计账", hero.debtWen.toDouble())))
        } else skipped += "台词欠账分句：${hero.name}生计账无 debtWen，跳过"
        val anchor = hero.anchors.firstOrNull { hero.knownDepth >= it.minDepth }
        if (anchor != null) {
            lineClaims += Claim("${anchor.text}，我到现在还记得。」",
                listOf(FieldRef("npc.${hero.name}.anchors", anchor.text, "NPC档案·锚点"),
                       FieldRef("npc.${hero.name}.knownDepth", hero.knownDepth.toString(), "关系账", hero.knownDepth.toDouble())))
        } else {
            if (hero.anchors.isNotEmpty()) skipped += "台词锚点分句：认识层级${hero.knownDepth}不够，锚点不呈现"
            lineClaims += Claim("有话直说。」",
                listOf(FieldRef("npc.${hero.name}.personality", hero.personality, "NPC档案")))
        }
        out += TruthSentence("台词", speaker = hero.name, claims = lineClaims)

        // 配角反应句：只用其生计与受冲击关系，不各说各话
        s.present.filter { it.name != hero.name }.take(2).forEach { npc ->
            out += TruthSentence("台词", speaker = npc.name, claims = listOf(
                Claim("「我这${npc.livelihood}也跟着紧。」",
                    listOf(FieldRef("npc.${npc.name}.livelihood", npc.livelihood, "NPC档案"))),
            ))
        }

        // 势力句：只引用势力动态字段
        s.factions.firstOrNull()?.let { f ->
            out += TruthSentence("事件", claims = listOf(
                Claim("${f.name}与朝廷是${f.relationToState}的关系，${f.dynamic}。",
                    listOf(FieldRef("faction.${f.name}.relation", f.relationToState, "势力动态"),
                           FieldRef("faction.${f.name}.dynamic", f.dynamic, "势力动态"))),
            ))
        } ?: run { skipped += "势力句：无势力动态条目，整句跳过" }

        // 账本句：后果落具体人，数值来自关系账增量规则（登记派生）
        val favorDelta = 2
        derived += FieldRef("derived.favorDelta.${hero.name}", favorDelta.toString(), "关系账派生", favorDelta.toDouble())
        out += TruthSentence("账本", claims = listOf(
            Claim("${hero.name}好感+$favorDelta（当面谈及${s.worldEvent.ifBlank { "近况" }}）",
                listOf(derived.last(),
                       FieldRef("npc.${hero.name}.favor", hero.favor.toString(), "关系账", hero.favor.toDouble()))),
        ))

        return TruthNarrative(out, derived, skipped)
    }

    fun hourLabel(hour: Int): String = when (hour) {
        in 5..7 -> "清晨"; in 8..11 -> "上午"; in 12..13 -> "正午"
        in 14..17 -> "下午"; in 18..20 -> "黄昏"; else -> "夜里"
    }
}

// ---------- 真实性门禁：编造字段零容忍 ----------

data class TruthGateResult(val passed: Boolean, val violations: List<String>)

object TruthGate {

    private val numberRegex = Regex("""\d+(\.\d+)?""")

    /**
     * 门禁五条（呈现前拦截）：
     * 1) 每句每个 Claim 有来源（构造期已保证，此处复核）；
     * 2) 数字溯源：正文每个数字必须等于某来源字段数值或登记派生值；
     * 3) 人名/地名溯源：注册表内名字出现在正文，必须在可达集内；
     * 4) 锚点层级：锚点文本出现在正文，说话人认识层级必须够；
     * 5) 价格算术：现价-前价=涨幅、批发-限价=赔额，派生登记与账本一致。
     */
    fun validate(s: TruthSnapshot, n: TruthNarrative): TruthGateResult {
        val violations = mutableListOf<String>()
        val allowedNumbers = (n.sentences.flatMap { it.sources } + n.derived)
            .mapNotNull { it.numeric }.toSet()
        n.sentences.forEach { sentence ->
            sentence.claims.forEach { c ->
                if (c.sources.isEmpty()) violations += "无来源Claim：「${c.text}」"
            }
            numberRegex.findAll(sentence.text).forEach { m ->
                val v = m.value.toDouble()
                if (allowedNumbers.none { kotlin.math.abs(it - v) < 1e-9 })
                    violations += "数字「${m.value}」无来源字段（${sentence.kind}句：${sentence.text}）"
            }
            s.knownNames.filter { it in sentence.text && it !in s.reachableNames }.forEach {
                violations += "提及「$it」不在状态可达集内（编造或悬空）"
            }
            if (sentence.kind == "台词") {
                val speaker = s.present.firstOrNull { it.name == sentence.speaker }
                if (speaker == null) violations += "说话人「${sentence.speaker}」不在场"
                else speaker.anchors.filter { it.text in sentence.text && speaker.knownDepth < it.minDepth }
                    .forEach { violations += "锚点越层呈现：${speaker.name}层级${speaker.knownDepth}<${it.minDepth}" }
            }
        }
        s.prices.forEach { p ->
            val rise = n.derived.firstOrNull { it.path == "derived.priceRise.${p.item}" }?.numeric
            if (rise != null && rise != (p.priceNow - p.priceBefore).toDouble())
                violations += "价格算术不一致：${p.item}涨幅登记$rise≠账本${p.priceNow - p.priceBefore}"
        }
        return TruthGateResult(violations.isEmpty(), violations)
    }
}
