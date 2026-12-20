package com.wanshi.game

import com.wanshi.game.render3d.SceneLoadGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** WS-CRASH-556DF431 守卫单测：预检/熔断/重试退避。 */
class SceneLoadGuardTest {
    private fun glb(json: String): ByteArray {
        val jb = json.toByteArray(Charsets.UTF_8)
        val total = 12 + 8 + jb.size
        val b = ByteArray(total)
        fun u32(o: Int, v: Int) { for (i in 0..3) b[o + i] = (v shr (8 * i)).toByte() }
        u32(0, 0x46546C67); u32(4, 2); u32(8, total)
        u32(12, jb.size); u32(16, 0x4E4F534A)
        jb.copyInto(b, 20)
        return b
    }

    @Test fun supportedRequiredPasses() {
        val r = SceneLoadGuard.preflight(glb(
            """{"extensionsRequired":["KHR_mesh_quantization","KHR_texture_basisu"]}"""))
        assertTrue(r is SceneLoadGuard.Preflight.Ok)
    }

    @Test fun unsupportedRequiredRejectedBeforeNative() {
        val r = SceneLoadGuard.preflight(glb(
            """{"extensionsRequired":["EXT_meshopt_compression"]}"""))
        assertTrue(r is SceneLoadGuard.Preflight.Reject)
    }

    @Test fun truncatedRejected() {
        assertTrue(SceneLoadGuard.preflight(ByteArray(5))
            is SceneLoadGuard.Preflight.Reject)
    }

    @Test fun circuitBreakerByPhase() {
        val study = SceneLoadGuard.circuit(SceneLoadGuard.Phase.STUDY, 1_000)
        assertTrue(study.forceOpenGl); assertTrue(study.skipStudyOnce)
        val village = SceneLoadGuard.circuit(SceneLoadGuard.Phase.VILLAGE, 1_000)
        assertTrue(village.forceOpenGl); assertFalse(village.skipStudyOnce)
        assertFalse(SceneLoadGuard.circuit(
            SceneLoadGuard.Phase.STUDY, SceneLoadGuard.PHASE_FRESH_MS + 1).forceOpenGl)
        assertFalse(SceneLoadGuard.circuit(SceneLoadGuard.Phase.DONE, 1_000).forceOpenGl)
    }

    @Test fun baseRetryBackoffThenFallback() {
        assertEquals(listOf(60, 120, 240, -1),
            listOf(1, 2, 3, 4).map { SceneLoadGuard.retryDelayFrames(it) })
    }
}
