package com.wanshi.game.cloth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClothParamsTest {
    @Test fun presetsMatchV2Manifest() {
        assertEquals(4, ClothParams.presets.size)
        assertEquals(29, ClothParams.JOINTS)
        assertEquals(12.0, ClothParams.LAPEL_OVERLAP_MM, 0.001)
        assertTrue(ClothParams.presets.all { it.stitchCount in 800..1200 })
        assertTrue(ClothParams.presets.all { it.weightKg in 0.15..0.80 })
    }
    @Test fun cuffClasses() {
        assertEquals("窄袖", ClothParams.cuffClass(0.078))
        assertEquals("中袖", ClothParams.cuffClass(0.118))
        assertEquals("大袖", ClothParams.cuffClass(0.160))
    }
    @Test fun notWiredYetHonest() {
        // 未接线必须明说；接线进包并真机判定后才允许改此断言
        assertFalse(ClothParams.WIRED_INTO_GAME)
    }
}
