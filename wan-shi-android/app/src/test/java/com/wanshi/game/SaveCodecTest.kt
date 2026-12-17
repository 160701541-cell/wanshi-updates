package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P0 save reliability: schema version, migration, corruption, idempotence. */
class SaveCodecTest {

    private fun richState(): GameState {
        val state = GameState(
            name = "顾\"清\\和\n", age = 17, background = "农户人家",
            year = 1287, month = 4, day = 9, hour = 15, minute = 40,
            location = "住处", silver = 123, health = 77, stamina = 66,
            hunger = 33, literacy = 21, herbalism = 6, cultivation = 3,
            mainQuestStage = 7, mainQuestChoice = "出示货单"
        )
        state.inventory.clear()
        state.inventory["白米"] = 4
        state.inventory["怪|物品:名"] = 2
        state.marketStock["白米"] = 9
        state.marketPrices["白米"] = 13
        state.specialtyMarketStock["下品灵石"] = 5
        state.journal.clear()
        state.journal.add("纪事一：含\"引号\"与\\反斜杠")
        state.journal.add("纪事二\n换行\t制表")
        state.relationshipEvents.add("life_farmer_father_lesson")
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.affinity = 12
        vendor.location = "住处"
        vendor.lastMemory = "谈过生意"
        vendor.memories.add(NpcMemory("生意买卖", "谈谈生意", count = 2, importance = 2))
        vendor.goal = "赚钱|养家:目标"
        state.family.first { it.relation == "母亲" }.visits = 3
        return state
    }

    @Test
    fun fullStateRoundTripsThroughCodec() {
        val state = richState()
        val encoded = SaveCodec.encode(state)
        assertEquals(SaveCodec.CURRENT_SCHEMA_VERSION.toString(), encoded["schemaVersion"])

        val result = SaveCodec.decode(encoded)
        val restored = result.state
        assertEquals(SaveCodec.CURRENT_SCHEMA_VERSION, result.sourceVersion)
        assertFalse(result.unknownVersion)
        assertTrue(result.warnings.isEmpty())

        assertEquals(state.name, restored.name)
        assertEquals(state.age, restored.age)
        assertEquals(state.background, restored.background)
        assertEquals(state.dateText(), restored.dateText())
        assertEquals(state.location, restored.location)
        assertEquals(state.silver, restored.silver)
        assertEquals(state.health, restored.health)
        assertEquals(state.stamina, restored.stamina)
        assertEquals(state.hunger, restored.hunger)
        assertEquals(state.literacy, restored.literacy)
        assertEquals(state.herbalism, restored.herbalism)
        assertEquals(state.cultivation, restored.cultivation)
        assertEquals(state.mainQuestStage, restored.mainQuestStage)
        assertEquals(state.mainQuestChoice, restored.mainQuestChoice)
        assertEquals(state.inventory, restored.inventory)
        assertEquals(state.marketStock, restored.marketStock)
        assertEquals(state.marketPrices, restored.marketPrices)
        assertEquals(state.specialtyMarketStock, restored.specialtyMarketStock)
        assertEquals(state.journal, restored.journal)
        assertEquals(state.family, restored.family)
        assertEquals(state.childhood, restored.childhood)
        assertEquals(state.relationshipEvents, restored.relationshipEvents)
        val vendor = restored.people.first { it.id == "npc_vendor" }
        assertEquals(12, vendor.affinity)
        assertEquals("住处", vendor.location)
        assertEquals("赚钱|养家:目标", vendor.goal)
        assertEquals(state.people.first { it.id == "npc_vendor" }.memories, vendor.memories)
    }

    @Test
    fun emptyInventoryAndJournalStayEmpty() {
        val state = richState()
        state.inventory.clear()
        state.journal.clear()
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertTrue(restored.inventory.isEmpty())
        assertTrue(restored.journal.isEmpty())
    }

    @Test
    fun legacyJsonSaveMigratesWithoutLosingProgress() {
        val legacy = mapOf(
            "name" to "苏晚棠", "age" to "18", "background" to "落魄修士旁支",
            "year" to "1288", "month" to "2", "day" to "3", "hour" to "9", "minute" to "5",
            "location" to "青河县", "silver" to "456", "health" to "80",
            "stamina" to "70", "hunger" to "20", "literacy" to "15",
            "herbalism" to "2", "cultivation" to "9",
            "mainQuestStage" to "6", "mainQuestChoice" to "潜入",
            "journal" to "[\"旧纪事\\n第二行\",\"含\\u0041字母\"]",
            "inventory" to "{\"白米\":3,\"下品灵石\":2}",
            "marketStock" to "{\"白米\":7}",
            "marketPrices" to "{\"白米\":11}",
            "specialtyMarketStock" to "{\"下品灵石\":4}",
            "people" to "[{\"id\":\"npc_vendor\",\"mood\":70,\"fatigue\":5,\"affinity\":20," +
                "\"location\":\"集市\",\"lastMemory\":\"谈过灵石生意\",\"memories\":\"\"," +
                "\"activity\":\"看摊\",\"wealth\":99,\"goal\":\"发财\"}]"
        )
        val result = SaveCodec.decode(legacy)
        val state = result.state
        assertEquals(SaveCodec.LEGACY_SCHEMA_VERSION, result.sourceVersion)
        assertEquals("苏晚棠", state.name)
        assertEquals(456, state.silver)
        assertEquals(6, state.mainQuestStage)
        assertEquals("潜入", state.mainQuestChoice)
        // P3.6 旧档回响回填会在纪事前加一条；旧纪事本身完整保留在尾部。
        assertEquals(listOf("旧纪事\n第二行", "含A字母"), state.journal.takeLast(2))
        assertEquals(mapOf("白米" to 3, "下品灵石" to 2), state.inventory)
        assertEquals(7, state.marketStock["白米"])
        assertEquals(11, state.marketPrices["白米"])
        assertEquals(4, state.specialtyMarketStock["下品灵石"])
        // Family/childhood absent in legacy save: derived, not empty.
        assertTrue(state.family.isNotEmpty())
        assertTrue(state.childhood.isNotEmpty())
        val vendor = state.people.first { it.id == "npc_vendor" }
        assertEquals(20, vendor.affinity)
        assertEquals(99, vendor.wealth)
        // Meaningful legacy lastMemory seeds one long-term memory.
        assertEquals(1, vendor.memories.size)
    }

    @Test
    fun migrationIsIdempotentAndNeverGrantsItems() {
        val legacy = mapOf(
            "name" to "林照野", "background" to "猎户之家", "silver" to "20",
            "mainQuestStage" to "3",
            "inventory" to "{\"兽皮\":1}",
            "journal" to "[\"进山打猎\"]"
        )
        val once = SaveCodec.decode(legacy).state
        val twice = SaveCodec.decode(SaveCodec.encode(once)).state
        val thrice = SaveCodec.decode(SaveCodec.encode(twice)).state
        assertEquals(mapOf("兽皮" to 1), once.inventory)
        assertEquals(once.inventory, twice.inventory)
        assertEquals(twice.inventory, thrice.inventory)
        assertEquals(20, thrice.silver)
        assertEquals(3, thrice.mainQuestStage)
        assertEquals(once.journal, thrice.journal)
    }

    @Test
    fun existingSaveWithoutInventoryGetsNoStartingItems() {
        val legacy = mapOf("name" to "顾清和", "background" to "农户人家", "silver" to "50")
        val state = SaveCodec.decode(legacy).state
        assertTrue(state.inventory.isEmpty())
        assertEquals(50, state.silver)
        // Brand-new game (no keys at all) still gets the fresh defaults.
        val fresh = SaveCodec.decode(emptyMap())
        assertEquals(0, fresh.sourceVersion)
        assertTrue(fresh.state.inventory.isNotEmpty())
        assertTrue(fresh.state.journal.isNotEmpty())
    }

    @Test
    fun corruptBlocksFallBackIndependently() {
        val encoded = SaveCodec.encode(richState()).toMutableMap()
        encoded["inventory"] = "v2:not-a-length"
        encoded["journal"] = "[broken json"
        encoded["people"] = "v2:3:abc"
        encoded["silver"] = "很多"
        encoded["month"] = "99"
        val result = SaveCodec.decode(encoded)
        val state = result.state
        // Character, quest and market survive the corrupt blocks.
        assertEquals(7, state.mainQuestStage)
        assertEquals(9, state.marketStock["白米"])
        assertEquals(30, state.silver) // unreadable scalar falls back
        assertEquals(12, state.month) // out-of-range scalar clamps
        assertTrue(result.warnings.size >= 3)
        assertTrue(state.family.isNotEmpty())
    }

    @Test
    fun unknownFutureVersionLoadsKnownFieldsAndPreservesUnknown() {
        val encoded = SaveCodec.encode(richState()).toMutableMap()
        encoded["schemaVersion"] = "99"
        encoded["futureSystem"] = "v9:payload"
        val result = SaveCodec.decode(encoded)
        assertTrue(result.unknownVersion)
        assertEquals(99, result.sourceVersion)
        assertEquals(123, result.state.silver)
        assertEquals(7, result.state.mainQuestStage)
        assertEquals(mapOf("futureSystem" to "v9:payload"), result.unknownFields)
    }

    @Test
    fun unreadableSchemaVersionTreatedAsLegacy() {
        val legacy = mapOf(
            "schemaVersion" to "abc", "name" to "陆行舟",
            "background" to "行商之家", "silver" to "65"
        )
        val result = SaveCodec.decode(legacy)
        assertEquals(SaveCodec.LEGACY_SCHEMA_VERSION, result.sourceVersion)
        assertEquals("陆行舟", result.state.name)
        assertEquals(65, result.state.silver)
    }
}
