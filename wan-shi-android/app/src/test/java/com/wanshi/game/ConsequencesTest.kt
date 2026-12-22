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

    @Test fun blackMarketStonesSaturateAtMaxNotWrap() {
        // 脏档下品灵石MAX买禁物成功后仍MAX不回绕为负,付银不反消失。
        var saturated: GameState? = null
        for (seed in 1..40) {
            val t = GameState(silver = 500)
            t.inventory["下品灵石"] = Int.MAX_VALUE
            if (Consequences.blackMarket(t, "黑市买禁物", seed).success) {
                saturated = t; break
            }
        }
        assertTrue(saturated != null)
        assertEquals(Int.MAX_VALUE, saturated!!.inventory["下品灵石"])
        assertEquals(300, saturated.silver)
        var normal: GameState? = null
        for (seed in 1..40) {
            val t = GameState(silver = 500)
            t.inventory["下品灵石"] = 5
            if (Consequences.blackMarket(t, "黑市买禁物", seed).success) {
                normal = t; break
            }
        }
        assertTrue(normal != null)
        assertEquals(7, normal!!.inventory["下品灵石"])
        assertEquals(300, normal.silver)
    }

    @Test fun blackMarketSaleNotorietyNearMaxSaturatesWithoutWrap() {
        // 1583:黑市销赃恶名+3,脏档notoriety近MAX旧+=
        // 翻负,悬赏/围剿阈值失效。钳MAX,正常逐点不变。
        // 黑吃黑18%须扫种子找销赃成功,每种子新状态。
        fun sale(notoriety: Int): GameState {
            for (seed in 1..100) {
                val s = GameState(notoriety = notoriety, silver = 500)
                s.inventory["兽皮"] = 1
                val out = Consequences.blackMarket(s, "黑市销赃", seed)
                if (out.message.contains("黑市销赃")) {
                    assertTrue(out.success)
                    assertTrue(s.silver > 500)
                    assertTrue(s.inventory.isEmpty())
                    return s
                }
            }
            throw AssertionError("销赃成功种子未找到")
        }
        assertEquals(Int.MAX_VALUE, sale(Int.MAX_VALUE - 1).notoriety)
        assertEquals(Int.MAX_VALUE, sale(Int.MAX_VALUE - 3).notoriety)
        assertEquals(Int.MAX_VALUE, sale(Int.MAX_VALUE).notoriety)
        assertEquals(3, sale(0).notoriety)
        assertEquals(-47, sale(-50).notoriety)
    }

    @Test fun settleDayHunterRepelNotorietyNearMaxSaturatesWithoutWrap() {
        // 1595:settleDay赏金猎人击退恶名+5,脏档notoriety
        // 近MAX旧+=翻负,悬赏/围剿阈值失效。钳MAX,
        // 正常逐点不变。猎杀概率上限0.35须扫日期找击退。
        fun repel(notoriety: Int): GameState {
            for (day in 1..60) {
                val s = GameState(notoriety = notoriety, silver = 500,
                    martialPower = 200, day = day)
                s.bountyOrders.add("官府|100000|杀人|0")
                val msgs = Consequences.settleDay(s)
                if (msgs.any { it.contains("赏金猎人夜袭") }) {
                    assertEquals(500, s.silver)
                    return s
                }
            }
            throw AssertionError("赏金猎人击退日期未找到")
        }
        assertEquals(Int.MAX_VALUE, repel(Int.MAX_VALUE - 1).notoriety)
        assertEquals(Int.MAX_VALUE, repel(Int.MAX_VALUE - 5).notoriety)
        assertEquals(Int.MAX_VALUE, repel(Int.MAX_VALUE).notoriety)
        assertEquals(5, repel(0).notoriety)
        assertEquals(-45, repel(-50).notoriety)
    }
}
