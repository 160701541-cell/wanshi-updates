package com.wanshi.game

import com.wanshi.game.render3d.GaitPose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

/**
 * NPC 动作接线回归 (黑板 #8 步态僵尸 / #9 动作库):
 * 行为状态必须映射到动作库, 不再构建 Actor 时默认 0 站着不动;
 * 往返端点停步转身, 状态切换姿态混合, 交谈面对面。
 */
class NpcAnimStateTest {

    private fun agent(
        action: Crowd.CrowdAction,
        role: Crowd.Role = Crowd.Role.FARMER,
        stage: Crowd.LifeStage = Crowd.LifeStage.ADULT,
        eventTag: String = "",
        dialogue: String = "",
        routine: String = ""
    ) = Crowd.Agent(
        seed = 42, name = "测试", role = role, stage = stage, action = action,
        laneY = 0.8f, x0 = 0.2f, x1 = 0.8f, speed = 0.03f, phase = 0f,
        bodyWidth = 1f, eventTag = eventTag, dialogue = dialogue, routine = routine
    )

    @Test fun everyBehaviorMapsToDistinctGaitAction() {
        assertEquals(NpcAnimState.WALK, NpcAnimState.of(agent(Crowd.CrowdAction.WALK), 1.2f))
        assertEquals(NpcAnimState.STAND, NpcAnimState.of(agent(Crowd.CrowdAction.WALK), 0.02f))
        assertEquals(NpcAnimState.TALK, NpcAnimState.of(agent(Crowd.CrowdAction.TALK), 0f))
        assertEquals(NpcAnimState.LABOR, NpcAnimState.of(agent(Crowd.CrowdAction.LABOR), 0f))
        assertEquals(NpcAnimState.SIT, NpcAnimState.of(agent(Crowd.CrowdAction.REST), 0f))
        assertEquals(NpcAnimState.SIT, NpcAnimState.of(agent(Crowd.CrowdAction.HELD), 0f))
        assertEquals(NpcAnimState.HURT, NpcAnimState.of(agent(Crowd.CrowdAction.LIE), 0f))
        // 老者歇息躺坐, 修士/僧人歇息打坐修炼
        assertEquals(NpcAnimState.LIE, NpcAnimState.of(
            agent(Crowd.CrowdAction.REST, stage = Crowd.LifeStage.OLD), 0f))
        assertEquals(NpcAnimState.CULTIVATE, NpcAnimState.of(
            agent(Crowd.CrowdAction.REST, role = Crowd.Role.CULTIVATOR), 0f))
        assertEquals(NpcAnimState.CULTIVATE, NpcAnimState.of(
            agent(Crowd.CrowdAction.REST, role = Crowd.Role.MONK), 0f))
        // 事件标签: 攻击/受伤/修炼优先于日常日程
        assertEquals(NpcAnimState.ATTACK, NpcAnimState.of(
            agent(Crowd.CrowdAction.WALK, eventTag = "战斗"), 0f))
        assertEquals(NpcAnimState.HURT, NpcAnimState.of(
            agent(Crowd.CrowdAction.TALK, eventTag = "重伤"), 0f))
        assertEquals(NpcAnimState.CULTIVATE, NpcAnimState.of(
            agent(Crowd.CrowdAction.REST, eventTag = "闭关修炼"), 0f))
        // 停步商贩吆喝比划, 不僵站
        assertEquals(NpcAnimState.TALK, NpcAnimState.of(
            agent(Crowd.CrowdAction.WALK, role = Crowd.Role.VENDOR), 0.01f))
        // actions-wire: 吃饭/读书作息落 15/16 不再交谈4; 受伤落受击18, 重伤仍倒地6
        assertEquals(NpcAnimState.EAT, NpcAnimState.of(
            agent(Crowd.CrowdAction.TALK, routine = "吃饭"), 0f))
        assertEquals(NpcAnimState.READ, NpcAnimState.of(
            agent(Crowd.CrowdAction.TALK, routine = "读书"), 0f))
        assertEquals(NpcAnimState.HIT, NpcAnimState.of(
            agent(Crowd.CrowdAction.TALK, eventTag = "受伤"), 0f))
        // 十二状态动作 id 两两不同且除行走外都有真实姿态
        val ids = NpcAnimState.values().map { it.gaitAction }
        assertEquals(ids.size, ids.toSet().size)
        for (st in NpcAnimState.values()) {
            if (st == NpcAnimState.WALK) assertNull(GaitPose.actionPose(st.gaitAction, 0.3f, 1))
            else assertNotNull("$st 无姿态", GaitPose.actionPose(st.gaitAction, 0.3f, 1))
        }
    }

    @Test fun sitAndStandPosesSane() {
        val sit = GaitPose.actionPose(GaitPose.ACTION_SIT, 0.3f, 1)!!
        assertTrue("坐姿应坐下 rootY=${sit.rootY}", sit.rootY < -0.3f)
        assertTrue("坐姿上身直立不躺倒", abs(sit.rootPitch) < 0.1f)
        assertTrue("坐姿双腿前屈", sit.legL > 1f && sit.legR > 1f)
        val stand = GaitPose.actionPose(GaitPose.ACTION_STAND, 0.3f, 1)!!
        assertTrue(abs(stand.rootY) < 0.05f && abs(stand.legL) < 0.1f)
        // 站立呼吸随时间变, 不僵死
        val later = GaitPose.actionPose(GaitPose.ACTION_STAND, 1.1f, 1)!!
        assertTrue(stand.armL != later.armL)
    }

    @Test fun walkEndpointsStopBeforeTurning() {
        // 往返行走: 端点附近速度应远低于中段 (停步), 不再满速瞬时掉头侧滑
        val walker = agent(Crowd.CrowdAction.WALK)
        val span = abs(walker.x1 - walker.x0)
        val period = 2f * span / walker.speed
        fun speedAt(t: Float): Float {
            val dt = 0.05f
            return abs(Crowd.posAt(walker, t + dt).x - Crowd.posAt(walker, t).x) / dt
        }
        // phase=0: t=0 在 x0 端点, t=period/4 在中段, t=period/2 在 x1 端点
        val endSpeed = speedAt(0f)
        val midSpeed = speedAt(period / 4f)
        val farEndSpeed = speedAt(period / 2f - 0.05f)
        assertTrue("端点速度 $endSpeed 应远低于中段 $midSpeed", endSpeed < midSpeed * 0.35f)
        assertTrue("远端速度 $farEndSpeed 应远低于中段 $midSpeed", farEndSpeed < midSpeed * 0.35f)
        // 端点位置仍到达两端, 路程不缩水
        assertEquals(walker.x0, Crowd.posAt(walker, 0f).x, 0.001f)
        assertEquals(walker.x1, Crowd.posAt(walker, period / 2f).x, 0.001f)
        // 单调: 去程不回退
        var prev = -1f
        for (i in 0..20) {
            val x = Crowd.posAt(walker, period / 2f * i / 20f).x
            assertTrue("去程回退 $prev->$x", x >= prev - 0.0001f); prev = x
        }
    }

    @Test fun poseBlendTransitionsSmoothly() {
        val stand = GaitPose.actionPose(GaitPose.ACTION_STAND, 0f, 1)!!
        val sit = GaitPose.actionPose(GaitPose.ACTION_SIT, 0f, 1)!!
        assertEquals(stand.rootY, GaitPose.blendPose(stand, sit, 0f).rootY, 0.0001f)
        assertEquals(sit.rootY, GaitPose.blendPose(stand, sit, 1f).rootY, 0.0001f)
        var prev = stand.rootY
        for (i in 1..10) {
            val y = GaitPose.blendPose(stand, sit, i / 10f).rootY
            assertTrue("坐下应单调下降 $prev->$y", y <= prev + 0.0001f)
            assertTrue("单步跳变过大", abs(y - prev) < 0.12f)
            prev = y
        }
        // smoothstep 两端导数小: 起步/落座都缓
        assertTrue(GaitPose.smoothStep(0.1f) < 0.05f)
        assertTrue(GaitPose.smoothStep(0.9f) > 0.95f)
    }

    @Test fun turnRateFrameRateIndependent() {
        // 同一秒内 30Hz 与 120Hz 转身总量接近 (旧版固定 0.25/帧差 4 倍)
        fun turnTotal(hz: Int): Float {
            var h = 0f; val target = PI.toFloat()
            repeat(hz) { h = GaitPose.lerpHeading(h, target, GaitPose.turnK(1f / hz)) }
            return h
        }
        assertTrue(abs(turnTotal(30) - turnTotal(120)) < 0.05f)
        assertTrue("一秒应基本转到位", turnTotal(60) > 3.0f)
        assertEquals(0f, GaitPose.turnK(0f), 0.0001f)
    }

    @Test fun talkHeadingFacesNearestPartner() {
        // 东边 2m 有同伴, 北边 5m 也有: 朝最近的东 (heading=atan2(dx,dz)=PI/2)
        val h = NpcAnimState.talkHeading(0f, 0f, listOf(2f to 0f, 0f to 5f))!!
        assertEquals((PI / 2).toFloat(), h, 0.001f)
        // 无同伴朝玩家 fallback; 都没有返回 null 保留原朝向
        val hf = NpcAnimState.talkHeading(0f, 0f, emptyList(), fallback = 0f to 3f)!!
        assertEquals(0f, hf, 0.001f)
        assertNull(NpcAnimState.talkHeading(0f, 0f, listOf(20f to 0f)))
    }
}
