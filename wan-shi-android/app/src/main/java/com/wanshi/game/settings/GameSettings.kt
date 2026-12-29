package com.wanshi.game.settings

/**
 * 统一设置模型（架构治理第一批）。
 *
 * 此前设置散落三处：存档、API 加密存储、页面内表单。
 * 今后所有设置项只加在这里并分类（画面/玩法/API/存档），
 * 设置界面统一渲染，存储与游戏存档分离：
 * - 游戏设置存 wanshi-settings（本模型编解码）
 * - API 密钥仍只存本机加密存储，绝不进本模型与存档
 * - 游戏存档仍走 SaveCodec，与设置互不污染
 * 纯 Kotlin 编解码，未知字段保留，旧版本可读。
 */
data class GameSettings(
    // 画面
    val fontScale: Float = 1.0f,
    val animationsEnabled: Boolean = true,
    // 帧率 HUD（FPS/帧时间/batches）：默认开，用户铁律游戏内须显示帧率
    // 便于真机验收卡顿；设置/菜单可关，关后持久化。
    val showFpsHud: Boolean = true, // 铁律：帧率默认开常显，设置里可关
    // 触摸数字（触→帧延迟小字）：铁律默认开常显，设置里可关；
    // 设置/菜单可关，关后持久化。
    val showTouchFeedback: Boolean = true,
    // 测试分区框（摇杆/镜头/按钮彩色框+触摸点轨迹）：默认关隐藏，
    // 2026-12-17用户判定测试框挡画面；需要排查触摸时设置/菜单手动开。
    val showTouchZones: Boolean = false,
    // 画质/帧率/声音/操作 (v0.4.50 设置重做, 全部真接线见 README)
    val qualityTier: Int = 2, // 0流畅 1均衡 2精致 -> crowdTier 1/2/3
    val frameCap: Int = 0, // 0不限 30/60/120 -> 场景动画帧节流
    val masterVolume: Float = 1.0f,
    val musicVolume: Float = 0.75f,
    val sfxVolume: Float = 1.0f,
    val joySensitivity: Float = 1.0f,
    val joyScale: Float = 0.82f,
    val hapticsEnabled: Boolean = true,
    // 玩法
    val worldClockSpeed: Float = 1.0f,
    val ambushWarning: Boolean = true,
    val warReportDetail: Int = 1,
    // 纯文字版先行主线 (batch3, 2026-12-29 用户拍板): 文字版是游戏
    // 主界面, 开局即文字世界; HD-2D 代码保留不删、设置/菜单可切回,
    // 不作主屏。规则共用引擎。字号只缩放文字版整页, 叙事详略
    // 0简/1常/2详真切换叙事文本量, 自动推进真控制叙事自动滚到最新。
    val textModeEnabled: Boolean = true, // 默认开: 老存档无此键也进文字主屏
    val textFontScale: Float = 1.0f,
    val textNarrativeDetail: Int = 1,
    val textAutoAdvance: Boolean = false,
    // 子路G 规格施工: 昼夜套 0跟随时辰/1锁昼/2锁夜, 动效开关,
    // 流式速度 0慢/1常/2快 —— 全部真接线文字版 UI, 缺键走默认。
    val textThemeMode: Int = 0,
    val textMotionEnabled: Boolean = true,
    val textTypingSpeed: Int = 1,
    // 界面状态
    val lastTab: String = "life"
) {
    fun encode(): Map<String, String> = mapOf(
        "fontScale" to fontScale.toString(),
        "animationsEnabled" to animationsEnabled.toString(),
        "showFpsHud" to showFpsHud.toString(),
        "showTouchFeedback" to showTouchFeedback.toString(),
        "showTouchZones" to showTouchZones.toString(),
        "worldClockSpeed" to worldClockSpeed.toString(),
        "ambushWarning" to ambushWarning.toString(),
        "warReportDetail" to warReportDetail.toString(),
        "qualityTier" to qualityTier.toString(),
        "frameCap" to frameCap.toString(),
        "masterVolume" to masterVolume.toString(),
        "musicVolume" to musicVolume.toString(),
        "sfxVolume" to sfxVolume.toString(),
        "joySensitivity" to joySensitivity.toString(),
        "joyScale" to joyScale.toString(),
        "hapticsEnabled" to hapticsEnabled.toString(),
        "textModeEnabled" to textModeEnabled.toString(),
        "textFontScale" to textFontScale.toString(),
        "textNarrativeDetail" to textNarrativeDetail.toString(),
        "textAutoAdvance" to textAutoAdvance.toString(),
        "textThemeMode" to textThemeMode.toString(),
        "textMotionEnabled" to textMotionEnabled.toString(),
        "textTypingSpeed" to textTypingSpeed.toString(),
        "lastTab" to lastTab
    )

    companion object {
        const val PREFS_NAME = "wanshi-settings"

        enum class Category(val label: String) {
            DISPLAY("画面"),
            GAMEPLAY("玩法"),
            API("API 接口"),
            SAVE("存档管理")
        }

        fun decode(fields: Map<String, String?>): GameSettings {
            val defaults = GameSettings()
            // diag 开关来源: 值可解析=persisted, 缺键/不可解析走默认=default
            // (persisted 只证 prefs 里有值, 不证有人开过; encode 全量写九键)。
            SettingsSources.fpsHud = sourceOf(fields, "showFpsHud")
            SettingsSources.touchFb = sourceOf(fields, "showTouchFeedback")
            SettingsSources.zones = sourceOf(fields, "showTouchZones")
            return GameSettings(
                fontScale = fields["fontScale"]?.toFloatOrNull()
                    ?.coerceIn(0.8f, 1.4f) ?: defaults.fontScale,
                animationsEnabled = fields["animationsEnabled"]?.toBooleanStrictOrNull()
                    ?: defaults.animationsEnabled,
                showFpsHud = fields["showFpsHud"]?.toBooleanStrictOrNull()
                    ?: defaults.showFpsHud,
                showTouchFeedback = fields["showTouchFeedback"]?.toBooleanStrictOrNull()
                    ?: defaults.showTouchFeedback,
                showTouchZones = fields["showTouchZones"]?.toBooleanStrictOrNull()
                    ?: defaults.showTouchZones,
                worldClockSpeed = fields["worldClockSpeed"]?.toFloatOrNull()
                    ?.coerceIn(0.5f, 3.0f) ?: defaults.worldClockSpeed,
                ambushWarning = fields["ambushWarning"]?.toBooleanStrictOrNull()
                    ?: defaults.ambushWarning,
                warReportDetail = fields["warReportDetail"]?.toIntOrNull()
                    ?.coerceIn(0, 2) ?: defaults.warReportDetail,
                qualityTier = fields["qualityTier"]?.toIntOrNull()?.coerceIn(0, 2) ?: defaults.qualityTier,
                frameCap = fields["frameCap"]?.toIntOrNull()?.takeIf { it in setOf(0, 30, 60, 120) } ?: defaults.frameCap,
                masterVolume = fields["masterVolume"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: defaults.masterVolume,
                musicVolume = fields["musicVolume"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: defaults.musicVolume,
                sfxVolume = fields["sfxVolume"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: defaults.sfxVolume,
                joySensitivity = fields["joySensitivity"]?.toFloatOrNull()?.coerceIn(0.6f, 1.6f) ?: defaults.joySensitivity,
                joyScale = fields["joyScale"]?.toFloatOrNull()?.coerceIn(0.65f, 1.15f) ?: defaults.joyScale,
                hapticsEnabled = fields["hapticsEnabled"]?.toBooleanStrictOrNull() ?: defaults.hapticsEnabled,
                // 旧档无文字版四键: 缺键走默认(开/1.0/常/关)进文字主屏;
                // 用户显式切回 HD-2D 落盘的 false 照常尊重, 不强拉回。
                textModeEnabled = fields["textModeEnabled"]?.toBooleanStrictOrNull()
                    ?: defaults.textModeEnabled,
                textFontScale = fields["textFontScale"]?.toFloatOrNull()
                    ?.coerceIn(0.85f, 1.5f) ?: defaults.textFontScale,
                textNarrativeDetail = fields["textNarrativeDetail"]?.toIntOrNull()
                    ?.coerceIn(0, 2) ?: defaults.textNarrativeDetail,
                textAutoAdvance = fields["textAutoAdvance"]?.toBooleanStrictOrNull()
                    ?: defaults.textAutoAdvance,
                textThemeMode = fields["textThemeMode"]?.toIntOrNull()
                    ?.coerceIn(0, 2) ?: defaults.textThemeMode,
                textMotionEnabled = fields["textMotionEnabled"]?.toBooleanStrictOrNull()
                    ?: defaults.textMotionEnabled,
                textTypingSpeed = fields["textTypingSpeed"]?.toIntOrNull()
                    ?.coerceIn(0, 2) ?: defaults.textTypingSpeed,
                lastTab = fields["lastTab"]?.takeIf { it.isNotBlank() } ?: defaults.lastTab
            )
        }
    }
}

/** diag 开关来源 (只存内存供 FrameDiag 发布, 不进 encode 持久化)。 */
object SettingsSources {
    @Volatile var zones: String = "default"
    @Volatile var fpsHud: String = "default"
    @Volatile var touchFb: String = "default"
    @Volatile var haptics: Boolean = true
}

internal fun sourceOf(fields: Map<String, String?>, key: String): String =
    if (fields[key]?.toBooleanStrictOrNull() != null) "persisted" else "default"
