package com.wanshi.game.ui

/**
 * 紧急整改C(触摸误触)收口: 场景手势判定纯逻辑, 从 IsoScene 状态机抽出以便单测。
 *
 * 触摸分区三道防线:
 * 1. MainActivity.consumeHudTouches 屏障挂在每个 HUD 容器(顶部状态栏/左上舆图行/
 *    右侧竖排/展开面板/菜单面板/摇杆/右下按钮组/结果浮签)上, Main pass 消费全部事件;
 * 2. IsoScene 单手势状态机看到任一指 isConsumed 即整段手势归 HUD, 不平移不点地;
 * 3. 本文件 HUD 排除区兜底: 落点或抬手点落在 HUD 区内一律不算场景 tap
 *    (屏障万一漏挂/安全区 insets 使 HUD 偏移时仍挡住)。
 *
 * tap 还须: 单指、位移<=touchSlop、时长<=500ms、正常抬手(系统 CANCEL 不算)、
 * 未被 HUD 消费、抬手点在画布内。拖动/捏合/长按/多指松手绝不触发点地/点人。
 */
object TouchZones {

    /** tap 最长时长(ms): 超过视为长按, 不点地。 */
    const val TAP_MAX_MS = 500L

    /**
     * HUD 排除区(与 MainActivity 横屏 HUD 布局对齐, 单位 px, dpPx=density)。
     * 仅主场景(有寻路/相机回调)启用, 嵌入式小场景(地图/战斗页)不查。
     */
    fun inHudExclusionZone(x: Float, y: Float, w: Float, h: Float, dpPx: Float): Boolean {
        // GPT审查整改: 排除区与 HUDLayout/InputController 同源, 右半屏其余全是镜头区。
        val zone = InputController.zoneAt(x / dpPx, y / dpPx, w / dpPx, h / dpPx)
        return zone != InputController.Zone.CAMERA && zone != InputController.Zone.SCENE_TAP
    }

    /** 一段手势是否算场景 tap(点地寻路/点人交谈)。任一条件不满足即否。 */
    fun isSceneTap(
        hudTouched: Boolean, // 任一指事件已被 HUD 屏障消费
        dragging: Boolean, // 已判定拖动/缩放(超 slop 或多指)
        maxPointers: Int, // 全程最大同时触点数
        maxDisplacementPx: Float, // 单指最大位移
        touchSlopPx: Float,
        durationMs: Long, // down->up 时长
        upCanceled: Boolean, // 系统 ACTION_CANCEL(来电/手势导航接管)不是抬手
        upConsumed: Boolean,
        downInHudZone: Boolean,
        upInHudZone: Boolean,
        upInBounds: Boolean
    ): Boolean =
        !hudTouched && !dragging && maxPointers == 1 &&
            maxDisplacementPx <= touchSlopPx &&
            durationMs in 0L..TAP_MAX_MS &&
            !upCanceled && !upConsumed &&
            !downInHudZone && !upInHudZone && upInBounds
}
