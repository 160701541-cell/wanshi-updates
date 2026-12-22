package com.wanshi.game

/**
 * P3.4 stealth mechanics.
 *
 * Infiltration used to be a keyword that always succeeded. It is now a
 * deterministic rule over sightlines, alert level, noise, time of day,
 * route and cover — no untestable randomness:
 *
 *   exposure = time-of-day base (night low, day high)
 *            + route exposure / noise (back alley quiet, prying loud)
 *            + location cover (forest/temple conceal, market exposes)
 *            + half the current alert level at that place
 *            - cultivation composure, capped
 *
 * exposure < 50: clean infiltration, alert unchanged, extra findings.
 * 50..74: spotted but through — the objective is reached, alert rises.
 * >= 75: caught and expelled, alert jumps, health may suffer on a
 * noisy route. Being caught is never a dead end: the alert decays
 * with time (see WorldEngine.advanceMinutes), a quieter route or
 * nightfall lowers exposure, and the negotiation path always remains.
 *
 * Alert is per-place state on [GameState] and persists in the save.
 */
object Stealth {

    enum class Route(
        val label: String,
        val exposure: Int,
        val noise: Int,
        val staminaCost: Int
    ) {
        BACK_ALLEY("后巷矮墙", -15, 0, 8),
        ROOF("屋顶", 0, 10, 14),
        FRONT_GATE("正门阴影", 20, 5, 6),
        PRYING("撬锁翻墙", 30, 25, 12)
    }

    enum class Result { CLEAN, SPOTTED, CAUGHT }

    data class Attempt(
        val result: Result,
        val exposure: Int,
        val route: Route,
        val message: String,
        val minutes: Int,
        val staminaDelta: Int
    )

    /** Alert at or above this makes stealth attempts refused outright. */
    const val ALERT_LOCKDOWN = 80
    const val CLEAN_THRESHOLD = 50
    const val CAUGHT_THRESHOLD = 75

    fun routeOf(command: String): Route = when {
        command.contains("屋顶") || command.contains("房顶") -> Route.ROOF
        command.contains("正门") || command.contains("大门") -> Route.FRONT_GATE
        command.contains("撬锁") || command.contains("翻墙") ||
            command.contains("强行潜入") -> Route.PRYING
        else -> Route.BACK_ALLEY
    }

    /** Sightline base by time of day: night conceals, day exposes. */
    fun timeExposure(hour: Int): Int = when (hour % 24) {
        in 22..23, in 0..4 -> 10
        in 5..6, in 18..21 -> 30
        else -> 55
    }

    /** Cover by location: negative conceals, positive exposes. */
    fun coverExposure(location: String): Int = when (location) {
        "山林", "山中古观" -> -10
        "溪边", "镇外田地" -> -5
        "集市", "修仙坊市" -> 10
        else -> 0
    }

    /** Current alert at [location]; alert elsewhere does not carry. */
    fun alertAt(state: GameState, location: String): Int =
        if (state.alertLocation == location) state.alertLevel else 0

    fun alertLabel(alert: Int): String = when {
        alert >= ALERT_LOCKDOWN -> "戒备森严"
        alert >= 50 -> "高度警觉"
        alert >= 25 -> "有所戒备"
        alert > 0 -> "略有风声"
        else -> "无人戒备"
    }

    /**
     * Deterministic exposure for attempting [route] here and now.
     * Pure function of world state, so every boundary is unit-testable.
     */
    fun exposure(state: GameState, route: Route): Int {
        val bulky = if (state.inventory.values.sumOf { it.coerceAtLeast(0).toLong() } > 12) 5 else 0
        val composure = minOf(10, state.cultivation / 10)
        return (timeExposure(state.hour) + route.exposure + route.noise +
            coverExposure(state.location) + alertAt(state, state.location) / 2 +
            bulky - composure).coerceAtLeast(0)
    }

    fun resultFor(exposure: Int): Result = when {
        exposure >= CAUGHT_THRESHOLD -> Result.CAUGHT
        exposure >= CLEAN_THRESHOLD -> Result.SPOTTED
        else -> Result.CLEAN
    }

    /** Why stealth is refused here, or null when it may be attempted. */
    fun rejection(state: GameState, route: Route): String? = when {
        state.stamina < route.staminaCost ->
            "体力不足（走" + route.label + "需要" + route.staminaCost +
                "，现有" + state.stamina + "），先休息再潜入。"
        alertAt(state, state.location) >= ALERT_LOCKDOWN ->
            state.location + "此刻" + alertLabel(state.alertLevel) +
                "（警戒 " + state.alertLevel + "），巡夜的人盯得很紧。" +
                "等警戒随时间消退、入夜再来，或改走交涉的路子——主线不会因此堵死。"
        else -> null
    }

    private fun raiseAlert(state: GameState, delta: Int) {
        val current = alertAt(state, state.location)
        state.alertLocation = state.location
        state.alertLevel = (current + delta).coerceIn(0, 100)
    }

    /**
     * Attempt infiltration at the current location. Mutates alert (and
     * health on a noisy capture) and reports the outcome; quest rewards
     * stay with the caller so clean/spotted/caught can pay differently.
     * Callers must check [rejection] first.
     */
    fun attempt(state: GameState, command: String, placeLabel: String): Attempt {
        val route = routeOf(command)
        val exposure = exposure(state, route)
        return when (resultFor(exposure)) {
            Result.CLEAN -> Attempt(
                Result.CLEAN, exposure, route,
                "你借" + route.label + "的掩护悄无声息地潜入" + placeLabel +
                    "，没有惊动任何人。（暴露度 " + exposure + "，警戒未升）",
                60, -route.staminaCost
            )
            Result.SPOTTED -> {
                raiseAlert(state, 25)
                Attempt(
                    Result.SPOTTED, exposure, route,
                    "你借" + route.label + "潜入" + placeLabel +
                        "，中途险些被巡夜的人撞见，仓促间还是摸了进去。" +
                        "事后" + state.location + "的警戒升至 " + state.alertLevel +
                        "（" + alertLabel(state.alertLevel) + "）。",
                    75, -(route.staminaCost + 4)
                )
            }
            Result.CAUGHT -> {
                raiseAlert(state, 40)
                if (route == Route.PRYING && state.health > 4) {
                    state.health -= 3
                }
                state.questFailure = state.location + "已起戒心"
                state.journal.add(
                    0, "潜行·在" + state.location + "潜入" + placeLabel +
                        "被发现，警戒升至 " + state.alertLevel + "。"
                )
                Attempt(
                    Result.CAUGHT, exposure, route,
                    "你刚借" + route.label + "摸进" + placeLabel +
                        "就被巡夜的人发现，连推带搡赶了出来" +
                        if (route == Route.PRYING) "，挣扎中还受了点轻伤" else "" +
                        "。" + state.location + "警戒升至 " + state.alertLevel +
                        "（" + alertLabel(state.alertLevel) + "）。" +
                        "这不是绝路：等入夜、换条安静路线、等警戒消退，或改走交涉。",
                    30, -(route.staminaCost + 4)
                )
            }
        }
    }

    /**
     * Generic stealth movement outside quest sites (潜行/隐蔽移动):
     * shows the player the current exposure and alert without rewards.
     */
    fun isStealthCommand(input: String): Boolean =
        input.contains("潜行") || input.contains("隐蔽移动") || input.contains("躲藏")

    fun performStealthMove(state: GameState, input: String): ActionOutcome {
        val route = routeOf(input)
        val rejection = rejection(state, route)
        if (rejection != null) return ActionOutcome(rejection, 0, false)
        val exposure = exposure(state, route)
        val alert = alertAt(state, state.location)
        return when (resultFor(exposure)) {
            Result.CLEAN -> ActionOutcome(
                "你贴着" + route.label + "的阴影潜行移动，无人察觉。" +
                    "（暴露度 " + exposure + "，" + state.location + "警戒 " + alert +
                    "·" + alertLabel(alert) + "）",
                20, true, -4
            )
            Result.SPOTTED -> {
                raiseAlert(state, 10)
                ActionOutcome(
                    "你潜行移动时弄出了声响，有人朝这边张望，你赶紧伏低身子。" +
                        state.location + "警戒升至 " + state.alertLevel + "。",
                    20, true, -6
                )
            }
            Result.CAUGHT -> {
                raiseAlert(state, 20)
                ActionOutcome(
                    "你刚潜行几步就被喝住，只好退回暗处。" + state.location +
                        "警戒升至 " + state.alertLevel + "（" +
                        alertLabel(state.alertLevel) + "）。",
                    15, false, -6
                )
            }
        }
    }

    /** Alert decay: 5 points per hour of world time crossed. */
    fun decay(state: GameState, hoursCrossed: Int) {
        if (hoursCrossed <= 0 || state.alertLevel <= 0) return
        state.alertLevel = (state.alertLevel - hoursCrossed * 5).coerceAtLeast(0)
        if (state.alertLevel == 0) state.alertLocation = ""
    }
}
