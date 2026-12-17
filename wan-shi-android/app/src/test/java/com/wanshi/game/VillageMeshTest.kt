package com.wanshi.game

import com.wanshi.game.render3d.VillageMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** P0 真3D主画面: 程序化村落 GLB 生成 (建筑/道路/河流/田地/集市) 与坐标映射。 */
class VillageMeshTest {

    @Test
    fun villageGlbIsValidAndComplete() {
        val (glb, layout) = VillageMesh.buildVillage(12345, winter = true)
        assertEquals("glTF", String(glb.copyOfRange(0, 4)))
        val bb = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(2, bb.getInt(4))
        assertEquals(glb.size, bb.getInt(8))
        assertTrue("houses=${layout.houses}", layout.houses >= 14)
        assertEquals(10, layout.stalls)
        assertTrue("trees=${layout.trees}", layout.trees >= 20)
        assertTrue("triangles=${layout.triangles}", layout.triangles in 5000..120000)
        // layout.bytes 是总字节(基础层GLB+各建筑拆分GLB), 不是基础层 alone
        val parts = VillageMesh.buildVillageParts(12345, winter = true)
        assertTrue(parts.base.contentEquals(glb))
        assertEquals(glb.size + parts.buildings.sumOf { it.opaque.size }, layout.bytes)
    }

    @Test
    fun villageDeterministicPerSeed() {
        val a = VillageMesh.buildVillage(777, winter = false)
        val b = VillageMesh.buildVillage(777, winter = false)
        assertEquals(a.second, b.second)
        assertTrue(a.first.contentEquals(b.first))
    }

    @Test
    fun personGlbValid() {
        val glb = VillageMesh.buildPerson(0xFF5A6E7E, 0xFFD8B878, "斗笠", 1f, isPlayer = true)
        assertEquals("glTF", String(glb.copyOfRange(0, 4)))
        assertTrue(glb.size > 10000)
    }

    @Test
    fun coordinateMappingRoundTrips() {
        for (nx in listOf(0f, 0.46f, 1f)) {
            assertEquals(nx, VillageMesh.normX(VillageMesh.worldX(nx)), 0.001f)
        }
        for (ny in listOf(0.58f, 0.86f, 0.94f)) {
            assertEquals(ny, VillageMesh.normY(VillageMesh.worldZ(ny)), 0.001f)
        }
    }
}
