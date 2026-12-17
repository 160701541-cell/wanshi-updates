package com.wanshi.game.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.wanshi.game.Cultivation
import com.wanshi.game.GameState
import com.wanshi.game.War

private data class TimelineLine(val date: String, val message: String, val important: Boolean)

@Composable
fun JournalTimelineScreen(state: GameState) {
    val entries = state.journal.map { raw ->
        val separator = raw.indexOf(" · ")
        val hasDate = separator in 1..32
        val date = if (hasDate) raw.substring(0, separator) else "往事"
        val message = if (hasDate) raw.substring(separator + 3) else raw
        TimelineLine(
            date = date,
            message = message,
            important = listOf("主线", "突破", "死亡", "结婚", "出生", "失踪", "战争", "突破", "宗门").any { message.contains(it) }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("人生纪事", style = MaterialTheme.typography.headlineMedium)
                Text("每一次选择都会留下痕迹。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF17231F))) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("第${state.lifeNumber}世 · ${state.age}岁", style = MaterialTheme.typography.titleMedium)
                                Text(Cultivation.realm(state).label, color = Color(0xFFD8B878), style = MaterialTheme.typography.labelMedium)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("${state.journal.size} 条记录", style = MaterialTheme.typography.titleSmall)
                                Text("${state.combatWins}胜 ${state.combatLosses}负", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Text(War.summary(state), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (entries.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("尚无纪事", style = MaterialTheme.typography.titleMedium)
                        Text("行动、交往与重要变化会逐步汇入这条人生时间轴。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            itemsIndexed(entries) { index, entry ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.width(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.padding(top = 14.dp).size(if (entry.important) 10.dp else 8.dp)
                            .background(if (entry.important) Color(0xFFD8B878) else Color(0xFF83958A), CircleShape))
                        if (index < entries.lastIndex) {
                            Spacer(Modifier.width(1.dp).height(70.dp).background(Color(0xFF53665A)))
                        }
                    }
                    Card(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(13.dp),
                        colors = CardDefaults.cardColors(containerColor = if (entry.important) Color(0xFF202D25) else Color(0xFF17231F))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(entry.date, color = Color(0xFFD8B878), style = MaterialTheme.typography.labelMedium)
                                if (entry.important) Text("重要", color = Color(0xFFE3C78E), style = MaterialTheme.typography.labelSmall)
                            }
                            Text(entry.message, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}