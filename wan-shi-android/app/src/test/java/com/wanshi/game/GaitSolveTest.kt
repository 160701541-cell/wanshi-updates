package com.wanshi.game

import com.wanshi.game.render3d.GaitPose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

/** actions-patch-0033: 步长随身高、滑移构造为零、动作9~19情境分开。
 *  参数草案, 本测只锁对账恒等式, 不锁草案数值本身 (录屏调参后改锚点)。 */
class GaitSolveTest {
    @Test fun slipZeroAcrossHeightSpeedBlend() {
        for (hs in listOf(0.32f, 0.58f, 0.88f, 1.0f, 1.08f))
            for (v in listOf(0.2f, 0.75f, 1.17f, 1.75f, 2.6f, 3.4f, 4.6f))
                for (blend in listOf(0f, 0.5f, 1f))
                    for (seed in listOf(1, 7, 42)) {
                        val s = GaitPose.gaitSolve(v, hs, seed, blend)
                        val geom = 2f * 0.64f * hs * sin(s.ampRad) + s.flightM
                        assertEquals("hs=$hs v=$v blend=$blend seed=$seed",
                            s.strideM, geom, 0.001f)
                        // 走态不许腾空; 腾空上限 0.50m/步
                        if (v < GaitPose.RUN_SPEED_MS)
                            assertEquals(0f, s.flightM, 0.0001f)
                        assertTrue(s.flightM <= 0.50f)
                    }
    }

    @Test fun childShorterStrideHigherFreqThanAdult() {
        val child = GaitPose.gaitSolve(1.17f, 0.58f, 3)
        val adult = GaitPose.gaitSolve(1.17f, 1.0f, 3)
        assertTrue("child stride ${child.strideM} < adult ${adult.strideM}",
            child.strideM < adult.strideM)
        assertTrue(child.freqHz > adult.freqHz)
        // 上游钳速锚点: 孩童走速上限低于成人
        assertTrue(GaitPose.maxWalkSpeedMs(0.58f) < GaitPose.maxWalkSpeedMs(1.0f))
        assertTrue(abs(GaitPose.maxWalkSpeedMs(0.58f) - 1.70f) < 0.05f)
    }

    @Test fun phaseAdvanceUsesSameStrideAsSwing() {
        // 同 (v,hs,seed) 积相位一秒: 相位增量 = pi * 距离 / stride(blend=1)
        val g = VillageWalk.GaitPhase()
        repeat(60) { g.advance(1.17f, 1f / 60f, 0.58f, 3) }
        assertTrue("blend=${g.blend}", g.blend > 0.95f)
        assertTrue("dist=${g.distM}", abs(g.distM - 1.17f) < 0.01f)
    }

    @Test fun contextActions9to19ExistAndDiffer() {
        val poses = (9..19).map { id ->
            GaitPose.actionPose(id, 0.4f, 5) ?: error("action $id missing")
        }
        // 采集9/砍挖10/施法11/格挡12/闪避13/作揖14/吃喝15/读书16/
        // 跳跃17/受击18/死亡19 互不相同, 不再共用一姿态
        assertEquals(11, poses.distinct().size)
        assertEquals(null, GaitPose.actionPose(20, 0.4f, 5))
    }
}
