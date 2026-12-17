package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P3.5 combat: rounds, distance/speed, hit/defence, injury, flee/surrender. */
class CombatTest {

    private fun strongHunter(): GameState {
        val state = GameState(location = "山林", health = 100, stamina = 90)
        state.cultivation = 100
        state.inventory["铁剑"] = 1
        state.inventory["铁甲"] = 1
        return state
    }

    @Test
    fun hitChanceAndDamageAreBoundedRules() {
        assertEquals(65, Combat.hitChance(10, 10))
        assertEquals(95, Combat.hitChance(100, 0))
        assertEquals(20, Combat.hitChance(0, 100))
        assertEquals(1, Combat.damage(3, 10))
        assertEquals(7, Combat.damage(10, 3))
        // Deterministic rolls: same inputs, same roll, always in range.
        assertEquals(Combat.roll(42, 1, 0), Combat.roll(42, 1, 0))
        for (round in 1..8) for (side in 0..1) {
            assertTrue(Combat.roll(7, round, side) in 0..99)
        }
    }

    @Test
    fun equipmentChangesAttackDefenceAndRange() {
        val bare = GameState(location = "山林")
        val armed = strongHunter()
        assertTrue(Combat.playerAttack(armed) > Combat.playerAttack(bare))
        assertTrue(Combat.playerDefence(armed) > Combat.playerDefence(bare))
        assertEquals("铁剑", Combat.bestWeapon(armed).first)
        assertFalse(Combat.isRanged("铁剑"))
        assertTrue(Combat.isRanged("猎弓"))
        // Injury slows the player and hurts evasion.
        armed.injuryLevel = 3
        assertTrue(Combat.playerSpeed(armed) < Combat.playerSpeed(strongHunter()))
    }

    @Test
    fun victoryOverBeastYieldsLootAndRecord() {
        val state = strongHunter()
        val outcome = WorldEngine.perform(state, "与野兽搏斗", seed = 11)
        assertTrue(outcome.message, outcome.success)
        assertEquals(1, state.combatWins)
        assertEquals(2, state.inventory["兽肉"])
        assertEquals(1, state.inventory["兽皮"])
        assertTrue(state.lastCombatResult.contains("胜利"))
        assertTrue(outcome.staminaDelta < 0)
    }

    @Test
    fun sameStateSameSeedSameFight() {
        val a = strongHunter(); val b = strongHunter()
        val oa = WorldEngine.perform(a, "与野兽搏斗", seed = 99)
        val ob = WorldEngine.perform(b, "与野兽搏斗", seed = 99)
        assertEquals(oa.message, ob.message)
        assertEquals(a.health, b.health)
        assertEquals(a.injuryLevel, b.injuryLevel)
    }

    @Test
    fun defeatByGuardExpelsFinesAndRaisesAlertNotGameOver() {
        val state = GameState(location = "临江府", health = 60, stamina = 90, silver = 40)
        state.mainQuestStage = 9
        val outcome = WorldEngine.perform(state, "与护卫交手", seed = 3)
        assertFalse(outcome.message, outcome.success)
        assertEquals(1, state.combatLosses)
        assertEquals("青河县", state.location)
        assertTrue(state.silver < 40)
        assertTrue(state.alertLevel > 0)
        assertTrue(state.health >= 1)
        // Main quest untouched: negotiation path remains available.
        assertEquals(9, state.mainQuestStage)
    }

    @Test
    fun fleeAndSurrenderAreRealExits() {
        val runner = GameState(location = "山林", stamina = 100)
        runner.cultivation = 90 // fast enough to outrun the beast
        val fled = WorldEngine.perform(runner, "逃跑", seed = 1)
        assertTrue(fled.message, fled.success)
        assertTrue(runner.lastCombatResult.contains("逃脱"))

        val caught = GameState(location = "临江府", silver = 30, stamina = 90)
        val surrendered = WorldEngine.perform(caught, "投降", seed = 1)
        assertFalse(surrendered.success)
        assertEquals("青河县", caught.location)
        assertTrue(caught.silver < 30)
        assertTrue(caught.lastCombatResult.contains("投降"))
    }

    @Test
    fun rejectionCostsNothing() {
        val town = GameState(location = "柳溪镇", stamina = 90, silver = 30)
        val noFoe = WorldEngine.perform(town, "与野兽搏斗", seed = 1)
        assertFalse(noFoe.success)
        assertEquals(0, noFoe.minutesSpent)
        assertEquals(30, town.silver)

        val tired = GameState(location = "山林", stamina = 5)
        val refused = WorldEngine.perform(tired, "与野兽搏斗", seed = 1)
        assertFalse(refused.success)
        assertEquals(30, refused.minutesSpent) // QA-02
        assertEquals(0, tired.combatWins + tired.combatLosses)
    }

    @Test
    fun arrowsAndMedicineAreConsumedAndAccounted() {
        val archer = GameState(location = "山林", health = 100, stamina = 90)
        archer.inventory["弓箭"] = 3
        archer.inventory["常见草药"] = 1
        WorldEngine.perform(archer, "与野兽搏斗用药", seed = 5)
        assertTrue((archer.inventory["弓箭"] ?: 0) < 3)
        assertTrue((archer.inventory["弓箭"] ?: 0) >= 0)
        assertEquals(0, archer.inventory["常见草药"])
    }

    @Test
    fun dailyAntiFarmingPerFoe() {
        val state = strongHunter()
        WorldEngine.perform(state, "与野兽搏斗", seed = 11)
        val again = WorldEngine.perform(state, "与野兽搏斗", seed = 11)
        assertFalse(again.success)
        assertEquals(1, state.combatWins)
    }

    @Test
    fun injuryGradesAndDailyRecovery() {
        assertEquals(0, Combat.injuryFor(0, 7))
        assertEquals(1, Combat.injuryFor(0, 8))
        assertEquals(2, Combat.injuryFor(0, 18))
        assertEquals(3, Combat.injuryFor(1, 30))
        val state = GameState(location = "柳溪镇", health = 50)
        state.injuryLevel = 2
        WorldEngine.advanceMinutes(state, 24 * 60)
        assertEquals(1, state.injuryLevel)
        assertTrue(state.health > 50)
    }

    @Test
    fun combatStateSurvivesSaveRoundTripAndOldSaveDefaults() {
        val state = strongHunter()
        WorldEngine.perform(state, "与野兽搏斗", seed = 11)
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(state.combatWins, restored.combatWins)
        assertEquals(state.injuryLevel, restored.injuryLevel)
        assertEquals(state.lastCombatResult, restored.lastCombatResult)
        assertEquals(state.combatDays, restored.combatDays)
        // Old save without combat keys: uninjured, empty record.
        val legacy = SaveCodec.encode(GameState()).toMutableMap()
        listOf("injuryLevel", "combatWins", "combatLosses",
            "lastCombatResult", "combatDays").forEach { legacy.remove(it) }
        val old = SaveCodec.decode(legacy).state
        assertEquals(0, old.injuryLevel)
        assertEquals(0, old.combatWins)
        assertEquals("", old.lastCombatResult)
    }
}
