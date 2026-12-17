package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsequencesTest {

    @Test fun crimeRecordsKarmaAndNotoriety() {
        val s = GameState(townSecurity = 0)
        val karmaBefore = s.karma
        val out = WorldEngine.perform(s, "行窃", seed = 7)
        assertTrue(out.success)
        assertTrue(s.karma < karmaBefore)
        assertTrue(s.notoriety > 0)
    }

    @Test fun exposedMurderIssuesMultiPartyBounty() {
        // 高治安+高名声必暴露（概率上限内多次尝试至少一次）。
        var exposed: GameState? = null
        for (seed in 1..40) {
            val s = GameState(townSecurity = 100, reputation = 100)
            WorldEngine.perform(s, "杀人", seed = seed)
            if (Consequences.bounties(s).isNotEmpty()) { exposed = s; break }
        }
        assertTrue(exposed != null)
        val issuers = Consequences.bounties(exposed!!).map { it.issuer }
        assertTrue(issuers.contains("官府"))
        assertTrue(issuers.contains("江湖"))
        assertTrue(Consequences.totalBounty(exposed) > 0)
        assertTrue(exposed.reputation < 100)
    }

    @Test fun blackMarketAndBrothelConsequences() {
        val s = GameState(silver = 500)
        s.inventory["兽皮"] = 1
        var sold = false
        for (seed in 1..20) {
            val t = GameState(silver = 500)
            t.inventory["兽皮"] = 1
            val out = Consequences.blackMarket(t, "黑市销赃", seed)
            if (out.message.contains("销赃")) { sold = true; break }
        }
        assertTrue(sold)
        // 青楼听曲：花银、留白文案、有家室损名声。
        val married = GameState(silver = 100, spouseName = "林晚棠")
        val out = Consequences.brothel(married, 3)
        assertTrue(out.success)
        assertEquals(70, married.silver)
        assertTrue(married.reputation < 50)
        assertTrue(out.message.contains("不必细说"))
    }

    @Test fun affairIsImplicitAndAccounted() {
        val s = GameState(spouseName = "林晚棠")
        val out = WorldEngine.perform(s, "私通", seed = 11)
        assertTrue(out.message.contains("月上柳梢"))
        assertTrue(s.karma < 0)
    }

    @Test fun bountyHunterSettleAndSaveRoundTrip() {
        val s = GameState(notoriety = 90, reputation = 10, silver = 1000)
        s.bountyOrders += Consequences.Bounty("官府", 2000, "杀人", 1).encode()
        s.bountyOrders += Consequences.Bounty("江湖", 1500, "劫掠", 1).encode()
        assertEquals(3500, Consequences.totalBounty(s))
        val decoded = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals(90, decoded.notoriety)
        assertEquals(3500, Consequences.totalBounty(decoded))
        // 旧档默认无悬赏、名声50。
        val legacy = SaveCodec.decode(mapOf("name" to "旧人")).state
        assertEquals(50, legacy.reputation)
        assertTrue(legacy.bountyOrders.isEmpty())
    }
}
