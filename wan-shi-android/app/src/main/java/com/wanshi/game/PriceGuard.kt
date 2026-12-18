// 极品灵石价格溢出守卫：basePrice=20亿时 base*2 在 Int 下回绕为负，
// 旧 coerceIn(max(1,base/2), base*2) 下限>上限抛异常闪退；同链百分比缩放
// 与结算总价亦回绕贱卖/负价。统一走 Long 中间量+饱和封顶 Int.MAX。
// 语义：base=20亿时上限饱和为 2,147,483,647（约1.07倍）而非意图40亿，
// Int 字段装不下；真2倍须全链升 Long 另立项。

package com.wanshi.game

import kotlin.math.max
import kotlin.math.min

/** 价格守卫：所有单价钳制/百分比缩放/总价只走这里，禁止再手写 coerceIn(base/2, base*2)。 */
object PriceGuard {
    /** 百分比系数硬界：现有区域系数 65..185、库存压力 -40..0、季节 85..115，
     *  钳到 1..1000 只防坏数据/未来叠加失控，不改变现行任何合法系数。 */
    const val MIN_PERCENT = 1
    const val MAX_PERCENT = 1000

    /**
     * 把任意来源的价格（存档/区域叠加/盘货漂移）钳回 [max(1,base/2), min(base*2, Int.MAX)]。
     * base<=0（坏目录/坏存档）按 1 处理，结果恒 >=1；下限<=上限恒成立，永不抛异常。
     */
    fun clampUnitPrice(value: Long, basePrice: Int): Int {
        val safeBase = max(1, basePrice).toLong()
        val lo = max(1L, safeBase / 2)
        val hi = min(safeBase * 2, Int.MAX_VALUE.toLong())
        return value.coerceIn(lo, hi).toInt()
    }

    /** 单价按百分比缩放（区域/技能/性格/季节共用）：Long 中间量，饱和封顶，恒 >=1。 */
    fun scalePercent(unitPrice: Int, percent: Int): Int {
        val pct = percent.coerceIn(MIN_PERCENT, MAX_PERCENT).toLong()
        val scaled = max(1, unitPrice).toLong() * pct / 100
        return scaled.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }

    /** 总价 Long 中间量；quantity<=0 时为 0。落回 Int 字段前必须过 [totalFitsInt]。 */
    fun totalPrice(unitPrice: Int, quantity: Int): Long =
        max(1, unitPrice).toLong() * max(0, quantity).toLong()

    /** 总价能否安全落进 Int 银两/财富字段；不能则交易必须拒绝，禁止 toInt() 截断。 */
    fun totalFitsInt(total: Long): Boolean = total in 0..Int.MAX_VALUE.toLong()
}
