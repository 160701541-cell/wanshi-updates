package com.wanshi.game

import com.wanshi.game.render3d.VillageMesh
import com.wanshi.game.ui.Occlusion
import com.wanshi.game.ui.ThirdPersonCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 视野死角: 防穿墙拉近不陡抬 / 遮挡半透明判定 / 目标透视投影 / 建筑拆分。 */
class OcclusionTest {

    private val house = Occlusion.Aabb(1, 0f, 6f, 6.5f, 5.5f, 6.5f)

    @Test fun cameraPullsInBeforeWallWithoutSteepRaise() {
        // camera-fix-1047: 旧期望"抬高过檐"(camY>=desired)随 camera-third 抬高封顶
        // 注视点+2.2m 过期; 且旧 minDist 把相机顶进屋内(camZ=0.80>墙面z=0.5,
        // camY=2.4249<屋高6.5)是生产回归。默认7.5m/16°: desired camY≈3.52/camZ≈4.61
        // 在南边房子占地内(z 0.5..11.5), 修正后应停在扩展墙面(z=-0.4)之前不陡抬。
        val desired = ThirdPersonCamera.rig(0f, 0f, 0f, 0f, 0.38f, 1f)
        val resolved = Occlusion.resolveCamera(desired, listOf(house))
        assertTrue("camZ=${resolved.camZ} desired=${desired.camZ}",
            resolved.camZ < desired.camZ)
        // 相机不在建筑占地内: 墙面z=6-5.5=0.5, 且高度低于屋高时不许靠抬高蒙混
        assertTrue("camZ=${resolved.camZ} camY=${resolved.camY}",
            resolved.camZ < 0.5 && resolved.camY < 6.5)
        // 不陡抬: camY<=注视点+2.2封顶且低于期望机位, 有效俯角<=30°(实算约16°)
        assertTrue("camY=${resolved.camY} lookY=${resolved.lookY}",
            resolved.camY <= resolved.lookY + 2.2 + 0.01 &&
                resolved.camY < desired.camY)
        val horiz = kotlin.math.hypot(
            resolved.camX - resolved.lookX, resolved.camZ - resolved.lookZ)
        val effPitch = Math.toDegrees(
            kotlin.math.atan2(resolved.camY - resolved.lookY, horiz))
        assertTrue("effPitch=$effPitch", effPitch <= 30.0)
    }

    @Test fun lookingUpCollisionDoesNotRaiseCameraToEave() {
        // 仰望看天时身后有房: 只拉近不抬高, 不被碰撞顶回俯视
        val desired = ThirdPersonCamera.rig(0f, 0f, 0f, 0f, 0f, 1f)
        val resolved = Occlusion.resolveCamera(desired, listOf(house))
        assertTrue("camY=${resolved.camY} desired=${desired.camY}",
            resolved.camY <= desired.camY + 0.01)
        assertTrue("lookY=${resolved.lookY} camY=${resolved.camY}",
            resolved.lookY > resolved.camY)
    }

    @Test fun clearViewCameraUnchanged() {
        val desired = ThirdPersonCamera.rig(0f, 0f, 0f, 0f, 0.38f, 1f)
        val far = Occlusion.Aabb(2, 60f, 60f, 6f, 6f, 7f)
        assertEquals(desired, Occlusion.resolveCamera(desired, listOf(far)))
    }

    @Test fun occludingBuildingFades() {
        val rig = ThirdPersonCamera.rig(0f, 0f, 0f, 0f, 0.38f, 1f)
        val ids = Occlusion.occluderIds(0f, 0f, 0f, rig, listOf(house))
        assertTrue(1 in ids)
        // 玩家在院内不淡化自己所在建筑
        val inside = Occlusion.occluderIds(0f, 6f, 0f, rig, listOf(house))
        assertTrue(inside.isEmpty())
    }

    @Test fun targetMarkerProjectsThroughBuildings() {
        val rig = ThirdPersonCamera.rig(0f, 0f, 0f, 0f, 0.38f, 1f)
        // 目标在玩家前方远处(建筑后), HUD 投影仍给出屏幕位置
        val p = Occlusion.project(0.0, 2.6, -30.0, rig, 2.2)
        assertNotNull(p)
        assertTrue(p!!.first in 0.4f..0.6f)
        // 相机后方不画
        assertNull(Occlusion.project(0.0, 2.6, 40.0, rig, 2.2))
    }

    @Test fun buildingsSplitWithFadedVariants() {
        val parts = VillageMesh.buildVillageParts(12345, winter = false)
        assertTrue("buildings=${parts.buildings.size}", parts.buildings.size >= 15)
        for (b in parts.buildings) {
            assertEquals("glTF", String(b.opaque.copyOfRange(0, 4)))
            assertEquals("glTF", String(b.faded.copyOfRange(0, 4)))
            assertTrue(String(b.faded).contains("BLEND"))
        }
        assertEquals("glTF", String(parts.base.copyOfRange(0, 4)))
    }
}
