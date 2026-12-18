package com.wanshi.game.ui

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * HUD V2 纯逻辑布局（不依赖 Compose / Android，可 JVM 单测）。
 *
 * 设计依据 docs/design/UX_HUD_V2_2026-12-18.md：
 * 右下操作簇分固定槽位，按钮只换内容不换位置：
 * - 主操作槽 P：60dp，右 16dp 底 16dp；
 * - 副操作槽 S：46dp，右 88dp 底 16dp（与 P 水平间距 12dp）；
 * - 行止开关 T：56×44dp（视觉胶囊 36dp，热区 44dp），P 上方 12dp；
 * - 行止托盘：修炼/休息 46dp，在 T 左侧同一行展开，间距 10dp；
 * - 顶栏四件 + 84dp 圆形小地图 + 左下摇杆感应区，全部不得与按钮簇重叠（间隙≥8dp）。
 *
 * MainActivity 后续接线只需按 layout() 返回的矩形放置节点，禁止再在页面里散写 offset。
 */
object HudLayoutV2 {
    const val PRIMARY_DP = 60f
    const val SECONDARY_DP = 46f
    const val TRAY_TOGGLE_W_DP = 56f
    const val TRAY_TOGGLE_H_DP = 44f
    const val TRAY_BUTTON_DP = 46f
    const val GAP_DP = 12f
    const val TRAY_GAP_DP = 10f
    const val MIN_CLEARANCE_DP = 8f
    const val MIN_TOUCH_DP = 44f

    const val STATUS_MAX_W_DP = 232f
    const val STATUS_H_DP = 44f
    const val QUEST_H_DP = 32f
    const val CLOCK_MAX_W_DP = 160f
    const val MENU_DP = 44f
    const val MINIMAP_DP = 84f
    const val DIALOGUE_MAX_W_DP = 620f
    const val DIALOGUE_H_DP = 112f
    const val CULTIVATE_MAX_W_DP = 220f
    const val CULTIVATE_H_DP = 44f

    // 调试条（帧率+触摸数字常显铁律）：小地图 top64+84=底148，
    // 帧率框 top154 高约18，触摸框必须在其下方 top176，禁止旧版 top142
    // 压小地图底边与帧率框（2026-12-18 真机九图双框重叠根因）。
    const val MINIMAP_TOP_DP = 64f
    const val DEBUG_FPS_TOP_DP = 154f
    const val DEBUG_LINE_H_DP = 18f
    const val DEBUG_TOUCH_TOP_WITH_FPS_DP = 176f
    const val DEBUG_TOUCH_TOP_ALONE_DP = 154f

    /** 触摸数字框 top：帧率开时排在帧率框下方，关时顶替其位置，永不重叠。 */
    fun debugTouchTopDp(fpsShown: Boolean): Float =
        if (fpsShown) DEBUG_TOUCH_TOP_WITH_FPS_DP else DEBUG_TOUCH_TOP_ALONE_DP

    const val SAFE_LEFT_DP = 12f
    const val SAFE_TOP_DP = 8f
    const val SAFE_RIGHT_DP = 12f
    const val SAFE_BOTTOM_DP = 8f

    enum class Mode { EXPLORE, INTERACT, COMBAT, CULTIVATE, DIALOGUE, MENU }

    enum class Primary { JUMP, INTERACT, ATTACK, FINISH_CULTIVATION, NONE }

    data class RectDp(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
        fun overlaps(o: RectDp): Boolean =
            left < o.right && o.left < right && top < o.bottom && o.top < bottom

        /** 两矩形最近距离（重叠为 0）。 */
        fun clearanceTo(o: RectDp): Float {
            val dx = max(max(left - o.right, o.left - right), 0f)
            val dy = max(max(top - o.bottom, o.top - bottom), 0f)
            return sqrt(dx * dx + dy * dy)
        }
    }

    data class Slot(val id: String, val rect: RectDp)

    data class Layout(
        val mode: Mode,
        val primary: Slot?,
        val secondary: Slot?,
        val trayToggle: Slot?,
        val trayCultivate: Slot?,
        val trayRest: Slot?,
        val status: Slot?,
        val quest: Slot?,
        val clock: Slot?,
        val menu: Slot?,
        val minimap: Slot?,
        val joystickZone: Slot?,
        val dialogue: Slot?,
        val cultivateProgress: Slot?
    ) {
        fun buttonSlots(): List<Slot> =
            listOfNotNull(primary, secondary, trayToggle, trayCultivate, trayRest, menu)

        fun allRegions(): List<Slot> =
            listOfNotNull(
                status, quest, clock, menu, minimap,
                primary, secondary, trayToggle, trayCultivate, trayRest,
                joystickZone, dialogue, cultivateProgress
            )

        /** 任意两个可见 HUD/热区距离 < minGapDp 即记为违规，返回 id 对。 */
        fun clearanceViolations(minGapDp: Float = MIN_CLEARANCE_DP): List<Pair<String, String>> {
            val list = allRegions()
            val out = mutableListOf<Pair<String, String>>()
            for (i in list.indices) for (j in i + 1 until list.size) {
                val a = list[i]; val b = list[j]
                if (a.rect.overlaps(b.rect) || a.rect.clearanceTo(b.rect) < minGapDp) {
                    out += a.id to b.id
                }
            }
            return out
        }
    }

    fun primaryOf(mode: Mode): Primary = when (mode) {
        Mode.EXPLORE -> Primary.JUMP
        Mode.INTERACT -> Primary.INTERACT
        Mode.COMBAT -> Primary.ATTACK
        Mode.CULTIVATE -> Primary.FINISH_CULTIVATION
        Mode.DIALOGUE, Mode.MENU -> Primary.NONE
    }

    fun layout(
        widthDp: Float,
        heightDp: Float,
        mode: Mode,
        trayOpen: Boolean = false,
        safeLeft: Float = SAFE_LEFT_DP,
        safeTop: Float = SAFE_TOP_DP,
        safeRight: Float = SAFE_RIGHT_DP,
        safeBottom: Float = SAFE_BOTTOM_DP
    ): Layout {
        val w = widthDp.coerceAtLeast(320f)
        val h = heightDp.coerceAtLeast(240f)
        val right = w - safeRight
        val bottom = h - safeBottom
        val topOnly = mode == Mode.DIALOGUE || mode == Mode.CULTIVATE

        // 顶栏
        val status = Slot(
            "status",
            RectDp(safeLeft, safeTop, safeLeft + min(STATUS_MAX_W_DP, w * 0.30f),
                safeTop + STATUS_H_DP)
        )
        val menu: Slot?
        val clock: Slot?
        val quest: Slot?
        if (topOnly) {
            menu = null; clock = null; quest = null
        } else {
            menu = Slot(
                "menu",
                RectDp(right - MENU_DP, safeTop + 2f, right, safeTop + 2f + MENU_DP)
            )
            val clockW = min(CLOCK_MAX_W_DP, w * 0.22f)
            val clockLeft = menu.rect.left - 10f - clockW
            val clockRect = RectDp(clockLeft, safeTop + 6f, menu.rect.left - 10f, safeTop + 6f + QUEST_H_DP)
            clock = Slot("clock", clockRect)
            val qLeft = status.rect.right + GAP_DP
            val qRight = clockRect.left - GAP_DP
            quest = if (qRight - qLeft >= 120f)
                Slot("quest", RectDp(qLeft, safeTop + 6f, qRight, safeTop + 6f + QUEST_H_DP))
            else null
        }

        // 小地图（对话/修炼/全屏隐藏）
        val minimap: Slot? = if (mode == Mode.EXPLORE || mode == Mode.INTERACT || mode == Mode.COMBAT) {
            val top = status.rect.bottom + 10f
            Slot("minimap", RectDp(safeLeft, top, safeLeft + MINIMAP_DP, top + MINIMAP_DP))
        } else null

        // 主/副操作槽：探索/互动/战斗/修炼全部固定同一主槽位置
        val primary: Slot? = when (primaryOf(mode)) {
            Primary.NONE -> null
            Primary.JUMP -> Slot("primary_jump", RectDp(right - PRIMARY_DP, bottom - PRIMARY_DP, right, bottom))
            Primary.INTERACT -> Slot("primary_interact", RectDp(right - PRIMARY_DP, bottom - PRIMARY_DP, right, bottom))
            Primary.ATTACK -> Slot("primary_attack", RectDp(right - PRIMARY_DP, bottom - PRIMARY_DP, right, bottom))
            Primary.FINISH_CULTIVATION -> Slot("primary_finish", RectDp(right - PRIMARY_DP, bottom - PRIMARY_DP, right, bottom))
        }
        val secondary: Slot? = if (mode == Mode.INTERACT || mode == Mode.COMBAT) {
            val sRight = right - PRIMARY_DP - GAP_DP
            Slot("secondary_jump", RectDp(sRight - SECONDARY_DP, bottom - SECONDARY_DP, sRight, bottom))
        } else null

        // 行止开关与托盘（只在探索/互动态出现；战斗/修炼/对话隐藏防误触）
        val trayToggle: Slot? = if (mode == Mode.EXPLORE || mode == Mode.INTERACT) {
            val tBottom = bottom - PRIMARY_DP - GAP_DP
            Slot("tray_toggle", RectDp(right - TRAY_TOGGLE_W_DP, tBottom - TRAY_TOGGLE_H_DP, right, tBottom))
        } else null
        val rowBottom = bottom - PRIMARY_DP - GAP_DP
        val trayCultivate: Slot?
        val trayRest: Slot?
        if (trayOpen && trayToggle != null) {
            val restRight = trayToggle.rect.left - TRAY_GAP_DP
            val rest = Slot("tray_rest", RectDp(restRight - TRAY_BUTTON_DP, rowBottom - TRAY_BUTTON_DP, restRight, rowBottom))
            val cultRight = rest.rect.left - TRAY_GAP_DP
            trayRest = rest
            trayCultivate = Slot("tray_cultivate", RectDp(cultRight - TRAY_BUTTON_DP, rowBottom - TRAY_BUTTON_DP, cultRight, rowBottom))
        } else {
            trayCultivate = null; trayRest = null
        }

        // 左下摇杆感应区：顶边避开小地图，不压任何按钮
        val joystickZone: Slot? = if (mode == Mode.EXPLORE || mode == Mode.INTERACT || mode == Mode.COMBAT) {
            val miniBottom = minimap?.rect?.bottom ?: (safeTop + STATUS_H_DP)
            val zoneTop = max(h * 0.42f, miniBottom + GAP_DP)
            Slot("joystick_zone", RectDp(safeLeft, zoneTop, w * 0.36f, bottom))
        } else null

        val dialogue: Slot? = if (mode == Mode.DIALOGUE) {
            val dw = min(DIALOGUE_MAX_W_DP, w * 0.70f)
            val left = (w - dw) / 2f
            Slot("dialogue", RectDp(left, bottom - DIALOGUE_H_DP, left + dw, bottom))
        } else null

        val cultivateProgress: Slot? = if (mode == Mode.CULTIVATE) {
            val cw = min(CULTIVATE_MAX_W_DP, w * 0.30f)
            val left = (w - cw) / 2f
            Slot("cultivate_progress", RectDp(left, safeTop + 4f, left + cw, safeTop + 4f + CULTIVATE_H_DP))
        } else null

        return Layout(
            mode, primary, secondary, trayToggle, trayCultivate, trayRest,
            status, quest, clock, menu, minimap, joystickZone, dialogue, cultivateProgress
        )
    }
}