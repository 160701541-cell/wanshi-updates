package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RelationshipTest {
    @Test fun defaultsAreStrangerWithNoInteraction() {
        val rel = Relationships.derive("npc_vendor", "npc", 0)
        assertEquals("player", rel.fromId)
        assertEquals(0, rel.closeness)
        assertEquals(0, rel.trust)
        assertEquals(0, rel.resentment)
        assertEquals(-1L, rel.lastInteractionDay)
        assertEquals("陌生", rel.label())
    }

    @Test fun legacyAffinityDerivesTrustRespectAndResentment() {
        val warm = Relationships.derive("npc_herbalist", "npc", 60, memoryCount = 4)
        assertEquals(60, warm.closeness)
        assertEquals(50, warm.trust) // 60/2 + 4*5
        assertEquals(20, warm.respect)
        assertEquals(0, warm.resentment)
        val hostile = Relationships.derive("npc_vendor", "npc", -30)
        assertEquals(-30, hostile.closeness)
        assertEquals(30, hostile.resentment)
        assertEquals(0, hostile.trust)
    }

    @Test fun changesAreClampedAndMirrorStaysInSync() {
        val state = GameState()
        val person = state.people.first { it.id == "npc_vendor" }
        Relationships.changePerson(state, person, closenessDelta = 500, trustDelta = 500)
        assertEquals(100, person.affinity)
        assertEquals(100, Relationships.ofPerson(state, person).trust)
        Relationships.changePerson(state, person, closenessDelta = -500, resentmentDelta = 500)
        assertEquals(-100, person.affinity)
        assertEquals(100, Relationships.ofPerson(state, person).resentment)
    }

    @Test fun labelsCoverTiersTrustAndResentment() {
        assertEquals("交恶", RelationshipState(toId = "a", kind = "npc", closeness = -10).label())
        assertEquals("点头之交", RelationshipState(toId = "a", kind = "npc", closeness = 5).label())
        assertEquals("熟络", RelationshipState(toId = "a", kind = "npc", closeness = 40).label())
        assertEquals(
            "推心置腹",
            RelationshipState(toId = "a", kind = "npc", closeness = 45, trust = 80).label()
        )
        assertEquals(
            "心怀怨恨",
            RelationshipState(toId = "a", kind = "npc", closeness = 60, resentment = 50).label()
        )
        assertEquals("至亲至信", RelationshipState(toId = "a", kind = "npc", closeness = 95).label())
    }

    @Test fun interactionUpdatesLastDayAndNeverGoesBackwards() {
        val state = GameState()
        val person = state.people.first()
        Relationships.touchPerson(state, person)
        val first = Relationships.ofPerson(state, person).lastInteractionDay
        assertEquals(Relationships.absoluteDay(state), first)
        state.day += 3
        Relationships.changePerson(state, person, closenessDelta = 1)
        assertEquals(first + 3, Relationships.ofPerson(state, person).lastInteractionDay)
        state.day -= 10
        Relationships.touchPerson(state, person)
        assertEquals(first + 3, Relationships.ofPerson(state, person).lastInteractionDay)
    }

    @Test fun oldSaveWithoutRelationshipsDerivesFromLegacyAffinity() {
        val state = GameState()
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.affinity = 42
        val encoded = SaveCodec.encode(state).toMutableMap()
        encoded.remove("relationships") // simulate a pre-P1.1 save
        val restored = SaveCodec.decode(encoded).state
        val restoredVendor = restored.people.first { it.id == "npc_vendor" }
        assertEquals(42, restoredVendor.affinity)
        val rel = Relationships.ofPerson(restored, restoredVendor)
        assertEquals(42, rel.closeness)
        assertEquals(21, rel.trust)
        assertTrue(restored.family.all { Relationships.ofFamily(restored, it).kindEnum() == RelationKind.KIN })
    }

    @Test fun saveRoundTripPreservesAllDimensions() {
        val state = GameState()
        val herbalist = state.people.first { it.id == "npc_herbalist" }
        Relationships.changePerson(
            state, herbalist, closenessDelta = 30, trustDelta = 44,
            respectDelta = 18, resentmentDelta = 6
        )
        val mother = state.family.first { it.relation == "母亲" }
        Relationships.changeFamily(state, mother, closenessDelta = 5, trustDelta = 70)
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        val rel = Relationships.ofPerson(
            restored, restored.people.first { it.id == "npc_herbalist" }
        )
        assertEquals(30, rel.closeness)
        assertEquals(44, rel.trust)
        assertEquals(18, rel.respect)
        assertEquals(6, rel.resentment)
        assertEquals(Relationships.absoluteDay(state), rel.lastInteractionDay)
        val familyRel = Relationships.ofFamily(
            restored, restored.family.first { it.relation == "母亲" }
        )
        assertEquals(mother.affinity, familyRel.closeness)
        assertTrue(familyRel.trust >= 70)
    }

    @Test fun corruptRelationshipsFallBackToLegacyDerivation() {
        val state = GameState()
        state.people.first { it.id == "npc_vendor" }.affinity = 25
        val encoded = SaveCodec.encode(state).toMutableMap()
        encoded["relationships"] = "garbage-not-v1"
        val result = SaveCodec.decode(encoded)
        val vendor = result.state.people.first { it.id == "npc_vendor" }
        assertEquals(25, vendor.affinity)
        assertEquals(25, Relationships.ofPerson(result.state, vendor).closeness)
        assertTrue(result.warnings.any { it.contains("relationships") })
    }

    @Test fun thresholdEventsStillFireThroughUnifiedModel() {
        val state = GameState()
        val person = state.people.first { it.id == "npc_vendor" }
        person.affinity = RelationshipEvents.NPC_CONFIDANT_AFFINITY
        person.memories.add(NpcMemory("托付", "旧事", count = 1, importance = 3))
        val fired = RelationshipEvents.check(state)
        assertTrue(fired.isNotEmpty())
        assertEquals(
            RelationshipEvents.NPC_CONFIDANT_AFFINITY + 2,
            Relationships.ofPerson(state, person).closeness
        )
        assertEquals(person.affinity, Relationships.ofPerson(state, person).closeness)
    }

    @Test fun familyVisitGoesThroughUnifiedEntry() {
        val state = GameState()
        val member = state.family.first { it.alive }
        state.location = FamilyEntities.actualLocation(member, state.hour)
        val before = member.affinity
        val outcome = FamilyInteractions.visit(state, member, seed = 1)
        assertTrue(outcome.success)
        assertEquals(before + FamilyInteractions.AFFINITY_PER_VISIT, member.affinity)
        val rel = Relationships.ofFamily(state, member)
        assertEquals(member.affinity, rel.closeness)
        assertEquals(Relationships.absoluteDay(state), rel.lastInteractionDay)
    }

    @Test fun encodeDecodeRoundTripAndMalformedInput() {
        val map = mapOf(
            "npc_vendor" to RelationshipState(
                toId = "npc_vendor", kind = "npc", closeness = 12, trust = 34,
                respect = 5, resentment = 2, lastInteractionDay = 99
            )
        )
        val decoded = Relationships.decode(Relationships.encode(map))
        assertEquals(map["npc_vendor"], decoded["npc_vendor"])
        assertTrue(Relationships.decode(null).isEmpty())
        assertTrue(Relationships.decode("v9\u001Ex").isEmpty())
        assertTrue(Relationships.decode("v1\u001Ebad-record").isEmpty())
    }
}
