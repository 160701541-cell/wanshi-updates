package com.wanshi.game

import com.wanshi.game.ui.BootProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 开场门禁: 首帧真呈现前不撤层, 空场景呈现不算入世。 */
class BootProgressTest {
    @Test fun coldStartMilestones() {
        assertEquals(0.05f, BootProgress.of(false, false, false, false, false), 0f)
        assertEquals(BootProgress.ENGINE,
            BootProgress.of(true, false, false, false, false), 0f)
        assertEquals(BootProgress.SURFACE,
            BootProgress.of(true, true, false, false, false), 0f)
        assertEquals(BootProgress.VILLAGE_GENERATED,
            BootProgress.of(true, true, true, false, false), 0f)
        assertEquals(BootProgress.VILLAGE_LOADED,
            BootProgress.of(true, true, true, true, false), 0f)
        assertEquals(BootProgress.PRESENTED,
            BootProgress.of(true, true, true, true, true), 0f)
    }

    @Test fun emptyScenePresentedDoesNotDismiss() {
        // 村落未加载时呈现的空帧(旧白/花屏帧)不许撤开场层
        val p = BootProgress.of(true, true, true, false, true)
        assertFalse(BootProgress.shouldDismiss(p))
    }

    @Test fun surfaceRebuildRecovers() {
        // 切后台/横竖屏 SwapChain 重建: presented 落后 -> 回盖屏档
        val p = BootProgress.of(true, true, true, true, false)
        assertEquals(BootProgress.VILLAGE_LOADED, p, 0f)
        assertFalse(BootProgress.shouldDismiss(p))
        assertTrue(BootProgress.shouldDismiss(BootProgress.PRESENTED))
    }
}
