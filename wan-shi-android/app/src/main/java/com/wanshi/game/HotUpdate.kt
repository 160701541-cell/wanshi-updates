package com.wanshi.game

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * H1 内容/美术热更新（HOT_UPDATE_AND_ASSET_PIPELINE.md，MASTER_PLAN §7 P0）。
 * Kotlin 原生实现，不套用苍岚 Godot PCK/RSA 方案与密钥。
 *
 * 纯逻辑层（清单解析/兼容判定/路径安全/哈希）可 JVM 测试；
 * Android 层（下载/解包/指针切换）在 HotUpdateAndroid.kt。
 * 安全边界：只下载数据与美术资源，绝不下载执行 DEX/SO；
 * SHA-256 强制校验；清单签名校验接口预留（ECDSA P-256 公钥内置，
 * 私钥只进 GitHub Actions Secrets，仓库不存私钥）。
 */
object HotUpdate {

    const val MANIFEST_SCHEMA = 1
    // 2026-12-18 根因修复：此前写死 43，versionCode 升到 46 后仍显示
    // 「当前 v43」且装了新版还反复弹更新。直接读 BuildConfig.VERSION_CODE，
    // 升版只改 build.gradle.kts 一处，永不再脱节。
    val CLIENT_VERSION: Int get() = BuildConfig.VERSION_CODE

    enum class State {
        IDLE, CHECKING, UPDATE_AVAILABLE, DOWNLOADING, VERIFYING,
        STAGING, ACTIVATING, READY,
        NETWORK_ERROR, SIGNATURE_ERROR, HASH_ERROR, INCOMPATIBLE,
        DISK_FULL, INSTALL_ERROR, ROLLBACK
    }

    data class PackageDef(
        val id: String, val version: Int, val kind: String,
        val url: String, val size: Long, val sha256: String,
        val required: Boolean = true
    )

    data class Manifest(
        val schemaVersion: Int, val channel: String,
        val contentVersion: Int, val assetVersion: Int,
        val minClient: Int, val maxClient: Int,
        val releaseNotes: List<String>,
        val packages: List<PackageDef>,
        val signatureKeyId: String = "",
        val signatureValue: String = ""
    )

    /** 内置发布公钥（ECDSA P-256 X.509 Base64）。正式发布前由管理员
     *  生成密钥对：私钥进 Actions Secrets，公钥填这里。为空=未配置，
     *  此时哈希强制校验、签名校验跳过并在 UI 明示（不得无签名发布正式包）。 */
    const val RELEASE_PUBLIC_KEY_B64 = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEZdNUlk81aOeZyqInD28OWfQROANoVzT3oxU6zPLyOTfRaI8R3ZWZQpE348lSPHXvp/Bf8hOcIr794VboNGZUmw=="
    const val DEFAULT_MANIFEST_URL = "https://raw.githubusercontent.com/160701541-cell/wanshi-updates/main/manifest.json"

    private fun strField(json: String, key: String): String? =
        Regex("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1)

    private fun intField(json: String, key: String): Int? =
        Regex("\"" + key + "\"\\s*:\\s*(-?\\d+)").find(json)?.groupValues?.get(1)?.toIntOrNull()

    private fun longField(json: String, key: String): Long? =
        Regex("\"" + key + "\"\\s*:\\s*(-?\\d+)").find(json)?.groupValues?.get(1)?.toLongOrNull()

    /** 解析清单 JSON（协议 v1）。字段缺失/非法返回 null，绝不半解析。 */
    fun parseManifest(json: String): Manifest? {
        val schema = intField(json, "schema_version") ?: return null
        if (schema != MANIFEST_SCHEMA) return null
        val content = intField(json, "content_version") ?: return null
        val packages = mutableListOf<PackageDef>()
        val pkgSection = json.substringAfter("\"packages\"", "")
        val objects = Regex("\\{[^{}]*\\}").findAll(pkgSection)
        for (obj in objects) {
            val o = obj.value
            val id = strField(o, "id") ?: continue
            val url = strField(o, "url") ?: return null
            val sha = strField(o, "sha256") ?: return null
            if (!url.startsWith("https://")) return null
            if (sha.length != 64 || sha.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
            packages += PackageDef(
                id = id,
                version = intField(o, "version") ?: content,
                kind = strField(o, "kind") ?: "content",
                url = url,
                size = longField(o, "size") ?: 0L,
                sha256 = sha,
                required = !o.contains("\"required\"\\s*:\\s*false".toRegex())
            )
        }
        if (packages.isEmpty()) return null
        val notes = Regex("\"release_notes\"\\s*:\\s*\\[([^\\]]*)\\]")
            .find(json)?.groupValues?.get(1)
            ?.let { Regex("\"([^\"]*)\"").findAll(it).map { m -> m.groupValues[1] }.toList() }
            ?: emptyList()
        return Manifest(
            schemaVersion = schema,
            channel = strField(json, "channel") ?: "stable",
            contentVersion = content,
            assetVersion = intField(json, "asset_version") ?: content,
            minClient = intField(json, "minimum_client_version") ?: 1,
            maxClient = intField(json, "maximum_client_version") ?: Int.MAX_VALUE,
            releaseNotes = notes,
            packages = packages,
            signatureKeyId = strField(json, "key_id") ?: "",
            signatureValue = strField(json, "value") ?: ""
        )
    }

    /** 兼容判定：客户端版本范围 + 内容版本递增。返回拒绝原因或 null。 */
    fun incompatibility(m: Manifest, currentContent: Int,
                        client: Int = CLIENT_VERSION): String? = when {
        client < m.minClient -> "客户端版本过低（需≥" + m.minClient + "，当前" + client + "），请更新 APK"
        client > m.maxClient -> "内容包不适用于当前客户端（上限" + m.maxClient + "）"
        m.contentVersion <= currentContent -> "已是最新内容版本 v" + currentContent
        else -> null
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 路径穿越防护：解包目标必须落在版本目录内，拒绝绝对路径与 ..。 */
    fun isSafeEntryPath(entryName: String): Boolean {
        if (entryName.isBlank() || entryName.startsWith("/") ||
            entryName.startsWith("\\") || entryName.contains("\\")) return false
        val parts = entryName.split("/")
        return parts.none { it == ".." || it.isEmpty() } &&
            !entryName.endsWith(".dex") && !entryName.endsWith(".so") &&
            !entryName.endsWith(".apk")
    }

    /**
     * 安全解包到 staging 目录：逐条目校验路径与总量上限，
     * 任一非法条目整包拒绝（不留半成品）。返回解出文件数或 -1。
     */
    fun unzipSafely(zipFile: File, targetDir: File,
                    maxTotalBytes: Long = 512L * 1024 * 1024): Int {
        targetDir.mkdirs()
        val canonicalTarget = targetDir.canonicalPath
        var total = 0L
        var count = 0
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!isSafeEntryPath(entry.name)) return -1
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalTarget + File.separator))
                    return -1
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = zip.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > maxTotalBytes) return -1
                            out.write(buffer, 0, read)
                        }
                    }
                    count++
                }
                zip.closeEntry()
            }
        }
        return count
    }

    data class ApkUpdate(val versionCode: Int, val versionName: String, val url: String, val sha256: String, val size: Long,
                         val notes: List<String> = emptyList())
    fun parseApkUpdate(json: String): ApkUpdate? {
        val sec = json.substringAfter("\"apk\"", ""); if (sec.isBlank()) return null
        val url = strField(sec, "url") ?: return null
        val sha = strField(sec, "sha256") ?: return null
        // 收紧（原仅验 sha 长度）：大写/非十六进制 sha 放行后与小写 hex 必不符，
        // 会每次下完整包删包反复弹；size<=0/version_code<=0 同理一律静默不弹。
        // 发布侧 sha 必须小写、size 必须真实字节数（make_manifest.py 已如此）。
        if (!isHttpsUrlWithHost(url) || !isSha256Hex(sha)) return null
        val versionCode = intField(sec, "version_code") ?: return null
        val size = longField(sec, "size") ?: return null
        if (versionCode <= 0 || size <= 0) return null
        // 更新说明：优先 apk.notes，其次清单顶层 release_notes，弹窗里给用户看清这版改了什么。
        fun notesIn(text: String): List<String> =
            Regex("\"(?:notes|release_notes)\"\\s*:\\s*\\[([^\\]]*)\\]").find(text)
                ?.groupValues?.get(1)
                ?.let { Regex("\"([^\"]*)\"").findAll(it).map { m -> m.groupValues[1] }.toList() }
                ?: emptyList()
        val notes = notesIn(sec).ifEmpty { notesIn(json) }
        return ApkUpdate(versionCode,
            strField(sec, "version_name") ?: "", url, sha, size, notes)
    }
    fun apkUpdateAvailable(u: ApkUpdate, current: Int = CLIENT_VERSION) = u.versionCode > current

    /**
     * 自动弹窗判定（纯逻辑可单测）：有新版、未跳过该版本、未在稍后冷却内才弹。
     * 跳过只挡该版本，下一版本照常弹；稍后冷却只挡被延后的那个版本。
     */
    fun shouldPromptAutoUpdate(u: ApkUpdate, current: Int = CLIENT_VERSION,
                               dismissedVersion: Int = 0, snoozeUntilMs: Long = 0L,
                               snoozedVersion: Int = 0, nowMs: Long = 0L,
                               lastPromptedVersion: Int = 0,
                               lastPromptedAtMs: Long = 0L): Boolean {
        if (!apkUpdateAvailable(u, current)) return false
        if (u.versionCode <= dismissedVersion) return false
        if (u.versionCode == snoozedVersion && nowMs < snoozeUntilMs) return false
        // 点弹窗外/返回关闭不落盘的防抖：同版 6 小时内已弹过不再弹（与稍后
        // 冷却对齐），新版（code 更大）不受影响，旋转重建/冷启动不反复弹同版。
        if (u.versionCode == lastPromptedVersion && lastPromptedAtMs > 0 &&
            nowMs - lastPromptedAtMs in 0 until PROMPT_COOLDOWN_MS) return false
        return true
    }

    /** 同版弹窗冷却（与「稍后再说」6 小时对齐）。 */
    const val PROMPT_COOLDOWN_MS = 6L * 60 * 60 * 1_000L
    /** 回前台复查最小间隔：防频繁切前台刷清单。 */
    const val RESUME_RECHECK_MIN_INTERVAL_MS = 60_000L

    fun isSha256Hex(sha: String): Boolean =
        sha.length == 64 && sha.all { it in '0'..'9' || it in 'a'..'f' }

    fun isHttpsUrlWithHost(url: String): Boolean {
        if (!url.startsWith("https://")) return false
        val host = url.removePrefix("https://").substringBefore("/").substringBefore("?")
        return host.isNotBlank() && host.none { it.isWhitespace() }
    }

    /** 清单签名值抽取（apk 路径 packages 为空时 parseManifest 返回 null，
     *  验签不能依赖它，故单独抽 signature.value）。 */
    fun signatureValue(json: String): String {
        val sec = json.substringAfter("\"signature\"", "")
        return if (sec.isBlank()) "" else strField(sec, "value") ?: ""
    }

    /** 回前台是否复查：下载中/弹窗已开不查；距上次拉取 <60 秒不重复拉。 */
    fun shouldRecheckOnResume(lastCheckMs: Long, nowMs: Long,
                              downloading: Boolean, dialogVisible: Boolean): Boolean {
        if (downloading || dialogVisible) return false
        if (lastCheckMs <= 0L) return true
        return nowMs - lastCheckMs >= RESUME_RECHECK_MIN_INTERVAL_MS
    }

    enum class DownloadPlan { REUSE_LOCAL, VERIFY_PART, RESUME_PART, RESTART }

    /**
     * 下载状态机计划（整包与内容包共用）：本地完整包复用、.part 满长直验、
     * .part 部分续传、其余重下。size<=0（内容包旧清单）不做 size 门走 RESTART。
     * 杀进程/切后台回收后 .part 留在磁盘，重进按此计划只补差量，不整包重下。
     */
    fun planDownload(localLen: Long, partLen: Long, size: Long): DownloadPlan = when {
        size > 0 && localLen == size -> DownloadPlan.REUSE_LOCAL
        size > 0 && partLen == size -> DownloadPlan.VERIFY_PART
        size > 0 && partLen in 1 until size -> DownloadPlan.RESUME_PART
        else -> DownloadPlan.RESTART
    }

    /** 续传 Range 头；无可续传字节返回 null（整包请求）。 */
    fun resumeRangeHeader(partLen: Long, size: Long): String? =
        if (size > 0 && partLen in 1 until size) "bytes=$partLen-" else null

    /** 待安装阶段：等授权（回前台自动续装）/ 已调起安装器（回前台对账回执）。 */
    const val INSTALL_STAGE_NONE = 0
    const val INSTALL_STAGE_AWAITING_PERMISSION = 1
    const val INSTALL_STAGE_INSTALLER_LAUNCHED = 2

    enum class InstallReceipt { NONE, AWAITING_PERMISSION, INSTALLED, CANCELLED_OR_FAILED }

    /**
     * 安装回执对账（回前台/冷启动时调用）：已装上新版=INSTALLED；
     * 调起安装器后仍是旧版回到游戏=用户取消或安装失败（签名不一致/空间不足
     * 系统不回传原因，统一记 CANCELLED_OR_FAILED 并同版冷却，不静默当成功）；
     * 等授权阶段不判失败，授权后由调用方自动续装，用户不用再点一次。
     */
    fun reconcileInstallReceipt(pendingCode: Int, stage: Int,
                                current: Int = CLIENT_VERSION): InstallReceipt = when {
        pendingCode <= 0 || stage == INSTALL_STAGE_NONE -> InstallReceipt.NONE
        current >= pendingCode -> InstallReceipt.INSTALLED
        stage == INSTALL_STAGE_AWAITING_PERMISSION -> InstallReceipt.AWAITING_PERMISSION
        else -> InstallReceipt.CANCELLED_OR_FAILED
    }

    /** 远程配置（config.json）解析：公告与参数，坏配置回退默认。 */
    data class RemoteConfig(val announcement: String = "",
                            val params: Map<String, Int> = emptyMap())

    fun parseRemoteConfig(json: String): RemoteConfig {
        val announcement = strField(json, "announcement") ?: ""
        val params = mutableMapOf<String, Int>()
        val section = json.substringAfter("\"params\"", "")
        Regex("\"([a-zA-Z0-9_]+)\"\\s*:\\s*(-?\\d+)").findAll(section)
            .forEach { params[it.groupValues[1]] = it.groupValues[2].toInt() }
        return RemoteConfig(announcement, params)
    }
}
