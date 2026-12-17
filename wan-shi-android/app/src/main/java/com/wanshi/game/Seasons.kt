package com.wanshi.game

/**
 * P4.1 节令与农时/集市日：季节、农时阶段、节日祭祀与集市日全部由
 * 游戏日期确定性推导（一年 360 天、一月 30 天，与
 * [Relationships.absoluteDay] 一致），旧存档无需迁移即可算出，
 * 不新增任何持久化状态，因此不存在重复结算问题。
 *
 * 驱动的真实系统：
 * - 采集收益：当令物产多收一份（见 [gatherBonus]），不当令不加。
 * - 家人农户收入：秋收季增收、冬藏季减收（见 FamilyLife）。
 * - 市场：集市日（每五日一集）农货供应增加、价格目标下调；
 *   节日需求上升、价格目标上调；价格始终钳制在 [base/2, base*2]，
 *   与 P3.6 回响的价格调整叠加也不会失控（见 WorldEngine 日结算）。
 * - NPC 行为：节日当天清晨心情转好，集市日商贩活动文案不同。
 */
object Seasons {
    enum class Season(val label: String) {
        SPRING("春"), SUMMER("夏"), AUTUMN("秋"), WINTER("冬")
    }

    data class Info(
        val season: Season,
        /** 农时阶段：春耕 / 夏耘 / 秋收 / 冬藏。 */
        val phase: String,
        /** 当日节日/祭祀名，非节日为 null。 */
        val festival: String?,
        val isMarketDay: Boolean,
        /** 距下一个集市日的天数，0 表示今日开集。 */
        val daysToMarket: Int
    )

    /** 集市周期：每五日一集。 */
    const val MARKET_PERIOD = 5

    fun seasonOf(month: Int): Season = when (((month - 1) % 12 + 12) % 12 + 1) {
        3, 4, 5 -> Season.SPRING
        6, 7, 8 -> Season.SUMMER
        9, 10, 11 -> Season.AUTUMN
        else -> Season.WINTER
    }

    fun phaseOf(season: Season): String = when (season) {
        Season.SPRING -> "春耕"
        Season.SUMMER -> "夏耘"
        Season.AUTUMN -> "秋收"
        Season.WINTER -> "冬藏"
    }

    /** 固定节日/祭祀日（月 to 日）。 */
    private val festivals = mapOf(
        (1 to 1) to "元日",
        (2 to 15) to "花朝节",
        (3 to 15) to "春社祭",
        (5 to 5) to "端午",
        (8 to 15) to "中秋",
        (10 to 15) to "秋社祭",
        (12 to 30) to "除夕"
    )

    fun festivalOf(month: Int, day: Int): String? = festivals[month to day]

    /** 与 Relationships.absoluteDay 相同的绝对天数（1286 年为元年）。 */
    fun absoluteDay(year: Int, month: Int, day: Int): Long =
        (year - 1286) * 360L + (month - 1) * 30L + day

    fun isMarketDay(absoluteDay: Long): Boolean =
        ((absoluteDay % MARKET_PERIOD) + MARKET_PERIOD) % MARKET_PERIOD == 0L

    fun daysToMarket(absoluteDay: Long): Int {
        val remainder = (((absoluteDay % MARKET_PERIOD) + MARKET_PERIOD) % MARKET_PERIOD).toInt()
        return if (remainder == 0) 0 else MARKET_PERIOD - remainder
    }

    fun of(year: Int, month: Int, day: Int): Info {
        val season = seasonOf(month)
        val absolute = absoluteDay(year, month, day)
        return Info(
            season = season,
            phase = phaseOf(season),
            festival = festivalOf(month, day),
            isMarketDay = isMarketDay(absolute),
            daysToMarket = daysToMarket(absolute)
        )
    }

    fun of(state: GameState): Info = of(state.year, state.month, state.day)

    /** 由绝对天数反推月份（FamilyLife 日结算只有绝对天数可用）。 */
    fun monthOfAbsoluteDay(absoluteDay: Long): Int {
        val dayOfYear = (((absoluteDay - 1) % 360) + 360) % 360
        return (dayOfYear / 30).toInt() + 1
    }

    /**
     * 当令采集加成：只在已有收获时多收一份，不把空手变成有获。
     * kind 取 "herb"（采药）/ "fish"（捕鱼）/ "hunt"（狩猎）/ "wood"（伐木）。
     */
    fun gatherBonus(season: Season, kind: String): Int = when (kind) {
        "herb" -> if (season == Season.SPRING || season == Season.SUMMER) 1 else 0
        "fish" -> if (season == Season.SUMMER || season == Season.AUTUMN) 1 else 0
        "hunt" -> if (season == Season.AUTUMN) 1 else 0
        "wood" -> if (season == Season.WINTER) 1 else 0
        else -> 0
    }

    /** 家人务农收入的季节修正（两/日）：秋收增、春耕微增、冬藏减。 */
    fun farmIncomeDelta(season: Season): Int = when (season) {
        Season.AUTUMN -> 2
        Season.SPRING -> 1
        Season.WINTER -> -1
        Season.SUMMER -> 0
    }

    /**
     * 市场价格目标的季节/集市/节日修正（百分比）：集市日供应足
     * 价格回落，节日需求旺价格上浮；调用方仍须钳制最终价格。
     */
    fun priceTargetPercent(info: Info): Int {
        var percent = 100
        if (info.isMarketDay) percent -= 10
        if (info.festival != null) percent += 10
        if (info.season == Season.WINTER) percent += 5
        if (info.season == Season.AUTUMN) percent -= 5
        return percent
    }

    /** 集市日农货额外供应份数（每位农户）。 */
    fun marketSupplyBonus(info: Info): Int = if (info.isMarketDay) 2 else 0

    fun summary(state: GameState): String {
        val info = of(state)
        val festivalText = info.festival?.let { "，今日" + it } ?: ""
        val marketText = if (info.isMarketDay) "今日开集"
            else "距集市日还有" + info.daysToMarket + "天"
        return "时令：" + info.season.label + "季 · " + info.phase + festivalText + "；" + marketText + "。"
    }
}
