package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProceduralWorldDataTest {
    @Test
    fun worldIdSeedIsStableAndDistinct() {
        assertEquals(
            ProceduralWorldData.WorldSeed.fromWorldId("liuxi-save-01"),
            ProceduralWorldData.WorldSeed.fromWorldId("liuxi-save-01")
        )
        assertNotEquals(
            ProceduralWorldData.WorldSeed.fromWorldId("liuxi-save-01"),
            ProceduralWorldData.WorldSeed.fromWorldId("liuxi-save-02")
        )
    }

    @Test
    fun derivedSeedsAreStableAndDomainSeparated() {
        val seed = ProceduralWorldData.WorldSeed(42)
        assertEquals(seed.derive("building", 7), seed.derive("building", 7))
        assertNotEquals(seed.derive("building", 7), seed.derive("tree", 7))
        assertNotEquals(seed.derive("building", 7), seed.derive("building", 8))
    }

    @Test
    fun l1AdapterPreservesValidatedVillageTopology() {
        val plan = ProceduralWorldData.generateL1Village(ProceduralWorldData.WorldSeed(7))

        assertTrue(plan.violations.isEmpty())
        assertEquals(SettlementGen.L1.HOUSEHOLDS + SettlementGen.L1.PUBLIC_COUNT, plan.buildings.size)
        assertEquals(SettlementGen.L1.BOAR_HERDS, plan.herds.size)
        assertEquals(1, plan.roads.size)
        assertEquals(SettlementGen.L1.POPULATION, plan.population)
        assertEquals(SettlementGen.L1.HOUSEHOLDS, plan.householdCount)
        assertTrue(plan.buildings.all { it.widthMeters > 0.0 && it.depthMeters > 0.0 })
        assertTrue(plan.herds.all { it.animalCount > 0 })
    }

    @Test
    fun sameSeedProducesIdenticalWorldDataAndIds() {
        val seed = ProceduralWorldData.WorldSeed(20261218)
        assertEquals(
            ProceduralWorldData.generateL1Village(seed),
            ProceduralWorldData.generateL1Village(seed)
        )
    }

    @Test
    fun differentSeedsProduceDifferentStreetAndBuildingLayout() {
        val a = ProceduralWorldData.generateL1Village(ProceduralWorldData.WorldSeed(1))
        val b = ProceduralWorldData.generateL1Village(ProceduralWorldData.WorldSeed(2))
        assertNotEquals(a.streetAngleDegrees, b.streetAngleDegrees)
        assertNotEquals(a.buildings.map { it.center }, b.buildings.map { it.center })
    }

    @Test
    fun buildingIdsAreUniqueWithinSettlement() {
        val plan = ProceduralWorldData.generateL1Village(ProceduralWorldData.WorldSeed(99))
        assertEquals(plan.buildings.size, plan.buildings.map { it.id }.toSet().size)
    }
}
