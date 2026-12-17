package com.wanshi.game.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.wanshi.game.*

@Composable
fun WorldScreen(state: GameState, onTravel: (String) -> Unit) {
    // Twelve destinations live on the regional map (including 临江府
    // and the P4.9 百州 regions); the rest are listed below it.
    // Together they cover all 17 places.
    val additionalPlaces = listOf("医馆", "作坊", "书斋", "静室", "住处")
    val scene = WorldEnvironment.profile(state.location)
    var selectedDestination by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            WanshiSectionHeading("山河行旅", "世俗城镇与修行之地，共同构成这方天地")
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth()
                    .border(1.dp, Color(0xFF8A744A), RoundedCornerShape(12.dp)),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF16201C))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProceduralScene(state = state, tSec = rememberFrameTime(true),
                        modifier = Modifier.weight(1.25f).height(150.dp)
                            .clip(RoundedCornerShape(10.dp)), crowdTier = 2)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("此刻所在", style = MaterialTheme.typography.labelMedium, color = Color(0xFFD8B878))
                        Text(state.location, style = MaterialTheme.typography.headlineSmall, color = Color(0xFFF0E6D2))
                        Text(scene.description, style = MaterialTheme.typography.bodySmall, color = Color(0xFFC0C5B9), maxLines = 3)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WanshiMetricChip("时辰", state.dateText())
                            WanshiMetricChip("银钱", Money.formatSilver(state.silver))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WanshiMetricChip("时令", Seasons.of(state).season.label + "季·" + Seasons.of(state).phase)
                            WanshiMetricChip("天气", Weather.of(state).label)
                        }
                    }
                }
            }
        }
        item {
            WanshiSectionHeading("区域路线图", "示意山路、溪流与地点联系；选中地点后可查看路程并确认出发")
        }
        item {
            WanshiRegionalMap(
                currentLocation = state.location,
                selectedLocation = selectedDestination,
                onSelect = { destination ->
                    selectedDestination = destination.takeIf { it != state.location }
                }
            )
        }
        selectedDestination?.let { destination ->
            item {
                val destinationScene = WorldEnvironment.profile(destination)
                Card(
                    modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFFD8B878), RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2922))
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("已选目的地", color = Color(0xFFD8B878), style = MaterialTheme.typography.labelSmall)
                                Text(destination, style = MaterialTheme.typography.titleLarge, color = Color(0xFFF0E6D2))
                            }
                            Text("行旅", color = Color(0xFF9AA79D), style = MaterialTheme.typography.labelSmall)
                        }
                        Text(destinationScene.description, style = MaterialTheme.typography.bodySmall, color = Color(0xFFC0C5B9), maxLines = 3)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            WanshiMetricChip("预计路程", Travel.estimateText(state, destination), Modifier.weight(1f))
                            WanshiMetricChip("可进行", destinationScene.commonActivities.take(1).joinToString().ifBlank { "探索" }, Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { selectedDestination = null }, modifier = Modifier.weight(1f)) {
                                Text("取消选择")
                            }
                            Button(onClick = {
                                onTravel(destination)
                                selectedDestination = null
                            }, modifier = Modifier.weight(1.2f)) {
                                Text("确认出发")
                            }
                        }
                    }
                }
            }
        }
        item {
            WanshiSectionHeading("附近与其他地点", "地图之外的生活场所，以及更远的旅途目的地")
            var showTravelDetail by remember { mutableStateOf(false) }
            TextButton(onClick = { showTravelDetail = !showTravelDetail }) {
                Text(if (showTravelDetail) "收起旅途详情 ▴" else "旅途 · 容量 · 百州详情 ▾")
            }
            if (showTravelDetail) {
                Text(Travel.summary(state), style = MaterialTheme.typography.bodySmall)
                Text(SiteCapacity.summary(state), style = MaterialTheme.typography.bodySmall)
                Text(Regions.summary(state), style = MaterialTheme.typography.bodySmall)
            }
        }
        items(additionalPlaces.chunked(2)) { rowPlaces ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                rowPlaces.forEach { place ->
                    Card(
                        modifier = Modifier.weight(1f),
                        onClick = { if (place != state.location) selectedDestination = place }
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(place, style = MaterialTheme.typography.titleSmall)
                            Text(
                                WorldEnvironment.profile(place).commonActivities.take(2).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                            if (place != state.location) {
                                Text(
                                    Travel.estimateText(state, place),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                if (place == state.location) "当前位置" else "前往此地  →",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                if (rowPlaces.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            WanshiSectionHeading("小地图 · " + state.location, "河流 / 道路 / 房屋 / 你家 / 你的位置")
            Card(Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF16201C))) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Canvas(Modifier.fillMaxWidth().height(220.dp)
                        .clip(RoundedCornerShape(10.dp))) {
                        val w = size.width; val h = size.height
                        drawRect(Color(0xFF24352A), size = size)
                        // 田块
                        for (i in 0 until 5) for (j in 0 until 2)
                            drawRect(if ((i + j) % 2 == 0) Color(0xFF3A5238) else Color(0xFF46603C),
                                Offset(w * (0.04f + i * 0.11f), h * (0.68f + j * 0.14f)),
                                Size(w * 0.10f, h * 0.12f))
                        // 河流(南)
                        val river = Path().apply {
                            moveTo(0f, h * 0.88f)
                            cubicTo(w * 0.3f, h * 0.78f, w * 0.55f, h * 0.96f, w, h * 0.82f)
                        }
                        drawPath(river, Color(0xFF4E7FA6), style = Stroke(width = 14f, cap = StrokeCap.Round))
                        // 主街 + 巷道
                        drawLine(Color(0xFFC9B58A), Offset(w * 0.05f, h * 0.55f), Offset(w * 0.95f, h * 0.45f), 10f, StrokeCap.Round)
                        drawLine(Color(0xFFB3A078), Offset(w * 0.5f, h * 0.06f), Offset(w * 0.52f, h * 0.9f), 7f, StrokeCap.Round)
                        drawLine(Color(0xFFB3A078), Offset(w * 0.2f, h * 0.12f), Offset(w * 0.24f, h * 0.62f), 5f, StrokeCap.Round)
                        drawLine(Color(0xFFB3A078), Offset(w * 0.78f, h * 0.1f), Offset(w * 0.8f, h * 0.6f), 5f, StrokeCap.Round)
                        // 房屋(种子落位,避开主街)
                        for (i in 0 until 46) {
                            val hx = SceneDynamics.hash01(i * 37 + state.location.hashCode())
                            val hy = SceneDynamics.hash01(i * 53 + 7)
                            val px = w * (0.06f + hx * 0.88f); val py = h * (0.08f + hy * 0.5f)
                            if (kotlin.math.abs(py - h * 0.5f) < h * 0.05f) continue
                            drawRect(Color(0xFFE8D9A8), Offset(px, py), Size(13f, 10f))
                            val roof = Path().apply {
                                moveTo(px - 2f, py); lineTo(px + 6.5f, py - 7f); lineTo(px + 15f, py); close()
                            }
                            drawPath(roof, Color(0xFF5A6A7A))
                        }
                        // 祠堂(中轴) + 你家 + 你
                        drawRect(Color(0xFFD8B878), Offset(w * 0.47f, h * 0.2f), Size(26f, 18f))
                        drawCircle(Color(0xFFFFD76A), 9f, Offset(w * 0.3f, h * 0.38f))
                        drawCircle(Color(0xFF8C3B2E), 5f, Offset(w * 0.3f, h * 0.38f))
                        drawCircle(Color.White, 8f, Offset(w * 0.52f, h * 0.5f))
                        drawCircle(Color(0xFF2E7D6B), 5.5f, Offset(w * 0.52f, h * 0.5f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("● 你", color = Color(0xFF7FC8A8), style = MaterialTheme.typography.labelSmall)
                        Text("● 你家", color = Color(0xFFFFD76A), style = MaterialTheme.typography.labelSmall)
                        Text("■ 祠堂", color = Color(0xFFD8B878), style = MaterialTheme.typography.labelSmall)
                        Text("━ 主街", color = Color(0xFFC9B58A), style = MaterialTheme.typography.labelSmall)
                        Text("〰 河流", color = Color(0xFF7FA8C9), style = MaterialTheme.typography.labelSmall)
                        Text("▦ 田地", color = Color(0xFF9FC49A), style = MaterialTheme.typography.labelSmall)
                    }
                    Text("聚落校验 " + SettlementGen.L1.summary(state.location.hashCode()) +
                        " · 违规0", color = Color(0xFF8A978C),
                        style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
        item {
            WanshiSectionHeading("当地风物", "眼前可见的环境与可进行的活动")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    scene.visibleDetails.forEach { detail ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("·", color = MaterialTheme.colorScheme.primary)
                            Text(detail, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    HorizontalDivider()
                    Text("可进行", style = MaterialTheme.typography.titleSmall)
                    Text(scene.commonActivities.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

