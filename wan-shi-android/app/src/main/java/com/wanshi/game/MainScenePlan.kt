package com.wanshi.game

import kotlin.math.tan
import kotlin.random.Random

/**
 * 主场景图纸生成器：Village3DScene 主画面唯一的聚落来源。
 *
 * 旧主画面走 VillageMesh.buildVillageParts(seed, winter) 手摆户位；
 * 现改为先按种子生成 SettlementPlanV1 图纸，再由
 * VillageMesh.buildVillageParts(plan, winter) 按图纸落位。旧手摆入口
 * 只在图纸生成/校验失败时作 fallback（调用方打日志，见 Village3DScene）。
 *
 * 图纸坐标与现有玩法世界对齐，不另起一套：
 * - 米制 x 东、y 北（渲染 z = -y，南为正）；
 * - 主街 y=0（z=0）宽 11m，南北大道 x=0 宽 9m 向南通桥、向北止于
 *   祠堂前广场，后巷 y=34 宽 5m 连通大道；
 * - 河在村南 y=-54（z=54），田在河南岸与村东西两侧；
 * - 玩家出生点与 NPC 车道（归一化坐标，worldZ 约 -21..21m）不变，
 *   主街/集市/井台位置与旧手摆同口径，玩法坐标不因切图纸漂移。
 *
 * 户位/家境/收入/人口/植被全部由种子确定性生成：同一村种子永远
 * 同一张图纸，不同地点/人生种子换村貌。贫富分层照美术圣经 §11：
 * 富户临主街近祠堂、殷实临街、贫户靠村边、赤贫棚屋在村缘；
 * 建筑尺寸与 VillageMesh.house 实际几何同口径（面宽/进深/层高），
 * 收入落在 SettlementBlueprint 校验的家境收入带内。
 *
 * 生成后必须过 SettlementBlueprint.validate 全量校验（临街/路网连通/
 * 入户路/建筑压路/比例/收入带），不过直接抛错由调用方 fallback，
 * 禁止把带病图纸画进世界。
 */
object MainScenePlan {

    /** 按村种子生成主场景图纸（已全量校验，不过抛 IllegalArgumentException）。 */
    fun planFor(seed: Int): SettlementPlanV1 {
        val s = ((seed % 100000) + 100000) % 100000 + 1
        val r = Random(s.toLong() * 2654435761L + 424243L)
        fun jit(amp: Double) = (r.nextDouble() * 2.0 - 1.0) * amp

        fun building(tier: String): SettlementBlueprint.Building {
            // 尺寸与 VillageMesh.house 几何同口径，图纸 AABB 与实体一致。
            val (frontW, depth, floorH, slope) = when (tier) {
                "rich" -> listOf(10.8, 7.0, 3.2, 32.0)
                "mid" -> listOf(9.0, 5.8, 3.0, 30.0)
                "poor" -> listOf(6.5, 4.6, 2.6, 28.0)
                else -> listOf(4.2, 3.6, 2.6, 26.0)
            }
            return SettlementBlueprint.Building(
                tier = tier, frontWidthM = frontW, depthM = depth, floorHeightM = floorH,
                roofSlopeDeg = slope,
                ridgeHeightM = floorH + tan(Math.toRadians(slope)) * depth / 2,
                doorWidthM = 1.0, doorHeightM = 2.0,
                roofMaterial = if (tier == "rich" || tier == "mid") "tile" else "thatch",
                wallMaterial = when (tier) {
                    "rich" -> "brick"; "mid" -> "plaster"; else -> "rammed"
                },
                yards = when (tier) { "rich" -> 3; "destitute" -> 0; else -> 1 },
                parts = listOf("platform", "walls", "roof", "ridge", "eaves",
                    "door", "windows", "columns"),
                triEstimate = (frontW * depth * 38).toInt() + 8 * 220
            )
        }

        fun income(tier: String) = when (tier) {
            "rich" -> 110.0 + r.nextDouble() * 120.0
            "mid" -> 28.0 + r.nextDouble() * 44.0
            "poor" -> 9.5 + r.nextDouble() * 9.0
            else -> 3.0 + r.nextDouble() * 4.0
        }

        fun population(tier: String) = when (tier) {
            "rich" -> r.nextInt(7, 10)
            "mid" -> r.nextInt(5, 7)
            "poor" -> r.nextInt(4, 6)
            else -> r.nextInt(2, 4)
        }

        val plots = ArrayList<SettlementBlueprint.Plot>()
        fun addPlot(x: Double, y: Double, tier: String, entranceX: Double, entranceY: Double) {
            plots += SettlementBlueprint.Plot(
                id = "H%02d".format(plots.size + 1),
                xM = x, yM = y, facingDeg = 180.0,
                side = if (x >= 0) 1 else -1, groundHeightM = 0.0,
                entranceXM = entranceX, entranceYM = entranceY,
                population = population(tier), incomeTaels = income(tier),
                building = building(tier)
            )
        }

        // 家境图案按种子轮换：中心临街富/殷实、村边贫，贫富一眼分明。
        val northTiers = listOf(
            listOf("poor", "mid", "rich", "rich", "mid", "poor"),
            listOf("mid", "poor", "rich", "mid", "rich", "poor"),
            listOf("poor", "rich", "mid", "rich", "poor", "mid")
        )[s % 3]
        val southTiers = listOf(
            listOf("destitute", "poor", "mid", "mid", "poor", "destitute"),
            listOf("poor", "mid", "poor", "rich", "mid", "poor"),
            listOf("destitute", "mid", "poor", "mid", "poor", "destitute")
        )[(s / 3) % 3]
        val backTiers = listOf(
            listOf("poor", "mid", "mid", "poor"),
            listOf("mid", "poor", "poor", "mid"),
            listOf("poor", "mid", "poor", "mid")
        )[(s / 9) % 3]

        // 北排临主街（坐北朝南，门朝主街），入口在主街上。
        val northX = listOf(-66.0, -46.0, -25.0, 25.0, 46.0, 66.0)
        northX.forEachIndexed { i, bx ->
            val x = bx + jit(2.0)
            addPlot(x, 24.0 + jit(1.5), northTiers[i], x, 0.0)
        }
        // 南排临主街（门朝北对主街，渲染按入口方位定门向）。
        val southX = listOf(-58.0, -38.0, -18.0, 19.0, 39.0, 59.0)
        southX.forEachIndexed { i, bx ->
            val x = bx + jit(2.0)
            addPlot(x, -26.0 + jit(1.5), southTiers[i], x, 0.0)
        }
        // 北后排临后巷：x 错开前排户位，入户路从前排户间空隙穿过。
        val backX = listOf(-56.0, -35.0, 35.0, 56.0)
        backX.forEachIndexed { i, bx ->
            val x = bx + jit(1.5)
            addPlot(x, 43.0 + jit(1.5), backTiers[i], x, 34.0)
        }
        // 村缘贫户/赤贫棚屋：靠村边田头，不临主街中心。
        addPlot(-84.0 + jit(1.5), -17.0 + jit(1.5), "poor", -84.0, 0.0)
        addPlot(85.0 + jit(1.5), 17.0 + jit(1.5), "destitute", 85.0, 0.0)
        addPlot(-84.0 + jit(1.5), 18.0 + jit(1.5), "destitute", -84.0, 0.0)

        val roads = listOf(
            SettlementBlueprint.Road("main_street", listOf(
                SettlementBlueprint.Point(-92.0, 0.0),
                SettlementBlueprint.Point(92.0, 0.0)), 11.0),
            SettlementBlueprint.Road("avenue", listOf(
                SettlementBlueprint.Point(0.0, -64.0),
                SettlementBlueprint.Point(0.0, 34.0)), 9.0),
            SettlementBlueprint.Road("back_lane", listOf(
                SettlementBlueprint.Point(-78.0, 34.0),
                SettlementBlueprint.Point(78.0, 34.0)), 5.0)
        )

        // 公共设施：祠堂北中轴高地+前广场牌坊，集市临主街东段，
        // 井在街边公共空地，桥在大道南端跨河，城门楼在桥北村口。
        val public = listOf(
            SettlementBlueprint.Facility("ancestral_hall", 0.0, 56.0, 22.0, 14.0),
            SettlementBlueprint.Facility("school", -38.0, 58.0, 14.0, 10.0),
            SettlementBlueprint.Facility("clinic", 38.0, 58.0, 14.0, 10.0),
            SettlementBlueprint.Facility("smithy", -70.0, -40.0, 12.0, 9.0),
            SettlementBlueprint.Facility("market", 50.0, 0.0, 44.0, 18.0),
            SettlementBlueprint.Facility("well", -13.0, -11.0, 3.0, 3.0),
            SettlementBlueprint.Facility("paifang", 0.0, 31.0, 13.0, 2.0),
            SettlementBlueprint.Facility("gate_tower", 0.0, -38.0, 13.0, 6.4),
            SettlementBlueprint.Facility("bridge", 0.0, -54.0, 7.0, 18.0)
        )

        // 田地：河南岸大田 + 村东西两侧，近水有灌渠口径（渲染落田块田埂）。
        val production = listOf(
            SettlementBlueprint.Facility("fields", -48.0, -82.0, 72.0, 28.0),
            SettlementBlueprint.Facility("fields", 48.0, -82.0, 72.0, 28.0),
            SettlementBlueprint.Facility("fields", -104.0, -14.0, 34.0, 24.0),
            SettlementBlueprint.Facility("fields", 104.0, -14.0, 34.0, 24.0),
            SettlementBlueprint.Facility("fields", -104.0, 28.0, 34.0, 24.0),
            SettlementBlueprint.Facility("fields", 104.0, 28.0, 34.0, 24.0)
        )

        // 植被：河岸/祠后/井边/村缘种树，街边灌木；避路避房避集市。
        val vegetation = ArrayList<SettlementBlueprint.Vegetation>()
        fun clearOfHouses(x: Double, y: Double, minDist: Double) =
            plots.none { kotlin.math.hypot(it.xM - x, it.yM - y) < minDist } &&
                public.none { kotlin.math.hypot(it.xM - x, it.yM - y) < minDist }
        var tx = -88.0
        while (tx <= 88.0) {
            val x = tx + jit(3.0)
            if (kotlin.math.abs(x) > 9.0 && clearOfHouses(x, -44.0, 10.0)) {
                vegetation += SettlementBlueprint.Vegetation(
                    "tree", x, -44.0 + jit(1.5), 5.5 + r.nextDouble() * 2.5)
            }
            tx += 16.0 + r.nextDouble() * 6.0
        }
        tx = -80.0
        while (tx <= 80.0) {
            val x = tx + jit(3.0)
            if (clearOfHouses(x, 68.0, 10.0)) {
                vegetation += SettlementBlueprint.Vegetation(
                    "tree", x, 68.0 + jit(2.0), 6.0 + r.nextDouble() * 2.5)
            }
            tx += 18.0 + r.nextDouble() * 6.0
        }
        // 井边大树 + 祠堂两侧风水树 + 村缘竹丛
        vegetation += SettlementBlueprint.Vegetation("tree", -17.0, -13.0, 7.0)
        vegetation += SettlementBlueprint.Vegetation("tree", -14.0, 48.0, 6.5)
        vegetation += SettlementBlueprint.Vegetation("tree", 14.0, 48.0, 6.5)
        vegetation += SettlementBlueprint.Vegetation("bamboo", -92.0, 30.0, 5.0)
        vegetation += SettlementBlueprint.Vegetation("bamboo", 92.0, -30.0, 5.0)
        var sx = -82.0
        while (sx <= 82.0) {
            val x = sx + jit(2.0)
            // 街边灌木只在西段与东端，避开集市（x 28..72）与大道
            if ((x < 20.0 || x > 76.0) && kotlin.math.abs(x) > 8.0) {
                vegetation += SettlementBlueprint.Vegetation(
                    "shrub", x, if (r.nextBoolean()) 9.0 else -9.0, 1.2 + r.nextDouble() * 0.6)
            }
            sx += 13.0 + r.nextDouble() * 5.0
        }

        val plan = SettlementBlueprint.Blueprint(
            seed = s, terrain = "plain",
            households = plots.size,
            population = plots.sumOf { it.population },
            roads = roads, publicFacilities = public, productionFacilities = production,
            water = SettlementBlueprint.Water(-54.0, 13.0, "west_east"),
            plots = plots, vegetation = vegetation,
            npcActivities = plots.map {
                SettlementBlueprint.NpcActivity(it.id, "farm", listOf(
                    SettlementBlueprint.Point(it.entranceXM, it.entranceYM),
                    SettlementBlueprint.Point(0.0, 0.0)))
            }
        )
        val errors = SettlementBlueprint.validate(plan)
        require(errors.isEmpty()) {
            "MainScenePlan 图纸校验失败 seed=$s (${errors.size}项): " +
                errors.take(8).joinToString("; ")
        }
        return plan
    }
}
