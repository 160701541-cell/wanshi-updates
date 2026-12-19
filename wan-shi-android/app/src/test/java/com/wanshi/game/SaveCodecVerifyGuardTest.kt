package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Test

/** VerifyError 回归: decode/encode 拆段后往返一致, 模拟器进游戏为最终门禁。 */
class SaveCodecVerifyGuardTest {
    @Test
    fun encodeDecodeRoundTrip() {
        val state = GameState()
        val encoded = SaveCodec.encode(state)
        val decoded = SaveCodec.decode(encoded)
        assertEquals(state.name, decoded.state.name)
        assertEquals(SaveCodec.CURRENT_SCHEMA_VERSION, decoded.sourceVersion)
    }
}
