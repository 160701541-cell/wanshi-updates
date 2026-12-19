package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 黑板「物品不能用」闭环：全目录要么可用/可装备，要么有明确材料原因。 */
class ItemUseClosureTest {
    @Test fun everyCatalogItemUsableOrExplained() {
        for (def in ItemCatalog.all) {
            val spec = ItemUse.specFor(def.name)
            if (spec == null) {
                assertTrue(def.name, ItemUse.unusableReason(def.name).contains("不能直接"))
            } else {
                assertTrue(def.name, spec.slot in setOf("eat", "medicine", "weapon", "tool", "clothing", "cultivate"))
            }
        }
    }

    @Test fun derivedFoodMedicineWeaponWork() {
        val s = GameState(); s.hunger = 80; s.health = 50; s.injuryLevel = 1
        s.inventory["苹果"] = 2; s.inventory["人参"] = 1; s.inventory["长枪"] = 1
        assertTrue(ItemUse.use(s, "苹果").success); assertEquals(1, s.inventory["苹果"])
        assertTrue(s.hunger < 80)
        assertTrue(ItemUse.use(s, "人参").success); assertTrue(s.health > 50)
        assertTrue(ItemUse.equip(s, "长枪").success)
        assertEquals("长枪", s.equippedWeapon)
        assertTrue(ItemUse.equippedAttackBonus(s) > 0)
    }

    @Test fun materialRefusedWithReasonNotConsumed() {
        val s = GameState(); s.inventory["木料"] = 3
        assertNull(ItemUse.specFor("木料"))
        val out = ItemUse.use(s, "木料")
        assertTrue(!out.success); assertEquals(3, s.inventory["木料"])
        assertTrue(out.message.contains("材料") || out.message.contains("木材"))
    }

    @Test fun handTunedOverridesUnchanged() {
        assertEquals(-35, ItemUse.specFor("粗粮饼")!!.hungerDelta)
        assertEquals(8, ItemUse.specFor("铁剑")!!.attackBonus)
        assertNotNull(ItemUse.specFor("辟谷丹"))
    }
}
