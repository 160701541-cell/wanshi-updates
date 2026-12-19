package com.wanshi.game.blackboard // 纯 Kotlin，零 Android 依赖，可 JVM 单测

import kotlin.math.hypot

/**
 * 输入施工线3（2026-12-19）：按键漂移/移动瞬移残余根因修复。
 *
 * 现状核查（main 968abce）：
 *  - 已接线：StickInput.radialDeadzone（径向死区0.14+曲线1.35）、
 *    VelocityController（限加速度+dt钳0.05+120Hz子步）、PathSpeed 连续速度。
 *  - 未接线：StickInput.clampOrigin 全仓零调用——手指拖出 1.35R 后原点不跟随，
 *    回拉先走完一截死行程才响应（漂移/不跟手），落指近区边缘底盘半出区。
 *  - 无指针所有权：MainActivity 用 detectDragGestures 单指拖拽，第二指在摇杆区
 *    按下被忽略；主指抬起即 joy 清零，第二指还按着也不接管、必须重新落指
 *    （多指操作时按键突然失灵/停步）。
 *  - 切页残速：移动循环非 LIFE 页签 continue 前不零 velX/velZ 与 joy，
 *    回页签旧速度直接续走（无按键自走=漂移）。
 *  - 位移积分口径：VelocityController.step 已子步积分位移并返回，
 *    MainActivity 却丢弃返回值、用帧末速度 vel*dt 矩形积分，加速段多走。
 *
 * 本文件只补指针所有权与事件守卫纯逻辑；接线见 MainActivity.patch。
 * 不变量：
 *  1) 任一时刻至多一个 owner 指针驱动摇杆；非 owner 事件不改向量。
 *  2) owner 抬起/取消且仍有候选指按下 → 所有权转移，原点=候选指当前位置、
 *     向量归零，绝不沿用旧原点产生跳变向量（防瞬移）。
 *  3) 单事件位置跳变 > MAX_JUMP_RATIO*R（手指瞬移/事件合并异常）→ 重锚原点、
 *     本事件向量归零，下一事件起正常。
 *  4) 时间戳倒退的陈旧事件直接丢弃；非有限坐标丢弃并上报。
 *  5) 狂点（down/up 高频）与长按静止：位移未过死区向量恒零，不累积漂移。
 */
class JoystickPointerTracker(
    private val radiusPx: Float,
    private val zoneWPx: Float,
    private val zoneHPx: Float
) {
    companion object {
        /** 单事件跳变上限（半径倍数）：正常 120Hz 采样手指一帧远小于 3R。 */
        const val MAX_JUMP_RATIO = 3f
        /** 狂点判定窗：down 后此时间内 up 视为点按，不产生移动意图。 */
        const val TAP_MAX_MS = 180L
    }

    /** 当前驱动摇杆的指针 id，-1=无。 */
    var ownerId: Long = -1L; private set
    /** 摇杆原点(px, 摇杆区坐标系)，经 clampOrigin 钳制+跟随。 */
    var origin: BbVec2 = BbVec2(radiusPx, radiusPx); private set
    /** 当前归一化向量（死区+曲线后，模长<=1）。 */
    var vector: BbVec2 = BbVec2(0f, 0f); private set
    val active: Boolean get() = ownerId != -1L

    // 候选指：owner 之外仍按在区内的指针（id -> 当前位置），供所有权转移
    private val candidates = LinkedHashMap<Long, BbVec2>()
    private var lastPos: BbVec2 = BbVec2(0f, 0f)
    private var downAtMs: Long = 0L
    private var lastEventMs: Long = Long.MIN_VALUE

    private fun finite(p: BbVec2): Boolean {
        if (!p.isFiniteVec) { InputDiagnostics.report("tracker non-finite pos"); return false }
        return true
    }

    /** 落指。首指成为 owner 并锚原点；后续指只登记候选，不抢方向。 */
    fun onDown(id: Long, pos: BbVec2, nowMs: Long): BbVec2 {
        if (!finite(pos)) return vector
        if (nowMs < lastEventMs) return vector // 陈旧事件
        lastEventMs = nowMs
        if (ownerId == -1L) {
            ownerId = id; downAtMs = nowMs; lastPos = pos
            origin = StickInput.clampOrigin(pos, pos, zoneWPx, zoneHPx, radiusPx)
            vector = BbVec2(0f, 0f)
        } else if (id != ownerId) {
            candidates[id] = pos
        }
        return vector
    }

    /** 移动。只有 owner 改向量；候选指只更新位置备转移。 */
    fun onMove(id: Long, pos: BbVec2, nowMs: Long): BbVec2 {
        if (!finite(pos)) return vector
        if (nowMs < lastEventMs) return vector
        lastEventMs = nowMs
        if (id != ownerId) {
            if (candidates.containsKey(id)) candidates[id] = pos
            return vector
        }
        val jump = hypot(pos.x - lastPos.x, pos.y - lastPos.y)
        lastPos = pos
        if (jump > MAX_JUMP_RATIO * radiusPx) {
            // 手指瞬移/事件异常：重锚原点，本事件不出力，防一帧满速窜出
            InputDiagnostics.report("tracker jump ${jump}px reanchor")
            origin = StickInput.clampOrigin(pos, pos, zoneWPx, zoneHPx, radiusPx)
            vector = BbVec2(0f, 0f)
            return vector
        }
        // 原点跟随（此前未接线）：拖出 1.35R 原点跟超出量，回拉立即响应
        origin = StickInput.clampOrigin(origin, pos, zoneWPx, zoneHPx, radiusPx)
        val raw = BbVec2((pos.x - origin.x) / radiusPx, (pos.y - origin.y) / radiusPx)
        vector = StickInput.radialDeadzone(raw)
        return vector
    }

    /**
     * 抬起/取消。owner 离场：有候选指则转移（原点=候选当前位置、向量归零，
     * 下一 move 起按新原点算，零跳变）；无候选则全清零。
     * @return 是否为狂点点按（down->up<=180ms 且从未出死区），供上层忽略误触。
     */
    fun onUp(id: Long, nowMs: Long, canceled: Boolean = false): Boolean {
        if (nowMs >= lastEventMs) lastEventMs = nowMs
        candidates.remove(id)
        if (id != ownerId) return false
        val wasTap = !canceled && nowMs - downAtMs <= TAP_MAX_MS && vector.mag == 0f
        val next = candidates.entries.firstOrNull()
        if (next != null) {
            ownerId = next.key; downAtMs = nowMs; lastPos = next.value
            candidates.remove(next.key)
            origin = StickInput.clampOrigin(next.value, next.value, zoneWPx, zoneHPx, radiusPx)
        } else {
            ownerId = -1L
        }
        vector = BbVec2(0f, 0f)
        return wasTap
    }

    /** 切页/弹窗/切后台/死亡：全清，防残速残向量回页签自走。 */
    fun reset() {
        ownerId = -1L; candidates.clear()
        vector = BbVec2(0f, 0f); lastEventMs = Long.MIN_VALUE
    }
}

/**
 * 移动循环残速守卫：非 LIFE 页签/全屏 UI 打开时，速度与摇杆意图必须同帧清零，
 * 而不是 continue 跳过积分把旧 vel 留到回页签。纯判定供 MainActivity 接线与单测。
 */
object MoveLoopGuard {
    fun shouldZeroVelocity(onLifeTab: Boolean, fullScreenUiOpen: Boolean, dead: Boolean): Boolean =
        !onLifeTab || fullScreenUiOpen || dead

    /** 单帧位移上限(m)：满速 3.4*地表上限1.15 * dt钳0.05 ≈ 0.196m，超限即瞬移 bug。 */
    fun maxStepM(dtSec: Float): Float =
        if (!dtSec.isFinite() || dtSec <= 0f) 0f else 3.4f * 1.15f * dtSec.coerceAtMost(0.05f)
}
