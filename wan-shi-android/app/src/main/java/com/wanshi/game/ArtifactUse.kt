package com.wanshi.game

/**
 * 施工线23 功法法器联动（黑板：物品不能用 / 动作太少）。
 *
 * 此前三处断线：① ItemCatalog 功法秘籍（基础吐纳诀等）买了
 * 无研习入口，与 Techniques 功法实体互不相认；② 法器物品
 * （储物袋/灵甲/魂幡/中品飞剑）买了不能用，Combat 防御不认
 * 灵甲；③ 御剑只有 NPC 过境与 TimeFlight 速度表，玩家无
 * 御剑/御器命令与境界门槛（拍板：筑基御剑、炼气千纸鹤御器）。
 *
 * 本切片只用既有字段（inventory/techniques/activeTechnique/
 * artifactTier/stamina），不改存档结构，旧档行为不变：
 * 研习先校验后耗秘籍（玉简一次性，资产守恒，拒绝不耗）；
 * 御剑须筑基+飞剑本体，御器须炼气，速度读 TimeFlight 表；
 * 灵甲/魂幡持有即护身，防御加成经 Combat.playerDefence 接线。
 */
object ArtifactUse {
    /** 功法秘籍物品 -> Techniques 功法 id。 */
    val MANUALS: Map<String, String> = mapOf(
        "基础吐纳诀" to "yin_qi",
        "基础剑诀" to "geng_jin",
        "基础炼体诀" to "hou_tu",
        "古修残卷" to "gui_yuan"
    )

    /** 旁门秘籍物品 -> sideDoors 键（研习得入门熟练）。 */
    val SIDE_MANUALS: Map<String, String> = mapOf(
        "基础符术" to "fuzhuan",
        "基础炼丹术" to "dandao"
    )

    /** 可御之剑（本体在行囊，或法宝已祭炼至法器阶以上）。 */
    val FLYING_SWORDS = listOf("下品飞剑", "中品飞剑", "青锋灵剑")

    /** 法器护身防御：持有即生效，叠加封顶防数值膨胀。 */
    val GUARD_ARTIFACTS: Map<String, Int> = mapOf(
        "灵甲" to 8, "魂幡" to 3
    )
    const val GUARD_CAP = 10
    const val STORAGE_CAPACITY = 200

    enum class FlightMode { NONE, CRANE, SWORD }

    fun isArtifactCommand(input: String): Boolean =
        input.contains("研习") || input.contains("御剑") ||
            input.contains("御器") || input.contains("千纸鹤") ||
            input.contains("储物袋") ||
            MANUALS.keys.any { input.contains(it) } ||
            SIDE_MANUALS.keys.any { input.contains(it) }

    fun command(state: GameState, input: String): ActionOutcome = when {
        input.contains("御剑") -> flySword(state)
        input.contains("御器") || input.contains("千纸鹤") -> flyCrane(state)
        input.contains("储物袋") -> storage(state)
        else -> study(state, input)
    }

    /** 研习秘籍：校验持有/未习得/境界/前置，全过才耗书入账。 */
    fun study(state: GameState, input: String): ActionOutcome {
        val manual = (MANUALS.keys + SIDE_MANUALS.keys)
            .firstOrNull { input.contains(it) }
            ?: return ActionOutcome(
                "研习哪本秘籍？行囊中有功法秘籍时「研习基础吐纳诀」。" +
                    "可研习：" + (MANUALS.keys + SIDE_MANUALS.keys).joinToString("、") + "。",
                0, false)
        if ((state.inventory[manual] ?: 0) <= 0) {
            return ActionOutcome("你行囊中没有「" + manual + "」，无从研习。", 0, false)
        }
        SIDE_MANUALS[manual]?.let { door ->
            if ((state.sideDoors[door] ?: 0) > 0) {
                return ActionOutcome("你已入门此道，再读「" + manual + "」无新得，秘籍不耗。", 0, false)
            }
            state.inventory[manual] = (state.inventory[manual] ?: 0) - 1
            state.sideDoors[door] = 5
            state.journal.add(0, "研习" + manual + "，旁门入门。")
            trimJournal(state)
            return ActionOutcome(
                "你研习「" + manual + "」数日，摸到门径（熟练5）。秘籍已耗。",
                300, true, -15)
        }
        val def = Techniques.defOf(MANUALS.getValue(manual))
            ?: return ActionOutcome("此秘籍所载功法无从辨认。", 0, false)
        if (def.id in state.techniques) {
            return ActionOutcome("你已经习得" + def.name + "了，秘籍不耗，可转售他人。", 0, false)
        }
        if (Cultivation.realmIndex(state) < def.minRealmIndex) {
            return ActionOutcome(
                def.name + "需" + Lifespan.REALMS[def.minRealmIndex].label +
                    "境界方可修习，你境界未到，秘籍不耗。", 0, false)
        }
        if (def.prerequisiteId.isNotBlank() &&
            def.prerequisiteId !in state.techniques) {
            return ActionOutcome(
                "修习" + def.name + "须先习得前置功法" +
                    (Techniques.defOf(def.prerequisiteId)?.name ?: def.prerequisiteId) +
                    "，秘籍不耗。", 0, false)
        }
        if (state.stamina < 15) {
            return ActionOutcome("研习耗神，体力不足（需15），先休整。", 0, false)
        }
        state.inventory[manual] = (state.inventory[manual] ?: 0) - 1
        state.techniques.add(def.id)
        if (state.activeTechnique.isBlank()) state.activeTechnique = def.id
        state.journal.add(0, "研习" + manual + "，习得功法" + def.name + "。")
        trimJournal(state)
        return ActionOutcome(
            "你研习「" + manual + "」，习得" + def.name + "（" + def.school +
                "，相性" + (if (Techniques.affinityPercent(state, def) >= 0) "+" else "") +
                Techniques.affinityPercent(state, def) + "%）" +
                if (state.activeTechnique == def.id) "，已定为主修。" else "。",
            300, true, -15)
    }

    /** 当前可飞模式：筑基+飞剑=御剑；炼气=千纸鹤御器；否则不可飞。 */
    fun flightMode(state: GameState): FlightMode {
        val realm = Cultivation.realmIndex(state)
        val hasSword = FLYING_SWORDS.any { (state.inventory[it] ?: 0) > 0 } ||
            state.artifactTier >= 2
        return when {
            realm >= 2 && hasSword -> FlightMode.SWORD
            realm >= 1 -> FlightMode.CRANE
            else -> FlightMode.NONE
        }
    }

    /** 巡航速度 m/s，读 TimeFlight 策划表；不可飞为 0。 */
    fun cruiseMs(state: GameState): Double =
        if (flightMode(state) == FlightMode.NONE) 0.0
        else TimeFlight.cruiseMs(Cultivation.realmIndex(state))

    fun flySword(state: GameState): ActionOutcome {
        if (Cultivation.realmIndex(state) < 2) {
            return ActionOutcome(
                "御剑须筑基境界以真气托剑，你如今是" +
                    Cultivation.realm(state).label + "。炼气可「御器」乘千纸鹤。",
                0, false)
        }
        if (flightMode(state) != FlightMode.SWORD) {
            return ActionOutcome(
                "你没有可御之剑：持下品飞剑以上，或将法宝祭炼至法器阶。",
                0, false)
        }
        if (state.stamina < 20) {
            return ActionOutcome("御剑耗真气，体力不足（需20）。", 0, false)
        }
        return ActionOutcome(
            "你踏剑而起，遁光破空（巡航约" + cruiseMs(state).toInt() +
                "m/s）。赶路以御剑计速，落地避水面与禁飞区。",
            30, true, -20)
    }

    fun flyCrane(state: GameState): ActionOutcome {
        if (Cultivation.realmIndex(state) < 1) {
            return ActionOutcome(
                "千纸鹤御器须炼气境界引气托纸，你尚未引气入体。", 0, false)
        }
        if (state.stamina < 10) {
            return ActionOutcome("御器耗真气，体力不足（需10）。", 0, false)
        }
        return ActionOutcome(
            "你折千纸鹤注入真气，乘鹤低空而行（巡航约" +
                cruiseMs(state).toInt() + "m/s），筑基后可御剑。",
            30, true, -10)
    }

    fun storage(state: GameState): ActionOutcome {
        if ((state.inventory["储物袋"] ?: 0) <= 0) {
            return ActionOutcome("你没有储物袋。此物炼器师与坊市有售。", 0, false)
        }
        val carried = state.inventory.values.sum()
        return ActionOutcome(
            "储物袋内空间约容" + STORAGE_CAPACITY + "件，行囊现载" +
                carried + "件。贵重之物入袋，不占行囊负重。",
            0, true)
    }

    /** 法器护身防御加成（Combat.playerDefence 接线），封顶。 */
    fun guardBonus(state: GameState): Int =
        GUARD_ARTIFACTS.entries
            .filter { (state.inventory[it.key] ?: 0) > 0 }
            .sumOf { it.value }.coerceAtMost(GUARD_CAP)

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }
}
