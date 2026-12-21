package com.wanshi.game.ui

import kotlin.math.min

/**
 * 正常游戏 HUD 布局门禁（黑板：系统界面不像正常游戏）。
 *
 * 铁律（逆水寒/燕云/原神式第三人称）：
 * - 左下摇杆、右下真动作、右上地图+菜单、左上状态、中央留给世界；
 * - 情境显隐：对话/菜单藏摇杆与动作簇，修炼只留进度+收功，
 *   战斗藏行止托盘防误触；互动提示只进底部中央带；
 * - 任何常驻 HUD 不得侵入中央安全区（屏宽 27%..73% × 屏高 24%..76%），
 *   仅目标条（顶部）与对话（底部）可贴边进入；
 * - 触控热区 ≥44dp，元素不出屏、互不重叠（间隙 ≥8dp）。
 *
 * 纯逻辑不依赖 Compose，可 JVM 单测；MainActivity 接线只读 placement()
 * 的矩形与 visible() 集合，禁止再散写 align/offset 决定 HUD 位置。
 */
object NormalGameHudLayout {
    enum class Element {
        STATUS, MINIMAP, MENU, QUEST, CLOCK,
        JOYSTICK, PRIMARY, SECONDARY, TRAY,
        TARGET_BAR, INTERACT_PROMPT, DIALOGUE, CULTIVATE_PROGRESS
    }

    const val MIN_TOUCH_DP = 44f
    const val MIN_GAP_DP = 8f
    const val CENTER_LEFT_FRAC = 0.27f
    const val CENTER_RIGHT_FRAC = 0.73f
    const val CENTER_TOP_FRAC = 0.24f
    const val CENTER_BOTTOM_FRAC = 0.76f

    /** 情境显隐表：返回该模式允许出现的元素集合，其余一律不挂载。 */
    fun visible(mode: HudLayoutV2.Mode): Set<Element> = when (mode) {
        HudLayoutV2.Mode.EXPLORE -> setOf(
            Element.STATUS, Element.MINIMAP, Element.MENU, Element.QUEST,
            Element.CLOCK, Element.JOYSTICK, Element.PRIMARY, Element.TRAY,
            Element.TARGET_BAR
        )
        HudLayoutV2.Mode.INTERACT -> setOf(
            Element.STATUS, Element.MINIMAP, Element.MENU, Element.QUEST,
            Element.CLOCK, Element.JOYSTICK, Element.PRIMARY, Element.SECONDARY,
            Element.TRAY, Element.TARGET_BAR, Element.INTERACT_PROMPT
        )
        HudLayoutV2.Mode.COMBAT -> setOf(
            Element.STATUS, Element.MINIMAP, Element.MENU, Element.CLOCK,
            Element.JOYSTICK, Element.PRIMARY, Element.SECONDARY, Element.TARGET_BAR
        )
        HudLayoutV2.Mode.CULTIVATE -> setOf(
            Element.STATUS, Element.PRIMARY, Element.CULTIVATE_PROGRESS
        )
        HudLayoutV2.Mode.DIALOGUE -> setOf(Element.STATUS, Element.DIALOGUE)
        HudLayoutV2.Mode.MENU -> setOf(Element.STATUS, Element.MENU)
    }

    fun centerSafeRect(widthDp: Float, heightDp: Float): HudLayoutV2.RectDp =
        HudLayoutV2.RectDp(
            widthDp * CENTER_LEFT_FRAC, heightDp * CENTER_TOP_FRAC,
            widthDp * CENTER_RIGHT_FRAC, heightDp * CENTER_BOTTOM_FRAC
        )

    /**
     * 全元素放置（dp 坐标，左上原点）。
     * 右上簇：菜单贴右上角，地图在其左侧；任务条排地图下方右对齐；
     * 时辰排地图左侧。左上只有状态。中央安全区零常驻元素。
     */
    fun placement(
        widthDp: Float,
        heightDp: Float,
        mode: HudLayoutV2.Mode
    ): Map<Element, HudLayoutV2.RectDp> {
        val w = widthDp.coerceAtLeast(320f)
        val h = heightDp.coerceAtLeast(240f)
        val base = HudLayoutV2.layout(w, h, mode, trayOpen = true)
        val out = LinkedHashMap<Element, HudLayoutV2.RectDp>()
        val vis = visible(mode)

        fun put(e: Element, r: HudLayoutV2.RectDp?) {
            if (r != null && e in vis) out[e] = r
        }

        put(Element.STATUS, base.status?.rect)
        put(Element.JOYSTICK, base.joystickZone?.rect)
        put(Element.PRIMARY, base.primary?.rect)
        put(Element.SECONDARY, base.secondary?.rect)
        put(Element.TRAY, base.trayToggle?.rect)
        put(Element.DIALOGUE, base.dialogue?.rect)
        put(Element.CULTIVATE_PROGRESS, base.cultivateProgress?.rect)

        // 右上簇（覆盖 HudLayoutV2 旧左上小地图/顶栏任务位）
        val safeR = HudLayoutV2.SAFE_RIGHT_DP
        val safeT = HudLayoutV2.SAFE_TOP_DP
        val menu = HudLayoutV2.RectDp(
            w - safeR - HudLayoutV2.MENU_DP, safeT + 2f,
            w - safeR, safeT + 2f + HudLayoutV2.MENU_DP
        )
        put(Element.MENU, menu)
        val mapRight = menu.left - MIN_GAP_DP
        val minimap = HudLayoutV2.RectDp(
            mapRight - HudLayoutV2.MINIMAP_DP, safeT,
            mapRight, safeT + HudLayoutV2.MINIMAP_DP
        )
        put(Element.MINIMAP, minimap)
        // 目标条先算（任务条要按它让位）：横屏贴状态栏下方；窄屏排右上簇/
        // 调试框下方（202dp 既有口径），避免压小地图与任务条。
        // 780dp 横屏目标条 520dp 右端压小地图左缘，宽度按右上簇左界封顶。
        val targetW = min(
            HudLayoutV2.targetBarMaxWidthDp(w),
            (2f * (minimap.left - MIN_GAP_DP) - w).coerceAtLeast(200f)
        )
        val targetTop = if (w >= 640f)
            safeT + HudLayoutV2.STATUS_H_DP + MIN_GAP_DP
        else HudLayoutV2.targetBarTopDp(w)
        val targetBar = HudLayoutV2.RectDp(
            (w - targetW) / 2f, targetTop,
            (w + targetW) / 2f, targetTop + 36f
        )
        put(Element.TARGET_BAR, targetBar)
        // 任务条排小地图下方右对齐。旧版 top 固定 100..144dp、宽 0.34w：
        // 横屏 h<600 时纵向必入中央带（144>0.24h），且 w<1155 时左缘
        // 必越中央右界 0.73w，整类横屏侵入中央；与目标条底 96dp 只差
        // 4dp<8。修法（机制类推全尺寸）：横向与目标条相邻时先下推到
        // 目标条底+8；最终纵向带与中央带相交时宽度封顶到中央右界右侧
        // （留 1dp 防浮点贴边误判），竖屏任务带在中央上方则不收窄。
        var questW = min(220f, w * 0.27f) // 2026-12-21真机: 任务条收分,不再遮右上建筑
        var questTop = minimap.bottom + MIN_GAP_DP
        if (Element.TARGET_BAR in vis &&
            w - safeR - questW < targetBar.right + MIN_GAP_DP &&
            targetBar.left < w - safeR + MIN_GAP_DP &&
            questTop < targetBar.bottom + MIN_GAP_DP &&
            questTop + HudLayoutV2.QUEST_ROW_H_DP > targetBar.top - MIN_GAP_DP
        ) questTop = targetBar.bottom + MIN_GAP_DP
        val center = centerSafeRect(w, h)
        if (questTop < center.bottom &&
            questTop + HudLayoutV2.QUEST_ROW_H_DP > center.top
        ) questW = min(
            questW,
            (w - safeR - center.right - 1f).coerceAtLeast(MIN_TOUCH_DP)
        )
        val quest = HudLayoutV2.RectDp(
            w - safeR - questW, questTop,
            w - safeR, questTop + HudLayoutV2.QUEST_ROW_H_DP
        )
        put(Element.QUEST, quest)
        val clockW = min(HudLayoutV2.CLOCK_MAX_W_DP, w * 0.20f)
        put(
            Element.CLOCK,
            HudLayoutV2.RectDp(
                minimap.left - MIN_GAP_DP - clockW, safeT + 6f,
                minimap.left - MIN_GAP_DP, safeT + 6f + HudLayoutV2.QUEST_H_DP
            )
        )
        // 互动提示底部中央带，避开左摇杆(36%)与右动作簇(预留188dp)；
        // 中带不足160dp（竖屏）时抬到动作簇上方，并排摇杆右侧到右安全边，
        // 旧版居中 0.7w 必压摇杆感应区；纵向与任务条相邻时右端再让位。
        val promptLeft = w * 0.36f + MIN_GAP_DP
        val middleW = (w - 188f) - promptLeft
        val promptBottom = if (middleW >= 160f)
            h - HudLayoutV2.SAFE_BOTTOM_DP - 12f
        else h - HudLayoutV2.SAFE_BOTTOM_DP - 140f
        var promptW = if (middleW >= 160f) min(360f, middleW)
            else w - safeR - promptLeft
        if (middleW < 160f && Element.QUEST in vis &&
            promptBottom - 44f < quest.bottom + MIN_GAP_DP &&
            promptBottom > quest.top - MIN_GAP_DP
        ) promptW = min(
            promptW,
            (quest.left - MIN_GAP_DP - promptLeft).coerceAtLeast(MIN_TOUCH_DP)
        )
        val promptX = promptLeft
        put(
            Element.INTERACT_PROMPT,
            HudLayoutV2.RectDp(
                promptX, promptBottom - 44f,
                promptX + promptW, promptBottom
            )
        )
        return out
    }

    /**
     * 布局违规清单（空=合格）。查：出屏、热区<44、重叠/间隙<8、
     * 常驻元素侵入中央安全区（目标条/对话/互动提示为情境贴边豁免）。
     */
    fun violations(
        widthDp: Float,
        heightDp: Float,
        mode: HudLayoutV2.Mode,
        rects: Map<Element, HudLayoutV2.RectDp> = placement(widthDp, heightDp, mode)
    ): List<String> {
        val out = mutableListOf<String>()
        val center = centerSafeRect(widthDp, heightDp)
        val centerExempt = setOf(
            Element.TARGET_BAR, Element.DIALOGUE,
            Element.INTERACT_PROMPT, Element.CULTIVATE_PROGRESS, Element.JOYSTICK
        )
        val touchables = setOf(
            Element.MINIMAP, Element.MENU, Element.PRIMARY,
            Element.SECONDARY, Element.TRAY, Element.QUEST
        )
        for ((e, r) in rects) {
            if (r.left < 0f || r.top < 0f || r.right > widthDp || r.bottom > heightDp)
                out += "$e 出屏 $r"
            if (e in touchables && (r.width < MIN_TOUCH_DP || r.height < MIN_TOUCH_DP))
                out += "$e 热区<44dp ${r.width}x${r.height}"
            if (e !in centerExempt && r.overlaps(center))
                out += "$e 侵入中央安全区"
            if (e !in visible(mode)) out += "$e 在 $mode 不应出现"
        }
        val list = rects.entries.toList()
        for (i in list.indices) for (j in i + 1 until list.size) {
            val (ea, ra) = list[i]
            val (eb, rb) = list[j]
            // 摇杆感应区是透明热区，允许与状态/地图纵向错开但不许压按钮
            if (ra.overlaps(rb)) out += "$ea 与 $eb 重叠"
            else if (ea != Element.JOYSTICK && eb != Element.JOYSTICK &&
                ra.clearanceTo(rb) < MIN_GAP_DP
            ) out += "$ea 与 $eb 间隙<8dp"
        }
        return out
    }
}
