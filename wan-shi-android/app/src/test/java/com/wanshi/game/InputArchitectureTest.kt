package com.wanshi.game

import com.wanshi.game.ui.CameraController
import com.wanshi.game.ui.CameraState
import com.wanshi.game.ui.ContextActions
import com.wanshi.game.ui.HUDLayout
import com.wanshi.game.ui.InputController
import com.wanshi.game.ui.PlayerController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** GPT 操作 UI 审查整改验收: 44dp/右镜头区/真动作/沉浸 HUD。 */
class InputArchitectureTest {
    @Test fun touchTargetsNeverBelow44dp() {
        assertTrue(HUDLayout.MIN_TOUCH_DP >= 44f)
        assertTrue(HUDLayout.RIGHT_RAIL_WIDTH_DP >= 44f)
        // 自定义缩放下限保 44, 缩小请求被钳回
        assertEquals(44f, HUDLayout.touchDp(44f, 0.5f), 0.001f)
        assertTrue(HUDLayout.touchDp(72f, 1.3f) > 72f)
        assertEquals(1.3f, HUDLayout.clampButtonScale(9f), 0.001f)
    }

    @Test fun rightHalfIsContinuousCameraZone() {
        // 横屏 915x412dp: 右半屏中段全是镜头, 不被小控件切碎
        assertTrue(InputController.cameraZoneIsContinuous(915f, 412f))
        assertEquals(InputController.Zone.JOYSTICK,
            InputController.zoneAt(60f, 360f, 915f, 412f))
        assertEquals(InputController.Zone.ACTION_ARC,
            InputController.zoneAt(860f, 360f, 915f, 412f))
        assertEquals(InputController.Zone.RIGHT_RAIL,
            InputController.zoneAt(895f, 120f, 915f, 412f))
        assertEquals(InputController.Zone.TOP_BAR,
            InputController.zoneAt(450f, 20f, 915f, 412f))
        // 摇杆区收窄: 旧 42% 处的落点现在归场景/镜头不再被摇杆吞
        assertFalse(InputController.zoneAt(350f, 360f, 915f, 412f) ==
            InputController.Zone.JOYSTICK)
    }

    @Test fun gestureClassificationSeparatesTapDragPinch() {
        val z = InputController.Zone.CAMERA
        assertEquals(InputController.Gesture.TAP,
            InputController.classify(z, 1, 2f, 8f, 120L, false))
        assertEquals(InputController.Gesture.DRAG_CAMERA,
            InputController.classify(z, 1, 40f, 8f, 300L, false))
        assertEquals(InputController.Gesture.PINCH,
            InputController.classify(z, 2, 40f, 8f, 300L, false))
        assertEquals(InputController.Gesture.CANCELED,
            InputController.classify(z, 1, 2f, 8f, 120L, true))
        assertEquals(InputController.Gesture.JOYSTICK_MOVE,
            InputController.classify(InputController.Zone.JOYSTICK, 1, 40f, 8f, 300L, false))
    }

    @Test fun cameraControllerClampsAndPresets() {
        val s = CameraController.applyDragPinch(CameraState(), 99f, 10000f, 10000f, 0f)
        assertEquals(CameraController.ZOOM_MAX, s.zoom, 0.001f)
        assertEquals(-20f, s.azimuthDeg, 0.01f) // 360°回绕: 右拖取负，不再钳死在 -75°
        assertTrue(s.pitch in 0.02f..1f) // 俯仰上限随 360°自由视角放宽到 1.0
        assertEquals(0.16f, CameraController.preset("俯瞰").zoom, 0.001f)
        assertEquals(1f, CameraController.preset("街景").zoom, 0.001f)
        assertEquals(0f, CameraController.preset("正南").azimuthDeg, 0.001f)
    }

    @Test fun jumpIsRealPhysicsNotText() {
        var j = PlayerController.startJump(PlayerController.JumpState(), flying = false)
        assertFalse(j.grounded)
        var peak = 0f; var frames = 0
        while (!j.grounded && frames < 300) {
            j = PlayerController.stepJump(j, 1f / 60f)
            if (j.altM > peak) peak = j.altM
            frames++
        }
        assertTrue("峰值高度 $peak 应约0.9m", peak in 0.6f..1.1f)
        assertTrue("滞空帧数 $frames", frames in 30..90)
        assertEquals(0f, j.altM, 0.001f)
        // 空中/飞行不能二段跳
        val air = PlayerController.startJump(
            PlayerController.JumpState(0.5f, 1f, grounded = false), flying = false)
        assertEquals(1f, air.vyMs, 0.001f)
        assertTrue(PlayerController.startJump(
            PlayerController.JumpState(), flying = true).grounded)
        // 半空中点跃给玩家话，不外露内部状态词「未落地」
        val airborne = ContextActions.actions(null, flying = false, grounded = false)
            .first { it.id == ContextActions.Id.JUMP }
        assertFalse(airborne.enabled)
        assertEquals("还在半空，落地再跃", airborne.disabledReason)
        assertFalse(airborne.disabledReason.contains("未落地"))
    }

    @Test fun contextActionsRequireSelectedTarget() {
        val none = ContextActions.actions(null, flying = false, grounded = true)
        val atk = none.first { it.id == ContextActions.Id.ATTACK }
        assertFalse("无选中目标攻击必须禁用", atk.enabled)
        assertTrue(atk.disabledReason.contains("点选"))
        val sel = ContextActions.actions("周掌柜", flying = false, grounded = true)
        assertTrue(sel.first { it.id == ContextActions.Id.ATTACK }.enabled)
        assertEquals("周掌柜",
            sel.first { it.id == ContextActions.Id.INTERACT }.targetName)
        // 飞行中修炼/跃禁用并给原因; 冷却中攻击禁用
        val fly = ContextActions.actions("周掌柜", flying = true, grounded = false)
        assertFalse(fly.first { it.id == ContextActions.Id.CULTIVATE }.enabled)
        assertFalse(fly.first { it.id == ContextActions.Id.JUMP }.enabled)
        val cd = ContextActions.actions("周掌柜", false, true, attackReady = false)
        assertFalse(cd.first { it.id == ContextActions.Id.ATTACK }.enabled)
        assertEquals(HUDLayout.Context.INTERACT,
            ContextActions.contextOf("周掌柜", inCombat = false))
        assertEquals(HUDLayout.Context.EXPLORE,
            ContextActions.contextOf(null, inCombat = false))
    }

    @Test fun immersiveHudHidesNonEssential() {
        val v = HUDLayout.visibility(HUDLayout.Context.EXPLORE, immersive = true)
        assertFalse(v.questTracker); assertFalse(v.resultLine)
        assertTrue(v.actionArc); assertTrue(v.rightRail)
        val combat = HUDLayout.visibility(HUDLayout.Context.COMBAT, immersive = false)
        assertFalse(combat.minimap); assertTrue(combat.actionArc)
        assertTrue(HUDLayout.clampOpacity(0f) >= 0.35f)
    }

    @Test fun cooldownAndMoveDir() {
        assertFalse(PlayerController.cooldownReady(1000L, 1200L, 700L))
        assertTrue(PlayerController.cooldownReady(1000L, 1700L, 700L))
        assertEquals(0.5f, PlayerController.cooldownProgress(0L, 350L, 700L), 0.001f)
        val (vx, vy) = PlayerController.worldMoveDir(1f, 0f)
        assertEquals(1f, kotlin.math.sqrt(vx * vx + vy * vy), 0.001f)
        // Analog input strength must survive camera-relative rotation.
        val (halfX, halfZ) = PlayerController.worldMoveDir(0.5f, 0f, 0f)
        assertEquals(0.5f, halfX, 0.001f)
        assertEquals(0f, halfZ, 0.001f)
        val (diagX, diagZ) = PlayerController.worldMoveDir(0.3f, -0.4f, 90f)
        assertEquals(0.5f, kotlin.math.sqrt(diagX * diagX + diagZ * diagZ), 0.001f)
        // 相机相对: 方位0(相机在南看北) 摇杆上=向北(-Z), 右=向东(+X)
        val up = PlayerController.worldMoveDir(0f, -1f, 0f)
        assertEquals(0f, up.first, 0.001f); assertEquals(-1f, up.second, 0.001f)
        val right = PlayerController.worldMoveDir(1f, 0f, 0f)
        assertEquals(1f, right.first, 0.001f); assertEquals(0f, right.second, 0.001f)
        // 镜头转180(相机在北看南) 摇杆上=向南(+Z), 右=向西(-X)
        val up180 = PlayerController.worldMoveDir(0f, -1f, 180f)
        assertEquals(1f, up180.second, 0.001f)
        val right180 = PlayerController.worldMoveDir(1f, 0f, 180f)
        assertEquals(-1f, right180.first, 0.001f)
    }
}
