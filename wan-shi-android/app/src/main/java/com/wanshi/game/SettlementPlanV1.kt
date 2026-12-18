package com.wanshi.game

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * SettlementPlanV1：全队统一聚落图纸 schema（规格 docs/SETTLEMENT_PLAN_V1.md）。
 *
 * 一份图纸、四个消费方，禁止各手搓一套坐标/字段：
 * - 生成：tools/pipeline/settlement.py（产出前 check 自检，不过不产出）；
 * - 加载：[SettlementPlanLoader]（严格解析 + 全量校验，带病图纸进不了游戏）；
 * - 适配：[SettlementPlanAdapter]（SettlementGen.L1 / 归一化聚落 -> 图纸，图纸 -> JSON）；
 * - 渲染：VillageMesh.buildVillageParts(plan, winter) 按图纸落建筑/道路/水系/植被。
 *
 * 坐标：米制，x 向东、y 向北，河在负 y；VillageMesh 映射 z = -y（南为正）。
 * 旧 settlement.py 输出（无 schema/version 字段）按 V1 读入；schema/version
 * 不符直接拒绝，不静默降级。
 */
object SettlementPlanV1Schema {
    const val NAME = "wanshi.settlement-plan"
    const val VERSION = 1
}

/** 统一图纸类型：即 SettlementBlueprint.Blueprint（同一数据结构，不另起一套）。 */
typealias SettlementPlanV1 = SettlementBlueprint.Blueprint

object SettlementPlanLoader {
    /** 解析 + 全量校验（建筑参数/收入带/临街/路网连通/入户路/建筑压路）。 */
    fun load(json: String): SettlementPlanV1 {
        val plan = SettlementBlueprint.parse(json)
        val errors = SettlementBlueprint.validate(plan)
        require(errors.isEmpty()) {
            "SettlementPlanV1 校验失败(${errors.size}项): ${errors.take(8).joinToString("; ")}"
        }
        return plan
    }

    /** 只解析不校验（审计/修复工具用；游戏入口必须用 [load]）。 */
    fun parseOnly(json: String): SettlementPlanV1 = SettlementBlueprint.parse(json)
}

object SettlementPlanAdapter {

    private fun building(tier: String, frontW: Double, depth: Double): SettlementBlueprint.Building {
        val floorH = when (tier) { "rich" -> 3.2; "mid" -> 3.0; "poor" -> 2.8; else -> 2.6 }
        val slope = 30.0
        return SettlementBlueprint.Building(
            tier = tier, frontWidthM = frontW, depthM = depth, floorHeightM = floorH,
            roofSlopeDeg = slope, ridgeHeightM = floorH + tan(Math.toRadians(slope)) * depth / 2,
            doorWidthM = 1.0, doorHeightM = 2.0,
            roofMaterial = if (tier == "rich" || tier == "mid") "tile" else "thatch",
            wallMaterial = when (tier) { "rich" -> "brick"; "mid" -> "plaster"; else -> "rammed" },
            yards = when (tier) { "rich" -> 3; "destitute" -> 0; else -> 1 },
            parts = listOf("platform", "walls", "roof", "ridge", "eaves", "door", "windows", "columns"),
            triEstimate = (frontW * depth * 38).toInt() + 8 * 220
        )
    }

    private fun incomeMid(tier: String) = when (tier) {
        "rich" -> 150.0; "mid" -> 50.0; "poor" -> 14.0; else -> 5.0
    }

    /**
     * SettlementGen.L1 正式村（米制，x 东 y 北，河在南 -125m 洪水线）-> 图纸。
     * 主街为斜街（streetAngleDeg），入口为各户在主街上的投影点（支巷未建模为
     * 几何，道路校验时关入户路穿越项，见 SettlementGen.L1.generate）。
     */
    fun fromL1(v: SettlementGen.L1.Village): SettlementPlanV1 {
        val th = Math.toRadians(v.streetAngleDeg)
        val ux = cos(th); val uy = sin(th); val r = SettlementGen.L1.BUILT_RADIUS_M
        val roads = listOf(
            SettlementBlueprint.Road("main_street",
                listOf(SettlementBlueprint.Point(-ux * r, -uy * r),
                       SettlementBlueprint.Point(ux * r, uy * r)), 5.0),
        )
        val perHome = SettlementGen.L1.POPULATION / SettlementGen.L1.HOUSEHOLDS
        val plots = v.homes.mapIndexed { i, h ->
            SettlementBlueprint.Plot(
                id = "H%02d".format(i + 1), xM = h.x, yM = h.y,
                facingDeg = 180.0, side = if (h.x >= 0) 1 else -1, groundHeightM = 0.0,
                entranceXM = h.entranceX, entranceYM = h.entranceY,
                population = perHome, incomeTaels = incomeMid("mid"),
                building = building("mid", h.w, 5.5) // h.w/h.d 是宅基地，建筑进深按 BuildingScale 5.5m
            )
        }
        val kindMap = mapOf("祠堂" to "ancestral_hall", "私塾" to "school", "医馆" to "clinic",
            "集市" to "market", "铁匠铺" to "smithy", "水井" to "well")
        val public = v.publicBuildings.map { h ->
            SettlementBlueprint.Facility(kindMap[h.kind] ?: h.kind, h.x, h.y, h.w, h.d)
        }
        return SettlementBlueprint.Blueprint(
            seed = v.seed, terrain = "plain",
            households = plots.size, population = SettlementGen.L1.POPULATION,
            roads = roads, publicFacilities = public, productionFacilities = emptyList(),
            water = SettlementBlueprint.Water(-140.0, 12.0, "west_east"),
            plots = plots, vegetation = emptyList(),
            npcActivities = plots.map {
                SettlementBlueprint.NpcActivity(it.id, "farm",
                    listOf(SettlementBlueprint.Point(it.entranceXM, it.entranceYM),
                           SettlementBlueprint.Point(0.0, 0.0)))
            }
        )
    }

    /**
     * SettlementGen 归一化聚落（0..1，y 向南为正、河在小 y）-> 米制图纸。
     * 归一化深度是示意值，建筑尺寸钳到真实区间；道路校验关建筑压路项
     * （示意深度与真实路宽不可比），见 SettlementGen.generate。
     */
    fun fromSettlement(s: SettlementGen.Settlement): SettlementPlanV1 {
        fun mx(nx: Float) = (nx - 0.5) * 150.0
        fun my(ny: Float) = (s.roadY - ny) * 126.0
        val roads = listOf(
            SettlementBlueprint.Road("main_street",
                listOf(SettlementBlueprint.Point(-90.0, 0.0),
                       SettlementBlueprint.Point(90.0, 0.0)), 11.0),
            SettlementBlueprint.Road("avenue",
                listOf(SettlementBlueprint.Point(0.0, 0.0),
                       SettlementBlueprint.Point(0.0, my(s.riverY))), 9.0)
        )
        val tierMap = mapOf(SettlementGen.Wealth.POOR to "poor", SettlementGen.Wealth.MODEST to "mid",
            SettlementGen.Wealth.RICH to "rich", SettlementGen.Wealth.MANSION to "rich")
        val plots = s.plots.mapIndexed { i, p ->
            val tier = tierMap[p.wealth] ?: "mid"
            SettlementBlueprint.Plot(
                id = "H%02d".format(i + 1), xM = mx(p.x), yM = my(p.y),
                facingDeg = 180.0, side = if (p.x >= 0.5f) 1 else -1, groundHeightM = 0.0,
                entranceXM = mx(p.entranceX), entranceYM = my(p.entranceY),
                population = 4, incomeTaels = incomeMid(tier),
                building = building(tier,
                    (p.w * 150.0).coerceIn(4.0, 20.0), (p.d * 126.0).coerceIn(3.5, 14.0))
            )
        }
        return SettlementBlueprint.Blueprint(
            seed = s.seed, terrain = "plain",
            households = plots.size, population = s.population,
            roads = roads, publicFacilities = emptyList(), productionFacilities = emptyList(),
            water = SettlementBlueprint.Water(my(s.riverY), 12.0, "west_east"),
            plots = plots, vegetation = emptyList(), npcActivities = emptyList()
        )
    }

    /** 图纸 -> SettlementPlanV1 JSON（与 settlement.py 输出同字段，可回读）。 */
    fun toJson(plan: SettlementPlanV1): String {
        fun esc(t: String) = t.replace("\\", "\\\\").replace("\"", "\\\"")
        fun num(d: Double) = if (d == d.toLong().toDouble()) d.toLong().toString() else d.toString()
        fun pt(p: SettlementBlueprint.Point) = "[${num(p.xM)},${num(p.yM)}]"
        fun fac(f: SettlementBlueprint.Facility) =
            """{"kind":"${esc(f.kind)}","x":${num(f.xM)},"y":${num(f.yM)},"w":${num(f.widthM)},"d":${num(f.depthM)}}"""
        val sb = StringBuilder()
        sb.append("""{"schema":"${plan.schema}","version":${plan.version},"seed":${plan.seed},""")
        sb.append(""""terrain":"${esc(plan.terrain)}","households":${plan.households},"population":${plan.population},""")
        sb.append(""""roads":[""").append(plan.roads.joinToString(",") { r ->
            """{"id":"${esc(r.id)}","pts":[${r.points.joinToString(",") { pt(it) }}],"width":${num(r.widthM)}}"""
        }).append("],")
        sb.append(""""public":[""").append(plan.publicFacilities.joinToString(",") { fac(it) }).append("],")
        sb.append(""""production":[""").append(plan.productionFacilities.joinToString(",") { fac(it) }).append("],")
        sb.append(""""water":{"river_y":${num(plan.water.riverYM)},"width":${num(plan.water.widthM)},"flow":"${esc(plan.water.flow)}"},""")
        sb.append(""""plots":[""").append(plan.plots.joinToString(",") { p ->
            val b = p.building
            """{"id":"${esc(p.id)}","x":${num(p.xM)},"y":${num(p.yM)},"facing":${num(p.facingDeg)},"side":${p.side},""" +
            """"ground_h":${num(p.groundHeightM)},"entrance":[${num(p.entranceXM)},${num(p.entranceYM)}],""" +
            """"population":${p.population},"income_taels":${num(p.incomeTaels)},"building":{""" +
            """"tier":"${b.tier}","front_w":${num(b.frontWidthM)},"depth":${num(b.depthM)},"floor_h":${num(b.floorHeightM)},""" +
            """"roof_slope":${num(b.roofSlopeDeg)},"ridge_h":${num(b.ridgeHeightM)},"door_w":${num(b.doorWidthM)},""" +
            """"door_h":${num(b.doorHeightM)},"roof_mat":"${b.roofMaterial}","wall_mat":"${b.wallMaterial}", """ +
            """"yards":${b.yards},"parts":[${b.parts.joinToString(",") { "\"${esc(it)}\"" }}],"tris":${b.triEstimate}}}"""
        }).append("],")
        sb.append(""""vegetation":[""").append(plan.vegetation.joinToString(",") { v ->
            """{"kind":"${esc(v.kind)}","x":${num(v.xM)},"y":${num(v.yM)},"h":${num(v.heightM)}}"""
        }).append("],")
        sb.append(""""npc_activity":[""").append(plan.npcActivities.joinToString(",") { a ->
            """{"home":"${esc(a.homeId)}","activity":"${esc(a.activity)}","path":[${a.path.joinToString(",") { pt(it) }}]}"""
        }).append("]}")
        return sb.toString()
    }
}
