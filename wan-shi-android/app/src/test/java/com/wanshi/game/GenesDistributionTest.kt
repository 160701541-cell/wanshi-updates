package com.wanshi.game

import com.wanshi.game.render3d.VillageFilamentController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** char-genes: genes 分布与缓存键敏感性 (未进包前逻辑前置, 不冒充真3D验收)。 */
class GenesDistributionTest {

    @Test fun adultDistribution1000() {
        val gs = (0 until 1000).map { WorldGen.genes(it, Crowd.LifeStage.ADULT) }
        assertTrue(gs.all { it.faceWidth in 0.85f..1.20f && it.eyeSpacing in 0.8f..1.3f &&
            it.noseSize in 0.7f..1.4f && it.heightScale in 0.92f..1.08f &&
            it.bodyWidth in 0.78f..1.33f && it.robeShade in 0.82f..1.18f })
        gs.groupingBy { it.skinArgb }.eachCount().values
            .forEach { assertTrue("skin count $it", it in 150..250) }
        for (style in 0..2) {
            val n = gs.count { it.hairStyle == style }
            assertTrue("hairStyle $style count $n", n in 250..420)
            val m = gs.count { it.robePattern == style }
            assertTrue("robePattern $style count $m", m in 250..420)
        }
        assertTrue(gs.count { it.beard } in 200..360)
        assertTrue(gs.map { it.bodyWidth }.average() in 1.00..1.11)
        assertTrue(gs.map { it.faceWidth }.average() in 0.97..1.08)
        val tuples = gs.map { listOf(it.skinArgb, (it.faceWidth * 100).toInt(),
            (it.bodyWidth * 100).toInt(), it.hairStyle, it.beard,
            (it.robeShade * 100).toInt()) }.toSet()
        assertTrue("tuples ${tuples.size}", tuples.size >= 900)
    }

    @Test fun childOldRules() {
        val child = (0 until 1000).map { WorldGen.genes(it, Crowd.LifeStage.CHILD) }
        assertTrue(child.none { it.beard })
        assertTrue(child.count { it.hairStyle == 4 } in 500..700)
        val old = (0 until 1000).map { WorldGen.genes(it, Crowd.LifeStage.OLD) }
        assertTrue(old.all { it.hairArgb == 0xFFE8E8E8L })
        assertTrue(old.count { it.hairStyle == 3 } in 200..400)
    }

    @Test fun sameIdentityFiveSeedsDistinguishable() {
        val five = listOf(11, 222, 3333, 44444, 555555)
            .map { WorldGen.genes(it, Crowd.LifeStage.ADULT) }
        for (i in five.indices) for (j in i + 1 until five.size) {
            val a = five[i]; val b = five[j]
            val diff = listOf(a.skinArgb != b.skinArgb, a.hairStyle != b.hairStyle,
                a.beard != b.beard, abs(a.bodyWidth - b.bodyWidth) > 0.08f,
                abs(a.faceWidth - b.faceWidth) > 0.06f,
                abs(a.robeShade - b.robeShade) > 0.08f).count { it }
            assertTrue("seed pair $i/$j diff $diff < 2", diff >= 2)
        }
    }

    @Test fun cacheKeySensitivity() {
        val base = VillageFilamentController.Appearance(1L, 2L, "斗笠", 1f, false)
        val key = VillageFilamentController.appearanceKey(base)
        assertNotEquals(key, VillageFilamentController.appearanceKey(base.copy(variantSeed = 7)))
        assertNotEquals(key, VillageFilamentController.appearanceKey(base.copy(skinArgb = 3L)))
        assertNotEquals(key, VillageFilamentController.appearanceKey(base.copy(beard = true)))
        // robePattern 未消费不入键; 消费时须同步加入并改此断言
        assertEquals(key, VillageFilamentController.appearanceKey(base.copy(robePattern = 2)))
    }
}
