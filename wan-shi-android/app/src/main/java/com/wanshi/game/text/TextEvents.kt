package com.wanshi.game.text

/**
 * 文字版事件层（纯 Kotlin，无 Android 依赖，不依赖 GameState）。
 *
 * 世界规模（用户 2026-12-29 纠正）：百州量级，开局约 100 国、演化至几百国，
 * 无主之地约四成；门派与国家自发诞生/更替；玩家可建村→镇→城→国；
 * 国家—修仙关系分供奉/合作/傀儡/修仙为主；秘境/小千/大千/星球程序化生成。
 * 17 地点只是首批详细层（逐人模拟），远州走统计层（只报大势纪事）。
 *
 * 模板口径（text-events-count.md 实数，不冒充）：
 *  - 核心 106：日常池10+人生10+关系4+童年32+人群日4+旅途4+极端6+主线9+支线16+调查11
 *  - 扩展 33：秘境层23+犯罪5+偷袭处置5
 *  - 合计 139。下方 [TextEventRegistry.grandFramework] 为框架扩展（国家兴亡等），
 *    单独计数，绝不并入 106/139 冒充现有模板。
 *
 * 指令词汇经 batch2/files 只读 grep 核实（WorldEngine.perform / Combat / Origins）：
 * 询问<名>、打听消息、攻击<名>、搏斗、游斗、逃跑、修炼、休息、探望<亲属>、
 * 祭拜<亲属>、读书、采药、去<地点>、买<物>、卖<物>、看物价、参加科举、习武、
 * 锻体、突破、做宗门任务、门派任务、缴税、吃饭、喝水、看病、钓鱼、砍柴、
 * 狩猎、采矿、打水、制作<物>、送<物>给<名>（赠礼含「送/赠」+人名+物品名）。
 * 无真指令的选项必须走 [EventOption.unavailable] 明示未开放，假按钮零容忍。
 */

/** 指令执行结果。由宿主把 WorldEngine.perform 的 ActionOutcome 映射进来。 */
data class TextOutcome(val message: String, val minutesSpent: Int, val success: Boolean)

/** 指令执行抽象：宿主实现为 { cmd -> 映射(WorldEngine.perform(state, cmd)) }。 */
fun interface TextCommandExecutor {
    fun execute(command: String): TextOutcome
}

/** 事件层级：日常 / 人生 / 大势。 */
enum class EventTier(val label: String) { DAILY("日常"), LIFE("人生"), GRAND("大势") }

/** 地点范围：全世界（任意州/国可投放）或本地（绑定详细层地点）。 */
enum class EventScope(val label: String) { WORLD("全世界"), LOCAL("本地") }

/**
 * 投放层：详细层逐人投放（首批 17 地点及玩家所在州），
 * 统计层只报大势纪事（远州不逐人模拟，只出国家/门派级纪事与回响）。
 */
enum class DeliveryLayer(val label: String) { DETAILED("详细层·逐人"), STATISTICAL("统计层·大势纪事"), BOTH("双层") }

/** 国家—修仙关系四型（框架扩展用）。 */
enum class NationCultivationRelation(val label: String) {
    TRIBUTE("供奉"), COOPERATION("合作"), PUPPET("傀儡"), CULTIVATION_LED("修仙为主")
}

/** 玩家聚落晋升链：村→镇→城→国。 */
enum class SettlementRank(val label: String) { VILLAGE("村"), TOWN("镇"), CITY("城"), NATION("国") }

/**
 * 事件选项：要么是真引擎指令（可含 {target}/{location}/{item} 占位，执行前填充），
 * 要么明示未开放。二者必居其一，构造期校验，杜绝假按钮。
 */
data class EventOption(
    val label: String,
    val command: String? = null,
    val unavailableReason: String? = null,
) {
    init {
        require((command == null) != (unavailableReason == null)) {
            "选项「$label」必须且只能有真指令或未开放明示之一"
        }
        require(label.isNotBlank())
        if (command != null) require(command.isNotBlank()) { "选项「$label」指令为空" }
        if (unavailableReason != null) require(unavailableReason.contains("未开放")) {
            "选项「$label」未开放须明示「未开放」"
        }
    }

    val isOpen: Boolean get() = command != null

    /** 填充占位符；缺参时返回 null（调用方应明示缺目标，不得发半截指令）。 */
    fun resolve(params: Map<String, String> = emptyMap()): String? {
        val cmd = command ?: return null
        var out = cmd
        for ((k, v) in params) out = out.replace("{$k}", v)
        return if (out.contains("{")) null else out
    }

    fun execute(executor: TextCommandExecutor, params: Map<String, String> = emptyMap()): TextOutcome {
        if (!isOpen) return TextOutcome(unavailableReason!!, 0, false)
        val cmd = resolve(params)
            ?: return TextOutcome("未开放：选项「$label」缺少目标参数，未发送指令。", 0, false)
        return executor.execute(cmd)
    }

    companion object {
        fun open(label: String, command: String) = EventOption(label, command = command)
        fun unavailable(label: String, reason: String) =
            EventOption(label, unavailableReason = if (reason.contains("未开放")) reason else "未开放：$reason")
    }
}

/** 事件模板注册项。 */
data class EventTemplate(
    val id: String,
    val tier: EventTier,
    val title: String,
    /** 触发条件标签：地点/时辰/天气/隐患/关系/境界/季节等，机会牌权重与此匹配。 */
    val triggerTags: Set<String>,
    val scope: EventScope,
    /** 来源出处（文件/系统），可核验，不编造。 */
    val source: String,
    val options: List<EventOption>,
    /** true=106 核心；false=33 扩展或框架扩展（以 [isFrameworkExtension] 区分）。 */
    val isCore: Boolean,
    /** true=百州框架新增类别，不计入 106/139。 */
    val isFrameworkExtension: Boolean = false,
    val category: String,
    val deliveryLayer: DeliveryLayer = DeliveryLayer.DETAILED,
) {
    init {
        require(id.isNotBlank() && title.isNotBlank() && options.isNotEmpty()) { "模板 $id 字段不全" }
        require(triggerTags.isNotEmpty()) { "模板 $id 无触发标签" }
        if (isFrameworkExtension) require(!isCore) { "框架扩展 $id 不得冒充核心模板" }
    }
}

/** 回响种类：旧事对态度/物价/流言的延迟影响。 */
enum class EchoKind(val label: String) { ATTITUDE("态度"), PRICE("物价"), RUMOR("流言") }

/**
 * 后果回响：旧事在来源地点发生，经 [delayDays] 天后抵达 [targetLocation]
 * （可跨州：sourceRegion≠targetRegion），影响态度/物价/流言。
 */
data class ConsequenceEcho(
    val id: String,
    val kind: EchoKind,
    val sourceLocation: String,
    val sourceRegion: String,
    val targetLocation: String,
    val targetRegion: String,
    val createdDay: Int,
    val delayDays: Int,
    val magnitude: Int,
    val text: String,
) {
    init {
        require(delayDays >= 0) { "回响延迟不得为负" }
        require(sourceLocation.isNotBlank() && targetLocation.isNotBlank())
    }
    val dueDay: Int get() = createdDay + delayDays
    val isCrossRegion: Boolean get() = sourceRegion != targetRegion
    fun isDue(day: Int): Boolean = day >= dueDay
}

/** 回响队列：按到期日投放，跨地点/跨州均可；投放后移除，未到期保留。 */
class EchoQueue {
    private val pending = mutableListOf<ConsequenceEcho>()
    val size: Int get() = pending.size
    fun enqueue(echo: ConsequenceEcho) { pending += echo }
    fun enqueueAll(echoes: Iterable<ConsequenceEcho>) { pending.addAll(echoes) }
    fun peekAll(): List<ConsequenceEcho> = pending.toList()

    /** 取出 [day] 当天及之前到期的回响（按到期日、再按入队序），其余保留。 */
    fun drainDue(day: Int): List<ConsequenceEcho> {
        val due = pending.filter { it.isDue(day) }.sortedBy { it.dueDay }
        pending.removeAll(due.toSet())
        return due
    }

    /** 某地点当前应感知的回响（只看不取）。 */
    fun dueAt(day: Int, location: String): List<ConsequenceEcho> =
        pending.filter { it.isDue(day) && it.targetLocation == location }
}

/**
 * 大势隐患状态：隐患值积攒→征兆→爆发（极端事件非随机突发，
 * 隐患到阈值才爆发，有可观察征兆，玩家只能减轻损失不能阻止）。
 * 跨州连锁：爆发时向邻州/关联地点生成延迟回响。
 */
data class HazardState(
    val hazardId: String,
    val title: String,
    val region: String,
    val location: String,
    val value: Int,
    val omenThreshold: Int = 60,
    val eruptionThreshold: Int = 100,
) {
    enum class Phase(val label: String) { LATENT("潜伏"), OMEN("征兆"), ERUPTED("爆发") }

    val phase: Phase
        get() = when {
            value >= eruptionThreshold -> Phase.ERUPTED
            value >= omenThreshold -> Phase.OMEN
            else -> Phase.LATENT
        }

    fun accumulate(delta: Int): HazardState = copy(value = (value + delta).coerceAtLeast(0))

    /**
     * 爆发（或征兆）时生成跨地点/跨州回响：每处关联地点一条流言，
     * 贸易关联地另加物价回响，延迟按距离档 [delayByTarget] 给定（缺省 3 天）。
     * 未达征兆阈值不产生回响——征兆可观察、潜伏不可见。
     */
    fun spawnEchoes(
        day: Int,
        targets: List<Pair<String, String>>, // (地点, 州)
        tradeTargets: Set<String> = emptySet(),
        delayByTarget: Map<String, Int> = emptyMap(),
    ): List<ConsequenceEcho> {
        if (phase == Phase.LATENT) return emptyList()
        val verb = if (phase == Phase.ERUPTED) "已爆发" else "现征兆"
        return targets.flatMap { (loc, reg) ->
            val delay = delayByTarget[loc] ?: 3
            val rumor = ConsequenceEcho(
                id = "$hazardId-rumor-$loc-$day", kind = EchoKind.RUMOR,
                sourceLocation = location, sourceRegion = region,
                targetLocation = loc, targetRegion = reg,
                createdDay = day, delayDays = delay,
                magnitude = if (phase == Phase.ERUPTED) 10 else 4,
                text = "【$region·$location】$title$verb，消息传至$loc。",
            )
            if (loc in tradeTargets) listOf(
                rumor,
                ConsequenceEcho(
                    id = "$hazardId-price-$loc-$day", kind = EchoKind.PRICE,
                    sourceLocation = location, sourceRegion = region,
                    targetLocation = loc, targetRegion = reg,
                    createdDay = day, delayDays = delay + 2,
                    magnitude = if (phase == Phase.ERUPTED) 15 else 5,
                    text = "因$region$title$verb，${loc}相关物价波动。",
                ),
            ) else listOf(rumor)
        }
    }
}

object TextEventRegistry {
    private fun opt(label: String, cmd: String) = EventOption.open(label, cmd)
    private fun unavail(label: String, why: String) = EventOption.unavailable(label, why)

    // ---------- 核心 106 ----------
    // 日常事件池 10（FreeWorld.kt EventDef：地痞保护费/走水/遭窃/同行竞争/查税/仇家寻仇/善名/机缘/时疫/商队）
    private val dailyPool = listOf(
        Triple("daily-protection-fee", "地痞索要保护费", setOf("地点:集市", "关系:恶名")),
        Triple("daily-fire", "邻里走水", setOf("天气:晴", "地点:聚落")),
        Triple("daily-theft", "家中遭窃", setOf("时辰:夜", "隐患:治安")),
        Triple("daily-competition", "同行竞争压价", setOf("地点:集市", "职业:商贾")),
        Triple("daily-tax-audit", "官差查税", setOf("关系:官府", "季节:秋")),
        Triple("daily-revenge", "仇家寻仇", setOf("关系:旧怨", "隐患:仇怨")),
        Triple("daily-good-name", "善名远播", setOf("关系:好感", "地点:聚落")),
        Triple("daily-opportunity", "偶遇机缘", setOf("地点:山林", "天气:晴")),
        Triple("daily-epidemic", "时疫蔓延", setOf("隐患:时疫", "季节:夏")),
        Triple("daily-caravan", "商队过境", setOf("地点:集市", "天气:晴")),
    ).map { (id, title, tags) ->
        EventTemplate(
            id, EventTier.DAILY, title, tags, EventScope.WORLD, "FreeWorld.kt EventPool",
            listOf(
                opt("打听详情", "打听消息"),
                opt("正面应对", "搏斗"),
                opt("暂避锋芒", "休息"),
            ),
            isCore = true, category = "日常事件池",
        )
    }

    // 人生/出身一次性事件 10（LifeEvents.kt fire）
    private val lifeEvents = listOf(
        "成年礼", "婚嫁之议", "添丁之喜", "亲人病重", "家道中落",
        "贵人提携", "远行抉择", "师门召唤", "官府征召", "寿辰大宴",
    ).mapIndexed { i, title ->
        EventTemplate(
            "life-%02d".format(i + 1), EventTier.LIFE, title,
            setOf("人生阶段", "关系:亲族"), EventScope.LOCAL, "LifeEvents.kt",
            listOf(opt("探望家人", "探望{target}"), opt("静心思量", "休息")),
            isCore = true, category = "人生事件",
        )
    }

    // 关系阈值事件 4（RelationshipEvents.kt：信任/知己/家人亲密/家人疏远）
    private val relationshipEvents = listOf(
        Triple("rel-trust", "信任托付", "关系:信任"),
        Triple("rel-confidant", "引为知己", "关系:好感"),
        Triple("rel-family-close", "家人亲密", "关系:亲族"),
        Triple("rel-family-distant", "家人疏远", "关系:旧怨"),
    ).map { (id, title, tag) ->
        EventTemplate(
            id, EventTier.LIFE, title, setOf(tag), EventScope.LOCAL, "RelationshipEvents.kt",
            listOf(opt("当面叙话", "询问{target}"), opt("赠礼表意", "送{item}给{target}")),
            isCore = true, category = "关系阈值",
        )
    }

    // 童年事件 32（LifeBackground.kt：10 出身分支×3 + 普通 2）
    private val childhoodOrigins = listOf(
        "农户人家", "猎户之家", "读书人家", "行商之家", "落魄修士旁支",
        "江湖门派子弟", "商贾世家", "官宦之家", "王府子弟", "皇室宗亲",
    )
    private val childhoodEvents: List<EventTemplate> = run {
        val stages = listOf("幼年见闻", "少年历练", "临行抉择")
        val fromOrigins = childhoodOrigins.flatMapIndexed { oi, origin ->
            stages.mapIndexed { si, stage ->
                EventTemplate(
                    "childhood-%02d-%d".format(oi + 1, si + 1), EventTier.LIFE,
                    "$origin·$stage", setOf("出身:$origin", "人生阶段:童年"),
                    EventScope.LOCAL, "LifeBackground.kt ChildhoodEvent",
                    listOf(opt("回想往事", "休息"), unavail("改写童年", "童年已定，不可改写")),
                    isCore = true, category = "童年事件",
                )
            }
        }
        val generic = listOf("寻常巷陌", "初识世事").mapIndexed { i, title ->
            EventTemplate(
                "childhood-common-%d".format(i + 1), EventTier.LIFE, title,
                setOf("人生阶段:童年"), EventScope.LOCAL, "LifeBackground.kt ChildhoodEvent",
                listOf(opt("回想往事", "休息")),
                isCore = true, category = "童年事件",
            )
        }
        fromOrigins + generic
    }

    // 人群日事件 4（Crowd.kt DayEvent：婚嫁/送葬/添丁/赶集）
    private val crowdEvents = listOf(
        Triple("crowd-wedding", "邻里婚嫁", "关系:亲族"),
        Triple("crowd-funeral", "邻里送葬", "关系:亲族"),
        Triple("crowd-birth", "邻里添丁", "关系:好感"),
        Triple("crowd-market-day", "赶集日", "地点:集市"),
    ).map { (id, title, tag) ->
        EventTemplate(
            id, EventTier.DAILY, title, setOf(tag, "地点:聚落"), EventScope.WORLD, "Crowd.kt DayEvent",
            listOf(opt("前往道贺/帮忙", "去{location}"), opt("打听详情", "打听消息")),
            isCore = true, category = "人群日事件",
        )
    }

    // 旅途遭遇 4（Travel.kt：野兽/巡丁/商队/雾中绕路）
    private val travelEvents = listOf(
        Triple("travel-beast", "旅途遇野兽", setOf("地点:山林", "旅途")),
        Triple("travel-patrol", "旅途遇巡丁盘查", setOf("旅途", "关系:官府")),
        Triple("travel-caravan", "旅途遇商队同行", setOf("旅途", "天气:晴")),
        Triple("travel-fog", "雾中绕路", setOf("旅途", "天气:雾")),
    ).map { (id, title, tags) ->
        EventTemplate(
            id, EventTier.DAILY, title, tags, EventScope.WORLD, "Travel.kt",
            listOf(opt("迎战", "搏斗"), opt("游斗周旋", "游斗"), opt("退避", "逃跑"), opt("继续赶路", "去{location}")),
            isCore = true, category = "旅途遭遇",
        )
    }

    // 极端事件隐患爆发 6（Jianghu.kt HAZARD_KINDS：饥荒/血莲教/密林异象/大战/宗门大战/政变）
    private val hazardEvents = listOf(
        Triple("hazard-famine", "饥荒", "隐患:饥荒"),
        Triple("hazard-blood-lotus", "血莲教作乱", "隐患:邪教"),
        Triple("hazard-forest-omen", "密林异象", "隐患:异象"),
        Triple("hazard-war", "大战爆发", "隐患:大战"),
        Triple("hazard-sect-war", "宗门大战", "隐患:宗门"),
        Triple("hazard-coup", "政变", "隐患:政变"),
    ).map { (id, title, tag) ->
        EventTemplate(
            id, EventTier.GRAND, title, setOf(tag, "大势"), EventScope.WORLD, "Jianghu.kt HAZARD_KINDS",
            listOf(
                opt("打听征兆", "打听消息"),
                opt("囤积物资", "买{item}"),
                unavail("凭一己之力阻止爆发", "极端事件个人之力无法阻止，只能减轻损失"),
            ),
            isCore = true, category = "极端事件", deliveryLayer = DeliveryLayer.BOTH,
        )
    }

    // 主线 stage 9（QuestGraph.kt nodes）
    private val mainQuest = (1..9).map { stage ->
        EventTemplate(
            "main-quest-%02d".format(stage), EventTier.LIFE, "主线·第${stage}幕",
            setOf("主线", "任务"), EventScope.LOCAL, "QuestGraph.kt",
            listOf(opt("前往目标地", "去{location}"), opt("询问线索", "询问{target}")),
            isCore = true, category = "主线",
        )
    }

    // 支线委托 16（SideQuests.kt 16 职业缺货委托）
    private val sideQuestTrades = listOf(
        "米行", "药铺", "铁匠铺", "布庄", "酒肆", "茶馆", "书斋", "镖局",
        "渔行", "猎户", "樵夫", "矿场", "盐行", "瓷窑", "木作坊", "医馆",
    )
    private val sideQuests = sideQuestTrades.mapIndexed { i, trade ->
        EventTemplate(
            "side-quest-%02d".format(i + 1), EventTier.DAILY, "${trade}缺货委托",
            setOf("任务", "职业:$trade", "地点:集市"), EventScope.WORLD, "SideQuests.kt",
            listOf(opt("采购货物", "买{item}"), opt("交付货物", "卖{item}"), opt("查看物价", "看物价")),
            isCore = true, category = "支线委托",
        )
    }

    // 调查发现 11（Investigation.kt findings Kind×地点键）
    private val investigations = listOf(
        "集市玄色印记药材包", "山林猎棚拾获", "临江府商行外观察", "镇外田地异样",
        "书斋旧档", "修仙坊市传闻", "青河县衙告示", "柳溪镇祠堂旧事",
        "河埠夜话", "废宅探查", "驿道足迹",
    ).mapIndexed { i, title ->
        EventTemplate(
            "investigation-%02d".format(i + 1), EventTier.DAILY, "调查·$title",
            setOf("调查", "任务"), EventScope.LOCAL, "Investigation.kt",
            listOf(opt("询问知情人", "询问{target}"), opt("前往现场", "去{location}")),
            isCore = true, category = "调查发现",
        )
    }

    /** 106 核心模板。 */
    val core: List<EventTemplate> =
        dailyPool + lifeEvents + relationshipEvents + childhoodEvents +
            crowdEvents + travelEvents + hazardEvents + mainQuest + sideQuests + investigations

    // ---------- 扩展 33 ----------
    // 秘境层 23（SecretRealms：6 秘境 3+3+4+4+4+5 层；秘境/小千/大千/星球程序化，层数以注册为准）
    private val secretRealmLayers: List<EventTemplate> = run {
        val realmLayerCounts = listOf(3, 3, 4, 4, 4, 5)
        realmLayerCounts.flatMapIndexed { ri, layers ->
            (1..layers).map { layer ->
                EventTemplate(
                    "secret-realm-%d-%d".format(ri + 1, layer), EventTier.LIFE,
                    "秘境${ri + 1}·第${layer}层",
                    setOf("秘境", "地点:秘境", "境界"), EventScope.WORLD, "SecretRealms.kt",
                    listOf(
                        opt("深入探索", "去{location}"),
                        opt("原地修炼", "修炼"),
                        opt("撤出秘境", "逃跑"),
                    ),
                    isCore = false, category = "秘境层", deliveryLayer = DeliveryLayer.BOTH,
                )
            }
        }
    }

    // 犯罪模板 5（Consequences.kt）
    private val crimeEvents = listOf("行窃被抓", "斗殴伤人", "抗税", "私贩盐铁", "夜闯民宅").mapIndexed { i, title ->
        EventTemplate(
            "crime-%02d".format(i + 1), EventTier.LIFE, title,
            setOf("犯罪", "关系:官府", "恶名"), EventScope.WORLD, "Consequences.kt",
            listOf(opt("束手就擒", "休息"), opt("夺路而逃", "逃跑"), opt("动手反抗", "搏斗")),
            isCore = false, category = "犯罪模板",
        )
    }

    // 偷袭处置 5（War/Consequences）
    private val ambushEvents = listOf("放走偷袭者", "扭送官府", "索赔了事", "以牙还牙", "收为耳目").mapIndexed { i, title ->
        EventTemplate(
            "ambush-%02d".format(i + 1), EventTier.DAILY, "偷袭处置·$title",
            setOf("偷袭", "关系:旧怨"), EventScope.WORLD, "Consequences.kt/War.kt",
            listOf(opt("当面质问", "询问{target}"), opt("动手处置", "攻击{target}")),
            isCore = false, category = "偷袭处置",
        )
    }

    /** 33 扩展模板（秘境23+犯罪5+偷袭5）。 */
    val extension: List<EventTemplate> = secretRealmLayers + crimeEvents + ambushEvents

    /** 139 = 106 核心 + 33 扩展。 */
    val all: List<EventTemplate> = core + extension

    // ---------- 框架扩展（百州大势，不计入 139） ----------
    /**
     * 百州框架大势类别：国家兴亡/门派诞生更替/建村→镇→城→国/占地/贸易/
     * 国家—修仙关系变化/无主地争夺/跨州连锁。统计层投放为主（远州只报纪事），
     * 玩家所在州与自建聚落走详细层。无真引擎指令者明示未开放，不冒充已接线。
     */
    val grandFramework: List<EventTemplate> = listOf(
        EventTemplate(
            "grand-nation-founded", EventTier.GRAND, "新国建立",
            setOf("大势", "国家", "无主地"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(opt("打听详情", "打听消息"), unavail("干预立国", "国家演化干预未开放")),
            isCore = false, isFrameworkExtension = true, category = "国家兴亡",
            deliveryLayer = DeliveryLayer.STATISTICAL,
        ),
        EventTemplate(
            "grand-nation-fallen", EventTier.GRAND, "国家灭亡",
            setOf("大势", "国家", "隐患:大战"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(opt("打听详情", "打听消息"), opt("囤积物资", "买{item}")),
            isCore = false, isFrameworkExtension = true, category = "国家兴亡",
            deliveryLayer = DeliveryLayer.STATISTICAL,
        ),
        EventTemplate(
            "grand-nation-split-merge", EventTier.GRAND, "国家分裂/兼并",
            setOf("大势", "国家"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(opt("打听详情", "打听消息")),
            isCore = false, isFrameworkExtension = true, category = "国家兴亡",
            deliveryLayer = DeliveryLayer.STATISTICAL,
        ),
        EventTemplate(
            "grand-sect-founded", EventTier.GRAND, "门派诞生",
            setOf("大势", "门派", "无主地"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(opt("打听详情", "打听消息"), unavail("拜入新门派", "新门派拜入未开放")),
            isCore = false, isFrameworkExtension = true, category = "门派诞生更替",
            deliveryLayer = DeliveryLayer.BOTH,
        ),
        EventTemplate(
            "grand-sect-replaced", EventTier.GRAND, "门派更替/灭亡",
            setOf("大势", "门派", "隐患:宗门"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(opt("打听详情", "打听消息")),
            isCore = false, isFrameworkExtension = true, category = "门派诞生更替",
            deliveryLayer = DeliveryLayer.STATISTICAL,
        ),
        EventTemplate(
            "grand-player-village", EventTier.GRAND, "玩家建村",
            setOf("大势", "建国链", "无主地"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(unavail("在无主地建村", "建村未开放"), opt("先行探路", "去{location}")),
            isCore = false, isFrameworkExtension = true, category = "建村镇城国",
            deliveryLayer = DeliveryLayer.DETAILED,
        ),
        EventTemplate(
            "grand-player-town", EventTier.GRAND, "村升镇",
            setOf("大势", "建国链"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(unavail("申请升镇", "聚落晋升未开放")),
            isCore = false, isFrameworkExtension = true, category = "建村镇城国",
            deliveryLayer = DeliveryLayer.DETAILED,
        ),
        EventTemplate(
            "grand-player-city", EventTier.GRAND, "镇升城",
            setOf("大势", "建国链"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(unavail("申请升城", "聚落晋升未开放")),
            isCore = false, isFrameworkExtension = true, category = "建村镇城国",
            deliveryLayer = DeliveryLayer.DETAILED,
        ),
        EventTemplate(
            "grand-player-nation", EventTier.GRAND, "城升国·建国",
            setOf("大势", "建国链", "国家"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(unavail("宣布建国", "建国未开放")),
            isCore = false, isFrameworkExtension = true, category = "建村镇城国",
            deliveryLayer = DeliveryLayer.DETAILED,
        ),
        EventTemplate(
            "grand-territory-claim", EventTier.GRAND, "占地/无主地争夺",
            setOf("大势", "无主地", "占地"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(opt("前往争夺地", "去{location}"), unavail("圈占无主地", "占地未开放")),
            isCore = false, isFrameworkExtension = true, category = "占地贸易",
            deliveryLayer = DeliveryLayer.BOTH,
        ),
        EventTemplate(
            "grand-trade-route", EventTier.GRAND, "跨州贸易开通/断绝",
            setOf("大势", "贸易", "物价"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(opt("查看物价", "看物价"), opt("买卖货物", "卖{item}")),
            isCore = false, isFrameworkExtension = true, category = "占地贸易",
            deliveryLayer = DeliveryLayer.BOTH,
        ),
        EventTemplate(
            "grand-nation-cultivation-shift", EventTier.GRAND, "国家—修仙关系变化（供奉/合作/傀儡/修仙为主）",
            setOf("大势", "国家", "修仙关系"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(opt("打听详情", "打听消息"), unavail("介入国家—修仙关系", "关系干预未开放")),
            isCore = false, isFrameworkExtension = true, category = "国家-修仙关系",
            deliveryLayer = DeliveryLayer.STATISTICAL,
        ),
        EventTemplate(
            "grand-cross-region-chain", EventTier.GRAND, "跨州连锁（邻州大势波及本州）",
            setOf("大势", "跨州", "流言"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(opt("打听流言", "打听消息"), opt("查看物价", "看物价")),
            isCore = false, isFrameworkExtension = true, category = "跨州连锁",
            deliveryLayer = DeliveryLayer.BOTH,
        ),
        EventTemplate(
            "grand-realm-generation", EventTier.GRAND, "秘境/小千/大千/星球程序化生成纪事",
            setOf("大势", "秘境", "程序化"), EventScope.WORLD, "框架扩展·百州（非现有模板）",
            listOf(opt("前往秘境入口", "去{location}"), unavail("跨界前往大千/星球", "跨界未开放")),
            isCore = false, isFrameworkExtension = true, category = "秘境程序化",
            deliveryLayer = DeliveryLayer.STATISTICAL,
        ),
    )

    init {
        require(core.size == 106) { "核心模板须为 106，实为 ${core.size}" }
        require(extension.size == 33) { "扩展模板须为 33，实为 ${extension.size}" }
        require(all.size == 139) { "模板合计须为 139，实为 ${all.size}" }
        require(all.map { it.id }.toSet().size == all.size) { "模板 id 重复" }
        require(grandFramework.none { it.isCore } && grandFramework.all { it.isFrameworkExtension }) {
            "框架扩展不得冒充核心"
        }
        require(grandFramework.map { it.id }.intersect(all.map { it.id }.toSet()).isEmpty()) {
            "框架扩展 id 不得与 139 模板重叠"
        }
    }

    fun byId(id: String): EventTemplate? =
        all.firstOrNull { it.id == id } ?: grandFramework.firstOrNull { it.id == id }

    fun byTier(tier: EventTier): List<EventTemplate> = all.filter { it.tier == tier }

    /** 按投放层取模板：详细层逐人 / 统计层大势纪事（含框架扩展）。 */
    fun byDeliveryLayer(layer: DeliveryLayer): List<EventTemplate> =
        (all + grandFramework).filter { it.deliveryLayer == layer || it.deliveryLayer == DeliveryLayer.BOTH }
}
