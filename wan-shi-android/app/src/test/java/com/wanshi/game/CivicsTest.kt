package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P4.10 科举、征税与继承: deterministic exam scores and ranks,
 * cheat consequences, annual tax with exemptions and debt,
 * wills and capped/taxed estate settlement, save round-trip.
 */
class CivicsTest {

    private fun scholarState(
        literacy: Int = 80, month: Int = 3, location: String = "青河县"
    ): GameState = GameState(
        background = "读书人家", location = location, month = month,
        literacy = literacy, silver = 500, stamina = 100
    )

    @Test
    fun examPassGrantsRankRespectAndFaction() {
        val state = scholarState()
        val silverBefore = state.silver
        val outcome = WorldEngine.perform(state, "参加科举")
        assertTrue(outcome.message, outcome.success)
        assertEquals(1, state.examRank)
        assertEquals("童生", Civics.rankLabel(state))
        assertEquals(silverBefore - 10, state.silver)
        assertTrue((state.factionStanding["官府"] ?: 0) > 0)
        // Same year cannot sit again.
        val again = WorldEngine.perform(state, "参加科举")
        assertFalse(again.success)
    }

    @Test
    fun examFailAndGatesConsumeNothing() {
        val weak = scholarState(literacy = 5)
        val fail = WorldEngine.perform(weak, "参加科举")
        assertFalse(fail.success)
        assertEquals(0, weak.examRank)
        assertEquals(490, weak.silver)
        // Wrong month and wrong place are rejected before settlement.
        val april = scholarState(month = 4)
        assertFalse(WorldEngine.perform(april, "参加科举").success)
        assertEquals(500, april.silver)
        val town = scholarState(location = "柳溪镇")
        assertFalse(WorldEngine.perform(town, "参加科举").success)
        assertEquals(500, town.silver)
    }

    @Test
    fun higherRanksNeedPrefectureAndMoreScore() {
        val state = scholarState(literacy = 200, location = "临江府")
        state.examRank = 1
        assertTrue(WorldEngine.perform(state, "参加科举").success)
        assertEquals(2, state.examRank)
        state.year += 1
        state.literacy = 300
        assertTrue(WorldEngine.perform(state, "参加科举").success)
        assertEquals(3, state.examRank)
        assertEquals("举人", Civics.rankLabel(state))
        // No further rank in this slice.
        state.year += 1
        assertFalse(WorldEngine.perform(state, "参加科举").success)
    }

    @Test
    fun cheatCaughtStripsRankAndBans() {
        // Find a year where the deterministic check catches cheating.
        val state = scholarState(literacy = 200)
        state.examRank = 1
        var year = state.year
        while (!Civics.cheatCaught(state.copy(year = year))) year++
        state.year = year
        state.location = "临江府"
        val outcome = WorldEngine.perform(state, "作弊参加科举")
        assertFalse(outcome.success)
        assertEquals(0, state.examRank)
        assertEquals(year + 3, state.examBanUntilYear)
        assertTrue((state.factionStanding["官府"] ?: 0) < 0)
        // Banned years reject even honest attempts.
        state.month = 3
        state.location = "青河县"
        assertFalse(WorldEngine.perform(state, "参加科举").success)
    }

    @Test
    fun annualTaxAssessedOnceWithDebt() {
        val state = GameState(background = "柳溪镇普通人家", silver = 5)
        state.inventory.clear()
        state.inventory["木桌"] = 10
        val due = Civics.annualTaxDue(state)
        assertTrue(due > 5)
        val entries = Civics.settleYear(state)
        assertTrue(entries.isNotEmpty())
        assertEquals(0, state.silver)
        assertEquals(due - 5, state.taxDebt)
        // Once per year only.
        assertTrue(Civics.settleYear(state).isEmpty())
        assertEquals(due - 5, state.taxDebt)
    }

    @Test
    fun rankAndSectExemptionsReduceTax() {
        val plain = GameState(background = "柳溪镇普通人家", silver = 1000)
        plain.inventory.clear()
        val full = Civics.annualTaxDue(plain)
        plain.examRank = 1
        assertEquals(full / 2, Civics.annualTaxDue(plain))
        plain.examRank = 3
        assertEquals(0, Civics.annualTaxDue(plain))
        plain.examRank = 0
        plain.sectId = "qingyun"
        assertEquals(full * 3 / 4, Civics.annualTaxDue(plain))
    }

    @Test
    fun stipendPaidAndTaxDebtCanBeRepaid() {
        val state = GameState(background = "读书人家", silver = 100)
        state.inventory.clear()
        state.examRank = 3
        val entries = Civics.settleYear(state)
        assertTrue(entries.any { it.contains("年俸") })
        assertEquals(150, state.silver)
        state.taxDebt = 30
        val paid = WorldEngine.perform(state, "缴税")
        assertTrue(paid.success)
        assertEquals(0, state.taxDebt)
        assertEquals(120, state.silver)
        assertFalse(WorldEngine.perform(state, "缴税").success)
    }

    @Test
    fun willNamesLivingHeir() {
        val state = GameState(background = "柳溪镇普通人家")
        val heir = state.family.first { it.alive }
        val outcome = WorldEngine.perform(state, "立遗嘱给" + heir.relation)
        assertTrue(outcome.message, outcome.success)
        assertEquals(heir.relation + ":" + heir.name, state.willHeir)
        assertNotNull(Civics.heirOf(state))
        val nobody = GameState(background = "柳溪镇普通人家")
        assertFalse(WorldEngine.perform(nobody, "立遗嘱给外星人").success)
        assertEquals("", nobody.willHeir)
    }

    @Test
    fun estateCappedTaxedAndNotInheritedByNewLife() {
        val previous = GameState(background = "柳溪镇普通人家", silver = 2000)
        val heir = previous.family.first { it.alive }
        previous.willHeir = heir.relation + ":" + heir.name
        val text = Civics.settleEstate(previous)
        assertNotNull(text)
        // Cap 500, tax 20% = 100, net 400 to the family.
        assertTrue(text!!.contains("500"))
        assertTrue(text.contains("400"))
        val fresh = GameState(background = "柳溪镇普通人家", silver = 30)
        Lifespan.applyReincarnation(previous, fresh)
        assertEquals(20, fresh.silver)
        assertTrue(fresh.journal.any { it.contains("魂穿投胎") })
        // No will, no estate.
        val noWill = GameState(background = "柳溪镇普通人家", silver = 2000)
        assertNull(Civics.settleEstate(noWill))
    }

    @Test
    fun familyEstateGoesToHeirAfterTax() {
        val state = GameState(background = "柳溪镇普通人家")
        val deceased = state.family.first { it.alive }
        deceased.wealth = 100
        val heir = state.family.first { it.alive && it != deceased }
        state.willHeir = heir.relation + ":" + heir.name
        val heirWealth = heir.wealth
        val event = Civics.familyEstateEvent(state, deceased)
        assertNotNull(event)
        assertEquals(heirWealth + 80, heir.wealth)
    }

    @Test
    fun civicsStateRoundTripsAndOldSaveDefaults() {
        val state = scholarState()
        state.examRank = 2
        state.examYear = 1286
        state.taxDebt = 17
        state.taxYear = 1286
        val heir = state.family.first { it.alive }
        state.willHeir = heir.relation + ":" + heir.name
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(2, restored.examRank)
        assertEquals(1286, restored.examYear)
        assertEquals(17, restored.taxDebt)
        assertEquals(state.willHeir, restored.willHeir)
        // Old save without civics keys: no rank, no debt, no will.
        val encoded = SaveCodec.encode(state).toMutableMap()
        listOf("examRank", "examYear", "examBanUntilYear", "taxDebt", "taxYear", "willHeir")
            .forEach { encoded.remove(it) }
        val old = SaveCodec.decode(encoded).state
        assertEquals(0, old.examRank)
        assertEquals(0, old.taxDebt)
        assertEquals("", old.willHeir)
    }

    @Test
    fun familyEstateNearMaxSaturatesWithoutWrap() {
        // 1559:遗产税旧Int乘法回绕(estate>107374182税变负
        // 凭空造钱,MAX时税归零)且net入继承人未饱和翻负。
        // 税Long算+入账钳MAX,正常值与文案逐字不变。
        fun estate(deceasedWealth: Int, heirWealth: Int):
            Pair<FamilyMember, String?> {
            val s = GameState(background = "柳溪镇普通人家")
            val deceased = s.family.first { it.alive }
            deceased.wealth = deceasedWealth
            val heir = s.family.first { it.alive && it != deceased }
            heir.wealth = heirWealth
            s.willHeir = heir.relation + ":" + heir.name
            return heir to Civics.familyEstateEvent(s, deceased)
        }
        // MAX遗产:税429496729,net1717986918逐两入账。
        val (h1, e1) = estate(Int.MAX_VALUE, 1000)
        assertEquals(1000 + 1717986918, h1.wealth)
        assertTrue(e1!!.contains("征遗产税429496729两"))
        // 继承人近MAX/满MAX钳MAX不翻负。
        assertEquals(Int.MAX_VALUE,
            estate(Int.MAX_VALUE, Int.MAX_VALUE - 1).first.wealth)
        assertEquals(Int.MAX_VALUE,
            estate(100, Int.MAX_VALUE).first.wealth)
        // 2亿遗产旧税回绕负数造钱,新税40000000 net160000000。
        val (h2, e2) = estate(200000000, 0)
        assertEquals(160000000, h2.wealth)
        assertTrue(e2!!.contains("征遗产税40000000两"))
        // 正常100税20net80,负wealth不钳0;零/负遗产无事件。
        assertEquals(30, estate(100, -50).first.wealth)
        assertNull(estate(0, 1000).second)
        assertNull(estate(-50, 1000).second)
    }
}
