package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RelationshipEventTest {
    @Test
    fun trustedNpcEventUnlocksFromAffinityAndMemoryOnce() {
        val state = GameState(location = "集市", hour = 10, silver = 30)
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = "集市"
        vendor.affinity = RelationshipEvents.NPC_TRUSTED_AFFINITY - 1
        // Two earlier topics on record; the next conversation is the third.
        NpcMemories.remember(vendor, "谈谈生意", "第一日", "柳溪镇")
        NpcMemories.remember(vendor, "打听消息", "第二日", "柳溪镇")

        val outcome = WorldEngine.perform(state, "询问周掌柜：近来可好", seed = 17)
        assertTrue(outcome.message, outcome.success)
        assertTrue(outcome.message, outcome.message.contains("自己人"))
        assertEquals(40, state.silver)
        assertTrue("npc_trusted_npc_vendor" in state.relationshipEvents)
        assertTrue(state.journal.any { it.contains("自己人") })

        // Fired ids persist, so reloading cannot farm the reward.
        val restoredIds = RelationshipEvents.decode(RelationshipEvents.encode(state.relationshipEvents))
        assertEquals(state.relationshipEvents, restoredIds)
        val reloaded = GameState(location = "集市", hour = 10, silver = 40)
        reloaded.relationshipEvents.addAll(restoredIds)
        val reloadedVendor = reloaded.people.first { it.id == "npc_vendor" }
        reloadedVendor.location = "集市"
        reloadedVendor.affinity = 30
        reloadedVendor.memories.addAll(vendor.memories)
        val again = WorldEngine.perform(reloaded, "询问周掌柜：谈谈生意", seed = 18)
        assertTrue(again.success)
        assertEquals(40, reloaded.silver)
    }

    @Test
    fun confidantEventNeedsAnImportantMemory() {
        val state = GameState(location = "集市", hour = 10, health = 80)
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = "集市"
        vendor.affinity = RelationshipEvents.NPC_CONFIDANT_AFFINITY
        NpcMemories.remember(vendor, "谈谈生意", "第一日", "柳溪镇")

        val withoutImportant = WorldEngine.perform(state, "询问周掌柜：打听消息", seed = 17)
        assertTrue(withoutImportant.success)
        assertTrue(state.relationshipEvents.none { it.startsWith("npc_confidant") })

        NpcMemories.remember(vendor, "拜托你帮忙留意一批货", "第二日", "柳溪镇")
        val outcome = WorldEngine.perform(state, "询问周掌柜：近来可好", seed = 18)
        assertTrue(outcome.message, outcome.message.contains("只信得过你"))
        assertEquals(85, state.health)
        assertTrue("npc_confidant_npc_vendor" in state.relationshipEvents)
    }

    @Test
    fun familyBondAndDistantLetterEventsFireOnce() {
        val state = GameState(
            name = "沈知远", background = "落魄修士旁支",
            location = "住处", hour = 10, day = 8, health = 80, stamina = 50
        )
        val mother = state.family.first { it.relation == "母亲" }
        mother.affinity = RelationshipEvents.FAMILY_BOND_AFFINITY
        val uncle = state.family.first { it.relation == "叔父" }
        assertTrue(uncle.affinity <= RelationshipEvents.FAMILY_DISTANT_AFFINITY)
        assertEquals(0, uncle.visits)

        val fired = RelationshipEvents.check(state)
        assertTrue(fired.toString(), fired.any { it.contains("家常饭") })
        assertTrue(fired.toString(), fired.any { it.contains("短笺") })
        assertEquals(85, state.health)
        assertEquals(60, state.stamina)
        assertTrue(RelationshipEvents.check(state).isEmpty())
    }

    @Test
    fun decodeDropsMalformedIdsAndOldSavesDecodeEmpty() {
        assertTrue(RelationshipEvents.decode(null).isEmpty())
        assertTrue(RelationshipEvents.decode("").isEmpty())
        assertEquals(
            listOf("npc_trusted_npc_vendor", "family_bond_母亲"),
            RelationshipEvents.decode("npc_trusted_npc_vendor,garbage!!,family_bond_母亲,npc_trusted_npc_vendor")
        )
    }
}
