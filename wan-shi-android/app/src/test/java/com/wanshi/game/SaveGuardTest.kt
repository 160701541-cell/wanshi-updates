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

    @Test fun settleKeyStablePerDeath() {
        val a = GameState(age = 70).apply { lifeNumber = 2; deathSummary = "病逝" }
        val b = GameState(age = 70).apply { lifeNumber = 2; deathSummary = "病逝" }
        assertEquals(SaveGuard.reincarnationSettleKey(a),
            SaveGuard.reincarnationSettleKey(b))
    }
}
