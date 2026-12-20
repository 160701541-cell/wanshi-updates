package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AnimPlayback 纯逻辑单测: MPFB 静态 GLB(0 clip) 与带 clip 两态都覆盖。 */
class SkinnedActorTest {

    @Test fun noClipsStaticBindPose() {
        val p = AnimPlayback(emptyMap())
        assertFalse(p.hasClips)
        assertFalse(p.play("idle"))
        p.advance(0.016f) // 不崩、不假装有动画
        assertNull(p.current)
    }

    @Test fun unknownClipRejectedStateUntouched() {
        val p = AnimPlayback(mapOf("idle" to 2f))
        assertTrue(p.play("idle"))
        assertFalse(p.play("walk"))
        assertEquals("idle", p.current)
    }

    @Test fun sameClipReplayDoesNotRestart() {
        val p = AnimPlayback(mapOf("walk" to 1f))
        p.play("walk"); p.advance(0.05f); p.advance(0.05f)
        val t = p.currentTime
        p.play("walk") // 每帧请求同 clip 安全
        assertEquals(t, p.currentTime, 1e-6f)
    }

    @Test fun loopWrapsAndNonLoopFinishes() {
        val p = AnimPlayback(mapOf("walk" to 0.1f, "die" to 0.1f))
        p.play("walk", loop = true)
        repeat(3) { p.advance(0.05f) }
        assertTrue(p.currentTime < 0.1f); assertFalse(p.finished)
        p.play("die", loop = false)
        repeat(4) { p.advance(0.05f) }
        assertTrue(p.finished)
        assertEquals(0.1f, p.currentTime, 1e-6f)
    }

    @Test fun crossFadeAlphaProgressesAndClearsPrevious() {
        val p = AnimPlayback(mapOf("idle" to 2f, "walk" to 1f), fadeSec = 0.2f)
        p.play("idle"); p.advance(0.05f)
        p.play("walk")
        assertEquals("idle", p.previous)
        assertEquals(0f, p.fadeAlpha, 1e-6f)
        p.advance(0.1f)
        assertEquals(0.5f, p.fadeAlpha, 1e-6f)
        p.advance(0.1f)
        assertEquals(1f, p.fadeAlpha, 1e-6f)
        assertNull(p.previous)
    }

    /** 重定向 GLB 实测 clip 全带 wanshi_ 前缀; 逻辑名整类六个都要解析通。 */
    @Test fun wanshiPrefixedClipsResolveByLogicalName() {
        val names = listOf("idle", "walk", "run", "attack", "sit", "kneel")
        val p = AnimPlayback(names.associate { "wanshi_$it" to 1f })
        for (n in names) {
            assertEquals("wanshi_$n", p.resolve(n))
            assertTrue(p.play(n))
            assertEquals("wanshi_$n", p.current)
            assertEquals(1f, p.durationOf(n)!!, 1e-6f)
        }
        assertNull(p.resolve("dance"))
        assertFalse(p.play("dance"))
    }

    /** 首包核心 7 含 meditate 真盘腿: 逻辑名解析/播放/时长全通,
     *  且与 kneel/sit 是不同 clip 不互相顶替。 */
    @Test fun core7IncludingMeditateResolveByLogicalName() {
        val p = AnimPlayback(
            AnimPlayback.CORE_LOGICAL_CLIPS.associate { "wanshi_$it" to 1f })
        assertEquals(7, AnimPlayback.CORE_LOGICAL_CLIPS.size)
        for (n in AnimPlayback.CORE_LOGICAL_CLIPS) {
            assertEquals("wanshi_$n", p.resolve(n))
            assertTrue(p.play(n))
            assertEquals("wanshi_$n", p.current)
        }
        assertEquals("wanshi_meditate", p.resolve("meditate"))
        assertTrue(p.play("meditate"))
        assertEquals("wanshi_meditate", p.current)
    }

    /** 逻辑名与实际名同指一 clip: 换名请求不重启, 防每帧抖动。 */
    @Test fun aliasAndActualNameDoNotRestart() {
        val p = AnimPlayback(mapOf("wanshi_walk" to 1f))
        assertTrue(p.play("walk")); p.advance(0.05f)
        val t = p.currentTime
        assertTrue(p.play("wanshi_walk"))
        assertEquals(t, p.currentTime, 1e-6f)
        assertNull(p.previous)
    }

    @Test fun hugeDtClamped() {
        val p = AnimPlayback(mapOf("idle" to 10f))
        p.play("idle"); p.advance(5f) // 切后台回来
        assertEquals(0.1f, p.currentTime, 1e-6f)
    }

    /** 边界: NaN dt 一帧毒化状态永不恢复, 必须挡; +Inf 按大 dt 钳制。 */
    @Test fun nanAndInfiniteDtDoNotPoisonState() {
        val p = AnimPlayback(mapOf("idle" to 10f, "walk" to 10f), fadeSec = 0.2f)
        p.play("idle"); p.advance(0.05f); p.play("walk")
        p.advance(Float.NaN)
        assertEquals(0f, p.currentTime, 1e-6f)
        assertEquals(0f, p.fadeAlpha, 1e-6f)
        p.advance(Float.POSITIVE_INFINITY)
        assertEquals(0.1f, p.currentTime, 1e-6f)
        assertEquals(0.5f, p.fadeAlpha, 1e-6f)
        p.advance(Float.NEGATIVE_INFINITY); p.advance(-1f)
        assertEquals(0.1f, p.currentTime, 1e-6f)
    }

    /** 边界: 零/负/NaN/Inf 时长 clip 整类剔除, 不留无界增长的坏 clip。 */
    @Test fun invalidDurationsFilteredWholeClass() {
        val p = AnimPlayback(mapOf(
            "idle" to 1f, "zero" to 0f, "neg" to -1f,
            "nan" to Float.NaN, "inf" to Float.POSITIVE_INFINITY))
        assertTrue(p.hasClips)
        for (bad in listOf("zero", "neg", "nan", "inf")) {
            assertNull(p.resolve(bad)); assertFalse(p.play(bad))
        }
        assertTrue(p.play("idle"))
        val onlyBad = AnimPlayback(mapOf("zero" to 0f))
        assertFalse(onlyBad.hasClips)
    }

    /** 边界: 坏 fadeSec 按无过渡处理, 不产生 NaN alpha。 */
    @Test fun invalidFadeSecMeansNoFade() {
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, 0f, -0.5f)) {
            val p = AnimPlayback(mapOf("idle" to 2f, "walk" to 2f), fadeSec = bad)
            p.play("idle"); p.advance(0.05f); p.play("walk")
            assertEquals(1f, p.fadeAlpha, 1e-6f)
            p.advance(0.05f)
            assertEquals(1f, p.fadeAlpha, 1e-6f)
            assertNull(p.previous)
        }
    }
}
