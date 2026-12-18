package com.wanshi.game

import com.wanshi.game.render3d.GaitPose
import com.wanshi.game.render3d.SkyWeather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 天空日月星云 + 天气可见 + 步态侧摆回归门。 */
class SkyWeatherTest {

    @Test
    fun sunMovesEastToWestAndMoonAtNight() {
        assertTrue(SkyWeather.sunDir(7f)[0] > 0.5f)   // 早晨在东
        assertTrue(SkyWeather.sunDir(17f)[0] < -0.5f) // 傍晚在西
        assertTrue(SkyWeather.sunDir(12f)[1] > 0.7f)  // 正午高悬
        assertTrue(SkyWeather.moonDir(22f)[1] > 0.15f)
    }

    @Test
    fun skyGradientAndStarsOnlyClearNight() {
        val noon = SkyWeather.sky(12f, 0)
        assertTrue(noon.sunVisible); assertFalse(noon.starsVisible)
        // 天顶深蓝、地平线泛白: 蓝-红差天顶更大且天顶更暗 (绝对蓝分量地平线反而更高)
        assertTrue(noon.zenith[2] - noon.zenith[0] > noon.horizon[2] - noon.horizon[0])
        assertTrue(noon.zenith.sum() < noon.horizon.sum())
        val night = SkyWeather.sky(22f, 0)
        assertTrue(night.moonVisible); assertTrue(night.starsVisible)
        assertFalse(SkyWeather.sky(22f, 2).starsVisible) // 雨夜无星
        val dusk = SkyWeather.sky(18f, 0)
        assertTrue(dusk.horizon[0] > 0.8f) // 晚霞橙红地平线
    }

    @Test
    fun weatherDimsSunAndPrecipitates() {
        assertTrue(SkyWeather.sky(12f, 2).sunDim < SkyWeather.sky(12f, 0).sunDim)
        assertTrue(SkyWeather.sky(12f, 2).cloudCover > SkyWeather.sky(12f, 0).cloudCover)
        assertTrue(SkyWeather.precipSpeed(2) > 10f)  // 雨
        assertTrue(SkyWeather.precipSpeed(3) in 1f..4f) // 雪慢飘
        assertEquals(0f, SkyWeather.precipSpeed(0), 0.01f)
    }

    @Test
    fun gaitHasSwayAndTwistNotZombie() {
        var maxSway = 0f; var maxTwist = 0f
        for (i in 0 until 40) {
            val sw = GaitPose.swing(i * 0.1f, 2.5f, 3)
            maxSway = maxOf(maxSway, abs(sw.sway))
            maxTwist = maxOf(maxTwist, abs(sw.twist))
        }
        assertTrue("sway $maxSway", maxSway > 0.03f)
        assertTrue("twist $maxTwist", maxTwist > 0.05f)
    }

    @Test
    fun actionLibraryPosesDistinct() {
        val attack = GaitPose.actionPose(1, 0.1f, 1)!!
        val meditate = GaitPose.actionPose(2, 0.1f, 1)!!
        val rest = GaitPose.actionPose(3, 0.1f, 1)!!
        val hurt = GaitPose.actionPose(6, 0.1f, 1)!!
        assertTrue(meditate.rootY < -0.4f)       // 打坐坐下
        assertTrue(rest.rootPitch < -0.3f)       // 躺坐后仰
        assertTrue(hurt.rootPitch < -1.2f)       // 倒地躺平
        assertTrue(GaitPose.actionPose(0, 0.1f, 1) == null) // 行走走步态
        assertTrue(attack.armR != meditate.armR)
    }
}
