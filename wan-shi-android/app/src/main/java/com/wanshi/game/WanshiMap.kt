package com.wanshi.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

private data class WanshiMapNode(
    val name: String,
    val x: Float,
    val y: Float
)

/**
 * A stylized, explicitly schematic regional map. It communicates route topology,
 * nearby settlements and the player's current position without pretending to be
 * a geographically surveyed map.
 */
@Composable
fun WanshiRegionalMap(
    currentLocation: String,
    onSelect: (String) -> Unit,
    selectedLocation: String? = null,
    modifier: Modifier = Modifier
) {
    val nodes = listOf(
        WanshiMapNode("北境边塞", .50f, .08f),
        WanshiMapNode("临江府", .16f, .16f),
        WanshiMapNode("修仙坊市", .84f, .16f),
        WanshiMapNode("东海渔港", .13f, .38f),
        WanshiMapNode("青河县", .50f, .32f),
        WanshiMapNode("集市", .85f, .38f),
        WanshiMapNode("镇外田地", .16f, .60f),
        WanshiMapNode("柳溪镇", .50f, .56f),
        WanshiMapNode("山中古观", .84f, .60f),
        WanshiMapNode("溪边", .16f, .84f),
        WanshiMapNode("山林", .50f, .88f),
        WanshiMapNode("南疆药谷", .84f, .84f)
    )
    val roadColor = MaterialTheme.colorScheme.outline.copy(alpha = .72f)
    val riverColor = Color(0xFF7FA8AA).copy(alpha = .48f)
    val markerSurface = MaterialTheme.colorScheme.surface
    val currentMarker = MaterialTheme.colorScheme.primary

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(340.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(18.dp))
    ) {
        // 程序化古地图底图：宣纸底 + 山峦 + 河流（AI 图不入游戏）。
        Canvas(Modifier.matchParentSize()) {
            val w = size.width; val h = size.height
            drawRect(Color(0xFFE4D6B4), size = size)
            // 地形色块:平原/丘陵/林地/水乡,不再一张平纸
            drawRect(Color(0xFFD9C69A), Offset(0f, h * 0.55f), androidx.compose.ui.geometry.Size(w, h * 0.45f))
            drawCircle(Color(0xFFB9C49A).copy(alpha = 0.55f), w * 0.20f, Offset(w * 0.16f, h * 0.72f))
            drawCircle(Color(0xFFA8BC96).copy(alpha = 0.5f), w * 0.17f, Offset(w * 0.86f, h * 0.78f))
            drawCircle(Color(0xFFCDBE96).copy(alpha = 0.6f), w * 0.15f, Offset(w * 0.5f, h * 0.14f))
            for (i in 0 until 70) { // 林地树点
                val tx = com.wanshi.game.SceneDynamics.hash01(i * 41 + 3) * w
                val ty = h * 0.55f + com.wanshi.game.SceneDynamics.hash01(i * 59 + 11) * h * 0.42f
                drawCircle(Color(0xFF6E8A5E).copy(alpha = 0.65f), 4.5f, Offset(tx, ty))
            }
            // 指北针
            val compass = Path().apply {
                moveTo(w - 34f, 16f); lineTo(w - 24f, 44f); lineTo(w - 34f, 38f); lineTo(w - 44f, 44f); close()
            }
            drawPath(compass, Color(0xFF8C3B2E))
            drawCircle(Color(0xFF8A744A), 17f, Offset(w - 34f, 34f), style = Stroke(width = 1.6f))
            for (i in 0 until 26) {
                val mx = com.wanshi.game.SceneDynamics.hash01(i * 37 + 5) * w
                val my = com.wanshi.game.SceneDynamics.hash01(i * 53 + 9) * h
                val ms = 14f + com.wanshi.game.SceneDynamics.hash01(i * 71) * 26f
                val path = Path().apply {
                    moveTo(mx - ms, my); lineTo(mx, my - ms * 0.9f); lineTo(mx + ms, my); close()
                }
                drawPath(path, Color(0xFF8A9A7A).copy(alpha = 0.55f))
                drawPath(path, Color(0xFF5A6A4E).copy(alpha = 0.5f),
                    style = Stroke(width = 1.6f))
            }
            val river = Path().apply {
                moveTo(w * 0.08f, h * 0.95f)
                cubicTo(w * 0.3f, h * 0.7f, w * 0.35f, h * 0.45f, w * 0.55f, h * 0.3f)
                cubicTo(w * 0.72f, h * 0.18f, w * 0.85f, h * 0.12f, w * 0.98f, h * 0.05f)
            }
            drawPath(river, Color(0xFF7FA8AA).copy(alpha = 0.65f),
                style = Stroke(width = 9f, cap = StrokeCap.Round))
        }
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(w * .06f, h * .55f)
                cubicTo(w * .25f, h * .42f, w * .22f, h * .18f, w * .40f, h * .02f)
                cubicTo(w * .58f, h * .18f, w * .52f, h * .54f, w * .72f, h * .98f)
            }
            drawPath(p, riverColor, style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round))

            fun road(x1: Float, y1: Float, x2: Float, y2: Float) {
                // 官道弯曲+虚线中线,不再节点直连线
                val mx = (x1 + x2) / 2f + (y2 - y1) * 0.12f
                val my = (y1 + y2) / 2f - (x2 - x1) * 0.10f
                val p = Path().apply {
                    moveTo(w * x1, h * y1)
                    quadraticBezierTo(w * mx, h * my, w * x2, h * y2)
                }
                drawPath(p, Color(0xFFA68F62), style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round))
                drawPath(p, Color(0xFFF0E6D2).copy(alpha = .85f),
                    style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
            }
            fun roadBy(a: String, b: String) {
                val na = nodes.first { it.name == a }; val nb = nodes.first { it.name == b }
                road(na.x, na.y, nb.x, nb.y)
            }
            roadBy("北境边塞", "青河县"); roadBy("临江府", "青河县")
            roadBy("青河县", "修仙坊市"); roadBy("东海渔港", "临江府")
            roadBy("青河县", "柳溪镇"); roadBy("镇外田地", "柳溪镇")
            roadBy("柳溪镇", "集市"); roadBy("柳溪镇", "溪边")
            roadBy("溪边", "山林"); roadBy("山林", "山中古观")
            roadBy("山中古观", "南疆药谷"); roadBy("集市", "山中古观")

            nodes.forEach { node ->
                val center = Offset(w * node.x, h * node.y)
                drawCircle(
                    color = markerSurface,
                    radius = 7.dp.toPx(),
                    center = center
                )
                val isSelected = node.name == selectedLocation
                if (isSelected) {
                    drawCircle(
                        color = Color(0xFFD8B878).copy(alpha = .24f),
                        radius = 10.dp.toPx(),
                        center = center
                    )
                }
                if (node.name == currentLocation) {
                    drawCircle(Color(0xFFD8B878).copy(alpha = .35f), 13.dp.toPx(), center)
                    drawCircle(Color(0xFFD8B878), 10.dp.toPx(), center,
                        style = Stroke(width = 2.dp.toPx()))
                }
                drawCircle(
                    color = when {
                        node.name == currentLocation -> Color(0xFF8C3B2E)
                        isSelected -> Color(0xFFD8B878)
                        else -> Color(0xFF5A6A4E)
                    },
                    radius = if (node.name == currentLocation) 6.dp.toPx()
                        else if (isSelected) 5.dp.toPx() else 4.dp.toPx(),
                    center = center
                )
            }
        }

        nodes.forEach { node ->
            val isCurrent = node.name == currentLocation
            val isSelected = node.name == selectedLocation
            Surface(
                onClick = { onSelect(node.name) },
                modifier = Modifier
                    .offset(x = maxWidth * node.x - 39.dp, y = maxHeight * node.y - 13.dp)
                    .width(78.dp)
                    .semantics { contentDescription = "目的地" + node.name },
                shape = RoundedCornerShape(9.dp),
                color = when {
                    isCurrent -> Color(0xE62E3B33)
                    isSelected -> Color(0xF02A3C30)
                    else -> Color(0xD9101613)
                },
                contentColor = if (isCurrent || isSelected) Color(0xFFD8B878) else Color(0xFFF0E6D2),
                shadowElevation = if (isCurrent || isSelected) 5.dp else 1.dp
            ) {
              Row(modifier = Modifier.padding(horizontal = 2.dp, vertical = 5.dp),
                  horizontalArrangement = Arrangement.Center,
                  verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = (when {
                        isCurrent -> "◎ "
                        node.name.contains("府") || node.name.contains("县") -> "城 "
                        node.name.contains("坊市") || node.name.contains("集市") -> "市 "
                        node.name.contains("古观") -> "观 "
                        node.name.contains("边塞") -> "塞 "
                        node.name.contains("渔港") -> "港 "
                        node.name.contains("药谷") -> "谷 "
                        else -> "镇 "
                    }).trim(),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, softWrap = false,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, softWrap = false,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
              }
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
            shape = RoundedCornerShape(7.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = .92f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("┄ 官道", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("〰 溪流", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("◎ 你在此地", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8C3B2E))
                Text("▲ 山峦 · ● 林地", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
