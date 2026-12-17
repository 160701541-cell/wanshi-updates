package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.2 travel modes, costs and deterministic road risk. */
class TravelTest {

    @Test
    fun baseMinutesDirectAndViaHub() {
        assertEquals(180, Travel.baseMinutes("柳溪镇", "青河县"))
        assertEquals(360, Travel.baseMinutes("青河县", "临江府"))
        // 集市 -> 柳溪镇 -> 溪边 -> 山林 = 10 + 20 + 30（多跳最短路）。
        assertEquals(60, Travel.baseMinutes("集市", "山林"))
        assertNull(Travel.baseMinutes("住处", "临江府")?.takeIf { it <= 0 })
    }

    @Test
    fun modeCostsDiffer() {
        val walk = Travel.plan(180, Travel.Mode.WALK)
        val cart = Travel.plan(180, Travel.Mode.CART)
        val ride = Travel.plan(180, Travel.Mode.RIDE)
        assertEquals(180, walk.minutes)
        assertEquals(0, walk.silver)
        assertTrue(cart.minutes < walk.minutes)
        assertTrue(cart.stamina < walk.stamina)
        assertEquals(6, cart.silver)
        assertEquals(90, ride.minutes)
        assertTrue(ride.stamina < walk.stamina)
    }

    @Test
    fun parseModeFromCommand() {
        assertEquals(Travel.Mode.CART, Travel.parseMode("雇车去青河县"))
        assertEquals(Travel.Mode.RIDE, Travel.parseMode("骑马去青河县"))
        assertEquals(Travel.Mode.WALK, Travel.parseMode("去青河县"))
    }

    @Test
    fun cartTravelDeductsFareAndArrivesFaster() {
        val state = GameState(location = "柳溪镇", silver = 30, stamina = 90, hour = 7)
        val outcome = WorldEngine.perform(state, "雇车去青河县", seed = 1)
        assertTrue(outcome.success)
        assertEquals("青河县", state.location)
        assertTrue(state.silver <= 24)
        assertEquals("雇车", state.lastTravelMode)
    }

    @Test
    fun cartRejectionSpendsNothing() {
        val state = GameState(location = "柳溪镇", silver = 3, stamina = 90)
        val outcome = WorldEngine.perform(state, "雇车去青河县", seed = 1)
        assertTrue(!outcome.success)
        assertEquals(3, state.silver)
        assertEquals("柳溪镇", state.location)
        assertEquals(0, outcome.minutesSpent)
    }

    @Test
    fun rideRequiresHorse() {
        val state = GameState(location = "柳溪镇", silver = 30, stamina = 90)
        val rejected = WorldEngine.perform(state, "骑马去青河县", seed = 1)
        assertTrue(!rejected.success)
        assertEquals("柳溪镇", state.location)
        state.inventory["马匹"] = 1
        val outcome = WorldEngine.perform(state, "骑马去青河县", seed = 1)
        assertTrue(outcome.success)
        assertEquals("青河县", state.location)
        assertEquals("骑乘", state.lastTravelMode)
    }

    @Test
    fun riskRisesAtNightWinterAndLowSecurity() {
        val calm = GameState(month = 6, hour = 9, townSecurity = 80)
        val harsh = GameState(month = 12, hour = 23, townSecurity = 0)
        val calmRisk = Travel.riskScore(calm, 180, Travel.Mode.WALK)
        val harshRisk = Travel.riskScore(harsh, 180, Travel.Mode.WALK)
        assertTrue(harshRisk > calmRisk + 30)
        assertEquals("高", Travel.riskLabel(harshRisk))
        // A cart's company is safer than walking alone.
        assertTrue(
            Travel.riskScore(harsh, 180, Travel.Mode.CART) <
                Travel.riskScore(harsh, 180, Travel.Mode.WALK)
        )
        // Short hops are low risk.
        assertEquals("低", Travel.riskLabel(Travel.riskScore(calm, 10, Travel.Mode.WALK)))
    }

    @Test
    fun encounterDeterministicAndCooldownOncePerDay() {
        var found: Travel.Encounter? = null
        var foundDay = 1
        for (day in 1..30) {
            val state = GameState(month = 12, day = day, hour = 23, townSecurity = 0, silver = 50)
            val encounter = Travel.settleEncounter(
                state, "青河县", "临江府", 360, Travel.Mode.WALK
            )
            if (encounter != null) {
                found = encounter
                foundDay = day
                // Same route same day never repeats.
                assertNull(
                    Travel.settleEncounter(state, "青河县", "临江府", 360, Travel.Mode.WALK)
                )
                break
            }
        }
        assertNotNull("expected an encounter within 30 harsh nights", found)
        // A fresh state on the same day/route settles identically.
        val again = GameState(month = 12, day = foundDay, hour = 23, townSecurity = 0, silver = 50)
        val repeated = Travel.settleEncounter(again, "青河县", "临江府", 360, Travel.Mode.WALK)
        assertEquals(found!!.text, repeated!!.text)
        assertEquals(found.extraMinutes, repeated.extraMinutes)
    }

    @Test
    fun shortTripsNeverEncounter() {
        val state = GameState(month = 12, hour = 23, townSecurity = 0)
        assertNull(Travel.settleEncounter(state, "柳溪镇", "集市", 10, Travel.Mode.WALK))
        assertTrue(state.travelLog.isEmpty())
    }

    @Test
    fun travelStateSaveRoundTripAndOldSaveDefaults() {
        val state = GameState(location = "青河县")
        state.travelLog["柳溪镇->青河县"] = 12L
        state.lastTravelMode = "雇车"
        state.echoesApplied.add("echo_test")
        state.townSecurity = 66
        state.factionStanding["官府"] = 5
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(12L, restored.travelLog["柳溪镇->青河县"])
        assertEquals("雇车", restored.lastTravelMode)
        assertTrue(restored.echoesApplied.contains("echo_test"))
        assertEquals(66, restored.townSecurity)
        assertEquals(5, restored.factionStanding["官府"])
        // Old save without travel fields decodes to safe defaults.
        val old = SaveCodec.encode(GameState()).toMutableMap()
        old.remove("travelLog")
        old.remove("lastTravelMode")
        val legacy = SaveCodec.decode(old).state
        assertTrue(legacy.travelLog.isEmpty())
        assertEquals("", legacy.lastTravelMode)
    }

    @Test
    fun estimateTextShowsCostsAndRisk() {
        val state = GameState(location = "柳溪镇", month = 6, hour = 9)
        val text = Travel.estimateText(state, "青河县")
        assertTrue(text.contains("步行约180分"))
        assertTrue(text.contains("雇车"))
        assertTrue(text.contains("路途风险"))
    }
}
