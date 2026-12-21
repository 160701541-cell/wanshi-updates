// 窑业第一片 stage（pottery-brick-tile-spec-1719）：纯函数，未合入主源。
// 玩家与 NPC 共用同一函数；窑批按世界日结算、绝对日水位去重，个人行动不被窑批卡住。
package com.wanshi.game.gate

import kotlin.math.ceil
import kotlin.math.floor

object Kiln {
    enum class Product { BRICK, TILE, BOWL, TEAPOT, LIME }
    enum class Tier { RICH, MID, POOR, DESTITUTE }

    data class Spec(
        val clayPer: Double, val limestonePer: Double, val charcoalPer: Double,
        val capacity: Int, val baseRate: Double, val price: Double,
        val skillGate: Int, val phases: List<Pair<String, Double>>
    ) {
        val cycleDays: Double get() = phases.sumOf { it.second }
        // 投入成本（陶土/石灰石价1、木炭价3），须 < 售价防套利
        val inputCostPer: Double get() = clayPer * 1.0 + limestonePer * 1.0 + charcoalPer * 3.0
    }

    private val brickPhases = listOf("制坯" to 1.0, "阴干" to 2.0, "装窑" to 0.5, "烧制" to 3.0, "冷却" to 1.0)
    private val warePhases = listOf("制坯" to 0.5, "阴干" to 1.0, "烧制" to 2.0, "冷却" to 0.5)

    fun spec(p: Product): Spec = when (p) {
        Product.BRICK -> Spec(1.0, 0.0, 0.2, 200, 0.85, 3.0, 1, brickPhases)
        Product.TILE -> Spec(0.7, 0.0, 0.15, 300, 0.88, 2.0, 1, brickPhases)
        Product.BOWL -> Spec(0.2, 0.0, 0.05, 400, 0.90, 2.0, 1, warePhases)
        Product.TEAPOT -> Spec(0.5, 0.0, 0.15, 120, 0.82, 12.0, 2, warePhases)
        Product.LIME -> Spec(0.0, 1.0, 0.3, 150, 0.92, 4.0, 1, listOf("煅烧" to 2.0, "冷却" to 0.5))
    }

    /** 返回拒绝原因，null=可开窑。坯数0/超容量/熟练门不足一律拒绝、不扣料。 */
    fun validate(p: Product, count: Int, skill: Int): String? {
        val s = spec(p)
        if (count <= 0) return "坯数须为正"
        if (count > s.capacity) return "超窑批容量${s.capacity}"
        if (skill < s.skillGate) return "熟练等级须≥${s.skillGate}"
        return null
    }

    data class Inputs(val clay: Double, val limestone: Double, val charcoal: Double)

    private fun r2(x: Double) = Math.round(x * 100.0) / 100.0

    fun inputs(p: Product, count: Int): Inputs {
        val s = spec(p); val n = count.coerceAtLeast(0)
        return Inputs(r2(s.clayPer * n), r2(s.limestonePer * n), r2(s.charcoalPer * n))
    }

    /** 燃料缺口比 0..1；装窑一次性扣木炭，不足按缺口降率、不凭空烧。 */
    fun fuelGapRatio(required: Double, provided: Double): Double {
        if (required.isNaN() || provided.isNaN() || required <= 0.0) return 0.0
        return ((required - provided) / required).coerceIn(0.0, 1.0)
    }

    /** 成品率：基准+(熟练-1)*0.03-雨淋0.05-冻坯0.08-燃料缺口*0.3-无人守窑0.10+好陶土0.02，钳0.40..0.95。 */
    fun rate(p: Product, skill: Int, rainDrying: Boolean, winterFreeze: Boolean,
             fuelGap: Double, tended: Boolean, clayQuality: Int): Double {
        val gap = if (fuelGap.isNaN()) 1.0 else fuelGap.coerceIn(0.0, 1.0)
        var r = spec(p).baseRate + (skill.coerceAtLeast(1) - 1) * 0.03
        if (rainDrying) r -= 0.05
        if (winterFreeze) r -= 0.08
        r -= gap * 0.3
        if (!tended) r -= 0.10
        if (clayQuality >= 4 && spec(p).clayPer > 0.0) r += 0.02
        return r.coerceIn(0.40, 0.95)
    }

    data class Yield(val output: Int, val waste: Int, val wasteValue: Double)

    /** 产出=floor(坯×率)，废品守恒不消失；碎砖按0.5文/份回收（全价文口径，见dev5min-0026裁定），其余废品无回收价。 */
    fun yieldOf(p: Product, count: Int, rate: Double): Yield {
        val n = count.coerceAtLeast(0)
        val r = if (rate.isNaN()) 0.0 else rate.coerceIn(0.0, 1.0)
        val out = floor(n * r).toInt()
        val waste = n - out
        return Yield(out, waste, if (p == Product.BRICK) waste * 0.5 else 0.0)
    }

    /** 窑批阶段（按已历游戏日）；elapsed 为 NaN/负数按0，超周期=出窑。 */
    fun phaseAt(p: Product, elapsedDays: Double): String {
        val e = if (elapsedDays.isNaN()) 0.0 else elapsedDays.coerceAtLeast(0.0)
        var acc = 0.0
        for ((name, dur) in spec(p).phases) { acc += dur; if (e < acc) return name }
        return "出窑"
    }

    data class Advance(val creditedDays: Double, val done: Boolean)

    /** 绝对日水位去重：同一 elapsed 重复结算不重复推进（离线补算/同日重复调用安全）。 */
    fun advance(p: Product, elapsedDays: Double, alreadyCredited: Double): Advance {
        val total = spec(p).cycleDays
        val e = if (elapsedDays.isNaN()) 0.0 else elapsedDays.coerceIn(0.0, total)
        val prev = if (alreadyCredited.isNaN()) 0.0 else alreadyCredited.coerceIn(0.0, total)
        val credited = maxOf(prev, e) // 水位只进不退
        return Advance(credited, credited >= total)
    }

    data class Bill(val brick: Int, val tile: Int, val lime: Int) {
        val cost: Double get() = brick * 3.0 + tile * 2.0 + lime * 4.0
    }

    /** 建房/升档材料单。注：规格表殷实档写料价210，逐项算30*3+60*2+15*4=270，以逐项为准。 */
    fun housingBill(t: Tier): Bill = when (t) {
        Tier.RICH -> Bill(120, 80, 20)
        Tier.MID -> Bill(30, 60, 15)
        Tier.POOR -> Bill(0, 40, 0) // 夯土茅草建材0，可单买瓦升瓦顶
        Tier.DESTITUTE -> Bill(0, 0, 0)
    }

    /** 升档：存款≥料价×1.2（含工钱）且本地库存够材料单，否则下单排窑批，不许无料凭空升档。 */
    fun canUpgrade(t: Tier, deposit: Double, stockBrick: Int, stockTile: Int, stockLime: Int): Boolean {
        val b = housingBill(t)
        if (deposit.isNaN() || deposit < b.cost * 1.2) return false
        return stockBrick >= b.brick && stockTile >= b.tile && stockLime >= b.lime
    }

    /** 向窑户下单预付三成（向上取整到两），窑成付清。 */
    fun orderDeposit(cost: Double): Double =
        if (cost.isNaN() || cost <= 0.0) 0.0 else ceil(cost * 0.3)

    /** 租窑自烧租金=批产值5%。 */
    fun kilnRent(batchValue: Double): Double =
        if (batchValue.isNaN() || batchValue <= 0.0) 0.0 else r2(batchValue * 0.05)
}
