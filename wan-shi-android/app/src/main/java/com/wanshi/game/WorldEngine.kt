package com.wanshi.game

import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import com.wanshi.game.blackboard.CultivateSite

data class PersonState(
    val id: String, val name: String, val occupation: String,
    var mood: Int = 60, var fatigue: Int = 10, var affinity: Int = 0,
    var location: String = "柳溪镇", var lastMemory: String = "尚未与你相识",
    var activity: String = "忙于自己的生活", var wealth: Int = 20, var goal: String = "维持生计",
    // Long-term conversation memory (see NpcMemories); lastMemory stays as
    // the most-recent one-liner for existing UI and old saves.
    val memories: MutableList<NpcMemory> = mutableListOf()
)

data class GameState(
    var name: String = "沈知远", var age: Int = 16,
    var background: String = "柳溪镇普通人家",
    var year: Int = 1286, var month: Int = 1, var day: Int = 1,
    var hour: Int = 7, var minute: Int = 0, var location: String = "柳溪镇",
    var silver: Int = 30, var health: Int = 90, var stamina: Int = 85,
    var hunger: Int = 15, var literacy: Int = 10, var herbalism: Int = 0,
    var cultivation: Int = 0,
    var mainQuestStage: Int = 1,
    var mainQuestChoice: String = "",
    var inventory: MutableMap<String, Int> = mutableMapOf("粗粮饼" to 2),
    // 装备位 (ItemUse 十件切片): 空=未装备, Combat 派生加成只认装备位+持有。
    var equippedWeapon: String = "",
    var equippedTool: String = "",
    var equippedClothing: String = "",
    var marketStock: MutableMap<String, Int> = ItemCatalog.initialMarketStock(),
    var marketPrices: MutableMap<String, Int> = ItemCatalog.all.associate { it.name to it.basePrice }.toMutableMap(),
    var specialtyMarketStock: MutableMap<String, Int> = ItemCatalog.initialSpecialtyStock(),
    val people: MutableList<PersonState> = mutableListOf(
        PersonState("npc_vendor", "周掌柜", "商贩"),
        PersonState("npc_farmer", "赵伯", "农户"),
        PersonState("npc_scholar", "许秀才", "读书人", wealth = 300),
        PersonState("npc_healer", "陈郎中", "医者", wealth = 600),
        PersonState("npc_craftsman", "孙木匠", "工匠", wealth = 800),
        PersonState("npc_cultivator", "青衣修士", "修士", wealth = 2500),
        PersonState("npc_fisher", "吴老三", "渔户", location = "溪边", wealth = 16, goal = "靠捕鱼养家"),
        PersonState("npc_herbalist", "林婶", "药农", location = "镇外田地", wealth = 24, goal = "采药制药供女儿读书"),
        PersonState("npc_hunter", "赵山", "猎户", location = "山林", wealth = 19, goal = "攒钱置办新弓"),
        PersonState("npc_fair_keeper", "玄市执事", "修士商贩", location = "修仙坊市", wealth = 12000, goal = "维持坊市秩序与灵材流通"),
        PersonState("npc_county_merchant", "钱掌柜", "县城商贩", location = "青河县", wealth = 1500, goal = "把县里的粮木贩往府城"),
        PersonState("npc_prefecture_merchant", "陆东家", "府城商贩", location = "临江府", wealth = 4000, goal = "收药材家具供府城大户"),
        // P4.9 百州区域 NPC：人设框架见 Regions.personas。
        PersonState("npc_border_merchant", "韩铁山", "边塞商贩", location = "北境边塞", wealth = 2600, goal = "把边塞皮货马匹贩往内地"),
        PersonState("npc_border_guard", "罗铮", "边军守卒", location = "北境边塞", wealth = 120, goal = "守好烽火台，攒军饷回家"),
        PersonState("npc_valley_healer", "苏青囊", "药谷医者", location = "南疆药谷", wealth = 900, goal = "守百草堂，寻一味能解瘴毒的药引"),
        PersonState("npc_valley_picker", "阿篱", "采药人", location = "南疆药谷", wealth = 45, goal = "攒钱去临江府开药铺"),
        PersonState("npc_port_merchant", "沈潮生", "渔港商贩", location = "东海渔港", wealth = 5200, goal = "垄断渔港收购，把珍珠贩往府城"),
        PersonState("npc_port_boatman", "郑大橹", "船老大", location = "东海渔港", wealth = 210, goal = "带港上后生平安出海"),
        // P4.18 化形妖修：妖族势力的人形代表（见 Beasts.kt）。
        PersonState("npc_yao", "白璃", "化形妖修", location = "山林", wealth = 3000, goal = "守山林领地，护族中幼兽")
    ),
    val journal: MutableList<String> = mutableListOf("你在柳溪镇醒来。早市刚刚开张。"),
    // Origin household and childhood; empty only transiently for old saves,
    // which init below backfills from background + name (see LifeBackgrounds).
    val family: MutableList<FamilyMember> = mutableListOf(),
    val childhood: MutableList<ChildhoodEvent> = mutableListOf(),
    // Ids of one-time relationship events already fired (see RelationshipEvents).
    val relationshipEvents: MutableList<String> = mutableListOf(),
    // P1.1 unified relationships keyed by target id (see Relationship.kt);
    // PersonState/FamilyMember affinity mirrors closeness for compatibility.
    val relationships: MutableMap<String, RelationshipState> = mutableMapOf(),
    // P1.4 relationship consequences: credit owed to merchants by npc id,
    // and last day each NPC granted work/help (once-a-day anti-farming).
    val npcDebts: MutableMap<String, Int> = mutableMapOf(),
    val npcFavorDays: MutableMap<String, Long> = mutableMapOf(),
    // P2.1 dialogue contexts keyed by NPC id (see DialogueContext.kt).
    val dialogueContexts: MutableMap<String, DialogueContext> = mutableMapOf(),
    // P2.3 fact-gated NPC knowledge/rumours keyed by NPC id (see FactGate.kt).
    val npcKnowledge: MutableMap<String, MutableList<KnowledgeEntry>> = mutableMapOf(),
    // P3.2 quest state graph: recorded clues, NPC quest knowledge and
    // the current non-terminal failure state (see QuestGraph.kt).
    val questClues: MutableList<QuestClue> = mutableListOf(),
    val questNpcKnowledge: MutableMap<String, String> = mutableMapOf(),
    var questFailure: String = "",
    // P3.3 investigation anti-farming log: action:target -> absolute day
    // last performed (see Investigation.kt).
    val investigationLog: MutableMap<String, Long> = mutableMapOf(),
    // P3.4 stealth alert at one place (see Stealth.kt); decays hourly.
    var alertLevel: Int = 0,
    var alertLocation: String = "",
    // P3.5 combat: injury grade 0..3, win/loss record, last result
    // (read by P3.6 echoes) and per-foe daily anti-farming log.
    var injuryLevel: Int = 0,
    var combatWins: Int = 0,
    var combatLosses: Int = 0,
    var lastCombatResult: String = "",
    val combatDays: MutableMap<String, Long> = mutableMapOf(),
    // P3.6 echoes: applied echo ids, town security and faction standing.
    val echoesApplied: MutableList<String> = mutableListOf(),
    var townSecurity: Int = 50,
    val factionStanding: MutableMap<String, Int> = mutableMapOf(),
    // P4.2 travel: per-route encounter cooldown day and last mode used.
    val travelLog: MutableMap<String, Long> = mutableMapOf(),
    var lastTravelMode: String = "",
    // P4.3 proficiency: skill points plus per-skill daily gain tracking
    // (anti-farming diminishing returns; see Skills.kt).
    val skills: MutableMap<String, Int> = mutableMapOf(),
    val skillGainDay: MutableMap<String, Long> = mutableMapOf(),
    val skillGainToday: MutableMap<String, Int> = mutableMapOf(),
    // P4.5 site capacity stock ("kind@location" -> stock) and the
    // absolute day recovery was last settled (see Weather.kt).
    val siteStock: MutableMap<String, Int> = mutableMapOf(),
    var siteStockDay: Long = -1,
    // P4.6 player illness grade 0..2 (see LifeCycle.kt).
    var playerIllness: Int = 0,
    // P5.1 world-clock anchor: real timestamp + game absolute minutes
    // at anchoring (see WorldClock.kt). 0/-1 = not anchored yet.
    var clockAnchorRealMs: Long = 0,
    var clockAnchorGameMinutes: Long = -1,
    // P5.1 play mode chosen at new-game start, locked for the life:
    // "single" (local world clock, offline) or "online" (server clock
    // calibration + shared world, PK/team; local fallback until the
    // server is ready). Old saves default to single.
    var gameMode: String = "single",
    // P5.2 lifespan & reincarnation (see Lifespan.kt).
    var lifeNumber: Int = 1,
    var pastLifeSummary: String = "",
    val karmaMarks: MutableList<String> = mutableListOf(),
    var dead: Boolean = false,
    var deathSummary: String = "",
    // P4.7 cultivation: successful breakthroughs lock the realm
    // (see Cultivation.kt); attempts/cooldown and the sect
    // invitation hook (P4.8) persist with the save.
    var realmBreakthroughs: Int = 0,
    var breakthroughAttempts: Int = 0,
    var lastBreakthroughDay: Long = -1,
    var sectInvitation: Boolean = false,
    // P4.8 mentorship & sect (see Sect.kt). Old saves: no master,
    // no sect. Daily gates prevent farming lessons/tasks.
    var masterId: String = "",
    var betrayedMasterId: String = "",
    var masterLessonDay: Long = -1,
    var masterTaskDay: Long = -1,
    var masterShelterDay: Long = -1,
    var sectId: String = "",
    var sectContribution: Int = 0,
    var sectTaskDay: Long = -1,
    var sectActivityDay: Long = -1,
    // P4.10 civics: exam rank/year/ban, tax debt/year, will heir
    // (see Civics.kt). Old saves: no rank, no debt, no will.
    var examRank: Int = 0,
    var examYear: Int = -1,
    var examBanUntilYear: Int = -1,
    var taxDebt: Int = 0,
    var taxYear: Int = -1,
    var willHeir: String = "",
    // P4.12 spirit-root test & techniques (see Techniques.kt).
    // Old saves: untested root, no techniques.
    var rootTested: Boolean = false,
    var rootTestDay: Long = -1,
    val techniques: MutableList<String> = mutableListOf(),
    var activeTechnique: String = "",
    var techniqueLessonDay: Long = -1,
    // P4.13 martial-arts & body-tempering tracks (see Martial.kt).
    // Old saves: no internal power, no body tempering.
    var martialPower: Int = 0,
    var martialBreakthroughs: Int = 0,
    var martialAttempts: Int = 0,
    var bodyPower: Int = 0,
    var bodyBreakthroughs: Int = 0,
    var bodyAttempts: Int = 0,
    // P4.14 jianghu sects, religion & disaster hazards (see Jianghu.kt).
    var martialSectId: String = "",
    var jianghuReputation: Int = 0,
    var martialSectTaskDay: Long = -1,
    var hazardFamine: Int = 0,
    var hazardCult: Int = 0,
    var hazardForest: Int = 0,
    var hazardWar: Int = 0,
    var hazardSectWar: Int = 0,
    var hazardCoup: Int = 0,
    var disasterMitigation: Int = 0,
    var lastDisasterDay: Long = -1,
    var warUntilDay: Long = -1,
    // P4.15 diplomacy matrix (see Diplomacy.kt).
    val diplomacyScores: MutableMap<String, Int> = mutableMapOf(),
    val diplomacyStatus: MutableMap<String, String> = mutableMapOf(),
    var envoyDay: Long = -1,
    // P4.16 market economy (see Economy.kt).
    var loanSilver: Int = 0,
    var loanDay: Long = -1,
    val properties: MutableList<String> = mutableListOf(),
    var rentUntilDay: Long = -1,
    var rentCollectDay: Long = -1,
    var guildMember: Boolean = false,
    var hireDay: Long = -1,
    val priceIndexHistory: MutableList<Int> = mutableListOf(),
    // P4.17 cultivation paths, karma & fortune (see Paths.kt).
    var cultivationPath: String = "zheng",
    var karma: Int = 0,
    var lastFortuneDay: Long = -1,
    // P4.18 妖兽生态与御兽（see Beasts.kt）。Old saves: herds
    // derive at 2/3 capacity, no pet.
    val beastHerds: MutableMap<String, Int> = mutableMapOf(),
    var petBeast: String = "",
    var petBond: Int = 0,
    var beastHuntDay: Long = -1,
    // P4.19 五门派与旁门14门 (see FiveSects.kt). Old saves: none.
    var fiveSectId: String = "",
    var fiveSectContribution: Int = 0,
    var fiveSectTaskDay: Long = -1,
    val sideDoors: MutableMap<String, Int> = mutableMapOf(),
    var sideDoorDay: Long = -1,
    // P4.20 势力生命周期与朝代更替 (see FactionLifecycle.kt).
    val customFactions: MutableList<String> = mutableListOf(),
    var playerFactionId: String = "",
    var dynastyName: String = "大晟",
    var dynastyFoundedYear: Int = 1200,
    var nationalFortune: Int = 70,
    // P4.21 领地沙盒 (see Territory.kt). Old saves: no holdings.
    val territories: MutableList<String> = mutableListOf(),
    var territoryDay: Long = -1,
    // P4.22 国家制度与政宗关系动态状态 (see Nations.kt).
    val nationStates: MutableList<String> = mutableListOf(),
    // P4.23 后代继承与灵根遗传 (see Succession.kt).
    var spouseName: String = "",
    val children: MutableList<String> = mutableListOf(),
    var childYear: Int = -1,
    // P4.24 丹药炼制与法宝谱系 (see Alchemy.kt).
    var furnaceTier: Int = 0,
    var pillToxicity: Int = 0,
    var alchemyDay: Long = -1,
    var alchemyAttempts: Int = 0,
    var artifactTier: Int = -1,
    var artifactNurture: Int = 0,
    var nurtureDay: Long = -1,
    // P4.25 秘境 (see SecretRealms.kt).
    val secretRealms: MutableList<String> = mutableListOf(),
    var secretRealmDay: Long = -1,
    // P4.26 自走棋战争/偷袭 (see War.kt). Old saves: no preset/army.
    var formationPreset: String = "均衡",
    var guardCount: Int = 0,
    var alertStance: Int = 0,
    val armyUnits: MutableList<String> = mutableListOf(),
    var grainStock: Int = 0,
    // 古代村落三制（常平仓/租佃/水利，see AncientVillage.kt）。
    // 老档空串走默认底仓；单串编码防字段膨胀。
    var ancientVillage: String = "",
    val warLog: MutableList<String> = mutableListOf(),
    var captiveUntilDay: Long = -1,
    var maimed: Int = 0,
    // P4.27 开局池子：继承点/跨世成就/本世天赋/广告抽取次数
    // (see StartPools.kt). Old saves: 0 points, none unlocked.
    var inheritancePoints: Int = 0,
    val achievements: MutableList<String> = mutableListOf(),
    val talents: MutableList<String> = mutableListOf(),
    var adDrawCredits: Int = 0,
    var adRewardDay: Long = -1,
    var adRewardCount: Int = 0,
    // P4.28 NPC 人口池：各地区人口统计 + 涌现具名人物记录
    // (see PopulationPool.kt). Old saves derive defaults.
    val populationPool: MutableMap<String, Int> = mutableMapOf(),
    val emergentNpcs: MutableList<String> = mutableListOf(),
    var populationDay: Long = -1,
    // P4.29 高自由度与因果后果：恶名/悬赏令/名声 (see Consequences.kt).
    var notoriety: Int = 0,
    var reputation: Int = 50,
    val bountyOrders: MutableList<String> = mutableListOf(),
    // 支线委托已接单（编码见 SideQuests.Active）。
    val sideQuests: MutableList<String> = mutableListOf(),
    var bountyHunterDay: Long = -1,
    var blackMarketDay: Long = -1,
    // P4.30 事件池与经营产业 (see FreeWorld.kt).
    var businessTier: Int = 0,
    var businessType: String = "",
    var businessReputation: Int = 50,
    var employees: Int = 0,
    var businessDay: Long = -1,
    val eventCooldowns: MutableMap<String, Long> = mutableMapOf(),
    // P4.31 仕途皇权：官职/军功/封地 (see Court.kt).
    var courtRank: Int = 0,
    var merit: Int = 0,
    var fief: String = "",
    var courtDay: Long = -1,
    var fiefDay: Long = -1,
    // P4.32 权力与文明：性别/夺权路线/义军据城/现行政令/
    // 宗门位阶/仙律/科技与修仙研究 (see Power.kt, Civilization.kt).
    var gender: String = "",
    var powerPath: String = "",
    var rebelCities: Int = 0,
) {
    // 转世重生体系 (see Reincarnation.kt)：入世路径/前世记忆/
    // 记忆觉醒度/神魂排斥/户籍/语言熟悉度/夺舍宿主/日结守卫。
    // 置于类体而非主构造器：GameState 参数已近 JVM 上限。
    // 新开局 fresh 且记忆为空；旧档默认 fresh（无前世记忆）。
    var rebirthPath: String = "fresh"
    val pastLifeMemories: MutableList<String> = mutableListOf()
    var memoryAwakening: Int = 0
    var soulRejection: Int = 0
    var identityRegistered: Boolean = true
    var languageFamiliarity: Int = 100
    var hostIdentity: String = ""
    var rebirthSettleDay: Long = -1
    // 因果业障存量 0..100（see Karma.kt）：与功德 karma 两本账，
    // 滥杀无辜积、到顶绝慧拦截突破、灵宝抵消。旧档默认 0。
    var karmicDebt: Int = 0
    // 职位俸禄单账 (see Professions.settlePay)：三池付款方+村职+欠薪。
    // 单位两；旧档默认初值/空职/无欠薪。池子只转移不铸币。
    var villageFund: Int = 800
    var sectFund: Int = 5000
    var courtTreasury: Int = 50000
    var villagePost: String = ""
    var postSinceDay: Long = -1
    val payArrears: MutableMap<String, Int> = mutableMapOf()
    // 神识探查 (see SenseProbe.kt)：他人境界上次所知标记
    // id -> "境界|层|绝对天|来源|下限0/1"，界面只显示标记、
    // 不直露当前境界；probeStrikes id -> "被发现次数|最近绝对天"。
    // 旧档默认空（境界未明）。置于类体同 rebirth 字段，避构造器上限。
    val knownRealms: MutableMap<String, String> = mutableMapOf()
    val probeStrikes: MutableMap<String, String> = mutableMapOf()
    // 传送阵 (see Teleport.kt): 已点亮阵点 id + 上次传送游戏分钟
    // (-1=从未传送)。旧档默认空/-1。置于类体同 knownRealms, 避构造器上限。
    val exploredTeleportIds: MutableList<String> = mutableListOf()
    var lastTeleportGameMinute: Long = -1
    // 以下字段原在主构造器尾部（P4.32-P4.34/伤病/人性因果），2026-12-19 移入类体：
    // GameState 208 参数/248 槽位使 copy$default 与 <init>$default 达 256 槽超 JVM 255 上限，
    // 类加载 ClassFormatError（单测 463/1038 红、真机闪退同因）。移出 20 参数/25 槽后合成方法约 230 槽。
    // 默认值与原构造器一致；存档编解码与 restoreFrom 均按字段赋值，不受影响。
    val policies: MutableList<String> = mutableListOf()
    var policyDay: Long = -1
    var sectRank: Int = 0
    val immortalLaws: MutableList<String> = mutableListOf()
    val researchLevels: MutableMap<String, Int> = mutableMapOf()
    val researchProgress: MutableMap<String, Int> = mutableMapOf()
    var researchDay: Long = -1
    // P4.34 资源与百州世界：矿脉/灵植/Boss/国家演化 (see Resources.kt)。
    val mineStates: MutableList<String> = mutableListOf()
    val plantStates: MutableList<String> = mutableListOf()
    val bossStates: MutableList<String> = mutableListOf()
    val worldCountries: MutableList<String> = mutableListOf()
    var resourceDay: Long = -1
    // 伤病医疗深化 (see Medical.kt)：伤病实体/后遗症残疾/
    // 家人照料日/QA死因统计。Old saves: 无伤病。
    val medicalConditions: MutableList<String> = mutableListOf()
    var disability: Int = 0
    var medicalCareDay: Long = -1
    val deathCauseStats: MutableMap<String, Int> = mutableMapOf()
    // 人性因果 (see HumanNature.kt)：性格覆盖/因果账本/结算日/伙计忠诚。
    val npcTraits: MutableMap<String, String> = mutableMapOf()
    val karmaLedger: MutableList<String> = mutableListOf()
    var karmaSettleDay: Long = -1
    var employeeLoyalty: Int = 50
    // D24 快慢状态每日结算守卫（绝对天数）；E29 每货缺货率 EMA（千分比）。
    // 置于类体避构造器槽位上限（见上 P4.32 注释）；旧档默认 -1/空表。
    var relationshipSettleDay: Long = -1
    val marketShortagePermille: MutableMap<String, Int> = mutableMapOf()
    // 商队组队 (see CaravanParty.kt)：队友单串编码，空=无队伍；
    // 出发结算一次完成、抵达即解散，故只存出发前队伍。旧档默认空。
    // 存档编解码须同步加此字段，否则读档丢出发前队伍。
    var caravanParty: String = ""
    // 世界种子（batch6 分片4，see WorldSeed.kt）：文字层百州百国/机会牌/
    // 秘境/人口/NPC 分片的唯一生成种子。置于类体避构造器槽位上限（同上）。
    // 0=未设置：老存档缺 worldSeed 键时 decode 缺省 0，读档后
    // WorldSeed.migrateLegacy 落固定老种子 20261229（文字层此前写死值，
    // 老世界逐字不变）；新开局由 WorldSeed.assignForNewLife 生成随机种子，
    // 转世保留上一世种子。存档键 "worldSeed"（SaveCodec 钩子见
    // batch6/work-seed/README.md）。
    var worldSeed: Long = 0L

    init {
        LifeBackgrounds.ensure(this)
        Skills.ensure(this)
        // P4.7: a state constructed with accumulated cultivation
        // (old saves, tests) derives its locked realm from it.
        if (realmBreakthroughs == 0 && cultivation > 0) {
            realmBreakthroughs = Cultivation.derivedRealmIndex(cultivation)
        }
    }

    /**
     * Replace this state's contents with [other]'s, in place, so existing
     * references (the Compose UI) keep working. Used when starting a new
     * life; keeping the field list here, next to the fields themselves,
     * prevents new save fields from being forgotten during a reset.
     */
    fun restoreFrom(other: GameState) {
        name = other.name; age = other.age; background = other.background
        year = other.year; month = other.month; day = other.day
        hour = other.hour; minute = other.minute; location = other.location
        silver = other.silver; health = other.health; stamina = other.stamina
        hunger = other.hunger; literacy = other.literacy; herbalism = other.herbalism
        cultivation = other.cultivation
        mainQuestStage = other.mainQuestStage; mainQuestChoice = other.mainQuestChoice
        inventory.clear(); inventory.putAll(other.inventory)
        marketStock.clear(); marketStock.putAll(other.marketStock)
        marketPrices.clear(); marketPrices.putAll(other.marketPrices)
        specialtyMarketStock.clear(); specialtyMarketStock.putAll(other.specialtyMarketStock)
        people.clear(); people.addAll(other.people)
        journal.clear(); journal.addAll(other.journal)
        family.clear(); family.addAll(other.family)
        childhood.clear(); childhood.addAll(other.childhood)
        relationshipEvents.clear(); relationshipEvents.addAll(other.relationshipEvents)
        relationships.clear(); relationships.putAll(other.relationships)
        relationshipSettleDay = other.relationshipSettleDay
        worldSeed = other.worldSeed
        marketShortagePermille.clear()
        marketShortagePermille.putAll(other.marketShortagePermille)
        npcDebts.clear(); npcDebts.putAll(other.npcDebts)
        npcFavorDays.clear(); npcFavorDays.putAll(other.npcFavorDays)
        dialogueContexts.clear(); dialogueContexts.putAll(other.dialogueContexts)
        npcKnowledge.clear(); npcKnowledge.putAll(other.npcKnowledge)
        questClues.clear(); questClues.addAll(other.questClues)
        questNpcKnowledge.clear(); questNpcKnowledge.putAll(other.questNpcKnowledge)
        questFailure = other.questFailure
        investigationLog.clear(); investigationLog.putAll(other.investigationLog)
        alertLevel = other.alertLevel; alertLocation = other.alertLocation
        injuryLevel = other.injuryLevel; combatWins = other.combatWins
        equippedWeapon = other.equippedWeapon; equippedTool = other.equippedTool
        equippedClothing = other.equippedClothing
        combatLosses = other.combatLosses; lastCombatResult = other.lastCombatResult
        combatDays.clear(); combatDays.putAll(other.combatDays)
        echoesApplied.clear(); echoesApplied.addAll(other.echoesApplied)
        townSecurity = other.townSecurity
        factionStanding.clear(); factionStanding.putAll(other.factionStanding)
        travelLog.clear(); travelLog.putAll(other.travelLog)
        lastTravelMode = other.lastTravelMode
        skills.clear(); skills.putAll(other.skills)
        skillGainDay.clear(); skillGainDay.putAll(other.skillGainDay)
        skillGainToday.clear(); skillGainToday.putAll(other.skillGainToday)
        siteStock.clear(); siteStock.putAll(other.siteStock)
        siteStockDay = other.siteStockDay
        playerIllness = other.playerIllness
        clockAnchorRealMs = other.clockAnchorRealMs
        clockAnchorGameMinutes = other.clockAnchorGameMinutes
        gameMode = other.gameMode
        lifeNumber = other.lifeNumber
        pastLifeSummary = other.pastLifeSummary
        karmaMarks.clear(); karmaMarks.addAll(other.karmaMarks)
        dead = other.dead; deathSummary = other.deathSummary
        realmBreakthroughs = other.realmBreakthroughs
        breakthroughAttempts = other.breakthroughAttempts
        lastBreakthroughDay = other.lastBreakthroughDay
        sectInvitation = other.sectInvitation
        masterId = other.masterId; betrayedMasterId = other.betrayedMasterId
        masterLessonDay = other.masterLessonDay; masterTaskDay = other.masterTaskDay
        masterShelterDay = other.masterShelterDay
        sectId = other.sectId; sectContribution = other.sectContribution
        sectTaskDay = other.sectTaskDay; sectActivityDay = other.sectActivityDay
        examRank = other.examRank; examYear = other.examYear
        examBanUntilYear = other.examBanUntilYear
        taxDebt = other.taxDebt; taxYear = other.taxYear
        willHeir = other.willHeir
        rootTested = other.rootTested; rootTestDay = other.rootTestDay
        techniques.clear(); techniques.addAll(other.techniques)
        activeTechnique = other.activeTechnique
        techniqueLessonDay = other.techniqueLessonDay
        martialPower = other.martialPower
        martialBreakthroughs = other.martialBreakthroughs
        martialAttempts = other.martialAttempts
        bodyPower = other.bodyPower
        bodyBreakthroughs = other.bodyBreakthroughs
        bodyAttempts = other.bodyAttempts
        martialSectId = other.martialSectId
        jianghuReputation = other.jianghuReputation
        martialSectTaskDay = other.martialSectTaskDay
        hazardFamine = other.hazardFamine; hazardCult = other.hazardCult
        hazardForest = other.hazardForest; hazardWar = other.hazardWar
        hazardSectWar = other.hazardSectWar; hazardCoup = other.hazardCoup
        disasterMitigation = other.disasterMitigation
        lastDisasterDay = other.lastDisasterDay
        warUntilDay = other.warUntilDay
        diplomacyScores.clear(); diplomacyScores.putAll(other.diplomacyScores)
        diplomacyStatus.clear(); diplomacyStatus.putAll(other.diplomacyStatus)
        envoyDay = other.envoyDay
        loanSilver = other.loanSilver; loanDay = other.loanDay
        properties.clear(); properties.addAll(other.properties)
        rentUntilDay = other.rentUntilDay; rentCollectDay = other.rentCollectDay
        guildMember = other.guildMember; hireDay = other.hireDay
        priceIndexHistory.clear(); priceIndexHistory.addAll(other.priceIndexHistory)
        cultivationPath = other.cultivationPath; karma = other.karma
        lastFortuneDay = other.lastFortuneDay
        beastHerds.clear(); beastHerds.putAll(other.beastHerds)
        petBeast = other.petBeast; petBond = other.petBond
        beastHuntDay = other.beastHuntDay
        fiveSectId = other.fiveSectId
        fiveSectContribution = other.fiveSectContribution
        fiveSectTaskDay = other.fiveSectTaskDay
        sideDoors.clear(); sideDoors.putAll(other.sideDoors)
        sideDoorDay = other.sideDoorDay
        customFactions.clear(); customFactions.addAll(other.customFactions)
        playerFactionId = other.playerFactionId
        dynastyName = other.dynastyName
        dynastyFoundedYear = other.dynastyFoundedYear
        nationalFortune = other.nationalFortune
        territories.clear(); territories.addAll(other.territories)
        territoryDay = other.territoryDay
        nationStates.clear(); nationStates.addAll(other.nationStates)
        spouseName = other.spouseName
        children.clear(); children.addAll(other.children)
        childYear = other.childYear
        furnaceTier = other.furnaceTier
        pillToxicity = other.pillToxicity
        alchemyDay = other.alchemyDay
        alchemyAttempts = other.alchemyAttempts
        artifactTier = other.artifactTier
        artifactNurture = other.artifactNurture
        nurtureDay = other.nurtureDay
        secretRealms.clear(); secretRealms.addAll(other.secretRealms)
        secretRealmDay = other.secretRealmDay
        formationPreset = other.formationPreset; guardCount = other.guardCount
        alertStance = other.alertStance
        armyUnits.clear(); armyUnits.addAll(other.armyUnits)
        grainStock = other.grainStock
        ancientVillage = other.ancientVillage
        warLog.clear(); warLog.addAll(other.warLog)
        captiveUntilDay = other.captiveUntilDay; maimed = other.maimed
        inheritancePoints = other.inheritancePoints
        achievements.clear(); achievements.addAll(other.achievements)
        talents.clear(); talents.addAll(other.talents)
        adDrawCredits = other.adDrawCredits
        adRewardDay = other.adRewardDay; adRewardCount = other.adRewardCount
        populationPool.clear(); populationPool.putAll(other.populationPool)
        emergentNpcs.clear(); emergentNpcs.addAll(other.emergentNpcs)
        populationDay = other.populationDay
        notoriety = other.notoriety; reputation = other.reputation
        bountyOrders.clear(); bountyOrders.addAll(other.bountyOrders)
        sideQuests.clear(); sideQuests.addAll(other.sideQuests)
        bountyHunterDay = other.bountyHunterDay
        blackMarketDay = other.blackMarketDay
        businessTier = other.businessTier; businessType = other.businessType
        businessReputation = other.businessReputation; employees = other.employees
        businessDay = other.businessDay
        eventCooldowns.clear(); eventCooldowns.putAll(other.eventCooldowns)
        courtRank = other.courtRank; merit = other.merit
        fief = other.fief; courtDay = other.courtDay
        fiefDay = other.fiefDay
        gender = other.gender; powerPath = other.powerPath
        rebelCities = other.rebelCities
        policies.clear(); policies.addAll(other.policies)
        policyDay = other.policyDay; sectRank = other.sectRank
        immortalLaws.clear(); immortalLaws.addAll(other.immortalLaws)
        researchLevels.clear(); researchLevels.putAll(other.researchLevels)
        researchProgress.clear(); researchProgress.putAll(other.researchProgress)
        researchDay = other.researchDay
        mineStates.clear(); mineStates.addAll(other.mineStates)
        plantStates.clear(); plantStates.addAll(other.plantStates)
        bossStates.clear(); bossStates.addAll(other.bossStates)
        worldCountries.clear(); worldCountries.addAll(other.worldCountries)
        resourceDay = other.resourceDay
        medicalConditions.clear(); medicalConditions.addAll(other.medicalConditions)
        disability = other.disability; medicalCareDay = other.medicalCareDay
        deathCauseStats.clear(); deathCauseStats.putAll(other.deathCauseStats)
        npcTraits.clear(); npcTraits.putAll(other.npcTraits)
        karmaLedger.clear(); karmaLedger.addAll(other.karmaLedger)
        karmaSettleDay = other.karmaSettleDay
        employeeLoyalty = other.employeeLoyalty
        rebirthPath = other.rebirthPath
        pastLifeMemories.clear(); pastLifeMemories.addAll(other.pastLifeMemories)
        memoryAwakening = other.memoryAwakening
        soulRejection = other.soulRejection
        identityRegistered = other.identityRegistered
        languageFamiliarity = other.languageFamiliarity
        hostIdentity = other.hostIdentity
        rebirthSettleDay = other.rebirthSettleDay
        karmicDebt = other.karmicDebt
        villageFund = other.villageFund; sectFund = other.sectFund
        courtTreasury = other.courtTreasury
        villagePost = other.villagePost; postSinceDay = other.postSinceDay
        payArrears.clear(); payArrears.putAll(other.payArrears)
        knownRealms.clear(); knownRealms.putAll(other.knownRealms)
        probeStrikes.clear(); probeStrikes.putAll(other.probeStrikes)
        exploredTeleportIds.clear(); exploredTeleportIds.addAll(other.exploredTeleportIds)
        lastTeleportGameMinute = other.lastTeleportGameMinute
        caravanParty = other.caravanParty
    }

    fun dateText(): String = "大晟历" + year + "年" + month + "月" + day + "日 " +
        hour.toString().padStart(2, '0') + ":" + minute.toString().padStart(2, '0')
}

data class ActionOutcome(val message: String, val minutesSpent: Int, val success: Boolean, val staminaDelta: Int = 0)

/** Rules-first offline simulation: action time is consumed in minutes, not whole days. */
object WorldEngine {
    /**
     * 进游戏/世界时钟推进后的入口结算：旧档体力为0、气血归零
     * 不能挂在界面上，必须当场晕倒或死亡。返回叙事，无事返回 null。
     */
    fun entrySettlement(state: GameState): String? {
        if (state.dead) return null
        if (state.health <= 0) return Lifespan.checkDeath(state)
        if (state.stamina <= 0) {
            val faintText = Vitality.faint(state) { advanceMinutes(state, it) }
            val death = Lifespan.checkDeath(state)
            return faintText + (death?.let { "\n" + it } ?: "")
        }
        return null
    }

    // 采集计数饱和(1595):脏档采集物MAX再增量回绕为负,产能池已扣、
    // 体力时间已耗且成功文本采得/汲得/猎得与行囊矛盾;六写点饱和于
    // MAX,正常值与负脏值逐值不变,不设库存上限钳(上限无锚)。
    private fun addGathered(state: GameState, item: String, amount: Int) {
        val owned = state.inventory[item] ?: 0
        state.inventory[item] =
            if (owned > Int.MAX_VALUE - amount) Int.MAX_VALUE else owned + amount
    }

    fun perform(state: GameState, raw: String, seed: Int = state.day * 31 + state.hour): ActionOutcome {
        val input = raw.trim()
        if (state.dead) {
            return ActionOutcome(
                "此世已终，轮回之门已开。请选择转世出身，开始下一世。",
                0, false
            )
        }
        if (input.isEmpty()) return ActionOutcome("先写下你打算做什么。", 0, false)
        // NPC 在场判定以日程为唯一真相源: 行动前先按当前时辰同步所有人地点。
        // 旧版只在整点模拟里同步, 开局7时周掌柜记录仍在柳溪镇, 玩家去集市
        // 当面询问反而吃「不在你所在」门控, 防刷计数永远涨不起来(云端实锤)。
        for (person in state.people) {
            person.location = ActionRules.scheduledLocation(person, state.hour)
        }
        // 体力/气血闭环：气血归零即死；体力为零先晕倒，行动不执行。
        if (state.health <= 0) {
            val death = Lifespan.checkDeath(state)
            return ActionOutcome(death ?: "此世已终。", 0, false)
        }
        if (Vitality.mustFaint(state, input)) {
            val faintText = Vitality.faint(state) { advanceMinutes(state, it) }
            val death = Lifespan.checkDeath(state)
            return ActionOutcome(
                faintText + (death?.let { "\n" + it } ?: ""),
                Vitality.FAINT_MINUTES, false, 0
            )
        }
        // P4.28 人口池每日结算（涌现/凋零入纪事）+ P4.27 成就检查。
        PopulationPool.settleDay(state).forEach { state.journal.add(0, it) }
        Consequences.settleDay(state).forEach { state.journal.add(0, it) }
        Power.settleDay(state).forEach { state.journal.add(0, it) }
        Resources.settleDay(state).forEach { state.journal.add(0, it) }
        HumanNature.settleDay(state).forEach { state.journal.add(0, it) }
        // batch6 六动词账本到期结算（书信回信/流言扩散），与每日结算同列。
        VerbActions.settlePending(state, seed)
        StartPools.checkAchievements(state).forEach {
            state.journal.add(0, "【成就解锁】" + it.name + "：" + it.description +
                "（继承点+" + it.points + "）")
        }
        val rng = Random(seed)
        // batch6 六动词（下毒/告状/写信/传谣/救火/赌博）真结算，须在
        // Consequences 抽象作恶路由之前，防具名目标被借名拦截不落账。
        if (VerbActions.isVerbCommand(input)) {
            return settleAction(state, VerbActions.command(state, input, seed))
        }
        // 商队组队（batch6）：招募/出发/解散/状态，见 CaravanParty。
        // 在 NPC 日程同步之后路由，招募在场判定才准。
        if (CaravanParty.isCaravanCommand(input)) {
            return settleAction(state, CaravanParty.command(state, input, seed))
        }
        // P4.29 高自由度：作恶/黑市/青楼走因果后果结算。
        if (Karma.isKarmaCommand(input)) {
            return settleAction(state, Karma.command(state, input))
        }
        if (Consequences.isCrimeCommand(input)) {
            return settleAction(state, Consequences.commitCrime(state, input, seed))
        }
        if (Consequences.isBlackMarketCommand(input)) {
            return settleAction(state, Consequences.blackMarket(state, input, seed))
        }
        if (Consequences.isBrothelCommand(input)) {
            return settleAction(state, Consequences.brothel(state, seed))
        }
        if (Business.isBusinessCommand(input)) {
            return settleAction(state, Business.command(state, input, seed))
        }
        if (Professions.isJobCommand(input)) {
            return settleAction(state, Professions.command(state, input))
        }
        // 文明路由在前：「颁布仙律」不能被权力的「颁布政令」拦截。
        if (Civilization.isCivilizationCommand(input)) {
            return settleAction(state, Civilization.command(state, input, seed))
        }
        if (Power.isPowerCommand(input)) {
            return settleAction(state, Power.command(state, input, seed))
        }
        if (Court.isCourtCommand(input)) {
            return settleAction(state, Court.command(state, input, seed))
        }
        // 传送阵在资源路由前: 「传送至X」不被跨界商队文本借名拦截。
        if (Teleport.isTeleportCommand(input)) {
            return settleAction(state, Teleport.command(state, input))
        }
        if (Resources.isResourceCommand(input)) {
            return settleAction(state, Resources.command(state, input, seed))
        }
        if (Medical.isMedicalCommand(input)) {
            return settleAction(state, Medical.command(state, input))
        }
        if (ItemUse.isItemCommand(input)) {
            return settleAction(state, ItemUse.command(state, input))
        }
        if (HumanNature.isHumanNatureCommand(input)) {
            return settleAction(state, HumanNature.command(state, input))
        }
        if (Reincarnation.isReincarnationCommand(input)) {
            return settleAction(state, Reincarnation.command(state, input))
        }
        if (SideQuests.isSideQuestCommand(input)) {
            return settleAction(state, SideQuests.command(state, input))
        }
        val storyOutcome = MainQuestEngine.perform(state, input, seed)
        if (storyOutcome != null) {
            // 主线拦截对话时，泄密被知晓仍须结算并呈现。
            val faced = state.people.firstOrNull {
                input.contains(it.name) && it.location == state.location
            }
            val leak = faced?.let { DialogueConsequences.settleLeaks(state, it) }
            val merged = if (leak != null) {
                storyOutcome.copy(message = leak + "\n" + storyOutcome.message)
            } else storyOutcome
            return settleAction(state, merged)
        }
        val outcome = when {
            listOf("读书", "看书", "学习", "温习").any { input.contains(it) } -> {
                val rejection = ActionRules.gateRejection(state, setOf(state.location), 12, "", "读书")
                if (rejection != null) ActionOutcome(rejection, 0, false)
                else {
                    val gained = rng.nextInt(1, 3) + Skills.studyBonus(state)
                    state.literacy += gained
                    ActionOutcome("你专心读书一小时，学识积累+" + gained + "。" +
                        Skills.gainText(state, Skills.STUDY, 2), 60, true, -7)
                }
            }
            listOf("采药", "挖药", "采集草药").any { input.contains(it) } -> {
                val rejection = ActionRules.gateRejection(
                    state, setOf("山林", "镇外田地", "南疆药谷"), 20,
                    "这里不是适合采药的野地。请前往山林、镇外田地或南疆药谷。", "采药"
                )
                if (rejection != null) ActionOutcome(rejection, 0, false)
                else {
                    val wanted = rng.nextInt(1, 3) + Seasons.gatherBonus(Seasons.of(state).season, "herb") +
                        Skills.gatherBonus(state) + Weather.gatherDelta("herb", Weather.of(state))
                    val found = SiteCapacity.harvest(state, "herb", state.location, wanted.coerceAtLeast(0))
                    if (found > 0) addGathered(state, "常见草药", found)
                    state.herbalism += 1
                    ActionOutcome((if (found > 0) "你在" + state.location + "辨认草木，采得常见草药" + found + "份。"
                        else "此地药草已被采得稀疏，今日无获，休养几日再来。") +
                        Skills.gainText(state, Skills.GATHER, 2), 90, true, -18)
                }
            }
            listOf("打水", "取水", "汲水").any { input.contains(it) } -> {
                val rejection = ActionRules.gateRejection(
                    state, setOf("溪边", "镇外田地", "柳溪镇"), 10,
                    "这里没有可取的水源。请前往溪边、镇外田地或柳溪镇井台。", "打水"
                )
                if (rejection != null) ActionOutcome(rejection, 0, false)
                else {
                    // 与 NPC 日产同一水源存量池：抽多少扣多少，枯竭无获。
                    val amount = SiteCapacity.harvest(state, "water", state.location, 2)
                    if (amount > 0) addGathered(state, "清水", amount)
                    ActionOutcome((if (amount > 0) "你在" + state.location + "汲得清水" + amount + "份。"
                        else "水源已被汲得见底，须等降雨补给。"), 30, amount > 0, -6)
                }
            }
            listOf("钓鱼", "捕鱼").any { input.contains(it) } -> {
                val rejection = ActionRules.gateRejection(
                    state, setOf("溪边", "东海渔港"), 18,
                    "这里没有合适的水域。请前往溪边或东海渔港捕鱼。", "捕鱼"
                )
                if (rejection != null) ActionOutcome(rejection, 0, false)
                else {
                    val baseFound = rng.nextInt(0, 4)
                    val wantedFish = if (baseFound > 0) baseFound + Seasons.gatherBonus(Seasons.of(state).season, "fish") +
                        Skills.gatherBonus(state) + Weather.gatherDelta("fish", Weather.of(state)) else 0
                    val found = SiteCapacity.harvest(state, "fish", state.location, wantedFish.coerceAtLeast(0))
                    if (found > 0) addGathered(state, "鲜鱼", found)
                    ActionOutcome((if (found > 0) "你在" + state.location + "耐心守候，收获鲜鱼" + found + "条。" else "水面平静，你没有收获。") +
                        Skills.gainText(state, Skills.GATHER, 2), 120, found > 0, -15)
                }
            }
            listOf("砍柴", "伐木").any { input.contains(it) } -> {
                val rejection = ActionRules.gateRejection(
                    state, setOf("山林"), 18,
                    "请前往山林砍伐木料。", "伐木"
                )
                if (rejection != null) ActionOutcome(rejection, 0, false)
                else {
                    val wantedWood = Random(seed + 71).nextInt(2, 6) + Seasons.gatherBonus(Seasons.of(state).season, "wood") +
                        Skills.gatherBonus(state) + Weather.gatherDelta("wood", Weather.of(state))
                    val amount = SiteCapacity.harvest(state, "wood", state.location, wantedWood.coerceAtLeast(0))
                    if (amount > 0) addGathered(state, "木料", amount)
                    ActionOutcome((if (amount > 0) "你在林缘砍伐枯木，整理出木料" + amount + "份。"
                        else "林缘枯木已被伐尽，今日无获。") +
                        Skills.gainText(state, Skills.GATHER, 2), 90, true, -18)
                }
            }
            listOf("采矿", "挖矿").any { input.contains(it) } -> {
                // preland-1443（mine增量）：采矿唯一入口是 Resources 矿脉系统
                // （储量/矿税/控制权守恒）。旧分支走 SiteCapacity 独立产能池
                // 直给铁矿石绕过 MineDef 储量；当前路由先命中
                // isResourceCommand 使其不可达，保留即潜伏绕守恒路径，改委托。
                Resources.command(state, "开采矿脉", seed)
            }
            listOf("狩猎", "打猎").any { input.contains(it) } -> {
                val rejection = ActionRules.gateRejection(
                    state, setOf("山林", "北境边塞"), 25,
                    "这里不是猎场。请前往山林或北境边塞狩猎。", "狩猎"
                )
                if (rejection != null) ActionOutcome(rejection, 0, false)
                else {
                    val baseAmount = Random(seed + 97).nextInt(0, 3)
                    val wantedGame = if (baseAmount > 0) baseAmount + Seasons.gatherBonus(Seasons.of(state).season, "hunt") +
                        Skills.gatherBonus(state) + Weather.gatherDelta("hunt", Weather.of(state)) else 0
                    val amount = SiteCapacity.harvest(state, "hunt", state.location, wantedGame.coerceAtLeast(0))
                    if (amount > 0) {
                        addGathered(state, "兽肉", amount)
                        addGathered(state, "兽皮", 1)
                    }
                    ActionOutcome((if (amount > 0) "你在" + state.location + "猎得兽肉" + amount + "份，并取得兽皮一张。" else "此行没有猎获。") +
                        Skills.gainText(state, Skills.GATHER, 3), 180, amount > 0, -28)
                }
            }
            Civics.isCheatCommand(input) && Civics.isExamCommand(input) -> {
                Civics.exam(state, cheat = true)
            }
            Civics.isExamCommand(input) -> {
                Civics.exam(state, cheat = false)
            }
            Civics.isTaxCommand(input) -> {
                Civics.payTax(state)
            }
            Civics.isWillCommand(input) -> {
                Civics.makeWill(state, input)
            }
            Diplomacy.isDiplomacyCommand(input) -> {
                Diplomacy.command(state, input)
            }
            Sect.isMentorCommand(input) -> {
                Sect.mentorCommand(state, input)
            }
            Sect.isSectCommand(input) -> {
                Sect.sectCommand(state, input)
            }
            Succession.isSuccessionCommand(input) -> {
                Succession.command(state, input)
            }
            Nations.isNationCommand(input) -> {
                Nations.command(state, input)
            }
            Territory.isTerritoryCommand(input) -> {
                Territory.command(state, input)
            }
            FactionLifecycle.isLifecycleCommand(input) -> {
                FactionLifecycle.command(state, input)
            }
            War.isWarCommand(input) -> {
                ActionOutcome(War.command(state, input), 30, true, -3)
            }
            SecretRealms.isRealmCommand(input) -> {
                SecretRealms.command(state, input)
            }
            ArtifactUse.isArtifactCommand(input) -> {
                ArtifactUse.command(state, input)
            }
            MarketTrade.isMarketTradeCommand(input) -> {
                MarketTrade.command(state, input)
            }
            Alchemy.isAlchemyCommand(input) -> {
                Alchemy.command(state, input)
            }
            FiveSects.isFiveSectCommand(state, input) -> {
                FiveSects.command(state, input)
            }
            Beasts.isBeastCommand(input) -> {
                Beasts.command(state, input)
            }
            SpiritRootNpc.isTestCommand(input) -> {
                ActionOutcome(SpiritRootNpc.testEventText(state), 30, true)
            }
            SpiritRootNpc.isSummaryCommand(input) -> {
                ActionOutcome(SpiritRootNpc.summary(state), 0, true)
            }
            SenseProbe.isProbeCommand(input) -> {
                SenseProbe.command(state, input)
            }
            Ecology.isEcologyCommand(input) -> {
                ActionOutcome(Ecology.summary(state), 0, true)
            }
            Paths.isPathCommand(input) -> {
                Paths.command(state, input)
            }
            Economy.isEconomyCommand(input) -> {
                Economy.command(state, input)
            }
            Jianghu.isJianghuCommand(input) -> {
                Jianghu.command(state, input)
            }
            Martial.isMartialCommand(input) -> {
                Martial.martialCommand(state, input)
            }
            Martial.isBodyCommand(input) -> {
                Martial.bodyCommand(state, input)
            }
            Techniques.isTestCommand(input) -> {
                Techniques.testRoot(state)
            }
            Techniques.isTechniqueCommand(input) -> {
                Techniques.techniqueCommand(state, input)
            }
            Cultivation.isBreakthroughCommand(input) -> {
                Cultivation.breakthrough(state)
            }
            Cultivation.isConsumeCommand(input) -> {
                Cultivation.consume(state, input)
            }
            Retreat.isRetreatCommand(input) -> {
                Retreat.perform(state, input)
            }
            listOf("修炼", "吐纳", "打坐").any { input.contains(it) } -> {
                val rejection = ActionRules.gateRejection(state, setOf(state.location), 15, "", "修炼")
                // 修炼门禁单一真值 (line-cult): 文字指令与 HUD 共用 CultivateSite,
                // 大街/集市/作坊拒绝不耗时不扣体力, 不再 1/3 概率闹市入定。
                val verdict = CultivateSite.verdictFor(state.location, 0f, false, 0, state.stamina)
                if (rejection != null) ActionOutcome(rejection, 0, false)
                else if (!verdict.allowed) ActionOutcome(verdict.reason + verdict.suggestion, 0, false)
                else {
                    val site = CultivateSite.siteBonusFor(state.location)
                    run {
                        val baseGained = (rng.nextInt(0, 3) + site).coerceAtLeast(0)
                        val gained = if (baseGained > 0) Cultivation.gain(
                            state, baseGained + Skills.cultivateBonus(state)
                        ) else 0
                        val siteText = when {
                            site >= 2 -> "静室灵气汇聚，事半功倍。"
                            site == 1 -> "此地清静，灵机易捕。"
                            site < 0 -> "闹市嘈杂，修炼事倍功半。"
                            else -> ""
                        }
                        ActionOutcome((if (gained > 0) "你调息吐纳，修行积累+" + gained + "。" else "你尝试静心，却未能捕捉到灵机。") +
                            siteText + Skills.gainText(state, Skills.CULTIVATE, 2), 90, gained > 0, -8)
                    }
                }
            }
            listOf("前往", "去", "到", "雇车", "搭车", "乘车", "骑马", "骑乘").any { input.startsWith(it) } -> {
                val destination = Travel.destinations.firstOrNull { input.contains(it) }
                if (destination == null) {
                    ActionOutcome("你没有说清楚要去哪里。可前往：柳溪镇、集市、镇外田地、溪边、山林、医馆、作坊、书斋、静室、住处、青河县、临江府、北境边塞、南疆药谷、东海渔港。可雇车或骑马，如「雇车去青河县」。", 0, false)
                } else if (destination == state.location) {
                    ActionOutcome("你已经在" + destination + "了。", 0, false)
                } else {
                    val origin = state.location
                    val baseMinutes = Travel.baseMinutes(origin, destination)
                    if (baseMinutes == null || baseMinutes <= 0) {
                        ActionOutcome("从" + origin + "到" + destination + "的路线尚未勘明，无法贸然出发。", 0, false)
                    } else {
                        val mode = Travel.parseMode(input)
                        // 前世地点记忆：故地熟路，赶路省时（觉醒度决定）。
                        val plan = Travel.plan(
                            Reincarnation.familiarRouteMinutes(state, destination, baseMinutes), mode)
                        val rejection = Travel.rejection(state, destination, plan)
                        if (rejection != null) {
                            ActionOutcome(rejection, 0, false)
                        } else {
                            state.silver -= plan.silver
                            state.location = destination
                            state.lastTravelMode = mode.label
                            val encounter = Travel.settleEncounter(
                                state, origin, destination, baseMinutes, mode
                            )
                            val costText = if (plan.silver > 0) "，车资" + plan.silver + "两" else ""
                            val encounterText = encounter?.let { "\n" + it.text } ?: ""
                            val ambushText = War.checkAmbush(state, origin + ">" + destination)
                                ?.let { "\n" + it } ?: ""
                            // P4.4 transport loss: perishables spoil on
                            // long hauls, one in ten per long leg.
                            val spoilageText = if (baseMinutes >= 180) {
                                val spoiled = mutableListOf<String>()
                                ItemCatalog.all.filter { it.perishable }.forEach { item ->
                                    val carried = state.inventory[item.name] ?: 0
                                    val loss = carried / 10
                                    if (loss > 0) {
                                        state.inventory[item.name] = carried - loss
                                        spoiled += item.name + loss + "份"
                                    }
                                }
                                if (spoiled.isEmpty()) ""
                                else "\n长途颠簸，易腐货物损耗：" + spoiled.joinToString("、") + "。"
                            } else ""
                            ActionOutcome(
                                "你从" + origin + mode.label + "前往" + destination + costText +
                                    "，抵达" + destination + "。" + encounterText + ambushText + spoilageText,
                                plan.minutes + (encounter?.extraMinutes ?: 0),
                                true, -plan.stamina
                            )
                        }
                    }
                }
            }
            listOf("吃饭", "吃东西", "用餐").any { input.contains(it) } -> {
                val food = listOf("粗粮饼", "白面馒头", "米饭", "猪肉", "鸡肉", "鲜鱼", "苹果", "梨")
                    .firstOrNull { (state.inventory[it] ?: 0) > 0 }
                if (food != null) {
                    state.inventory[food] = (state.inventory[food] ?: 0) - 1
                    state.hunger = max(0, state.hunger - if (food in listOf("猪肉", "鸡肉", "鲜鱼")) 45 else 35)
                    ActionOutcome("你食用了" + food + "，饥饿感减轻。", 20, true)
                } else ActionOutcome("你没有可直接食用的食物。", 0, false)
            }
            listOf("喝水", "饮水").any { input.contains(it) } -> {
                if ((state.inventory["清水"] ?: 0) > 0) {
                    state.inventory["清水"] = (state.inventory["清水"] ?: 0) - 1
                    state.stamina = min(100, state.stamina + 5)
                    state.hunger = max(0, state.hunger - 5)
                    ActionOutcome("你喝了一份清水，喉咙润了，体力稍复。", 10, true)
                } else ActionOutcome("你没有清水，先去溪边或井台打水。", 0, false)
            }
            listOf("看病", "求医", "请郎中", "抓药").any { input.contains(it) } -> {
                when {
                    state.playerIllness == 0 ->
                        ActionOutcome("你身体康健，无需求医。", 0, false)
                    state.location != "医馆" ->
                        ActionOutcome("求医要去医馆请陈郎中诊治。", 0, false)
                    state.silver < LifeCycle.clinicCost(state.playerIllness) &&
                        !(state.playerIllness == 1 && (state.inventory["常见草药"] ?: 0) >= 2) ->
                        ActionOutcome("诊金需" + LifeCycle.clinicCost(state.playerIllness) +
                            "两，你银钱不足（微恙也可用常见草药2份抵诊金）。", 0, false)
                    else -> {
                        val cost = LifeCycle.clinicCost(state.playerIllness)
                        if (state.silver >= cost) state.silver -= cost
                        else state.inventory["常见草药"] =
                            (state.inventory["常见草药"] ?: 0) - 2
                        state.playerIllness = 0
                        state.health = (state.health + 10).coerceAtMost(100)
                        ActionOutcome("陈郎中为你诊脉开方，服药后病气渐退。（诊金" + cost + "两）", 60, true, -5)
                    }
                }
            }
            listOf("休息", "睡觉", "歇息").any { input.contains(it) } -> {
                val cost = if (input.contains("睡觉")) 420 else 60
                ActionOutcome(if (cost >= 400) "你睡了一个整觉，体力明显恢复。" else "你歇息片刻，稍稍恢复了体力。", cost, true, if (cost >= 400) 55 else 10)
            }
            RelationshipConsequences.findCommand(state, input) != null -> {
                RelationshipConsequences.perform(
                    state, RelationshipConsequences.findCommand(state, input)!!
                )
            }
            DialogueConsequences.findGiftCommand(state, input) != null -> {
                DialogueConsequences.performGift(
                    state, DialogueConsequences.findGiftCommand(state, input)!!
                )
            }
            FamilyActions.findCommand(state, input) != null -> {
                val (member, familyAction) = FamilyActions.findCommand(state, input)!!
                FamilyActions.perform(state, member, familyAction)
            }
            FamilyInteractions.findMentioned(state, input) != null -> {
                FamilyInteractions.visit(state, FamilyInteractions.findMentioned(state, input)!!, seed)
            }
            Combat.namedAttackTargetName(input) != null -> {
                // 审计致命8: HUD「攻击<具名NPC>」进引擎真结算,
                // 不再只改本地 targetHp。拒绝亦在此明确返回。
                Combat.performNamedAttack(state, input, seed)
                    ?: ActionOutcome("先点选身边的人再攻击。", 0, false)
            }
            Combat.isCombatCommand(input) -> {
                Combat.perform(state, input, seed)
            }
            Stealth.isStealthCommand(input) -> {
                Stealth.performStealthMove(state, input)
            }
            Investigation.isInvestigationCommand(input) -> {
                Investigation.perform(state, input)
                    ?: ActionOutcome("你尝试" + input + "。暂未匹配到可执行规则；没有虚构成功结果。", 0, false)
            }
            listOf("打听", "询问", "聊天", "拜访").any { input.contains(it) } ||
                (input.contains("问") && state.people.any { input.contains(it.name) }) -> {
                val namedTarget = state.people.firstOrNull { input.contains(it.name) }
                val target = namedTarget?.takeIf { it.location == state.location }
                    ?: if (namedTarget == null) state.people.firstOrNull { it.location == state.location } else null
                if (namedTarget != null && target == null) {
                    ActionOutcome(namedTarget.name + "现在在" + namedTarget.location + "，不在你所在的" + state.location + "。你需要先过去找他。", 0, false)
                } else if (target != null) {
                    val topic = input.substringAfter("：", "").trim()
                    // 防刷对话：同日同类话题连问计数，厌烦→拒绝→赶人；
                    // 交谈耗对方精力与心情，耗时耗体力（结算在 settleAction）。
                    val talkContext = DialogueContexts.of(state, target)
                    val talkDay = Relationships.absoluteDay(state)
                    if (talkContext.lastTalkDay != talkDay) {
                        val gap = if (talkContext.lastTalkDay < 0) 99
                            else (talkDay - talkContext.lastTalkDay).toInt()
                        talkContext.annoyance = max(0, talkContext.annoyance - gap * 3)
                        talkContext.talksToday = 0
                        talkContext.repeatStreak = 0
                        talkContext.lastTalkDay = talkDay
                    }
                    val (talkCategory, _) = NpcMemories.classify(
                        topic.ifBlank { "闲聊家常" })
                    if (talkCategory == talkContext.lastCategory &&
                        talkContext.topicLastAskedDay[talkCategory] == talkDay
                    ) {
                        talkContext.repeatStreak++
                    } else {
                        talkContext.repeatStreak = 1
                        talkContext.lastCategory = talkCategory
                    }
                    talkContext.topicLastAskedDay[talkCategory] = talkDay
                    talkContext.talksToday++
                    target.fatigue = minOf(100, target.fatigue + 1)
                    val talkSeed = seed + talkContext.talksToday * 131 +
                        talkContext.repeatStreak * 17 + state.minute
                    if (talkContext.dismissedUntilDay >= talkDay) {
                        Relationships.touchPerson(state, target)
                        ActionOutcome(
                            target.name + "（" + target.occupation + "）说道：「" +
                                DialogueIntents.repeatRefusal(5, talkSeed) + "」",
                            2, false, -1
                        )
                    } else if (talkContext.repeatStreak >= 3) {
                        talkContext.annoyance = minOf(100, talkContext.annoyance + 3)
                        target.mood = max(0, target.mood - 3)
                        Relationships.changePerson(state, target, resentmentDelta = 2)
                        if (talkContext.repeatStreak >= 5) {
                            talkContext.dismissedUntilDay = talkDay
                        }
                        Relationships.touchPerson(state, target)
                        ActionOutcome(
                            target.name + "（" + target.occupation + "）说道：「" +
                                DialogueIntents.repeatRefusal(
                                    talkContext.repeatStreak, talkSeed) + "」",
                            5, false, -1
                        )
                    } else {
                    // P2.2 intent first, then willingness (P1.4) and the
                    // intent gate; refusal is a legitimate outcome and
                    // talking alone does not farm affinity.
                    val intent = DialogueIntents.classify(topic)
                    // P2.4: a leaked secret surfaces when you next face them.
                    val leakDiscovery = DialogueConsequences.settleLeaks(state, target)
                    val relationship = Relationships.ofPerson(state, target)
                    val decision = NpcWillingness.decide(target, topic, relationship)
                    val gateRefusal = if (decision.willing) {
                        DialogueIntents.gate(intent, target, relationship)
                    } else null
                    if (!decision.willing || gateRefusal != null) {
                        Relationships.touchPerson(state, target)
                        ActionOutcome(
                            listOfNotNull(leakDiscovery).joinToString("\n") +
                                (if (leakDiscovery != null) "\n" else "") +
                                target.name + "（" + target.occupation + "）说道：「" +
                                (gateRefusal ?: decision.refusal) + "」",
                            5, false, -1
                        )
                    } else if (intent == DialogueIntent.UNKNOWN) {
                        // Do not pretend to understand: ask for clarification,
                        // no relationship change, nothing recorded as memory.
                        Relationships.touchPerson(state, target)
                        ActionOutcome(
                            target.name + "（" + target.occupation + "）说道：「" +
                                DialogueIntents.clarification(target) + "」",
                            10, false, -1
                        )
                    } else {
                    val cooldown = DialogueContexts.cooldown(
                        DialogueContexts.of(state, target), topic,
                        Relationships.absoluteDay(state)
                    )
                    val coolingDown = cooldown.coolingDown
                    val effect = DialogueIntents.effect(
                        intent, relationship, decision.affinityDelta, coolingDown
                    )
                    Relationships.changePerson(
                        state, target,
                        closenessDelta = effect.closenessDelta,
                        trustDelta = effect.trustDelta,
                        respectDelta = effect.respectDelta,
                        resentmentDelta = effect.resentmentDelta
                    )
                    if (effect.moodDelta != 0) {
                        target.mood = (target.mood + effect.moodDelta).coerceIn(0, 100)
                    }
                    // Recall before recording, so the reply can reference
                    // earlier conversations rather than this one.
                    val recall = NpcMemories.recallLine(target, topic, talkSeed)
                    val contextLine = DialogueContexts.contextLine(state, target, topic)
                    // P2.3: news/business answers are fact-gated by what
                    // this NPC experienced or heard; unknown subjects are
                    // admitted, not filled with omniscient corpus lines.
                    val baseReply = if (
                        intent == DialogueIntent.NEWS || intent == DialogueIntent.BUSINESS
                    ) {
                        FactGate.answer(state, target, topic)
                            ?: DialogueIntents.reply(state, target, relationship, intent, topic, talkSeed)
                    } else {
                        DialogueIntents.reply(state, target, relationship, intent, topic, talkSeed)
                    }
                    val flavor = DialogueIntents.flavor(state, target, relationship, talkSeed)
                    val prefix = listOfNotNull(flavor, contextLine, recall).joinToString(" ")
                    var reply = if (prefix.isEmpty()) baseReply else prefix + " " + baseReply
                    if (reply == talkContext.lastReply) {
                        reply += " " + DialogueIntents.flavor(
                            state, target, relationship, talkSeed + 7)
                    }
                    if (state.stamina <= Vitality.LOW_STAMINA) {
                        reply += "（" + target.name + "打量你一眼：你脸色发白，先去休息进食吧。）"
                    }
                    talkContext.lastReply = reply
                    if (talkContext.repeatStreak == 2) {
                        talkContext.annoyance = minOf(100, talkContext.annoyance + 1)
                        target.mood = max(0, target.mood - 1)
                    }
                    NpcMemories.remember(target, topic, state.dateText(), state.location)
                    val promise = DialogueContexts.recordTopic(state, target, topic)
                    FactGate.learnFromPlayer(state, target, topic)
                    // P2.4 consequences, each settling exactly once.
                    val consequenceLines = mutableListOf<String>()
                    leakDiscovery?.let { consequenceLines.add(it) }
                    DialogueConsequences.settleFulfilled(state, target, promise)
                        ?.let { consequenceLines.add(it) }
                    DialogueConsequences.settleRepeatQuestion(
                        state, target, topic, coolingDown, cooldown.askCount
                    )?.let { consequenceLines.add(it) }
                    DialogueConsequences.leakVictim(state, target, topic)?.let { victim ->
                        consequenceLines.addAll(
                            DialogueConsequences.recordLeak(state, target, victim, topic)
                        )
                    }
                    target.lastMemory = "你在" + state.dateText() + "于" + state.location + "与" + target.name + "交谈"
                    val suffix = if (consequenceLines.isEmpty()) ""
                        else "\n" + consequenceLines.joinToString("\n")
                    ActionOutcome(target.name + "（" + target.occupation + "）说道：「" + reply + "」" + suffix, 20, true, -2)
                    }
                    }
                } else ActionOutcome("这里暂时没有熟识的人。你可以四处走走，或改日再来。", 0, false)
            }
            listOf("制作", "加工", "做").any { input.startsWith(it) } -> {
                val product = input.removePrefix("制作").removePrefix("加工").removePrefix("做").trim()
                ActionRules.settleCraft(state, product)
            }
            listOf("买", "购买", "卖", "出售").any { input.startsWith(it) } -> {
                val match = Regex("^(购买|出售|买|卖)\\s*(.+?)\\s*(\\d+)$").find(input)
                if (match == null) {
                    ActionOutcome("请明确格式，例如：买白米3、买止血散2、买铁锄1、卖鲜鱼3。", 0, false)
                } else {
                    val verb = match.groupValues[1]
                    ActionRules.settleTrade(
                        state,
                        buying = verb == "买" || verb == "购买",
                        item = match.groupValues[2].trim(),
                        quantity = match.groupValues[3].toIntOrNull() ?: 0
                    )
                }
            }
            else -> FreeAction.fallback(state, input, seed)
        }
        return settleAction(state, outcome)
    }

    /**
     * The one settlement order for every action (P0.3):
     * action effects (already applied by the caller) -> clock advance with
     * hourly NPC and daily market settlement -> stamina delta -> one-time
     * relationship/life events evaluated on the post-action clock, so
     * time-gated events (e.g. the day-7 family letter) fire in the action
     * that crosses their threshold instead of waiting for a later one.
     * Events are checked even when the action itself failed, as long as
     * time passed: the world does not pause for a refused conversation.
     * Their fired ids persist, so checking again never re-grants rewards.
     */
    private fun settleAction(state: GameState, outcome: ActionOutcome): ActionOutcome {
        advanceMinutes(state, outcome.minutesSpent)
        state.stamina = (state.stamina + outcome.staminaDelta).coerceIn(0, LifeCycle.staminaCap(state))
        val extra = mutableListOf<String>()
        // 体力被行动耗尽：当场晕倒强制昏睡，不许停在0点继续刷行动。
        if (state.stamina <= 0 && outcome.staminaDelta < 0 && !state.dead) {
            extra.add(Vitality.faint(state) { advanceMinutes(state, it) })
        }
        // QA修复：体力不足被拒时若0耗时，玩家刷同一行动时间冻结（软锁）。
        // 强制喘息30分钟恢复少量体力，世界照常推进。
        if (outcome.minutesSpent <= 0 && !outcome.success &&
            outcome.message.contains("体力不足") && !state.dead
        ) {
            advanceMinutes(state, 30)
            if (state.health <= 0 && !state.dead) {
                val death = Lifespan.checkDeath(state)
                return outcome.copy(
                    message = outcome.message + "\n" + (death ?: "此世已终。"),
                    minutesSpent = 30
                )
            }
            state.stamina = (state.stamina + 5).coerceIn(0, LifeCycle.staminaCap(state))
            return outcome.copy(
                message = outcome.message + "\n你只得停下喘息了半个时辰（体力" + state.stamina + "）。",
                minutesSpent = 30
            )
        }
        if (outcome.minutesSpent <= 0 && !outcome.success && extra.isEmpty()) {
            val death = Lifespan.checkDeath(state)
            return if (death == null) outcome
                else outcome.copy(message = outcome.message + "\n" + death)
        }
        val events = DialogueConsequences.settleOverdue(state) +
            RelationshipEvents.check(state) + LifeEvents.check(state) +
            Echoes.applyPending(state) +
            listOfNotNull(Lifespan.checkDeath(state))
        extra.addAll(events)
        // QA安全网：任何路径把气血打到0都必须当场判死，不许活人气血0。
        if (state.health <= 0 && !state.dead) {
            Lifespan.checkDeath(state)?.let { extra.add(it) }
        }
        Vitality.warning(state)?.let { extra.add(it) }
        return if (extra.isEmpty()) outcome
            else outcome.copy(message = outcome.message + "\n" + extra.joinToString("\n"))
    }

    private fun simulateNpcHour(state: GameState) {
        val hour = state.hour % 24
        val seasonInfo = Seasons.of(state)
        // P4.1: festival mornings lift everyone's mood once (hour 8
        // boundary settles exactly once per day, P0.3).
        if (hour == 8) {
            val weatherMood = Weather.moodDelta(Weather.of(state))
            if (weatherMood != 0) {
                state.people.forEach { it.mood = (it.mood + weatherMood).coerceIn(0, 100) }
            }
        }
        if (hour == 8 && seasonInfo.festival != null) {
            state.people.forEach { it.mood = (it.mood + 2).coerceIn(0, 100) }
        }
        state.people.forEach { person ->
            person.activity = when {
                hour in 12..13 -> "用饭与短暂休息"
                hour in 18..20 -> "收拾手头事务，准备歇息"
                hour in 21..23 || hour in 0..3 -> "休息或睡眠"
                else -> Professions.activityOf(person.occupation, hour, seasonInfo.isMarketDay)
            }
            person.location = ActionRules.scheduledLocation(person, hour)
            if (hour in 8..17 && hour != 12 && hour != 13) {
                // 时薪付款方守恒（preland-1443）：雇主/商贩池真扣账，
                // 不再 wealth+=income 凭空铸币；付款方不足则少付/不付。
                Professions.settleHourlyIncome(state, person)
            }
            if (hour == 20) {
                person.mood = (person.mood + if (person.fatigue > 75) -2 else 1).coerceIn(0, 100)
                if (person.fatigue > 80) person.lastMemory = "今日劳累，打算早些休息"
            }
        }
    }

    /**
     * Small-town production and market clearing. Deterministic for a given calendar date.
     */
    private fun simulateDailyEconomy(state: GameState) {
        val daySeed = state.year * 10000 + state.month * 100 + state.day
        val rng = Random(daySeed)
        val seasonInfo = Seasons.of(state)
        val season = seasonInfo.season.label
        val harvest = if (season == "秋") 2 else if (season == "冬") 0 else 1
        val farmers = state.people.count { it.occupation == "农户" }
        val fishers = state.people.count { it.occupation == "渔户" }
        val herbalists = state.people.count { it.occupation == "药农" }
        val hunters = state.people.count { it.occupation == "猎户" }
        val dailySupply = mapOf(
            "白米" to farmers * (1 + harvest + rng.nextInt(0, 2)),
            "糙米" to farmers * (2 + harvest + rng.nextInt(0, 2)),
            "小麦" to farmers * (1 + harvest),
            "白菜" to farmers * (if (season == "冬") 3 else 1),
            "萝卜" to farmers * (if (season == "冬") 3 else 1),
            "青菜" to farmers * (if (season == "春" || season == "秋") 2 else 1),
            "南瓜" to farmers * (if (season == "秋") 2 else 0),
            "玉米" to farmers * (if (season == "夏" || season == "秋") 2 else 0),
            "黄豆" to farmers * (if (season == "秋") 2 else 1),
            "绿豆" to farmers * (if (season == "夏") 2 else 0),
            "红豆" to farmers * (if (season == "秋") 1 else 0),
            "苹果" to farmers * (if (season == "秋") 2 else 0),
            "梨" to farmers * (if (season == "秋") 2 else 0),
            "鸡蛋" to farmers * rng.nextInt(0, 3),
            "猪肉" to hunters * rng.nextInt(0, 2),
            "鹿肉" to hunters * rng.nextInt(0, 2),
            "兔肉" to hunters * rng.nextInt(0, 2),
            "兽皮" to hunters * rng.nextInt(0, 2),
            "鲜鱼" to fishers * rng.nextInt(1, 4),
            "鲫鱼" to fishers * rng.nextInt(0, 3),
            "鲤鱼" to fishers * rng.nextInt(0, 2),
            "河虾" to fishers * rng.nextInt(0, 2),
            "木料" to hunters * rng.nextInt(0, 2),
            "常见草药" to herbalists * (if (season == "春" || season == "夏") rng.nextInt(1, 3) else 0),
            "止血草" to herbalists * (if (season == "春" || season == "夏") rng.nextInt(0, 2) else 0)
        )
        // 资源全类同规则：NPC 日产与玩家采集抽同一产能点存量，
        // 集市单品上限 60，满仓部分不生产（留在源头），不凭空入市。
        fun siteOf(item: String): Pair<String, String>? = when (item) {
            "白米", "糙米", "小麦", "白菜", "萝卜", "青菜", "南瓜", "玉米",
            "黄豆", "绿豆", "红豆", "苹果", "梨" -> "grain" to "镇外田地"
            "木料" -> "wood" to "山林"
            "常见草药", "止血草" -> "herb" to "镇外田地"
            "鲜鱼", "鲫鱼", "鲤鱼", "河虾" -> "fish" to "溪边"
            "猪肉", "鹿肉", "兔肉", "兽皮" -> "hunt" to "山林"
            "清水" -> "water" to "溪边"
            else -> null // 鸡蛋等农家副产无产能点，仅受集市上限约束
        }
        fun addSupply(item: String, amount: Int) {
            if (amount <= 0) return
            val room = (Resources.MARKET_STOCK_CAP -
                (state.marketStock[item] ?: 0).coerceAtLeast(0)).coerceAtLeast(0)
            var added = minOf(amount, room)
            val site = siteOf(item)
            if (site != null) {
                added = SiteCapacity.harvest(state, site.first, site.second, added)
            }
            if (added > 0) state.marketStock[item] =
                (state.marketStock[item] ?: 0).coerceAtLeast(0) + added
        }
        dailySupply.forEach { (item, amount) -> addSupply(item, amount) }
        addSupply("清水", 3) // 镇民汲水入市，与玩家打水同一水源池
        // P4.1 market day: farm households bring extra produce to town.
        val marketBonus = Seasons.marketSupplyBonus(seasonInfo) * farmers
        if (marketBonus > 0) {
            addSupply("白米", marketBonus)
            addSupply("青菜", marketBonus)
            addSupply("鸡蛋", marketBonus / 2)
        }
        // Town households consume part of the incoming goods every day.
        val dailyDemand = mapOf(
            "白米" to 2, "糙米" to 3, "小麦" to 1, "白菜" to 2, "萝卜" to 1,
            "青菜" to 2, "猪肉" to 1, "鲜鱼" to 1, "鸡蛋" to 1, "食盐" to 1,
            "粗粮饼" to 2, "粗茶" to 1, "清水" to 2
        )
        dailyDemand.forEach { (item, amount) ->
            val stock = state.marketStock[item] ?: 0
            state.marketStock[item] = (stock - amount).coerceAtLeast(0)
        }
        // 专科库存同样抽产能点（药农的草药先供集市再供医馆，同一池），
        // 作坊木器耗林木存量；纸品为加工品仅受上限约束。
        fun addSpecialty(key: String, amount: Int, kind: String?, location: String) {
            val room = (Resources.MARKET_STOCK_CAP -
                (state.specialtyMarketStock[key] ?: 0).coerceAtLeast(0)).coerceAtLeast(0)
            var added = minOf(amount, room)
            if (kind != null) added = SiteCapacity.harvest(state, kind, location, added)
            if (added > 0) state.specialtyMarketStock[key] =
                (state.specialtyMarketStock[key] ?: 0).coerceAtLeast(0) + added
        }
        if (herbalists > 0) {
            addSpecialty("医馆::常见草药", herbalists, "herb", "镇外田地")
            if (season == "春" || season == "夏")
                addSpecialty("医馆::止血草", herbalists, "herb", "镇外田地")
        }
        if (state.day % 3 == 0) {
            addSpecialty("作坊::木凳", 1, "wood", "山林")
            addSpecialty("作坊::竹篮", 1, "wood", "山林")
            addSpecialty("书斋::宣纸", 2, null, "")
        }
        if (state.day % 5 == 0) addSpecialty("静室::普通符纸", 2, null, "")
        // P4.4 regional markets: staples restock slowly (capped), and
        // city consumption drains flooded stock so dumping goods in
        // the prefecture cannot be repeated at full price forever.
        listOf("青河县::白米", "青河县::木料", "青河县::铁矿石",
            "临江府::白米", "临江府::食盐",
            "北境边塞::兽皮", "北境边塞::羊毛",
            "南疆药谷::常见草药", "东海渔港::鱼干", "东海渔港::食盐").forEach { key ->
            val current = state.specialtyMarketStock[key] ?: 0
            if (current < 30) state.specialtyMarketStock[key] = current + 1
        }
        state.specialtyMarketStock.keys
            .filter { it.startsWith("青河县::") || it.startsWith("临江府::") }
            .forEach { key ->
                val current = state.specialtyMarketStock[key] ?: 0
                if (current > 30) state.specialtyMarketStock[key] = current - 3
            }
        val spoilChance = if (season == "夏") 30 else 12
        ItemCatalog.all.filter { it.perishable }.forEach { item ->
            val carried = state.inventory[item.name] ?: 0
            if (carried > 0 && rng.nextInt(100) < spoilChance) {
                state.inventory[item.name] = carried - 1
                state.journal.add(0, "行囊中的" + item.name + "有一份因存放日久而变质。")
            }
            val marketAmount = state.marketStock[item.name] ?: 0
            if (marketAmount > 0 && rng.nextInt(100) < spoilChance) state.marketStock[item.name] = marketAmount - 1
            state.specialtyMarketStock.keys.filter { it.endsWith("::" + item.name) }.forEach { key ->
                val amount = state.specialtyMarketStock[key] ?: 0
                if (amount > 0 && rng.nextInt(100) < spoilChance) state.specialtyMarketStock[key] = amount - 1
            }
        }
        state.marketStock.forEach { (item, stock) ->
            val definition = ItemCatalog.find(item) ?: return@forEach
            val previous = (state.marketPrices[item] ?: definition.basePrice).toDouble()
            // E29 缺货平滑定价（替代库存阶梯分档）：今日需求/供给驱动
            // 连续调价，成交量守恒（traded<=供给+库存），缺货率记 EMA。
            // 空市（无需求无供给）不动价，防季节系数逐日复利漂移。
            val demand = (dailyDemand[item] ?: 0).toDouble()
            val supply = (dailySupply[item] ?: 0).toDouble()
            if (demand <= 0.0 && supply <= 0.0) {
                state.marketPrices[item] = PriceGuard.clampUnitPrice(
                    previous.toLong(), definition.basePrice)
                return@forEach
            }
            val traded = minOf(demand, supply + stock.coerceAtLeast(0))
            state.marketShortagePermille[item] =
                MarketPricing.updateShortageEmaPermille(
                    state.marketShortagePermille[item] ?: 0, demand, traded)
            val repriced = MarketPricing.reprice(
                previous, definition.basePrice, demand, supply,
                stock.coerceAtLeast(0).toDouble())
            // P4.1 季节漂移：向季节目标价靠拢 1/3，仍钳 [base/2, base*2]。
            val seasonalTarget = repriced *
                Seasons.priceTargetPercent(seasonInfo)
                    .coerceIn(PriceGuard.MIN_PERCENT, PriceGuard.MAX_PERCENT) / 100.0
            state.marketPrices[item] = PriceGuard.clampUnitPrice(
                (repriced + (seasonalTarget - repriced) / 3.0).toLong(),
                definition.basePrice
            )
        }
        state.journal.add(0, "集市日常盘货：时值" + season + "季" + seasonInfo.phase +
            (seasonInfo.festival?.let { "，今日" + it } ?: "") +
            (if (seasonInfo.isMarketDay) "，今日开集，农货供应充足" else "") + "。")
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }

    /**
     * Advance the world clock, settling each crossed boundary exactly
     * once in [TimeProgression] order: entering an hour settles NPC
     * schedules/income for that hour; crossing midnight then settles the
     * new day (hunger/stamina, NPC fatigue, market economy). The result
     * depends only on total elapsed minutes, never on how the advance
     * was split across calls, and a zero/negative advance settles nothing.
     */
    fun advanceMinutes(state: GameState, minutes: Int) {
        val plan = TimeProgression.plan(TimeProgression.clockOf(state), minutes)
        if (plan.minutes <= 0) return
        var familyDaysSettled = 0
        plan.boundaries.forEach { boundary ->
            applyClock(state, boundary.at)
            when (boundary) {
                is TimeProgression.Boundary.HourEntered -> simulateNpcHour(state)
                is TimeProgression.Boundary.DayStarted -> {
                    // P1.5 offline cap: at most MAX_SETTLE_DAYS of family
                    // life per advance; further days are marked skipped.
                    settleNewDay(
                        state, boundary,
                        allowFamilySettle = familyDaysSettled < FamilyLife.MAX_SETTLE_DAYS
                    )
                    familyDaysSettled++
                }
            }
        }
        applyClock(state, plan.end)
        // Ordinary passage of time does not restore player energy; only
        // explicit rest/sleep actions do. NPC fatigue eases by 1 per
        // 3 hours of absolute time crossed, split-invariantly.
        // P3.4: stealth alert decays 5/hour of world time crossed,
        // split-invariantly like NPC fatigue recovery below.
        Stealth.decay(state, TimeProgression.blocksCrossed(plan.start, plan.end, 60))
        val fatigueRecovery = TimeProgression.blocksCrossed(plan.start, plan.end, 180)
        if (fatigueRecovery > 0) {
            state.people.forEach { it.fatigue = max(0, it.fatigue - fatigueRecovery) }
        }
    }

    private fun applyClock(state: GameState, clock: TimeProgression.Clock) {
        state.year = clock.year; state.month = clock.month; state.day = clock.day
        state.hour = clock.hour; state.minute = clock.minute
    }

    /** Daily settlement for the day the clock has just entered. */
    private fun settleNewDay(
        state: GameState, boundary: TimeProgression.Boundary.DayStarted,
        allowFamilySettle: Boolean = true
    ) {
        state.hunger = min(100, state.hunger + 4)
        state.stamina = max(0, state.stamina - 3)
        // Starvation costs health once per day entered, not once per call.
        if (state.hunger >= 90) state.health = max(0, state.health - 2)
        state.people.forEach { person ->
            person.fatigue = min(100, person.fatigue + 2)
            if (person.mood > 25 && Random(state.year * 100000 + state.month * 1000 + state.day + person.id.hashCode()).nextInt(100) < 12)
                person.lastMemory = "今日忙于自己的生活"
        }
        // D24 快慢状态：mood 过夜回归中性、怒气消散、怨恨慢衰、久疏微衰。
        Relationships.settleDay(state)
        if (boundary.crossedYear) state.age++
        // P3.5: injury recovers one grade per day entered.
        Combat.recoverDaily(state)
        // P1.5 family life: income, fatigue, health/wealth summary and
        // restrained notable events, once per absolute day.
        FamilyLife.settleDay(state, Relationships.absoluteDay(state), allowFamilySettle)
            .forEach { entry -> state.journal.add(0, entry) }
        // P4.6 aging/illness/lifecycle, once per day entered.
        LifeCycle.settleDay(state, boundary.crossedYear)
            .forEach { entry -> state.journal.add(0, entry) }
        Medical.settleDay(state)
            .forEach { entry -> state.journal.add(0, entry) }
        if (boundary.crossedYear) {
            Succession.settleYear(state)
                .forEach { entry -> state.journal.add(0, entry) }
        }
        Lifespan.settleDay(state, boundary.crossedYear)
            .forEach { entry -> state.journal.add(0, entry) }
        // 转世重生：记忆渐醒/神魂排斥/身穿语言与户籍盘查。
        Reincarnation.settleDay(state, boundary.crossedYear)
            .forEach { entry -> state.journal.add(0, entry) }
        // P4.17 机缘每日判定（极低频、长冷却）。
        Paths.settleDay(state)
        // P4.18 妖兽生态每日结算：繁衍恢复、躁动推密林隐患。
        Beasts.settleDay(state)
            .forEach { entry -> state.journal.add(0, entry) }
        // P4.20 势力生命周期与朝代更替每日演化。
        FactionLifecycle.settleDay(state)
            .forEach { entry -> state.journal.add(0, entry) }
        // P4.21 领地每日结算：税收/分红/隐患冲击/NPC 开拓。
        Territory.settleDay(state)
            .forEach { entry -> state.journal.add(0, entry) }
        // P4.22 国家制度/政宗关系每日演化。
        Nations.settleDay(state)
            .forEach { entry -> state.journal.add(0, entry) }
        // P4.24 丹毒每日消退。
        Alchemy.settleDay(state)
        // P4.25 秘境开启纪事与产出入市。
        SecretRealms.settleDay(state)
            .forEach { entry -> state.journal.add(0, entry) }
        // P4.30 事件池与经营产业每日结算。
        EventPool.settleDay(state).forEach { entry -> state.journal.add(0, entry) }
        Business.settleDay(state).forEach { entry -> state.journal.add(0, entry) }
        // P4.16 经济每日结算：利息、租金、物价指数、破产。
        Economy.settleDay(state)
            .forEach { entry -> state.journal.add(0, entry) }
        // P4.15 势力外交每日演化，积怨驱动隐患。
        Diplomacy.settleDay(state)
            .forEach { entry -> state.journal.add(0, entry) }
        // P4.14 极端事件隐患每日积攒与阈值爆发（长冷却）。
        Jianghu.settleDay(state)
            .forEach { entry -> state.journal.add(0, entry) }
        // P4.10 正月征税与年俸（taxYear 守卫，每年只结算一次）。
        if (boundary.crossedYear) {
            Civics.settleYear(state)
                .forEach { entry -> state.journal.add(0, entry) }
        }
        // 职位日俸单账：村职/宗门职由对应池转移支付，欠薪入状态。
        Professions.settleDailyPostPay(state)
            .forEach { entry -> state.journal.add(0, entry) }
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
        simulateDailyEconomy(state)
        if (boundary.crossedMonth) state.journal.add(0, "进入" + state.year + "年" + state.month + "月。")
    }
}
