package com.wanshi.game.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 主页面组：P05 世界 / P06 对话 / P07 人物列表 / P08 人物详情 /
 * P09 行囊 / P10 舆图 / P11 纪事（含成册回读）。
 * 叙事篇幅三档（追加规格）：0简洁 1标准 2小说——小说档长叙事
 * 段首缩进、行距 16/26、段距 12dp，流式逐字接口见
 * TextStreamingText（ui.streamNarrative 置位时本回合叙事逐字呈现）。
 */

// ---------------------------------------------------------------- P05

@Composable
fun P05WorldPage(
    ui: TextUiState,
    settings: TextUiSettings,
    onCommand: (String) -> Unit,
    onOpenPerson: (TextPerson) -> Unit,
    onOpenDialogue: (TextPerson) -> Unit,
    onOpenRoute: (String) -> Unit = {}
) {
    Column(Modifier.fillMaxSize()) {
        if (ui.latestResult.isNotEmpty()) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                C05FeedbackBanner(ui.latestResult)
            }
        }
        // 场景图位预留（规格 7.4）：现阶段零高折叠，HD-2D 回归同 id 嵌入。
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth >= 840.dp) {
                // 横屏双栏 6:4（规格 §五）：左叙事右操作
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(0.6f).fillMaxHeight()) {
                        WorldNarrative(ui, settings, onCommand)
                    }
                    Column(
                        Modifier.weight(0.4f).fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WorldActions(ui, onCommand, onOpenPerson, onOpenDialogue, onOpenRoute)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        WorldNarrative(ui, settings, onCommand)
                    }
                    Column(
                        Modifier.fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WorldActions(ui, onCommand, onOpenPerson, onOpenDialogue, onOpenRoute)
                    }
                }
            }
        }
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            C09FreeInput { onCommand(it) }
        }
    }
}

@Composable
private fun WorldNarrative(ui: TextUiState, settings: TextUiSettings, onCommand: (String) -> Unit) {
    val p = textPalette
    val tier = settings.narrativeDetail.coerceIn(0, 2)
    val text = when (tier) {
        0 -> ui.narrativeBrief.ifBlank { ui.narrative }
        2 -> ui.narrativeNovel.ifBlank { ui.narrativeDetail }.ifBlank { ui.narrative }
        else -> ui.narrative
    }
    val scroll = rememberScrollState()
    var unseen by remember { mutableStateOf(false) }
    LaunchedEffect(ui.latestResult, text) {
        if (settings.autoAdvance) {
            scroll.animateScrollTo(scroll.maxValue)
            unseen = false
        } else if (ui.latestResult.isNotEmpty()) unseen = true
    }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (ui.objectiveText.isNotBlank()) Text(
                "⚑ " + ui.objectiveText, color = p.gold, style = TextType.bodyS
            )
            when {
                ui.pageState.loading -> TextLoadingState(ui.pageState.loadingText)
                ui.pageState.errorText.isNotBlank() ->
                    TextErrorState(ui.pageState.errorText)
                ui.narrativeParas.isNotEmpty() -> {
                    ui.narrativeParas.forEachIndexed { idx, para ->
                        if (ui.streamNarrative && idx == ui.narrativeParas.lastIndex) {
                            TextStreamingText(
                                (if (tier == 2) "　　" else "") + para.text,
                                settings.typingSpeed, stream = true
                            )
                        } else {
                            C02NarrativePara(para, novelStyle = tier == 2)
                        }
                    }
                }
                text.isBlank() -> C15EmptyState(
                    "世", "此处一时无话。观察四周，或打听消息。",
                    "观察四周"
                ) { onCommand("观察四周") }
                else -> {
                    // 长叙事按空行分段，小说档段首缩进；末段可流式
                    val paras = text.split("\n\n").filter { it.isNotBlank() }
                    paras.forEachIndexed { idx, para ->
                        val shown = if (tier == 2) "　　" + para.trim() else para.trim()
                        if (ui.streamNarrative && idx == paras.lastIndex) {
                            TextStreamingText(shown, settings.typingSpeed, stream = true)
                        } else {
                            Text(shown, color = p.ink, style = TextType.body)
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        if (unseen && !settings.autoAdvance) Box(
            Modifier.align(Alignment.BottomEnd).padding(12.dp)
                .heightIn(min = 48.dp)
                .background(p.cinnabar, RoundedCornerShape(TextSpace.RADIUS_BUTTON.dp))
                .semantics { contentDescription = "看最新叙事" }
                .clickable { unseen = false }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) { Text("看最新 ↓", color = p.onCinnabar, style = TextType.bodyS) }
    }
}

@Composable
private fun WorldActions(
    ui: TextUiState,
    onCommand: (String) -> Unit,
    onOpenPerson: (TextPerson) -> Unit,
    onOpenDialogue: (TextPerson) -> Unit,
    onOpenRoute: (String) -> Unit = {}
) {
    val p = textPalette
    var pickedCard by remember(ui.opportunityCards) { mutableStateOf<String?>(null) }
    // 在场人物条（规格 P05）：横滑卡，点进详情，长按快捷对话
    val present = ui.presentPeople.ifEmpty { ui.relations.filter { it.present } }
    if (present.isNotEmpty()) {
        Text("在场", color = p.inkSoft, style = TextType.caption)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            present.forEach { person ->
                Column(
                    Modifier.width(132.dp).heightIn(min = 72.dp)
                        .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                        .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                        .semantics { contentDescription = "在场人物-" + person.name }
                        .clickable { onOpenPerson(person) }
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(person.name, color = p.ink, style = TextType.body,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        person.occupation.ifBlank { person.relationLabel },
                        color = p.inkSoft, style = TextType.caption,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    RelationTierDot(person.relationTier)
                }
            }
        }
    }
    // 机会牌 3 选 1（C04）
    val cards = ui.opportunityCards.take(3)
    if (cards.isNotEmpty()) {
        Text("本时辰机会", color = p.inkSoft, style = TextType.caption)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            cards.forEach { card ->
                C04OpportunityCard(
                    card, selected = pickedCard == card.command,
                    modifier = Modifier.width(168.dp)
                ) {
                    pickedCard = card.command
                    onCommand(card.command)
                }
            }
        }
    }
    // 情境选项 <=6 全宽（C03；「下一时辰」由整合层置首位）
    ui.contextOptions.take(6).forEach { opt ->
        C03OptionButton(opt, onCommand)
    }
    if (cards.isEmpty() && ui.contextOptions.isEmpty()) {
        TextUnwiredNote("情境选项与机会牌")
    }
    // 去处入口（规格 P12–P17/P21 入口：场景选项的固定落点，页面内未接线明示）
    Text("去处", color = p.inkSoft, style = TextType.caption)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(
            "cultivation" to "修炼", "shop" to "集市", "caravan" to "商队",
            "combat" to "战斗", "factions" to "势力", "nation" to "国势",
            "punishment" to "惩罚区"
        ).forEach { (route, label) ->
            TextGhostButton(label) { onOpenRoute(route) }
        }
    }
}

// ---------------------------------------------------------------- P06

@Composable
fun P06DialoguePage(
    ui: TextUiState,
    settings: TextUiSettings,
    npc: TextPerson,
    onCommand: (String) -> Unit,
    onBack: () -> Unit
) {
    val p = textPalette
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TextPageHeader(npc.name, onBack)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextSeal(npc.name)
            Column(Modifier.weight(1f)) {
                Text(
                    listOf(npc.occupation.ifBlank { npc.relationLabel }, npc.knownRealmText)
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    color = p.inkSoft, style = TextType.bodyS
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RelationTierDot(npc.relationTier.ifBlank { npc.relationLabel })
                    if (npc.favor != null || npc.grudge != null || npc.trust != null) Text(
                        listOfNotNull(
                            npc.favor?.let { "好感" + it },
                            npc.grudge?.let { "旧怨" + it },
                            npc.trust?.let { "信任" + it }
                        ).joinToString(" · "),
                        color = p.daiqing, style = TextType.caption
                    )
                }
            }
            C18ChannelBadge(ui.channel)
        }
        Spacer(Modifier.height(8.dp))
        val lines = ui.dialogueLines
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            if (lines.isEmpty()) item {
                C15EmptyState(
                    npc.name, "尚未开口。先打个招呼，或问问近况。",
                    "问近况"
                ) { onCommand("询问" + npc.name + "：近况") }
            }
            items(lines) { line ->
                C10DialogueBubble(
                    line,
                    stream = line === lines.lastOrNull() && !line.fromPlayer,
                    speedTier = settings.typingSpeed
                )
            }
            if (ui.channel == TextChannel.BUSY) item {
                Text(
                    "他沉吟片刻……通道繁忙，可先做别的事，回应到后横幅通知。",
                    color = p.gold, style = TextType.bodyS
                )
            }
        }
        // 快捷话题（整合层按关系解锁给真指令；未给则只留已证「问近况」）
        val topics = ui.dialogueTopics.ifEmpty {
            listOf(TextOption("问近况", "", "询问" + npc.name + "：近况"))
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            topics.forEach { topic ->
                TextGhostButton(topic.label, enabled = topic.enabled) {
                    onCommand(topic.command)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.padding(bottom = 8.dp)) {
            C09FreeInput(
                placeholder = "跟" + npc.name + "说点什么…", sendLabel = "说"
            ) { onCommand("询问" + npc.name + "：" + it) }
        }
    }
}

// ---------------------------------------------------------------- P07

@Composable
fun P07PeoplePage(
    ui: TextUiState,
    onOpenPerson: (TextPerson) -> Unit,
    onQuickTalk: (TextPerson) -> Unit,
    onGoWorld: () -> Unit
) {
    val p = textPalette
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    val filters = listOf("全部", "亲族", "人际", "势力", "仇家")
    val all = (ui.family.map { it.copy(isFamily = true) } + ui.relations)
        .distinctBy { it.id.ifBlank { it.name } }
    val filtered = all.filter { person ->
        val byFilter = when (filter) {
            1 -> person.isFamily
            2 -> !person.isFamily
            3 -> person.factionName.isNotBlank()
            4 -> person.isFoe || person.relationTier in setOf("仇家", "敌对", "旧怨")
            else -> true
        }
        byFilter && (query.isBlank() || person.name.contains(query) ||
            person.occupation.contains(query) || person.relationLabel.contains(query))
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TextPageHeader("人物", trailing = "已结识 " + all.size + " 人")
        C14SearchFilter(query, { query = it }, filters, filter) { filter = it }
        Spacer(Modifier.height(8.dp))
        if (ui.ledger.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth()
                    .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                    .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text("账本", color = p.gold, style = TextType.h2)
                ui.ledger.forEach { C06LedgerRow(it) }
            }
            Spacer(Modifier.height(8.dp))
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            if (filtered.isEmpty()) item {
                C15EmptyState(
                    "人",
                    if (all.isEmpty()) "尚未结识任何人。去场景里走走，与人攀谈。"
                    else "此筛选项下暂无人物。",
                    "回世界走走"
                ) { onGoWorld() }
            }
            items(filtered) { person ->
                C07NpcCard(
                    person,
                    onOpen = { onOpenPerson(person) },
                    onQuickTalk = { onQuickTalk(person) }
                )
            }
        }
    }
}

// ---------------------------------------------------------------- P08

@Composable
fun P08PersonDetailPage(
    ui: TextUiState,
    person: TextPerson,
    onCommand: (String) -> Unit,
    onOpenDialogue: (TextPerson) -> Unit,
    onBack: () -> Unit
) {
    val p = textPalette
    var segment by remember { mutableIntStateOf(if (person.isFamily) 0 else 1) }
    var confirmAttack by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TextPageHeader(person.name, onBack)
        C07NpcCard(person, onOpen = {}, onQuickTalk = { onOpenDialogue(person) })
        if (person.knownRealmText.isBlank()) Text(
            "境界：看不透（境界默认不可见，神识探查会被对方察觉）。",
            color = p.inkSoft, style = TextType.bodyS
        ) else Text(
            "境界（上次所知）：" + person.knownRealmText,
            color = p.inkSoft, style = TextType.bodyS
        )
        C11Segmented(listOf("亲族", "人际账本"), segment) { segment = it }
        if (segment == 0) {
            val kin = ui.family.filter { it.name != person.name }
            if (kin.isEmpty()) {
                C15EmptyState("亲", "亲族关系尚未探查，或此人亲族不在记录中。")
            } else {
                kin.forEach { member ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                            .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(member.relationLabel, color = p.gold, style = TextType.bodyS,
                            modifier = Modifier.width(72.dp))
                        Column(Modifier.weight(1f)) {
                            Text(member.name, color = p.ink, style = TextType.body)
                            if (member.detail.isNotBlank()) Text(
                                member.detail, color = p.inkSoft, style = TextType.caption,
                                maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Text(
                    "未探查的亲族关系以雾面遮蔽，只露公开类。",
                    color = p.inkFaint, style = TextType.caption
                )
            }
        } else {
            if (person.favor == null && person.grudge == null && person.trust == null) {
                TextUnwiredNote("好感/旧怨/信任三值")
            } else {
                listOfNotNull(
                    person.favor?.let { TextLedgerLine("好感", it.toString()) },
                    person.grudge?.let { TextLedgerLine("旧怨", it.toString()) },
                    person.trust?.let { TextLedgerLine("信任", it.toString()) }
                ).forEach { C06LedgerRow(it) }
            }
            if (person.detail.isNotBlank()) Text(
                person.detail, color = p.inkSoft, style = TextType.bodyS
            )
            if (person.lastContact.isNotBlank()) Text(
                "最近往来：" + person.lastContact, color = p.inkSoft, style = TextType.bodyS
            )
        }
        Text("行动", color = p.inkSoft, style = TextType.caption)
        C03OptionButton(TextOption("开始对话", "当面攀谈", "")) { onOpenDialogue(person) }
        if (person.command.isNotBlank()) {
            C03OptionButton(
                TextOption("前往/拜访", person.locationName, person.command), onCommand
            )
        }
        // 未接线行动明示禁用，不摆假钮（规格铁律 1）
        C03OptionButton(
            TextOption("赠礼", "", "", enabled = false, disabledReason = "赠礼结算待接线"),
            onCommand
        )
        C03OptionButton(
            TextOption("神识探查", "范围内必被发现", "", enabled = false,
                disabledReason = "探查结算待接线"),
            onCommand
        )
        C03OptionButton(
            TextOption("攻击", "付代价：体力/关系/恶名", "攻击" + person.name,
                consequence = "危险")
        ) { confirmAttack = true }
        Box(Modifier.padding(bottom = 8.dp)) {
            C09FreeInput(placeholder = "对" + person.name + "做什么，直接说…") {
                onCommand(it)
            }
        }
    }
    if (confirmAttack) C17ConfirmDialog(
        title = "攻击" + person.name + "？",
        message = "动手要付代价：体力、伤势、关系与恶名都会结算，官府与亲族也会记账。",
        confirmLabel = "动手",
        onConfirm = {
            confirmAttack = false
            onCommand("攻击" + person.name)
        },
        onDismiss = { confirmAttack = false }
    )
}

// ---------------------------------------------------------------- P09

@Composable
fun P09BagPage(ui: TextUiState, onCommand: (String) -> Unit, onGoWorld: () -> Unit) {
    val p = textPalette
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    val filters = listOf("全部", "药品", "装备", "材料", "关键")
    val filtered = ui.items.filter { item ->
        (filter == 0 || item.category == filters[filter] ||
            (filters[filter] == "关键" && item.keyItem)) &&
            (query.isBlank() || item.name.contains(query))
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TextPageHeader("行囊", trailing = ui.silverText)
        if (ui.equippedText.isNotBlank()) Text(
            ui.equippedText, color = p.inkSoft, style = TextType.bodyS
        )
        if (ui.capacityProgress >= 0f) {
            Spacer(Modifier.height(6.dp))
            C16Progress("负重", ui.capacityProgress, ui.capacityText)
        } else if (ui.capacityText.isNotBlank()) Text(
            ui.capacityText, color = p.inkSoft, style = TextType.caption
        )
        Spacer(Modifier.height(8.dp))
        C14SearchFilter(query, { query = it }, filters, filter) { filter = it }
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            if (filtered.isEmpty()) item {
                C15EmptyState(
                    "囊",
                    if (ui.items.isEmpty()) "行囊空空。去集市置办，或在山野田间采集。"
                    else "此分类下暂无物品。",
                    "回世界"
                ) { onGoWorld() }
            }
            items(filtered) { item ->
                Column(
                    Modifier.fillMaxWidth()
                        .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                        .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            item.name + " ×" + item.count,
                            color = p.ink, style = TextType.body,
                            modifier = Modifier.weight(1f)
                        )
                        if (item.category.isNotBlank() || item.keyItem) Text(
                            if (item.keyItem) "关键" else item.category,
                            color = p.gold, style = TextType.caption
                        )
                    }
                    if (item.detail.isNotBlank()) Text(
                        item.detail, color = p.inkSoft, style = TextType.bodyS
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (item.command.isNotBlank()) TextGhostButton(
                            "使用", Modifier.weight(1f)
                        ) { onCommand(item.command) }
                        if (item.equipCommand.isNotBlank()) TextGhostButton(
                            "装备", Modifier.weight(1f)
                        ) { onCommand(item.equipCommand) }
                        if (item.keyItem) TextGhostButton(
                            "赠送（关键物品禁赠）", Modifier.weight(1f), enabled = false
                        ) {}
                        else if (item.giftCommand.isNotBlank()) TextGhostButton(
                            "赠送", Modifier.weight(1f)
                        ) { onCommand(item.giftCommand) }
                        if (item.sellCommand.isNotBlank()) TextGhostButton(
                            "出售", Modifier.weight(1f)
                        ) { onCommand(item.sellCommand) }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- P10

@Composable
fun P10MapPage(
    ui: TextUiState,
    onCommand: (String) -> Unit,
    onOpenNation: () -> Unit,
    onOpenFactions: () -> Unit
) {
    val p = textPalette
    var tier by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<TextPlace?>(null) }
    val tiers = listOf("当前一带", "县府", "州", "天下")
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TextPageHeader("舆图", trailing = ui.locationName)
        C11Segmented(tiers, tier) { tier = it; selected = null }
        Spacer(Modifier.height(6.dp))
        Text(
            "图例：▲你 ◆任务 ▣城 ○镇 ░眼界未及。眼界随身份境界展开，未解锁只显雾面传闻。",
            color = p.inkFaint, style = TextType.caption
        )
        Spacer(Modifier.height(8.dp))
        val places = ui.places.filter { it.tier == tier }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            if (places.isEmpty()) item {
                C15EmptyState(
                    "图",
                    when (tier) {
                        2 -> (ui.provinceName.ifBlank { "所属州" }) +
                            "的山川城池尚在传闻里，亲至县府、打听商路后舆图才会展开。"
                        3 -> (ui.countryName.ifBlank { "本国" }) +
                            "之外还有百州百国，只闻其名：商队、游侠与邸报会慢慢拼出天下轮廓。"
                        else -> "暂无已知地点。"
                    }
                )
            }
            items(places) { place ->
                val mark = when {
                    place.isCurrent -> "▲"
                    place.hasQuest -> "◆"
                    place.locked -> "░"
                    place.tier >= 1 -> "▣"
                    else -> "○"
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .background(
                            if (selected?.name == place.name) p.bgCard else p.bgPaper,
                            RoundedCornerShape(TextSpace.RADIUS_CARD.dp)
                        )
                        .border(
                            1.dp,
                            if (place.isCurrent) p.gold else p.line,
                            RoundedCornerShape(TextSpace.RADIUS_CARD.dp)
                        )
                        .semantics { contentDescription = "舆图地点-" + place.name }
                        .clickable { selected = place }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(mark, color = if (place.hasQuest) p.gold else p.daiqing,
                        style = TextType.h2)
                    Column(Modifier.weight(1f)) {
                        Text(
                            place.name,
                            color = if (place.locked) p.inkFaint else p.ink,
                            style = TextType.body, maxLines = 1
                        )
                        val sub = listOf(place.detail, place.rumor)
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        if (sub.isNotBlank()) Text(
                            sub, color = p.inkSoft, style = TextType.caption,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        when {
                            place.isCurrent -> "在此"
                            place.locked -> "传闻"
                            place.estimate.isNotBlank() -> place.estimate
                            else -> place.distanceText
                        },
                        color = p.gold, style = TextType.caption, maxLines = 2
                    )
                }
            }
        }
        selected?.let { place ->
            C08PlaceCard(
                place,
                onGo = if (place.command.isNotBlank()) {
                    { onCommand(place.command) }
                } else null,
                onNation = if (place.nationName.isNotBlank()) onOpenNation else null
            )
            Spacer(Modifier.height(8.dp))
        }
        Row(
            Modifier.padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextGhostButton("国势", Modifier.weight(1f)) { onOpenNation() }
            TextGhostButton("势力/宗门", Modifier.weight(1f)) { onOpenFactions() }
        }
    }
}

// ---------------------------------------------------------------- P11

@Composable
fun P11JournalPage(
    ui: TextUiState,
    onOpenQuest: (TextQuest) -> Unit,
    onGoWorld: () -> Unit
) {
    val p = textPalette
    var segment by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TextPageHeader("纪事")
        C11Segmented(listOf("任务", "生平", "天下", "成册"), segment) { segment = it }
        Spacer(Modifier.height(8.dp))
        when (segment) {
            0 -> LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                if (ui.objectiveText.isNotBlank()) item {
                    Text("⚑ 当前目标：" + ui.objectiveText, color = p.gold, style = TextType.body)
                }
                if (ui.quests.isEmpty()) item {
                    if (ui.objectiveText.isBlank()) C15EmptyState(
                        "事", "暂无任务在身。去世界里走走，机缘自会找上门。",
                        "回世界"
                    ) { onGoWorld() }
                    else TextUnwiredNote("任务列表（当前目标已显示，任务账本待接线）")
                }
                items(ui.quests) { quest ->
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp)
                            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                            .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                            .semantics { contentDescription = "任务-" + quest.title }
                            .clickable { onOpenQuest(quest) }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row {
                            Text(quest.title, color = p.ink, style = TextType.h2,
                                modifier = Modifier.weight(1f))
                            if (quest.kind.isNotBlank()) Text(
                                quest.kind, color = p.gold, style = TextType.caption
                            )
                        }
                        if (quest.progressText.isNotBlank()) Text(
                            quest.progressText, color = p.inkSoft, style = TextType.bodyS
                        )
                        if (quest.nextStep.isNotBlank()) Text(
                            "下一步：" + quest.nextStep, color = p.daiqing, style = TextType.bodyS
                        )
                    }
                }
            }
            1 -> JournalList(ui.journal, "尚无生平纪事。", onGoWorld)
            2 -> if (ui.worldJournal.isEmpty()) {
                Column(Modifier.weight(1f)) {
                    C15EmptyState("天", "天下消息尚未接入：流言、势力动态与极端事件征兆待接线。")
                }
            } else JournalList(ui.worldJournal, "暂无天下消息。", onGoWorld)
            else -> JournalBook(ui, Modifier.weight(1f))
        }
    }
}

@Composable
private fun JournalList(entries: List<String>, emptyText: String, onGoWorld: () -> Unit) {
    val p = textPalette
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        if (entries.isEmpty()) item {
            C15EmptyState("记", emptyText, "回世界") { onGoWorld() }
        }
        items(entries) { entry ->
            Text(
                entry, color = p.ink, style = TextType.bodyS,
                modifier = Modifier.fillMaxWidth()
                    .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                    .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

/**
 * 纪事成册回读（追加规格）：生平条目装订成册分页回读，
 * 小说式排版（段首缩进、16/26 行距），翻页钮 >= 52dp。
 * 册名只用条目范围，不编造章节名。
 */
@Composable
private fun JournalBook(ui: TextUiState, modifier: Modifier = Modifier) {
    val p = textPalette
    val entries = ui.journal
    var page by remember(entries.size) { mutableIntStateOf(0) }
    if (entries.isEmpty()) {
        Column(modifier) {
            C15EmptyState("册", "尚无纪事可成册。这一世的故事写下第一笔后，此处装订回读。")
        }
        return
    }
    val perPage = 6
    val pageCount = (entries.size + perPage - 1) / perPage
    val from = page * perPage
    val slice = entries.subList(from, minOf(from + perPage, entries.size))
    Column(modifier) {
        Text(
            "《" + ui.playerName + "生平》 · 第 " + (from + 1) + "–" +
                (from + slice.size) + " 条 / 共 " + entries.size + " 条",
            color = p.gold, style = TextType.h2
        )
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.weight(1f).fillMaxWidth()
                .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            slice.forEach { entry ->
                Text("　　" + entry, color = p.ink, style = TextType.body)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextGhostButton("上一页", Modifier.weight(1f), enabled = page > 0) { page-- }
            Text(
                (page + 1).toString() + " / " + pageCount,
                color = p.inkSoft, style = TextType.mono
            )
            TextGhostButton(
                "下一页", Modifier.weight(1f), enabled = page < pageCount - 1
            ) { page++ }
        }
    }
}
