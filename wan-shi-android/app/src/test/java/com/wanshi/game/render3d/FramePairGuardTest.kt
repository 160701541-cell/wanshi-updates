package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 线8闪退边界回归: dsh 真机 FEngine::loop PostconditionPanic 24次狂点必崩。
 * begin 成功后 render 抛异常必须仍 endFrame 配对, 否则下一帧 native panic。
 */
class FramePairGuardTest {

    @Test
    fun renderThrowsStillEndsFrame() {
        val g = FramePairGuard()
        var ended = 0
        val ok = g.runFrame(
            begin = { true },
            render = { throw RuntimeException("sync boom") },
            end = { ended++ },
        )
        assertFalse(ok)
        assertEquals(1, ended)
        assertEquals(1, g.consecutiveFailures)
        // 下一帧可正常呈现 (旧代码此处 native panic)
        assertTrue(g.runFrame({ true }, {}, { ended++ }))
        assertEquals(2, ended)
        assertEquals(0, g.consecutiveFailures)
    }

    @Test
    fun beginFalseSkipsRenderAndEnd() {
        val g = FramePairGuard()
        var rendered = 0; var ended = 0
        assertFalse(g.runFrame({ false }, { rendered++ }, { ended++ }))
        assertEquals(0, rendered); assertEquals(0, ended)
        assertEquals(0, g.consecutiveFailures)
    }

    @Test
    fun reentrantFrameSkipped() {
        val g = FramePairGuard()
        var innerResult = true
        val ok = g.runFrame(
            begin = { true },
            render = { innerResult = g.runFrame({ true }, {}, {}) },
            end = {},
        )
        assertTrue(ok)
        assertFalse(innerResult)
        assertEquals(1L, g.totalSkippedReentrant)
    }

    @Test
    fun consecutiveFailuresTripAndResetRecovers() {
        val g = FramePairGuard(maxConsecutiveFailures = 3)
        repeat(3) { g.runFrame({ true }, { throw RuntimeException("x") }, {}) }
        assertTrue(g.tripped)
        var began = 0
        assertFalse(g.runFrame({ began++; true }, {}, {}))
        assertEquals(0, began)
        g.reset()
        assertTrue(g.runFrame({ true }, {}, {}))
    }

    @Test
    fun endThrowsDoesNotPropagate() {
        val g = FramePairGuard()
        // render 成功但 end 抛: 不外抛打断 Choreographer, 记失败
        val ok = g.runFrame({ true }, {}, { throw RuntimeException("end boom") })
        assertTrue(ok)
        assertEquals(1, g.consecutiveFailures)
    }
}
