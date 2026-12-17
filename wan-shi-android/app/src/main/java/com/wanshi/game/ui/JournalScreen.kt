package com.wanshi.game.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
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
fun JournalScreen(state: GameState) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionTitle("人生纪事", "你的行动、遭遇和重要变化都会留在这里")
            Card(Modifier.fillMaxWidth().border(1.dp, Color(0xFF8A744A), RoundedCornerShape(12.dp))) {
                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("第" + state.lifeNumber + "世 · " + state.age + "岁", style = MaterialTheme.typography.titleSmall)
                    Text(Cultivation.realm(state).label + " · 战绩" + state.combatWins + "胜" + state.combatLosses + "负",
                        style = MaterialTheme.typography.bodySmall, color = Color(0xFFD8B878))
                }
                Text(War.summary(state), modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall)
                Text("已记录 ${state.journal.size} 条纪事", modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        if (state.journal.isEmpty()) {
            item { Text("还没有留下纪事。") }
        } else {
            items(state.journal) { entry ->
                Card(Modifier.fillMaxWidth()) {
                    Text(entry, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}


@Composable
fun SectionTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
