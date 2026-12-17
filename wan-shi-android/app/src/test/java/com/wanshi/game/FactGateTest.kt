package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FactGateTest {
    private fun person(state: GameState, id: String): PersonState {
        val person = state.people.first { it.id == id }
        // WorldEngine 以日程为在场真相源；测试同步移到 NPC 当前所在地。
        state.location = ActionRules.scheduledLocation(person, state.hour)
        person.location = state.location
        return person
    }

    @Test
    fun experiencedSubjectIsAnsweredFirstHand() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = person(state, "npc_vendor")
        val answer = FactGate.answer(state, vendor, "打听生意行情")
        assertNotNull(answer)
        assertTrue(answer!!, answer.contains("亲历"))
        assertFalse(answer.contains("传闻"))
    }

    @Test
    fun unknownSubjectIsAdmittedNotInvented() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val farmer = person(state, "npc_farmer")
        // A farmer has no cultivation/fair knowledge seeded.
        val answer = FactGate.answer(state, farmer, "打听修仙坊市的消息")
        assertNotNull(answer)
        assertTrue(answer!!, answer.contains("不知道"))
        assertTrue(answer.contains("不敢乱讲"))
    }

    @Test
    fun rumourCarriesSourceCredibilityAndAge() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = person(state, "npc_vendor")
        FactGate.ensure(state)
        state.day += 5
        val answer = FactGate.answer(state, vendor, "打听临江府商行的消息")
        assertNotNull(answer)
        assertTrue(answer!!, answer.contains("传闻"))
        assertTrue(answer.contains("过往客商"))
        assertTrue(answer.contains("可信度约45%"))
        assertTrue(answer.contains("5日前"))
    }

    @Test
    fun rumourCredibilityDecaysAndGoesStale() {
        val entry = KnowledgeEntry(
            "临江府", "商行收药材", KnowledgeKind.HEARD, "客商", 60, 10
        )
        assertEquals(60, entry.effectiveCredibility(10))
        assertEquals(40, entry.effectiveCredibility(20))
        assertFalse(entry.isStale(20))
        assertTrue(entry.isStale(60))
        val experienced = entry.copy(kind = KnowledgeKind.EXPERIENCED)
        assertEquals(60, experienced.effectiveCredibility(1000))
        assertFalse(experienced.isStale(1000))
    }

    @Test
    fun sensitiveQuestTopicOnlyYieldsVagueRumour() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = person(state, "npc_vendor")
        val answer = FactGate.answer(state, vendor, "打听玄色印记的消息")
        assertNotNull(answer)
        assertTrue(answer!!, answer.contains("传闻"))
        // The main-quest source (Linjiang trading house) is not leaked
        // through the rumour layer; stage 7 keeps its own gate.
        assertFalse(answer.contains("临江府"))
        assertFalse(answer.contains("货单残页"))
    }

    @Test
    fun playerToldFactBecomesHeardNotExperienced() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val farmer = person(state, "npc_farmer")
        FactGate.learnFromPlayer(state, farmer, "我听说临江府商行在收药材")
        val entry = FactGate.lookup(state, farmer, "临江府")
        assertNotNull(entry)
        assertEquals(KnowledgeKind.HEARD, entry!!.kind)
        assertEquals("你亲口告诉我", entry.source)
    }

    @Test
    fun encodeDecodeRoundTripsAndCorruptDecodesEmpty() {
        val state = GameState(location = "集市", hour = 10)
        person(state, "npc_vendor")
        FactGate.ensure(state)
        val decoded = FactGate.decode(FactGate.encode(state.npcKnowledge))
        assertEquals(
            state.npcKnowledge["npc_vendor"]!!.size,
            decoded["npc_vendor"]!!.size
        )
        assertTrue(decoded["npc_vendor"]!!.any { it.kind == KnowledgeKind.EXPERIENCED })
        assertTrue(FactGate.decode(null).isEmpty())
        assertTrue(FactGate.decode("garbage").isEmpty())
    }

    @Test
    fun oldSaveDerivesKnowledgeAndRoundTripPreservesRumours() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = person(state, "npc_vendor")
        FactGate.learnFromPlayer(state, vendor, "我听说山中古观夜里有人")
        val encoded = SaveCodec.encode(state).toMutableMap()
        val restored = SaveCodec.decode(encoded).state
        val restoredVendor = restored.people.first { it.id == "npc_vendor" }
        assertNotNull(FactGate.lookup(restored, restoredVendor, "山中古观"))
        // Pre-P2.3 save: no npcKnowledge key -> seeded from occupation.
        encoded.remove("npcKnowledge")
        val legacy = SaveCodec.decode(encoded).state
        val legacyVendor = legacy.people.first { it.id == "npc_vendor" }
        val seeded = FactGate.lookup(legacy, legacyVendor, "市集行情")
        assertNotNull(seeded)
        assertEquals(KnowledgeKind.EXPERIENCED, seeded!!.kind)
    }

    @Test
    fun engineNewsAnswerIsFactGated() {
        val state = GameState(location = "柳溪镇", hour = 10)
        person(state, "npc_farmer")
        val outcome = WorldEngine.perform(
            state, "询问赵伯：打听修仙坊市的消息", seed = 3
        )
        assertTrue(outcome.message, outcome.message.contains("不知道"))
        // Non-factual chat is untouched by the gate.
        assertNull(FactGate.answer(state, person(state, "npc_farmer"), "随意聊聊"))
    }
}
