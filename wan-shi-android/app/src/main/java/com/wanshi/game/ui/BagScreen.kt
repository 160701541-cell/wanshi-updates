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
fun BagScreen(state: GameState, animationsEnabled: Boolean = true) {
    val frameT = rememberFrameTime(animationsEnabled)
    var search by remember { mutableStateOf("") }
    var expandedCategories by remember { mutableStateOf(setOf<String>()) }
    val goods = state.inventory.filterValues { it > 0 }.entries.sortedBy { it.key }
    val localStock = if (state.location == "集市") state.marketStock
        else state.specialtyMarketStock.filterKeys { it.startsWith(state.location + "::") }.mapKeys { it.key.substringAfter("::") }
    val categories = ItemCatalog.categories.filter { category ->
        search.isBlank() || ItemCatalog.inCategory(category).any { it.name.contains(search.trim(), ignoreCase = true) }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionTitle("行囊与资产", "随身物品、货币和当前地点的交易信息")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("现银", style = MaterialTheme.typography.labelMedium)
                    Text(Money.formatSilver(state.silver), style = MaterialTheme.typography.headlineMedium)
                    Text("持有物品：${goods.size} 种", style = MaterialTheme.typography.bodySmall)
                    Text("货币：1000文=1贯=1两银，100两银=1两金", style = MaterialTheme.typography.bodySmall)
                    Text("灵石：" + Money.formatSpiritStones(state.inventory.filterKeys { it in Money.spiritStoneGrades }) +
                        "（100下品=1中品，100中品=1上品，100上品=1极品；约1000金=1下品灵石，坊市浮动）",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            // P4.31 市场经济可见化：行情/物价指数/供需/商会/钱庄入口。
            SectionTitle("市场行情", "供需定价 · 商会钱庄 · 盐铁许可")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(Economy.summary(state), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "入口指令：看物价 / 买白米3 / 卖木料1 / 加入商会 / 钱庄借贷 / 还贷 / " +
                            "买田 / 买房 / 雇工 / 黑市销赃。价格随供需、季节、灾荒与战争浮动。",
                        style = MaterialTheme.typography.bodySmall)
                    Text(Business.summary(state), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item { SectionTitle("随身行囊", if (goods.isEmpty()) "目前没有携带物品" else "共 ${goods.sumOf { it.value.toLong() }} 件") }
        if (goods.isEmpty()) {
            item { Text("行囊空空。你可以采集、购买或制作物品。") }
        } else {
            items(goods) { entry ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val cat = ItemCatalog.find(entry.key)?.category ?: ""
                            ProceduralIcon(cat, Grades.ofItem(entry.key), frameT,
                                Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
                            Column {
                                Text(entry.key, style = MaterialTheme.typography.titleSmall)
                                Text(Grades.ofItem(entry.key) + " · " + cat, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text("× ${entry.value}", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        item {
            SectionTitle("本地交易", "当前地点：${state.location}")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (localStock.none { it.value > 0 }) Text("这里暂时没有可显示的专门库存。")
                    else localStock.filterValues { it > 0 }.forEach { (name, count) ->
                        Text("$name · 库存 $count · 参考价 ${state.marketPrices[name] ?: ItemCatalog.find(name)?.basePrice ?: 0} 两")
                    }
                    Text("可在自由行动中输入：买白米3、买止血散2、卖木料1。", style = MaterialTheme.typography.bodySmall)
                    Text(Economy.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text("可在自由行动中输入：钱庄借贷100、还贷、买田、买房、收租、加入商会、雇工、物价。", style = MaterialTheme.typography.bodySmall)
                    Text("区域价差（收购价）", style = MaterialTheme.typography.titleSmall)
                    RegionalMarkets.comparisonLines(state).forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            SectionTitle("世界物品图鉴", "目录收录 ${ItemCatalog.all.size} 种物品")
            OutlinedTextField(value = search, onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("搜索物品名称或分类") })
        }
        items(categories) { category ->
            val categoryGoods = ItemCatalog.inCategory(category).filter {
                search.isBlank() || it.name.contains(search.trim(), ignoreCase = true)
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("$category · ${categoryGoods.size} 种", style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = {
                            expandedCategories = if (category in expandedCategories) expandedCategories - category
                                else expandedCategories + category
                        }) { Text(if (category in expandedCategories) "收起" else "展开") }
                    }
                    if (category in expandedCategories || search.isNotBlank()) {
                        categoryGoods.forEach { item ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ProceduralIcon(item.category, Grades.of(item), frameT,
                                        Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)))
                                    Text(item.name, style = MaterialTheme.typography.bodySmall)
                                }
                                Text("${item.basePrice} 两", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        Text("点击展开查看物品与参考价格", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (categories.isEmpty()) item { Text("没有找到匹配的物品。") }
    }
}

