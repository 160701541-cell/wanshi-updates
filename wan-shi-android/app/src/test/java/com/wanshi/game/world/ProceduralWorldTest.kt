package com.wanshi.game.world

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** PG0–PG3 确定性与常识审计。世界只由 (seed, 坐标) 决定。 */
class ProceduralWorldTest {

    // ---------- PG0 schema ----------
    @Test fun splitMix64PinnedVectors() {
        val rng = WorldSchema.SplitMix64(0)
        // 钉死首值：改算法=换世界，必须显式升 schema 版本。
        assertEquals(-2152535657050944081L, rng.nextLong()) // 0xE220A8397B1DCDAF
        assertEquals(7960286522194355700L, rng.nextLong()) // 0x6E789E6AA1B965F4
        assertEquals(487617019471545679L, rng.nextLong()) // 0x06C45D188009454F
    }

    @Test fun coordFloorSemanticsNegative() {
        assertEquals(ChunkCoord(0, 0), chunkOf(0.0, 255.9))
        assertEquals(ChunkCoord(-1, -1), chunkOf(-1.0, -1.0))
        assertEquals(ChunkCoord(-1, 0), chunkOf(-256.0, 0.0))
        assertEquals(RegionCoord(-1, -1), ChunkCoord(-1, -1).region)
        assertEquals(RegionCoord(1, 0), ChunkCoord(16, 0).region)
        assertEquals(4096, WorldSchema.REGION_M)
    }

    @Test fun layerSubSeedsIndependent() {
        val layers = WorldSchema.Layer.values()
        val hashes = layers.map { WorldSchema.hash(42L, it, 3, 7) }
        assertEquals(layers.size, hashes.toSet().size)
        // 同层同坐标必同值，不同坐标必异值（抽样）
        assertEquals(
            WorldSchema.hash01(42L, WorldSchema.Layer.TERRAIN, 3, 7),
            WorldSchema.hash01(42L, WorldSchema.Layer.TERRAIN, 3, 7), 0.0,
        )
        assertNotEquals(
            WorldSchema.hash01(42L, WorldSchema.Layer.TERRAIN, 3, 7),
            WorldSchema.hash01(42L, WorldSchema.Layer.TERRAIN, 3, 8),
        )
    }

    // ---------- PG1 地形水文 ----------
    @Test fun chunkBorderSeamless() {
        val seed = 20261218L
        // 共享边同一世界坐标：左块右边缘 == 右块左边缘，逐点相等。
        for (k in 0..16) {
            val z = k * 16.0
            assertEquals(
                MacroTerrain.elevationAt(seed, 256.0, z),
                MacroTerrain.elevationAt(seed, ChunkCoord(1, 0).originX, z), 0.0,
            )
        }
        val a = MacroTerrain.chunkTerrain(seed, ChunkCoord(0, 0))
        val b = MacroTerrain.chunkTerrain(seed, ChunkCoord(1, 0))
        assertTrue(a.borderElevations.intersect(b.borderElevations.toSet()).isNotEmpty())
    }

    @Test fun terrainRangesAndBiomeDiversity() {
        val biomes = mutableSetOf<MacroTerrain.Biome>()
        var water = 0; var total = 0; var maxElev = -1e9
        for (seed in 1L..12L) {
            for (gz in -8..8) for (gx in -8..8) {
                val x = gx * 1024.0; val z = gz * 1024.0
                val e = MacroTerrain.elevationAt(seed, x, z)
                assertTrue("高程越界 $e", e in -160.0..2200.0)
                assertTrue(MacroTerrain.moistureAt(seed, x, z) in 0.0..1.0)
                assertTrue(MacroTerrain.fertilityAt(seed, x, z) in 0.0..1.0)
                biomes += MacroTerrain.biomeAt(seed, x, z)
                if (e < 0) water++
                total++; if (e > maxElev) maxElev = e
            }
        }
        assertTrue("生物群系太少 $biomes", biomes.size >= 6)
        assertTrue("应有水域", water > 0)
        assertTrue("应有高山 max=$maxElev", maxElev > 380.0)
        assertTrue("不应全是水", water < total * 0.8)
    }

    @Test fun hydrologyFlowsDownhillAndAccumulates() {
        var rivers = 0
        for (seed in listOf(1L, 7L, 42L, 20261218L)) {
            val grid = MacroTerrain.macroGrid(seed, RegionCoord(0, 0))
            assertEquals(64 * 64, grid.size)
            val byCoord = grid.associateBy { it.gx to it.gz }
            for (cell in grid) {
                assertTrue(cell.flowCells >= 1)
                if (cell.isRiver) rivers++
                if (!cell.isSink) {
                    val down = byCoord[cell.flowToGx to cell.flowToGz]
                    if (down != null) {
                        assertTrue(
                            "水往高处流 ${cell.elevationM} -> ${down.elevationM}",
                            down.elevationM < cell.elevationM,
                        )
                        assertTrue(
                            "下游汇流应≥上游",
                            down.flowCells >= cell.flowCells,
                        )
                    }
                }
                if (cell.isLake) assertTrue(cell.isSink)
            }
        }
        assertTrue("四区应有河流格 rivers=$rivers", rivers > 0)
    }

    // ---------- PG2 生态资源 ----------
    @Test fun resourceHabitatRules() {
        var nodes = 0
        val kinds = mutableSetOf<EcologyResources.ResourceKind>()
        for (seed in 1L..8L) {
            for (cz in -2..2) for (cx in -2..2) {
                for (n in EcologyResources.nodesInChunk(seed, ChunkCoord(cx, cz))) {
                    nodes++; kinds += n.kind
                    val elev = MacroTerrain.elevationAt(seed, n.x, n.z)
                    val slope = MacroTerrain.slopeAt(seed, n.x, n.z)
                    when (n.kind) {
                        EcologyResources.ResourceKind.FISH ->
                            assertTrue("鱼不在水里 elev=$elev", elev < 0 ||
                                MacroTerrain.isRiverAt(seed, n.x, n.z) ||
                                MacroTerrain.isLakeAt(seed, n.x, n.z))
                        EcologyResources.ResourceKind.TREE,
                        EcologyResources.ResourceKind.BAMBOO,
                        EcologyResources.ResourceKind.HERB,
                        EcologyResources.ResourceKind.GAME ->
                            assertTrue("陆生资源下水/陡崖 elev=$elev slope=$slope",
                                elev >= 1.0 && slope < 0.65)
                        EcologyResources.ResourceKind.ORE ->
                            assertTrue("矿不在山里 elev=$elev", elev > 220.0)
                        else -> Unit
                    }
                    assertTrue(n.amount > 0 && n.quality in 1..5 && n.respawnDays > 0)
                    assertEquals(ChunkCoord(cx, cz), chunkOf(n.x, n.z))
                }
            }
        }
        assertTrue("节点太少 $nodes", nodes > 200)
        assertTrue("种类太少 $kinds", kinds.size >= 5)
    }

    @Test fun resourceNodeOrderIndependent() {
        val seed = 99L
        val forward = (0..3).flatMap { EcologyResources.nodesInChunk(seed, ChunkCoord(it, 0)) }
        val shuffled = listOf(3, 1, 0, 2)
            .flatMap { EcologyResources.nodesInChunk(seed, ChunkCoord(it, 0)) }
        assertEquals(forward.map { it.id }.sorted(), shuffled.map { it.id }.sorted())
        assertEquals(forward.sortedBy { it.id }, shuffled.sortedBy { it.id })
        // 单格直查与区块批量一致
        forward.firstOrNull()?.let { n ->
            val gx = n.id.split(":")[1].toInt(); val gz = n.id.split(":")[2].toInt()
            assertEquals(n, EcologyResources.nodeAtCell(seed, gx, gz))
        }
    }

    // ---------- PG3 聚落道路 ----------
    @Test fun settlementsOnLandAndPopulated() {
        var total = 0; var emptyRegions = 0
        for (seed in 1L..10L) {
            for (rz in -1..1) for (rx in -1..1) {
                val list = RoadsSettlements.settlementsInRegion(seed, RegionCoord(rx, rz))
                if (list.isEmpty()) emptyRegions++ // 深海区允许无聚落
                assertEquals(list.map { it.id }.sorted(), list.map { it.id })
                for (s in list) {
                    total++
                    val elev = MacroTerrain.elevationAt(seed, s.x, s.z)
                    val slope = MacroTerrain.slopeAt(seed, s.x, s.z)
                    assertTrue("${s.name} 落水 elev=$elev", elev >= 1.5)
                    assertTrue("${s.name} 陡坡 slope=$slope", slope <= 0.4)
                    assertTrue(s.population in s.tier.minPop..s.tier.maxPop)
                    assertTrue(s.radiusM in 50.0..700.0)
                    assertTrue(s.name.length == 2)
                }
            }
        }
        assertTrue("聚落太少 total=$total emptyRegions=$emptyRegions", total >= 70)
        assertTrue("空区太多 emptyRegions=$emptyRegions/90", emptyRegions <= 20)
    }

    @Test fun roadGraphConnectedWithRealEndpoints() {
        for (seed in listOf(1L, 7L, 42L, 20261218L)) {
            val center = RegionCoord(0, 0)
            val nodes = RoadsSettlements.settlementsAround(seed, center, 1)
            val roads = RoadsSettlements.roadGraph(seed, center)
            assertTrue("道路太少", roads.size >= nodes.size - 1)
            val byId = nodes.associateBy { it.id }
            val adj = mutableMapOf<String, MutableSet<String>>()
            for (r in roads) {
                val a = byId.getValue(r.fromId); val b = byId.getValue(r.toId)
                assertEquals(a.x, r.points.first().x, 0.001)
                assertEquals(a.z, r.points.first().z, 0.001)
                assertEquals(b.x, r.points.last().x, 0.001)
                assertEquals(b.z, r.points.last().z, 0.001)
                assertTrue(r.lengthM >= kotlin.math.hypot(b.x - a.x, b.z - a.z) - 0.01)
                assertTrue(r.maxGrade >= 0.0)
                // 穿水必标桥（反查折线采样点）
                val crossesWater = r.points.any { MacroTerrain.isMajorWaterAt(seed, it.x, it.z) }
                if (crossesWater) assertTrue("穿水未标桥 ${r.id}", r.hasBridge)
                adj.getOrPut(r.fromId) { mutableSetOf() } += r.toId
                adj.getOrPut(r.toId) { mutableSetOf() } += r.fromId
            }
            // BFS 全连通
            val seen = mutableSetOf(nodes.first().id)
            val queue = ArrayDeque<String>(); queue += nodes.first().id
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                for (next in adj[cur].orEmpty()) if (seen.add(next)) queue += next
            }
            assertEquals("道路图不连通 seed=$seed", nodes.size, seen.size)
            // 归属过滤不重不漏（本区道路是全图子集且 id 唯一）
            val owned = RoadsSettlements.roadsInRegion(seed, center)
            assertEquals(owned.map { it.id }.toSet().size, owned.size)
            assertTrue(roads.map { it.id }.containsAll(owned.map { it.id }))
            assertTrue(owned.all { it.ownerRegion == center })
        }
    }

    // ---------- 整块确定性 / 种子扫测 ----------
    @Test fun chunkDeterministicOrderIndependentSeedSensitive() {
        val coords = listOf(ChunkCoord(0, 0), ChunkCoord(1, 0), ChunkCoord(-2, 3), ChunkCoord(5, -4))
        val first = coords.map { ProceduralWorld.generateChunk(42L, it).digest }
        val again = coords.reversed().map { ProceduralWorld.generateChunk(42L, it).digest }.reversed()
        assertEquals(first, again)
        val otherSeed = coords.map { ProceduralWorld.generateChunk(43L, it).digest }
        assertNotEquals(first, otherSeed)
        assertEquals(WorldSchema.VERSION, ProceduralWorld.generateChunk(42L, coords[0]).schemaVersion)
    }

    @Test fun seedSweepInvariants() {
        val digests = mutableSetOf<String>()
        for (seed in 1L..40L) {
            val chunk = ProceduralWorld.generateChunk(seed, ChunkCoord(0, 0))
            digests += chunk.digest
            assertTrue(chunk.terrain.minElevM <= chunk.terrain.meanElevM)
            assertTrue(chunk.terrain.meanElevM <= chunk.terrain.maxElevM)
            assertTrue(chunk.terrain.waterFraction in 0.0..1.0)
            assertEquals(289, chunk.terrain.biomeCounts.values.sum())
            assertTrue(chunk.ecology.meanVegetation in 0.0..1.0)
            assertTrue(abs(chunk.ecology.nodes.size - chunk.ecology.kindCounts.values.sum()) == 0)
        }
        assertTrue("种子没真正改变世界 distinct=${digests.size}", digests.size >= 38)
    }
}
