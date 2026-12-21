package com.wanshi.game

import com.wanshi.game.render3d.GaitPose
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * NPC 行为状态 -> 3D 动作库 (GaitPose) 映射, 纯逻辑可单测。
 *
 * 根因修复: Village3DScene 构建 NPC Actor 时此前不传 action, 恒默认 0 行走,
 * 劳作/交谈/歇息/病卧全是站着呼吸, 人物僵尸漂移黑板 #8/#9 一直未销。
 * 现在每个 NPC 每帧按真实行为状态取动作 id 传入 Actor, 控制器再做姿态混合过渡。
 *
 * 状态来源: Crowd.CrowdAction (赶路/劳作/交谈/歇息/病卧/被抱) + 角色 + 事件标签。
 * 攻击/受伤/修炼尚无独立 CrowdAction: 修炼由修士/僧人歇息与事件标签触发,
 * 攻击/受伤由事件标签触发 (战斗系统接 Crowd 时写标签即可, 映射与动作已就绪)。
 */
enum class NpcAnimState(val gaitAction: Int) {
    STAND(GaitPose.ACTION_STAND),
    WALK(GaitPose.ACTION_WALK),
    TALK(GaitPose.ACTION_TALK),
    LABOR(GaitPose.ACTION_LABOR),
    SIT(GaitPose.ACTION_SIT),
    LIE(GaitPose.ACTION_LIE),
    CULTIVATE(GaitPose.ACTION_CULTIVATE),
    ATTACK(GaitPose.ACTION_ATTACK),
    HURT(GaitPose.ACTION_HURT),
    // actions-wire: 吃饭/读书作息与受伤标签的生产者已真有 (Crowd.routine/eventTag);
    // 采集/砍伐/施法/格挡/闪避/作揖/死亡 NPC 无生产者, 不加枚举冒充接线。
    EAT(GaitPose.ACTION_EAT),
    READ(GaitPose.ACTION_READ),
    HIT(GaitPose.ACTION_HIT);

    companion object {
        /** 低于此速度视为停步 (端点转身/驻足), 站立呼吸而非原地踏步。 */
        const val STOP_SPEED_MS = 0.15f

        /**
         * @param speedMs 本帧真实速度 (位置差分), 行走者端点减速停步时切站立,
         *                配合 Crowd.posAt 缓入缓出完成停步转身。
         */
        fun of(agent: Crowd.Agent, speedMs: Float): NpcAnimState {
            val tag = agent.eventTag
            // 事件级状态优先于日常日程: 受伤倒地 > 攻击 > 修炼。
            if (tag.contains("倒地") || tag.contains("重伤")) return HURT
            if (tag.contains("受伤")) return HIT
            if (tag.contains("攻击") || tag.contains("战斗") || tag.contains("厮杀")) return ATTACK
            if (tag.contains("修炼") || tag.contains("打坐") || tag.contains("闭关")) return CULTIVATE
            // 作息标签与气泡同源 (Crowd.routineOf): 吃饭/读书不再落交谈4。
            if (agent.routine == "吃饭") return EAT
            if (agent.routine == "读书") return READ
            return when (agent.action) {
                Crowd.CrowdAction.LIE -> HURT // 病卧躺平 (区别于歇息坐卧)
                Crowd.CrowdAction.LABOR -> LABOR
                Crowd.CrowdAction.TALK -> TALK
                Crowd.CrowdAction.HELD -> SIT
                Crowd.CrowdAction.REST -> when {
                    // 修士/僧人歇息即打坐修炼 (盘腿自带落地, 无需家具锚点)。
                    agent.role == Crowd.Role.CULTIVATOR || agent.role == Crowd.Role.MONK -> CULTIVATE
                    // fix-0827 真机: 户外无椅/床锚点禁无家具坐躺半埋呈倒地,
                    // 座位/床位锚点接线前歇息站立呼吸 (蒙皮/旧部件同口径)。
                    else -> STAND
                }
                Crowd.CrowdAction.WALK -> when {
                    speedMs >= STOP_SPEED_MS -> WALK
                    // 停步的商贩吆喝/有台词者比划交谈, 其余站立呼吸等转身。
                    agent.role == Crowd.Role.VENDOR || agent.dialogue.isNotBlank() -> TALK
                    else -> STAND
                }
            }
        }

        /**
         * 交谈朝向: 面向最近的交谈对象 (世界坐标), 无对象时面向 fallback
         * (调用方传玩家位置); 都没有返回 null 由调用方保留原朝向。
         * 此前静止 NPC 朝向恒为东西两档, 交谈不面对面。
         */
        fun talkHeading(
            selfX: Float, selfZ: Float,
            others: List<Pair<Float, Float>>,
            fallback: Pair<Float, Float>? = null,
            maxDistM: Float = 6f
        ): Float? {
            var best: Pair<Float, Float>? = null
            var bestD2 = maxDistM * maxDistM
            for (o in others) {
                val dx = o.first - selfX; val dz = o.second - selfZ
                val d2 = dx * dx + dz * dz
                if (d2 in 0.01f..bestD2) { bestD2 = d2; best = o }
            }
            val t = best ?: fallback ?: return null
            val dx = t.first - selfX; val dz = t.second - selfZ
            if (sqrt(dx * dx + dz * dz) < 0.1f) return null
            return atan2(dx, dz)
        }
    }
}
