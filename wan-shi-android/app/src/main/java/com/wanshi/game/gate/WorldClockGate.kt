package com.wanshi.game.gate
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.max

/** 双轨制世界时钟门: 世界时钟实时推进(现实5min=游戏1天), 个人进度不被时钟卡住.
 *  纯逻辑 stage, 未接 WorldEngine 调用方. */
object WorldClockGate {
    const val REAL_SEC_PER_GAME_DAY = 300.0          // 现实5分钟=游戏1天
    const val GAME_DAY_SEC = 86400.0
    const val MAX_TICK_REAL_SEC = 60.0               // 单帧真实dt钳制, 切后台回来不跳天
    const val OFFLINE_CAP_GAME_DAYS = 30.0           // 离线结算封顶30游戏日, 防一觉老死
    const val SECLUSION_MAX_GAME_DAYS = 3650.0       // 单次闭关上限10年
    const val MIN_AGE_YEARS = 0.0

    enum class Mode { SINGLE_OFFLINE, ONLINE_SHARED }
    enum class Reject { NAN_INPUT, NEGATIVE_DT, BAD_STATE, ONLINE_LOCAL_ADVANCE, SECLUSION_TOO_LONG, DEAD, BAD_RATE }
    sealed class R<out T> { data class Ok<T>(val v:T):R<T>(); data class No(val why:Reject):R<Nothing>() }

    data class Clock(val gameDay: Double, val mode: Mode)   // gameDay 为绝对游戏日(小数=时辰)
    data class Person(val ageYears: Double, val lifespanYears: Double, val alive: Boolean = true)

    fun hourOfDay(c: Clock): Double {
        val frac = c.gameDay - floor(c.gameDay); return frac * 24.0
    }
    fun dayIndex(c: Clock): Long = floor(c.gameDay).toLong()
    fun season(c: Clock): Int { // 0春1夏2秋3冬, 90日一季
        val d = ((dayIndex(c) % 360) + 360) % 360; return (d / 90).toInt()
    }

    /** 世界时钟推进: 仅单机本地可推; 联机共享时钟本地禁推(防改表刷寿元/季节). */
    fun tick(c: Clock, realDtSec: Double): R<Clock> {
        if (realDtSec.isNaN() || c.gameDay.isNaN()) return R.No(Reject.NAN_INPUT)
        if (realDtSec < 0) return R.No(Reject.NEGATIVE_DT)
        if (c.mode == Mode.ONLINE_SHARED) return R.No(Reject.ONLINE_LOCAL_ADVANCE)
        val dt = min(realDtSec, MAX_TICK_REAL_SEC)
        return R.Ok(c.copy(gameDay = c.gameDay + dt / REAL_SEC_PER_GAME_DAY))
    }

    /** 离线结算: 按真实离线秒折算但封顶, 返回(新时钟, 实际结算游戏日, 是否被封顶). */
    fun offlineSettle(c: Clock, offlineRealSec: Double): R<Triple<Clock, Double, Boolean>> {
        if (offlineRealSec.isNaN() || c.gameDay.isNaN()) return R.No(Reject.NAN_INPUT)
        if (offlineRealSec < 0) return R.No(Reject.NEGATIVE_DT)
        if (c.mode == Mode.ONLINE_SHARED) return R.No(Reject.ONLINE_LOCAL_ADVANCE)
        val raw = offlineRealSec / REAL_SEC_PER_GAME_DAY
        val capped = raw > OFFLINE_CAP_GAME_DAYS
        val days = min(raw, OFFLINE_CAP_GAME_DAYS)
        return R.Ok(Triple(c.copy(gameDay = c.gameDay + days), days, capped))
    }

    /** 个人进度轨: 修炼/读书/营生直接给进度, 不要求世界时钟先走到某日.
     *  ratePerGameDay<=0 或 NaN 具名拒绝; 死者无进度. 返回新进度(封顶 cap). */
    fun personalProgress(current: Double, cap: Double, gameDaysSpent: Double, ratePerGameDay: Double, alive: Boolean): R<Double> {
        if (current.isNaN() || cap.isNaN() || gameDaysSpent.isNaN() || ratePerGameDay.isNaN()) return R.No(Reject.NAN_INPUT)
        if (!alive) return R.No(Reject.DEAD)
        if (gameDaysSpent < 0) return R.No(Reject.NEGATIVE_DT)
        if (ratePerGameDay <= 0 || cap <= 0) return R.No(Reject.BAD_RATE)
        if (current < 0) return R.No(Reject.BAD_STATE)
        return R.Ok(min(cap, current + gameDaysSpent * ratePerGameDay))
    }

    /** 闭关快进: 个人与世界同进, 年龄同步增长; 超上限/死者拒绝; 寿元耗尽在闭关中老死(alive=false, 年龄钳寿元). */
    fun seclusion(c: Clock, p: Person, gameDays: Double): R<Pair<Clock, Person>> {
        if (gameDays.isNaN() || c.gameDay.isNaN() || p.ageYears.isNaN() || p.lifespanYears.isNaN()) return R.No(Reject.NAN_INPUT)
        if (!p.alive) return R.No(Reject.DEAD)
        if (gameDays < 0) return R.No(Reject.NEGATIVE_DT)
        if (gameDays > SECLUSION_MAX_GAME_DAYS) return R.No(Reject.SECLUSION_TOO_LONG)
        if (p.lifespanYears <= 0 || p.ageYears < MIN_AGE_YEARS) return R.No(Reject.BAD_STATE)
        if (c.mode == Mode.ONLINE_SHARED) return R.No(Reject.ONLINE_LOCAL_ADVANCE) // 联机闭关走服务器结算, 本地不跳表
        val years = gameDays / 360.0
        val newAge = p.ageYears + years
        val died = newAge >= p.lifespanYears
        val np = if (died) p.copy(ageYears = p.lifespanYears, alive = false) else p.copy(ageYears = newAge)
        // 老死时世界只推进到寿终那一刻, 不整段跳完
        val advDays = if (died) max(0.0, (p.lifespanYears - p.ageYears) * 360.0) else gameDays
        return R.Ok(c.copy(gameDay = c.gameDay + advDays) to np)
    }

    /** 寿元剩余年: 死者0, 不为负. */
    fun remainingYears(p: Person): Double = if (!p.alive) 0.0 else max(0.0, p.lifespanYears - p.ageYears)
}
