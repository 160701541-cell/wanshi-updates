package com.wanshi.game.gate

import kotlin.math.floor
import kotlin.math.min

/**
 * 修炼门（stage，未合入主源）：原位修炼、地点合常理、动作/特效必备、
 * 神识预警、打断结算、每境12层突破。玩家与NPC同门（isPlayer不读）。
 */
object CultivationActionGate {
    enum class Place { STREET, MARKET, BATTLEFIELD, HOME, INN_ROOM, WILD_QUIET, SECT_HALL, CAVE }
    enum class Mode { BREATH, CULTIVATE, CLOSED, BREAKTHROUGH }
    enum class Root { NONE, LOW, MID, HIGH, TOP }

    data class Soul(
        val id: String, val isPlayer: Boolean = false, val alive: Boolean = true,
        val realmTier: Int = 0, val layer: Int = 1, val progress: Double = 0.0,
        val hpPct: Double = 100.0, val stamina: Double = 100.0, val hunger: Double = 100.0,
        val root: Root = Root.MID, val inCombat: Boolean = false,
        val karmaBlocked: Boolean = false, val lastStartTickSec: Long = -1000L
    )

    sealed class Result {
        data class Ok(
            val gain: Double, val newProgress: Double, val newLayer: Int, val newRealm: Int,
            val hpPct: Double, val stamina: Double, val hunger: Double,
            val requiredAction: String, val vfxIntensity: Double,
            val senseRadiusM: Double, val note: String
        ) : Result()
        data class Reject(val reason: String) : Result()
    }

    const val LAYER_FULL = 1000.0
    const val LAYERS_PER_REALM = 12
    const val START_COOLDOWN_SEC = 10L

    fun placeFactor(p: Place): Double = when (p) {
        Place.CAVE -> 1.5; Place.SECT_HALL -> 1.3; Place.HOME -> 1.0
        Place.INN_ROOM -> 0.9; Place.WILD_QUIET -> 0.8
        Place.STREET, Place.MARKET, Place.BATTLEFIELD -> 0.5
    }
    fun rootFactor(r: Root): Double = when (r) {
        Root.NONE -> 0.0; Root.LOW -> 0.6; Root.MID -> 1.0; Root.HIGH -> 1.4; Root.TOP -> 2.0
    }
    fun senseRadiusM(realmTier: Int): Double = 20.0 + realmTier.coerceAtLeast(0) * 15.0

    /** 每游戏小时进度：基础10 × 地点 × 灵气/100 × 灵根。 */
    fun gainPerHour(s: Soul, place: Place, spiritDensity: Double): Double =
        10.0 * placeFactor(place) * (spiritDensity / 100.0) * rootFactor(s.root)

    fun startCheck(
        s: Soul, place: Place, mode: Mode, hours: Double, spiritDensity: Double,
        hasAction: Boolean, hasVfx: Boolean, nowTickSec: Long
    ): String? {
        if (!s.alive) return "死者不可修炼"
        if (s.inCombat) return "战斗中不可修炼"
        if (s.realmTier < 0 || s.layer !in 1..LAYERS_PER_REALM) return "境界/层数非法"
        if (!hours.isFinite() || hours <= 0.0) return "时长非法"
        if (!spiritDensity.isFinite() || spiritDensity < 0.0 || spiritDensity > 200.0) return "灵气浓度非法(0..200)"
        if (!s.progress.isFinite() || s.progress < 0.0 || s.progress > LAYER_FULL) return "进度非法"
        if (s.hpPct <= 10.0) return "重伤不可修炼"
        if (nowTickSec - s.lastStartTickSec < START_COOLDOWN_SEC) return "连点冷却中"
        if (!hasAction) return "无修炼动作拒绝(禁站桩修炼)"
        if (mode != Mode.BREATH && !hasVfx) return "无引气特效拒绝"
        if (mode != Mode.BREATH && s.root == Root.NONE) return "无灵根不可修仙(可走武道)"
        val publicPlace = place == Place.STREET || place == Place.MARKET || place == Place.BATTLEFIELD
        if (publicPlace && mode != Mode.BREATH) return "大街/市集/战场不可正式修炼,只可调息"
        when (mode) {
            Mode.BREATH -> if (hours > 2.0) return "调息上限2小时"
            Mode.CULTIVATE -> if (hours < 0.5 || hours > 24.0) return "修炼时长须0.5..24小时"
            Mode.CLOSED -> {
                if (hours < 24.0 || hours > 3650.0 * 24.0) return "闭关须1..3650日"
                if (place != Place.CAVE && place != Place.SECT_HALL && place != Place.HOME)
                    return "闭关须洞府/宗门/家中"
            }
            Mode.BREAKTHROUGH -> {
                if (s.progress < LAYER_FULL) return "未满层不可突破"
                if (s.karmaBlocked) return "业障绝慧不可突破(须灵宝抵消)"
                if (hours < 1.0 || hours > 72.0) return "突破须1..72小时"
            }
        }
        // 体力/饱腹：修炼每小时体力-2饱腹-1.5，闭关辟谷减半；不足则拒绝整段(防负数)
        val drain = if (mode == Mode.CLOSED) 0.5 else 1.0
        if (mode != Mode.BREATH && s.stamina < hours * 2.0 * drain) return "体力不足以完成整段"
        if (mode != Mode.BREATH && s.hunger < hours * 1.5 * drain) return "饱腹不足以完成整段"
        return null
    }

    /**
     * 结算一段修炼。interrupt: 0无打断 1预警后主动收功(保留80%) 2受击强断(保留50%),
     * 突破受击强断反噬气血-20且进度腰斩。roll 仅突破用(0..100确定性注入,禁内部随机)。
     */
    fun settle(
        s: Soul, place: Place, mode: Mode, hours: Double, spiritDensity: Double,
        hasAction: Boolean = true, hasVfx: Boolean = true, nowTickSec: Long = 100000L,
        interrupt: Int = 0, pillBonusPct: Double = 0.0, roll: Double = 0.0
    ): Result {
        startCheck(s, place, mode, hours, spiritDensity, hasAction, hasVfx, nowTickSec)
            ?.let { return Result.Reject(it) }
        if (interrupt !in 0..2) return Result.Reject("打断类型非法")
        if (!roll.isFinite() || roll < 0.0 || roll > 100.0) return Result.Reject("roll非法")
        if (!pillBonusPct.isFinite() || pillBonusPct < 0.0 || pillBonusPct > 30.0) return Result.Reject("丹药加成非法(0..30)")

        val drain = if (mode == Mode.CLOSED) 0.5 else 1.0
        val stamina = (s.stamina - if (mode == Mode.BREATH) -hours * 10.0 else hours * 2.0 * drain).coerceIn(0.0, 100.0)
        val hunger = (s.hunger - if (mode == Mode.BREATH) 0.0 else hours * 1.5 * drain).coerceIn(0.0, 100.0)
        val action = if (mode == Mode.BREATH) "SIT_BREATH" else "SIT_CULTIVATE"
        val vfx = min(1.0, gainPerHour(s, place, spiritDensity) / 30.0)

        if (mode == Mode.BREAKTHROUGH) {
            if (interrupt == 2) return Result.Ok(0.0, LAYER_FULL / 2, s.layer, s.realmTier,
                (s.hpPct - 20.0).coerceAtLeast(1.0), stamina, hunger, action, vfx,
                senseRadiusM(s.realmTier), "突破受击反噬")
            if (interrupt == 1) return Result.Ok(0.0, LAYER_FULL, s.layer, s.realmTier,
                s.hpPct, stamina, hunger, action, vfx, senseRadiusM(s.realmTier), "预警收功,满层保留可再冲")
            val rate = (70.0 - s.realmTier * 5.0 + pillBonusPct).coerceIn(5.0, 95.0)
            return if (roll < rate) {
                val (realm, layer) = if (s.layer == LAYERS_PER_REALM) (s.realmTier + 1) to 1 else s.realmTier to (s.layer + 1)
                Result.Ok(0.0, 0.0, layer, realm, s.hpPct, stamina, hunger, action, 1.0,
                    senseRadiusM(realm), "突破成功率${floor(rate).toInt()}%")
            } else Result.Ok(0.0, 700.0, s.layer, s.realmTier,
                (s.hpPct - 10.0).coerceAtLeast(1.0), stamina, hunger, action, vfx,
                senseRadiusM(s.realmTier), "突破失败进度回落700")
        }

        var gain = gainPerHour(s, place, spiritDensity) * hours
        if (mode == Mode.BREATH) gain *= 0.2
        gain *= when (interrupt) { 1 -> 0.8; 2 -> 0.5; else -> 1.0 }
        val capped = min(gain, LAYER_FULL - s.progress) // 满层截断,溢出不带入下一层
        val hp = if (interrupt == 2) (s.hpPct - 5.0).coerceAtLeast(1.0) else s.hpPct
        return Result.Ok(capped, s.progress + capped, s.layer, s.realmTier, hp, stamina, hunger,
            action, vfx, senseRadiusM(s.realmTier),
            if (s.progress + capped >= LAYER_FULL) "已满层可突破" else "修炼结算")
    }
}
