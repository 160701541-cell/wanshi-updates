package com.wanshi.game.render3d

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import java.io.File
import java.util.Locale

/**
 * 统一帧诊断发布点 (diag-land-1063, 依 diag-land-prep-1045 三处必改):
 * 验收模式下 Filament/Iso 两条渲染路径每帧往这里发一行, logcat WS-DIAG +
 * files/diag-frame.txt 原子覆写, 截图脚本每帧同名 sidecar 配对, 验收帧
 * 不再靠猜渲染路径/批数骤降/分区来源。
 *
 * 必改1: 仓里无 BuildConfig.DEBUG, 用 FLAG_DEBUGGABLE 判 debug 包 +
 *   wanshi-debug prefs diagFrame=1 (新 prefs 文件, 无先例; 与将来
 *   weather/hour 键同文件合并写不覆盖)。release/真机默认恒关。
 * 必改2: Iso 路径拿不到 Context, init 存 applicationContext, publish
 *   不收 context 参数, 两条路径都写同一文件, 防陈旧假同帧。
 * 必改3: 同帧判定用夹逼 (bracketOk), 不要求浮层 seq == sidecar seq。
 * 关时调用方先判 enabled 再拼装, frameSeq 不递增, 默认零开销零画面变化。
 */
object FrameDiag {
    @Volatile var enabled: Boolean = false
        private set
    @Volatile var frameSeq: Long = 0
        private set
    @Volatile var line: String = "diagMode=off"
        private set
    /** Village3DScene 分流点自报: forcedCanvas/forcedFilament/emulatorLike/normal/filamentFailed:<msg> */
    @Volatile var renderReason: String = "normal"
    /** MainActivity 公共段: cam/恢复值/开关来源/hour/weather, 每帧更新。 */
    @Volatile var common: String = ""

    private var appContext: Context? = null
    private var lastPublishMs = 0L
    private var lastWriteMs = 0L
    private var fpsEma = 0f

    fun init(context: Context) {
        appContext = context.applicationContext
        val debuggable = (context.applicationInfo.flags and
            ApplicationInfo.FLAG_DEBUGGABLE) != 0
        enabled = debuggable && runCatching {
            context.getSharedPreferences("wanshi-debug", 0)
                .getString("diagFrame", null) == "1"
        }.getOrDefault(false)
    }

    /** 两条路径每帧调用; 调用方须先判 enabled (关时连拼装都不做)。 */
    fun publish(fields: String) {
        if (!enabled) return
        val now = System.currentTimeMillis()
        if (lastPublishMs > 0L && now > lastPublishMs) {
            val inst = 1000f / (now - lastPublishMs)
            fpsEma = if (fpsEma == 0f) inst else fpsEma * 0.9f + inst * 0.1f
        }
        lastPublishMs = now
        frameSeq++
        line = "diagMode=on frameSeq=$frameSeq wallMs=$now " +
            "fps=${String.format(Locale.US, "%.0f", fpsEma)} $fields $common"
        Log.i("WS-DIAG", line)
        // 文件节流 200ms (logcat 不节流帧帧可查); 原子覆写防 pull 读半行。
        if (now - lastWriteMs >= 200L) {
            lastWriteMs = now
            val ctx = appContext ?: return
            runCatching {
                val tmp = File(ctx.filesDir, "diag-frame.txt.tmp")
                tmp.writeText(line + "\n")
                tmp.renameTo(File(ctx.filesDir, "diag-frame.txt"))
            }
        }
    }

    /** villageKey 四段 source/seed/season/winter 逐段比对 (source 实值 plan|fallback)。 */
    fun rebuildReason(prevKey: String?, newKey: String): String {
        if (prevKey == null) return "firstLoad"
        val p = prevKey.split("/"); val n = newKey.split("/")
        val names = listOf("source", "seed", "season", "winter")
        for (i in names.indices) {
            if (p.getOrNull(i) != n.getOrNull(i)) return names[i]
        }
        return "controllerRecreate"
    }

    /** 必改3 夹逼判定: 浮层 seq <= sidecar seq <= 浮层+60 且 wallMs 差 <=2s。 */
    fun bracketOk(overlaySeq: Long, sidecarSeq: Long, wallDiffMs: Long): Boolean =
        sidecarSeq in overlaySeq..overlaySeq + 60 && wallDiffMs in 0..2000
}
