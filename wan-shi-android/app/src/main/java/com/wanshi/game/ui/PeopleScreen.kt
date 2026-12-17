package com.wanshi.game.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
fun PeopleScreen(
    state: GameState, latestResult: String,
    onPersonAction: (PersonState, String) -> Unit,
    onCommand: (String) -> Unit,
    onLocateCrowd: (Crowd.Agent) -> Unit = {},
    onFreeTalk: (PersonState, String) -> Unit,
    apiEnabled: Boolean
) {
    var selectedPerson by remember { mutableStateOf<PersonState?>(null) }
    var dialogueText by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("全部") }
    var crowdQuery by remember { mutableStateOf("") }
    var searchText by remember { mutableStateOf("") }
    val present = state.people.count { it.location == state.location }
    val visiblePeople = state.people.filter { person ->
        val matchesFilter = filter == "全部" ||
            (filter == "当前在场" && person.location == state.location) ||
            (filter == "修士" && person.occupation.contains("修士")) ||
            (filter == "凡人" && !person.occupation.contains("修士"))
        val query = searchText.trim()
        val matchesQuery = query.isBlank() ||
            person.name.contains(query, ignoreCase = true) ||
            person.occupation.contains(query, ignoreCase = true) ||
            person.location.contains(query, ignoreCase = true) ||
            person.activity.contains(query, ignoreCase = true)
        matchesFilter && matchesQuery
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionTitle("人物关系", "点开人物查看完整档案，再决定是否交谈")
            Text("人物总数：${state.people.size} · 当前地点在场：$present", style = MaterialTheme.typography.bodySmall)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("最近交谈 / 行动反馈", style = MaterialTheme.typography.titleSmall)
                    Text(latestResult, style = MaterialTheme.typography.bodySmall)
                }
            }
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("搜索姓名、身份、地点或近况") }
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("全部", "当前在场", "凡人", "修士").forEach { option ->
                    FilterChip(selected = filter == option, onClick = { filter = option }, label = { Text(option) })
                }
            }
            Text("显示 " + visiblePeople.size + " 人", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            // 场景小人谱：生老病死都看得见、找得到（搜索+定位高亮）。
            val crowdEvent = Crowd.lifeEventText(state)
            if (crowdEvent.isNotEmpty()) {
                Text(crowdEvent, style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFD8B878))
            }
            OutlinedTextField(
                value = crowdQuery, onValueChange = { crowdQuery = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("寻人：搜小人姓名/身份/老年/婚嫁…") }
            )
            val crowdFound = Crowd.find(state, crowdQuery)
            Text("场景小人谱 · " + state.location + "共 " + crowdFound.size +
                " 人（点「定位」回场景金圈标记）",
                style = MaterialTheme.typography.labelMedium)
            crowdFound.take(14).forEach { agent ->
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(agent.name + " · " + agent.role.label + " · " +
                        agent.stage.label + " · " +
                        (agent.eventTag.ifEmpty { agent.action.label }),
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { onLocateCrowd(agent) }) { Text("定位") }
                }
            }
        }
        items(visiblePeople) { person ->
            Card(
                onClick = { selectedPerson = person },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ProceduralAvatar(person.name,
                                Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, Color(0xFFD8B878), RoundedCornerShape(8.dp)))
                            Text(person.name, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(if (person.location == state.location) "就在附近" else person.location,
                            color = if (person.location == state.location) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium)
                    }
                    Text(person.occupation + " · " + person.activity, style = MaterialTheme.typography.bodySmall)
                    Text("情绪 ${person.mood} · 关系 ${person.affinity}（${DialogueLibrary.affinityTier(person.affinity)}）· 记忆 ${person.memories.size}条 · 疲劳 ${person.fatigue}", style = MaterialTheme.typography.bodySmall)
                    Text("最近记忆：${person.lastMemory}", style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    Text("查看人物档案  →", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    selectedPerson?.let { person ->
        Dialog(
            onDismissRequest = { selectedPerson = null; dialogueText = "" },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize().padding(10.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProceduralAvatar(person.name,
                            Modifier.size(width = 72.dp, height = 90.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, Color(0xFFD8B878), RoundedCornerShape(10.dp)))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("人物档案", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(person.name, style = MaterialTheme.typography.headlineSmall)
                            Text(
                                person.occupation + " · " + person.location,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { selectedPerson = null; dialogueText = "" }) { Text("关闭") }
                    }
                    HorizontalDivider()
                    Column(
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text("人物近况", style = MaterialTheme.typography.titleMedium)
                                Text("当前活动：${person.activity}", style = MaterialTheme.typography.bodyMedium)
                                Text("人生目标：${person.goal}", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (person.location == state.location) "此人目前就在你所在的地点。"
                                    else "此人目前在${person.location}，需要先前往其所在地。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            WanshiMetricChip("关系", Relationships.ofPerson(state, person).label(), Modifier.weight(1f))
                            WanshiMetricChip("情绪", person.mood.toString(), Modifier.weight(1f))
                            WanshiMetricChip("疲劳", person.fatigue.toString(), Modifier.weight(1f))
                        }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text("个人资财", style = MaterialTheme.typography.titleSmall)
                                Text("约 ${person.wealth} 两", style = MaterialTheme.typography.headlineSmall)
                                val relationship = Relationships.ofPerson(state, person)
                                Text(
                                    "亲近 ${relationship.closeness} · 信任 ${relationship.trust} · " +
                                        "敬重 ${relationship.respect} · 怨恨 ${relationship.resentment}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                val creditDebt = RelationshipConsequences.debtTo(state, person.id)
                                if (creditDebt > 0) {
                                    Text(
                                        "你欠他赊账 $creditDebt 两（额度 ${RelationshipConsequences.creditLimit(relationship.trust)} 两）",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("记忆与交往", style = MaterialTheme.typography.titleMedium)
                                Text("最近记忆", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text(person.lastMemory, style = MaterialTheme.typography.bodyMedium)
                                val dialogueContext = DialogueContexts.peek(state, person)
                                if (dialogueContext != null && dialogueContext.recentTopics.isNotEmpty()) {
                                    HorizontalDivider()
                                    Text("最近话题", style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        dialogueContext.recentTopics.takeLast(3).reversed().joinToString("、"),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    val openPromises = dialogueContext.openPromises()
                                    if (openPromises.isNotEmpty()) {
                                        Text("你答应他的事", style = MaterialTheme.typography.labelMedium)
                                        openPromises.forEach { promise ->
                                            Text("· " + promise.text, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                                if (person.memories.isNotEmpty()) {
                                    HorizontalDivider()
                                    Text("长期记忆 · ${person.memories.size}条", style = MaterialTheme.typography.labelMedium)
                                    person.memories.takeLast(8).reversed().forEach { memory ->
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(memory.category, style = MaterialTheme.typography.labelMedium)
                                            Text(
                                                memory.note + if (memory.count > 1) "（交谈${memory.count}次）" else "",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (person.location == state.location) {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("与此人交谈", style = MaterialTheme.typography.titleMedium)
                                    OutlinedTextField(
                                        value = dialogueText,
                                        onValueChange = { dialogueText = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text("想和对方谈什么？") },
                                        placeholder = { Text("例如：最近镇上有什么新鲜事") },
                                        minLines = 2
                                    )
                                    Text("常用话题", style = MaterialTheme.typography.labelMedium)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        listOf("近来可好", "打听消息", "谈谈生意").forEach { topic ->
                                            SuggestionChip(
                                                onClick = { dialogueText = topic },
                                                label = { Text(topic, style = MaterialTheme.typography.labelSmall) }
                                            )
                                        }
                                    }
                                    Text(
                                        if (apiEnabled) {
                                            "自由对话/指令（API）：可说话，也可请求他做事，如「去集市帮我打听粮价」；" +
                                                "他只能控制自身，可按人设拒绝，行动经引擎校验结算。"
                                        } else {
                                            "自由对话/指令需先在人生页填写 NPC API；未填时发送将回退离线语料并明确提示。"
                                        },
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            val text = dialogueText.ifBlank { "随意聊聊" }
                                            selectedPerson = null
                                            dialogueText = ""
                                            onFreeTalk(person, text)
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("自由对话 / 下指令") }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { selectedPerson = null; onCommand("向" + person.name + "讨活计") },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("讨活计") }
                                        OutlinedButton(
                                            onClick = { selectedPerson = null; onCommand("请" + person.name + "帮忙") },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("请他帮忙") }
                                        if (RelationshipConsequences.debtTo(state, person.id) > 0) {
                                            OutlinedButton(
                                                onClick = { selectedPerson = null; onCommand("还赊账给" + person.name) },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("还赊账") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { selectedPerson = null; dialogueText = "" },
                            modifier = Modifier.weight(1f)
                        ) { Text("返回人物列表") }
                        Button(
                            onClick = {
                                val topic = dialogueText.ifBlank { "随意聊聊" }
                                selectedPerson = null
                                dialogueText = ""
                                onPersonAction(person, topic)
                            },
                            modifier = Modifier.weight(1.2f)
                        ) {
                            Text(if (person.location == state.location) "开始交谈" else "前往其所在地")
                        }
                    }
                }
            }
        }
    }
}

