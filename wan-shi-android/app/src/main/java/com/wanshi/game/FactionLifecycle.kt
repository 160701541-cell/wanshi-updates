package com.wanshi.game

/**
 * P4.20 势力生命周期与朝代更替。
 *
 * 用户设计：门派/宗门不是固定的，会自己诞生——谁都可以创建
 * 门派，大小不一，顶级宗门是衍生出来的；国家也会更换朝代。
 * 固定势力（青云宗、少林、妖族等）只是开局种子，世界自转
 * 演化：势力创立（声望/实力/人数/地盘门槛，玩家与 NPC 皆
 * 可）→ 成长/衰落 → 分裂/合并/覆灭；等级由实力衍生
 * （小帮派→门派→大派→顶级宗门），非预设。外交矩阵动态
 * 增删：新势力入矩阵与既有势力建关系，覆灭者退出。
 *
 * 朝代更替：国运随赋税/战争/饥荒/政变隐患衰减，积攒到
 * 阈值改朝换代（政变/起义/外敌入侵皆为触发链），国号
 * 年号变更，旧臣站队、官府态度洗牌。个人无法阻止大势，
 * 只能站队/避祸（总纲：眼界责任权利随能力）。
 */
object FactionLifecycle {
    data class DynFaction(
        val id: String, val name: String, var power: Int,
        var members: Int, val founder: String
    ) {
        fun encode(): String =
            listOf(id, name, power.toString(), members.toString(), founder)
                .joinToString("~")

        val tier: String
            get() = when {
                power >= 85 -> "顶级宗门"
                power >= 60 -> "大派"
                power >= 30 -> "门派"
                else -> "小帮派"
            }
    }

    fun decode(raw: String): DynFaction? {
        val parts = raw.split("~")
        if (parts.size != 5) return null
        val power = parts[2].toIntOrNull() ?: return null
        val members = parts[3].toIntOrNull() ?: return null
        return DynFaction(parts[0], parts[1], power, members, parts[4])
    }

    fun factions(state: GameState): MutableList<DynFaction> =
        state.customFactions.mapNotNull { decode(it) }.toMutableList()

    private fun save(state: GameState, list: List<DynFaction>) {
        state.customFactions.clear()
        state.customFactions.addAll(list.map { it.encode() })
    }

    fun playerFaction(state: GameState): DynFaction? =
        factions(state).firstOrNull { it.id == state.playerFactionId }

    /** 固定种子势力实力（等级同样由实力衍生展示）。 */
    fun tierOfPower(power: Int): String = when {
        power >= 85 -> "顶级宗门"
        power >= 60 -> "大派"
        power >= 30 -> "门派"
        else -> "小帮派"
    }

    fun summary(state: GameState): String {
        val dyn = factions(state)
        val dynText = if (dyn.isEmpty()) "尚无新创势力"
        else dyn.joinToString("；") {
            it.name + "（" + it.tier + "·实力" + it.power +
                "·弟子" + it.members + "·创于" + it.founder + "）"
        }
        val seeds = Diplomacy.FACTIONS.joinToString("、") {
            it.name + tierOfPower(it.power)
        }
        return "朝代：" + state.dynastyName + "（立国" +
            (state.year - state.dynastyFoundedYear) + "年，国运" +
            state.nationalFortune + "/100）· 开局势力：" + seeds +
            " · 新创势力：" + dynText +
            "。用法：「创建门派<名>」（需声望30或筑基或武道绝顶，耗银500）"
    }

    fun isLifecycleCommand(input: String): Boolean =
        input.contains("创建门派") || input.contains("开宗立派") ||
            input.contains("势力演化") || input.contains("国运") ||
            input.contains("朝代")

    fun command(state: GameState, input: String): ActionOutcome {
        if (input.contains("创建门派") || input.contains("开宗立派")) {
            val name = input.substringAfter("创建门派")
                .substringAfter("开宗立派").trim()
                .filter { it !in "~|，。 " }.take(8)
            return found(state, name, founder = state.name, byPlayer = true)
        }
        return ActionOutcome(summary(state), 0, true)
    }

    fun foundRejection(state: GameState, name: String): String? {
        if (name.length < 2) return "门派名至少两字，如「创建门派听雨楼」。"
        if (state.playerFactionId.isNotBlank()) {
            return "你已创立" + (playerFaction(state)?.name ?: "门派") +
                "，先经营壮大它。"
        }
        val qualified = state.jianghuReputation >= 30 ||
            Cultivation.realmIndex(state) >= 2 ||
            state.martialBreakthroughs >= 4
        if (!qualified) {
            return "开宗立派需江湖声望30、或筑基境界、或武道绝顶。" +
                "人微言轻，无人来投。"
        }
        if (state.silver < 500) {
            return "创派需置地建舍银500两，你囊中不足。"
        }
        val taken = Diplomacy.FACTIONS.any { it.name == name } ||
            FiveSects.SECTS.any { it.name == name } ||
            factions(state).any { it.name == name }
        if (taken) return "「" + name + "」已有势力在用此名，换一个。"
        return null
    }

    fun found(
        state: GameState, name: String, founder: String,
        byPlayer: Boolean
    ): ActionOutcome {
        if (byPlayer) {
            foundRejection(state, name)?.let {
                return ActionOutcome(it, 0, false)
            }
            state.silver -= 500
        }
        val list = factions(state)
        val id = "dyn" + (state.year * 372 + state.month * 31 + state.day) +
            "_" + list.size
        val power = if (byPlayer) {
            15 + Cultivation.realmIndex(state) * 8 +
                state.jianghuReputation / 5
        } else 12
        val faction = DynFaction(id, name, power.coerceAtMost(60),
            members = 5, founder = founder)
        list.add(faction)
        save(state, list)
        if (byPlayer) state.playerFactionId = id
        // 动态入外交矩阵：与既有势力建中立关系。
        Diplomacy.FACTIONS.forEach { other ->
            val key = if (id < other.id) id + "|" + other.id
            else other.id + "|" + id
            if (key !in state.diplomacyScores) {
                state.diplomacyScores[key] = 0
            }
        }
        state.factionStanding[name] = if (byPlayer) 30 else 0
        val entry = "势力诞生：" + founder + "创立「" + name + "」（" +
            faction.tier + "），江湖格局添一新势力。"
        state.journal.add(0, entry)
        trimJournal(state)
        return ActionOutcome(
            entry + if (byPlayer) "耗银500两，弟子5人来投。" +
                "壮大靠招徒、任务与声望，衰落则可能分裂覆灭。" else "",
            if (byPlayer) 480 else 0, true, if (byPlayer) -30 else 0
        )
    }

    private val DYNASTY_NAMES = listOf(
        "大晟", "大雍", "大梁", "大齐", "大楚", "大燕", "大赵", "大魏"
    )
    private val NPC_FACTION_NAMES = listOf(
        "听雨楼", "铁剑盟", "百草会", "沧浪帮", "归云庄", "寒山寺外院"
    )

    /**
     * 每日演化：新势力成长/衰落/分裂/合并/覆灭，NPC 极低频
     * 创派；国运衰减与朝代更替。确定性、长周期。
     */
    fun settleDay(state: GameState): List<String> {
        val entries = mutableListOf<String>()
        val seed = state.year * 372 + state.month * 31 + state.day
        val list = factions(state)
        // NPC 创派：极低频（约两年一遇），名字不重复。
        if (seed % 720 == 0) {
            val name = NPC_FACTION_NAMES.firstOrNull { candidate ->
                list.none { it.name == candidate }
            }
            if (name != null) {
                val founder = state.people
                    .firstOrNull { it.occupation.contains("修士") }?.name
                    ?: "江湖异人"
                entries.add(found(state, name, founder, byPlayer = false).message)
                return entries + settleDynasty(state, seed)
            }
        }
        val iterator = list.listIterator()
        while (iterator.hasNext()) {
            val faction = iterator.next()
            val isPlayer = faction.id == state.playerFactionId
            // 成长：弟子与声望/境界驱动；衰落：实力低迷者流失。
            val growth = when {
                isPlayer && state.jianghuReputation >= 30 -> 1
                faction.power >= 60 -> if (seed % 30 == 0) 1 else 0
                faction.power < 15 -> if (seed % 20 == 0) -1 else 0
                else -> if (seed % 45 == 0) 1 else 0
            }
            faction.power = (faction.power + growth).coerceIn(0, 100)
            if (seed % 60 == 0) {
                faction.members = (faction.members +
                    if (faction.power >= 30) 2 else -1).coerceAtLeast(0)
            }
            // 分裂：大派内斗（确定性低频），分出一支新势力。
            if (faction.power >= 70 && seed % 540 == 0 && list.size < 12) {
                faction.power -= 20
                val branchName = faction.name + "别院"
                if (list.none { it.name == branchName }) {
                    iterator.add(DynFaction(
                        faction.id + "b", branchName, 25,
                        faction.members / 3, faction.founder + "门下"))
                    entries.add("势力分裂：" + faction.name +
                        "内斗，分出「" + branchName + "」自立门户。")
                }
            }
            // 覆灭：实力与弟子双低。
            if (faction.power <= 3 && faction.members <= 1) {
                iterator.remove()
                entries.add("势力覆灭：「" + faction.name +
                    "」弟子星散，山门荒废，江湖除名。")
                if (isPlayer) state.playerFactionId = ""
                state.factionStanding.remove(faction.name)
                state.diplomacyScores.keys
                    .filter { it.contains(faction.id) }
                    .forEach { state.diplomacyScores.remove(it) }
            }
        }
        // 合并：两小势力同盟日久合并（低频）。
        if (list.size >= 2 && seed % 900 == 0) {
            val small = list.filter { it.power < 30 }
                .sortedBy { it.power }
            if (small.size >= 2) {
                val a = small[0]; val b = small[1]
                a.power = (a.power + b.power / 2).coerceAtMost(100)
                a.members += b.members
                list.remove(b)
                if (state.playerFactionId == b.id) {
                    state.playerFactionId = a.id
                }
                entries.add("势力合并：「" + b.name + "」并入「" + a.name +
                    "」，合为" + a.tier + "。")
            }
        }
        save(state, list)
        entries.addAll(settleDynasty(state, seed))
        return entries
    }

    /** 国运与朝代更替：隐患积攒驱动，阈值改朝换代。 */
    fun settleDynasty(state: GameState, seed: Int): List<String> {
        val entries = mutableListOf<String>()
        var delta = 0
        if (state.hazardCoup >= 60) delta -= 1
        if (state.hazardWar >= 70) delta -= 1
        if (state.hazardFamine >= 70) delta -= 1
        if (state.taxDebt > 0 && seed % 30 == 0) delta -= 1
        if (delta == 0 && seed % 90 == 0 &&
            state.nationalFortune < 80) delta = 1
        state.nationalFortune =
            (state.nationalFortune + delta).coerceIn(0, 100)
        if (state.nationalFortune <= 5) {
            val cause = when {
                state.hazardCoup >= state.hazardWar &&
                    state.hazardCoup >= state.hazardFamine -> "宫廷政变"
                state.hazardWar >= state.hazardFamine -> "外敌破都"
                else -> "饥民起义"
            }
            val old = state.dynastyName
            val next = DYNASTY_NAMES.firstOrNull { it != old }
                ?: "新朝"
            state.dynastyName = next
            state.dynastyFoundedYear = state.year
            state.nationalFortune = 65
            state.hazardCoup = 10
            state.factionStanding["官府"] = 0
            state.taxDebt = 0
            val entry = "改朝换代：" + cause + "，" + old + "亡，" +
                next + "立。国号年号更易，旧臣站队，天下格局洗牌。" +
                "个人之力无从阻止大势。"
            entries.add(entry)
            state.journal.add(0, entry)
            trimJournal(state)
        }
        return entries
    }

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) {
            state.journal.removeAt(state.journal.lastIndex)
        }
    }
}
