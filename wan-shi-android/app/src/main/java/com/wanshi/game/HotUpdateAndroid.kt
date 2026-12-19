package com.wanshi.game

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import android.util.Base64

/**
 * H1 热更新 Android 层：HTTPS 下载 → SHA-256 校验 → 安全解包 staging →
 * 不可变版本目录 + current/previous 指针原子切换 → 失败回滚。
 * 只动 filesDir/hotupdate，绝不碰存档 prefs，不推进世界时钟。
 * 离线可用：无网络时使用最后一个完整本地版本（或内置资源）。
 */
object HotUpdateAndroid {

    data class VersionInfo(
        val contentVersion: Int = 0, val assetVersion: Int = 0,
        val previousContent: Int = 0, val updatedAtMs: Long = 0
    )

    private fun root(context: Context): File =
        File(context.filesDir, "hotupdate").apply { mkdirs() }

    private fun pointerFile(context: Context): File = File(root(context), "current.txt")
    private fun previousFile(context: Context): File = File(root(context), "previous.txt")

    fun currentDir(context: Context): File? {
        val name = pointerFile(context).takeIf { it.exists() }
            ?.readText()?.trim().orEmpty()
        if (name.isBlank()) return null
        val dir = File(root(context), name)
        return if (dir.isDirectory) dir else null
    }

    fun versionInfo(context: Context): VersionInfo {
        val dir = currentDir(context) ?: return VersionInfo()
        val meta = File(dir, "version.txt").takeIf { it.exists() }
            ?.readText()?.split("|") ?: return VersionInfo()
        return VersionInfo(
            contentVersion = meta.getOrNull(0)?.toIntOrNull() ?: 0,
            assetVersion = meta.getOrNull(1)?.toIntOrNull() ?: 0,
            previousContent = previousFile(context).takeIf { it.exists() }
                ?.readText()?.trim()?.removePrefix("v")?.toIntOrNull() ?: 0,
            updatedAtMs = meta.getOrNull(2)?.toLongOrNull() ?: 0
        )
    }

    /** 热更新资源覆盖：assets/<id>.webp/png 优先于内嵌图。 */
    fun assetFile(context: Context, assetId: String): File? {
        val dir = currentDir(context) ?: return null
        for (ext in listOf("webp", "png", "jpg")) {
            val f = File(dir, "assets/$assetId.$ext")
            if (f.isFile && f.length() > 0) return f
        }
        return null
    }

    fun remoteConfig(context: Context): HotUpdate.RemoteConfig {
        val dir = currentDir(context) ?: return HotUpdate.RemoteConfig()
        val f = File(dir, "config.json")
        if (!f.isFile) return HotUpdate.RemoteConfig()
        return runCatching { HotUpdate.parseRemoteConfig(f.readText()) }
            .getOrDefault(HotUpdate.RemoteConfig())
    }

    enum class DownloadOutcome { COMPLETE, INTERRUPTED_RESUMABLE, FAILED }

    /**
     * 可续传下载到 .part 文件（治假后台：切后台被回收/杀进程后 .part 留盘，
     * 重进带 Range 只补差量，不整包重下）。
     * - .part 已有 L 字节（0<L<size）带 Range: bytes=L-；206 追加写，
     *   200（服务端不支持 Range）截断重下，416 且 L==size 直进校验；
     * - 完成以 done==期望 size 为准（不取 contentLengthLong）；提前关流
     *   done<size 保留 .part 报 INTERRUPTED_RESUMABLE，不再靠 sha 兜底
     *   整包白下且文案误导「哈希校验失败」；done>size 删 .part 报 FAILED；
     * - 重定向后协议降级 https->http 拒绝；size<=0 时无 size 门整包下。
     */
    private fun downloadResumable(url: String, part: File, expectedSize: Long,
                                  onProgress: (Long, Long) -> Unit): DownloadOutcome {
        var existing = if (part.isFile) part.length() else 0L
        if (expectedSize > 0 && existing > expectedSize) { part.delete(); existing = 0L }
        if (expectedSize > 0 && existing == expectedSize) return DownloadOutcome.COMPLETE
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        HotUpdate.resumeRangeHeader(existing, expectedSize)?.let {
            connection.setRequestProperty("Range", it)
        }
        return try {
            val code = connection.responseCode
            if (connection.url.protocol != "https") return DownloadOutcome.FAILED
            // 206 必须核 Content-Range 起点==已有字节，错位追加会拼出坏包靠 sha 才发现。
            if (code == 206 && existing > 0) {
                val rangeStart = connection.getHeaderField("Content-Range")
                    ?.substringAfter("bytes ", "")?.substringBefore("-")?.toLongOrNull()
                if (rangeStart != existing) return DownloadOutcome.FAILED
            }
            val append = when {
                code == 206 && existing > 0 -> true
                code in 200..299 -> false
                code == 416 && expectedSize > 0 && existing == expectedSize ->
                    return DownloadOutcome.COMPLETE
                else -> return DownloadOutcome.INTERRUPTED_RESUMABLE
            }
            var done = if (append) existing else 0L
            val total = if (expectedSize > 0) expectedSize
                        else done + connection.contentLengthLong.coerceAtLeast(0L)
            connection.inputStream.use { input ->
                java.io.FileOutputStream(part, append).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        done += read
                        onProgress(done, total)
                        if (expectedSize > 0 && done > expectedSize) {
                            out.close(); part.delete()
                            return DownloadOutcome.FAILED
                        }
                    }
                }
            }
            when {
                expectedSize <= 0 -> DownloadOutcome.COMPLETE
                done == expectedSize -> DownloadOutcome.COMPLETE
                else -> DownloadOutcome.INTERRUPTED_RESUMABLE
            }
        } catch (e: Exception) {
            // 断网/读超时：.part 已写部分留盘，下次续传。
            DownloadOutcome.INTERRUPTED_RESUMABLE
        } finally {
            connection.disconnect()
        }
    }

    /** 清单地址加时间戳防 raw CDN 缓存：新版上线立刻能查到，不吃旧清单。 */
    private fun cacheBusted(url: String): String =
        url + (if (url.contains("?")) "&" else "?") + "ts=" + System.currentTimeMillis()

    fun fetchManifest(manifestUrl: String): HotUpdate.Manifest? {
        if (!manifestUrl.startsWith("https://")) return null
        val connection = URL(cacheBusted(manifestUrl)).openConnection() as HttpURLConnection
        connection.setRequestProperty("Cache-Control", "no-cache")
        connection.setRequestProperty("Pragma", "no-cache")
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        return try {
            if (connection.responseCode !in 200..299) null
            else {
                val text = connection.inputStream.bufferedReader().readText()
                val manifest = HotUpdate.parseManifest(text)
                // 验签接线：公钥已配置，签名不符/缺失一律拒绝（自动路径静默）。
                if (manifest == null ||
                    verifyManifestSignature(text, HotUpdate.signatureValue(text)) != true) null
                else manifest
            }
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /** 清单签名校验（ECDSA P-256）。公钥未配置返回 null=未配置。 */
    fun verifyManifestSignature(manifestJson: String,
                                manifest: HotUpdate.Manifest): Boolean? =
        verifyManifestSignature(manifestJson, manifest.signatureValue)

    /**
     * 验签本体（apk 整包路径 packages 为空、无 Manifest 对象时也走这里）。
     * 规范化与发布侧 make_manifest.py 逐字对齐：签名时 signature.value 为空串
     * 的 json.dumps(indent=2) 文本；故只把 signature 段内的 value 还原为空串，
     * 不全局替换（release_notes 里出现 "value" 字样不得误伤）。
     * 落仓门禁：先对线上 manifest 原文跑 verify_manifest.py 验过再接线，
     * 验不过停队列查发布侧重签，禁止为上线临时关验签。
     */
    fun verifyManifestSignature(manifestJson: String,
                                signatureValue: String): Boolean? {
        if (HotUpdate.RELEASE_PUBLIC_KEY_B64.isBlank()) return null
        if (signatureValue.isBlank()) return false
        return runCatching {
            val keyBytes = Base64.decode(
                HotUpdate.RELEASE_PUBLIC_KEY_B64, Base64.DEFAULT)
            val publicKey = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(keyBytes))
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            val sigStart = manifestJson.lastIndexOf("\"signature\"")
            if (sigStart < 0) return@runCatching false
            val canonical = manifestJson.substring(0, sigStart) +
                manifestJson.substring(sigStart).replaceFirst(
                    Regex("\"value\"\\s*:\\s*\"[^\"]*\""), "\"value\": \"\"")
            verifier.update(canonical.toByteArray(Charsets.UTF_8))
            verifier.verify(Base64.decode(signatureValue, Base64.DEFAULT))
        }.getOrDefault(false)
    }

    data class UpdateResult(val state: HotUpdate.State, val message: String)

    /**
     * 执行更新：下载全部必需包 → 哈希校验 → 解包 staging →
     * 原子切换 current 指针（旧版记 previous 可回滚）。
     * 任一步失败不切换，旧版本继续可用，存档不受影响。
     */
    fun performUpdate(context: Context, manifest: HotUpdate.Manifest,
                      onProgress: (String) -> Unit): UpdateResult {
        val current = versionInfo(context)
        HotUpdate.incompatibility(manifest, current.contentVersion)?.let {
            return UpdateResult(HotUpdate.State.INCOMPATIBLE, it)
        }
        val versionName = "v" + manifest.contentVersion
        val staging = File(root(context), "staging-$versionName")
        val target = File(root(context), versionName)
        staging.deleteRecursively()
        staging.mkdirs()
        // .part 放 staging 外的 downloads/：staging 每次 deleteRecursively
        // 不得把续传进度一起删掉（整类同治，不只修 APK 整包一条路）。
        val downloadsDir = File(root(context), "downloads").apply { mkdirs() }
        for (pkg in manifest.packages.filter { it.required }) {
            onProgress("下载 " + pkg.id + " …")
            val zip = File(staging, pkg.id + ".zip")
            val part = File(downloadsDir,
                pkg.id + "-v" + manifest.contentVersion + ".zip.part")
            val outcome = downloadResumable(pkg.url, part, pkg.size) { done, total ->
                if (total > 0) onProgress(
                    "下载 " + pkg.id + " " + (done * 100 / total) + "%")
            }
            if (outcome != DownloadOutcome.COMPLETE) {
                staging.deleteRecursively()
                return UpdateResult(HotUpdate.State.NETWORK_ERROR,
                    "下载中断：" + pkg.id + "，已下载部分保留可续传，旧版本继续可用")
            }
            if (!part.renameTo(zip)) { part.copyTo(zip, overwrite = true); part.delete() }
            onProgress("校验 " + pkg.id + " …")
            if (pkg.size > 0 && zip.length() != pkg.size ||
                HotUpdate.sha256Hex(zip) != pkg.sha256) {
                zip.delete(); part.delete()
                staging.deleteRecursively()
                return UpdateResult(HotUpdate.State.HASH_ERROR,
                    "哈希校验失败：" + pkg.id + "，已拒绝安装")
            }
            val unpacked = File(staging, "unpacked")
            val count = HotUpdate.unzipSafely(zip, unpacked)
            zip.delete()
            if (count <= 0) {
                staging.deleteRecursively()
                return UpdateResult(HotUpdate.State.INSTALL_ERROR,
                    "内容包不安全或损坏：" + pkg.id + "，已拒绝安装")
            }
            // 合并到 staging 根（多包同目录）。
            unpacked.listFiles()?.forEach { child ->
                child.copyRecursively(File(staging, child.name), overwrite = true)
            }
            unpacked.deleteRecursively()
        }
        File(staging, "version.txt").writeText(
            manifest.contentVersion.toString() + "|" +
                manifest.assetVersion + "|" + System.currentTimeMillis())
        // 原子激活：staging 改名不可变版本目录，再切换指针。
        target.deleteRecursively()
        if (!staging.renameTo(target)) {
            staging.deleteRecursively()
            return UpdateResult(HotUpdate.State.INSTALL_ERROR, "激活失败，旧版本继续可用")
        }
        val oldPointer = pointerFile(context).takeIf { it.exists() }
            ?.readText()?.trim().orEmpty()
        if (oldPointer.isNotBlank() && oldPointer != versionName) {
            previousFile(context).writeText(oldPointer)
        }
        val tmpPointer = File(root(context), "current.tmp")
        tmpPointer.writeText(versionName)
        if (!tmpPointer.renameTo(pointerFile(context))) {
            return UpdateResult(HotUpdate.State.INSTALL_ERROR,
                "激活失败（指针切换），旧版本继续可用")
        }
        return UpdateResult(HotUpdate.State.READY,
            "内容已更新至 v" + manifest.contentVersion +
                if (manifest.releaseNotes.isNotEmpty())
                    "：" + manifest.releaseNotes.joinToString("；") else "")
    }

    /** 回滚到上一可用版本；无上一版返回说明。存档不回滚。 */
    fun rollback(context: Context): UpdateResult {
        val previous = previousFile(context).takeIf { it.exists() }
            ?.readText()?.trim().orEmpty()
        if (previous.isBlank() || !File(root(context), previous).isDirectory) {
            return UpdateResult(HotUpdate.State.ROLLBACK, "没有可回滚的上一版本")
        }
        val current = pointerFile(context).takeIf { it.exists() }
            ?.readText()?.trim().orEmpty()
        val tmpPointer = File(root(context), "current.tmp")
        tmpPointer.writeText(previous)
        if (!tmpPointer.renameTo(pointerFile(context))) {
            return UpdateResult(HotUpdate.State.INSTALL_ERROR, "回滚失败，当前版本继续可用")
        }
        previousFile(context).writeText(current)
        return UpdateResult(HotUpdate.State.ROLLBACK,
            "已回滚到内容版本 " + previous + "（存档进度不受影响）")
    }

    fun fetchApkUpdate(manifestUrl: String): HotUpdate.ApkUpdate? {
        if (!manifestUrl.startsWith("https://")) return null
        val c = URL(cacheBusted(manifestUrl)).openConnection() as HttpURLConnection
        c.setRequestProperty("Cache-Control", "no-cache")
        c.setRequestProperty("Pragma", "no-cache")
        c.connectTimeout = 15_000; c.readTimeout = 15_000
        return try {
            if (c.responseCode !in 200..299) null
            else {
                val text = c.inputStream.bufferedReader().readText()
                // 验签接线（原 verifyManifestSignature 零调用）：sha 与 url 同在
                // manifest 内只防截断不防篡改；签名不符/缺失静默不弹不下载。
                if (verifyManifestSignature(text, HotUpdate.signatureValue(text)) != true) null
                else HotUpdate.parseApkUpdate(text)
            }
        } catch (e: Exception) { null } finally { c.disconnect() }
    }

    // 自动检测与设置页手动共用同一把锁：防并发写同一 wanshi-<code>.apk 互相截断。
    private val updateLock = Any()

    private fun updatePrefs(context: Context) =
        context.getSharedPreferences("wanshi-auto-update", 0)

    /** 待安装记录落盘（进程被杀/授权返回后仍可续装与对账回执）。 */
    fun markPendingInstall(context: Context, update: HotUpdate.ApkUpdate, stage: Int) {
        updatePrefs(context).edit()
            .putInt("pendingInstallCode", update.versionCode)
            .putString("pendingInstallName", update.versionName)
            .putString("pendingInstallUrl", update.url)
            .putString("pendingInstallSha", update.sha256)
            .putLong("pendingInstallSize", update.size)
            .putInt("pendingInstallStage", stage)
            .putLong("pendingInstallAtMs", System.currentTimeMillis())
            .apply()
    }

    fun pendingInstall(context: Context): Pair<HotUpdate.ApkUpdate, Int>? {
        val p = updatePrefs(context)
        val code = p.getInt("pendingInstallCode", 0)
        val stage = p.getInt("pendingInstallStage", HotUpdate.INSTALL_STAGE_NONE)
        if (code <= 0 || stage == HotUpdate.INSTALL_STAGE_NONE) return null
        val url = p.getString("pendingInstallUrl", "") ?: ""
        val sha = p.getString("pendingInstallSha", "") ?: ""
        if (!HotUpdate.isHttpsUrlWithHost(url) || !HotUpdate.isSha256Hex(sha)) return null
        return HotUpdate.ApkUpdate(code, p.getString("pendingInstallName", "") ?: "",
            url, sha, p.getLong("pendingInstallSize", 0L)) to stage
    }

    fun clearPendingInstall(context: Context) {
        updatePrefs(context).edit()
            .remove("pendingInstallCode").remove("pendingInstallName")
            .remove("pendingInstallUrl").remove("pendingInstallSha")
            .remove("pendingInstallSize").remove("pendingInstallStage")
            .remove("pendingInstallAtMs").apply()
    }

    /** 安装回执落盘：INSTALLED / CANCELLED_OR_FAILED + 版本 + 时间，可查可报。 */
    fun recordInstallReceipt(context: Context, code: Int,
                             receipt: HotUpdate.InstallReceipt) {
        updatePrefs(context).edit()
            .putInt("lastInstallReceiptCode", code)
            .putString("lastInstallReceipt", receipt.name)
            .putLong("lastInstallReceiptAtMs", System.currentTimeMillis())
            .apply()
    }

    /**
     * 下载APK→size+SHA256全量校验→调系统安装器。需用户授予安装未知应用权限，
     * 授权后回前台由 AutoUpdateHost 自动续装，不要求用户再点一次。
     * 本地完整包复用、.part 断点续传、空间门、旧包清理、异常全捕获不崩。
     * 全流程不碰存档 prefs、不清任何 prefs；覆盖安装保留存档，文案禁卸载建议。
     */
    fun downloadAndInstallApk(context: Context, update: HotUpdate.ApkUpdate, onProgress: (String) -> Unit): UpdateResult =
        synchronized(updateLock) { downloadAndInstallLocked(context, update, onProgress) }

    private fun downloadAndInstallLocked(context: Context, update: HotUpdate.ApkUpdate,
                                         onProgress: (String) -> Unit): UpdateResult {
        if (!HotUpdate.apkUpdateAvailable(update)) {
            clearPendingInstall(context)
            return UpdateResult(HotUpdate.State.INCOMPATIBLE, "已是最新安装包版本")
        }
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "apk-update").apply { mkdirs() }
        val apk = File(dir, "wanshi-" + update.versionCode + ".apk")
        val part = File(dir, "wanshi-" + update.versionCode + ".apk.part")
        // 旧版残包清理（不删当前目标与更高版本待装包）。
        dir.listFiles()?.forEach { f ->
            val code = Regex("wanshi-(\\d+)\\.apk(\\.part)?").matchEntire(f.name)
                ?.groupValues?.get(1)?.toIntOrNull()
            if (code != null && code < update.versionCode) f.delete()
        }
        val plan = HotUpdate.planDownload(
            if (apk.isFile) apk.length() else 0L,
            if (part.isFile) part.length() else 0L, update.size)
        val reusable = plan == HotUpdate.DownloadPlan.REUSE_LOCAL &&
            runCatching { HotUpdate.sha256Hex(apk) == update.sha256 }.getOrDefault(false)
        if (!reusable) {
            if (plan == HotUpdate.DownloadPlan.REUSE_LOCAL) apk.delete() // 长度对哈希错=坏包
            val remaining = (update.size - (if (part.isFile) part.length() else 0L))
                .coerceAtLeast(0L)
            if (dir.usableSpace < remaining * 6 / 5) {
                return UpdateResult(HotUpdate.State.DISK_FULL,
                    "存储空间不足，清理后再试（请勿卸载游戏，卸载会丢存档）")
            }
            when (downloadResumable(update.url, part, update.size) { d, t ->
                if (t > 0) onProgress("下载安装包 " + (d * 100 / t) + "%")
            }) {
                DownloadOutcome.COMPLETE -> Unit
                DownloadOutcome.INTERRUPTED_RESUMABLE -> return UpdateResult(
                    HotUpdate.State.NETWORK_ERROR,
                    "下载中断，已下载部分保留，下次自动续传不用整包重下")
                DownloadOutcome.FAILED -> return UpdateResult(
                    HotUpdate.State.NETWORK_ERROR, "安装包下载失败，可重试")
            }
            apk.delete()
            if (!part.renameTo(apk)) { part.copyTo(apk, overwrite = true); part.delete() }
            // size 先于 sha：截断与坏包文案分开，用户分得清网断还是包坏。
            if (apk.length() != update.size) {
                return UpdateResult(HotUpdate.State.NETWORK_ERROR,
                    "下载未完整（" + apk.length() + "/" + update.size + "），可续传重试")
            }
            val hashOk = runCatching { HotUpdate.sha256Hex(apk) == update.sha256 }
                .getOrDefault(false)
            if (!hashOk) {
                apk.delete(); part.delete()
                return UpdateResult(HotUpdate.State.HASH_ERROR,
                    "安装包哈希校验失败，已拒绝安装（请勿卸载游戏）")
            }
        }
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            markPendingInstall(context, update, HotUpdate.INSTALL_STAGE_AWAITING_PERMISSION)
            val opened = runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            return UpdateResult(HotUpdate.State.INSTALL_ERROR,
                if (opened) "请允许《万世》安装更新，授权后回游戏会自动继续安装，不用再点"
                else "无法打开安装授权页，请稍后重试（请勿卸载游戏）")
        }
        markPendingInstall(context, update, HotUpdate.INSTALL_STAGE_INSTALLER_LAUNCHED)
        val launched = runCatching {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
        if (launched.isFailure) {
            return UpdateResult(HotUpdate.State.INSTALL_ERROR,
                "调起系统安装器失败，可重试（本地安装包已保留，不用重下；请勿卸载游戏）")
        }
        return UpdateResult(HotUpdate.State.READY,
            "已调起系统安装器：固定签名直接覆盖安装，请勿卸载（卸载会丢存档）")
    }
    fun summary(context: Context): String {
        val info = versionInfo(context)
        return "客户端 v" + HotUpdate.CLIENT_VERSION +
            " · 内容 v" + info.contentVersion +
            " · 美术 v" + info.assetVersion +
            if (info.previousContent > 0)
                " · 可回滚 v" + info.previousContent else ""
    }
}
