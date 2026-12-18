package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.4.1 寻路+速度：策划 getspeedmodel 数值断言 + 自动玩家村东→医馆验收。 */
class PathSpeedTest {
    @Test fun plannerTerrainCoefsHold() {
        // 策划 terrains 表原值，施工照单不许改
        assertEquals(1.15, PathSpeed.Terrain.OFFICIAL_ROAD.coef, 0.0)
        assertEquals(1.10, PathSpeed.Terrain.MAIN_STREET.coef, 0.0)
        assertEquals(1.00, PathSpeed.Terrain.RAMMED.coef, 0.0)
        assertEquals(0.92, PathSpeed.Terrain.LANE.coef, 0.0)
        assertEquals(0.85, PathSpeed.Terrain.GRASS.coef, 0.0)
        assertEquals(0.78, PathSpeed.Terrain.FIELD.coef, 0.0)
        assertEquals(0.62, PathSpeed.Terrain.FOREST.coef, 0.0)
        assertEquals(0.60, PathSpeed.Terrain.SNOW.coef, 0.0)
        assertEquals(0.45, PathSpeed.Terrain.SHALLOW.coef, 0.0)
    }

    @Test fun plannerGaitsAndSpeedFormula() {
        assertEquals(1.17, PathSpeed.Gait.WALK.ms, 0.0)   // 4.2km/h 锚
        assertEquals(3.4, PathSpeed.Gait.RUN.ms, 0.0)
        assertEquals(4.6, PathSpeed.Gait.SPRINT.ms, 0.0)
        // 实际速度=步态×地表：常步主街 1.29m/s（策划 walkMs），奔跑主街 3.74
        assertEquals(1.287, PathSpeed.speedMs(PathSpeed.Gait.WALK, PathSpeed.Terrain.MAIN_STREET), 0.01)
        assertEquals(3.74, PathSpeed.speedMs(PathSpeed.Gait.RUN, PathSpeed.Terrain.MAIN_STREET), 0.01)
        // 马路加速 buff 真实存在：主街比田野快 41%
        val ratio = PathSpeed.speedMs(PathSpeed.Gait.WALK, PathSpeed.Terrain.MAIN_STREET) /
            PathSpeed.speedMs(PathSpeed.Gait.WALK, PathSpeed.Terrain.FIELD)
        assertTrue("主街/田野速度比应>1.35 实=$ratio", ratio > 1.35)
        // 步频随速度单调，扬尘公式（策划 visualRules）
        assertTrue(PathSpeed.stepFreqHz(3.4) > PathSpeed.stepFreqHz(1.17))
        assertEquals(0, PathSpeed.dustPerSec(1.17))
        assertTrue(PathSpeed.dustPerSec(3.4) in 10..20)
    }

    @Test fun autoPlayerEastToClinicPrefersMainStreet() {
        val seed = 12345
        val assembly = SettlementGen.L1.assembly(seed)
        val clinic = assembly.first { it.kind == "医馆" }
        val (sa, sb) = SettlementGen.L1.streetIso(seed)
        // 村东：主街东端（x 大的一端）
        val east = if (sa.first > sb.first) sa else sb
        val route = PathSpeed.route(seed, east.first, east.second,
            clinic.entranceX, clinic.entranceY)
        assertNotNull("村东到医馆应有路", route)
        route!!
        println("PATH east->clinic lenM=${route.lengthM} streetShare=${route.streetShare} secs=${route.seconds} pts=${route.points.size}")
        assertTrue("路径应主要走主街 share=${route.streetShare}", route.streetShare > 0.45)
        // 用时优于直线穿越田野（直线距离/田野速度）
        val straightM = kotlin.math.hypot(clinic.entranceX - east.first,
            clinic.entranceY - east.second) * PathSpeed.M_PER_UNIT
        val straightSecs = straightM / PathSpeed.speedMs(PathSpeed.Gait.WALK, PathSpeed.Terrain.FIELD)
        assertTrue("寻路用时 ${route.seconds} 应优于直线穿越 $straightSecs",
            route.seconds < straightSecs * 1.15)
        // 路径点不落在建筑内
        for (p in route.points) {
            val inside = assembly.any { b ->
                p.x > b.x + 0.15 && p.x < b.x + b.dx - 0.15 &&
                    p.y > b.y + 0.15 && p.y < b.y + b.dy - 0.15 }
            assertTrue("路径点不应在建筑内 $p", !inside)
        }
    }

    @Test fun routeDeterministicAndWinterSlower() {
        val a = PathSpeed.route(777, 30.0, 8.0, -10.0, 8.0)
        val b = PathSpeed.route(777, 30.0, 8.0, -10.0, 8.0)
        assertNotNull(a); assertEquals(a!!.lengthM, b!!.lengthM, 0.001)
        val winter = PathSpeed.route(777, 30.0, 8.0, -10.0, 8.0, winter = true)
        assertNotNull(winter)
        assertTrue("冬日应更慢 ${winter!!.seconds} vs ${a.seconds}", winter.seconds >= a.seconds)
    }

    @Test fun stickSpeedContinuousNoGaitJump() {
        val t = PathSpeed.Terrain.RAMMED
        assertEquals(0.0, PathSpeed.speedForStick(0.0, t), 0.001)
        assertEquals(PathSpeed.Gait.RUN.ms, PathSpeed.speedForStick(1.0, t), 0.001)
        var prev = 0.0
        for (i in 0..100) {
            val v = PathSpeed.speedForStick(i / 100.0, t)
            assertTrue("speed jump $prev->$v at $i", v - prev < 0.11)
            assertTrue(v >= prev)
            prev = v
        }
    }
}
