package com.wanshi.game

import com.wanshi.game.render3d.VegetationGen
import com.wanshi.game.render3d.VillageMesh
import com.wanshi.game.ui.MainSceneVillageBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主场景切图纸生成：MainScenePlan 图纸全量校验 + VillageMesh 按图纸落位
 * + MainSceneVillageBuilder 图纸优先/旧手摆仅 fallback。
 * 防假切换：source 必须是 plan，fallback 必须带失败原因；
 * 防密度回归：店面/摊位/树/三角预算与旧手摆同口径断言。
 */
class MainScenePlanTest {

    @Test
    fun planValidatesCleanAcrossSeeds() {
        for (seed in 1..40) {
            val plan = MainScenePlan.planFor(seed)
            val errors = SettlementBlueprint.validate(plan)
            assertTrue("seed=$seed $errors", errors.isEmpty())
            assertEquals(plan.plots.size, plan.households)
            assertEquals(plan.plots.sumOf { it.population }, plan.population)
            assertEquals(
                listOf("main_street", "avenue", "back_lane"),
                plan.roads.map { it.id })
            // 主街/大道/后巷路宽与 VillageMesh 常量对齐，河在村南
            assertEquals(VillageMesh.MAIN_STREET_WIDTH_M.toDouble(),
                plan.roads[0].widthM, 1e-9)
            assertEquals(VillageMesh.AVENUE_WIDTH_M.toDouble(),
                plan.roads[1].widthM, 1e-9)
            assertTrue(plan.water.riverYM < 0)
            // 贫富分层每村必有：富户与贫/赤贫同时存在，不全村一个模子
            val tiers = plan.plots.map { it.building.tier }
            assertTrue("seed=$seed tiers=$tiers", tiers.count { it == "rich" } >= 1)
            assertTrue("seed=$seed tiers=$tiers",
                tiers.count { it == "poor" || it == "destitute" } >= 3)
            assertTrue(plan.publicFacilities.any { it.kind == "ancestral_hall" })
            assertTrue(plan.publicFacilities.any { it.kind == "market" })
            assertTrue(plan.publicFacilities.any { it.kind == "well" })
            assertTrue(plan.vegetation.count { it.kind == "tree" } >= 15)
        }
    }

    @Test
    fun planDeterministicAndSeedSensitive() {
        val a = MainScenePlan.planFor(7)
        val b = MainScenePlan.planFor(7)
        assertEquals(a, b)
        val c = MainScenePlan.planFor(8)
        assertTrue(a.plots.map { it.xM to it.yM } != c.plots.map { it.xM to it.yM })
        // 种子归一化：非正种子不产出带病图纸（seed 字段恒正）
        assertTrue(MainScenePlan.planFor(0).seed > 0)
        assertTrue(MainScenePlan.planFor(-123).seed > 0)
    }

    @Test
    fun mainSceneBuilderUsesPlanNotHandPlaced() {
        val result = MainSceneVillageBuilder.build(12345, VegetationGen.Season.SUMMER, false)
        assertEquals(MainSceneVillageBuilder.SOURCE_PLAN, result.source)
        assertEquals(null, result.planError)
        val layout = result.parts.layout
        // 19 户住宅 + 祠堂/私塾/医馆/铁匠铺/城门楼
        assertEquals(24, layout.houses)
        // 独立建筑部件：19 户 + 祠堂 + 城门楼（其余公共并入基础层省 draw）
        assertEquals(21, result.parts.buildings.size)
        assertTrue("stalls=${layout.stalls}", layout.stalls >= 8)
        assertTrue("trees=${layout.trees}", layout.trees >= 15)
        // 切图纸不丢一条街密度
        assertEquals(8, layout.shopfronts)
        assertTrue("densityProps=${layout.densityProps}", layout.densityProps >= 400)
        assertTrue("triangles=${layout.triangles}",
            layout.triangles in 20000..120000)
        assertEquals("glTF", String(result.parts.base.copyOfRange(0, 4)))

        val winter = MainSceneVillageBuilder.build(12345, VegetationGen.Season.WINTER, true)
        assertEquals(MainSceneVillageBuilder.SOURCE_PLAN, winter.source)
        assertEquals(8, winter.parts.layout.shopfronts)
        assertTrue("winter triangles=${winter.parts.layout.triangles}",
            winter.parts.layout.triangles <= 120000)

        // 不同村种子几何必不同（真按图纸生成，不是固定手摆换皮）
        val other = MainSceneVillageBuilder.build(54321, VegetationGen.Season.SUMMER, false)
        assertEquals(MainSceneVillageBuilder.SOURCE_PLAN, other.source)
        assertTrue(!result.parts.base.contentEquals(other.parts.base))
    }

    @Test
    fun planMeshTriangleBudgetAcrossSeeds() {
        for (seed in listOf(1, 2, 3, 42, 999)) {
            val parts = VillageMesh.buildVillageParts(
                MainScenePlan.planFor(seed), winter = false)
            assertTrue("seed=$seed triangles=${parts.layout.triangles}",
                parts.layout.triangles <= 120000)
            assertEquals(24, parts.layout.houses)
        }
    }

    @Test
    fun fallbackOnlyWhenPlanFailsAndCarriesReason() {
        val result = MainSceneVillageBuilder.build(12345, VegetationGen.Season.SUMMER, false) {
            throw IllegalArgumentException("boom-test-plan")
        }
        assertEquals(MainSceneVillageBuilder.SOURCE_FALLBACK, result.source)
        assertTrue(result.planError!!.contains("boom-test-plan"))
        // fallback 是旧手摆入口：建筑/店面计数与旧口径一致，游戏不黑屏
        assertTrue(result.parts.buildings.size >= 15)
        assertEquals(8, result.parts.layout.shopfronts)
    }
}
