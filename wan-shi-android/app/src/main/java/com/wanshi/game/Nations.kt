package com.wanshi.game

/**
 * P4.22 国家制度差异与政宗关系。
 *
 * 用户设计：每个国家制度不一样，繁荣、安全、文化都不一样，
 * 有的地方匪患严重、有的没有，全部动态变化，不会一成不变
 * 也不可能都一样。国家与修仙势力关系形态各异：有的以修仙
 * 为主（修士治国）、有的供奉宗门（朝廷供奉/国师）、有的
 * 合作（互不干涉/利益交换）、有的傀儡（宗门幕后操控），
 * 随实力消长动态演化（供奉→傀儡、合作→敌对等）。
 *
 * 各国状态：制度、税制、繁荣、治安/匪患、文化、宗教构成、
 * 对外开放、政宗关系，皆动态随外交/战争/经济/隐患演化；
 * 区域差异影响物价、路途风险、NPC 态度与事件。眼界解锁
 * 展示各国概况（总纲）。
 */
object Nations {
    data class NationDef(
        val id: String, val name: String, val regime: String,
        val sectRelation: String, val taxRate: Int,
        val prosperity: Int, val security: Int, val culture: String,
        val religion: String, val openness: Int, val regions: String
    )

    /** 开局种子国家（动态演化，非一成不变）。 */
    val SEEDS = listOf(
        NationDef("dasheng", "大晟", "君主集权", "供奉宗门", 15,
            65, 60, "儒家礼教、科举取士", "佛道并行", 55,
            "柳溪镇/青河县/临江府"),
        NationDef("beijing", "北境汗国", "部族联盟", "合作互市", 8,
            45, 35, "骑射尚武、部族议事", "萨满长生天", 40,
            "北境边塞"),
        NationDef("nanzhao", "南诏", "宗门共治", "修士治国", 12,
            55, 50, "药蛊巫祝、山地梯田", "巫教药神", 35,
            "南疆药谷"),
        NationDef("donghai", "东海商盟", "商会自治", "合作互市", 6,
            80, 55, "海贸开放、契约精神", "妈祖海神", 90,
            "东海渔港"),
        NationDef("xiliang", "西凉军镇", "军阀割据", "傀儡朝廷", 20,
            35, 25, "边军尚武、匪患严重", "民间杂祀", 30,
            "西凉（未至）")
    )

    val SECT_RELATIONS = listOf(
        "修士治国", "供奉宗门", "合作互市", "互不干涉", "傀儡朝廷", "敌对灭道"
    )

    /** 动态状态编码：id~繁荣~治安~税率~开放~政宗关系 */
    fun ensure(state: GameState) {
        SEEDS.forEach { seed ->
            if (state.nationStates.none { it.startsWith(seed.id + "~") }) {
                state.nationStates.add(encode(seed.id, seed.prosperity,
                    seed.security, seed.taxRate, seed.openness,
                    seed.sectRelation))
            }
        }
        // 朝代更替后大晟国号随之（P4.20 联动）。
        val idx = state.nationStates.indexOfFirst {
            it.startsWith("dasheng~")
        }
        if (idx >= 0 && state.dynastyName != "大晟") {
            // 国号已更，制度状态延续新朝（种子名展示层处理）。
        }
    }

    private fun encode(
        id: String, prosperity: Int, security: Int, tax: Int,
        openness: Int, relation: String
    ): String = listOf(id, prosperity.toString(), security.toString(),
        tax.toString(), openness.toString(), relation).joinToString("~")

    data class NationState(
        val def: NationDef, val prosperity: Int, val security: Int,
        val taxRate: Int, val openness: Int, val sectRelation: String
    ) {
        val banditry: Int get() = (100 - security).coerceIn(0, 100)
        val displayName: String
            get() = def.name
    }

    fun nations(state: GameState): List<NationState> {
        ensure(state)
        return SEEDS.map { seed ->
            val raw = state.nationStates.firstOrNull {
                it.startsWith(seed.id + "~")
            }
            val p = raw?.split("~") ?: emptyList()
            NationState(
                def = if (seed.id == "dasheng" &&
                    state.dynastyName != seed.name) {
                    seed.copy(name = state.dynastyName)
                } else seed,
                prosperity = p.getOrNull(1)?.toIntOrNull()
                    ?: seed.prosperity,
                security = p.getOrNull(2)?.toIntOrNull() ?: seed.security,
                taxRate = p.getOrNull(3)?.toIntOrNull() ?: seed.taxRate,
                openness = p.getOrNull(4)?.toIntOrNull() ?: seed.openness,
                sectRelation = p.getOrNull(5) ?: seed.sectRelation
            )
        }
    }

    private fun saveNation(state: GameState, nation: NationState) {
        val idx = state.nationStates.indexOfFirst {
            it.startsWith(nation.def.id + "~")
        }
        val encoded = encode(nation.def.id,
            nation.prosperity.coerceIn(0, 100),
            nation.security.coerceIn(0, 100),
            nation.taxRate.coerceIn(0, 40),
            nation.openness.coerceIn(0, 100), nation.sectRelation)
        if (idx >= 0) state.nationStates[idx] = encoded
        else state.nationStates.add(encoded)
    }

    fun nationOfRegion(state: GameState, region: String): NationState? =
        nations(state).firstOrNull { it.def.regions.contains(region) }

    /** 区域物价修正：繁荣高物价高、匪患重商路贵。 */
    fun pricePercent(state: GameState, region: String): Int {
        val nation = nationOfRegion(state, region) ?: return 100
        return (85 + nation.prosperity / 4 + nation.banditry / 5)
            .coerceIn(70, 150)
    }

    /** 路途风险修正：治安差匪患重。 */
    fun roadRiskDelta(state: GameState, region: String): Int {
        val nation = nationOfRegion(state, region) ?: return 0
        return (nation.banditry - 40) / 3
    }

    /** 修士地位：政宗关系决定招揽/禁令/供奉。 */
    fun cultivatorStatus(state: GameState, region: String): String {
        val nation = nationOfRegion(state, region) ?: return "修士地位寻常"
        return when (nation.sectRelation) {
            "修士治国" -> "修士治国，灵根检测免费、招揽频繁，凡人赋税供奉修士"
            "供奉宗门" -> "朝廷供奉宗门国师，修士受礼遇，宗门弟子有特权"
            "傀儡朝廷" -> "宗门幕后操控朝廷，修士横行，官府形同虚设"
            "敌对灭道" -> "朝廷敌对修仙，禁道令行，修士须藏匿行踪"
            "互不干涉" -> "政宗互不干涉，修士自在，官府不问"
            else -> "政宗合作互市，修士与朝廷利益交换"
        }
    }

    fun summary(state: GameState): String {
        if (Diplomacy.horizonLevel(state) == 0) {
            return "你只知本朝乡里事，列国制度非凡人所能窥见。" +
                cultivatorStatus(state, state.location) + "。"
        }
        return nations(state).joinToString("；") { nation ->
            nation.displayName + "（" + nation.def.regime + "·" +
                nation.sectRelation + "·税" + nation.taxRate +
                "%·繁荣" + nation.prosperity + "·治安" + nation.security +
                "·匪患" + nation.banditry + "·开放" + nation.openness +
                "·" + nation.def.culture + "·" + nation.def.religion + "）"
        }
    }

    fun isNationCommand(input: String): Boolean =
        input.contains("列国") || input.contains("国家制度") ||
            input.contains("政宗") || SEEDS.any { input.contains(it.name) }

    fun command(state: GameState, input: String): ActionOutcome {
        val named = nations(state).firstOrNull {
            input.contains(it.displayName) || input.contains(it.def.name)
        }
        if (named != null) {
            return ActionOutcome(
                named.displayName + "：" + named.def.regime + "，" +
                    named.sectRelation + "。税率" + named.taxRate +
                    "%，繁荣" + named.prosperity + "，治安" +
                    named.security + "（匪患" + named.banditry +
                    "），对外开放" + named.openness + "。文化：" +
                    named.def.culture + "；宗教：" + named.def.religion +
                    "；辖地：" + named.def.regions + "。",
                0, true
            )
        }
        return ActionOutcome(summary(state), 0, true)
    }

    /**
     * 每日演化：繁荣/治安随战争饥荒外交经济漂移，政宗关系
     * 随实力消长转变（供奉→傀儡、合作→敌对等低频）。
     */
    fun settleDay(state: GameState): List<String> {
        ensure(state)
        val entries = mutableListOf<String>()
        val seed = state.year * 372 + state.month * 31 + state.day
        nations(state).forEachIndexed { index, nation ->
            var prosperity = nation.prosperity
            var security = nation.security
            var relation = nation.sectRelation
            if (seed % 30 == index % 30) {
                prosperity += when {
                    state.hazardWar >= 80 -> -2
                    state.hazardFamine >= 70 -> -2
                    nation.openness >= 70 -> 1
                    else -> 0
                }
                security += when {
                    state.hazardWar >= 80 -> -2
                    nation.prosperity >= 70 -> 1
                    nation.taxRate >= 18 -> -1
                    else -> 0
                }
            }
            // 政宗关系演化：国运衰则供奉滑向傀儡，强盛则收回。
            if (seed % 720 == index) {
                relation = when {
                    relation == "供奉宗门" &&
                        state.nationalFortune < 35 -> "傀儡朝廷"
                    relation == "傀儡朝廷" &&
                        state.nationalFortune > 70 -> "供奉宗门"
                    relation == "合作互市" &&
                        Diplomacy.score(state, "court", "qingyun") <= -40 ->
                        "敌对灭道"
                    relation == "敌对灭道" &&
                        Diplomacy.score(state, "court", "qingyun") >= 25 ->
                        "互不干涉"
                    else -> relation
                }
                if (relation != nation.sectRelation) {
                    entries.add("政宗演化：" + nation.displayName +
                        "与修仙势力关系由" + nation.sectRelation +
                        "转为" + relation + "。")
                }
            }
            saveNation(state, nation.copy(
                prosperity = prosperity, security = security,
                sectRelation = relation))
        }
        return entries
    }
}
