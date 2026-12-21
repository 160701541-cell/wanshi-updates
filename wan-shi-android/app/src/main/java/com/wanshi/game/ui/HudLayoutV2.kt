package com.wanshi.game.ui

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * HUD V2 纯逻辑布局（不依赖 Compose / Android，可 JVM 单测）。
 *
 * 设计依据 docs/design/UX_HUD_V2_2026-12-18.md：
 * 右下操作簇分固定槽位，按钮只换内容不换位置：
 * - 主操作槽 P：54dp，右 16dp 底 16dp；
 * - 副操作槽 S：46dp，右 88dp 底 16dp（与 P 水平间距 12dp）；
 * - 行止开关 T：52×44dp（视觉胶囊 36dp，热区 44dp），P 上方 12dp；
 * - 行止托盘：修炼/休息 46dp，在 T 左侧同一行展开，间距 10dp；
 * - 顶栏四件 + 64dp 圆形小地图 + 左下摇杆感应区，全部不得与按钮簇重叠（间隙≥8dp）。
 *
 * MainActivity 后续接线只需按 layout() 返回的矩形放置节点，禁止再在页面里散写 offset。
 */
object HudLayoutV2 {
    const val PRIMARY_DP = 54f
    const val SECONDARY_DP = 46f
    const val TRAY_TOGGLE_W_DP = 52f
    const val TRAY_TOGGLE_H_DP = 44f
    const val TRAY_BUTTON_DP = 46f
    const val GAP_DP = 12f
    const val TRAY_GAP_DP = 10f
    const val MIN_CLEARANCE_DP = 8f
    const val MIN_TOUCH_DP = 44f

    const val STATUS_MAX_W_DP = 232f
    const val STATUS_H_DP = 44f
    const val QUEST_H_DP = 32f
    const val CLOCK_MAX_W_DP = 132f
    const val MENU_DP = 44f
    const val MINIMAP_DP = 64f
    const val DIALOGUE_MAX_W_DP = 620f
    const val DIALOGUE_H_DP = 112f
    const val CULTIVATE_MAX_W_DP = 220f
    const val CULTIVATE_H_DP = 44f

    // 调试条（帧率+触摸数字常显铁律，只收小不删）：小地图已移右上，
    // 帧率框在状态胶囊下方 top64（MainActivity 同口径）；展开时触摸框
    // 紧贴其下 top88。旧常量 154/176 是小地图在左上时的残留，2026-12-21
    // 真机截图触摸条因此悬在左中（屏高约47%处）压场景，整类修掉。
    const val MINIMAP_TOP_DP = 64f
    const val DEBUG_FPS_TOP_DP = 64f
    const val DEBUG_LINE_H_DP = 18f
    const val DEBUG_TOUCH_TOP_WITH_FPS_DP = 88f
    const val DEBUG_TOUCH_TOP_ALONE_DP = 64f

    /** 触摸数字框 top：帧率开时排在帧率框下方，关时顶替其位置，永不重叠。 */
    fun debugTouchTopDp(fpsShown: Boolean): Float =
        if (fpsShown) DEBUG_TOUCH_TOP_WITH_FPS_DP else DEBUG_TOUCH_TOP_ALONE_DP

    // ---- 全屏响应式整改（2026-12-18 UI/HUD 整批，竖屏/低高度实证缺口）----
    // 旧版任务条固定 max360dp 贴小地图右侧：竖屏 393dp 时
    // 12+84+8+360=464>393 右端溢出屏外；选中条 top54 与任务条
    // top64..108 重叠；菜单/视角面板限高 300/308dp 在横屏 360dp
    // 高时底边压右下按钮簇；菜单条目热区约36dp<44；结果浮签
    // 居中56%宽压左摇杆区(34%宽×180dp)并 consume 触摸挡摇杆。
    const val MENU_ITEM_MIN_H_DP = 48f
    const val PANEL_TOP_DP = 58f
    const val QUEST_TOP_DP = 64f
    const val QUEST_ROW_H_DP = 44f

    /** 任务条最大宽：小地图右侧到右安全边，封顶360，永不溢出。 */
    fun questMaxWidthDp(screenWDp: Float): Float =
        min(360f, screenWDp - SAFE_LEFT_DP - MINIMAP_DP - 8f - SAFE_RIGHT_DP - 24f) // 24=刘海/安全区预留
            .coerceAtLeast(0f)

    /** 顶栏状态胶囊最大宽：给时辰胶囊+菜单留位，竖屏自动收窄。 */
    fun statusMaxWidthDp(screenWDp: Float): Float =
        min(344f, screenWDp * 0.52f).coerceAtLeast(160f)

    /** 菜单/视角面板最大高：底边避开右下簇(托盘44+间距12+主键60+底8)。 */
    fun panelMaxHeightDp(screenHDp: Float): Float =
        min(308f, screenHDp - PANEL_TOP_DP - (TRAY_TOGGLE_H_DP + GAP_DP + PRIMARY_DP + SAFE_BOTTOM_DP) - MIN_CLEARANCE_DP)
            .coerceAtLeast(120f)

    /** 选中条 top：横屏排任务条下方；窄屏避开小地图+调试双框。 */
    fun targetBarTopDp(screenWDp: Float): Float =
        if (screenWDp >= 640f) QUEST_TOP_DP + QUEST_ROW_H_DP + MIN_CLEARANCE_DP else 202f

    fun targetBarMaxWidthDp(screenWDp: Float): Float =
        min(520f, screenWDp * 0.72f).coerceAtLeast(200f)

    /** 结果浮签可用中带宽：左摇杆区(34%)与右下簇(预留188)之间。 */
    fun resultMiddleWidthDp(screenWDp: Float): Float =
        screenWDp - screenWDp * 0.34f - 188f - 16f

    /** 结果浮签宽占比：中带够宽走中带，窄屏收至86%并抬到摇杆区上方。 */
    fun resultWidthFraction(screenWDp: Float): Float =
        if (resultMiddleWidthDp(screenWDp) >= 240f)
            (resultMiddleWidthDp(screenWDp) / screenWDp).coerceIn(0.30f, 0.56f)
        else 0.86f

    /** 结果浮签中心横移：对齐中带中心；窄屏居中不移。 */
    fun resultCenterOffsetDp(screenWDp: Float): Float {
        if (resultMiddleWidthDp(screenWDp) < 240f) return 0f
        val middleLeft = screenWDp * 0.34f + 8f
        val middleCenter = middleLeft + resultMiddleWidthDp(screenWDp) / 2f
        return middleCenter - screenWDp / 2f
    }

    /** 结果浮签底距：中带够宽84；窄屏抬过摇杆区180+8防挡摇杆。 */
    fun resultBottomDp(screenWDp: Float): Float =
        if (resultMiddleWidthDp(screenWDp) >= 240f) 84f else 188f

    /** 弹窗正文最大高：随屏高收，标题+按钮常驻不截断。 */
    fun dialogBodyMaxHeightDp(screenHDp: Float): Float =
        (screenHDp - 140f).coerceIn(160f, 320f)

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
            // 窄屏居中进度条与左上状态栏间距不足8dp，改排状态栏下方。
            val cTop = if (w < 640f) safeTop + STATUS_H_DP + GAP_DP else safeTop + 4f
            Slot("cultivate_progress", RectDp(left, cTop, left + cw, cTop + CULTIVATE_H_DP))
        } else null

        return Layout(
            mode, primary, secondary, trayToggle, trayCultivate, trayRest,
            status, quest, clock, menu, minimap, joystickZone, dialogue, cultivateProgress
        )
    }
}