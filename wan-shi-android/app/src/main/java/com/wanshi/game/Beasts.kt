package com.wanshi.game

/**
 * P4.18 妖兽路线与妖族势力。
 *
 * 设定原文（xinyanshuo REV207 §3）：妖兽路线
 * 启灵 → 聚灵 → 凝丹 → 化形 → 妖婴 → 妖尊 → 更高劫数，
 * 不与人族境界一一机械等同；矿脉/灵压处吸引妖兽，兽群有
 * 种族、领地、食物与容纳量，狩猎降低群落与繁殖，生态可
 * 恢复但不无限凭空重生。REV208：妖兽应有物种、属性、
 * 境界/品阶、栖息地与掉落（品阶表原文未给，引擎首批）。
 *
 * 妖族作为势力入 P4.15 外交矩阵（Diplomacy 的 yaizu），
 * 可交互：猎妖伤妖族关系、御兽/妖道亲近、使者斡旋同规。
 * 妖丹产业链：猎妖得妖兽皮/骨/妖丹（既有物品表），炼化
 * 妖丹涨修为（妖道效率更高），出售走既有市场守恒。
 * 兽群躁动推高 P4.14 密林之灾隐患；适度猎妖压隐患，
 * 过度猎杀伤生态与妖族关系。无正派反派二分（总纲）。
 */
object Beasts {
    data class BeastRealm(val name: String, val power: Int, val note: String)

    /** 妖兽境界链（原文照录）。 */
    val REALMS = listOf(
        BeastRealm("启灵", 10, "初开灵智，近于灵兽"),
        BeastRealm("聚灵", 30, "聚灵气于身，皮骨渐坚"),
        BeastRealm("凝丹", 60, "腹中凝妖丹，可炼化"),
        BeastRealm("化形", 110, "化人形行走江湖，与人无异"),
        BeastRealm("妖婴", 200, "妖婴离体，神通广大"),
        BeastRealm("妖尊", 360, "一方妖尊，号令群妖")
    )

    /** 品阶（引擎首批，原文未给品阶表，已在吸收清单注明）。 */
    val GRADES = listOf("凡品", "灵品", "珍品", "异品", "王品", "尊品")

    data class HerdDef(
        val id: String, val species: String, val habitat: String,
        val realmIndex: Int, val gradeIndex: Int, val capacity: Int,
        val element: String
    )

    val HERDS = listOf(
        HerdDef("wolf", "苍狼群", "山林", 0, 1, 60, "风"),
        HerdDef("fox", "赤狐群", "山林", 1, 2, 30, "火"),
        HerdDef("snake", "玄水蛇群", "溪边", 1, 1, 24, "水"),
        HerdDef("ape", "金背猿群", "南疆药谷", 2, 2, 18, "土"),
        HerdDef("eagle", "裂风鹰群", "北境边塞", 2, 3, 12, "风"),
        HerdDef("turtle", "玄龟群", "东海渔港", 3, 3, 6, "水")
    )

    fun ensure(state: GameState) {
        HERDS.forEach { herd ->
            if (herd.id !in state.beastHerds) {
                state.beastHerds[herd.id] = herd.capacity * 2 / 3
            }
        }
    }

    fun population(state: GameState, herd: HerdDef): Int {
        ensure(state)
        return (state.beastHerds[herd.id] ?: 0).coerceIn(0, herd.capacity)
    }

    fun summary(state: GameState): String {
        ensure(state)
        val lines = HERDS.map { herd ->
            val pop = population(state, herd)
            val mood = when {
                pop == 0 -> "绝迹"
                pop < herd.capacity / 4 -> "稀疏"
                pop > herd.capacity * 3 / 4 -> "躁动"
                else -> "安稳"
            }
            herd.species + "（" + herd.habitat + "·" +
                REALMS[herd.realmIndex].name + "·" +
                GRADES[herd.gradeIndex] + "·" + herd.element +
                "属）群落" + pop + "/" + herd.capacity + " " + mood
        }
        val pet = if (state.petBeast.isBlank()) "无灵兽相伴"
        else "灵兽：" + state.petBeast + "（亲密度" + state.petBond + "）"
        return lines.joinToString("；") + "。" + pet +
            "。妖族态度" + (state.factionStanding["妖族"] ?: 0) +
            "。" + BeastEcology.omen(state) +
            "用法：「猎妖」「御兽驯养苍狼」「炼化妖丹」。"
    }

    fun isBeastCommand(input: String): Boolean =
        input.contains("妖兽") || input.contains("猎妖") ||
            input.contains("御兽") || input.contains("驯兽") ||
            input.contains("驯养") || input.contains("炼化妖丹") ||
            input.contains("妖族")

    fun command(state: GameState, input: String): ActionOutcome {
        ensure(state)
        return when {
            input.contains("炼化妖丹") -> refineCore(state)
            input.contains("御兽") || input.contains("驯兽") ||
                input.contains("驯养") -> tame(state, input)
            input.contains("猎妖") -> hunt(state, input)
            else -> ActionOutcome(summary(state), 0, true)
        }
    }

    private fun herdHere(state: GameState, input: String): HerdDef? =
        HERDS.firstOrNull { input.contains(it.species.dropLast(1)) }
            ?: HERDS.firstOrNull { it.habitat == state.location }

    /** 猎妖：先校验地点/群落/体力，战利品来自妖兽本身守恒。 */
    fun hunt(state: GameState, input: String): ActionOutcome {
        val herd = herdHere(state, input)
            ?: return ActionOutcome(
                "此地无妖兽群落。山林、溪边、南疆药谷、北境边塞、东海渔港有兽群栖息。",
                0, false
            )
        if (herd.habitat != state.location) {
            return ActionOutcome(
                herd.species + "栖息于" + herd.habitat + "，你须亲往其地。",
                0, false
            )
        }
        val pop = population(state, herd)
        if (pop <= 0) {
            return ActionOutcome(
                herd.species + "已在此地绝迹，生态恢复需时日，猎无可猎。",
                0, false
            )
        }
        if (state.stamina < 25) {
            return ActionOutcome("体力不足（需25），猎妖凶险，先休整。", 0, false)
        }
        val today = Relationships.absoluteDay(state)
        if (state.beastHuntDay == today) {
            return ActionOutcome("今日已猎过妖兽，兽群警觉，明日再来。", 0, false)
        }
        state.beastHuntDay = today
        // 确定性战力对比：玩家三线修为 vs 妖兽境界。
        val playerPower = 10 + Cultivation.realmIndex(state) * 40 +
            state.martialPower / 5 + state.bodyPower / 5 +
            if (state.petBeast.isNotBlank()) state.petBond / 5 else 0
        val beastPower = REALMS[herd.realmIndex].power
        state.beastHerds[herd.id] = (pop - 1).coerceAtLeast(0)
        // 猎妖压密林隐患、伤妖族关系（过度猎杀更甚）。
        state.hazardForest = (state.hazardForest - 3).coerceAtLeast(0)
        val standingDelta = if (pop < herd.capacity / 4) -6 else -2
        state.factionStanding["妖族"] =
            ((state.factionStanding["妖族"] ?: 0) + standingDelta)
                .coerceIn(-50, 50)
        Diplomacy.adjust(state, "yaizu", "qingyun", -1)
        return if (playerPower >= beastPower) {
            val loot = mutableListOf<String>()
            loot.add("妖兽皮")
            if (herd.realmIndex >= 1) loot.add("妖兽骨")
            if (herd.realmIndex >= 2) loot.add("妖丹")
            loot.forEach { item ->
                // 猎妖战利品饱和(1559):脏档战利品MAX再+1回绕为负,斩获反消失;
                // 饱和于MAX,正常值与负脏值逐值不变。
                val ownedLoot = state.inventory[item] ?: 0
                state.inventory[item] =
                    if (ownedLoot > Int.MAX_VALUE - 1) Int.MAX_VALUE
                    else ownedLoot + 1
            }
            state.journal.add(
                0, "猎妖：" + state.location + "斩" + herd.species +
                    "一头（" + REALMS[herd.realmIndex].name + "），得" +
                    loot.joinToString("、") + "。"
            )
            trimJournal(state)
            ActionOutcome(
                "你与" + herd.species + "激战得胜，斩获" +
                    loot.joinToString("、") + "。兽群受惊退入深处，" +
                    "密林隐患稍降，妖族态度" + standingDelta + "。",
                240, true, -25
            )
        } else {
            state.health = (state.health - 12).coerceAtLeast(0)
            state.injuryLevel = (state.injuryLevel + 1).coerceAtMost(3)
            ActionOutcome(
                herd.species + "（" + REALMS[herd.realmIndex].name +
                    "）凶悍异常，你力有不逮，带伤退走。修为精进或结伴御兽再来。",
                240, true, -25
            )
        }
    }

    /** 御兽驯养：契约幼兽，耗银钱与时日，亲密度随相伴增长。 */
    fun tame(state: GameState, input: String): ActionOutcome {
        val herd = herdHere(state, input)
            ?: return ActionOutcome("此地无可驯养的兽群。", 0, false)
        if (herd.habitat != state.location) {
            return ActionOutcome(
                herd.species + "栖息于" + herd.habitat + "，亲往其地再驯养。",
                0, false
            )
        }
        if (state.petBeast.isNotBlank()) {
            return ActionOutcome(
                "你已有灵兽" + state.petBeast + "相伴，贪多嚼不烂。",
                0, false
            )
        }
        if (population(state, herd) < 4) {
            return ActionOutcome("兽群凋零，无幼兽可驯，护其繁衍为先。", 0, false)
        }
        val cost = 30 + herd.realmIndex * 40
        if (state.silver < cost) {
            return ActionOutcome(
                "驯养需备兽食契约银" + cost + "两，你囊中不足。", 0, false
            )
        }
        if (state.stamina < 20) {
            return ActionOutcome("体力不足（需20），先休整。", 0, false)
        }
        state.silver -= cost
        state.beastHerds[herd.id] = population(state, herd) - 1
        state.petBeast = herd.species.dropLast(1) + "幼兽"
        state.petBond = 20
        state.factionStanding["妖族"] =
            ((state.factionStanding["妖族"] ?: 0) + 4).coerceIn(-50, 50)
        state.journal.add(0, "御兽：与" + state.petBeast + "缔结契约。")
        trimJournal(state)
        return ActionOutcome(
            "你以兽食与耐心驯服一头" + state.petBeast +
                "，缔结契约（耗银" + cost + "两）。它将随你猎妖护身，" +
                "亲密度随相伴时日增长。妖族态度+4。",
            300, true, -20
        )
    }

    /** 炼化妖丹：妖丹产业链末端，妖道效率更高。 */
    fun refineCore(state: GameState): ActionOutcome {
        val cores = state.inventory["妖丹"] ?: 0
        if (cores <= 0) {
            return ActionOutcome("你没有妖丹。凝丹境以上妖兽体内方有妖丹。", 0, false)
        }
        if (Cultivation.realmIndex(state) < 1 &&
            state.cultivationPath != "yao") {
            return ActionOutcome(
                "未入炼气，妖丹之力狂暴难驯。先修炼入门，或转修妖道。",
                0, false
            )
        }
        state.inventory["妖丹"] = cores - 1
        val base = if (state.cultivationPath == "yao") 45 else 30
        val gained = Cultivation.gain(state, base)
        if (state.cultivationPath == "yao") state.karma += 1
        return ActionOutcome(
            "你炼化一枚妖丹，妖力入体，修行积累+" + gained +
                if (state.cultivationPath == "yao") "（妖道炼化事半功倍，因果+1）。"
                else "。",
            180, true, -10
        )
    }

    /**
     * 每日生态结算：群落向容纳量缓慢恢复（繁衍），过盛躁动
     * 推高密林隐患；灵兽亲密度增长。确定性、每日一次由调用方保证。
     */
    fun settleDay(state: GameState): List<String> {
        ensure(state)
        val entries = mutableListOf<String>()
        val seed = state.year * 372 + state.month * 31 + state.day
        val worldSeed = WorldGen.worldSeed(state.name + state.lifeNumber)
        val absoluteDay = Relationships.absoluteDay(state)
        HERDS.forEach { herd ->
            // 真结算：食物（栖息地植被承载）+ 灵压定有效容纳量，
            // 繁殖有季节、过盛扩散积隐患、绝迹缓慢迁回（BeastEcology）。
            val forage = Ecology.forageIndex(herd.habitat, worldSeed)
            val spirit = BeastEcology.spiritPressureOf(
                herd.habitat, absoluteDay
            )
            val result = BeastEcology.settleHerd(
                herd, population(state, herd), seed, state.month,
                forage, spirit
            )
            state.beastHerds[herd.id] = result.nextPop
            if (result.hazardDelta > 0) {
                state.hazardForest = (state.hazardForest +
                    result.hazardDelta).coerceAtMost(100)
            }
            if (result.note.isNotBlank()) entries.add(result.note)
        }
        if (state.petBeast.isNotBlank() && state.petBond < 100 &&
            seed % 5 == 0) {
            state.petBond = (state.petBond + 1).coerceAtMost(100)
        }
        return entries
    }

    /** 化形妖修人设框架（引擎锁定，模型只表达）。 */
    fun personaText(person: PersonState): String =
        if (person.occupation.contains("妖修")) {
            "妖族化形修士，活了数百年，见惯人妖恩怨；不以正邪自居，" +
                "只重领地、血脉与承诺。猎妖者她戒备，御兽亲妖者她亲近。"
        } else ""

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) {
            state.journal.removeAt(state.journal.lastIndex)
        }
    }
}
