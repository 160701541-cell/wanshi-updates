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
        // layout.bytes 是总字节(基础层GLB+各建筑拆分GLB+D5风吹植被层), 不是基础层 alone
        val parts = VillageMesh.buildVillageParts(12345, winter = true)
        assertTrue(parts.base.contentEquals(glb))
        assertEquals(glb.size + parts.buildings.sumOf { it.opaque.size } +
            parts.vegetationLayers.sumOf { it.size }, layout.bytes)
    }

    @Test
    fun villageDeterministicPerSeed() {
        val a = VillageMesh.buildVillage(777, winter = false)
        val b = VillageMesh.buildVillage(777, winter = false)
        assertEquals(a.second, b.second)
        assertTrue(a.first.contentEquals(b.first))
    }

    /**
     * 回归(豆包审查): 大地曾是厚盒子, 顶面 y=-0.05 与底面 y=-0.11
     * 各 257600 m² 上下重叠, 底面永久看不见白多一层整屏 overdraw。
     * plane 只画顶面后: 基础层不得再有大面积朝下三角(法线 y<0 且
     * 水平投影面积 >100 m²), 且大地顶面仍在(朝上大三角面积≈257600)。
     */
    @Test
    fun noHiddenGroundBottomFace() {
        val glb = VillageMesh.buildVillage(12345, winter = false).first
        val bb = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        val jsonLen = bb.getInt(12)
        val json = String(glb.copyOfRange(20, 20 + jsonLen))
        val vCount = Regex(""""count":(\d+),"type":"VEC3"""").find(json)!!.groupValues[1].toInt()
        val iCount = Regex(""""count":(\d+),"type":"SCALAR"""").find(json)!!.groupValues[1].toInt()
        val binOff = 20 + jsonLen + 8 // JSON chunk 后 BIN chunk 头
        val posOff = binOff
        val norOff = binOff + vCount * 12
        val idxOff = binOff + vCount * (12 + 12 + 16)
        fun px(i: Int, c: Int) = bb.getFloat(posOff + (i * 3 + c) * 4)
        fun ny(i: Int) = bb.getFloat(norOff + (i * 3 + 1) * 4)
        var downBigArea = 0.0
        var upGroundArea = 0.0
        for (t in 0 until iCount / 3) {
            val a = bb.getInt(idxOff + (t * 3) * 4)
            val b = bb.getInt(idxOff + (t * 3 + 1) * 4)
            val c = bb.getInt(idxOff + (t * 3 + 2) * 4)
            // 水平投影面积 (XZ 平面)
            val area = kotlin.math.abs(
                (px(b, 0) - px(a, 0)) * (px(c, 2) - px(a, 2)) -
                    (px(c, 0) - px(a, 0)) * (px(b, 2) - px(a, 2))
            ) / 2.0
            if (ny(a) < -0.5f && area > 100.0) downBigArea += area
            if (ny(a) > 0.5f && kotlin.math.abs(px(a, 1) + 0.05f) < 0.01f) upGroundArea += area
        }
        assertTrue("hidden downward ground area=$downBigArea", downBigArea < 1.0)
        assertTrue("ground top area=$upGroundArea", upGroundArea > 250000.0)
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

// CI 重跑验证: 上轮单测 exit1, 本地 VillageMeshTest 5/5 通过, 疑似 flaky

/** 一条街密度验收: 8 家参数化店面 + 街面小物件计数, 三角面仍在预算内。 */
class StreetDensityTest {
    @org.junit.Test
    fun streetIsDense() {
        val (_, layout) = VillageMesh.buildVillage(12345, winter = false)
        org.junit.Assert.assertEquals(8, layout.shopfronts)
        org.junit.Assert.assertTrue("densityProps=${layout.densityProps}", layout.densityProps >= 400)
        org.junit.Assert.assertTrue("triangles=${layout.triangles}", layout.triangles in 5000..120000)
        val winter = VillageMesh.buildVillage(12345, winter = true).second
        org.junit.Assert.assertEquals(8, winter.shopfronts)
        org.junit.Assert.assertTrue(winter.densityProps >= 300)
    }
}
