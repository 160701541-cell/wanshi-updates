package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveGuardTest {

    @Test fun rotateOnlyWhenChecksumValid() {
        val good = SaveCodec.encode(GameState(name = "测试"))
        assertTrue(SaveGuard.shouldRotateBackup(good))
        val corrupt = good.toMutableMap()
        corrupt["silver"] = "999999"
        assertFalse(SaveGuard.shouldRotateBackup(corrupt))
        assertFalse(SaveGuard.shouldRotateBackup(emptyMap()))
    }

    @Test fun copyableCoversAllPrefsTypes() {
        assertTrue(SaveGuard.copyableValue(1))
        assertTrue(SaveGuard.copyableValue(1L))
        assertTrue(SaveGuard.copyableValue(1.5f))
        assertTrue(SaveGuard.copyableValue(true))
        assertTrue(SaveGuard.copyableValue("x"))
        assertFalse(SaveGuard.copyableValue(null))
        assertTrue(SaveGuard.copyableValue(setOf("a", "b")))
    }

    @Test fun rotateIgnoresForeignKeysInSavePrefs() {
        // loop 位置快照/hud 设置与存档混写同一 prefs：外来键不得
        // 让 checksum 恒 mismatch、备份永不轮转（save-rotate 根因）。
        val good = SaveCodec.encode(GameState(name = "测试")).toMutableMap()
        good["loopPlayerX"] = "0.46"
        good["loopSelected"] = ""
        good["hudButtonScale"] = "1.1"
        assertEquals(true, SaveCodec.verifyChecksum(good))
        assertTrue(SaveGuard.shouldRotateBackup(good))
        assertTrue(SaveCodec.decode(good).warnings
            .none { it.contains("checksum") })
        // 存档字段本身被改仍须检出、禁止轮转覆盖好备份。
        good["silver"] = "999999"
        assertEquals(false, SaveCodec.verifyChecksum(good))
        assertFalse(SaveGuard.shouldRotateBackup(good))
    }

    @Test fun rotateRejectsTruncatedAndEmptySaves() {
        // 空档/已清档不轮转、不回退复活。
        assertFalse(SaveGuard.isIntactSave(emptyMap()))
        // 截断档（clear 后只写回 saveInitialized）不覆盖好备份。
        assertFalse(SaveGuard.shouldRotateBackup(
            mapOf("saveInitialized" to "1")))
        assertFalse(SaveGuard.shouldRotateBackup(
            mapOf("saveInitialized" to "1", "loopPlayerX" to "0.5")))
    }

    @Test fun legacySaveWithoutChecksumRotatesOnlyWhenReadable() {
        // 旧档无 checksum、缺可选键：核心键齐全可轮转（兼容不误伤）。
        val legacy = mapOf(
            "saveInitialized" to "1", "name" to "旧人",
            "age" to "30", "year" to "1286")
        assertEquals(null, SaveCodec.verifyChecksum(legacy))
        assertTrue(SaveGuard.shouldRotateBackup(legacy))
        // 旧档核心值坏（unreadable）：不轮转覆盖好备份。
        assertFalse(SaveGuard.shouldRotateBackup(
            legacy + ("age" to "不是数字")))
        // 未知新版 schema：不轮转、不拿旧版读不懂的档覆盖备份。
        assertFalse(SaveGuard.shouldRotateBackup(
            legacy + ("schemaVersion" to "99")))
    }

    @Test fun reincarnationSettlesOnce() {
        val previous = GameState(name = "前世", age = 80)
        previous.lifeNumber = 3
        previous.dead = true
        previous.deathSummary = "寿终正寝"
        val fresh = GameState(name = "今生", age = 12)
        Lifespan.applyReincarnation(previous, fresh, Reincarnation.Path.SOUL_REBIRTH)
        val pointsAfterFirst = fresh.inheritancePoints
        val journalAfterFirst = fresh.journal.size
        Lifespan.applyReincarnation(previous, fresh, Reincarnation.Path.SOUL_REBIRTH)
        assertEquals(pointsAfterFirst, fresh.inheritancePoints)
        assertEquals(journalAfterFirst, fresh.journal.size)
        assertFalse(fresh.dead)
    }

    @Test fun reportableWarningsExcludeLegacyMissingKeys() {
        // 旧档缺键不产生 warning；只有坏值类才生成 WS-SAVE。
        assertTrue(SaveGuard.reportableSaveWarnings(emptyList()).isEmpty())
        assertEquals(
            listOf("save checksum mismatch; save may be corrupted",
                "age clamped from 999 to 150"),
            SaveGuard.reportableSaveWarnings(listOf(
                "save checksum mismatch; save may be corrupted",
                "age clamped from 999 to 150",
                "some informational note")))
    }

    @Test fun saveIssueFingerprintStableAcrossValues() {
        val a = SaveGuard.saveIssueFingerprint(
            listOf("age clamped from 999 to 150"), 2, false)
        val b = SaveGuard.saveIssueFingerprint(
            listOf("age clamped from 888 to 150"), 2, false)
        assertEquals(a, b)
        assertFalse(a == SaveGuard.saveIssueFingerprint(
            listOf("age clamped from 999 to 150"), 2, true))
    }

    @Test fun loadFallbackUsesIntactThreeState() {
        val goodBackup = SaveCodec.encode(GameState(name = "备份"))
        // 旧档无 checksum、age unreadable：旧 load 只认 checksum 不回退，
        // 三态判 CORRUPT + 备份 INTACT 必须真回退。
        val legacyBad = mapOf(
            "saveInitialized" to "1", "name" to "旧人",
            "age" to "不是数字", "year" to "1286")
        assertEquals(SaveGuard.Integrity.CORRUPT, SaveGuard.integrity(legacyBad))
        assertTrue(SaveGuard.shouldFallbackToBackup(legacyBad, goodBackup))
        // 截断主档（只剩 saveInitialized）同样回退。
        assertTrue(SaveGuard.shouldFallbackToBackup(
            mapOf("saveInitialized" to "1"), goodBackup))
        // 未知 schema 无 checksum 主档回退好备份。
        assertTrue(SaveGuard.shouldFallbackToBackup(
            legacyBad + ("age" to "30") + ("schemaVersion" to "99"), goodBackup))
        // 空档/已清档 ABSENT 绝不回退：防旧版清档残留备份复活。
        assertEquals(SaveGuard.Integrity.ABSENT, SaveGuard.integrity(emptyMap()))
        assertFalse(SaveGuard.shouldFallbackToBackup(emptyMap(), goodBackup))
        // 双坏/截断备份不回退（旧口径无 checksum 警告会接受截断备份）。
        assertFalse(SaveGuard.shouldFallbackToBackup(
            legacyBad, mapOf("saveInitialized" to "1")))
        assertFalse(SaveGuard.shouldFallbackToBackup(legacyBad, legacyBad))
        assertFalse(SaveGuard.shouldFallbackToBackup(legacyBad, emptyMap()))
        // 主档完整（含旧档核心可读）不回退。
        assertEquals(SaveGuard.Integrity.INTACT, SaveGuard.integrity(goodBackup))
        assertFalse(SaveGuard.shouldFallbackToBackup(goodBackup, goodBackup))
        val legacyGood = mapOf(
            "saveInitialized" to "1", "name" to "旧人",
            "age" to "30", "year" to "1286")
        assertFalse(SaveGuard.shouldFallbackToBackup(legacyGood, goodBackup))
    }

    @Test fun loadReportWarningsGuaranteeBugCode() {
        // 截断档 warnings 为空：合成可上报警告，回退后必有 WS-SAVE 码。
        val truncated = mapOf("saveInitialized" to "1")
        val synthesized = SaveGuard.loadReportWarnings(truncated, emptyList(), true)
        assertTrue(SaveGuard.reportableSaveWarnings(synthesized).isNotEmpty())
        assertTrue(synthesized.any { it.contains("primary save corrupt") })
        // 双坏无好备份同样合成（钳制继续+弹码，不静默）。
        assertTrue(SaveGuard.reportableSaveWarnings(
            SaveGuard.loadReportWarnings(truncated, emptyList(), false)).isNotEmpty())
        // 已有可上报警告原样返回，不重复合成。
        val unreadable = listOf("age unreadable; using default 16")
        assertEquals(unreadable, SaveGuard.loadReportWarnings(
            truncated, unreadable, true))
        // 空档/完整档不合成：新开局与旧档缺键不弹窗。
        assertTrue(SaveGuard.loadReportWarnings(
            emptyMap(), emptyList(), false).isEmpty())
        val good = SaveCodec.encode(GameState(name = "测试"))
        assertTrue(SaveGuard.loadReportWarnings(good, emptyList(), false).isEmpty())
        // 备份 commit 失败警告必须可上报生成 WS-SAVE。
        assertEquals(
            listOf(SaveGuard.BACKUP_COMMIT_FAILED_WARNING),
            SaveGuard.reportableSaveWarnings(
                listOf(SaveGuard.BACKUP_COMMIT_FAILED_WARNING)))
    }

    @Test fun settleKeyStablePerDeath() {
        val a = GameState(age = 70).apply { lifeNumber = 2; deathSummary = "病逝" }
        val b = GameState(age = 70).apply { lifeNumber = 2; deathSummary = "病逝" }
        assertEquals(SaveGuard.reincarnationSettleKey(a),
            SaveGuard.reincarnationSettleKey(b))
    }
}
