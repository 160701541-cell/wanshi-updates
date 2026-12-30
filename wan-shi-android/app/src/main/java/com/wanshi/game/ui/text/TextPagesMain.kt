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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * 主页面组：P05 世界 / P06 对话 / P07 人物列表 / P08 人物详情 /
 * P09 行囊 / P10 舆图 / P11 纪事（含成册回读）。
 * 叙事篇幅三档（追加规格）：0简洁 1标准 2小说——小说档长叙事
 * 段首缩进、行距 16/26、段距 12dp，流式逐字接口见
 * TextStreamingText（ui.streamNarrative 置位时本回合叙事逐字呈现）。
 */

// ---------------------------------------------------------------- P05
// 主屏框架重做（2026-12-30 用户判「像 HTML 不像手游」后）：
// 全屏深色场景区（时辰渐变底+场景题字+金框叙事窗）+ 底部行动坞
// （游戏选项钮，非卡片堆）+ 自由输入。禁止浅纸底细边圆角卡纵向堆叠、
// 网页式小标题分节、表单式输入。数据与指令接线不变。

private val SceneInk = Color(0xFF0E1A16)
private val SceneTeal = Color(0xFF1C332A)
private val SceneWarm = Color(0xFF3A2E1E)
private val GameGold = Color(0xFFC9A24B)
private val GameCream = Color(0xFFF2E7CC)
private val GameMuted = Color(0xFFB7AB8C)

@Composable
fun P05WorldPage(
    ui: TextUiState,
    settings: TextUiSettings,
    onCommand: (String) -> Unit,
    onOpenPerson: (TextPerson) -> Unit,
    onOpenDialogue: (TextPerson) -> Unit,
    onOpenRoute: (String) -> Unit = {},
    onOpenSettings: () -> Unit = {}
) {
    Column(
        Modifier.fillMaxSize().imePadding().background(
            Brush.verticalGradient(listOf(SceneInk, SceneTeal, SceneWarm))
        )
    ) {
        // ---- 场景题字区：地名大字 + 时辰天气牌 + 目标缎带 ----
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        ui.locationName.ifBlank { "江湖" },
                        color = GameCream,
                        style = TextStyle(
                            fontSize = 30.sp, lineHeight = 36.sp,
                            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold
                        )
                    )
                    val sub = listOf(ui.countryName, ui.countyName, ui.dateText.replace(Regex("\\s*\\d{1,2}:\\d{2}$"), ""))
                        .filter { it.isNotBlank() }.distinct().joinToString(" · ")
                    if (sub.isNotBlank()) Text(
                        sub, color = GameMuted,
                        style = TextStyle(fontSize = 13.sp, fontFamily = FontFamily.Serif)
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (ui.hourText.isNotBlank()) SceneChip(ui.hourText)
                    val hw = listOf(ui.seasonText, ui.weatherText)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    if (hw.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        SceneChip(hw)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ui.healthText.isNotBlank()) SceneChip(if (ui.healthText.startsWith("气血")) ui.healthText else "气血 " + ui.healthText)
                if (ui.silverText.isNotBlank()) SceneChip(ui.silverText)
                if (ui.offline) SceneChip("离线")
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(44.dp)
                        .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                        .border(1.dp, GameGold.copy(alpha = 0.65f), CircleShape)
                        .semantics { contentDescription = "打开设置" }
                        .clickable { onOpenSettings() },
                    contentAlignment = Alignment.Center
                ) { Text("⚙", color = GameCream, style = TextStyle(fontSize = 20.sp)) }
            }
            if (ui.objectiveText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth()
                        .background(Color(0xFF5A1F18).copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                        .border(1.dp, GameGold.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("⚑", color = GameGold, style = TextStyle(fontSize = 16.sp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        ui.objectiveText, color = GameCream,
                        style = TextStyle(
                            fontSize = 15.sp, lineHeight = 21.sp,
                            fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold
                        )
                    )
                }
            }
        }
        if (ui.latestResult.isNotEmpty()) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                VisualTheme(VisualPalettes.GameDark) { C05FeedbackBanner(ui.latestResult) }
            }
        }
        // ---- 叙事窗：金双框 + 深底，文字如游戏对白窗 ----
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .background(Color.Black.copy(alpha = 0.38f), RoundedCornerShape(10.dp))
                .border(1.5.dp, GameGold.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                .padding(4.dp)
                .border(0.75.dp, GameGold.copy(alpha = 0.45f), RoundedCornerShape(7.dp))
        ) {
            VisualTheme(VisualPalettes.GameDark) {
                Box(Modifier.fillMaxSize()) {
                    WorldNarrative(ui, settings, onCommand)
                    ScrollFadeBottom(Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        // ---- 行动坞：拇指区，游戏选项钮 + 在场头像条 + 自由输入 ----
        Column(
            Modifier.fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF16241E), Color(0xFF0C1511))
                    ),
                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                )
                .border(
                    1.dp, GameGold.copy(alpha = 0.55f),
                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                )
                .padding(horizontal = 14.dp)
                .padding(top = 10.dp, bottom = 8.dp)
        ) {
            // 机会卡不切：行动坞定高内容全显，不再滚动边缘硬切
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WorldActions(ui, onCommand, onOpenPerson, onOpenDialogue, onOpenRoute)
            }
            Spacer(Modifier.height(8.dp))
            VisualTheme(VisualPalettes.GameDark) {
                C09FreeInput { onCommand(it) }
            }
        }
    }
}

@Composable
private fun SceneChip(text: String) {
    Box(
        Modifier.background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .border(1.dp, GameGold.copy(alpha = 0.65f), RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 5.dp)
    ) {
        Text(
            text, color = GameCream,
            style = TextStyle(
                fontSize = 14.sp, fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}

/** 游戏选项钮：深底金边+左侧印章字，非网页卡片。 */
@Composable
private fun GameOptionButton(
    option: TextOption,
    seal: String,
    onCommand: (String) -> Unit
) {
    val click = rememberDebouncedClick { onCommand(option.command) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp)
            .background(
                if (option.enabled) Color(0xFF22382E) else Color(0xFF1A1F1C),
                RoundedCornerShape(10.dp)
            )
            .border(
                1.dp,
                if (option.enabled) GameGold.copy(alpha = 0.8f)
                else GameMuted.copy(alpha = 0.35f),
                RoundedCornerShape(10.dp)
            )
            .semantics { contentDescription = "选项-" + option.label }
            .clickable(enabled = option.enabled && option.command.isNotBlank()) { click() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(42.dp)
                .background(
                    if (option.enabled) Color(0xFF9E2B1E) else Color(0xFF3A3A34),
                    RoundedCornerShape(8.dp)
                )
                .border(1.dp, GameGold.copy(alpha = 0.7f), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                seal.take(1).ifBlank { "行" }, color = GameCream,
                style = TextStyle(
                    fontSize = 19.sp, fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold
                )
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                option.label,
                color = if (option.enabled) GameCream else GameMuted,
                style = TextStyle(
                    fontSize = 18.sp, lineHeight = 24.sp,
                    fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold
                )
            )
            val sub = when {
                !option.enabled && option.disabledReason.isNotBlank() ->
                    "未开放：" + option.disabledReason
                else -> option.detail
            }
            if (sub.isNotBlank()) Text(
                sub, color = GameMuted,
                style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp)
            )
        }
        if (option.consequence.isNotBlank()) Text(
            option.consequence, color = GameGold,
            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold)
        )
        Text("›", color = GameGold, style = TextStyle(fontSize = 22.sp))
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
    val scope = rememberCoroutineScope()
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
                .padding(horizontal = 16.dp)
                // 底部 64dp 避让「看最新」浮钮，末段文字可滚出钮下不被遮
                .padding(top = 8.dp, bottom = 64.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
            // 半透明小浮钮贴右下角（原实心大钮遮正文）；点按真滚到底
            Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 10.dp)
                .heightIn(min = 40.dp)
                .background(
                    p.cinnabar.copy(alpha = 0.85f),
                    RoundedCornerShape(TextSpace.RADIUS_BUTTON.dp)
                )
                .semantics { contentDescription = "看最新叙事" }
                .clickable {
                    unseen = false
                    scope.launch { scroll.animateScrollTo(scroll.maxValue) }
                }
                .padding(horizontal = 12.dp, vertical = 6.dp),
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
    var pickedCard by remember(ui.opportunityCards) { mutableStateOf<String?>(null) }
    // 在场人物：头像印章条（点头像对话，长按语义走详情钮）
    val present = ui.presentPeople.ifEmpty { ui.relations.filter { it.present } }
    if (present.isNotEmpty()) {
        Text("在场", color = GameGold,
            style = TextStyle(fontSize = 13.sp, fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            present.forEach { person ->
                Column(
                    Modifier.width(132.dp)
                        .semantics { contentDescription = "在场-" + person.name + "，点按对话" }
                        .clickable { onOpenDialogue(person) }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        Modifier.size(44.dp)
                            .background(Color(0xFF9E2B1E), CircleShape)
                            .border(2.dp, GameGold, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            person.name.take(1).ifBlank { "人" }, color = GameCream,
                            style = TextStyle(
                                fontSize = 19.sp, fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                    Text(
                        person.name, color = GameCream, maxLines = 1,
                        style = TextStyle(
                            fontSize = 14.sp, fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                    Text(
                        person.occupation.ifBlank { person.relationLabel },
                        color = GameMuted, maxLines = 1,
                        style = TextStyle(fontSize = 12.sp)
                    )
                }
            }
        }
    }
    // 机会牌与情境选项：统一游戏选项钮
    val cards = ui.opportunityCards.take(2)
    cards.forEach { card ->
        GameOptionButton(
            card,
            seal = card.kind.ifBlank { "机" }
        ) { cmd ->
            pickedCard = cmd
            onCommand(cmd)
        }
    }
    ui.contextOptions.take(2).forEach { opt ->
        GameOptionButton(opt, seal = "行", onCommand = onCommand)
    }
    if (cards.isEmpty() && ui.contextOptions.isEmpty()) {
        GameOptionButton(
            TextOption("观察四周", "看看眼下有什么人、什么事", "观察四周"),
            seal = "观", onCommand = onCommand
        )
    }
    // 去处：横排游戏功能钮
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(
            "cultivation" to "修炼", "shop" to "集市", "caravan" to "商队",
            "combat" to "战斗", "factions" to "势力", "nation" to "国势",
            "punishment" to "惩罚区"
        ).forEach { (route, label) ->
            Box(
                Modifier.heightIn(min = 50.dp)
                    .background(Color(0xFF1E2E26), RoundedCornerShape(10.dp))
                    .border(1.dp, GameGold.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .semantics { contentDescription = "去处-" + label }
                    .clickable { onOpenRoute(route) }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label, color = GameCream,
                    style = TextStyle(
                        fontSize = 16.sp, fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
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
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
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
            verticalArrangement = if (lines.isEmpty())
                Arrangement.Center else Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            if (lines.isEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    C15EmptyState(
                        npc.name, "尚未开口。先打个招呼，或问问近况。"
                    )
                    // 关系上下文卡：只摆真数据，空字段整行消失，不编造
                    val ctxRows = listOf(
                        "身份" to npc.occupation,
                        "关系" to npc.relationLabel,
                        "所在" to npc.locationName,
                        "势力" to npc.factionName,
                        "境界（上次所知）" to npc.knownRealmText,
                        "上次往来" to npc.lastContact,
                        "近况" to npc.detail
                    ).filter { it.second.isNotBlank() }
                    if (ctxRows.isNotEmpty() || npc.favor != null ||
                        npc.grudge != null || npc.trust != null) {
                        TextCardColumn {
                            Text("与" + npc.name + "的账", color = p.gold,
                                style = TextType.h2)
                            ctxRows.forEach { (k, v) ->
                                Text(k + "：" + v, color = p.inkSoft,
                                    style = TextType.bodyS)
                            }
                            if (npc.favor != null || npc.grudge != null ||
                                npc.trust != null) Text(
                                listOfNotNull(
                                    npc.favor?.let { "好感" + it },
                                    npc.grudge?.let { "旧怨" + it },
                                    npc.trust?.let { "信任" + it }
                                ).joinToString(" · "),
                                color = p.daiqing, style = TextType.bodyS
                            )
                        }
                    }
                }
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
        if (topics.size <= 6) {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                topics.forEach { topic ->
                    C03OptionButton(
                        topic.copy(
                            enabled = topic.enabled &&
                                topic.command.isNotBlank()
                        ),
                        onCommand = onCommand
                    )
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                topics.forEach { topic ->
                    TextGhostButton(
                        topic.label,
                        enabled = topic.enabled && topic.command.isNotBlank()
                    ) { onCommand(topic.command) }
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
            TextCardColumn {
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
        C07NpcCard(person, onQuickTalk = { onOpenDialogue(person) })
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
                kin.forEach { member -> C07NpcCard(member) }
                Text(
                    "未探查的亲族关系以雾面遮蔽，只露公开类。",
                    color = p.inkFaint, style = TextType.caption
                )
            }
        } else {
            if (person.favor == null && person.grudge == null && person.trust == null) {
                Text(
                    "好感/旧怨/信任尚未记录：往来之后账本在此明码呈现。",
                    color = p.inkSoft, style = TextType.bodyS
                )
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
        // 赠礼/探查：宿主给了真指令才启用，否则禁用明示（规格铁律 1）
        C03OptionButton(
            if (person.giftCommand.isNotBlank()) {
                TextOption("赠礼", "送礼明码记账", person.giftCommand)
            } else {
                TextOption("赠礼", "", "", enabled = false,
                    disabledReason = "赠礼指令尚未开放（送<物>给<名>）")
            },
            onCommand
        )
        C03OptionButton(
            if (person.probeCommand.isNotBlank()) {
                TextOption("神识探查", "范围内必被发现", person.probeCommand,
                    consequence = "有风险")
            } else {
                TextOption("神识探查", "范围内必被发现", "", enabled = false,
                    disabledReason = "探查指令尚未开放")
            },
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
                TextCardColumn {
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
    val places = ui.places.filter { it.tier == tier }
    val shown = selected?.takeIf { s -> places.any { it.name == s.name } }
        ?: places.firstOrNull { it.isCurrent } ?: places.firstOrNull()
    Column(Modifier.fillMaxSize().background(
        Brush.verticalGradient(listOf(Color(0xFF0E1A16), Color(0xFF16241E), Color(0xFF0C1511)))
    )) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("舆图", color = GameCream,
                style = TextStyle(fontSize = 24.sp, fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
            if (ui.locationName.isNotBlank()) SceneChip(ui.locationName)
        }
        Box(Modifier.padding(horizontal = 16.dp)) {
            C11Segmented(tiers, tier) { tier = it; selected = null }
        }
        Spacer(Modifier.height(8.dp))
        // 全屏真图：地形底 + 道路连线 + 地点节点，点节点看详情
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)
                .background(Color(0xFF1A2B20), RoundedCornerShape(12.dp))
                .clip(RoundedCornerShape(12.dp))
                .border(1.5.dp, GameGold.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
        ) {
            val w = maxWidth; val h = maxHeight
            // 确定性布局：当前地居中，其余按名哈希散布环带
            // 非当前地按哈希序均匀分角、双环交错，防标签扎堆重叠
            val others = places.filter { !it.isCurrent }
                .sortedBy { it.name.hashCode() }
            fun posOf(place: TextPlace): Pair<Float, Float> {
                if (place.isCurrent) return 0.5f to 0.52f
                val idx = others.indexOf(place).coerceAtLeast(0)
                val n = others.size.coerceAtLeast(1)
                val ang = -Math.PI / 2 + idx * 2 * Math.PI / n
                val rad = if (idx % 2 == 0) 0.34f else 0.42f
                val x = (0.5 + rad * kotlin.math.cos(ang)).toFloat().coerceIn(0.12f, 0.88f)
                val y = (0.52 + rad * 1.15 * kotlin.math.sin(ang)).toFloat().coerceIn(0.09f, 0.91f)
                return x to y
            }
            val positions = places.map { posOf(it) }
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                // 山峦/水系装饰（程序地形，非数据）
                val hill = Color(0xFF24382E)
                for (i in 0..7) {
                    val cx = size.width * ((i * 37 % 100) / 100f)
                    val cy = size.height * ((i * 53 % 100) / 100f)
                    drawCircle(hill, radius = size.minDimension * 0.16f,
                        center = androidx.compose.ui.geometry.Offset(cx, cy))
                }
                drawLine(Color(0xFF2E4A5A), 
                    androidx.compose.ui.geometry.Offset(size.width * 0.05f, size.height * 0.85f),
                    androidx.compose.ui.geometry.Offset(size.width * 0.95f, size.height * 0.15f),
                    strokeWidth = 10f)
                // 道路：各节点连当前地
                val cur = positions.getOrNull(places.indexOfFirst { it.isCurrent })
                    ?: (0.5f to 0.52f)
                positions.forEach { (x, y) ->
                    drawLine(GameGold.copy(alpha = 0.45f),
                        androidx.compose.ui.geometry.Offset(size.width * cur.first, size.height * cur.second),
                        androidx.compose.ui.geometry.Offset(size.width * x, size.height * y),
                        strokeWidth = 3f)
                }
            }
            if (places.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        when (tier) {
                            2 -> "眼界未及更远的州。"
                            3 -> "天下轮廓尚在雾中。"
                            else -> "暂无已知地点。"
                        },
                        color = GameMuted,
                        style = TextStyle(fontSize = 16.sp, fontFamily = FontFamily.Serif)
                    )
                }
            }
            places.forEachIndexed { i, place ->
                val (fx, fy) = positions[i]
                val isSel = shown?.name == place.name
                Column(
                    Modifier
                        .offset(x = w * fx - 44.dp, y = h * fy - 30.dp)
                        .width(88.dp)
                        .semantics { contentDescription = "舆图地点-" + place.name }
                        .clickable { selected = place },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier.size(if (place.isCurrent) 34.dp else 26.dp)
                            .background(
                                when {
                                    place.isCurrent -> Color(0xFF9E2B1E)
                                    place.locked -> Color(0xFF3A3A34)
                                    isSel -> GameGold
                                    else -> Color(0xFF22382E)
                                }, CircleShape)
                            .border(if (isSel) 2.5.dp else 1.5.dp, GameGold, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            when {
                                place.isCurrent -> "▲"
                                place.hasQuest -> "◆"
                                place.locked -> "░"
                                else -> "○"
                            },
                            color = if (isSel && !place.isCurrent) Color(0xFF241A08) else GameCream,
                            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        )
                    }
                    Text(
                        place.name,
                        color = if (place.locked) GameMuted else GameCream,
                        maxLines = 1,
                        style = TextStyle(fontSize = 13.sp, fontFamily = FontFamily.Serif,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                    )
                }
            }
        }
        // 选中地点详情条
        if (shown != null) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                    .background(Color(0xFF1B2B23), RoundedCornerShape(10.dp))
                    .border(1.dp, GameGold.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(shown.name, color = GameCream, style = TextType.h2,
                        modifier = Modifier.weight(1f))
                    Text(
                        when {
                            shown.isCurrent -> "你在此"
                            shown.locked -> "眼界未及"
                            else -> shown.distanceText
                        }, color = GameGold, style = TextType.caption)
                }
                val sub = listOf(shown.detail, shown.estimate, shown.roadText,
                    shown.priceText, shown.rumor)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (sub.isNotBlank()) Text(sub, color = p.inkSoft, style = TextType.bodyS)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (shown.command.isNotBlank() && !shown.isCurrent && !shown.locked) {
                        TextPrimaryButton("前往", Modifier.weight(1f)) {
                            onCommand(shown.command)
                        }
                    }
                    if (shown.nationName.isNotBlank()) {
                        TextGhostButton("国势 · " + shown.nationName, Modifier.weight(1f)) {
                            onOpenNation()
                        }
                    }
                }
            }
        }
        Row(
            Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp),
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
                    C15EmptyState(
                        "事", "暂无任务在身。去世界里走走，机缘自会找上门。",
                        "回世界"
                    ) { onGoWorld() }
                }
                items(ui.quests) { quest ->
                    C03OptionButton(
                        TextOption(
                            label = quest.title,
                            detail = listOf(
                                quest.progressText,
                                if (quest.nextStep.isNotBlank()) {
                                    "下一步：" + quest.nextStep
                                } else ""
                            ).filter { it.isNotBlank() }.joinToString(" · "),
                            command = "",
                            consequence = quest.kind
                        )
                    ) { onOpenQuest(quest) }
                }
            }
            1 -> JournalList(ui.journal, "尚无生平纪事。", onGoWorld)
            2 -> if (ui.worldJournal.isEmpty()) {
                Column(Modifier.weight(1f)) {
                    C15EmptyState("天", "暂无天下消息。流言、势力动态与隐患征兆抵达后在此呈现。")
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
            C02NarrativePara(TextNarrativePara("回响", entry))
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
        TextCardColumn(Modifier.weight(1f)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                slice.forEach { entry ->
                    Text("　　" + entry, color = p.ink, style = TextType.body)
                }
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
