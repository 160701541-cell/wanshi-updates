package com.wanshi.game

/**
 * 《万世》货币体系（世俗 2026-12-16 拍板；灵石 2026-12-18/19 拍板，
 * 覆盖旧 ×1000/×10000 阶梯）：
 * 世俗货币：1000文 = 1贯 = 1两银；100两银 = 1两金。
 *   贯为铜钱串单位，与一两银等值。
 * 灵石 ×100 阶梯：100下品 = 1中品；100中品 = 1上品；100上品 = 1极品
 *   （即 1亿下品 = 100极品）。银价与炼化修为同按此阶梯正比，
 *   兑换↔炼化/买卖无套利（fix-1404 验算）。
 * 引擎内部资产仍以「两银」为整数单位（state.silver），旧档天然兼容；
 * 文/贯/金为换算与显示层，灵石以物品形态持有、按品阶汇率兑换。
 */
object Money {
    const val WEN_PER_GUAN = 1000L
    const val WEN_PER_SILVER = 1000L
    const val GUAN_PER_SILVER = 1L
    const val SILVER_PER_GOLD = 100L
    const val WEN_PER_GOLD = WEN_PER_SILVER * SILVER_PER_GOLD

    fun silverToWen(silver: Long): Long =
        silver.coerceIn(Long.MIN_VALUE / WEN_PER_SILVER, Long.MAX_VALUE / WEN_PER_SILVER) * WEN_PER_SILVER
    fun wenToSilver(wen: Long): Long = wen / WEN_PER_SILVER
    fun silverToGold(silver: Long): Long = silver / SILVER_PER_GOLD

    /** 世俗货币自动进位显示：入参为文。例：123456文 -> 1金23银4贯56文（贯与银等值，只显其一）。 */
    fun formatWen(wen: Long): String {
        if (wen == 0L) return "0文"
        val sign = if (wen < 0) "-" else ""
        var rest = kotlin.math.abs(wen)
        val gold = rest / WEN_PER_GOLD; rest %= WEN_PER_GOLD
        val silver = rest / WEN_PER_SILVER; rest %= WEN_PER_SILVER
        val parts = mutableListOf<String>()
        if (gold > 0) parts += "${gold}金"
        if (silver > 0) parts += "${silver}银"
        if (rest > 0) parts += "${rest}文"
        return sign + parts.joinToString("")
    }

    /** 以两银为单位的资产显示：满100两自动进位为金。例：250两 -> 2金50银；30两 -> 30银。 */
    fun formatSilver(silver: Int): String = formatWen(silverToWen(silver.toLong()))

    /** 铜钱串显示：文数换算为贯+文。例：2500文 -> 2贯500文。 */
    fun formatGuan(wen: Long): String {
        if (wen < 0) return "-" + formatGuan(-wen)
        val guan = wen / WEN_PER_GUAN
        val rest = wen % WEN_PER_GUAN
        return when {
            guan > 0 && rest > 0 -> "${guan}贯${rest}文"
            guan > 0 -> "${guan}贯"
            else -> "${rest}文"
        }
    }

    /** 世俗货币与灵石兑换锚点：约1000两金 = 1下品灵石，坊市行情浮动。 */
    const val GOLD_PER_LOW_SPIRIT_STONE = 1000L
    const val SILVER_PER_LOW_SPIRIT_STONE = GOLD_PER_LOW_SPIRIT_STONE * SILVER_PER_GOLD // 100000两银
    fun lowSpiritStoneSilverPrice(marketFactorPercent: Int = 100): Long =
        SILVER_PER_LOW_SPIRIT_STONE * marketFactorPercent.coerceAtLeast(0) / 100

    // ---- 灵石 ----
    val spiritStoneGrades = listOf("下品灵石", "中品灵石", "上品灵石", "极品灵石")
    /** 各品阶折合下品灵石数量。 */
    val spiritStoneValueInLow = mapOf(
        "下品灵石" to 1L,
        "中品灵石" to 100L,
        "上品灵石" to 10_000L,
        "极品灵石" to 1_000_000L
    )
    /** 相邻品阶兑换率：低->高所需数量（×100 阶梯）。 */
    val spiritStoneUpgradeCost = mapOf(
        "下品灵石" to 100L,   // 100下品 = 1中品
        "中品灵石" to 100L,   // 100中品 = 1上品
        "上品灵石" to 100L    // 100上品 = 1极品
    )
    /**
     * 各品阶权威银价（两，Long）：下品锚点 × 折合下品数。
     * 下10万/中1000万/上10亿/极1000亿。极品超 Int 且不可银交易，
     * ItemCatalog.basePrice 只存 Int 上限哨兵，估值/展示须读此处。
     */
    fun spiritStoneSilverPrice(grade: String): Long =
        SILVER_PER_LOW_SPIRIT_STONE * (spiritStoneValueInLow[grade] ?: 0L)

    /** 各品阶灵气纯度（%）与吸收效率倍率：品阶跃升，低阶不可替代高阶用途。 */
    val spiritStonePurity = mapOf("下品灵石" to 30, "中品灵石" to 60, "上品灵石" to 90, "极品灵石" to 100)
    val spiritStoneAbsorbRate = mapOf("下品灵石" to 1.0, "中品灵石" to 3.0, "上品灵石" to 10.0, "极品灵石" to 50.0)
    /** 各品阶专属用途，低阶灵石数量再多也不能替代。 */
    val spiritStoneUses = mapOf(
        "下品灵石" to "日常修炼、阵法供能、坊市交易",
        "中品灵石" to "突破辅助、高阶阵法、法器温养",
        "上品灵石" to "炼器炼丹核心、大阵阵眼、本命法宝祭炼",
        "极品灵石" to "渡劫保命、至宝材料、飞升接引"
    )
    /** 用途最低品阶门槛：返回所需最低灵石品阶名。 */
    fun minGradeForUse(use: String): String? = when (use) {
        "日常修炼", "阵法供能", "坊市交易" -> "下品灵石"
        "突破辅助", "高阶阵法", "法器温养" -> "中品灵石"
        "炼器核心", "炼丹核心", "大阵阵眼", "本命法宝祭炼" -> "上品灵石"
        "渡劫保命", "至宝材料", "飞升接引" -> "极品灵石"
        else -> null
    }
    /** 持有灵石是否满足某用途的品阶门槛（只看最高品阶，不看数量）。 */
    fun canUseFor(counts: Map<String, Int>, use: String): Boolean {
        val need = minGradeForUse(use) ?: return false
        val needIdx = spiritStoneGrades.indexOf(need)
        return spiritStoneGrades.withIndex().any { (i, g) -> i >= needIdx && (counts[g] ?: 0) > 0 }
    }

    fun spiritStoneTotalInLow(counts: Map<String, Int>): Long =
        counts.entries.sumOf { (name, count) ->
            (spiritStoneValueInLow[name] ?: 0L) * count.coerceAtLeast(0)
        }

    /** 灵石持有自动进位显示：按下品总量折算为最高品阶组合。 */
    fun formatSpiritStones(counts: Map<String, Int>): String {
        var rest = spiritStoneTotalInLow(counts)
        if (rest == 0L) return "无灵石"
        val parts = mutableListOf<String>()
        for (grade in spiritStoneGrades.asReversed()) {
            val unit = spiritStoneValueInLow.getValue(grade)
            val n = rest / unit
            if (n > 0) { parts += "$n$grade"; rest %= unit }
        }
        return parts.joinToString(" ")
    }

    /**
     * 灵石品阶兑换：把 fromGrade 的 amount 枚换成相邻高一阶（向上）或低一阶（向下）。
     * 返回 (扣除from数量, 获得to名称, 获得to数量)，不合法返回 null。资产守恒。
     */
    fun exchangeSpiritStone(fromGrade: String, amount: Int, upward: Boolean): Triple<Int, String, Int>? {
        val idx = spiritStoneGrades.indexOf(fromGrade)
        if (idx < 0 || amount <= 0) return null
        return if (upward) {
            if (idx == spiritStoneGrades.lastIndex) return null
            val cost = spiritStoneUpgradeCost.getValue(fromGrade)
            val gained = amount / cost
            if (gained <= 0) return null
            Triple((gained * cost).toInt(), spiritStoneGrades[idx + 1], gained.toInt())
        } else {
            if (idx == 0) return null
            val lower = spiritStoneGrades[idx - 1]
            val rate = spiritStoneUpgradeCost.getValue(lower)
            val gained = amount.toLong() * rate
            if (gained > Int.MAX_VALUE) return null
            Triple(amount, lower, gained.toInt())
        }
    }
}
