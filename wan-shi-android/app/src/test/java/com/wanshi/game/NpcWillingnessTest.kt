package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** NPC willingness: refusal is legitimate, affinity is not farmed by talking. */
class NpcWillingnessTest {

    private fun vendorState(): Pair<GameState, PersonState> {
        val state = GameState(location = "集市", hour = 10)
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = "集市"
        return state to vendor
    }

    @Test
    fun newSpecificTopicBuildsAffinityButRepeatAndCasualDoNot() {
        val (state, vendor) = vendorState()
        val first = WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 17)
        assertTrue(first.message, first.success)
        assertEquals(1, vendor.affinity)

        val repeat = WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 18)
        assertTrue(repeat.message, repeat.success)
        assertEquals(1, vendor.affinity)

        val casual = WorldEngine.perform(state, "询问周掌柜", seed = 19)
        assertTrue(casual.message, casual.success)
        assertEquals(1, vendor.affinity)

        val another = WorldEngine.perform(state, "询问周掌柜：打听消息", seed = 20)
        assertTrue(another.message, another.success)
        assertEquals(2, vendor.affinity)
    }

    @Test
    fun hostileOrExhaustedNpcRefusesWithoutAffinityOrMemory() {
        val (state, vendor) = vendorState()
        vendor.affinity = -20
        val hostile = WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 17)
        assertFalse(hostile.success)
        assertEquals(-20, vendor.affinity)
        assertTrue(vendor.memories.isEmpty())

        vendor.affinity = 0
        vendor.fatigue = 95
        val exhausted = WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 18)
        assertFalse(exhausted.success)
        assertEquals(0, vendor.affinity)
        assertTrue(vendor.memories.isEmpty())
    }

    @Test
    fun sensitiveTopicNeedsTrustAndPrivateAffairsAreRefused() {
        val (state, vendor) = vendorState()
        val guarded = WorldEngine.perform(state, "询问周掌柜：账册的秘密", seed = 17)
        assertFalse(guarded.success)
        assertEquals(0, vendor.affinity)

        vendor.affinity = 10
        val trusted = WorldEngine.perform(state, "询问周掌柜：账册的秘密", seed = 18)
        assertTrue(trusted.message, trusted.success)

        val privy = WorldEngine.perform(state, "询问周掌柜：别人家的私事", seed = 19)
        assertFalse(privy.success)
    }

    @Test
    fun lowMoodNpcRefusesPolitely() {
        val (state, vendor) = vendorState()
        vendor.mood = 5
        val outcome = WorldEngine.perform(state, "询问周掌柜：近来可好", seed = 17)
        assertFalse(outcome.success)
        assertEquals(0, vendor.affinity)
        assertTrue(vendor.memories.isEmpty())
    }
}
