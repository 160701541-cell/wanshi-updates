package com.wanshi.game.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 《万世》纯文字版设计系统（batch3 子路G，规格 text-ui-design.md §一）。
 *
 * 色板双套（昼·宣纸 / 夜·墨蓝）逐值照规格 1.1，时辰自动切换：
 * 卯/辰/午/申(5–16时)昼套，酉(17–18时)向夜套插值 30%，
 * 戌/亥/子/丑(19–4时)夜套；设置可锁昼/锁夜/跟随时辰（真接线，
 * GameSettings.textThemeMode）。字体层级照规格 1.2，字号三档
 * 0.9/1.0/1.15 经 LocalDensity 在入口真缩放。间距/圆角照 1.3。
 * 铁律：全 UI 染色零调用（只用 background/border/Text color），
 * 触控目标 >= 48dp，选项钮 >= 52dp。
 */

/** 一套色板令牌（规格 1.1 十令牌 + 语义别名）。 */
data class TextPalette(
    val bgPaper: Color,
    val bgCard: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkFaint: Color,
    val cinnabar: Color,
    val daiqing: Color,
    val gold: Color,
    val jade: Color,
    val line: Color,
    val isNight: Boolean
) {
    /** 语义色：增益=jade 损失=cinnabar 警告=gold 信息=daiqing。 */
    val gain: Color get() = jade
    val loss: Color get() = cinnabar
    val warn: Color get() = gold
    val info: Color get() = daiqing
    /** 禁用 = ink-faint 40% 透明（规格 1.1）。 */
    val disabled: Color get() = inkFaint.copy(alpha = 0.4f)
    /** 朱砂底上的字（选中分段/主按钮）。 */
    val onCinnabar: Color get() = if (isNight) Color(0xFF1D1210) else Color(0xFFFBF6E9)
}

object TextPalettes {
    /** 昼（宣纸）——规格 1.1 逐值。 */
    val Day = TextPalette(
        bgPaper = Color(0xFFF4ECD8), bgCard = Color(0xFFFBF6E9),
        ink = Color(0xFF2B2620), inkSoft = Color(0xFF5C5346),
        inkFaint = Color(0xFF8A7F6D), cinnabar = Color(0xFFB03A2E),
        daiqing = Color(0xFF2E4A5A), gold = Color(0xFFB8862B),
        jade = Color(0xFF3E7C5B), line = Color(0xFFD8CBAE),
        isNight = false
    )

    /** 夜（墨蓝）——规格 1.1 逐值。 */
    val Night = TextPalette(
        bgPaper = Color(0xFF141A20), bgCard = Color(0xFF1D252E),
        ink = Color(0xFFE8DFC8), inkSoft = Color(0xFFB9AE94),
        inkFaint = Color(0xFF7E7663), cinnabar = Color(0xFFD9574A),
        daiqing = Color(0xFF7FA8BC), gold = Color(0xFFD9A94A),
        jade = Color(0xFF6FBF92), line = Color(0xFF33404B),
        isNight = true
    )

    private fun mix(a: Color, b: Color, t: Float): Color = Color(
        red = a.red + (b.red - a.red) * t,
        green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t,
        alpha = 1f
    )

    /** 酉时过渡：昼套向夜套插值 30%（规格 1.1 时辰氛围）。 */
    fun dusk(): TextPalette = TextPalette(
        bgPaper = mix(Day.bgPaper, Night.bgPaper, 0.3f),
        bgCard = mix(Day.bgCard, Night.bgCard, 0.3f),
        ink = mix(Day.ink, Night.ink, 0.3f),
        inkSoft = mix(Day.inkSoft, Night.inkSoft, 0.3f),
        inkFaint = mix(Day.inkFaint, Night.inkFaint, 0.3f),
        cinnabar = mix(Day.cinnabar, Night.cinnabar, 0.3f),
        daiqing = mix(Day.daiqing, Night.daiqing, 0.3f),
        gold = mix(Day.gold, Night.gold, 0.3f),
        jade = mix(Day.jade, Night.jade, 0.3f),
        line = mix(Day.line, Night.line, 0.3f),
        isNight = false
    )

    /**
     * 按设置+时辰选套。themeMode: 0=跟随时辰 1=锁昼 2=锁夜。
     * hour<0（整合层未给时辰）按昼套，不猜夜。
     */
    fun resolve(themeMode: Int, hour: Int): TextPalette = when (themeMode) {
        1 -> Day
        2 -> Night
        else -> when {
            hour < 0 -> Day
            hour in 5..16 -> Day        // 卯辰午申
            hour in 17..18 -> dusk()    // 酉过渡
            else -> Night               // 戌亥子丑
        }
    }
}

/** 字体层级（规格 1.2）：display28/h1 22/h2 18/body16/body-s14/caption12/mono14。 */
object TextType {
    val display = TextStyle(
        fontSize = 28.sp, lineHeight = 36.sp,
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold
    )
    val h1 = TextStyle(
        fontSize = 22.sp, lineHeight = 30.sp,
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold
    )
    val h2 = TextStyle(
        fontSize = 18.sp, lineHeight = 26.sp,
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold
    )
    val body = TextStyle(fontSize = 16.sp, lineHeight = 26.sp)
    val bodyS = TextStyle(fontSize = 14.sp, lineHeight = 22.sp)
    val caption = TextStyle(fontSize = 12.sp, lineHeight = 18.sp)
    val mono = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace)
}

/** 间距阶梯 4/8/12/16/24/32 与圆角（规格 1.3），单位 dp 数值。 */
object TextSpace {
    const val XS = 4
    const val S = 8
    const val M = 12
    const val L = 16
    const val XL = 24
    const val XXL = 32
    const val PAGE_MARGIN = 16
    const val CARD_PADDING = 16
    const val SECTION_GAP = 24
    const val RADIUS_CARD = 12
    const val RADIUS_BUTTON = 10
    const val RADIUS_OPPORTUNITY = 14
    const val RADIUS_BANNER = 8
    const val RADIUS_SEAL = 6
    const val TOUCH_MIN = 48
    const val OPTION_MIN = 52
    const val NAV_HEIGHT = 64
    const val STATUS_HEIGHT = 44
}

val LocalTextPalette = staticCompositionLocalOf { TextPalettes.Day }

/** 动效开关（规格 1.4/1.5 无障碍：设置可关，真接线 GameSettings.textMotionEnabled）。 */
val LocalTextMotion = staticCompositionLocalOf { true }

@Composable
fun TextTheme(palette: TextPalette, motionEnabled: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalTextPalette provides palette,
        LocalTextMotion provides motionEnabled
    ) { content() }
}

/** 当前色板快捷取用。 */
val textPalette: TextPalette
    @Composable get() = LocalTextPalette.current
