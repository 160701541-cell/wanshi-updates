package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 施工线12 村落闭环: NPC 沿 A* 行走+驻足 / 步态相位距离积分 / 玩家跟随。 */
class VillageWalkTest {

    @Test fun coordRoundTrip() {
        for ((nx, ny) in listOf(0.1f to 0.62f, 0.46f to 0.86f, 0.9f to 0.94f)) {
            assertEquals(nx, VillageWalk.normX(VillageWalk.isoX(nx.toDouble())), 1e-4f)
            assertEquals(ny, VillageWalk.normY(VillageWalk.isoY(ny.toDouble())), 1e-4f)
        }
        // 世界尺度: 归一化全宽 = 150m
        assertEquals(150f, VillageWalk.distM(0f, 0.8f, 1f, 0.8f), 0.01f)
    }

    @Test fun npcWalkerDwellAndSpeedProfile() {
        val seed = 12345
        val w = VillageWalk.npcWalker(seed = 7, l1Seed = seed, winter = false,
            x0 = 0.15f, x1 = 0.75f, laneY = 0.72f, phase = 0f)
        assertNotNull("村内行走应有 A* 路径", w); w!!
        // 全周期采样: 有驻足 (speed=0), 有行走, 峰值速度不超常步*1.6 (缓入缓出封顶)
        var dwell = 0; var walk = 0; var peak = 0f
        var t = 0f
        while (t < w.periodSec.toFloat()) {
            val s = w.sample(t)
            if (s.speedMs == 0f) dwell++ else walk++
            if (s.speedMs > peak) peak = s.speedMs
            // 采样点不落在建筑内 (路径真值, 非直线穿墙)
            assertTrue("NPC 不应穿建筑 t=$t",
                !PathSpeed.isBlocked(seed, VillageWalk.isoX(s.x.toDouble()),
                    VillageWalk.isoY(s.y.toDouble())))
            t += 0.25f
        }
        assertTrue("应有端点驻足 dwell=$dwell", dwell > 4)
        assertTrue("应有行走段 walk=$walk", walk > 10)
        assertTrue("峰速 $peak 应<=常步主街*1.6", peak <= 1.17f * 1.10f * 1.6f)
        println("WALKER lenM=${w.route.lengthM} legSec=${w.legSec} period=${w.periodSec} peak=$peak")
    }

    @Test fun gaitPhaseIntegratesDistanceNoSlide() {
        val g = VillageWalk.GaitPhase()
        // 常步 1.17m/s 走 10s: 相位增量 = 距离/步长*π, 与分帧粒度无关
        repeat(100) { g.advance(1.17f, 0.1f) }
        val stride = (0.55f + 1.17f * 0.16f).coerceIn(0.6f, 1.15f)
        val expect = 1.17f * 10f / stride * Math.PI.toFloat()
        assertEquals(expect, g.phaseRad, 0.05f)
        assertEquals(1f, g.blend, 0.01f)
        // 停步: 相位冻结 (脚不滑), blend 淡出到站立
        val frozen = g.phaseRad
        repeat(40) { g.advance(0f, 0.05f) }
        assertEquals(frozen, g.phaseRad, 1e-4f)
        assertTrue("blend 应淡出 ${g.blend}", g.blend < 0.05f)
        // 变速不跳相: 相位单调连续
        var prev = g.phaseRad
        for (v in listOf(0.5f, 1.17f, 2.6f, 0.8f, 3.4f)) {
            g.advance(v, 0.016f)
            assertTrue(abs(g.phaseRad - prev) < 0.2f); prev = g.phaseRad
        }
    }

    @Test fun routeFollowerArriveDecelAndStuck() {
        val seed = 12345
        val f = VillageWalk.planWalk(seed, false, 0.15f, 0.72f, 0.75f, 0.72f)
        assertNotNull(f); f!!
        // 到点减速: 余程大时满速, 余程小时降速但不低于 0.35
        val full = f.targetSpeedMs(PathSpeed.Terrain.MAIN_STREET)
        assertTrue(full > 1.5f)
        var state = VillageWalk.FollowState.MOVING
        var guard = 0
        while (state == VillageWalk.FollowState.MOVING && guard++ < 10000) {
            state = f.advance(f.targetSpeedMs(PathSpeed.Terrain.MAIN_STREET), 0.05f, 0.1f)
        }
        assertEquals(VillageWalk.FollowState.ARRIVED, state)
        // 卡住: 实际速度 0 持续 -> STUCK (触发重寻路), 耗尽后 ARRIVED 停下
        val f2 = VillageWalk.planWalk(seed, false, 0.15f, 0.72f, 0.75f, 0.72f)!!
        var stucks = 0; var last = VillageWalk.FollowState.MOVING; guard = 0
        while (last != VillageWalk.FollowState.ARRIVED && guard++ < 1000) {
            last = f2.advance(0f, 0.05f, 0.1f)
            if (last == VillageWalk.FollowState.STUCK) stucks++
        }
        assertEquals(VillageWalk.RouteFollower.MAX_REPATH, stucks)
        // 前瞻点在路径上且不越终点
        val (lx, ly) = f.lookaheadNorm()
        assertTrue(!PathSpeed.isBlocked(seed,
            VillageWalk.isoX(lx.toDouble()), VillageWalk.isoY(ly.toDouble())))
    }
    @Test fun slideMoveWallSlideCornerAndEscape() {
        // 墙: iso x>=10 全阻; 起点 norm 对应 iso(8,8)
        val wall = { x: Double, _: Double -> x >= 10.0 }
        val sx = VillageWalk.normX(8.0); val sy = VillageWalk.normY(8.0)
        // 斜冲墙: X 被挡停在墙前, Y 继续滑 (贴墙滑动不粘死)
        val r = VillageWalk.slideMove(wall, sx, sy, 30f, 10f)
        assertTrue(r.hitX && !r.hitY)
        assertTrue(VillageWalk.isoX(r.x.toDouble()) < 10.0)
        assertTrue(r.y > sy + 0.05f)
        // 无墙直达: 位移与米制换算一致
        val free = VillageWalk.slideMove({ _, _ -> false }, sx, sy, 15f, 12.6f)
        assertEquals(sx + 0.1f, free.x, 1e-4f); assertEquals(sy + 0.1f, free.y, 1e-4f)
        // 已在墙内: 放行走出, 不锁死
        val inside = VillageWalk.slideMove(wall, VillageWalk.normX(11.0), sy, -30f, 0f)
        assertTrue(VillageWalk.isoX(inside.x.toDouble()) < 10.0)
        // 冲刺单帧 0.23m 不穿 1 格薄墙 (子步)
        val thin = { x: Double, _: Double -> x in 10.0..10.5 }
        var px = VillageWalk.normX(9.8)
        repeat(20) { px = VillageWalk.slideMove(thin, px, sy, 0.23f, 0f).x }
        assertTrue(VillageWalk.isoX(px.toDouble()) < 10.0)
    }
}
