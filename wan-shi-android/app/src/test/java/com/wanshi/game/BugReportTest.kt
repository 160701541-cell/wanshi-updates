package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BugReportTest {
    @Test fun codeFormatPrecise() {
        val c = BugReport.code(BugReport.Category.CRASH, "stack-a")
        assertTrue(c.matches(Regex("WS-CRASH-[0-9A-F]{8}")))
    }

    @Test fun sameFingerprintSameCode() {
        assertEquals(
            BugReport.code(BugReport.Category.UI, "same"),
            BugReport.code(BugReport.Category.UI, "same"))
        assertNotEquals(
            BugReport.code(BugReport.Category.UI, "a"),
            BugReport.code(BugReport.Category.UI, "b"))
    }

    @Test fun renderContainsAllFields() {
        val snap = BugReport.Snapshot(
            versionName = "0.4.6", versionCode = 28,
            device = "OnePlus Ace 5 Pro", android = "15 (SDK 35)",
            timeIso = "2026-12-17 17:10:00",
            screenState = "tab=LIFE loc=柳溪镇 pos=0.46,0.86",
            lastCrash = "java.lang.NullPointerException\n at MainActivity.onCreate")
        val text = BugReport.render(BugReport.Category.CRASH, snap)
        assertTrue(text.contains("WS-CRASH-"))
        assertTrue(text.contains("v0.4.6 (code 28)"))
        assertTrue(text.contains("OnePlus Ace 5 Pro"))
        assertTrue(text.contains("柳溪镇"))
        assertTrue(text.contains("NullPointerException"))
    }

    @Test fun abnormalExitReasons() {
        // native闪退/ANR/OOM/Java崩溃必须判异常，正常退出不弹窗
        listOf(2,3,4,5,6,7,9).forEach { assertTrue(BugReport.isAbnormalExit(it)) }
        listOf(0,1,8,10,11).forEach { assertTrue(!BugReport.isAbnormalExit(it)) }
        assertTrue(BugReport.exitReasonLabel(5).contains("Native"))
        assertTrue(BugReport.exitReasonLabel(6).contains("ANR"))
    }
}
