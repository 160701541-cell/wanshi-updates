package com.wanshi.game

import kotlin.math.max
import kotlin.math.min

/**
 * P4：把 `tools/pipeline/settlement.py` 输出的聚落 JSON 接进游戏侧。
 *
 * 纯 Kotlin、零 Android 依赖、纯逻辑可单测：
 * 1. 严格解析 settlement.py JSON（不依赖 org.json，字段缺失/类型错误直接报路径）；
 * 2. 消费侧独立校验建筑参数（层高 2.6–3.4m、门高 1.9–2.2m、坡度 24–38°、
 *    门宽 0.9–1.1m、贫富收入带），防止手改 JSON 绕过生成器质检；
 * 3. 把 settlement.py 的米制坐标（x 向东、y 向北、河在负 y）映射到 VillageMesh 的
 *    150×126m 三维村落坐标（x 向东、z 向南，主街 z=0），等比缩放且不放大；
 * 4. 输出两类可直接消费的结果：
 *    - [VillageLayout]：所有建筑/道路/水体/植被/NPC 活动点的世界米制坐标与材质码；
 *    - [NormalizedPos]：与 VillageMesh.worldX/worldZ 同一套归一化坐标（供玩家/NPC/寻路用）。
 *
 * 对齐基线（来源 wan-shi-android/.../render3d/VillageMesh.kt 常量）：
 * WORLD_W=150m、WORLD_D=126m、主街宽 11m、南北大道宽 9m；VillageMesh 的
 * worldX(nx)=(nx-0.5)*150、worldZ(ny)=(ny-0.77)*126。
 */
object SettlementBlueprint {

    const val VILLAGE_WORLD_WIDTH_M = 150.0
    const val VILLAGE_WORLD_DEPTH_M = 126.0
    const val VILLAGE_MAIN_STREET_WIDTH_M = 11.0
    const val VILLAGE_AVENUE_WIDTH_M = 9.0

    private const val EPS = 1e-6

    data class Point(val xM: Double, val yM: Double)

    data class NormalizedPos(val nx: Double, val ny: Double)

    data class Road(val id: String, val points: List<Point>, val widthM: Double)

    data class Facility(val kind: String, val xM: Double, val yM: Double, val widthM: Double, val depthM: Double)

    data class Water(val riverYM: Double, val widthM: Double, val flow: String)

    data class Building(
        val tier: String,
        val frontWidthM: Double,
        val depthM: Double,
        val floorHeightM: Double,
        val roofSlopeDeg: Double,
        val ridgeHeightM: Double,
        val doorWidthM: Double,
        val doorHeightM: Double,
        val roofMaterial: String,
        val wallMaterial: String,
        val yards: Int,
        val parts: List<String>,
        val triEstimate: Int
    ) {
        /** 对应 VillageMesh.house 的 wealth 0..3（0 赤贫 .. 3 富户）。 */
        val wealthCode: Int
            get() = when (tier) {
                "rich" -> 3
                "mid" -> 2
                "poor" -> 1
                else -> 0
            }

        /** 对应 SettlementGen 现有材质码：0 土坯 / 1 青砖 / 2 白墙 / 3 木构 / 4 石砌。 */
        val wallMaterialCode: Int
            get() = when (wallMaterial) {
                "rammed" -> 0
                "brick" -> 1
                "plaster" -> 2
                "wood" -> 3
                "stone" -> 4
                else -> 0
            }

        /** 对应现有屋顶类型码：0 茅草 / 1 瓦顶。 */
        val roofTypeCode: Int
            get() = when (roofMaterial) {
                "tile" -> 1
                else -> 0
            }
    }

    data class Plot(
        val id: String,
        val xM: Double,
        val yM: Double,
        val facingDeg: Double,
        val side: Int,
        val groundHeightM: Double,
        val entranceXM: Double,
        val entranceYM: Double,
        val population: Int,
        val incomeTaels: Double,
        val building: Building
    )

    data class Vegetation(val kind: String, val xM: Double, val yM: Double, val heightM: Double)

    data class NpcActivity(val homeId: String, val activity: String, val path: List<Point>)

    data class Bounds(val minX: Double, val maxX: Double, val minY: Double, val maxY: Double) {
        val spanX: Double get() = maxX - minX
        val spanY: Double get() = maxY - minY
    }

    data class Blueprint(
        val schema: String = SettlementPlanV1Schema.NAME,
        val version: Int = SettlementPlanV1Schema.VERSION,
        val seed: Int,
        val terrain: String,
        val households: Int,
        val population: Int,
        val roads: List<Road>,
        val publicFacilities: List<Facility>,
        val productionFacilities: List<Facility>,
        val water: Water,
        val plots: List<Plot>,
        val vegetation: List<Vegetation>,
        val npcActivities: List<NpcActivity>
    ) {
        /** 全部几何（道路/建筑占地/植被/NPC 路径/河岸线）的米制包围盒。 */
        fun bounds(): Bounds {
            var minX = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY
            fun add(x: Double, y: Double) {
                minX = min(minX, x); maxX = max(maxX, x)
                minY = min(minY, y); maxY = max(maxY, y)
            }
            roads.forEach { r -> r.points.forEach { add(it.xM, it.yM) } }
            fun addFacility(f: Facility) {
                add(f.xM - f.widthM / 2, f.yM - f.depthM / 2)
                add(f.xM + f.widthM / 2, f.yM + f.depthM / 2)
            }
            publicFacilities.forEach(::addFacility)
            productionFacilities.forEach(::addFacility)
            plots.forEach { p ->
                add(p.xM - p.building.frontWidthM / 2, p.yM - p.building.depthM / 2)
                add(p.xM + p.building.frontWidthM / 2, p.yM + p.building.depthM / 2)
                add(p.entranceXM, p.entranceYM)
            }
            vegetation.forEach { add(it.xM, it.yM) }
            npcActivities.forEach { a -> a.path.forEach { add(it.xM, it.yM) } }
            if (!minX.isFinite()) return Bounds(-120.0, 120.0, water.riverYM, water.riverYM)
            // 河岸横贯村落东西：只把河 y 纳入纵向包围盒，横向宽度沿用真实聚落跨度
            minY = min(minY, water.riverYM); maxY = max(maxY, water.riverYM)
            return Bounds(minX, maxX, minY, maxY)
        }
    }

    data class WorldTransform(val scale: Double, val offsetX: Double, val offsetZ: Double) {
        fun worldX(xM: Double): Double = offsetX + xM * scale
        fun worldZ(yM: Double): Double = offsetZ - yM * scale

        companion object {
            /** 保持 settlement.py 真实米制（1m=1m），供扩容后的 VillageMesh 世界直接消费。 */
            fun identity(offsetX: Double = 0.0, offsetZ: Double = 0.0): WorldTransform =
                WorldTransform(1.0, offsetX, offsetZ)

            /**
             * 等比缩放到 VillageMesh 的 150×126m 世界内，默认四边留 4m 余量；
             * 只缩小不放大（小聚落保持 1m=1m，居中摆放）。
             * 注意：30 户聚落会被缩到约 0.34，房屋小于人物尺度；见 alignmentReport。
             */
            fun fit(
                blueprint: Blueprint,
                widthM: Double = VILLAGE_WORLD_WIDTH_M,
                depthM: Double = VILLAGE_WORLD_DEPTH_M,
                marginM: Double = 4.0
            ): WorldTransform {
                val b = blueprint.bounds()
                val availW = max(1.0, widthM - 2 * marginM)
                val availD = max(1.0, depthM - 2 * marginM)
                val sx = availW / max(EPS, b.spanX)
                val sy = availD / max(EPS, b.spanY)
                val scale = min(1.0, min(sx, sy))
                val cx = (b.minX + b.maxX) / 2.0
                val cy = (b.minY + b.maxY) / 2.0
                return WorldTransform(scale, -cx * scale, cy * scale)
            }
        }
    }

    data class MeshPlacement(
        val id: String,
        val kind: String,
        val tier: String,
        val worldX: Double,
        val worldZ: Double,
        val halfWidthM: Double,
        val halfDepthM: Double,
        val heightM: Double,
        val yawRad: Double,
        val wallMaterialCode: Int,
        val roofTypeCode: Int,
        val wealthCode: Int,
        val population: Int,
        val triEstimate: Int
    )

    data class RoadWorld(val id: String, val pointsXZ: List<Pair<Double, Double>>, val widthM: Double)

    data class FacilityWorld(val kind: String, val worldX: Double, val worldZ: Double, val widthM: Double, val depthM: Double)

    data class WaterWorld(val riverZ: Double, val widthM: Double, val flow: String)

    data class VegetationWorld(val kind: String, val worldX: Double, val worldZ: Double, val heightM: Double)

    data class NpcRouteWorld(val homeId: String, val activity: String, val pointsXZ: List<Pair<Double, Double>>)

    data class VillageLayout(
        val transform: WorldTransform,
        val houses: List<MeshPlacement>,
        val publicBuildings: List<MeshPlacement>,
        val productionFacilities: List<FacilityWorld>,
        val roads: List<RoadWorld>,
        val water: WaterWorld,
        val vegetation: List<VegetationWorld>,
        val npcRoutes: List<NpcRouteWorld>
    ) {
        val scale: Double get() = transform.scale
        val minX: Double get() = (houses + publicBuildings).minOfOrNull { it.worldX - it.halfWidthM } ?: 0.0
        val maxX: Double get() = (houses + publicBuildings).maxOfOrNull { it.worldX + it.halfWidthM } ?: 0.0
        val minZ: Double get() = (houses + publicBuildings).minOfOrNull { it.worldZ - it.halfDepthM } ?: 0.0
        val maxZ: Double get() = (houses + publicBuildings).maxOfOrNull { it.worldZ + it.halfDepthM } ?: 0.0
    }

    // ---------------------------------------------------------------- parse

    fun parse(json: String): Blueprint {
        val root = MiniJson(json).parseDocument()
        val o = root.asObject("$")
        val roads = o.array("roads").mapIndexed { i, v ->
            val r = v.asObject("$.roads[$i]")
            Road(
                id = r.string("id", "$.roads[$i]"),
                points = r.points("pts", "$.roads[$i]"),
                widthM = r.number("width", "$.roads[$i]")
            )
        }
        fun facilities(key: String): List<Facility> = o.array(key, "$.$key").mapIndexed { i, v ->
            val p = "$.$key[$i]"
            val f = v.asObject(p)
            Facility(
                kind = f.string("kind", p),
                xM = f.number("x", p),
                yM = f.number("y", p),
                widthM = f.number("w", p),
                depthM = f.number("d", p)
            )
        }
        val waterObj = o.obj("water", "$")
        val water = Water(
            riverYM = waterObj.number("river_y", "$.water"),
            widthM = waterObj.number("width", "$.water"),
            flow = waterObj.string("flow", "$.water")
        )
        val plots = o.array("plots").mapIndexed { i, v ->
            val p = "$.plots[$i]"
            val po = v.asObject(p)
            val entrance = po.array("entrance", p).also {
                require(it.size == 2) { "$p.entrance 必须是 [x, y] 两元素" }
            }
            val bo = po.obj("building", p)
            Plot(
                id = po.string("id", p),
                xM = po.number("x", p),
                yM = po.number("y", p),
                facingDeg = po.number("facing", p),
                side = po.int("side", p),
                groundHeightM = po.number("ground_h", p),
                entranceXM = entrance[0].asNumber("$p.entrance[0]"),
                entranceYM = entrance[1].asNumber("$p.entrance[1]"),
                population = po.int("population", p),
                incomeTaels = po.number("income_taels", p),
                building = Building(
                    tier = bo.string("tier", "$p.building"),
                    frontWidthM = bo.number("front_w", "$p.building"),
                    depthM = bo.number("depth", "$p.building"),
                    floorHeightM = bo.number("floor_h", "$p.building"),
                    roofSlopeDeg = bo.number("roof_slope", "$p.building"),
                    ridgeHeightM = bo.number("ridge_h", "$p.building"),
                    doorWidthM = bo.number("door_w", "$p.building"),
                    doorHeightM = bo.number("door_h", "$p.building"),
                    roofMaterial = bo.string("roof_mat", "$p.building"),
                    wallMaterial = bo.string("wall_mat", "$p.building"),
                    yards = bo.int("yards", "$p.building"),
                    parts = bo.array("parts", "$p.building").mapIndexed { j, part -> part.asString("$p.building.parts[$j]") },
                    triEstimate = bo.int("tris", "$p.building")
                )
            )
        }
        val vegetation = o.array("vegetation").mapIndexed { i, v ->
            val p = "$.vegetation[$i]"
            val vo = v.asObject(p)
            Vegetation(
                kind = vo.string("kind", p),
                xM = vo.number("x", p),
                yM = vo.number("y", p),
                heightM = vo.number("h", p)
            )
        }
        val npc = o.array("npc_activity").mapIndexed { i, v ->
            val p = "$.npc_activity[$i]"
            val no = v.asObject(p)
            NpcActivity(
                homeId = no.string("home", p),
                activity = no.string("activity", p),
                path = no.points("path", p)
            )
        }
        val schema = (o["schema"] as? String) ?: SettlementPlanV1Schema.NAME
        require(schema == SettlementPlanV1Schema.NAME) {
            "SettlementPlan schema 不符: $schema（只支持 ${SettlementPlanV1Schema.NAME}）" }
        val version = (o["version"] as? Double)?.toInt() ?: SettlementPlanV1Schema.VERSION
        require(version == SettlementPlanV1Schema.VERSION) {
            "SettlementPlan version=$version 不支持（只支持 V${SettlementPlanV1Schema.VERSION}）" }
        return Blueprint(
            schema = schema,
            version = version,
            seed = o.int("seed", "$"),
            terrain = o.string("terrain", "$"),
            households = o.int("households", "$"),
            population = o.int("population", "$"),
            roads = roads,
            publicFacilities = facilities("public"),
            productionFacilities = facilities("production"),
            water = water,
            plots = plots,
            vegetation = vegetation,
            npcActivities = npc
        )
    }

    // ------------------------------------------------------ consumer checks

    private val incomeRanges = mapOf(
        "rich" to (90.0 to 260.0),
        "mid" to (20.0 to 80.0),
        "poor" to (8.0 to 20.0),
        "destitute" to (2.0 to 8.0)
    )

    /**
     * 消费侧独立质检：与 settlement.py check 同口径（比例/门高/坡度/朝向/收入带/重复 ID），
     * 但只做读入校验，不替代生成器自检。返回空列表表示通过。
     */
    fun validate(bp: Blueprint): List<String> {
        val errors = mutableListOf<String>()
        if (bp.seed <= 0) errors += "seed<=0"
        if (bp.households != bp.plots.size) errors += "households=${bp.households} 与 plots=${bp.plots.size} 不一致"
        if (bp.water.widthM <= 0.0) errors += "河流宽度 <=0"
        val ids = HashSet<String>()
        bp.plots.forEachIndexed { i, p ->
            val b = p.building
            val at = p.id.ifBlank { "plots[$i]" }
            if (!ids.add(p.id)) errors += "重复地块 ID $at"
            if (b.tier !in incomeRanges) errors += "$at 未知家境 ${b.tier}"
            if (!(b.frontWidthM > 0.0) || !(b.depthM > 0.0)) errors += "$at 建筑尺寸 <=0"
            if (b.floorHeightM < 2.6 - EPS || b.floorHeightM > 3.4 + EPS) errors += "$at 层高 ${b.floorHeightM}m 越界 2.6–3.4m"
            if (b.doorHeightM < 1.9 - EPS || b.doorHeightM > 2.2 + EPS) errors += "$at 门高 ${b.doorHeightM}m 越界 1.9–2.2m"
            if (b.roofSlopeDeg < 24.0 - EPS || b.roofSlopeDeg > 38.0 + EPS) errors += "$at 屋面坡度 ${b.roofSlopeDeg}° 越界 24–38°"
            if (b.doorWidthM < 0.9 - EPS || b.doorWidthM > 1.1 + EPS) errors += "$at 门宽 ${b.doorWidthM}m 越界 0.9–1.1m"
            if (b.ridgeHeightM <= b.floorHeightM) errors += "$at 脊高 ${b.ridgeHeightM}m 不高于层高 ${b.floorHeightM}m"
            if (b.roofMaterial !in setOf("tile", "thatch")) errors += "$at 未知屋面材质 ${b.roofMaterial}"
            if (b.wallMaterial !in setOf("brick", "plaster", "rammed")) errors += "$at 未知墙体材质 ${b.wallMaterial}"
            if (!p.xM.isFinite() || !p.yM.isFinite() || !p.entranceXM.isFinite() || !p.entranceYM.isFinite()) errors += "$at 坐标非有限"
            if (p.facingDeg != 180.0) errors += "$at 朝向 ${p.facingDeg}° 非坐北朝南 180°"
            if (p.population <= 0) errors += "$at 人口 <=0"
            incomeRanges[b.tier]?.let { (lo, hi) ->
                if (p.incomeTaels < lo - EPS || p.incomeTaels > hi + EPS) errors += "$at 收入 ${p.incomeTaels} 两不符家境 ${b.tier} 范围 $lo–$hi"
            }
        }
        bp.roads.forEach { r ->
            if (r.points.size < 2) errors += "道路 ${r.id} 少于 2 点"
            if (r.widthM <= 0.0) errors += "道路 ${r.id} 宽度 <=0"
        }
        bp.vegetation.forEachIndexed { i, v ->
            if (v.kind !in setOf("tree", "bamboo", "shrub")) errors += "植被[$i] 未知类型 ${v.kind}"
            if (v.heightM <= 0.0) errors += "植被[$i] 高度 <=0"
        }
        errors += validateRoads(bp)
        return errors
    }

    /**
     * 道路校验（与 settlement.py check 同口径）：路网连通（线段相交图单连通分量）、
     * 每户入口投影落在道路段内且退线 ≤45m、入户路不穿他人建筑、建筑不压路
     * （占地盒按道路半宽膨胀后与道路段相交即压路）。
     * [checkEntrancePath]/[checkBuildingOnRoad] 可关：SettlementGen.L1 的支巷与
     * 归一化示意深度未建模为几何时只校连通+临街，关哪项必须在调用处写明原因。
     */
    fun validateRoads(
        bp: Blueprint,
        checkEntrancePath: Boolean = true,
        checkBuildingOnRoad: Boolean = true
    ): List<String> {
        val errors = mutableListOf<String>()
        if (bp.roads.isEmpty()) return listOf("无道路")
        val roadIds = HashSet<String>()
        bp.roads.forEach { r -> if (!roadIds.add(r.id)) errors += "道路 id 重复 ${r.id}" }
        // 路网连通：union-find，道路线段相交/相触即连通
        val parent = IntArray(bp.roads.size) { it }
        fun find(a: Int): Int { var x = a; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        for (i in bp.roads.indices) for (j in i + 1 until bp.roads.size) {
            val hit = segmentsOf(bp.roads[i]).any { (a, b) ->
                segmentsOf(bp.roads[j]).any { (c, d) -> segIntersect(a, b, c, d) } }
            if (hit) parent[find(i)] = find(j)
        }
        val root0 = find(0)
        val stray = bp.roads.indices.filter { find(it) != root0 }.map { bp.roads[it].id }
        if (stray.isNotEmpty()) errors += "路网不连通: ${stray.joinToString(",")} 未接主路网"
        val segs = bp.roads.flatMap { r -> segmentsOf(r).map { Triple(r.id, it, r.widthM) } }
        bp.plots.forEach { p ->
            var best: Double? = null; var foot: Point? = null
            for ((_, seg, _) in segs) {
                val (a, b) = seg
                val dx = b.xM - a.xM; val dy = b.yM - a.yM; val len2 = dx * dx + dy * dy
                if (len2 <= EPS) continue
                val t = ((p.entranceXM - a.xM) * dx + (p.entranceYM - a.yM) * dy) / len2
                if (t < -EPS || t > 1.0 + EPS) continue
                val fx = a.xM + t.coerceIn(0.0, 1.0) * dx; val fy = a.yM + t.coerceIn(0.0, 1.0) * dy
                val d = kotlin.math.hypot(p.entranceXM - fx, p.entranceYM - fy)
                if (best == null || d < best!!) { best = d; foot = Point(fx, fy) }
            }
            if (best == null) {
                errors += "${p.id} 未临街：入口(${"%.1f".format(p.entranceXM)}, ${"%.1f".format(p.entranceYM)})在道路段两端之外"
            } else if (best!! > 45.0 + EPS) {
                errors += "${p.id} 未临街：入口距最近道路段 ${"%.1f".format(best!!)}m 超过 45m 退线上限"
            } else if (checkEntrancePath && foot != null) {
                bp.plots.filter { it !== p }.forEach { c ->
                    if (segBox(Point(p.entranceXM, p.entranceYM), foot!!, c.xM, c.yM,
                            c.building.frontWidthM / 2, c.building.depthM / 2))
                        errors += "${p.id} 入户路穿${c.id}"
                }
            }
            if (checkBuildingOnRoad) {
                for ((rid, seg, w) in segs) {
                    // 线段到占地盒的真实距离 < 半宽才算压路（斜街时膨胀盒会误报）
                    if (segBoxDist(seg.first, seg.second, p.xM, p.yM,
                            p.building.frontWidthM / 2, p.building.depthM / 2) < w / 2 - 1e-9) {
                        errors += "${p.id} 建筑压路$rid"; break
                    }
                }
            }
        }
        return errors
    }

    private fun segmentsOf(r: Road): List<Pair<Point, Point>> =
        (0 until r.points.size - 1).map { r.points[it] to r.points[it + 1] }

    private fun segIntersect(a: Point, b: Point, c: Point, d: Point): Boolean {
        fun cr(o: Point, p: Point, q: Point) = (p.xM - o.xM) * (q.yM - o.yM) - (p.yM - o.yM) * (q.xM - o.xM)
        val d1 = cr(c, d, a); val d2 = cr(c, d, b); val d3 = cr(a, b, c); val d4 = cr(a, b, d)
        if ((d1 > 0) != (d2 > 0) && (d3 > 0) != (d4 > 0)) return true
        fun on(p: Point, q: Point, r: Point) =
            q.xM in min(p.xM, r.xM) - 1e-9..max(p.xM, r.xM) + 1e-9 &&
            q.yM in min(p.yM, r.yM) - 1e-9..max(p.yM, r.yM) + 1e-9
        return (kotlin.math.abs(d1) < 1e-9 && on(c, a, d)) || (kotlin.math.abs(d2) < 1e-9 && on(c, b, d)) ||
               (kotlin.math.abs(d3) < 1e-9 && on(a, c, b)) || (kotlin.math.abs(d4) < 1e-9 && on(a, d, b))
    }

    /** 线段到 AABB 的最短距离（相交为 0）。 */
    private fun segBoxDist(a: Point, b: Point, cx: Double, cy: Double, hw: Double, hd: Double): Double {
        if (segBox(a, b, cx, cy, hw, hd)) return 0.0
        val corners = listOf(
            Point(cx - hw, cy - hd), Point(cx + hw, cy - hd),
            Point(cx + hw, cy + hd), Point(cx - hw, cy + hd))
        var best = Double.MAX_VALUE
        for (k in 0..3) best = min(best, segSegDist(a, b, corners[k], corners[(k + 1) % 4]))
        return best
    }

    private fun segSegDist(a: Point, b: Point, c: Point, d: Point): Double {
        if (segIntersect(a, b, c, d)) return 0.0
        return min(min(pointSegDist(a, c, d), pointSegDist(b, c, d)),
                   min(pointSegDist(c, a, b), pointSegDist(d, a, b)))
    }

    private fun pointSegDist(p: Point, a: Point, b: Point): Double {
        val dx = b.xM - a.xM; val dy = b.yM - a.yM; val len2 = dx * dx + dy * dy
        val t = if (len2 <= EPS) 0.0 else
            (((p.xM - a.xM) * dx + (p.yM - a.yM) * dy) / len2).coerceIn(0.0, 1.0)
        return kotlin.math.hypot(p.xM - (a.xM + t * dx), p.yM - (a.yM + t * dy))
    }

    /** 线段与 AABB 相交（Liang-Barsky）。 */
    private fun segBox(a: Point, b: Point, cx: Double, cy: Double, hw: Double, hd: Double): Boolean {
        val dx = b.xM - a.xM; val dy = b.yM - a.yM; var t0 = 0.0; var t1 = 1.0
        val pq = listOf(-dx to a.xM - (cx - hw), dx to (cx + hw) - a.xM,
                        -dy to a.yM - (cy - hd), dy to (cy + hd) - a.yM)
        for ((pp, qq) in pq) {
            if (kotlin.math.abs(pp) < 1e-12) { if (qq < 0) return false }
            else {
                val t = qq / pp
                if (pp < 0) t0 = max(t0, t) else t1 = min(t1, t)
                if (t0 > t1) return false
            }
        }
        return true
    }

    // ------------------------------------------------------ world placement

    fun layout(
        bp: Blueprint,
        transform: WorldTransform = WorldTransform.identity()
    ): VillageLayout {
        val s = transform.scale
        val houses = bp.plots.map { p ->
            val b = p.building
            MeshPlacement(
                id = p.id,
                kind = "住宅",
                tier = b.tier,
                worldX = transform.worldX(p.xM),
                worldZ = transform.worldZ(p.yM),
                halfWidthM = b.frontWidthM * s / 2.0,
                halfDepthM = b.depthM * s / 2.0,
                heightM = b.ridgeHeightM * s,
                // settlement.py facing=180 表示门朝南；VillageMesh 北排门朝南用 yaw=0。
                yawRad = Math.toRadians(180.0 - p.facingDeg),
                wallMaterialCode = b.wallMaterialCode,
                roofTypeCode = b.roofTypeCode,
                wealthCode = b.wealthCode,
                population = p.population,
                triEstimate = b.triEstimate
            )
        }
        val publicBuildings = bp.publicFacilities.mapIndexed { i, f ->
            val h = when (f.kind) {
                "ancestral_hall" -> 7.2
                "paifang" -> 6.0
                "bridge" -> 2.4
                "well" -> 1.2
                "plaza" -> 0.2
                "market" -> 2.8
                else -> 5.0
            }
            MeshPlacement(
                id = "public_${i}_${f.kind}",
                kind = f.kind,
                tier = "public",
                worldX = transform.worldX(f.xM),
                worldZ = transform.worldZ(f.yM),
                halfWidthM = f.widthM * s / 2.0,
                halfDepthM = f.depthM * s / 2.0,
                heightM = h * s,
                yawRad = 0.0,
                wallMaterialCode = if (f.kind == "bridge" || f.kind == "plaza" || f.kind == "well") 4 else 1,
                roofTypeCode = 1,
                wealthCode = 3,
                population = 0,
                triEstimate = 0
            )
        }
        val production = bp.productionFacilities.map {
            FacilityWorld(it.kind, transform.worldX(it.xM), transform.worldZ(it.yM), it.widthM * s, it.depthM * s)
        }
        val roads = bp.roads.map { r ->
            RoadWorld(r.id, r.points.map { transform.worldX(it.xM) to transform.worldZ(it.yM) }, r.widthM * s)
        }
        val water = WaterWorld(transform.worldZ(bp.water.riverYM), bp.water.widthM * s, bp.water.flow)
        val vegetation = bp.vegetation.map {
            VegetationWorld(it.kind, transform.worldX(it.xM), transform.worldZ(it.yM), it.heightM * s)
        }
        val npcRoutes = bp.npcActivities.map { a ->
            NpcRouteWorld(a.homeId, a.activity, a.path.map { transform.worldX(it.xM) to transform.worldZ(it.yM) })
        }
        return VillageLayout(transform, houses, publicBuildings, production, roads, water, vegetation, npcRoutes)
    }

    /** 等比缩放塞进 150×126m 旧 VillageMesh 世界的便捷入口。 */
    fun layoutFitted(
        bp: Blueprint,
        widthM: Double = VILLAGE_WORLD_WIDTH_M,
        depthM: Double = VILLAGE_WORLD_DEPTH_M,
        marginM: Double = 4.0
    ): VillageLayout = layout(bp, WorldTransform.fit(bp, widthM, depthM, marginM))

    /**
     * VillageMesh 对齐体检：如实报告参数差距，不偷偷把房子缩成玩具。
     * 返回空 = 当前布局参数与 VillageMesh 150×126m / 11m 主街 / 9m 大道 / 人物 1.7m 尺度兼容。
     */
    fun alignmentReport(bp: Blueprint, layout: VillageLayout = layout(bp)): List<String> {
        val issues = mutableListOf<String>()
        if (layout.scale < 0.65) {
            issues += "坐标缩放仅 ${"%.2f".format(layout.scale)}，9m 面宽民居缩成 ${"%.1f".format(9.0 * layout.scale)}m，低于人物尺度可接受下限 0.65；应扩 VillageMesh 世界而不是硬缩"
        }
        val main = bp.roads.firstOrNull { it.id == "main_street" } ?: bp.roads.firstOrNull()
        if (main != null) {
            val w = main.widthM * layout.scale
            if (kotlin.math.abs(w - VILLAGE_MAIN_STREET_WIDTH_M) > 0.5) {
                issues += "主街路宽 ${"%.1f".format(w)}m（原始 ${main.widthM}m）与 VillageMesh 常量 ${VILLAGE_MAIN_STREET_WIDTH_M}m 差 ${"%.1f".format(kotlin.math.abs(w - VILLAGE_MAIN_STREET_WIDTH_M))}m，需改生成器或 VillageMesh 常量二选一对齐"
            }
        }
        val avenue = bp.roads.firstOrNull { it.id == "avenue" }
        if (avenue != null) {
            val w = avenue.widthM * layout.scale
            if (kotlin.math.abs(w - VILLAGE_AVENUE_WIDTH_M) > 0.5) {
                issues += "南北大道宽 ${"%.1f".format(w)}m 与 VillageMesh 常量 ${VILLAGE_AVENUE_WIDTH_M}m 不一致"
            }
        }
        val b = bp.bounds()
        val spanX = b.spanX * layout.scale
        val spanY = b.spanY * layout.scale
        if (spanX > VILLAGE_WORLD_WIDTH_M + 0.01 || spanY > VILLAGE_WORLD_DEPTH_M + 0.01) {
            issues += "聚落真实米制跨度 ${"%.0f".format(spanX)}×${"%.0f".format(spanY)}m 超出 VillageMesh 世界 ${VILLAGE_WORLD_WIDTH_M.toInt()}×${VILLAGE_WORLD_DEPTH_M.toInt()}m，需要扩世界或改用缩放布局"
        }
        return issues
    }

    // ------------------------------------------- VillageMesh normalized map

    /** 世界米制坐标 → 归一化坐标，与 VillageMesh.worldX/worldZ 完全一致。 */
    fun worldToNormalized(worldXM: Double, worldZM: Double): NormalizedPos =
        NormalizedPos(
            worldXM / VILLAGE_WORLD_WIDTH_M + 0.5,
            worldZM / VILLAGE_WORLD_DEPTH_M + 0.77
        )

    /** 归一化坐标 → 世界米制坐标，与 VillageMesh.normX/normY 完全一致。 */
    fun normalizedToWorld(nx: Double, ny: Double): Pair<Double, Double> =
        (nx - 0.5) * VILLAGE_WORLD_WIDTH_M to (ny - 0.77) * VILLAGE_WORLD_DEPTH_M

    // ------------------------------------------------------------ mini JSON

    private class MiniJson(private val text: String) {
        private var pos = 0

        fun parseDocument(): Any? {
            val value = parseValue()
            skipWs()
            if (pos != text.length) fail("JSON 末尾存在多余字符")
            return value
        }

        private fun parseValue(): Any? {
            skipWs()
            if (pos >= text.length) fail("JSON 意外结束")
            return when (val c = text[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { expectWord("true"); true }
                'f' -> { expectWord("false"); false }
                'n' -> { expectWord("null"); null }
                '-', in '0'..'9' -> parseNumber()
                else -> fail("无法识别的字符 '$c'")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // {
            val out = LinkedHashMap<String, Any?>()
            skipWs()
            if (peek() == '}') { pos++; return out }
            while (true) {
                skipWs()
                if (peek() != '"') fail("对象键必须是字符串")
                val key = parseString()
                skipWs()
                if (peek() != ':') fail("键 $key 后缺少 ':'")
                pos++
                out[key] = parseValue()
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    '}' -> { pos++; return out }
                    else -> fail("对象成员之间缺少 ',' 或 '}'")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // [
            val out = ArrayList<Any?>()
            skipWs()
            if (peek() == ']') { pos++; return out }
            while (true) {
                out += parseValue()
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    ']' -> { pos++; return out }
                    else -> fail("数组元素之间缺少 ',' 或 ']'")
                }
            }
        }

        private fun parseString(): String {
            if (peek() != '"') fail("字符串缺少开头引号")
            pos++
            val sb = StringBuilder()
            while (pos < text.length) {
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= text.length) fail("转义序列未结束")
                        when (val e = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) fail("\\u 转义不足 4 位")
                                val hex = text.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16) ?: fail("非法 \\u 转义 $hex")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> fail("非法转义 \\$e")
                        }
                    }
                    else -> {
                        if (c < ' ') fail("字符串中出现未转义控制字符")
                        sb.append(c)
                    }
                }
            }
            fail("字符串未闭合")
        }

        private fun parseNumber(): Double {
            val start = pos
            if (peek() == '-') pos++
            if (peek() == '0') {
                pos++
            } else {
                if (peek() !in '1'..'9') fail("非法数字")
                while (peek() in '0'..'9') pos++
            }
            if (peek() == '.') {
                pos++
                if (peek() !in '0'..'9') fail("小数点后缺少数字")
                while (peek() in '0'..'9') pos++
            }
            if (peek() == 'e' || peek() == 'E') {
                pos++
                if (peek() == '+' || peek() == '-') pos++
                if (peek() !in '0'..'9') fail("指数缺少数字")
                while (peek() in '0'..'9') pos++
            }
            val raw = text.substring(start, pos)
            val d = raw.toDoubleOrNull() ?: fail("非法数字 $raw")
            if (!d.isFinite()) fail("数字非有限 $raw")
            return d
        }

        private fun expectWord(w: String) {
            if (!text.startsWith(w, pos)) fail("期望 $w")
            pos += w.length
        }

        private fun peek(): Char = if (pos < text.length) text[pos] else '\u0000'

        private fun skipWs() {
            while (pos < text.length && text[pos].let { it == ' ' || it == '\n' || it == '\r' || it == '\t' }) pos++
        }

        private fun fail(msg: String): Nothing = throw IllegalArgumentException("SettlementBlueprint JSON 解析失败(pos=$pos): $msg")
    }

    private fun Map<String, Any?>.obj(key: String, path: String): Map<String, Any?> {
        @Suppress("UNCHECKED_CAST")
        return this[key] as? Map<String, Any?> ?: throw IllegalArgumentException("$path.$key 缺失或不是对象")
    }

    private fun Map<String, Any?>.array(key: String, path: String = ""): List<Any?> {
        @Suppress("UNCHECKED_CAST")
        val prefix = if (path.isBlank() || path == "$") "" else "$path."
        return this[key] as? List<Any?> ?: throw IllegalArgumentException("$prefix$key 缺失或不是数组")
    }

    private fun Map<String, Any?>.string(key: String, path: String): String =
        this[key] as? String ?: throw IllegalArgumentException("$path.$key 缺失或不是字符串")

    private fun Map<String, Any?>.number(key: String, path: String): Double {
        val v = this[key] as? Double ?: throw IllegalArgumentException("$path.$key 缺失或不是数字")
        if (!v.isFinite()) throw IllegalArgumentException("$path.$key 非有限数字")
        return v
    }

    private fun Map<String, Any?>.int(key: String, path: String): Int {
        val d = number(key, path)
        val i = d.toInt()
        if (kotlin.math.abs(d - i.toDouble()) > 1e-9) throw IllegalArgumentException("$path.$key 必须是整数")
        return i
    }

    private fun Map<String, Any?>.points(key: String, path: String): List<Point> =
        array(key, path).mapIndexed { i, v ->
            val arr = v as? List<*> ?: throw IllegalArgumentException("$path.$key[$i] 不是坐标数组")
            if (arr.size != 2) throw IllegalArgumentException("$path.$key[$i] 需要 [x,y]")
            val x = arr[0].asNumber("$path.$key[$i][0]")
            val y = arr[1].asNumber("$path.$key[$i][1]")
            Point(x, y)
        }

    private fun Any?.asObject(path: String): Map<String, Any?> {
        @Suppress("UNCHECKED_CAST")
        return this as? Map<String, Any?> ?: throw IllegalArgumentException("$path 不是对象")
    }

    private fun Any?.asString(path: String): String =
        this as? String ?: throw IllegalArgumentException("$path 不是字符串")

    private fun Any?.asNumber(path: String): Double {
        val d = this as? Double ?: throw IllegalArgumentException("$path 不是数字")
        if (!d.isFinite()) throw IllegalArgumentException("$path 非有限数字")
        return d
    }
}
