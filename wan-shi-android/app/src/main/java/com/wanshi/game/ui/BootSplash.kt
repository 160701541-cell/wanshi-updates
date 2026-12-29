package com.wanshi.game.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay

/**
 * 开场加载进度真值: 只认真实里程碑, 不做假进度条动画。
 * 里程碑由 VillageFilamentController 实测状态喂入:
 * 引擎创建 -> Surface/SwapChain 就绪 -> 村落生成 -> 村落入场景 ->
 * 首帧真呈现(且村落已加载)。任一未到, 开场层不撤, 首帧不许白/花。
 * 切后台回来/横竖屏 SwapChain 重建时 presentedGeneration 落后,
 * 进度回落到 PRESENTING 档, 开场层短暂盖住未呈现的 Surface,
 * 类推治所有 Surface 重建花屏, 不只冷启动。
 */
object BootProgress {
    const val ENGINE = 0.15f
    const val SURFACE = 0.35f
    const val VILLAGE_GENERATED = 0.55f
    const val VILLAGE_LOADED = 0.80f
    const val PRESENTED = 1.0f

    fun of(
        engineReady: Boolean,
        surfaceReady: Boolean,
        villageGenerated: Boolean,
        villageLoaded: Boolean,
        presentedCurrentSurface: Boolean
    ): Float = when {
        presentedCurrentSurface && villageLoaded -> PRESENTED
        villageLoaded -> VILLAGE_LOADED
        villageGenerated -> VILLAGE_GENERATED
        surfaceReady -> SURFACE
        engineReady -> ENGINE
        else -> 0.05f
    }

    fun label(progress: Float): String = when {
        progress >= PRESENTED -> "入世"
        progress >= VILLAGE_LOADED -> "天地已成，推门入世"
        progress >= VILLAGE_GENERATED -> "山川落位，屋舍生烟"
        progress >= SURFACE -> "铺展山河"
        progress >= ENGINE -> "唤醒天地"
        else -> "万世开卷"
    }

    /** 开场层只在真呈现后淡出; 失败回退路径由调用方直接撤层。 */
    fun shouldDismiss(progress: Float): Boolean = progress >= PRESENTED
}

/**
 * 顶级游戏式开场层: 深色国风水墨底 + 《万世》标题 + 真实进度条。
 * 盖在 SurfaceView 之上(非 zOrderOnTop), 村落首帧真呈现后 600ms 淡入场景。
 * 进度单调不回退显示(里程碑抖动不让玩家看见进度倒退),
 * 唯 Surface 重建时允许回到 VILLAGE_LOADED 档短暂盖屏。
 */
@Composable
fun BootSplashOverlay(progress: Float, modifier: Modifier = Modifier) {
    var shown by remember { mutableFloatStateOf(0.05f) }
    LaunchedEffect(progress) {
        // 单调爬升: 里程碑跳档时平滑追赶, 不瞬跳不倒退。
        while (shown < progress) {
            shown = minOf(progress, shown + 0.02f)
            delay(16)
        }
        if (progress < shown && progress <= BootProgress.VILLAGE_LOADED) {
            shown = progress // Surface 重建盖屏档
        }
    }
    // batch2b 超时/跳过出口(审计 F5): 控制器挂起不报错时旧版永久盖屏吞触摸,
    // 只能杀进程。现每段盖屏(冷启动/Surface 重建)14 秒未呈现自动撤层,
    // 点按任意处立即跳过; 呈现后计时取消, 再次盖屏重新计时不沿用旧超时。
    var timedOut by remember { mutableStateOf(false) }
    var skipped by remember { mutableStateOf(false) }
    val presented = BootProgress.shouldDismiss(progress)
    LaunchedEffect(presented) {
        if (!presented) {
            timedOut = false
            skipped = false
            delay(14_000L)
            timedOut = true
        }
    }
    val dismiss = presented || timedOut || skipped
    val alpha by animateFloatAsState(
        targetValue = if (dismiss) 0f else 1f,
        animationSpec = tween(600),
        label = "bootSplashAlpha"
    )
    var gone by remember { mutableStateOf(false) }
    LaunchedEffect(dismiss) {
        if (dismiss) {
            delay(650)
            gone = true
        } else gone = false
    }
    if (gone) return
    Box(
        modifier
            .fillMaxSize()
            .alpha(alpha)
            // 加载期屏障: 触摸不穿透到摇杆/HUD; batch2b 点按=跳过撤层
            // (detectTapGestures 消费点按, 不穿透下层), 入世后放行。
            .pointerInput(dismiss) {
                if (!dismiss) detectTapGestures { skipped = true }
            }
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF16201C), Color(0xFF0D1210), Color(0xFF0A0E0C))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "万 世",
                color = Color(0xFFE8CD8C),
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 64.sp,
                letterSpacing = 12.sp
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "一 人 一 世 · 山 河 自 转",
                color = Color(0xFF9DB4A6),
                fontFamily = FontFamily.Serif,
                fontSize = 15.sp,
                letterSpacing = 4.sp
            )
            Spacer(Modifier.height(42.dp))
            // batch2b 进度条宽自适应: 旧版固定 420dp, 竖屏 <420dp 被裁;
            // 现取屏宽 72% 与 420dp 上限的较小值。
            BoxWithConstraints {
                val barWidth = minOf(maxWidth * 0.72f, 420.dp)
            Box(
                Modifier
                    .width(barWidth)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xFF2A3830))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(shown.coerceIn(0f, 1f))
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF8C7434), Color(0xFFE8CD8C))
                            )
                        )
                )
            }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                BootProgress.label(progress) +
                    "  " + (shown * 100).toInt() + "%",
                color = Color(0xFFF0E6D2),
                fontFamily = FontFamily.Serif,
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "加载久候可点按任意处跳过",
                color = Color(0xFF7E938A),
                fontFamily = FontFamily.Serif,
                fontSize = 12.sp
            )
        }
    }
}
