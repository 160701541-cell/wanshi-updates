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
fun CharacterSheetScreen(state: GameState, onAction: (String) -> Unit) {
    val gold = Color(0xFFD8B878)
    val muted = Color(0xFF9AA79D)
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("角色", style = MaterialTheme.typography.headlineMedium)
                Text("人物档案 · 三线成长 · 身体状态 · 天赋与名望", color = muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2922))) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(state.name, color = Color(0xFFF0E6D2), style = MaterialTheme.typography.headlineSmall)
                            Text("${state.gender.ifBlank { "未定" }} · ${state.age}岁 · 第${state.lifeNumber}世", color = gold, style = MaterialTheme.typography.labelMedium)
                            Text(state.background, color = muted, style = MaterialTheme.typography.bodySmall)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Cultivation.realm(state).label, color = gold, style = MaterialTheme.typography.titleLarge)
                            Text(Cultivation.layerLabel(state), color = muted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    HorizontalDivider(color = Color(0xFF46564B))
                    Text("寿元 · " + Lifespan.estimateText(state), color = Color(0xFFC0C5B9), style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        CharacterMetric("名声", state.reputation.toString(), Modifier.weight(1f))
                        CharacterMetric("恶名", state.notoriety.toString(), Modifier.weight(1f))
                        CharacterMetric("因果", state.karma.toString(), Modifier.weight(1f))
                    }
                }
            }
        }
        item {
            CharacterSection("身体状态", "气血、体力与伤病会影响行动结算") {
                CharacterBar("气血", state.health, 100, Color(0xFFB96F62))
                CharacterBar("体力", state.stamina, 100, Color(0xFF8FAF83))
                CharacterBar("饥饿", state.hunger, 100, Color(0xFFD5AD65))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    CharacterMetric("伤势", if (state.injuryLevel == 0) "无" else Combat.injuryLabel(state.injuryLevel), Modifier.weight(1f))
                    CharacterMetric("病势", state.playerIllness.toString(), Modifier.weight(1f))
                    CharacterMetric("负重物品", state.inventory.values.sumOf { it.coerceAtLeast(0).toLong() }.toString(), Modifier.weight(1f))
                }
            }
        }
        item {
            CharacterSection("灵修", "境界由实际突破记录决定，修为积累不会自动升境") {
                Text(Cultivation.realmText(state), style = MaterialTheme.typography.bodyMedium)
                CharacterBar("修为积累", state.cultivation, Cultivation.nextRealm(state)?.minCultivation ?: (state.cultivation + 100), gold)
                Text(Cultivation.breakthroughHint(state), color = muted, style = MaterialTheme.typography.bodySmall)
                Text("功法", style = MaterialTheme.typography.labelMedium, color = gold)
                Text(Techniques.summary(state), style = MaterialTheme.typography.bodySmall)
                if (!state.rootTested) Text("灵根尚未检测：检测前不会显示品阶与属性。", color = muted, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedButton(onClick = { onAction("修炼") }, modifier = Modifier.weight(1f)) { Text("修炼") }
                    OutlinedButton(onClick = { onAction("功法") }, modifier = Modifier.weight(1f)) { Text("功法详情") }
                    if (!state.rootTested) OutlinedButton(onClick = { onAction("检测灵根") }, modifier = Modifier.weight(1f)) { Text("检测灵根") }
                }
            }
        }
        item {
            CharacterSection("武道与体修", "两条凡俗成长线与灵修并行，但共享时间和体力") {
                Text(Martial.summary(state), style = MaterialTheme.typography.bodyMedium)
                CharacterBar("内力", state.martialPower, Martial.MARTIAL_REALMS.getOrNull(Martial.martialIndex(state) + 1)?.minPower ?: (state.martialPower + 100), Color(0xFF8AA7C2))
                CharacterBar("体魄", state.bodyPower, Martial.BODY_STAGES.getOrNull(Martial.bodyIndex(state) + 1)?.minPower ?: (state.bodyPower + 100), Color(0xFFB98770))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedButton(onClick = { onAction("习武") }, modifier = Modifier.weight(1f)) { Text("习武") }
                    OutlinedButton(onClick = { onAction("锻体") }, modifier = Modifier.weight(1f)) { Text("锻体") }
                }
            }
        }
        item {
            CharacterSection("技艺与天赋", "已掌握的能力与本世先天特质") {
                Text("技艺：${Skills.summary(state)}", style = MaterialTheme.typography.bodySmall)
                if (state.skills.isNotEmpty()) {
                    state.skills.toSortedMap().forEach { (skill, level) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(skill, style = MaterialTheme.typography.bodySmall)
                            Text("熟练度 $level", color = muted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Text("天赋", color = gold, style = MaterialTheme.typography.labelMedium)
                Text(state.talents.joinToString("、").ifBlank { "尚无已记录天赋" }, style = MaterialTheme.typography.bodySmall)
                if (state.achievements.isNotEmpty()) Text("成就：${state.achievements.joinToString("、")}", style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            CharacterSection("身份与归属", "你的社会身份、师承与组织关系") {
                Text("师承宗门：${Sect.identityText(state)}", style = MaterialTheme.typography.bodyMedium)
                Text("江湖声望：${state.jianghuReputation} · 宗门位阶：${state.sectRank}", style = MaterialTheme.typography.bodySmall)
                Text("家业：${state.properties.joinToString("、").ifBlank { "暂无不动产" }}", style = MaterialTheme.typography.bodySmall)
                Text("配偶：${state.spouseName.ifBlank { "未婚" }} · 子女：${state.children.size}人", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun CharacterSection(title: String, subtitle: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF17231F))) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color(0xFFF0E6D2))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xFF9AA79D))
            HorizontalDivider(color = Color(0xFF46564B))
            content()
        }
    }
}

@Composable
private fun CharacterMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF202D25)).padding(9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Color(0xFF9AA79D), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color(0xFFF0E6D2), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CharacterBar(label: String, value: Int, maximum: Int, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text("$value / $maximum", color = Color(0xFF9AA79D), style = MaterialTheme.typography.labelSmall)
        }
        LinearProgressIndicator(progress = { (value.toFloat() / maximum.coerceAtLeast(1)).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
            color = color, trackColor = Color(0xFF344139))
    }
}