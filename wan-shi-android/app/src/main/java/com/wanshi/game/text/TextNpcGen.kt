package com.wanshi.game.text

import kotlin.random.Random

/**
 * 《万世》文字版关键 NPC 生成器（纯 Kotlin 纯函数，无 Android 依赖）。
 *
 * 人口量级（用户定死）：关键 NPC 20,000（有身份/关系/记忆/可互动，
 * 分布百州百国宗门势力），总人口几十亿走统计层（TextWorld 省份统计）。
 * 旧 9,419 口径作废。构成：具名核心 19（现有手写，只登记接口）
 * + 生成关键 NPC 19,981 = 20,000。其中首批详细区（17 地点）按原常驻
 * 分布表参考分配 7,400，其余 12,581 按州/国/势力权重分片生成，
 * 按州分片加载（generateShard 只生成一州，不必全量驻留）。
 *
 * 生成规则（text-npc-expansion 规格）：种子确定性
 * seed = worldSeed ⊕ shardId ⊕ householdIdx；先户后人；职业配比按
 * 地点档；年龄结构幼25/青壮55/老20；性格四维；关系五类五档；
 * VoidLight 三档模拟分级；流动池 2,000 身份轮换（同日并发≤300）；
 * 晋升追踪名额 200。
 */
object TextNpcGen {
    const val KEY_NPC_TOTAL = 20_000
    const val NAMED_CORE = 19
    const val GENERATED_TOTAL = KEY_NPC_TOTAL - NAMED_CORE // 19,981
    const val DETAILED_REGION_TARGET = 7_400 // 首批详细区（17 地点分布表）
    const val FLOW_POOL_SIZE = 2_000
    const val FLOW_DAILY_CAP = 300
    const val PROMOTION_CAP = 200

    // ---------- 具名核心 19：只登记接口（WorldEngine.people 原文） ----------
    data class NamedNpcRef(val id: String, val name: String, val occupation: String, val location: String)

    val NAMED_19: List<NamedNpcRef> = listOf(
        NamedNpcRef("npc_vendor", "周掌柜", "商贩", "柳溪镇"),
        NamedNpcRef("npc_farmer", "赵伯", "农户", "柳溪镇"),
        NamedNpcRef("npc_scholar", "许秀才", "读书人", "柳溪镇"),
        NamedNpcRef("npc_healer", "陈郎中", "医者", "柳溪镇"),
        NamedNpcRef("npc_craftsman", "孙木匠", "工匠", "柳溪镇"),
        NamedNpcRef("npc_cultivator", "青衣修士", "修士", "柳溪镇"),
        NamedNpcRef("npc_fisher", "吴老三", "渔户", "溪边"),
        NamedNpcRef("npc_herbalist", "林婶", "药农", "镇外田地"),
        NamedNpcRef("npc_hunter", "赵山", "猎户", "山林"),
        NamedNpcRef("npc_fair_keeper", "玄市执事", "修士商贩", "修仙坊市"),
        NamedNpcRef("npc_county_merchant", "钱掌柜", "县城商贩", "青河县"),
        NamedNpcRef("npc_prefecture_merchant", "陆东家", "府城商贩", "临江府"),
        NamedNpcRef("npc_border_merchant", "韩铁山", "边塞商贩", "北境边塞"),
        NamedNpcRef("npc_border_guard", "罗铮", "边军守卒", "北境边塞"),
        NamedNpcRef("npc_valley_healer", "苏青囊", "药谷医者", "南疆药谷"),
        NamedNpcRef("npc_valley_picker", "阿篱", "采药人", "南疆药谷"),
        NamedNpcRef("npc_port_merchant", "沈潮生", "渔港商贩", "东海渔港"),
        NamedNpcRef("npc_port_boatman", "郑大橹", "船老大", "东海渔港"),
        NamedNpcRef("npc_yao", "白璃", "化形妖修", "山林")
    )

    // ---------- 职业配比（26 职业归组，规格权重） ----------
    enum class OccupationGroup(val label: String) {
        FARMER("农户"), CRAFTSMAN("工匠"), MERCHANT("商贾摊贩"), LABORER("雇工脚夫"),
        FISHER_HUNTER("渔猎樵采"), SCHOLAR_OFFICIAL("读书吏役医卜"),
        MONK_WANDERER("僧道游侠闲散"), CULTIVATOR("修士"), NONE("无业老幼")
    }

    enum class PlaceClass { MAIN_TOWN, COUNTY_CITY, VILLAGE, OUTPOST }

    fun placeClassOf(place: TextPlace): PlaceClass = when {
        place.id == "liuxi" -> PlaceClass.MAIN_TOWN
        place.tier in setOf(PlaceTier.COUNTY, PlaceTier.PREFECTURE, PlaceTier.PORT, PlaceTier.BORDER_FORT) -> PlaceClass.COUNTY_CITY
        place.tier in setOf(PlaceTier.MARKET, PlaceTier.SECT_GATE) -> PlaceClass.OUTPOST
        else -> PlaceClass.VILLAGE
    }

    /** 职业权重%（规格：镇农45工15商10雇10渔猎5读书5僧道5修士≤1；
     *  村农70；县商+工40；据点修士高）。 */
    fun occupationWeights(cls: PlaceClass): Map<OccupationGroup, Double> = when (cls) {
        PlaceClass.MAIN_TOWN -> mapOf(
            OccupationGroup.FARMER to 45.0, OccupationGroup.CRAFTSMAN to 15.0,
            OccupationGroup.MERCHANT to 10.0, OccupationGroup.LABORER to 10.0,
            OccupationGroup.FISHER_HUNTER to 5.0, OccupationGroup.SCHOLAR_OFFICIAL to 5.0,
            OccupationGroup.MONK_WANDERER to 5.0, OccupationGroup.CULTIVATOR to 0.5)
        PlaceClass.VILLAGE -> mapOf(
            OccupationGroup.FARMER to 70.0, OccupationGroup.CRAFTSMAN to 7.0,
            OccupationGroup.MERCHANT to 4.0, OccupationGroup.LABORER to 7.0,
            OccupationGroup.FISHER_HUNTER to 6.0, OccupationGroup.SCHOLAR_OFFICIAL to 2.0,
            OccupationGroup.MONK_WANDERER to 3.5, OccupationGroup.CULTIVATOR to 0.5)
        PlaceClass.COUNTY_CITY -> mapOf(
            OccupationGroup.FARMER to 20.0, OccupationGroup.CRAFTSMAN to 20.0,
            OccupationGroup.MERCHANT to 20.0, OccupationGroup.LABORER to 15.0,
            OccupationGroup.FISHER_HUNTER to 5.0, OccupationGroup.SCHOLAR_OFFICIAL to 10.0,
            OccupationGroup.MONK_WANDERER to 9.0, OccupationGroup.CULTIVATOR to 1.0)
        PlaceClass.OUTPOST -> mapOf(
            OccupationGroup.FARMER to 15.0, OccupationGroup.CRAFTSMAN to 15.0,
            OccupationGroup.MERCHANT to 20.0, OccupationGroup.LABORER to 10.0,
            OccupationGroup.FISHER_HUNTER to 5.0, OccupationGroup.SCHOLAR_OFFICIAL to 5.0,
            OccupationGroup.MONK_WANDERER to 10.0, OccupationGroup.CULTIVATOR to 20.0)
    }

    // ---------- 实体 ----------
    data class Personality(val courage: Int, val kindness: Int, val shrewdness: Int, val stubbornness: Int)

    enum class RelationType { KIN, IN_LAW, TEACHER, COHORT, HOMETOWN } // 亲族·姻亲·师生·同年·同乡

    /** 关系边：五类 × 五档亲疏（grade 1=疏…5=至亲）。 */
    data class RelationEdge(val fromId: String, val toId: String, val type: RelationType, val grade: Int)

    data class Household(
        val id: String, val shardId: String,
        val headOccupation: OccupationGroup,
        val wealthTier: Int, // 1贫 2平 3富 4大户
        val memberIds: List<String>
    )

    data class KeyNpc(
        val id: String, val name: String, val courtesyName: String,
        val female: Boolean, val age: Int,
        val occupation: OccupationGroup,
        val householdId: String, val householdRole: String,
        /** 分片归属：详细区=地点 id，远州=province 序号对应的 shardId。 */
        val shardId: String,
        val countryId: String, val faction: String,
        val personality: Personality,
        /** 境界档 0=凡人 1=炼气…（绝大多数凡人，修士按配比）。 */
        val realmTier: Int,
        val wealthTier: Int,
        val memoryCap: Int = 12
    ) {
        /** 紧凑存储估算字节（打包字段口径，规格 200B/人量级）。 */
        val compactBytes: Int get() = 48 + name.length * 3 + courtesyName.length * 3 + id.length + shardId.length + countryId.length + faction.length * 3
        fun encode(): String = listOf(id, name, courtesyName, if (female) "1" else "0", age,
            occupation.ordinal, householdId, householdRole, shardId, countryId, faction,
            personality.courage, personality.kindness, personality.shrewdness,
            personality.stubbornness, realmTier, wealthTier).joinToString("|")
    }

    data class Shard(
        val shardId: String,
        val households: List<Household>,
        val npcs: List<KeyNpc>,
        val edges: List<RelationEdge>
    )

    // 姓名池：姓复用 PopulationPool，名用通用字组合（生成名非手写具名）
    private val SURNAMES = listOf("沈", "顾", "林", "苏", "陆", "江", "白", "云", "萧", "叶", "楚", "秦", "韩", "赵", "钱", "孙", "李", "周", "吴", "郑", "王", "刘", "张", "陈", "杨", "黄", "周", "徐", "胡", "朱", "高", "罗", "梁", "宋", "谢", "唐", "冯", "于", "董", "程")
    private val GIVEN = listOf("安", "平", "康", "宁", "福", "禄", "寿", "喜", "春", "秋", "冬", "夏", "山", "水", "田", "石", "木", "金", "玉", "珍", "宝", "珠", "兰", "梅", "菊", "竹", "松", "柏", "桂", "桃", "杏", "梨", "枣", "麦", "稻", "谷", "丰", "收", "仓", "廪", "实", "诚", "信", "义", "仁", "礼", "智", "勇", "毅", "刚", "强", "健", "顺", "和", "清", "明", "亮", "光", "华", "荣", "贵", "富", "昌", "盛", "兴", "隆", "泰", "祥", "瑞", "吉", "庆", "贺", "年", "岁", "长", "生", "久", "远", "高", "大", "广", "厚", "德", "善", "美", "慧", "敏", "聪", "颖", "秀", "英", "杰", "俊", "才", "文", "武", "斌", "彬", "峰", "岭", "岩", "泉", "溪", "河", "湖", "海", "江", "潮", "浪", "波", "涛", "云", "风", "雨", "雪", "霜", "露", "霞", "虹", "星", "月", "日", "阳", "晨", "晓", "旭", "晖", "辉", "耀", "灿", "烂", "辉")
    private val COURTESY = listOf("子安", "伯平", "仲康", "叔宁", "季和", "子清", "伯明", "仲远", "叔长", "季生", "子厚", "伯德", "仲善", "叔美", "季慧", "子敏", "伯聪", "仲颖", "叔秀", "季英")

    private fun mixSeed(worldSeed: Long, shard: String, idx: Int): Long {
        var h = worldSeed xor 0x5DEECE66DL
        for (c in shard) h = h * 31 + c.code
        return h xor (idx.toLong() * 0x9E3779B97F4A7C15uL.toLong())
    }

    private fun pickOccupation(rng: Random, weights: Map<OccupationGroup, Double>): OccupationGroup {
        var roll = rng.nextDouble() * weights.values.sum()
        for ((occ, w) in weights) { roll -= w; if (roll <= 0) return occ }
        return OccupationGroup.FARMER
    }

    /**
     * 先户后人生成一个分片（详细区地点或远州），人数精确等于 target。
     * 户规模分布均值约 4.3（规格户均 4.2）；户内角色：户主/配偶(姻亲)/
     * 子女(幼年)/老人/成年亲属，年龄结构逼近幼25/青壮55/老20。
     */
    fun generateShard(
        worldSeed: Long, shardId: String, target: Int,
        cls: PlaceClass, countryId: String, factionPool: List<String>
    ): Shard {
        require(target >= 0)
        val weights = occupationWeights(cls)
        val households = mutableListOf<Household>()
        val npcs = mutableListOf<KeyNpc>()
        val edges = mutableListOf<RelationEdge>()
        var remaining = target
        var hIdx = 0
        val sizeWeights = listOf(2 to 10, 3 to 20, 4 to 30, 5 to 20, 6 to 12, 7 to 8)
        while (remaining > 0) {
            val rng = Random(mixSeed(worldSeed, shardId, hIdx))
            var size = run {
                var roll = rng.nextInt(sizeWeights.sumOf { it.second })
                var s = 4
                for ((sz, w) in sizeWeights) { roll -= w; if (roll < 0) { s = sz; break } }
                s
            }
            if (size > remaining) size = remaining
            // 尾户避免 1 人户：剩余 8 时拆 4+4 由下轮自然处理（size≤7）
            val hid = "$shardId-h$hIdx"
            val wealthTier = when (rng.nextInt(100)) { in 0..44 -> 1; in 45..84 -> 2; in 85..96 -> 3; else -> 4 }
            val faction = if (factionPool.isEmpty()) "无" else factionPool[rng.nextInt(factionPool.size)]
            val surname = SURNAMES[rng.nextInt(SURNAMES.size)]
            val members = mutableListOf<KeyNpc>()
            fun person(role: String, age: Int, female: Boolean, occ: OccupationGroup): KeyNpc {
                val p = KeyNpc(
                    id = "$hid-p${members.size}",
                    name = surname + GIVEN[rng.nextInt(GIVEN.size)] +
                        if (rng.nextInt(3) == 0) GIVEN[rng.nextInt(GIVEN.size)] else "",
                    courtesyName = if (age >= 16 && rng.nextInt(4) == 0) COURTESY[rng.nextInt(COURTESY.size)] else "",
                    female = female, age = age, occupation = occ,
                    householdId = hid, householdRole = role, shardId = shardId,
                    countryId = countryId, faction = faction,
                    personality = Personality(rng.nextInt(101), rng.nextInt(101), rng.nextInt(101), rng.nextInt(101)),
                    realmTier = if (occ == OccupationGroup.CULTIVATOR) 1 + rng.nextInt(3) else 0,
                    wealthTier = wealthTier
                )
                members += p; return p
            }
            val headAge = 24 + rng.nextInt(32) // 24..55
            val head = person("户主", headAge, rng.nextInt(10) == 0, pickOccupation(rng, weights))
            if (size >= 2) {
                val spouseAge = (headAge + rng.nextInt(-6, 7)).coerceIn(18, 70)
                val spouseOcc = if (rng.nextInt(100) < 55) pickOccupation(rng, weights) else OccupationGroup.NONE
                val spouse = person("配偶", spouseAge, !head.female, spouseOcc)
                edges += RelationEdge(head.id, spouse.id, RelationType.IN_LAW, 5)
            }
            for (k in 2 until size) {
                when (rng.nextInt(100)) {
                    in 0..39 -> { // 子女（幼年/少年）
                        val age = rng.nextInt(0, 16)
                        person("子女", age, rng.nextBoolean(),
                            if (age >= 14 && rng.nextInt(100) < 40) pickOccupation(rng, weights) else OccupationGroup.NONE)
                    }
                    in 40..74 -> // 老人
                        person("老人", 60 + rng.nextInt(26), rng.nextBoolean(), OccupationGroup.NONE)
                    else -> // 成年亲属
                        person("亲属", 18 + rng.nextInt(38), rng.nextBoolean(), pickOccupation(rng, weights))
                }
            }
            // 户内亲族边（配偶姻亲已加）
            for (i in members.indices) for (j in i + 1 until members.size) {
                val a = members[i]; val b = members[j]
                if ((a.householdRole == "户主" && b.householdRole == "配偶") ||
                    (b.householdRole == "户主" && a.householdRole == "配偶")) continue
                edges += RelationEdge(a.id, b.id, RelationType.KIN, if (a.householdRole == "子女" || b.householdRole == "子女") 5 else 4)
            }
            households += Household(hid, shardId, head.occupation, wealthTier, members.map { it.id })
            npcs += members
            remaining -= size; hIdx++
        }
        // 邻里同乡边 + 同年边 + 师生边（户间，确定性）
        val heads = households.mapNotNull { h -> npcs.firstOrNull { it.id == h.memberIds.first() } }
        for (i in heads.indices) {
            val rng = Random(mixSeed(worldSeed, shardId, 100000 + i))
            if (i + 1 < heads.size) {
                edges += RelationEdge(heads[i].id, heads[i + 1].id, RelationType.HOMETOWN, 2 + rng.nextInt(2))
                if (kotlin.math.abs(heads[i].age - heads[i + 1].age) <= 2)
                    edges += RelationEdge(heads[i].id, heads[i + 1].id, RelationType.COHORT, 3)
            }
            if (heads[i].occupation in setOf(OccupationGroup.SCHOLAR_OFFICIAL, OccupationGroup.CRAFTSMAN, OccupationGroup.CULTIVATOR)
                && i + 2 < heads.size) {
                edges += RelationEdge(heads[i].id, heads[i + 2].id, RelationType.TEACHER, 3)
            }
        }
        return Shard(shardId, households, npcs, edges)
    }

    // ---------- 20k 分配：详细区 7,400 + 百州权重 12,581 ----------
    data class Allocation(val shardId: String, val target: Int, val cls: PlaceClass, val countryId: String, val factionPool: List<String>)

    /**
     * 分配表（纯函数）：17 地点按分布表 7,400；其余 12,581 按州权重
     * （州内国家 power×繁荣 + 宗门势力存在加成）分到 100 州分片，
     * 最大余数法保证总和精确。分片按州生成加载，不必全量驻留。
     */
    fun allocation(world: TextWorld.GeneratedWorld): List<Allocation> {
        val detailed = TextWorld.PLACES.map { place ->
            Allocation(place.id, place.keyNpcTarget, placeClassOf(place),
                countryId = when (place.id) {
                    "beijing" -> "seed_beijing"; "nanzhao" -> "seed_nanzhao"; "donghai" -> "seed_donghai"
                    else -> "seed_dasheng"
                },
                factionPool = listOf(place.faction))
        }
        val rest = GENERATED_TOTAL - DETAILED_REGION_TARGET // 12,581
        val weights = world.provinces.map { prov ->
            val countries = world.countriesIn(prov.index)
            val countryWeight = countries.sumOf { it.power.toDouble() * (0.5 + it.prosperity / 100.0) }
            val sectBonus = countries.count { it.sectRelation in setOf("修士治国", "供奉宗门", "傀儡朝廷") } * 150.0
            50.0 + countryWeight + sectBonus // 50 保底：无国州也有关键人物（散修/部族）
        }
        val totalW = weights.sum()
        val raw = weights.map { rest * it / totalW }
        val base = raw.map { it.toInt() }.toMutableList()
        var left = rest - base.sum()
        val order = raw.indices.sortedByDescending { raw[it] - base[it] }
        var k = 0
        while (left > 0) { base[order[k % order.size]]++; left--; k++ }
        val far = world.provinces.map { prov ->
            val countries = world.countriesIn(prov.index)
            val mainCountry = countries.maxByOrNull { it.power }
            val sectHeavy = countries.any { it.sectRelation == "修士治国" }
            Allocation(
                shardId = "prov${prov.index}", target = base[prov.index],
                cls = if (sectHeavy) PlaceClass.OUTPOST else PlaceClass.COUNTY_CITY,
                countryId = mainCountry?.id ?: "unclaimed",
                factionPool = buildList {
                    add(mainCountry?.name ?: "无主之地")
                    if (sectHeavy) add("宗门势力（州内）")
                    if (prov.unclaimedPercent >= 50) add("散修联盟")
                }
            )
        }
        return detailed + far
    }

    fun generateAllocationShard(worldSeed: Long, alloc: Allocation): Shard =
        generateShard(worldSeed, alloc.shardId, alloc.target, alloc.cls, alloc.countryId, alloc.factionPool)

    // ---------- VoidLight 三档模拟分级 ----------
    enum class SimTier { FULL, COARSE, HIBERNATED }

    /** FULL=核心/晋升/同场景(≤60)逐时辰；COARSE=同聚落日结算；HIBERNATED=远州10日批量。 */
    fun simTier(isCoreOrPromoted: Boolean, sameScene: Boolean, sameSettlement: Boolean): SimTier = when {
        isCoreOrPromoted || sameScene -> SimTier.FULL
        sameSettlement -> SimTier.COARSE
        else -> SimTier.HIBERNATED
    }

    /** 单日结算 ops 估算（成本模型：FULL 20 ops/人日，COARSE 2，HIBERNATED 0.2 摊销）。 */
    fun dailySettleOps(full: Int, coarse: Int, hibernated: Int): Double =
        full * 20.0 + coarse * 2.0 + hibernated * 0.2

    // ---------- 流动池 2,000 轮换 ----------
    enum class FlowKind { MERCHANT, REFUGEE, ESCORT, CARAVAN }

    data class FlowNpc(val identityIndex: Int, val kind: FlowKind, val shardId: String, val day: Long)

    /** 同日并发≤300，身份在 2,000 池内按日轮换；互动后经晋升转常驻追踪。 */
    fun flowForDay(worldSeed: Long, day: Long, shardId: String, count: Int): List<FlowNpc> {
        val n = count.coerceIn(0, FLOW_DAILY_CAP)
        val rng = Random(mixSeed(worldSeed, shardId, (day % 100000).toInt()))
        return (0 until n).map {
            FlowNpc(
                identityIndex = ((day * FLOW_DAILY_CAP + it) % FLOW_POOL_SIZE).toInt(),
                kind = FlowKind.entries[rng.nextInt(FlowKind.entries.size)],
                shardId = shardId, day = day
            )
        }
    }

    // ---------- 晋升追踪 200 名额 ----------
    /** 与玩家建立关系者的追踪名额；超额按重要性淘汰（身份不删，只降模拟档）。 */
    class PromotionTracker(val capacity: Int = PROMOTION_CAP) {
        private val tracked = LinkedHashMap<String, Int>() // id -> importance
        val size: Int get() = tracked.size
        fun isTracked(id: String): Boolean = tracked.containsKey(id)
        /** 返回被淘汰者 id（无淘汰 null）。 */
        fun promote(id: String, importance: Int): String? {
            tracked[id] = importance
            if (tracked.size <= capacity) return null
            val victim = tracked.minByOrNull { it.value }!!.key
            tracked.remove(victim)
            return victim
        }
    }
}
