package com.wanshi.game

import kotlin.math.max

/**
 * 体力/气血闭环（真机问题修复）：体力耗尽不再是「扣1点气血继续刷」。
 *
 * - 体力归零：当场晕倒，被迫昏睡约八个时辰（世界时钟照常推进），
 *   醒来只恢复部分体力；饥饿/重伤/重病时晕倒会进一步伤气血，
 *   气血因此归零则死亡，走既有承继/轮回结算。
 * - 体力为零时除休息/睡觉/吃饭/看病外任何行动都先触发晕倒，
 *   行动本身不执行——没有「体力0还能问200次」。
 * - 气血归零即死（Lifespan.deathCause），各系统伤害不再钳在1点。
 * - 低体力/低气血给出明确警示，恢复只能靠休息/睡眠/进食/就医。
 */
object Vitality {
    const val FAINT_MINUTES = 480
    const val LOW_STAMINA = 15
    const val LOW_HEALTH = 20

    private val recoveryMarkers = listOf(
        "休息", "睡觉", "歇息", "吃饭", "吃东西", "用餐", "看病", "求医", "请郎中", "抓药"
    )

    fun isRecoveryAction(input: String): Boolean =
        recoveryMarkers.any { input.contains(it) }

    /** 体力为零且不是恢复行动：必须先晕倒，行动不执行。 */
    fun mustFaint(state: GameState, input: String): Boolean =
        !state.dead && state.stamina <= 0 && !isRecoveryAction(input)

    /**
     * 执行晕倒：推进世界时钟、部分恢复体力、按身体状况伤气血。
     * 返回叙事文案；死亡由调用方随后 Lifespan.checkDeath 结算。
     * advance 由 WorldEngine 注入，避免循环依赖。
     */
    fun faint(state: GameState, advance: (Int) -> Unit): String {
        val healthBefore = state.health
        advance(FAINT_MINUTES)
        state.hunger = minOf(100, state.hunger + 18)
        var damage = 2
        if (state.hunger >= 90) damage += 6
        if (state.playerIllness >= 1) damage += 4 * state.playerIllness
        if (state.injuryLevel >= 2) damage += 5
        if (healthBefore <= LOW_HEALTH) damage += 4
        // 防误死（真机 16 岁气血耗尽）：单纯体力耗尽晕倒不是致命伤。
        // 只有已气血垂危（<=LOW_HEALTH）或重病/重伤时，晕倒才可能夺命；
        // 否则至少留 5 点气血并靠警示逼玩家休息就医，不无声磨死少年角色。
        val faintCanKill = healthBefore <= LOW_HEALTH ||
            state.playerIllness >= 2 || state.injuryLevel >= 3
        state.health = if (faintCanKill) max(0, state.health - damage)
            else max(5, state.health - damage)
        if (state.health > 0) {
            // 醒来只恢复约四成体力，仍虚弱，必须真正休息进食。
            state.stamina = max(state.stamina, LifeCycle.staminaCap(state) * 2 / 5)
            if (state.injuryLevel < 3 && healthBefore <= LOW_HEALTH) state.injuryLevel++
        } else {
            state.stamina = 0
        }
        val text = if (state.health <= 0) {
            "你眼前一黑，栽倒在" + state.location + "。气血耗尽，再没有醒来。（晕倒·气血归零）"
        } else {
            "你眼前一黑，晕倒在" + state.location + "。不知过了多久才悠悠醒转，" +
                "已是" + state.dateText() + "，浑身酸软、腹中空空（体力" + state.stamina +
                "，气血" + state.health + "）。再不休息进食，下次未必醒得过来。（强制昏睡）"
        }
        state.journal.add(0, text)
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
        return text
    }

    /** 行动结算后的低状态警示；正常时返回 null。 */
    fun warning(state: GameState): String? = when {
        state.dead -> null
        state.health in 1..LOW_HEALTH ->
            "⚠ 气血垂危（" + state.health + "）：再受重创或晕倒便可能丧命，先就医休养。"
        state.stamina in 1..LOW_STAMINA ->
            "⚠ 体力将尽（" + state.stamina + "）：再强撑行动便会晕倒，先休息进食。"
        else -> null
    }
}
