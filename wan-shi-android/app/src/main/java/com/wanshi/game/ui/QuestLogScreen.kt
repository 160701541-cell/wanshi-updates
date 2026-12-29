package com.wanshi.game.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wanshi.game.*

@Composable
fun QuestLogScreen(state: GameState, onAction: (String) -> Unit) {
    val gold = Color(0xFFD8B878)
    val muted = Color(0xFF9AA79D)
    val node = QuestGraph.node(state.mainQuestStage)
    val clues = QuestGraph.cluesForDisplay(state)
    val completed = (state.mainQuestStage - 1).coerceIn(0, QuestGraph.nodes.size)
    val progress = completed.toFloat() / QuestGraph.nodes.size.coerceAtLeast(1)
    val blocked = node?.let { QuestGraph.gateFailure(state, it) } ?: ""
    // batch2b-5: 执行指令空守卫。纯叙事/等待节点 actionMarkers 可为空，
    // 旧版 .first() 点击即 NoSuchElementException 崩溃；改 firstOrNull，
    // 空时禁用并明示下一步。blocked 与上方「当前阻碍」同源禁用执行钮，
    // 不再显示受阻却照常可点（前往任务地点是解阻路径，保持可点）。
    val actionMarker = node?.actionMarkers?.firstOrNull()
    val canExecute = blocked.isBlank()
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("征途", style = MaterialTheme.typography.headlineMedium)
                Text("主线 · 线索 · 抉择 · 世界警戒", color = muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2922))) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (state.mainQuestStage >= 6) "第二卷 · 玄色印记" else "第一卷 · 溪山失踪案",
                        color = gold, style = MaterialTheme.typography.labelMedium)
                    Text(node?.title ?: "当前篇章已告一段落", color = Color(0xFFF0E6D2), style = MaterialTheme.typography.headlineSmall)
                    Text(node?.objective ?: "主线暂告一段落。世界仍会继续运转，你可以自由探索、经营与修行。",
                        style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("篇章进度", color = muted, style = MaterialTheme.typography.labelSmall)
                        Text("$completed / ${QuestGraph.nodes.size}", color = gold, style = MaterialTheme.typography.labelSmall)
                    }
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(6.dp)
                        .clip(RoundedCornerShape(4.dp)), color = gold, trackColor = Color(0xFF344139))
                    Text("当前地点 · ${state.location}", color = muted, style = MaterialTheme.typography.bodySmall)
                    if (node != null) {
                        HorizontalDivider(color = Color(0xFF46564B))
                        if (blocked.isNotBlank()) {
                            Text("当前阻碍 · $blocked", color = Color(0xFFE0A878), style = MaterialTheme.typography.bodySmall)
                        }
                        if (state.questFailure.isNotBlank() && state.questFailure != blocked) {
                            Text("上次受阻 · ${state.questFailure}", color = Color(0xFFE0A878), style = MaterialTheme.typography.bodySmall)
                        }
                        if (node.locationGate.isNotBlank() && state.location != node.locationGate) {
                            Button(onClick = { onAction("去${node.locationGate}") }, modifier = Modifier.fillMaxWidth()) {
                                Text("前往任务地点 · ${node.locationGate}")
                            }
                        } else {
                            when (state.mainQuestStage) {
                                5 -> {
                                    Text("古观门前的选择会影响后续局势。", color = muted, style = MaterialTheme.typography.bodySmall)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(onClick = { onAction("潜入古观") }, enabled = canExecute, modifier = Modifier.weight(1f)) { Text("潜入") }
                                        OutlinedButton(onClick = { onAction("敲门求见") }, enabled = canExecute, modifier = Modifier.weight(1f)) { Text("交涉") }
                                        OutlinedButton(onClick = { onAction("强闯古观") }, enabled = canExecute, modifier = Modifier.weight(1f)) { Text("强闯") }
                                    }
                                }
                                9 -> {
                                    Text("选择接近货仓的方式。", color = muted, style = MaterialTheme.typography.bodySmall)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(onClick = { onAction("潜入货仓走后巷") }, enabled = canExecute, modifier = Modifier.weight(1f)) { Text("后巷潜入") }
                                        OutlinedButton(onClick = { onAction("屋顶潜入货仓") }, enabled = canExecute, modifier = Modifier.weight(1f)) { Text("屋顶潜入") }
                                        OutlinedButton(onClick = { onAction("出示货单交涉") }, enabled = canExecute, modifier = Modifier.weight(1f)) { Text("交涉") }
                                    }
                                }
                                else -> Button(
                                    onClick = { actionMarker?.let(onAction) },
                                    enabled = canExecute && actionMarker != null,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(when {
                                        actionMarker == null -> "等待时机 · 先与人交谈打听"
                                        !canExecute -> "当前受阻 · 先解上方阻碍"
                                        else -> "执行当前目标"
                                    })
                                }
                            }
                        }
                    } else {
                        Text("本卷结局 · ${state.mainQuestChoice.ifBlank { "尚未记录" }}", color = gold, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            // 下一步指引:不再只有一张空卡
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF17231F))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("下一步", style = MaterialTheme.typography.titleMedium, color = Color(0xFFF0E6D2))
                    Text(when {
                        node == null -> "主线暂告一段落。经营、修行、结交人物，世界会继续给你新事。"
                        blocked.isNotBlank() -> "先解阻碍：" + blocked
                        node.locationGate.isNotBlank() && state.location != node.locationGate ->
                            "前往「" + node.locationGate + "」：" + node.objective
                        else -> node.objective
                    }, color = muted, style = MaterialTheme.typography.bodySmall)
                    Text("提示：点场景里的人交谈可得线索；地图页选地点确认出发；互动键找附近人打听。",
                        color = muted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF17231F))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("篇章总览", style = MaterialTheme.typography.titleMedium, color = Color(0xFFF0E6D2))
                    QuestGraph.nodes.forEach { n ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text((if (n.stage < state.mainQuestStage) "✓ " else if (n.stage == state.mainQuestStage) "▶ " else "· ") + n.title,
                                color = if (n.stage == state.mainQuestStage) gold else muted,
                                style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            Text(if (n.stage < state.mainQuestStage) "已完成"
                                else if (n.stage == state.mainQuestStage) "进行中" else "未开启",
                                color = muted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        item {
            val activeQuests = SideQuests.actives(state)
            val offers = SideQuests.offers(state)
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF17231F))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("支线委托", style = MaterialTheme.typography.titleMedium, color = Color(0xFFF0E6D2))
                    if (activeQuests.isEmpty() && offers.isEmpty()) {
                        Text("此处今日没有委托。换个地方或明日再来。", color = muted, style = MaterialTheme.typography.bodySmall)
                    }
                    activeQuests.forEach { q ->
                        val npc = state.people.firstOrNull { it.id == q.npcId }
                        val have = state.inventory[q.item] ?: 0
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("${npc?.name ?: q.npcId} · ${q.item} $have/${q.qty} · 报酬 ${q.reward} 两",
                                color = muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            if (have >= q.qty && npc?.location == state.location) {
                                OutlinedButton(onClick = { onAction("交付委托 ${npc.name}") }) { Text("交付") }
                            }
                        }
                    }
                    offers.forEach { o ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("${o.npcName} · ${o.item}×${o.qty} · 报酬 ${o.reward} 两",
                                color = muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = { onAction("接委托 ${o.npcName}") }) { Text("接取") }
                        }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF17231F))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("日常历练", style = MaterialTheme.typography.titleMedium, color = Color(0xFFF0E6D2))
                    Text("主线之外也能推进人生：营生挣钱、读书增识、修炼入道、打听消息开新线索。",
                        color = muted, style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { onAction("打听消息") }, modifier = Modifier.weight(1f)) { Text("打听") }
                        OutlinedButton(onClick = { onAction("修炼") }, modifier = Modifier.weight(1f)) { Text("修炼") }
                        OutlinedButton(onClick = { onAction("读书") }, modifier = Modifier.weight(1f)) { Text("读书") }
                        OutlinedButton(onClick = { onAction("采药") }, modifier = Modifier.weight(1f)) { Text("采药") }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("已掌握线索", style = MaterialTheme.typography.titleLarge)
                    Text("${clues.size} 条", color = gold, style = MaterialTheme.typography.labelMedium)
                }
                if (clues.isEmpty()) {
                    Text("尚未获得可靠线索。与人物交谈、调查现场，线索会自动记录于此。", color = muted, style = MaterialTheme.typography.bodySmall)
                } else clues.forEach { clue ->
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF17231F))) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(clue.title, color = Color(0xFFF0E6D2), style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.width(8.dp))
                                Text(if (clue.verified) "已核实" else "待核实",
                                    color = if (clue.verified) Color(0xFF9FC49A) else Color(0xFFE0B878),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            Text("来源：${clue.source} · 地点：${clue.location}", color = muted, style = MaterialTheme.typography.bodySmall)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("可信度", color = muted, style = MaterialTheme.typography.labelSmall)
                                Text("${clue.credibility}%", color = gold, style = MaterialTheme.typography.labelSmall)
                            }
                            LinearProgressIndicator(progress = { clue.credibility.coerceIn(0, 100) / 100f },
                                modifier = Modifier.fillMaxWidth().height(4.dp), color = gold, trackColor = Color(0xFF344139))
                            if (clue.evidenceItem.isNotBlank()) Text("实物凭据 · ${clue.evidenceItem}", color = muted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF17231F))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("局势与警戒", style = MaterialTheme.typography.titleMedium, color = Color(0xFFF0E6D2))
                    Text(if (state.alertLevel > 0) "${state.alertLocation} · ${Stealth.alertLabel(state.alertLevel)}"
                        else "当前没有已记录的区域警戒。", color = if (state.alertLevel > 0) Color(0xFFE0A878) else muted,
                        style = MaterialTheme.typography.bodySmall)
                    Text("季候 · ${Seasons.summary(state)}", color = muted, style = MaterialTheme.typography.bodySmall)
                    Text("余波 · ${Echoes.summary(state)}", color = muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
