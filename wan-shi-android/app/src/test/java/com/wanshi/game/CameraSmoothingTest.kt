package com.wanshi.game

import com.wanshi.game.ui.CameraSmoothing
import com.wanshi.game.ui.ThirdPersonCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 线27 镜头平滑: 帧率无关/平移零滞后/拉近快恢复慢/传送硬切/边界 dt。 */
class CameraSmoothingTest {
    private fun rig(camX: Double, camY: Double, camZ: Double,
                    lookX: Double = 0.0, lookY: Double = 1.45, lookZ: Double = 0.0) =
        ThirdPersonCamera.Rig(camX, camY, camZ, lookX, lookY, lookZ, 7.5f, 16f)

    @Test fun frameRateIndependent() {
        // 同一目标偏移, 30Hz 与 120Hz 各跑 0.5s, 结果须接近(旧 0.65/帧差数倍)
        fun run(fps: Int): Double {
            var s: CameraSmoothing.State? = CameraSmoothing.State(0.0, 2.0, 7.0)
            repeat(fps / 2) {
                s = CameraSmoothing.step(s, rig(7.0, 3.45, 0.0), 1f / fps).first
            }
            return s!!.ox
        }
        assertEquals(run(30), run(120), 0.05)
    }

    @Test fun translationHasZeroLag() {
        // 玩家平移 (+10,+5): 偏移不变, 机位精确跟随不被平滑吃距离
        val prev = CameraSmoothing.State(0.0, 2.0, 7.0)
        val moved = rig(10.0, 3.45, 12.0, lookX = 10.0, lookZ = 5.0)
        val (_, out) = CameraSmoothing.step(prev, moved, 1f / 60f)
        assertEquals(10.0, out.camX, 1e-9); assertEquals(12.0, out.camZ, 1e-9)
    }

    @Test fun pullInFasterThanRecover() {
        val far = CameraSmoothing.State(0.0, 2.0, 7.0)
        val near = CameraSmoothing.State(0.0, 1.0, 3.0)
        val pulled = CameraSmoothing.step(far, rig(0.0, 2.45, 3.0), 1f / 60f).first
        val recovered = CameraSmoothing.step(near, rig(0.0, 3.45, 7.0), 1f / 60f).first
        // 同一帧拉近走完的比例 > 恢复比例
        assertTrue(abs(pulled.oz - 7.0) / 4.0 > abs(recovered.oz - 3.0) / 4.0)
    }

    @Test fun teleportSnapsAndDtBounds() {
        val prev = CameraSmoothing.State(0.0, 2.0, 7.0)
        val far = rig(60.0, 3.45, -40.0)
        assertEquals(60.0, CameraSmoothing.step(prev, far, 1f / 60f).second.camX, 1e-9)
        // dt=0 不动; dt 超大钳制不越过目标
        val still = CameraSmoothing.step(prev, rig(7.0, 3.45, 0.0), 0f).first
        assertEquals(0.0, still.ox, 1e-9)
        val clamped = CameraSmoothing.step(prev, rig(7.0, 3.45, 0.0), 5f).first
        assertTrue(clamped.ox in 0.0..7.0)
        // 首帧无状态直接到位
        assertEquals(7.0, CameraSmoothing.step(null, rig(7.0, 3.45, 0.0), 1f / 60f).second.camX, 1e-9)
    }
}
