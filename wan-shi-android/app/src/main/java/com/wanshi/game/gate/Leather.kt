// 皮革毛皮第一片 stage（leather-fur-tanning-spec-1722）：纯函数，未合入主源。
// 玩家与 NPC 皮匠共用同一队列/配方/周期；下单扣料、到期结算、绝对日幂等。
package com.wanshi.game.gate

import kotlin.math.max
import kotlin.math.min

object Leather {
    enum class Season { SPRING, SUMMER, AUTUMN, WINTER }
    enum class TanInput { BEAST_HIDE, OX_HIDE, DEMON_HIDE } // 兽皮/牛皮/妖兽皮

    data class TanSpec(val inputPrice: Double, val outputName: String, val outputPer: Int,
                       val outputPrice: Double, val cycleDays: Int, val skillGate: Int, val orderMinutes: Int)
    fun tanSpec(i: TanInput): TanSpec = when (i) {
        TanInput.BEAST_HIDE -> TanSpec(12.0, "皮革", 1, 18.0, 3, 1, 60)
        TanInput.OX_HIDE -> TanSpec(20.0, "皮革", 2, 18.0, 5, 2, 60)
        TanInput.DEMON_HIDE -> TanSpec(90.0, "妖兽皮革", 1, 160.0, 7, 3, 60)
    }

    data class Recipe(val name: String, val leather: Int, val extraName: String?, val extraCount: Int,
                      val extraPrice: Double, val price: Double, val minutes: Int, val skillGate: Int, val warmth: Int) {
        val materialCost: Double get() = leather * 18.0 + extraCount * extraPrice
    }
    // 护腕规格二选一取改价22（18料=18价零毛利，改价后守恒且防套利）；麻绳价4、羊毛价8（规格料22/44反推）
    val recipes = listOf(
        Recipe("皮甲", 3, null, 0, 0.0, 65.0, 480, 2, 0),
        Recipe("皮靴", 1, null, 0, 0.0, 24.0, 240, 1, 1),
        Recipe("护腕", 1, null, 0, 0.0, 22.0, 180, 1, 0),
        Recipe("皮囊", 1, "麻绳", 1, 4.0, 26.0, 180, 1, 0),
        Recipe("羊皮袄", 2, "羊毛", 1, 8.0, 55.0, 360, 2, 4),
    )
    // 狗皮帽直用生兽皮不经鞣制，单列
    val dogHat = Recipe("狗皮帽", 0, "兽皮", 1, 12.0, 15.0, 180, 0, 1)

    /** 生皮保鲜天数：基准5，冬+2夏-2。存放天数>此值即腐坏（第5日可下单、第6日拒绝，基准季）。 */
    fun freshDays(season: Season): Int = when (season) {
        Season.WINTER -> 7; Season.SUMMER -> 3; else -> 5
    }
    fun spoiled(ageDays: Int, season: Season): Boolean = ageDays > freshDays(season)

    data class TanOrder(val outputName: String, val count: Int, val dueDay: Int, val settled: Boolean = false)

    /** 下单校验：返回拒绝原因，null=可下单。拒绝不扣料（调用方只在 null 时扣）。 */
    fun validateTan(input: TanInput, count: Int, have: Int, skill: Int, hideAgeDays: Int, season: Season): String? {
        val s = tanSpec(input)
        if (count <= 0) return "份数须为正"
        if (skill < s.skillGate) return "制作熟练须≥${s.skillGate}"
        if (spoiled(hideAgeDays, season)) return "生皮已腐坏"
        if (have < count) return "生皮不足"
        return null
    }
    fun makeOrder(input: TanInput, count: Int, today: Int): TanOrder {
        val s = tanSpec(input)
        return TanOrder(s.outputName, count * s.outputPer, today + s.cycleDays)
    }

    data class SettleResult(val orders: List<TanOrder>, val delivered: Map<String, Int>, val held: Map<String, Int>)
    /**
     * 到期结算（幂等）：dueDay<=today 且未结算的订单交付；背包种数已满(>=60)且产出为新种类时暂存 held 不吞、
     * 订单保持未结算待下次；同日重复调用已结算订单不再交付。
     */
    fun settle(orders: List<TanOrder>, today: Int, bagKinds: Int, bagHas: (String) -> Boolean): SettleResult {
        val delivered = mutableMapOf<String, Int>(); val held = mutableMapOf<String, Int>()
        var kinds = bagKinds
        val out = orders.map { o ->
            when {
                o.settled || o.dueDay > today -> o
                !bagHas(o.outputName) && kinds >= 60 -> { held.merge(o.outputName, o.count, Int::plus); o }
                else -> {
                    if (!bagHas(o.outputName) && delivered.keys.none { it == o.outputName }) kinds++
                    delivered.merge(o.outputName, o.count, Int::plus); o.copy(settled = true)
                }
            }
        }
        return SettleResult(out, delivered, held)
    }

    /** 成品制作校验：材料恰够可做、差1/熟练差1拒绝不扣料。 */
    fun validateCraft(r: Recipe, leatherHave: Int, extraHave: Int, skill: Int): String? {
        if (skill < r.skillGate) return "制作熟练须≥${r.skillGate}"
        if (leatherHave < r.leather) return "皮革不足"
        if (extraHave < r.extraCount) return "${r.extraName}不足"
        return null
    }

    /** 冬季户外风寒概率：保暖<2为8%/时辰、=2为2%、≥3为0；非冬季0。 */
    fun chillChance(warmth: Int, season: Season): Double =
        if (season != Season.WINTER) 0.0 else when { warmth < 2 -> 0.08; warmth == 2 -> 0.02; else -> 0.0 }

    /** 季节收购价：冬+30%秋+15%春-20%夏-10%，叠区域价后钳 [base/2, base×2]。 */
    fun seasonalPrice(base: Double, regional: Double, season: Season): Double {
        if (base.isNaN() || regional.isNaN() || base <= 0.0) return 0.0
        val f = when (season) { Season.WINTER -> 1.30; Season.AUTUMN -> 1.15; Season.SPRING -> 0.80; Season.SUMMER -> 0.90 }
        return min(max(regional * f, base / 2), base * 2)
    }

    data class TannerResult(val marketHideLeft: Int, val order: TanOrder?, val stopped: Boolean)
    /** NPC皮匠：从集市扣兽皮下单（守恒），库存不足停工不凭空产出；成品经同一 settle 入市。 */
    fun tannerWork(marketHide: Int, want: Int, skill: Int, today: Int): TannerResult {
        val n = min(max(want, 0), max(marketHide, 0))
        if (n <= 0 || skill < tanSpec(TanInput.BEAST_HIDE).skillGate) return TannerResult(max(marketHide, 0), null, true)
        return TannerResult(marketHide - n, makeOrder(TanInput.BEAST_HIDE, n, today), false)
    }
}
