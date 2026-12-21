package com.wanshi.game.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * 屏幕反馈检测（用户要求真机看触摸反馈样子，默认开、可在设置/菜单关）。
 *
 * 录屏抽帧实锤：旧画面只有摇杆/技能键，看不见手指落点落在哪一区、
 * 也没有帧率与延迟数字，卡顿和误触只能靠感觉骂。本层补齐：
 * - 触摸点显示：每根手指圆环+十字+编号+轨迹，松手后短暂残影；
 * - 分区高亮：摇杆/镜头/动作弧/右竖排/顶栏/舆图/点选区边框+标签，
 *   手指落入的区高亮，一眼看出误触落在哪；
 * - 触→帧延迟 ms：触摸事件时间戳（uptimeMillis）到下一帧回调
 *   （withFrameNanos）的实测差，近似输入到画面响应（不含显示扫描，
 *   如实标注不冒充全链路延迟）；显示最近/均值/p95；
 * - 与帧率 HUD 联动：面板同排在 FPS 下方并带 FPS 文本，
 *   反馈 bug 码快照同时带 fps 与 touch 两组数。
 * 观察走 Initial pass 且不消费事件，绝不抢摇杆/镜头/按钮的触摸。
 */

/** 触→帧延迟统计（纯逻辑，可单测）。 */
class TouchLatencyTracker(private val capacity: Int = 60) {
    data class Stats(
        val lastMs: Float = -1f,
        val avgMs: Float = -1f,
        val p95Ms: Float = -1f,
        val maxMs: Float = -1f,
        val samples: Int = 0
    )

    private var pendingTouchUptimeMs: Long = -1L
    private val samplesMs = ArrayDeque<Float>()

    /** 记录一次触摸事件时间（按下/移动均可，只保留最新待测）。 */
    fun recordTouch(uptimeMs: Long) {
        if (uptimeMs > 0) pendingTouchUptimeMs = uptimeMs
    }

    /**
     * 一帧回调到达：若有待测触摸，算触→帧延迟并入样本。
     * frameNanos 与 uptimeMillis 同为开机单调时钟，可直接相减。
     * 返回本次延迟 ms，无待测或时钟异常返回 -1。
     */
    fun onFrame(frameNanos: Long): Float {
        val touchMs = pendingTouchUptimeMs
        if (touchMs < 0) return -1f
        pendingTouchUptimeMs = -1L
        val latencyMs = frameNanos / 1_000_000f - touchMs
        if (latencyMs < 0f || latencyMs > 5_000f) return -1f
        samplesMs.addLast(latencyMs)
        while (samplesMs.size > capacity) samplesMs.removeFirst()
        return latencyMs
    }

    fun stats(): Stats {
        if (samplesMs.isEmpty()) return Stats()
        val sorted = samplesMs.sorted()
        val p95Idx = ((sorted.size - 1) * 0.95f).toInt().coerceIn(0, sorted.size - 1)
        return Stats(
            lastMs = samplesMs.last(),
            avgMs = samplesMs.average().toFloat(),
            p95Ms = sorted[p95Idx],
            maxMs = sorted.last(),
            samples = samplesMs.size
        )
    }

    fun reset() {
        pendingTouchUptimeMs = -1L
        samplesMs.clear()
    }
}

fun touchZoneLabel(zone: InputController.Zone): String = when (zone) {
    InputController.Zone.JOYSTICK -> "摇杆"
    InputController.Zone.CAMERA -> "镜头"
    InputController.Zone.ACTION_ARC -> "动作弧"
    InputController.Zone.RIGHT_RAIL -> "右竖排"
    InputController.Zone.TOP_BAR -> "顶栏"
    InputController.Zone.MINIMAP -> "舆图"
    InputController.Zone.SCENE_TAP -> "点选"
}

fun formatTouchFeedback(stats: TouchLatencyTracker.Stats, activePoints: Int, zones: List<String>): String {
    val zoneText = if (zones.isEmpty()) "无触点" else zones.distinct().joinToString("/")
    return if (stats.samples == 0) "触→帧 --ms · 点$activePoints · $zoneText"
    else String.format(
        Locale.US, "触→帧 %.0fms · 均%.0f · p95 %.0f · 点%d · %s",
        stats.lastMs, stats.avgMs, stats.p95Ms, activePoints, zoneText
    )
}

/** 延迟配色：<33ms 绿（约2帧内）、<66 黄、其余红。 */
fun touchLatencyColor(lastMs: Float): Color = when {
    lastMs < 0f -> Color(0xFFF0E6D2)
    lastMs < 33f -> Color(0xFF9FE8B0)
    lastMs < 66f -> Color(0xFFFFD76A)
    else -> Color(0xFFFF8A7A)
}

/** 最近一次触摸反馈文本（反馈 bug 码快照带上）。 */
object TouchFeedbackState {
    @Volatile var lastText: String = "触→帧 --ms"
}

data class TouchPointUi(
    val id: Long,
    val pos: Offset,
    val zone: InputController.Zone,
    val pressed: Boolean,
    val releasedAtNanos: Long = 0L,
    val trail: List<Offset> = emptyList()
)

/** 触摸反馈状态：观察器写入、覆盖层绘制，version 驱动重绘。 */
class TouchFeedbackHolder {
    var version by mutableStateOf(0)
        private set
    var panelText by mutableStateOf(TouchFeedbackState.lastText)
        private set
    var panelColor by mutableStateOf(Color(0xFFF0E6D2))
        private set

    val tracker = TouchLatencyTracker()
    private val points = LinkedHashMap<Long, TouchPointUi>()
    private var lastPanelNanos = 0L

    fun pointsSnapshot(): List<TouchPointUi> = points.values.toList()

    fun onPointerEvent(event: PointerEvent, size: IntSize, density: Float) {
        if (size.width <= 0 || size.height <= 0 || density <= 0f) return
        val wDp = size.width / density
        val hDp = size.height / density
        var changed = false
        for (change in event.changes) {
            val id = change.id.value
            val zone = InputController.zoneAt(
                change.position.x / density, change.position.y / density, wDp, hDp
            )
            if (change.pressed) {
                tracker.recordTouch(change.uptimeMillis)
                val prev = points[id]
                val trail = ((prev?.trail ?: emptyList()) + change.position).takeLast(14)
                points[id] = TouchPointUi(id, change.position, zone, pressed = true, trail = trail)
                changed = true
            } else if (points.containsKey(id)) {
                val prev = points.getValue(id)
                points[id] = prev.copy(
                    pos = change.position, zone = zone, pressed = false,
                    releasedAtNanos = System.nanoTime()
                )
                changed = true
            }
        }
        if (changed) version++
    }

    /** 每帧调用：结算延迟、清残影、节流刷新面板文字（100ms）。 */
    fun onFrame(frameNanos: Long) {
        tracker.onFrame(frameNanos)
        val now = System.nanoTime()
        val expired = points.values.filter {
            !it.pressed && now - it.releasedAtNanos > 350_000_000L
        }.map { it.id }
        if (expired.isNotEmpty()) {
            expired.forEach { points.remove(it) }
            version++
        }
        if (frameNanos - lastPanelNanos >= 100_000_000L) {
            lastPanelNanos = frameNanos
            val active = points.values.filter { it.pressed }
            val text = formatTouchFeedback(
                tracker.stats(), active.size, active.map { touchZoneLabel(it.zone) }
            )
            if (text != panelText) {
                panelText = text
                panelColor = touchLatencyColor(tracker.stats().lastMs)
                TouchFeedbackState.lastText = text
            }
        }
    }
}

/**
 * 挂在主场景容器上的触摸观察器：Initial pass 只看不消费，
 * 摇杆/镜头/按钮照常收到事件（防误触屏障逻辑不受影响）。
 */
fun Modifier.observeTouchFeedback(holder: TouchFeedbackHolder, enabled: Boolean): Modifier =
    if (!enabled) this else pointerInput(holder, enabled) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                holder.onPointerEvent(event, size, density)
            }
        }
    }

data class ZoneRect(
    val zone: InputController.Zone,
    val leftDp: Float, val topDp: Float, val rightDp: Float, val bottomDp: Float
)

/** 分区矩形（dp）与 InputController.zoneAt 同口径，改分区只改一处规格。 */
fun touchZoneRects(wDp: Float, hDp: Float): List<ZoneRect> = listOf(
    ZoneRect(InputController.Zone.TOP_BAR, 0f, 0f, wDp, HUDLayout.TOP_BAR_DP),
    ZoneRect(
        InputController.Zone.MINIMAP, 0f, HUDLayout.TOP_BAR_DP,
        HUDLayout.MINIMAP_DP + 16f, HUDLayout.TOP_BAR_DP + HUDLayout.MINIMAP_DP + 16f
    ),
    ZoneRect(
        InputController.Zone.RIGHT_RAIL, wDp - HUDLayout.RIGHT_RAIL_WIDTH_DP - 8f,
        HUDLayout.TOP_BAR_DP, wDp, 330f
    ),
    ZoneRect(
        InputController.Zone.JOYSTICK, 0f, hDp - HUDLayout.JOYSTICK_ZONE_HEIGHT_DP,
        wDp * HUDLayout.JOYSTICK_ZONE_WIDTH_FRACTION, hDp
    ),
    ZoneRect(
        InputController.Zone.ACTION_ARC, wDp - HUDLayout.ACTION_ARC_DP - 10f,
        hDp - HUDLayout.ACTION_ARC_DP - 10f, wDp, hDp
    ),
    ZoneRect(
        InputController.Zone.CAMERA, wDp * 0.5f, HUDLayout.TOP_BAR_DP,
        wDp - HUDLayout.RIGHT_RAIL_WIDTH_DP - 8f, hDp - HUDLayout.ACTION_ARC_DP - 10f
    ),
    ZoneRect(
        InputController.Zone.SCENE_TAP, HUDLayout.MINIMAP_DP + 16f, HUDLayout.TOP_BAR_DP,
        wDp * 0.5f, hDp - HUDLayout.JOYSTICK_ZONE_HEIGHT_DP
    )
)

private fun zoneColor(zone: InputController.Zone): Color = when (zone) {
    InputController.Zone.JOYSTICK -> Color(0xFF4FD8C8)
    InputController.Zone.CAMERA -> Color(0xFF7AB8FF)
    InputController.Zone.ACTION_ARC -> Color(0xFFFF9A6A)
    InputController.Zone.RIGHT_RAIL -> Color(0xFFFFD76A)
    InputController.Zone.TOP_BAR -> Color(0xFFC9B58A)
    InputController.Zone.MINIMAP -> Color(0xFF9FE8B0)
    InputController.Zone.SCENE_TAP -> Color(0xFFD8A8FF)
}

/**
 * 覆盖层：触摸延迟数字小字(默认开可关) + 测试分区框(默认关隐藏)。
 * 2026-12-17用户判定: 测试框隐藏, 帧率/触摸数字保留小字可关。
 * 无 pointerInput 不拦截触摸；数字面板与 FPS HUD 同列联动显示。
 */
@Composable
fun TouchFeedbackOverlay(
    holder: TouchFeedbackHolder,
    enabled: Boolean,
    fpsText: String?,
    modifier: Modifier = Modifier,
    showZones: Boolean = false,
    showPanel: Boolean = true
) {
    if (!enabled && !showZones) return
    LaunchedEffect(holder) {
        while (true) {
            withFrameNanos { frameNanos -> holder.onFrame(frameNanos) }
        }
    }
    val version = holder.version
    val points = holder.pointsSnapshot()
    Box(modifier.fillMaxSize()) {
        if (showZones) Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION") version // 读 version 驱动重绘
            val wDp = size.width / density
            val hDp = size.height / density
            val activeZones = points.filter { it.pressed }.map { it.zone }.toSet()
            val labelPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                textSize = 11f * density
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            for (rect in touchZoneRects(wDp, hDp)) {
                val color = zoneColor(rect.zone)
                val active = rect.zone in activeZones
                val topLeft = Offset(rect.leftDp * density, rect.topDp * density)
                val rectSize = Size(
                    (rect.rightDp - rect.leftDp).coerceAtLeast(0f) * density,
                    (rect.bottomDp - rect.topDp).coerceAtLeast(0f) * density
                )
                if (rectSize.width <= 0f || rectSize.height <= 0f) continue
                drawRect(
                    color = color.copy(alpha = if (active) 0.16f else 0.04f),
                    topLeft = topLeft, size = rectSize
                )
                drawRect(
                    color = color.copy(alpha = if (active) 0.95f else 0.35f),
                    topLeft = topLeft, size = rectSize,
                    style = Stroke(width = if (active) 2.5f * density else 1f * density)
                )
                labelPaint.color = android.graphics.Color.argb(
                    if (active) 255 else 170,
                    (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt()
                )
                drawContext.canvas.nativeCanvas.drawText(
                    touchZoneLabel(rect.zone),
                    topLeft.x + 4f * density, topLeft.y + 14f * density, labelPaint
                )
            }
            for (point in points) {
                val color = zoneColor(point.zone)
                val alpha = if (point.pressed) 1f else 0.45f
                if (point.trail.size > 1) {
                    val path = Path().apply {
                        moveTo(point.trail.first().x, point.trail.first().y)
                        point.trail.drop(1).forEach { lineTo(it.x, it.y) }
                    }
                    drawPath(path, color.copy(alpha = 0.55f * alpha),
                        style = Stroke(width = 2f * density))
                }
                drawCircle(color.copy(alpha = 0.22f * alpha), 26f * density, point.pos)
                drawCircle(color.copy(alpha = alpha), 26f * density, point.pos,
                    style = Stroke(width = 2.5f * density))
                drawCircle(Color.White.copy(alpha = alpha), 3f * density, point.pos)
                val cross = 34f * density
                drawLine(color.copy(alpha = alpha),
                    Offset(point.pos.x - cross, point.pos.y),
                    Offset(point.pos.x + cross, point.pos.y), 1.5f * density)
                drawLine(color.copy(alpha = alpha),
                    Offset(point.pos.x, point.pos.y - cross),
                    Offset(point.pos.x, point.pos.y + cross), 1.5f * density)
                labelPaint.color = android.graphics.Color.WHITE
                drawContext.canvas.nativeCanvas.drawText(
                    "#${point.id} ${touchZoneLabel(point.zone)}",
                    point.pos.x + 30f * density, point.pos.y - 30f * density, labelPaint
                )
            }
        }
        // 收起态只藏数字面板，holder 照常采样，bug码里的触摸数不 stale。
        if (enabled && showPanel) Text(
            text = holder.panelText,
            color = holder.panelColor,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            modifier = Modifier.align(Alignment.TopStart)
                .padding(start = 12.dp,
                    top = HudLayoutV2.debugTouchTopDp(!fpsText.isNullOrBlank()).dp)
                .semantics { contentDescription = "屏幕反馈检测 ${holder.panelText}" }
                .background(Color(0xB30D1210), RoundedCornerShape(6.dp))
                .border(1.dp, Color(0x66D8B878), RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
