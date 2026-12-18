package com.wanshi.game.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** HUD 点按闪退边界矩阵单测：异常隔离、NaN、狂点防抖。 */
class HudTapGuardTest {
    @Test fun safeTapSuccess() {
        var ran = false
        assertTrue(HudTapGuard.safeTap("跃") { ran = true })
        assertTrue(ran)
    }

    @Test fun safeTapIsolatesException() {
        val before = HudTapGuard.errorCount
        assertFalse(HudTapGuard.safeTap("修炼") { throw IllegalStateException("boom") })
        assertEquals(before + 1, HudTapGuard.errorCount)
        assertTrue(HudTapGuard.lastError!!.startsWith("修炼:IllegalStateException"))
    }

    @Test fun sanitizeFractionBoundaries() {
        assertEquals(0f, HudTapGuard.sanitizeFraction(Float.NaN), 0f)
        assertEquals(0f, HudTapGuard.sanitizeFraction(Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, HudTapGuard.sanitizeFraction(-0.5f), 0f)
        assertEquals(1f, HudTapGuard.sanitizeFraction(1.5f), 0f)
        assertEquals(0.5f, HudTapGuard.sanitizeFraction(0.5f), 0f)
    }

    @Test fun sanitizeDpBoundaries() {
        assertEquals(0f, HudTapGuard.sanitizeDp(Float.NaN), 0f)
        assertEquals(0f, HudTapGuard.sanitizeDp(-10f), 0f)
        assertEquals(44f, HudTapGuard.sanitizeDp(44f), 0f)
    }

    @Test fun debouncerBlocksRapidRepeat() {
        val d = HudTapGuard.Debouncer(300L)
        assertTrue(d.tryAcquire("攻击", 1000L))
        assertFalse(d.tryAcquire("攻击", 1100L))
        assertTrue(d.tryAcquire("互动", 1100L))
        assertTrue(d.tryAcquire("攻击", 1400L))
    }
}
