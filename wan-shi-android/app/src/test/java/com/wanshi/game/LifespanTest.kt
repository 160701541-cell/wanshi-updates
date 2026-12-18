package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P5.2 寿元与轮回转世。 */
class LifespanTest {
    @Test fun mortalLifespanIsShortAndDeterministic() {
        val state = GameState()
        val lifespan = Lifespan.lifespanYears(state)
        assertTrue(lifespan in 82..98)
        assertEquals(lifespan, Lifespan.lifespanYears(GameState()))
        assertEquals("凡人", Lifespan.realmOf(state.cultivation).label)
    }

    @Test fun realmsExtendLifespanSignificantly() {
        val mortal = Lifespan.lifespanYears(GameState(cultivation = 0))
        val qi = Lifespan.lifespanYears(GameState(cultivation = 50))
        val foundation = Lifespan.lifespanYears(GameState(cultivation = 150))
        val golden = Lifespan.lifespanYears(GameState(cultivation = 400))
        assertTrue(qi > mortal + 20)
        assertTrue(foundation > qi + 40)
        assertTrue(golden > foundation + 100)
        assertEquals("筑基", Lifespan.realmOf(150).label)
    }

    @Test fun estimateShowsRangeNotExactYear() {
        val text = Lifespan.estimateText(GameState())
        assertTrue(text.contains("寿元预估"))
        assertTrue(text.contains("~"))
        assertTrue(text.contains("第1世"))
    }

    @Test fun deathTriggersOnceWithSummary() {
        val state = GameState(age = 200)
        val summary = Lifespan.checkDeath(state)
        assertNotNull(summary)
        assertTrue(state.dead)
        assertTrue(summary!!.contains("享年200岁"))
        assertNull(Lifespan.checkDeath(state))
    }

    @Test fun severeIllnessCanKill() {
        val state = GameState(age = 30, health = 3)
        state.playerIllness = 2
        assertEquals("重病不治", Lifespan.deathCause(state))
    }

    @Test fun deadPlayerCannotAct() {
        val state = GameState(age = 200)
        Lifespan.checkDeath(state)
        val outcome = WorldEngine.perform(state, "读书")
        assertFalse(outcome.success)
        assertTrue(outcome.message.contains("轮回"))
    }

    @Test fun offlineSyncStopsAtLifespanCritical() {
        val state = GameState(age = 70)
        val t0 = 1_700_000_000_000L
        WorldClock.sync(state, t0)
        // A real year offline would be ~105 game years uncapped.
        WorldClock.sync(state, t0 + 365L * 24 * 3600 * 1000)
        assertFalse(state.dead)
        assertTrue(state.age < Lifespan.lifespanYears(state))
    }

    @Test fun reincarnationCarriesKarmaNotAssets() {
        val previous = GameState(age = 200, silver = 9999)
        Lifespan.checkDeath(previous)
        val fresh = GameState(silver = 12)
        Lifespan.applyReincarnation(previous, fresh)
        assertEquals(2, fresh.lifeNumber)
        // 转世体系：无后代默认魂穿投胎，起始银20，不继承资产，保留记忆。
        assertEquals(20, fresh.silver)
        assertEquals("soul_rebirth", fresh.rebirthPath)
        assertTrue(fresh.pastLifeSummary.contains("享年200岁"))
        assertTrue(fresh.journal.any { it.contains("魂穿投胎") })
    }

    @Test fun reincarnationStateRoundTrips() {
        val state = GameState(
            lifeNumber = 3, pastLifeSummary = "前世摘要",
            dead = true, deathSummary = "结算摘要"
        )
        state.karmaMarks.add("第2世·某人·享年70")
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(3, restored.lifeNumber)
        assertEquals("前世摘要", restored.pastLifeSummary)
        assertEquals(listOf("第2世·某人·享年70"), restored.karmaMarks)
        assertTrue(restored.dead)
        assertEquals("结算摘要", restored.deathSummary)
    }

    @Test fun oldSaveDefaultsToFirstLife() {
        val encoded = SaveCodec.encode(GameState()).toMutableMap()
        listOf("lifeNumber", "pastLifeSummary", "karmaMarks", "dead", "deathSummary")
            .forEach { encoded.remove(it) }
        val restored = SaveCodec.decode(encoded).state
        assertEquals(1, restored.lifeNumber)
        assertFalse(restored.dead)
        assertTrue(restored.karmaMarks.isEmpty())
    }

    @Test fun agingWarningsFireAtThresholds() {
        val lifespan = Lifespan.lifespanYears(GameState())
        val critical = GameState(age = lifespan - 1)
        assertTrue(Lifespan.settleDay(critical, crossedYear = true).isNotEmpty())
        val young = GameState(age = 20)
        assertTrue(Lifespan.settleDay(young, crossedYear = true).isEmpty())
        assertTrue(Lifespan.settleDay(critical, crossedYear = false).isEmpty())
    }

    @Test fun deadWithBlankSummaryRefillsAndReincarnationStartsAlive() {
        val previous = GameState(age = 16, health = 0, dead = true, deathSummary = "")
        assertNull(Lifespan.checkDeath(previous))
        assertTrue(previous.deathSummary.contains("享年16岁"))
        // 新一世即使模板带 dead/气血0/重病重伤，也必须保活出生，不死循环。
        val fresh = GameState(health = 0, stamina = 0, dead = true)
        fresh.playerIllness = 3; fresh.injuryLevel = 3; fresh.hunger = 100
        Lifespan.applyReincarnation(
            previous, fresh, Reincarnation.Path.SOUL_REBIRTH
        )
        assertFalse(fresh.dead)
        assertTrue(fresh.health >= 50)
        assertTrue(fresh.stamina >= 40)
        assertEquals(0, fresh.playerIllness)
        assertEquals(0, fresh.injuryLevel)
        assertNull(Lifespan.deathCause(fresh))
    }

    @Test fun possessionWithNoPeopleFallsBackInsteadOfCrashing() {
        val previous = GameState(age = 16, health = 0)
        Lifespan.checkDeath(previous)
        previous.people.clear()
        val fresh = GameState()
        Lifespan.applyReincarnation(
            previous, fresh, Reincarnation.Path.SOUL_POSSESSION
        )
        assertFalse(fresh.dead)
        assertTrue(fresh.health >= 50)
    }
}
