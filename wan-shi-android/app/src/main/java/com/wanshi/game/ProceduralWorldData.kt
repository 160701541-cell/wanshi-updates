package com.wanshi.game

import kotlin.math.cos
import kotlin.math.sin

/**
 * Stable, renderer-independent world data contract.
 *
 * Generation owns topology and world-space placement. Renderers may project these
 * meter coordinates into their own scene units, but must not invent alternate
 * authoritative building positions.
 */
object ProceduralWorldData {
    data class WorldSeed(val value: Int) {
        companion object {
            /** Stable UTF-8 FNV-1a seed; unlike String.hashCode this is explicit and versionable. */
            fun fromWorldId(worldId: String): WorldSeed {
                var hash = 0x811C9DC5.toInt()
                worldId.toByteArray(Charsets.UTF_8).forEach { byte ->
                    hash = (hash xor (byte.toInt() and 0xff)) * 0x01000193
                }
                return WorldSeed(hash)
            }
        }

        fun derive(domain: String, index: Int = 0): Int {
            var hash = value xor 0x9E3779B9.toInt()
            domain.toByteArray(Charsets.UTF_8).forEach { byte ->
                hash = (hash xor (byte.toInt() and 0xff)) * 0x01000193
            }
            hash = hash xor (index * 0x85EBCA6B.toInt())
            hash = hash xor (hash ushr 16)
            hash *= 0x7FEB352D
            hash = hash xor (hash ushr 15)
            return hash
        }
    }

    data class WorldCoord(val xMeters: Double, val zMeters: Double)

    data class WorldBounds(
        val minX: Double,
        val minZ: Double,
        val maxX: Double,
        val maxZ: Double
    ) {
        init {
            require(minX <= maxX && minZ <= maxZ)
        }
    }

    enum class BuildingRole { RESIDENTIAL, ANCESTRAL_HALL, SCHOOL, CLINIC, MARKET, FORGE, WELL }

    data class BuildingInstance(
        val id: String,
        val role: BuildingRole,
        val center: WorldCoord,
        val widthMeters: Double,
        val depthMeters: Double,
        val entrance: WorldCoord,
        val variantSeed: Int,
        val publicBuilding: Boolean
    )

    data class RoadSegment(
        val id: String,
        val start: WorldCoord,
        val end: WorldCoord,
        val widthMeters: Double,
        val roadClass: String
    )

    data class HerdInstance(
        val id: String,
        val center: WorldCoord,
        val animalCount: Int
    )

    data class SettlementPlan(
        val seed: WorldSeed,
        val population: Int,
        val householdCount: Int,
        val builtRadiusMeters: Double,
        val streetAngleDegrees: Double,
        val buildings: List<BuildingInstance>,
        val roads: List<RoadSegment>,
        val herds: List<HerdInstance>,
        val violations: List<String>,
        val bounds: WorldBounds
    )

    /**
     * Adapts the existing L1 village generator into renderer-neutral meter-space
     * data. It intentionally reuses the established generator and validator.
     */
    fun generateL1Village(seed: WorldSeed): SettlementPlan {
        val source = SettlementGen.L1.generate(seed.value)
        val angle = Math.toRadians(source.streetAngleDeg)
        val ux = cos(angle)
        val uz = sin(angle)

        fun role(kind: String): BuildingRole = when (kind) {
            "住宅" -> BuildingRole.RESIDENTIAL
            "祠堂" -> BuildingRole.ANCESTRAL_HALL
            "私塾" -> BuildingRole.SCHOOL
            "医馆" -> BuildingRole.CLINIC
            "集市" -> BuildingRole.MARKET
            "铁匠铺" -> BuildingRole.FORGE
            else -> BuildingRole.WELL
        }

        val buildings = (source.homes + source.publicBuildings).mapIndexed { index, home ->
            BuildingInstance(
                id = "l1-village-${seed.value}-building-$index",
                role = role(home.kind),
                center = WorldCoord(home.x, home.y),
                widthMeters = home.w,
                depthMeters = home.d,
                entrance = WorldCoord(home.entranceX, home.entranceY),
                variantSeed = seed.derive("building", index) xor home.variant,
                publicBuilding = home.kind != "住宅"
            )
        }

        val radius = source.builtRadiusM
        val road = RoadSegment(
            id = "l1-village-${seed.value}-main-street",
            start = WorldCoord(-ux * radius, -uz * radius),
            end = WorldCoord(ux * radius, uz * radius),
            widthMeters = 5.0,
            roadClass = "MAIN"
        )
        val herds = source.herds.mapIndexed { index, herd ->
            HerdInstance(
                id = "l1-village-${seed.value}-herd-$index",
                center = WorldCoord(herd.x, herd.y),
                animalCount = herd.size
            )
        }
        val extent = radius + 1200.0
        return SettlementPlan(
            seed = seed,
            population = source.population,
            householdCount = source.households,
            builtRadiusMeters = radius,
            streetAngleDegrees = source.streetAngleDeg,
            buildings = buildings,
            roads = listOf(road),
            herds = herds,
            violations = source.violations,
            bounds = WorldBounds(-extent, -extent, extent, extent)
        )
    }
}
