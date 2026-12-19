package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 民居切片碰撞/门窗 + AssetPack 资产语义回归 (资产交付链落仓)。 */
class HouseSliceTest {
    @Test fun doorOpeningPassableWhenOpen() {
        // 门洞中央穿前墙: 开门不被推出
        val (x, z) = HouseSlice.resolveCollision(0f, -2.7f, doorOpen = true)
        assertEquals(0f, x, 0.01f); assertEquals(-2.7f, z, 0.01f)
        assertTrue(HouseSlice.canPassDoor(0f, doorOpen = true))
        assertFalse(HouseSlice.canPassDoor(0f, doorOpen = false))
    }

    @Test fun closedDoorBlocks() {
        val (_, z) = HouseSlice.resolveCollision(0f, -2.7f, doorOpen = false)
        assertTrue("关门应被推出门外 z=$z", z < -2.9f)
    }

    @Test fun wallBlocksAndWindowSillBlocks() {
        // 前墙实体段 x=1.1
        val (_, z1) = HouseSlice.resolveCollision(1.1f, -2.7f)
        assertTrue(z1 < -2.9f || z1 > -2.5f)
        // 窗下墙 x=2.2 不可翻窗
        val (_, z2) = HouseSlice.resolveCollision(2.2f, -2.7f)
        assertTrue(z2 < -2.9f || z2 > -2.5f)
    }

    @Test fun indoorsDetection() {
        assertTrue(HouseSlice.isIndoors(0f, 0f))
        assertFalse(HouseSlice.isIndoors(0f, -4f))
        assertFalse(HouseSlice.isIndoors(5f, 0f))
    }

    @Test fun nearDoorAndWindow() {
        assertTrue(HouseSlice.nearDoor(0f, -3.6f))
        assertFalse(HouseSlice.nearDoor(3f, -3.6f))
        assertTrue(HouseSlice.nearWindow(2.2f, -3.4f))
    }

    @Test fun furnitureCollisionPushesOut() {
        // 桌子占地中心 (0.4,0.4) 应被推出家具盒
        val (x, z) = HouseSlice.resolveCollision(0.4f, 0.4f)
        assertTrue(x < -0.3f || x > 1.1f || z < -0.1f || z > 0.9f)
    }

    @Test fun assetPackRequirementParsing() {
        val json = """
        {"version":2,"entries":[
         {"name":"house","path":"models/house.glb","category":"model","bytes":123,
          "sha256":"abc","requirement":"required"},
         {"name":"sky_noon","path":"textures/sky_noon.png","category":"sky","bytes":45,
          "sha256":"def","requirement":"optional"},
         {"name":"legacy","path":"audio/x.wav","category":"audio","bytes":7}
        ]}""".trimIndent()
        val e = AssetPack.parseManifest(json)
        assertEquals(3, e.size)
        assertEquals(AssetPack.Requirement.REQUIRED, e[0].requirement)
        assertEquals(AssetPack.Requirement.OPTIONAL, e[1].requirement)
        assertEquals(AssetPack.Requirement.OPTIONAL, e[2].requirement)
    }
}
