package com.wanshi.game.gate

// 极端事件隐患门(用户拍板):极端事件极小概率、非随机突发——隐患积攒或蓄谋到阈值才爆发,
// 有可观察征兆,个人之力无法阻止只能减轻损失。band:30征兆/50警告/80不可阻/100爆发。
object HazardGate {
    enum class Band { DORMANT, SIGNS, WARNING, UNSTOPPABLE, BURST }
    enum class Kind { ACCUMULATION, PLOT } // 积攒型(旱涝疫病) / 蓄谋型(叛乱袭击)
    data class State(val hazard: Double, val kind: Kind, val plotterActive: Boolean = true,
                     val burstDone: Boolean = false, val daysSinceBurst: Int = -1)
    data class Step(val ok: Boolean, val reason: String, val state: State, val band: Band)

    fun band(h: Double): Band = when {
        h >= 100.0 -> Band.BURST; h >= 80.0 -> Band.UNSTOPPABLE
        h >= 50.0 -> Band.WARNING; h >= 30.0 -> Band.SIGNS; else -> Band.DORMANT
    }
    // 可观察征兆条数:潜伏期不可见,之后随档位增多(玩家能提前察觉不是无征兆天降)
    fun observableSigns(h: Double): Int = when (band(h)) {
        Band.DORMANT -> 0; Band.SIGNS -> 1; Band.WARNING -> 3; Band.UNSTOPPABLE -> 5; Band.BURST -> 5
    }
    // 每日推进:sourceRate>=0 为隐患源强度;源移除/蓄谋者被除(且未过80)则衰减。
    // 爆发后残留20不归零,冷却30天内不再积攒(灾后重建期),防连环刷事件。
    fun advance(s: State, sourceRate: Double, sourcePresent: Boolean): Step {
        if (sourceRate.isNaN() || sourceRate.isInfinite() || sourceRate < 0.0)
            return Step(false, "REJECT_BAD_RATE", s, band(s.hazard))
        if (s.hazard.isNaN() || s.hazard < 0.0 || s.hazard > 100.0)
            return Step(false, "REJECT_BAD_STATE", s, Band.DORMANT)
        if (s.burstDone && s.daysSinceBurst in 0 until 30) {
            val ns = s.copy(daysSinceBurst = s.daysSinceBurst + 1)
            return Step(true, "COOLDOWN", ns, band(ns.hazard))
        }
        val plotBroken = s.kind == Kind.PLOT && !s.plotterActive && s.hazard < 80.0
        val delta = when {
            plotBroken -> -2.0
            !sourcePresent && s.hazard < 80.0 -> -1.0
            !sourcePresent -> 0.5 // 过80势成,源移除也压不住,只是涨得慢
            else -> sourceRate
        }
        val nh = (s.hazard + delta).coerceIn(0.0, 100.0)
        val ns = s.copy(hazard = nh, burstDone = if (nh < 100.0) false else s.burstDone,
                        daysSinceBurst = if (s.daysSinceBurst >= 30) -1 else s.daysSinceBurst)
        return Step(true, "OK", ns, band(nh))
    }
    // 爆发判定:只有隐患满100才爆,任何随机roll都不能让低隐患突发(非随机突发铁律);同事件不重复爆。
    fun tryBurst(s: State, roll01: Double): Step {
        if (roll01.isNaN() || roll01 < 0.0 || roll01 > 1.0)
            return Step(false, "REJECT_BAD_ROLL", s, band(s.hazard))
        if (s.burstDone) return Step(false, "ALREADY_BURST", s, band(s.hazard))
        if (s.hazard < 100.0) return Step(false, "NOT_READY_NO_RANDOM_BURST", s, band(s.hazard))
        val ns = s.copy(hazard = 20.0, burstDone = true, daysSinceBurst = 0)
        return Step(true, "BURST", ns, Band.BURST)
    }
    // 减轻损失:准备行动每项减损递减,总减损封顶60%——个人之力再强也只能减轻不能免除。
    // realmTier 0凡人..9渡劫只放大准备效率,不突破封顶。
    fun mitigatedLoss(baseLoss: Double, preparations: List<Double>, realmTier: Int): Double {
        if (baseLoss.isNaN() || baseLoss < 0.0 || realmTier !in 0..9) return -1.0
        if (preparations.any { it.isNaN() || it < 0.0 || it > 1.0 }) return -1.0
        val eff = 1.0 + realmTier * 0.05
        var remain = 1.0
        for ((i, p) in preparations.sortedDescending().withIndex())
            remain *= (1.0 - (p * eff / (i + 1)).coerceAtMost(0.5))
        val reduction = (1.0 - remain).coerceAtMost(0.60)
        return baseLoss * (1.0 - reduction)
    }
    // 能否阻止:80前除源/除蓄谋者可压下去,80后任何手段都不能阻止爆发(只能减损)。
    fun canPrevent(s: State): Boolean = s.hazard < 80.0 && !s.burstDone
}
