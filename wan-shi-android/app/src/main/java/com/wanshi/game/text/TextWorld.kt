package com.wanshi.game.text

import kotlin.random.Random

/**
 * 《万世》文字版世界层（纯 Kotlin，无 Android 依赖）。
 *
 * 世界规模（用户 2026-12-16 设定 + 2026-12-29 纠正）：百州量级——
 * 开局约 100 国、演化后几百国、无主之地约四成、地貌气候多样、
 * 门派与国家自发诞生更替、玩家可建村→镇→城→国、国家与修仙关系
 * （供奉/合作/傀儡/修仙为主）、秘境/小千/大千/其他星球程序化生成。
 * 现有 17 地点只是首批详细层（近处详细），远州走统计层，
 * 眼界随境界/身份解锁。柳溪镇只是出生地之一。
 *
 * 复用不重写：百州/国家生成算法与词表镜像远端现有代码
 * （Resources.kt PROVINCES/generatedCountry、Nations.kt SEEDS/SECT_RELATIONS、
 * Regions.kt 三区域、PopulationPool.kt BASE_POPULATION；batch2/files 只含
 * 引用未含这些源文件，故按远端只读原文同种子同词表复刻为纯函数，
 * 默认种子下州名/国名/地貌与现有代码一致，整合时应改为直接调用原模块）。
 * 17 地点名以 batch2 代码为准（WanshiMap 12 图上节点 + 5 图外场所）。
 */

// ---------- 层级与眼界 ----------

/** 聚落/地点层级：村镇→县→府→州→京城，及宗门山门/秘境/江湖据点等特殊层。 */
enum class PlaceTier(val label: String, val rank: Int) {
    WILD("野地", 0), VILLAGE("村落", 1), TOWN("镇", 2), COUNTY("县", 3),
    PREFECTURE("府", 4), PROVINCE("州", 5), CAPITAL("京城", 6),
    SECT_GATE("宗门山门", 4), SECRET_REALM("秘境", 5),
    JIANGHU_STRONGHOLD("江湖势力据点", 3), MARKET("坊市", 3),
    BORDER_FORT("边塞", 3), PORT("渔港", 3), SUB_SCENE("镇内场所", 1)
}

/** 模拟详细度：近处详细、远处统计、眼界外锁定。 */
enum class DetailLevel { DETAILED, STATISTICAL, LOCKED }

/**
 * 眼界：境界档（0=凡人，1=炼气，2=筑基，其上按 10 境×12 层折算档位，
 * 高境界名以现有境界表为准此处不编造）+ 身份档（0=布衣…5=皇族/宗门高层）。
 * 眼界决定可见/可达/详细度（总纲：有多大能力就有多大眼界）。
 */
data class Horizon(val realmTier: Int = 0, val identityRank: Int = 0) {
    /** 可见州数：凡人只知近州，境界/身份越高天下图鉴越全。 */
    val visibleProvinces: Int
        get() = (3 + realmTier * 12 + identityRank * 6).coerceIn(3, 100)
    val visibleCountries: Int
        get() = (5 + realmTier * 12 + identityRank * 6).coerceIn(5, 100)
}

// ---------- 首批详细层：17 地点 ----------

data class TextPlace(
    val id: String,
    val name: String,
    val tier: PlaceTier,
    /** 上级聚落 id（镇内场所→柳溪镇，县→府…），顶层为 null。 */
    val parentId: String?,
    /** 首批详细区关键 NPC 分配参考（原常驻分布表 1200/800×4/300×8/150×4）。 */
    val keyNpcTarget: Int,
    /** 统计总人口（PopulationPool.BASE_POPULATION 有据才填，无据 null 不编造）。 */
    val statPopulation: Int?,
    val faction: String,
    /** 物价档 1=廉 2=平 3=贵 4=极贵（坊市灵材）。 */
    val priceTier: Int,
    /** 眼界门槛：最低境界档 / 身份档（0=凡人布衣可达）。 */
    val minRealmTier: Int,
    val minIdentityRank: Int,
    /** false=无独立数据（镇内场所/仅地图节点），待补，不编造其独立人口与势力。 */
    val dataReady: Boolean,
    val note: String = ""
)

object TextWorld {
    // 17 地点：WanshiMap 12 节点 + OFF_MAP_PARENT 5 场所，名称与代码逐字一致。
    val PLACES: List<TextPlace> = listOf(
        TextPlace("liuxi", "柳溪镇", PlaceTier.TOWN, "qinghe", 1200, 3200, "大晟官府", 2, 0, 0, true, "出生地之一，非世界中心"),
        TextPlace("qinghe", "青河县", PlaceTier.COUNTY, "linjiang", 800, 18000, "大晟官府", 2, 0, 0, true),
        TextPlace("linjiang", "临江府", PlaceTier.PREFECTURE, null, 800, 65000, "大晟官府", 3, 0, 0, true),
        TextPlace("donghai", "东海渔港", PlaceTier.PORT, null, 800, 12000, "渔港商会", 2, 0, 0, true, "Regions:治安60/海风多雾"),
        TextPlace("beijing", "北境边塞", PlaceTier.BORDER_FORT, null, 800, 9000, "边军都护府", 3, 0, 0, true, "Regions:治安35/苦寒多雪"),
        TextPlace("jishi", "集市", PlaceTier.SUB_SCENE, "liuxi", 300, null, "大晟官府", 2, 0, 0, false, "镇内场所，独立数据待补"),
        TextPlace("tiandi", "镇外田地", PlaceTier.WILD, "liuxi", 300, null, "大晟官府", 1, 0, 0, false, "独立数据待补"),
        TextPlace("xibian", "溪边", PlaceTier.WILD, "liuxi", 300, null, "大晟官府", 1, 0, 0, false, "独立数据待补"),
        TextPlace("shanlin", "山林", PlaceTier.WILD, "liuxi", 300, 300, "妖族", 1, 0, 0, true),
        TextPlace("nanzhao", "南疆药谷", PlaceTier.VILLAGE, null, 300, 2600, "药谷百草堂", 3, 0, 0, true, "Regions:治安55/湿热多雨雾"),
        TextPlace("guguan", "山中古观", PlaceTier.SECT_GATE, null, 300, null, "待补（古观所属未定）", 2, 0, 0, false, "仅地图节点，势力/人口待补"),
        TextPlace("fangshi", "修仙坊市", PlaceTier.MARKET, "qinghe", 300, 4500, "散修联盟", 4, 1, 0, true, "凡人可至外围，内市需炼气（门槛待玩法层确认）"),
        TextPlace("zuofang", "作坊", PlaceTier.SUB_SCENE, "liuxi", 300, null, "大晟官府", 2, 0, 0, false, "镇内场所，独立数据待补"),
        TextPlace("yiguan", "医馆", PlaceTier.SUB_SCENE, "liuxi", 150, null, "大晟官府", 2, 0, 0, false, "镇内场所，独立数据待补"),
        TextPlace("shuzhai", "书斋", PlaceTier.SUB_SCENE, "liuxi", 150, null, "大晟官府", 2, 0, 0, false, "镇内场所，独立数据待补"),
        TextPlace("jingshi", "静室", PlaceTier.SUB_SCENE, "liuxi", 150, null, "大晟官府", 1, 0, 0, false, "镇内场所，独立数据待补"),
        TextPlace("zhuchu", "住处", PlaceTier.SUB_SCENE, "liuxi", 150, null, "大晟官府", 1, 0, 0, false, "镇内场所，独立数据待补")
    )
    val placeById: Map<String, TextPlace> = PLACES.associateBy { it.id }
    val placeByName: Map<String, TextPlace> = PLACES.associateBy { it.name }

    // ---------- 旅途网络 ----------
    data class TravelEdge(
        val fromId: String, val toId: String,
        /** 步行分钟；仅青河县-柳溪镇 180 有据（WanshiMap 比例尺），余 estimated=true 待 Travel 原表校准。 */
        val walkMinutes: Int,
        val estimated: Boolean,
        /** 路况 1=险 2=差 3=平 4=官道。 */
        val roadQuality: Int,
        val caravanRoute: Boolean,
        /** 传送阵接口标记（现有 Teleport.kt 阵点 id 未在 batch2，待接线核对）。 */
        val teleportInterface: Boolean = false
    )

    private fun e(a: String, b: String, min: Int, q: Int, caravan: Boolean, tp: Boolean = false, est: Boolean = true) =
        TravelEdge(a, b, min, est, q, caravan, tp)

    val EDGES: List<TravelEdge> = listOf(
        e("liuxi", "qinghe", 180, 4, true, est = false),
        e("liuxi", "jishi", 10, 4, false), e("liuxi", "tiandi", 30, 3, false),
        e("liuxi", "xibian", 40, 3, false), e("liuxi", "shanlin", 90, 2, false),
        e("liuxi", "yiguan", 5, 4, false), e("liuxi", "zuofang", 10, 4, false),
        e("liuxi", "shuzhai", 10, 4, false), e("liuxi", "jingshi", 5, 4, false),
        e("liuxi", "zhuchu", 5, 4, false), e("liuxi", "guguan", 150, 2, false),
        e("tiandi", "xibian", 30, 3, false), e("jishi", "qinghe", 170, 4, true),
        e("qinghe", "linjiang", 600, 4, true, tp = true),
        e("qinghe", "fangshi", 120, 3, true, tp = true),
        e("qinghe", "shanlin", 200, 2, false),
        e("linjiang", "donghai", 720, 4, true, tp = true),
        e("linjiang", "beijing", 1440, 3, true),
        e("fangshi", "guguan", 180, 2, false),
        e("shanlin", "nanzhao", 900, 1, true),
        e("shanlin", "guguan", 120, 2, false),
        e("donghai", "beijing", 1800, 2, true)
    )

    fun neighbors(placeId: String): List<TravelEdge> =
        EDGES.filter { it.fromId == placeId || it.toId == placeId }

    /** BFS 连通集（旅途图连通性校验/可达判定）。 */
    fun reachableFrom(startId: String): Set<String> {
        val seen = mutableSetOf(startId); val queue = ArrayDeque(listOf(startId))
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (edge in neighbors(cur)) {
                val next = if (edge.fromId == cur) edge.toId else edge.fromId
                if (seen.add(next)) queue.add(next)
            }
        }
        return seen
    }

    /** 眼界扩张：境界/身份决定地点可见可达。 */
    fun canAccess(place: TextPlace, horizon: Horizon): Boolean =
        horizon.realmTier >= place.minRealmTier && horizon.identityRank >= place.minIdentityRank

    fun visiblePlaces(horizon: Horizon): List<TextPlace> = PLACES.filter { canAccess(it, horizon) }

    // ---------- 势力表 ----------
    enum class FactionKind { SECT, SCHOOL, SIDE_DOOR, RELIGION, CULT, IMPERIAL, JIANGHU, OTHER }

    data class Faction(
        val name: String, val kind: FactionKind,
        /** true=名称有据（代码/规格）；false=类别占位，待设定补名，禁止当正式名展示。 */
        val named: Boolean, val note: String = ""
    )

    /**
     * 宗门7/门派6/旁门14（text-events-count 计数）；有据名：青云宗（Origins）、
     * 少林/妖族（FactionLifecycle 注释）、血莲教（极端事件邪教）、
     * 商会/散修联盟（Origins）、边军都护府/药谷百草堂/渔港商会（Regions）。
     * 其余占位待补——门派国家自发诞生更替，运行时由演化层生成新势力，
     * 本表只是开局种子。
     */
    val FACTIONS: List<Faction> = buildList {
        add(Faction("青云宗", FactionKind.SECT, true, "Origins 宗门弟子"))
        repeat(6) { add(Faction("宗门占位${it + 2}", FactionKind.SECT, false, "待设定补名")) }
        add(Faction("少林", FactionKind.SCHOOL, true, "FactionLifecycle 开局种子"))
        repeat(5) { add(Faction("门派占位${it + 2}", FactionKind.SCHOOL, false, "待设定补名")) }
        repeat(14) { add(Faction("旁门占位${it + 1}", FactionKind.SIDE_DOOR, false, "待设定补名")) }
        add(Faction("血莲教", FactionKind.CULT, true, "邪教，极端事件隐患"))
        add(Faction("佛道", FactionKind.RELIGION, true, "Nations 大晟宗教构成"))
        add(Faction("萨满长生天", FactionKind.RELIGION, true, "Nations 北境汗国"))
        add(Faction("巫教药神", FactionKind.RELIGION, true, "Nations 南诏"))
        add(Faction("妈祖海神", FactionKind.RELIGION, true, "Nations 东海商盟"))
        add(Faction("妖族", FactionKind.JIANGHU, true, "FactionLifecycle 开局种子"))
        add(Faction("商会", FactionKind.OTHER, true, "Origins"))
        add(Faction("散修联盟", FactionKind.JIANGHU, true, "Origins 落魄修士旁支"))
        add(Faction("边军都护府", FactionKind.OTHER, true, "Regions 北境边塞"))
        add(Faction("药谷百草堂", FactionKind.OTHER, true, "Regions 南疆药谷"))
        add(Faction("渔港商会", FactionKind.OTHER, true, "Regions 东海渔港"))
        // 皇权链（Court/PopulationPool 原型有据：皇帝/内阁/藩王）
        listOf("皇帝", "内阁", "藩王", "府衙", "县衙", "镇公所").forEach {
            add(Faction(it, FactionKind.IMPERIAL, true, "皇权链层级"))
        }
    }

    // ---------- 百州百国生成层（镜像 Resources/Nations） ----------
    val GEOGRAPHIES = listOf("平原", "丘陵", "山地", "高原", "沙漠", "极寒雪原", "草原", "雨林", "海岛", "沼泽", "火山地带", "河谷")
    val CLIMATES = listOf("温润", "干旱", "严寒", "湿热", "四季分明", "终年多雨", "昼夜温差大")
    val SPECIALTIES = listOf("粮食", "铁矿", "铜矿", "金矿", "灵石矿", "药材", "灵植", "马匹", "皮货", "珍珠", "盐铁", "丝绸", "茶叶", "木材", "妖兽材料", "海产")
    val REGIMES = listOf("君主集权", "部族联盟", "宗门共治", "商会自治", "军阀割据", "城邦议会", "神权祭司", "贵族分封", "修士治国", "游牧汗国")
    /** 国家-修仙关系（Nations.SECT_RELATIONS 原文）。 */
    val SECT_RELATIONS = listOf("修士治国", "供奉宗门", "合作互市", "互不干涉", "傀儡朝廷", "敌对灭道")
    private val PROVINCE_HEADS = listOf(
        "云", "沧", "澜", "岳", "岚", "朔", "漠", "泽", "澜", "衡",
        "荆", "扬", "雍", "梁", "兖", "青", "徐", "冀", "幽", "并",
        "益", "交", "广", "宁", "肃", "凉", "秦", "陇", "河", "江",
        "淮", "汉", "湘", "赣", "闽", "越", "吴", "楚", "蜀", "滇",
        "黔", "桂", "琼", "辽", "燕", "赵", "魏", "韩", "齐", "鲁"
    )

    data class Province(
        val index: Int, val name: String, val geography: String,
        val climate: String, val specialty: String,
        /** 无主之地占比%（Resources: 15+rng60，均值约四成）。 */
        val unclaimedPercent: Int,
        /** 统计总人口（远州只统计不逐人；量级由州档确定性生成）。 */
        val statPopulation: Long
    )

    data class Country(
        val id: String, val name: String, val tier: String,
        val provinceIndex: Int, val regime: String,
        val prosperity: Int, val security: Int, val power: Int,
        val sectRelation: String, val alive: Boolean = true
    ) {
        val banditry: Int get() = (100 - security).coerceIn(0, 100)
        /** 府/县/村镇统计层级数（层级完整：州→国→府→县→村镇）。 */
        val prefectures: Int get() = when (tier) { "大国" -> 12; "王国" -> 7; "小国" -> 4; "城邦" -> 1; else -> 0 }
        val counties: Int get() = prefectures * 6 + if (tier == "部落") 3 else 0
        val towns: Int get() = counties * 8
        val villages: Int get() = towns * 12
    }

    /** 玩家所在国在生成盘中的稳定 id（5 种子国之首，州 0）。 */
    const val PLAYER_COUNTRY_ID: String = "seed_dasheng"

    /** 生成盘默认国名；引擎 dynastyName 未给/为空时用它。 */
    const val DEFAULT_PLAYER_COUNTRY_NAME: String = "大晟"

    /**
     * 老存档迁移种子：引擎 WorldSeed.LEGACY_SEED 的文字层镜像
     * （两层不互相 import，verify 测试断言相等）。宿主未给种子
     * （0）时文字层按此种子生成 = 迁移前写死的固定世界，不变。
     */
    const val LEGACY_WORLD_SEED: Long = 20261229L

    data class GeneratedWorld(
        val seed: Long,
        val provinces: List<Province>,
        val countries: List<Country>
    ) {
        /** 玩家所在国（引擎 dynastyName 覆盖后的那一国）。 */
        val playerCountry: Country?
            get() = countries.firstOrNull { it.id == PLAYER_COUNTRY_ID }
        val unclaimedRatio: Double get() = provinces.map { it.unclaimedPercent }.average() / 100.0
        val totalStatPopulation: Long get() = provinces.sumOf { it.statPopulation }
        fun countriesIn(provinceIndex: Int): List<Country> = countries.filter { it.provinceIndex == provinceIndex }
        /** 近处详细（首批详细区所在近州）/眼界内统计/眼界外锁定。 */
        fun detailOf(provinceIndex: Int, horizon: Horizon): DetailLevel = when {
            provinceIndex < 5 -> DetailLevel.DETAILED
            provinceIndex < horizon.visibleProvinces -> DetailLevel.STATISTICAL
            else -> DetailLevel.LOCKED
        }
    }

    /**
     * 种子生成百州百国并固定：默认 seed=0 时与现有 Resources/Nations
     * 完全一致（州 rng=9100+i*37，国 rng=42000+i*131，5 种子国+95 生成国）。
     * 非默认 seed 整体偏移，仍确定性可复现。演化（分裂/新建/合并/消亡至
     * 几百国）由运行时演化层在 Country 列表上增删，本函数只给开局固定盘。
     *
     * 国名对齐（batch6 分片4）：[playerCountryName] 是引擎真值
     * GameState.dynastyName。玩家所在国（[PLAYER_COUNTRY_ID]，州 0）
     * 的名字以引擎真值覆盖种子国名「大晟」——朝代更替后文字层诸国/
     * 国势页显示的仍是玩家真所在国，不再按名匹配落空；其余 99 国
     * 照种子生成不变。若种子盘里另有一国恰与引擎国名同名，该国改
     * 名「X（同名异邦）」消歧（确定性），保证国名全局唯一可匹配。
     * [playerCountryName] 为 null/空白/「大晟」时结果与覆盖前逐字
     * 一致（老存档迁移世界不变，verify 指纹断言）。
     * 州名由州序确定性生成（与种子无关），同种子恒一致；州地貌/
     * 气候/特产/无主比/人口随种子变化。
     */
    fun generateWorld(
        seed: Long = 0L,
        playerCountryName: String? = null
    ): GeneratedWorld {
        val provinces = (0 until 100).map { i ->
            val rng = Random(9100L + i * 37L + seed * 1000003L)
            val geo = GEOGRAPHIES[rng.nextInt(GEOGRAPHIES.size)]
            val climate = CLIMATES[rng.nextInt(CLIMATES.size)]
            val specialty = SPECIALTIES[rng.nextInt(SPECIALTIES.size)]
            val unclaimed = 15 + rng.nextInt(60)
            // 统计人口：地貌承载力×(1-无主占比)，沙漠/极寒低、平原河谷高；
            // 百州合计几十亿量级（用户定死总人口几十亿统计层）。
            val carry = when (geo) {
                "平原", "河谷" -> 90_000_000L; "丘陵", "草原" -> 55_000_000L
                "山地", "雨林", "沼泽" -> 30_000_000L; "高原", "海岛" -> 18_000_000L
                "沙漠", "极寒雪原" -> 6_000_000L; else -> 12_000_000L
            }
            val pop = carry * (100 - unclaimed) / 100 * (70 + rng.nextInt(60)) / 100
            Province(
                i,
                PROVINCE_HEADS[i % PROVINCE_HEADS.size] +
                    listOf("州", "原", "泽", "岭", "海", "漠", "川", "郡")[i / 50 + (i % 3)] +
                    if (i >= 50) "外" else "",
                geo, climate, specialty, unclaimed, pop
            )
        }
        // 5 种子国（Nations.SEEDS 原文：名/制度/繁荣/治安/政宗关系）
        val seedCountries = listOf(
            Country("seed_dasheng", "大晟", "大国", 0, "君主集权", 65, 60, 900, "供奉宗门"),
            Country("seed_beijing", "北境汗国", "王国", 1, "部族联盟", 45, 35, 780, "合作互市"),
            Country("seed_nanzhao", "南诏", "王国", 2, "宗门共治", 55, 50, 660, "修士治国"),
            Country("seed_donghai", "东海商盟", "王国", 3, "商会自治", 80, 55, 540, "合作互市"),
            Country("seed_xiliang", "西凉军镇", "王国", 4, "军阀割据", 35, 25, 420, "傀儡朝廷")
        )
        val generated = (0 until 95).map { i ->
            val rng = Random(42000L + i * 131L + seed * 1000003L)
            val tier = when { i < 6 -> "大国"; i < 26 -> "王国"; i < 62 -> "小国"; i < 84 -> "城邦"; else -> "部落" }
            val suffix = when (tier) {
                "大国" -> listOf("帝国", "皇朝", "大国")[rng.nextInt(3)]
                "王国" -> "王国"; "小国" -> "国"; "城邦" -> "城邦"; else -> "部落"
            }
            val name = PROVINCE_HEADS[rng.nextInt(PROVINCE_HEADS.size)] +
                listOf("安", "宁", "昭", "晟", "澜", "朔", "岳", "泽", "衡", "沧")[rng.nextInt(10)] + suffix
            val province = rng.nextInt(100)
            val regime = REGIMES[rng.nextInt(REGIMES.size)]
            val prosperity = 25 + rng.nextInt(65)
            val security = 20 + rng.nextInt(70)
            val power = when (tier) {
                "大国" -> 700 + rng.nextInt(500); "王国" -> 350 + rng.nextInt(350)
                "小国" -> 150 + rng.nextInt(200); "城邦" -> 70 + rng.nextInt(120)
                else -> 40 + rng.nextInt(90)
            }
            // 政宗关系：修士治国制度必修仙为主，其余按种子分布六类
            val relation = if (regime == "修士治国") "修士治国"
                else SECT_RELATIONS[rng.nextInt(SECT_RELATIONS.size)]
            Country("c$i", name, tier, province, regime, prosperity, security, power, relation)
        }
        val engineCountryName = playerCountryName?.trim()
            ?.takeIf { it.isNotEmpty() }
        val countries = if (engineCountryName == null ||
            engineCountryName == DEFAULT_PLAYER_COUNTRY_NAME) {
            seedCountries + generated
        } else {
            (seedCountries + generated).map { country ->
                when {
                    country.id == PLAYER_COUNTRY_ID ->
                        country.copy(name = engineCountryName)
                    country.name == engineCountryName ->
                        country.copy(name = country.name + "（同名异邦）")
                    else -> country
                }
            }
        }
        return GeneratedWorld(seed, provinces, countries)
    }

    // ---------- 玩家建制与程序化界域（接口层） ----------
    enum class SettlementStage(val label: String, val minPopulation: Int) {
        VILLAGE("村", 50), TOWN("镇", 1000), CITY("城", 10000), NATION("国", 100000)
    }

    /** 无主之地开拓/升级判定（Territory 领地沙盒的纯函数接口）。 */
    fun canFoundOrUpgrade(stage: SettlementStage, population: Int, unclaimedPercent: Int): Boolean =
        population >= stage.minPopulation && unclaimedPercent > 0

    enum class RealmScale { SECRET_REALM, SMALL_WORLD, GREAT_WORLD, PLANET }

    data class ProceduralRealm(
        val id: String, val scale: RealmScale, val layers: Int,
        val minRealmTier: Int, val named: Boolean
    )

    /**
     * 秘境/小千/大千/其他星球程序化生成接口：现有 6 秘境 23 层
     * （text-events-count），秘境名未在 batch2/规格中给出，故占位不编造；
     * 小千/大千/星球随境界眼界解锁，种子确定性。
     */
    fun proceduralRealms(seed: Long, horizon: Horizon): List<ProceduralRealm> {
        val rng = Random(seed * 7919L + 13L)
        val realms = mutableListOf<ProceduralRealm>()
        val layers = listOf(3, 3, 4, 4, 4, 5) // 6 秘境 23 层（规格有据）
        layers.forEachIndexed { i, l ->
            realms += ProceduralRealm("secret_$i", RealmScale.SECRET_REALM, l, 1, named = false)
        }
        if (horizon.realmTier >= 3) repeat(3) {
            realms += ProceduralRealm("small_${rng.nextInt(100000)}", RealmScale.SMALL_WORLD, 9, 3, named = false)
        }
        if (horizon.realmTier >= 6) {
            realms += ProceduralRealm("great_${rng.nextInt(100000)}", RealmScale.GREAT_WORLD, 33, 6, named = false)
        }
        if (horizon.realmTier >= 8) repeat(2) {
            realms += ProceduralRealm("planet_${rng.nextInt(100000)}", RealmScale.PLANET, 1, 8, named = false)
        }
        return realms
    }
}
