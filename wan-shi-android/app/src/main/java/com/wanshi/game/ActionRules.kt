package com.wanshi.game

import kotlin.math.max

/**
 * P0.4 asset conservation and location gates.
 *
 * Every resource-changing action validates first and settles second:
 * a rejected action mutates nothing, spends no time and costs no
 * stamina. Trade and crafting settlement live here as pure Kotlin so
 * the conservation rules (silver, stock, inventory and merchant wealth
 * move in exactly matching amounts) are unit-testable without the UI.
 * Re-submitting the same command re-validates against the post-trade
 * state, so a duplicate submission can never settle twice on the same
 * assets; it either trades again legitimately or is rejected.
 */
object ActionRules {

    /** 银钱钳顶：与 Int 存档类型留足余量，超顶拒成交而非截断（截断=铸币/吞钱）。 */
    const val SILVER_CAP = 999_999_999L

    // ---- generic gates -------------------------------------------------

    /**
     * Rejection reason for a location/stamina gated action, or null when
     * the action may proceed. [locationHint] is shown verbatim on a
     * wrong-location rejection.
     */
    fun gateRejection(
        state: GameState,
        allowedLocations: Set<String>,
        minStamina: Int,
        locationHint: String,
        actionLabel: String
    ): String? = when {
        state.location !in allowedLocations -> locationHint
        state.stamina < minStamina ->
            "体力不足（需要" + minStamina + "，现有" + state.stamina + "），无法" + actionLabel + "。先休息恢复体力。"
        else -> null
    }

    /** Stamina a journey of [minutes] costs; also the gate threshold. */
    fun travelStaminaCost(minutes: Int): Int = max(1, minutes / 12)

    fun travelRejection(state: GameState, destination: String, minutes: Int): String? {
        val cost = travelStaminaCost(minutes)
        return if (state.stamina < cost)
            "体力不足（前往" + destination + "需要" + cost + "，现有" + state.stamina + "），先休息再赶路。"
        else null
    }

    // ---- NPC schedule (single source of truth for presence) ------------

    /**
     * Where an NPC's daily schedule puts them at [hour]. The hourly
     * simulation and the merchant-presence gate both use this, so a
     * merchant is present exactly when their schedule says they are at
     * work — never teleported to wherever the player happens to trade.
     */
    fun scheduledLocation(person: PersonState, hour: Int): String {
        val h = hour % 24
        return when {
            h in 21..23 || h in 0..4 -> when (person.occupation) {
                "县城商贩" -> "青河县"
                "府城商贩" -> "临江府"
                "修士商贩" -> "修仙坊市"
                "边塞商贩", "边军守卒" -> "北境边塞"
                "药谷医者", "采药人" -> "南疆药谷"
                "渔港商贩", "船老大" -> "东海渔港"
                else -> "住处"
            }
            person.occupation == "农户" && h in 5..11 -> "镇外田地"
            person.occupation == "渔户" && h in 5..17 -> "溪边"
            person.occupation == "药农" && h in 5..17 -> "镇外田地"
            person.occupation == "猎户" && h in 6..17 -> "山林"
            person.occupation == "商贩" && h in 7..17 -> "集市"
            person.occupation == "修士商贩" && h in 8..20 -> "修仙坊市"
            person.occupation == "县城商贩" && h in 8..18 -> "青河县"
            person.occupation == "府城商贩" && h in 8..19 -> "临江府"
            person.occupation == "边塞商贩" && h in 8..18 -> "北境边塞"
            person.occupation == "边军守卒" && h in 5..20 -> "北境边塞"
            person.occupation == "药谷医者" && h in 8..17 -> "南疆药谷"
            person.occupation == "采药人" && h in 5..17 -> "南疆药谷"
            person.occupation == "渔港商贩" && h in 7..18 -> "东海渔港"
            person.occupation == "船老大" && h in 5..18 -> "东海渔港"
            person.occupation == "工匠" && h in 8..17 -> "作坊"
            person.occupation == "医者" && h in 8..17 -> "医馆"
            person.occupation == "读书人" && h in 5..11 -> "书斋"
            person.occupation == "修士" && h in 5..7 -> "静室"
            // 区域 NPC 非营业时段仍留在本区域，不瞬移回柳溪镇。
            person.occupation in listOf("边塞商贩", "边军守卒") -> "北境边塞"
            person.occupation in listOf("药谷医者", "采药人") -> "南疆药谷"
            person.occupation in listOf("渔港商贩", "船老大") -> "东海渔港"
            person.occupation == "县城商贩" -> "青河县"
            person.occupation == "府城商贩" -> "临江府"
            person.occupation == "修士商贩" -> "修仙坊市"
            person.occupation == "化形妖修" -> "山林"
            // 表外/人口池职业回本区域，不瞬移柳溪镇；本地职业 region 即柳溪镇。
            else -> Professions.regionOf(person.occupation)
        }
    }

    // ---- shops and trade ----------------------------------------------

    data class Shop(
        val location: String,
        val merchantId: String,
        val openHours: IntRange,
        val hoursText: String,
        /** Item categories this shop will buy back from the player. */
        val buybackCategories: Set<String>
    )

    private val mundaneCategories = setOf(
        "食物", "粮食", "食材", "调料", "肉类", "水产", "蔬菜", "水果", "干货",
        "饮品", "木材", "建材", "布料", "原料", "衣物", "器具", "文具",
        "货币", "票据", "饰品", "香料", "材料", "矿料", "药材", "家具",
        "工具", "工具材料", "农具", "兵器", "护具", "金属", "燃料", "油料",
        "日用品", "妆饰", "织物", "照明用品", "饰品材料"
    )
    private val cultivationCategories = setOf(
        "修行材料", "灵石", "丹药", "修行用品", "灵药", "灵材", "法器材料",
        "符箓", "法器", "功法", "典籍"
    )

    val shops: Map<String, Shop> = listOf(
        Shop("集市", "npc_vendor", 7..17, "07:00至17:59", mundaneCategories),
        Shop("医馆", "npc_healer", 8..17, "08:00至17:59", setOf("药材", "药品", "丹药")),
        Shop(
            "作坊", "npc_craftsman", 8..17, "08:00至17:59",
            setOf("木材", "家具", "器具", "工具", "工具材料", "农具", "兵器", "护具", "材料", "牲畜", "矿料", "金属", "建材")
        ),
        Shop("书斋", "npc_scholar", 8..11, "08:00至11:59", setOf("文具", "典籍")),
        Shop("静室", "npc_cultivator", 5..7, "清晨05:00至07:59", cultivationCategories),
        Shop("修仙坊市", "npc_fair_keeper", 8..20, "08:00至20:59", cultivationCategories),
        Shop("青河县", "npc_county_merchant", 8..18, "08:00至18:59", mundaneCategories),
        Shop("临江府", "npc_prefecture_merchant", 8..19, "08:00至19:59", mundaneCategories),
        Shop("北境边塞", "npc_border_merchant", 8..18, "08:00至18:59", mundaneCategories),
        Shop("南疆药谷", "npc_valley_healer", 8..17, "08:00至17:59", setOf("药材", "药品", "丹药", "灵药")),
        Shop("东海渔港", "npc_port_merchant", 7..18, "07:00至18:59", mundaneCategories)
    ).associateBy { it.location }

    /**
     * Unit price actually charged. Stored market prices drift within
     * roughly 0.8x-1.5x of base; clamping to [base/2, base*2] keeps a
     * corrupted or legacy save (zero/negative/huge price) from ever
     * minting silver on a purchase or a sale.
     */
    fun safeUnitPrice(state: GameState, definition: ItemDefinition): Int {
        val stored = state.marketPrices[definition.name] ?: definition.basePrice
        return PriceGuard.clampUnitPrice(stored.toLong(), definition.basePrice)
    }

    private fun stockMap(state: GameState, shop: Shop): MutableMap<String, Int> =
        if (shop.location == "集市") state.marketStock else state.specialtyMarketStock

    private fun stockKey(shop: Shop, item: String): String =
        if (shop.location == "集市") item else shop.location + "::" + item

    /** Current shop stock of [item] (P1.4 credit purchases share this). */
    fun shopStockCount(state: GameState, shop: Shop, item: String): Int =
        (stockMap(state, shop)[stockKey(shop, item)] ?: 0).coerceAtLeast(0)

    /** Adjust shop stock by [delta], never below zero. */
    fun changeShopStock(state: GameState, shop: Shop, item: String, delta: Int) {
        val stock = stockMap(state, shop)
        val key = stockKey(shop, item)
        stock[key] = ((stock[key] ?: 0).coerceAtLeast(0) + delta).coerceAtLeast(0)
    }

    /**
     * Validate a buy/sell without mutating anything. Returns the
     * rejection reason, or null when [settleTrade] may proceed.
     * [buying] distinguishes 买/购买 from 卖/出售.
     */
    fun tradeRejection(state: GameState, buying: Boolean, item: String, quantity: Int): String? {
        val shop = shops[state.location]
            ?: return "这里没有对外营业的商铺。可交易地点：集市、医馆、作坊、书斋、青河县、临江府、北境边塞、南疆药谷、东海渔港；修士静室仅在清晨接待，修仙坊市售卖修行物资。"
        val merchant = state.people.firstOrNull { it.id == shop.merchantId }
            ?: return "店主不在店内，暂时无法交易。"
        if (state.hour !in shop.openHours)
            return merchant.name + "此时已经歇业，营业时间为" + shop.hoursText + "。"
        if (scheduledLocation(merchant, state.hour) != shop.location)
            return merchant.name + "暂时不在店内，当前所在：" + scheduledLocation(merchant, state.hour) + "。"
        val definition = ItemCatalog.find(item)
        if (quantity <= 0 || quantity > 99 || definition == null || !definition.tradable)
            return "商品名称或数量无效。请使用物品图鉴中的可交易商品，数量为1至99。"
        val shopStock = shopStockCount(state, shop, item)
        val unitPrice = HumanNature.adjustPrice(state, merchant, true, Skills.buyUnitPrice(
            state, RegionalMarkets.regionalPrice(state, shop.location, definition, shopStock)
        ))
        return if (buying) {
            val stock = (stockMap(state, shop)[stockKey(shop, item)] ?: 0).coerceAtLeast(0)
            val total = unitPrice.toLong() * quantity
            when {
                // 满包只拦买入新增种类; 使用/装备/卸下/卖出永不因满包禁用
                ItemUse.bagFullForNewKind(state, item) ->
                    "行囊已装满 " + ItemUse.MAX_KINDS + " 种物品，先卖掉或用掉一些再买。"
                stock < quantity ->
                    merchant.name + "这里的" + item + "库存不足，现有" + stock + "份。"
                state.silver.toLong() < total ->
                    "买下这些" + item + "需要" + total + "两，你目前只有" + state.silver + "两。"
                merchant.wealth.toLong() + total > SILVER_CAP ->
                    merchant.name + "钱柜已满，这笔生意做不下，换一家或少买些。"
                else -> null
            }
        } else {
            val owned = (state.inventory[item] ?: 0).coerceAtLeast(0)
            val sellPrice = HumanNature.adjustPrice(state, merchant, false, Skills.sellUnitPrice(
                state, RegionalMarkets.regionalPrice(state, shop.location, definition, shopStock)
            ))
            val total = sellPrice.toLong() * quantity
            when {
                definition.category !in shop.buybackCategories ->
                    merchant.name + "不收" + item + "这类货物，换个对口的商铺试试。"
                owned < quantity ->
                    "你只有" + owned + "份" + item + "，无法出售" + quantity + "份。"
                merchant.wealth.toLong() < total ->
                    merchant.name + "手头现钱不足，暂时收不起这批货。"
                state.silver.toLong() + total > SILVER_CAP ->
                    "你钱袋已满（上限" + SILVER_CAP + "两），先花掉或存进钱庄再卖。"
                else -> null
            }
        }
    }

    /** 贪婪商家坑人记入因果账本：他欠你一个交代（同日只记一笔）。 */
    private fun noteTradeGrievance(state: GameState, merchant: PersonState, buying: Boolean) {
        val pct = HumanNature.pricePercent(state, merchant, buying)
        val cheated = if (buying) pct >= 15 else pct <= -15
        if (!cheated) return
        val today = Relationships.absoluteDay(state)
        val already = HumanNature.entries(state).any {
            it.kind == "交易坑骗" && it.actorId == merchant.id && it.day == today
        }
        if (already) return
        HumanNature.recordToPlayer(
            state, merchant, "交易坑骗", -kotlin.math.abs(pct),
            merchant.name + "仗着" + HumanNature.traitsOf(state, merchant).archetype() +
                "的性子，在价钱上狠狠坑了你一笔"
        )
    }

    /**
     * Settle a buy/sell atomically: re-validates first, so calling this
     * twice with the same arguments can only spend the same silver or
     * goods once. On success silver, shop stock, inventory and merchant
     * wealth move by exactly matching amounts.
     */
    fun settleTrade(state: GameState, buying: Boolean, item: String, quantity: Int): ActionOutcome {
        tradeRejection(state, buying, item, quantity)?.let {
            return ActionOutcome(it, 0, false)
        }
        val shop = shops.getValue(state.location)
        val merchant = state.people.first { it.id == shop.merchantId }
        // Keep the merchant's recorded location in step with their
        // schedule; presence was validated against the schedule above.
        merchant.location = shop.location
        val definition = ItemCatalog.find(item)!!
        val unitPrice = HumanNature.adjustPrice(state, merchant, true, Skills.buyUnitPrice(
            state, RegionalMarkets.regionalPrice(
                state, shop.location, definition, shopStockCount(state, shop, item)
            )
        ))
        val stock = stockMap(state, shop)
        val key = stockKey(shop, item)
        val currentStock = (stock[key] ?: 0).coerceAtLeast(0)
        return if (buying) {
            val totalLong = PriceGuard.totalPrice(unitPrice, quantity)
            if (!PriceGuard.totalFitsInt(totalLong)) {
                return ActionOutcome("这批货总价超出可结算上限，无法成交。", 0, false)
            }
            val total = totalLong.toInt()
            // 复检钳顶（防绕过 tradeRejection 直调）：超顶整笔不动
            if (merchant.wealth.toLong() + total > SILVER_CAP)
                return ActionOutcome(merchant.name + "钱柜已满，这笔生意做不下。", 0, false)
            state.silver -= total
            stock[key] = currentStock - quantity
            state.inventory[item] = (state.inventory[item] ?: 0).coerceAtLeast(0) + quantity
            merchant.wealth += total
            // economy-0044：主买卖接价格冲击，大宗买入抬价（有界
            // [base/2, base*2]、单次≤5%，同摆摊/订单口径）。
            MarketTrade.applyPriceImpact(state, definition, quantity, buying = true)
            noteTradeGrievance(state, merchant, true)
            state.journal.add(0, "在" + state.location + "向" + merchant.name + "买入" + item + quantity + "份，花费" + total + "两。")
            ActionOutcome(
                "交易成功：向" + merchant.name + "买入" + item + "×" + quantity +
                    "，单价" + unitPrice + "两，共支付" + total + "两。" +
                    Skills.gainText(state, Skills.TRADE, 1),
                5 + quantity, true
            )
        } else {
            val owned = (state.inventory[item] ?: 0).coerceAtLeast(0)
            val sellPrice = HumanNature.adjustPrice(state, merchant, false, Skills.sellUnitPrice(
                state, RegionalMarkets.regionalPrice(
                    state, shop.location, definition, currentStock
                )
            ))
            val totalLong = PriceGuard.totalPrice(sellPrice, quantity)
            if (!PriceGuard.totalFitsInt(totalLong)) {
                return ActionOutcome("这批货总价超出可结算上限，无法成交。", 0, false)
            }
            val total = totalLong.toInt()
            if (state.silver.toLong() + total > SILVER_CAP)
                return ActionOutcome("你钱袋已满（上限" + SILVER_CAP + "两），先花掉或存进钱庄再卖。", 0, false)
            state.inventory[item] = owned - quantity
            state.silver += total
            merchant.wealth -= total
            // economy-0044：大宗卖出压价，倾销越卖越便宜（有界同上）。
            MarketTrade.applyPriceImpact(state, definition, quantity, buying = false)
            noteTradeGrievance(state, merchant, false)
            stock[key] = currentStock + quantity
            state.journal.add(0, "在" + state.location + "向" + merchant.name + "卖出" + item + quantity + "份，收入" + total + "两。")
            ActionOutcome(
                "交易成功：向" + merchant.name + "卖出" + item + "×" + quantity +
                    "，单价" + sellPrice + "两，共收入" + total + "两。" +
                    Skills.gainText(state, Skills.TRADE, 1),
                5 + quantity, true
            )
        }
    }

    // ---- crafting ------------------------------------------------------

    data class Recipe(
        val materials: Map<String, Int>, val location: String, val minutes: Int,
        /** P4.3 制作熟练度等级门槛（0 生疏即可，2 熟练，3 精通）。 */
        val minCraftLevel: Int = 0
    )

    const val CRAFT_STAMINA_COST = 12

    val craftRecipes: Map<String, Recipe> = mapOf(
        "木凳" to Recipe(mapOf("木料" to 3), "作坊", 120),
        "木盆" to Recipe(mapOf("木料" to 2), "作坊", 120),
        "竹篮" to Recipe(mapOf("竹材" to 3), "作坊", 120),
        "木椅" to Recipe(mapOf("木料" to 3), "作坊", 120),
        "木桌" to Recipe(mapOf("木料" to 5), "作坊", 120),
        "木箱" to Recipe(mapOf("木料" to 4), "作坊", 120),
        "木床" to Recipe(mapOf("木料" to 10), "作坊", 120),
        "止血散" to Recipe(mapOf("止血草" to 2, "常见草药" to 1), "医馆", 90),
        // P4.4 产业链：铁矿石→钢锭→铁剑、木料+兽皮→猎弓，
        // 高阶加工需制作熟练度，成品在临江府有区域溢价。
        "钢锭" to Recipe(mapOf("铁矿石" to 6, "木料" to 2), "作坊", 180, minCraftLevel = 2),
        // line-mine 冶炼补链：燃料统一木炭（接炭窑），材料价<成品价防套利：
        // 生铁8+3<15、铜锭24+3<28、银锭110+6<120、金锭180+6<220。
        // 青铜锭铜锭28+锡矿石15+木炭3=46>36倒挂，不设配方待价格校准。
        "生铁" to Recipe(mapOf("铁矿石" to 1, "木炭" to 1), "作坊", 120, minCraftLevel = 1),
        "铜锭" to Recipe(mapOf("铜矿石" to 2, "木炭" to 1), "作坊", 150, minCraftLevel = 2),
        "银锭" to Recipe(mapOf("银矿石" to 2, "木炭" to 2), "作坊", 180, minCraftLevel = 3),
        "金锭" to Recipe(mapOf("金矿石" to 2, "木炭" to 2), "作坊", 180, minCraftLevel = 3),
        "猎弓" to Recipe(mapOf("木料" to 4, "兽皮" to 1), "作坊", 180, minCraftLevel = 2),
        "铁剑" to Recipe(mapOf("钢锭" to 1, "木料" to 1), "作坊", 240, minCraftLevel = 3)
    )

    /** Validate crafting [product] without mutating anything. */
    fun craftRejection(state: GameState, product: String): String? {
        val recipe = craftRecipes[product]
            ?: return "暂未掌握" + product + "的制作配方。可制作：" + craftRecipes.keys.joinToString("、") + "。"
        if (state.location != recipe.location)
            return "制作" + product + "需要在" + recipe.location + "进行，你现在在" + state.location + "。"
        if (Skills.levelOf(state, Skills.CRAFT) < recipe.minCraftLevel)
            return "制作" + product + "需制作熟练度达到" +
                Skills.levelName(recipe.minCraftLevel) + "，你现在是" +
                Skills.levelLabel(Skills.points(state, Skills.CRAFT)) +
                "。先多做些寻常活计练手。"
        if (state.stamina < CRAFT_STAMINA_COST)
            return "体力不足（需要" + CRAFT_STAMINA_COST + "，现有" + state.stamina + "），无法制作" + product + "。先休息恢复体力。"
        val missing = recipe.materials.entries.firstOrNull { (item, count) ->
            (state.inventory[item] ?: 0).coerceAtLeast(0) < count
        }
        if (missing != null)
            return "材料不足：" + missing.key + "需要" + missing.value +
                "份，现有" + (state.inventory[missing.key] ?: 0).coerceAtLeast(0) + "份。"
        return null
    }

    /**
     * Settle crafting atomically: re-validates first, then consumes
     * exactly the recipe materials and produces exactly one product.
     */
    fun settleCraft(state: GameState, product: String): ActionOutcome {
        craftRejection(state, product)?.let { return ActionOutcome(it, 0, false) }
        val recipe = craftRecipes.getValue(product)
        recipe.materials.forEach { (item, count) ->
            state.inventory[item] = (state.inventory[item] ?: 0).coerceAtLeast(0) - count
        }
        state.inventory[product] = (state.inventory[product] ?: 0).coerceAtLeast(0) + 1
        state.journal.add(0, "你在" + state.location + "制作了" + product + "。")
        return ActionOutcome(
            "制作完成：获得" + product + "×1。" + Skills.gainText(state, Skills.CRAFT, 3),
            Skills.craftMinutes(state, recipe.minutes), true, -CRAFT_STAMINA_COST
        )
    }
}
