package com.wanshi.game.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * batch8 B路：五类文本流组件（治「台词与世界事件夹杂、字体颜色单调」）。
 *
 * 五类一眼可分（不靠颜色单载体，形制+字重+位置三重区分）：
 *  叙事=无框衬线大字首行缩进；台词=左说话人色标引用线+名印；
 *  世界事件=独立卡片+类别字印+底纹水印；系统=居中细线夹字无卡；
 *  账本=等宽芯片横排带箭头。
 *
 * 依赖 A路 TextVisualTheme.kt 约定接口（同包 com.wanshi.game.ui）：
 *  LocalVisualPalette（CompositionLocal<VisualPalette>）、
 *  speakerColor(npcId: String): Color、
 *  VisualPalette 字段 bgPaper/bgCard/bgRaised/ink/cinnabar/gold/jade/line。
 * 本文件只用上述已约定字段，柔和/淡字色由 ink 透明度派生，
 * 不假设 inkSoft/daiqing 等未约定字段（见 batch8/README-B.md 假设清单）。
 * 复用既有：TextNarrativePara/TextOption/TextLedgerLine（TextModels.kt）、
 * LocalTextMotion（TextDesign.kt）、rememberDebouncedClick（TextComponents.kt）。
 * 铁律：染色零调用（无 tint 参数、无 Icon）；可点区域触控 >= 48dp；
 * 狂点防护 300ms；颜色不作唯一信息载体（类别带字印、涨跌带箭头）。
 */

// ---------------------------------------------------------------- 内部小件

/** 柔和字色（ink 72%）/淡字色（ink 50%）：由约定字段派生，不假设额外令牌。 */

/** 按压态底纹：按下时叠 ink 8%（零 tint，纯 background 叠层）。 */
@Composable
private fun Modifier.pressedOverlay(pressed: Boolean, shape: RoundedCornerShape): Modifier {
    val p = LocalVisualPalette.current
    return if (pressed) this.background(p.ink.copy(alpha = 0.08f), shape) else this
}

// ------------------------------------------------------------ 1) 叙事段

/**
 * StreamNarrative 叙事段：衬线 17sp/29sp、首行缩进两字、段后距 10dp，
 * 无卡无框——与台词/事件卡靠「无框大字」区分。
 * dropCap=true 首字下沉（首字 34sp 朱砂衬线占两行高，正文不再缩进）；
 * 适合章回开篇/场景首段，普通段落保持缩进。
 * kind 非「场景」时段首小字标类别（事件朱砂/机缘金/隐患淡墨/回响玉），
 * 与旧 C02 口径一致。onClick 非空时整段可点（>=48dp 高），
 * selected 朱砂左标+淡底，enabled=false 整段降透明且不可点。
 */
@Composable
fun StreamNarrative(
    para: TextNarrativePara,
    modifier: Modifier = Modifier,
    dropCap: Boolean = false,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val p = LocalVisualPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val debounced = rememberDebouncedClick { onClick?.invoke() }
    val shape = RoundedCornerShape(6.dp)
    val kindColor = when (para.kind) {
        "事件" -> p.cinnabar
        "机缘" -> p.gold
        "回响" -> p.jade
        "隐患" -> p.inkSoft
        else -> p.inkFaint
    }
    val bodyStyle = TextStyle(
        fontSize = 17.sp, lineHeight = 29.sp, fontFamily = FontFamily.Serif
    )
    Row(
        modifier.fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .then(if (selected) Modifier.background(p.cinnabar.copy(alpha = 0.06f), shape) else Modifier)
            .pressedOverlay(pressed && enabled, shape)
            .semantics { contentDescription = "叙事-" + para.kind }
            .then(
                if (onClick != null) Modifier.heightIn(min = 48.dp).clickable(
                    interactionSource = interaction, indication = null, enabled = enabled
                ) { debounced() } else Modifier
            )
            .padding(bottom = 10.dp, top = 2.dp)
    ) {
        // 选中左标（未选中占位同宽，文本不跳动）
        Box(
            Modifier.width(3.dp).heightIn(min = 29.dp)
                .background(if (selected) p.cinnabar else Color.Transparent)
        )
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            if (para.kind.isNotBlank() && para.kind != "场景") {
                Text(
                    para.kind, color = kindColor,
                    style = TextStyle(
                        fontSize = 12.sp, lineHeight = 18.sp,
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold
                    )
                )
            }
            if (dropCap && para.text.isNotEmpty()) {
                Row {
                    Text(
                        para.text.take(1), color = p.cinnabar,
                        style = TextStyle(
                            fontSize = 34.sp, lineHeight = 40.sp,
                            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.padding(end = 4.dp, top = 2.dp)
                    )
                    Text(para.text.drop(1), color = p.ink, style = bodyStyle)
                }
            } else {
                // 首行缩进两字（全角空格，中文小说排版惯例，同旧 C02 novelStyle）
                Text("　　" + para.text, color = p.ink, style = bodyStyle)
            }
        }
    }
}

// ------------------------------------------------------------ 2) 台词

/** 台词变体：普通/内心独白（斜体淡色）/喊话（加粗放大）。 */
enum class StreamDialogueVariant { NORMAL, INNER, SHOUT }

/**
 * StreamDialogue 台词：左 3dp 说话人色标引用线（speakerColor 按 npcId
 * 稳定取色，同一人全程同色）+ 说话人名小印（色标底+纸色字）+ 台词正文。
 * 与叙事段区分：有色线有名印、字号 16sp 无缩进；与事件卡区分：无卡面。
 * INNER 内心独白：斜体+淡墨+名印后加「（心）」，引用线半透明；
 * SHOUT 喊话：18sp 加粗+名印后加「（喊）」，引用线加粗至 5dp。
 * fromPlayer=true 时色标改用玉色（玩家固定色，不走 npc 取色）、名印显「你」
 * 除非 speakerName 非空。selected 色线外加朱砂描边底，禁用降透明。
 */
@Composable
fun StreamDialogue(
    speakerId: String,
    speakerName: String,
    text: String,
    modifier: Modifier = Modifier,
    variant: StreamDialogueVariant = StreamDialogueVariant.NORMAL,
    fromPlayer: Boolean = false,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val p = LocalVisualPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val debounced = rememberDebouncedClick { onClick?.invoke() }
    val shape = RoundedCornerShape(6.dp)
    val speaker = if (fromPlayer) p.jade else SpeakerColors.forNpc(speakerId, p.isNight)
    val barWidth = if (variant == StreamDialogueVariant.SHOUT) 5.dp else 3.dp
    val barColor = if (variant == StreamDialogueVariant.INNER) speaker.copy(alpha = 0.45f) else speaker
    val nameText = speakerName.ifBlank { if (fromPlayer) "你" else "无名" } + when (variant) {
        StreamDialogueVariant.INNER -> "（心）"
        StreamDialogueVariant.SHOUT -> "（喊）"
        StreamDialogueVariant.NORMAL -> ""
    }
    val bodyStyle = when (variant) {
        StreamDialogueVariant.INNER -> TextStyle(
            fontSize = 16.sp, lineHeight = 26.sp,
            fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic
        )
        StreamDialogueVariant.SHOUT -> TextStyle(
            fontSize = 18.sp, lineHeight = 28.sp,
            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold
        )
        StreamDialogueVariant.NORMAL -> TextStyle(
            fontSize = 16.sp, lineHeight = 26.sp, fontFamily = FontFamily.Serif
        )
    }
    Row(
        modifier.fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .then(
                if (selected) Modifier.background(speaker.copy(alpha = 0.08f), shape)
                    .border(1.dp, p.cinnabar, shape)
                else Modifier
            )
            .pressedOverlay(pressed && enabled, shape)
            .semantics { contentDescription = "台词-" + nameText }
            .then(
                if (onClick != null) Modifier.heightIn(min = 48.dp).clickable(
                    interactionSource = interaction, indication = null, enabled = enabled
                ) { debounced() } else Modifier
            )
            .padding(vertical = 6.dp, horizontal = 4.dp)
    ) {
        Box(Modifier.width(barWidth).heightIn(min = 26.dp).background(barColor))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // 说话人名小印：色标底 + 纸色字（零 tint）
            Box(
                Modifier.background(speaker, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(
                    nameText, color = p.bgPaper, maxLines = 1,
                    style = TextStyle(
                        fontSize = 12.sp, lineHeight = 18.sp,
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold
                    )
                )
            }
            Text(
                text,
                color = if (variant == StreamDialogueVariant.INNER) p.inkSoft else p.ink,
                style = bodyStyle
            )
        }
    }
}

// ------------------------------------------------------------ 3) 世界事件卡

/** 世界事件五类：字印/左边色条/底纹水印各异，类别文字明示不靠颜色单载体。 */
enum class StreamEventCategory(val label: String, val sealChar: String) {
    TREND("大势", "势"),
    RUMOR("流言", "闻"),
    FAMINE("灾荒", "荒"),
    WAR("战争", "战"),
    JOY("喜事", "喜")
}

/**
 * StreamWorldEvent 世界事件卡：独立卡片（bgCard+描边）与叙事/台词彻底分开——
 * 类别字印（色底方印）+ 类别名 + 标题 + 正文 + 时间·地点行，
 * 右下大号类别字水印底纹（类别色 7% 透明），左边色条按五类：
 * 大势金/流言淡墨/灾荒朱砂半/战争朱砂全且条加粗 6dp/喜事玉。
 * 折叠展开：默认展开正文，点右上钮（48dp）折叠只留标题行，
 * animateContentSize 平滑（动效关时直切）；initiallyExpanded 控初态，
 * expanded 非空时受控。selected 朱砂 2dp 描边，禁用降透明不可折叠。
 */
@Composable
fun StreamWorldEvent(
    category: StreamEventCategory,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    timeText: String = "",
    placeText: String = "",
    initiallyExpanded: Boolean = true,
    expanded: Boolean? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val p = LocalVisualPalette.current
    val motion = LocalTextMotion.current
    var innerExpanded by remember(title, body) { mutableStateOf(initiallyExpanded) }
    val isExpanded = expanded ?: innerExpanded
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val debounced = rememberDebouncedClick { onClick?.invoke() }
    val shape = RoundedCornerShape(12.dp)
    val catColor = when (category) {
        StreamEventCategory.TREND -> p.gold
        StreamEventCategory.RUMOR -> p.inkSoft
        StreamEventCategory.FAMINE -> p.cinnabar.copy(alpha = 0.62f)
        StreamEventCategory.WAR -> p.cinnabar
        StreamEventCategory.JOY -> p.jade
    }
    val barWidth = if (category == StreamEventCategory.WAR) 6.dp else 4.dp
    Box(
        modifier.fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(p.bgCard, shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) p.cinnabar else p.line, shape)
            .pressedOverlay(pressed && enabled, shape)
            .semantics { contentDescription = "世界事件-" + category.label + "-" + title }
            .then(
                if (onClick != null) Modifier.clickable(
                    interactionSource = interaction, indication = null, enabled = enabled
                ) { debounced() } else Modifier
            )
    ) {
        // 底纹水印：大号类别字，右下角探出卡面（clip 裁切）
        Text(
            category.sealChar, color = catColor.copy(alpha = 0.07f),
            style = TextStyle(
                fontSize = 88.sp, lineHeight = 88.sp,
                fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold
            ),
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 10.dp, y = 18.dp)
        )
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.width(barWidth).heightIn(min = 64.dp).background(catColor))
            Column(
                Modifier.weight(1f)
                    .then(if (motion) Modifier.animateContentSize(tween(220)) else Modifier)
                    .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 类别字印
                    Box(
                        Modifier.size(28.dp)
                            .background(catColor, RoundedCornerShape(5.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            category.sealChar, color = p.bgPaper,
                            style = TextStyle(
                                fontSize = 16.sp, lineHeight = 20.sp,
                                fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold
                            )
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            category.label, color = catColor,
                            style = TextStyle(
                                fontSize = 12.sp, lineHeight = 16.sp,
                                fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold
                            )
                        )
                        Text(
                            title, color = p.ink, maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                fontSize = 17.sp, lineHeight = 24.sp,
                                fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                    // 折叠钮 48dp
                    Box(
                        Modifier.size(48.dp)
                            .semantics {
                                contentDescription = if (isExpanded) "折叠事件" else "展开事件"
                            }
                            .clickable(enabled = enabled) {
                                if (expanded == null) innerExpanded = !innerExpanded
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (isExpanded) "▾" else "▸", color = p.inkSoft,
                            style = TextStyle(fontSize = 18.sp, lineHeight = 22.sp)
                        )
                    }
                }
                if (isExpanded && body.isNotBlank()) {
                    Text(
                        body, color = p.ink,
                        style = TextStyle(
                            fontSize = 15.sp, lineHeight = 24.sp, fontFamily = FontFamily.Serif
                        )
                    )
                }
                val meta = listOf(timeText, placeText)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        meta, color = p.inkFaint,
                        style = TextStyle(fontSize = 12.sp, lineHeight = 18.sp)
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------ 4) 系统提示

/**
 * StreamSystemNote 系统提示：居中细线夹字、淡色 12sp 小字、不占卡片——
 * 「—— 已自动存档 ——」式，与正文靠留白+细线区分，绝不冒充叙事。
 * onClick 非空时整行可点且高 >= 48dp（如点开详情），否则纯展示不摆死点击。
 */
@Composable
fun StreamSystemNote(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val p = LocalVisualPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val debounced = rememberDebouncedClick { onClick?.invoke() }
    val shape = RoundedCornerShape(6.dp)
    val noteColor = if (selected) p.cinnabar else p.inkFaint
    Row(
        modifier.fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .pressedOverlay(pressed && enabled, shape)
            .semantics { contentDescription = "系统提示-" + text }
            .then(
                if (onClick != null) Modifier.heightIn(min = 48.dp).clickable(
                    interactionSource = interaction, indication = null, enabled = enabled
                ) { debounced() } else Modifier.heightIn(min = 28.dp)
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(p.line))
        Text(
            text, color = noteColor, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, letterSpacing = 1.sp)
        )
        Box(Modifier.weight(1f).height(1.dp).background(p.line))
    }
}

// ------------------------------------------------------------ 5) 账本变化芯片

/**
 * StreamLedgerDelta 账本变化：等宽字体芯片横排（FlowRow 自动换行），
 * 每枚「名目 ▲ +12」增玉绿/减朱砂红，箭头+正负号双载体不靠颜色单辨。
 * 数据复用 TextLedgerLine：deltaText 以 +/↑ 开头判增、-/↓ 判减，
 * 无 delta 时显 amountText 中性墨色。onPick 非空时芯片可点（>=48dp 高，
 * 点开来源明细由调用方处理），selectedIndex 选中芯片朱砂描边+淡底。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StreamLedgerDelta(
    lines: List<TextLedgerLine>,
    modifier: Modifier = Modifier,
    selectedIndex: Int = -1,
    enabled: Boolean = true,
    onPick: ((Int) -> Unit)? = null
) {
    val p = LocalVisualPalette.current
    if (lines.isEmpty()) return
    FlowRow(
        modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        lines.forEachIndexed { i, line ->
            val delta = line.deltaText.trim()
            val isGain = delta.startsWith("+") || delta.startsWith("↑") || delta.startsWith("▲")
            val isLoss = delta.startsWith("-") || delta.startsWith("↓") || delta.startsWith("▼")
            val deltaColor = when {
                isGain -> p.jade
                isLoss -> p.cinnabar
                else -> p.inkSoft
            }
            val arrow = when {
                isGain -> "▲ "
                isLoss -> "▼ "
                else -> ""
            }
            val selected = i == selectedIndex
            val chipShape = RoundedCornerShape(8.dp)
            val interaction = remember(line.label, line.deltaText) { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val debounced = rememberDebouncedClick { onPick?.invoke(i) }
            Row(
                Modifier.heightIn(min = 48.dp)
                    .clip(chipShape)
                    .background(
                        if (selected) p.cinnabar.copy(alpha = 0.08f) else p.bgRaised, chipShape
                    )
                    .border(
                        if (selected) 2.dp else 1.dp,
                        if (selected) p.cinnabar else p.line, chipShape
                    )
                    .pressedOverlay(pressed && enabled, chipShape)
                    .semantics {
                        contentDescription = "账本变化-" + line.label + " " +
                            (if (delta.isNotBlank()) delta else line.amountText)
                    }
                    .then(
                        if (onPick != null) Modifier.clickable(
                            interactionSource = interaction, indication = null, enabled = enabled
                        ) { debounced() } else Modifier
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    line.label, color = p.inkSoft, maxLines = 1,
                    style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
                )
                Text(
                    arrow + if (delta.isNotBlank()) delta else line.amountText,
                    color = deltaColor, maxLines = 1,
                    style = TextStyle(
                        fontSize = 14.sp, lineHeight = 20.sp,
                        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold
                    )
                )
            }
        }
    }
}

// ------------------------------------------------------------ 6) 机会牌翻牌

/** 机会牌稀有度：描边色+光晕强度+字印，文字明示档位不靠颜色单载体。 */
enum class StreamRarity(val label: String) {
    COMMON("寻常"), RARE("难得"), EPIC("机缘"), LEGEND("天命")
}

/**
 * OpportunityFlipCard 机会牌翻牌感：入场 3D 翻转（rotationY 90°→0°，
 * 前半程显牌背字印纹样、过半翻出牌面，cameraDistance 防透视畸变），
 * 稀有度描边+光晕（shadow 着色取稀有度色，零 tint——shadow 的
 * ambient/spot 色是阴影色非染色），按压缩放 0.97，选中上抬 4dp+朱砂描边。
 * 动效关（LocalTextMotion=false）直显牌面无翻转无缩放动画。
 * 数据复用 TextOption（label/detail/kind/enabled/disabledReason），
 * flipKey 变化时重播翻牌（新一轮机会刷新传新 key）。
 */
@Composable
fun OpportunityFlipCard(
    card: TextOption,
    modifier: Modifier = Modifier,
    rarity: StreamRarity = StreamRarity.COMMON,
    selected: Boolean = false,
    flipKey: Any = card.label,
    onPick: () -> Unit
) {
    val p = LocalVisualPalette.current
    val motion = LocalTextMotion.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val debounced = rememberDebouncedClick(onPick)
    val shape = RoundedCornerShape(14.dp)
    val rarityColor = when (rarity) {
        StreamRarity.COMMON -> p.line
        StreamRarity.RARE -> p.jade
        StreamRarity.EPIC -> p.gold
        StreamRarity.LEGEND -> p.cinnabar
    }
    val glowDp = when (rarity) {
        StreamRarity.COMMON -> 2.dp
        StreamRarity.RARE -> 6.dp
        StreamRarity.EPIC -> 10.dp
        StreamRarity.LEGEND -> 16.dp
    }
    // 翻转入场：90°（侧立）→0°（正面），动效关直接 0°
    val rotation = remember(flipKey) { Animatable(if (motion) 90f else 0f) }
    LaunchedEffect(flipKey, motion) {
        if (motion) {
            rotation.snapTo(90f)
            rotation.animateTo(0f, tween(durationMillis = 520))
        } else {
            rotation.snapTo(0f)
        }
    }
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && card.enabled && motion) 0.97f else 1f,
        animationSpec = tween(120), label = "flipCardPressScale"
    )
    val rot = rotation.value
    val showBack = rot > 45f
    Box(
        modifier.heightIn(min = 112.dp)
            .offset(y = if (selected) (-4).dp else 0.dp)
            .alpha(if (card.enabled) 1f else 0.45f)
            .graphicsLayer {
                rotationY = rot
                scaleX = pressScale
                scaleY = pressScale
                cameraDistance = 14f * density
            }
            .shadow(
                elevation = if (selected) glowDp + 4.dp else glowDp,
                shape = shape,
                ambientColor = rarityColor, spotColor = rarityColor
            )
            .clip(shape)
            .background(if (showBack) p.bgRaised else p.bgCard, shape)
            .border(
                when {
                    selected -> 2.dp
                    rarity == StreamRarity.LEGEND || rarity == StreamRarity.EPIC -> 2.dp
                    else -> 1.dp
                },
                if (selected) p.cinnabar else rarityColor, shape
            )
            .semantics { contentDescription = "机会牌-" + rarity.label + "-" + card.label }
            .clickable(
                interactionSource = interaction, indication = null, enabled = card.enabled
            ) { debounced() }
            .padding(12.dp)
    ) {
        if (showBack) {
            // 牌背：居中「世」字印 + 菱纹分隔（翻转前半程可见）
            Column(
                Modifier.fillMaxWidth().heightIn(min = 88.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    Modifier.size(44.dp).background(p.cinnabar, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "世", color = p.bgPaper,
                        style = TextStyle(
                            fontSize = 24.sp, lineHeight = 28.sp,
                            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold
                        )
                    )
                }
                Spacer(Modifier.height(8.dp))
                OrnamentDivider(StreamOrnament.DIAMOND, Modifier.fillMaxWidth(0.7f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (card.kind.isNotBlank()) {
                        Text(
                            card.kind,
                            color = when (card.kind) {
                                "机缘" -> p.gold
                                "隐患" -> p.inkSoft
                                else -> p.inkSoft
                            },
                            style = TextStyle(
                                fontSize = 12.sp, lineHeight = 18.sp,
                                fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                    // 稀有度档位文字（颜色不作唯一载体）
                    Box(
                        Modifier.border(1.dp, rarityColor, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            rarity.label,
                            color = if (rarity == StreamRarity.COMMON) p.inkSoft else rarityColor,
                            style = TextStyle(fontSize = 11.sp, lineHeight = 16.sp)
                        )
                    }
                    if (selected) {
                        Text(
                            "✓ 已选", color = p.cinnabar,
                            style = TextStyle(
                                fontSize = 12.sp, lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                }
                Text(
                    card.label,
                    color = if (card.enabled) p.ink else p.inkFaint,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        fontSize = 18.sp, lineHeight = 26.sp,
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold
                    )
                )
                if (card.detail.isNotBlank()) {
                    Text(
                        card.detail, color = p.inkSoft,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontSize = 14.sp, lineHeight = 22.sp)
                    )
                }
                if (card.consequence.isNotBlank()) {
                    Text(
                        card.consequence, color = p.gold,
                        style = TextStyle(fontSize = 12.sp, lineHeight = 18.sp)
                    )
                }
                if (!card.enabled && card.disabledReason.isNotBlank()) {
                    Text(
                        "未开放：" + card.disabledReason, color = p.inkFaint,
                        style = TextStyle(fontSize = 12.sp, lineHeight = 18.sp)
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------ 7) 流式打字

/**
 * StreamingTypewriter 流式打字：逐字显现+光标「▌」呼吸（透明度 0.25↔1
 * 往返），点按跳过全显（触控高 >= 48dp），打完光标消失并回调 onDone。
 * 动效关（LocalTextMotion=false）或 stream=false 时整段直显、无光标，
 * 仍回调 onDone 一次。charsPerSec 默认 30（旧 TextStreamingText 中档）。
 * 与旧 TextStreamingText 区别：光标呼吸动画、样式默认衬线 17sp 叙事档、
 * 跳过区整段 48dp；旧组件保留不动，页面逐步迁移。
 */
@Composable
fun StreamingTypewriter(
    fullText: String,
    modifier: Modifier = Modifier,
    stream: Boolean = true,
    charsPerSec: Int = 30,
    style: TextStyle = TextStyle(
        fontSize = 17.sp, lineHeight = 29.sp, fontFamily = FontFamily.Serif
    ),
    color: Color? = null,
    onDone: () -> Unit = {}
) {
    val p = LocalVisualPalette.current
    val motion = LocalTextMotion.current
    val active = stream && motion
    var shown by remember(fullText) {
        mutableIntStateOf(if (active) 0 else fullText.length)
    }
    var doneFired by remember(fullText) { mutableStateOf(false) }
    LaunchedEffect(fullText, active, charsPerSec) {
        if (!active) {
            shown = fullText.length
            if (!doneFired) { doneFired = true; onDone() }
            return@LaunchedEffect
        }
        val stepMs = (1000L / charsPerSec.coerceIn(5, 120)).coerceAtLeast(8L)
        while (shown < fullText.length) {
            delay(stepMs)
            shown = (shown + 1).coerceAtMost(fullText.length)
        }
        if (!doneFired) { doneFired = true; onDone() }
    }
    val typing = shown < fullText.length
    // 光标呼吸：仅打字中且动效开时跑无限动画，打完即停
    val cursorAlpha = if (typing && motion) {
        val transition = rememberInfiniteTransition(label = "typewriterCursor")
        val a by transition.animateFloat(
            initialValue = 0.25f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse),
            label = "cursorAlpha"
        )
        a
    } else 0f
    Box(
        modifier.fillMaxWidth().heightIn(min = 48.dp)
            .semantics { contentDescription = "流式文本，点按全显" }
            .clickable(enabled = typing) { shown = fullText.length }
    ) {
        // 单 Text + AnnotatedString：光标段朱砂色呼吸，正文段恒定墨色，
        // 光标位置由排版引擎保证与字尾严丝合缝（不用占位叠层估宽）。
        val annotated = androidx.compose.ui.text.buildAnnotatedString {
            append(fullText.take(shown))
            if (typing) {
                pushStyle(
                    androidx.compose.ui.text.SpanStyle(
                        color = p.cinnabar.copy(alpha = cursorAlpha)
                    )
                )
                append("▌")
                pop()
            }
        }
        Text(annotated, color = color ?: p.ink, style = style)
    }
}

// ------------------------------------------------------------ 8) 分隔纹样

/** 分隔纹样三款：回纹（方折回环）/云纹（卷云弧）/菱纹（菱形串）。 */
enum class StreamOrnament { HUIWEN, YUNWEN, DIAMOND }

/**
 * OrnamentDivider 分隔纹样：Canvas 绘制三款传统纹样横贯全宽，
 * 两端渐隐（透明度向中心递增），高 18dp 纯装饰不占触控。
 * 回纹=方折回环单元重复；云纹=双弧卷云单元重复；菱纹=菱形+中心点串。
 * color 默认线色 line，章回分隔可传 gold/cinnabar；零 tint（Canvas 直绘色）。
 */
@Composable
fun OrnamentDivider(
    ornament: StreamOrnament,
    modifier: Modifier = Modifier,
    color: Color? = null
) {
    val p = LocalVisualPalette.current
    val strokeColor = color ?: p.line
    Canvas(
        modifier.fillMaxWidth().height(18.dp)
            .semantics { contentDescription = "分隔纹样" }
    ) {
        val unit = 36.dp.toPx()
        val count = (size.width / unit).toInt().coerceAtLeast(1)
        val totalW = count * unit
        val startX = (size.width - totalW) / 2f
        val cy = size.height / 2f
        val strokeW = 1.6.dp.toPx()
        for (i in 0 until count) {
            // 两端渐隐：距中心越远越淡
            val distFromCenter = kotlin.math.abs(i - (count - 1) / 2f) /
                ((count - 1) / 2f).coerceAtLeast(1f)
            val alpha = (1f - distFromCenter * 0.65f).coerceIn(0.3f, 1f)
            val c = strokeColor.copy(alpha = strokeColor.alpha * alpha)
            val x0 = startX + i * unit
            when (ornament) {
                StreamOrnament.HUIWEN -> {
                    // 回纹：外框开口方环 + 内折线
                    val s = 7.dp.toPx()
                    val path = Path().apply {
                        moveTo(x0 + unit / 2 - s, cy + s)
                        lineTo(x0 + unit / 2 - s, cy - s)
                        lineTo(x0 + unit / 2 + s, cy - s)
                        lineTo(x0 + unit / 2 + s, cy + s * 0.4f)
                        lineTo(x0 + unit / 2 - s * 0.25f, cy + s * 0.4f)
                        lineTo(x0 + unit / 2 - s * 0.25f, cy - s * 0.35f)
                        lineTo(x0 + unit / 2 + s * 0.35f, cy - s * 0.35f)
                    }
                    drawPath(path, c, style = Stroke(width = strokeW, cap = StrokeCap.Square))
                    // 单元间连接短线
                    drawLine(
                        c, Offset(x0 + unit / 2 + s, cy + s),
                        Offset(x0 + unit + unit / 2 - s, cy + s), strokeWidth = strokeW
                    )
                }
                StreamOrnament.YUNWEN -> {
                    // 云纹：大卷弧 + 小卷弧 + 尾线
                    val r1 = 6.5.dp.toPx()
                    val r2 = 3.5.dp.toPx()
                    drawArc(
                        color = c, startAngle = 180f, sweepAngle = 300f, useCenter = false,
                        topLeft = Offset(x0 + unit / 2 - r1 - 2.dp.toPx(), cy - r1),
                        size = androidx.compose.ui.geometry.Size(r1 * 2, r1 * 2),
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = c, startAngle = 90f, sweepAngle = 270f, useCenter = false,
                        topLeft = Offset(x0 + unit / 2 + 3.dp.toPx(), cy - r2 - 1.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(r2 * 2, r2 * 2),
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                    drawLine(
                        c, Offset(x0 + unit / 2 - r1 - 2.dp.toPx(), cy + r1 * 0.55f),
                        Offset(x0 + unit / 2 + 10.dp.toPx(), cy + r1 * 0.55f),
                        strokeWidth = strokeW, cap = StrokeCap.Round
                    )
                }
                StreamOrnament.DIAMOND -> {
                    // 菱纹：菱形框 + 中心实点 + 两侧小点
                    val w = 8.dp.toPx()
                    val h = 6.dp.toPx()
                    val cx = x0 + unit / 2
                    val path = Path().apply {
                        moveTo(cx, cy - h)
                        lineTo(cx + w, cy)
                        lineTo(cx, cy + h)
                        lineTo(cx - w, cy)
                        close()
                    }
                    drawPath(path, c, style = Stroke(width = strokeW))
                    drawCircle(c, radius = 1.8.dp.toPx(), center = Offset(cx, cy))
                    drawCircle(c, radius = 1.4.dp.toPx(), center = Offset(x0 + 2.dp.toPx(), cy))
                }
            }
        }
    }
}
