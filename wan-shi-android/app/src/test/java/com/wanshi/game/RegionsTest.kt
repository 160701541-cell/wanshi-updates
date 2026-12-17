package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P4.9 九州区域扩展: three new regions with shops, capacity,
 * specialty price gaps, travel routes/risk, climate and NPC
 * persona frames; old saves gain the new NPCs by default.
 */
class RegionsTest {

    private fun stateAt(location: String, hour: Int = 10): GameState =
        GameState(background = "柳溪镇普通人家", location = location, hour = hour, silver = 2000, stamina = 100)

    @Test
    fun regionDefinitionsAreComplete() {
        assertEquals(3, Regions.newRegions.size)
        Regions.newRegions.forEach { name ->
            val def = Regions.defOf(name)
            assertNotNull(def)
            assertTrue(def!!.faction.isNotBlank())
            assertTrue(def.security in 0..100)
            assertTrue(def.specialties.isNotEmpty())
            assertTrue(def.capacityKinds.isNotEmpty())
            def.specialties.forEach { assertNotNull(ItemCatalog.find(it)) }
            assertTrue(name in Travel.destinations)
            assertNotNull(ActionRules.shops[name])
            assertTrue(WorldEnvironment.profile(name).description.isNotBlank())
        }
    }

    @Test
    fun eachRegionHasTwoNpcsWithPersonaFrames() {
        val state = GameState(background = "柳溪镇普通人家")
        Regions.newRegions.forEach { region ->
            val locals = state.people.filter { it.location == region }
            assertEquals(2, locals.size)
            locals.forEach { person ->
                val persona = Regions.personaOf(person)
                assertNotNull(persona)
                assertTrue(persona!!.personality.isNotBlank())
                assertTrue(persona.background.isNotBlank())
                assertTrue(person.goal.isNotBlank())
                // Engine frame reaches the NPC API system prompt.
                val frame = NpcApi.personaFrame(state, person)
                assertEquals(persona.background, frame.background)
                assertTrue(NpcApi.systemPrompt(frame).contains(persona.background))
                assertEquals(persona.personality, DialogueLibrary.personalityOf(person))
            }
        }
    }

    @Test
    fun travelRoutesReachNewRegions() {
        assertEquals(600, Travel.baseMinutes("青河县", "北境边塞"))
        assertEquals(480, Travel.baseMinutes("山林", "南疆药谷"))
        assertEquals(420, Travel.baseMinutes("临江府", "东海渔港"))
        // Via-hub journeys resolve from town.
        assertNotNull(Travel.baseMinutes("柳溪镇", "北境边塞"))
        assertNotNull(Travel.baseMinutes("柳溪镇", "东海渔港"))
        assertNotNull(Travel.baseMinutes("柳溪镇", "南疆药谷"))
        // Long haul: cart fare is a real transport cost.
        assertTrue(RegionalMarkets.roundTripFare("青河县", "北境边塞") > 0)
    }

    @Test
    fun specialtyPriceGapsFavourOrigin() {
        val state = stateAt("北境边塞")
        val hide = ItemCatalog.find("兽皮")!!
        assertTrue(
            RegionalMarkets.buyPriceAt(state, "北境边塞", hide) <
                RegionalMarkets.buyPriceAt(state, "临江府", hide)
        )
        val herb = ItemCatalog.find("人参")!!
        assertTrue(
            RegionalMarkets.buyPriceAt(state, "南疆药谷", herb) <
                RegionalMarkets.buyPriceAt(state, "临江府", herb)
        )
        val pearl = ItemCatalog.find("珍珠")!!
        assertTrue(
            RegionalMarkets.buyPriceAt(state, "东海渔港", pearl) <
                RegionalMarkets.buyPriceAt(state, "临江府", pearl)
        )
        // Grain is dear at the border: the gap cuts both ways.
        val rice = ItemCatalog.find("白米")!!
        assertTrue(
            RegionalMarkets.buyPriceAt(state, "北境边塞", rice) >
                RegionalMarkets.buyPriceAt(state, "青河县", rice)
        )
        // Prices stay clamped to [base/2, base*2] in every region.
        Regions.newRegions.forEach { region ->
            val price = RegionalMarkets.regionalPrice(state, region, hide)
            assertTrue(price in maxOf(1, hide.basePrice / 2)..hide.basePrice * 2)
        }
    }

    @Test
    fun regionalShopsTradeWithConservation() {
        val state = stateAt("北境边塞")
        val merchant = state.people.first { it.id == "npc_border_merchant" }
        val silverBefore = state.silver
        val wealthBefore = merchant.wealth
        val outcome = WorldEngine.perform(state, "购买兽皮1")
        assertTrue(outcome.message, outcome.success)
        assertEquals(1, state.inventory["兽皮"] ?: 0)
        assertEquals(silverBefore - state.silver, merchant.wealth - wealthBefore)
        assertTrue(state.silver < silverBefore)
    }

    @Test
    fun gatheringWorksInNewRegions() {
        val valley = stateAt("南疆药谷")
        val herbOutcome = WorldEngine.perform(valley, "采药")
        assertTrue(herbOutcome.message, herbOutcome.success)
        val port = stateAt("东海渔港")
        val fishOutcome = WorldEngine.perform(port, "钓鱼")
        assertTrue(fishOutcome.minutesSpent > 0)
        val border = stateAt("北境边塞")
        val huntOutcome = WorldEngine.perform(border, "狩猎")
        assertTrue(huntOutcome.minutesSpent > 0)
        // Capacity summary names the local site kinds.
        assertTrue(SiteCapacity.summary(valley).contains("药草"))
        assertTrue(SiteCapacity.summary(port).contains("渔场"))
    }

    @Test
    fun climateDiffersByRegion() {
        var northSnow = 0
        var southRainFog = 0
        var eastFogRain = 0
        for (day in 1..28) {
            if (Weather.of(1286, 12, day, "北境边塞") == Weather.Kind.SNOW) northSnow++
            val south = Weather.of(1286, 6, day, "南疆药谷")
            if (south == Weather.Kind.RAIN || south == Weather.Kind.FOG) southRainFog++
            val east = Weather.of(1286, 6, day, "东海渔港")
            if (east == Weather.Kind.FOG || east == Weather.Kind.RAIN) eastFogRain++
        }
        assertTrue("north winter snow $northSnow", northSnow >= 14)
        assertTrue("south rain/fog $southRainFog", southRainFog >= 14)
        assertTrue("east fog/rain $eastFogRain", eastFogRain >= 10)
        // Deterministic: same day and place, same weather.
        assertEquals(
            Weather.of(1286, 12, 3, "北境边塞"),
            Weather.of(1286, 12, 3, "北境边塞")
        )
    }

    @Test
    fun borderSecurityRaisesRoadRisk() {
        val border = stateAt("北境边塞")
        val town = stateAt("柳溪镇")
        assertTrue(Regions.securityRiskDelta("北境边塞") > 0)
        assertEquals(0, Regions.securityRiskDelta("柳溪镇"))
        assertTrue(
            Travel.riskScore(border, 600, Travel.Mode.WALK) >
                Travel.riskScore(town, 600, Travel.Mode.WALK)
        )
    }

    @Test
    fun npcSchedulesStayInTheirRegion() {
        val state = GameState(background = "柳溪镇普通人家")
        state.people.filter { it.location in Regions.newRegions }.forEach { person ->
            for (hour in listOf(6, 10, 15, 22)) {
                assertEquals(
                    person.location,
                    ActionRules.scheduledLocation(person, hour)
                )
            }
        }
    }

    @Test
    fun oldSaveGainsNewNpcsAndRoundTrips() {
        // Old save: people block only knows the original twelve.
        val old = GameState(background = "柳溪镇普通人家")
        val encoded = SaveCodec.encode(old).toMutableMap()
        encoded.remove("people")
        val restored = SaveCodec.decode(encoded).state
        assertEquals(19, restored.people.size)
        assertNotNull(restored.people.firstOrNull { it.id == "npc_valley_healer" })
        // Round-trip keeps regional stock and NPC state.
        val state = stateAt("东海渔港")
        state.people.first { it.id == "npc_port_merchant" }.affinity = 33
        val again = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals("东海渔港", again.location)
        assertEquals(33, again.people.first { it.id == "npc_port_merchant" }.affinity)
        assertTrue((again.specialtyMarketStock["东海渔港::鱼干"] ?: 0) > 0)
    }
}
