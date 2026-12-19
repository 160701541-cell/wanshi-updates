package com.wanshi.game

import com.wanshi.game.blackboard.BbVec2
import com.wanshi.game.blackboard.JoystickPointerTracker
import com.wanshi.game.blackboard.MoveLoopGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 输入线3边界: 狂点/长按/多指/跳变/陈旧事件/切页残速。R=100px, 区 400x300。 */
class InputPointerGuardTest {
    private fun tracker() = JoystickPointerTracker(100f, 400f, 300f)

    @Test fun tapSpamNeverMoves() { // 狂点: 20次 down/up, 向量恒零
        val t = tracker(); var now = 0L
        repeat(20) {
            t.onDown(1L, BbVec2(150f, 200f), now)
            assertEquals(0f, t.onMove(1L, BbVec2(155f, 198f), now + 16).mag, 1e-6f)
            assertTrue(t.onUp(1L, now + 60)); now += 80
        }
        assertFalse(t.active)
    }

    @Test fun longPressStillNoDrift() { // 长按静止3s: 零向量, 非点按
        val t = tracker()
        t.onDown(1L, BbVec2(150f, 200f), 0L)
        for (i in 1..180) assertEquals(0f,
            t.onMove(1L, BbVec2(150f + (i % 3 - 1), 200f), i * 16L).mag, 1e-6f)
        assertFalse(t.onUp(1L, 3000L))
    }

    @Test fun secondFingerDoesNotStealAndTakesOverWithoutJump() { // 多指
        val t = tracker()
        t.onDown(1L, BbVec2(150f, 200f), 0L)
        val v1 = t.onMove(1L, BbVec2(250f, 200f), 16L)
        assertTrue(v1.x > 0.9f)
        t.onDown(2L, BbVec2(120f, 120f), 32L)          // 第二指按下不抢
        assertEquals(v1.x, t.onMove(2L, BbVec2(300f, 120f), 48L).x, 1e-6f)
        t.onUp(1L, 64L)                                 // 主指抬起 -> 转移
        assertTrue(t.active); assertEquals(0f, t.vector.mag, 1e-6f) // 零跳变
        val v2 = t.onMove(2L, BbVec2(300f, 220f), 80L) // 新原点下推才出力
        assertTrue(v2.y > 0f)
    }

    @Test fun originFollowsBeyondFollowRatio() { // 拖出1.35R回拉立即响应
        val t = tracker()
        t.onDown(1L, BbVec2(150f, 200f), 0L)
        t.onMove(1L, BbVec2(390f, 200f), 16L)           // 拖到区边
        assertTrue(t.origin.x > 150f)                   // 原点已跟随
        val back = t.onMove(1L, BbVec2(320f, 200f), 32L)
        assertTrue(back.x < 1f)                         // 回拉向量立即减小
    }

    @Test fun fingerTeleportReanchors() { // 单事件跳变>3R: 本事件零出力
        val t = tracker()
        t.onDown(1L, BbVec2(120f, 280f), 0L)
        t.onMove(1L, BbVec2(220f, 280f), 16L)
        assertEquals(0f, t.onMove(1L, BbVec2(390f, 20f), 32L).mag, 1e-6f)
    }

    @Test fun staleAndNonFiniteIgnored() {
        val t = tracker()
        t.onDown(1L, BbVec2(150f, 200f), 100L)
        val v = t.onMove(1L, BbVec2(250f, 200f), 116L)
        assertEquals(v.x, t.onMove(1L, BbVec2(150f, 200f), 50L).x, 1e-6f) // 陈旧
        assertEquals(v.x, t.onMove(1L, BbVec2(Float.NaN, 0f), 132L).x, 1e-6f)
    }

    @Test fun resetAndLoopGuard() { // 切页残速
        val t = tracker()
        t.onDown(1L, BbVec2(150f, 200f), 0L); t.onMove(1L, BbVec2(250f, 200f), 16L)
        t.reset(); assertFalse(t.active); assertEquals(0f, t.vector.mag, 1e-6f)
        assertTrue(MoveLoopGuard.shouldZeroVelocity(false, false, false))
        assertTrue(MoveLoopGuard.shouldZeroVelocity(true, true, false))
        assertFalse(MoveLoopGuard.shouldZeroVelocity(true, false, false))
        assertTrue(MoveLoopGuard.maxStepM(0.5f) <= 0.2f) // 卡帧500ms位移封顶
        assertEquals(0f, MoveLoopGuard.maxStepM(Float.NaN), 1e-6f)
    }
}
