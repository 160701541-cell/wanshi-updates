package com.wanshi.game

import com.wanshi.game.render3d.GaitPose
import com.wanshi.game.render3d.VillageMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** NPC漂移/玩家木头人回归: 分部件步态+真朝向。 */
class GaitPoseTest {
    @Test fun personHasFiveParts() {
        val parts = VillageMesh.buildPersonParts(0xFF5A6E7E, 0xFFD8B878, "斗笠", 1f, true)
        assertEquals(5, parts.size)
        parts.forEach { assertEquals("glTF", String(it.copyOfRange(0, 4))) }
    }
    @Test fun gaitSwingsLegsAndArmsOpposite() {
        var maxLeg = 0f
        for (i in 0..40) {
            val sw = GaitPose.swing(i * 0.05f, 1.4f, 3)
            assertEquals(-sw.legL, sw.legR, 0.001f)
            assertTrue(sw.armL * sw.legL <= 0f)
            maxLeg = maxOf(maxLeg, abs(sw.legL))
        }
        assertTrue("maxLeg=$maxLeg", maxLeg > 0.3f)
    }
    @Test fun idleNotFrozenAndHeadingSmooth() {
        val a = GaitPose.swing(0f, 0f, 1); val b = GaitPose.swing(0.5f, 0f, 1)
        assertTrue(a.armL != b.armL)
        val h = GaitPose.lerpHeading(3.0f, -3.0f, 0.5f)
        assertTrue(abs(abs(h) - Math.PI.toFloat()) < 0.2f)
    }
    @Test fun partMatrixPivots() {
        val root = GaitPose.rootMat(10f, 0f, 20f, 0f)
        val m = GaitPose.partMat(root, 0f, 0.64f, 0f, 0f)
        assertEquals(10f, m[12], 0.001f); assertEquals(0.64f, m[13], 0.001f)
        assertEquals(20f, m[14], 0.001f)
    }
}
