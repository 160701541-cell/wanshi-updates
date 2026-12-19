package com.wanshi.game

import com.wanshi.game.render3d.VillageMesh
import com.wanshi.game.ui.CameraController
import com.wanshi.game.ui.ThirdPersonCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 第三人称镜头 + 大地图布局 (2026-12-17 用户真机判定: 视角不知干啥/建筑太近/街道挤一堆)。 */
class ThirdPersonCameraTest {

    @Test fun defaultIsTrueThirdPersonNotAerial() {
        // 默认距离约9.5m (旧40m), 玩家占画面高12%-30% (旧约5%)
        assertEquals(7.5f, ThirdPersonCamera.distanceM(1f), 0.01f) // camera-third 默认7.5m
        val frac = ThirdPersonCamera.playerScreenFraction(1f)
        assertTrue("playerFrac=$frac", frac in 0.12f..0.30f)
        // 默认俯角约22° (旧39°), FOV58 (旧45)
        assertTrue(ThirdPersonCamera.pitchDeg(0.38f) in 12f..22f) // camera-third 默认16°
        // 俯仰全程: 0=-65°仰望过天顶(上沿91.3°), 1=68°近正俯视, 默认22°不变
        assertEquals(-65f, ThirdPersonCamera.pitchDeg(0f), 0.01f)
        assertEquals(16f, ThirdPersonCamera.pitchDeg(0.38f), 0.01f) // camera-third
        assertTrue(ThirdPersonCamera.pitchDeg(1f) >= 60f)
        assertEquals(58.0, ThirdPersonCamera.FOV_DEG, 0.01)
    }

    @Test fun playerCenteredHorizontallyLookAhead() {
        val rig = ThirdPersonCamera.rig(0f, 0f, 0f, azimuthDeg = 0f, pitch = 0.38f, zoom = 1f)
        // 水平居中: 注视点与玩家同 x; 注视点前移, 玩家落中下部
        assertEquals(0.0, rig.lookX, 0.001)
        assertTrue("lookZ=${rig.lookZ}", rig.lookZ < -1.5)
        assertTrue("camY=${rig.camY}", rig.camY in 3.0..7.0)
        assertTrue(rig.camZ > 4.0) // camera-third 7.5m/16°/前移2.6m: camZ≈4.61 // 相机在玩家身后(南)
    }

    @Test fun swipeUpLooksAtOverheadSky() {
        // 仰望极限: 视线真朝上(注视点高于镜头), 上沿越过天顶, 镜头不钻地
        val rig = ThirdPersonCamera.rig(0f, 0f, 0f, azimuthDeg = 0f, pitch = 0f, zoom = 1f)
        assertTrue("pitchDeg=${rig.pitchDeg}", rig.pitchDeg <= -50f)
        assertTrue("lookY=${rig.lookY} camY=${rig.camY}", rig.lookY > rig.camY + 2.0)
        assertTrue("camY=${rig.camY}", rig.camY >= 0.45)
        val viewUpDeg = Math.toDegrees(kotlin.math.atan2(
            rig.lookY - rig.camY,
            kotlin.math.hypot(rig.lookX - rig.camX, rig.lookZ - rig.camZ)))
        assertTrue("viewUp=$viewUpDeg", viewUpDeg >= 40.0)
        assertTrue(viewUpDeg + ThirdPersonCamera.FOV_DEG / 2 >= 90.0) // 画面上沿过天顶
        // 仰望预设与平视档
        assertEquals(0f, CameraController.preset("仰望").pitch, 0.001f)
        assertTrue(ThirdPersonCamera.pitchDeg(0.25f) in 0f..10f)
    }

    @Test fun pinchOutSeesWholeBigMap() {
        // 拉最远72m + 俯瞰预设约57m, 看150m跨度村落全貌(camera-fix-1047: 距离映射与默认7.5m解耦)
        assertEquals(72f, ThirdPersonCamera.distanceM(0.13f), 0.01f)
        val preset = CameraController.preset("俯瞰")
        val d = ThirdPersonCamera.distanceM(preset.zoom)
        assertTrue("overviewDist=$d", d in 50f..72f)
        assertEquals(4.5f, ThirdPersonCamera.distanceM(2.8f), 0.01f)
    }

    @Test fun villageIsBigMapNotCrowded() {
        val (_, layout) = VillageMesh.buildVillage(12345, winter = false)
        assertTrue("spanX=${layout.spanXM}", layout.spanXM >= 140f)
        assertTrue("spanZ=${layout.spanZM}", layout.spanZM >= 120f)
        assertTrue("street=${layout.mainStreetWidthM}", layout.mainStreetWidthM >= 10f)
        // 户距20m > 富户房宽10.8m, 户间空地至少9m, 不贴墙
        assertTrue(layout.lotSpacingM - 10.8f >= 9f)
        assertTrue(abs(VillageMesh.worldX(1f) - VillageMesh.worldX(0f) - 150f) < 0.01f)
    }
}
