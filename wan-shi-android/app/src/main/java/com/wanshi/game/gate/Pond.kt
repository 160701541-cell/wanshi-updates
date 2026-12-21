// 鱼塘养殖第一片 stage（aquaculture-pond-spec-1742）：纯函数，未合入主源。
// 玩家与渔户 NPC 共用同一放苗/投喂/生长/隐患/捕捞规则；拒绝零消耗，隐患须积攒到100+当夜条件才爆发。
package com.wanshi.game.gate

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object Pond {
    // 一村一塘：1亩=667m²，深1.5-2.0m，容约1000-1300m³，挖塘60工日，埂高0.6m
    const val MU_M2 = 667.0
    const val DIG_WORKDAYS_PER_MU = 60
    fun pondVolumeM3(areaMu: Double, depthM: Double): Double {
        require(areaMu > 0 && depthM in 1.5..2.0) { "塘深须1.5-2.0m" }
        return areaMu * MU_M2 * depthM
    }
    fun digWorkdays(areaMu: Double): Int = max(1, (areaMu * DIG_WORKDAYS_PER_MU).roundToInt())

    // 春放800尾/亩：草40/鲢25/鳙10/鲤15/鲫10（%），苗价5-10文/尾=0.005-0.01两（文口径，2026-12-21裁定：旧0.05-0.1两光苗钱40-80两>亩收必亏）
    val stockMixPct = mapOf("草鱼" to 40, "鲢鱼" to 25, "鳙鱼" to 10, "鲤鱼" to 15, "鲫鱼" to 10)
    const val STOCK_PER_MU = 800
    fun stockingPlan(areaMu: Double): Map<String, Int> {
        val total = (areaMu * STOCK_PER_MU).roundToInt()
        val plan = stockMixPct.mapValues { total * it.value / 100 }.toMutableMap()
        val diff = total - plan.values.sum()
        if (diff != 0) plan["草鱼"] = (plan["草鱼"] ?: 0) + diff // 余数归草鱼，总数守恒
        return plan
    }
    fun fryCostLiang(totalFry: Int, pricePerFry: Double): Double {
        require(pricePerFry in 0.005..0.01) { "苗价须0.005-0.01两/尾（5-10文）" }
        return totalFry * pricePerFry
    }

    // 成活基准85%；密度>1200尾/亩溶氧惩罚，每超100尾/亩成活-3%，下限40%
    fun survivalRate(densityPerMu: Int): Double {
        val over = max(0, densityPerMu - 1200)
        return max(0.40, 0.85 - (over / 100) * 0.03)
    }
    fun survivors(stocked: Int, densityPerMu: Int): Int =
        (stocked * survivalRate(densityPerMu)).roundToInt()

    // 日投喂=存鱼总重×2.5%，草料:糠麸6:4；饵料系数草15:1、鲤鲫2:1（增重=投喂/系数）
    fun dailyFeedJin(totalFishJin: Double): Double = max(0.0, totalFishJin) * 0.025
    fun feedSplit(feedJin: Double): Pair<Double, Double> = feedJin * 0.6 to feedJin * 0.4
    fun weightGainJin(species: String, feedJin: Double): Double = when (species) {
        "草鱼" -> feedJin / 15.0
        "鲤鱼", "鲫鱼" -> feedJin / 2.0
        else -> feedJin / 5.0 // 鲢鳙滤食浮游，中间系数
    }

    // 饱足<50%连7日掉膘5%；过投>130%泛塘隐患+3/日（隐患封顶100）
    fun starvationWeightFactor(satiationPct: Int, consecutiveDays: Int): Double =
        if (satiationPct < 50 && consecutiveDays >= 7) 0.95 else 1.0
    fun overfeedHazard(hazard: Int, feedRatioPct: Int): Int =
        min(100, hazard + if (feedRatioPct > 130) 3 else 0)

    // 养180日均重（斤）：草1.2/鲢1.0/鳙1.0/鲤0.8/鲫0.3；精养亩产约666斤（800尾×85%×均重核算）；粗养150-220斤须另设放苗180-264尾档（后续参数）
    val avgWeight180 = mapOf("草鱼" to 1.2, "鲢鱼" to 1.0, "鳙鱼" to 1.0, "鲤鱼" to 0.8, "鲫鱼" to 0.3)
    fun harvestJin(areaMu: Double): Double {
        val plan = stockingPlan(areaMu)
        val density = STOCK_PER_MU
        return plan.entries.sumOf { (sp, n) -> survivors(n, density) * (avgWeight180[sp] ?: 0.0) }
    }
    // 基准鱼价40文/斤=0.04两（2026-12-21裁定：旧1.5两/斤亩收999.6两荒谬）；活大鱼价×1.5，干鱼减重60%（剩40%）；秋末价-20%，冬春活鱼+30%
    const val BASE_PRICE_LIANG_PER_JIN = 0.04
    fun salePrice(baseLiangPerJin: Double, liveBig: Boolean, dried: Boolean, season: String): Double {
        var p = baseLiangPerJin
        if (liveBig) p *= 1.5
        if (dried) p /= 0.4 // 干鱼按干重计价，折合鲜重守恒不套利
        when (season) {
            "秋末" -> p *= 0.8
            "冬", "春" -> if (!dried) p *= 1.3
        }
        return p
    }
    fun driedWeightJin(freshJin: Double): Double = freshJin * 0.4

    // 三隐患（泛塘/逃鱼/偷鱼）0-100，征兆40/70/90；爆发须隐患=100且当夜条件满足，个人只能减轻
    fun hazardSign(hazard: Int): Int = when {
        hazard >= 90 -> 3; hazard >= 70 -> 2; hazard >= 40 -> 1; else -> 0
    }
    fun hazardTriggers(hazard: Int, nightConditionMet: Boolean): Boolean =
        hazard >= 100 && nightConditionMet
    // 抢救1工时降8-12（按投入工时线性，封顶单次12）；守夜偷鱼隐患-3/夜，下限0
    fun rescueHazard(hazard: Int, workHours: Int): Int =
        max(0, hazard - min(12, workHours * 10).coerceAtLeast(if (workHours > 0) 8 else 0))
    fun nightWatchStealHazard(hazard: Int, nights: Int): Int = max(0, hazard - 3 * nights)

    // 放塘灌田走水利同账：抽水不得超过塘容、不得为负（与1716 drawPond 同口径）
    data class DrawResult(val ok: Boolean, val remainingM3: Double)
    fun drawPond(currentM3: Double, wantM3: Double): DrawResult =
        if (wantM3 <= 0 || wantM3 > currentM3) DrawResult(false, currentM3)
        else DrawResult(true, currentM3 - wantM3)
}
