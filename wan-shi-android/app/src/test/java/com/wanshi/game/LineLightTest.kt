package com.wanshi.game

import com.wanshi.game.render3d.GlobalIllumination
import com.wanshi.game.render3d.NightGlow
import com.wanshi.game.render3d.SkyWeather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** line-light 门禁: IBL 重建门/补光方向/日月影开关/发光桶/民居登记。 */
class LineLightTest {

    @Test
    fun iblNotRebuiltEveryFrameAtSameHour() {
        // 旧 bug: skyDelta 对 (-1,-1,-1) 算恒>0.03, IBL ~20Hz 销毁重建
        val p = GlobalIllumination.params(12f, 0)
        assertFalse(GlobalIllumination.iblNeedsRebuild(p.iblIntensity, p.skyColor, p))
        val p2 = GlobalIllumination.params(12.01f, 0)
        assertFalse(GlobalIllumination.iblNeedsRebuild(p.iblIntensity, p.skyColor, p2))
        // 黄昏天空色真变才重建
        val dusk = GlobalIllumination.params(18.5f, 0)
        assertTrue(GlobalIllumination.iblNeedsRebuild(p.iblIntensity, p.skyColor, dusk))
        assertTrue(GlobalIllumination.iblNeedsRebuild(-1f, floatArrayOf(-1f, -1f, -1f), p))
    }

    @Test
    fun fillComesFromOppositeSunSide() {
        val morning = GlobalIllumination.fillDirection(SkyWeather.sunDir(8f))
        val evening = GlobalIllumination.fillDirection(SkyWeather.sunDir(17f))
        // 补光行进方向 x 与太阳位置 x 同号 = 从对侧打来; 早晚翻侧
        assertTrue(morning[0] * SkyWeather.sunDir(8f)[0] > 0f)
        assertTrue(evening[0] * SkyWeather.sunDir(17f)[0] > 0f)
        assertTrue(morning[0] * evening[0] < 0f)
        val len = sqrt(morning.sumOf { (it * it).toDouble() })
        assertEquals(1.0, len, 0.01)
        assertTrue(morning[1] < 0f)
    }

    @Test
    fun shadowSwitchesFollowIntensityAndTier() {
        val noon = GlobalIllumination.params(12f, 0)
        val night = GlobalIllumination.params(0f, 0)
        assertTrue(GlobalIllumination.sunShadowOn(noon))
        assertFalse(GlobalIllumination.sunShadowOn(night))
        assertTrue(GlobalIllumination.moonShadowOn("ULTRA", night))
        assertTrue(GlobalIllumination.moonShadowOn("HIGH", night))
        assertFalse(GlobalIllumination.moonShadowOn("MEDIUM", night))
        assertFalse(GlobalIllumination.moonShadowOn("LOW", night))
        assertFalse(GlobalIllumination.moonShadowOn("ULTRA", noon))
    }

    @Test
    fun glowBucketQuarterHourAndWraps() {
        assertEquals(0, NightGlow.glowBucket(0f))
        assertEquals(0, NightGlow.glowBucket(0.24f))
        assertEquals(1, NightGlow.glowBucket(0.25f))
        assertEquals(80, NightGlow.glowBucket(20f))
        assertEquals(95, NightGlow.glowBucket(23.9f))
        assertEquals(0, NightGlow.glowBucket(24f))
        assertEquals(92, NightGlow.glowBucket(-1f))
    }

    @Test
    fun ssaoSpecIsSingleTruth() {
        // MEDIUM 表内 enabled, 控制器不再被 profile.ambientOcclusion 挡
        val med = GlobalIllumination.SSAO.first { it.tier == "MEDIUM" }
        assertTrue(med.enabled)
        assertFalse(GlobalIllumination.SSAO.first { it.tier == "LOW" }.enabled)
    }
}
