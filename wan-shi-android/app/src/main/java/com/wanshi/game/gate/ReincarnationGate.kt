package com.wanshi.game.gate

// 死亡轮回继承门（纯逻辑 stage，未合入主源）
// 治整类：死亡结算可重复领继承点刷点、转世保留境界物品破坏对称、
// 寿元与境界12层不对齐、业障不进结算、魂穿/身穿/新开记忆口径混。
object ReincarnationGate {
    // 境界序：凡人0 炼气1 筑基2 结丹3 元婴4 化神5（每境12层）
    val BASE_LIFESPAN = listOf(80, 150, 300, 600, 1200, 3000)
    const val LAYERS_PER_REALM = 12
    const val POINTS_CAP = 10000
    const val ACHIEVE_CAP = 2000
    enum class Mode { SOUL, BODY, FRESH }          // 魂穿/身穿/新开无记忆
    enum class Reject { BAD_INPUT, ALREADY_SETTLED, NOT_DEAD, INSUFFICIENT,
                        DUPLICATE_TALENT, UNKNOWN_TALENT }
    data class Life(val id: String, val realm: Int, val layer: Int,
                    val ageYears: Double, val alive: Boolean,
                    val achievements: Int, val karma: Int, // 业障0..100
                    val settled: Boolean = false)
    data class Settlement(val points: Int, val lifespan: Int,
                          val diedOfOldAge: Boolean, val life: Life)
    sealed interface Settle { data class Ok(val s: Settlement) : Settle
                              data class No(val why: Reject) : Settle }
    // 寿元：基数 + 每层 +基数/24（12层约+50%），整数年
    fun lifespan(realm: Int, layer: Int): Int? {
        if (realm !in BASE_LIFESPAN.indices || layer !in 1..LAYERS_PER_REALM) return null
        val base = BASE_LIFESPAN[realm]
        return base + base * (layer - 1) / 24
    }
    fun settle(l: Life): Settle {
        val span = lifespan(l.realm, l.layer)
        if (l.id.isBlank() || span == null || l.ageYears.isNaN() ||
            l.ageYears.isInfinite() || l.ageYears < 0 || l.achievements < 0 ||
            l.karma !in 0..100) return Settle.No(Reject.BAD_INPUT)
        if (l.alive) return Settle.No(Reject.NOT_DEAD)
        if (l.settled) return Settle.No(Reject.ALREADY_SETTLED) // 防重复领刷点
        // 继承点：境界每境300+每层25 + 成就(封顶) + 寿终加成 - 业障扣减
        var pts = l.realm * 300 + (l.layer - 1) * 25
        pts += minOf(l.achievements, ACHIEVE_CAP)
        val oldAge = l.ageYears >= span
        if (oldAge) pts += 200
        pts -= l.karma * 5                       // 业障100扣500
        pts = pts.coerceIn(0, POINTS_CAP)
        return Settle.Ok(Settlement(pts, span, oldAge, l.copy(settled = true)))
    }
    // 天赋价目（继承点）
    val TALENTS = mapOf("灵根上佳" to 800, "过目不忘" to 500, "天生神力" to 400,
                        "家境殷实" to 300, "容貌出众" to 200, "命格坚韧" to 600)
    data class NewLife(val mode: Mode, val memoryPct: Int, val realm: Int,
                       val layer: Int, val itemsKept: Int, val pointsLeft: Int,
                       val talents: Set<String>)
    sealed interface Reborn { data class Ok(val n: NewLife) : Reborn
                              data class No(val why: Reject) : Reborn }
    // 转世：只带记忆与天赋，境界归凡人1层、物品清零（玩家NPC同规则）
    fun reborn(points: Int, mode: Mode, buy: List<String>): Reborn {
        if (points < 0 || points > POINTS_CAP) return Reborn.No(Reject.BAD_INPUT)
        if (buy.size != buy.toSet().size) return Reborn.No(Reject.DUPLICATE_TALENT)
        var cost = 0
        for (t in buy) { val c = TALENTS[t] ?: return Reborn.No(Reject.UNKNOWN_TALENT); cost += c }
        if (cost > points) return Reborn.No(Reject.INSUFFICIENT)
        val mem = when (mode) { Mode.SOUL -> 100; Mode.BODY -> 40; Mode.FRESH -> 0 }
        return Reborn.Ok(NewLife(mode, mem, realm = 0, layer = 1, itemsKept = 0,
                                 pointsLeft = points - cost, talents = buy.toSet()))
    }
    // 身份池11种确定性抽取（同种子同结果，负种子归一）
    val IDENTITIES = listOf("农户","行商","读书人","猎户","落魄修士旁支","渔家",
                            "匠户","医者之家","镖师之家","寺庙俗家","流民")
    fun identity(seed: Long): String {
        val idx = ((seed % IDENTITIES.size) + IDENTITIES.size) % IDENTITIES.size
        return IDENTITIES[idx.toInt()]
    }
}
