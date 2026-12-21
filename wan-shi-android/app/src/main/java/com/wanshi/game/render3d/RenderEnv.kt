package com.wanshi.game.render3d

import android.content.Context
import android.os.Build

/**
 * 渲染环境降级判定（2026-12-18）。
 *
 * 根因：Robolectric 单测与云端模拟器（SwiftShader 软件渲染）里 Filament
 * 原生库不可用/会把模拟器拖到设备离线，VillageFilamentController 构造
 * 在 try 外抛 UnsupportedOperationException，8 个启动型 QA 测试全挂、
 * 模拟器验收 0 有效截图。
 *
 * 策略：模拟器/Robolectric/软件渲染环境直接走 Canvas 回退场景
 * （IsoProceduralScene，与 Filament 失败回退同一条路），HUD/手势/玩法
 * 不变，截图能截到真界面；真机不受影响，仍 Filament 满配。
 * 强制开关：系统属性 wanshi.render=canvas|filament（单测/调试），
 * 或 SharedPreferences "wanshi-render" 的 mode 键（adb run-as 可写）。
 */
object RenderEnv {

    /** 纯逻辑判定，便于单测：任一字段命中模拟器特征即降级。 */
    fun isEmulatorLike(
        fingerprint: String?, model: String?, manufacturer: String?,
        hardware: String?, product: String?, brand: String?, device: String?
    ): Boolean {
        val fp = fingerprint.orEmpty().lowercase()
        val md = model.orEmpty().lowercase()
        val mf = manufacturer.orEmpty().lowercase()
        val hw = hardware.orEmpty().lowercase()
        val pr = product.orEmpty().lowercase()
        val br = brand.orEmpty().lowercase()
        val dv = device.orEmpty().lowercase()
        // code65: unknown 只认整段 (fingerprint 以 unknown 开头或
        // /unknown/ 段), 防真机 build id 含 unknown 子串被误判模拟器
        // 整局手绘; 同理 device generic 只认整段相等/前缀。
        return fp.contains("robolectric") || md.contains("robolectric") ||
            fp.startsWith("generic") || fp.startsWith("unknown") ||
            fp.contains("/unknown/") || fp.contains(":unknown/") ||
            md.contains("google_sdk") || md.contains("emulator") ||
            md.contains("android sdk built for") || md.contains("sdk_gphone") ||
            mf.contains("genymotion") ||
            hw.contains("goldfish") || hw.contains("ranchu") ||
            pr.contains("sdk_gphone") || pr.contains("sdk_google") ||
            pr.contains("google_sdk") || pr.contains("sdk") && br.startsWith("generic") ||
            dv == "generic" || dv.startsWith("generic_") || dv.startsWith("generic-")
    }

    /**
     * 单一判定一次返回 (disable, reason), 防 shouldDisableFilament 与
     * disableReason 各读一次 prefs 时开关被改导致路径与原因自相矛盾。
     * 判定结果与旧 shouldDisableFilament 逐字一致, 只多带原因标签。
     */
    fun decision(context: Context): Pair<Boolean, String> {
        val forced = try {
            System.getProperty("wanshi.render")
                ?: context.getSharedPreferences("wanshi-render", 0)
                    .getString("mode", null)
        } catch (t: Throwable) { null }
        when (forced?.lowercase()) {
            "canvas" -> return true to "forcedCanvas"
            "filament" -> return false to "forcedFilament"
        }
        val emu = isEmulatorLike(
            Build.FINGERPRINT, Build.MODEL, Build.MANUFACTURER,
            Build.HARDWARE, Build.PRODUCT, Build.BRAND, Build.DEVICE
        )
        // code67 HD-2D 主线: 真3D 档真机闪退倒下 (v0.4.44 点开闪退),
        // 默认路径直走 HD-2D 精灵层, 不再赌 Filament 初始化 native 崩;
        // 保留强制开关 mode=filament 可试真3D (crashGuard 仍兜底)。
        return true to if (emu)
            "emulatorLike(fp=${Build.FINGERPRINT?.take(40)},model=${Build.MODEL}," +
                "hw=${Build.HARDWARE},prod=${Build.PRODUCT},dev=${Build.DEVICE})"
            else "hd2dMainline"
    }

    /** 是否禁用 Filament 走 Canvas。强制开关优先于自动判定。 */
    fun shouldDisableFilament(context: Context): Boolean = decision(context).first

    /** 判定原因串, 供 FrameDiag renderReason 自报。 */
    fun disableReason(context: Context): String = decision(context).second
}
