package com.wanshi.game.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** HUD Token 校验：亮/暗场景文字可读、血条状态、短提示淡出范围、触控下限。 */
class HudTokensTest {

    /** 夜景：近黑的场景底。 */
    private val nightScene = 0xFF070B10L
    /** 亮场景：雪地/正午的近白底。 */
    private val snowScene = 0xFFD9DEE3L

    private fun panelOver(scene: Long): Long = HudTokens.compositeOver(HudTokens.PANEL, scene)

    @Test
    fun mainAndSubTextReadableOnNightAndSnow() {
        for (scene in listOf(nightScene, snowScene)) {
            val bg = panelOver(scene)
            assertTrue("主文字对比度不足: ${HudTokens.contrast(HudTokens.TEXT_MAIN, bg)}",
                HudTokens.contrast(HudTokens.TEXT_MAIN, bg) >= 4.5)
            assertTrue("次文字对比度不足",
                HudTokens.contrast(HudTokens.TEXT_SUB, bg) >= 4.5)
        }
    }

    @Test
    fun weakTextStillMeetsThreeToOneOnSnow() {
        // 规格原值 #8A8377 在雪地上不足 3:1，提亮后必须达标，且不得比次文字更亮。
        val bg = panelOver(snowScene)
        val c = HudTokens.contrast(HudTokens.TEXT_WEAK, bg)
        assertTrue("弱文字雪地对比度 $c < 3.0", c >= 3.0)
        assertTrue(HudTokens.luminance(HudTokens.TEXT_WEAK) < HudTokens.luminance(HudTokens.TEXT_SUB))
    }

    @Test
    fun bubbleTextReadableOnSnowWithoutBacking() {
        // 气泡 82% 深底，即使贴着雪地也要读得清。
        val bg = HudTokens.compositeOver(HudTokens.BUBBLE_BG, snowScene)
        assertTrue(HudTokens.contrast(HudTokens.TEXT_BUBBLE, bg) >= 4.5)
    }

    @Test
    fun disabledTextIsDimmerThanWeakText() {
        val bg = HudTokens.compositeOver(HudTokens.DISABLED_FILL, nightScene)
        assertTrue(HudTokens.luminance(HudTokens.TEXT_DISABLED) < HudTokens.luminance(HudTokens.TEXT_WEAK))
        assertTrue("禁用文字仍需勉强可辨", HudTokens.contrast(HudTokens.TEXT_DISABLED, bg) >= 2.0)
    }

    @Test
    fun hpFillVisibleAgainstSlotAndBuffer() {
        assertTrue(HudTokens.contrast(HudTokens.HP_A, HudTokens.INK_SLOT) >= 3.0)
        assertTrue(HudTokens.contrast(HudTokens.HP_B, HudTokens.INK_SLOT) >= 1.5)
        // 缓冲层必须与朱砂填充明显不同，才能看出"刚扣掉的那一段"。
        assertTrue(HudTokens.contrast(HudTokens.HP_BUFFER, HudTokens.HP_A) >= 2.0)
        assertTrue(HudTokens.contrast(HudTokens.STAMINA_A, HudTokens.INK_SLOT) >= 3.0)
    }

    @Test
    fun hpStateThresholds() {
        assertEquals(HudTokens.HpState.LOW, HudTokens.hpState(0.24f))
        assertEquals(HudTokens.HpState.LOW, HudTokens.hpState(0f))
        assertEquals(HudTokens.HpState.MID, HudTokens.hpState(0.25f))
        assertEquals(HudTokens.HpState.MID, HudTokens.hpState(0.49f))
        assertEquals(HudTokens.HpState.NORMAL, HudTokens.hpState(0.5f))
        assertEquals(HudTokens.HpState.NORMAL, HudTokens.hpState(1f))
    }

    @Test
    fun onlyShortHintsFadeOut() {
        assertTrue(HudTokens.isTransientHint("还在半空，落地再跃"))
        assertTrue(HudTokens.isTransientHint("稍候"))
        // 需要读完的结果必须常驻。
        assertFalse(HudTokens.isTransientHint(""))
        assertFalse(HudTokens.isTransientHint("先点选一个人再攻击。"))
        assertFalse(HudTokens.isTransientHint("离林婶太远（12步），走近再搭话。"))
    }

    @Test
    fun entryControlsKeepTouchMinimum() {
        // 规格里的 30dp 菜单键只作视觉尺寸，可点区域仍是 44dp。
        assertTrue(HudTokens.MIN_HIT_DP >= 44f)
        assertTrue(HudTokens.MENU_VISUAL_DP < HudTokens.MIN_HIT_DP)
        assertTrue(HudTokens.MINIMAP_DP >= 60f)
        assertEquals(HudLayoutV2.MINIMAP_DP, HudTokens.MINIMAP_DP)
        assertTrue(HudTokens.PRESS_SCALE in 0.85f..1f)
    }
}
