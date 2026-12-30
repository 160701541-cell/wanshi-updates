package com.wanshi.game.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 《万世》HUD 重做备料（batch11，规格 hidden_files/hud-redesign.md）。
 *
 * 铁律：常驻只留时间/地点/气血/银两四项；永不截断（无 Ellipsis）；
 * 状态为 0 不占位；离线只收徽标；宿主未给的数据不渲染不编造。
 * 依赖 batch8 TextVisualTheme（VisualPalette/VisualType/visualPalette）。
 * 整合批以 [TextHud] 替换 batch5 C01StatusLine 调用点。
 */

// ---------------------------------------------------------------------------
// 数据契约：宿主从引擎真值映射，未给字段保持空/负，UI 不编造
// ---------------------------------------------------------------------------

/** 天气种类（氛围条叠色用）；UNKNOWN=宿主未给，只显时辰色。 */
enum class HudWeather { CLEAR, FOG, RAIN, SNOW, WIND, UNKNOWN }

/** 状态量表一项（恶名/伤势/业障/警戒）；value<=0 不渲染。 */
data class HudMenace(val label: String, val value: Int, val max: Int = 100)

/**
 * HUD 全量状态。常驻四项：[hourText]+[hourValue] 时间、[locationName] 地点、
 * [healthValue]/[healthMax] 气血、[silverText] 银两。其余全进展开层。
 * 气血/体力上限 <=0 表示宿主未给上限，只显数字不画条（不编造上限）。
 */
data class HudState(
    // L0 常驻
    val hourText: String = "",          // 如「辰时 07:30」；空=不占位
    val hourValue: Int = -1,            // 0..23；-1 未给，氛围按昼
    val locationName: String = "",      // 当前地名一级，如「柳溪镇」
    val healthValue: Int = -1,          // <0 未给，不渲染气血项
    val healthMax: Int = -1,            // <=0 未给上限，不画条
    val silverText: String = "",        // 宿主格式化真文案，如「30两」
    val offline: Boolean = false,
    // L1 展开
    val playerName: String = "",
    val realmText: String = "",
    val dateText: String = "",
    val seasonText: String = "",
    val weatherText: String = "",
    val weather: HudWeather = HudWeather.UNKNOWN,
    val locationFull: List<String> = emptyList(), // 国·州·府·县·镇，眼界未及层不传
    val staminaValue: Int = -1,
    val staminaMax: Int = -1,
    val menaces: List<HudMenace> = emptyList(),
    val wanted: Boolean = false,
    val channelText: String = "",       // 通道说明真文案，空=不显该行
    val horizonTier: Int = -1,          // 眼界层级 0..5，<0 未给不显眼界行
    val horizonNextText: String = ""    // 下一层门槛真文案，空=不编门槛
)

/** 眼界层级名（与 text-ui-design 眼界规则同口径）。 */
val HUD_HORIZON_NAMES = listOf("村镇", "县", "府", "州", "百州", "星域")

// ---------------------------------------------------------------------------
// 时辰氛围色（十二时辰关键帧，规格 ui-visual §2.3 / hud §五）
// ---------------------------------------------------------------------------

/** 时辰氛围色：子夜墨蓝→卯晓青灰→辰金雾→午宣纸白→申暖黄→酉胭脂暮→戌灯火暖褐→亥深蓝。 */
fun hudHourColor(hour: Int, isNight: Boolean): Color {
    if (hour !in 0..23) return if (isNight) Color(0xFF1D252E) else Color(0xFFF4ECD8)
    // 每两小时一时辰关键帧（子丑寅卯辰巳午未申酉戌亥）
    val frames = listOf(
        0xFF16202E, 0xFF1A2433, 0xFF2A3444, 0xFF8FA3AD, // 子丑寅卯
        0xFFD9B96A, 0xFFE8D9A8, 0xFFF4ECD8, 0xFFF0DFB4, // 辰巳午未
        0xFFE3C07A, 0xFFC97B5A, 0xFF8A5A3B, 0xFF24304A  // 申酉戌亥
    )
    val idx = ((hour + 1) / 2) % 12
    val next = (idx + 1) % 12
    val frac = ((hour + 1) % 2) / 2f
    return mixColor(Color(frames[idx]), Color(frames[next]), frac)
}

/** 天气叠色（半透明覆于时辰色）；UNKNOWN 返回透明。 */
fun hudWeatherOverlay(weather: HudWeather): Color = when (weather) {
    HudWeather.CLEAR -> Color(0xFFB8862B).copy(alpha = 0.25f)
    HudWeather.FOG -> Color(0xFF8A8A8A).copy(alpha = 0.35f)
    HudWeather.RAIN -> Color(0xFF2E4A5A).copy(alpha = 0.40f)
    HudWeather.SNOW -> Color(0xFFFBF6E9).copy(alpha = 0.50f)
    HudWeather.WIND -> Color(0xFF2E4A5A).copy(alpha = 0.15f)
    HudWeather.UNKNOWN -> Color.Transparent
}

// ---------------------------------------------------------------------------
// HUD 主组件：常驻层 + 氛围条 + 展开层
// ---------------------------------------------------------------------------

/**
 * HUD（替换 C01StatusLine）。常驻定高 52dp + 氛围条 4dp = 56dp；
 * 点常驻层展开/收起 L1 面板；设置钮、离线徽标各自功能不触发展开。
 */
@Composable
fun TextHud(
    state: HudState,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    // 游戏 HUD 恒深色条（不随昼夜纸面），与主屏场景区同骨架
    VisualTheme(VisualPalettes.Night) { TextHudInner(state, onOpenSettings, modifier) }
}

@Composable
private fun TextHudInner(
    state: HudState,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = visualPalette
    var expanded by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().background(p.bgCard)) {
        // ---- L0 常驻层：时间 / 地点 / 气血 / 银两（+条件徽标/钮）----
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .clickable { expanded = !expanded }
                .padding(start = 12.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (state.hourText.isNotBlank()) {
                Box(
                    Modifier.size(8.dp).clip(CircleShape)
                        .background(hudHourColor(state.hourValue, p.isNight))
                )
                Text(
                    state.hourText, color = p.inkSoft,
                    style = VisualType.secondary.copy(fontSize = 15.sp),
                    softWrap = false
                )
            }
            // 地点占剩余宽，可换行撑高，永不截断
            Text(
                state.locationName, color = p.ink,
                style = VisualType.cardTitle.copy(fontSize = 16.sp),
                modifier = Modifier.weight(1f),
                softWrap = false
            )
            if (state.healthValue >= 0) {
                HudVital(
                    label = "气", value = state.healthValue, max = state.healthMax,
                    lowColor = p.cinnabar, normalColor = p.inkSoft
                )
            }
            if (state.silverText.isNotBlank()) {
                Text(
                    state.silverText, color = p.inkSoft,
                    style = VisualType.ledger.copy(fontSize = 14.sp),
                    softWrap = false
                )
            }
            if (state.offline) {
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(p.daiqing.copy(alpha = 0.14f))
                        .clickable { expanded = true }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .semantics { contentDescription = "离线，点开看通道详情" }
                ) {
                    Text("离线", color = p.daiqing, style = VisualType.tag)
                }
            }
            Box(
                Modifier.size(40.dp)
                    .semantics { contentDescription = if (expanded) "收起状态面板" else "展开状态面板" }
                    .clickable { expanded = !expanded },
                contentAlignment = Alignment.Center
            ) {
                Text(if (expanded) "⌃" else "⌄", color = p.inkSoft, style = VisualType.cardTitle)
            }
            Box(
                Modifier.size(40.dp)
                    .semantics { contentDescription = "打开设置" }
                    .clickable { onOpenSettings() },
                contentAlignment = Alignment.Center
            ) {
                Text("⚙", color = p.daiqing, style = VisualType.cardTitle)
            }
        }
        // ---- L0.5 氛围条：时辰色温 + 天气叠色，4dp 不带字不可点 ----
        val hourColor by animateColorAsState(
            hudHourColor(state.hourValue, p.isNight),
            animationSpec = tween(800), label = "hudHourColor"
        )
        Box(Modifier.fillMaxWidth().height(4.dp).background(hourColor)) {
            Box(Modifier.fillMaxWidth().height(4.dp).background(hudWeatherOverlay(state.weather)))
        }
        // ---- L1 展开层 ----
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(200)),
            exit = shrinkVertically(tween(200))
        ) {
            HudExpandedPanel(state)
        }
    }
}

/** 气血/体力项：标签+细条（有上限才画）+mono 数字；≤30% 转朱砂加粗。 */
@Composable
private fun HudVital(label: String, value: Int, max: Int, lowColor: Color, normalColor: Color) {
    val p = visualPalette
    val low = max > 0 && value * 10 <= max * 3
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = if (low) lowColor else normalColor, style = VisualType.secondary)
        if (max > 0) {
            Box(
                Modifier.width(44.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                    .background(p.lineSoft)
            ) {
                Box(
                    Modifier.width((44f * (value.toFloat() / max).coerceIn(0f, 1f)).dp)
                        .height(3.dp)
                        .background(if (low) lowColor else p.jade)
                )
            }
        }
        Text(
            value.toString(),
            color = if (low) lowColor else normalColor,
            style = VisualType.ledger.copy(
                fontSize = 14.sp,
                fontWeight = if (low) FontWeight.Bold else FontWeight.Normal
            ),
            softWrap = false
        )
    }
}

/** L1 展开面板：身份/日期/地点全称/体力/状态（>0 才显）/眼界/通道。只读，无行动钮。 */
@Composable
private fun HudExpandedPanel(state: HudState) {
    val p = visualPalette
    Column(
        Modifier.fillMaxWidth()
            .shadow(6.dp, RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
            .background(p.bgRaised)
            .heightIn(max = 420.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val identity = listOf(state.playerName, state.realmText)
            .filter { it.isNotBlank() }.joinToString(" · ")
        if (identity.isNotBlank()) {
            Text(identity, color = p.ink, style = VisualType.dialogue.copy(fontFamily = FontFamily.Serif))
        }
        val dateLine = listOf(state.dateText, state.seasonText, state.weatherText)
            .filter { it.isNotBlank() }.joinToString(" · ")
        if (dateLine.isNotBlank()) {
            Text(dateLine, color = p.inkSoft, style = VisualType.system)
        }
        if (state.locationFull.isNotEmpty()) {
            // 完整层级换行全显，永不截断；眼界未及层宿主不传即不显
            Text(
                state.locationFull.joinToString(" · "),
                color = p.ink, style = VisualType.secondary.copy(fontSize = 15.sp)
            )
        }
        if (state.staminaValue >= 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("体力", color = p.inkSoft, style = VisualType.secondary)
                HudVital("", state.staminaValue, state.staminaMax, p.cinnabar, p.inkSoft)
                if (state.staminaMax > 0) {
                    Text("/" + state.staminaMax, color = p.inkFaint, style = VisualType.ledger)
                }
            }
        }
        // 状态分区：逐项 >0 才渲染，全 0 整区不出现（铁律 3）
        val activeMenaces = state.menaces.filter { it.value > 0 }
        if (activeMenaces.isNotEmpty() || state.wanted) {
            HudSectionTitle("状态")
            if (state.wanted) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.clip(RoundedCornerShape(6.dp)).background(p.cinnabar)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("通缉", color = p.onCinnabar, style = VisualType.tag)
                    }
                    Text("官府正在拿人", color = p.cinnabar, style = VisualType.secondary)
                }
            }
            activeMenaces.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    pair.forEach { m ->
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(m.label, color = p.inkSoft, style = VisualType.secondary)
                            val ratio = if (m.max > 0) (m.value.toFloat() / m.max).coerceIn(0f, 1f) else 0f
                            val barColor = when {
                                ratio >= 0.7f -> p.cinnabar
                                ratio >= 0.4f -> p.gold
                                else -> p.inkSoft
                            }
                            Box(
                                Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp))
                                    .background(p.lineSoft)
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(ratio).height(4.dp).background(barColor)
                                )
                            }
                            Text(m.value.toString(), color = barColor, style = VisualType.ledger)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (state.horizonTier in HUD_HORIZON_NAMES.indices) {
            HudSectionTitle("眼界")
            HudHorizonIndicator(state.horizonTier, state.horizonNextText)
        }
        if (state.channelText.isNotBlank()) {
            Text(
                (if (state.offline) "通道：离线 · " else "通道：") + state.channelText,
                color = p.inkFaint, style = VisualType.system
            )
        }
    }
}

@Composable
private fun HudSectionTitle(title: String) {
    val p = visualPalette
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.width(24.dp).height(1.dp).background(p.lineStrong))
        Text(title, color = p.inkFaint, style = VisualType.tag)
        Box(Modifier.weight(1f).height(1.dp).background(p.lineSoft))
    }
}

/**
 * 眼界层级指示器：村镇→县→府→州→百州→星域节点链。
 * 已达实心朱砂、当前金环、未达空心；与舆图解锁同源同值。
 */
@Composable
fun HudHorizonIndicator(tier: Int, nextText: String = "") {
    val p = visualPalette
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HUD_HORIZON_NAMES.forEachIndexed { i, name ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(if (i == tier) 14.dp else 10.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    i < tier -> p.cinnabar
                                    i == tier -> p.gold
                                    else -> Color.Transparent
                                }
                            )
                            .semantics { contentDescription = "眼界层级 " + name }
                    )
                    Text(
                        name,
                        color = when {
                            i == tier -> p.ink
                            i < tier -> p.inkSoft
                            else -> p.inkFaint
                        },
                        style = VisualType.tag.copy(
                            fontWeight = if (i == tier) FontWeight.Bold else FontWeight.Normal
                        )
                    )
                }
                if (i < HUD_HORIZON_NAMES.lastIndex) {
                    Box(
                        Modifier.weight(1f).height(2.dp)
                            .background(if (i < tier) p.cinnabar else p.lineSoft)
                    )
                }
            }
        }
        Text(
            "眼界：" + HUD_HORIZON_NAMES[tier] + "内" +
                if (nextText.isNotBlank()) " · " + nextText else "",
            color = p.inkSoft, style = VisualType.system
        )
    }
}
