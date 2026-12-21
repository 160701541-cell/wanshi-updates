package com.wanshi.game.ui

import kotlin.math.pow

/**
 * HUD 设计 Token（纯 Kotlin，不依赖 Compose / Android，JVM 可单测）。
 *
 * 来源：用户 2026-12-18 提供的暗夜古风 HUD 规格（墨蓝黑底 / 暗铜鎏金细边 /
 * 青玉点缀 / 朱砂血条 / 暖白文字），在此基础上做了三处修正：
 * 1. 弱文字色提亮到 #9A9385——原 #8A8377 在雪地/正午等亮场景下
 *    压在 78% 深色底衬上对比度不足 3:1，看不清；
 * 2. 补齐原规格缺失的状态色：禁用、按下、体力、警示、敌对；
 * 3. 触控尺寸不沿用 30dp 菜单键 / 60dp 小地图——入口类控件可点区域一律 ≥44dp。
 *
 * 颜色一律存 ARGB Long（0xAARRGGBB），Compose 侧用 Color(Long) 转换；
 * 页面里不允许再散写 0xFFxxxxxx。
 */
object HudTokens {
    // ---------- 底衬 ----------
    /** 最深暗槽：血条槽、分段刻度、文字描边。 */
    const val INK_SLOT = 0xFF080C11L
    /** 主面板底衬（78% 不透明），亮场景下文字仍可读。 */
    const val PANEL = 0xC70B1118L
    /** 渐隐面板起点（62%），配合水平渐变到透明使用。 */
    const val PANEL_FADE = 0x9F080C12L
    /** 小地图底：深蓝灰 88%。 */
    const val MINIMAP_BG = 0xE00E161F
    /** NPC 墨签气泡底衬（82%）。 */
    const val BUBBLE_BG = 0xD10A0F14L
    /** 选中目标条底衬。 */
    const val TARGET_BG = 0xC73A1410L

    // ---------- 描边 / 高光 ----------
    /** 暗铜鎏金细边（50%），所有面板与按钮的默认描边。 */
    const val BORDER_GOLD = 0x7F8E7448L
    /** 描边加亮档（70%），小地图圈与选中环。 */
    const val BORDER_GOLD_HI = 0xB38E7448L
    /** 内高光（22%），血条顶部亮线、按下态。 */
    const val HIGHLIGHT_GOLD = 0x38E6C78EL
    /** 按下态实色（与选中态区分：按下更亮更白）。 */
    const val PRESSED_FILL = 0xE6E6C78E
    /** 按下态文字色（墨色）。 */
    const val PRESSED_TEXT = 0xFF101613L

    // ---------- 文字 ----------
    const val TEXT_MAIN = 0xFFF3ECDCL
    const val TEXT_SUB = 0xFFB7AD9CL
    /** 弱文字：已按亮场景对比度提亮，不可再降。 */
    const val TEXT_WEAK = 0xFF9A9385L
    /** 气泡文字。 */
    const val TEXT_BUBBLE = 0xFFEDE4D3L
    /** 禁用态文字。 */
    const val TEXT_DISABLED = 0xFF6F6A61L
    /** 数字等宽文字色（气血/体力读数）。 */
    const val TEXT_NUM = 0xFFB7AD9CL

    // ---------- 状态色 ----------
    /** 气血条：亮端 → 暗端。 */
    const val HP_A = 0xFFC85542L
    const val HP_B = 0xFF8E2F25L
    /** 气血缓冲层（受击后 350ms 才追上的浅色尾段）。 */
    const val HP_BUFFER = 0xFFE2CFA6L
    /** 体力条：亮端 → 暗端（琥珀）。 */
    const val STAMINA_A = 0xFFE0A94AL
    const val STAMINA_B = 0xFF8C5F1EL
    /** 青玉：摇杆帽、选中环、印章。 */
    const val JADE = 0xFF3C6E66L
    const val JADE_HI = 0xFF7FB3A6L
    const val SEAL_BG = 0xFF243B36L
    const val SEAL_TEXT = 0xFFD9C59AL
    /** 任务金：任务图标、任务点。 */
    const val QUEST_GOLD = 0xFFD4AF6AL
    /** 警示橙：暂停、起飞确认。 */
    const val WARN = 0xFFE07B39L
    /** 敌对/危险红：选中敌对目标边框。 */
    const val DANGER = 0xFFD9534AL
    /** 禁用态底衬。 */
    const val DISABLED_FILL = 0x66141A1FL

    // ---------- 操作钮 ----------
    const val JUMP_FILL = 0xCC0F1726L
    const val ATTACK_FILL = 0xD98C3B2EL
    const val ATTACK_FILL_OFF = 0x668C3B2EL
    const val INTERACT_FILL = 0xE62E7D6BL
    const val CULTIVATE_FILL = 0xCC3B4A6BL
    const val REST_FILL = 0xCC5A6E46L

    // ---------- 小地图要素 ----------
    const val MAP_ROAD = 0xFF8E7448L
    const val MAP_WATER = 0xFF3A6486L
    const val MAP_BUILDING = 0xB3E8D9A8L
    const val JOYSTICK_BASE_IDLE = 0x520A1016L
    const val JOYSTICK_BASE_ACTIVE = 0x7A0A1016L

    // ---------- 尺寸（dp） ----------
    /** 触控区域下限：入口类控件（菜单/小地图/状态仪）的可点区域不得小于此值。 */
    const val MIN_HIT_DP = 44f
    /** 菜单键视觉尺寸（可点区域仍为 44dp）。 */
    const val MENU_VISUAL_DP = 30f
    /** 小地图直径。 */
    const val MINIMAP_DP = 64f
    /** 气血条宽×高。 */
    const val HP_BAR_W_DP = 88f
    const val HP_BAR_H_DP = 6f
    /** 体力条宽。 */
    const val STAMINA_BAR_W_DP = 60f
    /** 血条分段数。 */
    const val HP_SEGMENTS = 4
    /** 低血呼吸阈值。 */
    const val HP_LOW_FRACTION = 0.25f

    // ---------- 动效 ----------
    /** 受击后缓冲层延迟追上的时间。 */
    const val HP_BUFFER_DELAY_MS = 350L
    /** 缓冲层收拢动画时长。 */
    const val HP_BUFFER_ANIM_MS = 200
    /** 短提示在画面上的存活时间。 */
    const val TRANSIENT_HINT_MS = 1800L
    /** 面板淡入淡出。 */
    const val FADE_MS = 150
    /** 按下缩放。 */
    const val PRESS_SCALE = 0.94f
    /** 气泡淡入。 */
    const val BUBBLE_IN_MS = 120

    enum class HpState { NORMAL, MID, LOW }

    /** 低血 <25% 呼吸；<50% 算偏低。 */
    fun hpState(fraction: Float): HpState = when {
        fraction < HP_LOW_FRACTION -> HpState.LOW
        fraction < 0.5f -> HpState.MID
        else -> HpState.NORMAL
    }

    private val TRANSIENT_HINTS = setOf(
        "还在半空，落地再跃", "纵身一跃。", "稳稳落地。",
        "招式未复，稍候。", "话还没说完，稍候。", "刚运功完毕，稍候。",
        "刚歇过，稍候。", "稍候",
        "下方是水，换个落点。", "下方有障碍，不能落。"
    )

    /**
     * 短提示（半空/冷却/起落）才自动淡出；战斗结算、对话、任务等
     * 需要读完的结果文字一律常驻，直到被下一条替换。
     */
    fun isTransientHint(text: String): Boolean = text in TRANSIENT_HINTS

    // ---------- 颜色计算（供单测校验对比度） ----------

    fun alpha(argb: Long): Int = ((argb ushr 24) and 0xFF).toInt()
    fun red(argb: Long): Int = ((argb ushr 16) and 0xFF).toInt()
    fun green(argb: Long): Int = ((argb ushr 8) and 0xFF).toInt()
    fun blue(argb: Long): Int = (argb and 0xFF).toInt()

    /** 前景按自身 alpha 压在不透明背景上的结果色。 */
    fun compositeOver(fg: Long, bg: Long): Long {
        val a = alpha(fg) / 255f
        fun mix(c: Int, d: Int) = (c * a + d * (1f - a)).toInt().coerceIn(0, 255)
        return (0xFFL shl 24) or (mix(red(fg), red(bg)).toLong() shl 16) or
            (mix(green(fg), green(bg)).toLong() shl 8) or mix(blue(fg), blue(bg)).toLong()
    }

    /** WCAG 相对亮度（忽略 alpha，调用前先合成到背景）。 */
    fun luminance(argb: Long): Double {
        fun lin(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(red(argb)) + 0.7152 * lin(green(argb)) + 0.0722 * lin(blue(argb))
    }

    /** WCAG 对比度（≥1）。 */
    fun contrast(a: Long, b: Long): Double {
        val la = luminance(a); val lb = luminance(b)
        val hi = maxOf(la, lb); val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }
}
