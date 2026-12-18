package com.wanshi.game

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * v0.4.1 时间控制 / 赶路快进 / 飞行落地（用户追加：不能落地、不能加速时间）。
 * 数值读策划速度模型：步行 1.17m/s、村→县 12km、飞行巡航按境界。
 */
object TimeFlight {
    /** 时间流速统一固定(2026-12-18用户拍板):只有1档,
     *  现实5分钟=游戏1天,见 WorldClock.GAME_SECONDS_PER_REAL_SECOND。
     *  旧0/2/4/8/16倍速档取消,禁止任何系统私自加速/暂停世界。 */
    val TIME_SCALES = listOf(1)

    data class FastTravel(
        val distanceM: Double,
        val gameSeconds: Double,     // 游戏内耗时
        val realSeconds: Double,     // 时间压缩后现实耗时
        val compression: Double      // 压缩倍率
    )

    /**
     * 赶路快进：自动寻路 + 时间压缩，现实耗时封顶（默认 25 秒），
     * 途中事件（遇袭/奇遇/天气）由调用方打断。12km 步行：
     * 游戏约 2.85 小时，现实封顶 25 秒。
     */
    fun fastTravel(distanceM: Double, speedMs: Double, realCapSec: Double = 25.0): FastTravel {
        val game = distanceM / speedMs.coerceAtLeast(0.1)
        val compression = max(1.0, game / realCapSec)
        return FastTravel(distanceM, game, game / compression, compression)
    }

    /** 驿站马车：官道 6m/s（策划载具档），费用按里程，冷却 1 游戏日。 */
    fun carriage(distanceM: Double): FastTravel = fastTravel(distanceM, 6.0, 15.0)
    fun carriageFeeWen(distanceM: Double): Int = ceil(distanceM / 1000.0 * 30).toInt()
    /** 传送阵：已探索地点，费用灵石档，冷却 1 游戏时辰。 */
    const val TELEPORT_COOLDOWN_GAME_HOURS = 2

    enum class LandVerdict { OK, WATER, BLOCKED, NO_FLY_ZONE }

    /**
     * 落地判定：水面/建筑障碍/禁飞区（宗门/官署上空）不可落；
     * 坠落伤害按触地垂直速度：>6m/s 受伤，>12m/s 重伤，>20m/s 致命（凡人）。
     */
    fun landing(terrain: PathSpeed.Terrain?, blocked: Boolean, noFly: Boolean): LandVerdict = when {
        noFly -> LandVerdict.NO_FLY_ZONE
        blocked -> LandVerdict.BLOCKED
        terrain == PathSpeed.Terrain.SHALLOW -> LandVerdict.WATER
        else -> LandVerdict.OK
    }

    fun fallDamage(descentMs: Double, realmTier: Int): Int {
        // 境界越高体魄越强：每档阈值 +4m/s
        val safe = 6.0 + realmTier * 4.0
        if (descentMs <= safe) return 0
        val over = descentMs - safe
        return min(100, (over * over * 0.9).toInt() + (over * 3).toInt())
    }

    /** 飞行巡航速度（策划 flight 表）：炼气御器12/筑基御剑28/结丹65… */
    fun cruiseMs(realmTier: Int): Double = when (realmTier) {
        0 -> 0.0; 1 -> 12.0; 2 -> 28.0; 3 -> 65.0; 4 -> 140.0
        5 -> 280.0; 6 -> 520.0; 7 -> 950.0; 8 -> 1700.0; else -> 3000.0
    }

    /** 等待/睡觉快进到指定时辰：返回需推进游戏分钟。 */
    fun waitMinutes(nowHour: Int, nowMinute: Int, targetHour: Int): Int {
        val now = nowHour * 60 + nowMinute
        val target = (targetHour % 24) * 60
        return if (target > now) target - now else target + 24 * 60 - now
    }
}
