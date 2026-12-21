package com.wanshi.game.gate

// 市场交易结算门: 玩家/NPC 同一函数; 整数文守恒; 库存/金钱不负; 交易幂等防连点重复扣款
enum class TradeSide { BUY_FROM_SHOP, SELL_TO_SHOP }

data class ShopItem(
    val itemId: String,
    val basePriceWen: Long,      // 基准价(文), 合法 1..10_000_000
    val stock: Int,              // 店铺库存 >=0
    val dailyDemand: Int,        // 日需求量 >0, 供需定价分母
    val perishable: Boolean = false
)

data class Wallet(val wen: Long, val items: Map<String, Int> = emptyMap())

data class TradeRequest(
    val txnId: String,
    val side: TradeSide,
    val itemId: String,
    val qty: Int,
    val actorWen: Long,
    val actorItems: Map<String, Int>,
    val shopWen: Long,
    val distanceM: Double,       // 须走近柜台 <=3m, 禁隔空交易
    val shopOpen: Boolean,
    val affinity: Int,           // -100..100, 议价折扣
    val stolen: Boolean = false, // 赃物正规店铺拒收
    val alreadyDoneTxnIds: Set<String> = emptySet()
)

data class TradeResult(
    val ok: Boolean,
    val unitPriceWen: Long,
    val totalWen: Long,
    val taxWen: Long,
    val actorWenAfter: Long,
    val shopWenAfter: Long,
    val stockAfter: Int,
    val actorQtyAfter: Int,
    val violations: List<String>
)

object MarketTradeGate {
    const val MAX_QTY = 999
    const val TAX_PERMILLE = 30L          // 交易税 3%, 归官府/宗门, 从卖方所得扣
    const val MAX_DISTANCE_M = 3.0

    // 供需定价: 库存=日需求时=基准价; 缺货涨价封顶2倍, 积压降价封底0.5倍
    fun unitPrice(item: ShopItem, affinity: Int, side: TradeSide): Long {
        val ratio = item.stock.toDouble() / item.dailyDemand.toDouble() // 1.0 平衡
        val supplyFactor = (1.5 - 0.5 * ratio).coerceIn(0.5, 2.0)
        // 亲近度议价: 每10点1%, 封顶±8%; 买入打折/卖出加价同向利好熟客
        val haggle = (affinity.coerceIn(-100, 100) / 10).coerceIn(-8, 8)
        val haggleFactor = when (side) {
            TradeSide.BUY_FROM_SHOP -> 1.0 - haggle * 0.01
            TradeSide.SELL_TO_SHOP -> 0.6 + haggle * 0.01 // 店铺收购价基准六折
        }
        val p = Math.round(item.basePriceWen * supplyFactor * haggleFactor)
        return p.coerceAtLeast(1L)
    }

    fun auditCatalog(items: List<ShopItem>): List<String> {
        val v = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        for (it in items) {
            if (it.itemId.isBlank()) v += "BLANK_ITEM_ID"
            if (!seen.add(it.itemId)) v += "DUPLICATE_ITEM:${it.itemId}"
            if (it.basePriceWen !in 1..10_000_000L) v += "BAD_BASE_PRICE:${it.itemId}"
            if (it.stock < 0) v += "NEGATIVE_STOCK:${it.itemId}"
            if (it.dailyDemand <= 0) v += "BAD_DEMAND:${it.itemId}"
        }
        return v
    }

    fun trade(item: ShopItem, req: TradeRequest): TradeResult {
        fun reject(code: String) = TradeResult(
            false, 0, 0, 0, req.actorWen, req.shopWen, item.stock,
            req.actorItems[req.itemId] ?: 0, listOf(code)
        )
        if (req.txnId.isBlank()) return reject("BLANK_TXN")
        if (req.txnId in req.alreadyDoneTxnIds) return reject("DUPLICATE_TXN")
        if (req.itemId != item.itemId) return reject("ITEM_MISMATCH")
        if (auditCatalog(listOf(item)).isNotEmpty()) return reject("BAD_CATALOG")
        if (req.qty !in 1..MAX_QTY) return reject("BAD_QTY")
        if (req.actorWen < 0 || req.shopWen < 0) return reject("NEGATIVE_WALLET")
        if ((req.actorItems.values.any { it < 0 })) return reject("NEGATIVE_ITEMS")
        if (req.distanceM.isNaN() || req.distanceM > MAX_DISTANCE_M || req.distanceM < 0) return reject("TOO_FAR")
        if (!req.shopOpen) return reject("SHOP_CLOSED")
        if (req.side == TradeSide.SELL_TO_SHOP && req.stolen) return reject("STOLEN_REFUSED")

        val unit = unitPrice(item, req.affinity, req.side)
        val total = unit * req.qty
        val tax = total * TAX_PERMILLE / 1000
        val actorQty = req.actorItems[req.itemId] ?: 0
        return when (req.side) {
            TradeSide.BUY_FROM_SHOP -> {
                if (item.stock < req.qty) return reject("OUT_OF_STOCK")
                if (req.actorWen < total) return reject("INSUFFICIENT_FUNDS")
                // 买家付 total, 店铺得 total-tax, 税归官府: actor+shop+tax 守恒
                TradeResult(true, unit, total, tax,
                    req.actorWen - total, req.shopWen + (total - tax),
                    item.stock - req.qty, actorQty + req.qty, emptyList())
            }
            TradeSide.SELL_TO_SHOP -> {
                if (actorQty < req.qty) return reject("NOT_OWNED")
                val payout = total - tax
                // 店铺付全款 total: 卖家得 payout, 税归官府, actor+shop+tax 守恒(与买入同口径)
                if (req.shopWen < total) return reject("SHOP_NO_FUNDS")
                TradeResult(true, unit, total, tax,
                    req.actorWen + payout, req.shopWen - total,
                    item.stock + req.qty, actorQty - req.qty, emptyList())
            }
        }
    }
}
