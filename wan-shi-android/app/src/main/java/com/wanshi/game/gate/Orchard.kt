// 果园园艺第一片 stage（orchard-fruit-garden-spec-1722）：纯函数，未合入主源。
// 玩家与 NPC 果农共用同一物种/嫁接/虫害/霜冻/采摘/加工规则；产量只随株数管护，不凭空。
package com.wanshi.game.gate

import kotlin.math.max
import kotlin.math.min

object Orchard {
    enum class Season { SPRING, SUMMER, AUTUMN, WINTER }
    enum class Family { ROSACEAE, VITACEAE, RUTACEAE, EBENACEAE, RHAMNACEAE } // 蔷薇/葡萄/芸香/柿/鼠李
    enum class Species(val cn: String, val family: Family, val fruitSeason: Season,
                       val matureYears: Int, val yieldKg: Double, val lifeYears: Int, val freshDays: Int) {
        PEACH("桃", Family.ROSACEAE, Season.SUMMER, 3, 8.0, 45, 3),
        PLUM("李", Family.ROSACEAE, Season.SUMMER, 3, 6.0, 35, 3),
        APRICOT("杏", Family.ROSACEAE, Season.SUMMER, 3, 6.0, 40, 3),
        APPLE("苹果", Family.ROSACEAE, Season.AUTUMN, 4, 12.0, 40, 15),
        PEAR("梨", Family.ROSACEAE, Season.AUTUMN, 4, 12.0, 50, 15),
        HAWTHORN("山楂", Family.ROSACEAE, Season.AUTUMN, 4, 4.0, 50, 15),
        PERSIMMON("柿", Family.EBENACEAE, Season.AUTUMN, 5, 10.0, 50, 15),
        JUJUBE("枣", Family.RHAMNACEAE, Season.AUTUMN, 5, 6.0, 50, 15),
        GRAPE("葡萄", Family.VITACEAE, Season.AUTUMN, 2, 6.0, 30, 5),
        ORANGE("橘", Family.RUTACEAE, Season.WINTER, 4, 8.0, 35, 20),
    }
    enum class Seedling { GRAFTED, SEED } // 嫁接苗成熟-1年，实生苗+1年
    fun effectiveMatureYears(s: Species, seedling: Seedling): Int =
        max(1, s.matureYears + if (seedling == Seedling.GRAFTED) -1 else 1)

    /** 单株当季产量kg：未成熟0、衰老期(寿最后20%)×0.5、修剪冬剪×1.15/不剪×0.9、坐果率乘入。坏输入钳0。 */
    fun seasonYieldKg(s: Species, ageYears: Double, seedling: Seedling, pruned: Boolean, fruitSet: Double): Double {
        if (ageYears.isNaN() || ageYears < effectiveMatureYears(s, seedling)) return 0.0
        if (ageYears >= s.lifeYears) return 0.0
        var y = s.yieldKg
        if (ageYears >= s.lifeYears * 0.8) y *= 0.5
        y *= if (pruned) 1.15 else 0.9
        val fs = if (fruitSet.isNaN()) 0.0 else min(1.0, max(0.0, fruitSet))
        return y * fs / 0.7 // 0.7=晴天蜂群基准坐果率，基准时=规格季产
    }
    /** 坐果率：晴+蜂0.7、连雨0.35、晴无蜂0.5、阴0.55；虫害≥50再-20%。 */
    fun fruitSetRate(rainySpell: Boolean, bees: Boolean, pestHazard: Int): Double {
        var r = when { rainySpell -> 0.35; bees -> 0.7; else -> 0.5 }
        if (pestHazard >= 50) r *= 0.8
        return r
    }

    data class GraftResult(val ok: Boolean, val reason: String, val newSpecies: Species?,
                           val healthDelta: Double, val restDays: Int)
    /** 嫁接：春萌芽前/夏芽接两窗口，同科85%(roll<0.85)，异科拒绝不扣料；失败砧木健康-0.1，成活缓苗30天。 */
    fun graft(root: Species, scion: Species, season: Season, roll: Double): GraftResult {
        if (season != Season.SPRING && season != Season.SUMMER)
            return GraftResult(false, "不在嫁接窗口（春萌芽前/夏芽接）", null, 0.0, 0)
        if (root.family != scion.family)
            return GraftResult(false, "异科不能嫁接", null, 0.0, 0)
        val r = if (roll.isNaN()) 1.0 else roll
        return if (r < 0.85) GraftResult(true, "成活，缓苗30天不结果", scion, 0.0, 30)
        else GraftResult(false, "未成活，砧木受损", null, -0.1, 0)
    }

    /** 虫害隐患日推进 0..100：闷热潮湿+2、邻株传染+1、间作葱蒜-1、冬季-1；捉虫/清园-8(事件)。非随机突发。 */
    fun pestDaily(hazard: Int, humidHot: Boolean, neighborInfested: Boolean,
                  interplantAllium: Boolean, season: Season): Int {
        var h = hazard
        if (humidHot) h += 2
        if (neighborInfested) h += 1
        if (interplantAllium) h -= 1
        if (season == Season.WINTER) h -= 1
        return min(100, max(0, h))
    }
    fun pestClean(hazard: Int): Int = max(0, hazard - 8)
    enum class PestStage { NONE, SIGN, WARN, UNSTOPPABLE, OUTBREAK }
    fun pestStage(hazard: Int): PestStage = when {
        hazard >= 100 -> PestStage.OUTBREAK // 当季减产70%
        hazard >= 80 -> PestStage.UNSTOPPABLE // 只减损：抢摘青果/疏病果
        hazard >= 50 -> PestStage.WARN
        hazard >= 30 -> PestStage.SIGN // 叶虫眼征兆先于爆发
        else -> PestStage.NONE
    }
    fun pestYieldFactor(hazard: Int): Double = if (hazard >= 100) 0.3 else 1.0

    /** 霜冻：花期/幼果期夜温<0触发；损失档 -2℃内40%、-5℃内60%、更低80%；防护(熏烟/灌水/覆草)减至10/15/20%，不可全免。 */
    fun frostLoss(nightTempC: Double, floweringOrYoung: Boolean, protected_: Boolean): Double {
        if (!floweringOrYoung || nightTempC.isNaN() || nightTempC >= 0.0) return 0.0
        return when {
            nightTempC >= -2.0 -> if (protected_) 0.10 else 0.40
            nightTempC >= -5.0 -> if (protected_) 0.15 else 0.60
            else -> if (protected_) 0.20 else 0.80
        }
    }

    /** 成熟窗20天：窗内价×1、未熟(窗前)价×0.5可摘、过窗落果腐烂-5%/日量价同损。 */
    data class Harvest(val kg: Double, val priceFactor: Double, val note: String)
    fun harvest(availableKg: Double, dayInWindow: Int): Harvest {
        val kg = if (availableKg.isNaN()) 0.0 else max(0.0, availableKg)
        return when {
            dayInWindow < 0 -> Harvest(kg, 0.5, "未熟酸涩，价半")
            dayInWindow <= 20 -> Harvest(kg, 1.0, "成熟窗内")
            else -> {
                val over = dayInWindow - 20
                val remain = kg * Math.pow(0.95, over.toDouble())
                Harvest(remain, 0.7, "过熟落果腐烂")
            }
        }
    }
    /** 鲜果保鲜：窖藏×2；存放>保鲜期腐坏。 */
    fun spoiled(s: Species, ageDays: Int, cellar: Boolean): Boolean =
        ageDays > s.freshDays * if (cellar) 2 else 1

    data class ProcessResult(val ok: Boolean, val out: Int, val reason: String)
    /** 晒果：晴天3日，鲜果4份→干果1份（柿饼/葡萄干/干枣）；阴雨拒不扣料。守恒：出=floor(入/4)，余数留筐。 */
    fun dryFruit(fresh: Int, sunnyDays: Int): ProcessResult = when {
        fresh < 4 -> ProcessResult(false, 0, "鲜果不足4份")
        sunnyDays < 3 -> ProcessResult(false, 0, "须晴天晒足3日")
        else -> ProcessResult(true, fresh / 4, "晒成干果，余${fresh % 4}份留筐")
    }
    /** 蜜饯：鲜果2+粗糖/蜂蜜1→蜜饯1（耐储180天）；糖蜜须真实库存，缺一拒不扣料。 */
    fun candied(fresh: Int, sugarOrHoney: Int): ProcessResult {
        val n = min(fresh / 2, sugarOrHoney)
        return if (n <= 0) ProcessResult(false, 0, "鲜果或糖蜜不足")
        else ProcessResult(true, n, "蜜饯耐储180天")
    }
    const val CANDIED_FRESH_DAYS = 180

    /** NPC果农一日对账：采摘kg→入库份(1份=weightKg)→售出份×价；守恒 售出≤入库、余量留筐不吞。 */
    data class NpcDay(val pickedKg: Double, val stocked: Int, val basketKg: Double,
                      val sold: Int, val income: Double, val remaining: Int)
    fun npcOrchardDay(pickedKg: Double, weightKgPerUnit: Double, demand: Int, price: Double): NpcDay {
        val kg = if (pickedKg.isNaN()) 0.0 else max(0.0, pickedKg)
        val w = if (weightKgPerUnit.isNaN() || weightKgPerUnit <= 0) 1.0 else weightKgPerUnit
        val stocked = (kg / w).toInt()
        val basket = kg - stocked * w
        val sold = min(stocked, max(0, demand))
        val p = if (price.isNaN()) 0.0 else max(0.0, price)
        return NpcDay(kg, stocked, basket, sold, sold * p, stocked - sold)
    }
}
