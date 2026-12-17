package com.wanshi.game

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

private val Paper = Color(0xFFF4EFE4)
private val PaperCard = Color(0xFFFFFCF5)
private val Ink = Color(0xFF292D2B)
private val Jade = Color(0xFF356B5B)
private val JadeDeep = Color(0xFF234C42)
private val Vermilion = Color(0xFF9B5140)
private val Muted = Color(0xFF77766D)
private val Night = Color(0xFF0D1210)
private val NightCard = Color(0xFF16201C)
private val PaleInk = Color(0xFFF0E6D2)

private val WanshiLight = lightColorScheme(
    primary = Jade,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E7DC),
    onPrimaryContainer = JadeDeep,
    secondary = Vermilion,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF0DDD5),
    onSecondaryContainer = Color(0xFF63372E),
    tertiary = Color(0xFF8A744A),
    background = Paper,
    onBackground = Ink,
    surface = PaperCard,
    onSurface = Ink,
    surfaceVariant = Color(0xFFE9E4D9),
    onSurfaceVariant = Muted,
    outline = Color(0xFFC9C1B2),
    outlineVariant = Color(0xFFDED7C9)
)

private val WanshiDark = darkColorScheme(
    primary = Color(0xFFD8B878),
    onPrimary = Color(0xFF153B30),
    primaryContainer = Color(0xFF2E5546),
    onPrimaryContainer = Color(0xFFD7EBDD),
    secondary = Color(0xFFE0A18E),
    onSecondary = Color(0xFF49251D),
    secondaryContainer = Color(0xFF3A2F1E),
    onSecondaryContainer = Color(0xFFF4D9D0),
    tertiary = Color(0xFFD2BC8B),
    background = Night,
    onBackground = PaleInk,
    surface = NightCard,
    onSurface = PaleInk,
    surfaceVariant = Color(0xFF1E2A24),
    onSurfaceVariant = Color(0xFFC0C5B9),
    outline = Color(0xFF8A744A),
    outlineVariant = Color(0xFF414B44)
)

/** Shared typography: literary serif display, highly legible sans-serif UI text. */
private val WanshiTypography = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, fontSize = 40.sp, lineHeight = 48.sp),
        displayMedium = displayMedium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, fontSize = 34.sp, lineHeight = 42.sp),
        headlineLarge = headlineLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 38.sp),
        headlineMedium = headlineMedium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 34.sp),
        headlineSmall = headlineSmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 30.sp),
        titleLarge = titleLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 28.sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
        bodyLarge = bodyLarge.copy(fontSize = 16.sp, lineHeight = 25.sp),
        bodyMedium = bodyMedium.copy(fontSize = 14.sp, lineHeight = 22.sp),
        bodySmall = bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = labelMedium.copy(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
        labelSmall = labelSmall.copy(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp)
    )
}

private val WanshiShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(11.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun WanshiTheme(content: @Composable () -> Unit) {
    // 概念图风格：深色国风水墨+鎏金描边，固定深色主题。
    val colors = WanshiDark
    MaterialTheme(
        colorScheme = colors,
        typography = WanshiTypography,
        shapes = WanshiShapes,
        content = content
    )
}
