package com.wanshi.game.gate

/**
 * 统一入包门（inventory-storage-spec-1700 第一片，stage 未合入）。
 * 现状：MAX_KINDS=60 只在买入查（ActionRules.tradeRejection），
 * 制作/采集/战利/赠礼/任务奖励等直写 inventory 全绕过，满包照塞；
 * weight 字段有值但无求和/上限。本门整类收口：所有入包走 add，
 * 格子（每格堆叠 99、共 60 格）+ 负重（30.0kg）双门整批原子，
 * 拒绝不改任何件数。旧档超容不没收，仅冻结新增直至降回上限内。
 * weightOf 由接线方传 ItemCatalog 查表；查不到（null）拒绝入包，
 * 防未知大件绕过负重——接线前须审计非目录物品清单。
 */
object InventoryStore {
    const val MAX_SLOTS = 60
    const val STACK_PER_SLOT = 99
    const val MAX_WEIGHT_KG = 30.0
    private const val EPS = 1e-9

    sealed class Result {
        object Ok : Result()
        data class Rejected(val reason: String) : Result()
    }

    /** 占用格：Σ ceil(件数/99)，非正件数不占格。 */
    fun slotsUsed(inventory: Map<String, Int>): Int =
        inventory.values.filter { it > 0 }
            .sumOf { (it.toLong() + STACK_PER_SLOT - 1) / STACK_PER_SLOT }
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    /** 行囊负重 kg；任一持有物查不到重量或重量非法返回 null（不可判定）。 */
    fun weightKg(inventory: Map<String, Int>, weightOf: (String) -> Double?): Double? {
        var total = 0.0
        for ((item, count) in inventory) {
            if (count <= 0) continue
            val w = weightOf(item) ?: return null
            if (!w.isFinite() || w < 0.0) return null
            total += w * count
            if (!total.isFinite()) return null
        }
        return total
    }

    fun canAdd(
        inventory: Map<String, Int>,
        item: String,
        quantity: Int,
        weightOf: (String) -> Double?
    ): Result {
        if (item.isBlank()) return Result.Rejected("物品名为空，无法入包。")
        if (quantity <= 0) return Result.Rejected("入包数量须为正数。")
        val unitWeight = weightOf(item)
            ?: return Result.Rejected(item + "不在物品目录中，无法判定负重，暂不能入包。")
        if (!unitWeight.isFinite() || unitWeight < 0.0)
            return Result.Rejected(item + "重量数据异常，暂不能入包。")
        val currentSlots = slotsUsed(inventory)
        if (currentSlots > MAX_SLOTS)
            return Result.Rejected(
                "行囊已超容（" + currentSlots + "/" + MAX_SLOTS +
                    "格），先卖掉、用掉或存仓一些再入包。"
            )
        val owned = (inventory[item] ?: 0).coerceAtLeast(0)
        val merged = owned.toLong() + quantity.toLong()
        if (merged > Int.MAX_VALUE)
            return Result.Rejected(item + "件数超出可结算上限，无法入包。")
        val after = HashMap(inventory)
        after[item] = merged.toInt()
        val afterSlots = slotsUsed(after)
        if (afterSlots > MAX_SLOTS)
            return Result.Rejected(
                "行囊格子不够（需" + afterSlots + "/" + MAX_SLOTS +
                    "格），先腾出格子再入包。"
            )
        val currentWeight = weightKg(inventory, weightOf)
            ?: return Result.Rejected("行囊里有物品重量数据异常，先处理后再入包。")
        if (currentWeight > MAX_WEIGHT_KG + EPS)
            return Result.Rejected(
                "行囊已超重（" + fmt(currentWeight) + "/" + fmt(MAX_WEIGHT_KG) +
                    "kg），先卖掉、用掉或存仓一些再入包。"
            )
        val afterWeight = currentWeight + unitWeight * quantity
        if (afterWeight > MAX_WEIGHT_KG + EPS)
            return Result.Rejected(
                "负重不够：入包后" + fmt(afterWeight) + "kg，超出上限" +
                    fmt(MAX_WEIGHT_KG) + "kg，还差" + fmt(afterWeight - MAX_WEIGHT_KG) + "kg。"
            )
        return Result.Ok
    }

    /** 整批原子入包：拒绝时 inventory 一件不动。 */
    fun add(
        inventory: MutableMap<String, Int>,
        item: String,
        quantity: Int,
        weightOf: (String) -> Double?
    ): Result {
        val gate = canAdd(inventory, item, quantity, weightOf)
        if (gate !is Result.Ok) return gate
        inventory[item] = (inventory[item] ?: 0).coerceAtLeast(0) + quantity
        return Result.Ok
    }

    /** 整批原子取出：不足拒绝不动；取空删键，不留 0 件占位。 */
    fun remove(inventory: MutableMap<String, Int>, item: String, quantity: Int): Result {
        if (quantity <= 0) return Result.Rejected("取出数量须为正数。")
        val owned = (inventory[item] ?: 0).coerceAtLeast(0)
        if (owned < quantity)
            return Result.Rejected("你只有" + owned + "份" + item + "，无法取出" + quantity + "份。")
        if (owned == quantity) inventory.remove(item) else inventory[item] = owned - quantity
        return Result.Ok
    }

    private fun fmt(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)
}
