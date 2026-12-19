package com.wanshi.game

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
 * - 回前台（ON_RESUME）立刻复查（60 秒内不重复拉），切后台数小时回来
 *   不用等满 30 分钟轮次；下载中/弹窗已开时不重复查、不覆盖进度；
 * - 安装回执对账：调起安装器后回游戏仍是旧版=取消/失败，落盘回执并同版
 *   冷却 6 小时不反复弹，本地包保留复用；授权安装未知应用后回前台自动
 *   续装，用户不用再点一次（手动去设置检查不是正常步骤）；
 * - 无网/清单拉取失败静默不打扰，回前台或下轮复查再试。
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
    var inFlight by remember { mutableStateOf(false) }
    var lastCheckMs by remember { mutableStateOf(0L) }

    fun prefs() = context.getSharedPreferences("wanshi-auto-update", 0)

    // 清单地址统一读 wanshi-hotupdate（与设置页同名）；旧值在 wanshi-save-v2
    // 时只读迁移一次，绝不清存档 prefs（存档与旧 manifestUrl 同 prefs）。
    fun manifestUrl(): String {
        val hot = context.getSharedPreferences("wanshi-hotupdate", 0)
        hot.getString("manifestUrl", null)?.takeIf { it.isNotBlank() }?.let { return it }
        val legacy = context.getSharedPreferences("wanshi-save-v2", 0)
            .getString("manifestUrl", null)?.takeIf { it.isNotBlank() }
        if (legacy != null) {
            hot.edit().putString("manifestUrl", legacy).apply()
            return legacy
        }
        return HotUpdate.DEFAULT_MANIFEST_URL
    }

    suspend fun checkOnce() {
        // inFlight 与 downloading 双门：冷启动/30 分钟轮次/回前台/手动并发
        // 只产生一次清单拉取；弹窗已开只接受更高版本，不覆盖进度与结果。
        if (downloading || inFlight) return
        inFlight = true
        lastCheckMs = System.currentTimeMillis()
        try {
            val update = withContext(Dispatchers.IO) {
                HotUpdateAndroid.fetchApkUpdate(manifestUrl().trim())
            } ?: return
            val shown = pending
            if (dialogVisible && shown != null && update.versionCode <= shown.versionCode) return
            val p = prefs()
            val prompt = HotUpdate.shouldPromptAutoUpdate(
                u = update,
                dismissedVersion = p.getInt("dismissedVersion", 0),
                snoozeUntilMs = p.getLong("snoozeUntilMs", 0L),
                snoozedVersion = p.getInt("snoozedVersion", 0),
                nowMs = System.currentTimeMillis(),
                lastPromptedVersion = p.getInt("lastPromptedVersion", 0),
                lastPromptedAtMs = p.getLong("lastPromptedAtMs", 0L)
            )
            if (prompt) {
                // 展示即落盘：点弹窗外/返回关闭、旋转重建、冷启动同版 6 小时不重弹。
                p.edit().putInt("lastPromptedVersion", update.versionCode)
                    .putLong("lastPromptedAtMs", System.currentTimeMillis()).apply()
                pending = update
                resultText = ""
                progressText = ""
                progressFraction = null
                dialogVisible = true
            }
        } finally {
            inFlight = false
        }
    }

    // 回前台对账安装回执 + 授权后自动续装。返回 true=已续装，本轮不再复查。
    suspend fun reconcileOnResume(): Boolean {
        val (update, stage) = withContext(Dispatchers.IO) {
            HotUpdateAndroid.pendingInstall(context)
        } ?: return false
        when (HotUpdate.reconcileInstallReceipt(update.versionCode, stage)) {
            HotUpdate.InstallReceipt.INSTALLED -> {
                HotUpdateAndroid.recordInstallReceipt(
                    context, update.versionCode, HotUpdate.InstallReceipt.INSTALLED)
                HotUpdateAndroid.clearPendingInstall(context)
            }
            HotUpdate.InstallReceipt.CANCELLED_OR_FAILED -> {
                HotUpdateAndroid.recordInstallReceipt(context, update.versionCode,
                    HotUpdate.InstallReceipt.CANCELLED_OR_FAILED)
                HotUpdateAndroid.clearPendingInstall(context)
                // 同版冷却 6 小时不立刻重弹；本地完整包保留，下次点装零下载复用。
                prefs().edit().putInt("snoozedVersion", update.versionCode)
                    .putLong("snoozeUntilMs",
                        System.currentTimeMillis() + HotUpdate.PROMPT_COOLDOWN_MS)
                    .apply()
            }
            HotUpdate.InstallReceipt.AWAITING_PERMISSION -> {
                val granted = android.os.Build.VERSION.SDK_INT < 26 ||
                    context.packageManager.canRequestPackageInstalls()
                if (granted && !downloading) {
                    downloading = true
                    try {
                        val result = withContext(Dispatchers.IO) {
                            HotUpdateAndroid.downloadAndInstallApk(context, update) { }
                        }
                        if (result.state != HotUpdate.State.READY) {
                            pending = update
                            resultText = result.message
                            dialogVisible = true
                        }
                    } catch (e: Exception) {
                        pending = update
                        resultText = "继续安装失败，可重试（请勿卸载游戏）"
                        dialogVisible = true
                    } finally {
                        downloading = false
                    }
                    return true
                }
            }
            HotUpdate.InstallReceipt.NONE -> Unit
        }
        return false
    }

    LaunchedEffect(Unit) {
        delay(1_000) // 冷启动 1 秒首查
        while (true) {
            // 回前台观察者已在 60 秒内查过则本轮跳过，防冷启动双拉清单。
            if (HotUpdate.shouldRecheckOnResume(lastCheckMs,
                    System.currentTimeMillis(), downloading, dialogVisible)) {
                runCatching { checkOnce() }
            }
            delay(30 * 60 * 1_000L) // 运行期间每 30 分钟后台复查
        }
    }

    // 回前台复查接线（与 MainActivity 切后台存档同一 Lifecycle 模式，无新依赖）。
    val lifecycleOwner = remember { context as? androidx.activity.ComponentActivity }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    runCatching {
                        if (!reconcileOnResume() && HotUpdate.shouldRecheckOnResume(
                                lastCheckMs, System.currentTimeMillis(),
                                downloading, dialogVisible)) {
                            checkOnce()
                        }
                    }
                }
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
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
                        append("固定签名直接覆盖安装，请勿卸载（卸载会丢存档）\n")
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
                            try {
                                val result = withContext(Dispatchers.IO) {
                                    HotUpdateAndroid.downloadAndInstallApk(context, update) { msg ->
                                        progressText = msg
                                        progressFraction = Regex("(\\d+)%").find(msg)
                                            ?.groupValues?.get(1)?.toFloatOrNull()?.div(100f)
                                    }
                                }
                                resultText = result.message
                                // 已调起安装器关弹窗等回执对账；失败留弹窗可重试，
                                // .part/本地包保留，断网杀进程下次续传不整包重下。
                                dialogVisible = result.state != HotUpdate.State.READY
                            } catch (e: Exception) {
                                // 原下载协程无 try，sha/startActivity 异常可崩整游戏。
                                resultText = "下载安装异常，可重试（已下载部分保留；请勿卸载游戏）"
                                dialogVisible = true
                            } finally {
                                downloading = false
                                progressFraction = null
                                progressText = ""
                            }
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
