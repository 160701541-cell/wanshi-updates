package com.wanshi.game

import com.wanshi.game.render3d.Interior
import com.wanshi.game.render3d.VillageMesh
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** building-fix-1422 门禁: 公共建筑碰撞登记/比例照单/贫富分层/实心盒。
 *  根因: 图纸版私塾/医馆/铁匠 house(m,...) 直落基础层丢弃 HouseSpec,
 *  碰撞永不命中整栋穿墙; 店面/摊台/井台/牌坊柱/城门石墩无碰撞盒。 */
class BuildingFix1422Test {

    // MainScenePlan 公共地块: school/clinic 14x10, smithy 12x9, ancestral 22x14
    private fun pubSpec(kind: String, plotW: Float, plotD: Float, cz: Float): Interior.HouseSpec {
        val pd = VillageMesh.publicDims(kind)
        return Interior.HouseSpec(0f, cz, if (cz > 0f) 3.14159f else 0f,
            plotW * pd[0], plotD * pd[1], pd[2], pd[3].toInt(), kind, pd[4])
    }

    @Test fun publicProportionsOnSpec() {
        for ((kind, pw, pd2) in listOf(
            Triple("school", 14f, 10f), Triple("clinic", 14f, 10f),
            Triple("smithy", 12f, 9f), Triple("ancestral_hall", 22f, 14f))) {
            val s = pubSpec(kind, pw, pd2, -58f)
            assertTrue("$kind 层高 ${s.wallH} 破 2.6-3.4", s.wallH in 2.6f..3.4f)
            assertTrue("$kind 门宽 ${s.doorW} 双扇须 1.8-2.2", s.doorW in 1.8f..2.2f)
            assertTrue("$kind 门楣须>=0.4", s.wallH - Interior.DOOR_H >= 0.4f - 0.001f)
            val slope = VillageMesh.tierSlopeDeg(s.wealth, kind)
            assertTrue("$kind 坡度 $slope 破 24-38", slope in 24f..38f)
            assertTrue("$kind 足迹须大于旧民居 9x5.8", s.w > 9f && s.d > 5.8f)
        }
    }

    @Test fun wealthSlopeTiersDistinct() {
        val slopes = (0..3).map { VillageMesh.tierSlopeDeg(it) }
        assertTrue("四档坡度须互异分层: $slopes", slopes.toSet().size == 4)
        assertTrue("坡度全在 24-38", slopes.all { it in 24f..38f })
        assertTrue("富>殷实>贫>赤贫", slopes[3] > slopes[2] && slopes[2] > slopes[1] && slopes[1] > slopes[0])
    }

    @Test fun publicWallsBlockDoorwayPasses() {
        // 私塾门朝南 (cz<0,yaw0): 侧墙/北墙阻挡, 门洞放行, 室内家具阻挡
        val s = pubSpec("school", 14f, 10f, -58f).copy(cx = 0f, cz = 0f, yaw = 0f)
        assertTrue("北墙须阻挡", Interior.isWallBlocked(s, 0f, -s.d / 2 + 0.1f))
        assertTrue("东墙须阻挡", Interior.isWallBlocked(s, s.w / 2 - 0.1f, 0f))
        assertFalse("门洞须放行", Interior.isWallBlocked(s, 0f, s.d / 2 - 0.1f))
        assertFalse("门外须放行", Interior.isWallBlocked(s, 0f, s.d / 2 + 1f))
        // 铁匠铺门朝北 (yaw PI): 北侧门洞放行, 南墙阻挡
        val sm = pubSpec("smithy", 12f, 9f, 40f).copy(cx = 0f, cz = 0f)
        assertFalse("铁匠北门洞须放行", Interior.isWallBlocked(sm, 0f, -sm.d / 2 + 0.1f))
        assertTrue("铁匠南墙须阻挡", Interior.isWallBlocked(sm, 0f, sm.d / 2 - 0.1f))
    }

    @Test fun publicFurnitureByKindNotHome() {
        val kinds = listOf("school" to "课桌", "clinic" to "药柜",
            "smithy" to "炉灶", "ancestral_hall" to "供桌")
        for ((kind, expect) in kinds) {
            val s = pubSpec(kind, 14f, 10f, -58f)
            val f = Interior.furniture(s)
            assertTrue("$kind 室内须有$expect: ${f.map { it.kind }}", f.any { it.kind == expect })
            assertFalse("$kind 不得摆民居木床/衣柜",
                f.any { it.kind == "木床" || it.kind == "衣柜" })
            for (it2 in f) {
                assertTrue("$kind ${it2.kind} 出墙",
                    abs(it2.lx) + it2.sx / 2 <= s.w / 2 + 0.001f &&
                        abs(it2.lz) + it2.sz / 2 <= s.d / 2 + 0.001f)
                val inChannel = abs(it2.lx) - it2.sx / 2 < s.doorW / 2 &&
                    it2.lz + it2.sz / 2 > s.d / 2 - 1.4f
                assertFalse("$kind ${it2.kind} 堵门洞通道", inChannel)
            }
        }
    }

    @Test fun solidBoxesBlockAndGatePassageFree() {
        val boxes = listOf(
            Interior.SolidBox(-3.1f, 38f, 0f, 1.5f, 2.3f, "gate-pier"),
            Interior.SolidBox(3.1f, 38f, 0f, 1.5f, 2.3f, "gate-pier"),
            Interior.SolidBox(-13f, 11f, 0f, 0.95f, 0.95f, "well"))
        assertTrue("城门石墩须阻挡", Interior.anySolidBlocked(boxes, -3.1f, 38f))
        assertFalse("城门拱道须放行", Interior.anySolidBlocked(boxes, 0f, 38f))
        assertTrue("井台须阻挡", Interior.anySolidBlocked(boxes, -13f, 11f))
        assertFalse("井旁须放行", Interior.anySolidBlocked(boxes, -11f, 11f))
    }

    @Test fun planVillageRegistersPublicSpecsAndSolids() {
        val plan = MainScenePlan.planFor(7)
        val parts = VillageMesh.buildVillageParts(plan, false)
        val kinds = parts.houseSpecs.map { it.kind }
        for (k in listOf("school", "clinic", "smithy", "ancestral_hall"))
            assertTrue("图纸版须登记 $k 碰撞 spec: $kinds", k in kinds)
        assertTrue("实心盒须登记店面/摊台/井台/牌坊/城门: ${parts.solidBoxes.map { it.kind }}",
            parts.solidBoxes.size >= 30)
        assertTrue("lastSolidBoxes 与 parts 同步",
            VillageMesh.lastSolidBoxes.size == parts.solidBoxes.size)
        // 铁匠铺在村南 (cz>0) 门须朝北临街
        val sm = parts.houseSpecs.first { it.kind == "smithy" }
        assertTrue("铁匠门向须朝北 yaw~PI: ${sm.yaw}", abs(sm.yaw - 3.14159f) < 0.01f)
    }
}
