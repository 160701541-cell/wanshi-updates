package com.wanshi.game.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wanshi.game.*

/**
 * v0.4.50 地图重做: 全屏舆图一屏看全, 禁长列表上下滚当主交互。
 * 双指缩放+拖动 (WanshiRegionalMap transformable) + 按钮缩放保底;
 * 点标记出底部小卡片 (名称/路程/前往); 生活场所与详情收侧边抽屉。
 * 标记数据只用真地点/真任务, 无传送点数据不编造。
 */
@Composable
fun WorldScreen(state: GameState, onTravel: (String) -> Unit, onClose: () -> Unit = {}) {
    val additionalPlaces = listOf("医馆", "作坊", "书斋", "静室", "住处")
    var selectedDestination by remember { mutableStateOf<String?>(null) }
    var drawerOpen by remember { mutableStateOf(false) }
    val objective = MainQuestEngine.objective(state.mainQuestStage)
    val questPlace = listOf("北境边塞", "临江府", "修仙坊市", "东海渔港", "青河县",
        "集市", "镇外田地", "柳溪镇", "山中古观", "溪边", "山林", "南疆药谷")
        .firstOrNull { objective.contains(it) }

    Box(Modifier.fillMaxSize().background(Color(0xFF101613))) {
        WanshiRegionalMap(
            currentLocation = state.location,
            selectedLocation = selectedDestination,
            questLocation = questPlace,
            fillHeight = true,
            modifier = Modifier.fillMaxSize(),
            onSelect = { destination ->
                selectedDestination = destination.takeIf { it != state.location }
            }
        )
        // 区域名 + 任务 (左上)
        Column(
            Modifier.align(Alignment.TopStart).padding(10.dp)
                .background(Color(0xD90D1611), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(state.location, color = Color(0xFFD8B878),
                style = MaterialTheme.typography.titleMedium)
            Text("⚑ " + objective, color = Color(0xFFFFD76A), maxLines = 1,
                style = MaterialTheme.typography.labelMedium)
        }
        // 关闭 (右上大按钮固定) + 抽屉开关
        Row(Modifier.align(Alignment.TopEnd).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(52.dp).background(Color(0xD90D1611), CircleShape)
                    .border(1.dp, Color(0xFFD8B878), CircleShape)
                    .semantics { contentDescription = "地点列表" }
                    .clickable { drawerOpen = !drawerOpen },
                contentAlignment = Alignment.Center
            ) { Text("☰", color = Color(0xFFF0E6D2),
                style = MaterialTheme.typography.titleMedium) }
            Box(
                Modifier.size(52.dp).background(Color(0xD90D1611), CircleShape)
                    .border(1.dp, Color(0xFFD8B878), CircleShape)
                    .semantics { contentDescription = "关闭地图" }
                    .clickable { onClose() },
                contentAlignment = Alignment.Center
            ) { Text("✕", color = Color(0xFFF0E6D2),
                style = MaterialTheme.typography.titleMedium) }
        }
        // 侧边抽屉: 生活场所 + 此刻所在 + 风物 (辅助, 非主交互)
        if (drawerOpen) {
            Column(
                Modifier.align(Alignment.TopEnd).fillMaxHeight().width(248.dp)
                    .background(Color(0xF20D1611))
                    .verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("镇内场所", color = Color(0xFFD8B878),
                    style = MaterialTheme.typography.titleSmall)
                additionalPlaces.forEach { place ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .background(Color(0xFF1C2A22), RoundedCornerShape(9.dp))
                            .semantics { contentDescription = "目的地" + place }
                            .clickable {
                                if (place != state.location) selectedDestination = place
                                drawerOpen = false
                            }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(place, color = Color(0xFFF0E6D2),
                                style = MaterialTheme.typography.bodyLarge)
                            Text(WorldEnvironment.profile(place).commonActivities
                                .take(2).joinToString(" · "),
                                color = Color(0xFF9AA79D), maxLines = 1,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Text(if (place == state.location) "在此" else "›",
                            color = Color(0xFFD8B878))
                    }
                }
                val scene = WorldEnvironment.profile(state.location)
                Text("此刻所在 · " + state.location, color = Color(0xFFD8B878),
                    style = MaterialTheme.typography.titleSmall)
                Text(scene.description, color = Color(0xFFC0C5B9),
                    style = MaterialTheme.typography.bodySmall)
                Text(state.dateText() + " · " + Weather.of(state).label + " · 银 " +
                    Money.formatSilver(state.silver),
                    color = Color(0xFF9AA79D), style = MaterialTheme.typography.bodySmall)
                Text("当地风物", color = Color(0xFFD8B878),
                    style = MaterialTheme.typography.titleSmall)
                scene.visibleDetails.forEach { detail ->
                    Text("· " + detail, color = Color(0xFFC0C5B9),
                        style = MaterialTheme.typography.bodySmall)
                }
                Text("可进行：" + scene.commonActivities.joinToString("  ·  "),
                    color = Color(0xFF9AA79D), style = MaterialTheme.typography.bodySmall)
                Text(Travel.summary(state), color = Color(0xFF9AA79D),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        // 点标记小卡片 (底部)
        selectedDestination?.let { destination ->
            val scene = WorldEnvironment.profile(destination)
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(12.dp)
                    .background(Color(0xF21B2922), RoundedCornerShape(14.dp))
                    .border(1.dp, Color(0xFFD8B878), RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(destination, color = Color(0xFFF0E6D2),
                        style = MaterialTheme.typography.titleLarge)
                    Text(Travel.estimateText(state, destination),
                        color = Color(0xFFD8B878),
                        style = MaterialTheme.typography.labelLarge)
                }
                Text(scene.description, color = Color(0xFFC0C5B9), maxLines = 2,
                    style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { selectedDestination = null },
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Text("取消") }
                    Button(onClick = {
                        onTravel(destination); selectedDestination = null
                    }, modifier = Modifier.weight(1.4f).heightIn(min = 52.dp)) {
                        Text("前往") }
                }
            }
        }
    }
}
