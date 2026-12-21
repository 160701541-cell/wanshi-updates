package com.wanshi.game.gate

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 因果业障门（stage，未接调用方）。
 * 用户拍板（2026-12-18/19）：滥杀无辜积因果业障、到顶绝慧无法突破，
 * 须天地灵宝抵消；杀人夺宝不算滥杀。玩家与 NPC 规则对称。
 * 本门只做确定性结算：动机/谁先动手由战斗与事件层判定后传入，
 * 门内不掷骰、不读 isPlayer，存档回放与单测可复现。
 * 业障 karma 0..1000；境界档 realmTier: 0凡人 1炼气 2筑基 3金丹 4元婴 5化神+。
 */
object KarmaGate {

    enum class KillKind {
        INNOCENT,        // 滥杀无辜（对方未攻击、非仇敌、非夺宝冲突）
        SELF_DEFENSE,    // 对方先动手，自卫反杀
        ROBBERY_FIGHT,   // 杀人夺宝/夺宝冲突中杀人——不算滥杀
        REVENGE,         // 血仇复仇（对方有杀亲/灭门之仇在册）
        EXECUTION,       // 官府/宗门依法处决在册罪人
        ACCIDENT,        // 误杀（斗法波及、失手）
        ORDERED          // 主使他人杀无辜（主使同罪，八成计）
    }

    enum class Tier { CLEAR, LIGHT, HEAVY, CRITICAL, SEALED } // 清净/轻障/重障/临绝慧/绝慧

    data class Soul(
        val id: String,
        val karma: Int = 0,
        val realmTier: Int = 0,
        val innocentKillsToday: Int = 0,  // 当日滥杀计数，连杀递增用
        val lastKillDay: Int = -1,
        val meritToday: Int = 0,          // 当日行善抵消量，封顶防刷
        val lastMeritDay: Int = -1,
        val alive: Boolean = true,
        val isPlayer: Boolean = false     // 仅登记，结算不读——对称铁律
    )

    sealed class Result {
        data class Ok(val soul: Soul, val note: String, val delta: Int = 0) : Result()
        data class Reject(val reason: String) : Result()
    }

    // 参数表（照单施工数值）
    const val KARMA_MAX = 1000
    const val TIER_LIGHT = 100        // >=100 轻障：突破成功率 -10%
    const val TIER_HEAVY = 300        // >=300 重障：-30%，心魔事件可触发
    const val TIER_CRITICAL = 600     // >=600 临绝慧：-60%
    const val TIER_SEALED = 1000      // =1000 绝慧：突破绝对拒绝，丹药无效
    const val BASE_INNOCENT = 50      // 滥杀同境无辜基础业障
    const val BASE_ACCIDENT = 10      // 误杀不为零，但远轻于滥杀
    const val ORDERED_RATIO = 0.8     // 主使同罪八成
    const val MERIT_DAILY_CAP = 20    // 行善每日最多抵 20，防刷洗白
    const val TREASURE_OFFSET = 300   // 一件天地灵宝抵 300
    const val REPENT_PER_DAY = 1      // 闭关忏悔每日 -1，慢洗

    fun tierOf(karma: Int): Tier = when {
        karma >= TIER_SEALED -> Tier.SEALED
        karma >= TIER_CRITICAL -> Tier.CRITICAL
        karma >= TIER_HEAVY -> Tier.HEAVY
        karma >= TIER_LIGHT -> Tier.LIGHT
        else -> Tier.CLEAR
    }

    /** 突破成功率修正（百分点）；绝慧返回 null 表示绝对不可突破。 */
    fun breakthroughModifier(karma: Int): Int? = when (tierOf(karma)) {
        Tier.CLEAR -> 0
        Tier.LIGHT -> -10
        Tier.HEAVY -> -30
        Tier.CRITICAL -> -60
        Tier.SEALED -> null
    }

    /**
     * 杀人结算。victimRealmTier 决定以大欺小加成：
     * 杀低于自己境界者每低一档 +50%（屠凡最重），杀高境无辜不减（仍是滥杀）。
     * 连杀递增：当日第 n 次滥杀乘 (1 + 0.5*(n-1))，天道注视。
     */
    fun kill(s: Soul, kind: KillKind, victimRealmTier: Int, today: Int): Result {
        if (!s.alive) return Result.Reject("已身死道消，不再积业")
        if (victimRealmTier < 0) return Result.Reject("受害者境界档非法")
        val base = when (kind) {
            KillKind.SELF_DEFENSE -> return Result.Ok(s, "自卫反杀，不积业障", 0)
            KillKind.ROBBERY_FIGHT -> return Result.Ok(s, "夺宝冲突杀人，不算滥杀", 0)
            KillKind.REVENGE -> return Result.Ok(s, "血仇得报，因果相抵", 0)
            KillKind.EXECUTION -> return Result.Ok(s, "依法处决罪人，不积业障", 0)
            KillKind.ACCIDENT -> BASE_ACCIDENT
            KillKind.INNOCENT -> BASE_INNOCENT
            KillKind.ORDERED -> (BASE_INNOCENT * ORDERED_RATIO).roundToInt()
        }
        val bullying = max(0, s.realmTier - victimRealmTier)
        val withBullying = base * (1.0 + 0.5 * bullying)
        val killsToday = if (s.lastKillDay == today) s.innocentKillsToday else 0
        val isInnocentKind = kind == KillKind.INNOCENT || kind == KillKind.ORDERED
        val streak = if (isInnocentKind) 1.0 + 0.5 * killsToday else 1.0
        val delta = (withBullying * streak).roundToInt()
        val newKarma = min(KARMA_MAX, s.karma + delta)
        val capped = newKarma - s.karma
        val note = if (newKarma >= TIER_SEALED) "业障到顶，绝慧封路，非天地灵宝不可解"
                   else "业障 +$capped，现 $newKarma（${tierOf(newKarma)}）"
        return Result.Ok(
            s.copy(
                karma = newKarma,
                innocentKillsToday = if (isInnocentKind) killsToday + 1 else killsToday,
                lastKillDay = if (isInnocentKind) today else s.lastKillDay
            ), note, capped
        )
    }

    /** 行善抵消：救人/施舍/护村等由事件层折算 merit 传入，每日封顶，超额作废明说。 */
    fun merit(s: Soul, merit: Int, today: Int): Result {
        if (!s.alive) return Result.Reject("已身死道消")
        if (merit <= 0) return Result.Reject("功德须为正")
        if (s.karma == 0) return Result.Ok(s, "本无业障，功德另记福报", 0)
        val usedToday = if (s.lastMeritDay == today) s.meritToday else 0
        val room = MERIT_DAILY_CAP - usedToday
        if (room <= 0) return Result.Reject("今日行善抵消已封顶 ${MERIT_DAILY_CAP}，明日再来")
        val applied = min(min(merit, room), s.karma)
        val note = if (applied < merit) "功德抵业障 $applied（日封顶截断，超额作废）"
                   else "功德抵业障 $applied"
        return Result.Ok(
            s.copy(karma = s.karma - applied, meritToday = usedToday + applied, lastMeritDay = today),
            note, -applied
        )
    }

    /** 天地灵宝抵消：真灵宝一件抵 300；赝品/普通丹药拒绝且不消耗（消耗由物品层在 Ok 后执行）。 */
    fun treasure(s: Soul, isHeavenTreasure: Boolean): Result {
        if (!s.alive) return Result.Reject("已身死道消")
        if (!isHeavenTreasure) return Result.Reject("非天地灵宝，抵不了因果业障")
        if (s.karma == 0) return Result.Reject("本无业障，勿浪费灵宝")
        val applied = min(TREASURE_OFFSET, s.karma)
        val newKarma = s.karma - applied
        val note = if (s.karma >= TIER_SEALED && newKarma < TIER_SEALED)
            "灵宝抵业障 $applied，绝慧解封，现 $newKarma（${tierOf(newKarma)}）"
        else "灵宝抵业障 $applied，现 $newKarma（${tierOf(newKarma)}）"
        return Result.Ok(s.copy(karma = newKarma), note, -applied)
    }

    /** 闭关忏悔：每日 -1，绝慧状态下忏悔无效（必须灵宝先解封），防慢洗绕过绝慧。 */
    fun repent(s: Soul, days: Int): Result {
        if (!s.alive) return Result.Reject("已身死道消")
        if (days <= 0) return Result.Reject("忏悔天数须为正")
        if (s.karma >= TIER_SEALED) return Result.Reject("绝慧封路，忏悔无用，须天地灵宝先解封")
        if (s.karma == 0) return Result.Ok(s, "本无业障", 0)
        val applied = min(days * REPENT_PER_DAY, s.karma)
        return Result.Ok(s.copy(karma = s.karma - applied), "闭关忏悔 $days 日，业障 -$applied", -applied)
    }

    /** 突破前置门：绝慧绝对拒绝（丹药/阵法加成一律不看）；其余返回成功率修正百分点。 */
    fun breakthroughGate(s: Soul): Result {
        if (!s.alive) return Result.Reject("已身死道消")
        val mod = breakthroughModifier(s.karma)
            ?: return Result.Reject("业障到顶绝慧，无法突破，须天地灵宝抵消")
        return Result.Ok(s, "可尝试突破，业障修正 ${mod} 个百分点（${tierOf(s.karma)}）", mod)
    }
}
