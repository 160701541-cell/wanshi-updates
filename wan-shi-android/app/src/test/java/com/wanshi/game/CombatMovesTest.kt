package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T06 接线: 66招目录/门槛/结算/NPC同源。 */
class CombatMovesTest {
    @Test fun catalogHas66UniqueMoves() {
        assertEquals(66, CombatMoves.all.size)
        assertEquals(66, CombatMoves.all.map { it.id }.distinct().size)
        assertEquals(8, CombatMoves.all.count { it.category == "剑法" })
    }
    @Test fun weaponAndPowerGatesRefuse() {
        val s = GameState(location = "山林", stamina = 90)
        val sword = CombatMoves.byId("SWORD8")!!
        assertNotNull(CombatMoves.rejection(s, sword, "拳脚", 1))
        s.inventory["青锋灵剑"] = 1
        assertNotNull(CombatMoves.rejection(s, sword, "青锋灵剑", 1)) // 修为门槛
        s.cultivation = 2000
        assertNull(CombatMoves.rejection(s, sword, "青锋灵剑", 1))
    }
    @Test fun namedMoveSettlesAndCostsStamina() {
        val s = GameState(location = "山林", health = 100, stamina = 90)
        s.cultivation = 100; s.inventory["铁剑"] = 1; s.inventory["铁甲"] = 1
        val out = Combat.perform(s, "回风剑迎战野兽", seed = 11)
        assertTrue(out.message, out.message.contains("回风剑"))
        assertTrue(out.staminaDelta < -(1 * Combat.STAMINA_PER_ROUND))
    }
    @Test fun npcUsesSameCatalog() {
        assertEquals("火球术", CombatMoves.npcMove("修士").name)
        assertEquals("野兽爪击", CombatMoves.foeMove(Combat.Foe.BEAST).name)
    }
}
