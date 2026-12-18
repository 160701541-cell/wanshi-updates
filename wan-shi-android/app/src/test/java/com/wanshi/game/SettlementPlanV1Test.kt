package com.wanshi.game

import com.wanshi.game.render3d.VillageMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * SettlementPlanV1 统一图纸：Loader/Adapter/VillageMesh 消费/生成器入口道路校验。
 * 正样本由 Adapter.fromL1 构造（与 settlement.py 同 schema），另测旧版无
 * schema 字段兼容、version 拒绝、路网不连通/建筑压路/入户路穿房检出。
 */
class SettlementPlanV1Test {

    private fun l1Plan(seed: Int = 7) =
        SettlementPlanAdapter.fromL1(SettlementGen.L1.generate(seed))

    @Test
    fun adapterToJsonRoundTripsThroughLoader() {
        val plan = l1Plan()
        val json = SettlementPlanAdapter.toJson(plan)
        assertTrue(json.contains("\"schema\":\"wanshi.settlement-plan\""))
        assertTrue(json.contains("\"version\":1"))
        val back = SettlementPlanLoader.parseOnly(json)
        assertEquals(plan.seed, back.seed)
        assertEquals(plan.plots.size, back.plots.size)
        assertEquals(plan.roads.map { it.id }, back.roads.map { it.id })
        assertEquals(plan.plots[0].id, back.plots[0].id)
        assertEquals(plan.plots[0].xM, back.plots[0].xM, 1e-9)
        assertEquals(plan.water.riverYM, back.water.riverYM, 1e-9)
    }

    @Test
    fun legacyJsonWithoutSchemaLoadsAsV1() {
        val json = SettlementPlanAdapter.toJson(l1Plan())
            .replace("\"schema\":\"wanshi.settlement-plan\",", "")
            .replace("\"version\":1,", "")
        val plan = SettlementPlanLoader.parseOnly(json)
        assertEquals(SettlementPlanV1Schema.NAME, plan.schema)
        assertEquals(1, plan.version)
    }

    @Test
    fun loaderRejectsFutureVersionAndForeignSchema() {
        val json = SettlementPlanAdapter.toJson(l1Plan())
        try {
            SettlementPlanLoader.load(json.replace("\"version\":1", "\"version\":2"))
            fail("version=2 应被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("version=2"))
        }
        try {
            SettlementPlanLoader.load(json.replace("wanshi.settlement-plan", "other.plan"))
            fail("foreign schema 应被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("schema"))
        }
    }

    @Test
    fun roadValidatorCatchesDisconnectedBuildingOnRoadAndEntranceCrossing() {
        val base = l1Plan()
        // 路网不连通：加一条孤立道路
        val stray = base.copy(roads = base.roads + SettlementBlueprint.Road(
            "stray", listOf(SettlementBlueprint.Point(300.0, 300.0),
                SettlementBlueprint.Point(340.0, 300.0)), 4.0))
        assertTrue(SettlementBlueprint.validateRoads(stray)
            .any { it.contains("路网不连通") && it.contains("stray") })
        // 建筑压路：把一户挪到主街中心线上（入口同步挪到街上保持临街）
        val onRoad = base.copy(plots = base.plots.mapIndexed { i, p ->
            if (i == 0) p.copy(xM = p.entranceXM, yM = p.entranceYM) else p
        })
        assertTrue(SettlementBlueprint.validateRoads(onRoad, checkEntrancePath = false)
            .any { it.contains("建筑压路") })
        // 入户路穿房：入口放到邻户建筑中心，入户段必然穿邻户
        val crossing = base.copy(plots = base.plots.mapIndexed { i, p ->
            if (i == 0) p.copy(entranceXM = base.plots[1].xM, entranceYM = base.plots[1].yM) else p
        })
        assertTrue(SettlementBlueprint.validateRoads(crossing)
            .any { it.contains("入户路穿") || it.contains("未临街") })
    }

    @Test
    fun generatorEntriesRoadValidateClean() {
        // SettlementGen / L1 入口已串道路校验：多子零违规（含道路项）
        for (seed in 1..10) {
            val s = SettlementGen.generate(seed)
            assertTrue("seed$seed ${s.violations}", s.violations.isEmpty())
        }
        assertEquals(0, SettlementGen.L1.batchViolations(1..30))
        // L1 图纸道路项（关支巷穿越）零违规
        val errs = SettlementBlueprint.validateRoads(l1Plan(), checkEntrancePath = false)
        assertTrue(errs.toString(), errs.isEmpty())
    }

    @Test
    fun villageMeshConsumesPlan() {
        // 小图纸：2 户 + 祠堂 + 集市 + 井 + 植被，全部按图纸落位计数
        val plot = { id: String, x: Double, tier: String ->
            SettlementBlueprint.Plot(id, x, 20.0, 180.0, if (x >= 0) 1 else -1, 0.0,
                x, 12.0, 4, if (tier == "rich") 150.0 else 50.0,
                SettlementBlueprint.Building(tier, 10.0, 8.0, 3.0, 30.0, 5.3,
                    1.0, 2.0, "tile", "plaster", 1, listOf("walls", "roof"), 4000))
        }
        val plan = SettlementBlueprint.Blueprint(
            seed = 42, terrain = "plain", households = 2, population = 8,
            roads = listOf(
                SettlementBlueprint.Road("main_street",
                    listOf(SettlementBlueprint.Point(-90.0, 0.0),
                        SettlementBlueprint.Point(90.0, 0.0)), 11.0),
                SettlementBlueprint.Road("avenue",
                    listOf(SettlementBlueprint.Point(0.0, 0.0),
                        SettlementBlueprint.Point(0.0, -64.0)), 9.0)),
            publicFacilities = listOf(
                SettlementBlueprint.Facility("ancestral_hall", 0.0, 42.0, 22.0, 14.0),
                SettlementBlueprint.Facility("market", -40.0, -14.0, 34.0, 14.0),
                SettlementBlueprint.Facility("well", 14.0, 8.0, 3.0, 3.0)),
            productionFacilities = listOf(
                SettlementBlueprint.Facility("fields", 55.0, -48.0, 70.0, 26.0)),
            water = SettlementBlueprint.Water(-70.0, 12.0, "west_east"),
            plots = listOf(plot("H01", -30.0, "mid"), plot("H02", 30.0, "rich")),
            vegetation = listOf(
                SettlementBlueprint.Vegetation("tree", -50.0, 30.0, 6.0),
                SettlementBlueprint.Vegetation("shrub", 50.0, 16.0, 1.5)),
            npcActivities = emptyList()
        )
        assertTrue(SettlementBlueprint.validate(plan).toString(),
            SettlementBlueprint.validate(plan).isEmpty())
        val parts = VillageMesh.buildVillageParts(plan, winter = false)
        assertEquals("glTF", String(parts.base.copyOfRange(0, 4)))
        assertEquals(3, parts.layout.houses) // 2 住宅 + 祠堂
        assertEquals(3, parts.buildings.size)
        assertTrue("stalls=${parts.layout.stalls}", parts.layout.stalls >= 4)
        assertEquals(1, parts.layout.trees)
        assertTrue(parts.layout.triangles in 1000..120000)
        // 确定性 + 图纸变化必改变几何（真消费，不是摆设参数）
        val again = VillageMesh.buildVillageParts(plan, winter = false)
        assertTrue(parts.base.contentEquals(again.base))
        val moved = plan.copy(plots = plan.plots.map { it.copy(xM = it.xM + 12.0, entranceXM = it.entranceXM + 12.0) })
        val movedParts = VillageMesh.buildVillageParts(moved, winter = false)
        assertTrue(!parts.base.contentEquals(movedParts.base) ||
            parts.buildings[1].cx != movedParts.buildings[1].cx)
        // 带病图纸入口拒绝：入口排到街外
        val bad = plan.copy(plots = plan.plots.mapIndexed { i, p ->
            if (i == 0) p.copy(entranceXM = 200.0) else p })
        try {
            VillageMesh.buildVillageParts(bad, winter = false)
            fail("未临街图纸应被 VillageMesh 入口拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("未临街"))
        }
    }
}
