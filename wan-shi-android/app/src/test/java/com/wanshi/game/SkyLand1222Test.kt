package com.wanshi.game

import com.wanshi.game.render3d.BlackboardSky
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 天空线1222: 真日期驱动太阳赤纬/月相 + 重建步长细化回归门。 */
class SkyLand1222Test {

    @Test
    fun sunElevationDiffersSummerVsWinterNoon() {
        // 夏至(172)正午太阳高度 > 冬至(355)正午: 真日期接线后全年不再同一日出
        val summer = BlackboardSky.sunPosition(12.0, 172).first
        val winter = BlackboardSky.sunPosition(12.0, 355).first
        assertTrue("夏至正午应高于冬至: $summer vs $winter", summer > winter + 20.0)
    }

    @Test
    fun moonIlluminationinationFollowsAbsoluteDay() {
        // 相隔半个朔望月(~14.77天)月亮照亮率应明显不同: 月相随存档日期走
        val a = BlackboardSky.celestial(22.0, 100, 0L).moonIllumination
        val b = BlackboardSky.celestial(22.0, 100, 15L).moonIllumination
        assertTrue("月相半月应翻转: $a vs $b", kotlin.math.abs(a - b) > 0.5)
    }

    @Test
    fun skyKeyStepsEveryThreeGameMinutesAndByDay() {
        val k0 = BlackboardSky.skyStateKey(12.0, Weather.Kind.SUNNY, 0L)
        // 3游戏分钟(0.05h)即换键: 太阳不再12分钟跳一格
        assertNotEquals(k0, BlackboardSky.skyStateKey(12.06, Weather.Kind.SUNNY, 0L))
        // 跨日换键: 月相日变触发重建
        assertNotEquals(k0, BlackboardSky.skyStateKey(12.0, Weather.Kind.SUNNY, 1L))
        // 天气变换键
        assertNotEquals(k0, BlackboardSky.skyStateKey(12.0, Weather.Kind.RAIN, 0L))
    }

    @Test
    fun buildSkyProducesGeometryAllWeather() {
        // 五种天气真几何非空(天穹+日月星/云/降水), 雨雪必有降水资产
        for (kind in Weather.Kind.values()) {
            val assets = BlackboardSky.buildSky(12.0, 172, 100L, kind, 2)
            assertTrue("$kind 天穹几何为空", assets.opaque.isNotEmpty() && assets.triangles > 100)
            assertTrue("$kind 云几何为空", assets.clouds.isNotEmpty())
            if (kind == Weather.Kind.RAIN || kind == Weather.Kind.SNOW) {
                assertTrue("$kind 降水资产为空", assets.precip != null)
            }
        }
        // 夜里星空几何仍在(星点并入opaque)
        val night = BlackboardSky.buildSky(23.0, 172, 100L, Weather.Kind.SUNNY, 2)
        assertTrue(night.triangles > 100)
    }
}
