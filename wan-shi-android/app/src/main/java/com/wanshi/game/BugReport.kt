package com.wanshi.game

import android.content.ClipData
import android.content.ClipboardManager
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
* 一键反馈 bug 码（用户 2026-12-17 拍板）：类似 404 但更精确。
* 手机上点「反馈」即生成错误码并一键复制，用户粘贴发仓库即可定位。
*
* 错误码格式：WS-<类别>-<哈希8位>，例如 WS-CRASH-3F9A1C2E
* 类别：CRASH 崩溃 / UI 界面 / CTRL 操作 / PERF 卡顿 / SAVE 存档 / NET 网络 / MISC 其他
* 哈希由崩溃堆栈（或画面状态）SHA-256 前 8 位生成，同类问题同码便于归并查重。
* 完整报告含版本/机型/系统/时间/画面状态/堆栈，复制全文发 Issue 定位。
*/
object BugReport {
enum class Category(val label: String) {
CRASH("崩溃"), UI("界面"), CTRL("操作"), PERF("卡顿"),
SAVE("存档"), NET("网络"), MISC("其他")
}

data class Snapshot(
val versionName: String,
val versionCode: Int,
val device: String,
val android: String,
val timeIso: String,
val screenState: String,
val lastCrash: String?
)

/** 纯函数：由类别与指纹文本生成精确错误码（同指纹同码）。 */
fun code(category: Category, fingerprint: String): String {
val digest = MessageDigest.getInstance("SHA-256")
.digest(fingerprint.toByteArray(Charsets.UTF_8))
val hash = digest.take(4).joinToString("") { "%02X".format(it)}
return "WS-${category.name}-$hash"
}

/** 纯函数：组装可粘贴到仓库 Issue 的完整反馈文本。 */
fun render(category: Category, snap: Snapshot): String {
val fingerprint = snap.lastCrash?.takeIf { it.isNotBlank()}?: snap.screenState
val bugCode = code(category, fingerprint)
return buildString {
appendLine("$bugCode（${category.label}）")
appendLine("版本: v${snap.versionName} (code ${snap.versionCode})")
appendLine("机型: ${snap.device}")
appendLine("系统: Android ${snap.android}")
appendLine("时间: ${snap.timeIso}")
appendLine("画面状态: ${snap.screenState}")
if (!snap.lastCrash.isNullOrBlank()) {
appendLine("最近崩溃堆栈:")
appendLine(snap.lastCrash.take(3000))
}
append("复现步骤: （请补一句点哪/做什么时出现）")
}
}

private const val PREFS = "wanshi-bugreport"
private const val KEY_CRASH = "last_crash"
private const val KEY_CRASH_TS = "last_crash_ts"
private const val KEY_SEEN_EXIT_TS = "seen_exit_ts"

/**
* 安装崩溃捕获：崩溃时先把堆栈落盘，再交给系统默认处理（不吞崩溃）。
* 下次进游戏点「反馈」即可带上堆栈生成 WS-CRASH 码。
*/
fun installCrashCapture(context: Context) {
val appContext = context.applicationContext
val previous = Thread.getDefaultUncaughtExceptionHandler()
Thread.setDefaultUncaughtExceptionHandler { thread, error ->
runCatching {
val stack = error.stackTraceToString()
appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
.edit().putString(KEY_CRASH, "thread=${thread.name}\n$stack")
.putLong(KEY_CRASH_TS, System.currentTimeMillis()).commit()
}
previous?.uncaughtException(thread, error)
}
}

fun lastCrash(context: Context): String? =
context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CRASH, null)

/** 生成报告、复制到剪贴板，返回错误码供界面提示。 */
fun copyToClipboard(context: Context, screenState: String): String {
val pkg = runCatching {
context.packageManager.getPackageInfo(context.packageName, 0)
}.getOrNull()
val crash = lastCrash(context)
val category = if (!crash.isNullOrBlank()) Category.CRASH else Category.MISC
val snap = Snapshot(
versionName = pkg?.versionName?: "unknown",
versionCode = pkg?.longVersionCode?.toInt()?: 0,
device = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
android = "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
timeIso = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date()),
screenState = screenState,
lastCrash = crash
)
val text = render(category, snap)
val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
clipboard.setPrimaryClip(ClipData.newPlainText("万世bug反馈", text))
return code(category, crash?.takeIf { it.isNotBlank()}?: screenState)
}

/** 纯函数：ApplicationExitInfo reason 是否属闪退类（值与 Android 常量一致，单测可验）。 */
fun isAbnormalExit(reason: Int): Boolean = reason in setOf(2, 3, 4, 5, 6, 7, 9)
fun exitReasonLabel(reason: Int): String = when (reason) {
2 -> "被信号杀死(native闪退)"; 3 -> "低内存被杀"; 4 -> "Java崩溃"
5 -> "Native崩溃"; 6 -> "ANR无响应"; 7 -> "初始化失败"; 9 -> "资源超限被杀"
else -> "其他退出($reason)"
}

/** 上次异常退出报告：Java堆栈优先，其次系统退出记录（native/ANR/OOM，Java捕获抓不到的）。 */
data class PendingCrash(val code: String, val text: String, val exitTs: Long)

fun pendingCrash(context: Context): PendingCrash? {
val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
val seenTs = prefs.getLong(KEY_SEEN_EXIT_TS, 0L)
val crash = lastCrash(context)
val crashTs = prefs.getLong(KEY_CRASH_TS, 0L)
var exitDetail: String? = null
var exitTs = 0L
if (Build.VERSION.SDK_INT >= 30) {
runCatching {
val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
val info = am.getHistoricalProcessExitReasons(context.packageName, 0, 8)
.firstOrNull { isAbnormalExit(it.reason) }
if (info != null) {
exitTs = info.timestamp
val trace = runCatching {
info.traceInputStream?.bufferedReader()?.use { it.readText().take(3000) }
}.getOrNull()
exitDetail = "系统退出记录: ${exitReasonLabel(info.reason)} status=${info.status} " +
"pss=${info.pss}KB rss=${info.rss}KB 描述=${info.description ?: ""}" +
(if (!trace.isNullOrBlank()) "\n$trace" else "")
}
}
}
val detail = when {
!crash.isNullOrBlank() && crashTs > seenTs -> crash + (exitDetail?.let { "\n$it" } ?: "")
exitDetail != null && exitTs > seenTs -> exitDetail
else -> return null
}
val ts = maxOf(crashTs, exitTs)
val pkg = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
val snap = Snapshot(
versionName = pkg?.versionName ?: "unknown",
versionCode = pkg?.longVersionCode?.toInt() ?: 0,
device = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
android = "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
timeIso = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(ts)),
screenState = "上次异常退出(闪退核实)",
lastCrash = detail)
return PendingCrash(code(Category.CRASH, detail), render(Category.CRASH, snap), ts)
}

/** 标记已看（关闭/复制后不再重复弹窗），堆栈保留供「反馈」按钮带出。 */
fun markCrashSeen(context: Context, exitTs: Long) {
context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
.putLong(KEY_SEEN_EXIT_TS, maxOf(exitTs, System.currentTimeMillis())).commit()
}

/** 一键复制闪退报告全文，返回 bug 码。 */
fun copyPendingCrash(context: Context, pending: PendingCrash): String {
val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
clipboard.setPrimaryClip(ClipData.newPlainText("万世闪退反馈", pending.text))
markCrashSeen(context, pending.exitTs)
return pending.code
}
}
