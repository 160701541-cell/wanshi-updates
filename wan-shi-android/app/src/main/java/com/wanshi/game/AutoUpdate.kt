package com.wanshi.game

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 自动检测后台热更新（用户 2026-12-17 拍板：不该手动点检查更新）。
 *
 * 行为：
 * - 启动后约 1 秒自动拉清单（防缓存，见 HotUpdateAndroid.fetchApkUpdate）；
 * - 有新版且未被跳过/未在稍后冷却内 → 弹窗：新版本号、大小、更新说明；
 * - 点「立即下载安装」→ 后台下载（进度条），SHA-256 校验后调系统安装器；
 *   下载中可点「后台下载」关弹窗，下载继续，完成自动弹安装器；
 * - 「稍后再说」6 小时内不再弹同一版本；「跳过此版本」永不再弹该版本，
 *   下一版本照常弹；
 * - 应用运行期间每 30 分钟后台复查一次，新版上线不用重启也能收到；
 * - 无网/清单拉取失败静默不打扰，下轮复查再试；设置里手动检查保留。
 */
@Composable
fun AutoUpdateHost() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<HotUpdate.ApkUpdate?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var progressFraction by remember { mutableStateOf<Float?>(null) }
    var resultText by remember { mutableStateOf("") }
    var dialogVisible by remember { mutableStateOf(false) }

    fun prefs() = context.getSharedPreferences("wanshi-auto-update", 0)

    suspend fun checkOnce() {
        if (downloading) return
        val manifestUrl = context.getSharedPreferences("wanshi-save-v2", 0)
            .getString("manifestUrl", HotUpdate.DEFAULT_MANIFEST_URL)
            ?: HotUpdate.DEFAULT_MANIFEST_URL
        val update = withContext(Dispatchers.IO) {
            HotUpdateAndroid.fetchApkUpdate(manifestUrl.trim())
        } ?: return
        val p = prefs()
        val prompt = HotUpdate.shouldPromptAutoUpdate(
            u = update,
            dismissedVersion = p.getInt("dismissedVersion", 0),
            snoozeUntilMs = p.getLong("snoozeUntilMs", 0L),
            snoozedVersion = p.getInt("snoozedVersion", 0),
            nowMs = System.currentTimeMillis()
        )
        if (prompt) {
            pending = update
            resultText = ""
            progressText = ""
            progressFraction = null
            dialogVisible = true
        }
    }

    LaunchedEffect(Unit) {
        delay(1_000)
        while (true) {
            runCatching { checkOnce() }
            delay(30 * 60 * 1_000L) // 运行期间每 30 分钟后台复查
        }
    }

    val update = pending
    if (dialogVisible && update != null) {
        val sizeMb = if (update.size > 0) "%.1f MB".format(update.size / 1024.0 / 1024.0) else "未知大小"
        AlertDialog(
            onDismissRequest = {
                if (!downloading) dialogVisible = false
            },
            title = { Text("发现新版本 v${update.versionName.ifBlank { update.versionCode.toString() }}") },
            text = {
                Text(
                    buildString {
                        append("当前 v${HotUpdate.CLIENT_VERSION} → 新版 ${update.versionCode}（$sizeMb）\n")
                        if (update.notes.isNotEmpty()) {
                            append("\n更新内容：\n")
                            update.notes.forEach { append("· $it\n") }
                        }
                        if (progressText.isNotBlank()) append("\n$progressText")
                        if (resultText.isNotBlank()) append("\n$resultText")
                    }
                )
                progressFraction?.let { LinearProgressIndicator(progress = { it }) }
            },
            confirmButton = {
                if (downloading) {
                    TextButton(onClick = { dialogVisible = false }) { Text("后台下载") }
                } else {
                    TextButton(onClick = {
                        downloading = true
                        resultText = ""
                        progressText = "开始下载…"
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                HotUpdateAndroid.downloadAndInstallApk(context, update) { msg ->
                                    progressText = msg
                                    progressFraction = Regex("(\\d+)%").find(msg)
                                        ?.groupValues?.get(1)?.toFloatOrNull()?.div(100f)
                                }
                            }
                            downloading = false
                            progressFraction = null
                            progressText = ""
                            resultText = result.message
                            // 成功已调起系统安装器；失败留弹窗可重试。
                            if (result.state == HotUpdate.State.READY) dialogVisible = false
                            else dialogVisible = true
                        }
                    }) { Text("立即下载安装") }
                }
            },
            dismissButton = {
                if (!downloading) {
                    TextButton(onClick = {
                        prefs().edit()
                            .putInt("snoozedVersion", update.versionCode)
                            .putLong("snoozeUntilMs", System.currentTimeMillis() + 6 * 60 * 60 * 1_000L)
                            .apply()
                        dialogVisible = false
                    }) { Text("稍后再说") }
                    TextButton(onClick = {
                        prefs().edit().putInt("dismissedVersion", update.versionCode).apply()
                        dialogVisible = false
                    }) { Text("跳过此版本") }
                }
            }
        )
    }
}
