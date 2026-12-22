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

    @Test fun fortunePillSaturatesAtMaxNotWrap() {
        // 1287-09-01种子roll=2必中灵药奇遇(kind2);脏档养元丹MAX
        // 再+2仍MAX不回绕为负,否则360日冷却已耗不可重领。
        fun fortuneState(pills: Int): GameState {
            val state = GameState()
            state.year = 1287; state.month = 9; state.day = 1
            state.inventory["养元丹"] = pills
            return state
        }
        val saturated = fortuneState(Int.MAX_VALUE)
        assertTrue(Paths.settleDay(saturated).single().contains("养元丹×2"))
        assertEquals(Int.MAX_VALUE, saturated.inventory["养元丹"])
        val nearMax = fortuneState(Int.MAX_VALUE - 1)
        Paths.settleDay(nearMax)
        assertEquals(Int.MAX_VALUE, nearMax.inventory["养元丹"])
        val normal = fortuneState(5)
        Paths.settleDay(normal)
        assertEquals(7, normal.inventory["养元丹"])
    }

    @Test fun fortuneSilverSaturatesAtMaxNotWrap() {
        // 默认名1286年9月8日roll=1命中贵人支;脏档银两MAX赠200
        // 仍MAX不回绕为负,正常照增,负脏值按原口径照增不钳0。
        fun fortuneState(silver: Int): GameState {
            val state = GameState(silver = silver)
            state.year = 1286; state.month = 9; state.day = 8
            val entries = Paths.settleDay(state)
            assertTrue(entries.single().contains("赠银200"))
            return state
        }
        assertEquals(Int.MAX_VALUE, fortuneState(Int.MAX_VALUE).silver)
        assertEquals(Int.MAX_VALUE, fortuneState(Int.MAX_VALUE - 199).silver)
        assertEquals(230, fortuneState(30).silver)
        assertEquals(195, fortuneState(-5).silver)
    }

    @Test fun fortuneReputationSaturatesAtMaxNotWrap() {
        // 默认名1286年9月8日roll=1命中贵人支;脏档声望MAX再+5
        // 仍MAX不回绕为负,MAX-4饱和、MAX-5恰满、正常照增,
        // 负脏值按原口径照增不钳0,赠银200口径不变。
        fun fortuneState(reputation: Int): GameState {
            val state = GameState(jianghuReputation = reputation)
            state.year = 1286; state.month = 9; state.day = 8
            val entries = Paths.settleDay(state)
            assertTrue(entries.single().contains("赠银200"))
            return state
        }
        assertEquals(Int.MAX_VALUE, fortuneState(Int.MAX_VALUE).jianghuReputation)
        assertEquals(Int.MAX_VALUE, fortuneState(Int.MAX_VALUE - 4).jianghuReputation)
        assertEquals(Int.MAX_VALUE, fortuneState(Int.MAX_VALUE - 5).jianghuReputation)
        assertEquals(35, fortuneState(30).jianghuReputation)
        assertEquals(0, fortuneState(-5).jianghuReputation)
    }
}
