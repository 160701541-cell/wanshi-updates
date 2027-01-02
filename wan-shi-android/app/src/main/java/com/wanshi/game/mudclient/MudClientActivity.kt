package com.wanshi.game.mudclient

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.hardware.input.InputManager
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import org.json.JSONObject
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebViewClient
import com.wanshi.game.BugReport
import com.wanshi.game.HotUpdate
import com.wanshi.game.HotUpdateAndroid
import android.os.Handler
import android.os.Looper
import android.widget.ScrollView
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast

/**
 * 万世 MUD 客户端壳（备料，2026-12-31）：原生 Kotlin + WebView 套本地客户端页。
 *
 * 取舍（详见 release-mudclient/REPORT.md）：
 * - 选 WebView 套 assets/mudclient/index.html：协议解析（telnet 子协议/GMCP/ECHO/SGA）
 *   在页内 JS 已实现并可独立真验；壳只管配置、键盘、返回键、明文开关，零第三方依赖，
 *   不动现有 Compose 主界面，进包风险最低。
 * - 原生 WS 方案（OkHttp + Kotlin 移植 TelnetStream + ANSI 富文本 + GMCP HUD）体验上限
 *   更高，但要新增依赖、重写渲染与输入法处理，属下一阶段；协议逻辑可从页内解析器平移。
 *
 * 配置存 SharedPreferences("mudclient")：server / proto(telnet|ascii) / allowCleartext。
 * 默认占位 ws://127.0.0.1:8888/ 仅本地验证；真机首次打开弹设置填服务器地址。
 * 明文：Manifest 需 usesCleartextTraffic 或 networkSecurityConfig 放行（见同批
 * res/xml/mud_network_security_config.xml 与 REPORT 的 Manifest 合并说明）；
 * 本页开关为应用层门禁——关时拒绝 ws:// 连接（wss:// 不受影响），系统层放行与否仍由 Manifest 决定，
 * 运行时无法改 Manifest，这点不冒充。
 * 软键盘：Manifest activity 须 android:windowSoftInputMode="adjustResize"（合并说明里写明）。
 */
class MudClientActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    // WS-CRASH-483EB971: webView 改可空。旧版 lateinit + onCreate 内裸
    // new WebView: WebView 提供方更新中/被禁用时构造抛 RuntimeException
    // 直接 Java 闪退; 且本页从未装崩溃捕获器, 进程被系统回收后从最近
    // 任务直达本页时 MainActivity 不跑, 崩了连堆栈都没有。
    private var webView: WebView? = null
    private var rootLayout: LinearLayout? = null
    private var lastBackAt = 0L
    // 旧界面整类清除后本页是唯一入口: 原挂 MainActivity 的热更新自动检测
    // 与闪退核实弹窗搬到本页原生实现, 复用 HotUpdate/HotUpdateAndroid/BugReport
    // 同一口径(prefs 名/冷却/回执对账不变), 不许切入口把热更新切没。
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var updateInFlight = false
    @Volatile private var updateDownloading = false
    @Volatile private var updateDialogShowing = false
    private var lastUpdateCheckMs = 0L
    private var firstResume = true

    companion object {
        const val PREFS = "mudclient"
        const val KEY_SERVER = "server"
        const val KEY_PROTO = "proto"
        const val KEY_CLEARTEXT = "allowCleartext"
        const val KEY_CONFIGURED = "configured"
        const val KEY_MODE = "mode" // local=本地单机(默认) / remote=远程服务器(可选)
        const val MODE_LOCAL = "local"
        const val MODE_REMOTE = "remote"
        const val LOCAL_SERVER = "ws://127.0.0.1:8888/"
        const val DEFAULT_SERVER = LOCAL_SERVER
        const val DEFAULT_PROTO = "telnet" // 正式方向；ascii 为已真验原型兜底
        const val ASSET_PAGE = "file:///android_asset/mudclient/index.html"
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 捕获器最先装: 直达本页的进程也要有堆栈落盘。
        BugReport.installCrashCapture(this)
        BugReport.recordBreadcrumb(this, "mud-open")
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1a120b"))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(TextView(this).apply {
            text = "万世 MUD"
            setTextColor(Color.parseColor("#ffd76a"))
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        bar.addView(Button(this).apply {
            text = "设置"
            setOnClickListener { showSettings(firstRun = false) }
        })
        bar.addView(Button(this).apply {
            text = "重载"
            setOnClickListener { loadClient() }
        })
        root.addView(bar)

        rootLayout = root
        if (!attachWebView(root)) {
            // WebView 不可用降级: 明示+重试, 不闪退不白屏。
            val fallback = TextView(this).apply {
                text = "系统 WebView 暂时不可用（可能正在更新）。" +
                    "请稍后点「重载」重试；若一直如此，到系统设置里启用/更新 Android System WebView。"
                setTextColor(Color.parseColor("#ffd76a"))
                setPadding(32, 32, 32, 32)
            }
            root.addView(fallback)
        }
        // 安全区：顶部让开状态栏，避免服务器设置/重载与状态栏重叠（真机反馈）
        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(root)

        // 默认本地单机: 起本地服务端, 等 8888 通了再载客户端页;
        // 远程模式才直连用户填的服务器地址(可选, 游戏完善后接服务器)。
        if (mode() == MODE_LOCAL) startLocalAndLoad() else loadClient()
        initGamepad() // 手柄适配 gamepad-v1: 连接监听,无手柄零干预
        showPendingCrashIfAny()
        // 冷启动 1 秒首查热更新, 之后每 30 分钟复查(同旧 AutoUpdateHost)。
        mainHandler.postDelayed({ checkUpdate() }, 1_000)
        mainHandler.postDelayed(object : Runnable {
            override fun run() {
                checkUpdate()
                mainHandler.postDelayed(this, 30 * 60 * 1_000L)
            }
        }, 30 * 60 * 1_000L)
    }

    /**
     * 创建并挂载 WebView。构造失败返回 false 降级, 绝不带崩进程。
     * 渲染进程崩溃走 onRenderProcessGone 原地重建, 不再整 app 被杀
     * (旧版未覆写, 系统默认杀进程, 只剩一条无堆栈的退出记录)。
     */
    private fun attachWebView(root: LinearLayout): Boolean {
        val wv = try {
            WebView(this)
        } catch (e: Throwable) {
            BugReport.recordBreadcrumb(this,
                "mud-webview-create-failed ${e.javaClass.simpleName}")
            return false
        }
        wv.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        )
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.loadsImagesAutomatically = false
        wv.settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        wv.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        wv.settings.textZoom = 100
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                BugReport.recordBreadcrumb(this@MudClientActivity, "mud-page-loaded")
            }
            override fun onReceivedError(
                view: WebView?, request: WebResourceRequest?, error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    BugReport.recordBreadcrumb(this@MudClientActivity,
                        "mud-page-error ${error?.errorCode}")
                }
            }
            override fun onRenderProcessGone(
                view: WebView?, detail: RenderProcessGoneDetail?
            ): Boolean {
                BugReport.recordBreadcrumb(this@MudClientActivity,
                    "mud-render-gone crash=${detail?.didCrash()}")
                // 销毁坏 WebView 并原地重建重连, 返回 true 表示已处理。
                runCatching { view?.destroy() }
                if (webView === view) webView = null
                rootLayout?.let { r ->
                    if (attachWebView(r)) loadClient()
                }
                return true
            }
        }
        wv.webChromeClient = WebChromeClient()
        wv.addJavascriptInterface(NativeBridge(), "WanshiNative")
        webView = wv
        root.addView(wv)
        BugReport.recordBreadcrumb(this, "mud-webview-created")
        return true
    }

    override fun onResume() {
        super.onResume()
        BugReport.recordBreadcrumb(this, "mud-resume")
        runCatching { webView?.onResume() }
        if (firstResume) { firstResume = false; return }
        // 回前台: 先对账安装回执/授权续装, 再按 60 秒门复查清单。
        Thread {
            val resumed = runCatching { reconcileInstallOnResume() }.getOrDefault(false)
            if (!resumed && HotUpdate.shouldRecheckOnResume(
                    lastUpdateCheckMs, System.currentTimeMillis(),
                    updateDownloading, updateDialogShowing)) {
                mainHandler.post { checkUpdate() }
            }
        }.start()
    }

    /** 闪退核实: 上次异常退出重进第一时间弹窗一键复制 bug 码(原 CrashGate)。 */
    private fun showPendingCrashIfAny() {
        Thread {
            val pending = runCatching { BugReport.pendingCrash(this) }.getOrNull()
            BugReport.recordAppReady(this)
            if (pending != null) mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                val tv = TextView(this).apply {
                    text = "点「一键复制bug码」粘贴发回来即可定位。\n\n" + pending.text
                    setTextIsSelectable(true)
                    setPadding(32, 32, 32, 32)
                }
                AlertDialog.Builder(this)
                    .setTitle("上次闪退了 · " + pending.code)
                    .setView(ScrollView(this).apply { addView(tv) })
                    .setPositiveButton("一键复制bug码") { _, _ ->
                        BugReport.copyPendingCrash(this, pending)
                        Toast.makeText(this, "bug码已复制，粘贴发回来即可定位", Toast.LENGTH_LONG).show()
                    }
                    .setNegativeButton("关闭") { _, _ ->
                        BugReport.markCrashSeen(this, pending.exitTs)
                    }
                    .setOnCancelListener { BugReport.markCrashSeen(this, pending.exitTs) }
                    .show()
            }
        }.start()
    }

    private fun manifestUrl(): String {
        val hot = getSharedPreferences("wanshi-hotupdate", 0)
        hot.getString("manifestUrl", null)?.takeIf { it.isNotBlank() }?.let { return it }
        val legacy = getSharedPreferences("wanshi-save-v2", 0)
            .getString("manifestUrl", null)?.takeIf { it.isNotBlank() }
        if (legacy != null) {
            hot.edit().putString("manifestUrl", legacy).apply()
            return legacy
        }
        return HotUpdate.DEFAULT_MANIFEST_URL
    }

    private fun checkUpdate() {
        if (updateDownloading || updateInFlight || updateDialogShowing) return
        updateInFlight = true
        lastUpdateCheckMs = System.currentTimeMillis()
        Thread {
            try {
                val update = runCatching {
                    HotUpdateAndroid.fetchApkUpdate(manifestUrl().trim())
                }.getOrNull() ?: return@Thread
                val p = getSharedPreferences("wanshi-auto-update", 0)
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
                    p.edit().putInt("lastPromptedVersion", update.versionCode)
                        .putLong("lastPromptedAtMs", System.currentTimeMillis()).apply()
                    mainHandler.post { showUpdateDialog(update) }
                }
            } finally {
                updateInFlight = false
            }
        }.start()
    }

    private fun showUpdateDialog(update: HotUpdate.ApkUpdate) {
        if (isFinishing || isDestroyed || updateDialogShowing) return
        updateDialogShowing = true
        val sizeMb = if (update.size > 0)
            "%.1f MB".format(update.size / 1024.0 / 1024.0) else "未知大小"
        val body = TextView(this).apply {
            text = buildString {
                append("当前 code " + HotUpdate.CLIENT_VERSION + " → 新版 code " +
                    update.versionCode + "（" + sizeMb + "）\n")
                append("固定签名直接覆盖安装，请勿卸载（卸载会丢存档）")
                if (update.notes.isNotEmpty()) {
                    append("\n\n更新内容：\n")
                    update.notes.forEach { append("· " + it + "\n") }
                }
            }
            setPadding(32, 32, 32, 32)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("发现新版本 v" + update.versionName.ifBlank { update.versionCode.toString() })
            .setView(body)
            .setPositiveButton("立即下载安装", null)
            .setNeutralButton("稍后再说") { _, _ ->
                getSharedPreferences("wanshi-auto-update", 0).edit()
                    .putInt("snoozedVersion", update.versionCode)
                    .putLong("snoozeUntilMs",
                        System.currentTimeMillis() + HotUpdate.PROMPT_COOLDOWN_MS)
                    .apply()
            }
            .setNegativeButton("跳过此版本") { _, _ ->
                getSharedPreferences("wanshi-auto-update", 0).edit()
                    .putInt("dismissedVersion", update.versionCode).apply()
            }
            .setOnDismissListener { updateDialogShowing = false }
            .create()
        dialog.show()
        // 下载中不关弹窗丢进度: 覆写正按钮, 进度写回正文, 完成调安装器关弹窗。
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (updateDownloading) return@setOnClickListener
            updateDownloading = true
            body.text = "开始下载…"
            Thread {
                val result = runCatching {
                    HotUpdateAndroid.downloadAndInstallApk(this, update) { msg ->
                        mainHandler.post { body.text = msg }
                    }
                }.getOrElse {
                    HotUpdateAndroid.UpdateResult(
                        HotUpdate.State.INSTALL_ERROR,
                        "下载安装异常，可重试（已下载部分保留；请勿卸载游戏）")
                }
                updateDownloading = false
                mainHandler.post {
                    if (result.state == HotUpdate.State.READY) dialog.dismiss()
                    else body.text = result.message
                }
            }.start()
        }
    }

    /** 回前台安装回执对账+授权后自动续装(同旧 AutoUpdateHost 口径)。 */
    private fun reconcileInstallOnResume(): Boolean {
        val (update, stage) = HotUpdateAndroid.pendingInstall(this) ?: return false
        when (HotUpdate.reconcileInstallReceipt(update.versionCode, stage)) {
            HotUpdate.InstallReceipt.INSTALLED -> {
                HotUpdateAndroid.recordInstallReceipt(
                    this, update.versionCode, HotUpdate.InstallReceipt.INSTALLED)
                HotUpdateAndroid.clearPendingInstall(this)
            }
            HotUpdate.InstallReceipt.CANCELLED_OR_FAILED -> {
                HotUpdateAndroid.recordInstallReceipt(this, update.versionCode,
                    HotUpdate.InstallReceipt.CANCELLED_OR_FAILED)
                HotUpdateAndroid.clearPendingInstall(this)
                getSharedPreferences("wanshi-auto-update", 0).edit()
                    .putInt("snoozedVersion", update.versionCode)
                    .putLong("snoozeUntilMs",
                        System.currentTimeMillis() + HotUpdate.PROMPT_COOLDOWN_MS)
                    .apply()
            }
            HotUpdate.InstallReceipt.AWAITING_PERMISSION -> {
                val granted = android.os.Build.VERSION.SDK_INT < 26 ||
                    packageManager.canRequestPackageInstalls()
                if (granted && !updateDownloading) {
                    updateDownloading = true
                    try {
                        val result = runCatching {
                            HotUpdateAndroid.downloadAndInstallApk(this, update) { }
                        }.getOrNull()
                        if (result == null || result.state != HotUpdate.State.READY) {
                            mainHandler.post { showUpdateDialog(update) }
                        }
                    } finally {
                        updateDownloading = false
                    }
                    return true
                }
            }
            HotUpdate.InstallReceipt.NONE -> Unit
        }
        return false
    }

    override fun onPause() {
        BugReport.recordBreadcrumb(this, "mud-pause")
        runCatching { webView?.onPause() }
        super.onPause()
    }

    private fun mode(): String =
        if (prefs.getString(KEY_MODE, MODE_LOCAL) == MODE_REMOTE) MODE_REMOTE else MODE_LOCAL

    private fun server(): String =
        if (mode() == MODE_LOCAL) LOCAL_SERVER
        else prefs.getString(KEY_SERVER, DEFAULT_SERVER) ?: DEFAULT_SERVER

    /** 起本地单机服务并等端口就绪(解压 mudlib+驱动启动), 超时也载页让页内重连。 */
    private fun startLocalAndLoad() {
        runCatching {
            val intent = Intent(this, LocalMudService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent)
            else startService(intent)
        }
        Toast.makeText(this, "本地单机启动中…", Toast.LENGTH_SHORT).show()
        Thread {
            val deadline = System.currentTimeMillis() + 60_000
            var ready = false
            while (System.currentTimeMillis() < deadline) {
                ready = runCatching {
                    java.net.Socket().use {
                        it.connect(java.net.InetSocketAddress("127.0.0.1", 8888), 500)
                        true
                    }
                }.getOrDefault(false)
                if (ready) break
                Thread.sleep(500)
            }
            BugReport.recordBreadcrumb(this, "local-mud-ready=$ready")
            mainHandler.post { if (!isFinishing && !isDestroyed) loadClient() }
        }.start()
    }
    private fun proto(): String =
        (prefs.getString(KEY_PROTO, DEFAULT_PROTO) ?: DEFAULT_PROTO).let {
            if (it == "ascii") "ascii" else "telnet"
        }
    private fun allowCleartext(): Boolean = prefs.getBoolean(KEY_CLEARTEXT, true)

    /** 应用层明文门禁：关时 ws:// 直接拦截并提示，wss:// 放行。 */
    private fun cleartextBlocked(url: String): Boolean =
        !allowCleartext() && url.startsWith("ws://", ignoreCase = true)

    private fun loadClient() {
        val url = server()
        if (cleartextBlocked(url)) {
            Toast.makeText(this, "明文连接已关闭：请改 wss:// 或在设置里开启明文", Toast.LENGTH_LONG).show()
            showSettings(firstRun = false)
            return
        }
        if (webView == null) {
            // 降级态点「重载」: 重新尝试创建 WebView。
            val r = rootLayout
            if (r == null || !attachWebView(r)) {
                Toast.makeText(this, "WebView 仍不可用，请稍后再试", Toast.LENGTH_LONG).show()
                return
            }
        }
        val page = ASSET_PAGE +
            "?server=" + Uri.encode(url) +
            "&proto=" + Uri.encode(proto())
        webView?.loadUrl(page)
    }

    private fun showSettings(firstRun: Boolean) {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        layout.addView(TextView(this).apply {
            text = "默认本地单机（本机运行真炎黄，离线可玩）；" +
                "远程服务器为可选，游戏完善后接服务器时再填地址。"
        })
        val modeGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val localBtn = RadioButton(this).apply { text = "本地单机（默认）"; id = 11 }
        val remoteBtn = RadioButton(this).apply { text = "远程服务器"; id = 12 }
        modeGroup.addView(localBtn); modeGroup.addView(remoteBtn)
        modeGroup.check(if (mode() == MODE_REMOTE) 12 else 11)
        layout.addView(modeGroup)
        val serverInput = EditText(this).apply {
            setText(server())
            hint = "ws://服务器:8888/"
            setSingleLine(true)
        }
        layout.addView(serverInput)
        val protoGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val telnetBtn = RadioButton(this).apply { text = "telnet（正式）"; id = 1 }
        val asciiBtn = RadioButton(this).apply { text = "ascii（原型）"; id = 2 }
        protoGroup.addView(telnetBtn); protoGroup.addView(asciiBtn)
        protoGroup.check(if (proto() == "ascii") 2 else 1)
        layout.addView(protoGroup)
        val cleartextBox = CheckBox(this).apply {
            text = "允许明文 ws://（公网建议 wss，密码明文过网）"
            isChecked = allowCleartext()
        }
        layout.addView(cleartextBox)

        AlertDialog.Builder(this)
            .setTitle("MUD 服务器设置")
            .setView(layout)
            .setPositiveButton("保存并连接") { _, _ ->
                val url = serverInput.text.toString().trim()
                val newMode = if (modeGroup.checkedRadioButtonId == 12) MODE_REMOTE else MODE_LOCAL
                if (newMode == MODE_REMOTE &&
                    !url.startsWith("ws://", true) && !url.startsWith("wss://", true)) {
                    Toast.makeText(this, "远程地址须以 ws:// 或 wss:// 开头", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                prefs.edit()
                    .putString(KEY_MODE, newMode)
                    .putString(KEY_SERVER, url)
                    .putString(KEY_PROTO, if (protoGroup.checkedRadioButtonId == 2) "ascii" else "telnet")
                    .putBoolean(KEY_CLEARTEXT, cleartextBox.isChecked)
                    .putBoolean(KEY_CONFIGURED, true)
                    .apply()
                if (newMode == MODE_LOCAL) startLocalAndLoad() else loadClient()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 页内 JS 桥：只收配置回写，不暴露其他能力。 */
    inner class NativeBridge {
        @JavascriptInterface
        fun saveConfig(server: String, proto: String) {
            prefs.edit()
                .putString(KEY_SERVER, server)
                .putString(KEY_PROTO, if (proto == "ascii") "ascii" else "telnet")
                .putBoolean(KEY_CONFIGURED, true)
                .apply()
        }
    }

    /**
     * 返回键：WebView 有历史先退页（本页单页，一般无历史）；否则双击退出，
     * 防误触断开 MUD 会话（断线 = 重新登录）。设置弹窗由系统先处理。
     */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView?.canGoBack() == true) {
            webView?.goBack()
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastBackAt < 2000) {
            super.onBackPressed()
        } else {
            lastBackAt = now
            Toast.makeText(this, "再按一次返回退出（断开后须重新登录）", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // 硬件键盘回车等交 WebView/输入框处理，不在此拦截。
        // 手柄键走 dispatchKeyEvent 桥接 JS 焦点系统(gamepad-v1)。
        return super.onKeyDown(keyCode, event)
    }

    // ---- 手柄适配 gamepad-v1-20270101 ----
    // 安卓 WebView 里 Web Gamepad API 不可靠(file:// 资产页非安全上下文),
    // 成熟做法: 原生 KeyEvent/MotionEvent 捕获后 evaluateJavascript 桥给
    // 页内焦点系统 window.__wanshiGamepad(json)。无手柄时零干预。
    private var gamepadListener: InputManager.InputDeviceListener? = null

    private fun sendGamepad(json: JSONObject) {
        val js = "window.__wanshiGamepad&&window.__wanshiGamepad(" +
            JSONObject.quote(json.toString()) + ")"
        runOnUiThread { webView?.evaluateJavascript(js, null) }
    }

    private fun isGamepad(device: InputDevice?): Boolean {
        if (device == null) return false
        val s = device.sources
        return (s and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (s and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }

    /** onCreate 后调用一次: 注册连接/断开监听并报告已连接手柄。 */
    fun initGamepad() {
        val im = getSystemService(Context.INPUT_SERVICE) as? InputManager ?: return
        if (gamepadListener == null) {
            gamepadListener = object : InputManager.InputDeviceListener {
                override fun onInputDeviceAdded(deviceId: Int) {
                    val d = InputDevice.getDevice(deviceId)
                    if (isGamepad(d)) sendGamepad(JSONObject()
                        .put("type", "connected").put("name", d?.name ?: "手柄"))
                }
                override fun onInputDeviceRemoved(deviceId: Int) {
                    sendGamepad(JSONObject().put("type", "disconnected"))
                }
                override fun onInputDeviceChanged(deviceId: Int) {}
            }
            im.registerInputDeviceListener(gamepadListener, mainHandler)
        }
        for (id in InputDevice.getDeviceIds()) {
            val d = InputDevice.getDevice(id)
            if (isGamepad(d)) {
                sendGamepad(JSONObject().put("type", "connected")
                    .put("name", d?.name ?: "手柄"))
                break
            }
        }
    }

    private fun gamepadButtonName(keyCode: Int): String? = when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_A -> "A"
        KeyEvent.KEYCODE_BUTTON_B -> "B"
        KeyEvent.KEYCODE_BUTTON_X -> "X"
        KeyEvent.KEYCODE_BUTTON_Y -> "Y"
        KeyEvent.KEYCODE_BUTTON_L1 -> "LB"
        KeyEvent.KEYCODE_BUTTON_R1 -> "RB"
        KeyEvent.KEYCODE_BUTTON_L2 -> "LT"
        KeyEvent.KEYCODE_BUTTON_R2 -> "RT"
        KeyEvent.KEYCODE_BUTTON_START -> "START"
        KeyEvent.KEYCODE_BUTTON_SELECT -> "SELECT"
        KeyEvent.KEYCODE_DPAD_UP -> "DPAD_UP"
        KeyEvent.KEYCODE_DPAD_DOWN -> "DPAD_DOWN"
        KeyEvent.KEYCODE_DPAD_LEFT -> "DPAD_LEFT"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "DPAD_RIGHT"
        else -> null
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val name = gamepadButtonName(event.keyCode)
        val fromPad = event.isFromSource(InputDevice.SOURCE_GAMEPAD) ||
            event.isFromSource(InputDevice.SOURCE_JOYSTICK) ||
            event.isFromSource(InputDevice.SOURCE_DPAD)
        if (name != null && fromPad) {
            // 长按重复只放行十字键(焦点连移),功能键防连发
            if (event.repeatCount == 0 || name.startsWith("DPAD")) {
                sendGamepad(JSONObject().put("type", "button")
                    .put("name", name)
                    .put("pressed", event.action == KeyEvent.ACTION_DOWN))
            }
            return true // 手柄键不落 WebView,避免 B 键触发系统返回
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_JOYSTICK) &&
            event.action == MotionEvent.ACTION_MOVE) {
            fun axis(a: Int): Float {
                val v = event.getAxisValue(a)
                val flat = event.device?.getMotionRange(a, event.source)?.flat ?: 0.1f
                return if (kotlin.math.abs(v) < flat) 0f else v
            }
            sendGamepad(JSONObject().put("type", "axes")
                .put("lx", axis(MotionEvent.AXIS_X).toDouble())
                .put("ly", axis(MotionEvent.AXIS_Y).toDouble())
                .put("rx", axis(MotionEvent.AXIS_Z).toDouble())
                .put("ry", axis(MotionEvent.AXIS_RZ).toDouble()))
            // 十字键在部分手柄走 HAT 轴
            val hx = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hy = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            if (hx != 0f || hy != 0f) {
                val n = when {
                    hx < -0.5f -> "DPAD_LEFT"; hx > 0.5f -> "DPAD_RIGHT"
                    hy < -0.5f -> "DPAD_UP"; else -> "DPAD_DOWN"
                }
                sendGamepad(JSONObject().put("type", "button")
                    .put("name", n).put("pressed", true))
            }
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onDestroy() {
        runCatching {
            (getSystemService(Context.INPUT_SERVICE) as? InputManager)
                ?.unregisterInputDeviceListener(gamepadListener)
        }
        gamepadListener = null
        BugReport.recordBreadcrumb(this, "mud-destroy")
        // 先断 WS 再销毁，避免连接悬挂到服务器超时（登录超时 240s）。
        // webView 可空: onCreate 降级/渲染重建中销毁不许二次崩溃。
        runCatching {
            webView?.loadUrl("about:blank")
            webView?.removeJavascriptInterface("WanshiNative")
            webView?.destroy()
        }
        webView = null
        super.onDestroy()
    }
}
