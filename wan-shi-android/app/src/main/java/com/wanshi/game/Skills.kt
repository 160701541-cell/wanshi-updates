package com.wanshi.game

import kotlin.math.max

/**
 * P4.3 职业成长与家庭经济（玩家侧）：采集、制作、读书、修炼、经商
 * 五门熟练度。行动积累点数并分级，等级驱动真实收益（采集多收、
 * 读书/修炼积累、制作耗时、买卖议价），不是只显示的数字。
 *
 * 规则保证：
 * - 防刷：同一技能每日前 [FULL_GAIN_PER_DAY] 点全额，之后减半，
 *   当日累计达到 [DAILY_GAIN_CAP] 后不再增长；跨日自动重置。
 * - 先校验后结算：只有行动本身通过门槛并成功结算后才记熟练度，
 *   被拒绝的行动不涨点（调用方在成功分支内调用 [gain]）。
 * - 旧档安全默认：存档无技能字段时按已有识字/药学/修行与出身
 *   推导初始值，不凭空给高等级；损坏值钳制到合法范围。
 * - 家人营生熟练度见 [FamilyMember.proficiency]，由 P1.5 日结算
 *   确定性增长并驱动收入（见 FamilyLife）。
 */
object Skills {
    const val GATHER = "gather"
    const val CRAFT = "craft"
    const val STUDY = "study"
    const val CULTIVATE = "cultivate"
    const val TRADE = "trade"

    val all: List<Pair<String, String>> = listOf(
        GATHER to "采集", CRAFT to "制作", STUDY to "读书",
        CULTIVATE to "修炼", TRADE to "经商"
    )

    const val FULL_GAIN_PER_DAY = 6
    const val DAILY_GAIN_CAP = 12
    const val MAX_POINTS = 100000

    /** Level thresholds: 生疏/入门/熟练/精通/大师. */
    fun level(points: Int): Int = when {
        points < 10 -> 0
        points < 30 -> 1
        points < 70 -> 2
        points < 150 -> 3
        else -> 4
    }

    fun levelName(level: Int): String = when (level) {
        0 -> "生疏"
        1 -> "入门"
        2 -> "熟练"
        3 -> "精通"
        else -> "大师"
    }

    fun levelLabel(points: Int): String = when (level(points)) {
        0 -> "生疏"
        1 -> "入门"
        2 -> "熟练"
        3 -> "精通"
        else -> "大师"
    }

    fun label(skill: String): String =
        all.firstOrNull { it.first == skill }?.second ?: skill

    fun points(state: GameState, skill: String): Int =
        (state.skills[skill] ?: 0).coerceIn(0, MAX_POINTS)

    fun levelOf(state: GameState, skill: String): Int = level(points(state, skill))

    /**
     * Seed skills for a new life or an old save without the field.
     * Derived from attributes the player already earned plus origin
     * upbringing, capped well below 熟练 so migration grants no mastery.
     */
    fun ensure(state: GameState) {
        if (state.skills.isNotEmpty()) {
            // Clamp corrupt values in place; never drop earned progress.
            state.skills.keys.toList().forEach { key ->
                if (all.none { it.first == key }) state.skills.remove(key)
                else state.skills[key] = points(state, key)
            }
            return
        }
        val originBonus = when (state.background) {
            "农户人家" -> mapOf(GATHER to 10)
            "行商之家" -> mapOf(TRADE to 15)
            "读书人家" -> mapOf(STUDY to 15)
            "猎户之家" -> mapOf(GATHER to 12)
            "落魄修士旁支" -> mapOf(CULTIVATE to 15, CRAFT to 5)
            else -> emptyMap()
        }
        val derived = mapOf(
            GATHER to (state.herbalism / 2).coerceAtMost(20),
            CRAFT to 0,
            STUDY to (state.literacy / 2).coerceAtMost(20),
            CULTIVATE to (state.cultivation / 2).coerceAtMost(20),
            TRADE to 0
        )
        all.forEach { (skill, _) ->
            state.skills[skill] =
                ((derived[skill] ?: 0) + (originBonus[skill] ?: 0)).coerceAtMost(25)
        }
    }

    data class GainResult(val gained: Int, val leveledUp: Boolean, val newLevel: Int)

    /**
     * Record proficiency from one successfully settled action.
     * Daily diminishing returns: full rate, then half, then nothing.
     */
    fun gain(state: GameState, skill: String, base: Int): GainResult {
        ensure(state)
        val today = Relationships.absoluteDay(state)
        if (state.skillGainDay[skill] != today) {
            state.skillGainDay[skill] = today
            state.skillGainToday[skill] = 0
        }
        val already = (state.skillGainToday[skill] ?: 0).coerceAtLeast(0)
        val effective = when {
            base <= 0 || already >= DAILY_GAIN_CAP -> 0
            already < FULL_GAIN_PER_DAY -> base
            else -> max(1, (base + 1) / 2)
        // 熟练日限下钳(1655):脏档skillGainToday>日限时上限差为负,
        // 0.coerceAtMost(负差)变负effective反扣熟练度至负;下钳0。
        }.coerceAtMost(DAILY_GAIN_CAP - already).coerceAtLeast(0)
        val before = points(state, skill)
        val after = (before + effective).coerceAtMost(MAX_POINTS)
        state.skills[skill] = after
        state.skillGainToday[skill] = already + effective
        return GainResult(after - before, level(after) > level(before), level(after))
    }

    /** Feedback suffix for an action message; empty when nothing gained. */
    fun gainText(state: GameState, skill: String, base: Int): String {
        val result = gain(state, skill, base)
        if (result.gained <= 0) return ""
        val levelText = if (result.leveledUp)
            "，" + label(skill) + "晋入" + levelLabel(points(state, skill)) else ""
        return "（" + label(skill) + "熟练度+" + result.gained + levelText + "）"
    }

    // ---- level-driven effects (single source for engine and tests) ----

    /** Extra units a 熟练+ gatherer brings home; 0 while still learning. */
    fun gatherBonus(state: GameState): Int = when (levelOf(state, GATHER)) {
        0, 1 -> 0
        2 -> 1
        else -> 2
    }

    /** Extra literacy a 熟练+ reader absorbs per study session. */
    fun studyBonus(state: GameState): Int = if (levelOf(state, STUDY) >= 2) 1 else 0

    /** Extra cultivation a 精通+ cultivator settles per session. */
    fun cultivateBonus(state: GameState): Int = if (levelOf(state, CULTIVATE) >= 3) 1 else 0

    /** Crafting minutes after proficiency: 5% faster per level, min 60%. */
    fun craftMinutes(state: GameState, baseMinutes: Int): Int =
        max(30, baseMinutes * (100 - 5 * levelOf(state, CRAFT)) / 100)

    /**
     * Bargaining: a keener trader buys up to 4% cheaper and sells up to
     * 8% dearer. Prices stay >= 1 and inside the P0.4 clamp because the
     * caller starts from the already-clamped market price; silver and
     * merchant wealth still move by exactly matching amounts.
     */
    fun buyUnitPrice(state: GameState, marketPrice: Int): Int =
        PriceGuard.scalePercent(marketPrice, 100 - levelOf(state, TRADE))

    fun sellUnitPrice(state: GameState, marketPrice: Int): Int =
        PriceGuard.scalePercent(marketPrice, 60 + 2 * levelOf(state, TRADE))

    /** One-line summary for the life page. */
    fun summary(state: GameState): String {
        ensure(state)
        return all.joinToString(" · ") { (skill, name) ->
            name + levelLabel(points(state, skill)) + "(" + points(state, skill) + ")"
        }
    }

    // ---- family proficiency (P4.3 family economy) ----------------------

    /**
     * Starting 营生熟练度 for a relative, derived from age and trade.
     * A lifetime at one trade shows; children are still learning.
     */
    fun familyDefaultProficiency(member: FamilyMember): Int {
        if (!member.alive) return 0
        val tradeBonus = when {
            member.occupation.contains("行商") || member.occupation.contains("掌柜") -> 20
            member.occupation.contains("猎户") || member.occupation.contains("塾师") -> 15
            member.occupation.contains("农户") || member.occupation.contains("老农") -> 10
            else -> 5
        }
        val agePoints = if (member.age <= 14) member.age / 2
            else ((member.age - 14) * 3).coerceAtMost(90)
        return (agePoints + tradeBonus).coerceIn(0, 150)
    }

    /** Daily income bonus from family proficiency: +1 per level above 入门. */
    fun familyIncomeBonus(member: FamilyMember): Int =
        max(0, level(member.proficiency.coerceAtLeast(0)) - 1)

    /**
     * One day of family proficiency growth, settled inside P1.5 daily
     * settlement (exactly once per absolute day). Prime-age, healthy
     * relatives learn fastest; the old and the unwell plateau.
     * Deterministic in (member, absoluteDay): no RNG state to drift.
     */
    fun familyDailyGrowth(member: FamilyMember, absoluteDay: Long): Int {
        if (!member.alive || member.age <= 10) return 0
        if (member.health in 0..29) return 0
        val cadence = when {
            member.age >= 65 -> 7L
            member.age <= 14 -> 3L
            member.health < 50 -> 4L
            else -> 2L
        }
        val phase = (member.id.hashCode().toLong() and 0x7fffffff) % cadence
        return if ((absoluteDay + phase) % cadence == 0L) 1 else 0
    }
}
