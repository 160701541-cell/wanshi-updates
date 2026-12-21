package com.wanshi.game.gate

// T05/T06 目录验收门 stage（纯逻辑，未合入主源）
// 目的：小豆 T05 物品471 / T06 招式66 整合前整类验收，任一坏行整批打回并具名，不静默吞、不部分进包。
object CatalogGate {
    enum class ItemKind { CONSUMABLE, EQUIP, TOOL, MATERIAL, QUEST, DECOR }
    data class Item(val id: String, val name: String, val kind: ItemKind,
                    val priceWen: Long, val weightKg: Double, val usable: Boolean, val stackMax: Int)
    data class Move(val id: String, val name: String, val stamina: Int, val cooldownMs: Long,
                    val windupMs: Long, val rangeM: Double, val damage: Double)
    data class Report(val ok: Boolean, val errors: List<String>, val itemCount: Int, val moveCount: Int)

    const val EXPECT_ITEMS = 471
    const val EXPECT_MOVES = 66

    fun validate(items: List<Item>, moves: List<Move>,
                 expectItems: Int = EXPECT_ITEMS, expectMoves: Int = EXPECT_MOVES): Report {
        val e = mutableListOf<String>()
        if (items.size != expectItems) e += "ITEM_COUNT:${items.size}!=$expectItems"
        if (moves.size != expectMoves) e += "MOVE_COUNT:${moves.size}!=$expectMoves"
        val seenI = HashSet<String>(); val seenM = HashSet<String>()
        for (it in items) {
            if (it.id.isBlank() || it.name.isBlank()) e += "ITEM_BLANK:${it.id}"
            if (!seenI.add(it.id)) e += "ITEM_DUP:${it.id}"
            if (it.priceWen < 0) e += "ITEM_PRICE_NEG:${it.id}"
            if (it.kind != ItemKind.QUEST && it.priceWen == 0L) e += "ITEM_PRICE_ZERO:${it.id}"
            if (it.weightKg.isNaN() || it.weightKg.isInfinite() || it.weightKg < 0.0 || it.weightKg > 200.0)
                e += "ITEM_WEIGHT:${it.id}"
            if (it.stackMax !in 1..99) e += "ITEM_STACK:${it.id}:${it.stackMax}"
            // 黑板"物品没有能用的"：消耗/工具必须 usable，装饰必须不可用冒充，任务物禁耗
            when (it.kind) {
                ItemKind.CONSUMABLE, ItemKind.TOOL -> if (!it.usable) e += "ITEM_NOT_USABLE:${it.id}"
                ItemKind.DECOR -> if (it.usable) e += "ITEM_DECOR_USABLE:${it.id}"
                ItemKind.QUEST -> if (it.usable) e += "ITEM_QUEST_USABLE:${it.id}"
                else -> {}
            }
        }
        // 每类至少一件，防整类缺失冒充齐全
        for (k in ItemKind.values()) if (items.none { it.kind == k }) e += "ITEM_KIND_MISSING:$k"
        for (m in moves) {
            if (m.id.isBlank() || m.name.isBlank()) e += "MOVE_BLANK:${m.id}"
            if (!seenM.add(m.id)) e += "MOVE_DUP:${m.id}"
            if (m.stamina !in 0..100) e += "MOVE_STAMINA:${m.id}"
            if (m.cooldownMs < 0 || m.cooldownMs > 120_000) e += "MOVE_CD:${m.id}"
            if (m.windupMs < 0 || m.windupMs > 5_000) e += "MOVE_WINDUP:${m.id}"
            if (m.rangeM.isNaN() || m.rangeM <= 0.0 || m.rangeM > 100.0) e += "MOVE_RANGE:${m.id}"
            if (m.damage.isNaN() || m.damage.isInfinite() || m.damage < 0.0) e += "MOVE_DAMAGE:${m.id}"
            if (m.damage > 0.0 && m.stamina == 0 && m.cooldownMs == 0L) e += "MOVE_FREE_DAMAGE:${m.id}"
        }
        // id 跨表不得撞（物品/招式共用存档键空间）
        for (id in seenI intersect seenM) e += "ID_CROSS_DUP:$id"
        return Report(e.isEmpty(), e, items.size, moves.size)
    }
}
