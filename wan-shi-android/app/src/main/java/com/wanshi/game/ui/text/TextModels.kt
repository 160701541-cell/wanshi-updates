package com.wanshi.game.ui

/**
 * 《万世》纯文字版数据契约（batch3 子路G，规格 §七 数据契约）。
 *
 * 页面只读本文件 ViewState 快照，行动只发指令字符串经 onCommand
 * 回整合层 runAction -> WorldEngine.perform 同源结算，页面不改数值。
 * 旧字段（子路C）位置与语义不变，新字段全部带默认值可选追加，
 * 旧整合代码零改动可编译；整合层有真数据后填入即解锁对应页，
 * 未填的页明示「待接线」空状态，不编造（规格铁律 1/3）。
 * 扩展原则：新系统只加字段/注册页，不改骨架（规格 7.1）。
 */

// ------------------------------------------------------------ 基础件

/**
 * 一条可执行选项：label 给玩家看，command 原样发引擎。
 * consequence=后果提示（C03 右侧，如「耗体力10」）；
 * disabledReason 非空且 enabled=false 时明示禁用原因（规格 C03）；
 * kind=机会牌类型印章字（机缘/隐患/日常，C04）。
 */
data class TextOption(
    val label: String,
    val detail: String = "",
    val command: String,
    val enabled: Boolean = true,
    val consequence: String = "",
    val disabledReason: String = "",
    val kind: String = ""
)

/**
 * 文字舆图一个地点。tier: 0=当前一带 1=县府/远方重镇
 * 2=州（眼界未解锁 locked=true 只显轮廓传闻）3=天下（百州百国）。
 * estimate=距离/路况/耗时明码；hasQuest=真任务地点才画金菱形，
 * 匹配不到整合层不得置 true（规格 P10 数据真）。
 */
data class TextPlace(
    val name: String,
    val detail: String = "",
    val estimate: String = "",
    val command: String = "",
    val isCurrent: Boolean = false,
    val tier: Int = 0,
    val locked: Boolean = false,
    val rumor: String = "",
    val distanceText: String = "",
    val roadText: String = "",
    val priceText: String = "",
    val nationName: String = "",
    val factionName: String = "",
    val hasQuest: Boolean = false
)

/**
 * 人物一行/一卡。favor/grudge/trust 为 null=整合层未给三值，
 * UI 只显关系档文字不画假微条；knownRealmText 空=境界不可见
 * （规格：境界默认看不见，探查后才填上次所知）。
 */
data class TextPerson(
    val name: String,
    val relationLabel: String,
    val detail: String = "",
    val command: String = "",
    val present: Boolean = false,
    val id: String = "",
    val occupation: String = "",
    val locationName: String = "",
    val favor: Int? = null,
    val grudge: Int? = null,
    val trust: Int? = null,
    val relationTier: String = "",
    val lastContact: String = "",
    val knownRealmText: String = "",
    val isFamily: Boolean = false,
    val isFoe: Boolean = false,
    val factionName: String = "",
    /** 赠礼真指令（如「送炊饼给王婆子」）；空=P08 赠礼禁用明示。 */
    val giftCommand: String = "",
    /** 神识探查真指令；空=P08 探查禁用明示（范围内必被发现）。 */
    val probeCommand: String = ""
)

/**
 * 行囊物品。category: 药品/装备/材料/关键（空=未分类只进「全部」）；
 * 各操作 command 空=该操作未接线不出现按钮；keyItem=true 禁赠明示。
 */
data class TextItem(
    val name: String,
    val count: Int,
    val detail: String = "",
    val command: String = "",
    val category: String = "",
    val equipCommand: String = "",
    val giftCommand: String = "",
    val sellCommand: String = "",
    val keyItem: Boolean = false
)

/** 账本明码一行（C06）：名目—数值—涨跌；detail=来源明细点开看。 */
data class TextLedgerLine(
    val label: String,
    val amountText: String,
    val deltaText: String = "",
    val detail: String = ""
)

/** 叙事段（C02）：kind=场景/事件/机缘/隐患/回响，决定类型色签。 */
data class TextNarrativePara(val kind: String, val text: String)

/** 对话一行（C10）：fromPlayer 右黛青底，NPC 左卡片底。 */
data class TextDialogueLine(val fromPlayer: Boolean, val text: String)

/** 通道徽标状态（C18）：真对话/离线回应/通道繁忙。 */
enum class TextChannel(val label: String) {
    LIVE("真对话"), OFFLINE("离线回应"), BUSY("通道繁忙")
}

/** 惩罚量表（menaces，P05/P21）：value/max 真数值才填。 */
data class TextMenace(val label: String, val value: Int, val max: Int = 100)

// ------------------------------------------------------------ 详情页数据

/** 任务（P11/P22）：placeName/personName 为真目标，空=未指明不假导。 */
data class TextQuest(
    val title: String,
    val detail: String = "",
    val progressText: String = "",
    val nextStep: String = "",
    val sourceName: String = "",
    val placeName: String = "",
    val personName: String = "",
    val rewardText: String = "",
    val abandonCommand: String = "",
    val kind: String = "" // 主线/支线/调查
)

/** 势力/宗门（P12）：行动 command 空=未开放明示禁用。 */
data class TextFaction(
    val name: String,
    val kind: String = "", // 宗门/门派/宗教/帮派
    val detail: String = "",
    val powerText: String = "",
    val relationText: String = "",
    val memberNames: List<String> = emptyList(),
    val joinCommand: String = "",
    val questCommand: String = "",
    val hostileCommand: String = ""
)

/** 国势（P13）：统计层真数字由整合层填，空字段不显示该行。 */
data class TextNation(
    val name: String,
    val populationText: String = "",
    val grainTaxText: String = "",
    val prosperityText: String = "",
    val safetyText: String = "",
    val banditText: String = "",
    val cultivationRelationText: String = "",
    val rulerText: String = "",
    val recentEvents: List<String> = emptyList(),
    val playerRuled: Boolean = false
)

/** 商店商品行（P16）：priceText=今日价真值，trend=涨/跌/平。 */
data class TextShopItem(
    val name: String,
    val priceText: String = "",
    val stock: Int = -1, // -1=整合层未给库存，不显示
    val trend: String = "",
    val buyCommand: String = "",
    val sellCommand: String = "",
    /**
     * true=宿主确认数量语法（如「买炊饼:2」）真接线，页面才放数量步进
     * 并拼 ":数量"；false=只发 buyCommand 原样，不拼未核实语法。
     */
    val supportsQty: Boolean = false
)

/** 商队路线（P17）：提案制，confirmCommand 空=组队出发未开放明示。 */
data class TextCaravanRoute(
    val fromName: String,
    val toName: String,
    val distanceText: String = "",
    val roadText: String = "",
    val priceGapText: String = "",
    val proposalText: String = "",
    val confirmCommand: String = "",
    /** 自行前往真指令（「去<地点>」）；与组队出发分开，不冒充商队结算。 */
    val travelCommand: String = ""
)

/** 秘境入口卡（P12）：named=false 只显层数/门槛，不编造秘境名。 */
data class TextSecretRealm(
    val title: String,
    val detail: String = "",
    val entryCommand: String = ""
)

/** 修炼面板（P14）：layerProgress 0..1 为当前层进度真值。 */
data class TextCultivationInfo(
    val realmText: String = "",
    val layer: Int = 0,
    val layerMax: Int = 12,
    val layerProgress: Float = 0f,
    val techniques: List<String> = emptyList(),
    val karmaText: String = "",
    val breakthroughText: String = "",
    val breakthroughCommand: String = "",
    /** 闭关快进真指令；空=P14 闭关禁用明示。 */
    val seclusionCommand: String = "",
    /** 丹药辅助真指令；空=P14 丹药禁用明示。 */
    val elixirCommand: String = ""
)

/** 战斗状态（P15）：moves 为已学招式选项，未解锁带 disabledReason。 */
data class TextCombatInfo(
    val enemyName: String,
    val enemyStateText: String = "",
    val selfStateText: String = "",
    val moves: List<TextOption> = emptyList(),
    val items: List<TextOption> = emptyList(),
    val log: List<String> = emptyList()
)

/** 惩罚区（P21）：kind=大牢/养伤/心魔。 */
data class TextPunishmentInfo(
    val kind: String,
    val title: String,
    val detail: String = "",
    val remainingText: String = "",
    val progress: Float = 0f,
    val options: List<TextOption> = emptyList()
)

/** 开局出身卡（P02）：command 空=该出身未接线不可选明示。 */
data class TextOrigin(
    val name: String,
    val familyText: String = "",
    val birthplaceText: String = "",
    val relationsText: String = "",
    val childhoodText: String = "",
    val command: String = ""
)

/** 世界生成（P03）：stages 为真阶段名，progress 为真进度 0..1。 */
data class TextWorldGenInfo(
    val seedText: String = "",
    val stageText: String = "",
    val progress: Float = 0f,
    val summaryLines: List<String> = emptyList(),
    val done: Boolean = false
)

/** 存档槽（P19）：load/delete command 空=未接线禁用明示。 */
data class TextSaveSlot(
    val title: String,
    val detail: String = "",
    val loadCommand: String = "",
    val deleteCommand: String = ""
)

/** 死亡/轮回（P20）：options 为魂穿/身穿/全新人生真指令。 */
data class TextDeathInfo(
    val name: String,
    val summary: String = "",
    val causeText: String = "",
    val ledger: List<TextLedgerLine> = emptyList(),
    val inheritanceText: String = "",
    val options: List<TextOption> = emptyList()
)

/** 页面级状态（规格通用状态）：loading/error 由整合层置位。 */
data class TextPageState(
    val loading: Boolean = false,
    val loadingText: String = "生成中…",
    val errorText: String = "",
    /** 错误态重试真指令；空=只给「离线继续」关掉错误层。 */
    val retryCommand: String = ""
)

/**
 * 人物创建数据（P04）：选项与确认指令模板全由宿主给真值，
 * 模板占位 {name}/{gender}/{age}/{talent}，页面只替换已选值发送；
 * confirmTemplate 空=确认钮禁用明示，不摆假表单。
 */
data class TextCreateInfo(
    val nameOptions: List<String> = emptyList(),
    val genderOptions: List<String> = emptyList(),
    val ageOptions: List<String> = emptyList(),
    val talentOptions: List<String> = emptyList(),
    val attributeLines: List<TextLedgerLine> = emptyList(),
    val confirmTemplate: String = "",
    val rerollNote: String = ""
)

/**
 * 设置页能力位（P18）：只有宿主真接线才置 true，页面才摆对应控件；
 * 未接线明示待接线，不摆假开关（规格铁律 1）。
 */
data class TextSettingsCaps(
    val volumeWired: Boolean = false,   // 音量滑杆落 GameSettings+音频引擎
    val clockWired: Boolean = false,    // 世界时钟自动推进开关落引擎
    val difficultyOptions: List<String> = emptyList(), // 非空才显难度分段
    val dialogueModelName: String = "glm-4-flash-250414",
    val dialogueKeyWired: Boolean = false // Key 填入/连通测试回调已接
)

// ------------------------------------------------------------ 整页状态

/**
 * 文字版整页数据。州/国字段预留：provinceName/countryName 为空表示
 * 眼界未及，UI 只显传闻轮廓。hourValue=-1 未给时辰（昼夜套按昼）。
 * showTitle=true 才进 P01 标题流程（整合层 opt-in，默认直达主屏，
 * 不改变现有开局即文字世界的已交付行为）。
 */
data class TextUiState(
    // 顶部状态行
    val playerName: String,
    val locationName: String,
    val countyName: String = "",
    val prefectureName: String = "",
    val provinceName: String = "",
    val countryName: String = "",
    val dateText: String = "",
    val hourText: String = "",
    val weatherText: String = "",
    val seasonText: String = "",
    val realmText: String = "",
    val silverText: String = "",
    val staminaText: String = "",
    val healthText: String = "",
    // 世界页
    val narrativeBrief: String = "",   // 篇幅=简洁
    val narrative: String = "",        // 篇幅=标准
    val narrativeDetail: String = "",  // 篇幅=小说（长叙事，旧字段名保留兼容）
    val narrativeNovel: String = "",   // 篇幅=小说优先取此，空则回退 narrativeDetail
    val streamNarrative: Boolean = false, // 本回合叙事流式逐字呈现（整合层置位）
    val objectiveText: String = "",
    val opportunityCards: List<TextOption> = emptyList(),
    val contextOptions: List<TextOption> = emptyList(),
    val places: List<TextPlace> = emptyList(),
    // 行囊页
    val equippedText: String = "",
    val items: List<TextItem> = emptyList(),
    // 人物页双栏 + 账本
    val family: List<TextPerson> = emptyList(),
    val relations: List<TextPerson> = emptyList(),
    val ledger: List<TextLedgerLine> = emptyList(),
    // 纪事页
    val journal: List<String> = emptyList(),
    // 反馈横幅（latestResult）
    val latestResult: String = "",
    // ---- 子路G 按规格新增（全部可选，整合层逐步填真数据）----
    val hourValue: Int = -1,
    val offline: Boolean = false,
    val narrativeParas: List<TextNarrativePara> = emptyList(),
    val presentPeople: List<TextPerson> = emptyList(),
    val menaces: List<TextMenace> = emptyList(),
    val channel: TextChannel = TextChannel.OFFLINE,
    val dialogueNpc: TextPerson? = null,
    val dialogueLines: List<TextDialogueLine> = emptyList(),
    val dialogueTopics: List<TextOption> = emptyList(),
    val quests: List<TextQuest> = emptyList(),
    val worldJournal: List<String> = emptyList(), // 天下：流言/势力动态/征兆
    val factions: List<TextFaction> = emptyList(),
    val nation: TextNation? = null,
    val cultivation: TextCultivationInfo? = null,
    val combat: TextCombatInfo? = null,
    val shopName: String = "",
    val shopKeeperText: String = "",
    val shopItems: List<TextShopItem> = emptyList(),
    val caravanRoutes: List<TextCaravanRoute> = emptyList(),
    val punishment: TextPunishmentInfo? = null,
    val origins: List<TextOrigin> = emptyList(),
    val worldGen: TextWorldGenInfo? = null,
    val saveSlots: List<TextSaveSlot> = emptyList(),
    val death: TextDeathInfo? = null,
    val capacityText: String = "",
    val capacityProgress: Float = -1f, // <0 未给负重，不画条
    val versionText: String = "",
    val updateText: String = "",
    val hasSave: Boolean = true,
    val showTitle: Boolean = false,
    val pageState: TextPageState = TextPageState(),
    // ---- batch4 B路：22页真数据组装新增（全部可选）----
    /** 眼界内诸国（P13 列表，统计层真数字）；nation=当前所在国。 */
    val nations: List<TextNation> = emptyList(),
    /** 秘境入口（P12，程序化接口真层数，未具名不编造名）。 */
    val secretRealms: List<TextSecretRealm> = emptyList(),
    /** 势力页注脚（占位势力计数等真口径说明）。 */
    val factionNoteText: String = "",
    /** 人物创建（P04）；null=宿主未给创建数据，页面明示。 */
    val createInfo: TextCreateInfo? = null,
    /** 设置能力位（P18）。 */
    val settingsCaps: TextSettingsCaps = TextSettingsCaps(),
    /** bug 码导出真指令（P01/P19）；空=不摆入口。 */
    val bugReportCommand: String = ""
)

/** 文字版 UI 设置快照（设置页回调整合层落 GameSettings）。 */
data class TextUiSettings(
    val fontScale: Float = 1.0f,
    val narrativeDetail: Int = 1,
    val autoAdvance: Boolean = false,
    val themeMode: Int = 0, // 0跟随时辰 1锁昼 2锁夜
    val motionEnabled: Boolean = true,
    val typingSpeed: Int = 1, // 0慢15字/秒 1常30字/秒 2快60字/秒
    // batch4 B路：宿主能力位为真时才在 P18 显示并回写
    val masterVolume: Float = 1.0f,
    val musicVolume: Float = 0.75f,
    val sfxVolume: Float = 1.0f,
    val worldClockAuto: Boolean = true, // 世界时钟自动推进（现实5分钟=1天）
    val difficultyIndex: Int = 0
)

// ------------------------------------------------------------ 宿主契约

/**
 * 自身账真值（业障/恶名/伤势 0..100 + 通缉），宿主从引擎状态映射；
 * 组装层据此生成 menaces 量表、P21 惩罚区、P14 业障文案与账本行。
 * null=宿主未给，相关页只显空状态不编造数值。
 */
data class TextHostSelf(
    val karma: Int,
    val notoriety: Int,
    val injury: Int,
    val wanted: Boolean = false
)

/**
 * 宿主契约（batch4 B路）：A 路在 MainActivity 只填「引擎独有真值」，
 * 其余 22 页数据由 TextDataAssembly 从文字层
 * （TextWorld/TextNpcGen/TextPopulation/TextLedger/TextEvents/TextCards）
 * 组装。字段全带默认值，宿主可逐步填；未填字段对应页走空状态明示，
 * 不编造。逐字段说明与接线清单见 batch4/README-B.md。
 */
data class TextHostState(
    // 世界坐标与时钟（昼夜套/机会牌/舆图眼界全靠这组）
    val worldSeed: Long = 0L,
    val day: Int = 0,
    val hour: Int = -1, // 0..23；-1=未给时辰，昼夜套按昼
    val weatherText: String = "",
    val seasonText: String = "",
    val dateText: String = "",
    /** 宿主时辰文案（如「午时 12:30」）；非空优先于组装层「12时」。 */
    val hourText: String = "",
    val realmTier: Int = 0,     // 眼界境界档 0=凡人
    val identityRank: Int = 0,  // 眼界身份档 0=布衣
    // 玩家与状态行
    val playerName: String = "",
    val locationName: String = "",
    val countyName: String = "",
    val prefectureName: String = "",
    val provinceName: String = "",
    val countryName: String = "",
    val realmText: String = "",
    val silverText: String = "",
    val staminaText: String = "",
    val healthText: String = "",
    val self: TextHostSelf? = null,
    // 叙事与主屏
    val narrativeBrief: String = "",
    val narrative: String = "",
    val narrativeDetail: String = "",
    val narrativeNovel: String = "",
    val narrativeParas: List<TextNarrativePara> = emptyList(),
    val streamNarrative: Boolean = false,
    val latestResult: String = "",
    val objectiveText: String = "",
    val objectivePlaceName: String = "",
    /** 机会牌兜底（宿主真行动）；组装层抽牌为空时才用，不抢真抽牌。 */
    val opportunityCardsFallback: List<TextOption> = emptyList(),
    /** 额外量表（警戒等引擎独有）；组装层三量表之后追加。 */
    val extraMenaces: List<TextMenace> = emptyList(),
    /** 情境选项覆盖；空=组装层按机会牌模板生成（≤6，真指令）。 */
    val contextOptions: List<TextOption> = emptyList(),
    /** 「下一时辰」推进真指令；非空时组装层置于情境选项首位。 */
    val nextHourCommand: String = "",
    val hazardTags: Set<String> = emptySet(),   // 如「隐患:饥荒」，机会牌加权
    val relationTags: Set<String> = emptySet(), // 如「关系:旧怨」
    val extraCardTags: Set<String> = emptySet(),
    // 人物（favor/grudge/trust 给真值才画三值；gift/probe 指令空=禁用明示）
    val presentPeople: List<TextPerson> = emptyList(),
    val family: List<TextPerson> = emptyList(),
    val relations: List<TextPerson> = emptyList(),
    val ledger: List<TextLedgerLine> = emptyList(),
    // 对话
    val dialogueNpc: TextPerson? = null,
    val dialogueLines: List<TextDialogueLine> = emptyList(),
    val dialogueTopics: List<TextOption> = emptyList(),
    val channel: TextChannel = TextChannel.OFFLINE,
    val offline: Boolean = false,
    // 行囊
    val equippedText: String = "",
    val items: List<TextItem> = emptyList(),
    val capacityText: String = "",
    val capacityProgress: Float = -1f,
    /** true=「卖<物品>」指令宿主确认真接线，组装层才给行囊出售钮。 */
    val bagSellWired: Boolean = false,
    // 舆图覆盖（空=组装层用 TextWorld 17 地点+州+国；非空则合并补层）
    val places: List<TextPlace> = emptyList(),
    val questPlaceNames: Set<String> = emptySet(), // 真任务地点才画金菱形
    // 纪事/任务/天下
    val journal: List<String> = emptyList(),
    val quests: List<TextQuest> = emptyList(),
    val worldJournal: List<String> = emptyList(),
    /** 隐患真状态行（组装层只显征兆/爆发，潜伏不露）；格式「标题|阶段|地点」。 */
    val hazardLines: List<String> = emptyList(),
    /** 已到期回响行（宿主用 TextLedger.echoFeedback 生成后传入）。 */
    val echoLines: List<String> = emptyList(),
    // 势力/国势覆盖（空=组装层用 TextWorld 具名势力/生成国；非空按名合并）
    val factions: List<TextFaction> = emptyList(),
    val nation: TextNation? = null,
    val nationEvents: List<String> = emptyList(),
    val secretRealmEntryCommands: Map<String, String> = emptyMap(), // secret_0->指令
    // 修炼/战斗
    /** 引擎惩罚真状态覆盖（被俘剩余天数/赎金逃脱选项）；非空优先于组装层量表判定。 */
    val punishment: TextPunishmentInfo? = null,
    val cultivation: TextCultivationInfo? = null,
    val combat: TextCombatInfo? = null,
    // 商店/商队（价格库存只有引擎经济知道，宿主必须给真值）
    val shopName: String = "",
    val shopKeeperText: String = "",
    val shopItems: List<TextShopItem> = emptyList(),
    /** true=「买<物>」/「卖<物>」宿主确认真接线，组装层才补买卖指令。 */
    val shopTradeWired: Boolean = false,
    /** 商队组队出发指令，键「起点->终点」；缺键=该路线组队未开放明示。 */
    val caravanConfirmCommands: Map<String, String> = emptyMap(),
    // 开局/存档/死亡/标题
    val origins: List<TextOrigin> = emptyList(),
    val worldGen: TextWorldGenInfo? = null,
    val createInfo: TextCreateInfo? = null,
    val saveSlots: List<TextSaveSlot> = emptyList(),
    val death: TextDeathInfo? = null,
    val versionText: String = "",
    val updateText: String = "",
    val hasSave: Boolean = true,
    val showTitle: Boolean = false,
    val bugReportCommand: String = "",
    // 设置能力与页面状态
    val settingsCaps: TextSettingsCaps = TextSettingsCaps(),
    val pageState: TextPageState = TextPageState()
)
