package com.wanshi.game

/**
 * P4.25 秘境。
 *
 * 设定原文（xinyanshuo 设定稿 §7，见 SETTINGS_ABSORBED）：
 * 秘境含废弃洞府/古战场/灵药谷/地火窟/妖兽巢/破碎小界。
 * 本切片落地：各秘境有入口地点、境界门槛、开启周期
 * （确定性周期开闭，非随机突发，开启前有异象征兆）、
 * 探索层数逐层深入、机缘与危险走隐患机制（深入推高
 * 密林/宗门大战隐患，危险确定性结算伤气血不堵死）、
 * 势力争夺（开启期各势力确定性争夺，玩家贡献改变
 * 归属与产出份额）、产出为物品表真实物品入行囊可
 * 入市出售且开启时坊市灵材库存增补（产出入市场）。
 * 进度按周期持久化，周期轮换自动重置层数。
 */
object SecretRealms {
    data class RealmDef(
        val id: String, val name: String, val entrance: String,
        val minRealm: Int, val periodDays: Int, val openDays: Int,
        val offset: Int, val layers: Int, val loot: List<String>,
        val hazard: String, val note: String
    )

    val REALMS = listOf(
        RealmDef("dongfu", "废弃洞府", "山林", 0, 60, 7, 5, 3,
            listOf("下品灵石", "聚气散", "低阶灵草"), "forest",
            "散修遗府，禁制残存"),
        RealmDef("lingyaogu", "灵药谷", "南疆药谷", 1, 90, 10, 20, 3,
            listOf("凝露花", "低阶灵草", "人参"), "forest",
            "灵药遍地，瘴气护谷"),
        RealmDef("guzhanchang", "古战场", "北境边塞", 1, 120, 10, 40, 4,
            listOf("钢锭", "妖兽骨", "符文剑"), "sectWar",
            "上古大战遗迹，煞气未散"),
        RealmDef("yaoshouchao", "妖兽巢", "山林", 2, 90, 7, 55, 4,
            listOf("妖丹", "妖兽骨", "灵兽血"), "forest",
            "大妖巢穴，深入者慎"),
        RealmDef("dihuoku", "地火窟", "修仙坊市", 2, 120, 10, 75, 4,
            listOf("中品灵石", "钢锭", "紫铜丹炉"), "sectWar",
            "地火喷涌，炼器圣地"),
        RealmDef("suijie", "破碎小界", "临江府", 3, 180, 14, 100, 5,
            listOf("上品灵石", "青锋灵剑", "养元丹"), "sectWar",
            "界壁破碎，机缘与杀劫并存")
    )

    /** 当前周期号与周期内天数（确定性）。 */
    fun cycleOf(state: GameState, realm: RealmDef): Long {
        val day = Relationships.absoluteDay(state) + realm.offset
        return day / realm.periodDays
    }

    fun dayInCycle(state: GameState, realm: RealmDef): Int {
        val day = Relationships.absoluteDay(state) + realm.offset
        return (day % realm.periodDays).toInt()
    }

    fun isOpen(state: GameState, realm: RealmDef): Boolean =
        dayInCycle(state, realm) < realm.openDays

    /** 开启前 7 天异象征兆（隐患机制式可观察预警）。 */
    fun omen(state: GameState, realm: RealmDef): Boolean {
        val d = dayInCycle(state, realm)
        return !isOpen(state, realm) && realm.periodDays - d <= 7
    }

    fun daysUntilOpen(state: GameState, realm: RealmDef): Int =
        if (isOpen(state, realm)) 0
        else realm.periodDays - dayInCycle(state, realm)

    // 进度编码：id~cycle~layer~contribution
    private fun progress(state: GameState, realm: RealmDef): IntArray {
        val cycle = cycleOf(state, realm)
        val entry = state.secretRealms.firstOrNull {
            it.startsWith(realm.id + "~")
        } ?: return intArrayOf(0, 0)
        val parts = entry.split("~")
        if (parts.size < 4 || parts[1].toLongOrNull() != cycle) {
            return intArrayOf(0, 0)
        }
        return intArrayOf(
            (parts[2].toIntOrNull() ?: 0).coerceIn(0, realm.layers),
            (parts[3].toIntOrNull() ?: 0).coerceAtLeast(0)
        )
    }

    private fun saveProgress(
        state: GameState, realm: RealmDef, layer: Int, contribution: Int
    ) {
        state.secretRealms.removeAll { it.startsWith(realm.id + "~") }
        state.secretRealms.add(
            realm.id + "~" + cycleOf(state, realm) + "~" + layer +
                "~" + contribution
        )
    }

    fun layerOf(state: GameState, realm: RealmDef): Int =
        progress(state, realm)[0]

    /**
     * 势力争夺：开启期各势力确定性争夺分，玩家所在势力
     * （宗门/五门派/自创）得玩家贡献加成。返回领先势力名。
     */
    fun leadingFaction(state: GameState, realm: RealmDef): String {
        val cycle = cycleOf(state, realm)
        val factions = listOf("青云宗", "散修联盟", "丹谷", "剑宗", "妖族")
        val mine = when {
            state.fiveSectId == "dangu" -> "丹谷"
            state.fiveSectId == "jianzong" -> "剑宗"
            state.sectId.isNotBlank() -> "青云宗"
            else -> ""
        }
        return factions.maxByOrNull { name ->
            val seed = (name.hashCode() + realm.id.hashCode() +
                cycle.toInt() * 17) % 50
            // 秘境贡献饱和(1647):争夺分用Long,脏档贡献MAX
            // 加基础分不回绕为负,正常排序逐值不变。
            var score = (((seed % 50) + 50) % 50).toLong()
            if (name == mine) score += progress(state, realm)[1].toLong()
            score
        } ?: "散修联盟"
    }

    fun isRealmCommand(input: String): Boolean =
        input.contains("秘境") || REALMS.any { input.contains(it.name) }

    fun summary(state: GameState): String =
        "秘境：" + REALMS.joinToString("；") { r ->
            r.name + when {
                isOpen(state, r) -> "开启中（第" + layerOf(state, r) +
                    "/" + r.layers + "层，" + leadingFaction(state, r) +
                    "占先）"
                omen(state, r) -> "异象频生，" + daysUntilOpen(state, r) +
                    "日后开启"
                else -> "封闭（" + daysUntilOpen(state, r) + "日后开启）"
            }
        } + "。用法「进入秘境废弃洞府」「探索秘境」"

    fun command(state: GameState, input: String): ActionOutcome {
        val realm = REALMS.firstOrNull { input.contains(it.name) }
            ?: REALMS.firstOrNull { isOpen(state, it) && layerOf(state, it) in 1 until it.layers }
            ?: REALMS.firstOrNull { isOpen(state, it) }
        if (input.contains("探索") || input.contains("进入") ||
            input.contains("深入")) {
            if (realm == null) {
                return ActionOutcome(
                    "当下无秘境开启。" + summary(state), 0, false)
            }
            return explore(state, realm)
        }
        return ActionOutcome(summary(state), 0, true)
    }

    fun explore(state: GameState, realm: RealmDef): ActionOutcome {
        if (!isOpen(state, realm)) {
            return ActionOutcome(
                realm.name + "界壁封闭，" + daysUntilOpen(state, realm) +
                    "日后开启" +
                    (if (omen(state, realm)) "（近日异象频生，征兆已现）"
                    else "") + "。强闯只会撞上禁制。",
                0, false)
        }
        if (state.location != realm.entrance) {
            return ActionOutcome(
                realm.name + "入口在" + realm.entrance +
                    "，你须亲往入口。", 0, false)
        }
        if (Cultivation.realmIndex(state) < realm.minRealm) {
            return ActionOutcome(
                realm.name + "禁制压制低阶修士，需" +
                    Lifespan.REALMS[realm.minRealm].label +
                    "境界方可入内。", 0, false)
        }
        val (layer, contribution) = progress(state, realm)
        if (layer >= realm.layers) {
            return ActionOutcome(
                "本周期" + realm.name + "你已探至最深处，机缘取尽，" +
                    "待下周期界壁重开。", 0, false)
        }
        val today = Relationships.absoluteDay(state)
        if (state.secretRealmDay == today) {
            return ActionOutcome(
                "今日已深入秘境，禁制反噬未消，明日再探。", 0, false)
        }
        if (state.stamina < 30) {
            return ActionOutcome("深入秘境耗神，体力不足（需30）。", 0, false)
        }
        state.secretRealmDay = today
        val nextLayer = layer + 1
        // 危险确定性结算：层数越深越险，境界/法宝压制。
        val danger = 20 + nextLayer * 12 -
            Cultivation.realmIndex(state) * 8 -
            maxOf(0, state.artifactTier) * 4
        val seed = state.name.hashCode() + today.toInt() * 41 +
            realm.id.hashCode() + nextLayer * 97
        val roll = ((seed % 100) + 100) % 100
        // 深入推高隐患（机缘争夺与妖兽躁动），非随机突发。
        when (realm.hazard) {
            "forest" -> state.hazardForest =
                (state.hazardForest + 3).coerceAtMost(100)
            else -> state.hazardSectWar =
                (state.hazardSectWar + 3).coerceAtMost(100)
        }
        // 秘境贡献饱和(1647):脏档贡献MAX再+10回绕为负,下读
        // coerceAtLeast(0)清零且层数/当日名额已耗、文本贡献+10
        // 与编码矛盾;饱和于MAX,正常值逐值不变,不设上限钳(无锚)。
        saveProgress(state, realm, nextLayer,
            if (contribution > Int.MAX_VALUE - 10) Int.MAX_VALUE
            else contribution + 10)
        val lootItem = realm.loot[(nextLayer - 1) % realm.loot.size]
        val deepBonus = nextLayer >= realm.layers
        // 秘境战利品饱和(1587):脏档战利品MAX再+1回绕为负,层数进度
        // 与当日名额已耗不可重领且文本得x1与行囊矛盾;两写点饱和于
        // MAX,正常值与负脏值逐值不变,不设库存上限钳(上限无锚)。
        fun addLoot(item: String) {
            val owned = state.inventory[item] ?: 0
            state.inventory[item] =
                if (owned == Int.MAX_VALUE) Int.MAX_VALUE else owned + 1
        }
        addLoot(lootItem)
        if (deepBonus) {
            val extra = realm.loot[nextLayer % realm.loot.size]
            addLoot(extra)
        }
        val hurt = if (roll < danger) {
            val dmg = 5 + nextLayer * 3
            state.health = (state.health - dmg).coerceAtLeast(0)
            "禁制/妖兽突袭，你气血-" + dmg + "，带伤取宝。"
        } else "你避开禁制，安然深入。"
        state.journal.add(0, "探" + realm.name + "第" + nextLayer +
            "层，得" + lootItem + "。")
        while (state.journal.size > 200) {
            state.journal.removeAt(state.journal.lastIndex)
        }
        return ActionOutcome(
            "你深入" + realm.name + "第" + nextLayer + "/" +
                realm.layers + "层（" + realm.note + "）。" + hurt +
                "得「" + lootItem + "」×1" +
                (if (deepBonus) "及深处机缘一份" else "") +
                "，可入市出售。" + leadingFaction(state, realm) +
                "势力争夺占先，你的探索为本方贡献+10。",
            360, true, -30)
    }

    /**
     * 每日结算：秘境开启当日入纪事，产出入市场——坊市
     * 灵材库存增补（散修带出秘境产出），价格走既有供需。
     */
    fun settleDay(state: GameState): List<String> {
        val entries = mutableListOf<String>()
        for (realm in REALMS) {
            if (dayInCycle(state, realm) == 0) {
                entries.add(realm.name + "界壁开启，各势力闻风而动，" +
                    "入口在" + realm.entrance + "，开启" +
                    realm.openDays + "日。")
                val key = "修仙坊市::" + realm.loot.first()
                // 1643 秘境入市整处:specialtyMarketStock经restoreMarket
                // 解码未钳,满额+3旧回绕为负(坊市库存变负、供需价塌)。
                // Long加后钳[0,MAX],负脏钳0;开启日/+3/文案不变。
                state.specialtyMarketStock[key] =
                    ((state.specialtyMarketStock[key] ?: 0)
                        .coerceAtLeast(0).toLong() + 3)
                        .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            }
        }
        return entries
    }
}
