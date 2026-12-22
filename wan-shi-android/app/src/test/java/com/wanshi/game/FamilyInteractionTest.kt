package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyInteractionTest {
    @Test
    fun visitingFamilyRaisesClosenessAndPersists() {
        val state = GameState(name = "沈知远", background = "农户人家", location = "住处", hour = 10)
        val mother = state.family.first { it.relation == "母亲" }
        val before = mother.affinity

        val outcome = WorldEngine.perform(state, "拜访母亲", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertEquals(before + FamilyInteractions.AFFINITY_PER_VISIT, mother.affinity)
        assertEquals(1, mother.visits)

        val restored = LifeBackgrounds.decodeFamily(LifeBackgrounds.encodeFamily(state.family))
        val restoredMother = restored.first { it.relation == "母亲" }
        assertEquals(mother.affinity, restoredMother.affinity)
        assertEquals(1, restoredMother.visits)
        assertTrue(restoredMother.alive)
    }

    @Test
    fun closenessThresholdTriggersOneTimeGiftEvent() {
        val state = GameState(name = "沈知远", background = "农户人家", location = "住处", hour = 10)
        val mother = state.family.first { it.relation == "母亲" }
        // Farmer mother starts at 88; one visit crosses the 90 threshold.
        assertTrue(mother.affinity < FamilyInteractions.CLOSENESS_THRESHOLD)
        val riceBefore = state.inventory["白米"] ?: 0

        val first = WorldEngine.perform(state, "探望母亲", seed = 7)
        assertTrue(first.message, first.success)
        assertTrue(mother.affinity >= FamilyInteractions.CLOSENESS_THRESHOLD)
        assertTrue(mother.closenessRewarded)
        assertEquals(riceBefore + 2, state.inventory["白米"])
        assertTrue(state.journal.any { it.contains("愈发亲近") })

        // The gift is a one-time event, and the flag survives the save.
        WorldEngine.perform(state, "探望母亲", seed = 8)
        assertEquals(riceBefore + 2, state.inventory["白米"])
        val restored = LifeBackgrounds.decodeFamily(LifeBackgrounds.encodeFamily(state.family))
        assertTrue(restored.first { it.relation == "母亲" }.closenessRewarded)
    }

    @Test
    fun familyMustBeVisitedWhereTheyAre() {
        val state = GameState(name = "沈知远", background = "农户人家", location = "柳溪镇", hour = 10)
        val father = state.family.first { it.relation == "父亲" }
        assertEquals("镇外田地", father.location)
        val before = father.affinity

        val outcome = WorldEngine.perform(state, "拜访父亲", seed = 7)
        assertFalse(outcome.success)
        assertTrue(outcome.message, outcome.message.contains("镇外田地"))
        assertEquals(before, father.affinity)
        assertEquals(0, father.visits)
    }

    @Test
    fun deceasedFatherIsMemorialisedNotVisited() {
        val state = GameState(name = "沈知远", background = "落魄修士旁支", location = "住处", hour = 10)
        val father = state.family.first { it.relation == "父亲" }
        assertFalse(father.alive)
        val affinityBefore = father.affinity

        val outcome = WorldEngine.perform(state, "祭拜父亲", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertTrue(outcome.message.contains("祭拜"))
        assertEquals(1, father.visits)
        assertEquals(affinityBefore, father.affinity)
        assertTrue(state.journal.any { it.contains("祭拜父亲") })

        // Even "拜访" wording cannot treat him as a living person.
        val visitWording = WorldEngine.perform(state, "拜访父亲", seed = 8)
        assertTrue(visitWording.message, visitWording.message.contains("祭拜"))
    }

    @Test
    fun oldSaveFamilyWithoutInteractionFieldsStillDecodes() {
        // Pre-interaction saves have 7 fields per member; the deceased
        // father must stay deceased, everyone else stays visitable.
        val sep = "\u001F"
        val rec = "\u001E"
        val encoded = listOf(
            "v1",
            listOf("沈鹤年", "父亲", "46", "没落旁支子弟", "65", "住处", "三年前病逝。").joinToString(sep),
            listOf("云素心", "母亲", "43", "帮人浆洗", "90", "住处", "盼你平安。").joinToString(sep)
        ).joinToString(rec)
        val decoded = LifeBackgrounds.decodeFamily(encoded)
        assertEquals(2, decoded.size)
        assertFalse(decoded.first { it.relation == "父亲" }.alive)
        val mother = decoded.first { it.relation == "母亲" }
        assertTrue(mother.alive)
        assertEquals(0, mother.visits)
        assertFalse(mother.closenessRewarded)
    }

    @Test
    fun closenessGiftSaturatesAtMaxNotWrap() {
        // 脏档白米MAX,农户母亲亲近赠礼x2成功后仍MAX不回绕为负。
        val saturated = GameState(name = "沈知远", background = "农户人家", location = "住处", hour = 10)
        saturated.inventory["白米"] = Int.MAX_VALUE
        val outcome = WorldEngine.perform(saturated, "探望母亲", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertEquals(Int.MAX_VALUE, saturated.inventory["白米"])
        // 正常值照增:白米5探望后7。
        val normal = GameState(name = "沈知远", background = "农户人家", location = "住处", hour = 10)
        normal.inventory["白米"] = 5
        assertTrue(WorldEngine.perform(normal, "探望母亲", seed = 7).success)
        assertEquals(7, normal.inventory["白米"])
    }
}
