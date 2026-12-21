package com.wanshi.game.gate

// 村落可玩闭环整合门（stage，未合入）：单系统绿≠能玩，七步证据链缺一整批打回。
object VillageLoopGate {
    enum class Step { SPAWN, MOVE, TALK, QUEST, ITEM, CULTIVATE, SAVE_RELOAD }
    data class Evidence(
        val step: Step, val ok: Boolean, val atMs: Long,
        val detail: String = "", val value: Double = 0.0,
    )
    data class Verdict(val pass: Boolean, val reasons: List<String>, val completed: Int)

    const val MAX_STEP_GAP_MS = 600_000L      // 相邻步间隔>10分钟视为中断重跑
    const val MIN_MOVE_M = 5.0                // 真走出5m，防原地瞬移冒充移动
    const val MAX_TELEPORT_M = 3.0            // 单帧位移上限，超=瞬移
    const val MIN_TALK_TURNS = 2.0            // NPC至少2轮对话
    const val MIN_FPS = 24.0                  // 闭环全程帧率下限
    val ORDER = Step.values().toList()

    fun judge(ev: List<Evidence>, fpsP95: Double, crashCount: Int, blackFrames: Int): Verdict {
        val r = mutableListOf<String>()
        if (fpsP95.isNaN() || fpsP95.isInfinite()) r += "fps非法值"
        else if (fpsP95 < MIN_FPS) r += "帧率p95=${fpsP95}低于$MIN_FPS"
        if (crashCount < 0 || blackFrames < 0) r += "计数非法"
        if (crashCount > 0) r += "闭环中闪退${crashCount}次"
        if (blackFrames > 0) r += "黑白紫屏${blackFrames}帧"
        val byStep = ev.groupBy { it.step }
        for ((s, list) in byStep) if (list.size > 1) r += "步骤$s 重复证据${list.size}份"
        var completed = 0; var prevAt: Long? = null; var broken = false
        for (s in ORDER) {
            val e = byStep[s]?.firstOrNull()
            if (e == null) { r += "缺步骤$s"; broken = true; continue }
            if (!e.ok) { r += "步骤$s 失败:${e.detail.ifBlank { "无原因" }}"; broken = true; continue }
            if (e.atMs < 0) { r += "步骤$s 时间非法"; broken = true; continue }
            if (prevAt != null) {
                if (e.atMs < prevAt) r += "步骤$s 时间倒退"
                else if (e.atMs - prevAt > MAX_STEP_GAP_MS) r += "步骤$s 间隔超10分钟须重跑"
            }
            prevAt = e.atMs
            when (s) {
                Step.MOVE -> {
                    if (e.value.isNaN() || e.value < MIN_MOVE_M) r += "移动距离${e.value}m不足${MIN_MOVE_M}m"
                    if (e.detail.contains("teleport")) r += "移动含瞬移帧>${MAX_TELEPORT_M}m"
                }
                Step.TALK -> if (e.value < MIN_TALK_TURNS) r += "对话仅${e.value}轮不足2轮"
                Step.CULTIVATE -> if (e.detail !in setOf("home", "grove", "cave"))
                    r += "修炼地点'${e.detail}'不合常理(禁大街)"
                Step.SAVE_RELOAD -> if (e.detail != "state-equal") r += "存档重读状态不一致:${e.detail}"
                Step.QUEST -> if (e.detail != "rewarded") r += "任务未闭环领奖:${e.detail}"
                Step.ITEM -> if (e.detail != "consumed") r += "物品未真消耗生效:${e.detail}"
                Step.SPAWN -> if (e.detail != "village") r += "出生点不在村落:${e.detail}"
            }
            if (!broken) completed++
        }
        // 任一具名理由即整批打回，不给部分分冒充可玩
        return Verdict(r.isEmpty(), r, if (r.isEmpty()) ORDER.size else completed)
    }
}
