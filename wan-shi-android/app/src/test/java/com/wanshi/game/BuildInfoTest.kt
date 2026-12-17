package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Test

class BuildInfoTest {
    @Test fun shortCommitTakesSevenHexChars() {
        assertEquals("1664dc7", BuildInfo.shortCommit("1664dc757e984e99eb19b5ac2394d9cc9683fa9b"))
        assertEquals("abcdef0", BuildInfo.shortCommit(" ABCDEF0123 "))
    }

    @Test fun unknownCommitFallsBackToLocal() {
        assertEquals("local", BuildInfo.shortCommit(null))
        assertEquals("local", BuildInfo.shortCommit(""))
        assertEquals("local", BuildInfo.shortCommit("not-a-sha"))
        assertEquals("local", BuildInfo.shortCommit("abc12"))
    }

    @Test fun labelCombinesVersionTypeAndCommit() {
        assertEquals(
            "v0.1.0 · debug · 1664dc7",
            BuildInfo.label("0.1.0", "debug", "1664dc757e984e99eb19b5ac2394d9cc9683fa9b")
        )
        assertEquals("v0.0.0 · debug · local", BuildInfo.label("", "", null))
    }

    @Test fun debugIsNeverCalledRelease() {
        assertEquals("测试构建（Debug APK），不是正式 Release", BuildInfo.releaseNote("debug"))
        assertEquals("正式 Release", BuildInfo.releaseNote("release"))
    }
}
