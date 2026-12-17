package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogueContextTest {
    private fun vendorAt(state: GameState): PersonState {
        val vendor = state.people.first { it.id == "npc_vendor" }
        // WorldEngine 以日程为在场真相源；测试同步移到 NPC 当前所在地。
        state.location = ActionRules.scheduledLocation(vendor, state.hour)
        vendor.location = state.location
        return vendor
    }

    @Test
    fun recentTopicsAndFactsAccumulatePerNpc() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        DialogueContexts.recordTopic(state, vendor, "谈谈生意")
        DialogueContexts.recordTopic(state, vendor, "我是从青河县来的")
        val context = DialogueContexts.of(state, vendor)
        assertEquals(listOf("谈谈生意", "我是从青河县来的"), context.recentTopics)
        assertTrue(context.knownFacts.any { it.contains("青河县") })
        // Repeating a topic moves it to most-recent instead of duplicating.
        DialogueContexts.recordTopic(state, vendor, "谈谈生意")
        assertEquals(listOf("我是从青河县来的", "谈谈生意"), context.recentTopics)
    }

    @Test
    fun contextsAreIsolatedBetweenNpcs() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        val scholar = state.people.first { it.id == "npc_scholar" }
        DialogueContexts.recordTopic(state, vendor, "谈谈生意")
        assertTrue(DialogueContexts.of(state, vendor).recentTopics.isNotEmpty())
        assertTrue(DialogueContexts.of(state, scholar).recentTopics.isEmpty())
        assertTrue(DialogueContexts.of(state, scholar).knownFacts.isEmpty())
    }

    @Test
    fun cooldownNoticesAskingAgainTooSoon() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        val day = Relationships.absoluteDay(state)
        val before = DialogueContexts.cooldown(
            DialogueContexts.of(state, vendor), "谈谈生意", day
        )
        assertFalse(before.askedBefore)
        assertFalse(before.coolingDown)
        DialogueContexts.recordTopic(state, vendor, "谈谈生意")
        val sameDay = DialogueContexts.cooldown(
            DialogueContexts.of(state, vendor), "生意价钱如何", day
        )
        assertTrue(sameDay.askedBefore)
        assertTrue(sameDay.coolingDown)
        assertEquals(1, sameDay.askCount)
        val later = DialogueContexts.cooldown(
            DialogueContexts.of(state, vendor), "谈谈生意",
            day + DialogueContexts.COOLDOWN_DAYS + 1
        )
        assertFalse(later.coolingDown)
        // A different category is not on cooldown.
        val other = DialogueContexts.cooldown(
            DialogueContexts.of(state, vendor), "打听消息", day
        )
        assertFalse(other.coolingDown)
    }

    @Test
    fun promiseIsRecordedAndFulfilledInConversation() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        val made = DialogueContexts.recordTopic(state, vendor, "我答应你下次给你带些好茶")
        assertNotNull(made)
        assertEquals(1, DialogueContexts.of(state, vendor).openPromises().size)
        val kept = DialogueContexts.recordTopic(state, vendor, "兑现承诺，茶带来了")
        assertNotNull(kept)
        assertTrue(kept!!.fulfilled)
        assertTrue(DialogueContexts.of(state, vendor).openPromises().isEmpty())
    }

    @Test
    fun overduePromiseIsMentionedInContextLine() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        DialogueContexts.recordPromise(state, vendor, "三日后还清赊账", dueInDays = 3)
        assertNull(DialogueContexts.contextLine(state, vendor, "谈谈生意")?.takeIf {
            it.contains("日子已经过了")
        })
        state.day += 5
        val line = DialogueContexts.contextLine(state, vendor, "谈谈生意")
        assertNotNull(line)
        assertTrue(line!!.contains("日子已经过了"))
    }

    @Test
    fun encodeDecodeRoundTrips() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        DialogueContexts.recordTopic(state, vendor, "谈谈生意：价钱|特殊\\字符")
        DialogueContexts.recordPromise(state, vendor, "下次带茶", dueInDays = 2)
        val encoded = DialogueContexts.encode(state.dialogueContexts)
        val decoded = DialogueContexts.decode(encoded)
        val restored = decoded["npc_vendor"]
        assertNotNull(restored)
        assertEquals(
            DialogueContexts.of(state, vendor).recentTopics, restored!!.recentTopics
        )
        assertEquals(1, restored.openPromises().size)
        assertEquals("下次带茶", restored.openPromises().single().text)
        assertEquals(1, restored.topicAskCounts["生意买卖"])
    }

    @Test
    fun corruptDataDecodesEmpty() {
        assertTrue(DialogueContexts.decode(null).isEmpty())
        assertTrue(DialogueContexts.decode("garbage").isEmpty())
        assertTrue(DialogueContexts.decode("v1\u001Enpc_vendor\u001F99").isEmpty())
    }

    @Test
    fun oldSaveDerivesContextFromMemories() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        NpcMemories.remember(vendor, "谈谈生意", state.dateText(), state.location)
        // Simulate a pre-P2.1 save: no dialogueContexts key at all.
        val encoded = SaveCodec.encode(state).toMutableMap()
        encoded.remove("dialogueContexts")
        val restored = SaveCodec.decode(encoded).state
        val restoredVendor = restored.people.first { it.id == "npc_vendor" }
        val context = DialogueContexts.of(restored, restoredVendor)
        assertTrue(context.recentTopics.contains("谈谈生意"))
        assertTrue(context.knownFacts.isNotEmpty())
    }

    @Test
    fun saveRoundTripPreservesPromisesAndCooldowns() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        WorldEngine.perform(state, "询问周掌柜：我答应你下次给你带些好茶", seed = 3)
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        val restoredVendor = restored.people.first { it.id == "npc_vendor" }
        val context = DialogueContexts.of(restored, restoredVendor)
        assertEquals(1, context.openPromises().size)
        assertTrue(context.recentTopics.isNotEmpty())
        assertTrue(context.topicLastAskedDay.isNotEmpty())
    }

    @Test
    fun repeatedQuestionInConversationIsNoticed() {
        val state = GameState(location = "柳溪镇", hour = 10)
        vendorAt(state)
        WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 5)
        val again = WorldEngine.perform(state, "询问周掌柜：生意价钱如何", seed = 6)
        assertTrue(again.message, again.message.contains("已经问过"))
    }
}
