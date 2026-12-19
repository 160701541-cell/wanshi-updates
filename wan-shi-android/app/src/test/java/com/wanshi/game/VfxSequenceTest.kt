package com.wanshi.game

import com.wanshi.game.render3d.GaitPose
import com.wanshi.game.render3d.VfxSequence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * 序列帧特效进游戏回归 (2026-12-18 用户判定静态图看不出来):
 * 动作映射/帧号/UV/图集非空且帧间真变化/GLB 16 帧节点结构.
 * 视觉成色认同场景真机截图, 本测只守结构与接线口径不回退.
 */
class VfxSequenceTest {

    @Test fun actionMappingCultivateAndAttack() {
        assertEquals(
            listOf(VfxSequence.Kind.QI_ABSORB), // 阵法只留粒子 FORMATION, 序列帧禁再喂
            VfxSequence.kindsForAction(GaitPose.ACTION_CULTIVATE, isPlayer = true))
        assertEquals(
            listOf(VfxSequence.Kind.QI_ABSORB),
            VfxSequence.kindsForAction(GaitPose.ACTION_CULTIVATE, isPlayer = false))
        assertEquals(
            listOf(VfxSequence.Kind.FLYING_SWORD),
            VfxSequence.kindsForAction(GaitPose.ACTION_ATTACK, isPlayer = true))
        assertTrue(VfxSequence.kindsForAction(GaitPose.ACTION_WALK, true).isEmpty())
        assertTrue(VfxSequence.kindsForAction(GaitPose.ACTION_TALK, false).isEmpty())
    }

    @Test fun frameAtLoopAndOneShot() {
        val qi = VfxSequence.Kind.QI_ABSORB
        assertEquals(0, VfxSequence.frameAt(qi, 0f))
        assertEquals(15, VfxSequence.frameAt(qi, 15f / VfxSequence.FPS))
        assertEquals(0, VfxSequence.frameAt(qi, VfxSequence.durationSec(qi)))
        assertEquals(3, VfxSequence.frameAt(qi, VfxSequence.durationSec(qi) + 3f / VfxSequence.FPS))
        val bolt = VfxSequence.Kind.LIGHTNING
        assertEquals(0, VfxSequence.frameAt(bolt, 0f))
        assertEquals(-1, VfxSequence.frameAt(bolt, VfxSequence.durationSec(bolt)))
        assertEquals(-1, VfxSequence.frameAt(bolt, -0.1f))
    }

    @Test fun uvRectCoversAtlasWithoutOverlap() {
        val seen = HashSet<String>()
        for (f in 0 until VfxSequence.FRAMES) {
            val r = VfxSequence.uvRect(f)
            assertTrue(r[0] in 0f..0.75f && r[1] in 0f..0.75f)
            assertEquals(0.25f, r[2] - r[0], 0.0001f)
            assertEquals(0.25f, r[3] - r[1], 0.0001f)
            assertTrue(seen.add("${r[0]},${r[1]}"))
        }
        assertEquals(16, seen.size)
    }

    @Test fun atlasNonEmptyAndFramesDiffer() {
        for (kind in VfxSequence.Kind.values()) {
            val px = VfxSequence.renderAtlas(kind)
            assertEquals(VfxSequence.ATLAS_PX * VfxSequence.ATLAS_PX * 4, px.size)
            // 每帧 alpha 覆盖率须在可见区间: 不是全透明空帧, 也不是整块糊满
            for (frame in 0 until VfxSequence.FRAMES) {
                val col = frame % 4; val row = frame / 4
                var lit = 0; var total = 0
                var y = 0
                while (y < VfxSequence.FRAME_PX) {
                    var x = 0
                    while (x < VfxSequence.FRAME_PX) {
                        val o = ((row * VfxSequence.FRAME_PX + y) * VfxSequence.ATLAS_PX +
                            col * VfxSequence.FRAME_PX + x) * 4
                        if ((px[o + 3].toInt() and 0xFF) > 24) lit++
                        total++; x += 4
                    }
                    y += 4
                }
                val cover = lit.toFloat() / total
                assertTrue("$kind frame$frame cover=$cover", cover in 0.01f..0.85f)
            }
            // 帧 0 与帧 8 须真不同 (序列帧在动, 不是同一张图复制 16 份)
            var diff = 0
            val half = VfxSequence.FRAME_PX * 2
            for (y in 0 until VfxSequence.FRAME_PX step 2) {
                for (x in 0 until VfxSequence.FRAME_PX step 2) {
                    val a = (y * VfxSequence.ATLAS_PX + x) * 4 + 3
                    val b = ((half + y) * VfxSequence.ATLAS_PX + x) * 4 + 3
                    if (abs((px[a].toInt() and 0xFF) - (px[b].toInt() and 0xFF)) > 24) diff++
                }
            }
            assertTrue("$kind frame0vs8 diff=$diff", diff > 200)
            val png = VfxSequence.atlasPng(kind)
            assertEquals(0x89.toByte(), png[0]); assertEquals('P'.code.toByte(), png[1])
            assertTrue("$kind png=${png.size}", png.size in 10_000..2_000_000)
        }
    }

    @Test fun glbHasSixteenFrameNodesAndEmissiveBlend() {
        for (kind in VfxSequence.Kind.values()) {
            val glb = VfxSequence.buildGlb(kind)
            assertEquals("glTF", String(glb.copyOfRange(0, 4)))
            val bb = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(2, bb.getInt(4))
            assertEquals(glb.size, bb.getInt(8))
            val jsonLen = bb.getInt(12)
            val json = String(glb.copyOfRange(20, 20 + jsonLen), Charsets.UTF_8)
            for (f in 0 until VfxSequence.FRAMES)
                assertTrue("$kind missing frame-$f", json.contains("\"frame-$f\""))
            assertTrue(json.contains("\"alphaMode\":\"BLEND\""))
            assertTrue(json.contains("\"emissiveTexture\""))
            assertTrue(json.contains("\"doubleSided\":true"))
            assertTrue(json.contains("vfx-${kind.name.lowercase()}-atlas"))
        }
    }

    @Test fun billboardYawFacesCamera() {
        // 相机在 +Z: 法线朝 +Z, yaw=0; 相机在 +X: yaw=PI/2
        assertEquals(0f, VfxSequence.billboardYaw(0f, 0f, 0f, 10f), 0.0001f)
        assertEquals(Math.PI.toFloat() / 2f,
            VfxSequence.billboardYaw(0f, 0f, 10f, 0f), 0.0001f)
    }
}
