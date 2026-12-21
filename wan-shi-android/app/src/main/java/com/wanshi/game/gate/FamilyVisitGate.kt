package com.wanshi.game.gate

// 家人可拜访/交谈与亲近度影响门（纯逻辑 stage，未合入主源）
// 治整类（family-visit-1055 审计）：家人表齐但不进3D实体看不见、拜访埋菜单
// 无走近入口、初始亲近>=70致阈值事件开局预满足与拜访无关、拜访送礼无日门禁可刷。
object FamilyVisitGate {
    const val TALK_RANGE_M = 2.5          // 交谈距离上限(米)
    const val VISIT_GAIN = 3              // 每日首访亲近度+
    const val TALK_GAIN = 1               // 每日首谈亲近度+(拜访当日可叠)
    const val GIFT_GAIN_CAP = 4           // 单次送礼亲近度上限
    const val NEGLECT_DAYS = 30           // 超过此天数未访开始疏远
    const val NEGLECT_DECAY_PER_10D = 1   // 每多10天-1,封底不低于下限
    const val AFFINITY_FLOOR_NEGLECT = 20 // 疏远不跌破(血亲下限)
    val EVENT_THRESHOLDS = listOf(50, 70, 85) // 关系事件档

    enum class Activity { HOME, WORK, SLEEP, CULTIVATE, AWAY }
    enum class Reject { BAD_INPUT, NOT_IN_WORLD, TOO_FAR, ASLEEP, CULTIVATING,
                        AWAY_FAR, ALREADY_TODAY, DEAD, TIME_REGRESSION }
    data class Kin(val id: String, val affinity: Int, val alive: Boolean = true,
                   val inWorld: Boolean = true, val activity: Activity = Activity.HOME,
                   val lastVisitDay: Int = -10000, val lastTalkDay: Int = -10000,
                   val lastGiftDay: Int = -10000, val visitedEver: Boolean = false,
                   val firedEvents: Set<Int> = emptySet())
    sealed interface Act { data class Ok(val k: Kin, val applied: Int,
                                        val newEvents: List<Int>) : Act
                           data class No(val why: Reject) : Act }

    private fun gate(k: Kin, distM: Double, day: Int): Reject? = when {
        k.id.isBlank() || day < 0 || distM.isNaN() || distM.isInfinite() || distM < 0 -> Reject.BAD_INPUT
        !k.alive -> Reject.DEAD
        !k.inWorld -> Reject.NOT_IN_WORLD          // 没进3D世界=看不见,不许菜单隔空拜访
        k.activity == Activity.AWAY -> Reject.AWAY_FAR
        distM > TALK_RANGE_M -> Reject.TOO_FAR     // 必须真走近,不隔空
        k.activity == Activity.SLEEP -> Reject.ASLEEP
        k.activity == Activity.CULTIVATE -> Reject.CULTIVATING
        day < maxOf(k.lastVisitDay, k.lastTalkDay, k.lastGiftDay).coerceAtLeast(0) &&
            k.visitedEver -> Reject.TIME_REGRESSION
        else -> null
    }
    // 事件因果门:未亲自拜访过,初始高亲近不触发任何阈值事件(防开局预满足);
    // 拜访后只报本轮新跨/新满足且未发过的档,每档只发一次。
    private fun events(before: Kin, afterAffinity: Int, visitedNow: Boolean): List<Int> {
        if (!before.visitedEver && !visitedNow) return emptyList()
        return EVENT_THRESHOLDS.filter { afterAffinity >= it && it !in before.firedEvents }
    }
    private fun finish(k: Kin, gain: Int, day: Int, kind: String): Act {
        val after = (k.affinity + gain).coerceIn(-100, 100)
        val ev = events(k, after, visitedNow = kind == "visit")
        val nk = when (kind) {
            "visit" -> k.copy(affinity = after, lastVisitDay = day, visitedEver = true,
                              firedEvents = k.firedEvents + ev)
            "talk" -> k.copy(affinity = after, lastTalkDay = day,
                             firedEvents = k.firedEvents + ev)
            else -> k.copy(affinity = after, lastGiftDay = day,
                           firedEvents = k.firedEvents + ev)
        }
        return Act.Ok(nk, after - k.affinity, ev)
    }
    fun visit(k: Kin, distM: Double, day: Int): Act {
        gate(k, distM, day)?.let { return Act.No(it) }
        if (k.lastVisitDay == day) return Act.No(Reject.ALREADY_TODAY) // 防刷
        return finish(k, VISIT_GAIN, day, "visit")
    }
    fun talk(k: Kin, distM: Double, day: Int): Act {
        gate(k, distM, day)?.let { return Act.No(it) }
        if (k.lastTalkDay == day) return Act.No(Reject.ALREADY_TODAY)
        return finish(k, TALK_GAIN, day, "talk")
    }
    // 送礼:价值(文)对数递减 gain=1/2/3/4 档,每日一次,贵礼不无限刷亲近
    fun gift(k: Kin, distM: Double, day: Int, valueWen: Long): Act {
        if (valueWen <= 0) return Act.No(Reject.BAD_INPUT)
        gate(k, distM, day)?.let { return Act.No(it) }
        if (k.lastGiftDay == day) return Act.No(Reject.ALREADY_TODAY)
        val gain = when { valueWen < 50 -> 1; valueWen < 300 -> 2
                          valueWen < 2000 -> 3; else -> GIFT_GAIN_CAP }
        return finish(k, gain, day, "gift")
    }
    // 疏远:久未访缓慢降,血亲封底;从未拜访不降(开局不惩罚),时间倒退不降
    fun neglect(k: Kin, day: Int): Kin {
        if (!k.visitedEver || day <= k.lastVisitDay) return k
        val over = day - k.lastVisitDay - NEGLECT_DAYS
        if (over <= 0) return k
        val decay = (over / 10 + 1) * NEGLECT_DECAY_PER_10D
        return k.copy(affinity = maxOf(AFFINITY_FLOOR_NEGLECT, k.affinity - decay))
    }
    // 亲近度真影响:台词档/援助意愿/借钱上限(文),低亲近具名拒绝不假装热情
    fun dialogueTier(affinity: Int): Int = when {
        affinity >= 85 -> 4; affinity >= 70 -> 3; affinity >= 50 -> 2
        affinity >= 20 -> 1; else -> 0 }
    fun willHelp(affinity: Int, danger: Int): Boolean = // danger 0..3
        danger in 0..3 && affinity >= 20 + danger * 20
    fun loanCapWen(affinity: Int): Long = when {
        affinity >= 85 -> 50000; affinity >= 70 -> 10000
        affinity >= 50 -> 2000; affinity >= 20 -> 300; else -> 0 }
}
