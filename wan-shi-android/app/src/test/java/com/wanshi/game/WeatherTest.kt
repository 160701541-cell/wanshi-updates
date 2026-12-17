package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.5 weather and site capacity. */
class WeatherTest {

    @Test
    fun weatherDeterministicByDateAndLocation() {
        val a = Weather.of(1286, 3, 2, "山林")
        assertEquals(a, Weather.of(1286, 3, 2, "山林"))
        // Across a month the weather varies (not a constant).
        val kinds = (1..30).map { Weather.of(1286, 3, it, "山林") }.toSet()
        assertTrue(kinds.size >= 3)
    }

    @Test
    fun snowOnlyInWinterDistribution() {
        val summer = (1..12).flatMap { month ->
            if (month in 6..8) (1..30).map { Weather.of(1286, month, it, "柳溪镇") }
            else emptyList()
        }
        assertTrue(Weather.Kind.SNOW !in summer)
        val winter = listOf(12, 1, 2).flatMap { month ->
            (1..30).map { Weather.of(1286, month, it, "柳溪镇") }
        }
        assertTrue(Weather.Kind.SNOW in winter)
    }

    @Test
    fun weatherGatherAndTravelDeltas() {
        assertEquals(1, Weather.gatherDelta("fish", Weather.Kind.RAIN))
        assertEquals(-1, Weather.gatherDelta("herb", Weather.Kind.RAIN))
        assertEquals(1, Weather.gatherDelta("hunt", Weather.Kind.SNOW))
        assertEquals(-1, Weather.gatherDelta("mine", Weather.Kind.SNOW))
        assertEquals(0, Weather.gatherDelta("herb", Weather.Kind.CLOUDY))
        assertTrue(Weather.travelRiskDelta(Weather.Kind.SNOW) >
            Weather.travelRiskDelta(Weather.Kind.RAIN))
        assertEquals(0, Weather.travelRiskDelta(Weather.Kind.SUNNY))
        assertEquals(1, Weather.moodDelta(Weather.Kind.SUNNY))
        assertEquals(-1, Weather.moodDelta(Weather.Kind.RAIN))
    }

    @Test
    fun harvestDepletesStockAndCapsAtAvailable() {
        val state = GameState(location = "山林")
        val max = SiteCapacity.maxOf("herb")
        assertEquals(max, SiteCapacity.stock(state, "herb", "山林"))
        assertEquals(5, SiteCapacity.harvest(state, "herb", "山林", 5))
        assertEquals(max - 5, SiteCapacity.stock(state, "herb", "山林"))
        // Requesting more than remains only yields what is left.
        assertEquals(max - 5, SiteCapacity.harvest(state, "herb", "山林", 999))
        assertEquals(0, SiteCapacity.stock(state, "herb", "山林"))
        assertEquals(0, SiteCapacity.harvest(state, "herb", "山林", 3))
        assertEquals("枯竭", SiteCapacity.label(state, "herb", "山林"))
    }

    @Test
    fun stockRecoversOverDaysOncePerDay() {
        val state = GameState(month = 3, day = 1, location = "山林")
        SiteCapacity.harvest(state, "herb", "山林", 20)
        val depleted = SiteCapacity.stock(state, "herb", "山林")
        // Same-day repeated reads do not recover again.
        assertEquals(depleted, SiteCapacity.stock(state, "herb", "山林"))
        state.day = 6
        val recovered = SiteCapacity.stock(state, "herb", "山林")
        assertTrue(recovered > depleted)
        assertTrue(recovered <= SiteCapacity.maxOf("herb"))
        // Long rest caps at max.
        state.month = 6
        assertEquals(SiteCapacity.maxOf("herb"), SiteCapacity.stock(state, "herb", "山林"))
    }

    @Test
    fun winterRecoverySlowerThanSpring() {
        fun recoveredAfter(month: Int): Int {
            val state = GameState(month = month, day = 1, location = "山林")
            SiteCapacity.harvest(state, "wood", "山林", 30)
            state.day = 11
            return SiteCapacity.stock(state, "wood", "山林")
        }
        assertTrue(recoveredAfter(3) > recoveredAfter(12))
    }

    @Test
    fun gatheringThroughEngineDepletesSite() {
        val state = GameState(month = 3, day = 2, location = "山林", stamina = 100)
        state.siteStock[SiteCapacity.key("herb", "山林")] = 1
        state.siteStockDay = Seasons.absoluteDay(state.year, state.month, state.day)
        WorldEngine.perform(state, "采药", seed = 42)
        assertEquals(1, state.inventory["常见草药"] ?: 0)
        assertEquals(0, SiteCapacity.stock(state, "herb", "山林"))
        // Depleted site yields nothing further that day.
        state.stamina = 100
        WorldEngine.perform(state, "采药", seed = 43)
        assertEquals(1, state.inventory["常见草药"] ?: 0)
    }

    @Test
    fun travelRiskIncludesWeather() {
        // Find a snowy winter day at the town and compare with a sunny one.
        var snowy: GameState? = null
        var sunny: GameState? = null
        for (day in 1..30) {
            val candidate = GameState(month = 12, day = day, hour = 10, location = "柳溪镇")
            when (Weather.of(candidate)) {
                Weather.Kind.SNOW -> if (snowy == null) snowy = candidate
                Weather.Kind.SUNNY -> if (sunny == null) sunny = candidate
                else -> Unit
            }
        }
        assertTrue(snowy != null && sunny != null)
        assertTrue(
            Travel.riskScore(snowy!!, 180, Travel.Mode.WALK) >
                Travel.riskScore(sunny!!, 180, Travel.Mode.WALK)
        )
    }

    @Test
    fun siteStockSaveRoundTrip() {
        val state = GameState(month = 4, day = 3, location = "溪边")
        SiteCapacity.harvest(state, "fish", "溪边", 7)
        val encoded = SaveCodec.encode(state)
        val decoded = SaveCodec.decode(encoded).state
        assertEquals(
            SiteCapacity.stock(state, "fish", "溪边"),
            SiteCapacity.stock(decoded, "fish", "溪边")
        )
        assertEquals(state.siteStockDay, decoded.siteStockDay)
    }

    @Test
    fun oldSaveWithoutSiteStockDefaultsFull() {
        val state = GameState(location = "山林")
        val encoded = SaveCodec.encode(state).toMutableMap()
        encoded.remove("siteStock")
        encoded.remove("siteStockDay")
        val decoded = SaveCodec.decode(encoded).state
        assertEquals(
            SiteCapacity.maxOf("mine"),
            SiteCapacity.stock(decoded, "mine", "山林")
        )
        // Corrupt stock values are clamped, never above max.
        val corrupt = SaveCodec.encode(state).toMutableMap()
        corrupt["siteStock"] = SaveCodec.encode(
            GameState().apply { siteStock["mine@山林"] = 999 }
        ).getValue("siteStock")
        val clamped = SaveCodec.decode(corrupt).state
        assertEquals(
            SiteCapacity.maxOf("mine"),
            SiteCapacity.stock(clamped, "mine", "山林")
        )
    }
}
