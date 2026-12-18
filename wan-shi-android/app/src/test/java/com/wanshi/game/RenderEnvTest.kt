package com.wanshi.game

import com.wanshi.game.render3d.RenderEnv
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 模拟器/Robolectric 降级判定: 误判真机会砍掉真3D, 漏判模拟器会崩验收。 */
class RenderEnvTest {

    @Test
    fun robolectricDisables() {
        assertTrue(RenderEnv.isEmulatorLike(
            "robolectric", "robolectric", "unknown", "robolectric",
            "robolectric", "robolectric", "robolectric"))
    }

    @Test
    fun cloudEmulatorDisables() {
        assertTrue(RenderEnv.isEmulatorLike(
            "google/sdk_gphone64_x86_64/emu64xa:15/AP3A/123:user/release-keys",
            "sdk_gphone64_x86_64", "Google", "ranchu",
            "sdk_gphone64_x86_64", "google", "emu64xa"))
    }

    @Test
    fun realFlagshipKeepsFilament() {
        // 一加 Ace 5 Pro 一类真机特征不得误判
        assertFalse(RenderEnv.isEmulatorLike(
            "OnePlus/CPH2645/OP5D3DL1:15/AP3A/123:user/release-keys",
            "CPH2645", "OnePlus", "qcom", "CPH2645", "OnePlus", "OP5D3DL1"))
    }
}
