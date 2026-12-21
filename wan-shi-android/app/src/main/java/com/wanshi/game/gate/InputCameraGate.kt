package com.wanshi.game.gate

import kotlin.math.*

// 输入/镜头边界门（stage 纯逻辑，未合入主源）
// 治整类：摇杆漂移/死区不径向、松手残留速度、多指抢触、按钮区漏成移动、
// 镜头仰望翻转/贴墙穿模/缩放无界、横竖屏切换状态丢失、NaN 毒化。
// 参数照策划口径：摇杆半径 60px、径向死区 0.12、满偏 1.0；
// 镜头俯仰 [-55°, +65°]（正=仰望）、距离 [2.5m, 9m]、贴墙最小离墙 0.35m；
// 转速上限 240°/s；触摸反馈延迟预算 50ms。
object InputCameraGate {
    const val STICK_RADIUS_PX = 60.0
    const val DEAD_ZONE = 0.12
    const val PITCH_MIN_DEG = -55.0
    const val PITCH_MAX_DEG = 65.0
    const val DIST_MIN_M = 2.5
    const val DIST_MAX_M = 9.0
    const val WALL_CLEARANCE_M = 0.35
    const val TURN_MAX_DEG_PER_SEC = 240.0
    const val TOUCH_LATENCY_BUDGET_MS = 50.0

    enum class Zone { STICK, BUTTON, CAMERA, UI }
    data class Vec(val x: Double, val y: Double) {
        val mag get() = hypot(x, y)
    }

    // 径向死区：死区内归零，死区外重映射到 0..1 并钳满偏，方向不变。
    fun stick(dxPx: Double, dyPx: Double): Vec {
        if (!dxPx.isFinite() || !dyPx.isFinite()) return Vec(0.0, 0.0)
        val raw = hypot(dxPx, dyPx) / STICK_RADIUS_PX
        if (raw <= DEAD_ZONE) return Vec(0.0, 0.0)
        val scaled = ((raw - DEAD_ZONE) / (1.0 - DEAD_ZONE)).coerceIn(0.0, 1.0)
        val ux = dxPx / hypot(dxPx, dyPx); val uy = dyPx / hypot(dxPx, dyPx)
        return Vec(ux * scaled, uy * scaled)
    }

    // 多指归属：每根手指只归一个区；已占用区的新手指拒绝（防抢触/漂移）；
    // BUTTON/UI 区永远不产生移动向量。
    class TouchRouter {
        private val owner = mutableMapOf<Zone, Int>()
        private val fingerZone = mutableMapOf<Int, Zone>()
        fun down(finger: Int, zone: Zone): Boolean {
            if (finger < 0 || fingerZone.containsKey(finger)) return false
            if (owner.containsKey(zone)) return false
            owner[zone] = finger; fingerZone[finger] = zone; return true
        }
        fun up(finger: Int): Zone? {
            val z = fingerZone.remove(finger) ?: return null
            if (owner[z] == finger) owner.remove(z)
            return z
        }
        fun zoneOf(finger: Int): Zone? = fingerZone[finger]
        fun moveVector(finger: Int, dxPx: Double, dyPx: Double): Vec =
            if (fingerZone[finger] == Zone.STICK) stick(dxPx, dyPx) else Vec(0.0, 0.0)
        // 切后台/横竖屏：全部释放，残留速度清零，不带旧状态回来。
        fun releaseAll(): Vec { owner.clear(); fingerZone.clear(); return Vec(0.0, 0.0) }
        val activeCount get() = fingerZone.size
    }

    data class Camera(val yawDeg: Double, val pitchDeg: Double, val distM: Double)

    // 镜头更新：俯仰钳位不翻转、转速限幅防瞬转、距离钳位、贴墙自动拉近不穿模。
    // wallDistM = 镜头射线到墙的距离（无墙传 +Inf）；实际距离不得超过 wall-净空，
    // 也不得小于 0.8m（防贴脸）；NaN 输入整帧拒绝保持原镜头。
    fun camera(cur: Camera, dYawDeg: Double, dPitchDeg: Double, dDistM: Double,
               dtSec: Double, wallDistM: Double): Camera {
        if (!listOf(cur.yawDeg, cur.pitchDeg, cur.distM, dYawDeg, dPitchDeg, dDistM, dtSec)
                .all { it.isFinite() } || dtSec <= 0.0) return cur
        val maxTurn = TURN_MAX_DEG_PER_SEC * dtSec.coerceAtMost(0.1)
        val yaw = cur.yawDeg + dYawDeg.coerceIn(-maxTurn, maxTurn)
        val pitch = (cur.pitchDeg + dPitchDeg.coerceIn(-maxTurn, maxTurn))
            .coerceIn(PITCH_MIN_DEG, PITCH_MAX_DEG)
        var dist = (cur.distM + dDistM).coerceIn(DIST_MIN_M, DIST_MAX_M)
        if (wallDistM.isFinite()) {
            dist = min(dist, max(0.8, wallDistM - WALL_CLEARANCE_M))
        }
        return Camera(yaw, pitch, dist)
    }

    // 验收判定：触摸延迟、漂移残留、穿模帧数任一超标整批打回，具名原因。
    data class Verdict(val pass: Boolean, val reasons: List<String>)
    fun judge(touchLatencyP95Ms: Double, residualSpeedAfterRelease: Double,
              wallClipFrames: Int, nanFrames: Int): Verdict {
        val r = mutableListOf<String>()
        if (!touchLatencyP95Ms.isFinite() || touchLatencyP95Ms > TOUCH_LATENCY_BUDGET_MS)
            r += "触摸延迟p95超${TOUCH_LATENCY_BUDGET_MS}ms"
        if (!residualSpeedAfterRelease.isFinite() || residualSpeedAfterRelease > 0.01)
            r += "松手残留速度未清零"
        if (wallClipFrames < 0 || wallClipFrames > 0) r += "镜头穿模帧>0"
        if (nanFrames < 0 || nanFrames > 0) r += "NaN帧>0"
        return Verdict(r.isEmpty(), r)
    }
}
