package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P3.3 investigation: five actions, gates, clues, anti-farming. */
class InvestigationTest {

    @Test
    fun classifyCoversFiveInvestigationKinds() {
        assertEquals(Investigation.Kind.OBSERVE, Investigation.classify("观察四周"))
        assertEquals(Investigation.Kind.SEARCH, Investigation.classify("搜查此地"))
        assertEquals(Investigation.Kind.INQUIRE, Investigation.classify("盘问周掌柜：临江府"))
        assertEquals(Investigation.Kind.COMPARE, Investigation.classify("比对线索"))
        assertEquals(Investigation.Kind.TRACK, Investigation.classify("追踪痕迹"))
        assertNull(Investigation.classify("读书一小时"))
        assertNull(Investigation.classify("买白米3"))
    }

    @Test
    fun searchWrongLocationRejectedWithoutCost() {
        val state = GameState(location = "柳溪镇", hour = 9, stamina = 80)
        val outcome = Investigation.perform(state, "搜查此地")!!
        assertFalse(outcome.success)
        assertEquals(0, outcome.minutesSpent)
        assertEquals(80, state.stamina)
        assertTrue(state.questClues.isEmpty())
        assertTrue(state.investigationLog.isEmpty())
    }

    @Test
    fun staminaGateRejectsTrackWithoutCost() {
        val state = GameState(location = "山林", hour = 9, stamina = 10)
        val outcome = Investigation.perform(state, "追踪痕迹")!!
        assertFalse(outcome.success)
        assertTrue(outcome.message, outcome.message.contains("体力不足"))
        assertEquals(0, outcome.minutesSpent)
        assertTrue(state.investigationLog.isEmpty())
    }

    @Test
    fun observeRecordsClueWithMetadataAndCooldown() {
        val state = GameState(location = "溪边", hour = 9, stamina = 80)
        val outcome = Investigation.perform(state, "观察四周")!!
        assertTrue(outcome.message, outcome.success)
        assertEquals(20, outcome.minutesSpent)
        val clue = state.questClues.first { it.id == "inv_stream_ash" }
        assertEquals("溪边观察亲见", clue.source)
        assertEquals("溪边", clue.location)
        assertEquals(Relationships.absoluteDay(state), clue.acquiredDay)
        assertFalse(clue.verified)
        // Same action, same place, same day: anti-farming rejection.
        val again = Investigation.perform(state, "观察四周")!!
        assertFalse(again.success)
        assertEquals(0, again.minutesSpent)
        // Next day it may be done again (no duplicate clue).
        state.day += 1
        val nextDay = Investigation.perform(state, "观察四周")!!
        assertTrue(nextDay.message, nextDay.success)
        assertEquals(1, state.questClues.count { it.id == "inv_stream_ash" })
    }

    @Test
    fun trackInForestAdvancesStageThreeThroughGraphGate() {
        val state = GameState(location = "山林", hour = 9, stamina = 80)
        state.mainQuestStage = 3
        state.questClues.add(QuestGraph.clueCatalogue.getValue("burned_talisman"))
        val outcome = Investigation.perform(state, "追踪痕迹")!!
        assertTrue(outcome.message, outcome.success)
        assertEquals(4, state.mainQuestStage)
        assertTrue(state.questClues.any { it.id == "marked_herb_list" })
        assertTrue(state.questClues.any { it.id == "inv_trail_marks" })
    }

    @Test
    fun observeTradingHouseNeedsCargoDocumentToAdvance() {
        // Without the document: clue recorded, stage does not jump.
        val noDoc = GameState(location = "临江府", hour = 9, stamina = 80)
        noDoc.mainQuestStage = 8
        val blocked = Investigation.perform(noDoc, "观察商行")!!
        assertTrue(blocked.message, blocked.success)
        assertEquals(8, noDoc.mainQuestStage)
        assertTrue(noDoc.questClues.any { it.id == "trading_house_suspicion" })
        // With the document: the same observation completes node 8.
        val withDoc = GameState(location = "临江府", hour = 9, stamina = 80)
        withDoc.mainQuestStage = 8
        withDoc.inventory["玄市货单残页"] = 1
        val advanced = Investigation.perform(withDoc, "观察商行")!!
        assertTrue(advanced.message, advanced.success)
        assertEquals(9, withDoc.mainQuestStage)
        assertTrue(withDoc.questClues.any { it.id == "trading_house_suspicion" })
    }

    @Test
    fun inquireYieldsHeardClueWithSourceAndCredibility() {
        val state = GameState(location = "集市", hour = 9, stamina = 80)
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = "集市"
        vendor.affinity = 20
        val outcome = Investigation.perform(state, "盘问周掌柜：临江府")!!
        assertTrue(outcome.message, outcome.success)
        val clue = state.questClues.first { it.id.startsWith("inv_heard_npc_vendor") }
        assertTrue(clue.source, clue.source.contains("过往客商"))
        assertEquals(55, clue.credibility)
        assertFalse(clue.verified)
    }

    @Test
    fun inquireUnknownSubjectAdmitsIgnoranceNoClue() {
        val state = GameState(location = "柳溪镇", hour = 9, stamina = 80)
        val farmer = state.people.first { it.id == "npc_farmer" }
        farmer.location = "柳溪镇"
        val outcome = Investigation.perform(state, "盘问赵伯：修仙坊市")!!
        assertFalse(outcome.success)
        assertTrue(outcome.message, outcome.message.contains("不知道"))
        assertTrue(state.questClues.none { it.id.startsWith("inv_heard") })
    }

    @Test
    fun compareVerifiesWithEvidenceAndDebunksRumours() {
        // Evidence in hand verifies the weakest unverified clue.
        val state = GameState(location = "柳溪镇", hour = 9, stamina = 80)
        state.questClues.add(QuestGraph.clueCatalogue.getValue("burned_talisman"))
        state.inventory["烧焦符纸残片"] = 1
        state.questClues.add(
            QuestClue("inv_x", "某条传闻", "街坊听说", 1, "柳溪镇", 50, false)
        )
        val verified = Investigation.perform(state, "比对线索")!!
        assertTrue(verified.message, verified.success)
        val clue = state.questClues.first { it.id == "inv_x" }
        assertTrue(clue.verified)
        assertEquals(75, clue.credibility)
        // No evidence: two rumours debunk the weaker one.
        val rumours = GameState(location = "柳溪镇", hour = 9, stamina = 80)
        rumours.questClues.add(QuestClue("inv_a", "说法甲", "听说", 1, "柳溪镇", 40, false))
        rumours.questClues.add(QuestClue("inv_b", "说法乙", "听说", 1, "柳溪镇", 65, false))
        val debunked = Investigation.perform(rumours, "比对线索")!!
        assertTrue(debunked.message, debunked.success)
        assertTrue(rumours.questClues.none { it.id == "inv_a" })
        assertTrue(rumours.questClues.any { it.id == "inv_b" })
        // Nothing unverified: rejected without cost.
        val empty = GameState(location = "柳溪镇", hour = 9, stamina = 80)
        val rejected = Investigation.perform(empty, "比对线索")!!
        assertFalse(rejected.success)
        assertEquals(0, rejected.minutesSpent)
    }

    @Test
    fun investigationStateSurvivesSaveRoundTripAndOldSave() {
        val state = GameState(location = "溪边", hour = 9, stamina = 80)
        Investigation.perform(state, "观察四周")
        val encoded = SaveCodec.encode(state)
        val restored = SaveCodec.decode(encoded).state
        assertEquals(state.investigationLog, restored.investigationLog)
        assertTrue(restored.questClues.any { it.id == "inv_stream_ash" })
        // Cooldown still applies after reload.
        val again = Investigation.perform(restored, "观察四周")!!
        assertFalse(again.success)
        // Old save without the field: empty log, clues intact.
        val legacy = encoded - "investigationLog"
        val migrated = SaveCodec.decode(legacy)
        assertTrue(migrated.state.investigationLog.isEmpty())
        assertTrue(migrated.state.questClues.any { it.id == "inv_stream_ash" })
        // Corrupt log resets only the cooldown.
        val corrupt = encoded + ("investigationLog" to "garbage")
        val recovered = SaveCodec.decode(corrupt)
        assertTrue(recovered.state.investigationLog.isEmpty())
        assertTrue(recovered.warnings.any { it.contains("investigationLog") })
        assertTrue(recovered.state.questClues.any { it.id == "inv_stream_ash" })
    }

    @Test
    fun engineWiringSettlesTimeAndStamina() {
        val state = GameState(location = "溪边", hour = 9, stamina = 80)
        val outcome = WorldEngine.perform(state, "观察四周", seed = 3)
        assertTrue(outcome.message, outcome.success)
        assertEquals(20, outcome.minutesSpent)
        assertTrue(state.stamina < 80)
        assertTrue(state.questClues.any { it.id == "inv_stream_ash" })
    }
}
