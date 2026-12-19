package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * boundary-fix B2 门禁（L13 重锚改靶）：原包 ItemCatalog.priceFloor/
 * priceCeiling 与 HEAD 已入仓 PriceGuard（注释明令所有单价钳制只走
 * PriceGuard、禁止再手写 coerceIn(base/2, base*2)）是重复真值，
 * 故不新增 priceFloor/ceiling，B2 断言改测 PriceGuard.clampUnitPrice：
 * basePrice 漏价/损坏（<=0）钳制不抛异常、结果恒 >=1；正常价区间
 * [base/2, base*2] 与极品哨兵 Int.MAX 上限不回绕。
 */
class BoundaryClampTest {

    @Test fun priceClampNeverEmptyForNonPositiveBasePrice() {
        for (base in listOf(Int.MIN_VALUE, -100, -1, 0, 1, 2, 3)) {
            for (value in listOf(Long.MIN_VALUE, -100L, 0L, 1L, Long.MAX_VALUE)) {
                val clamped = PriceGuard.clampUnitPrice(value, base)
                assertTrue("base=$base value=$value clamped=$clamped",
                    clamped >= 1)
            }
        }
        // base<=0 按 safeBase=1：区间 [1,2]
        assertEquals(1, PriceGuard.clampUnitPrice(0L, 0))
        assertEquals(2, PriceGuard.clampUnitPrice(Long.MAX_VALUE, 0))
    }

    @Test fun priceClampUnchangedForNormalAndSentinelPrices() {
        assertEquals(1, PriceGuard.clampUnitPrice(0L, 2))
        assertEquals(4, PriceGuard.clampUnitPrice(Long.MAX_VALUE, 2))
        assertEquals(50_000, PriceGuard.clampUnitPrice(0L, 100_000))
        assertEquals(200_000, PriceGuard.clampUnitPrice(Long.MAX_VALUE, 100_000))
        // 极品哨兵 Int.MAX：上限钳 Int 顶不回绕
        assertEquals(Int.MAX_VALUE,
            PriceGuard.clampUnitPrice(Long.MAX_VALUE, Int.MAX_VALUE))
        assertEquals(Int.MAX_VALUE / 2,
            PriceGuard.clampUnitPrice(0L, Int.MAX_VALUE))
    }
}
