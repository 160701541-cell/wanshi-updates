package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NpcMemoryTest {
    private fun vendorAt(state: GameState): PersonState {
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = state.location
        return vendor
    }

    @Test
    fun conversationsAccumulateByTopicAndAreRecalled() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = vendorAt(state)

        val first = WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 17)
        assertTrue(first.success)
        assertFalse(first.message.contains("还记着"))
        assertEquals(1, vendor.memories.size)
        assertEquals("生意买卖", vendor.memories.single().category)

        WorldEngine.perform(state, "询问周掌柜：打听消息", seed = 18)
        assertEquals(2, vendor.memories.size)

        // Returning to an earlier topic is recognised, and refreshes the
        // existing entry instead of duplicating it.
        val again = WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 19)
        assertTrue(again.message, again.message.contains("还记着"))
        assertEquals(2, vendor.memories.size)
        val business = vendor.memories.first { it.category == "生意买卖" }
        assertEquals(2, business.count)
        assertEquals("生意买卖", vendor.memories.last().category)

        val third = WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 20)
        assertTrue(third.message, third.message.contains("提过几次"))
        assertEquals(3, vendor.memories.first { it.category == "生意买卖" }.count)
    }

    @Test
    fun memoriesSurviveSaveRoundTrip() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = vendorAt(state)
        WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 17)
        WorldEngine.perform(state, "询问周掌柜：家里近况如何", seed = 18)
        vendor.memories.add(NpcMemory("其他话题", "含\u001F分隔\u001E与\n换行\\反斜杠", 2, 3, "大晟历1286年1月1日", "柳溪镇"))

        val restored = NpcMemories.decode(NpcMemories.encode(vendor.memories))
        assertEquals(vendor.memories, restored)
        // The restore path used by MainActivity prefers encoded data.
        assertEquals(vendor.memories, NpcMemories.restore(NpcMemories.encode(vendor.memories), "尚未与你相识"))
    }

    @Test
    fun oldSaveSeedsMemoryFromLastMemoryOnlyWhenMeaningful() {
        val legacy = "你在大晟历1286年1月2日于集市与周掌柜交谈"
        val seeded = NpcMemories.restore(null, legacy)
        assertEquals(1, seeded.size)
        assertEquals(legacy, seeded.single().note)

        // Missing/corrupt data plus simulation filler must not invent history.
        assertTrue(NpcMemories.restore(null, "尚未与你相识").isEmpty())
        assertTrue(NpcMemories.restore("", "今日忙于自己的生活").isEmpty())
        assertTrue(NpcMemories.restore("garbage", "今日劳累，打算早些休息").isEmpty())
        assertTrue(NpcMemories.decode("v9\u001E生意买卖\u001F谈谈生意").isEmpty())
        // Corrupt data with a real legacy memory still seeds from lastMemory.
        assertEquals(1, NpcMemories.restore("garbage", legacy).size)
    }

    @Test
    fun memoryCapEvictsLeastImportantOldestFirst() {
        val person = PersonState("npc_test", "测试人", "商贩")
        NpcMemories.remember(person, "拜托你帮忙留意一批货", "第一日", "集市")
        repeat(14) { index ->
            NpcMemories.remember(person, "近况如何之" + index, "第" + index + "日", "柳溪镇")
        }
        assertEquals(NpcMemories.MAX_PER_NPC, person.memories.size)
        // The important request survives; the oldest small talk is forgotten.
        assertTrue(person.memories.any { it.category == "请托之事" })
        assertFalse(person.memories.any { it.note == "近况如何之0" })
        assertTrue(person.memories.any { it.note == "近况如何之13" })
        // Encoding also enforces the cap.
        assertEquals(NpcMemories.MAX_PER_NPC, NpcMemories.decode(NpcMemories.encode(person.memories)).size)
    }

    @Test
    fun affinityTierBoundariesAreStable() {
        assertEquals("交恶", DialogueLibrary.affinityTier(-10))
        assertEquals("陌生", DialogueLibrary.affinityTier(0))
        assertEquals("点头之交", DialogueLibrary.affinityTier(5))
        assertEquals("相识", DialogueLibrary.affinityTier(20))
        assertEquals("熟络", DialogueLibrary.affinityTier(40))
        assertEquals("亲近", DialogueLibrary.affinityTier(70))
        assertEquals("至亲至信", DialogueLibrary.affinityTier(90))
        assertEquals("至亲至信", DialogueLibrary.affinityTier(100))
    }
}
