package com.wanshi.game.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor

/**
 * 《万世》纯文字版视觉令牌 v2（batch8 A 路备料，UI 视觉重做）。
 *
 * 背景：batch5 的 [TextPalette] 只有昼宣纸/夜墨蓝双套 10 令牌，用户判定
 * 字体颜色单调、台词与世界事件夹杂、UI 敷衍。本文件是扩展层，不改旧文件：
 *  - 纸面四层 + 墨四阶 + 八色相 + 线三阶 + 阴影，昼夜双套逐值；
 *  - 12 时辰关键帧插值（子夜墨蓝→卯晓青灰→辰金雾→午宣纸白→申暖黄
 *    →酉胭脂暮→戌灯火暖褐→亥深蓝），背景随世界时钟缓变，不再昼夜二选一；
 *  - 语义色：境界十境 / 势力九类 / 感情八类 / 稀有度六档 / 账本增减警告信息；
 *  - 说话人 12 色轮换表 + npcId 哈希稳定取色（同一 NPC 永远同色，
 *    台词一眼分人，治「台词与世界事件夹杂」）；
 *  - 内容种类令牌 [ContentKind]：场景/事件/机缘/隐患/回响/台词/系统/账本
 *    各有色签+底面+左条宽，B 路重做 C02/C10 时直接取用；
 *  - 字体层级扩展、形状/阴影/分隔纹样参数（回纹/云纹的 Canvas 绘制留 B 路，
 *    本文件只给参数，见 [DividerParams]）。
 *
 * 铁律（与 batch5 一致）：零 tint 染色——只用 background / border /
 * Text color / shadow 落色，禁止 colorFilter 与 Modifier 染色类 API；
 * 触控目标 >= 48dp（见 [VisualShape.TOUCH_MIN]），选项钮 >= 52dp。
 * 对比度：昼套文字色对 bgCard(#FBF6E9)、夜套对 bgCard(#1D252E) 均 >= 4.5:1
 * （说话人 12 色昼 >= 5.0、夜 >= 6.6，已逐值核算）；线色/阴影为装饰，不承载信息。
 * 颜色不作唯一信息载体：境界/稀有度/感情仍须带文字档名（沿用 batch5 口径）。
 */

// ---------------------------------------------------------------------------
// 1. 扩展色板令牌
// ---------------------------------------------------------------------------

/**
 * 一套视觉色板。字段分组：纸面四层 / 墨四阶 / 八色相 / 线三阶 / 阴影。
 * [label] 为氛围名（「午·宣纸白」），可直接显示在状态行或设置页预览。
 */
data class VisualPalette(
    val label: String,
    val isNight: Boolean,
    // 纸面四层：深底（页外/抽屉后）→ 纸面（页底）→ 卡面 → 抬升面（浮层/选中卡）
    val bgDeep: Color,
    val bgPaper: Color,
    val bgCard: Color,
    val bgRaised: Color,
    // 墨四阶：题字 → 正文 → 次文 → 弱文（弱文仍 >= 4.5:1，不作正文用）
    val inkDeep: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkFaint: Color,
    // 八色相：朱砂/黛青/金/玉/紫棠/赭石/靛蓝/绯红
    val cinnabar: Color,
    val daiqing: Color,
    val gold: Color,
    val jade: Color,
    val zitang: Color,
    val zheshi: Color,
    val dianlan: Color,
    val feihong: Color,
    // 线三阶：柔线（卡内分隔）→ 常线（卡描边）→ 强线（选中/题签下划）
    val lineSoft: Color,
    val line: Color,
    val lineStrong: Color,
    // 阴影色（带 alpha，供 shadow 的 ambient/spot 色或自绘投影 background）
    val shadow: Color
) {
    /** 语义别名：增益=玉 损失=朱砂 警告=金 信息=黛青（与 batch5 口径一致）。 */
    val gain: Color get() = jade
    val loss: Color get() = cinnabar
    val warn: Color get() = gold
    val info: Color get() = daiqing

    /** 禁用 = 弱墨 40% 透明。 */
    val disabled: Color get() = inkFaint.copy(alpha = 0.4f)

    /** 朱砂底上的字（选中分段/主按钮/印章）。 */
    val onCinnabar: Color get() = if (cinnabar == Color(0xFF9E2B1E)) Color(0xFFF2E7CC) else if (isNight) Color(0xFF241210) else Color(0xFFFBF6E9)

    /** 黛青底上的字（玩家气泡/次按钮选中态）。 */
    val onDaiqing: Color get() = if (isNight) Color(0xFF10202B) else Color(0xFFF4ECD8)

    /** 金底上的字（机缘牌/境界徽）。 */
    val onGold: Color get() = if (isNight) Color(0xFF2A1E08) else Color(0xFFFBF6E9)

    /** 玩家台词气泡底 = 黛青；NPC 气泡底 = 抬升面（比卡面亮一阶，与事件卡分开）。 */
    val bubblePlayer: Color get() = daiqing
    val bubbleNpc: Color get() = bgRaised

    /** 遮罩（浮层后压暗）：深底 55% 透明，只作 background。 */
    val scrim: Color get() = bgDeep.copy(alpha = 0.55f)

    /** 本套对应的语义色组（境界/势力/感情/稀有度/账本），按昼夜取。 */
    val semantics: SemanticPalette get() = if (isNight) VisualSemantics.Night else VisualSemantics.Day

    /** 说话人色：按 npcId 哈希稳定取色，昼夜自动选套。见 [SpeakerColors]。 */
    fun speakerColor(npcId: Long): Color = SpeakerColors.forNpc(npcId, isNight)
    fun speakerColor(npcId: String): Color = SpeakerColors.forNpc(npcId, isNight)

    /** 内容种类样式（色签/底面/左条），见 [ContentKind]。 */
    fun kindStyle(kind: ContentKind): KindStyle = VisualKinds.style(kind, this)

    /** 桥接旧组件：新色板喂给 batch5 的 C01–C18，B 路可渐进迁移不必一次全改。 */
    fun toTextPalette(): TextPalette = TextPalette(
        bgPaper = bgPaper, bgCard = bgCard,
        ink = ink, inkSoft = inkSoft, inkFaint = inkFaint,
        cinnabar = cinnabar, daiqing = daiqing, gold = gold,
        jade = jade, line = line, isNight = isNight
    )
}

/** 两色线性插值（sRGB 分量直插，与 batch5 mix 同口径；alpha 一并插）。 */
fun mixColor(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * k,
        green = a.green + (b.green - a.green) * k,
        blue = a.blue + (b.blue - a.blue) * k,
        alpha = a.alpha + (b.alpha - a.alpha) * k
    )
}

/** 整套色板插值；isNight/label 取离 t 近的一端（t<0.5 取 this）。 */
fun VisualPalette.lerpTo(other: VisualPalette, t: Float): VisualPalette {
    val k = t.coerceIn(0f, 1f)
    return VisualPalette(
        label = if (k < 0.5f) label else other.label,
        isNight = if (k < 0.5f) isNight else other.isNight,
        bgDeep = mixColor(bgDeep, other.bgDeep, k),
        bgPaper = mixColor(bgPaper, other.bgPaper, k),
        bgCard = mixColor(bgCard, other.bgCard, k),
        bgRaised = mixColor(bgRaised, other.bgRaised, k),
        inkDeep = mixColor(inkDeep, other.inkDeep, k),
        ink = mixColor(ink, other.ink, k),
        inkSoft = mixColor(inkSoft, other.inkSoft, k),
        inkFaint = mixColor(inkFaint, other.inkFaint, k),
        cinnabar = mixColor(cinnabar, other.cinnabar, k),
        daiqing = mixColor(daiqing, other.daiqing, k),
        gold = mixColor(gold, other.gold, k),
        jade = mixColor(jade, other.jade, k),
        zitang = mixColor(zitang, other.zitang, k),
        zheshi = mixColor(zheshi, other.zheshi, k),
        dianlan = mixColor(dianlan, other.dianlan, k),
        feihong = mixColor(feihong, other.feihong, k),
        lineSoft = mixColor(lineSoft, other.lineSoft, k),
        line = mixColor(line, other.line, k),
        lineStrong = mixColor(lineStrong, other.lineStrong, k),
        shadow = mixColor(shadow, other.shadow, k)
    )
}

object VisualPalettes {

    /**
     * 昼套「午·宣纸白」逐值。bgPaper/bgCard/ink/inkSoft/cinnabar/daiqing/jade/line
     * 沿用 batch5 规格值保连续性；gold 由 #B8862B 加深为 #8A6218（对卡面
     * 对比度 3.1→5.0，旧值作小字不达标），inkFaint 由 #8A7F6D 加深为
     * #7A6E5A（3.6→4.6）。
     */
    val Day = VisualPalette(
        label = "午·宣纸白", isNight = false,
        bgDeep = Color(0xFFE7DCC0), bgPaper = Color(0xFFF4ECD8),
        bgCard = Color(0xFFFBF6E9), bgRaised = Color(0xFFFFFDF4),
        inkDeep = Color(0xFF1F1A14), ink = Color(0xFF2B2620),
        inkSoft = Color(0xFF5C5346), inkFaint = Color(0xFF7A6E5A),
        cinnabar = Color(0xFFB03A2E), daiqing = Color(0xFF2E4A5A),
        gold = Color(0xFF8A6218), jade = Color(0xFF2F6B4A),
        zitang = Color(0xFF70304F), zheshi = Color(0xFF8F5527),
        dianlan = Color(0xFF2F4A8A), feihong = Color(0xFFC23A4E),
        lineSoft = Color(0xFFE4D8BC), line = Color(0xFFD8CBAE),
        lineStrong = Color(0xFFB8A67E),
        shadow = Color(0x2E2B2620)
    )

    /**
     * 夜套「子·墨蓝」逐值。bgPaper/bgCard/ink/inkSoft/gold 沿用 batch5；
     * cinnabar 由 #D9574A 提亮 #E0705F（对卡面 4.1→4.9），inkFaint 由
     * #7E7663 提亮 #9A9078（3.4→4.9），jade/daiqing 微提亮保小字可读。
     */
    val Night = VisualPalette(
        label = "子·墨蓝", isNight = true,
        bgDeep = Color(0xFF0C1117), bgPaper = Color(0xFF141A20),
        bgCard = Color(0xFF1D252E), bgRaised = Color(0xFF27313C),
        inkDeep = Color(0xFFF5EED8), ink = Color(0xFFE8DFC8),
        inkSoft = Color(0xFFB9AE94), inkFaint = Color(0xFF9A9078),
        cinnabar = Color(0xFFE0705F), daiqing = Color(0xFF8FB8C9),
        gold = Color(0xFFD9A94A), jade = Color(0xFF6FBF92),
        zitang = Color(0xFFC98AA8), zheshi = Color(0xFFD99A62),
        dianlan = Color(0xFF8FA8E0), feihong = Color(0xFFF08A96),
        lineSoft = Color(0xFF26313B), line = Color(0xFF33404B),
        lineStrong = Color(0xFF4A5B68),
        shadow = Color(0x73000000)
    )

    // -- 12 时辰关键帧 ------------------------------------------------------
    // 顺序 子丑寅卯辰巳午未申酉戌亥。每帧只覆写与氛围相关的纸面/墨/线/影，
    // 八色相随昼夜基套走（卯/辰/巳/午/未/申/酉 用昼套色相，戌/亥/子/丑/寅
    // 用夜套色相），避免色相在渐变中途发灰。相邻帧之间线性插值，
    // 卯晓与酉暮是明暗翻转带，整段约 2 游戏时缓变，不跳变。

    private val Zi = Night.copy(
        label = "子·夜墨蓝",
        bgDeep = Color(0xFF090E14), bgPaper = Color(0xFF10161F),
        bgCard = Color(0xFF18212B), bgRaised = Color(0xFF222D38)
    )
    private val Chou = Night.copy(
        label = "丑·深更青",
        bgDeep = Color(0xFF0A1016), bgPaper = Color(0xFF121A24),
        bgCard = Color(0xFF1A242F), bgRaised = Color(0xFF24303C)
    )
    private val Yin = Night.copy(
        label = "寅·破晓前",
        bgDeep = Color(0xFF101922), bgPaper = Color(0xFF1B2733),
        bgCard = Color(0xFF24333F), bgRaised = Color(0xFF2F404E),
        inkDeep = Color(0xFFF2EAD2), ink = Color(0xFFE2D9C4),
        lineSoft = Color(0xFF2C3B47), line = Color(0xFF3A4C5A),
        lineStrong = Color(0xFF54687A), inkFaint = Color(0xFFA8A084)
    )
    private val Mao = Day.copy(
        label = "卯·晓青灰",
        bgDeep = Color(0xFFB9C4B8), bgPaper = Color(0xFFD9DFD2),
        bgCard = Color(0xFFE9EDE0), bgRaised = Color(0xFFF4F6EA),
        inkDeep = Color(0xFF1E2A26), ink = Color(0xFF2C3A34),
        inkSoft = Color(0xFF4E5E54), inkFaint = Color(0xFF5A6A5E),
        lineSoft = Color(0xFFC4CDBB), line = Color(0xFFAEBBA2),
        lineStrong = Color(0xFF8A9A7E),
        shadow = Color(0x2E22302A)
    )
    private val Chen = Day.copy(
        label = "辰·金雾",
        bgDeep = Color(0xFFEAD9AE), bgPaper = Color(0xFFF6E8C4),
        bgCard = Color(0xFFFCF3DA), bgRaised = Color(0xFFFFFAEA),
        lineSoft = Color(0xFFEBD9AC), line = Color(0xFFDEC48E),
        lineStrong = Color(0xFFC2A35E)
    )
    private val Si = Day.copy(
        label = "巳·晴宣",
        bgDeep = Color(0xFFEBE0C4), bgPaper = Color(0xFFF6EEDA),
        bgCard = Color(0xFFFCF7EA), bgRaised = Color(0xFFFFFEF8)
    )
    private val Wu = Day // 午·宣纸白（昼套本体）
    private val Wei = Day.copy(
        label = "未·午后暖纸",
        bgDeep = Color(0xFFE9D9B8), bgPaper = Color(0xFFF5E7C8),
        bgCard = Color(0xFFFBF1D8), bgRaised = Color(0xFFFFF8E6),
        inkFaint = Color(0xFF746650)
    )
    private val Shen = Day.copy(
        label = "申·暖黄",
        bgDeep = Color(0xFFE6CF9E), bgPaper = Color(0xFFF3DFB2),
        bgCard = Color(0xFFFAEDCB), bgRaised = Color(0xFFFFF5DC),
        inkDeep = Color(0xFF2A1E10), ink = Color(0xFF382A18),
        inkSoft = Color(0xFF63502F), inkFaint = Color(0xFF75603C),
        lineSoft = Color(0xFFE8D29E), line = Color(0xFFD9BC7C),
        lineStrong = Color(0xFFBB9A52),
        shadow = Color(0x33382A18)
    )
    private val You = Day.copy(
        label = "酉·胭脂暮",
        bgDeep = Color(0xFFDFAF96), bgPaper = Color(0xFFEDC9AE),
        bgCard = Color(0xFFF7DEC6), bgRaised = Color(0xFFFBEBD8),
        inkDeep = Color(0xFF331A12), ink = Color(0xFF42241A),
        inkSoft = Color(0xFF6B4636), inkFaint = Color(0xFF7A5540),
        cinnabar = Color(0xFFA93226), feihong = Color(0xFFB02A44),
        gold = Color(0xFF7E5714), zheshi = Color(0xFF7E4A20),
        lineSoft = Color(0xFFE4BFA2), line = Color(0xFFD3A37E),
        lineStrong = Color(0xFFB07E56),
        shadow = Color(0x3842241A)
    )
    private val Xu = Night.copy(
        label = "戌·灯火暖褐",
        bgDeep = Color(0xFF171009), bgPaper = Color(0xFF241A10),
        bgCard = Color(0xFF30241A), bgRaised = Color(0xFF3D2F22),
        inkDeep = Color(0xFFF7EAD0), ink = Color(0xFFEDDCBC),
        inkSoft = Color(0xFFC4AC84), inkFaint = Color(0xFFA28A64),
        cinnabar = Color(0xFFE88A6A), gold = Color(0xFFE8BC62),
        daiqing = Color(0xFF9DB8B0), jade = Color(0xFF8FC48A),
        lineSoft = Color(0xFF3D2F22), line = Color(0xFF4F3D2C),
        lineStrong = Color(0xFF6E563E),
        shadow = Color(0x80000000)
    )
    private val Hai = Night.copy(
        label = "亥·深蓝",
        bgDeep = Color(0xFF0B1220), bgPaper = Color(0xFF16202E),
        bgCard = Color(0xFF1F2C3E), bgRaised = Color(0xFF2A3A4F),
        lineSoft = Color(0xFF27364A), line = Color(0xFF364A61),
        lineStrong = Color(0xFF4E6884), inkFaint = Color(0xFFA2987E)
    )

    /** 12 时辰关键帧，序：子丑寅卯辰巳午未申酉戌亥（下标 0=子）。 */
    val ShichenKeyframes: List<VisualPalette> =
        listOf(Zi, Chou, Yin, Mao, Chen, Si, Wu, Wei, Shen, You, Xu, Hai)

    /** 时辰名（下标同上）。 */
    val ShichenNames: List<String> =
        listOf("子", "丑", "寅", "卯", "辰", "巳", "午", "未", "申", "酉", "戌", "亥")

    /**
     * 按时辰取色板：[shichenIndex] 0=子…11=亥，[fraction] 为该时辰内进度 0..1，
     * 向下一时辰关键帧插值（亥→子环绕）。fraction=0 时恰为关键帧本体。
     */
    fun forShichen(shichenIndex: Int, fraction: Float = 0f): VisualPalette {
        val i = ((shichenIndex % 12) + 12) % 12
        val next = ShichenKeyframes[(i + 1) % 12]
        return ShichenKeyframes[i].lerpTo(next, fraction)
    }

    /**
     * 按 24 小时制时刻取色板（可带小数，如 17.5=酉时过半）。
     * 时辰划分：子 23–1、丑 1–3、寅 3–5、卯 5–7、辰 7–9、巳 9–11、午 11–13、
     * 未 13–15、申 15–17、酉 17–19、戌 19–21、亥 21–23；帧内线性渐变。
     */
    fun forHour(hour: Float): VisualPalette {
        val h = ((hour % 24f) + 24f) % 24f
        val pos = ((h - 23f + 24f) % 24f) / 2f // 23 时起算，每 2 小时一时辰
        val idx = floor(pos).toInt() % 12
        return forShichen(idx, pos - floor(pos))
    }

    /**
     * 按设置+时刻选套，与 batch5 [TextPalettes.resolve] 同口径：
     * themeMode 0=跟随时辰（走 12 时辰渐变）1=锁昼 2=锁夜；
     * hour<0（整合层未给时辰）按昼套，不猜夜。
     */
    /** 全页统一深色游戏框架（2026-12-30 打回修复）：人物/对话/舆图/设置
     * 与主屏同骨架，禁止昼间米色卡片。时辰只影响主屏场景渐变。 */
    val GameDark = Night.copy(
        label = "深色游戏框架",
        bgDeep = Color(0xFF0C1511), bgPaper = Color(0xFF0E1A16),
        bgCard = Color(0xFF1B2B23), bgRaised = Color(0xFF22382E),
        inkDeep = Color(0xFFF2E7CC), ink = Color(0xFFE8DFC8),
        inkSoft = Color(0xFFC9BFA3), inkFaint = Color(0xFFA99E83),
        cinnabar = Color(0xFF9E2B1E),
        gold = Color(0xFFD9A94A),
        lineSoft = Color(0xFF24382E), line = Color(0xFF3D5546),
        lineStrong = Color(0xFFC9A24B)
    )

    fun resolve(themeMode: Int, hour: Float): VisualPalette = GameDark
}

// ---------------------------------------------------------------------------
// 2. 语义色：境界十境 / 势力九类 / 感情八类 / 稀有度六档 / 账本
// ---------------------------------------------------------------------------

/** 双色令牌：primary 作文字/色签，secondary 作描边/渐变深端（虹/绯金等），昼夜均 >= 4.5:1 可作小字。 */
data class DuoColor(val primary: Color, val secondary: Color)

/**
 * 一套语义色。列表顺序即档位顺序，B 路按下标或按名取均可；
 * 名字列表与颜色列表一一对应，颜色不作唯一载体，须与名字同显。
 */
data class SemanticPalette(
    val realm: List<DuoColor>,      // 境界十境
    val faction: List<Color>,       // 势力九类
    val emotion: List<Color>,       // 感情八类
    val rarity: List<DuoColor>,     // 稀有度六档
    val ledgerGain: Color,          // 账本增
    val ledgerLoss: Color,          // 账本减
    val ledgerWarn: Color,          // 警告（隐患逼近/余额不足）
    val ledgerInfo: Color           // 信息（系统提示/中性变动）
) {
    fun realmColor(index: Int): DuoColor = realm[index.coerceIn(0, realm.lastIndex)]
    fun factionColor(index: Int): Color = faction[index.coerceIn(0, faction.lastIndex)]
    fun emotionColor(index: Int): Color = emotion[index.coerceIn(0, emotion.lastIndex)]
    fun rarityColor(index: Int): DuoColor = rarity[index.coerceIn(0, rarity.lastIndex)]

    /** 按境界名取色，查不到回退凡人灰（不猜高境界）。 */
    fun realmByName(name: String): DuoColor {
        val i = VisualSemantics.RealmNames.indexOfFirst { name.contains(it) }
        return if (i >= 0) realm[i] else realm[0]
    }

    /** 按稀有度名取色，查不到回退凡灰。 */
    fun rarityByName(name: String): DuoColor {
        val i = VisualSemantics.RarityNames.indexOfFirst { name.contains(it) }
        return if (i >= 0) rarity[i] else rarity[0]
    }
}

object VisualSemantics {

    /** 境界十境：凡人灰→炼气青→筑基蓝→金丹金→元婴紫→化神白金→炼虚银
     *  →合体虹（品红+青碧双色）→大乘玄金→渡劫雷紫。 */
    val RealmNames = listOf(
        "凡人", "炼气", "筑基", "金丹", "元婴",
        "化神", "炼虚", "合体", "大乘", "渡劫"
    )

    /** 势力九类：官府/宗门/世家/江湖帮派/商会/宗教/邪教/妖族/散修。 */
    val FactionNames = listOf(
        "官府", "宗门", "世家", "江湖帮派", "商会",
        "宗教", "邪教", "妖族", "散修"
    )

    /** 感情八类（NPC 对玩家）：亲近/敬重/爱慕/感激/戒备/厌恶/仇恨/恐惧。 */
    val EmotionNames = listOf(
        "亲近", "敬重", "爱慕", "感激",
        "戒备", "厌恶", "仇恨", "恐惧"
    )

    /** 稀有度六档：凡灰/良绿/优蓝/珍紫/绝金/传说绯金（绯+金双色）。 */
    val RarityNames = listOf("凡", "良", "优", "珍", "绝", "传说")

    /**
     * 昼套语义色（对 bgCard #FBF6E9 均 >= 4.5:1）。
     * 化神白金/炼虚银在昼套用深金属色（#7A6A2E/#54626B）保对比度，
     * 夜套才用亮白金/亮银——名字不变，色随昼夜。
     */
    val Day = SemanticPalette(
        realm = listOf(
            DuoColor(Color(0xFF6B6257), Color(0xFF5C5346)), // 凡人灰
            DuoColor(Color(0xFF1E6B5E), Color(0xFF17594D)), // 炼气青
            DuoColor(Color(0xFF2F5AA8), Color(0xFF244A8A)), // 筑基蓝
            DuoColor(Color(0xFF8A6218), Color(0xFF6B4A10)), // 金丹金
            DuoColor(Color(0xFF6B3A9A), Color(0xFF552E7E)), // 元婴紫
            DuoColor(Color(0xFF7A6A2E), Color(0xFF5E5020)), // 化神白金（深）
            DuoColor(Color(0xFF54626B), Color(0xFF42505A)), // 炼虚银（深）
            DuoColor(Color(0xFFA02C7A), Color(0xFF1E7A7A)), // 合体虹 品红+青碧
            DuoColor(Color(0xFF6B5210), Color(0xFF54400C)), // 大乘玄金
            DuoColor(Color(0xFF5B2EA6), Color(0xFF4A248A))  // 渡劫雷紫
        ),
        faction = listOf(
            Color(0xFFB03A2E), // 官府 朱红
            Color(0xFF2F4A8A), // 宗门 靛蓝
            Color(0xFF70304F), // 世家 紫棠
            Color(0xFF6B4A2F), // 江湖帮派 褐
            Color(0xFF8A6218), // 商会 金
            Color(0xFF5B3A8A), // 宗教 紫
            Color(0xFF7A1F3D), // 邪教 暗绯
            Color(0xFF1E6B5E), // 妖族 青碧
            Color(0xFF5C5346)  // 散修 墨灰
        ),
        emotion = listOf(
            Color(0xFF2F6B4A), // 亲近 玉
            Color(0xFF2E4A5A), // 敬重 黛青
            Color(0xFFC23A4E), // 爱慕 绯红
            Color(0xFF8A6218), // 感激 金
            Color(0xFF8F5527), // 戒备 赭石
            Color(0xFF70304F), // 厌恶 紫棠
            Color(0xFF8A1F1F), // 仇恨 深朱
            Color(0xFF2F4A8A)  // 恐惧 靛蓝
        ),
        rarity = listOf(
            DuoColor(Color(0xFF6B6257), Color(0xFF5C5346)), // 凡灰
            DuoColor(Color(0xFF2E7A3E), Color(0xFF2E6B3A)), // 良绿
            DuoColor(Color(0xFF2F5AA8), Color(0xFF244A8A)), // 优蓝
            DuoColor(Color(0xFF6B3A9A), Color(0xFF552E7E)), // 珍紫
            DuoColor(Color(0xFF8A6218), Color(0xFF6B4A10)), // 绝金
            DuoColor(Color(0xFFC23A4E), Color(0xFF8A6218))  // 传说绯金
        ),
        ledgerGain = Color(0xFF2F6B4A),
        ledgerLoss = Color(0xFFB03A2E),
        ledgerWarn = Color(0xFF8A6218),
        ledgerInfo = Color(0xFF2E4A5A)
    )

    /** 夜套语义色（对 bgCard #1D252E 均 >= 4.5:1，金属色用亮面）。 */
    val Night = SemanticPalette(
        realm = listOf(
            DuoColor(Color(0xFFA8A090), Color(0xFFB8AE9A)), // 凡人灰
            DuoColor(Color(0xFF6FD1C0), Color(0xFF4AA894)), // 炼气青
            DuoColor(Color(0xFF8FB0EE), Color(0xFF7A9EE0)), // 筑基蓝
            DuoColor(Color(0xFFE8C46A), Color(0xFFC29A3E)), // 金丹金
            DuoColor(Color(0xFFC0A6EE), Color(0xFF9A7AD6)), // 元婴紫
            DuoColor(Color(0xFFF2E3B0), Color(0xFFD9C078)), // 化神白金（亮）
            DuoColor(Color(0xFFD6DEE6), Color(0xFF9FB0BE)), // 炼虚银（亮）
            DuoColor(Color(0xFFF09AD6), Color(0xFF6FD1DE)), // 合体虹
            DuoColor(Color(0xFFE0B84F), Color(0xFFC29A3E)), // 大乘玄金
            DuoColor(Color(0xFFB79AFF), Color(0xFF9A7AE0))  // 渡劫雷紫
        ),
        faction = listOf(
            Color(0xFFE0705F), // 官府
            Color(0xFF8FA8E0), // 宗门
            Color(0xFFC98AA8), // 世家
            Color(0xFFD8B48F), // 江湖帮派
            Color(0xFFD9A94A), // 商会
            Color(0xFFC0A6EE), // 宗教
            Color(0xFFF08AA8), // 邪教
            Color(0xFF6FD1C0), // 妖族
            Color(0xFFB9AE94)  // 散修
        ),
        emotion = listOf(
            Color(0xFF6FBF92), // 亲近
            Color(0xFF8FB8C9), // 敬重
            Color(0xFFF08A96), // 爱慕
            Color(0xFFD9A94A), // 感激
            Color(0xFFD99A62), // 戒备
            Color(0xFFC98AA8), // 厌恶
            Color(0xFFFF7A6A), // 仇恨
            Color(0xFF8FA8E0)  // 恐惧
        ),
        rarity = listOf(
            DuoColor(Color(0xFFA8A090), Color(0xFFB8AE9A)), // 凡灰
            DuoColor(Color(0xFF7FD18F), Color(0xFF4AA85E)), // 良绿
            DuoColor(Color(0xFF8FB0EE), Color(0xFF7A9EE0)), // 优蓝
            DuoColor(Color(0xFFC0A6EE), Color(0xFF9A7AD6)), // 珍紫
            DuoColor(Color(0xFFE8C46A), Color(0xFFC29A3E)), // 绝金
            DuoColor(Color(0xFFF08A96), Color(0xFFE8C46A))  // 传说绯金
        ),
        ledgerGain = Color(0xFF6FBF92),
        ledgerLoss = Color(0xFFE0705F),
        ledgerWarn = Color(0xFFD9A94A),
        ledgerInfo = Color(0xFF8FB8C9)
    )
}

// ---------------------------------------------------------------------------
// 3. 说话人色标：12 色轮换 + npcId 哈希稳定取色
// ---------------------------------------------------------------------------

/** 一名说话人的色标：昼/夜两值 + 色名（可作无障碍描述，如「朱砂色名牌」）。 */
data class SpeakerColor(val name: String, val day: Color, val night: Color) {
    fun of(isNight: Boolean): Color = if (isNight) night else day
}

object SpeakerColors {

    /**
     * 12 色轮换表，色相均匀铺开、相邻色不相近（同屏多人台词不易混）。
     * 昼值对 #FBF6E9 对比度 5.0–8.8，夜值对 #1D252E 对比度 6.6–8.6，
     * 作名字色/左条/印章底均可读；作印章底时字用 [onSpeaker]。
     */
    val Table: List<SpeakerColor> = listOf(
        SpeakerColor("朱砂", Color(0xFFA93226), Color(0xFFF0907E)),
        SpeakerColor("湖蓝", Color(0xFF1F5F7A), Color(0xFF7FC4DE)),
        SpeakerColor("松绿", Color(0xFF2E6B45), Color(0xFF7FD1A0)),
        SpeakerColor("紫棠", Color(0xFF7A2E6B), Color(0xFFE09AD6)),
        SpeakerColor("赭黄", Color(0xFF9A5B13), Color(0xFFE8B96A)),
        SpeakerColor("靛蓝", Color(0xFF2F4A8A), Color(0xFF9DB4EE)),
        SpeakerColor("绯红", Color(0xFFA02C50), Color(0xFFF09AB4)),
        SpeakerColor("青碧", Color(0xFF1E6B5E), Color(0xFF6FD1C0)),
        SpeakerColor("葡萄紫", Color(0xFF5B3A8A), Color(0xFFC0A6EE)),
        SpeakerColor("橄榄", Color(0xFF5F6B14), Color(0xFFB9C97A)),
        SpeakerColor("暖褐", Color(0xFF5C4A36), Color(0xFFD8B48F)),
        SpeakerColor("石板青", Color(0xFF44546A), Color(0xFFA9BCCB))
    )

    /** 玩家固定色（不进轮换）：昼黛青/夜亮黛青，与 NPC 12 色可分。 */
    val Player = SpeakerColor("黛青", Color(0xFF2E4A5A), Color(0xFF8FB8C9))

    /** 系统/旁白固定色：墨灰，不抢说话人色。 */
    val Narrator = SpeakerColor("墨灰", Color(0xFF5C5346), Color(0xFFB9AE94))

    /**
     * 稳定哈希下标：FNV-1a 64 位后折叠取模。同一 npcId 跨存档/跨版本/
     * 跨设备恒同色，不依赖 Kotlin hashCode 实现细节。
     */
    fun indexFor(npcId: Long): Int {
        var h = -3750763034362895579L // FNV offset basis 14695981039346656037
        var v = npcId
        repeat(8) {
            h = h xor (v and 0xFFL)
            h *= 1099511628211L // FNV prime
            v = v ushr 8
        }
        val folded = (h xor (h ushr 32)).toInt()
        return ((folded % Table.size) + Table.size) % Table.size
    }

    /** 字符串 id 版（整合层若只有名字/字符串 id 用此；同串恒同色）。 */
    fun indexFor(npcId: String): Int {
        var h = -3750763034362895579L
        for (ch in npcId) {
            h = h xor ch.code.toLong()
            h *= 1099511628211L
        }
        val folded = (h xor (h ushr 32)).toInt()
        return ((folded % Table.size) + Table.size) % Table.size
    }

    fun entryFor(npcId: Long): SpeakerColor = Table[indexFor(npcId)]
    fun entryFor(npcId: String): SpeakerColor = Table[indexFor(npcId)]

    /** 按 npcId 取说话人色（昼夜选套）。C10 名字色/左条/印章底用此。 */
    fun forNpc(npcId: Long, isNight: Boolean): Color = entryFor(npcId).of(isNight)
    fun forNpc(npcId: String, isNight: Boolean): Color = entryFor(npcId).of(isNight)

    /** 说话人色作底（印章/名牌）时的字色：昼套深底配宣纸字，夜套亮底配深字。 */
    fun onSpeaker(isNight: Boolean): Color =
        if (isNight) Color(0xFF1D252E) else Color(0xFFFBF6E9)
}

// ---------------------------------------------------------------------------
// 4. 内容种类令牌：台词与世界事件分家（治夹杂）
// ---------------------------------------------------------------------------

/**
 * 内容种类。B 路 C02 叙事段/C10 气泡按此取 [KindStyle]：
 * 事件类有色签+左条+微染底面，台词走气泡+说话人色，系统/账本低调。
 * 与 batch5 C02 的 kind 字符串对应：场景/事件/机缘/隐患/回响，
 * 新增台词/系统/账本三类供对话流与账本行分家。
 */
enum class ContentKind(val label: String) {
    SCENE("场景"), EVENT("事件"), OPPORTUNITY("机缘"), MENACE("隐患"),
    ECHO("回响"), DIALOGUE("台词"), SYSTEM("系统"), LEDGER("账本")
}

/**
 * 一种内容的外观令牌：[accent] 色签/左条色，[surface] 段落底面
 * （卡面微染 accent，background 落色非染色），[barWidthDp] 左条宽，
 * [showTag] 是否显种类签，[titleColor] 段内标题色。
 */
data class KindStyle(
    val accent: Color,
    val surface: Color,
    val barWidthDp: Int,
    val showTag: Boolean,
    val titleColor: Color
)

object VisualKinds {

    /** batch5 C02 的 kind 字符串 → ContentKind，未知按场景（不乱标事件）。 */
    fun fromLegacyKind(kind: String): ContentKind = when (kind) {
        "事件" -> ContentKind.EVENT
        "机缘" -> ContentKind.OPPORTUNITY
        "隐患" -> ContentKind.MENACE
        "回响" -> ContentKind.ECHO
        "台词", "对话" -> ContentKind.DIALOGUE
        "系统" -> ContentKind.SYSTEM
        "账本" -> ContentKind.LEDGER
        else -> ContentKind.SCENE
    }

    fun style(kind: ContentKind, p: VisualPalette): KindStyle {
        // 底面微染：昼 7% / 夜 12% accent 混入卡面，保证正文对比度不掉档。
        fun washSurface(accent: Color): Color =
            mixColor(p.bgCard, accent, if (p.isNight) 0.12f else 0.07f)
        return when (kind) {
            ContentKind.SCENE -> KindStyle(
                accent = p.inkSoft, surface = p.bgCard,
                barWidthDp = 3, showTag = false, titleColor = p.inkDeep
            )
            ContentKind.EVENT -> KindStyle(
                accent = p.cinnabar, surface = washSurface(p.cinnabar),
                barWidthDp = 4, showTag = true, titleColor = p.cinnabar
            )
            ContentKind.OPPORTUNITY -> KindStyle(
                accent = p.gold, surface = washSurface(p.gold),
                barWidthDp = 4, showTag = true, titleColor = p.gold
            )
            ContentKind.MENACE -> KindStyle(
                accent = p.dianlan, surface = washSurface(p.dianlan),
                barWidthDp = 4, showTag = true, titleColor = p.dianlan
            )
            ContentKind.ECHO -> KindStyle(
                accent = p.jade, surface = washSurface(p.jade),
                barWidthDp = 3, showTag = true, titleColor = p.jade
            )
            ContentKind.DIALOGUE -> KindStyle(
                // 台词 accent 实际由说话人色覆盖（SpeakerColors），此处给默认黛青。
                accent = p.daiqing, surface = p.bubbleNpc,
                barWidthDp = 3, showTag = false, titleColor = p.daiqing
            )
            ContentKind.SYSTEM -> KindStyle(
                accent = p.inkFaint, surface = p.bgPaper,
                barWidthDp = 2, showTag = true, titleColor = p.inkSoft
            )
            ContentKind.LEDGER -> KindStyle(
                accent = p.zheshi, surface = p.bgCard,
                barWidthDp = 2, showTag = false, titleColor = p.inkSoft
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 5. 字体层级扩展
// ---------------------------------------------------------------------------

/**
 * 字体层级 v2。叙事衬线大行高（小说感），台词略小一号与叙事分开，
 * 事件标题粗体带字距，系统小字，账本等宽对齐数字。
 * 字号三档缩放（0.9/1.0/1.15）仍由入口 LocalDensity 真缩放（batch5 口径）。
 */
object VisualType {

    /** 叙事段正文：17sp / 行高 1.75（29.75sp）衬线，字距微开。 */
    val narrative = TextStyle(
        fontSize = 17.sp, lineHeight = 29.75.sp, letterSpacing = 0.3.sp,
        fontFamily = FontFamily.Serif
    )

    /** 台词气泡正文：16sp / 1.6 行高，无衬线与叙事拉开（台词是人话）。 */
    val dialogue = TextStyle(
        fontSize = 16.sp, lineHeight = 25.6.sp, letterSpacing = 0.2.sp
    )

    /** 说话人名牌：13sp 粗，字距 1sp，配说话人色。 */
    val speakerName = TextStyle(
        fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 1.sp,
        fontWeight = FontWeight.Bold
    )

    /** 事件标题：15sp 粗衬线，字距 1.5sp（题签感）。 */
    val eventTitle = TextStyle(
        fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 1.5.sp,
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold
    )

    /** 种类签/徽标小字：11sp 粗，字距 2sp。 */
    val tag = TextStyle(
        fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 2.sp,
        fontWeight = FontWeight.Bold
    )

    /** 系统提示：12sp / 1.5 行高。 */
    val system = TextStyle(
        fontSize = 12.sp, lineHeight = 18.sp, letterSpacing = 0.2.sp
    )

    /** 账本行：13sp 等宽，数字对齐；金额列右对齐由 B 路布局保证。 */
    val ledger = TextStyle(
        fontSize = 13.sp, lineHeight = 20.sp, letterSpacing = 0.sp,
        fontFamily = FontFamily.Monospace
    )

    /** 账本金额强调：13sp 等宽粗。 */
    val ledgerAmount = TextStyle(
        fontSize = 13.sp, lineHeight = 20.sp, letterSpacing = 0.sp,
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold
    )

    /** 页题/地名大字：24sp 粗衬线，字距 2sp。 */
    val pageTitle = TextStyle(
        fontSize = 24.sp, lineHeight = 32.sp, letterSpacing = 2.sp,
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold
    )

    /** 卡题：18sp 半粗衬线，字距 0.8sp。 */
    val cardTitle = TextStyle(
        fontSize = 18.sp, lineHeight = 26.sp, letterSpacing = 0.8.sp,
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold
    )

    /** 次文/说明：14sp / 1.6 行高。 */
    val secondary = TextStyle(
        fontSize = 14.sp, lineHeight = 22.4.sp, letterSpacing = 0.2.sp
    )

    /** 引文/心声（斜体衬线）：16sp / 1.7 行高，配 inkSoft 或紫棠。 */
    val innerVoice = TextStyle(
        fontSize = 16.sp, lineHeight = 27.2.sp, letterSpacing = 0.3.sp,
        fontFamily = FontFamily.Serif,
        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
    )
}

// ---------------------------------------------------------------------------
// 6. 形状 / 阴影 / 分隔纹样令牌
// ---------------------------------------------------------------------------

/** 分隔纹样种类：回纹（方折连续）/云纹（卷云头）/素线。绘制留 B 路 Canvas。 */
enum class DividerPattern { HUIWEN, YUNWEN, PLAIN }

/**
 * 分隔纹样参数（B 路 Canvas 照此画，不自创尺寸）：
 * [heightDp] 纹样带高，[unitWidthDp] 单个纹样单元宽（回纹一折/云纹一卷），
 * [strokeWidthDp] 笔画宽，[gapDp] 单元间距，[alpha] 纹样色透明度
 * （色取 palette.lineStrong 或 accent，background/描边落色，零染色）。
 */
data class DividerParams(
    val pattern: DividerPattern,
    val heightDp: Int,
    val unitWidthDp: Int,
    val strokeWidthDp: Float,
    val gapDp: Int,
    val alpha: Float
)

/** 气泡四角圆角（dp）：靠说话人一侧小角指向人，其余大角。 */
data class BubbleCorners(
    val topStart: Int, val topEnd: Int,
    val bottomStart: Int, val bottomEnd: Int
)

object VisualShape {

    // 圆角阶梯（dp）
    const val RADIUS_XS = 4    // 徽标/色点
    const val RADIUS_S = 6     // 印章/种类签
    const val RADIUS_M = 10    // 按钮/输入框
    const val RADIUS_L = 12    // 卡片
    const val RADIUS_XL = 16   // 浮层/机会牌
    const val RADIUS_PILL = 999

    // 描边宽（dp）：常线 1，选中/强线 2，种类左条见 KindStyle.barWidthDp
    const val BORDER = 1
    const val BORDER_STRONG = 2

    // 卡片 elevation（dp，shadow 落色用 palette.shadow；夜套阴影更深）
    const val ELEVATION_FLAT = 0
    const val ELEVATION_CARD = 2
    const val ELEVATION_RAISED = 4
    const val ELEVATION_BANNER = 6
    const val ELEVATION_DIALOG = 8

    // 触控（铁律）：一切可点 >= 48dp，选项钮 >= 52dp
    const val TOUCH_MIN = 48
    const val OPTION_MIN = 52

    // 间距补充（与 batch5 TextSpace 阶梯对齐，此处只加视觉重做新需）
    const val PARA_GAP = 14       // 叙事段间距
    const val BUBBLE_GAP = 10     // 气泡间距
    const val KIND_GAP = 20       // 种类切换处间距（事件与台词之间拉开）
    const val CARD_PADDING = 16
    const val PAGE_MARGIN = 16

    /** NPC 气泡（左）：左上小角。玩家气泡（右）：右上小角。 */
    val bubbleNpcCorners = BubbleCorners(
        topStart = 4, topEnd = 14, bottomStart = 14, bottomEnd = 14
    )
    val bubblePlayerCorners = BubbleCorners(
        topStart = 14, topEnd = 4, bottomStart = 14, bottomEnd = 14
    )

    /** 章节/大事件分隔：回纹带。 */
    val dividerChapter = DividerParams(
        pattern = DividerPattern.HUIWEN, heightDp = 12,
        unitWidthDp = 24, strokeWidthDp = 1.5f, gapDp = 6, alpha = 0.55f
    )

    /** 段落/卡内分隔：云纹带（更轻）。 */
    val dividerSection = DividerParams(
        pattern = DividerPattern.YUNWEN, heightDp = 10,
        unitWidthDp = 28, strokeWidthDp = 1.25f, gapDp = 8, alpha = 0.45f
    )

    /** 账本/列表行分隔：素线。 */
    val dividerPlain = DividerParams(
        pattern = DividerPattern.PLAIN, heightDp = 1,
        unitWidthDp = 0, strokeWidthDp = 1f, gapDp = 0, alpha = 0.8f
    )

    /** elevation 数值 → Dp，便捷取用。 */
    fun elevationDp(level: Int): Dp = level.dp
}

// ---------------------------------------------------------------------------
// 7. CompositionLocal 接入（与 batch5 TextTheme 并存，B 路渐进切换）
// ---------------------------------------------------------------------------

val LocalVisualPalette = staticCompositionLocalOf { VisualPalettes.GameDark }

/**
 * 视觉主题入口：同时提供新 [LocalVisualPalette] 与旧 [LocalTextPalette]
 * （由新色板桥接），旧组件不改也能吃到时辰渐变色。
 */
@Composable
fun VisualTheme(
    palette: VisualPalette,
    motionEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalVisualPalette provides palette,
        LocalTextPalette provides palette.toTextPalette(),
        LocalTextMotion provides motionEnabled
    ) { content() }
}

/** 当前视觉色板快捷取用。 */
val visualPalette: VisualPalette
    @Composable get() = LocalVisualPalette.current
