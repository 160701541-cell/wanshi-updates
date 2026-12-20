package com.wanshi.game

import com.wanshi.game.render3d.PbrAtlas
import com.wanshi.game.render3d.WanshiPalette
import com.wanshi.game.render3d.VillageMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** PBR 图集第一批：归类/图集/GLB 材质通道/三角预算门禁。 */
class PbrAtlasTest {
    // 线25：tileForColor 输入契约=linear 顶点色（与 VillageMesh.c 同源）
    private fun c(hex: Int) = WanshiPalette.linear(hex)

    @Test fun albedoTileMeanNormalized() {
        // 灰黑乘法链门禁：每格归一后均值约 1，肌理不许整体压暗顶点色
        for (tile in 0 until 16) {
            val lums = PbrAtlas.tileLums(tile)
            val mean = lums.average()
            assertTrue("tile=$tile mean=$mean", mean in 0.94..1.02)
            assertTrue(lums.all { it in 0.35f..1.15f })
        }
    }

    @Test fun albedoByteRoundtripsThroughSrgbDecode() {
        // baseColorTexture 按 sRGB 解码：编码字节解码后须还原线性乘子，
        // 旧直写 lum*255 时 0.9 解成 0.787（全图集压暗）。
        for (lum in listOf(0.35f, 0.6f, 0.9f, 1f)) {
            val decoded = WanshiPalette.srgbToLinear(PbrAtlas.albedoByte(lum, 1f) / 255f)
            assertEquals(lum.toDouble(), decoded.toDouble(), 0.01)
        }
        assertEquals(255, PbrAtlas.albedoByte(1.15f, 1.04f)) // >1 高光钳制
    }

    @Test fun colorClassificationMatchesPaletteSemantics() {
        assertEquals(PbrAtlas.PLASTER, PbrAtlas.tileForColor(c(0xF0E6D2)))
        assertEquals(PbrAtlas.BRICK, PbrAtlas.tileForColor(c(0x6B7280))) // 青砖不能误判成水
        assertEquals(PbrAtlas.ROOF_TILE, PbrAtlas.tileForColor(c(0x3E4A56)))
        assertEquals(PbrAtlas.THATCH, PbrAtlas.tileForColor(c(0xB09A68)))
        assertEquals(PbrAtlas.WOOD, PbrAtlas.tileForColor(c(0x8A6844)))
        assertEquals(PbrAtlas.STONE_SLAB, PbrAtlas.tileForColor(c(0x9A968C)))
        assertEquals(PbrAtlas.DIRT_ROAD, PbrAtlas.tileForColor(c(0xB08D57)))
        assertEquals(PbrAtlas.GRASS, PbrAtlas.tileForColor(c(0x6FA843)))
        assertEquals(PbrAtlas.LEAF, PbrAtlas.tileForColor(c(0x4E9A3E)))
        assertEquals(PbrAtlas.RAMMED, PbrAtlas.tileForColor(c(0xC8A878)))
        assertEquals(PbrAtlas.WATER, PbrAtlas.tileForColor(c(0x4E96A8)))
        assertEquals(PbrAtlas.SNOW, PbrAtlas.tileForColor(c(0xC9D4DE)))
        assertEquals(PbrAtlas.FIELD, PbrAtlas.tileForColor(c(0x8FB84E)))
        assertEquals(PbrAtlas.BARK, PbrAtlas.tileForColor(c(0x6E5540)))
    }

    @Test fun atlasPngsAreValidAndDeterministic() {
        for (png in listOf(PbrAtlas.albedoPng, PbrAtlas.normalPng, PbrAtlas.metallicRoughnessPng)) {
            assertEquals(0x89.toByte(), png[0]); assertEquals('P'.code.toByte(), png[1])
            assertTrue(png.size in 5_000..400_000)
        }
        // 同进程懒生成字节复用；图集尺寸写死 256
        assertEquals(256, PbrAtlas.SIZE)
    }

    private fun glbJson(glb: ByteArray): String {
        val len = ByteBuffer.wrap(glb, 12, 4).order(ByteOrder.LITTLE_ENDIAN).int
        return String(glb, 20, len, Charsets.UTF_8)
    }

    @Test fun villageGlbCarriesPbrMaterialChannels() {
        val parts = VillageMesh.buildVillageParts(42, winter = false)
        val json = glbJson(parts.base)
        assertTrue(json.contains("\"TEXCOORD_0\""))
        assertTrue(json.contains("\"baseColorTexture\""))
        assertTrue(json.contains("\"metallicRoughnessTexture\""))
        assertTrue(json.contains("\"normalTexture\""))
        assertTrue(json.contains("\"mimeType\":\"image/png\""))
        // 色彩空间四处之 baseColorFactor：只作 alpha tint，RGB 恒 1（线性），
        // 禁把 sRGB 三元组写进 factor 二次压色；sampler 图集钳制防渗格。
        assertTrue(json.contains("\"baseColorFactor\":[1,1,1,"))
        assertTrue(json.contains("\"wrapS\":33071"))
        // 三角预算门禁（细分换纹理尺度，不许爆预算）
        assertTrue("triangles=${parts.layout.triangles}", parts.layout.triangles <= 120_000)
        // 建筑部件同样带纹理
        assertTrue(parts.buildings.isNotEmpty())
        assertTrue(glbJson(parts.buildings[0].opaque).contains("\"baseColorTexture\""))
    }

    @Test fun skyAndPersonPartsSkipEmbeddedAtlas() {
        val sky = VillageMesh.buildSky(12f, 0, 42)
        assertFalse(glbJson(sky).contains("baseColorTexture"))
        val person = VillageMesh.buildPersonParts(0xFF5A6E7EL, 0xFF8C7460L, "斗笠", 1f, true)
        // 人物部件多、NPC 多，内嵌图集会重复占显存，第一批不挂（UV 已备）
        assertTrue(person.all { !glbJson(it).contains("baseColorTexture") })
        assertTrue(person.all { glbJson(it).contains("\"TEXCOORD_0\"") })
    }
}
