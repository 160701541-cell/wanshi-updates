// 纸墨印刷第一片 stage（paper-ink-printing-spec-1722）：纯函数，未合入主源。
// 玩家与 NPC 纸匠/书商/抄手共用同一纸品/消耗/批量经济/抄写/藏书规则；拒绝零消耗。
package com.wanshi.game.gate

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

object PaperInk {
    enum class Paper(val cn: String, val price: Int, val studyEff: Double, val moistureFactor: Double) {
        GRASS("草纸", 1, 0.7, 2.0), BAMBOO("竹纸", 2, 1.0, 1.0), XUAN("宣纸", 3, 1.15, 0.5)
    }
    enum class BookTier(val cn: String, val minLiteracy: Int, val minPaper: Paper,
                        val copyMinutes: Int, val paperQty: Int, val inkQty: Int, val basePrice: Int) {
        ENLIGHTEN("启蒙读本", 20, Paper.BAMBOO, 180, 3, 1, 12),
        BOOK("书籍", 40, Paper.BAMBOO, 300, 5, 2, 25),
        CLASSIC("典籍", 80, Paper.XUAN, 480, 8, 3, 0) // 典籍价按目录（农书55/地方志65/算经70/医书80）传入
    }

    data class MakeResult(val ok: Boolean, val reason: String, val hempUsed: Int,
                          val bambooUsed: Int, val paperOut: Int, val minutes: Int, val stamina: Int)
    /** 造纸分流：麻×2→草纸×8、竹×2→竹纸×5、竹×2+麻×1→宣纸×5，均120min/体力12；料不足拒绝零消耗。 */
    fun makePaper(paper: Paper, hemp: Int, bamboo: Int): MakeResult {
        val (needHemp, needBamboo, out) = when (paper) {
            Paper.GRASS -> Triple(2, 0, 8); Paper.BAMBOO -> Triple(0, 2, 5); Paper.XUAN -> Triple(1, 2, 5)
        }
        if (hemp < needHemp || bamboo < needBamboo)
            return MakeResult(false, "原料不足（需麻纤维$needHemp、竹材$needBamboo）", 0, 0, 0, 0, 0)
        return MakeResult(true, "成纸", needHemp, needBamboo, out, 120, 12)
    }

    data class StationeryUse(val paper: Double, val ink: Double, val brush: Double)
    /** 习字/抄写每小时耗纸1、墨0.25（4时耗1，小数累计防连点套利）、笔0.05（20时耗1）；缺砚墨耗×2，书斋内借砚免。坏输入钳0。 */
    fun stationeryUse(hours: Double, hasInkstone: Boolean, inBookshop: Boolean): StationeryUse {
        val h = if (hours.isNaN() || hours < 0) 0.0 else hours
        val inkFactor = if (hasInkstone || inBookshop) 1.0 else 2.0
        return StationeryUse(h, h * 0.25 * inkFactor, h * 0.05)
    }
    /** 抄写/制账册/写契约须笔+墨+纸齐全，缺一拒绝明示；读书本身不耗文房不在此查。 */
    fun missingStationery(hasBrush: Boolean, ink: Double, paper: Int): String? = when {
        !hasBrush -> "缺毛笔"; ink.isNaN() || ink <= 0 -> "缺墨锭"; paper <= 0 -> "缺纸"; else -> null
    }

    /** 批量经济（分钟）：雕版刻版300+每批10本120；活字排版120+每批10本180。两路每批均耗纸30（竹纸起）+墨2。 */
    fun woodblockMinutes(books: Int): Int = if (books <= 0) 0 else 300 + ceil(books / 10.0).toInt() * 120
    fun movableMinutes(books: Int): Int = if (books <= 0) 0 else 120 + ceil(books / 10.0).toInt() * 180
    fun printBatchPaper(books: Int): Int = if (books <= 0) 0 else ceil(books / 10.0).toInt() * 30
    fun printBatchInk(books: Int): Int = if (books <= 0) 0 else ceil(books / 10.0).toInt() * 2
    /** 印刷门禁：雕版刻版识字≥60、活字识字≥40且须printing研究解锁、纸须竹纸起；拒绝零消耗。 */
    fun printGate(woodblock: Boolean, literacy: Int, printingUnlocked: Boolean, paper: Paper): String? = when {
        paper == Paper.GRASS -> "草纸不能印书，须竹纸起"
        woodblock && literacy < 60 -> "刻版须识字≥60"
        !woodblock && literacy < 40 -> "活字排版须识字≥40"
        !woodblock && !printingUnlocked -> "活字印刷未解锁，只许雕版/抄写"
        else -> null
    }
    /** 版面磨损：每印100本品质-1档，错字率0→2%→5%（2档封顶）；修版120min+木料1复原。 */
    fun blockTypoRate(totalPrinted: Int): Double = when {
        totalPrinted < 100 -> 0.0; totalPrinted < 200 -> 0.02; else -> 0.05
    }

    data class CopyResult(val ok: Boolean, val reason: String, val quality: Double,
                          val price: Double, val typoRate: Double, val readingEff: Double)
    /** 抄写分层：识字门禁+纸品门禁；品质=识字/100钳0.5..1.0，售价×品质（宣纸抄本再×1.2），错字=(1-品质)×10%。 */
    fun copyBook(tier: BookTier, literacy: Int, paper: Paper, catalogPrice: Int = tier.basePrice): CopyResult {
        if (literacy < tier.minLiteracy)
            return CopyResult(false, "识字不足（抄${tier.cn}须≥${tier.minLiteracy}）", 0.0, 0.0, 0.0, 0.0)
        if (paper.ordinal < tier.minPaper.ordinal)
            return CopyResult(false, "纸品不足（抄${tier.cn}须${tier.minPaper.cn}起）", 0.0, 0.0, 0.0, 0.0)
        val q = min(1.0, max(0.5, literacy / 100.0))
        val price = catalogPrice * q * if (paper == Paper.XUAN) 1.2 else 1.0
        return CopyResult(true, "抄成", q, price, (1 - q) * 0.10, 0.8 + 0.2 * q)
    }
    /** 防套利收购：书斋同题库存≥10拒收（返回-1）；收购价≤材料成本×1.1。 */
    fun bookshopBuyback(copyPrice: Double, materialCost: Double, sameTitleStock: Int): Double {
        if (sameTitleStock >= 10) return -1.0
        val p = if (copyPrice.isNaN()) 0.0 else max(0.0, copyPrice)
        val c = if (materialCost.isNaN()) 0.0 else max(0.0, materialCost)
        return min(p, c * 1.1)
    }

    enum class LibraryTier { NONE, SMALL, COLLECTOR }
    fun libraryTier(books: Int): LibraryTier = when {
        books >= 50 -> LibraryTier.COLLECTOR; books >= 10 -> LibraryTier.SMALL; else -> LibraryTier.NONE
    }
    fun loanDeposit(price: Double): Double = if (price.isNaN()) 0.0 else max(0.0, price) * 0.5
    fun overdueFine(price: Double, overdueDays: Int): Double =
        if (price.isNaN() || overdueDays <= 0) 0.0 else max(0.0, price) * 0.02 * overdueDays
    /** 藏书受潮月损耗率：雨季无箱2%/有箱0.2%，宣纸典籍减半，非雨季0。损耗先扣低品质由合入层按计数执行。 */
    fun moistureLossRate(rainySeason: Boolean, hasWoodBox: Boolean, xuanClassic: Boolean): Double {
        if (!rainySeason) return 0.0
        var r = if (hasWoodBox) 0.002 else 0.02
        if (xuanClassic) r *= 0.5
        return r
    }

    data class StudyResult(val ok: Boolean, val reason: String, val proficiency: Int,
                           val qualityAfter: Double, val consumed: Boolean)
    /** 秘籍载体：玉简研习即耗熟练满额5；纸本不消失品质-0.3，二手熟练5→3→1，品质<0.4不可再研习。 */
    fun studyManual(jadeSlip: Boolean, quality: Double, timesStudied: Int): StudyResult {
        if (jadeSlip) return StudyResult(true, "玉简研习，简碎功成", 5, 0.0, true)
        val q = if (quality.isNaN()) 0.0 else quality
        if (q < 0.4) return StudyResult(false, "纸本品质<0.4，字迹漫漶不可再研习", 0, q, false)
        val prof = when (timesStudied) { 0 -> 5; 1 -> 3; else -> 1 }
        return StudyResult(true, "纸本研习，书仍在", prof, max(0.0, q - 0.3), false)
    }
    /** 抄录已习得功法：识字≥60+宣纸10+墨3+600min，售价原价×0.6，不可再抄、书斋不收购。返回售价，拒绝-1。 */
    fun transcribeTechnique(literacy: Int, xuanPaper: Int, ink: Int, originalPrice: Int,
                            alreadyTranscribedCopy: Boolean): Double {
        if (alreadyTranscribedCopy || literacy < 60 || xuanPaper < 10 || ink < 3) return -1.0
        return max(0, originalPrice) * 0.6
    }

    data class PapermakerDay(val bambooUsed: Int, val hempUsed: Int, val paperOut: Int, val stopped: Boolean)
    /** NPC纸匠日结：按库存缺口造竹纸（竹×2→5/批），竹材断供停产明示；与玩家同配方不凭空。 */
    fun npcPapermakerDay(bambooStock: Int, hempStock: Int, wantedBatches: Int): PapermakerDay {
        val batches = min(max(0, wantedBatches), max(0, bambooStock) / 2)
        return PapermakerDay(batches * 2, 0, batches * 5, batches < max(0, wantedBatches))
    }
}
