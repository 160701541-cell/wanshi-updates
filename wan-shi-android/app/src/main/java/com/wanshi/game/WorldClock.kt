package com.wanshi.game

/**
 * P5.1 双轨制世界时钟与闭关快进（用户 2026-12-16 拍板）。
 *
 * 世界轨：现实 5 分钟 = 游戏 1 天。节令、集市、NPC 日程都按这条
 * 世界时钟走；时钟以存档锚点（现实时间戳 + 当时游戏绝对分钟）
 * 推导，联网后可由服务器时间校准锚点（[calibrate] 预留接口，
 * 本轮不做联网，PK/组队打怪后续接入）。
 *
 * 个人轨：行动仍按现有机制推进游戏内时辰并直接给进度，不被世界
 * 时钟卡住；闭关可一次快进 1/3/5/10 年修为。单一时间源原则：
 * 游戏日期只有一个（GameState 的年月日时分），世界时钟只负责把
 * “现实流逝”换算成应推进的游戏分钟并交给现有日结算；行动已经
 * 推进到世界时钟之前时重新锚定，绝不双重计日。
 *
 * 防护：现实时钟回拨不回退游戏日期；单次同步（离线）至多结算
 * [MAX_SYNC_DAYS] 游戏日，超出部分丢弃并写入纪事，避免离线过久
 * 一次结算卡死或直接老死（寿元临界保护在 P5.2 衔接）。
 */
object WorldClock {
    /** 现实毫秒 / 游戏日：5 分钟 = 1 天。 */
    const val REAL_MS_PER_GAME_DAY: Long = 5L * 60L * 1000L
    const val GAME_MINUTES_PER_DAY: Long = 1440L
    /** 全系统唯一固定流速:现实1秒=游戏288秒(4.8游戏分钟)。
     *  2026-12-18用户拍板时间流速统一固定:取消0/2/4/8/16倍速档,
     *  世界时钟/NPC日程/生态/气泡/移动动画全部只认这一条;
     *  个人轨行动耗时与闭关快进是行动结算,不是流速档,不受影响。 */
    const val GAME_SECONDS_PER_REAL_SECOND: Long =
        GAME_MINUTES_PER_DAY * 60L / (REAL_MS_PER_GAME_DAY / 1000L)
    /** 前台同步间隔(ms):1秒一小步(约4.8游戏分钟),禁止30秒一大跳。 */
    const val SYNC_INTERVAL_MS: Long = 1000L
    /** 单次同步至多结算的游戏日数（离线约 7.5 现实小时）。 */
    const val MAX_SYNC_DAYS: Long = 90L

    data class SyncResult(
        val advancedDays: Long,
        val discardedDays: Long,
        val rolledBack: Boolean,
        val message: String
    )

    fun currentGameMinutes(state: GameState): Long =
        TimeProgression.clockOf(state).absoluteMinutes()

    /** 锚点缺失（旧档/新档）时以当前游戏日期为锚点安全迁移。 */
    fun ensureAnchor(state: GameState, nowMs: Long) {
        if (state.clockAnchorRealMs <= 0L || state.clockAnchorGameMinutes < 0L) {
            state.clockAnchorRealMs = nowMs
            state.clockAnchorGameMinutes = currentGameMinutes(state)
        }
    }

    /** 服务器校准预留：以服务器现实时间重锚，不回退游戏日期。 */
    fun calibrate(state: GameState, serverNowMs: Long) {
        state.clockAnchorRealMs = serverNowMs
        state.clockAnchorGameMinutes = currentGameMinutes(state)
    }

    /** 锚点推导出的世界时钟目标游戏绝对分钟（不修改状态）。 */
    fun targetGameMinutes(state: GameState, nowMs: Long): Long {
        if (state.clockAnchorRealMs <= 0L) return currentGameMinutes(state)
        val elapsedMs = nowMs - state.clockAnchorRealMs
        if (elapsedMs <= 0L) return state.clockAnchorGameMinutes
        val gameMinutes = elapsedMs * GAME_MINUTES_PER_DAY / REAL_MS_PER_GAME_DAY
        return state.clockAnchorGameMinutes + gameMinutes
    }

    /**
     * 把世界时钟同步到 [nowMs]：推进应过的游戏分钟并走现有日结算
     * （每跨一日只结算一次，拆分同步与一次同步结果一致）。
     * 行动已把日期推到世界时钟之前时只重锚、不回退、不重复计日。
     */
    fun sync(state: GameState, nowMs: Long): SyncResult {
        ensureAnchor(state, nowMs)
        if (nowMs < state.clockAnchorRealMs) {
            // 现实时钟回拨：不回退游戏日期，也不移动锚点，
            // 待现实时间追回后再继续推进。
            return SyncResult(0, 0, rolledBack = true, message = "")
        }
        val current = currentGameMinutes(state)
        val target = targetGameMinutes(state, nowMs)
        if (target <= current) {
            // 个人轨（行动/闭关）已领先世界轨：重锚到现在，
            // 之后的世界流逝从当前日期继续算，不双重计日。
            state.clockAnchorRealMs = nowMs
            state.clockAnchorGameMinutes = current
            return SyncResult(0, 0, rolledBack = false, message = "")
        }
        val wantedMinutes = target - current
        // P5.2: offline/world sync never ages the player to death;
        // it stops at the lifespan critical point for the player
        // to handle online (cultivate to extend, or face the end).
        val capMinutes = minOf(
            MAX_SYNC_DAYS, Lifespan.maxSyncDays(state)
        ) * GAME_MINUTES_PER_DAY
        val advanceMinutes = minOf(wantedMinutes, capMinutes)
        val discardedDays = (wantedMinutes - advanceMinutes) / GAME_MINUTES_PER_DAY
        advanceInChunks(state, advanceMinutes)
        // 无论是否截断都重锚到现在：被丢弃的离线时间不补结算。
        state.clockAnchorRealMs = nowMs
        state.clockAnchorGameMinutes = currentGameMinutes(state)
        val advancedDays = advanceMinutes / GAME_MINUTES_PER_DAY
        val message = when {
            discardedDays > 0 && Lifespan.isAtCriticalAge(state) ->
                "岁月流转约" + advancedDays + "日，你感到大限将至——" +
                    "世界时钟停在寿元临界，等你上线处理：修炼延寿，或坦然面对。"
            discardedDays > 0 -> "你离开的这段时间里，世界照常运转。岁月流转约" +
                advancedDays + "日（离线结算上限），更久的时光已如流水逝去，不再追溯。"
            advancedDays > 0 -> "世界时钟流转，你度过了约" + advancedDays + "日。"
            else -> ""
        }
        if (message.isNotEmpty()) {
            state.journal.add(0, message)
            while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
        }
        return SyncResult(advancedDays, discardedDays, rolledBack = false, message = message)
    }

    /** 分段推进（每段至多 30 游戏日），避免长推进一次结算卡死。 */
    fun advanceInChunks(state: GameState, totalMinutes: Long) {
        var remaining = totalMinutes
        val chunk = 30L * GAME_MINUTES_PER_DAY
        while (remaining > 0L) {
            val step = minOf(remaining, chunk)
            WorldEngine.advanceMinutes(state, step.toInt())
            remaining -= step
        }
    }

    /** 距下一个集市日的现实分钟数（今日开集返回 0）。 */
    fun realMinutesToMarket(state: GameState): Int {
        val days = Seasons.of(state).daysToMarket
        return days * (REAL_MS_PER_GAME_DAY / 60000L).toInt()
    }

    fun isOnline(state: GameState): Boolean = state.gameMode == "online"

    fun modeLabel(state: GameState): String =
        if (isOnline(state)) "联机模式" else "单机模式"

    /**
     * 服务器尚未就绪：联机模式明确显示未连接与本地回退，
     * 不假装已联机；服务器开通后经 [calibrate] 校准时钟、
     * 共享世界状态，PK/组队入口随之启用。
     */
    fun connectionLabel(state: GameState): String =
        if (isOnline(state)) "服务器未连接（本地回退，PK/组队待开通）"
        else "本地世界时钟，离线可玩"

    fun summary(state: GameState): String {
        val info = Seasons.of(state)
        val market = if (info.isMarketDay) "今日开集"
            else "下个集市日约" + realMinutesToMarket(state) + "现实分钟后"
        return modeLabel(state) + " · 世界时钟：现实5分钟=游戏1日 · " +
            market + " · " + connectionLabel(state)
    }
}

/**
 * P5.1 闭关快进：个人轨的时间加速。一次闭关 1/3/5/10 年，
 * 年龄与家人、世界同步推进（分段日结算），修为按地点灵气与
 * 修炼熟练度积累。先校验后结算，拒绝不扣任何资源；凡人闭关
 * 受寿元约束（P5.2 寿元模型细化），重病/高龄给出明确拒绝。
 */
object Retreat {
    val ALLOWED_YEARS = listOf(1, 3, 5, 10)

    private val CN_YEARS = mapOf(
        "一" to 1, "二" to 2, "两" to 2, "三" to 3, "五" to 5, "十" to 10
    )

    /** 解析「闭关三年」「闭关5年」；非闭关命令返回 null。 */
    fun parseYears(input: String): Int? {
        if (!input.contains("闭关")) return null
        val digits = Regex("(\\d+)\\s*年").find(input)?.groupValues?.get(1)?.toIntOrNull()
        if (digits != null) return digits
        for ((text, years) in CN_YEARS) {
            if (input.contains(text + "年")) return years
        }
        return 1
    }

    fun isRetreatCommand(input: String): Boolean = input.contains("闭关")

    /** 地点灵气：静室/山林/修仙坊市适合闭关，市井之地事倍功半。 */
    fun auraOf(location: String): Int = when (location) {
        "静室" -> 3
        "山中古观" -> 3
        "山林" -> 2
        "修仙坊市" -> 2
        "溪边", "镇外田地", "住处" -> 1
        else -> 0
    }

    /** 每年修为积累：基础 + 灵气 + 修炼熟练度等级。确定性。 */
    fun cultivationPerYear(state: GameState): Int =
        10 + auraOf(state.location) * 4 + Skills.levelOf(state, Skills.CULTIVATE) * 2

    fun perform(state: GameState, input: String): ActionOutcome {
        val years = parseYears(input) ?: 1
        if (years !in ALLOWED_YEARS) {
            return ActionOutcome(
                "闭关可选一年、三年、五年或十年，如「闭关三年」。",
                0, false
            )
        }
        if (state.playerIllness >= 2) {
            return ActionOutcome("你病势沉重，此时闭关只会加重病情，先去医馆诊治。", 0, false)
        }
        if (state.health < 30) {
            return ActionOutcome("你气血亏虚，经不起长年闭关的消耗，先调养身体。", 0, false)
        }
        // 寿元约束（P5.2）：闭关不得越过当前境界寿元。
        if (state.age + years > Lifespan.lifespanYears(state)) {
            return ActionOutcome(
                "以你如今的修为与寿元，闭关" + years + "年恐有坐化之险。" +
                    "先提升修为延寿，或选更短的闭关年限。",
                0, false
            )
        }
        val startYear = state.year
        val gained = Cultivation.gain(state, cultivationPerYear(state) * years)
        val healthBefore = state.health
        val hungerBefore = state.hunger
        // 世界与家人同步推进相应年份（分段结算，事件克制入纪事）。
        WorldClock.advanceInChunks(
            state, years.toLong() * 360L * WorldClock.GAME_MINUTES_PER_DAY
        )
        // 闭关辟谷调息：日常饥饿/气血损耗不按凡俗日子累积，
        // 出关时饥饿回落、体力恢复，气血只按年限略有消耗。
        state.hunger = (hungerBefore - 10).coerceAtLeast(0)
        state.stamina = LifeCycle.staminaCap(state)
        state.health = (healthBefore - years).coerceAtLeast(0)
        if (state.playerIllness == 1) state.playerIllness = 0
        val auraText = when (auraOf(state.location)) {
            3 -> "此地灵气充盈"
            2 -> "此地灵气尚可"
            1 -> "此地灵气稀薄"
            else -> "市井之地灵气驳杂"
        }
        val message = "你于" + state.location + "闭关" + years + "年，" + auraText +
            "，修行积累+" + gained + "。出关时已是" + state.year + "年" +
            state.month + "月，你今年" + state.age + "岁，镇上人事已非当年模样。"
        state.journal.add(0, startYear.toString() + "年闭关" + years + "年，修为+" + gained + "。")
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
        // minutesSpent=0：时间已在此推进，结算层不得再次计日。
        return ActionOutcome(message, 0, true)
    }
}
