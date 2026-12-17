package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.17 机缘、暴毙风险与多道修行。 */
class PathsTest {
    @Test fun fivePathsNoMoralBinary() {
        assertEquals(
            listOf("正道", "魔道", "鬼道", "妖道", "冥界道"),
            Paths.PATHS.map { it.name }
        )
        assertTrue(Paths.PATHS.all { it.costNote.isNotBlank() })
    }

    @Test fun switchPathCostsCultivationAndKarma() {
        val state = GameState(cultivation = 200)
        state.realmBreakthroughs = 1
        val outcome = WorldEngine.perform(state, "转修魔道")
        assertTrue(outcome.success)
        assertEquals("mo", state.cultivationPath)
        assertEquals(180, state.cultivation)
        assertEquals(10, state.karma)
        assertEquals(130, Paths.gainPercent(state))
    }

    @Test fun switchPathGateBeforeQiRefining() {
        val state = GameState()
        assertFalse(WorldEngine.perform(state, "转修鬼道").success)
        assertEquals("zheng", state.cultivationPath)
    }

    @Test fun deathRiskWarningLevels() {
        val healthy = GameState(health = 100)
        assertTrue(Paths.deathRisk(healthy) < 30)
        val sick = GameState(health = 20)
        sick.playerIllness = 2
        sick.injuryLevel = 3
        assertTrue(Paths.deathRisk(sick) >= 80)
        assertTrue(Paths.riskWarning(sick).contains("命悬一线"))
    }

    @Test fun fortuneRareAndCooldown() {
        var fortunes = 0
        val state = GameState()
        // 模拟三年：机缘应极低频（冷却 360 天，至多约 3 次）。
        for (day in 1..1095) {
            state.year = 1286 + day / 360
            state.month = day % 12 + 1
            state.day = day % 28 + 1
            if (Paths.settleDay(state).isNotEmpty()) fortunes++
        }
        assertTrue(fortunes <= 4)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        state.cultivationPath = "yao"
        state.karma = 17
        state.lastFortuneDay = 999
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals("yao", restored.cultivationPath)
        assertEquals(17, restored.karma)
        assertEquals(999L, restored.lastFortuneDay)
        val encoded = SaveCodec.encode(GameState()).toMutableMap()
        listOf("cultivationPath", "karma", "lastFortuneDay")
            .forEach { encoded.remove(it) }
        val old = SaveCodec.decode(encoded).state
        assertEquals("zheng", old.cultivationPath)
        assertEquals(0, old.karma)
    }
}
