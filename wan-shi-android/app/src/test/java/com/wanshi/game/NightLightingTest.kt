package com.wanshi.game

import com.wanshi.game.render3d.NightLighting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 昼夜曝光预算门: 防夜里全黑, 更防矫枉过正爆白
 * (真机: 夜里地面白茫茫 / 19 时全白 / 雪天过曝)。
 * 口径: effectiveLux = (太阳+月光+环境+灯笼地面照度) * 曝光增益,
 * 正午晴天 = 100000 为基准。
 */
class NightLightingTest {

    @Test
    fun nightReadableButNotWhiteout() {
        val noon = NightLighting.effectiveLux(NightLighting.params(12))
        for (h in listOf(20, 21, 22, 23, 0, 2, 4)) {
            val p = NightLighting.params(h)
            val eff = NightLighting.effectiveLux(p)
            assertTrue("hour $h moon on", p.moonIntensity >= 1000f)
            assertTrue("hour $h ambient readable", p.ambientIntensity in 1500f..4000f)
            assertTrue("hour $h lantern sane cd", p.lanternIntensity in 5000f..20000f)
            assertTrue("hour $h sky not dead black", p.skyB > 0.1f)
            assertEquals("hour $h sun off", 0f, p.sunIntensity, 0.01f)
            // 夜里有效照度: 白天 8%..30% (可读月夜, 不是白天更不是爆白)
            assertTrue("hour $h eff $eff vs noon $noon",
                eff in noon * 0.08f..noon * 0.30f)
            assertTrue("hour $h exposure gain capped",
                NightLighting.exposureGain(p) <= 4f)
        }
    }

    @Test
    fun dusk19IsNotFullNightWhiteout() {
        val noon = NightLighting.effectiveLux(NightLighting.params(12))
        val p19 = NightLighting.params(19)
        val eff19 = NightLighting.effectiveLux(p19)
        assertTrue("19h not night档", !p19.isNight)
        assertTrue("19h eff $eff19 < 35% noon", eff19 < noon * 0.35f)
        assertTrue("19h lantern not full blast", p19.lanternIntensity <= 10000f)
        // 黄昏渐暗单调: 17 > 18 > 19 >= 夜
        val e17 = NightLighting.effectiveLux(NightLighting.params(17))
        val e18 = NightLighting.effectiveLux(NightLighting.params(18))
        val e21 = NightLighting.effectiveLux(NightLighting.params(21))
        assertTrue("dusk gradient $e17>$e18>$eff19>=$e21",
            e17 > e18 && e18 > eff19 && eff19 >= e21 * 0.9f)
    }

    @Test
    fun snowDimsAmbientAndExposure() {
        // 雪天(3): 环境光与 ISO 同步压, 不只压太阳
        val clearDay = NightLighting.params(12, 0)
        val snowDay = NightLighting.params(12, 3)
        assertTrue(snowDay.ambientIntensity <= clearDay.ambientIntensity * 0.6f)
        assertTrue(snowDay.iso <= clearDay.iso * 0.7f)
        val clearNight = NightLighting.effectiveLux(NightLighting.params(22, 0))
        val snowNight = NightLighting.effectiveLux(NightLighting.params(22, 3))
        assertTrue("snow night $snowNight < clear night $clearNight",
            snowNight < clearNight)
    }

    @Test
    fun dayKeepsSunAndLanternsOff() {
        val p = NightLighting.params(12)
        assertTrue(p.sunIntensity >= 50000f)
        assertEquals(0f, p.lanternIntensity, 0.01f)
        assertEquals(0f, p.moonIntensity, 0.01f)
    }

    @Test
    fun glowSourcesRegisteredWithVillageGeometry() {
        // L18: 民居窗光/灶火 + 摊/店/街灯全部随几何登记进 glowSources
        // (L17 已删硬编码三表并登记公共 34 盏, 本测守登记不回退)。
        // L17 种子村仿真 82 源 (LANTERN 56/WINDOW 15/HEARTH 11), 守下限与同位点。
        val parts = com.wanshi.game.render3d.VillageMesh.buildVillageParts(42, winter = false)
        val src = parts.glowSources
        assertTrue("sources=${src.size}", src.size >= 60)
        assertTrue(src.any { it.kind == com.wanshi.game.render3d.NightGlow.GlowKind.WINDOW })
        assertTrue(src.any { it.kind == com.wanshi.game.render3d.NightGlow.GlowKind.HEARTH })
        assertEquals(src.size, src.map { it.id }.toSet().size)
        // 街灯球心与几何同位 (i*17, 3.02, -5.98), 种子版 8 杆全登
        assertTrue(src.any { it.x == 17f && it.y == 3.02f && it.z == -5.98f })
        assertEquals(8, src.count { it.y == 3.02f && it.z == -5.98f })
        // 集市摊灯棚角球心 + 店面双灯球心 (旧硬编码表错位 1.45-3.7m)
        assertTrue(src.any { it.x == 29.3f && it.y == 2.18f && it.z == -8.2f })
        assertTrue(src.any {
            kotlin.math.abs(it.x + 66.35f) < 0.01f && it.y == 2.36f && it.z == -9.65f })
    }

    @Test
    fun lanternIntensityOnAtNightOffAtNoon() {
        // L17: 灯位登记改 VillageMesh 同源生成, 三表已删, 此处只守强度口径。
        assertTrue(NightLighting.params(20).lanternIntensity > 0f)
        assertTrue(NightLighting.params(0).lanternIntensity > 0f)
        assertEquals(0f, NightLighting.params(12).lanternIntensity, 0.01f)
    }
}
