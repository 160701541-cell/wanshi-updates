package com.wanshi.game.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wanshi.game.*
import com.wanshi.game.blackboard.BlackboardWiring

/** Inventory-first presentation: visual item grid, quick filters and compact details. */
@Composable
fun BagGalleryScreen(state: GameState, onAction: (String) -> Unit) {
    val frameT = rememberFrameTime(true)
    var search by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("全部") }
    var selectedItem by remember { mutableStateOf<String?>(null) }
    var showMarket by remember { mutableStateOf(false) }
    val goods = state.inventory.filterValues { it > 0 }.entries.sortedBy { it.key }
    val filtered = goods.filter { entry ->
        val definition = ItemCatalog.find(entry.key)
        (category == "全部" || definition?.category == category) &&
            (search.isBlank() || entry.key.contains(search.trim(), ignoreCase = true) ||
                definition?.category?.contains(search.trim(), ignoreCase = true) == true)
    }
    val localStock = if (state.location == "集市") state.marketStock
        else state.specialtyMarketStock.filterKeys { it.startsWith(state.location + "::") }.mapKeys { it.key.substringAfter("::") }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("行囊", style = MaterialTheme.typography.headlineMedium)
                Text("随身物品与财产", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BagSummaryTile("现银", Money.formatSilver(state.silver), Modifier.weight(1f))
                    BagSummaryTile("物品种类", "${goods.size}", Modifier.weight(1f))
                    BagSummaryTile("物品总数", "${goods.sumOf { it.value.toLong() }}", Modifier.weight(1f))
                }
                Text("灵石 · " + Money.formatSpiritStones(state.inventory.filterKeys { it in Money.spiritStoneGrades }),
                    color = Color(0xFFD8B878), style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(),
                singleLine = true, label = { Text("搜索物品或分类") })
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf("全部") + ItemCatalog.categories).forEach { option ->
                    FilterChip(selected = category == option, onClick = { category = option }, label = { Text(option) })
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("随身物品", style = MaterialTheme.typography.titleLarge)
                Text("${filtered.size} 种", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (filtered.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF17231F))) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (goods.isEmpty()) "行囊尚空" else "没有找到匹配物品", style = MaterialTheme.typography.titleMedium)
                        Text(if (goods.isEmpty()) "采集、交易、制作与探索，都可能让新的物件进入你的行囊。" else "试试其他名称或分类。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                }
            }
        } else {
            items(filtered.chunked(3)) { rowItems ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { entry ->
                        val definition = ItemCatalog.find(entry.key)
                        Card(
                            modifier = Modifier.weight(1f).safeClickable("选物-${entry.key}", 300L) { selectedItem = entry.key },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF192720))
                        ) {
                            Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    if (definition != null) {
                                        ProceduralIcon(definition.category, Grades.ofItem(entry.key), frameT,
                                            Modifier.size(68.dp).clip(RoundedCornerShape(10.dp)))
                                    } else {
                                        Box(Modifier.size(68.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF2B3A31)), contentAlignment = Alignment.Center) {
                                            Text(definition?.category?.take(1) ?: "物", color = Color(0xFFD8B878), style = MaterialTheme.typography.headlineSmall)
                                        }
                                    }
                                    Text("×${entry.value}", modifier = Modifier.align(Alignment.TopEnd)
                                        .background(Color(0xE6101613), RoundedCornerShape(8.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
                                        color = Color(0xFFF0E6D2), style = MaterialTheme.typography.labelSmall)
                                }
                                Text(entry.key, style = MaterialTheme.typography.labelLarge, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                Text(definition?.rarity ?: "普通", color = Color(0xFFD8B878), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF17231F))) {
                Column {
                    Row(Modifier.fillMaxWidth().safeClickable("集市", 300L) { showMarket = !showMarket }.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("本地交易与市场", style = MaterialTheme.typography.titleMedium)
                            Text("${state.location} · 商人库存、供需与区域价格", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(if (showMarket) "收起 －" else "展开 ＋", color = Color(0xFFD8B878), style = MaterialTheme.typography.labelMedium)
                    }
                    if (showMarket) {
                        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(Economy.summary(state), style = MaterialTheme.typography.bodySmall)
                            Text(Business.summary(state), style = MaterialTheme.typography.bodySmall)
                            if (localStock.none { it.value > 0 }) Text("当前地点没有记录到专门库存。", style = MaterialTheme.typography.bodySmall)
                            else localStock.filterValues { it > 0 }.forEach { (name, count) ->
                                // 买×1/×5 复用 WorldEngine 买卖解析→settleTrade，零新结算；
                                // 禁用原因读 tradeRejection 同源；新按钮一律 safeOnClick 隔离防抖
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("$name · 库存 $count · " + BlackboardWiring.shopPriceLine(name,
                                        "参考价 ${state.marketPrices[name] ?: ItemCatalog.find(name)?.basePrice ?: 0} 两"),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f))
                                    listOf(1, 5).forEach { q ->
                                        val why = ActionRules.tradeRejection(state, true, name, q)
                                        TextButton(enabled = why == null,
                                            onClick = { HudTapGuard.safeOnClick("买-$name-$q", 300L) {
                                                onAction("买" + name + q) } }) {
                                            Text("买×" + q)
                                        }
                                    }
                                }
                            }
                            Text("行动指令：看物价、钱庄借贷、还贷、买田、买房、雇工。",
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            Text("区域收购价", style = MaterialTheme.typography.titleSmall)
                            RegionalMarkets.comparisonLines(state).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
    }
    selectedItem?.let { name ->
        val definition = ItemCatalog.find(name)
        AlertDialog(
            onDismissRequest = { selectedItem = null },
            title = { Text(name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("${definition?.rarity ?: "普通"} · ${definition?.category ?: "未分类"}", color = Color(0xFFD8B878), style = MaterialTheme.typography.labelMedium)
                    Text("持有数量：${state.inventory[name] ?: 0}")
                    Text("用途：${definition?.use ?: "暂无说明"}")
                    Text("来源：${definition?.source ?: "未知"}")
                    Text("重量：${definition?.weight ?: 0.0} · 参考价：${definition?.basePrice ?: 0}两")
                    Text(if (definition?.tradable == false) "不可交易" else "可交易" + if (definition?.perishable == true) " · 易腐" else "")
                    // 黑板组5接线: 背包详情显示可用性/使用动作/买卖价(显示价=成交价),
                    // 材料不可用给原因,不再物品拿着不能用也不知道为什么。
                    BlackboardWiring.itemDetailLine(name)?.let {
                        Text(it, color = Color(0xFFD8B878), style = MaterialTheme.typography.bodySmall)
                    }
                    // 按钮矩阵真回调走 runAction->WorldEngine.perform->ItemUse;
                    // 按钮恒显示, 不可用禁用并给原因, 禁止静默消失。
                    val spec = ItemUse.specFor(name)
                    val qty = state.inventory[name] ?: 0
                    val shop = ActionRules.shops[state.location]
                    val shopOpen = shop != null && state.hour in shop.openHours
                    val sellReason = when {
                        definition?.tradable != true -> "不可交易"
                        shop == null -> "此处无商铺，去集市等商铺才能卖"
                        !shopOpen -> "商铺已歇业（" + shop.hoursText + "）"
                        definition.category !in shop.buybackCategories ->
                            "此处不收" + definition.category + "类货物"
                        else -> ""
                    }
                    val equipped = spec != null && ItemUse.equippedIn(state, spec.slot) == name
                    val useReason = when {
                        spec == null -> ItemUse.unusableReason(name)
                        qty <= 0 -> "行囊里没有了"
                        spec.slot == "cultivate" && state.playerIllness >= 2 ->
                            "病势沉重，药力难化，先去医馆诊治"
                        spec.slot == "eat" && state.hunger <= 0 -> "已经吃饱了"
                        spec.slot == "medicine" && state.health >= 100 &&
                            state.injuryLevel <= 0 -> "气血充盈、无伤无痛"
                        else -> ""
                    }
                    if (spec?.slot == "cultivate") {
                        // 丹药实际修为受丹毒打折，只对灵石钉值、丹药标「约」
                        val gain = Cultivation.CONSUMABLES[name] ?: 0
                        Text("效果：修为+" + (if (name.contains("灵石")) "" else "约") + gain,
                            color = Color(0xFFD8B878), style = MaterialTheme.typography.bodySmall)
                    }
                    if (spec != null) {
                        val fx = listOfNotNull(
                            if (spec.hungerDelta != 0) "饥饿" + spec.hungerDelta else null,
                            if (spec.healthDelta != 0) "气血+" + spec.healthDelta else null,
                            if (spec.attackBonus != 0) "攻击+" + spec.attackBonus else null,
                            if (spec.defenceBonus != 0) "防御+" + spec.defenceBonus else null
                        ).joinToString(" · ")
                        if (fx.isNotEmpty()) Text("效果：" + fx,
                            color = Color(0xFFD8B878), style = MaterialTheme.typography.bodySmall)
                    }
                    if (equipped) Text("已装备", color = Color(0xFFD8B878),
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // 本行按钮全走 safeOnClick（新炼化/卖×5 与既有使用/装备/卸下一并隔离）
                        if (spec?.slot == "cultivate")
                            TextButton(enabled = useReason.isEmpty(),
                                onClick = { HudTapGuard.safeOnClick("炼化-$name", 300L) {
                                    onAction("使用物品:" + name); selectedItem = null } }) {
                                Text(if (name.contains("灵石")) "炼化" else "服用")
                            }
                        if (spec?.slot in setOf("eat", "medicine"))
                            TextButton(enabled = useReason.isEmpty(),
                                onClick = { HudTapGuard.safeOnClick("使用-$name", 300L) {
                                    onAction("使用物品:" + name); selectedItem = null } }) {
                                Text("使用")
                            }
                        if (spec?.slot in setOf("weapon", "tool", "clothing") && !equipped)
                            TextButton(enabled = qty > 0,
                                onClick = { HudTapGuard.safeOnClick("装备-$name", 300L) {
                                    onAction("装备物品:" + name); selectedItem = null } }) {
                                Text("装备")
                            }
                        if (equipped)
                            TextButton(onClick = { HudTapGuard.safeOnClick("卸下-$name", 300L) {
                                onAction("卸下物品:" + name); selectedItem = null } }) { Text("卸下") }
                        // 卖×1/×5 复用买卖解析（sellOne 保留兼容旧指令串）；禁用读 tradeRejection
                        listOf(1, minOf(5, qty)).distinct().forEach { q ->
                            val why = ActionRules.tradeRejection(state, false, name, q)
                            TextButton(enabled = why == null,
                                onClick = { HudTapGuard.safeOnClick("卖-$name-$q", 300L) {
                                    onAction("卖" + name + q); selectedItem = null } }) {
                                Text("卖×" + q)
                            }
                        }
                    }
                    if (useReason.isNotEmpty() && spec?.slot in setOf("eat", "medicine", "cultivate"))
                        Text(useReason, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall)
                    if (spec == null) Text(ItemUse.unusableReason(name),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                    if (sellReason.isNotEmpty()) Text(sellReason,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { selectedItem = null }) { Text("收起") } }
        )
    }
}

@Composable
private fun BagSummaryTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF1C2A24)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Color(0xFF9AA79D), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color(0xFFF0E6D2), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}