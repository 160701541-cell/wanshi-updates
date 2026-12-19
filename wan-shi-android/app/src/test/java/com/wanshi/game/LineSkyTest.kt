package com.wanshi.game

import com.wanshi.game.render3d.BlackboardSky
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 天空线: 日内天气演化 + 云漂移无跳变回归门。 */
class LineSkyTest {

    private fun level(k: Weather.Kind) = when (k) {
        Weather.Kind.SUNNY -> 0; Weather.Kind.CLOUDY -> 1; else -> 2
    }

    @Test
    fun intraDayDeterministicAndBlockZeroIsDaily() {
        for (month in 1..12) for (day in 1..30 step 7) {
            assertEquals(
                Weather.of(3, month, day, "青河县"),
                Weather.intraDay(3, month, day, "青河县", 2))
            assertEquals(
                Weather.intraDay(3, month, day, "青河县", 14),
                Weather.intraDay(3, month, day, "青河县", 14))
        }
    }

    @Test
    fun intraDayNeverJumpsMoreThanOneStepPerBlock() {
        // 隐患式演化: 晴不能直接变雨雪, 必须先经阴天块(玩家可预判)
        for (month in 1..12) for (day in 1..30) {
            var prev = Weather.intraDay(5, month, day, "青河县", 0)
            for (hour in intArrayOf(6, 12, 18)) {
                val cur = Weather.intraDay(5, month, day, "青河县", hour)
                assertTrue("$month/$day $hour: $prev->$cur 跳变过大",
                    abs(level(cur) - level(prev)) <= 1)
                prev = cur
            }
        }
    }

    @Test
    fun intraDaySummerNeverSnowsWinterPrecipIsSnow() {
        for (day in 1..30) for (hour in 0..23 step 3) {
            assertTrue(Weather.intraDay(5, 7, day, "青河县", hour) != Weather.Kind.SNOW)
            // 冬季演化块(hour>=6)降水必为雪; 凌晨块=日口径基线含5%冻雨(既有Weather.of)
            if (hour >= 6) assertTrue(Weather.intraDay(5, 1, day, "青河县", hour) != Weather.Kind.RAIN)
        }
    }

    @Test
    fun intraDayActuallyEvolvesSomeDays() {
        var changed = 0
        for (month in 1..12) for (day in 1..30) {
            val kinds = intArrayOf(0, 6, 12, 18)
                .map { Weather.intraDay(5, month, day, "青河县", it) }.toSet()
            if (kinds.size > 1) changed++
        }
        assertTrue("日内演化应真实发生(非全天钉死): changed=$changed/360", changed > 60)
    }

    @Test
    fun cloudSwayContinuousAndBounded() {
        for (wind in floatArrayOf(0.5f, 1.2f, 2.0f, 3.4f)) {
            var t = 0f
            var prev = BlackboardSky.cloudSway(t, wind)
            while (t < 2000f) {
                t += 0.05f
                val cur = BlackboardSky.cloudSway(t, wind)
                assertTrue("云跳变: $prev->$cur wind=$wind",
                    abs(cur - prev) <= wind * 0.05f + 0.001f)
                assertTrue(cur in -120f..120f)
                prev = cur
            }
        }
    }
}
