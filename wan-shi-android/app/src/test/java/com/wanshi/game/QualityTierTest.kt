package com.wanshi.game

import com.wanshi.game.render3d.DeviceSpec
import com.wanshi.game.render3d.QualityProfile
import com.wanshi.game.render3d.QualityDetector
import com.wanshi.game.render3d.QualityTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 旗舰机吃满配置回归：一加 Ace 5 Pro 一类定满配，低端机不误上。 */
class QualityTierTest {
    private fun spec(ram: Double, hz: Float, cores: Int = 8,
                     vulkan: Int = QualityDetector.VULKAN_1_1, sdk: Int = 35) =
        DeviceSpec(ram, cores, hz, vulkan, sdk)

    @Test fun flagshipGetsUltra120() {
        // 一加 Ace 5 Pro 一类：120Hz + 12/16GB + 8核 + Vulkan1.1+
        val p = QualityDetector.detect(spec(ram = 15.5, hz = 120f))
        assertEquals(QualityTier.ULTRA, p.tier)
        assertEquals(120, p.targetFps)
        assertEquals(24, p.npcCap)
        assertTrue(p.farPlaneM >= 1400.0)
        assertEquals(4096, p.shadowMapSize)
        assertTrue(p.preferVulkan)
        assertTrue(p.estimatedBatches() <= p.batchBudget)
    }

    @Test fun tiersDegradeGracefully() {
        assertEquals(QualityTier.HIGH,
            QualityDetector.detect(spec(ram = 8.0, hz = 90f)).tier)
        assertEquals(QualityTier.MEDIUM,
            QualityDetector.detect(spec(ram = 6.0, hz = 60f)).tier)
        assertEquals(QualityTier.LOW,
            QualityDetector.detect(spec(ram = 3.0, hz = 60f, cores = 4, vulkan = 0)).tier)
        // 120Hz 屏但内存小/Vulkan 旧：不误判满配
        assertTrue(QualityDetector.detect(spec(ram = 6.0, hz = 120f)).tier != QualityTier.ULTRA)
        assertTrue(QualityDetector.detect(spec(ram = 16.0, hz = 120f, vulkan = 0)).tier != QualityTier.ULTRA)
    }

    @Test fun fpsNeverExceedsScreenAndLowKeepsBudget() {
        val p = QualityDetector.detect(spec(ram = 16.0, hz = 90f))
        assertTrue(p.targetFps <= 90)
        val low = QualityDetector.detect(spec(ram = 3.0, hz = 60f, cores = 4, vulkan = 0))
        assertTrue(low.estimatedBatches() <= 50)
        assertEquals(5, low.npcCap)
    }

    @Test fun beastCapDynamicByReservedBaseline() {
        // 公式: min(天花板, floor((预算-reserved-发光2-vfxCap-灵兽7)/7))
        assertEquals(8, QualityProfile.ULTRA.beastCap(reservedBatches = 87))
        assertEquals(7, QualityProfile.ULTRA.beastCap(reservedBatches = 88))
        assertEquals(8, QualityProfile.HIGH.beastCap(reservedBatches = 39))
        assertEquals(5, QualityProfile.MEDIUM.beastCap(reservedBatches = 32))
        assertEquals(3, QualityProfile.LOW.beastCap(reservedBatches = 18))
        assertEquals(2, QualityProfile.LOW.beastCap(reservedBatches = 19))
        // 满配估算基线下四档全 0: 预算不够不硬凑 (LOW72>50/ULTRA209>160 根因)
        for (p in listOf(QualityProfile.LOW, QualityProfile.MEDIUM,
                         QualityProfile.HIGH, QualityProfile.ULTRA)) {
            assertEquals("${p.tier}", 0, p.beastCap(p.reservedEstimate()))
            assertEquals("${p.tier}", 0, p.beastCap(p.estimatedBatches()))
        }
        // 无灵兽预留时 ULTRA 旧估算基线可容 1 只
        assertEquals(1, QualityProfile.ULTRA.beastCap(
            QualityProfile.ULTRA.estimatedBatches(), petReserved = false))
    }

    @Test fun beastCapNeverBreaksBudgetAndMonotonic() {
        for (p in listOf(QualityProfile.LOW, QualityProfile.MEDIUM,
                         QualityProfile.HIGH, QualityProfile.ULTRA)) {
            var prev = Int.MAX_VALUE
            for (reserved in 0..220 step 7) {
                val cap = p.beastCap(reserved)
                assertTrue(cap in 0..p.beastTierCeiling)
                assertTrue("cap=$cap reserved=$reserved", cap <= prev)
                prev = cap
                if (cap > 0) assertTrue(
                    reserved + QualityProfile.GLOW_BATCHES + p.vfxCap +
                        (cap + 1) * 7 <= p.batchBudget)
            }
        }
        assertEquals(55, QualityProfile.LOW.reservedEstimate())
        assertEquals(80, QualityProfile.MEDIUM.reservedEstimate())
        assertEquals(110, QualityProfile.HIGH.reservedEstimate())
        assertEquals(150, QualityProfile.ULTRA.reservedEstimate())
        assertEquals(200, QualityProfile.ULTRA.reservedEstimate(personParts = 7))
    }
}
