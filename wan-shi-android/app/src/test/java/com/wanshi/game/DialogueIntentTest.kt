package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogueIntentTest {
    private fun vendorAt(state: GameState): PersonState {
        val vendor = state.people.first { it.id == "npc_vendor" }
        // WorldEngine 以日程为在场真相源；测试同步移到 NPC 当前所在地。
        state.location = ActionRules.scheduledLocation(vendor, state.hour)
        vendor.location = state.location
        return vendor
    }

    @Test
    fun classifiesEachIntent() {
        assertEquals(DialogueIntent.GREETING, DialogueIntents.classify("你好，久仰大名"))
        assertEquals(DialogueIntent.RECENT, DialogueIntents.classify("近来可好"))
        assertEquals(DialogueIntent.NEWS, DialogueIntents.classify("打听消息"))
        assertEquals(DialogueIntent.BUSINESS, DialogueIntents.classify("谈谈生意"))
        assertEquals(DialogueIntent.HELP, DialogueIntents.classify("想请你帮忙"))
        assertEquals(DialogueIntent.INVITE, DialogueIntents.classify("邀请你一起去集市"))
        assertEquals(DialogueIntent.QUESTION, DialogueIntents.classify("为什么价钱涨了"))
        assertEquals(DialogueIntent.APOLOGY, DialogueIntents.classify("上次的事我向你道歉"))
        assertEquals(DialogueIntent.PROMISE, DialogueIntents.classify("我答应你下次给你带茶"))
        assertEquals(DialogueIntent.CHAT, DialogueIntents.classify(""))
        assertEquals(DialogueIntent.CHAT, DialogueIntents.classify("随意聊聊"))
    }

    @Test
    fun unclassifiableTopicIsUnknownNotPretended() {
        assertEquals(DialogueIntent.UNKNOWN, DialogueIntents.classify("紫微垣的星象如何排列"))
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        val affinityBefore = vendor.affinity
        val outcome = WorldEngine.perform(
            state, "询问周掌柜：紫微垣的星象如何排列", seed = 7
        )
        assertFalse(outcome.success)
        assertTrue(outcome.message, outcome.message.contains("没听明白"))
        assertTrue(outcome.message, outcome.message.contains("话题未明"))
        assertEquals(affinityBefore, vendor.affinity)
        assertTrue(vendor.memories.isEmpty())
    }

    @Test
    fun inviteFromNearStrangerIsDeclinedWithReason() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        val outcome = WorldEngine.perform(state, "询问周掌柜：邀请你一起去集市", seed = 7)
        assertFalse(outcome.success)
        assertTrue(outcome.message, outcome.message.contains("关系尚浅"))
        // Once familiar, the same invitation is accepted.
        Relationships.changePerson(state, vendor, closenessDelta = 10, trustDelta = 10)
        val accepted = WorldEngine.perform(state, "询问周掌柜：邀请你一起去集市", seed = 8)
        assertTrue(accepted.message, accepted.success)
    }

    @Test
    fun helpRefusedWhileResentmentHigh() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        Relationships.changePerson(state, vendor, resentmentDelta = 40)
        val outcome = WorldEngine.perform(state, "询问周掌柜：想请你帮忙", seed = 7)
        assertFalse(outcome.success)
        assertTrue(outcome.message, outcome.message.contains("心怀怨恨"))
    }

    @Test
    fun sensitiveTopicStillGatedByTrust() {
        val state = GameState(location = "柳溪镇", hour = 10)
        vendorAt(state)
        val outcome = WorldEngine.perform(state, "询问周掌柜：玄色印记的秘密", seed = 7)
        assertFalse(outcome.success)
        assertTrue(outcome.message, outcome.message.contains("信任不足"))
    }

    @Test
    fun apologyReducesResentment() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        Relationships.changePerson(state, vendor, resentmentDelta = 20)
        val outcome = WorldEngine.perform(state, "询问周掌柜：上次的事我向你道歉", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertEquals(16, Relationships.ofPerson(state, vendor).resentment)
    }

    @Test
    fun questioningWithoutTrustBreedsResentment() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        val outcome = WorldEngine.perform(state, "询问周掌柜：为什么价钱涨了", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertEquals(2, Relationships.ofPerson(state, vendor).resentment)
    }

    @Test
    fun greetingGainCannotBeFarmedInsideCooldown() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        WorldEngine.perform(state, "询问周掌柜：你好", seed = 7)
        val afterFirst = Relationships.ofPerson(state, vendor).closeness
        WorldEngine.perform(state, "询问周掌柜：你好", seed = 8)
        WorldEngine.perform(state, "询问周掌柜：你好", seed = 9)
        assertEquals(afterFirst, Relationships.ofPerson(state, vendor).closeness)
    }

    @Test
    fun effectTableHonoursCooldownAndTrust() {
        val trusted = RelationshipState(
            fromId = "player", toId = "npc_vendor", kind = "npc",
            closeness = 20, trust = 20, respect = 0, resentment = 0
        )
        assertEquals(
            1, DialogueIntents.effect(DialogueIntent.QUESTION, trusted, 0, false).respectDelta
        )
        assertEquals(
            0, DialogueIntents.effect(DialogueIntent.INVITE, trusted, 0, true).closenessDelta
        )
        assertEquals(
            -4,
            DialogueIntents.effect(
                DialogueIntent.APOLOGY,
                trusted.copy(resentment = 10), 0, false
            ).resentmentDelta
        )
    }

    @Test
    fun gatePassesOrdinaryIntents() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = vendorAt(state)
        val relationship = Relationships.ofPerson(state, vendor)
        assertNull(DialogueIntents.gate(DialogueIntent.NEWS, vendor, relationship))
        assertNull(DialogueIntents.gate(DialogueIntent.GREETING, vendor, relationship))
        assertNotNull(DialogueIntents.gate(DialogueIntent.INVITE, vendor, relationship))
    }
}
