package com.wanshi.game

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * VerifyError 回归: 核心入口单参数 Request, 独立 object。
 * 模拟器 auto-player 进游戏(tab-LIFE)为最终门禁, 本测守逻辑入口不崩。
 */
class NewLifeCoreTest {
    @Test
    fun startFreshLifeReturnsMessageAndSetsState() {
        val state = GameState()
        val msg = NewLifeCore.start(
            NewLifeCore.Request(state, StartPools.drawIdentity(1L), "single", emptyList(), emptyList(), null)
        )
        assertTrue(msg.isNotEmpty())
        assertTrue(state.journal.isNotEmpty())
    }
}
