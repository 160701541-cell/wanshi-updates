package com.wanshi.game.world

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * PG3 聚落选址 + 道路网。
 *
 * 聚落：每区域 2×2 候选格（2048m），格内抖动后在周边 1km 内挑最优陆地落点
 * （肥力/近水/缓坡/低海拔加权），分数决定等级与人口；弱候选淘汰，但每区域
 * 至少保留最优一处——保证世界处处有人烟、道路图连通，不出现整区荒无人烟
 * 的死图。落点绝不在水里/陡坡上（常识审计，单测钉死）。
 *
 * 道路：3×3 区域聚落做确定性 MST（Prim，同距按 id 破平）保证全连通，
 * 大聚落间再加一条环路边防单点断路。路径中点位移弯曲（不走直尺线），
 * 穿河/水面标桥，采样最大坡度供 PathSpeed/载具消费。每条路按中点归属
 * 区域，跨区不重复生成。
 */
object RoadsSettlements {

    enum class Tier(val label: String, val minPop: Int, val maxPop: Int) {
        HAMLET("村落", 40, 180),
        VILLAGE("村庄", 180, 650),
        TOWN("集镇", 650, 2400),
        CITY("县城", 2400, 9000),
    }

    data class Settlement(
        val id: String, // set:<rx>:<rz>:<slot>
        val name: String,
        val x: Double, val z: Double,
        val tier: Tier,
        val population: Int,
        val radiusM: Double, // 建成区半径
        val score: Double, // 选址分 [0,1]
        val waterDistanceM: Double,
        val region: RegionCoord,
    )

    enum class RoadClass(val label: String, val widthM: Double) {
        PATH("乡道", 2.5), ROAD("县道", 4.5), HIGHWAY("官道", 7.0),
    }

    data class Road(
        val id: String, // road:<fromId>><toId>（id 序）
        val fromId: String, val toId: String,
        val roadClass: RoadClass,
        val points: List<WorldPoint>, // 折线，首尾=聚落中心
        val lengthM: Double,
        val hasBridge: Boolean,
        val maxGrade: Double, // 沿线最大坡度 rise/run
        val ownerRegion: RegionCoord, // 中点所在区域，唯一归属
    )

    private const val SLOTS_PER_AXIS = 2
    private const val ACCEPT_SCORE = 0.52

    private val NAME_HEAD = listOf(
        "临", "望", "青", "白", "石", "柳", "枫", "云", "溪", "山",
        "江", "湖", "松", "竹", "梅", "桃", "杏", "桑", "渔", "樵",
    )
    private val NAME_TAIL = listOf(
        "溪", "桥", "坪", "湾", "口", "渡", "集", "庄", "村", "镇",
        "原", "谷", "岭", "洲", "浦", "塘", "堰", "坊", "驿", "屯",
    )

    /** 选址分 [0,1]：肥力为主、近水加分、陡坡高山扣分；水面直接 0。 */
    fun siteScore(seed: Long, x: Double, z: Double): Double {
        val elev = MacroTerrain.elevationAt(seed, x, z)
        if (elev < 1.5) return 0.0
        val slope = MacroTerrain.slopeAt(seed, x, z)
        if (slope > 0.4) return 0.0
        val fertility = MacroTerrain.fertilityFrom(seed, x, z, elev, slope)
        val waterDist = MacroTerrain.waterDistanceM(seed, x, z)
        val waterScore = (1.0 - waterDist / 900.0).coerceIn(0.0, 1.0)
        val elevScore = (1.0 - max(0.0, elev - 80.0) / 500.0).coerceIn(0.0, 1.0)
        val slopeScore = (1.0 - slope / 0.4).coerceIn(0.0, 1.0)
        return (fertility * 0.42 + waterScore * 0.28 + elevScore * 0.15 + slopeScore * 0.15)
            .coerceIn(0.0, 1.0)
    }

    private fun candidate(seed: Long, region: RegionCoord, slot: Int): Settlement? {
        val layer = WorldSchema.Layer.SETTLEMENT
        val slotX = slot % SLOTS_PER_AXIS
        val slotZ = slot / SLOTS_PER_AXIS
        val cellM = WorldSchema.REGION_M / SLOTS_PER_AXIS.toDouble() // 2048
        val jx = WorldSchema.hash01(seed, layer, region.rx.toLong(), region.rz.toLong(), slot * 10L + 1)
        val jz = WorldSchema.hash01(seed, layer, region.rx.toLong(), region.rz.toLong(), slot * 10L + 2)
        val cx = region.originX + (slotX + 0.22 + jx * 0.56) * cellM
        val cz = region.originZ + (slotZ + 0.22 + jz * 0.56) * cellM
        // 周边网格挑最优落点：村子落在好地上，不是落在随机点上。
        // 全水/全陡时逐圈扩大到 3km 找陆地（海岛/海岸聚落），绝不落水。
        var bestX = cx; var bestZ = cz; var bestScore = -1.0
        var bestLandX = cx; var bestLandZ = cz; var bestLandKey = -1e9
        for (ring in listOf(4, 8, 12, 16, 24)) {
            for (j in -ring..ring) for (i in -ring..ring) {
                if (ring > 4 && maxOf(kotlin.math.abs(i), kotlin.math.abs(j)) <= ring / 2) continue
                val x = cx + i * 128.0
                val z = cz + j * 128.0
                val elev = MacroTerrain.elevationAt(seed, x, z)
                val landKey = -kotlin.math.abs(elev - 8.0) // 兜底选近海平面缓地，不选山顶
                if (elev >= 1.5 && MacroTerrain.slopeAt(seed, x, z) <= 0.4 && landKey > bestLandKey) {
                    bestLandKey = landKey; bestLandX = x; bestLandZ = z
                }
                val s = siteScore(seed, x, z)
                if (s > bestScore) { bestScore = s; bestX = x; bestZ = z }
            }
            if (bestScore > 0.0) break
        }
        if (bestScore <= 0.0 && bestLandKey > -1e8) { bestX = bestLandX; bestZ = bestLandZ }
        // 3km 内无陆地（深海区）：无聚落，不硬塞水上村子。
        if (bestScore <= 0.0 && bestLandKey <= -1e8) return null
        // 选址分×先天因子（历史机缘：同等好地也有大城小村），避免全图县城。
        val fate = WorldSchema.hash01(seed, layer, region.rx.toLong(), region.rz.toLong(), slot * 10L + 4)
        val score = (max(0.0, bestScore) * (0.62 + fate * 0.38)).coerceIn(0.0, 1.0)
        val tier = when {
            score >= 0.90 -> Tier.CITY
            score >= 0.78 -> Tier.TOWN
            score >= 0.64 -> Tier.VILLAGE
            else -> Tier.HAMLET
        }
        val popRoll = WorldSchema.hash01(seed, layer, region.rx.toLong(), region.rz.toLong(), slot * 10L + 3)
        val population = tier.minPop + (popRoll * (tier.maxPop - tier.minPop)).toInt()
        val radius = when (tier) {
            Tier.HAMLET -> 70.0; Tier.VILLAGE -> 130.0; Tier.TOWN -> 240.0; Tier.CITY -> 420.0
        } * (0.85 + popRoll * 0.4)
        val nameLayer = WorldSchema.Layer.NAME
        val head = NAME_HEAD[(WorldSchema.hash(seed, nameLayer, region.rx.toLong(), region.rz.toLong(), slot * 10L + 1)
            .mod(NAME_HEAD.size))]
        val tail = NAME_TAIL[(WorldSchema.hash(seed, nameLayer, region.rx.toLong(), region.rz.toLong(), slot * 10L + 2)
            .mod(NAME_TAIL.size))]
        return Settlement(
            id = "set:${region.rx}:${region.rz}:$slot",
            name = head + tail,
            x = bestX, z = bestZ, tier = tier, population = population,
            radiusM = radius, score = score,
            waterDistanceM = MacroTerrain.waterDistanceM(seed, bestX, bestZ),
            region = region,
        )
    }

    // 纯函数结果缓存：只加速，不改变结果。
    private val settlementCache = object : LinkedHashMap<Pair<Long, RegionCoord>, List<Settlement>>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Pair<Long, RegionCoord>, List<Settlement>>) = size > 32
    }
    private val roadCache = object : LinkedHashMap<Pair<Long, RegionCoord>, List<Road>>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Pair<Long, RegionCoord>, List<Road>>) = size > 16
    }

    /** 区域聚落：达标候选全留；全不达标时留最优一处（保底人烟）；深海无陆地区域为空。 */
    @Synchronized
    fun settlementsInRegion(seed: Long, region: RegionCoord): List<Settlement> {
        settlementCache[seed to region]?.let { return it }
        val all = (0 until SLOTS_PER_AXIS * SLOTS_PER_AXIS).mapNotNull { candidate(seed, region, it) }
        val accepted = all.filter { it.score >= ACCEPT_SCORE }
        val result = (if (accepted.isNotEmpty()) accepted
            else listOfNotNull(all.maxByOrNull { it.score }))
            .sortedBy { it.id }
        settlementCache[seed to region] = result
        return result
    }

    fun settlementsAround(seed: Long, center: RegionCoord, radiusRegions: Int = 1): List<Settlement> {
        val out = ArrayList<Settlement>()
        for (rz in center.rz - radiusRegions..center.rz + radiusRegions) {
            for (rx in center.rx - radiusRegions..center.rx + radiusRegions) {
                out += settlementsInRegion(seed, RegionCoord(rx, rz))
            }
        }
        return out.sortedBy { it.id }
    }

    private fun roadBetween(seed: Long, a: Settlement, b: Settlement): Road {
        val (from, to) = if (a.id < b.id) a to b else b to a
        val dist = hypot(to.x - from.x, to.z - from.z)
        val layer = WorldSchema.Layer.ROAD
        fun fnv(s: String): Long {
            var h = -3750763034362895579L
            for (ch in s) { h = h xor ch.code.toLong(); h *= 1099511628211L }
            return h
        }
        val key = WorldSchema.hash(seed, layer, fnv(from.id), fnv(to.id))
        // 中点垂直位移弯曲：幅度随距离，方向由哈希定；两端收束回聚落中心。
        val bend = ((key ushr 11).toDouble() / (1L shl 53).toDouble() - 0.5) * dist * 0.22
        val ux = (to.x - from.x) / dist
        val uz = (to.z - from.z) / dist
        val points = ArrayList<WorldPoint>()
        val segments = 8
        for (i in 0..segments) {
            val t = i.toDouble() / segments
            val bow = kotlin.math.sin(t * Math.PI) * bend
            points += WorldPoint(
                from.x + (to.x - from.x) * t - uz * bow,
                from.z + (to.z - from.z) * t + ux * bow,
            )
        }
        var length = 0.0
        var bridge = points.any { MacroTerrain.isMajorWaterAt(seed, it.x, it.z) }
        var maxGrade = 0.0
        for (i in 1 until points.size) {
            val p0 = points[i - 1]; val p1 = points[i]
            val seg = hypot(p1.x - p0.x, p1.z - p0.z)
            length += seg
            // 沿线采样：穿水/河标桥，坡度取最大段。
            val samples = max(2, (seg / 64.0).toInt())
            var prevElev = MacroTerrain.elevationAt(seed, p0.x, p0.z)
            for (s in 1..samples) {
                val t = s.toDouble() / samples
                val x = p0.x + (p1.x - p0.x) * t
                val z = p0.z + (p1.z - p0.z) * t
                if (MacroTerrain.isMajorWaterAt(seed, x, z)) bridge = true
                val e = MacroTerrain.elevationAt(seed, x, z)
                val grade = abs(e - prevElev) / (seg / samples)
                if (grade > maxGrade) maxGrade = grade
                prevElev = e
            }
        }
        val roadClass = when {
            from.tier.ordinal + to.tier.ordinal >= 5 -> RoadClass.HIGHWAY
            from.tier.ordinal + to.tier.ordinal >= 3 -> RoadClass.ROAD
            else -> RoadClass.PATH
        }
        val mid = points[points.size / 2]
        return Road(
            id = "road:${from.id}>${to.id}",
            fromId = from.id, toId = to.id, roadClass = roadClass,
            points = points, lengthM = length, hasBridge = bridge,
            maxGrade = maxGrade, ownerRegion = regionOf(mid.x, mid.z),
        )
    }

    /**
     * 中心区域 3×3 聚落的完整道路图（MST + 大聚落环路边）。
     * 图连通性在此层保证；roadsInRegion 只是按归属过滤，拼回即全图。
     */
    @Synchronized
    fun roadGraph(seed: Long, center: RegionCoord): List<Road> {
        roadCache[seed to center]?.let { return it }
        val result = computeRoadGraph(seed, center)
        roadCache[seed to center] = result
        return result
    }

    private fun computeRoadGraph(seed: Long, center: RegionCoord): List<Road> {
        val nodes = settlementsAround(seed, center, 1)
        if (nodes.size < 2) return emptyList()
        val inTree = mutableSetOf(nodes.first().id)
        val edges = ArrayList<Pair<Settlement, Settlement>>()
        // Prim：每轮选跨割最短边，同距按 (fromId,toId) 字典序破平——确定性。
        while (inTree.size < nodes.size) {
            var best: Pair<Settlement, Settlement>? = null
            var bestDist = Double.MAX_VALUE
            var bestKey = ""
            for (a in nodes) if (a.id in inTree) {
                for (b in nodes) if (b.id !in inTree) {
                    val d = hypot(a.x - b.x, a.z - b.z)
                    val k = if (a.id < b.id) "${a.id}>${b.id}" else "${b.id}>${a.id}"
                    if (d < bestDist - 1e-9 || (abs(d - bestDist) <= 1e-9 && k < bestKey)) {
                        bestDist = d; bestKey = k; best = a to b
                    }
                }
            }
            val (a, b) = best ?: break
            edges += a to b
            inTree += b.id
        }
        // 环路边：镇以上聚落的最近非 MST 邻居（≤6km）补一条，防单路断绝。
        val edgeKeys = edges.map {
            if (it.first.id < it.second.id) "${it.first.id}>${it.second.id}"
            else "${it.second.id}>${it.first.id}"
        }.toMutableSet()
        for (a in nodes) {
            if (a.tier.ordinal < Tier.TOWN.ordinal) continue
            val nearest = nodes.filter { it.id != a.id }
                .minWithOrNull(compareBy<Settlement> { hypot(a.x - it.x, a.z - it.z) }.thenBy { it.id })
                ?: continue
            val k = if (a.id < nearest.id) "${a.id}>${nearest.id}" else "${nearest.id}>${a.id}"
            if (k !in edgeKeys && hypot(a.x - nearest.x, a.z - nearest.z) <= 6000.0) {
                edges += a to nearest
                edgeKeys += k
            }
        }
        return edges.map { roadBetween(seed, it.first, it.second) }.sortedBy { it.id }
    }

    /** 归属本区域的道路（中点落区）。流式加载按区取路，不重不漏。 */
    fun roadsInRegion(seed: Long, region: RegionCoord): List<Road> =
        roadGraph(seed, region).filter { it.ownerRegion == region }
}
