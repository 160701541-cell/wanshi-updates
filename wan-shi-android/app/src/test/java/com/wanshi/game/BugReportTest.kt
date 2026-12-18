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

    @Test fun sameCrashDifferentMemorySameCode() {
        // 同一 native 闪退 pss/rss/status 不同必须同码, 否则归并查重失效
        val a = "系统退出记录: Native崩溃 status=11 pss=512000KB rss=600000KB"
        val b = "系统退出记录: Native崩溃 status=6 pss=498000KB rss=590000KB"
        assertEquals(
            BugReport.code(BugReport.Category.CRASH, a),
            BugReport.code(BugReport.Category.CRASH, b))
        val c = "thread=main\njava.lang.NullPointerException\n at Foo.bar(Foo.kt:123)"
        val d = "thread=pool-1\njava.lang.NullPointerException\n at Foo.bar(Foo.kt:456)"
        assertEquals(
            BugReport.code(BugReport.Category.CRASH, c),
            BugReport.code(BugReport.Category.CRASH, d))
    }

    @Test fun boundedTraceRead() {
        val big = "x".repeat(100_000)
        assertEquals(3000, BugReport.readBounded(java.io.StringReader(big)).length)
        assertEquals("abc", BugReport.readBounded(java.io.StringReader("abc")))
    }

    @Test fun exitReportSuppression() {
        // 异常后已正常退出过 -> 不再弹旧闪退; 已看过 -> 不重复弹
        assertTrue(BugReport.shouldReportExit(5, 2000L, 2000L, 0L))
        assertTrue(!BugReport.shouldReportExit(1, 3000L, 2000L, 0L))
        assertTrue(!BugReport.shouldReportExit(5, 2000L, 2000L, 2000L))
        assertTrue(BugReport.shouldReportExit(6, 3000L, 2000L, 0L))
    }

    @Test fun sceneVanishDiagAndRenderCode() {
        assertTrue(BugReport.isSceneVanishDiag(
            "backend=VULKAN villageLoaded=false batches=0 budget=160 swapChain=true"))
        assertTrue(BugReport.isSceneVanishDiag("swapChain=false surface=0x0"))
        assertTrue(!BugReport.isSceneVanishDiag(
            "backend=OPENGL villageLoaded=true batches=151 budget=160 swapChain=true"))
        assertTrue(!BugReport.isSceneVanishDiag(null))
        val snap = BugReport.Snapshot(
            versionName = "0.4.30", versionCode = 52,
            device = "OnePlus Ace 5 Pro", android = "16 (SDK 36)",
            timeIso = "2026-12-18 21:00:00",
            screenState = "tab=LIFE hour=21 weather=3",
            lastCrash = null,
            renderDiag = "backend=VULKAN villageLoaded=false batches=0 budget=160")
        val text = BugReport.render(BugReport.Category.RENDER, snap)
        assertTrue(text.contains("WS-RENDER-"))
        assertTrue(text.contains("villageLoaded=false"))
    }

    @Test fun nativeAddressDifferentSameCode() {
        // 同一 native 闪退地址/pid/偏移每次不同, 必须同码才能归并
        val a = "signal 11 SIGSEGV pc 0x7a1b2c3d pid=1234 tid=1235 libfilament.so (Engine.cpp:812) +4096"
        val b = "signal 11 SIGSEGV pc 0x7f998877 pid=9876 tid=9877 libfilament.so (Engine.cpp:900) +8192"
        assertEquals(
            BugReport.code(BugReport.Category.CRASH, a),
            BugReport.code(BugReport.Category.CRASH, b))
    }

    @Test fun classifyCrashKinds() {
        assertTrue(BugReport.classifyCrash("系统退出记录: Native崩溃").contains("NATIVE"))
        assertTrue(BugReport.classifyCrash("ANR无响应").contains("ANR"))
        assertTrue(BugReport.classifyCrash("java.lang.OutOfMemoryError").contains("OOM"))
        assertTrue(BugReport.classifyCrash("java.lang.NullPointerException").contains("JAVA"))
        assertTrue(BugReport.classifyCrash(null).contains("UNKNOWN"))
    }

    @Test fun traceDigestKeepsMainThreadStack() {
        // ANR trace 头部是进程信息, 主线程栈在深处, 只截头部定位不了
        val filler = (1..400).joinToString("\n") { "filler line $it xxxxxxxxxxxxxxxxxxxx" }
        val trace = "Cmdline: com.wanshi.game\n" + filler +
            "\n\"main\" prio=5 tid=1\n  at com.wanshi.game.MainActivity.onCreate(MainActivity.kt:81)\n" + filler
        val digest = BugReport.extractTraceDigest(trace)
        assertTrue(digest.length <= 3000)
        assertTrue(digest.contains("at com.wanshi.game.MainActivity.onCreate"))
    }

    @Test fun breadcrumbRingBounded() {
        var crumbs: String? = null
        repeat(30) { crumbs = BugReport.appendBreadcrumb(crumbs, "event-$it") }
        val lines = crumbs!!.lines()
        assertEquals(20, lines.size)
        assertEquals("event-29", lines.last())
        assertEquals("event-10", lines.first())
    }

    @Test fun renderShowsCrashVersionAndBreadcrumbs() {
        val snap = BugReport.Snapshot(
            versionName = "0.4.31", versionCode = 53,
            device = "OnePlus Ace 5 Pro", android = "16 (SDK 36)",
            timeIso = "2026-12-18 21:00:00",
            screenState = "上次异常退出(闪退核实)",
            lastCrash = "系统退出记录: Native崩溃 signal 11",
            crashVersion = "v0.4.30 (code 52)",
            breadcrumbs = "20:59:01 app-start\n20:59:40 scene-vanish batches=0")
        val text = BugReport.render(BugReport.Category.CRASH, snap)
        assertTrue(text.contains("闪退分类: NATIVE"))
        assertTrue(text.contains("崩溃时版本: v0.4.30 (code 52)"))
        assertTrue(text.contains("scene-vanish"))
    }

    @Test fun crashBoundaryPureFunctions() {
        // 热更新首启: 有未看崩溃保留崩溃时版本, 不把旧版闪退记到新版
        assertTrue(BugReport.shouldPreserveCrashVersion(2000L, 1000L))
        assertTrue(!BugReport.shouldPreserveCrashVersion(1000L, 2000L))
        assertTrue(BugReport.isFirstLaunchAfterUpdate("v0.4.31 (code 53)", "v0.4.32 (code 54)"))
        assertTrue(!BugReport.isFirstLaunchAfterUpdate("v0.4.32 (code 54)", "v0.4.32 (code 54)"))
        assertTrue(!BugReport.isFirstLaunchAfterUpdate(null, "v0.4.32 (code 54)"))
        // 启动闪退循环: 连续 app-start 无 app-ready
        val loop = "10:00:01 app-start v1\n10:00:05 app-start v1\n10:00:09 app-start v1"
        assertEquals(3, BugReport.consecutiveStartsWithoutReady(loop))
        assertEquals(1, BugReport.consecutiveStartsWithoutReady(loop + "\n10:00:20 app-ready\n10:01:00 app-start v1"))
        assertEquals(0, BugReport.consecutiveStartsWithoutReady(null))
        // 低内存 trim 级别与启动初始化分类
        assertEquals("RUNNING_CRITICAL", BugReport.trimLevelLabel(15))
        assertEquals("COMPLETE", BugReport.trimLevelLabel(80))
        assertTrue(BugReport.classifyCrash("系统退出记录: 初始化失败").contains("INIT"))
        assertTrue(BugReport.classifyCrash("系统退出记录: 低内存被杀").contains("OOM"))
    }

    @Test fun saveWarningRenderCode() {
        val snap = BugReport.Snapshot(
            versionName = "0.4.32", versionCode = 54,
            device = "OnePlus Ace 5 Pro", android = "16 (SDK 36)",
            timeIso = "2026-12-18 22:40:00", screenState = "tab=LIFE",
            lastCrash = null,
            breadcrumbs = "22:39:01 app-start v0.4.32\n22:39:02 save-warning checksum mismatch slot=primary")
        val text = BugReport.render(BugReport.Category.SAVE, snap)
        assertTrue(text.contains("WS-SAVE-"))
        assertEquals(
            BugReport.code(BugReport.Category.SAVE, "checksum mismatch slot=primary"),
            text.lineSequence().first().substringBefore("（"))
    }
}
