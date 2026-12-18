package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** MASTER_PLAN 主体批次：CoreLoop 引导 / 存档校验 / H1 热更新纯逻辑。 */
class MasterPlanTest {

    @Test fun coreLoopStagesProgress() {
        val fresh = GameState(silver = 10)
        fresh.journal.clear()
        assertEquals(CoreLoop.Stage.START, CoreLoop.stageOf(fresh))
        val grown = GameState(silver = 200)
        assertEquals(CoreLoop.Stage.GROW, CoreLoop.stageOf(grown))
        val family = GameState(silver = 200, spouseName = "林晚棠")
        assertEquals(CoreLoop.Stage.FAMILY, CoreLoop.stageOf(family))
        val power = GameState(silver = 200, courtRank = 5)
        assertEquals(CoreLoop.Stage.POWER, CoreLoop.stageOf(power))
        val dead = GameState()
        dead.dead = true
        assertEquals(CoreLoop.Stage.DEAD, CoreLoop.stageOf(dead))
        assertTrue(CoreLoop.guide(fresh).nextSteps.isNotEmpty())
    }

    @Test fun coreLoopWarningsSurface() {
        val state = GameState(health = 20, hunger = 90, taxDebt = 50)
        val warnings = CoreLoop.warnings(state)
        assertTrue(warnings.any { it.contains("气血") })
        assertTrue(warnings.any { it.contains("饥饿") })
        assertTrue(warnings.any { it.contains("欠税") })
    }

    @Test fun saveChecksumDetectsCorruption() {
        val state = GameState(silver = 123)
        val encoded = SaveCodec.encode(state).toMutableMap()
        assertTrue(encoded.containsKey("saveChecksum"))
        val ok = SaveCodec.decode(encoded)
        assertTrue(ok.warnings.none { it.contains("checksum") })
        assertEquals(123, ok.state.silver)
        encoded["silver"] = "99999"
        val corrupted = SaveCodec.decode(encoded)
        assertTrue(corrupted.warnings.any { it.contains("checksum") })
    }

    @Test fun saveChecksumIgnoresNonCodecPrefsKeys() {
        // 旧版必FAIL：同 prefs 的 loop*/hud* 键污染校验集，
        // 每次启动必 mismatch、损坏回退永不触发。
        val encoded = SaveCodec.encode(GameState(silver = 123)).toMutableMap()
        encoded["loopStep"] = "7"
        encoded["hudButtonScale"] = "1.25"
        encoded["hudOpacity"] = "0.8"
        val ok = SaveCodec.decode(encoded)
        assertTrue(ok.warnings.none { it.contains("checksum") })
        assertEquals(123, ok.state.silver)
        // 编解码字段真损坏仍须检出（收窄不是关校验）。
        encoded["silver"] = "99999"
        val corrupted = SaveCodec.decode(encoded)
        assertTrue(corrupted.warnings.any { it.contains("checksum") })
        // v2 缺校验键（截断）视为损坏，旧版静默放行必FAIL。
        val truncated = SaveCodec.encode(GameState(silver = 123)).toMutableMap()
        truncated.remove("saveChecksum")
        assertTrue(SaveCodec.decode(truncated).warnings
            .any { it.contains("checksum") })
    }

    @Test fun journalCappedOnEncode() {
        val state = GameState()
        repeat(300) { state.journal.add(0, "纪事$it") }
        SaveCodec.encode(state)
        assertTrue(state.journal.size <= 200)
    }

    private fun manifestJson(content: Int = 2, sha: String = "a".repeat(64)) = """
        {"schema_version":1,"channel":"stable","content_version":$content,
         "asset_version":$content,"minimum_client_version":1,
         "maximum_client_version":999,"release_notes":["新增场景"],
         "packages":[{"id":"base-content","version":$content,"kind":"content",
           "url":"https://updates.example.com/content-$content.zip",
           "size":1234,"sha256":"$sha","required":true}],
         "signature":{"key_id":"wanshi-2026","value":""}}
    """.trimIndent()

    @Test fun manifestParsesAndValidates() {
        val m = HotUpdate.parseManifest(manifestJson())
        assertNotNull(m)
        assertEquals(2, m!!.contentVersion)
        assertEquals(1, m.packages.size)
        assertNull(HotUpdate.incompatibility(m, currentContent = 1))
        assertNotNull(HotUpdate.incompatibility(m, currentContent = 2))
        // 非 HTTPS / 坏哈希 / 未知 schema 一律拒绝。
        assertNull(HotUpdate.parseManifest(
            manifestJson().replace("https://", "http://")))
        assertNull(HotUpdate.parseManifest(manifestJson(sha = "xyz")))
        assertNull(HotUpdate.parseManifest(
            manifestJson().replace("\"schema_version\":1", "\"schema_version\":9")))
    }

    @Test fun safeEntryPathRejectsTraversalAndCode() {
        assertTrue(HotUpdate.isSafeEntryPath("assets/scene.webp"))
        assertTrue(HotUpdate.isSafeEntryPath("config.json"))
        assertFalse(HotUpdate.isSafeEntryPath("../evil.txt"))
        assertFalse(HotUpdate.isSafeEntryPath("/etc/passwd"))
        assertFalse(HotUpdate.isSafeEntryPath("a/../../b"))
        assertFalse(HotUpdate.isSafeEntryPath("payload.dex"))
        assertFalse(HotUpdate.isSafeEntryPath("lib.so"))
    }

    @Test fun unzipSafelyAndHash() {
        val dir = createTempDir("hotupdate-test")
        try {
            val zip = File(dir, "pack.zip")
            ZipOutputStream(zip.outputStream()).use { out ->
                out.putNextEntry(ZipEntry("assets/scene.webp"))
                out.write(byteArrayOf(1, 2, 3, 4))
                out.closeEntry()
                out.putNextEntry(ZipEntry("config.json"))
                out.write("""{"announcement":"新内容","params":{"x":3}}"""
                    .toByteArray())
                out.closeEntry()
            }
            val target = File(dir, "staging")
            assertEquals(2, HotUpdate.unzipSafely(zip, target))
            assertTrue(File(target, "assets/scene.webp").isFile)
            assertEquals(HotUpdate.sha256Hex(zip.readBytes()),
                HotUpdate.sha256Hex(zip))
            val config = HotUpdate.parseRemoteConfig(
                File(target, "config.json").readText())
            assertEquals("新内容", config.announcement)
            assertEquals(3, config.params["x"])
            // 含穿越条目的包整包拒绝。
            val evil = File(dir, "evil.zip")
            ZipOutputStream(evil.outputStream()).use { out ->
                out.putNextEntry(ZipEntry("../evil.txt"))
                out.write(1)
                out.closeEntry()
            }
            assertEquals(-1, HotUpdate.unzipSafely(evil, File(dir, "evil-out")))
        } finally {
            dir.deleteRecursively()
        }
    }
}
