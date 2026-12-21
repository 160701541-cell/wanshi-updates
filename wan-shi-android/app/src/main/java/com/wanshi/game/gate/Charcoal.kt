package com.wanshi.game.gate

// stage 纯函数: forestry-charcoal-spec-1719 第一片 + charcoal-firewood-spec-1740 守恒门
// 未合入主源。根因: 木炭无生产端, 冶炼链断供 (ItemCatalog:245 / ActionRules:343-346)。
object Charcoal {
    const val POOL_MAX = 40
    const val FIREWOOD_PRICE = 1; const val CHARCOAL_PRICE = 3; const val WOOD_PRICE = 4
    const val KILN_FIREWOOD_IN = 12; const val KILN_WOOD_IN = 4; const val KILN_OUT = 6
    const val REFINE_IN = 4; const val REFINE_OUT = 2; const val FINE_PRICE = 8

    enum class Weather { CLEAR, RAIN, SNOW }
    enum class Season { SPRING, SUMMER, AUTUMN, WINTER }

    // 采薪: 随机3..6 +冬1 +熟练(0..2钳) +雨雪-1; 抽池每2份扣1(向上取整), 池0无获
    data class Gather(val got: Int, val poolAfter: Int)
    fun gatherFirewood(pool: Int, roll: Int, season: Season, skill: Int, w: Weather): Gather {
        require(pool in 0..POOL_MAX && roll in 3..6)
        var want = roll + (if (season == Season.WINTER) 1 else 0) + skill.coerceIn(0, 2) -
            (if (w == Weather.CLEAR) 0 else 1)
        want = want.coerceAtLeast(0)
        val affordable = pool * 2 // 每1池出2份
        val got = minOf(want, affordable)
        val cost = (got + 1) / 2
        return Gather(got, pool - cost)
    }

    // 伐木保持: 随机2..5+冬1+熟练+雨雪-1, 1:1扣池
    fun fellWood(pool: Int, roll: Int, season: Season, skill: Int, w: Weather): Gather {
        require(pool in 0..POOL_MAX && roll in 2..5)
        var want = roll + (if (season == Season.WINTER) 1 else 0) + skill.coerceIn(0, 2) -
            (if (w == Weather.CLEAR) 0 else 1)
        val got = minOf(want.coerceAtLeast(0), pool)
        return Gather(got, pool - got)
    }

    // 炭窑: 薪柴12->炭6 或 木料4->炭6; 雨-1雪-2; 料不足整窑拒绝零扣
    data class Kiln(val ok: Boolean, val charcoal: Int, val firewoodLeft: Int, val woodLeft: Int)
    fun burnKiln(firewood: Int, wood: Int, useWood: Boolean, w: Weather): Kiln {
        val penalty = when (w) { Weather.CLEAR -> 0; Weather.RAIN -> 1; Weather.SNOW -> 2 }
        if (useWood) {
            if (wood < KILN_WOOD_IN) return Kiln(false, 0, firewood, wood)
            return Kiln(true, KILN_OUT - penalty, firewood, wood - KILN_WOOD_IN)
        }
        if (firewood < KILN_FIREWOOD_IN) return Kiln(false, 0, firewood, wood)
        return Kiln(true, KILN_OUT - penalty, firewood - KILN_FIREWOOD_IN, wood)
    }

    // 精炼: 粗炭4->精炭2, 不足拒绝零扣; 防套利: 成本12<售16, 且粗炭直售12不亏
    fun refine(coarse: Int): Pair<Boolean, Int> =
        if (coarse < REFINE_IN) false to coarse else true to coarse - REFINE_IN

    // 防套利守卫: 任一路线产出市值不得超过投入市值*1.6 (薪柴12->18=1.5, 木料16->18=1.125, 精炼12->16=1.33)
    fun arbitrageOk(inValue: Int, outValue: Int): Boolean = inValue > 0 && outValue * 10 <= inValue * 16

    // wood池日恢复: 春夏4/秋3/冬2, 雪-1; 树龄结构倍率钳0.4..1.6; 过度砍伐减半; 不超上限
    fun poolRecover(pool: Int, season: Season, snow: Boolean, matureRatio: Double, overcut: Boolean): Int {
        val base = when (season) { Season.SPRING, Season.SUMMER -> 4; Season.AUTUMN -> 3; Season.WINTER -> 2 } -
            (if (snow) 1 else 0)
        val mult = (matureRatio / 0.5).coerceIn(0.4, 1.6)
        var gain = (base * mult).toInt()
        if (overcut) gain /= 2
        return minOf(POOL_MAX, pool + gain.coerceAtLeast(0))
    }

    fun isOvercut(felledToday: Int, poolBefore: Int): Boolean =
        poolBefore > 0 && felledToday * 4 > poolBefore * 3 // >75%

    // hazardForest分源: 窑+1/日, 夏晴连3日旱+1, 秋落叶+1/2日(以fallDayParity计), 雨雪-2, 巡山-5; 钳0..100
    fun hazardStep(h: Int, kilnRunning: Boolean, drought: Boolean, autumnLeafDay: Boolean,
                   w: Weather, patrol: Boolean): Int {
        var d = 0
        if (kilnRunning) d += 1
        if (drought) d += 1
        if (autumnLeafDay) d += 1
        if (w != Weather.CLEAR) d -= 2
        if (patrol) d -= 5
        return (h + d).coerceIn(0, 100)
    }
    // 征兆档: <30无 /30焦糊味 /50烟柱 /80不可阻 /100爆发(须=100)
    fun hazardTier(h: Int): Int = when { h >= 100 -> 4; h >= 80 -> 3; h >= 50 -> 2; h >= 30 -> 1; else -> 0 }

    // NPC同池对账: 樵夫+炭户+玩家同抽一池, 总扣池<=池存量, 集市单品上限60
    fun marketCap(current: Int, add: Int): Int = minOf(60, current + add.coerceAtLeast(0))

    // 冶炼不断供门: 炭户日产(窑数*6, 天气修正) >= 日耗(生铁1/铜1/银金2)
    fun smeltSupplyOk(kilns: Int, w: Weather, iron: Int, copper: Int, silverGold: Int): Boolean {
        val per = KILN_OUT - when (w) { Weather.CLEAR -> 0; Weather.RAIN -> 1; Weather.SNOW -> 2 }
        return kilns * per >= iron + copper + silverGold * 2
    }
}
