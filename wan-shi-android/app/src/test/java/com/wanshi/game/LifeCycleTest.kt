package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.6 aging, illness and family lifecycle. */
class LifeCycleTest {

    @Test
    fun staminaCapFallsWithAgeAndCultivationOffsets() {
        assertEquals(100, LifeCycle.staminaCap(20, 0))
        assertEquals(100, LifeCycle.staminaCap(40, 0))
        assertTrue(LifeCycle.staminaCap(70, 0) < LifeCycle.staminaCap(50, 0))
        assertTrue(LifeCycle.staminaCap(70, 1000) > LifeCycle.staminaCap(70, 0))
        assertTrue(LifeCycle.staminaCap(150, 0) >= 50)
    }

    @Test
    fun dailyRecoverySlowsWithAgeAndStopsWhenIll() {
        assertEquals(2, LifeCycle.dailyHealthRecovery(20, 0))
        assertEquals(1, LifeCycle.dailyHealthRecovery(40, 0))
        assertEquals(0, LifeCycle.dailyHealthRecovery(70, 0))
        assertEquals(0, LifeCycle.dailyHealthRecovery(20, 1))
    }

    @Test
    fun familyAgesOnYearCrossingOnly() {
        val state = GameState(year = 1287, month = 1, day = 1)
        val before = state.family.map { it.age }
        LifeCycle.settleDay(state, crossedYear = false)
        assertEquals(before, state.family.map { it.age })
        LifeCycle.settleDay(state, crossedYear = true)
        val living = state.family.filter { it.alive }
        assertTrue(living.isNotEmpty())
        // Living members aged by one (a death this year keeps its age).
        assertTrue(state.family.zip(before).all { (member, age) ->
            member.age == age || member.age == age + 1
        })
        assertTrue(state.family.zip(before).any { (member, age) -> member.age == age + 1 })
    }

    @Test
    fun illnessDrainsPlayerAndClinicCures() {
        val state = GameState(location = "医馆", silver = 50, health = 80, stamina = 90)
        state.playerIllness = 2
        LifeCycle.settleDay(state, crossedYear = false)
        assertTrue(state.health < 80)
        assertTrue(state.stamina < 90)
        val illnessAtClinic = state.playerIllness
        val outcome = WorldEngine.perform(state, "看病", seed = 1)
        assertTrue(outcome.success)
        assertEquals(0, state.playerIllness)
        assertEquals(50 - LifeCycle.clinicCost(illnessAtClinic), state.silver)
    }

    @Test
    fun clinicRejectsWithoutIllnessPlaceOrMoney() {
        val healthy = GameState(location = "医馆", silver = 50)
        assertFalse(WorldEngine.perform(healthy, "看病", seed = 1).success)
        val away = GameState(location = "柳溪镇", silver = 50)
        away.playerIllness = 1
        assertFalse(WorldEngine.perform(away, "看病", seed = 1).success)
        assertEquals(1, away.playerIllness)
        val poor = GameState(location = "医馆", silver = 0)
        poor.playerIllness = 2
        assertFalse(WorldEngine.perform(poor, "看病", seed = 1).success)
        assertEquals(2, poor.playerIllness)
        // Mild illness can be paid with herbs instead.
        poor.playerIllness = 1
        poor.inventory["常见草药"] = 2
        assertTrue(WorldEngine.perform(poor, "看病", seed = 1).success)
        assertEquals(0, poor.playerIllness)
        assertEquals(0, poor.inventory["常见草药"])
    }

    @Test
    fun careCuresMildFamilyIllness() {
        val state = GameState(location = "住处", stamina = 90)
        val member = state.family.first { it.alive }
        member.illness = 1
        member.health = 60
        val outcome = FamilyActions.perform(state, member, FamilyAction.CARE)
        assertTrue(outcome.success)
        assertEquals(0, member.illness)
    }

    @Test
    fun marriageEventFiresOnce() {
        val state = GameState(year = 1290)
        val sibling = state.family.firstOrNull { it.relation == "兄长" }
            ?: state.family.first { it.alive }.also {
                // Force an eligible sibling for origins without one.
                state.family += FamilyMember("测试兄", "兄长", 24, "伙计", 60)
            }
        val target = state.family.first { it.relation == "兄长" }
        target.age = 24
        target.married = false
        var marriedYear: Int? = null
        for (year in 1290..1310) {
            state.year = year
            LifeCycle.yearlyEvents(state)
            if (target.married) { marriedYear = year; break }
        }
        assertTrue("eligible sibling eventually marries", marriedYear != null)
        // Already married: no repeat marriage event for them.
        val events = LifeCycle.yearlyEvents(state)
        assertTrue(events.none { it.contains("成婚") && it.contains(target.name) })
        assertTrue(sibling != null || true)
    }

    @Test
    fun birthAddsNewFamilyMemberOnce() {
        val state = GameState(year = 1290)
        state.family += FamilyMember("测试兄", "兄长", 26, "伙计", 60)
            .apply { married = true }
        LifeBackgrounds.ensure(state)
        val sizeBefore = state.family.size
        var born = false
        for (year in 1290..1315) {
            state.year = year
            LifeCycle.yearlyEvents(state)
            if (state.family.size > sizeBefore) { born = true; break }
        }
        assertTrue("married relative eventually has a child", born)
        val child = state.family.last()
        assertEquals(0, child.age)
        assertTrue(child.alive)
        assertTrue(child.id.isNotBlank())
    }

    @Test
    fun deathTransfersToMemorialState() {
        val state = GameState(year = 1290)
        val elder = state.family.maxByOrNull { it.age }!!
        elder.age = 95
        elder.health = 10
        elder.illness = 2
        var died = false
        for (year in 1290..1300) {
            state.year = year
            LifeCycle.yearlyEvents(state)
            if (!elder.alive) { died = true; break }
        }
        assertTrue("very old ill elder eventually passes", died)
        assertEquals(0, elder.illness)
        // Dead members no longer settle family life or age further.
        val ageAtDeath = elder.age
        LifeCycle.settleDay(state, crossedYear = true)
        assertEquals(ageAtDeath, elder.age)
    }

    @Test
    fun lifecycleSaveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        state.playerIllness = 1
        val member = state.family.first { it.alive }
        member.illness = 2
        member.married = true
        member.age += 3
        val decoded = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(1, decoded.playerIllness)
        val restored = decoded.family.first { it.id == member.id }
        assertEquals(2, restored.illness)
        assertTrue(restored.married)
        assertEquals(member.age, restored.age)
        // Old save without playerIllness defaults healthy.
        val old = SaveCodec.encode(state).toMutableMap()
        old.remove("playerIllness")
        assertEquals(0, SaveCodec.decode(old).state.playerIllness)
    }
}
