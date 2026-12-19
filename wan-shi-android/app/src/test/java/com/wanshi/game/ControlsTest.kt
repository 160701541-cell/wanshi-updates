package com.wanshi.game

import com.wanshi.game.ui.Controls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 王者世界式操作纯逻辑:浮动摇杆/拖屏转镜头/NPC大热区。 */
class ControlsTest {
    @Test fun joystickDeadzoneAndClamp() {
        assertEquals(0f to 0f, Controls.joystickVector(2f, 2f, 92f))
        val full = Controls.joystickVector(200f, 0f, 92f)
        assertEquals(1f, full.first, 0.001f); assertEquals(0f, full.second, 0.001f)
        val diag = Controls.joystickVector(92f, 92f, 92f)
        assertTrue(kotlin.math.sqrt(diag.first*diag.first+diag.second*diag.second) <= 1.001f)
    }
    @Test fun cameraDragRotatesAndClamps() {
        assertTrue(Controls.cameraYaw(0f, 100f) < -10f) // 右拖视角右转(真机判定左右反修复)
        // 360°自由环绕回绕, 不再±75°死角(真机判定上下左右死角)
        assertEquals(-90f, Controls.cameraYaw(70f, 1000f), 0.001f) // 0.16°/px
        assertEquals(90f, Controls.cameraYaw(-70f, -1000f), 0.001f)
        val wrapped = Controls.cameraYaw(170f, -200f) // 170+32=202 回绕到 -158
        assertEquals(-158f, wrapped, 0.01f)
        val wrapped2 = Controls.cameraYaw(-170f, 200f) // -170-32=-202 回绕到 158
        assertEquals(158f, wrapped2, 0.01f)
        // 上滑一划(约300px)从默认0.38到仰望下限,下滑一划到俯视上限: 划得动
        assertEquals(Controls.CAM_PITCH_MIN, Controls.cameraPitch(0.38f, -300f), 0.001f)
        assertEquals(Controls.CAM_PITCH_MAX, Controls.cameraPitch(0.38f, 300f), 0.001f)
        assertEquals(Controls.CAM_PITCH_MAX, Controls.cameraPitch(0.5f, 10000f), 0.001f)
        assertEquals(Controls.CAM_PITCH_MIN, Controls.cameraPitch(0.5f, -10000f), 0.001f)
    }
    @Test fun npcTapRadiusAtLeastOneFinger() {
        assertEquals(60f, Controls.npcTapRadiusPx(10f, 2f), 0.001f)
        assertTrue(Controls.npcTapRadiusPx(100f, 2f) >= 100f)
        // camera-fix-1047: 上限50dp封顶, Iso s放大后热区不许涨到约84dp堵死点地
        assertEquals(100f, Controls.npcTapRadiusPx(139.7f, 2f), 0.001f)
        assertEquals(100f, Controls.npcTapRadiusPx(1000f, 2f), 0.001f)
    }

    @Test fun joystickContinuousFromDeadzoneNoJump() {
        val justOut = Controls.joystickVector(92f * 0.15f, 0f, 92f)
        assertTrue("justOut=${justOut.first}", justOut.first in 0f..0.03f)
        var prev = 0f
        for (i in 0..20) {
            val v = Controls.joystickVector(92f * i / 20f, 0f, 92f).first
            assertTrue("step jump $prev->$v", v - prev < 0.12f)
            prev = v
        }
        assertEquals(1f, prev, 0.001f)
    }

    @Test fun smoothVelocityNoInstantFullSpeed() {
        val v = Controls.smoothVelocity(0f, 0f, 3.4f, 0f, 0.016f)
        assertTrue("v=${v.first}", v.first <= Controls.MOVE_ACCEL_MS2 * 0.016f + 0.001f)
        var cur = 0f to 0f
        repeat(40) { cur = Controls.smoothVelocity(cur.first, cur.second, 3.4f, 0f, 0.016f) }
        assertEquals(3.4f, cur.first, 0.01f)
        repeat(40) { cur = Controls.smoothVelocity(cur.first, cur.second, 0f, 0f, 0.016f) }
        assertEquals(0f, cur.first, 0.01f)
        val one = Controls.smoothVelocity(0f, 0f, 3.4f, 0f, 0.032f)
        var two = Controls.smoothVelocity(0f, 0f, 3.4f, 0f, 0.016f)
        two = Controls.smoothVelocity(two.first, two.second, 3.4f, 0f, 0.016f)
        assertEquals(one.first, two.first, 0.001f)
    }
}
