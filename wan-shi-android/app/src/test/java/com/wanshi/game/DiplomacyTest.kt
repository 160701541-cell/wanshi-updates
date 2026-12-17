package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.15 势力外交矩阵与使者行动。 */
class DiplomacyTest {
    @Test fun matrixBaselinesAndStatus() {
        val state = GameState()
        Diplomacy.ensure(state)
        assertEquals(-35, Diplomacy.score(state, "court", "north"))
        assertEquals("敌对", Diplomacy.status(state, "court", "north"))
        assertEquals("宣战", Diplomacy.status(state, "court", "xuelian"))
        assertEquals("友好", Diplomacy.status(state, "shaolin", "wudang"))
        assertEquals("中立", Diplomacy.status(state, "gaibang", "wudang"))
        // 眼界解锁：凡人只知一镇，有身份后方知天下格局。
        assertTrue(Diplomacy.summary(state).contains("只知柳溪镇"))
        state.jianghuReputation = 30
        assertTrue(Diplomacy.summary(state).contains("大晟朝廷"))
    }

    @Test fun statusThresholds() {
        assertEquals("同盟", Diplomacy.statusOf(60))
        assertEquals("友好", Diplomacy.statusOf(25))
        assertEquals("中立", Diplomacy.statusOf(0))
        assertEquals("敌对", Diplomacy.statusOf(-25))
        assertEquals("宣战", Diplomacy.statusOf(-60))
        assertEquals("附属", Diplomacy.statusOf(0, "附属"))
    }

    @Test fun dailyEvolutionRegressesToBaseline() {
        val state = GameState()
        Diplomacy.ensure(state)
        Diplomacy.adjust(state, "shaolin", "wudang", 40)
        val before = Diplomacy.score(state, "shaolin", "wudang")
        Diplomacy.settleDay(state)
        assertTrue(Diplomacy.score(state, "shaolin", "wudang") < before)
    }

    @Test fun grievanceDrivesWarHazard() {
        val state = GameState()
        Diplomacy.ensure(state)
        Diplomacy.adjust(state, "court", "north", -30)
        val hazardBefore = state.hazardWar
        Diplomacy.settleDay(state)
        assertTrue(state.hazardWar > hazardBefore)
        val sectState = GameState()
        Diplomacy.ensure(sectState)
        Diplomacy.adjust(sectState, "qingyun", "sanxiu", -30)
        Diplomacy.settleDay(sectState)
        assertTrue(sectState.hazardSectWar > 0)
    }

    @Test fun envoyMediationCappedAndDaily() {
        val state = GameState()
        state.jianghuReputation = 20
        val before = Diplomacy.score(state, "court", "north")
        val outcome = WorldEngine.perform(state, "斡旋大晟朝廷与北境部族")
        assertTrue(outcome.success)
        assertEquals(before + 5, Diplomacy.score(state, "court", "north"))
        // 每日一次。
        assertFalse(WorldEngine.perform(state, "斡旋大晟朝廷与北境部族").success)
    }

    @Test fun envoyNeedsCredential() {
        val state = GameState()
        val outcome = WorldEngine.perform(state, "调停青云宗与散修联盟")
        assertFalse(outcome.success)
        assertTrue(outcome.message.contains("人微言轻"))
    }

    @Test fun takingSidesTransmitsToStanding() {
        val state = GameState()
        state.martialSectId = "gaibang"
        val outcome = WorldEngine.perform(state, "站队青云宗与散修联盟")
        assertTrue(outcome.success)
        assertTrue((state.factionStanding["青云宗"] ?: 0) > 0)
        assertTrue((state.factionStanding["散修联盟"] ?: 0) < 0)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        Diplomacy.ensure(state)
        Diplomacy.adjust(state, "court", "north", -10)
        state.diplomacyStatus["gaibang|shaolin"] = "附属"
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(-45, Diplomacy.score(restored, "court", "north"))
        assertEquals("附属", Diplomacy.status(restored, "gaibang", "shaolin"))
        val encoded = SaveCodec.encode(GameState()).toMutableMap()
        listOf("diplomacyScores", "diplomacyStatus", "envoyDay")
            .forEach { encoded.remove(it) }
        val old = SaveCodec.decode(encoded).state
        assertEquals(-35, Diplomacy.score(old, "court", "north"))
    }
}
