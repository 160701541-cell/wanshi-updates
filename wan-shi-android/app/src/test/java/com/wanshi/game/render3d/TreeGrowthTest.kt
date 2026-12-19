package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 分叉生长：确定性/异seed异拓扑/年龄深度/冬季落叶/面数守卫。 */
class TreeGrowthTest {

    private val broad = VegetationGen.Species.BROADLEAF

    @Test
    fun skeletonIsDeterministicAndSeedVariesTopology() {
        val a = TreeGrowth.skeleton(42, broad, 40f)
        val b = TreeGrowth.skeleton(42, broad, 40f)
        assertEquals(a.segments, b.segments)
        val c = TreeGrowth.skeleton(43, broad, 40f)
        assertTrue("异seed拓扑应不同", a.segments != c.segments)
    }

    @Test
    fun ageDrivesDepthHeightAndStage() {
        val seedling = TreeGrowth.skeleton(7, broad, 1f)
        val mature = TreeGrowth.skeleton(7, broad, 40f)
        assertTrue(seedling.heightM < mature.heightM * 0.5f)
        assertTrue(seedling.segments.maxOf { it.depth } <= 1)
        assertTrue(mature.segments.maxOf { it.depth } >= 3)
        assertEquals(TreeGrowth.LifeStage.SEEDLING,
            TreeGrowth.lifeStage(broad, 1f))
        assertEquals(TreeGrowth.LifeStage.SENESCENT,
            TreeGrowth.lifeStage(broad, 150f))
    }

    @Test
    fun winterDeciduousLosesLeavesPineKeeps() {
        val summer = TreeGrowth.skeleton(9, broad, 40f,
            season = VegetationGen.Season.SUMMER)
        val winter = TreeGrowth.skeleton(9, broad, 40f,
            season = VegetationGen.Season.WINTER)
        assertTrue("冬叶团应大幅少于夏: ${winter.leafTips.size}/${summer.leafTips.size}",
            winter.leafTips.size < summer.leafTips.size * 0.4f)
        assertTrue(TreeGrowth.leafRetention(VegetationGen.Species.PINE,
            VegetationGen.Season.WINTER) > 0.8f)
    }

    @Test
    fun budgetCapsHoldForAllSpeciesAndAges() {
        for (sp in VegetationGen.Species.values()) for (age in
            listOf(1f, 10f, 40f, 120f, 200f)) for (seed in listOf(1, 99, 2026)) {
            val sk = TreeGrowth.skeleton(seed, sp, age, depthCap = 4)
            assertTrue("枝段超63: ${sk.segments.size}", sk.segments.size <= 63)
            assertTrue("叶团超28: ${sk.leafTips.size}", sk.leafTips.size <= 28)
            assertTrue(sk.segments.all { it.r1 > 0f && it.y1 > -0.5f })
        }
    }

    @Test
    fun villageAgesAreMixedNotUniform() {
        val ages = (1..56).map { TreeGrowth.ageForSeed(it * 131, broad) }
        assertTrue(ages.min() < 15f && ages.max() > 60f)
    }
}
