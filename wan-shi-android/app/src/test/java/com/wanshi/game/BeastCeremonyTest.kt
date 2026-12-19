package com.wanshi.game

import com.wanshi.game.cloth.CeremonyColors
import com.wanshi.game.render3d.VillageMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix-1404: 礼服色唯一口径 + 妖兽真3D分部件网格契约。 */
class BeastCeremonyTest {

    @Test fun ceremonyColorsUnifiedAcrossRenderers() {
        assertEquals(0xFFB03A2EL, CeremonyColors.robeArgb("婚嫁"))
        assertEquals(0xFFD8B878L, CeremonyColors.trimArgb("婚嫁"))
        assertEquals(0xFFE8E4DAL, CeremonyColors.robeArgb("送葬"))
        assertEquals(0xFF8A8378L, CeremonyColors.trimArgb("送葬"))
        // 添丁/日常不豁免, 走 ClothingTier 分档
        assertNull(CeremonyColors.robeArgb("添丁"))
        assertNull(CeremonyColors.trimArgb(""))
        assertNull(CeremonyColors.robeArgb(null))
    }

    @Test fun beastPartsPerSpeciesWithAuraLast() {
        // 部件数: 躯干+头+四肢+环=7 / 鹰躯+双翼+环=4 / 蛇五节+环=6
        // 化形躯+双臂+双腿+环=6 / 未知物种通用四足不隐形=7
        val cases = mapOf(
            "wolf" to 7, "fox" to 7, "ape" to 7, "turtle" to 7,
            "eagle" to 4, "snake" to 6, "unknown-beast" to 7)
        for ((herd, want) in cases) {
            val parts = VillageMesh.buildBeastParts(
                herd, "兽形", 1f, 0xFF7FB069L, 0.5f)
            assertEquals(herd, want, parts.glbs.size)
            assertEquals(herd, parts.glbs.size, parts.pivots.size)
            assertTrue(herd, parts.glbs.all { it.size > 100 })
            // 灵光环恒最后一部件 (轴4), 控制器据此不投阴影/贴地脉冲
            assertEquals(4f, parts.pivots.last()[6], 0.001f)
        }
        val humanoid = VillageMesh.buildBeastParts(
            "fox", "化形", 1.2f, 0xFF7FB069L, 0.9f)
        assertEquals(6, humanoid.glbs.size)
    }

    @Test fun beastScaleClampedAtRealmExtremes() {
        // 极小/极大 scale 不崩、部件齐全 (网格内钳 0.35..2.6)
        for (s in listOf(0f, 0.1f, 5f, 100f)) {
            val parts = VillageMesh.buildBeastParts(
                "wolf", "兽形", s, 0xFF7FB069L, 1f, withJuvenile = true)
            assertEquals(7, parts.glbs.size)
        }
    }
}
