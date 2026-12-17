package com.wanshi.game

import kotlin.random.Random

/**
 * P1.5 亲属生活推进：家人按 P1.2 日程在不同地点活动，时间推进跨过
 * 午夜时（P0.3 日结算）更新其工作收入、疲劳与健康/经济简表。
 *
 * 规则保证：
 * - 确定性：每位成员每日的收入/健康漂移只由成员 ID 与绝对天数
 *   决定，同种子同天数结果一致，与推进如何拆分无关。
 * - 每日只结算一次：[FamilyMember.lastSettledDay] 持久化，重复
 *   调用或读档后重进同一天不会重复结算。
 * - 离线/多日上限：单次时间推进至多结算 [MAX_SETTLE_DAYS] 天亲属
 *   生活，超出的日子只标记跳过，避免一次睡几十天把家计刷爆；
 *   被跳过的日子不会在之后补结算。
 * - 重要事件克制写入纪事：健康跌破欠安线、家计见底或转宽裕、
 *   每周一封家书（欠家人钱时顺带提醒），不刷屏。
 * - 与 P1.3 衔接：昨日照料让今日健康恢复、疲劳减轻；昨日帮工
 *   减轻今日疲劳；欠家人钱且其家计拮据时，每周结算怨恨微增。
 */
object FamilyLife {
    const val MAX_SETTLE_DAYS = 30

    /** Base daily income by occupation before deterministic variation. */
    fun baseIncome(member: FamilyMember): Int = when {
        !member.alive -> 0
        member.age <= 14 -> 1
        member.occupation.contains("行商") || member.occupation.contains("掌柜") -> 6
        member.occupation.contains("商人") -> 4
        member.occupation.contains("猎户") -> 4
        member.occupation.contains("塾师") -> 3
        member.occupation.contains("农户") || member.occupation.contains("老农") -> 3
        member.occupation.contains("伙计") -> 3
        member.occupation.contains("抄书") || member.occupation.contains("绣娘") ||
            member.occupation.contains("浆洗") -> 2
        member.occupation.contains("祠堂") -> 1
        else -> 2
    }

    private fun workLoad(member: FamilyMember): Int = when {
        member.age <= 14 -> 8
        member.age >= 65 -> 6
        member.occupation.contains("农户") || member.occupation.contains("老农") ||
            member.occupation.contains("猎户") || member.occupation.contains("行商") -> 18
        else -> 12
    }

    /**
     * Settle one absolute day of family life. Returns journal entries
     * for notable events. Calling again for the same (or an earlier)
     * day settles nothing. When [allowSettle] is false the day is only
     * marked as skipped (offline cap), never settled later.
     */
    fun settleDay(state: GameState, absoluteDay: Long, allowSettle: Boolean = true): List<String> {
        LifeBackgrounds.ensure(state)
        val events = mutableListOf<String>()
        var settledAnyone = false
        state.family.forEach { member ->
            if (member.lastSettledDay >= absoluteDay) return@forEach
            member.lastSettledDay = absoluteDay
            if (!allowSettle || !member.alive) return@forEach
            settledAnyone = true
            settleMember(state, member, absoluteDay, events)
        }
        if (settledAnyone && absoluteDay % 7L == 0L) {
            weeklyLetter(state, events)
        }
        return events
    }

    private fun settleMember(
        state: GameState, member: FamilyMember, absoluteDay: Long,
        events: MutableList<String>
    ) {
        val rng = Random(member.id.hashCode() * 1000003L + absoluteDay * 97L)
        val prevHealth = member.health
        val prevWealth = member.wealth

        // Income: occupation base with deterministic variation; poor
        // health or exhaustion cuts earnings. Living costs come out of
        // the same purse, so wealth is a real balance, not a counter.
        var income = (baseIncome(member) + rng.nextInt(-1, 3)).coerceAtLeast(0)
        // P4.1 farm seasons: harvest pays, deep winter does not.
        if (member.occupation.contains("农户") || member.occupation.contains("老农") ||
            member.occupation.contains("药农")
        ) {
            income = (income + Seasons.farmIncomeDelta(
                Seasons.seasonOf(Seasons.monthOfAbsoluteDay(absoluteDay))
            )).coerceAtLeast(0)
        }
        // P4.3: a lifetime at the trade pays — proficiency above 入门
        // adds steady income on top of occupation and season.
        income += Skills.familyIncomeBonus(member)
        if (member.health < 40) income /= 2
        if (member.illness > 0) income /= 2
        if (member.fatigue >= 85) income = (income - 1).coerceAtLeast(0)
        // P4.3: proficiency grows with the daily work itself, once per
        // settled day; age and health set the pace (see Skills).
        member.proficiency = (member.proficiency.coerceAtLeast(0) +
            Skills.familyDailyGrowth(member, absoluteDay)).coerceAtMost(100000)
        val livingCost = if (member.age <= 14) 1 else 2
        member.wealth = (member.wealth + income - livingCost).coerceIn(0, 100000)

        // Fatigue: a day's work load against a night's rest. Yesterday's
        // care/help (P1.3) lightens today.
        var fatigueDelta = workLoad(member) - 14
        if (member.lastHelpDay == absoluteDay - 1) fatigueDelta -= 5
        if (member.lastCareDay == absoluteDay - 1) fatigueDelta -= 10
        member.fatigue = (member.fatigue + fatigueDelta).coerceIn(0, 100)

        // Health drift: exhaustion wears health down, rest and care
        // restore it, old age slowly tells.
        var healthDelta = 0
        if (member.fatigue >= 85) healthDelta -= 2
        else if (member.health < 70 && rng.nextInt(100) < 30) healthDelta += 1
        if (member.age >= 65 && rng.nextInt(100) < 20) healthDelta -= 1
        if (member.lastCareDay == absoluteDay - 1) healthDelta += 2
        member.health = (member.health + healthDelta).coerceIn(0, 100)

        // Notable crossings only, so the journal stays readable.
        if (prevHealth >= 40 && member.health < 40) {
            events += "家里捎来消息：" + member.relation + member.name +
                "近来身体不适，精神不大好，有空回去看看、照料一二。"
        }
        if (prevWealth > 0 && member.wealth == 0) {
            events += member.relation + member.name + "的家计见了底，日子过得紧巴巴的。"
        } else if (prevWealth < 100 && member.wealth >= 100) {
            events += member.relation + member.name + "这些日子营生顺当，家计渐渐宽裕起来。"
        }
    }

    /** One restrained weekly letter; debt to family is mentioned, not nagged daily. */
    private fun weeklyLetter(state: GameState, events: MutableList<String>) {
        val living = state.family.filter { it.alive }
        if (living.isEmpty()) return
        val writer = living.maxByOrNull { it.affinity } ?: return
        val owed = living.filter { it.debt > 0 }
        val debtText = if (owed.isEmpty()) ""
            else "信末提了一句：你还欠" + owed.joinToString("、") {
                it.relation + it.name + it.debt + "两"
            } + "，手头宽裕时记得还。"
        events += writer.relation + writer.name + "托人捎来一封家书，说家里一切照常，" +
            "现于" + FamilyEntities.actualLocation(writer, 12) + FamilyEntities.activity(writer, 12) +
            "，让你在外顾好自己。" + debtText
        // Owing a struggling relative slowly breeds resentment.
        owed.filter { it.wealth < 10 }.forEach { member ->
            Relationships.changeFamily(state, member, resentmentDelta = 1)
        }
    }
}
