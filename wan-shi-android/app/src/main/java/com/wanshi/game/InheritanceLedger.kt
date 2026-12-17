package com.wanshi.game

import kotlin.math.log10
import kotlin.math.max

/**
 * 开局身份 + 继承点账本（用户设计）：
 * - 身份由玩家定制塑造，可保存预设、默认沿用上一次一键开局；
 * - 死亡结算继承点（境界/财富/声望/子嗣/成就/寿元折算，明细账单）；
 * - 结算后播放一生回顾（时间线大事记）；
 * - 下一局继承点复活/转世各档消耗，剩余结转；
 * - 防刷分核心：每个成就跨世只结算一次，复活后重复达成不给点，
 *   账单标注新成就与已结算跳过项。
 */
object InheritanceLedger {
    data class IdentityPreset(
        val origin: String, val familyStyle: String, val talentIds: List<String>,
        val appearanceSeed: Int, val mode: String = "single"
    ) {
        fun encode(): String = listOf(origin, familyStyle, talentIds.joinToString(","),
            appearanceSeed.toString(), mode).joinToString("|")
        companion object {
            fun decode(text: String): IdentityPreset? {
                val p = text.split("|"); if (p.size < 5) return null
                return IdentityPreset(p[0], p[1],
                    if (p[2].isEmpty()) emptyList() else p[2].split(","),
                    p[3].toIntOrNull() ?: 0, p[4])
            }
        }
    }

    data class BillLine(val label: String, val points: Int, val note: String = "")
    data class Settlement(val lines: List<BillLine>, val total: Int,
                          val newAchievements: List<String>,
                          val skippedAchievements: List<String>)

    /** 复活/转世档位价格（继承点）。 */
    enum class ReviveTier(val label: String, val cost: Int) {
        SAME_IDENTITY("原身份复活", 300),
        HEIR("子嗣继承", 120),
        SOUL_REBIRTH("魂穿投胎", 80),
        POSSESS("夺舍", 200),
        FRESH("新开无记忆", 0)
    }

    /**
     * 死亡结算。settledAchievements = 跨世已结算成就注册表（防刷分）；
     * 本世成就中已在注册表的跳过并标注，新成就计点并入册。
     */
    fun settle(
        realmTier: Int, realmLayer: Int, silverWen: Long, reputation: Int,
        children: Int, ageYears: Int, achievementsThisLife: List<String>,
        settledAchievements: MutableSet<String>
    ): Settlement {
        val lines = ArrayList<BillLine>()
        val realmPts = realmTier * realmTier * 40 + realmLayer * 3
        lines += BillLine("境界", realmPts, "第${realmTier}境${realmLayer}层")
        val wealthPts = if (silverWen <= 0) 0
            else (log10(silverWen.toDouble()) * 18).toInt().coerceAtMost(220)
        lines += BillLine("财富", wealthPts)
        lines += BillLine("声望", (reputation / 4).coerceIn(-30, 160))
        lines += BillLine("子嗣", children * 15)
        lines += BillLine("寿元", max(0, ageYears - 40) / 2)
        val newOnes = achievementsThisLife.filter { it !in settledAchievements }
        val skipped = achievementsThisLife.filter { it in settledAchievements }
        for (a in newOnes) lines += BillLine("成就·$a", 25, "新成就")
        for (a in skipped) lines += BillLine("成就·$a", 0, "已结算，跳过（防刷分）")
        settledAchievements.addAll(newOnes)
        return Settlement(lines, lines.sumOf { it.points }, newOnes, skipped)
    }

    /** 一生回顾时间线：从纪事抽大事记（境界/婚嫁/子嗣/成就/死亡）。 */
    fun lifeReview(journal: List<String>, maxItems: Int = 24): List<String> {
        val keys = listOf("突破", "炼气", "筑基", "结丹", "元婴", "成婚", "添丁",
            "成就", "拜师", "宗门", "科举", "中举", "逝世", "坐化", "陨落")
        val picked = journal.filter { line -> keys.any { it in line } }
        return (if (picked.size >= 4) picked else journal).take(maxItems)
    }
}
