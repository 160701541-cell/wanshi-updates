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
    // 帧率 HUD（FPS/帧时间/batches）：默认关，避免开发数字挡玩家画面；
    // 设置 → 开发者 → 性能浮层手动开，真机排查卡顿时再开。
    val showFpsHud: Boolean = false,
    // 触摸数字（触→帧延迟小字）：默认关，随性能浮层一起在开发者项开启。
    val showTouchFeedback: Boolean = false,
    // 测试分区框（摇杆/镜头/按钮彩色框+触摸点轨迹）：默认关隐藏，
    // 2026-12-17用户判定测试框挡画面；需要排查触摸时设置/菜单手动开。
    val showTouchZones: Boolean = false,
    // 玩法
    val worldClockSpeed: Float = 1.0f,
    val ambushWarning: Boolean = true,
    val warReportDetail: Int = 1,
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
                worldClockSpeed = fields["worldClockSpeed"]?.toFloatOrNull()
                    ?.coerceIn(0.5f, 3.0f) ?: defaults.worldClockSpeed,
                warReportDetail = fields["warReportDetail"]?.toIntOrNull()
                    ?.coerceIn(0, 2) ?: defaults.warReportDetail,
                lastTab = fields["lastTab"]?.takeIf { it.isNotBlank() } ?: defaults.lastTab
            )
        }
    }
}
