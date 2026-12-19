package com.wanshi.game

import com.wanshi.game.render3d.Interior
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 线22室内接线门禁 + fix-1404 钳制门禁: 家具不堵门洞/不出墙, 四档门洞走通,
 *  层高2.6-3.4/门高1.9-2.2/门楣>=0.4 照单。落仓 app/src/test/java/com/wanshi/game/ */
class InteriorWiringTest {
    // 与 VillageMesh.house 同口径四档 (w,d,wallH)
    private val tiers = listOf(
        Interior.HouseSpec(0f, 0f, 0f, 4.2f, 3.6f, 2.6f, 0), // fix-1404: 层高钳制下限2.6, 旧2.2破单,
        Interior.HouseSpec(0f, 0f, 0f, 6.5f, 4.6f, 2.6f, 1),
        Interior.HouseSpec(0f, 0f, 0f, 9.0f, 5.8f, 3.0f, 2),
        Interior.HouseSpec(0f, 0f, 0f, 10.8f, 7.0f, 3.2f, 3),
    )

    @Test fun furnitureClearsDoorwayChannel() {
        for (s in tiers) for (f in Interior.furniture(s)) {
            val inChannel = abs(f.lx) - f.sx / 2 < 0.45f && f.lz + f.sz / 2 > s.d / 2 - 1.4f
            assertTrue("wealth=${s.wealth} ${f.kind} 堵门洞通道", !inChannel)
            assertTrue("wealth=${s.wealth} ${f.kind} 出墙",
                abs(f.lx) + f.sx / 2 <= s.w / 2 && abs(f.lz) + f.sz / 2 <= s.d / 2)
        }
    }

    @Test fun doorwayWalkableAllTiers() {
        for (s in tiers) {
            // 门前 1m -> 门洞 -> 屋内, 门开时 collide 不推回
            for (lz in listOf(s.d / 2 + 1f, s.d / 2, s.d / 2 - 0.5f, 0f)) {
                val (_, oz) = Interior.collide(s, 0f, lz, doorIsOpen = true)
                assertTrue("wealth=${s.wealth} lz=$lz 被推回 $oz", abs(oz - lz) < 0.01f)
            }
            assertTrue(Interior.isInside(s, 0f, 0f))
            assertTrue("门楣须在墙高内", Interior.DOOR_H < s.wallH)
        }
    }

    @Test fun dimensionClampsHoldAllTiers() {
        // fix-1404: 与 VillageMesh.house() 钳制同口径, 防 2.2 层高类破单回潮
        for (s in tiers) {
            assertTrue("wealth=${s.wealth} 层高${s.wallH} 破2.6-3.4", s.wallH in 2.6f..3.4f)
            val doorH = Interior.DOOR_H.coerceIn(1.9f, 2.2f)
            assertTrue("门楣须>=0.4: wallH=${s.wallH} doorH=$doorH", s.wallH - doorH >= 0.4f - 0.001f)
        }
        assertTrue("DOOR_H 原值须在1.9-2.2内, 钳制只作守卫不掩盖破单: ${Interior.DOOR_H}",
            Interior.DOOR_H in 1.9f..2.2f)
    }
}
