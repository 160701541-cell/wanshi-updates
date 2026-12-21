package com.wanshi.game.gate

/**
 * 名望档位+待遇纯函数（reputation-fame-spec-1700 第一片，stage 未合入）。
 * 现状：reputation 0..100、jianghuReputation 无上限、factionStanding 钳制
 * 不一致（-50..50 与官府 -100 异例），只有数值无档位/待遇/名号，
 * 态度只作展示。本片复用现有三轴不新增存档字段：档位、买价倍率、
 * 派生名号全为纯函数；接线方在商店/档案/NPC首句调用。
 * 恶名>=120 围剿线不被档位吞掉：tier 只给名，围剿判定仍走原公式。
 */
object ReputationTiers {
    const val JIANGHU_CAP = 999
    const val STANDING_MIN = -50
    const val STANDING_MAX = 50

    fun clampReputation(v: Int) = v.coerceIn(0, 100)
    fun clampJianghu(v: Int) = v.coerceIn(0, JIANGHU_CAP)
    fun clampStanding(v: Int) = v.coerceIn(STANDING_MIN, STANDING_MAX)
    fun clampNotoriety(v: Int) = v.coerceAtLeast(0)

    fun reputationTier(v: Int): String = when (clampReputation(v)) {
        in 0..19 -> "籍籍无名"; in 20..39 -> "小有名气"; in 40..59 -> "街坊皆知"
        in 60..79 -> "名满一县"; in 80..94 -> "名动一方"; else -> "天下闻名"
    }

    fun jianghuTier(v: Int): String = when (clampJianghu(v)) {
        in 0..9 -> "无名之辈"; in 10..29 -> "初入江湖"; in 30..59 -> "小有名号"
        in 60..99 -> "一方豪侠"; else -> "名震江湖"
    }

    fun notorietyTier(v: Int): String = when (clampNotoriety(v)) {
        0 -> "清白"; in 1..29 -> "有劣迹"; in 30..79 -> "恶名远扬"; else -> "魔头"
    }

    enum class StandingTier(val label: String, val priceMul: Double) {
        HOSTILE("敌视", 1.15), COLD("冷淡", 1.05), NEUTRAL("中立", 1.00),
        FRIENDLY("友善", 0.95), REVERED("敬重", 0.90)
    }

    fun standingTier(v: Int): StandingTier = when (clampStanding(v)) {
        in -50..-30 -> StandingTier.HOSTILE
        in -29..-10 -> StandingTier.COLD
        in -9..9 -> StandingTier.NEUTRAL
        in 10..29 -> StandingTier.FRIENDLY
        else -> StandingTier.REVERED
    }

    /** 买价（文）：倍率后四舍五入，至少1文；敌视拒售禁物返回 null。 */
    fun buyPrice(baseWen: Int, standing: Int, forbidden: Boolean): Int? {
        if (baseWen <= 0) return null
        val t = standingTier(standing)
        if (forbidden && t == StandingTier.HOSTILE) return null
        return maxOf(1, Math.round(baseWen * t.priceMul).toInt())
    }

    fun unlocksFactionQuest(standing: Int) =
        standingTier(standing).ordinal >= StandingTier.FRIENDLY.ordinal
    fun freeLodging(standing: Int) = standingTier(standing) == StandingTier.REVERED
    /** 敌视入其地盘每日盘查概率。 */
    fun dailyInspectionChance(standing: Int) =
        if (standingTier(standing) == StandingTier.HOSTILE) 0.10 else 0.0

    fun loanLimitMul(reputation: Int) = if (clampReputation(reputation) >= 60) 1.5 else 1.0

    /** 派生名号（不存档防刷）：恶名魔头优先，其次江湖豪侠/名震，再名声天下闻名。 */
    fun title(reputation: Int, jianghu: Int, notoriety: Int, place: String): String? = when {
        clampNotoriety(notoriety) >= 80 -> "魔头"
        clampJianghu(jianghu) >= 100 -> "名震江湖"
        clampJianghu(jianghu) >= 60 -> "${place}豪侠"
        clampReputation(reputation) >= 95 -> "天下闻名"
        else -> null
    }
}
