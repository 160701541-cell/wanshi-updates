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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wanshi.game.Combat
import com.wanshi.game.GameState

@Composable
fun CombatScreen(state: GameState, latestResult: String, onAction: (String) -> Unit) {
    val gold = Color(0xFFD8B878)
    val parchment = Color(0xFFF0E6D2)
    val muted = Color(0xFF9AA79D)
    val panel = Color(0xFF17231F)
    val foe = Combat.foeAt(state)
    val weapon = Combat.bestWeapon(state)
    val armour = Combat.armourValue(state)
    val rejection = Combat.rejection(state, foe)
    val recent = state.journal.filter { it.contains("战斗·") || it.contains("交手") || it.contains("搏斗") }.take(8)

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("战斗", style = MaterialTheme.typography.headlineMedium, color = parchment)
                Text("临场判断 · 装备 · 体力 · 伤势 · 战斗纪事", color = muted,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("当前遭遇", color = gold, style = MaterialTheme.typography.labelMedium)
                    if (foe == null) {
                        Text("此处暂未发现可交战目标", color = parchment, style = MaterialTheme.typography.titleLarge)
                        Text("当前地点：${state.location}。战斗对象由世界地点与事件决定，不会凭空生成敌人。", color = muted,
                            style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(foe.label, color = parchment, style = MaterialTheme.typography.headlineSmall)
                        Text("敌方体魄与战力信息", color = muted, style = MaterialTheme.typography.labelSmall)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Stat("体魄", foe.hp.toString(), gold)
                            Stat("攻击", foe.attack.toString(), parchment)
                            Stat("防御", foe.defence.toString(), parchment)
                            Stat("身法", foe.speed.toString(), parchment)
                        }
                        HorizontalDivider(color = Color(0xFF405047))
                        Text("交战地点 · ${state.location}", color = muted, style = MaterialTheme.typography.bodySmall)
                        if (rejection != null) {
                            Text(rejection, color = Color(0xFFE0A878), style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text("可以交手。若体力不足或今日已交战，世界引擎会阻止重复结算。", color = Color(0xFF9FC49A),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = panel)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("自身状态", color = gold, style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Stat("气血", "${state.health}/100", parchment)
                        Stat("体力", "${state.stamina}/100", parchment)
                        Stat("伤势", Combat.injuryLabel(state.injuryLevel), if (state.injuryLevel > 0) Color(0xFFE0A878) else Color(0xFF9FC49A))
                    }
                    Meter("气血", state.health, Color(0xFFC87969))
                    Meter("体力", state.stamina, Color(0xFF91B79A))
                    HorizontalDivider(color = Color(0xFF405047))
                    Text("战力估算", color = muted, style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Stat("攻击", Combat.playerAttack(state).toString(), gold)
                        Stat("防御", Combat.playerDefence(state).toString(), parchment)
                        Stat("身法", Combat.playerSpeed(state).toString(), parchment)
                        Stat("命中", "${Combat.playerAccuracy(state)}", parchment)
                    }
                    Text("装备 · ${weapon.first}（攻击+${weapon.second}） · 护具防御+$armour",
                        color = muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = panel)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("行动选择", color = gold, style = MaterialTheme.typography.titleMedium)
                    Text("每次行动都由同一套世界引擎结算，消耗时间、体力并留下战斗记录。", color = muted,
                        style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { onAction("搏斗") }, enabled = foe != null && rejection == null,
                        modifier = Modifier.fillMaxWidth()) { Text("正面交手") }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onAction("强攻") }, enabled = foe != null && rejection == null,
                            modifier = Modifier.weight(1f)) { Text("强攻") }
                        OutlinedButton(onClick = { onAction("游斗") }, enabled = foe != null && rejection == null,
                            modifier = Modifier.weight(1f)) { Text("游斗") }
                    }
                    OutlinedButton(onClick = { onAction("用药搏斗") },
                        enabled = foe != null && rejection == null && (state.inventory["常见草药"] ?: 0) > 0,
                        modifier = Modifier.fillMaxWidth()) {
                        Text("战中敷药 · 草药 ${state.inventory["常见草药"] ?: 0}份")
                    }
                    HorizontalDivider(color = Color(0xFF405047))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onAction("逃跑") }, enabled = foe != null,
                            modifier = Modifier.weight(1f)) { Text("尝试逃脱") }
                        OutlinedButton(onClick = { onAction("投降") }, enabled = foe != null,
                            modifier = Modifier.weight(1f)) { Text("投降求生") }
                    }
                    Text("逃跑与投降不受正面交战体力门槛限制；结果可能造成伤势、罚银或区域警戒变化。",
                        color = muted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2922))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("最新战况", color = gold, style = MaterialTheme.typography.titleMedium)
                    Text(latestResult, color = parchment, style = MaterialTheme.typography.bodyMedium)
                    Text("累计战绩 · 胜 ${state.combatWins} · 败 ${state.combatLosses}",
                        color = muted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("战斗纪事", color = parchment, style = MaterialTheme.typography.titleLarge)
                if (recent.isEmpty()) {
                    Text("尚无战斗记录。战斗结束后，结果会自动写入纪事。", color = muted,
                        style = MaterialTheme.typography.bodySmall)
                } else recent.forEach { entry ->
                    Row(Modifier.fillMaxWidth().background(panel, RoundedCornerShape(10.dp)).padding(11.dp),
                        verticalAlignment = Alignment.Top) {
                        Text("·", color = gold, modifier = Modifier.padding(end = 7.dp))
                        Text(entry, color = parchment, style = MaterialTheme.typography.bodySmall,
                            maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Color(0xFF9AA79D), style = MaterialTheme.typography.labelSmall)
        Text(value, color = color, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Serif)
    }
}

@Composable
private fun Meter(label: String, value: Int, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color(0xFF9AA79D), style = MaterialTheme.typography.labelSmall)
            Text("$value%", color = Color(0xFFF0E6D2), style = MaterialTheme.typography.labelSmall)
        }
        LinearProgressIndicator(progress = { value.coerceIn(0, 100) / 100f },
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
            color = color, trackColor = Color(0xFF344139))
    }
}
