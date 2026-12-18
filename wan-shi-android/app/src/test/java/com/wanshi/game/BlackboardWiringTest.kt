package com.wanshi.game

import com.wanshi.game.blackboard.BlackboardWiring
import com.wanshi.game.blackboard.PlaceKind
import com.wanshi.game.render3d.GlobalIllumination
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

/** 黑板接线+画面边界门禁：仰望沉地/曝光带宽/天气渐变/批0/修炼/物品价。 */
class BlackboardWiringTest {
    @Test fun camClampAtLeast035() {
        assertEquals(0.35, BlackboardWiring.clampCamY(0.07, 0f), 1e-9)
        assertEquals(2.35, BlackboardWiring.clampCamY(0.07, 2f), 1e-9)
        assertEquals(3.0, BlackboardWiring.clampCamY(3.0, 0f), 1e-9)
    }
    @Test fun exposureBand10Continuous() {
        // 黄昏逐5游戏分钟(太阳高度约1.25°)ΔEV<0.35,天不一下子黑
        var prev = BlackboardWiring.exposureEv(-15.0)
        var alt = -13.75
        while (alt <= 30.0) {
            val ev = BlackboardWiring.exposureEv(alt)
            assertTrue("ΔEV at $alt", abs(ev - prev) < 0.35)
            assertTrue(ev in 4.0..16.5)
            prev = ev; alt += 1.25
        }
        assertEquals(10.0, BlackboardWiring.EXPOSURE_BAND_DEG, 0.0)
        // GI光圈/ISO昼夜连续:相邻5分钟变化有界
        var p0 = GlobalIllumination.params(17f, 0)
        for (m in 1..120) {
            val p = GlobalIllumination.params(17f + m * 5f / 60f, 0)
            assertTrue(abs(p.iso - p0.iso) < 8f)
            assertTrue(abs(p.aperture - p0.aperture) < 0.6f)
            p0 = p
        }
    }
    @Test fun weatherBlend15Sec() {
        val b = BlackboardWiring.WeatherBlend(0, 0, 0f) // 晴
        b.retarget(4, 10f) // ->雾
        assertEquals(0f, b.factor(10f), 0.001f)
        assertEquals(0.5f, b.factor(10.75f), 0.01f)
        assertEquals(1f, b.factor(11.5f), 0.001f)
        assertEquals(1.5f, BlackboardWiring.WEATHER_BLEND_SEC, 0f)
        // 雾密度渐变单调增,无跳变
        assertTrue(b.fogDensity(10f) < b.fogDensity(10.75f))
        assertTrue(b.fogDensity(10.75f) < b.fogDensity(11.5f))
        assertTrue(b.sunDim(11.5f) > b.sunDim(10f))
    }
    @Test fun batchZeroAlarmOnlyWhenLoadedPresented() {
        assertTrue(BlackboardWiring.batchZeroAlarm(0, true, true))
        assertFalse(BlackboardWiring.batchZeroAlarm(0, false, true))
        assertFalse(BlackboardWiring.batchZeroAlarm(0, true, false))
        assertFalse(BlackboardWiring.batchZeroAlarm(50, true, true))
    }
    @Test fun cultivatePlaceGateWired() {
        assertEquals(PlaceKind.MARKET, BlackboardWiring.placeKind("集市"))
        assertFalse(BlackboardWiring.cultivateVerdict("柳溪镇", 0f, false, 0, 100).allowed)
        assertTrue(BlackboardWiring.cultivateVerdict("山林空地", 0f, false, 0, 100).allowed)
    }
    @Test fun itemPriceLineDisplayEqualsDeal() {
        val line = BlackboardWiring.itemDetailLine("馒头")
        assertNotNull(line); assertTrue(line!!.contains("买3文")); assertTrue(line.contains("显示价=成交价"))
        assertTrue(BlackboardWiring.itemDetailLine("木材")!!.contains("不可直接使用"))
        assertNull(BlackboardWiring.itemDetailLine("不存在的物品xyz"))
        assertEquals("参考价 9 两", BlackboardWiring.shopPriceLine("不存在的物品xyz", "参考价 9 两"))
    }
    @Test fun nightBudgetAndSkyTier() {
        assertEquals(12, BlackboardWiring.nightLightBudget("ULTRA"))
        assertEquals(8, BlackboardWiring.nightLightBudget("MEDIUM"))
        assertEquals(4, BlackboardWiring.nightLightBudget("LOW"))
        assertEquals(3, BlackboardWiring.skyTier("ULTRA"))
        assertEquals(Weather.Kind.FOG, BlackboardWiring.weatherKind(99))
    }
}
