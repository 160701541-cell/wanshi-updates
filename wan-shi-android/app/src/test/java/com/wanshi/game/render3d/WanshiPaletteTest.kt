package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 施工线8 色板门禁：防灰黑回归、防糖果色、色板数量下限。 */
class WanshiPaletteTest {

    @Test fun srgbToLinearEndpoints() {
        assertEquals(0f, WanshiPalette.srgbToLinear(0f), 1e-6f)
        assertEquals(1f, WanshiPalette.srgbToLinear(1f), 1e-6f)
        // 中灰 sRGB 0.5 -> linear 约 0.214，旧代码直用 0.5 即发灰根因
        assertEquals(0.214f, WanshiPalette.srgbToLinear(0.5f), 0.005f)
    }

    @Test fun linearSrgbRoundtrip() {
        for (hex in WanshiPalette.ALL) {
            val back = WanshiPalette.srgbOf(WanshiPalette.linear(hex))
            assertEquals(((hex shr 16) and 0xFF) / 255f, back[0], 0.01f)
            assertEquals(((hex shr 8) and 0xFF) / 255f, back[1], 0.01f)
            assertEquals((hex and 0xFF) / 255f, back[2], 0.01f)
        }
    }

    @Test fun paletteHasEnoughColors() {
        assertTrue("色板太少: ${WanshiPalette.ALL.size}", WanshiPalette.ALL.size >= 40)
        assertEquals(WanshiPalette.ALL.size, WanshiPalette.ALL.toSet().size)
    }

    @Test fun noCandySaturation() {
        val accents = setOf(WanshiPalette.LANTERN, WanshiPalette.CINNABAR, WanshiPalette.VERMILION)
        for (hex in WanshiPalette.ALL) {
            if (hex in accents) continue
            assertTrue(
                "饱和度过高 ${hex.toString(16)}: ${WanshiPalette.saturation(hex)}",
                WanshiPalette.saturation(hex) <= 0.65f,
            )
        }
    }

    @Test fun mixIsLinearSpaceMidpoint() {
        // 色彩空间四处之 mix/shade：输入已线性，插值须在线性空间做；
        // 黑白中点线性 0.5（显示约 sRGB 0.735），sRGB 空间插值会得 0.214。
        val mid = WanshiPalette.mix(0x000000, 0xFFFFFF, 0.5f)
        for (c in mid) assertEquals(0.5f, c, 1e-6f)
        val sh = WanshiPalette.shade(0xFFFFFF, 0.92f)
        for (c in sh) assertEquals(0.92f, c, 1e-6f)
    }

    @Test fun shadeAndMixStayInRange() {
        for (hex in WanshiPalette.ALL) {
            for (c in WanshiPalette.shade(hex, 1.08f) + WanshiPalette.mix(hex, WanshiPalette.PAPER, 0.5f)) {
                assertTrue(c in 0f..1f)
            }
        }
    }
}
