package com.wanshi.game

import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v0.4.1 真实地形 + 开垦荒地（用户追加：太平整、不能开垦）。
 * 高度场：丘陵/河谷/平原分区，村庄台地局部平整，周边连续起伏；
 * 开荒：选地评估（土壤/水源/坡度）→工时→熟化产量爬坡→地权赋税→水土流失。
 */
object TerrainReclaim {
    /** 确定性高度场（米）：多频正弦+河谷切割，村中心台地压平。 */
    fun heightM(seed: Int, xM: Double, yM: Double): Double {
        val dx = xM - 8 * 2.615; val dy = yM - 10 * 2.615
        val dist = sqrt(dx * dx + dy * dy)
        val flatten = ((dist - 120.0) / 260.0).coerceIn(0.0, 1.0)
        val p = (seed % 97) * 0.37
        var h = sin(xM * 0.004 + p) * 26 + sin(yM * 0.005 - p) * 20 +
            sin((xM + yM) * 0.011 + p * 2) * 8 + sin(xM * 0.03) * sin(yM * 0.027) * 2.5
        // 河谷切割：沿对角河道下切
        val riverDist = abs((xM - yM) - 13.0)
        if (riverDist < 60) h -= (60 - riverDist) / 60 * 14
        return h * flatten
    }

    fun slopeDeg(seed: Int, xM: Double, yM: Double): Double {
        val e = 6.0
        val gx = (heightM(seed, xM + e, yM) - heightM(seed, xM - e, yM)) / (2 * e)
        val gy = (heightM(seed, xM, yM + e) - heightM(seed, xM, yM - e)) / (2 * e)
        return Math.toDegrees(kotlin.math.atan(sqrt(gx * gx + gy * gy)))
    }

    enum class Landform { PLAIN, HILL, MOUNTAIN, VALLEY, WETLAND }
    fun landform(seed: Int, xM: Double, yM: Double): Landform {
        val h = heightM(seed, xM, yM); val s = slopeDeg(seed, xM, yM)
        return when {
            h < -6 -> Landform.WETLAND
            s > 24 -> Landform.MOUNTAIN
            s > 11 -> Landform.HILL
            h < 2 -> Landform.VALLEY
            else -> Landform.PLAIN
        }
    }

    data class ReclaimEval(
        val soil: Double,        // 土壤肥力 0..1
        val water: Double,       // 水源便利 0..1
        val slopeDeg: Double,
        val laborDaysPerMu: Double,
        val matureYieldJinPerMu: Double, // 熟化后亩产（斤）
        val terraceNeeded: Boolean
    )

    /** 开荒选地评估：坡度>25°禁垦（水土流失），梯田可放宽。 */
    fun evaluate(seed: Int, xM: Double, yM: Double, distToWaterM: Double): ReclaimEval? {
        val slope = slopeDeg(seed, xM, yM)
        if (slope > 25) return null
        val form = landform(seed, xM, yM)
        val soil = when (form) {
            Landform.VALLEY -> 0.9; Landform.PLAIN -> 0.75
            Landform.WETLAND -> 0.65; Landform.HILL -> 0.5; Landform.MOUNTAIN -> 0.3
        }
        val water = (1.0 - distToWaterM / 800.0).coerceIn(0.1, 1.0)
        val terrace = slope > 8
        val labor = 6.0 + slope * 0.7 + if (terrace) 9.0 else 0.0
        val yield = 320.0 * soil * (0.55 + 0.45 * water) * if (terrace) 0.85 else 1.0
        return ReclaimEval(soil, water, slope, labor, yield, terrace)
    }

    /** 熟化爬坡：开荒后产量逐年 35%→60%→85%→100%（3年熟化）。 */
    fun yieldFactor(yearsSince: Double): Double = when {
        yearsSince < 1 -> 0.35; yearsSince < 2 -> 0.60
        yearsSince < 3 -> 0.85; else -> 1.0
    }

    /** 过度开垦水土流失：坡地无梯田年流失率，产量衰减。 */
    fun erosionRate(slopeDeg: Double, terrace: Boolean, forestClearedRatio: Double): Double {
        if (terrace) return 0.002
        return (slopeDeg / 25.0) * 0.03 * (0.5 + forestClearedRatio)
    }
}
