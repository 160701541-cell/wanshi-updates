package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P3.6 echoes: choice -> attitude/security/market/faction, once only. */
class EchoesTest {

    private fun vol1Done(approach: String): GameState {
        val state = GameState(location = "柳溪镇")
        state.mainQuestStage = 6
        state.mainQuestChoice = approach
        state.journal.add(0, "主线·古观真相：$approach。林砚获救。")
        return state
    }

    @Test
    fun vol1StealthEchoWarmsLinShenAndHerbSupply() {
        val state = vol1Done("潜入")
        val before = state.specialtyMarketStock["医馆::常见草药"] ?: 0
        val lines = Echoes.applyPending(state)
        assertEquals(1, lines.size)
        val lin = state.people.first { it.name == "林婶" }
        assertTrue(Relationships.ofPerson(state, lin).trust >= 8)
        assertEquals(55, state.townSecurity)
        assertEquals(before + 6, state.specialtyMarketStock["医馆::常见草药"])
        assertEquals(-10, state.factionStanding["古观"])
        assertTrue(state.journal.any { it.startsWith("回响·") })
    }

    @Test
    fun vol1ForceEchoHurtsSecurityAndRaisesHerbPrice() {
        val state = vol1Done("强闯")
        val priceBefore = state.marketPrices["常见草药"]!!
        Echoes.applyPending(state)
        assertEquals(40, state.townSecurity)
        assertTrue(state.marketPrices["常见草药"]!! > priceBefore)
        assertEquals(-20, state.factionStanding["古观"])
        val cultivator = state.people.first { it.name == "青衣修士" }
        assertTrue(Relationships.ofPerson(state, cultivator).respect >= 8)
    }

    @Test
    fun vol2ApproachesEchoDifferently() {
        val stealth = vol1Done("潜入")
        stealth.mainQuestStage = 10
        stealth.mainQuestChoice = "潜入货仓"
        stealth.journal.add(0, "主线·货仓真相：潜入货仓。账本揭开收货人。")
        Echoes.applyPending(stealth)
        assertEquals(-15, stealth.factionStanding["商行"])
        assertTrue(stealth.townSecurity > 50)

        val negotiate = vol1Done("交涉")
        negotiate.mainQuestStage = 10
        negotiate.mainQuestChoice = "出示货单交涉"
        negotiate.journal.add(0, "主线·货仓真相：出示货单交涉。账本揭开收货人。")
        Echoes.applyPending(negotiate)
        assertEquals(25, negotiate.factionStanding["商行"]) // 10 + 15
    }

    @Test
    fun echoesSettleExactlyOnce() {
        val state = vol1Done("强闯")
        Echoes.applyPending(state)
        val security = state.townSecurity
        val price = state.marketPrices["常见草药"]
        val second = Echoes.applyPending(state)
        assertTrue(second.isEmpty())
        assertEquals(security, state.townSecurity)
        assertEquals(price, state.marketPrices["常见草药"])
        assertEquals(1, state.echoesApplied.size)
    }

    @Test
    fun vol1ChoiceDerivedFromJournalAfterVol2Overwrites() {
        val state = GameState()
        state.mainQuestStage = 10
        state.mainQuestChoice = "潜入货仓" // vol.2 overwrote vol.1
        state.journal.add(0, "主线·古观真相：交涉。林砚获救。")
        assertEquals("交涉", Echoes.vol1Approach(state))
        assertEquals("潜入货仓", Echoes.vol2Approach(state))
    }

    @Test
    fun combatRecordEchoesOnce() {
        val state = GameState(location = "山林")
        state.combatWins = 1
        Echoes.applyPending(state)
        val hunter = state.people.first { it.name == "赵山" }
        assertTrue(Relationships.ofPerson(state, hunter).respect >= 6)
        assertEquals(53, state.townSecurity)
        state.combatLosses = 1
        Echoes.applyPending(state)
        assertEquals(50, state.townSecurity)
        assertEquals(2, state.echoesApplied.size)
    }

    @Test
    fun leakAndPromiseEchoesFromDialogueRecords() {
        val state = GameState()
        val scholar = state.people.first { it.name == "许秀才" }
        val ctx = DialogueContexts.of(state, scholar)
        ctx.pendingLeaks.add(PendingLeak("私事", "npc_vendor", 1L, settled = true))
        ctx.promises.add(PlayerPromise("帮忙", 1L, 2L, fulfilled = true, rewarded = true))
        Echoes.applyPending(state)
        assertTrue("leak_settled" in state.echoesApplied)
        assertTrue("promise_kept" in state.echoesApplied)
        val vendor = state.people.first { it.name == "周掌柜" }
        assertTrue(Relationships.ofPerson(state, vendor).trust >= 5)
    }

    @Test
    fun brokenPromiseEchoDentsMerchantTrust() {
        val state = GameState()
        val vendor = state.people.first { it.name == "周掌柜" }
        Relationships.changePerson(state, vendor, trustDelta = 20)
        val ctx = DialogueContexts.of(state, vendor)
        ctx.promises.add(PlayerPromise("还钱", 1L, 2L, overduePenalized = true))
        Echoes.applyPending(state)
        assertEquals(15, Relationships.ofPerson(state, vendor).trust)
    }

    @Test
    fun echoStateSurvivesSaveRoundTripWithoutReplay() {
        val state = vol1Done("强闯")
        Echoes.applyPending(state)
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(state.echoesApplied, restored.echoesApplied)
        assertEquals(state.townSecurity, restored.townSecurity)
        assertEquals(state.factionStanding, restored.factionStanding)
        assertEquals(state.marketPrices["常见草药"],
            restored.marketPrices["常见草药"])
    }

    @Test
    fun oldSaveDerivesEchoesOnceOnLoad() {
        val state = vol1Done("潜入")
        val legacy = SaveCodec.encode(state).toMutableMap()
        listOf("echoesApplied", "townSecurity", "factionStanding")
            .forEach { legacy.remove(it) }
        val loaded = SaveCodec.decode(legacy).state
        assertTrue("vol1_stealth" in loaded.echoesApplied)
        assertEquals(55, loaded.townSecurity)
        // Re-saving and reloading must not replay the echo.
        val reloaded = SaveCodec.decode(SaveCodec.encode(loaded)).state
        assertEquals(55, reloaded.townSecurity)
        assertEquals(1, reloaded.echoesApplied.size)
    }

    @Test
    fun herbStockEchoSaturatesNeverWipesToZero() {
        // 1639:潜入回响+6,脏档医馆草药满额旧回绕压成0,新饱和MAX。
        fun stealth(held: Int?): GameState {
            val s = vol1Done("潜入")
            if (held != null) s.specialtyMarketStock["医馆::常见草药"] = held
            Echoes.applyPending(s)
            return s
        }
        assertEquals(8, stealth(2).specialtyMarketStock["医馆::常见草药"])
        assertEquals(Int.MAX_VALUE,
            stealth(Int.MAX_VALUE - 6).specialtyMarketStock["医馆::常见草药"])
        assertEquals(Int.MAX_VALUE,
            stealth(Int.MAX_VALUE).specialtyMarketStock["医馆::常见草药"])
        // 负脏值钳0后+6,不再被maxOf压回。
        assertEquals(6, stealth(-5).specialtyMarketStock["医馆::常见草药"])
        // 交涉回响-4:正常扣减与扣穿钳0不变。
        val neg = vol1Done("交涉")
        neg.specialtyMarketStock["医馆::常见草药"] = 2
        Echoes.applyPending(neg)
        assertEquals(0, neg.specialtyMarketStock["医馆::常见草药"])
    }
}
