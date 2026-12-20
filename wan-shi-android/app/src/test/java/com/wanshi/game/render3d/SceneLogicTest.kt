package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 场景逻辑规则（v14）：三因子/石板踩踏/灌木边界/落叶树下。 */
class SceneLogicTest {

    private val eco = SceneLogic.Ecology(
        paths = listOf(
            SceneLogic.PathSeg(-98f, 0f, 98f, 0f, width = 9.4f),
            SceneLogic.PathSeg(24f, 8f, 24f, 68f, width = 2.2f),
            SceneLogic.PathSeg(0f, 44f, 0f, 52f, width = 5.5f, muddy = true)),
        canals = listOf(SceneLogic.CanalSeg(-100f, 62.5f, 100f, 62.5f)),
        boundaries = listOf(SceneLogic.BoundarySeg(-100f, 66f, 100f, 66f)))

    @Test
    fun tramplingBaldAtRoadCenter() {
        assertTrue(SceneLogic.tramplingAt(0f, 0f, eco) > 0.9f)
        assertEquals(0f, SceneLogic.tramplingAt(0f, 30f, eco), 0.001f)
        // 路心草稀疏矮，路外草茂盛高
        assertTrue(SceneLogic.grassFactor(0f, 0.5f, 1f) <
            SceneLogic.grassFactor(0f, 0.5f, 0f) * 0.2f)
        assertTrue(SceneLogic.grassHeightScale(0f, 0.5f, 1f) <
            SceneLogic.grassHeightScale(0f, 0.5f, 0f))
        // 渠边高草
        assertTrue(SceneLogic.grassHeightScale(0f, 1f, 0f) >
            SceneLogic.grassHeightScale(0f, 0f, 0f))
    }

    @Test
    fun flowersSunnyFernsShadyShrubsBoundary() {
        assertEquals(0f, SceneLogic.flowerFactor(shade = 0.9f, trample = 0f), 0.001f)
        assertTrue(SceneLogic.flowerFactor(0f, 0f) > 0.9f)
        assertTrue(SceneLogic.fernFactor(0.9f, 0.8f, 0f) >
            SceneLogic.fernFactor(0f, 0.8f, 0f) * 3)
        assertTrue(SceneLogic.shrubFactor(0.5f, 0f) >
            SceneLogic.shrubFactor(20f, 0f) * 5)
        assertTrue(SceneLogic.reedFactor(0.5f, 1f) >
            SceneLogic.reedFactor(15f, 1f) * 5)
    }

    @Test
    fun slabsOnlyCrossingAndMuddy() {
        val slabs = SceneLogic.slabs(eco, 42)
        // 过渠三块在支路 x=24、渠 z=62.5 附近
        assertEquals(3, slabs.count {
            kotlin.math.abs(it.x - 24f) < 1.2f && kotlin.math.abs(it.z - 62.5f) < 1.6f })
        // 泥泞段步幅交错：8m 段约 10 块，左右错开
        val muddy = slabs.filter { it.z in 43f..53f && kotlin.math.abs(it.x) < 1.5f }
        assertTrue("泥泞段石板 ${muddy.size} 应在 8..12", muddy.size in 8..12)
        assertTrue(muddy.any { it.x > 0.1f } && muddy.any { it.x < -0.1f })
        // 主街不铺石板
        assertTrue(slabs.none { kotlin.math.abs(it.z) < 4f })
    }

    @Test
    fun litterOnlyUnderCanopy() {
        val canopies = listOf(SceneLogic.Canopy(10f, 10f, 2.5f))
        val litter = SceneLogic.litterUnder(canopies, 7)
        assertEquals(5, litter.size)
        assertTrue(litter.all {
            val dx = it.x - 10f; val dz = it.z - 10f
            dx * dx + dz * dz < 4.2f * 4.2f })
        assertTrue(SceneLogic.shadeAt(10f, 10f, canopies) > 0.8f)
        assertEquals(0f, SceneLogic.shadeAt(30f, 30f, canopies), 0.001f)
    }

    @Test
    fun scatterWithEcologyKeepsLogic() {
        val zones = listOf(
            VegetationGen.Zone(VegetationGen.ZoneKind.FOREST, 0f, -71f, 105f, 14f, 1.25f),
            VegetationGen.Zone(VegetationGen.ZoneKind.ROADSIDE, 0f, 8.8f, 95f, 1.7f),
            VegetationGen.Zone(VegetationGen.ZoneKind.FIELD_EDGE, 0f, 66f, 100f, 2.6f),
            VegetationGen.Zone(VegetationGen.ZoneKind.OPEN, -90f, -2f, 13f, 36f))
        val veg = VegetationGen.scatter(12345, zones, emptyList(),
            VegetationGen.Season.SPRING, riverZ = 54f, ecology = eco)
        // 灌木贴边界：平均距边界显著小于空地随机期望
        val shrubs = veg.filter { it.kind == VegetationGen.Kind.SHRUB }
        if (shrubs.isNotEmpty()) {
            val avg = shrubs.map { SceneLogic.distToBoundary(it.x, it.z, eco) }
                .average()
            assertTrue("灌木平均距边界 $avg 应 < 12", avg < 12.0)
        }
        // 蕨层存在（林下遮荫）
        assertTrue(veg.any { it.kind == VegetationGen.Kind.FERN })
        // 确定性
        val again = VegetationGen.scatter(12345, zones, emptyList(),
            VegetationGen.Season.SPRING, riverZ = 54f, ecology = eco)
        assertEquals(veg, again)
    }
}
