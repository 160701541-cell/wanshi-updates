package com.wanshi.game

import kotlin.math.ceil

/**
 * 传送阵 (teleport-patch-0022): 玩家真传送的最小接线。
 *
 * 此前玩家传送为假: 只有跨界商队借名的文本交易 (Resources.crossWorld),
 * 无阵点表/费用/冷却/落点校验。本文件落一条短距双向真传送
 * (柳溪镇 <-> 青河县), 其余档位只留枚举与费用公式、不启用:
 * LONG 长距 / CROSS 跨星域 / ONE_WAY 单向均无启用节点, 不可触发。
 *
 * 规则 (先校验后扣除, 任一失败不扣费、不移动、不进冷却):
 * - 须站在出发阵所在 location; 目的地须是其配对节点 (双向互配)。
 * - 费用下品灵石: SHORT 基础5 + 0.5枚/km 向上取整, 封顶20;
 *   LONG 基础50 + 0.5枚/km, 封顶200; CROSS 中品1-5枚按 x100 折下品
 *   100-500 (未启用, 折算/找零规则启用前再定死)。
 * - 全局冷却 2 游戏小时 (120 游戏分钟), 存 lastTeleportGameMinute。
 * - 落点安全: 目的地须在预置安全落点表 (阵台外空地) 内; 同 location
 *   不传送。跨 location 只切 state.location, 不换场景种子逻辑,
 *   与房间无缝进出不冲突 (房间层不感知传送)。
 * - 短距官道阵两端常开 (不要求亲临点亮, 否则首用即死锁);
 *   使用后两端记入 exploredTeleportIds。长距/跨域启用时再加
 *   亲临点亮 + 境界门 (minRealmTier)。
 */
object Teleport {

    enum class Tier { SHORT, LONG, CROSS }
    enum class Direction { ONE_WAY, BIDIRECTIONAL }

    data class Node(
        val id: String,
        val location: String,
        val pairId: String,
        val tier: Tier,
        val direction: Direction,
        val distanceKm: Int,
        val minRealmTier: Int,
        val enabled: Boolean
    )

    const val COOLDOWN_GAME_MINUTES = 120L
    const val STONE = "下品灵石"

    /** 首批只启用一对短距双向; 其余档位无节点, 不是隐藏入口。 */
    val nodes: List<Node> = listOf(
        Node("tp_liuxi", "柳溪镇", "tp_qinghe", Tier.SHORT, Direction.BIDIRECTIONAL, 8, 0, true),
        Node("tp_qinghe", "青河县", "tp_liuxi", Tier.SHORT, Direction.BIDIRECTIONAL, 8, 0, true)
    )

    /** 预置安全落点: 阵台外空地, 非水/非建筑内/非室内。扩阵须先加落点。 */
    private val safeLandings: Set<String> = setOf("柳溪镇", "青河县")

    fun feeFor(tier: Tier, distanceKm: Int): Int = when (tier) {
        Tier.SHORT -> ceil(5.0 + 0.5 * distanceKm).toInt().coerceIn(5, 20)
        Tier.LONG -> ceil(50.0 + 0.5 * distanceKm).toInt().coerceIn(50, 200)
        Tier.CROSS -> (100 + distanceKm).coerceIn(100, 500)
    }

    /** 单调游戏分钟 (年/月/日折算只求差值正确, 不作日历显示)。 */
    fun nowGameMinute(state: GameState): Long =
        (((state.year.toLong() * 12 + state.month) * 31 + state.day) * 24 + state.hour) * 60 + state.minute

    fun cooldownRemaining(state: GameState): Long {
        if (state.lastTeleportGameMinute < 0) return 0
        return (COOLDOWN_GAME_MINUTES - (nowGameMinute(state) - state.lastTeleportGameMinute))
            .coerceAtLeast(0)
    }

    fun isTeleportCommand(input: String): Boolean =
        input.startsWith("传送") || input.startsWith("使用传送阵") || input.startsWith("乘传送阵")

    fun command(state: GameState, input: String): ActionOutcome {
        val from = nodes.firstOrNull { it.enabled && it.location == state.location }
            ?: return ActionOutcome(
                "此地没有传送阵。已开通: " +
                    nodes.filter { it.enabled }.joinToString("、") { it.location } + "。",
                0, false
            )
        val to = nodes.firstOrNull { it.id == from.pairId && it.enabled }
            ?: return ActionOutcome("出发阵的配对落点未开通, 阵纹暗淡, 无法传送。", 0, false)
        // 裸「传送阵」只报信息不触发; 带目的地名且不等于配对地则拒绝。
        val named = nodes.filter { it.enabled && input.contains(it.location) }
        if (named.isEmpty() && !input.contains("传送至") && !input.contains("传送到")) {
            return ActionOutcome(
                from.location + "传送阵: 双向通往" + to.location + " (短距 " + from.distanceKm +
                    "km), 费用" + STONE + feeFor(from.tier, from.distanceKm) + "枚, 冷却2游戏小时" +
                    (if (cooldownRemaining(state) > 0) ", 还需等" + cooldownRemaining(state) + "游戏分钟" else "") +
                    "。输入「传送至" + to.location + "」启用。",
                0, true
            )
        }
        if (named.any { it.id != to.id }) {
            return ActionOutcome(
                "此阵只通往" + to.location + " (双向), 无直达" +
                    named.first { it.id != to.id }.location + "的阵路。长距/跨星域阵尚未开通。",
                0, false
            )
        }
        if (to.location == state.location) {
            return ActionOutcome("你已在" + to.location + ", 无需传送。", 0, false)
        }
        if (to.location !in safeLandings) {
            return ActionOutcome("落点未经勘定, 阵法拒绝启动 (灵石未扣)。", 0, false)
        }
        val remaining = cooldownRemaining(state)
        if (remaining > 0) {
            return ActionOutcome("传送阵冷却中, 还需" + remaining + "游戏分钟 (灵石未扣)。", 0, false)
        }
        val fee = feeFor(from.tier, from.distanceKm)
        val stones = (state.inventory[STONE] ?: 0).coerceAtLeast(0)
        if (stones < fee) {
            return ActionOutcome(
                "传送需" + STONE + fee + "枚, 你只有" + stones + "枚 (未扣)。",
                0, false
            )
        }
        // 全部校验通过才扣除并移动; 狂点由冷却兜底, 不会重复扣费。
        state.inventory[STONE] = stones - fee
        state.location = to.location
        state.lastTeleportGameMinute = nowGameMinute(state)
        if (from.id !in state.exploredTeleportIds) state.exploredTeleportIds.add(from.id)
        if (to.id !in state.exploredTeleportIds) state.exploredTeleportIds.add(to.id)
        state.journal.add(0, "经传送阵抵达" + to.location + ", 付" + STONE + fee + "枚。")
        return ActionOutcome(
            "阵纹亮起, 你踏入光柱。转眼已在" + to.location + "阵台外空地, 付" + STONE + fee +
                "枚 (余" + (stones - fee) + "枚), 阵法进入2游戏小时冷却。",
            5, true
        )
    }
}
