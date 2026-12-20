package com.wanshi.game.render3d

import com.wanshi.game.Cultivation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** 真3D粒子特效单测 (line-vfx): 灵根全表/触发/相位/预算/夜里可见/GLB 结构。 */
class VfxParticlesTest {

    @Test fun allSpiritRootElementsCovered() {
        assertEquals(Cultivation.ROOT_ELEMENTS.toSet(),
            VfxParticles.ELEMENTS.keys)
        for (el in Cultivation.ROOT_ELEMENTS) {
            val spec = VfxParticles.specFor(el)
            assertEquals(el, spec.element)
            assertTrue("$el 颜色不能全黑", spec.r + spec.g + spec.b > 0.15f)
        }
        assertEquals("金", VfxParticles.specFor("").element)
        assertEquals("金", VfxParticles.specFor("不存在").element)
    }

    @Test fun kindsForActorTriggers() {
        assertEquals(listOf(VfxParticles.Kind.ELEMENTAL),
            VfxParticles.kindsForActor(GaitPose.ACTION_ATTACK, false, true))
        assertEquals(
            listOf(VfxParticles.Kind.ELEMENTAL, VfxParticles.Kind.FORMATION),
            VfxParticles.kindsForActor(GaitPose.ACTION_CULTIVATE, false, true))
        assertEquals(listOf(VfxParticles.Kind.ELEMENTAL),
            VfxParticles.kindsForActor(GaitPose.ACTION_CULTIVATE, false, false))
        assertEquals(
            listOf(VfxParticles.Kind.BLOOD, VfxParticles.Kind.ELEMENTAL),
            VfxParticles.kindsForActor(GaitPose.ACTION_ATTACK, true, true))
        assertTrue(VfxParticles.kindsForActor(
            GaitPose.ACTION_HURT, false, false).isEmpty())
        assertTrue(VfxParticles.kindsForActor(
            GaitPose.ACTION_WALK, false, true).isEmpty())
        for (action in 0..8) {
            val kinds = VfxParticles.kindsForActor(action, true, true)
            assertTrue(VfxParticles.Kind.BEAST_TRANSFORM !in kinds)
            assertTrue(VfxParticles.Kind.LAW_FORBIDDEN !in kinds)
        }
    }

    @Test fun phaseLoopAndOnceExpiry() {
        val loop = VfxParticles.Kind.ELEMENTAL
        assertEquals(0, VfxParticles.phaseAt(loop, 0f))
        assertEquals(0, VfxParticles.phaseAt(loop, loop.durationSec))
        assertTrue(VfxParticles.phaseAt(loop, 999f) in 0 until VfxParticles.PHASES)
        assertEquals(0, VfxParticles.phaseAt(loop, -1f))
        val once = VfxParticles.Kind.BLOOD
        assertEquals(0, VfxParticles.phaseAt(once, 0f))
        assertEquals(-1, VfxParticles.phaseAt(once, once.durationSec))
        assertEquals(-1, VfxParticles.phaseAt(once, -0.1f))
        assertEquals(-1, VfxParticles.phaseAt(
            VfxParticles.Kind.LAW_FORBIDDEN, 99f))
    }

    @Test fun tierBudgetsBoundedAndMonotonic() {
        val tiers = listOf(QualityTier.LOW, QualityTier.MEDIUM,
            QualityTier.HIGH, QualityTier.ULTRA)
        var prevCap = 0; var prevCount = 0
        for (tier in tiers) {
            val cap = VfxParticles.maxConcurrent(tier)
            val count = VfxParticles.particleCount(
                VfxParticles.Kind.LAW_FORBIDDEN, tier)
            assertTrue("$tier 并发须随档递增", cap > prevCap)
            assertTrue("$tier 粒子数须随档递增", count > prevCount)
            assertTrue("$tier 粒子数下限防看不见",
                VfxParticles.particleCount(VfxParticles.Kind.BLOOD, tier) >= 8)
            prevCap = cap; prevCount = count
        }
        assertEquals(8 * 134 * 8,
            VfxParticles.visibleTriangleCap(QualityTier.ULTRA))
        assertTrue(VfxParticles.visibleTriangleCap(QualityTier.LOW) <
            VfxParticles.visibleTriangleCap(QualityTier.ULTRA) / 4)
    }

    @Test fun nightVisibilityEmissive() {
        for (kind in VfxParticles.Kind.values()) {
            assertTrue("$kind emissive 须 >0", kind.emissive > 0f)
        }
        assertTrue(VfxParticles.Kind.LAW_FORBIDDEN.emissive >= 2f)
        assertTrue(VfxParticles.Kind.BLOOD.emissive <
            VfxParticles.Kind.ELEMENTAL.emissive / 3f)
        val glb = VfxParticles.buildGlb(
            VfxParticles.Kind.ELEMENTAL, "火", 16, 7)
        val json = glbJson(glb)
        assertTrue(json.contains("\"emissiveFactor\""))
        assertTrue(json.contains("\"alphaMode\":\"BLEND\""))
    }

    @Test fun positionsDeterministicAndBounded() {
        for (kind in VfxParticles.Kind.values()) {
            for (phase in 0 until VfxParticles.PHASES) {
                val a = VfxParticles.positions(kind, "雷", phase, 40, 42)
                val b = VfxParticles.positions(kind, "雷", phase, 40, 42)
                assertTrue(a.contentEquals(b))
                for (i in 0 until 40) {
                    val x = a[i * 3]; val y = a[i * 3 + 1]; val z = a[i * 3 + 2]
                    assertTrue("$kind/$phase 粒子坐标须有限",
                        x.isFinite() && y.isFinite() && z.isFinite())
                    // 御剑尾长 8 m 沿 -x, 半径界按 kind 放宽, 其余不变
                    val rCap = if (kind == VfxParticles.Kind.SWORD_TRAIL)
                        65f else 9.5f
                    assertTrue("$kind/$phase 水平半径越界",
                        x * x + z * z <= rCap)
                    assertTrue("$kind/$phase 高度越界", y in -1.6f..6.0f)
                }
            }
        }
        fun avgY(phase: Int): Float {
            val p = VfxParticles.positions(
                VfxParticles.Kind.BLOOD, "", phase, 60, 3)
            return (0 until 60).sumOf { p[it * 3 + 1].toDouble() }.toFloat() / 60
        }
        assertTrue(avgY(11) < avgY(5))
        val form = VfxParticles.positions(
            VfxParticles.Kind.FORMATION, "", 3, 72, 1)
        for (i in 0 until 72) assertTrue(abs(form[i * 3 + 1]) < 0.2f)
    }

    @Test fun glbStructureTrue3dParticles() {
        val count = 24
        val glb = VfxParticles.buildGlb(
            VfxParticles.Kind.FORMATION, "", count, 5)
        val buf = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x46546C67, buf.getInt(0))
        assertEquals(2, buf.getInt(4))
        assertEquals(glb.size, buf.getInt(8))
        val json = glbJson(glb)
        for (phase in 0 until VfxParticles.PHASES) {
            assertTrue(json.contains("\"name\":\"phase-$phase\""))
        }
        assertTrue(json.contains("\"count\":${count * 6},\"type\":\"VEC3\""))
        assertEquals(count * 8 * VfxParticles.PHASES,
            VfxParticles.assetTriangles(count))
        val fire = VfxParticles.kindRgb(VfxParticles.Kind.ELEMENTAL, "火")
        val water = VfxParticles.kindRgb(VfxParticles.Kind.ELEMENTAL, "水")
        assertTrue(fire[0] > water[0] && water[2] > fire[2])
    }

    private fun glbJson(glb: ByteArray): String {
        val buf = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        val jsonLen = buf.getInt(12)
        return String(glb, 20, jsonLen, Charsets.UTF_8)
    }

    @Test fun swordTrailPassWindowAndTail() {
        // 窗口: 每 24 s 前 6 s 有剑, 其余 null; 边界 0/6/24
        assertTrue(VfxParticles.swordTrailAt(0f, 100f, 50f) != null)
        assertTrue(VfxParticles.swordTrailAt(5.99f, 100f, 50f) != null)
        assertEquals(null, VfxParticles.swordTrailAt(6f, 100f, 50f))
        assertEquals(null, VfxParticles.swordTrailAt(23.9f, 100f, 50f))
        assertTrue(VfxParticles.swordTrailAt(24f, 100f, 50f) != null)
        // 轨迹: x 自西向东 55->145 (玩家 100 +-45), z=玩家-18, alt=22
        val a = VfxParticles.swordTrailAt(0f, 100f, 50f)!!
        val b = VfxParticles.swordTrailAt(3f, 100f, 50f)!!
        assertEquals(55f, a[0], 0.01f); assertEquals(100f, b[0], 0.01f)
        assertEquals(32f, a[1], 0.01f); assertEquals(22f, a[2], 0.01f)
        // startT 同趟恒定 (防槽 key 每帧变重建 GLB), 跨趟递增
        assertEquals(VfxParticles.swordPassStart(1f),
            VfxParticles.swordPassStart(5f), 0f)
        assertTrue(VfxParticles.swordPassStart(25f) >
            VfxParticles.swordPassStart(5f))
        // 尾形: 全部粒子 x in [-8,0], |z|<=0.25, 预算: HIGH 72 颗/1 draw
        for (phase in 0 until VfxParticles.PHASES) {
            val pos = VfxParticles.positions(
                VfxParticles.Kind.SWORD_TRAIL, "", phase, 72, 9022)
            for (i in 0 until 72) {
                assertTrue(pos[i * 3] in -8f..0f)
                assertTrue(abs(pos[i * 3 + 2]) <= 0.25f)
            }
        }
        assertEquals(72, VfxParticles.particleCount(
            VfxParticles.Kind.SWORD_TRAIL, QualityTier.HIGH))
        assertEquals(25, VfxParticles.particleCount(
            VfxParticles.Kind.SWORD_TRAIL, QualityTier.LOW))
        // 动作映射不误触发御剑 (只走显式 cue)
        for (action in 0..8) assertTrue(
            VfxParticles.Kind.SWORD_TRAIL !in
                VfxParticles.kindsForActor(action, true, true))
    }
}
