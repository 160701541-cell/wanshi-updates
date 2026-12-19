package com.wanshi.game.cloth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClothingTierTest {

    private val tiers = listOf("贫寒", "温饱", "殷实", "富裕")

    @Test fun tiersAreMonotonicInMaterialAndForm() {
        // 同 seed 跨档：克重/粗糙/褪色/补丁单调降，袖口/光泽/滚边单调升，下摆单调降
        val ps = tiers.map { ClothingTier.profile(it, 42) }
        for (i in 0 until ps.size - 1) {
            assertTrue(ps[i].fabric.gsm > ps[i + 1].fabric.gsm)
            assertTrue(ps[i].roughness > ps[i + 1].roughness)
            assertTrue(ps[i].sheen < ps[i + 1].sheen)
            assertTrue(ps[i].cuffRadiusM < ps[i + 1].cuffRadiusM)
            assertTrue(ps[i].hemYM > ps[i + 1].hemYM)
            assertTrue(ps[i].fade > ps[i + 1].fade)
            assertTrue(ps[i].trimLevel < ps[i + 1].trimLevel)
            assertTrue(ps[i].patchCount >= ps[i + 1].patchCount)
        }
        assertEquals("窄袖", ClothParams.cuffClass(ps[0].cuffRadiusM))
        assertEquals("大袖", ClothParams.cuffClass(ps[3].cuffRadiusM))
    }

    @Test fun seedJitterNeverCrossesTier() {
        // 100 个 seed：贫寒永远粗麻+补丁≥2，富裕永远无补丁+金边
        for (seed in 0 until 100) {
            val poor = ClothingTier.profile("贫寒", seed * 7919)
            assertEquals("粗麻布", poor.fabric.name)
            assertTrue(poor.patchCount in 2..4)
            val rich = ClothingTier.profile("富裕", seed * 7919)
            assertEquals(0, rich.patchCount)
            assertEquals(3, rich.trimLevel)
            // 同人恒定
            assertEquals(poor, ClothingTier.profile("贫寒", seed * 7919))
        }
    }

    @Test fun robeKeepsHueButFadesForPoor() {
        val base = 0xFF7A6A4AL // 农夫褐
        val poor = ClothingTier.robeArgb(base, ClothingTier.profile("贫寒", 1))
        val rich = ClothingTier.robeArgb(base, ClothingTier.profile("富裕", 1))
        assertEquals(base, rich) // 富裕不褪色，原色
        assertTrue(poor != base)
        // 褪色=去饱和：贫寒版三通道极差更小
        fun spread(c: Long): Long {
            val ch = listOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
            return ch.max() - ch.min()
        }
        assertTrue(spread(poor) < spread(base))
        // 滚边：贫无边=衣色，富金线
        assertEquals(poor, ClothingTier.trimArgb(0xFF5A4E36, poor, ClothingTier.profile("贫寒", 1)))
        assertEquals(0xFFD8B878, ClothingTier.trimArgb(0xFF5A4E36, rich, ClothingTier.profile("富裕", 1)))
    }

    @Test fun unknownTierFallsBackToModest() {
        assertEquals(ClothingTier.Tier.MODEST, ClothingTier.profile("", 1).tier)
        assertEquals(ClothingTier.Tier.MODEST, ClothingTier.profile("未知", 1).tier)
    }
}
