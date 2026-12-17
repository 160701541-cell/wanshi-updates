package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyEntityTest {
    @Test
    fun stableIdsMatchRelationshipIds() {
        val state = GameState(name = "沈知远", background = "农户人家")
        val ids = state.family.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        state.family.forEach { member ->
            assertEquals("family:" + member.relation, member.id)
            assertEquals(member.id, Relationships.familyId(member))
            assertTrue(member.health in 0..100)
            assertTrue(member.wealth >= 0)
            assertTrue(member.duty.isNotBlank())
        }
        // Ids survive a save round-trip unchanged.
        val restored = LifeBackgrounds.decodeFamily(LifeBackgrounds.encodeFamily(state.family))
        assertEquals(ids, restored.map { it.id })
    }

    @Test
    fun scheduleMovesMembersBetweenWorkAndHome() {
        val state = GameState(name = "沈知远", background = "农户人家")
        val father = state.family.first { it.relation == "父亲" }
        assertEquals("镇外田地", FamilyEntities.actualLocation(father, 10))
        assertEquals("住处", FamilyEntities.actualLocation(father, 6))
        assertEquals("住处", FamilyEntities.actualLocation(father, 12))
        assertEquals("住处", FamilyEntities.actualLocation(father, 19))
        assertEquals("住处", FamilyEntities.actualLocation(father, 23))
        assertTrue(FamilyEntities.activity(father, 10).contains("田地"))
        assertTrue(FamilyEntities.summary(father, 10).contains("镇外田地"))
    }

    @Test
    fun farAwayMemberStaysInFarTown() {
        val state = GameState(name = "沈知远", background = "行商之家")
        val brother = state.family.first { it.relation == "兄长" }
        assertEquals("青河县", FamilyEntities.actualLocation(brother, 10))
        assertEquals("青河县", FamilyEntities.actualLocation(brother, 22))
    }

    @Test
    fun oldSaveDerivesEntityFieldsWithoutLosingProgress() {
        val sep = "\u001F"
        val rec = "\u001E"
        // Pre-P1.2 save: 10 fields, affinity 91 and 3 visits already earned.
        val encoded = listOf(
            "v1",
            listOf("王秀兰", "母亲", "39", "农户", "91", "住处", "会用土方子。", "1", "3", "1")
                .joinToString(sep)
        ).joinToString(rec)
        val mother = LifeBackgrounds.decodeFamily(encoded).single()
        assertEquals("family:母亲", mother.id)
        assertEquals(91, mother.affinity)
        assertEquals(3, mother.visits)
        assertTrue(mother.closenessRewarded)
        assertTrue(mother.health in 1..100)
        assertTrue(mother.wealth >= 0)
        assertTrue(mother.duty.isNotBlank())
    }

    @Test
    fun deceasedMemberStaysAtMemorialAndCannotBeVisitedAsLiving() {
        val state = GameState(name = "沈知远", background = "落魄修士旁支", location = "住处", hour = 10)
        val father = state.family.first { it.relation == "父亲" }
        assertFalse(father.alive)
        assertEquals("住处", FamilyEntities.actualLocation(father, 3))
        assertEquals("住处", FamilyEntities.actualLocation(father, 15))
        assertEquals(0, father.health)
        val outcome = WorldEngine.perform(state, "拜访父亲", seed = 7)
        assertTrue(outcome.message, outcome.message.contains("祭拜"))
    }

    @Test
    fun visitGateUsesActualLocationNotWorkLocation() {
        // Evening: the farmer father has come home, so he can be visited
        // at home and no longer at the fields.
        val evening = GameState(name = "沈知远", background = "农户人家", location = "住处", hour = 19)
        val father = evening.family.first { it.relation == "父亲" }
        val before = father.affinity
        val outcome = WorldEngine.perform(evening, "拜访父亲", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertEquals(before + FamilyInteractions.AFFINITY_PER_VISIT, father.affinity)

        val atFields = GameState(name = "沈知远", background = "农户人家", location = "镇外田地", hour = 19)
        val rejected = WorldEngine.perform(atFields, "拜访父亲", seed = 7)
        assertFalse(rejected.success)
        assertTrue(rejected.message, rejected.message.contains("住处"))
        assertEquals(0, atFields.family.first { it.relation == "父亲" }.visits)
    }
}
