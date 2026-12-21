// 玉石/琉璃/金银首饰第一片 stage（jade-glass-jewelry-spec-1722）：纯函数，未合入主源。
// 玩家与 NPC 玉匠/银匠共用同一分份/配方/来料加工/鉴定/佩戴礼制规则；拒绝零消耗。
package com.wanshi.game.gate

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

object Jewelry {
    // 中间料价（两）：玉坯40/银丝30/金丝55/琉璃料30/石英砂2；原料：玉石80/翡翠240/银锭120/金锭220/珍珠140/水晶45/石灰4/木炭3
    val materialPrice = mapOf(
        "玉石原料" to 80, "翡翠原石" to 240, "银锭" to 120, "金锭" to 220, "珍珠" to 140,
        "水晶" to 45, "石灰" to 4, "木炭" to 3, "石英砂" to 2,
        "玉坯" to 40, "银丝" to 30, "金丝" to 55, "琉璃料" to 30
    )

    data class Recipe(val product: String, val price: Int, val inputs: Map<String, Int>,
                      val outputQty: Int = 1, val minutes: Int, val minCraftLevel: Int) {
        val inputCost: Int get() = inputs.entries.sumOf { (materialPrice[it.key] ?: 0) * it.value }
        val outputValue: Int get() = price * outputQty
        /** 防倒挂门禁：材料总价必须严格小于产出总价。 */
        val profitable: Boolean get() = inputCost < outputValue
    }

    // 分份（须扩 Recipe.outputQty，旧配方默认1不变）：1玉料→2玉坯、1翡翠→6玉坯（240两恰保本，2026-12-21裁定）、1银锭→4银丝、1金锭→4金丝
    val splitRecipes = listOf(
        Recipe("玉坯", 40, mapOf("玉石原料" to 1), 2, 120, 2),
        Recipe("玉坯", 40, mapOf("翡翠原石" to 1), 6, 180, 3),
        Recipe("银丝", 30, mapOf("银锭" to 1), 4, 120, 2),
        Recipe("金丝", 55, mapOf("金锭" to 1), 4, 120, 2)
    )
    // 琉璃烧制：石英砂×3+石灰×1+木炭×2=16两→琉璃料×1(30两)，180分/等级2
    val liuliRecipe = Recipe("琉璃料", 30, mapOf("石英砂" to 3, "石灰" to 1, "木炭" to 2), 1, 180, 2)

    // 首饰成品（银簪调价35→48、水晶坠定价95、满月银锁75，均解倒挂）；体力沿用12
    val jewelryRecipes = listOf(
        Recipe("玉佩", 60, mapOf("玉坯" to 1), 1, 180, 3),
        Recipe("玉镯", 150, mapOf("玉坯" to 2), 1, 240, 3),
        Recipe("银簪", 48, mapOf("银丝" to 1), 1, 120, 2),
        Recipe("银镯", 90, mapOf("银丝" to 2), 1, 180, 2),
        Recipe("金簪", 95, mapOf("金丝" to 1), 1, 180, 3),
        Recipe("金镯", 170, mapOf("金丝" to 2), 1, 240, 3),
        Recipe("珍珠钗", 220, mapOf("珍珠" to 1, "银丝" to 1), 1, 240, 3),
        Recipe("水晶坠", 95, mapOf("水晶" to 1, "银丝" to 1), 1, 180, 3),
        Recipe("琉璃珠串", 48, mapOf("琉璃料" to 1), 1, 120, 2),
        Recipe("琉璃盏", 55, mapOf("琉璃料" to 1, "木炭" to 1), 1, 120, 2),
        Recipe("满月银锁", 75, mapOf("银丝" to 2), 1, 180, 2)
    )
    const val CRAFT_STAMINA = 12
    fun recipeOf(product: String): Recipe? =
        (splitRecipes + liuliRecipe + jewelryRecipes).firstOrNull { it.product == product }

    data class CraftResult(val ok: Boolean, val reason: String, val consumed: Map<String, Int>,
                           val produced: Int, val minutes: Int, val stamina: Int)
    /** 制作：等级/材料先验，原子扣料；任一不足拒绝零消耗。 */
    fun craft(recipe: Recipe, craftLevel: Int, inventory: Map<String, Int>): CraftResult {
        if (craftLevel < recipe.minCraftLevel)
            return CraftResult(false, "手艺等级不足（需${recipe.minCraftLevel}）", emptyMap(), 0, 0, 0)
        val lacking = recipe.inputs.filter { (inventory[it.key] ?: 0) < it.value }
        if (lacking.isNotEmpty())
            return CraftResult(false, "材料不足：${lacking.keys.joinToString("、")}", emptyMap(), 0, 0, 0)
        return CraftResult(true, "制成${recipe.product}×${recipe.outputQty}",
            recipe.inputs, recipe.outputQty, recipe.minutes, CRAFT_STAMINA)
    }

    /** 来料加工工钱=成品价×20%向上取整，至少1两。 */
    fun commissionFee(productPrice: Int): Int = max(1, ceil(max(0, productPrice) * 0.2).toInt())

    data class CommissionResult(val ok: Boolean, val reason: String, val fee: Int,
                                val consumed: Map<String, Int>, val minutes: Int)
    /** 来料加工：未鉴/赝拒收；满包或钱不足拒绝且零扣料零扣钱；工钱入匠人wealth由调用方结算。 */
    fun commission(recipe: Recipe, materialSuspicious: Boolean, bagFull: Boolean,
                   playerWealth: Int, inventory: Map<String, Int>): CommissionResult {
        if (materialSuspicious) return CommissionResult(false, "来路不明，匠人拒收", 0, emptyMap(), 0)
        if (bagFull) return CommissionResult(false, "背包已满", 0, emptyMap(), 0)
        val fee = commissionFee(recipe.price)
        if (playerWealth < fee) return CommissionResult(false, "工钱不足（需${fee}两）", 0, emptyMap(), 0)
        val lacking = recipe.inputs.filter { (inventory[it.key] ?: 0) < it.value }
        if (lacking.isNotEmpty())
            return CommissionResult(false, "材料不足：${lacking.keys.joinToString("、")}", 0, emptyMap(), 0)
        return CommissionResult(true, "加工${recipe.product}", fee, recipe.inputs, recipe.minutes)
    }

    /** 稳定确定性 hash（防 SL 刷）：同输入同结果，0..99。 */
    fun stablePercent(key: String): Int {
        var h = 2166136261L
        for (c in key) { h = h xor c.code.toLong(); h = (h * 16777619L) and 0xFFFFFFFFL }
        return (h % 100).toInt()
    }

    /** 未鉴价=原价30%、赝价=原价10%、破损价=原价30%（向下取整，至少1两）。 */
    fun unidentifiedPrice(price: Int) = max(1, price * 30 / 100)
    fun fakePrice(price: Int) = max(1, price * 10 / 100)
    fun damagedPrice(price: Int) = max(1, price * 30 / 100)
    /** 鉴定费=max(1, ceil(原价×2%))；修复费=原价15%向上取整至少1两。 */
    fun appraisalFee(price: Int) = max(1, ceil(max(0, price) * 0.02).toInt())
    fun repairFee(price: Int) = max(1, ceil(max(0, price) * 0.15).toInt())

    data class Appraisal(val genuine: Boolean, val resultName: String, val resultPrice: Int, val fee: Int)
    /** 鉴定：hash(物品名+获得日) 80%真/20%赝，同日同果；存量与自制不走此路（一律真）。 */
    fun appraise(product: String, price: Int, obtainedDay: Int): Appraisal {
        val genuine = stablePercent("$product@$obtainedDay") < 80
        return if (genuine) Appraisal(true, product, price, appraisalFee(price))
        else Appraisal(false, "赝·$product", fakePrice(price), appraisalFee(price))
    }
    /** 商队/战利品 5% 出未鉴件（确定性 hash，防 SL）。 */
    fun dropsUnidentified(product: String, day: Int, seq: Int): Boolean =
        stablePercent("drop:$product@$day#$seq") < 5
    /** 琉璃盏使用 5% 碎裂（确定性 hash 绝对日+次数）。 */
    fun liuliCupShatters(day: Int, useSeq: Int): Boolean = stablePercent("cup@$day#$useSeq") < 5
    /** 战斗受伤佩戴件 10% 破损，只损1件。 */
    fun accessoryDamaged(day: Int, battleSeq: Int): Boolean = stablePercent("dmg@$day#$battleSeq") < 10

    data class GiftOutcome(val accepted: Boolean, val closenessDelta: Int, val trustDelta: Int, val reason: String)
    /** 赠礼：赝品被识破亲近-2信任-2；未鉴商店拒收（赠礼按未鉴价走普通结算不在此判）。 */
    fun giftOutcome(itemName: String): GiftOutcome =
        if (itemName.startsWith("赝·")) GiftOutcome(false, -2, -2, "赝品被识破")
        else GiftOutcome(true, 0, 0, "收下")
    fun shopAccepts(itemName: String): Boolean = !itemName.startsWith("未鉴·")

    /** 仪容值=rarityTier（少见1/珍贵2/稀有3），初见信任加成封顶+3；饰品不占 clothing、不给防御。 */
    fun appearanceBonus(rarityTier: Int): Int = min(3, max(0, rarityTier))
    /** 卖出/卸下最后一件清槽防幽灵加成：剩余件数≤0 返回空槽。 */
    fun accessorySlotAfterRemoval(equipped: String?, remainingCount: Int): String? =
        if (remainingCount <= 0) null else equipped

    /** 佩戴档位：0平民（香囊/银簪/琉璃珠串）；1（courtRank≥1或reputation≥70或wealth≥3000）；2（courtRank≥3或wealth≥10000）。 */
    fun wearTier(courtRank: Int, reputation: Int, wealth: Int): Int = when {
        courtRank >= 3 || wealth >= 10000 -> 2
        courtRank >= 1 || reputation >= 70 || wealth >= 3000 -> 1
        else -> 0
    }
    val itemTier = mapOf(
        "香囊" to 0, "银簪" to 0, "琉璃珠串" to 0, "水晶坠" to 0, "满月银锁" to 0,
        "玉佩" to 1, "金簪" to 1, "银镯" to 1,
        "玉镯" to 2, "金镯" to 2, "珍珠钗" to 2
    )
    data class OverTier(val over: Boolean, val reputationDelta: Int, val journal: String?)
    /** 超档佩戴在官场地点每日 reputation-1+僭越播报（软约束不没收）；婚嫁/节庆日豁免；非官场不罚。 */
    fun overTierPenalty(item: String, wearerTier: Int, atOfficialPlace: Boolean, festivalOrWedding: Boolean): OverTier {
        val need = itemTier[item] ?: 0
        if (need <= wearerTier || !atOfficialPlace || festivalOrWedding) return OverTier(false, 0, null)
        return OverTier(true, -1, "僭越：佩戴$item 超出身份档位")
    }

    data class SmithDay(val produced: Int, val materialCost: Int, val stopped: Boolean, val reason: String)
    /** NPC 匠人日结：同配方生产，买料扣 wealth 入商人（调用方结算）；料价>wealth 或市场无料停产，wealth 不为负、不凭空造。 */
    fun smithProduce(recipe: Recipe, smithWealth: Int, marketStock: Map<String, Int>): SmithDay {
        val lacking = recipe.inputs.filter { (marketStock[it.key] ?: 0) < it.value }
        if (lacking.isNotEmpty()) return SmithDay(0, 0, true, "市场缺料：${lacking.keys.joinToString("、")}，停产")
        if (smithWealth < recipe.inputCost)
            return SmithDay(0, 0, true, "本钱不足（需${recipe.inputCost}两），停产")
        return SmithDay(recipe.outputQty, recipe.inputCost, false, "产${recipe.product}×${recipe.outputQty}")
    }

    /** 婚嫁聘礼：玉佩/金簪/珍珠钗任一，档位越高亲家亲近加成越高（档1→+2、档2→+4）。 */
    fun betrothalBonus(item: String): Int? = when (item) {
        "玉佩", "金簪" -> 2; "珍珠钗" -> 4; else -> null
    }
}
