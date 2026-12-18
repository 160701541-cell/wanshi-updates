package com.wanshi.game

import kotlin.math.max

/**
 * P4.4 产业链与区域市场价差：同一商品在柳溪镇、青河县、临江府与
 * 修仙坊市有确定性区域价格系数（产地便宜、销地贵），叠加在
 * P4.1 集市日/节令与 P3.6 回响已经驱动的镇上市场价之上。
 *
 * 防无限套利的三道闸：
 * - 价格钳制：区域价始终钳制在 [base/2, base*2]，与 P0.4 同界；
 *   卖出仍只按区域价的六成上下回收（P4.3 议价至多 68%）。
 * - 库存压力：某地某货库存堆高时系数自动回落，倾销越卖越便宜。
 * - 运输成本：长途雇车车资、耗时体力与易腐损耗（见 WorldEngine
 *   旅行结算）使价差套利有真实成本；商人现钱与每日补货/消耗
 *   也给单日吞吐设了上限。
 *
 * 产业链（原料采集→加工→成品出售）在 ActionRules.craftRecipes：
 * 草药→止血散、木料→家具、铁矿石→钢锭→铁剑、木料+兽皮→猎弓，
 * 高阶环节需 P4.3 制作熟练度解锁，各环节库存守恒可核算。
 */
object RegionalMarkets {
    const val TOWN = "柳溪镇"
    const val COUNTY = "青河县"
    const val PREFECTURE = "临江府"
    const val FAIR = "修仙坊市"

    val regions = listOf(TOWN, COUNTY, PREFECTURE, FAIR) + Regions.newRegions

    /** Which regional market a shop location belongs to. */
    fun regionOf(location: String): String = when (location) {
        COUNTY -> COUNTY
        PREFECTURE -> PREFECTURE
        Regions.NORTH -> Regions.NORTH
        Regions.SOUTH -> Regions.SOUTH
        Regions.EAST -> Regions.EAST
        FAIR, "静室" -> FAIR
        else -> TOWN
    }

    /**
     * Deterministic regional coefficient (percent of the town market
     * price) by item category: grain/timber/ore are cheap where they
     * are produced (county), medicine/furniture/metal dear where they
     * are consumed (prefecture).
     */
    fun coefficientPercent(region: String, category: String): Int = when (region) {
        COUNTY -> when (category) {
            "粮食" -> 80
            "食物", "食材" -> 85
            "木材", "建材" -> 75
            "矿料" -> 80
            "药材" -> 110
            "药品" -> 115
            "家具" -> 105
            "金属" -> 95
            else -> 100
        }
        PREFECTURE -> when (category) {
            "粮食" -> 115
            "食物", "食材", "肉类", "水产" -> 120
            "药材" -> 170
            "药品", "丹药" -> 185
            "家具" -> 185
            "木材", "建材" -> 120
            "矿料" -> 125
            "金属" -> 185
            "兵器", "护具" -> 150
            "文具", "典籍" -> 130
            "器具", "工具", "农具" -> 130
            else -> 120
        }
        // P4.9 百州特产产地便宜、销地贵，仍受 [base/2, base*2] 钳制。
        Regions.NORTH -> when (category) {
            "材料", "原料", "牲畜", "矿料" -> 70
            "肉类" -> 80
            "粮食", "食物", "食材", "蔬菜", "水果" -> 160
            "药材", "药品", "布料", "衣物" -> 150
            else -> 120
        }
        Regions.SOUTH -> when (category) {
            "药材", "药品", "丹药", "灵药" -> 65
            "粮食", "食物" -> 130
            "金属", "兵器", "护具" -> 150
            else -> 110
        }
        Regions.EAST -> when (category) {
            "水产", "调料", "饰品材料" -> 70
            "粮食", "木材", "建材" -> 140
            "药材", "布料" -> 130
            else -> 110
        }
        FAIR -> when (category) {
            "药材", "灵药", "灵材" -> 140
            "丹药", "修行材料", "修行用品", "符箓", "法器", "法器材料" -> 100
            else -> 110
        }
        else -> 100
    }

    /** Stock pressure: a flooded local market pays less for more. */
    fun stockPressurePercent(stockCount: Int): Int = when {
        stockCount >= 20 -> -40
        stockCount >= 10 -> -20
        else -> 0
    }

    /**
     * Regional unit price before P4.3 bargaining: town market price
     * (already clamped by P0.4) scaled by region and stock pressure,
     * then clamped again to [base/2, base*2] so no coefficient stack
     * (season + echo + region) can mint silver.
     */
    fun regionalPrice(
        state: GameState, location: String, definition: ItemDefinition,
        stockCount: Int = 0
    ): Int {
        val townPrice = ActionRules.safeUnitPrice(state, definition)
        val percent = max(
            50,
            coefficientPercent(regionOf(location), definition.category) +
                stockPressurePercent(stockCount)
        )
        val scaled = townPrice.toLong() *
            percent.coerceIn(PriceGuard.MIN_PERCENT, PriceGuard.MAX_PERCENT) / 100
        return PriceGuard.clampUnitPrice(scaled, definition.basePrice)
    }

    /** What a merchant at [location] pays per unit, bargaining included. */
    fun sellPriceAt(state: GameState, location: String, definition: ItemDefinition): Int =
        Skills.sellUnitPrice(state, regionalPrice(state, location, definition))

    /** What buying one unit at [location] costs, bargaining included. */
    fun buyPriceAt(state: GameState, location: String, definition: ItemDefinition): Int =
        Skills.buyUnitPrice(state, regionalPrice(state, location, definition))

    /**
     * Round-trip cart fare between two places (0 when no road is
     * known): the transport cost a 贩运 run must beat before any
     * regional margin is real profit.
     */
    fun roundTripFare(from: String, to: String): Int {
        val minutes = Travel.baseMinutes(from, to) ?: return 0
        return Travel.plan(minutes, Travel.Mode.CART).silver * 2
    }

    /**
     * Best-case unit margin buying in [buyLocation] and selling in
     * [sellLocation], before transport. Bounded by the price clamp
     * and the 60-68% sellback ratio; tests pin the bound.
     */
    fun unitMargin(
        state: GameState, buyLocation: String, sellLocation: String,
        definition: ItemDefinition
    ): Int = sellPriceAt(state, sellLocation, definition) -
        buyPriceAt(state, buyLocation, definition)

    /** Sample comparison lines for the bag/market UI. */
    fun comparisonLines(state: GameState): List<String> {
        val samples = listOf("白米", "木料", "止血散", "木桌", "钢锭")
        val lines = mutableListOf<String>()
        samples.forEach { name ->
            val definition = ItemCatalog.find(name) ?: return@forEach
            lines += name + "收购价：镇上" + sellPriceAt(state, "集市", definition) +
                " · 青河县" + sellPriceAt(state, COUNTY, definition) +
                " · 临江府" + sellPriceAt(state, PREFECTURE, definition) + "两"
        }
        lines += "百州特产：北境兽皮收购价" +
            (ItemCatalog.find("兽皮")?.let { sellPriceAt(state, Regions.NORTH, it) } ?: 0) +
            "两（府城" +
            (ItemCatalog.find("兽皮")?.let { sellPriceAt(state, PREFECTURE, it) } ?: 0) +
            "两）；南疆药材、东海渔获同理产地便宜。"
        lines += "修仙坊市只收修行物资；长途贩运要算雇车车资、耗时与易腐损耗，库存堆高收购价会回落。"
        return lines
    }
}
