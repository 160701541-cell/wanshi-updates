package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogueConsequencesTest {
    private fun person(state: GameState, id: String): PersonState {
        val person = state.people.first { it.id == id }
        person.location = state.location
        return person
    }

    @Test
    fun fulfilledPromiseRaisesTrustOnce() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = person(state, "npc_vendor")
        WorldEngine.perform(state, "询问周掌柜：我答应你下次给你带些好茶", seed = 3)
        val trustBefore = Relationships.ofPerson(state, vendor).trust
        val kept = WorldEngine.perform(state, "询问周掌柜：兑现承诺，茶带来了", seed = 4)
        assertTrue(kept.message, kept.message.contains("说话算话"))
        val trustAfter = Relationships.ofPerson(state, vendor).trust
        assertTrue(trustAfter > trustBefore)
        // Saying it again does not farm trust a second time.
        WorldEngine.perform(state, "询问周掌柜：兑现承诺，茶带来了", seed = 5)
        assertEquals(trustAfter, Relationships.ofPerson(state, vendor).trust)
    }

    @Test
    fun promiseDueDateIsParsedFromWords() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = person(state, "npc_vendor")
        val promise = DialogueContexts.recordTopic(
            state, vendor, "我答应你三天后给你带茶"
        )
        assertNotNull(promise)
        assertEquals(
            Relationships.absoluteDay(state) + 3, promise!!.dueDay
        )
    }

    @Test
    fun overduePromiseDamagesTrustOnce() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = person(state, "npc_vendor")
        DialogueContexts.recordPromise(state, vendor, "三日后还清赊账", dueInDays = 3)
        Relationships.changePerson(state, vendor, trustDelta = 30)
        val trustBefore = Relationships.ofPerson(state, vendor).trust
        state.day += 5
        val lines = DialogueConsequences.settleOverdue(state)
        assertEquals(1, lines.size)
        assertTrue(lines.single().contains("失信"))
        val relationship = Relationships.ofPerson(state, vendor)
        assertTrue(relationship.trust < trustBefore)
        assertTrue(relationship.resentment > 0)
        // Settling again does not punish twice.
        assertTrue(DialogueConsequences.settleOverdue(state).isEmpty())
        assertEquals(relationship.resentment,
            Relationships.ofPerson(state, vendor).resentment)
    }

    @Test
    fun leakSurfacesWhenVictimIsNextMet() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = person(state, "npc_vendor")
        vendor.location = "集市"
        val herbalist = state.people.first { it.id == "npc_herbalist" }
        herbalist.location = "镇外田地"
        // Trusted enough for a sensitive topic.
        Relationships.changePerson(state, vendor, closenessDelta = 20, trustDelta = 20)
        val told = WorldEngine.perform(
            state, "询问周掌柜：私下告诉你林婶的秘密", seed = 3
        )
        assertTrue(told.message, told.message.contains("泄密"))
        // Victim has not found out yet.
        assertEquals(0, Relationships.ofPerson(state, herbalist).resentment)
        state.location = "镇外田地"
        herbalist.location = "镇外田地"
        val faced = WorldEngine.perform(state, "询问林婶：谈谈近况如何", seed = 4)
        assertTrue(faced.message, faced.message.contains("泄密被知晓"))
        assertTrue(Relationships.ofPerson(state, herbalist).resentment > 0)
        // And it only settles once.
        val resentment = Relationships.ofPerson(state, herbalist).resentment
        WorldEngine.perform(state, "询问林婶：谈谈近况如何", seed = 5)
        assertEquals(resentment, Relationships.ofPerson(state, herbalist).resentment)
    }

    @Test
    fun repeatQuestioningEscalatesToRefusal() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = person(state, "npc_vendor")
        WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 3)
        WorldEngine.perform(state, "询问周掌柜：生意价钱如何", seed = 4)
        val third = WorldEngine.perform(state, "询问周掌柜：生意行情如何", seed = 5)
        assertTrue(third.message, third.message.contains("厌烦"))
        val resentment = Relationships.ofPerson(state, vendor).resentment
        assertTrue(resentment > 0)
        WorldEngine.perform(state, "询问周掌柜：谈谈生意买卖", seed = 6)
        // 防刷：继续连问怨恨继续涨，不再每天只罚一次。
        assertTrue(Relationships.ofPerson(state, vendor).resentment > resentment)
    }

    @Test
    fun likedGiftRaisesRelationshipAndConsumesItem() {
        val state = GameState(location = "书斋", hour = 10)
        val scholar = person(state, "npc_scholar")
        state.inventory["宣纸"] = 2
        val closenessBefore = Relationships.ofPerson(state, scholar).closeness
        val outcome = WorldEngine.perform(state, "送宣纸给许秀才", seed = 3)
        assertTrue(outcome.message, outcome.message.contains("投其所好"))
        assertEquals(1, state.inventory["宣纸"])
        assertTrue(Relationships.ofPerson(state, scholar).closeness > closenessBefore)
        assertTrue(scholar.memories.any { it.note.contains("宣纸") })
    }

    @Test
    fun giftDailyCapAndRefusalsDoNotConsume() {
        val state = GameState(location = "书斋", hour = 10)
        person(state, "npc_scholar")
        state.inventory["宣纸"] = 2
        WorldEngine.perform(state, "送宣纸给许秀才", seed = 3)
        val second = WorldEngine.perform(state, "送宣纸给许秀才", seed = 4)
        assertFalse(second.success)
        assertTrue(second.message, second.message.contains("今日已赠礼"))
        assertEquals(1, state.inventory["宣纸"])
        // No item in bag: refused, nothing consumed.
        val missing = WorldEngine.perform(state, "送毛笔给许秀才", seed = 5)
        assertFalse(missing.success)
        assertEquals(1, state.inventory["宣纸"])
    }

    @Test
    fun dislikedGiftIsAcceptedWithoutGain() {
        val state = GameState(location = "书斋", hour = 10)
        val scholar = person(state, "npc_scholar")
        state.inventory["弓箭"] = 1
        val closenessBefore = Relationships.ofPerson(state, scholar).closeness
        val outcome = WorldEngine.perform(state, "送弓箭给许秀才", seed = 3)
        assertTrue(outcome.message, outcome.message.contains("并不合意"))
        assertEquals(0, state.inventory["弓箭"])
        assertEquals(closenessBefore, Relationships.ofPerson(state, scholar).closeness)
    }

    @Test
    fun consequencesPersistThroughSaveRoundTrip() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = person(state, "npc_vendor")
        DialogueContexts.recordPromise(state, vendor, "三日后还清赊账", dueInDays = 3)
        state.day += 5
        DialogueConsequences.settleOverdue(state)
        state.inventory["清茶"] = 1
        WorldEngine.perform(state, "送清茶给周掌柜", seed = 3)
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        val restoredVendor = restored.people.first { it.id == "npc_vendor" }
        val context = DialogueContexts.of(restored, restoredVendor)
        assertTrue(context.promises.single().overduePenalized)
        assertEquals(Relationships.absoluteDay(state), context.lastGiftDay)
        // No double penalty after reload.
        assertTrue(DialogueConsequences.settleOverdue(restored).isEmpty())
    }

    @Test
    fun legacyV1ContextStillDecodes() {
        val sep = "\u001F"
        val record = listOf(
            "npc_vendor", "1", "谈谈生意", "0", "1",
            "下次带茶", "1", "4", "0", "0", "0"
        ).joinToString(sep)
        val decoded = DialogueContexts.decode("v1\u001E" + record)
        val context = decoded["npc_vendor"]
        assertNotNull(context)
        assertEquals(1, context!!.openPromises().size)
        assertFalse(context.promises.single().rewarded)
        assertNull(DialogueContexts.decode("v9\u001E" + record)["npc_vendor"])
    }
}
