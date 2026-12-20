package com.wanshi.game.render3d

import com.wanshi.game.Weather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** plant-0022: 物候/天气/绝对天 -> 3D 植物参数, 确定性与边界。 */
class PlantFeedTest {

    @Test
    fun feedIsDeterministicAndMonthDrivesLeafFall() {
        val a = PlantFeed.of(10, 3600L, Weather.Kind.SUNNY)
        val b = PlantFeed.of(10, 3600L, Weather.Kind.SUNNY)
        assertEquals(a, b)
        // 暮秋 leafFall=0.8, 盛夏=0 (EcoBehavior 月表)
        assertTrue(a.leafFall > 0.7f)
        assertEquals(0f, PlantFeed.of(6, 3600L, Weather.Kind.SUNNY).leafFall, 0.001f)
        assertEquals(2, a.leafStage)
    }

    @Test
    fun deciduousLosesLeavesEvergreenKeeps() {
        val winter = PlantFeed.of(1, 0L, Weather.Kind.SNOW)
        assertTrue(PlantFeed.leafKeep(false, winter) <= 0.05f)
        assertTrue(PlantFeed.leafKeep(true, winter) > 0.85f)
        assertTrue(PlantFeed.leafRadiusScale(false, winter) < 0.2f)
        assertEquals(1f, PlantFeed.leafRadiusScale(true, winter), 0.001f)
    }

    @Test
    fun ageOffsetGrowsWithAbsoluteDayOnly() {
        assertEquals(0f, PlantFeed.of(6, 0L, Weather.Kind.SUNNY).ageOffsetYears, 0.001f)
        assertEquals(10f, PlantFeed.of(6, 3600L, Weather.Kind.SUNNY).ageOffsetYears, 0.001f)
        // 负天不倒退
        assertEquals(0f, PlantFeed.of(6, -720L, Weather.Kind.SUNNY).ageOffsetYears, 0.001f)
    }

    @Test
    fun rainAndWindScaleWithinCaps() {
        val rain = PlantFeed.of(6, 0L, Weather.Kind.RAIN)
        val calm = PlantFeed.of(6, 0L, Weather.Kind.FOG)
        assertEquals(1f, rain.rain01, 0.001f)
        assertTrue(PlantFeed.leafShade(rain) < PlantFeed.leafShade(calm))
        assertTrue(PlantFeed.windAmpM(rain) > PlantFeed.windAmpM(calm))
        for (bucket in 0..3) for (t in 0..40) {
            val (dx, dz) = PlantFeed.windOffset(bucket, t * 0.37f, rain)
            assertTrue(kotlin.math.abs(dx) <= 0.15f)
            assertTrue(kotlin.math.abs(dz) <= 0.15f)
        }
        assertTrue(rain.windLean in 0f..0.06f)
    }

    @Test
    fun skeletonLeafTipsFollowFeedNotJustSeason() {
        val summer = PlantFeed.of(6, 0L, Weather.Kind.SUNNY)
        val lateAutumn = PlantFeed.of(10, 0L, Weather.Kind.SUNNY)
        val full = TreeGrowth.skeleton(9, VegetationGen.Species.BROADLEAF, 40f,
            season = VegetationGen.Season.AUTUMN, feed = summer)
        val fallen = TreeGrowth.skeleton(9, VegetationGen.Species.BROADLEAF, 40f,
            season = VegetationGen.Season.AUTUMN, feed = lateAutumn)
        assertTrue("leafFall 应减叶团: ${fallen.leafTips.size}/${full.leafTips.size}",
            fallen.leafTips.size < full.leafTips.size)
        // 同 feed 同 seed 恒定
        val again = TreeGrowth.skeleton(9, VegetationGen.Species.BROADLEAF, 40f,
            season = VegetationGen.Season.AUTUMN, feed = lateAutumn)
        assertEquals(fallen.segments, again.segments)
        assertEquals(fallen.leafTips.size, again.leafTips.size)
    }
}
