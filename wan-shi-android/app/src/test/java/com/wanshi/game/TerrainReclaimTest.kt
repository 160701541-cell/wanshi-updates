package com.wanshi.game

import org.junit.Assert.*
import org.junit.Test

class TerrainReclaimTest {
    @Test fun heightfieldAndReclaim() {
        // 村台地平整，远处起伏
        assertEquals(0.0, TerrainReclaim.heightM(7, 21.0, 26.0), 0.01)
        var maxH = 0.0
        for (x in 0..2000 step 100) for (y in 0..2000 step 100)
            maxH = maxOf(maxH, kotlin.math.abs(TerrainReclaim.heightM(7, x.toDouble(), y.toDouble())))
        assertTrue("远处应有起伏 maxH=$maxH", maxH > 8)
        // 开荒评估与熟化
        val eval = TerrainReclaim.evaluate(7, 300.0, 300.0, 100.0)
        assertNotNull(eval)
        assertTrue(eval!!.matureYieldJinPerMu > 80)
        assertEquals(0.35, TerrainReclaim.yieldFactor(0.5), 0.001)
        assertEquals(1.0, TerrainReclaim.yieldFactor(4.0), 0.001)
        assertTrue(TerrainReclaim.erosionRate(20.0, false, 0.8) >
            TerrainReclaim.erosionRate(20.0, true, 0.8))
        println("TERRAIN maxH=$maxH eval=$eval")
    }
}
