package com.wanshi.game.mudclient

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
    private lateinit var webView: WebView
    private var lastBackAt = 0L

    companion object {
        const val PREFS = "mudclient"
        const val KEY_SERVER = "server"
        const val KEY_PROTO = "proto"
        const val KEY_CLEARTEXT = "allowCleartext"
        const val KEY_CONFIGURED = "configured"
        const val DEFAULT_SERVER = "ws://127.0.0.1:8888/" // 占位：本地验证用，真机须改
        const val DEFAULT_PROTO = "telnet" // 正式方向；ascii 为已真验原型兜底
        const val ASSET_PAGE = "file:///android_asset/mudclient/index.html"
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            text = "服务器设置"
            setOnClickListener { showSettings(firstRun = false) }
        })
        bar.addView(Button(this).apply {
            text = "重载"
            setOnClickListener { loadClient() }
        })
        root.addView(bar)

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true // 页内 localStorage 存配置副本
            settings.loadsImagesAutomatically = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.cacheMode = WebSettings.LOAD_NO_CACHE // assets 页随包更新，不吃旧缓存
            settings.textZoom = 100
            webViewClient = WebViewClient() // 页内导航留在 WebView，不跳浏览器
            webChromeClient = WebChromeClient()
            // 页内设置栏保存时回写 SharedPreferences，与原生设置保持一份真相。
            addJavascriptInterface(NativeBridge(), "WanshiNative")
        }
        root.addView(webView)
        // 安全区：顶部让开状态栏，避免服务器设置/重载与状态栏重叠（真机反馈）
        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(root)

        loadClient()
        if (!prefs.getBoolean(KEY_CONFIGURED, false)) showSettings(firstRun = true)
    }

    private fun server(): String = prefs.getString(KEY_SERVER, DEFAULT_SERVER) ?: DEFAULT_SERVER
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
        val page = ASSET_PAGE +
            "?server=" + Uri.encode(url) +
            "&proto=" + Uri.encode(proto())
        webView.loadUrl(page)
    }

    private fun showSettings(firstRun: Boolean) {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        layout.addView(TextView(this).apply {
            text = if (firstRun) "首次使用：填炎黄 MUD 服务器地址（占位 127.0.0.1 仅本地验证）"
                   else "服务器地址（ws://主机:8888/ 或 wss://域名:8888/）"
        })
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
                if (!url.startsWith("ws://", true) && !url.startsWith("wss://", true)) {
                    Toast.makeText(this, "地址须以 ws:// 或 wss:// 开头", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                prefs.edit()
                    .putString(KEY_SERVER, url)
                    .putString(KEY_PROTO, if (protoGroup.checkedRadioButtonId == 2) "ascii" else "telnet")
                    .putBoolean(KEY_CLEARTEXT, cleartextBox.isChecked)
                    .putBoolean(KEY_CONFIGURED, true)
                    .apply()
                loadClient()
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
        if (webView.canGoBack()) {
            webView.goBack()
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
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        // 先断 WS 再销毁，避免连接悬挂到服务器超时（登录超时 240s）。
        webView.loadUrl("about:blank")
        webView.removeJavascriptInterface("WanshiNative")
        webView.destroy()
        super.onDestroy()
    }
}
