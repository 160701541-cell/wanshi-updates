package com.wanshi.game

import com.wanshi.game.ui.HudModes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** UI/UX 重构: 情境化操作显隐门禁, 探索不许五钮常驻。 */
class HudModesTest {
    @Test fun exploreOnlyJumpAndTray() {
        val p = HudModes.plan(null, null, 3f, 4f, stamina = 80)
        assertEquals(HudModes.Mode.EXPLORE, p.mode)
        assertTrue(p.showJump); assertTrue(p.showTrayToggle)
        assertFalse(p.showAttack); assertFalse(p.showInteract)
        assertFalse(p.showCultivate); assertFalse(p.showRest)
    }
    @Test fun trayExpandedRevealsCultivateRest() {
        val p = HudModes.plan(null, null, 3f, 4f, 80, trayExpanded = true)
        assertTrue(p.showCultivate); assertTrue(p.showRest)
    }
    @Test fun selectedFarShowsInteractNotAttack() {
        val p = HudModes.plan("周掌柜", 10f, 3f, 4f, 80)
        assertEquals(HudModes.Mode.INTERACT, p.mode)
        assertTrue(p.showInteract); assertFalse(p.showAttack)
    }
    @Test fun inAttackRangeIsCombat() {
        val p = HudModes.plan("周掌柜", 2f, 3f, 4f, 80)
        assertEquals(HudModes.Mode.COMBAT, p.mode)
        assertTrue(p.showAttack); assertTrue(p.showInteract)
        assertFalse(p.showCultivate); assertFalse(p.showRest)
    }
    @Test fun lowStaminaRestPrimary() {
        val p = HudModes.plan(null, null, 3f, 4f, stamina = 20)
        assertEquals(HudModes.Mode.LIFE, p.mode)
        assertTrue(p.showRest); assertFalse(p.showAttack)
    }
    @Test fun dialogueHidesArc() {
        val p = HudModes.plan("周掌柜", 2f, 3f, 4f, 80, dialogueOpen = true)
        assertEquals(HudModes.Mode.DIALOGUE, p.mode)
        assertFalse(p.showAttack); assertFalse(p.showInteract); assertFalse(p.showJump)
    }
}
