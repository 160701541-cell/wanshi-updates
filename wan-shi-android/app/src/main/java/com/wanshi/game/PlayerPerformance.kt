package com.wanshi.game

import kotlin.math.abs

/**
 * 玩家小人实体化演出（用户核心愿景）：文字游戏但有一块屏幕是
 * 运行的世界，玩家人物也在里面，点什么里面真实变化去做。
 * 行动指令分类 -> 玩家小人移动到目标点并做对应骨骼动作
 * （赶路/劳作/交谈/战斗/休息/修炼），与世界小人同步生活，
 * 操作与世界状态一一对应可见。纯逻辑，可单测。
 */
object PlayerPerformance {
    // Match normalized player coordinates to IsoScene's 33x57 iso-unit projection.
    const val METRES_PER_ISO_UNIT = 2.615f
    const val ISO_X_UNITS_PER_NORMALIZED = 33f
    const val ISO_Y_UNITS_PER_NORMALIZED = 57f
    const val PLAYER_X_METRES = ISO_X_UNITS_PER_NORMALIZED * METRES_PER_ISO_UNIT
    const val PLAYER_Y_METRES = ISO_Y_UNITS_PER_NORMALIZED * METRES_PER_ISO_UNIT

    fun distanceMeters(dxNormalized: Float, dyNormalized: Float): Float =
        kotlin.math.hypot(dxNormalized * PLAYER_X_METRES, dyNormalized * PLAYER_Y_METRES)

    enum class Kind(val label: String) {
        TRAVEL("赶路"), TALK("交谈"), LABOR("劳作"),
        COMBAT("战斗"), REST("休息"), CULTIVATE("修炼"), IDLE("驻足")
    }

    data class Performance(
        val kind: Kind,
        val fromX: Float, val fromY: Float,
        val toX: Float, val toY: Float,
        val durationSec: Float
    )

    fun classify(command: String): Kind {
        val c = command.trim()
        return when {
            c.startsWith("去") || c.contains("前往") || c.contains("赶路") ||
                c.contains("旅行") || c.contains("进城") || c.contains("回") &&
                c.length <= 8 -> Kind.TRAVEL
            c.contains("询问") || c.contains("拜访") || c.contains("探望") ||
                c.contains("交谈") || c.contains("打听") || c.contains("拜师") ||
                c.contains("问候") || c.contains("送礼") -> Kind.TALK
            c.contains("迎战") || c.contains("强攻") || c.contains("搏斗") ||
                c.contains("交手") || c.contains("讨伐") || c.contains("战斗") ||
                c.contains("逃跑") || c.contains("偷袭") -> Kind.COMBAT
            c.contains("休息") || c.contains("睡觉") || c.contains("睡") ||
                c.contains("歇") || c.contains("吃饭") || c.contains("疗伤") -> Kind.REST
            c.contains("修炼") || c.contains("闭关") || c.contains("突破") ||
                c.contains("吐纳") || c.contains("打坐") -> Kind.CULTIVATE
            c.contains("采药") || c.contains("耕") || c.contains("营生") ||
                c.contains("赶集") || c.contains("摆摊") || c.contains("读书") ||
                c.contains("习武") || c.contains("锻体") || c.contains("干活") ||
                c.contains("开采") || c.contains("钓鱼") || c.contains("打猎") ||
                c.contains("买") || c.contains("卖") -> Kind.LABOR
            else -> Kind.IDLE
        }
    }

    /** 演出目标点（归一化场景坐标）：交谈去人物前排，赶路去街口，
     *  劳作去田边/摊位，战斗去场中，休息/修炼去静处。 */
    fun targetFor(kind: Kind, seed: Int): Pair<Float, Float> {
        val jitter = (SceneDynamics.hash01(seed) - 0.5f) * 0.10f
        return when (kind) {
            Kind.TRAVEL -> (0.88f + jitter * 0.4f) to 0.84f
            Kind.TALK -> (0.50f + jitter) to 0.88f
            Kind.LABOR -> (0.26f + jitter) to 0.86f
            Kind.COMBAT -> (0.58f + jitter) to 0.85f
            Kind.REST -> (0.16f + jitter * 0.5f) to 0.82f
            Kind.CULTIVATE -> (0.78f + jitter * 0.5f) to 0.80f
            Kind.IDLE -> (0.46f + jitter) to 0.86f
        }
    }

    fun plan(command: String, fromX: Float, fromY: Float, seed: Int): Performance {
        val kind = classify(command)
        // 只有赶路需要移动到场景目标；其他行为发生在玩家当前所在位置。
        val (tx, ty) = if (kind == Kind.TRAVEL) targetFor(kind, seed) else fromX to fromY
        // 演出时长按米制路程和疾走速度计算，不再把任意距离塞进固定2.6秒。
        val distanceM = distanceMeters(tx - fromX, ty - fromY)
        val duration = (distanceM / 3.4f).coerceAtLeast(0.7f)
        return Performance(kind, fromX, fromY, tx, ty, duration)
    }

    data class Frame(val x: Float, val y: Float, val facing: Float,
                     val moving: Boolean, val action: Crowd.CrowdAction)

    /**
     * 演出帧：先移动到目标点（行走步态），到达后做对应动作
     * （劳作弯腰/交谈手势/战斗挥击用劳作相位加速/休息坐姿/
     *  修炼静坐）。elapsedSec 为指令发出后真实秒数。
     */
    fun frameAt(perf: Performance, elapsedSec: Float): Frame {
        val t = (elapsedSec / perf.durationSec).coerceIn(0f, 1f)
        val ease = t * t * (3f - 2f * t)
        val x = perf.fromX + (perf.toX - perf.fromX) * ease
        val y = perf.fromY + (perf.toY - perf.fromY) * ease
        val facing = if (perf.toX >= perf.fromX) 1f else -1f
        val moving = t < 1f
        val action = if (moving) Crowd.CrowdAction.WALK else when (perf.kind) {
            Kind.TALK -> Crowd.CrowdAction.TALK
            Kind.LABOR, Kind.COMBAT -> Crowd.CrowdAction.LABOR
            Kind.REST, Kind.CULTIVATE -> Crowd.CrowdAction.REST
            Kind.TRAVEL, Kind.IDLE -> Crowd.CrowdAction.TALK
        }
        return Frame(x, y, facing, moving, action)
    }

    /** 玩家小人外观：身份决定服饰，恒定可辨（金圈标记在 UI 层）。 */
    fun playerAgent(name: String, background: String, action: Crowd.CrowdAction): Crowd.Agent {
        val role = when {
            background.contains("宗门") || background.contains("修士") -> Crowd.Role.CULTIVATOR
            background.contains("行商") || background.contains("商贾") -> Crowd.Role.VENDOR
            background.contains("读书") || background.contains("官宦") -> Crowd.Role.SCHOLAR
            background.contains("猎户") || background.contains("江湖") -> Crowd.Role.JIANGHU
            background.contains("皇室") || background.contains("王府") -> Crowd.Role.OFFICIAL
            else -> Crowd.Role.FARMER
        }
        return Crowd.Agent(
            seed = name.hashCode(), name = name, role = role,
            stage = Crowd.LifeStage.ADULT, action = action,
            laneY = 0.86f, x0 = 0.46f, x1 = 0.46f, speed = 0f,
            phase = 0.7f, bodyWidth = 1.05f
        )
    }
}
