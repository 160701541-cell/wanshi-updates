package com.wanshi.game.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 组件库 C01–C18（规格 §四，施工先建组件再拼页）。
 * 全组件：触控 >= 48dp、contentDescription 齐、颜色不作唯一信息载体
 * （涨跌带箭头、关系带文字档）、染色零调用、狂点防护 300ms。
 */

/** 狂点防护（规格 1.5）：同一按钮 300ms 内重复点击只结算一次。 */
@Composable
fun rememberDebouncedClick(action: () -> Unit): () -> Unit {
    var last by remember { mutableLongStateOf(0L) }
    return {
        val now = System.currentTimeMillis()
        if (now - last >= 300L) {
            last = now
            action()
        }
    }
}

/** 方印字（头像位预留 48dp，规格 7.4：现显示姓氏印章字）。 */
@Composable
fun TextSeal(text: String, modifier: Modifier = Modifier, sizeDp: Int = 48) {
    val p = textPalette
    Box(
        modifier.size(sizeDp.dp)
            .background(p.cinnabar, RoundedCornerShape(TextSpace.RADIUS_SEAL.dp))
            .semantics { contentDescription = "印章-" + text },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text.take(1).ifBlank { "世" }, color = p.onCinnabar,
            style = TextType.h2
        )
    }
}

/** C01 状态行：地点·时辰·天气·季节 / 境界·银两·体力 / 设置钮。 */
@Composable
fun C01StatusLine(ui: TextUiState, onOpenSettings: () -> Unit) {
    val p = textPalette
    Column(
        Modifier.fillMaxWidth().background(p.bgCard)
            .border(1.dp, p.line)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 6.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = TextSpace.STATUS_HEIGHT.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val hierarchy = listOf(
                ui.countryName, ui.provinceName, ui.prefectureName,
                ui.countyName, ui.locationName
            ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            Column(Modifier.weight(1f)) {
                Text(
                    hierarchy, color = p.ink, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = TextType.h2
                )
                Text(
                    listOf(ui.dateText, ui.hourText, ui.seasonText, ui.weatherText)
                        .filter { it.isNotBlank() }.joinToString(" · ") +
                        if (ui.offline) " · 离线" else "",
                    color = p.inkSoft, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = TextType.caption
                )
            }
            if (ui.offline) C18ChannelBadge(TextChannel.OFFLINE)
            Box(
                Modifier.size(48.dp)
                    .semantics { contentDescription = "打开设置" }
                    .clickable { onOpenSettings() },
                contentAlignment = Alignment.Center
            ) { Text("⚙", color = p.daiqing, style = TextType.h2) }
        }
        Text(
            listOf(ui.playerName, ui.realmText, ui.silverText, ui.staminaText, ui.healthText)
                .filter { it.isNotBlank() }.joinToString(" · "),
            color = p.inkSoft, maxLines = 2, style = TextType.mono
        )
        if (ui.menaces.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ui.menaces.forEach { m ->
                    Text(
                        m.label + " " + m.value + "/" + m.max,
                        color = if (m.max > 0 && m.value * 10 >= m.max * 7) p.cinnabar else p.gold,
                        style = TextType.caption
                    )
                }
            }
        }
    }
}

/** C02 叙事段：类型色签 场景(墨)/事件(朱砂)/机缘(金)/隐患(黛青)/回响(玉)。 */
@Composable
fun C02NarrativePara(para: TextNarrativePara, novelStyle: Boolean = false) {
    val p = textPalette
    val tagColor = when (para.kind) {
        "事件" -> p.cinnabar
        "机缘" -> p.gold
        "隐患" -> p.daiqing
        "回响" -> p.jade
        else -> p.inkSoft
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.width(3.dp).heightIn(min = 26.dp).background(tagColor))
        Column(Modifier.weight(1f)) {
            if (para.kind.isNotBlank() && para.kind != "场景") {
                Text(para.kind, color = tagColor, style = TextType.caption)
            }
            // 小说式排版：段首缩进两字（全角空格），行距 body 16/26。
            Text(
                if (novelStyle) "　　" + para.text else para.text,
                color = p.ink, style = TextType.body
            )
        }
    }
}

/**
 * 流式逐字呈现（规格 1.4 对话流式 + 追加：长叙事小说式流式接口）。
 * speedTier: 0=15字/秒 1=30字/秒 2=60字/秒；点按跳过全显；
 * 动效关或 stream=false 时整段直显。等待期由调用方显「沉吟」文案。
 */
@Composable
fun TextStreamingText(
    fullText: String,
    speedTier: Int,
    stream: Boolean,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = TextType.body,
    color: Color = textPalette.ink,
    onDone: () -> Unit = {}
) {
    val motion = LocalTextMotion.current
    var shown by remember(fullText) { mutableStateOf(if (stream && motion) 0 else fullText.length) }
    LaunchedEffect(fullText, stream, motion, speedTier) {
        if (!stream || !motion) {
            shown = fullText.length
            onDone()
            return@LaunchedEffect
        }
        val charsPerSec = when (speedTier.coerceIn(0, 2)) {
            0 -> 15; 2 -> 60; else -> 30
        }
        val stepMs = (1000L / charsPerSec).coerceAtLeast(8L)
        while (shown < fullText.length) {
            delay(stepMs)
            shown = (shown + 1).coerceAtMost(fullText.length)
        }
        onDone()
    }
    Text(
        fullText.take(shown) + if (shown < fullText.length) "▌" else "",
        color = color, style = style,
        modifier = modifier
            .semantics { contentDescription = "流式文本，点按全显" }
            .clickable { shown = fullText.length }
    )
}

/** C03 选项钮：全宽 >= 52dp，左文案右后果提示，禁用明示原因。 */
@Composable
fun C03OptionButton(
    option: TextOption,
    onCommand: (String) -> Unit,
    selected: Boolean = false
) {
    val p = textPalette
    val click = rememberDebouncedClick { onCommand(option.command) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = TextSpace.OPTION_MIN.dp)
            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_BUTTON.dp))
            .border(
                if (selected) 2.dp else 1.dp,
                when {
                    selected -> p.cinnabar
                    option.enabled -> p.line
                    else -> p.disabled
                },
                RoundedCornerShape(TextSpace.RADIUS_BUTTON.dp)
            )
            .semantics {
                contentDescription = "选项-" + option.label +
                    if (!option.enabled && option.disabledReason.isNotBlank())
                        "，不可用：" + option.disabledReason else ""
            }
            .clickable(enabled = option.enabled) { click() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                option.label, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (option.enabled) p.ink else p.inkFaint,
                style = TextType.body
            )
            val sub = when {
                !option.enabled && option.disabledReason.isNotBlank() ->
                    "未开放：" + option.disabledReason
                else -> option.detail
            }
            if (sub.isNotBlank()) Text(
                sub, color = p.inkSoft, maxLines = 2,
                overflow = TextOverflow.Ellipsis, style = TextType.bodyS
            )
        }
        if (option.consequence.isNotBlank()) Text(
            option.consequence, color = p.gold, style = TextType.caption
        )
    }
}

/** C03 重载（batch5 CI 修）：尾随 lambda 形态 C03OptionButton(option) { ... }。
 * 主签名末参 selected:Boolean 使尾随 lambda 错位绑定（TextPagesFlow P01
 * L60/69/70 参数类型错位+onCommand 未传值）；本重载末参 onClick:()->Unit
 * 承接尾随 lambda，位置式 (option,onCommand) 与具名 onCommand= 调用不变。 */
@Composable
fun C03OptionButton(
    option: TextOption,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    C03OptionButton(option, onCommand = { onClick() }, selected = selected)
}

/** C04 机会牌：题名+一句话+类型印章；选中上抬 4dp+朱砂描边。 */
@Composable
fun C04OpportunityCard(
    card: TextOption, selected: Boolean, modifier: Modifier = Modifier,
    onPick: () -> Unit
) {
    val p = textPalette
    val click = rememberDebouncedClick(onPick)
    Column(
        modifier.heightIn(min = 96.dp)
            .offset(y = if (selected) (-4).dp else 0.dp)
            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_OPPORTUNITY.dp))
            .border(
                if (selected) 2.dp else 1.dp,
                when {
                    selected -> p.cinnabar
                    card.enabled -> p.gold
                    else -> p.line
                },
                RoundedCornerShape(TextSpace.RADIUS_OPPORTUNITY.dp)
            )
            .semantics { contentDescription = "机会牌-" + card.label }
            .clickable(enabled = card.enabled) { click() }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (card.kind.isNotBlank()) Text(
            card.kind,
            color = when (card.kind) {
                "机缘" -> p.gold; "隐患" -> p.daiqing; else -> p.inkSoft
            },
            style = TextType.caption
        )
        Text(
            card.label, color = if (card.enabled) p.ink else p.inkFaint,
            maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextType.h2
        )
        if (card.detail.isNotBlank()) Text(
            card.detail, color = p.inkSoft, maxLines = 3,
            overflow = TextOverflow.Ellipsis, style = TextType.bodyS
        )
        if (!card.enabled && card.disabledReason.isNotBlank()) Text(
            "未开放：" + card.disabledReason, color = p.inkFaint, style = TextType.caption
        )
    }
}

/**
 * C05 反馈横幅：3 行可展开可关，增益玉/损失朱砂左边条；
 * 同文不重复弹（dismissed 记住）；重要结果由调用方常驻不自动消。
 */
@Composable
fun C05FeedbackBanner(text: String, isLoss: Boolean = false) {
    val p = textPalette
    var dismissed by remember { mutableStateOf<String?>(null) }
    var expanded by remember(text) { mutableStateOf(false) }
    if (text.isEmpty() || text == dismissed) return
    Row(
        Modifier.fillMaxWidth()
            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_BANNER.dp))
            .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_BANNER.dp))
            .padding(start = 0.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier.width(4.dp).heightIn(min = 48.dp)
                .background(if (isLoss) p.cinnabar else p.jade)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text, color = p.ink, style = TextType.bodyS,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
                .heightIn(min = 48.dp, max = if (expanded) 260.dp else 96.dp)
                .then(if (expanded) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .semantics { contentDescription = "行动结果，点按展开或收起" }
                .clickable { expanded = !expanded }
                .padding(vertical = 6.dp)
        )
        Box(
            Modifier.size(48.dp)
                .semantics { contentDescription = "关闭行动结果" }
                .clickable { dismissed = text },
            contentAlignment = Alignment.Center
        ) { Text("✕", color = p.cinnabar, style = TextType.h2) }
    }
}

/** C06 账本行：名目—数值—涨跌箭头，mono 数字，点开看来源明细。 */
@Composable
fun C06LedgerRow(line: TextLedgerLine) {
    val p = textPalette
    var open by remember(line.label, line.amountText) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .semantics { contentDescription = "账本-" + line.label }
            .clickable(enabled = line.detail.isNotBlank()) { open = !open }
            .padding(vertical = 6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(line.label, color = p.ink, style = TextType.bodyS, modifier = Modifier.weight(1f))
            if (line.deltaText.isNotBlank()) {
                val up = line.deltaText.startsWith("+") || line.deltaText.startsWith("↑")
                Text(
                    (if (up) "↑ " else "↓ ") + line.deltaText,
                    color = if (up) p.jade else p.cinnabar, style = TextType.mono
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(line.amountText, color = p.ink, style = TextType.mono)
        }
        if (open && line.detail.isNotBlank()) Text(
            line.detail, color = p.inkSoft, style = TextType.caption
        )
    }
}

/** 关系档色点+文字（颜色不作唯一载体）。 */
@Composable
fun RelationTierDot(tier: String) {
    val p = textPalette
    val color = when (tier) {
        "至交", "亲族", "家人" -> p.jade
        "熟络", "相识" -> p.daiqing
        "仇家", "敌对", "旧怨" -> p.cinnabar
        "生疏", "路人" -> p.inkFaint
        else -> p.gold
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(5.dp)))
        if (tier.isNotBlank()) {
            Spacer(Modifier.width(4.dp))
            Text(tier, color = p.inkSoft, style = TextType.caption)
        }
    }
}

/**
 * C07 NPC 卡：名/身份/关系档色点/三值微条；点进详情，长按快捷对话。
 * onOpen=null 时不可点（详情页头部/亲族行只展示，不摆死点击）；
 * fillWidth=false 供在场人物横滑条定宽复用同一组件。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun C07NpcCard(
    person: TextPerson, modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null, onQuickTalk: (() -> Unit)? = null,
    fillWidth: Boolean = true
) {
    val p = textPalette
    Row(
        modifier.then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = 64.dp)
            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
            .border(1.dp, if (person.present) p.gold else p.line,
                RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
            .semantics { contentDescription = "人物-" + person.name }
            .combinedClickable(
                enabled = onOpen != null || onQuickTalk != null,
                onClick = { onOpen?.invoke() },
                onLongClick = onQuickTalk
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextSeal(person.name)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(person.name, color = p.ink, style = TextType.h2, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                RelationTierDot(person.relationTier.ifBlank { person.relationLabel })
            }
            val sub = listOf(
                person.occupation.ifBlank { person.relationLabel },
                person.locationName,
                if (person.present) "在场" else "",
                person.knownRealmText
            ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            if (sub.isNotBlank()) Text(
                sub, color = p.inkSoft, style = TextType.bodyS,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (person.detail.isNotBlank()) Text(
                person.detail, color = p.inkSoft, style = TextType.caption,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            // 三值微条：整合层给了真值才画，不编造
            if (person.favor != null || person.grudge != null || person.trust != null) {
                Text(
                    listOfNotNull(
                        person.favor?.let { "好感" + it },
                        person.grudge?.let { "旧怨" + it },
                        person.trust?.let { "信任" + it }
                    ).joinToString(" · "),
                    color = p.daiqing, style = TextType.caption
                )
            }
        }
        if (onOpen != null) Text("›", color = p.inkFaint, style = TextType.h2)
    }
}

/**
 * C08 地点卡：名/距离/路况/物价概要/前往钮；舆图列表与底部卡共用同一组件。
 * onSelect 非空时整卡可点选中（列表态），selected 朱砂描边。
 */
@Composable
fun C08PlaceCard(
    place: TextPlace,
    onGo: (() -> Unit)?,
    onNation: (() -> Unit)? = null,
    selected: Boolean = false,
    onSelect: (() -> Unit)? = null
) {
    val p = textPalette
    Column(
        Modifier.fillMaxWidth()
            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
            .border(
                if (selected) 2.dp else 1.dp,
                when {
                    selected -> p.cinnabar
                    place.isCurrent -> p.gold
                    else -> p.line
                },
                RoundedCornerShape(TextSpace.RADIUS_CARD.dp)
            )
            .semantics { contentDescription = "舆图地点-" + place.name }
            .then(
                if (onSelect != null) Modifier.clickable { onSelect() } else Modifier
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                (when {
                    place.isCurrent -> "▲ "
                    place.hasQuest -> "◆ "
                    place.locked -> "░ "
                    else -> ""
                }) + place.name,
                color = if (place.locked) p.inkFaint else p.ink,
                style = TextType.h2, modifier = Modifier.weight(1f)
            )
            Text(
                when {
                    place.isCurrent -> "▲ 你在此"
                    place.locked -> "眼界未及"
                    else -> place.distanceText
                },
                color = p.gold, style = TextType.caption
            )
        }
        val sub = listOf(place.detail, place.estimate, place.roadText, place.priceText, place.rumor)
            .filter { it.isNotBlank() }.joinToString(" · ")
        if (sub.isNotBlank()) Text(sub, color = p.inkSoft, style = TextType.bodyS)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onGo != null && !place.isCurrent && !place.locked) {
                TextPrimaryButton("前往", Modifier.weight(1f)) { onGo() }
            }
            if (onNation != null && place.nationName.isNotBlank()) {
                TextGhostButton("国势 · " + place.nationName, Modifier.weight(1f)) { onNation() }
            }
        }
    }
}

/** 主按钮（朱砂底）：>=52dp。 */
@Composable
fun TextPrimaryButton(
    label: String, modifier: Modifier = Modifier,
    enabled: Boolean = true, onClick: () -> Unit
) {
    val p = textPalette
    val click = rememberDebouncedClick(onClick)
    Box(
        modifier.heightIn(min = TextSpace.OPTION_MIN.dp)
            .background(
                if (enabled) p.cinnabar else p.disabled,
                RoundedCornerShape(TextSpace.RADIUS_BUTTON.dp)
            )
            .semantics { contentDescription = label }
            .clickable(enabled = enabled) { click() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = p.onCinnabar, style = TextType.body, maxLines = 1)
    }
}

/** 次按钮（卡片底+描边）：>=52dp。 */
@Composable
fun TextGhostButton(
    label: String, modifier: Modifier = Modifier,
    enabled: Boolean = true, onClick: () -> Unit
) {
    val p = textPalette
    val click = rememberDebouncedClick(onClick)
    Box(
        modifier.heightIn(min = TextSpace.OPTION_MIN.dp)
            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_BUTTON.dp))
            .border(1.dp, if (enabled) p.daiqing else p.disabled,
                RoundedCornerShape(TextSpace.RADIUS_BUTTON.dp))
            .semantics { contentDescription = label }
            .clickable(enabled = enabled) { click() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label, color = if (enabled) p.daiqing else p.inkFaint,
            style = TextType.body, maxLines = 1
        )
    }
}

/**
 * C09 自由输入框：占位「想做什么，直接说…」，发送钮 >= 48dp，
 * 历史输入上滑召回（点「↺」循环召回上一条，本地真行为）。
 */
@Composable
fun C09FreeInput(
    placeholder: String = "想做什么，直接说…",
    sendLabel: String = "行",
    onSend: (String) -> Unit
) {
    val p = textPalette
    var input by remember { mutableStateOf("") }
    var history by remember { mutableStateOf<List<String>>(emptyList()) }
    var recallIdx by remember { mutableStateOf(-1) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = input, onValueChange = { input = it },
            modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                .semantics { contentDescription = "自由输入" },
            placeholder = { Text(placeholder, color = p.inkFaint) },
            singleLine = true
        )
        if (history.isNotEmpty()) Box(
            Modifier.size(48.dp)
                .semantics { contentDescription = "召回历史输入" }
                .clickable {
                    recallIdx = (recallIdx + 1) % history.size
                    input = history[recallIdx]
                },
            contentAlignment = Alignment.Center
        ) { Text("↺", color = p.daiqing, style = TextType.h2) }
        TextPrimaryButton(sendLabel, Modifier.widthIn(min = 64.dp)) {
            val cmd = input.trim()
            if (cmd.isNotEmpty()) {
                history = (listOf(cmd) + history).distinct().take(20)
                recallIdx = -1
                input = ""
                onSend(cmd)
            }
        }
    }
}

/** C10 对话气泡：玩家右黛青底、NPC 左卡片底；NPC 末条可流式。 */
@Composable
fun C10DialogueBubble(
    line: TextDialogueLine, stream: Boolean = false, speedTier: Int = 1
) {
    val p = textPalette
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (line.fromPlayer) Arrangement.End else Arrangement.Start
    ) {
        Box(
            Modifier.fillMaxWidth(0.85f)
                .background(
                    if (line.fromPlayer) p.daiqing else p.bgCard,
                    RoundedCornerShape(TextSpace.RADIUS_CARD.dp)
                )
                .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (stream && !line.fromPlayer) {
                TextStreamingText(line.text, speedTier, stream = true)
            } else {
                Text(
                    line.text,
                    color = if (line.fromPlayer) p.bgCard else p.ink,
                    style = TextType.body
                )
            }
        }
    }
}

/** C11 分段选择：2–5 段，选中朱砂底，>= 48dp 高。 */
@Composable
fun C11Segmented(options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    val p = textPalette
    Row(
        Modifier.fillMaxWidth()
            .background(p.bgPaper, RoundedCornerShape(TextSpace.RADIUS_BUTTON.dp))
            .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_BUTTON.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .background(
                        if (on) p.cinnabar else Color.Transparent,
                        RoundedCornerShape(7.dp)
                    )
                    .semantics { contentDescription = "分段-" + label }
                    .clickable { onPick(i) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label, color = if (on) p.onCinnabar else p.inkSoft,
                    maxLines = 1, style = TextType.bodyS
                )
            }
        }
    }
}

/** C12 滑杆：右侧数值 mono，步进吸附由 steps 控制。 */
@Composable
fun C12Slider(
    label: String, value: Float, valueRange: ClosedFloatingPointRange<Float>,
    steps: Int, valueText: String, onChange: (Float) -> Unit
) {
    val p = textPalette
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, color = p.ink, style = TextType.bodyS, modifier = Modifier.width(72.dp))
        Slider(
            value = value, onValueChange = onChange, valueRange = valueRange,
            steps = steps, modifier = Modifier.weight(1f)
                .semantics { contentDescription = label },
            colors = SliderDefaults.colors(
                thumbColor = p.cinnabar, activeTrackColor = p.cinnabar,
                inactiveTrackColor = p.line
            )
        )
        Text(valueText, color = p.inkSoft, style = TextType.mono)
    }
}

/** C13 开关：带文字标签整行可点，>= 48dp。 */
@Composable
fun C13SwitchRow(
    label: String, desc: String = "", checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    val p = textPalette
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .semantics { contentDescription = label }
            .clickable { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = p.ink, style = TextType.body)
            if (desc.isNotBlank()) Text(desc, color = p.inkSoft, style = TextType.caption)
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.bgCard, checkedTrackColor = p.jade,
                uncheckedThumbColor = p.bgCard, uncheckedTrackColor = p.inkFaint
            )
        )
    }
}

/** C14 搜索筛选条：搜索框 + 分段筛选（人物/行囊/舆图抽屉共用）。 */
@Composable
fun C14SearchFilter(
    query: String, onQuery: (String) -> Unit,
    filters: List<String>, selected: Int, onFilter: (Int) -> Unit
) {
    val p = textPalette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query, onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .semantics { contentDescription = "搜索" },
            placeholder = { Text("搜索名字…", color = p.inkFaint) },
            singleLine = true
        )
        if (filters.isNotEmpty()) C11Segmented(filters, selected, onFilter)
    }
}

/** C15 空状态：印章字 + 一句话 + 可执行下一步钮（可空）。 */
@Composable
fun C15EmptyState(
    seal: String, message: String,
    nextLabel: String = "", onNext: (() -> Unit)? = null
) {
    val p = textPalette
    Column(
        Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextSeal(seal, sizeDp = 56)
        Text(message, color = p.inkSoft, style = TextType.body)
        if (nextLabel.isNotBlank() && onNext != null) {
            TextGhostButton(nextLabel) { onNext() }
        }
    }
}

/** C16 进度条：带数值与阶段名（境界层/伤势/刑期/生成进度）。 */
@Composable
fun C16Progress(label: String, progress: Float, valueText: String = "") {
    val p = textPalette
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, color = p.inkSoft, style = TextType.bodyS, modifier = Modifier.weight(1f))
            if (valueText.isNotBlank()) Text(valueText, color = p.ink, style = TextType.mono)
        }
        Box(
            Modifier.fillMaxWidth().height(8.dp)
                .background(p.line, RoundedCornerShape(4.dp))
        ) {
            Box(
                Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(8.dp)
                    .background(p.gold, RoundedCornerShape(4.dp))
            )
        }
    }
}

/** C17 确认浮层：危险操作二次确认，后果明示。 */
@Composable
fun C17ConfirmDialog(
    title: String, message: String, confirmLabel: String,
    onConfirm: () -> Unit, onDismiss: () -> Unit
) {
    val p = textPalette
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = p.ink, style = TextType.h2) },
        text = { Text(message, color = p.inkSoft, style = TextType.body) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.heightIn(min = 48.dp)
                    .semantics { contentDescription = confirmLabel }
            ) { Text(confirmLabel, color = p.cinnabar) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
                    .semantics { contentDescription = "取消" }
            ) { Text("取消", color = p.daiqing) }
        },
        containerColor = p.bgCard
    )
}

/** C18 通道徽标：真对话(玉)/离线回应(金)/通道繁忙(朱砂)。 */
@Composable
fun C18ChannelBadge(channel: TextChannel) {
    val p = textPalette
    val color = when (channel) {
        TextChannel.LIVE -> p.jade
        TextChannel.OFFLINE -> p.gold
        TextChannel.BUSY -> p.cinnabar
    }
    Row(
        Modifier.border(1.dp, color, RoundedCornerShape(TextSpace.RADIUS_SEAL.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .semantics { contentDescription = "对话通道-" + channel.label },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).background(color, RoundedCornerShape(4.dp)))
        Spacer(Modifier.width(6.dp))
        Text(channel.label, color = color, style = TextType.caption)
    }
}

/** 页面头：左上返回钮 >= 48dp + 标题（规格铁律 4 返回必达）。 */
@Composable
fun TextPageHeader(title: String, onBack: (() -> Unit)? = null, trailing: String = "") {
    val p = textPalette
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) Box(
            Modifier.size(48.dp)
                .semantics { contentDescription = "返回" }
                .clickable { onBack() },
            contentAlignment = Alignment.Center
        ) { Text("←", color = p.daiqing, style = TextType.h1) }
        Text(title, color = p.ink, style = TextType.h1, modifier = Modifier.weight(1f))
        if (trailing.isNotBlank()) Text(trailing, color = p.inkSoft, style = TextType.caption)
    }
}

/** 加载骨架（规格通用状态）：灰条段落 + 阶段名。 */
@Composable
fun TextLoadingState(text: String) {
    val p = textPalette
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(text, color = p.inkSoft, style = TextType.body)
        listOf(1f, 0.92f, 0.97f, 0.6f).forEach { w ->
            Box(
                Modifier.fillMaxWidth(w).height(16.dp)
                    .background(p.line, RoundedCornerShape(4.dp))
            )
        }
    }
}

/** 错误状态（规格通用状态）：明示原因 + 重试 + 离线继续，不白屏。 */
@Composable
fun TextErrorState(
    message: String, onRetry: (() -> Unit)? = null, onContinue: (() -> Unit)? = null
) {
    val p = textPalette
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("出了岔子", color = p.cinnabar, style = TextType.h2)
        Text(message, color = p.ink, style = TextType.body)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onRetry != null) TextPrimaryButton("重试", Modifier.weight(1f)) { onRetry() }
            if (onContinue != null) TextGhostButton("离线继续", Modifier.weight(1f)) { onContinue() }
        }
    }
}

/** 待接线明示条：数据未接的页/分区统一口径，不编造不摆假钮。 */
@Composable
fun TextUnwiredNote(what: String) {
    val p = textPalette
    Text(
        "待接线：" + what + "的数据尚未接入文字版，接入后此处显示真数据。",
        color = p.gold, style = TextType.bodyS,
        modifier = Modifier.fillMaxWidth()
            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_BANNER.dp))
            .border(1.dp, p.gold, RoundedCornerShape(TextSpace.RADIUS_BANNER.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    )
}

/**
 * 统一卡片容器（布局原语，非新控件）：势力/商品/商队/存档/行囊/设置
 * 分区共用同一卡面样式，页面内不私造卡片描边圆角（规格 7.1）。
 */
@Composable
fun TextCardColumn(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val p = textPalette
    Column(
        modifier.fillMaxWidth()
            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
            .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) { content() }
}

/**
 * 页面四状态门禁（规格通用状态，22 页统一在骨架层套用）：
 * 加载=骨架段落；错误=原因+重试（宿主 retryCommand）+离线继续（关层）；
 * 离线=顶栏徽标条（全玩法可用，对话降级明示）；空状态由各页 C15 承担。
 */
@Composable
fun TextPageStateGate(
    ui: TextUiState,
    onCommand: (String) -> Unit,
    content: @Composable () -> Unit
) {
    val p = textPalette
    var errorDismissed by remember(ui.pageState.errorText) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        if (ui.offline) {
            Row(
                Modifier.fillMaxWidth().background(p.bgCard)
                    .border(1.dp, p.line)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                C18ChannelBadge(TextChannel.OFFLINE)
                Text(
                    "离线可玩：全玩法可用，对话走离线回应并明示，不冒充真对话。",
                    color = p.inkSoft, style = TextType.caption
                )
            }
        }
        when {
            ui.pageState.loading -> TextLoadingState(ui.pageState.loadingText)
            ui.pageState.errorText.isNotBlank() && !errorDismissed ->
                TextErrorState(
                    message = ui.pageState.errorText,
                    onRetry = if (ui.pageState.retryCommand.isNotBlank()) {
                        { onCommand(ui.pageState.retryCommand) }
                    } else null,
                    onContinue = { errorDismissed = true }
                )
            else -> content()
        }
    }
}
