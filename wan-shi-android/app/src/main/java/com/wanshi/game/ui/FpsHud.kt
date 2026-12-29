package com.wanshi.game.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wanshi.game.render3d.FrameDiag
import com.wanshi.game.render3d.RenderDrawStats
import java.util.Locale

/**
 * 游戏内帧率 HUD（默认关，设置 → 开发者 → 性能浮层手动开启）。
 *
 * 数据全是实测，不估算不造假：
 * - FPS / 帧间隔：真实帧回调时间戳，1 秒滑动窗口；
 * - 绘 ms：IsoScene 场景生成+绘制耗时 EMA（IsoDrawStats.frameMsEma）；
 * - 批：Filament 主画面真实 draw 资产数/档位预算（RenderDrawStats，
 *   流畅50/均衡80/高110/满配160）；Filament 失败回退 Canvas 时数据过期，
 *   改读 Canvas 批数/50。超预算字变红，如实暴露。
 * UI 状态每 250ms 才刷新一次，避免 HUD 本身逐帧重组拖帧率。
 */
class FpsMeter(private val windowNanos: Long = 1_000_000_000L) {
    data class Snapshot(
        val fps: Float = 0f,
        val frameMs: Float = 0f,
        val worstMs: Float = 0f,
        val samples: Int = 0
    )

    private val stamps = ArrayDeque<Long>()

    /** 喂一帧时间戳（ns），返回当前窗口快照。纯逻辑，可单测。 */
    fun sample(frameNanos: Long): Snapshot {
        if (stamps.isNotEmpty() && frameNanos <= stamps.last()) return snapshot()
        stamps.addLast(frameNanos)
        while (stamps.size > 2 && frameNanos - stamps.first() > windowNanos) {
            stamps.removeFirst()
        }
        return snapshot()
    }

    fun snapshot(): Snapshot {
        if (stamps.size < 2) return Snapshot(samples = stamps.size)
        val spanNanos = stamps.last() - stamps.first()
        if (spanNanos <= 0) return Snapshot(samples = stamps.size)
        var worst = 0L
        var prev = stamps.first()
        for (t in stamps) {
            if (t - prev > worst) worst = t - prev
            prev = t
        }
        val intervals = stamps.size - 1
        return Snapshot(
            fps = intervals * 1_000_000_000f / spanNanos,
            frameMs = spanNanos / 1_000_000f / intervals,
            worstMs = worst / 1_000_000f,
            samples = stamps.size
        )
    }

    fun reset() = stamps.clear()
}

/** 最近一次 HUD 文本（反馈 bug 码快照带上，真机报卡顿时有数）。 */
object FpsHudState {
    @Volatile var lastText: String = "FPS --"
}

fun formatFpsHud(snap: FpsMeter.Snapshot, drawMs: Float, batches: Int,
                 budget: Int = 50): String =
    if (snap.samples < 2) "FPS -- · --ms · 批 $batches/$budget"
    else String.format(
        Locale.US, "FPS %.0f · %.1fms · 绘 %s · 批 %d/%d",
        snap.fps, snap.frameMs,
        if (drawMs > 0f) String.format(Locale.US, "%.1fms", drawMs) else "--ms",
        batches, budget
    )

/** 帧率配色：>=50 绿、>=30 黄、<30 红；batches 超本档预算同样标红。 */
fun fpsHudColor(fps: Float, batches: Int, budget: Int = 50): Color = when {
    batches > budget -> Color(0xFFFF8A7A)
    fps >= 50f -> Color(0xFF9FE8B0)
    fps >= 30f -> Color(0xFFFFD76A)
    else -> Color(0xFFFF8A7A)
}

/**
 * 调试收起态一行小字：帧率与触→帧延迟同行（用户铁律常显，只收小不删）。
 * 从两条完整文本抽关键数，抽不到如实显示 --，不造假。
 */
fun formatDebugCompact(fpsText: String, touchText: String,
                       renderReason: String = "normal"): String {
    val fps = Regex("FPS (\\d+)").find(fpsText)?.groupValues?.get(1) ?: "--"
    val touch = Regex("触→帧 (\\d+)ms").find(touchText)?.groupValues?.get(1)
    val head = if (touch != null) "FPS $fps · 触 ${touch}ms" else "FPS $fps"
    // code65: 回退原因收起态也必须常显 (code64 两 patch 合并缺陷:
    // filament 线把 reason 拼进展开文本, hud 线收起行 regex 只抽
    // FPS/触, reason 被挤掉, 真机截图无从知道为何手绘)。
    // 截断保留前 48 字, 枚举前缀 (forcedCanvas/emulatorLike/
    // filamentFailed:...) 在最前面, 截断不丢判定类别。
    return if (renderReason == "normal" || renderReason.isEmpty())
        "$head ▸" else "$head · ${renderReason.substringBefore('(').take(48)} ▸"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FpsHudOverlay(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    touchText: String = "",
    onToggle: () -> Unit = {},
    onLongPress: () -> Unit = {}
) {
    if (!enabled) return
    val meter = remember { FpsMeter() }
    var text by remember { mutableStateOf(FpsHudState.lastText) }
    var color by remember { mutableStateOf(Color(0xFFF0E6D2)) }
    LaunchedEffect(Unit) {
        var lastUiNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                val snap = meter.sample(frameNanos)
                if (frameNanos - lastUiNanos >= 250_000_000L) {
                    lastUiNanos = frameNanos
                    // Filament 新鲜数据优先; 过期(回退Canvas)读 Canvas 批数/50
                    val (batches, budget) =
                        RenderDrawStats.fresh(System.currentTimeMillis())
                            ?: (IsoDrawStats.lastFrameBatches to 50)
                    text = formatFpsHud(snap, IsoDrawStats.frameMsEma, batches, budget) +
                        // 回退原因 HUD 必可见 (fix-0827): 旧版只进 diag 文件且
                        // FrameDiag 真机默认关, 用户截图无从知道为何 Canvas。
                        if (FrameDiag.renderReason != "normal")
                            " · " + FrameDiag.renderReason else ""
                    color = fpsHudColor(snap.fps, batches, budget)
                    FpsHudState.lastText = text
                }
            }
        }
    }
    val shown = if (expanded) text else formatDebugCompact(text, touchText, FrameDiag.renderReason)
    Text(
        shown,
        color = color,
        fontSize = if (expanded) 11.sp else 9.sp,
        fontFamily = FontFamily.Monospace,
        // 收起态恒一行省略（诊断条占屏修复）；展开态异常多行全文。
        maxLines = if (!expanded) 1
            else if (FrameDiag.renderReason == "normal") 1 else 4,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .semantics { contentDescription = "帧率显示 $shown，点按展开或收起调试信息，长按复制bug码" }
            .background(
                Color(if (expanded) 0xB30D1210 else 0x800D1210),
                RoundedCornerShape(6.dp))
            .border(1.dp, Color(0x66D8B878), RoundedCornerShape(6.dp))
            .combinedClickable(onClick = onToggle, onLongClick = onLongPress)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

/**
 * diag 验收浮层 (仅 FrameDiag.enabled 时由 MainActivity 挂载, 关时不挂载
 * 不是挂载后隐藏, 真机默认画面逐像素不变)。底部两行等宽小字, frameSeq
 * 在第一行; 同帧判定走夹逼 (FrameDiag.bracketOk) 不要求 seq 等值。
 * cleanHud 落仓后须服从其不挂载 (hud 包接线, diag 行 cleanHud 字段解释缺席)。
 */
@Composable
fun DiagFrameOverlay(modifier: Modifier = Modifier) {
    var text by remember { mutableStateOf(FrameDiag.line) }
    LaunchedEffect(Unit) {
        var lastUiNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (frameNanos - lastUiNanos >= 250_000_000L) {
                    lastUiNanos = frameNanos
                    text = FrameDiag.line
                }
            }
        }
    }
    Text(
        text,
        color = Color(0xFFD8F0D8),
        fontSize = 10.sp,
        fontFamily = FontFamily.Monospace,
        maxLines = 2,
        modifier = modifier
            .semantics { contentDescription = "diag帧 $text" }
            .background(Color(0xB30D1210), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}
