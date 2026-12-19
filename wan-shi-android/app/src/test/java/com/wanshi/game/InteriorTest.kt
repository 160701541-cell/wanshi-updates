package com.wanshi.game

import com.wanshi.game.render3d.Interior
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class InteriorTest {
    private val s = Interior.HouseSpec(0f, 0f, 0f, 9.0f, 5.8f, 3.0f, 2)

    @Test fun doorwayPassesWhenOpenBlocksWhenClosed() {
        // 门洞正前方往里走: 门开放行进屋, 门关被挡在墙外
        val (ox, oz) = Interior.collide(s, 0f, 2.9f, doorIsOpen = true)
        assertEquals(2.9f, oz, 0.01f)
        val (_, cz) = Interior.collide(s, 0f, 2.9f, doorIsOpen = false)
        assertTrue("关门应挡在南墙外", cz > 2.9f)
    }

    @Test fun wallBlocksSideEntry() {
        val (x, _) = Interior.collide(s, 4.5f, 0f, doorIsOpen = true)
        assertTrue("侧墙不可穿", x > 4.5f)
    }

    @Test fun insideDetectionAndRoofFade() {
        assertTrue(Interior.isInside(s, 0f, 0f))
        assertFalse(Interior.isInside(s, 0f, 6f))
        assertTrue(Interior.renderMode(s, 0f, 0f).roofAlpha < 0.5f)
        assertEquals(1f, Interior.renderMode(s, 0f, 6f).roofAlpha, 0.001f)
    }

    @Test fun doorAutoOpensWithHysteresis() {
        assertTrue(Interior.doorOpen(s, 0f, 4.0f, wasOpen = false))
        assertFalse(Interior.doorOpen(s, 0f, 8f, wasOpen = false))
        assertTrue(Interior.doorOpen(s, 0f, 5.2f, wasOpen = true))
    }

    @Test fun furnitureScalesWithWealthAndClearsDoorway() {
        val poor = Interior.furniture(s.copy(wealth = 0))
        val rich = Interior.furniture(s.copy(wealth = 3, w = 10.8f, d = 7.0f))
        assertTrue(rich.size > poor.size)
        for (f in rich) assertFalse("家具堵门洞: ${f.kind}",
            abs(f.lx) < 0.9f && f.lz > 0.5f)
    }

    @Test fun rotatedHouseLocalRoundTrip() {
        val r = s.copy(cx = 10f, cz = -5f, yaw = 3.14159f)
        val (wx, wz) = Interior.toWorld(r, 1f, 2f)
        val (lx, lz) = Interior.toLocal(r, wx, wz)
        assertEquals(1f, lx, 0.01f); assertEquals(2f, lz, 0.01f)
        assertTrue(Interior.isInside(r, 10f, -5f))
    }
}
