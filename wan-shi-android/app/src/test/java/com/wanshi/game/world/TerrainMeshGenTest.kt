package com.wanshi.game.world

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 施工线21：地形/河流/道路网格生成门禁。平地冒充地形在此判红。 */
class TerrainMeshGenTest {

    @Test fun heightfieldCountsAndIndices() {
        val mesh = TerrainMeshGen.heightfield(42L, 0.0, 0.0, sizeM = 512.0, stepM = 16.0)
        assertEquals(33 * 33, mesh.vertexCount)
        assertEquals(32 * 32 * 2, mesh.triangleCount)
        assertTrue(TerrainMeshGen.indicesValid(mesh))
        // 法线归一
        var i = 0
        while (i < mesh.normals.size) {
            val len = kotlin.math.sqrt(
                mesh.normals[i] * mesh.normals[i] +
                    mesh.normals[i + 1] * mesh.normals[i + 1] +
                    mesh.normals[i + 2] * mesh.normals[i + 2],
            )
            assertTrue("normal len=$len", abs(len - 1f) < 0.01f)
            i += 3
        }
    }

    @Test fun heightfieldDeterministicAndNotFlat() {
        val a = TerrainMeshGen.heightfield(42L, 0.0, 0.0, sizeM = 4096.0, stepM = 128.0)
        val b = TerrainMeshGen.heightfield(42L, 0.0, 0.0, sizeM = 4096.0, stepM = 128.0)
        assertTrue(a.positions.contentEquals(b.positions))
        assertTrue(a.colors.contentEquals(b.colors))
        // 4km 尺度必有真实起伏（旧平面地面此值为 0）
        assertTrue("relief=${TerrainMeshGen.reliefRangeM(a)}", TerrainMeshGen.reliefRangeM(a) > 5.0)
    }

    @Test fun riverWidthGrowsWithFlow() {
        val small = TerrainMeshGen.riverWidthM(MacroTerrain.RIVER_FLOW_CELLS)
        val big = TerrainMeshGen.riverWidthM(180)
        val huge = TerrainMeshGen.riverWidthM(100000)
        assertTrue(small in 3.0..6.0)
        assertTrue(big > small)
        assertEquals(42.0, huge, 0.001)
    }

    @Test fun riverRibbonValidWhenRiversExist() {
        // 扫 3×3 区域，至少一区有河（水文阈值 70 格，4km 区应有汇流成河）
        var totalSegs = 0
        for (seed in listOf(1L, 7L, 42L, 20261218L)) for (rz in -1..1) for (rx in -1..1) {
            val region = RegionCoord(rx, rz)
            val base = MacroTerrain.elevationAt(seed, region.centerX, region.centerZ)
            val mesh = TerrainMeshGen.riverRibbon(seed, region, base)
            assertTrue(TerrainMeshGen.indicesValid(mesh))
            assertEquals(mesh.vertexCount / 4 * 2, mesh.triangleCount)
            totalSegs += mesh.vertexCount / 4
        }
        assertTrue("no river segments in 3x3 regions", totalSegs > 0)
    }

    @Test fun roadRibbonDrapesAndCounts() {
        val roads = RoadsSettlements.roadGraph(42L, RegionCoord(0, 0))
        assertTrue("road graph empty", roads.isNotEmpty())
        val base = MacroTerrain.elevationAt(42L, 0.0, 0.0)
        val mesh = TerrainMeshGen.roadRibbon(42L, roads, base)
        val expectedSegs = roads.sumOf { it.points.size - 1 }
        assertEquals(expectedSegs * 4, mesh.vertexCount)
        assertTrue(TerrainMeshGen.indicesValid(mesh))
        // 贴地：每段首顶点 y 与地表起伏差 = +0.05（容差内）
        val p0 = roads.first().points.first()
        val expectY = TerrainMeshGen.reliefY(42L, p0.x, p0.z, base) + 0.05
        assertEquals(expectY, mesh.positions[1].toDouble(), 0.01)
    }

    @Test fun stepForDistanceMonotonic() {
        assertTrue(TerrainMeshGen.stepForDistanceM(100.0) < TerrainMeshGen.stepForDistanceM(2000.0))
    }
}
