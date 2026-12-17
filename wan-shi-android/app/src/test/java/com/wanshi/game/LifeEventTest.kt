package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LifeEventTest {
    @Test
    fun originEventFiresOnceAndPersists() {
        val state = GameState(name = "沈知远", background = "行商之家", day = 3, silver = 10)
        val herbalismBefore = state.herbalism

        val fired = LifeEvents.check(state)
        assertTrue(fired.toString(), fired.any { it.contains("周转钱") })
        assertEquals(25, state.silver)
        assertEquals(herbalismBefore, state.herbalism)
        assertTrue(state.journal.any { it.contains("周转钱") })

        // No farming: conditions still hold, but the event is spent, and
        // the fired id survives the shared persistence encoding.
        state.silver = 5
        assertTrue(LifeEvents.check(state).none { it.contains("周转钱") })
        assertEquals(5, state.silver)
        val restored = RelationshipEvents.decode(RelationshipEvents.encode(state.relationshipEvents))
        assertTrue("life_merchant_mother_credit" in restored)
    }

    @Test
    fun originEventWaitsForItsConditions() {
        val early = GameState(name = "沈知远", background = "行商之家", day = 1, silver = 10)
        assertTrue(LifeEvents.check(early).none { it.contains("周转钱") })
        val comfortable = GameState(name = "沈知远", background = "行商之家", day = 3, silver = 50)
        assertTrue(LifeEvents.check(comfortable).none { it.contains("周转钱") })
        // A different origin never gets the merchant event.
        val farmer = GameState(name = "沈知远", background = "农户人家", day = 3, silver = 10)
        assertTrue(LifeEvents.check(farmer).none { it.contains("周转钱") })
    }

    @Test
    fun childhoodEchoAndFamilyGatheringFire() {
        val state = GameState(
            name = "沈知远", background = "落魄修士旁支",
            day = 3, cultivation = 5, health = 80, stamina = 50
        )
        val fired = LifeEvents.check(state)
        // Sister's qi sense (cultivation >= 2) and the shrine childhood echo.
        assertTrue(fired.toString(), fired.any { it.contains("灵机") })
        assertTrue(state.cultivation >= 7)

        val household = GameState(name = "沈知远", background = "农户人家", day = 2, health = 80, stamina = 50)
        household.family.forEach { it.visits = 1; it.affinity = 75 }
        val gathering = LifeEvents.check(household)
        assertTrue(gathering.toString(), gathering.any { it.contains("聚齐") })
        assertEquals(85, household.health)
        assertEquals(60, household.stamina)
        assertTrue(LifeEvents.check(household).none { it.contains("聚齐") })
    }

    @Test
    fun lifeEventsSurfaceThroughWorldActions() {
        val state = GameState(
            name = "沈知远", background = "读书人家",
            location = "柳溪镇", hour = 10, day = 3, literacy = 28
        )
        val outcome = WorldEngine.perform(state, "读书", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertTrue(outcome.message, outcome.message.contains("宣纸"))
        assertTrue((state.inventory["宣纸"] ?: 0) >= 2)
    }
}
