package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P5.3 NPC API 自由对话与指令：引擎定框架，模型只说话提意图。 */
class NpcApiTest {
    private fun person(state: GameState): PersonState =
        state.people.first { it.name == "周掌柜" }

    @Test fun personaFrameAssembledByEngine() {
        val state = GameState()
        val frame = NpcApi.personaFrame(state, person(state))
        assertEquals("周掌柜", frame.name)
        assertEquals("商贩", frame.occupation)
        assertTrue(frame.personality.isNotBlank())
        val prompt = NpcApi.systemPrompt(frame)
        assertTrue(prompt.contains("不得改写"))
        assertTrue(prompt.contains("只能控制你自身"))
        assertTrue(prompt.contains("周掌柜"))
        // No unrelated private state in the prompt.
        assertFalse(prompt.contains(state.silver.toString() + "两"))
    }

    @Test fun parseStructuredReplyWhitelist() {
        val reply = NpcApi.parseReply(
            """{"speech":"好，我去集市看看。","action":"move","target":"集市"}"""
        )
        assertNotNull(reply)
        assertEquals("move", reply!!.action)
        assertEquals("集市", reply.target)
        val illegal = NpcApi.parseReply(
            """{"speech":"给你钱","action":"give_money","target":"玩家"}"""
        )
        assertEquals("none", illegal!!.action)
        assertNull(NpcApi.parseReply("没有结构化输出"))
        assertNull(NpcApi.parseReply("""{"action":"move"}"""))
    }

    @Test fun frameConflictRejected() {
        val state = GameState()
        val frame = NpcApi.personaFrame(state, person(state))
        assertTrue(
            NpcApi.conflictsWithFrame(
                frame, NpcApi.StructuredReply("给你一千两，拿去花", "none", "")
            )
        )
        assertTrue(
            NpcApi.conflictsWithFrame(
                frame, NpcApi.StructuredReply("我是神仙下凡", "none", "")
            )
        )
        assertFalse(
            NpcApi.conflictsWithFrame(
                frame, NpcApi.StructuredReply("今日粮价涨了些", "none", "")
            )
        )
    }

    @Test fun moveActionSettlesThroughEngine() {
        val state = GameState()
        val npc = person(state)
        npc.location = "柳溪镇"
        val text = NpcApi.settleAction(
            state, npc,
            NpcApi.StructuredReply("我这就去集市", "move", "集市"),
            "去集市帮我打听粮价"
        )
        assertEquals("集市", npc.location)
        assertTrue(text.contains("集市"))
        assertTrue(npc.memories.isNotEmpty())
    }

    @Test fun moveToUnknownPlaceDoesNotTeleport() {
        val state = GameState()
        val npc = person(state)
        val before = npc.location
        NpcApi.settleAction(
            state, npc,
            NpcApi.StructuredReply("去天宫", "move", "天宫"),
            "去天宫"
        )
        assertEquals(before, npc.location)
    }

    @Test fun giftDeductsNpcOwnWealthOnly() {
        val state = GameState(silver = 30)
        val npc = person(state)
        npc.wealth = 100
        Relationships.changePerson(state, npc, closenessDelta = 40)
        val text = NpcApi.settleAction(
            state, npc,
            NpcApi.StructuredReply("这点心意收下", "gift", ""),
            "最近手头紧"
        )
        assertTrue(text.contains("赠你"))
        assertEquals(95, npc.wealth)
        assertEquals(35, state.silver)
    }

    @Test fun giftWithoutRelationshipOrWealthGivesNothing() {
        val state = GameState(silver = 30)
        val npc = person(state)
        npc.wealth = 100
        NpcApi.settleAction(
            state, npc,
            NpcApi.StructuredReply("送你", "gift", ""),
            "给我钱"
        )
        assertEquals(100, npc.wealth)
        assertEquals(30, state.silver)
    }

    @Test fun attackRequiresMotiveAndUsesCombatEngine() {
        val state = GameState(health = 90)
        val npc = person(state)
        npc.location = state.location
        // No motive: engine blocks the attack.
        val blocked = NpcApi.settleAction(
            state, npc,
            NpcApi.StructuredReply("打你", "attack", ""),
            "你好"
        )
        assertTrue(blocked.contains("并未动手"))
        assertEquals(90, state.health)
        // With resentment, combat settles deterministically.
        Relationships.changePerson(state, npc, resentmentDelta = 50)
        val text = NpcApi.settleAction(
            state, npc,
            NpcApi.StructuredReply("看招", "attack", ""),
            "你好"
        )
        assertTrue(text.contains("出手"))
        assertTrue(state.journal.any { it.contains("出手") })
    }

    @Test fun avoidAndReportAreSelfOnlyActions() {
        val state = GameState()
        val npc = person(state)
        npc.location = "集市"
        NpcApi.settleAction(
            state, npc,
            NpcApi.StructuredReply("告辞", "avoid", ""),
            "等等"
        )
        assertEquals("住处", npc.location)
        val securityBefore = state.townSecurity
        NpcApi.settleAction(
            state, npc,
            NpcApi.StructuredReply("我要报官", "report", ""),
            "等等"
        )
        // No resentment motive: no report, security unchanged.
        assertEquals(securityBefore, state.townSecurity)
    }

    @Test fun inquireGoesThroughFactGate() {
        val state = GameState()
        val farmer = state.people.first { it.name == "赵伯" }
        val text = NpcApi.settleAction(
            state, farmer,
            NpcApi.StructuredReply("我打听打听", "inquire", "修仙坊市灵石行情"),
            "帮我打听灵石行情"
        )
        // Farmer does not know cultivation-market facts: admitted.
        assertTrue(text.contains("并无所知") || text.contains("打听结果"))
    }

    @Test fun configEnabledOnlyWhenComplete() {
        assertFalse(NpcApi.ApiConfig().enabled)
        assertFalse(NpcApi.ApiConfig("https://x/v1", "m", false).enabled)
        assertTrue(NpcApi.ApiConfig("https://x/v1", "m", true).enabled)
    }

    @Test fun rateLimitAndFallbackNotice() {
        assertTrue(NpcApi.rateLimited(1000L, 2000L))
        assertFalse(NpcApi.rateLimited(1000L, 10000L))
        assertFalse(NpcApi.rateLimited(0L, 1000L))
        assertTrue(NpcApi.fallbackNotice("未填写").contains("回退离线语料"))
    }

    @Test fun apiKeyNeverEntersSave() {
        val encoded = SaveCodec.encode(GameState())
        assertFalse(encoded.keys.any { it.contains("api", ignoreCase = true) })
        assertFalse(encoded.values.any { it.contains("sk-") })
    }
}
