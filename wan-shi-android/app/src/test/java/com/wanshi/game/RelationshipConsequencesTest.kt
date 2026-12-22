package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.4 relationship consequences: trust/resentment gate talk, credit,
 * work and help; refusals name their cause and mutate nothing; debts
 * and daily favor gates persist and cannot be farmed by resubmission.
 */
class RelationshipConsequencesTest {

    private fun marketState(): Pair<GameState, PersonState> {
        val state = GameState(location = "集市", hour = 10)
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = "集市"
        state.marketStock["白米"] = 20
        state.marketPrices["白米"] = 5
        return state to vendor
    }

    @Test
    fun creditRequiresTrustAndRejectionMutatesNothing() {
        val (state, vendor) = marketState()
        state.silver = 0
        val outcome = WorldEngine.perform(state, "赊购白米2", seed = 1)
        assertFalse(outcome.message, outcome.success)
        assertTrue(outcome.message, outcome.message.contains("信任不足"))
        assertEquals(0, state.silver)
        assertEquals(20, state.marketStock["白米"])
        assertEquals(0, state.inventory["白米"] ?: 0)
        assertEquals(0, RelationshipConsequences.debtTo(state, vendor.id))
    }

    @Test
    fun creditPurchaseAndRepayRoundTripConservesAssets() {
        val (state, vendor) = marketState()
        Relationships.changePerson(state, vendor, trustDelta = 40)
        state.silver = 0
        val wealthBefore = vendor.wealth
        // P4.16 动态价：赊购按当前市价结算，债务=单价×数量守恒。
        val unit = Skills.buyUnitPrice(state, RegionalMarkets.regionalPrice(
            state, "集市", ItemCatalog.find("白米")!!, 20))
        val total = unit * 4
        val bought = WorldEngine.perform(state, "赊购白米4", seed = 2)
        assertTrue(bought.message, bought.success)
        assertEquals(0, state.silver)
        assertEquals(16, state.marketStock["白米"])
        assertEquals(4, state.inventory["白米"])
        assertEquals(total, RelationshipConsequences.debtTo(state, vendor.id))

        val broke = WorldEngine.perform(state, "还赊账", seed = 3)
        assertFalse(broke.message, broke.success)
        assertEquals(total, RelationshipConsequences.debtTo(state, vendor.id))

        state.silver = total + 5
        val repaid = WorldEngine.perform(state, "还赊账给周掌柜", seed = 4)
        assertTrue(repaid.message, repaid.success)
        assertEquals(5, state.silver)
        assertEquals(0, RelationshipConsequences.debtTo(state, vendor.id))
        assertTrue(vendor.wealth >= wealthBefore + total)
        assertEquals(43, Relationships.ofPerson(state, vendor).trust)

        // Resubmitting repayment with no debt settles nothing twice.
        val again = WorldEngine.perform(state, "还赊账", seed = 5)
        assertFalse(again.message, again.success)
        assertEquals(5, state.silver)
    }

    @Test
    fun creditLimitCapsTotalDebt() {
        val (state, vendor) = marketState()
        Relationships.changePerson(state, vendor, trustDelta = 30)
        assertEquals(60, RelationshipConsequences.creditLimit(30))
        assertEquals(100, RelationshipConsequences.creditLimit(100))
        assertEquals(0, RelationshipConsequences.creditLimit(29))
        val unit = Skills.buyUnitPrice(state, RegionalMarkets.regionalPrice(
            state, "集市", ItemCatalog.find("白米")!!, 20))
        state.npcDebts[vendor.id] = 60 - unit + 1
        val over = WorldEngine.perform(state, "赊购白米1", seed = 6)
        assertFalse(over.message, over.success)
        assertEquals(60 - unit + 1, RelationshipConsequences.debtTo(state, vendor.id))
        assertEquals(20, state.marketStock["白米"])
        state.npcDebts[vendor.id] = 60 - unit
        val fits = WorldEngine.perform(state, "赊购白米1", seed = 7)
        assertTrue(fits.message, fits.success)
        assertEquals(60, RelationshipConsequences.debtTo(state, vendor.id))
        val full = WorldEngine.perform(state, "赊购白米1", seed = 8)
        assertFalse(full.message, full.success)
        assertEquals(60, RelationshipConsequences.debtTo(state, vendor.id))
    }

    @Test
    fun partialRepaymentDoesNotFarmTrust() {
        val (state, vendor) = marketState()
        Relationships.changePerson(state, vendor, trustDelta = 40)
        state.npcDebts[vendor.id] = 20
        state.silver = 5
        val partial = WorldEngine.perform(state, "还赊账", seed = 9)
        assertTrue(partial.message, partial.success)
        assertEquals(15, RelationshipConsequences.debtTo(state, vendor.id))
        assertEquals(40, Relationships.ofPerson(state, vendor).trust)
    }

    @Test
    fun resentmentBlocksCreditAndTalkWithTraceableReason() {
        val (state, vendor) = marketState()
        Relationships.changePerson(
            state, vendor, closenessDelta = 50, trustDelta = 60, resentmentDelta = 70
        )
        val credit = WorldEngine.perform(state, "赊购白米1", seed = 10)
        assertFalse(credit.message, credit.success)
        assertTrue(credit.message, credit.message.contains("心怀怨恨"))
        val talk = WorldEngine.perform(state, "询问周掌柜", seed = 11)
        assertFalse(talk.message, talk.success)
        assertTrue(talk.message, talk.message.contains("心怀怨恨"))
    }

    @Test
    fun sensitiveTopicGatedOnTrust() {
        val (state, vendor) = marketState()
        val guarded = WorldEngine.perform(state, "询问周掌柜：账册的秘密", seed = 12)
        assertFalse(guarded.message, guarded.success)
        assertTrue(guarded.message, guarded.message.contains("信任不足"))
        Relationships.changePerson(state, vendor, trustDelta = 15)
        val trusted = WorldEngine.perform(state, "询问周掌柜：账册的秘密", seed = 13)
        assertTrue(trusted.message, trusted.success)
    }

    @Test
    fun workUnlocksWithTrustAndIsDailyGated() {
        val (state, vendor) = marketState()
        Relationships.changePerson(state, vendor, trustDelta = 20)
        vendor.wealth = 100
        state.silver = 10
        val work = WorldEngine.perform(state, "向周掌柜讨活计", seed = 14)
        assertTrue(work.message, work.success)
        assertEquals(120, work.minutesSpent)
        assertEquals(22, state.silver)
        assertTrue(vendor.wealth < 100)
        val repeat = WorldEngine.perform(state, "向周掌柜讨活计", seed = 15)
        assertFalse(repeat.message, repeat.success)
        assertEquals(22, state.silver)
        // Next day the same NPC offers work again.
        state.day += 1
        state.hour = 10
        vendor.location = "集市"
        val nextDay = WorldEngine.perform(state, "向周掌柜讨活计", seed = 16)
        assertTrue(nextDay.message, nextDay.success)
        assertEquals(34, state.silver)
    }

    @Test
    fun workAndHelpRequireTrust() {
        val (state, vendor) = marketState()
        state.silver = 10
        val work = WorldEngine.perform(state, "向周掌柜讨活计", seed = 17)
        assertFalse(work.message, work.success)
        assertTrue(work.message, work.message.contains("信任不足"))
        assertEquals(10, state.silver)
        val help = WorldEngine.perform(state, "请周掌柜帮忙", seed = 18)
        assertFalse(help.message, help.success)
        assertTrue(help.message, help.message.contains("信任不足"))
        assertEquals(0, vendor.affinity)
    }

    @Test
    fun helpEffectFollowsOccupationAndSharesDailyGate() {
        val state = GameState(location = "书斋", hour = 10)
        val scholar = state.people.first { it.id == "npc_scholar" }
        scholar.location = "书斋"
        Relationships.changePerson(state, scholar, trustDelta = 40)
        state.literacy = 10
        state.silver = 10
        val help = WorldEngine.perform(state, "请许秀才帮忙", seed = 19)
        assertTrue(help.message, help.success)
        assertEquals(12, state.literacy)
        // Work and help share the once-a-day favor gate per NPC.
        val work = WorldEngine.perform(state, "向许秀才讨活计", seed = 20)
        assertFalse(work.message, work.success)
        assertEquals(10, state.silver)
    }

    @Test
    fun debtsAndFavorGatesSurviveSaveRoundTrip() {
        val (state, vendor) = marketState()
        state.npcDebts[vendor.id] = 35
        state.npcFavorDays[vendor.id] = Relationships.absoluteDay(state)
        val encoded = SaveCodec.encode(state)
        val restored = SaveCodec.decode(encoded).state
        assertEquals(35, RelationshipConsequences.debtTo(restored, vendor.id))
        assertEquals(
            Relationships.absoluteDay(state), restored.npcFavorDays[vendor.id]
        )
        // Old saves without the new keys restore with no debt/gate.
        val legacy = encoded - "npcDebts" - "npcFavorDays"
        val fromLegacy = SaveCodec.decode(legacy).state
        assertTrue(fromLegacy.npcDebts.isEmpty())
        assertTrue(fromLegacy.npcFavorDays.isEmpty())
        // Corrupt blocks fall back independently.
        val corrupt = encoded + ("npcDebts" to "garbage") + ("npcFavorDays" to "junk")
        val fromCorrupt = SaveCodec.decode(corrupt).state
        assertTrue(fromCorrupt.npcDebts.isEmpty())
        assertTrue(fromCorrupt.npcFavorDays.isEmpty())
        assertEquals(state.name, fromCorrupt.name)
    }

    @Test fun repayCreditMerchantWealthNearMaxSaturatesWithoutWrap() {
        // 1575:还赊账amount=min(银30,欠20)=20入商贩旧
        // wealth+=amount未饱和,脏档wealth近MAX翻负。钳MAX。
        fun repay(wealth: Int, silver: Int = 30, owed: Int = 20):
            Triple<GameState, PersonState, ActionOutcome> {
            val (state, vendor) = marketState()
            vendor.wealth = wealth
            state.npcDebts[vendor.id] = owed
            state.silver = silver
            val out = RelationshipConsequences.repayCredit(state, vendor.name)
            assertTrue(out.message, out.success)
            return Triple(state, vendor, out)
        }
        // 近MAX/恰达/满MAX钳MAX不翻负,玩家银照扣20、账清。
        val (s1, v1, _) = repay(Int.MAX_VALUE - 10)
        assertEquals(Int.MAX_VALUE, v1.wealth)
        assertEquals(10, s1.silver)
        assertEquals(0, RelationshipConsequences.debtTo(s1, v1.id))
        assertEquals(Int.MAX_VALUE, repay(Int.MAX_VALUE - 20).second.wealth)
        assertEquals(Int.MAX_VALUE, repay(Int.MAX_VALUE).second.wealth)
        // 部分还款amount=5满MAX仍钳MAX,余账15照记。
        val (s2, v2, _) = repay(Int.MAX_VALUE, silver = 5)
        assertEquals(Int.MAX_VALUE, v2.wealth)
        assertEquals(0, s2.silver)
        assertEquals(15, RelationshipConsequences.debtTo(s2, v2.id))
        // 正常400->420,负-50->-30不钳0,零->20。
        assertEquals(420, repay(400).second.wealth)
        assertEquals(-30, repay(-50).second.wealth)
        assertEquals(20, repay(0).second.wealth)
    }

    @Test
    fun creditGoodsSaturateAtMaxNotWrap() {
        // 脏档白米MAX赊购仍MAX不回绕为负,否则库存已扣、债务已记
        // 且文本赊购份数与行囊矛盾;正常值照增,负脏值按原口径归零后增。
        val (saturated, vendor) = marketState()
        Relationships.changePerson(saturated, vendor, trustDelta = 40)
        saturated.inventory["白米"] = Int.MAX_VALUE
        assertTrue(WorldEngine.perform(saturated, "赊购白米4", seed = 31).success)
        assertEquals(Int.MAX_VALUE, saturated.inventory["白米"])
        assertEquals(16, saturated.marketStock["白米"])
        assertTrue(RelationshipConsequences.debtTo(saturated, vendor.id) > 0)
        val (nearMax, vendor2) = marketState()
        Relationships.changePerson(nearMax, vendor2, trustDelta = 40)
        nearMax.inventory["白米"] = Int.MAX_VALUE - 2
        WorldEngine.perform(nearMax, "赊购白米4", seed = 32)
        assertEquals(Int.MAX_VALUE, nearMax.inventory["白米"])
        val (normal, vendor3) = marketState()
        Relationships.changePerson(normal, vendor3, trustDelta = 40)
        normal.inventory["白米"] = 5
        WorldEngine.perform(normal, "赊购白米4", seed = 33)
        assertEquals(9, normal.inventory["白米"])
    }
}
