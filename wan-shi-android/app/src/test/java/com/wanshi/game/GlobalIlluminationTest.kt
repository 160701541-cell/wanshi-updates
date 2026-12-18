package com.wanshi.game

import com.wanshi.game.render3d.GlobalIllumination
import com.wanshi.game.render3d.SkyWeather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 光照线门禁: GI/IBL/SSAO/阴影分档 + 昼夜连续渐变 (防天突然黑/爆白)。 */
class GlobalIlluminationTest {

    @Test
    fun validateAllPasses() {
        val v = GlobalIllumination.validateAll()
        assertTrue("GI violations: ${v.take(5)}", v.isEmpty())
    }

    @Test
    fun duskIsContinuousNotHourlyJump() {
        // 17:00->20:00 每游戏分钟 eff 相对变化 <6% (旧整点跳档在此必红)
        var prev = GlobalIllumination.params(17f, 0)
        for (m in 1..180) {
            val p = GlobalIllumination.params(17f + m / 60f, 0)
            val rel = abs(p.effectiveLux - prev.effectiveLux) / prev.effectiveLux.coerceAtLeast(1f)
            assertTrue("dusk jump at +${m}min rel=$rel", rel < 0.06f)
            prev = p
        }
    }

    @Test
    fun skyColorsContinuous() {
        var prev = SkyWeather.sky(16f, 0)
        for (m in 1..240) {
            val s = SkyWeather.sky(16f + m / 60f, 0)
            for (i in 0..2) {
                assertTrue("zenith jump +${m}min", abs(s.zenith[i] - prev.zenith[i]) < 0.02f)
                assertTrue("horizon jump +${m}min", abs(s.horizon[i] - prev.horizon[i]) < 0.02f)
            }
            prev = s
        }
        // 锚点色与旧三档一致: 正午天顶/深夜天顶不变
        assertEquals(0.22f, SkyWeather.sky(12f, 0).zenith[0], 0.001f)
        assertEquals(0.03f, SkyWeather.sky(22f, 0).zenith[0], 0.001f)
    }

    @Test
    fun iblAndSsaoAndShadowSpecsSane() {
        val noon = GlobalIllumination.params(12f, 0)
        assertTrue("IBL carries ambient", noon.iblIntensity > noon.fillIntensity * 2f)
        assertEquals(12, noon.iblSh.size)
        assertTrue(GlobalIllumination.SSAO.first { it.tier == "ULTRA" }.enabled)
        for (tier in listOf("LOW", "MEDIUM", "HIGH", "ULTRA")) {
            val s = GlobalIllumination.shadowSpec(tier)
            assertEquals(s.cascades - 1, s.splitFractions.size)
        }
    }
}
