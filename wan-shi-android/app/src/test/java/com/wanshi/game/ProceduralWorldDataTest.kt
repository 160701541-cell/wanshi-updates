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
    fun adapterPreservesEveryL1BuildingMeterCoordinateAndDimensions() {
        val seed = ProceduralWorldData.WorldSeed(73)
        val source = SettlementGen.L1.generate(seed.value)
        val plan = ProceduralWorldData.generateL1Village(seed)
        val original = source.homes + source.publicBuildings

        assertEquals(original.size, plan.buildings.size)
        original.zip(plan.buildings).forEach { (legacy, adapted) ->
            assertEquals(legacy.x, adapted.center.xMeters, 0.000001)
            assertEquals(legacy.y, adapted.center.zMeters, 0.000001)
            assertEquals(legacy.w, adapted.widthMeters, 0.000001)
            assertEquals(legacy.d, adapted.depthMeters, 0.000001)
            assertEquals(legacy.entranceX, adapted.entrance.xMeters, 0.000001)
            assertEquals(legacy.entranceY, adapted.entrance.zMeters, 0.000001)
        }
    }

    @Test
    fun mainRoadEndpointsMatchL1StreetProjection() {
        val seed = ProceduralWorldData.WorldSeed(81)
        val plan = ProceduralWorldData.generateL1Village(seed)
        val source = SettlementGen.L1.streetIso(seed.value)
        val start = plan.roads.single().start
        val end = plan.roads.single().end
        val expectedStartX = (source.first.first - SettlementGen.L1.ISO_CENTER) / SettlementGen.L1.ISO_PER_METER
        val expectedStartZ = (SettlementGen.L1.ISO_CENTER - source.first.second) / SettlementGen.L1.ISO_PER_METER
        val expectedEndX = (source.second.first - SettlementGen.L1.ISO_CENTER) / SettlementGen.L1.ISO_PER_METER
        val expectedEndZ = (SettlementGen.L1.ISO_CENTER - source.second.second) / SettlementGen.L1.ISO_PER_METER

        assertEquals(expectedStartX, start.xMeters, 0.000001)
        assertEquals(expectedStartZ, start.zMeters, 0.000001)
        assertEquals(expectedEndX, end.xMeters, 0.000001)
        assertEquals(expectedEndZ, end.zMeters, 0.000001)
    }

    @Test
    fun buildingIdsAreUniqueWithinSettlement() {
        val plan = ProceduralWorldData.generateL1Village(ProceduralWorldData.WorldSeed(99))
        assertEquals(plan.buildings.size, plan.buildings.map { it.id }.toSet().size)
    }

    @Test
    fun legacyWorldSeedRemainsUnchangedWhileV2IsStableAndDomainSeparated() {
        val id = "liuxi-save-01"
        assertEquals(id.hashCode() * 2654435761L.toInt(), WorldGen.worldSeed(id))
        assertEquals(WorldGen.worldSeedV2(id), WorldGen.worldSeedV2(id))
        assertNotEquals(WorldGen.worldSeed(id), WorldGen.worldSeedV2(id))
        assertNotEquals(
            WorldGen.domainSeedV2(id, "terrain"),
            WorldGen.domainSeedV2(id, "vegetation")
        )
        assertNotEquals(
            WorldGen.domainSeedV2(id, "terrain", 0),
            WorldGen.domainSeedV2(id, "terrain", 1)
        )
    }

    @Test
    fun mainStreetRenderProjectionConsumesPlanRoadEndpoints() {
        val plan = ProceduralWorldData.generateL1Village(ProceduralWorldData.WorldSeed(81))
        val road = plan.roads.single { it.roadClass == "MAIN" }
        val center = SettlementGen.L1.ISO_CENTER
        val scale = SettlementGen.L1.ISO_PER_METER
        val projectedStart = Pair(center + road.start.xMeters * scale, center - road.start.zMeters * scale)
        val projectedEnd = Pair(center + road.end.xMeters * scale, center - road.end.zMeters * scale)
        val legacy = SettlementGen.L1.streetIso(81)
        assertEquals(legacy.first.first, projectedStart.first, 0.000001)
        assertEquals(legacy.first.second, projectedStart.second, 0.000001)
        assertEquals(legacy.second.first, projectedEnd.first, 0.000001)
        assertEquals(legacy.second.second, projectedEnd.second, 0.000001)
    }

}
