package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyActionTest {
    private fun farmerAtHome(): GameState =
        GameState(name = "沈知远", background = "农户人家", location = "住处", hour = 10)

    @Test
    fun greetRaisesClosenessOncePerDay() {
        val state = farmerAtHome()
        val mother = state.family.first { it.relation == "母亲" }
        val before = mother.affinity
        val first = WorldEngine.perform(state, "问候母亲", seed = 7)
        assertTrue(first.message, first.success)
        assertEquals(before + 1, mother.affinity)
        val repeat = WorldEngine.perform(state, "问候母亲", seed = 7)
        assertFalse(repeat.success)
        assertEquals(0, repeat.minutesSpent)
        assertEquals(before + 1, mother.affinity)
    }

    @Test
    fun helpCostsStaminaAndRaisesFamilyWealthOncePerDay() {
        val state = farmerAtHome()
        val mother = state.family.first { it.relation == "母亲" }
        val wealthBefore = mother.wealth
        val staminaBefore = state.stamina
        val outcome = WorldEngine.perform(state, "帮母亲干活", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertEquals(wealthBefore + 3, mother.wealth)
        assertTrue(state.stamina < staminaBefore)
        val staminaAfter = state.stamina
        val repeat = WorldEngine.perform(state, "帮母亲干活", seed = 7)
        assertFalse(repeat.success)
        assertEquals(staminaAfter, state.stamina)
        assertEquals(wealthBefore + 3, mother.wealth)
    }

    @Test
    fun giftConsumesInventoryAndEmptyBagRejectsWithoutCost() {
        val state = farmerAtHome()
        val mother = state.family.first { it.relation == "母亲" }
        val before = mother.affinity
        val outcome = WorldEngine.perform(state, "送礼给母亲", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertEquals(before + 3, mother.affinity)
        assertEquals(1, state.inventory.values.sum())

        state.inventory.clear()
        val rejected = WorldEngine.perform(state, "送礼给母亲", seed = 7)
        assertFalse(rejected.success)
        assertEquals(0, rejected.minutesSpent)
        assertEquals(before + 3, mother.affinity)
    }

    @Test
    fun borrowAndRepayRoundTripWithDebtCap() {
        val state = farmerAtHome()
        val mother = state.family.first { it.relation == "母亲" }
        val silverBefore = state.silver
        repeat(3) {
            val outcome = WorldEngine.perform(state, "向母亲借钱", seed = 7)
            assertTrue(outcome.message, outcome.success)
        }
        assertEquals(FamilyActions.DEBT_CAP, mother.debt)
        assertEquals(silverBefore + FamilyActions.DEBT_CAP, state.silver)
        // Cap reached: further borrowing is refused, no silver created.
        val capped = WorldEngine.perform(state, "向母亲借钱", seed = 7)
        assertFalse(capped.success)
        assertEquals(silverBefore + FamilyActions.DEBT_CAP, state.silver)

        val repay = WorldEngine.perform(state, "还钱给母亲", seed = 7)
        assertTrue(repay.message, repay.success)
        assertEquals(0, mother.debt)
        assertEquals(silverBefore, state.silver)
        val noDebt = WorldEngine.perform(state, "还钱给母亲", seed = 7)
        assertFalse(noDebt.success)
        assertEquals(silverBefore, state.silver)
    }

    @Test
    fun borrowRequiresTrustAndRejectionCreatesNoSilver() {
        val state = GameState(name = "沈知远", background = "落魄修士旁支", location = "住处", hour = 10)
        val uncle = state.family.first { it.relation == "叔父" }
        val silverBefore = state.silver
        val outcome = WorldEngine.perform(state, "向叔父借钱", seed = 7)
        assertFalse(outcome.message, outcome.success)
        assertEquals(silverBefore, state.silver)
        assertEquals(0, uncle.debt)
    }

    @Test
    fun careRaisesHealthAndHealthyMemberRejects() {
        val state = farmerAtHome()
        val grandfather = state.family.first { it.relation == "祖父" }
        val healthBefore = grandfather.health
        val outcome = WorldEngine.perform(state, "照料祖父", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertEquals(healthBefore + 6, grandfather.health)
        val repeat = WorldEngine.perform(state, "照料祖父", seed = 7)
        assertFalse(repeat.success)
        assertEquals(healthBefore + 6, grandfather.health)

        val mother = state.family.first { it.relation == "母亲" }
        mother.health = 100
        val rejected = WorldEngine.perform(state, "照料母亲", seed = 7)
        assertFalse(rejected.success)
        assertEquals(100, mother.health)
    }

    @Test
    fun apologyNeedsResentmentAndReducesIt() {
        val state = farmerAtHome()
        val mother = state.family.first { it.relation == "母亲" }
        val noGrudge = WorldEngine.perform(state, "向母亲道歉", seed = 7)
        assertFalse(noGrudge.success)
        Relationships.changeFamily(state, mother, resentmentDelta = 20)
        val outcome = WorldEngine.perform(state, "向母亲道歉", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertEquals(5, Relationships.ofFamily(state, mother).resentment)
    }

    @Test
    fun wrongLocationDeceasedAndSaveRoundTrip() {
        // Father is at the fields at 10:00; helping him from home rejects free.
        val state = farmerAtHome()
        val father = state.family.first { it.relation == "父亲" }
        val staminaBefore = state.stamina
        val rejected = WorldEngine.perform(state, "帮父亲干活", seed = 7)
        assertFalse(rejected.success)
        assertEquals(staminaBefore, state.stamina)
        assertEquals(-1L, father.lastHelpDay)

        // Deceased father: interactions reject, memorial still works.
        val fallen = GameState(name = "沈知远", background = "落魄修士旁支", location = "住处", hour = 10)
        val silverBefore = fallen.silver
        assertFalse(WorldEngine.perform(fallen, "向父亲借钱", seed = 7).success)
        assertEquals(silverBefore, fallen.silver)
        assertTrue(WorldEngine.perform(fallen, "祭拜父亲", seed = 7).success)

        // Debt and daily gates survive the family save encoding.
        val mother = state.family.first { it.relation == "母亲" }
        WorldEngine.perform(state, "向母亲借钱", seed = 7)
        WorldEngine.perform(state, "问候母亲", seed = 7)
        val restored = LifeBackgrounds.decodeFamily(LifeBackgrounds.encodeFamily(state.family))
            .first { it.relation == "母亲" }
        assertEquals(FamilyActions.BORROW_AMOUNT, restored.debt)
        assertEquals(mother.lastGreetDay, restored.lastGreetDay)
        assertEquals(mother.id, restored.id)
    }

    @Test
    fun borrowSilverSaturatesAtMaxNotWrap() {
        // 脏档银两MAX,向母亲借二十两仍MAX不回绕为负,欠账照记20;
        // 正常照增,负脏值按原口径照增不钳0。
        fun borrow(silver: Int): GameState {
            val state = farmerAtHome()
            state.silver = silver
            val mother = state.family.first { it.relation == "母亲" }
            val outcome = WorldEngine.perform(state, "向母亲借钱", seed = 7)
            assertTrue(outcome.message, outcome.success)
            assertTrue(outcome.message.contains("20两银子"))
            assertEquals(FamilyActions.BORROW_AMOUNT, mother.debt)
            return state
        }
        assertEquals(Int.MAX_VALUE, borrow(Int.MAX_VALUE).silver)
        assertEquals(Int.MAX_VALUE, borrow(Int.MAX_VALUE - 19).silver)
        assertEquals(50, borrow(30).silver)
        assertEquals(15, borrow(-5).silver)
    }
}
