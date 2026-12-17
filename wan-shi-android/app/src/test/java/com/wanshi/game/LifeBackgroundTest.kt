package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LifeBackgroundTest {
    @Test
    fun everyOriginHasItsOwnFamilyAndChildhood() {
        assertEquals(11, LifeBackgrounds.origins.size)
        val households = LifeBackgrounds.origins.map { LifeBackgrounds.forOrigin(it, "沈知远") }
        households.forEach { background ->
            assertTrue(background.origin, background.family.size >= 3)
            assertTrue(background.origin, background.childhood.size >= 3)
            assertTrue(background.family.any { it.relation == "父亲" })
            assertTrue(background.family.any { it.relation == "母亲" })
            assertTrue(background.family.all { it.name.isNotBlank() && it.age in 1..100 && it.affinity in 0..100 })
            assertTrue(background.childhood.all { it.age in 1..16 && it.title.isNotBlank() && it.description.isNotBlank() })
            assertTrue(background.childhood.zipWithNext().all { (a, b) -> a.age < b.age })
        }
        // Origins must not just be reskins of one another.
        assertEquals(11, households.map { it.family.map { member -> member.name }.toSet() }.toSet().size)
        assertEquals(11, households.map { it.childhood.map { event -> event.title }.toSet() }.toSet().size)
    }

    @Test
    fun familyAndChildhoodSurviveSaveRoundTripForEveryOrigin() {
        LifeBackgrounds.origins.forEach { origin ->
            val state = GameState(name = "顾清和", background = origin)
            val restored = GameState(name = "别人", background = "柳溪镇普通人家")
            restored.family.clear()
            restored.family.addAll(LifeBackgrounds.decodeFamily(LifeBackgrounds.encodeFamily(state.family)))
            restored.childhood.clear()
            restored.childhood.addAll(LifeBackgrounds.decodeChildhood(LifeBackgrounds.encodeChildhood(state.childhood)))
            assertEquals(origin, state.family, restored.family)
            assertEquals(origin, state.childhood, restored.childhood)
        }
    }

    @Test
    fun encodingEscapesSeparatorsAndNewlines() {
        val tricky = listOf(
            FamilyMember("沈\\试", "父亲", 40, "农户", 50, "住处", "含\u001F与\u001E\n换行\\反斜杠")
        )
        val decodedTricky = LifeBackgrounds.decodeFamily(LifeBackgrounds.encodeFamily(tricky))
        assertEquals(1, decodedTricky.size)
        assertEquals(tricky[0].name, decodedTricky[0].name)
        assertEquals(tricky[0].note, decodedTricky[0].note)
        assertEquals(tricky[0].age, decodedTricky[0].age)
        val events = listOf(ChildhoodEvent(8, "标题\\一", "描述\u001F\u001E\n第二行"))
        assertEquals(events, LifeBackgrounds.decodeChildhood(LifeBackgrounds.encodeChildhood(events)))
    }

    @Test
    fun oldSaveWithoutFamilyFieldsIsBackfilledFromOrigin() {
        // A pre-feature save restores background + name only; the household
        // must be derived instead of staying empty.
        LifeBackgrounds.origins.forEach { origin ->
            val restored = GameState(name = "林照野", background = origin)
            restored.family.clear()
            restored.childhood.clear()
            // Missing keys decode to empty and must not wipe the backfill.
            assertTrue(LifeBackgrounds.decodeFamily(null).isEmpty())
            assertTrue(LifeBackgrounds.decodeChildhood("").isEmpty())
            LifeBackgrounds.ensure(restored)
            assertEquals(origin,
                LifeBackgrounds.forOrigin(origin, "林照野").family.map { it.relation to it.name },
                restored.family.map { it.relation to it.name })
            assertEquals(origin, LifeBackgrounds.forOrigin(origin, "林照野").childhood, restored.childhood)
        }
    }

    @Test
    fun malformedSaveDataDecodesSafelyAndIsBackfilled() {
        assertTrue(LifeBackgrounds.decodeFamily("garbage").isEmpty())
        assertTrue(LifeBackgrounds.decodeFamily("v9\u001E沈某\u001F父亲").isEmpty())
        assertTrue(LifeBackgrounds.decodeChildhood("v1\u001E不是数字\u001F标题\u001F描述").isEmpty())
        val state = GameState(name = "苏晚棠", background = "猎户之家")
        state.family.clear()
        state.family.addAll(LifeBackgrounds.decodeFamily("garbage"))
        LifeBackgrounds.ensure(state)
        assertTrue(state.family.isNotEmpty())
        assertTrue(state.family.any { it.relation == "父亲" })
    }

    @Test
    fun newLifeStateStartsWithOriginHousehold() {
        val state = GameState(name = "陆行舟", background = "落魄修士旁支")
        assertTrue(state.family.size >= 3)
        assertTrue(state.childhood.size >= 3)
        // Relatives share the player's surname, mother keeps her own.
        assertTrue(state.family.first { it.relation == "父亲" }.name.startsWith("陆"))
        assertTrue(state.family.first { it.relation == "妹妹" }.name.startsWith("陆"))
    }
}
