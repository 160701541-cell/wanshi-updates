package com.wanshi.game

import com.wanshi.game.render3d.NightLighting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 夜幕光照底限: 真机 21-23 时全黑剪影回归门。 */
class NightLightingTest {

    @Test
    fun nightHasMoonAmbientFloorAndLanterns() {
        for (h in listOf(19, 20, 21, 22, 23, 0, 2, 4)) {
            val p = NightLighting.params(h)
            assertTrue("hour $h moon", p.moonIntensity >= 10000f)
            assertTrue("hour $h ambient floor", p.ambientIntensity >= 30000f)
            assertTrue("hour $h lanterns on", p.lanternIntensity > 0f)
            assertTrue("hour $h sky not dead black", p.skyB > 0.2f)
            assertEquals("hour $h sun off", 0f, p.sunIntensity, 0.01f)
        }
    }

    @Test
    fun dayKeepsSunAndLanternsOff() {
        val p = NightLighting.params(12)
        assertTrue(p.sunIntensity >= 50000f)
        assertEquals(0f, p.lanternIntensity, 0.01f)
        assertEquals(0f, p.moonIntensity, 0.01f)
    }

    @Test
    fun lanternPositionsCoverStreetAndMarket() {
        assertEquals(8, NightLighting.streetLanterns.size)
        assertEquals(4, NightLighting.marketLanterns.size)
        assertTrue(NightLighting.streetLanterns.all { it[1] in 2.5f..3.5f })
    }
}
