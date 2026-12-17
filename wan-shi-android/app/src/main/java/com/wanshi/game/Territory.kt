package com.wanshi.game

/**
 * P4.21 领地沙盒。
 *
 * 用户设计：玩家有能力可创建村庄→小镇→城市→国家逐级
 * 成长；很多地方是无主之地可开拓占领，也可攻占他人领地，
 * 也可贸易，想做什么做什么。领地实体含人口/建筑/产业/
 * 治安/税收/驻军；无主之地开拓（选址资源禀赋）、建设升级
 * 门槛、招揽流民、与周边势力外交/战争、攻占与被攻占、
 * 贸易路线与关税。玩家/NPC/势力皆可持有；朝代更替与势力
 * 覆灭产生新的无主之地。资产守恒，隐患联动（饥荒战争
 * 冲击领地）。总纲：能力越大眼界责任权利越大——领主收税
 * 也要守土安民，失地失民则领地衰败易主。
 */
object Territory {
    data class LandDef(
        val id: String, val name: String, val near: String,
        val resource: String, val fertility: Int
    )

    /** 无主之地（开局种子，朝代更替/势力覆灭再添新无主地）。 */
    val WILD_LANDS = listOf(
        LandDef("qingxi", "青溪原", "柳溪镇", "良田溪水", 70),
        LandDef("heishan", "黑山坳", "山林", "铁矿林木", 55),
        LandDef("baihu", "白湖汊", "溪边", "渔场芦苇", 60),
        LandDef("fengkou", "风口驿", "青河县", "商路驿站", 65),
        LandDef("yaoling", "药岭坡", "南疆药谷", "药田瘴林", 50),
        LandDef("haibin", "海滨滩", "东海渔港", "盐田渔港", 58)
    )

    data class Holding(
        val landId: String, var owner: String, var level: Int,
        var population: Int, var buildings: Int, var industry: Int,
        var security: Int, var garrison: Int, var treasury: Int
    ) {
        fun encode(): String = listOf(
            landId, owner, level.toString(), population.toString(),
            buildings.toString(), industry.toString(),
            security.toString(), garrison.toString(), treasury.toString()
        ).joinToString("~")

        val levelName: String
            get() = LEVELS[level.coerceIn(0, LEVELS.lastIndex)]
    }

    val LEVELS = listOf("村庄", "小镇", "城市", "国家")
    private val UPGRADE_POP = listOf(0, 200, 1000, 5000)
    private val UPGRADE_COST = listOf(0, 800, 4000, 20000)

    fun decode(raw: String): Holding? {
        val p = raw.split("~")
        if (p.size != 9) return null
        val nums = p.drop(2).map { it.toIntOrNull() ?: return null }
        return Holding(p[0], p[1], nums[0], nums[1], nums[2],
            nums[3], nums[4], nums[5], nums[6])
    }

    fun holdings(state: GameState): MutableList<Holding> =
        state.territories.mapNotNull { decode(it) }.toMutableList()

    private fun save(state: GameState, list: List<Holding>) {
        state.territories.clear()
        state.territories.addAll(list.map { it.encode() })
    }

    fun playerHolding(state: GameState): Holding? =
        holdings(state).firstOrNull { it.owner == "player" }

    fun summary(state: GameState): String {
        val list = holdings(state)
        val wild = WILD_LANDS.filter { land ->
            list.none { it.landId == land.id }
        }.joinToString("、") {
            it.name + "(" + it.resource + "·近" + it.near + ")"
        }
        val held = if (list.isEmpty()) "尚无领地"
        else list.joinToString("；") { holding ->
            val land = WILD_LANDS.firstOrNull { it.id == holding.landId }
            (land?.name ?: holding.landId) + holding.levelName +
                "（主:" + ownerName(state, holding.owner) + "·人口" +
                holding.population + "·建筑" + holding.buildings +
                "·产业" + holding.industry + "·治安" + holding.security +
                "·驻军" + holding.garrison + "·府库" + holding.treasury + "两）"
        }
        return "领地：" + held + "。无主之地：" +
            wild.ifBlank { "无" } +
            "。用法：「开拓青溪原」「建设领地」「招揽流民」" +
            "「升级领地」「领地贸易」「攻占<地名>」"
    }

    private fun ownerName(state: GameState, owner: String): String =
        if (owner == "player") state.name else owner

    fun isTerritoryCommand(input: String): Boolean =
        input.contains("领地") || input.contains("开拓") ||
            input.contains("招揽流民") || input.contains("攻占") ||
            WILD_LANDS.any { input.contains(it.name) }

    fun command(state: GameState, input: String): ActionOutcome = when {
        input.contains("开拓") -> pioneer(state, input)
        input.contains("建设") -> build(state)
        input.contains("招揽流民") -> recruit(state)
        input.contains("升级") -> upgrade(state)
        input.contains("贸易") -> trade(state)
        input.contains("攻占") -> conquer(state, input)
        else -> ActionOutcome(summary(state), 0, true)
    }

    /** 开拓无主之地：选址禀赋定初始产业，耗银建村。 */
    fun pioneer(state: GameState, input: String): ActionOutcome {
        val land = WILD_LANDS.firstOrNull { input.contains(it.name) }
            ?: return ActionOutcome(summary(state), 0, true)
        val list = holdings(state)
        if (list.any { it.landId == land.id }) {
            return ActionOutcome(
                land.name + "已有主（" +
                    ownerName(state,
                        list.first { it.landId == land.id }.owner) +
                    "），开拓不成，可贸易或攻占。",
                0, false
            )
        }
        if (state.location != land.near) {
            return ActionOutcome(
                land.name + "在" + land.near + "附近，亲往其地再开拓。",
                0, false
            )
        }
        val cost = 300
        if (state.silver < cost) {
            return ActionOutcome(
                "开拓建村需银" + cost + "两招募匠人购置农具，你囊中不足。",
                0, false
            )
        }
        state.silver -= cost
        val holding = Holding(
            land.id, "player", level = 0, population = 30,
            buildings = 3, industry = land.fertility / 10,
            security = 50, garrison = 5, treasury = 0
        )
        list.add(holding)
        save(state, list)
        state.journal.add(0, "开拓" + land.name + "，建村落，流民30户来投。")
        trimJournal(state)
        return ActionOutcome(
            "你在" + land.name + "（" + land.resource + "）开拓建村，" +
                "耗银" + cost + "两，30户流民来投。建设、招揽、贸易" +
                "可使其成长为小镇乃至城市国家。",
            480, true, -30
        )
    }

    fun build(state: GameState): ActionOutcome {
        val list = holdings(state)
        val holding = list.firstOrNull { it.owner == "player" }
            ?: return ActionOutcome("你尚无领地，先开拓无主之地。", 0, false)
        val cost = 100 + holding.buildings * 20
        if (state.silver < cost) {
            return ActionOutcome("建设需银" + cost + "两，囊中不足。", 0, false)
        }
        state.silver -= cost
        holding.buildings += 1
        holding.industry += 2
        holding.security = (holding.security + 2).coerceAtMost(100)
        save(state, list)
        return ActionOutcome(
            "领地兴建屋舍工坊（耗银" + cost + "两），建筑" +
                holding.buildings + "、产业" + holding.industry + "。",
            360, true, -20
        )
    }

    fun recruit(state: GameState): ActionOutcome {
        val list = holdings(state)
        val holding = list.firstOrNull { it.owner == "player" }
            ?: return ActionOutcome("你尚无领地，无处招揽流民。", 0, false)
        val today = Relationships.absoluteDay(state)
        if (state.territoryDay == today) {
            return ActionOutcome("今日已招揽过流民，明日再议。", 0, false)
        }
        state.territoryDay = today
        // 饥荒流民多，治安好招揽易。
        val gained = 10 + state.hazardFamine / 5 + holding.security / 10
        holding.population += gained
        save(state, list)
        return ActionOutcome(
            "你开仓招揽流民，" + gained + "人来投，领地人口" +
                holding.population + "。",
            240, true, -15
        )
    }

    fun upgrade(state: GameState): ActionOutcome {
        val list = holdings(state)
        val holding = list.firstOrNull { it.owner == "player" }
            ?: return ActionOutcome("你尚无领地。", 0, false)
        if (holding.level >= LEVELS.lastIndex) {
            return ActionOutcome("领地已是国家规模，天下格局由你书写。", 0, false)
        }
        val next = holding.level + 1
        if (holding.population < UPGRADE_POP[next]) {
            return ActionOutcome(
                "升" + LEVELS[next] + "需人口" + UPGRADE_POP[next] +
                    "，现" + holding.population + "。招揽流民、建设产业以聚人。",
                0, false
            )
        }
        if (state.silver < UPGRADE_COST[next]) {
            return ActionOutcome(
                "升" + LEVELS[next] + "需银" + UPGRADE_COST[next] +
                    "两兴建城防衙署，囊中不足。",
                0, false
            )
        }
        state.silver -= UPGRADE_COST[next]
        holding.level = next
        holding.garrison += 20 * next
        holding.security = (holding.security + 10).coerceAtMost(100)
        save(state, list)
        state.journal.add(0, "领地升为" + holding.levelName + "。")
        trimJournal(state)
        return ActionOutcome(
            "领地升为" + holding.levelName + "！驻军扩至" +
                holding.garrison + "，治安提升。责任与权利同步增长：" +
                "收税守土、与周边势力外交皆系于你。",
            480, true, -30
        )
    }

    /** 领地贸易：产业产出经商路变现，关税入府库，守恒。 */
    fun trade(state: GameState): ActionOutcome {
        val list = holdings(state)
        val holding = list.firstOrNull { it.owner == "player" }
            ?: return ActionOutcome("你尚无领地，无贸易可言。", 0, false)
        val today = Relationships.absoluteDay(state)
        if (state.territoryDay == today) {
            return ActionOutcome("今日领地商队已出发，明日再议。", 0, false)
        }
        state.territoryDay = today
        val tariff = holding.industry * 2 + holding.population / 20
        holding.treasury += tariff
        save(state, list)
        return ActionOutcome(
            "领地商队往来贸易，关税商税入府库" + tariff +
                "两（府库" + holding.treasury + "两）。",
            240, true, -10
        )
    }

    /** 攻占他人领地：战力对比，胜则易主，败则损兵。 */
    fun conquer(state: GameState, input: String): ActionOutcome {
        val land = WILD_LANDS.firstOrNull { input.contains(it.name) }
            ?: return ActionOutcome(summary(state), 0, true)
        val list = holdings(state)
        val target = list.firstOrNull { it.landId == land.id }
            ?: return ActionOutcome(
                land.name + "是无主之地，用「开拓" + land.name + "」即可。",
                0, false
            )
        if (target.owner == "player") {
            return ActionOutcome(land.name + "已是你的领地。", 0, false)
        }
        val myPower = 10 + Cultivation.realmIndex(state) * 40 +
            state.martialPower / 5 +
            (list.firstOrNull { it.owner == "player" }?.garrison ?: 0)
        val defense = target.garrison + target.security / 2 +
            target.level * 30
        return if (myPower >= defense) {
            val oldOwner = target.owner
            target.owner = "player"
            target.security = (target.security - 20).coerceAtLeast(10)
            save(state, list)
            state.journal.add(0, "攻占" + land.name + "，自" +
                oldOwner + "手中夺得领地。")
            trimJournal(state)
            ActionOutcome(
                "你攻占" + land.name + target.levelName +
                    "，易主归你。民心未附，治安大降，须安抚守土。",
                480, true, -40
            )
        } else {
            state.health = (state.health - 15).coerceAtLeast(0)
            state.injuryLevel = (state.injuryLevel + 1).coerceAtMost(3)
            ActionOutcome(
                land.name + "守军严整，你攻城不克，带伤退走。" +
                    "壮大驻军修为再图之。",
                480, true, -40
            )
        }
    }

    /**
     * 每日结算：税收入府库（人口×产业，治安折算）、府库
     * 拨付玩家分红、饥荒战争冲击人口治安、NPC 势力极低频
     * 开拓无主地、朝代更替后旧领地成无主（由国运低触发）。
     */
    fun settleDay(state: GameState): List<String> {
        val entries = mutableListOf<String>()
        val list = holdings(state)
        val seed = state.year * 372 + state.month * 31 + state.day
        list.forEach { holding ->
            val tax = holding.population * holding.industry / 200 *
                holding.security / 50
            holding.treasury += tax
            if (holding.owner == "player" && holding.treasury >= 100 &&
                seed % 30 == 0) {
                val dividend = holding.treasury / 2
                holding.treasury -= dividend
                state.silver += dividend
                entries.add("领地税收分红" + dividend + "两入你囊中。")
            }
            if (state.hazardFamine >= 70 && seed % 15 == 0) {
                holding.population =
                    (holding.population * 95 / 100).coerceAtLeast(0)
                holding.security =
                    (holding.security - 2).coerceAtLeast(0)
            }
            if (state.hazardWar >= 80 && seed % 15 == 0) {
                holding.garrison = (holding.garrison - 2).coerceAtLeast(0)
                holding.security =
                    (holding.security - 3).coerceAtLeast(0)
            }
            // 人口自然增长（治安好、产业足）。
            if (seed % 45 == 0 && holding.security >= 50) {
                holding.population += holding.population / 50 + 1
            }
        }
        // NPC/势力开拓无主地：极低频。
        if (seed % 540 == 0) {
            val wild = WILD_LANDS.firstOrNull { land ->
                list.none { it.landId == land.id }
            }
            if (wild != null) {
                val owner = Diplomacy.FACTIONS[seed % Diplomacy.FACTIONS.size].name
                list.add(Holding(wild.id, owner, 0, 40, 4,
                    wild.fertility / 10, 55, 10, 0))
                entries.add("势力开拓：" + owner + "占据无主之地" +
                    wild.name + "，建村屯田。")
            }
        }
        save(state, list)
        return entries
    }

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) {
            state.journal.removeAt(state.journal.lastIndex)
        }
    }
}
