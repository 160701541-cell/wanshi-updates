package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Full save/restart round-trip at the component level: every persisted
 * piece (family, childhood, NPC memories, fired events) plus the scalar
 * character/time/asset fields MainActivity stores in SharedPreferences.
 */
class SaveRestoreTest {
    @Test
    fun richStateSurvivesComponentRoundTrip() {
        val state = GameState(
            name = "顾清和", age = 17, background = "农户人家",
            year = 1287, month = 4, day = 9, hour = 15, minute = 40,
            location = "住处", silver = 123, health = 77, stamina = 66,
            hunger = 33, literacy = 21, herbalism = 6, cultivation = 3,
            mainQuestStage = 3, mainQuestChoice = "敲门求见"
        )
        state.inventory.clear()
        state.inventory["白米"] = 4
        state.inventory["下品灵石"] = 1
        state.journal.add(0, "一条重要的纪事。")
        // Talk, visit family and fire an event so relations/memories are rich.
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = "住处"
        vendor.affinity = 12
        WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 17)
        WorldEngine.perform(state, "拜访母亲", seed = 18)
        assertTrue(state.relationshipEvents.isNotEmpty())

        // Encode exactly as MainActivity.save does for the string fields.
        val familyEncoded = LifeBackgrounds.encodeFamily(state.family)
        val childhoodEncoded = LifeBackgrounds.encodeChildhood(state.childhood)
        val eventsEncoded = RelationshipEvents.encode(state.relationshipEvents)
        val memoriesEncoded = state.people.associate { it.id to NpcMemories.encode(it.memories) }

        // Restore into a fresh state as MainActivity does on restart.
        val restored = GameState(
            name = state.name, age = state.age, background = state.background,
            year = state.year, month = state.month, day = state.day,
            hour = state.hour, minute = state.minute, location = state.location,
            silver = state.silver, health = state.health, stamina = state.stamina,
            hunger = state.hunger, literacy = state.literacy, herbalism = state.herbalism,
            cultivation = state.cultivation,
            mainQuestStage = state.mainQuestStage, mainQuestChoice = state.mainQuestChoice
        )
        restored.family.clear()
        restored.family.addAll(LifeBackgrounds.decodeFamily(familyEncoded))
        restored.childhood.clear()
        restored.childhood.addAll(LifeBackgrounds.decodeChildhood(childhoodEncoded))
        restored.relationshipEvents.addAll(RelationshipEvents.decode(eventsEncoded))
        restored.people.forEach { person ->
            val original = state.people.first { it.id == person.id }
            person.affinity = original.affinity
            person.lastMemory = original.lastMemory
            person.memories.addAll(NpcMemories.restore(memoriesEncoded[person.id], person.lastMemory))
        }
        restored.inventory.clear()
        restored.inventory.putAll(state.inventory)
        restored.journal.clear()
        restored.journal.addAll(state.journal)

        assertEquals(state.dateText(), restored.dateText())
        assertEquals(state.silver, restored.silver)
        assertEquals(state.inventory, restored.inventory)
        assertEquals(state.journal, restored.journal)
        assertEquals(state.family, restored.family)
        assertEquals(state.childhood, restored.childhood)
        assertEquals(state.relationshipEvents, restored.relationshipEvents)
        val restoredVendor = restored.people.first { it.id == "npc_vendor" }
        assertEquals(vendor.affinity, restoredVendor.affinity)
        assertEquals(vendor.memories, restoredVendor.memories)
        assertEquals(
            state.family.first { it.relation == "母亲" }.visits,
            restored.family.first { it.relation == "母亲" }.visits
        )
    }

    @Test
    fun restoreFromReplacesEveryFieldForNewLife() {
        val state = GameState(name = "旧人生", background = "行商之家", silver = 999, day = 20)
        state.relationshipEvents.add("life_merchant_mother_credit")
        state.people.first().affinity = 50
        state.people.first().memories.add(NpcMemory("生意买卖", "谈谈生意"))
        state.inventory["白米"] = 9

        val fresh = GameState(name = "林照野", background = "猎户之家", silver = 20)
        state.restoreFrom(fresh)

        assertEquals("林照野", state.name)
        assertEquals("猎户之家", state.background)
        assertEquals(20, state.silver)
        assertEquals(1, state.day)
        assertTrue(state.relationshipEvents.isEmpty())
        assertTrue(state.people.all { it.affinity == 0 && it.memories.isEmpty() })
        assertEquals(fresh.family, state.family)
        assertEquals(fresh.childhood, state.childhood)
        assertEquals(fresh.inventory, state.inventory)
    }

    @Test
    fun oldSaveMissingEveryNewFieldStillLoads() {
        // Nothing but name/background survived from a pre-feature save.
        val restored = GameState(name = "苏晚棠", background = "落魄修士旁支")
        restored.family.clear()
        restored.family.addAll(LifeBackgrounds.decodeFamily(null))
        restored.childhood.clear()
        restored.childhood.addAll(LifeBackgrounds.decodeChildhood(null))
        LifeBackgrounds.ensure(restored)
        restored.relationshipEvents.addAll(RelationshipEvents.decode(null))
        restored.people.forEach { person ->
            person.memories.addAll(NpcMemories.restore(null, person.lastMemory))
        }
        assertTrue(restored.family.isNotEmpty())
        assertTrue(restored.childhood.isNotEmpty())
        assertTrue(restored.relationshipEvents.isEmpty())
        assertTrue(restored.people.all { it.memories.isEmpty() })
        assertTrue(restored.journal.isNotEmpty())
    }
}
