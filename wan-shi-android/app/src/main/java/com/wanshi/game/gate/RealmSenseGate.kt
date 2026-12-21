package com.wanshi.game.gate

// 境界默认不可见 + 神识探查门(2026-12-18/19用户拍板):
// 无头顶等级;同/低境界一眼看穿;高境界探查在对方神识范围内必被发现,
// 范围外几乎无感、敏捷高者得无方向微弱提示;只标记"上次所知",
// 旧同辈看不穿改称前辈;战斗特征(御剑/法器等)是公开线索不算泄漏。
// 境界序:0凡人 1炼气 2筑基 3结丹 4元婴 5化神 6炼虚 7合体 8大乘 9渡劫
object RealmSenseGate {
    val NAMES = listOf("凡人","炼气","筑基","结丹","元婴","化神","炼虚","合体","大乘","渡劫")
    // 神识半径(m):炼气30/筑基120/结丹400/元婴1500/化神6000(承spirit-sense-0354),其上为stage延展
    val RADIUS_M = listOf(0.0, 30.0, 120.0, 400.0, 1500.0, 6000.0, 20000.0, 60000.0, 150000.0, 300000.0)
    const val AGILITY_HINT_MIN = 80      // 敏捷>=80 范围外被探得无方向微弱提示
    const val PROBE_COOLDOWN_MS = 3000L  // 同目标探查冷却,防刷屏
    const val SEE_THROUGH_CONCEAL_GAP = 2 // 高2境看穿隐藏法宝

    fun validRealm(r: Int) = r in 0..9
    fun radiusM(realm: Int): Double = if (validRealm(realm)) RADIUS_M[realm] else -1.0

    // 公开战斗特征:只在施展时可见,名称对齐《凡人修仙传》口径
    fun combatFeature(realm: Int): String = when (realm) {
        0 -> "无"; 1 -> "法器/千纸鹤"; 2 -> "御剑飞行"; 3 -> "法宝护体"
        4 -> "元婴出窍"; 5 -> "神识化形"; 6 -> "法天象地"
        7 -> "合体法相"; 8 -> "大乘天象"; 9 -> "渡劫雷云"; else -> "未知"
    }

    enum class ProbeResult { EXACT, VAGUE_HIGHER, CANNOT_SEE, REJECTED }
    data class Probe(
        val result: ProbeResult,
        val perceivedRealm: Int,      // -1=未知;VAGUE时为下限(观察者+1)
        val detectedByTarget: Boolean, // 对方是否察觉被探查
        val weakHintNoDirection: Boolean, // 对方仅得无方向微弱提示
        val reason: String
    )

    // concealLevels:隐藏法宝压低表观境界档数(0..3)
    fun probe(
        observerRealm: Int, targetRealm: Int, distanceM: Double,
        targetAgility: Int, concealLevels: Int = 0,
        msSinceLastProbeSameTarget: Long = Long.MAX_VALUE
    ): Probe {
        if (!validRealm(observerRealm) || !validRealm(targetRealm))
            return Probe(ProbeResult.REJECTED, -1, false, false, "境界非法")
        if (distanceM.isNaN() || distanceM.isInfinite() || distanceM < 0.0)
            return Probe(ProbeResult.REJECTED, -1, false, false, "距离非法")
        if (targetAgility !in 0..100 || concealLevels !in 0..3)
            return Probe(ProbeResult.REJECTED, -1, false, false, "敏捷/隐藏档非法")
        if (observerRealm == 0)
            return Probe(ProbeResult.CANNOT_SEE, -1, false, false, "凡人无神识")
        if (msSinceLastProbeSameTarget < PROBE_COOLDOWN_MS)
            return Probe(ProbeResult.REJECTED, -1, false, false, "探查冷却中")

        val inTargetSense = distanceM <= radiusM(targetRealm)
        // 范围内必被发现;范围外:敏捷高得无方向微弱提示,否则无感
        val detected = inTargetSense
        val weakHint = !inTargetSense && targetAgility >= AGILITY_HINT_MIN

        val seenThrough = observerRealm >= targetRealm + SEE_THROUGH_CONCEAL_GAP
        val effectiveConceal = if (seenThrough) 0 else concealLevels
        val apparent = maxOf(0, targetRealm - effectiveConceal)

        return when {
            observerRealm >= apparent && effectiveConceal == 0 ->
                Probe(ProbeResult.EXACT, targetRealm, detected, weakHint, "同/低境界一眼看穿")
            observerRealm >= apparent ->
                // 被隐藏法宝压低:只看到表观境界,不知真境
                Probe(ProbeResult.EXACT, apparent, detected, weakHint, "只见表观境界(隐藏法宝)")
            observerRealm == apparent - 1 ->
                Probe(ProbeResult.VAGUE_HIGHER, observerRealm + 1, detected, weakHint, "只知高于己身")
            else ->
                Probe(ProbeResult.CANNOT_SEE, -1, detected, weakHint, "境界差距过大看不穿")
        }
    }

    // 头顶/名牌称呼:绝不泄漏未探明的境界;lastKnown=-1从未探明
    fun labelFor(viewerRealm: Int, targetName: String, lastKnownRealm: Int, canSeeNow: Boolean): String {
        if (targetName.isBlank()) return "无名者"
        if (canSeeNow && validRealm(lastKnownRealm)) return "$targetName·${NAMES[lastKnownRealm]}"
        // 旧同辈(上次所知与己同境)如今看不穿 -> 改称前辈,不再显示旧境界当现境
        if (lastKnownRealm == viewerRealm && viewerRealm > 0) return "$targetName·前辈"
        if (validRealm(lastKnownRealm) && lastKnownRealm > 0) return "$targetName·上次所知${NAMES[lastKnownRealm]}"
        return targetName
    }
}
