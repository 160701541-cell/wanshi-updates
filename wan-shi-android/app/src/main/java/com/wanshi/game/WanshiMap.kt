package com.wanshi.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private data class WanshiMapNode(val name: String, val x: Float, val y: Float)

private val MAP_NODES = listOf(
    WanshiMapNode("北境边塞", .50f, .06f),
    WanshiMapNode("临江府", .14f, .15f),
    WanshiMapNode("修仙坊市", .86f, .15f),
    WanshiMapNode("东海渔港", .12f, .38f),
    WanshiMapNode("青河县", .50f, .31f),
    WanshiMapNode("集市", .86f, .38f),
    WanshiMapNode("镇外田地", .14f, .60f),
    WanshiMapNode("柳溪镇", .50f, .56f),
    WanshiMapNode("山中古观", .86f, .60f),
    WanshiMapNode("溪边", .14f, .85f),
    WanshiMapNode("山林", .50f, .88f),
    WanshiMapNode("南疆药谷", .86f, .85f)
)

/** 图外生活场所 -> 图上归属节点 (map-land-1222: 旧版在医馆等处打开地图无定位标记)。 */
private val OFF_MAP_PARENT = mapOf(
    "医馆" to "柳溪镇", "作坊" to "柳溪镇", "书斋" to "柳溪镇",
    "静室" to "柳溪镇", "住处" to "柳溪镇"
)

/**
 * 精致舆图 (map-land-1222 施工, 对标大镖客2/GTA/燕云地图可读性):
 * - 官道单一真值: 只画 Travel.roadPairs, 不再手写 roadBy
 *   (旧图画了不存在的古观-南疆/集市-古观, 漏青河-山林等四条真路);
 * - 已选目的地高亮 Travel.shortestPath 真实路线;
 * - 绘图区内缩留边: 标签钳位不出界, 图例/指北/比例尺不压节点;
 * - 双指缩放 1x-2.5x + 拖动平移 (钳位), 放大后出现「复位」;
 * - 指北针带「北」, 比例尺按 青河县-柳溪镇 步行180分钟 标定;
 * - 当前在图外场所时归属节点打定位环 + 顶部提示条。
 * 程序化宣纸底图, AI 图不入游戏; 示意拓扑不冒充测绘。
 */
@Composable
fun WanshiRegionalMap(
    currentLocation: String,
    onSelect: (String) -> Unit,
    selectedLocation: String? = null,
    questLocation: String? = null,
    fillHeight: Boolean = false,
    modifier: Modifier = Modifier
) {
    val nodes = MAP_NODES
    val nodeNames = remember { nodes.map { it.name }.toSet() }
    val roads = remember { Travel.roadPairs(nodeNames) }
    val currentNode = currentLocation.takeIf { it in nodeNames }
        ?: OFF_MAP_PARENT[currentLocation]
    val routePath = remember(currentLocation, selectedLocation) {
        if (selectedLocation == null) emptyList()
        else Travel.shortestPath(currentLocation, selectedLocation)
            .filter { it in nodeNames }
    }
    val routeEdges = remember(routePath) {
        routePath.zipWithNext().map { (a, b) -> if (a < b) a to b else b to a }.toSet()
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 2.5f)
        val limit = 420f * (scale - 1f)
        panX = (panX + panChange.x).coerceIn(-limit, limit)
        panY = (panY + panChange.y).coerceIn(-limit, limit)
        if (scale <= 1.01f) { panX = 0f; panY = 0f }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFFE4D6B4), RoundedCornerShape(18.dp))
            .semantics { contentDescription = "山河舆图，双指可缩放拖动" }
    ) {
        val mapWidth = maxWidth
        val mapHeight: Dp = if (fillHeight) maxHeight else (mapWidth * 0.74f).coerceIn(300.dp, 460.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .height(mapHeight)
                .transformable(transformState)
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale; scaleY = scale
                        translationX = panX; translationY = panY
                    }
            ) {
                val padX = 46.dp; val padTop = 30.dp; val padBottom = 46.dp
                fun px(x: Float): Dp = padX + (mapWidth - padX * 2) * x
                fun py(y: Float): Dp = padTop + (mapHeight - padTop - padBottom) * y

                Canvas(Modifier.fillMaxSize()) {
                    val w = size.width; val h = size.height
                    val left = padX.toPx(); val top = padTop.toPx()
                    val plotW = w - left * 2; val plotH = h - top - padBottom.toPx()
                    fun ox(x: Float) = left + plotW * x
                    fun oy(y: Float) = top + plotH * y

                    drawRect(Color(0xFFE4D6B4), size = size)
                    drawRect(Color(0xFFD9C69A), Offset(0f, h * 0.55f), Size(w, h * 0.45f))
                    drawCircle(Color(0xFFB9C49A).copy(alpha = 0.55f), w * 0.20f, Offset(w * 0.16f, h * 0.72f))
                    drawCircle(Color(0xFFA8BC96).copy(alpha = 0.5f), w * 0.17f, Offset(w * 0.86f, h * 0.78f))
                    drawCircle(Color(0xFFCDBE96).copy(alpha = 0.6f), w * 0.15f, Offset(w * 0.5f, h * 0.14f))
                    drawRect(Color(0xFF8A744A), Offset(6f, 6f), Size(w - 12f, h - 12f), style = Stroke(2f))
                    drawRect(Color(0xFF8A744A).copy(alpha = .55f), Offset(12f, 12f), Size(w - 24f, h - 24f), style = Stroke(1f))
                    for (i in 0 until 70) {
                        val tx = SceneDynamics.hash01(i * 41 + 3) * w
                        val ty = h * 0.55f + SceneDynamics.hash01(i * 59 + 11) * h * 0.40f
                        drawCircle(Color(0xFF6E8A5E).copy(alpha = 0.65f), 4.5f, Offset(tx, ty))
                    }
                    for (i in 0 until 26) {
                        val mx = SceneDynamics.hash01(i * 37 + 5) * w
                        val my = SceneDynamics.hash01(i * 53 + 9) * h * 0.82f
                        val ms = 14f + SceneDynamics.hash01(i * 71) * 26f
                        if (nodes.any { abs(ox(it.x) - mx) < 52f && abs(oy(it.y) - my) < 30f }) continue
                        val path = Path().apply {
                            moveTo(mx - ms, my); lineTo(mx, my - ms * 0.9f); lineTo(mx + ms, my); close()
                        }
                        drawPath(path, Color(0xFF8A9A7A).copy(alpha = 0.55f))
                        drawPath(path, Color(0xFF5A6A4E).copy(alpha = 0.5f), style = Stroke(width = 1.6f))
                    }
                    val river = Path().apply {
                        moveTo(ox(0.02f), oy(0.98f))
                        cubicTo(ox(0.28f), oy(0.72f), ox(0.34f), oy(0.44f), ox(0.56f), oy(0.28f))
                        cubicTo(ox(0.72f), oy(0.16f), ox(0.86f), oy(0.10f), ox(0.99f), oy(0.02f))
                    }
                    drawPath(river, Color(0xFF7FA8AA).copy(alpha = 0.65f),
                        style = Stroke(width = 9f, cap = StrokeCap.Round))

                    fun roadPath(a: WanshiMapNode, b: WanshiMapNode): Path {
                        val mx = (a.x + b.x) / 2f + (b.y - a.y) * 0.12f
                        val my = (a.y + b.y) / 2f - (b.x - a.x) * 0.10f
                        return Path().apply {
                            moveTo(ox(a.x), oy(a.y))
                            quadraticBezierTo(ox(mx), oy(my), ox(b.x), oy(b.y))
                        }
                    }
                    val byName = nodes.associateBy { it.name }
                    roads.forEach { (a, b) ->
                        val p = roadPath(byName.getValue(a), byName.getValue(b))
                        if ((a to b) in routeEdges) {
                            drawPath(p, Color(0xFF8C3B2E).copy(alpha = .9f),
                                style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round))
                        }
                        drawPath(p, Color(0xFFA68F62),
                            style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round))
                        drawPath(p, Color(0xFFF0E6D2).copy(alpha = .85f),
                            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round,
                                pathEffect = androidx.compose.ui.graphics.PathEffect
                                    .dashPathEffect(floatArrayOf(10f, 8f))))
                    }

                    nodes.forEach { node ->
                        val center = Offset(ox(node.x), oy(node.y))
                        val isCurrent = node.name == currentNode
                        val isSelected = node.name == selectedLocation
                        drawCircle(Color(0xFFF7EFDA), 7.dp.toPx(), center)
                        if (isSelected) drawCircle(
                            Color(0xFFD8B878).copy(alpha = .30f), 11.dp.toPx(), center)
                        if (isCurrent) {
                            drawCircle(Color(0xFFD8B878).copy(alpha = .35f), 13.dp.toPx(), center)
                            drawCircle(Color(0xFF8C3B2E), 10.dp.toPx(), center,
                                style = Stroke(width = 2.dp.toPx()))
                        }
                        if (node.name == questLocation) {
                            val qs = 9.dp.toPx()
                            val diamond = Path().apply {
                                moveTo(center.x, center.y - qs - 10.dp.toPx())
                                lineTo(center.x + qs * 0.7f, center.y - 10.dp.toPx())
                                lineTo(center.x, center.y + qs - 10.dp.toPx())
                                lineTo(center.x - qs * 0.7f, center.y - 10.dp.toPx()); close()
                            }
                            drawPath(diamond, Color(0xFFFFD76A))
                        }
                        if (isCurrent) {
                            val arrow = Path().apply {
                                moveTo(center.x, center.y - 12.dp.toPx())
                                lineTo(center.x + 6.dp.toPx(), center.y + 4.dp.toPx())
                                lineTo(center.x, center.y)
                                lineTo(center.x - 6.dp.toPx(), center.y + 4.dp.toPx()); close()
                            }
                            drawPath(arrow, Color.White)
                        }
                        drawCircle(
                            color = when {
                                isCurrent -> Color(0xFF8C3B2E)
                                isSelected -> Color(0xFFB8860B)
                                else -> Color(0xFF5A6A4E)
                            },
                            radius = if (isCurrent) 6.dp.toPx()
                                else if (isSelected) 5.dp.toPx() else 4.dp.toPx(),
                            center = center
                        )
                    }

                    // 比例尺: 青河县(.31)->柳溪镇(.56) 纵距=步行180分钟, 三分之一=一时辰
                    val scaleLen = plotH * (0.56f - 0.31f) / 3f
                    val sx = w - 24f - scaleLen; val sy = h - 30f
                    drawLine(Color(0xFF5A4A2E), Offset(sx, sy), Offset(sx + scaleLen, sy), 3f)
                    drawLine(Color(0xFF5A4A2E), Offset(sx, sy - 6f), Offset(sx, sy + 6f), 3f)
                    drawLine(Color(0xFF5A4A2E), Offset(sx + scaleLen, sy - 6f),
                        Offset(sx + scaleLen, sy + 6f), 3f)
                }

                Text(
                    "北 ▲", color = Color(0xFF8C3B2E),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 14.dp)
                )
                Text(
                    "一时辰脚程", color = Color(0xFF5A4A2E),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(bottom = 8.dp, end = 16.dp)
                )

                nodes.forEach { node ->
                    val isCurrent = node.name == currentNode
                    val isSelected = node.name == selectedLocation
                    val labelW = 84.dp
                    val labelX = (px(node.x) - labelW / 2)
                        .coerceIn(4.dp, mapWidth - labelW - 4.dp)
                    val labelY = (py(node.y) - 15.dp)
                        .coerceIn(4.dp, mapHeight - 34.dp)
                    Surface(
                        onClick = { onSelect(node.name) },
                        modifier = Modifier
                            .offset(x = labelX, y = labelY)
                            .width(labelW)
                            .heightIn(min = 30.dp)
                            .semantics(mergeDescendants = true) {
                                // cd 须与消费者精确匹配("目的地"+地名); 状态/步行分钟
                                // 移 stateDescription, 拼进 cd 会让精确查找恒失败。
                                contentDescription = "目的地" + node.name
                                stateDescription = buildString {
                                    if (isCurrent) append("你在此地")
                                    if (isSelected) append("已选中")
                                    Travel.baseMinutes(currentLocation, node.name)
                                        ?.let { append("步行约"); append(it); append("分钟") }
                                }
                            },
                        shape = RoundedCornerShape(9.dp),
                        color = when {
                            isCurrent -> Color(0xE62E3B33)
                            isSelected -> Color(0xF02A3C30)
                            else -> Color(0xD9101613)
                        },
                        contentColor = if (isCurrent || isSelected)
                            Color(0xFFD8B878) else Color(0xFFF0E6D2),
                        shadowElevation = if (isCurrent || isSelected) 5.dp else 1.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 2.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when {
                                    isCurrent -> "◎"
                                    node.name.contains("府") || node.name.contains("县") -> "城"
                                    node.name.contains("坊市") || node.name.contains("集市") -> "市"
                                    node.name.contains("古观") -> "观"
                                    node.name.contains("边塞") -> "塞"
                                    node.name.contains("渔港") -> "港"
                                    node.name.contains("药谷") -> "谷"
                                    else -> "镇"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1, softWrap = false, textAlign = TextAlign.Center
                            )
                            Text(
                                text = node.name,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1, softWrap = false, textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            if (currentLocation !in nodeNames) {
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                    shape = RoundedCornerShape(7.dp),
                    color = Color(0xE62E3B33)
                ) {
                    Text(
                        "◎ 你在$currentLocation（${currentNode ?: "图外"}一带）",
                        color = Color(0xFFD8B878),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
            // 按钮缩放保底 (双指之外) + 复位, 触控>=48dp
            androidx.compose.foundation.layout.Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 10.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)
            ) {
                listOf<Pair<String, () -> Unit>>(
                    "+" to { scale = (scale * 1.3f).coerceIn(1f, 2.5f) },
                    "−" to { scale = (scale / 1.3f).coerceIn(1f, 2.5f)
                        if (scale <= 1.01f) { panX = 0f; panY = 0f } },
                    "复位" to { scale = 1f; panX = 0f; panY = 0f }
                ).forEach { (label, act) ->
                    Surface(onClick = act,
                        modifier = Modifier
                            .semantics { contentDescription = "地图缩放" + label },
                        shape = RoundedCornerShape(9.dp), color = Color(0xE62E3B33)) {
                        Text(label, color = Color(0xFFF0E6D2),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
                    }
                }
            }
            Surface(
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 8.dp),
                shape = RoundedCornerShape(7.dp),
                color = Color(0xE6F7EFDA)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("┄ 官道", style = MaterialTheme.typography.labelSmall, color = Color(0xFF5A4A2E))
                    if (routeEdges.isNotEmpty()) Text(
                        "━ 已选路线", style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF8C3B2E))
                    Text("〰 溪流", style = MaterialTheme.typography.labelSmall, color = Color(0xFF5A4A2E))
                    Text("◎ 你在此地", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8C3B2E))
                    if (questLocation != null) Text("◆ 任务目标",
                        style = MaterialTheme.typography.labelSmall, color = Color(0xFF8C6A1E))
                }
            }
        }
    }
}
