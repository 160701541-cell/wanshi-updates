package com.wanshi.game.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 详情页组：P12 势力/宗门 / P13 国势 / P14 修炼 / P15 战斗 /
 * P16 商店集市 / P17 商队 / P21 惩罚区 / P22 任务详情。
 * 数据由 TextDataAssembly 组装（势力/国势/商队/惩罚区走文字层真数据，
 * 货架价格/战斗状态/修炼进度走宿主真值）；已证引擎指令真接线，
 * 其余行动 command 空即禁用明示，不摆假钮。
 */

// ---------------------------------------------------------------- P12

@Composable
fun P12FactionsPage(ui: TextUiState, onCommand: (String) -> Unit, onBack: () -> Unit) {
    val p = textPalette
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TextPageHeader("势力 / 宗门", onBack)
        if (ui.factionNoteText.isNotBlank()) Text(
            ui.factionNoteText, color = p.inkFaint, style = TextType.caption
        )
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            if (ui.factions.isEmpty()) item {
                C15EmptyState(
                    "门",
                    "眼界内暂无具名势力。行走江湖、打听消息后，宗门门派与宗教帮派在此列出。"
                )
            }
            items(ui.factions) { faction ->
                TextCardColumn {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextSeal(faction.name)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(faction.name, color = p.ink, style = TextType.h2)
                            Text(
                                listOf(faction.kind, faction.powerText, faction.relationText)
                                    .filter { it.isNotBlank() }.joinToString(" · "),
                                color = p.inkSoft, style = TextType.bodyS
                            )
                        }
                    }
                    if (faction.detail.isNotBlank()) Text(
                        faction.detail, color = p.inkSoft, style = TextType.bodyS
                    )
                    if (faction.memberNames.isNotEmpty()) Text(
                        "关键成员：" + faction.memberNames.joinToString("、"),
                        color = p.daiqing, style = TextType.bodyS
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FactionAction("入门", faction.joinCommand, Modifier.weight(1f), onCommand)
                        FactionAction("任务", faction.questCommand, Modifier.weight(1f), onCommand)
                        FactionAction("敌对", faction.hostileCommand, Modifier.weight(1f), onCommand)
                    }
                }
            }
            if (ui.secretRealms.isNotEmpty()) {
                item {
                    Text("秘境入口", color = p.gold, style = TextType.h2)
                }
                items(ui.secretRealms) { realm ->
                    TextCardColumn {
                        Text(realm.title, color = p.ink, style = TextType.h2)
                        if (realm.detail.isNotBlank()) Text(
                            realm.detail, color = p.inkSoft, style = TextType.bodyS
                        )
                        if (realm.entryCommand.isNotBlank()) {
                            TextPrimaryButton("进入秘境", Modifier.fillMaxWidth()) {
                                onCommand(realm.entryCommand)
                            }
                        } else {
                            TextGhostButton(
                                "进入秘境（未开放：入口指令待宿主接线）",
                                Modifier.fillMaxWidth(), enabled = false
                            ) {}
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FactionAction(
    label: String, command: String, modifier: Modifier, onCommand: (String) -> Unit
) {
    if (command.isBlank()) {
        TextGhostButton(label + "（未开放）", modifier, enabled = false) {}
    } else {
        TextGhostButton(label, modifier) { onCommand(command) }
    }
}

// ---------------------------------------------------------------- P13

@Composable
fun P13NationPage(ui: TextUiState, onBack: () -> Unit) {
    val p = textPalette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TextPageHeader("国势", onBack)
        var selectedName by remember(ui.nation?.name) {
            mutableStateOf(ui.nation?.name ?: "")
        }
        val nation = ui.nations.firstOrNull { it.name == selectedName } ?: ui.nation
        if (nation == null) {
            C15EmptyState(
                "国",
                (ui.countryName.ifBlank { "本国" }) +
                    "不在已知百国图籍中：亲至县府、打听商路展开眼界后，国势在此显示真数字。"
            )
        } else {
            Text(nation.name, color = p.ink, style = TextType.display)
            listOf(
                "人口" to nation.populationText,
                "粮产赋税" to nation.grainTaxText,
                "繁荣" to nation.prosperityText,
                "安全" to nation.safetyText,
                "匪患" to nation.banditText,
                "与修仙关系" to nation.cultivationRelationText,
                "皇权链" to nation.rulerText
            ).filter { it.second.isNotBlank() }.forEach { (label, value) ->
                C06LedgerRow(TextLedgerLine(label, value))
            }
            if (nation.recentEvents.isNotEmpty()) {
                Text("近期大事", color = p.gold, style = TextType.h2)
                nation.recentEvents.forEach { event ->
                    C02NarrativePara(TextNarrativePara("事件", event))
                }
            }
            if (nation.playerRuled) {
                Text("治理", color = p.gold, style = TextType.h2)
                Text(
                    "建国治理面板（税赋/兵源/任命/外交）待宿主接线，未接线不摆假开关。",
                    color = p.inkSoft, style = TextType.bodyS
                )
            }
        }
        if (ui.nations.size > 1) {
            Text("眼界内诸国", color = p.gold, style = TextType.h2)
            ui.nations.forEach { other ->
                C03OptionButton(
                    TextOption(
                        label = other.name,
                        detail = listOf(
                            other.populationText, other.cultivationRelationText
                        ).filter { it.isNotBlank() }.joinToString(" · "),
                        command = "",
                        consequence = if (other.name == nation?.name) "当前" else ""
                    ),
                    onCommand = { selectedName = other.name },
                    selected = other.name == nation?.name
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ---------------------------------------------------------------- P14

@Composable
fun P14CultivationPage(ui: TextUiState, onCommand: (String) -> Unit, onBack: () -> Unit) {
    val p = textPalette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TextPageHeader("修炼", onBack)
        Text(
            "原位修炼：界面只看信息，世界照常运转；闭关期间天下变化出关摘要。",
            color = p.inkSoft, style = TextType.bodyS
        )
        val info = ui.cultivation
        if (info == null) {
            Text(ui.realmText.ifBlank { "境界未明" }, color = p.gold, style = TextType.h1)
            Text(
                "境界层进度与功法列待宿主填入真值；吐纳与修炼可直接进行。",
                color = p.inkSoft, style = TextType.bodyS
            )
        } else {
            Text(info.realmText, color = p.gold, style = TextType.h1)
            C16Progress(
                "第 " + info.layer + " / " + info.layerMax + " 层",
                info.layerProgress,
                (info.layerProgress * 100).toInt().toString() + "%"
            )
            if (info.techniques.isNotEmpty()) {
                Text("功法", color = p.inkSoft, style = TextType.caption)
                info.techniques.forEach { tech ->
                    Text("· " + tech, color = p.ink, style = TextType.body)
                }
            }
            if (info.karmaText.isNotBlank()) Text(
                "业障：" + info.karmaText + "（到顶绝慧，无法突破，须天地灵宝抵消）",
                color = p.cinnabar, style = TextType.bodyS
            )
            if (info.breakthroughText.isNotBlank()) Text(
                "突破条件：" + info.breakthroughText, color = p.inkSoft, style = TextType.bodyS
            )
        }
        Text("修炼方式", color = p.inkSoft, style = TextType.caption)
        // 已证引擎指令真接线
        C03OptionButton(
            TextOption("吐纳修炼", "原位调息，引气入体", "吐纳修炼"), onCommand
        )
        C03OptionButton(
            TextOption("修炼", "按当前功法行功", "修炼"), onCommand
        )
        C03OptionButton(
            if (info?.seclusionCommand?.isNotBlank() == true) {
                TextOption("闭关快进", "闭关期间世界照转，出关给天下变化摘要",
                    info.seclusionCommand)
            } else {
                TextOption("闭关快进", "时长选择与出关摘要", "", enabled = false,
                    disabledReason = "闭关指令待宿主接线")
            },
            onCommand
        )
        C03OptionButton(
            if (info?.elixirCommand?.isNotBlank() == true) {
                TextOption("丹药辅助", "从行囊取丹药辅助行功", info.elixirCommand)
            } else {
                TextOption("丹药辅助", "从行囊取丹药辅助行功", "", enabled = false,
                    disabledReason = "丹药指令待宿主接线")
            },
            onCommand
        )
        if (info != null && info.breakthroughCommand.isNotBlank()) {
            TextPrimaryButton("尝试突破", Modifier.fillMaxWidth()) {
                onCommand(info.breakthroughCommand)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ---------------------------------------------------------------- P15

/**
 * P15 战斗（batch6 分片5 真快照）：敌我气血条/境界上次所知/回合
 * 日志/招式列表（宿主 CombatMoves 映射，未学禁用明示）/四战术
 * 搏斗·游斗·逃跑·投降真指令。combat=null 保留空状态兜底，
 * 只给通用搏斗入口（无敌时引擎真拒绝文案，不假装有敌）。
 * 气血未给（-1）不画假条；敌方境界未探知明示不可见。
 */
@Composable
fun P15CombatPage(ui: TextUiState, onCommand: (String) -> Unit, onBack: () -> Unit) {
    val p = textPalette
    var mode by remember { mutableIntStateOf(0) } // 战术下标，默认搏斗
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TextPageHeader("战斗", onBack)
        val combat = ui.combat
        if (combat == null) {
            C15EmptyState(
                "战",
                "眼下无战斗。遭遇敌人或主动攻击后，敌我气血、境界所知、" +
                    "回合日志与招式在此展开。"
            )
            Spacer(Modifier.height(10.dp))
            C03OptionButton(
                TextOption("搏斗", "与眼前敌人搏斗（无敌时引擎会明示拒绝）", "搏斗"),
                onCommand
            )
        } else {
            Row(
                Modifier.fillMaxWidth()
                    .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                    .border(1.dp, p.cinnabar, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(combat.enemyName, color = p.cinnabar, style = TextType.h2)
                    if (combat.enemyHp >= 0 && combat.enemyMaxHp > 0) {
                        C16Progress(
                            "气血",
                            combat.enemyHp.toFloat() / combat.enemyMaxHp,
                            combat.enemyHp.toString() + "/" + combat.enemyMaxHp
                        )
                    }
                    Text(
                        combat.enemyRealmKnownText.ifBlank { "境界不可见（未探查）" },
                        color = p.inkSoft, style = TextType.bodyS
                    )
                    if (combat.enemyStateText.isNotBlank()) Text(
                        combat.enemyStateText, color = p.inkSoft, style = TextType.bodyS
                    )
                }
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(ui.playerName, color = p.ink, style = TextType.h2)
                    if (combat.selfHp >= 0 && combat.selfMaxHp > 0) {
                        C16Progress(
                            "气血",
                            combat.selfHp.toFloat() / combat.selfMaxHp,
                            combat.selfHp.toString() + "/" + combat.selfMaxHp
                        )
                    }
                    if (combat.selfRealmText.isNotBlank()) Text(
                        combat.selfRealmText, color = p.inkSoft, style = TextType.bodyS
                    )
                    Text(
                        combat.selfStateText.ifBlank {
                            listOf(ui.healthText, ui.staminaText)
                                .filter { it.isNotBlank() }.joinToString(" · ")
                        },
                        color = p.inkSoft, style = TextType.bodyS
                    )
                }
            }
            if (combat.roundText.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(combat.roundText, color = p.gold, style = TextType.caption)
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(combat.log) { entry ->
                    C02NarrativePara(TextNarrativePara("事件", entry))
                }
                if (combat.log.isEmpty()) item {
                    Text("对峙中。选招式，或游斗周旋、寻机脱身、认输保命。",
                        color = p.inkSoft, style = TextType.body)
                }
            }
            val tactics = combat.tacticOptions.ifEmpty {
                TextCreateCombat.tacticOptions()
            }
            C11Segmented(
                tactics.map { it.label },
                mode.coerceIn(0, tactics.lastIndex)
            ) { mode = it }
            Spacer(Modifier.height(8.dp))
            val tactic = tactics[mode.coerceIn(0, tactics.lastIndex)]
            if (tactic.command == "搏斗" && combat.moves.isNotEmpty()) {
                if (combat.movesNoteText.isNotBlank()) Text(
                    combat.movesNoteText, color = p.inkFaint, style = TextType.caption
                )
                combat.moves.forEach { move -> C03OptionButton(move, onCommand) }
                C03OptionButton(tactic, onCommand)
            } else {
                C03OptionButton(tactic, onCommand)
                if (tactic.command == "搏斗" && combat.movesNoteText.isNotBlank()) Text(
                    combat.movesNoteText, color = p.inkFaint, style = TextType.caption
                )
            }
            if (combat.items.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("道具（真扣行囊）", color = p.inkSoft, style = TextType.caption)
                combat.items.forEach { item -> C03OptionButton(item, onCommand) }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}


// ---------------------------------------------------------------- P16

@Composable
fun P16ShopPage(ui: TextUiState, onCommand: (String) -> Unit, onBack: () -> Unit) {
    val p = textPalette
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TextPageHeader(ui.shopName.ifBlank { "商店 / 集市" }, onBack, trailing = "今日价")
        if (ui.shopKeeperText.isNotBlank()) Text(
            ui.shopKeeperText, color = p.inkSoft, style = TextType.bodyS
        )
        Text(ui.silverText, color = p.gold, style = TextType.mono)
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            if (ui.shopItems.isEmpty()) item {
                C15EmptyState(
                    "市",
                    "此处暂无货架。先看今日物价行情，或去集市、坊市交易。",
                    "看物价"
                ) { onCommand("看物价") }
            }
            items(ui.shopItems) { goods ->
                var qty by remember(goods.name) { mutableIntStateOf(1) }
                TextCardColumn {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(goods.name, color = p.ink, style = TextType.body,
                            modifier = Modifier.weight(1f))
                        if (goods.trend.isNotBlank()) Text(
                            when (goods.trend) {
                                "涨" -> "↑ 涨"; "跌" -> "↓ 跌"; else -> "— 平"
                            },
                            color = when (goods.trend) {
                                "涨" -> p.cinnabar; "跌" -> p.jade; else -> p.inkFaint
                            },
                            style = TextType.caption
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(goods.priceText, color = p.gold, style = TextType.mono)
                    }
                    if (goods.stock >= 0) Text(
                        "库存 " + goods.stock, color = p.inkSoft, style = TextType.caption
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // 数量步进只在宿主确认数量语法时出现，不拼未核实指令
                        if (goods.supportsQty) {
                            TextGhostButton("−", Modifier.width(52.dp)) {
                                if (qty > 1) qty--
                            }
                            Text(qty.toString(), color = p.ink, style = TextType.mono)
                            TextGhostButton("+", Modifier.width(52.dp)) { qty++ }
                        }
                        if (goods.buyCommand.isNotBlank()) TextPrimaryButton(
                            "买", Modifier.weight(1f)
                        ) {
                            onCommand(
                                if (goods.supportsQty) goods.buyCommand + ":" + qty
                                else goods.buyCommand
                            )
                        }
                        if (goods.sellCommand.isNotBlank()) TextGhostButton(
                            "卖", Modifier.weight(1f)
                        ) {
                            onCommand(
                                if (goods.supportsQty) goods.sellCommand + ":" + qty
                                else goods.sellCommand
                            )
                        }
                        if (goods.buyCommand.isBlank() && goods.sellCommand.isBlank()) {
                            Text(
                                "买卖指令待宿主接线",
                                color = p.inkFaint, style = TextType.caption
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.padding(bottom = 8.dp)) {
            C03OptionButton(
                TextOption("议价", "凭关系与口才判定", "", enabled = false,
                    disabledReason = "议价指令待宿主接线"),
                onCommand
            )
        }
    }
}

// ---------------------------------------------------------------- P17

@Composable
fun P17CaravanPage(ui: TextUiState, onCommand: (String) -> Unit, onBack: () -> Unit) {
    val p = textPalette
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TextPageHeader("商队", onBack)
        Text(
            "提案制：系统只提案不自动出发，你确认才走。途中遭遇回主屏叙事。",
            color = p.inkSoft, style = TextType.bodyS
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            if (ui.caravanRoutes.isEmpty()) item {
                C15EmptyState(
                    "驼",
                    "暂无商队路线。先打听商路消息，路线提案在此确认出发。",
                    "打听消息"
                ) { onCommand("打听消息") }
            }
            items(ui.caravanRoutes) { route ->
                TextCardColumn {
                    Text(
                        route.fromName + " → " + route.toName,
                        color = p.ink, style = TextType.h2
                    )
                    val sub = listOf(route.distanceText, route.roadText, route.priceGapText)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    if (sub.isNotBlank()) Text(sub, color = p.inkSoft, style = TextType.bodyS)
                    if (route.proposalText.isNotBlank()) Text(
                        "提案：" + route.proposalText, color = p.daiqing, style = TextType.bodyS
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (route.confirmCommand.isNotBlank()) {
                            TextPrimaryButton("确认组队出发", Modifier.weight(1f)) {
                                onCommand(route.confirmCommand)
                            }
                        } else {
                            TextGhostButton(
                                "组队出发（先到起点）", Modifier.weight(1f), enabled = false
                            ) {}
                        }
                        if (route.travelCommand.isNotBlank()) {
                            TextGhostButton("自行前往", Modifier.weight(1f)) {
                                onCommand(route.travelCommand)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- P21

@Composable
fun P21PunishmentPage(ui: TextUiState, onCommand: (String) -> Unit, onBack: () -> Unit) {
    val p = textPalette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TextPageHeader("惩罚区", onBack)
        val info = ui.punishment
        if (info == null) {
            C15EmptyState(
                "戒",
                "眼下不在惩罚区。大牢、养伤、心魔三型共用此框架，量表涨满时自动进入。"
            )
            if (ui.menaces.isNotEmpty()) {
                ui.menaces.forEach { m ->
                    C16Progress(
                        m.label, if (m.max > 0) m.value.toFloat() / m.max else 0f,
                        m.value.toString() + "/" + m.max
                    )
                }
            } else {
                Text(
                    "恶名/伤势/业障量表待宿主填入真值后在此明码呈现。",
                    color = p.inkSoft, style = TextType.bodyS
                )
            }
        } else {
            Text(info.title, color = p.cinnabar, style = TextType.display)
            Text(info.kind, color = p.gold, style = TextType.h2)
            if (info.detail.isNotBlank()) Text(
                info.detail, color = p.ink, style = TextType.body
            )
            C16Progress("进度", info.progress, info.remainingText)
            if (info.options.isEmpty()) {
                Text(
                    info.kind + "内暂无可用行动，期满自动回世界主屏。",
                    color = p.inkSoft, style = TextType.bodyS
                )
            } else {
                info.options.forEach { opt -> C03OptionButton(opt, onCommand) }
            }
            Text(
                "期满自动回世界主屏，并以横幅告知。",
                color = p.inkFaint, style = TextType.caption
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ---------------------------------------------------------------- P22

@Composable
fun P22QuestDetailPage(
    ui: TextUiState,
    quest: TextQuest,
    onCommand: (String) -> Unit,
    onGoMap: () -> Unit,
    onBack: () -> Unit
) {
    val p = textPalette
    var confirmAbandon by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TextPageHeader(quest.title, onBack, trailing = quest.kind)
        if (quest.sourceName.isNotBlank()) Text(
            "来源：" + quest.sourceName, color = p.inkSoft, style = TextType.bodyS
        )
        if (quest.detail.isNotBlank()) Text(quest.detail, color = p.ink, style = TextType.body)
        if (quest.progressText.isNotBlank()) C06LedgerRow(
            TextLedgerLine("进度", quest.progressText)
        )
        if (quest.nextStep.isNotBlank()) Text(
            "下一步：" + quest.nextStep, color = p.daiqing, style = TextType.body
        )
        if (quest.rewardText.isNotBlank()) C06LedgerRow(
            TextLedgerLine("奖励", quest.rewardText)
        )
        when {
            quest.placeName.isNotBlank() &&
                ui.places.any { it.name == quest.placeName && !it.locked } -> {
                TextPrimaryButton("前往 " + quest.placeName, Modifier.fillMaxWidth()) {
                    onCommand("去" + quest.placeName)
                }
                TextGhostButton("在舆图上看", Modifier.fillMaxWidth()) { onGoMap() }
            }
            quest.placeName.isNotBlank() -> Text(
                "目标地点「" + quest.placeName + "」不在已知舆图内，不假导；先打听商路展开眼界。",
                color = p.gold, style = TextType.bodyS
            )
            quest.personName.isNotBlank() -> Text(
                "目标人物：" + quest.personName + "（在人物页查看其所在）。",
                color = p.inkSoft, style = TextType.bodyS
            )
            else -> Text(
                "任务目标地点/人物未指明，不假导；打听消息或看纪事下一步。",
                color = p.inkSoft, style = TextType.bodyS
            )
        }
        if (quest.abandonCommand.isNotBlank()) {
            TextGhostButton("放弃任务", Modifier.fillMaxWidth()) { confirmAbandon = true }
        }
        Spacer(Modifier.height(16.dp))
    }
    if (confirmAbandon) C17ConfirmDialog(
        title = "放弃「" + quest.title + "」？",
        message = "放弃后关系与声望可能受损，进度不保留。",
        confirmLabel = "放弃",
        onConfirm = {
            confirmAbandon = false
            onCommand(quest.abandonCommand)
            onBack()
        },
        onDismiss = { confirmAbandon = false }
    )
}
