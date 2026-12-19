package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 闪退边界矩阵单测 (施工线11): 极值/极端状态纯函数全覆盖。
 * 落仓路径: app/src/test/java/com/wanshi/game/CrashBoundaryTest.kt
 */
class CrashBoundaryTest {

    @Test fun trimActionExtremes() {
        assertEquals(BugReport.TrimAction.NONE, BugReport.trimAction(0))
        assertEquals(BugReport.TrimAction.NONE, BugReport.trimAction(5))   // RUNNING_MODERATE
        assertEquals(BugReport.TrimAction.RELEASE_CACHES, BugReport.trimAction(10))
        assertEquals(BugReport.TrimAction.RELEASE_CACHES, BugReport.trimAction(15))
        assertEquals(BugReport.TrimAction.RELEASE_CACHES, BugReport.trimAction(20)) // UI_HIDDEN
        assertEquals(BugReport.TrimAction.RELEASE_CACHES, BugReport.trimAction(40))
        assertEquals(BugReport.TrimAction.RELEASE_ALL, BugReport.trimAction(60))
        assertEquals(BugReport.TrimAction.RELEASE_ALL, BugReport.trimAction(80))    // COMPLETE
        assertEquals(BugReport.TrimAction.RELEASE_ALL, BugReport.trimAction(999))   // 未知极值不崩
        assertEquals(BugReport.TrimAction.NONE, BugReport.trimAction(-1))
    }

    @Test fun startupLoopThreshold() {
        assertFalse(BugReport.isStartupLoop(null))
        assertFalse(BugReport.isStartupLoop(""))
        assertFalse(BugReport.isStartupLoop("t app-start 1\nt app-ready"))
        assertTrue(BugReport.isStartupLoop("t app-start 1\nt app-start 1\nt app-start 1"))
    }

    @Test fun breadcrumbCapAndOverflow() {
        var s: String? = null
        repeat(100) { s = BugReport.appendBreadcrumb(s, "event-$it") }
        assertTrue(s!!.lines().size <= 20)
        assertTrue(s!!.contains("event-99"))
    }

    @Test fun readBoundedOverflow() {
        val big = "x".repeat(100_000)
        assertEquals(3000, BugReport.readBounded(big.reader()).length)
        assertEquals(0, BugReport.readBounded("".reader()).length)
    }

    @Test fun shouldReportExitMatrix() {
        // 已看过不重复弹
        assertFalse(BugReport.shouldReportExit(2, 100, 100, 100))
        // 异常后正常进出过不再弹
        assertFalse(BugReport.shouldReportExit(1, 200, 100, 0))
        // 最新即异常必弹
        assertTrue(BugReport.shouldReportExit(2, 100, 100, 0))
        // 无异常记录不弹
        assertFalse(BugReport.shouldReportExit(1, 100, 0, 0))
    }

    @Test fun sceneVanishMatrix() {
        assertFalse(BugReport.isSceneVanishDiag(null))
        assertFalse(BugReport.isSceneVanishDiag(""))
        assertTrue(BugReport.isSceneVanishDiag("villageLoaded=false batches=80"))
        assertTrue(BugReport.isSceneVanishDiag("batches=0"))
        assertTrue(BugReport.isSceneVanishDiag("swapChain=false"))
        assertFalse(BugReport.isSceneVanishDiag("villageLoaded=true batches=80 swapChain=true"))
    }
}
