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

    private fun download(url: String, target: File,
                         onProgress: (Long, Long) -> Unit): Boolean {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        return try {
            if (connection.responseCode !in 200..299) return false
            val total = connection.contentLengthLong
            var done = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        done += read
                        onProgress(done, total)
                    }
                }
            }
            true
        } catch (e: Exception) {
            false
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
            else HotUpdate.parseManifest(
                connection.inputStream.bufferedReader().readText())
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /** 清单签名校验（ECDSA P-256）。公钥未配置返回 null=未配置。 */
    fun verifyManifestSignature(manifestJson: String,
                                manifest: HotUpdate.Manifest): Boolean? {
        if (HotUpdate.RELEASE_PUBLIC_KEY_B64.isBlank()) return null
        if (manifest.signatureValue.isBlank()) return false
        return runCatching {
            val keyBytes = Base64.decode(
                HotUpdate.RELEASE_PUBLIC_KEY_B64, Base64.DEFAULT)
            val publicKey = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(keyBytes))
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            // 签名覆盖排除 signature.value 后的规范化清单文本。
            val canonical = manifestJson.replace(
                Regex("\"value\"\\s*:\\s*\"[^\"]*\""), "\"value\": \"\"")
            verifier.update(canonical.toByteArray(Charsets.UTF_8))
            verifier.verify(Base64.decode(manifest.signatureValue, Base64.DEFAULT))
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
        for (pkg in manifest.packages.filter { it.required }) {
            onProgress("下载 " + pkg.id + " …")
            val zip = File(staging, pkg.id + ".zip")
            if (!download(pkg.url, zip) { done, total ->
                    if (total > 0) onProgress(
                        "下载 " + pkg.id + " " + (done * 100 / total) + "%")
                }) {
                staging.deleteRecursively()
                return UpdateResult(HotUpdate.State.NETWORK_ERROR,
                    "下载失败：" + pkg.id + "，旧版本继续可用，可重试")
            }
            onProgress("校验 " + pkg.id + " …")
            if (HotUpdate.sha256Hex(zip) != pkg.sha256) {
                staging.deleteRecursively()
                return UpdateResult(HotUpdate.State.HASH_ERROR,
                    "哈希校验失败：" + pkg.id + "，已拒绝安装")
            }
            val unpacked = File(staging, "unpacked")
            val count = HotUpdate.unzipSafely(zip, unpacked)
            zip.delete()
            if (count < 0) {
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
        tmpPointer.renameTo(pointerFile(context))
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
        val current = pointerFile(context).readText().trim()
        val tmpPointer = File(root(context), "current.tmp")
        tmpPointer.writeText(previous)
        tmpPointer.renameTo(pointerFile(context))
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
        return try { if (c.responseCode !in 200..299) null else HotUpdate.parseApkUpdate(c.inputStream.bufferedReader().readText()) }
        catch (e: Exception) { null } finally { c.disconnect() }
    }
    /** 下载APK→SHA256校验→调系统安装器。需用户授予安装未知应用权限。 */
    fun downloadAndInstallApk(context: Context, update: HotUpdate.ApkUpdate, onProgress: (String) -> Unit): UpdateResult {
        if (!HotUpdate.apkUpdateAvailable(update)) return UpdateResult(HotUpdate.State.INCOMPATIBLE, "已是最新安装包版本")
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return UpdateResult(HotUpdate.State.INSTALL_ERROR, "请先允许《万世》安装更新，再点一次")
        }
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "apk-update").apply { mkdirs() }
        val apk = File(dir, "wanshi-" + update.versionCode + ".apk")
        if (!download(update.url, apk) { d, t -> if (t > 0) onProgress("下载安装包 " + (d * 100 / t) + "%") })
            return UpdateResult(HotUpdate.State.NETWORK_ERROR, "安装包下载失败，可重试")
        if (HotUpdate.sha256Hex(apk) != update.sha256) { apk.delete(); return UpdateResult(HotUpdate.State.HASH_ERROR, "安装包哈希校验失败，已拒绝安装") }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return UpdateResult(HotUpdate.State.READY, "安装包已校验，请在系统安装器确认升级")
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
