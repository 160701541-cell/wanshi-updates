package com.wanshi.game

import kotlin.math.abs
import com.wanshi.game.blackboard.CultivateSite

/**
 * 玩家小人实体化演出（用户核心愿景）：文字游戏但有一块屏幕是
 * 运行的世界，玩家人物也在里面，点什么里面真实变化去做。
 * 行动指令分类 -> 玩家小人移动到目标点并做对应骨骼动作
 * （赶路/劳作/交谈/战斗/休息/修炼），与世界小人同步生活，
 * 操作与世界状态一一对应可见。纯逻辑，可单测。
 */
object PlayerPerformance {

    enum class Kind(val label: String) {
        TRAVEL("赶路"), TALK("交谈"), LABOR("劳作"),
        COMBAT("战斗"), REST("休息"), CULTIVATE("修炼"), IDLE("驻足"),
        // actions-wire: GaitPose 9-16 新姿态的玩家文本生产者 (17跳跃走物理, 18/19无玩家状态不造)
        GATHER("采集"), CHOP("砍伐挖矿"), CAST("施法"), BLOCK("格挡"),
        DODGE("闪避"), BOW("作揖"), EAT("吃喝"), READ("读书")
    }

    data class Performance(
        val kind: Kind,
        val fromX: Float, val fromY: Float,
        val toX: Float, val toY: Float,
        val durationSec: Float
    )

    fun classify(command: String): Kind {
        val c = command.trim()
        // 招式名同源 CombatMoves.parse (与战斗结算同一入口): 五行法术->施法,
        // 防御->格挡, 身法->闪避, 其余招式->战斗; 不另编词表与结算脱节。
        val move = CombatMoves.parse(c)
        return when {
            move != null && move.category == "五行法术" -> Kind.CAST
            move != null && move.kind == CombatMoves.Kind.GUARD -> Kind.BLOCK
            move != null && move.kind == CombatMoves.Kind.STEP -> Kind.DODGE
            c.contains("施法") || c.contains("掐诀") -> Kind.CAST
            c.contains("格挡") || c.contains("招架") -> Kind.BLOCK
            c.contains("闪避") || c.contains("躲闪") -> Kind.DODGE
            // 具体动作先于"去…"赶路: 去采药/去吃饭到达后做该动作, 不落交谈。
            c.contains("作揖") || c.contains("行礼") || c.contains("鞠躬") ||
                c.contains("请安") -> Kind.BOW
            c.contains("吃饭") || c.contains("用膳") || c.contains("喝酒") ||
                c.contains("饮酒") || c.contains("喝茶") -> Kind.EAT
            c.contains("读书") || c.contains("看书") || c.contains("温书") -> Kind.READ
            c.contains("采药") || c.contains("采集") || c.contains("采摘") -> Kind.GATHER
            c.contains("砍柴") || c.contains("伐木") || c.contains("砍树") ||
                c.contains("采矿") || c.contains("挖矿") || c.contains("开采") -> Kind.CHOP
            move != null -> Kind.COMBAT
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
                c.contains("歇") || c.contains("疗伤") -> Kind.REST
            c.contains("修炼") || c.contains("闭关") || c.contains("突破") ||
                c.contains("吐纳") || c.contains("打坐") -> Kind.CULTIVATE
            c.contains("耕") || c.contains("营生") ||
                c.contains("赶集") || c.contains("摆摊") ||
                c.contains("习武") || c.contains("锻体") || c.contains("干活") ||
                c.contains("钓鱼") || c.contains("打猎") ||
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
            Kind.GATHER, Kind.CHOP -> (0.26f + jitter) to 0.86f
            Kind.CAST, Kind.BLOCK, Kind.DODGE -> (0.58f + jitter) to 0.85f
            Kind.BOW -> (0.50f + jitter) to 0.88f
            Kind.EAT, Kind.READ -> (0.16f + jitter * 0.5f) to 0.82f
            Kind.IDLE -> (0.46f + jitter) to 0.86f
        }
    }

    fun plan(command: String, fromX: Float, fromY: Float, seed: Int): Performance {
        val kind = classify(command)
        // 修炼原位进行 (line-cult): 不走去固定角落打坐。
        val (tx, ty) = if (kind == Kind.CULTIVATE) CultivateSite.perfTarget(fromX, fromY)
            else targetFor(kind, seed)
        val dist = abs(tx - fromX) + abs(ty - fromY)
        return Performance(kind, fromX, fromY, tx, ty,
            durationSec = (0.7f + dist * 2.2f).coerceIn(0.7f, 2.6f))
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
            Kind.TALK, Kind.BOW -> Crowd.CrowdAction.TALK
            Kind.LABOR, Kind.COMBAT, Kind.GATHER, Kind.CHOP,
                Kind.CAST, Kind.BLOCK, Kind.DODGE -> Crowd.CrowdAction.LABOR
            Kind.REST, Kind.CULTIVATE, Kind.EAT, Kind.READ -> Crowd.CrowdAction.REST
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
