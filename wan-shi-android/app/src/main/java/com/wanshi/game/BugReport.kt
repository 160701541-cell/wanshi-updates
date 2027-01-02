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
CRASH("崩溃"), RENDER("场景消失"), UI("界面"), CTRL("操作"), PERF("卡顿"),
SAVE("存档"), NET("网络"), MISC("其他")
}

data class Snapshot(
val versionName: String,
val versionCode: Int,
val device: String,
val android: String,
val timeIso: String,
val screenState: String,
val lastCrash: String?,
val renderDiag: String? = null,
val crashVersion: String? = null,
val breadcrumbs: String? = null
)

/** 纯函数：由类别与指纹文本生成精确错误码（同指纹同码）。 */
fun code(category: Category, fingerprint: String): String {
val digest = MessageDigest.getInstance("SHA-256")
.digest(normalizeFingerprint(fingerprint).toByteArray(Charsets.UTF_8))
val hash = digest.take(4).joinToString("") { "%02X".format(it)}
return "WS-${category.name}-$hash"
}

/**
 * 纯函数: 指纹归一化, 同根因同码。
 * 旧版把 pss/rss/status/线程名/行号全算进哈希, 同一闪退每次内存数不同
 * 就换一个码, 归并查重失效。归一化只抹易变数字与线程名, 保留异常类/
 * 退出原因/堆栈方法名等定位信息。
 */
fun normalizeFingerprint(raw: String): String = raw
    .replace(Regex("pss=\\d+KB"), "pss=#KB")
    .replace(Regex("rss=\\d+KB"), "rss=#KB")
    .replace(Regex("status=-?\\d+"), "status=#")
    .replace(Regex("thread=[^\\n]+"), "thread=#")
    .replace(Regex("\\(\\w+\\.(kt|java|cpp|cc|c|h):\\d+\\)"), "(#)")
    .replace(Regex("0x[0-9a-fA-F]+"), "0x#")
    .replace(Regex("\\b(pid|tid|uid)=\\d+"), "$1=#")
    .replace(Regex("\\bBuildId: [0-9a-fA-F]+"), "BuildId: #")
    .replace(Regex("\\+\\d+\\b"), "+#")
    .replace(Regex("\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}"), "#time")
    .trim()

/** 纯函数: 闪退分类定位, 报告首行先给类别, 不靠人肉读堆栈猜。 */
fun classifyCrash(detail: String?): String {
    if (detail.isNullOrBlank()) return "UNKNOWN(无堆栈)"
    val d = detail
    return when {
        d.contains("ANR") || d.contains("无响应") -> "ANR(主线程阻塞)"
        d.contains("OutOfMemoryError") || d.contains("低内存") -> "OOM(内存不足)"
        d.contains("资源超限") -> "RESOURCE(资源超限被杀)"
        d.contains("Native崩溃") || d.contains("native崩溃") || d.contains("signal ") || d.contains("SIGSEGV") ||
            d.contains("SIGABRT") || d.contains("backtrace:") -> "NATIVE(native层崩溃)"
        d.contains("初始化失败") -> "INIT(启动初始化失败)"
        d.contains("被信号杀死") -> "SIGNAL(被信号杀死)"
        d.contains("Java崩溃") || d.contains("Exception") || d.contains("Error") -> "JAVA(Java/Kotlin异常)"
        else -> "UNKNOWN(未分类)"
    }
}

/**
 * 纯函数: trace 摘要提取。ANR/native trace 可达 MB 级, 只截头部 3000 字
 * 往往只剩进程头信息, 主线程栈在后面被截掉 = 有日志也定位不了。
 * 优先抽 signal/abort/backtrace/main 线程段, 再补头部, 总长有界。
 */
fun extractTraceDigest(trace: String, maxChars: Int = 3000): String {
    if (trace.length <= maxChars) return trace
    val lines = trace.lines()
    val keep = linkedSetOf<Int>()
    val keys = listOf("signal ", "SIGSEGV", "SIGABRT", "Abort message", "backtrace:",
        "\"main\"", "at com.wanshi", "native: #", "Cmdline:", "pid:")
    lines.forEachIndexed { i, line ->
        if (keys.any { line.contains(it) }) {
            for (j in maxOf(0, i - 1)..minOf(lines.lastIndex, i + 12)) keep.add(j)
        }
    }
    val picked = keep.sorted().joinToString("\n") { lines[it] }
    val head = trace.take(600)
    val merged = if (picked.isBlank()) head + "\n...(trace截断)..." + trace.takeLast(maxChars - 700)
        else head + "\n...(关键段提取)...\n" + picked
    return if (merged.length <= maxChars) merged else merged.take(maxChars)
}

/** 纯函数: 面包屑环形追加, 只留最近 max 条, 每条截断防 prefs 膨胀。 */
fun appendBreadcrumb(existing: String?, event: String, max: Int = 20): String {
    val clean = event.replace("\n", " ").take(160)
    val items = (existing?.lines()?.filter { it.isNotBlank() } ?: emptyList()) + clean
    return items.takeLast(max).joinToString("\n")
}

/** 纯函数: 有未看崩溃时保留崩溃时版本, 热更新首启不许把旧版闪退记到新版头上。 */
fun shouldPreserveCrashVersion(crashTs: Long, seenTs: Long): Boolean = crashTs > seenTs

/** 纯函数: 热更新/覆盖安装后首启判定 (旧版本记录存在且与当前不同)。 */
fun isFirstLaunchAfterUpdate(previousVersion: String?, currentVersion: String): Boolean =
    !previousVersion.isNullOrBlank() && previousVersion != currentVersion

/** 纯函数: 连续启动未到 app-ready 的次数, >=3 疑启动闪退循环。 */
fun consecutiveStartsWithoutReady(breadcrumbs: String?): Int {
    if (breadcrumbs.isNullOrBlank()) return 0
    var count = 0
    for (line in breadcrumbs.lines().asReversed()) {
        when {
            line.contains(" app-ready") -> return count
            line.contains(" app-start") -> count++
        }
    }
    return count
}

/** 纯函数: onTrimMemory 级别标签 (ComponentCallbacks2 常量值)。 */
fun trimLevelLabel(level: Int): String = when (level) {
    5 -> "RUNNING_MODERATE"; 10 -> "RUNNING_LOW"; 15 -> "RUNNING_CRITICAL"
    20 -> "UI_HIDDEN"; 40 -> "BACKGROUND"; 60 -> "MODERATE"; 80 -> "COMPLETE"
    else -> "UNKNOWN($level)"
}

/** 低内存边界动作: 纯函数判定, MainActivity.onTrimMemory 照单执行, 禁止只记标签不释放。 */
enum class TrimAction { NONE, RELEASE_CACHES, RELEASE_ALL }

fun trimAction(level: Int): TrimAction = when {
    level >= 60 -> TrimAction.RELEASE_ALL      // MODERATE/COMPLETE: 后台将被杀, 全释放
    level >= 15 -> TrimAction.RELEASE_CACHES   // RUNNING_CRITICAL/UI_HIDDEN/BACKGROUND
    level >= 10 -> TrimAction.RELEASE_CACHES   // RUNNING_LOW 提前释放防 OOM 闪退
    else -> TrimAction.NONE
}

/** 启动循环判定: 连续 >=3 次 start 无 ready = 启动即闪退循环, 须降级启动而非反复闪退。 */
fun isStartupLoop(breadcrumbs: String?): Boolean =
    consecutiveStartsWithoutReady(breadcrumbs) >= 3

/** 纯函数: 有界读 trace, ANR/native trace 可达 MB 级, 旧版 readText 全量进内存有 OOM 风险。 */
fun readBounded(reader: java.io.Reader, maxChars: Int = 3000): String {
    val buf = CharArray(maxChars)
    var total = 0
    while (total < maxChars) {
        val n = reader.read(buf, total, maxChars - total)
        if (n <= 0) break
        total += n
    }
    return String(buf, 0, total)
}

/**
 * 纯函数: 是否该弹窗报告一次异常退出。
 * 最新一条退出记录若是正常退出且晚于异常记录, 说明异常后已正常进出过,
 * 不再拿旧闪退弹窗吓人; 已看过的 (<=seenTs) 不重复弹。
 */
fun shouldReportExit(latestReason: Int, latestTs: Long,
                     abnormalTs: Long, seenTs: Long): Boolean {
    if (abnormalTs <= seenTs) return false
    if (latestTs > abnormalTs && !isAbnormalExit(latestReason)) return false
    return true
}

/** 纯函数: 渲染诊断是否呈"场景消失"形态 (村落未加载/批数为0/无交换链)。 */
fun isSceneVanishDiag(diag: String?): Boolean {
    if (diag.isNullOrBlank()) return false
    return diag.contains("villageLoaded=false") ||
        diag.contains("batches=0") ||
        diag.contains("swapChain=false")
}

/** 纯函数：组装可粘贴到仓库 Issue 的完整反馈文本。 */
fun render(category: Category, snap: Snapshot): String {
val fingerprint = snap.lastCrash?.takeIf { it.isNotBlank() }
?: snap.renderDiag?.takeIf { category == Category.RENDER && it.isNotBlank() }
?: snap.breadcrumbs?.lines()?.lastOrNull { it.contains("save-warning") }
            ?.substringAfter("save-warning ")?.take(120)?.takeIf { category == Category.SAVE }
        ?: snap.screenState
val bugCode = code(category, fingerprint)
return buildString {
appendLine("$bugCode（${category.label}）")
if (category == Category.CRASH) appendLine("闪退分类: ${classifyCrash(snap.lastCrash)}")
appendLine("版本: v${snap.versionName} (code ${snap.versionCode})")
if (!snap.crashVersion.isNullOrBlank()) appendLine("崩溃时版本: ${snap.crashVersion}")
appendLine("机型: ${snap.device}")
appendLine("系统: Android ${snap.android}")
appendLine("时间: ${snap.timeIso}")
appendLine("画面状态: ${snap.screenState}")
if (!snap.renderDiag.isNullOrBlank()) appendLine("渲染诊断: ${snap.renderDiag}")
if (!snap.breadcrumbs.isNullOrBlank()) {
appendLine("面包屑(最近事件):")
appendLine(snap.breadcrumbs)
}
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
const val KEY_RENDER_DIAG = "last_render_diag"
const val KEY_RENDER_DIAG_TS = "last_render_diag_ts"
private const val KEY_CRASH_VERSION = "crash_version"
private const val KEY_BREADCRUMBS = "breadcrumbs"
private const val KEY_LAST_VERSION = "last_version"
private const val KEY_SAVE_WARNING = "last_save_warning"
private const val KEY_SAVE_WARNING_TS = "last_save_warning_ts"
private const val KEY_SAVE_CODE = "pending_save_code"
private const val KEY_SAVE_TEXT = "pending_save_text"
private const val KEY_SAVE_FINGERPRINT = "pending_save_fingerprint"
private const val KEY_SAVE_SEEN_FINGERPRINT = "seen_save_fingerprint"
@Volatile private var crashCaptureInstalled = false

/**
* 安装崩溃捕获：崩溃时先把堆栈落盘，再交给系统默认处理（不吞崩溃）。
* 下次进游戏点「反馈」即可带上堆栈生成 WS-CRASH 码。
*/
/** 记录一条面包屑: 闪退前最后发生了什么, 靠它复现路径, 不靠猜。 */
fun recordBreadcrumb(context: Context, event: String) {
runCatching {
val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
val ts = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
// WS-CRASH-483EB971: apply 异步落盘, 闪退杀进程时面包屑全丢只剩重启后
// 三条, 定位无据。面包屑低频, 改 commit 同步落盘。
prefs.edit().putString(KEY_BREADCRUMBS,
appendBreadcrumb(prefs.getString(KEY_BREADCRUMBS, null), "$ts $event")).commit()
}
}

fun lastBreadcrumbs(context: Context): String? =
context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BREADCRUMBS, null)

/** 到达首屏 UI 才算启动成功; 与 app-start 配对识别启动闪退循环。 */
fun recordAppReady(context: Context) {
    val streak = consecutiveStartsWithoutReady(lastBreadcrumbs(context))
    recordBreadcrumb(context, "app-ready")
    if (streak >= 3) recordBreadcrumb(context, "startup-loop-recovered streak=$streak")
}

/** 待上报的存档异常：重进第一时间弹窗、一键复制（与 PendingCrash 同口径）。 */
data class PendingSave(val code: String, val text: String, val ts: Long)

/**
 * 存档损坏唯一生产者（land-1542/L1-reanchor 二选一裁决）：
 * 保留仓内已有 recordSaveWarning 为唯一入口，不新增第二入口，
 * 防两套 pending/seen 键双生产者互相覆盖。净增量并入本函数：
 * reportable 过滤（旧档缺键/信息类警告不弹码）、指纹去重（同损坏
 * 已看过不再弹、待上报同指纹不重写不刷面包屑）、同步 commit 落盘
 * （紧接着的自动存档会覆盖坏主档、进程可能被杀，apply 会丢证据）。
 * KEY_SAVE_WARNING 仍写（反馈按钮 copyToClipboard 读回口径不变）。
 */
fun recordSaveWarning(
    context: Context, warnings: List<String>,
    sourceVersion: Int = 0, usedBackup: Boolean = false
) {
    val reportable = SaveGuard.reportableSaveWarnings(warnings)
    if (reportable.isEmpty()) return
    val fingerprint = SaveGuard.saveIssueFingerprint(warnings, sourceVersion, usedBackup)
    val text = reportable.joinToString(";").take(500)
    var recorded = false
    runCatching {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (fingerprint == prefs.getString(KEY_SAVE_SEEN_FINGERPRINT, null)) return
        if (fingerprint == prefs.getString(KEY_SAVE_FINGERPRINT, null)) return
        val bugCode = code(Category.SAVE, fingerprint)
        val pkg = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val report = buildString {
            appendLine("$bugCode（存档）")
            appendLine("版本: v${pkg?.versionName ?: "unknown"} (code ${pkg?.longVersionCode?.toInt() ?: 0})")
            appendLine("机型: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("系统: Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())}")
            appendLine("存档来源版本: $sourceVersion")
            appendLine(when {
                usedBackup -> "处置: 主档校验失败，已回退备份槽继续游戏"
                reportable.any { it.contains("backup commit failed") } ->
                    "处置: 备份槽同步落盘失败，已继续写主档保进度，本次无新好备份"
                else -> "处置: 主档坏值已钳制/回默认后继续游戏，未回退"
            })
            appendLine("存档警告:")
            reportable.forEach { appendLine("- $it") }
            append("复现步骤: （请补一句进游戏前做了什么，如刚更新/刚闪退）")
        }
        prefs.edit()
            .putString(KEY_SAVE_WARNING, text)
            .putLong(KEY_SAVE_WARNING_TS, System.currentTimeMillis())
            .putString(KEY_SAVE_CODE, bugCode)
            .putString(KEY_SAVE_TEXT, report)
            .putString(KEY_SAVE_FINGERPRINT, fingerprint)
            .commit()
        recorded = true
    }
    if (recorded) recordBreadcrumb(context, "save-warning $text")
}

fun pendingSave(context: Context): PendingSave? {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val bugCode = prefs.getString(KEY_SAVE_CODE, null)
    val text = prefs.getString(KEY_SAVE_TEXT, null)
    if (bugCode.isNullOrBlank() || text.isNullOrBlank()) return null
    // 已看指纹与待上报同指纹（复制后重组/旋转重进）不再弹，防弹窗重入。
    val fingerprint = prefs.getString(KEY_SAVE_FINGERPRINT, null)
    if (fingerprint != null &&
        fingerprint == prefs.getString(KEY_SAVE_SEEN_FINGERPRINT, null)) return null
    return PendingSave(bugCode, text, prefs.getLong(KEY_SAVE_WARNING_TS, 0L))
}

/** 标记已看：记指纹防同损坏重复弹，清待上报正文；重复调用不抹 seen。 */
fun markSaveSeen(context: Context) {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val fingerprint = prefs.getString(KEY_SAVE_FINGERPRINT, null) ?: return
    prefs.edit()
        .putString(KEY_SAVE_SEEN_FINGERPRINT, fingerprint)
        .remove(KEY_SAVE_CODE).remove(KEY_SAVE_TEXT)
        .remove(KEY_SAVE_FINGERPRINT)
        .commit()
}

/** 一键复制存档异常报告全文，返回 WS-SAVE 码；狂点重复复制幂等。 */
fun copyPendingSave(context: Context, pending: PendingSave): String {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("万世存档反馈", pending.text))
    markSaveSeen(context)
    return pending.code
}

fun installCrashCapture(context: Context) {
if (crashCaptureInstalled) return // Activity 重建不叠 handler 链
crashCaptureInstalled = true
val appContext = context.applicationContext
// 崩溃时版本: 旧版每次启动无条件覆盖, 热更新首启会把旧版闪退误记到新版头上。
// 有未看崩溃时保留旧值; 无未看崩溃时预置当前版, 供 native 闪退 (handler 抓不到) 归属。
var currentVersion = "unknown"
runCatching {
    val pkg = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
    currentVersion = "v${pkg.versionName} (code ${pkg.longVersionCode.toInt()})"
    val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val previousVersion = prefs.getString(KEY_LAST_VERSION, null)
    val editor = prefs.edit().putString(KEY_LAST_VERSION, currentVersion)
    if (!shouldPreserveCrashVersion(
            prefs.getLong(KEY_CRASH_TS, 0L), prefs.getLong(KEY_SEEN_EXIT_TS, 0L))) {
        editor.putString(KEY_CRASH_VERSION, currentVersion)
    }
    editor.apply()
    if (isFirstLaunchAfterUpdate(previousVersion, currentVersion)) {
        recordBreadcrumb(appContext,
            "first-launch-after-update $previousVersion->$currentVersion")
    }
}
recordBreadcrumb(appContext, "app-start $currentVersion")
val previous = Thread.getDefaultUncaughtExceptionHandler()
Thread.setDefaultUncaughtExceptionHandler { thread, error ->
runCatching {
val stack = error.stackTraceToString()
appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
.edit().putString(KEY_CRASH, "thread=${thread.name}\n$stack")
.putString(KEY_CRASH_VERSION, currentVersion)
                    .putLong(KEY_CRASH_TS, System.currentTimeMillis()).commit()
}
previous?.uncaughtException(thread, error)
}
}

fun lastCrash(context: Context): String? =
context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CRASH, null)

/** 渲染心跳诊断 (控制器节流落盘): 闪退/场景消失后靠它定位后端/时辰/批数/村落是否加载。 */
fun lastRenderDiag(context: Context): String? =
context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_RENDER_DIAG, null)

fun saveRenderDiag(context: Context, diag: String, commit: Boolean = false) {
val wasVanish = isSceneVanishDiag(lastRenderDiag(context))
val nowVanish = isSceneVanishDiag(diag)
if (nowVanish && !wasVanish) recordBreadcrumb(context, "scene-vanish $diag")
if (!nowVanish && wasVanish) recordBreadcrumb(context, "scene-recovered $diag")
val e = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
.putString(KEY_RENDER_DIAG, diag)
.putLong(KEY_RENDER_DIAG_TS, System.currentTimeMillis())
if (commit) e.commit() else e.apply()
}

/** 生成报告、复制到剪贴板，返回错误码供界面提示。 */
fun copyToClipboard(context: Context, screenState: String): String {
val pkg = runCatching {
context.packageManager.getPackageInfo(context.packageName, 0)
}.getOrNull()
val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
val seenTs = prefs.getLong(KEY_SEEN_EXIT_TS, 0L)
val crashTs = prefs.getLong(KEY_CRASH_TS, 0L)
// 已看过的旧崩溃不再冒充本次问题: 旧版只要历史上崩过一次,
// 之后每次点反馈都生成 WS-CRASH 旧堆栈码, 界面/场景问题全被误分类。
val crash = lastCrash(context)?.takeIf { crashTs > seenTs }
val diag = lastRenderDiag(context)
val saveWarning = prefs.getString(KEY_SAVE_WARNING, null)?.takeIf {
        prefs.getLong(KEY_SAVE_WARNING_TS, 0L) > seenTs && it.isNotBlank()
    }
    val category = when {
!crash.isNullOrBlank() -> Category.CRASH
isSceneVanishDiag(diag) -> Category.RENDER
        !saveWarning.isNullOrBlank() -> Category.SAVE
else -> Category.MISC
}
val snap = Snapshot(
versionName = pkg?.versionName?: "unknown",
versionCode = pkg?.longVersionCode?.toInt()?: 0,
device = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
android = "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
timeIso = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date()),
screenState = screenState,
lastCrash = crash,
renderDiag = diag,
crashVersion = prefs.getString(KEY_CRASH_VERSION, null),
breadcrumbs = lastBreadcrumbs(context)
)
val text = render(category, snap)
val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
clipboard.setPrimaryClip(ClipData.newPlainText("万世bug反馈", text))
return code(category, crash?.takeIf { it.isNotBlank() }
        ?: diag?.takeIf { category == Category.RENDER }
        ?: saveWarning?.take(120)?.takeIf { category == Category.SAVE } ?: screenState)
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
val history = am.getHistoricalProcessExitReasons(context.packageName, 0, 16)
val info = history.firstOrNull { isAbnormalExit(it.reason) }
val latest = history.firstOrNull()
if (info != null && latest != null &&
shouldReportExit(latest.reason, latest.timestamp, info.timestamp, seenTs)) {
exitTs = info.timestamp
val trace = runCatching {
info.traceInputStream?.bufferedReader()?.use { extractTraceDigest(readBounded(it, 60000)) }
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
screenState = "上次异常退出(闪退核实)" +
            consecutiveStartsWithoutReady(lastBreadcrumbs(context))
                .takeIf { it >= 3 }?.let { " 疑启动闪退循环 streak=$it" }.orEmpty(),
lastCrash = detail,
renderDiag = lastRenderDiag(context),
crashVersion = prefs.getString(KEY_CRASH_VERSION, null),
breadcrumbs = lastBreadcrumbs(context))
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
