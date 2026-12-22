package com.wanshi.game

import kotlin.random.Random

/**
 * P4.27 开局池子系统（用户补充）：身份池、天赋池、成就、
 * 继承点、开局物资包、广告盈利预留接口。
 *
 * 规则（不卖数值）：
 * - 身份池：可随机抽取（按稀有度权重），也可花继承点指定
 *   选择；无继承点就随机开局，靠自己发力。稀有身份只是
 *   起点接触面不同，后期汇通，不卖战力。
 * - 天赋池：开局抽天赋，正负搭配，抽到什么是什么；
 *   额外抽取次数可由广告/继承点获得。
 * - 成就跨世保留，解锁给继承点；上一世境界/寿终/成就
 *   折算继承点，下一世兑换身份/天赋抽取/物资包。
 * - 广告：只预留接口与占位（单机模拟），真实 SDK 后接；
 *   奖励仅抽取次数/继承点/物资，不卖数值。
 */
object StartPools {

    enum class Rarity(val label: String, val weight: Int, val colorArgb: Long, val chooseCost: Int) {
        COMMON("普通", 50, 0xFF9AA79D, 0),
        RARE("稀有", 30, 0xFF6FA8DC, 30),
        EPIC("史诗", 14, 0xFFC9A8FF, 80),
        LEGEND("传说", 5, 0xFFF0D080, 180),
        PRISMATIC("棱彩", 1, 0xFFFF9AD5, 400)
    }

    /** 身份池条目：出身名 -> 稀有度。 */
    val IDENTITY_RARITY: Map<String, Rarity> = mapOf(
        "农户人家" to Rarity.COMMON,
        "猎户之家" to Rarity.COMMON,
        "读书人家" to Rarity.RARE,
        "行商之家" to Rarity.RARE,
        "落魄修士旁支" to Rarity.EPIC,
        "江湖门派子弟" to Rarity.EPIC,
        "商贾世家" to Rarity.LEGEND,
        "官宦之家" to Rarity.LEGEND,
        "宗门弟子" to Rarity.PRISMATIC,
        "王府子弟" to Rarity.LEGEND,
        "皇室宗亲" to Rarity.PRISMATIC
    )

    fun rarityOf(origin: String): Rarity = IDENTITY_RARITY[origin] ?: Rarity.COMMON

    /** 指定选择身份的继承点价（普通免费）。 */
    fun chooseCost(origin: String): Int = rarityOf(origin).chooseCost

    /** 身份池随机抽取：按稀有度权重，确定性种子可测。 */
    fun drawIdentity(seed: Long): String {
        val entries = Origins.ALL.map { it.name to rarityOf(it.name).weight }
        return weightedPick(entries, seed)
    }

    private fun weightedPick(entries: List<Pair<String, Int>>, seed: Long): String {
        val total = entries.sumOf { it.second }
        var roll = Random(seed).nextInt(total)
        for ((name, weight) in entries) {
            if (roll < weight) return name
            roll -= weight
        }
        return entries.last().first
    }

    // ---- 天赋池 ----

    data class TalentDef(
        val id: String, val name: String, val rarity: Rarity,
        val positive: Boolean, val description: String
    )

    val TALENTS: List<TalentDef> = listOf(
        TalentDef("memory", "过目不忘", Rarity.EPIC, true, "识字+15，读书事半功倍"),
        TalentDef("strength", "天生神力", Rarity.RARE, true, "体魄+20，气血+10"),
        TalentDef("herbal", "药理通达", Rarity.RARE, true, "药学+8"),
        TalentDef("merchant", "经商天才", Rarity.RARE, true, "买卖熟练+20，银钱+30"),
        TalentDef("swordheart", "剑心通明", Rarity.EPIC, true, "武道内力+25"),
        TalentDef("spiritual", "灵气亲和", Rarity.EPIC, true, "修为+15，离仙缘更近"),
        TalentDef("lucky", "福星高照", Rarity.LEGEND, true, "因果+10，机缘更易找上门"),
        TalentDef("diligent", "勤能补拙", Rarity.COMMON, true, "各项熟练+5"),
        TalentDef("eloquent", "能言善道", Rarity.COMMON, true, "识字+5，交涉占便宜"),
        TalentDef("nightowl", "夜猫子", Rarity.COMMON, true, "体力+10"),
        TalentDef("prismatic_root", "太初道根", Rarity.PRISMATIC, true, "修为+40，灵根天赋绝顶"),
        TalentDef("sickly", "体弱多病", Rarity.COMMON, false, "气血-20"),
        TalentDef("illiterate", "目不识丁", Rarity.COMMON, false, "识字-8"),
        TalentDef("spendthrift", "破财命", Rarity.RARE, false, "开局银钱减半"),
        TalentDef("enemies", "仇家遍地", Rarity.RARE, false, "各势力初始态度-10"),
        TalentDef("pillbody", "丹毒体质", Rarity.EPIC, false, "服丹丹毒更重"),
        TalentDef("shortlife", "短命相", Rarity.EPIC, false, "气血-10，寿元堪忧")
    )

    fun talentOf(id: String): TalentDef? = TALENTS.firstOrNull { it.id == id }

    /** 天赋池抽取 [count] 个不重复天赋，正负搭配自然出现。 */
    fun drawTalents(seed: Long, count: Int = 3): List<TalentDef> {
        val pool = TALENTS.toMutableList()
        val out = mutableListOf<TalentDef>()
        var s = seed
        while (out.size < count.coerceAtMost(pool.size)) {
            val pick = weightedPick(pool.map { it.id to it.rarity.weight }, s)
            val def = pool.first { it.id == pick }
            out += def
            pool.remove(def)
            s = s * 31 + 7
        }
        return out
    }

    /** 天赋落到新状态（真实数值/状态，不是只改文案）。 */
    fun applyTalents(state: GameState, talentIds: List<String>) {
        state.talents.clear()
        state.talents.addAll(talentIds)
        for (id in talentIds) {
            when (id) {
                "memory" -> { state.literacy += 15; addSkill(state, Skills.STUDY, 15) }
                "strength" -> { state.bodyPower += 20; state.health += 10 }
                "herbal" -> state.herbalism += 8
                "merchant" -> { addSkill(state, Skills.TRADE, 20); state.silver += 30 }
                "swordheart" -> state.martialPower += 25
                "spiritual" -> state.cultivation += 15
                "lucky" -> state.karma += 10
                "diligent" -> listOf(Skills.STUDY, Skills.TRADE, Skills.GATHER, Skills.CRAFT)
                    .forEach { addSkill(state, it, 5) }
                "eloquent" -> state.literacy += 5
                "nightowl" -> state.stamina += 10
                "prismatic_root" -> state.cultivation += 40
                "sickly" -> state.health -= 20
                "illiterate" -> state.literacy -= 8
                "spendthrift" -> state.silver /= 2
                "enemies" -> state.factionStanding.keys.toList().forEach {
                    state.factionStanding[it] = (state.factionStanding[it] ?: 0) - 10
                }
                "pillbody" -> state.pillToxicity += 20
                "shortlife" -> state.health -= 10
            }
        }
        state.health = state.health.coerceIn(10, 120)
        state.stamina = state.stamina.coerceIn(10, 120)
        state.literacy = state.literacy.coerceAtLeast(0)
        state.silver = state.silver.coerceAtLeast(0)
    }

    private fun addSkill(state: GameState, skill: String, points: Int) {
        state.skills[skill] = (state.skills[skill] ?: 0) + points
    }

    // ---- 成就（跨世） ----

    data class AchievementDef(
        val id: String, val name: String, val description: String,
        val points: Int, val check: (GameState) -> Boolean
    )

    val ACHIEVEMENTS: List<AchievementDef> = listOf(
        AchievementDef("first_steps", "初入人间", "开始第一世人生", 10) { it.lifeNumber >= 1 },
        AchievementDef("qi", "炼气入门", "境界达到炼气", 30) { Cultivation.realmIndex(it) >= 1 },
        AchievementDef("foundation", "筑基有成", "境界达到筑基", 80) { Cultivation.realmIndex(it) >= 2 },
        AchievementDef("core", "结丹真人", "境界达到结丹", 200) { Cultivation.realmIndex(it) >= 3 },
        AchievementDef("scholar", "秀才功名", "科举中秀才", 50) { it.examRank >= 2 },
        AchievementDef("juren", "举人老爷", "科举中举人", 120) { it.examRank >= 3 },
        AchievementDef("sect", "宗门弟子", "拜入修仙宗门", 50) { it.sectId.isNotBlank() },
        AchievementDef("jianghu", "江湖中人", "拜入武林门派", 40) { it.martialSectId.isNotBlank() },
        AchievementDef("guild", "商会成员", "加入商会", 40) { it.guildMember },
        AchievementDef("rich", "腰缠千金", "银钱达到1000两", 60) { it.silver >= 1000 },
        AchievementDef("fighter", "百战之身", "战斗获胜10场", 60) { it.combatWins >= 10 },
        AchievementDef("century", "百岁老人", "活到100岁", 100) { it.age >= 100 },
        AchievementDef("family", "子孙满堂", "育有2个以上子女", 80) { it.children.size >= 2 },
        AchievementDef("founder", "开宗立派", "创立自己的势力", 150) { it.playerFactionId.isNotBlank() },
        AchievementDef("territory", "一方之主", "拥有自己的领地", 120) { it.territories.isNotEmpty() },
        AchievementDef("second_life", "轮回再世", "进入第二世", 50) { it.lifeNumber >= 2 },
        AchievementDef("emperor", "登基称帝", "以任意路径称帝", 500) { it.courtRank >= 8 },
        AchievementDef("rebel_founder", "布衣开国", "起义建国称帝", 600) {
            it.courtRank >= 8 && it.powerPath == "起义" },
        AchievementDef("female_emperor", "一代女帝", "垂帘听政后称帝", 600) {
            it.courtRank >= 8 && it.powerPath == "垂帘" },
        AchievementDef("regent", "权倾朝野", "摄政或垂帘听政掌权", 300) { it.courtRank >= 7 },
        AchievementDef("sect_master", "一门之主", "成为宗门掌门", 300) { it.sectRank >= 4 },
        AchievementDef("alliance_leader", "仙盟盟主", "号令天下群宗", 500) { it.sectRank >= 5 },
        AchievementDef("inventor", "格物致知", "任意研究达到Lv3", 200) {
            it.researchLevels.values.any { v -> v >= 3 } }
    )

    /** 检查并解锁成就，返回新解锁的；继承点即时入账。 */
    fun checkAchievements(state: GameState): List<AchievementDef> {
        val newly = ACHIEVEMENTS.filter {
            it.id !in state.achievements && it.check(state)
        }
        newly.forEach {
            state.achievements += it.id
            // 成就继承点饱和(1635):脏档继承点近MAX解锁成就裸加回绕为负,
            // 成就已记而继承点消失、兑换/指定身份门被负值堵死;饱和于MAX,
            // 正常值逐值不变,不设继承点上限钳。
            state.inheritancePoints =
                if (state.inheritancePoints > Int.MAX_VALUE - it.points)
                    Int.MAX_VALUE
                else state.inheritancePoints + it.points
        }
        return newly
    }

    /**
     * 上一世结算继承点：境界、寿终年龄、功名/势力地位折算。
     * 成就点已在解锁时入账，这里只算人生本身。
     */
    fun lifeEndPoints(previous: GameState): Int {
        var points = 10 // 活过一世，基础点
        points += Cultivation.realmIndex(previous) * 40
        points += (previous.age / 10) * 5 // 寿终越长，积累越多
        if (previous.age >= 80) points += 30 // 寿终正寝
        points += previous.examRank * 20
        if (previous.sectId.isNotBlank()) points += 20
        if (previous.playerFactionId.isNotBlank()) points += 50
        if (previous.territories.isNotEmpty()) points += 40
        return points
    }

    /** 跨世携带：继承点（旧余额+本世结算）与成就带入下一世。 */
    fun carryToNextLife(previous: GameState, fresh: GameState): Int {
        checkAchievements(previous)
        val gained = lifeEndPoints(previous)
        // 跨世继承点饱和(1639):脏档旧余额近MAX加本世结算裸加回绕为负,
        // 新世继承点消失、兑换/指定身份门被负值堵死;饱和于MAX,
        // 正常值逐值不变,不设继承点上限钳。
        fresh.inheritancePoints =
            if (gained > 0 && previous.inheritancePoints > Int.MAX_VALUE - gained)
                Int.MAX_VALUE
            else previous.inheritancePoints + gained
        fresh.achievements.clear()
        fresh.achievements.addAll(previous.achievements)
        fresh.adDrawCredits = previous.adDrawCredits
        return gained
    }

    // ---- 开局物资包 ----

    data class SupplyPack(
        val id: String, val name: String, val cost: Int,
        val silver: Int, val items: Map<String, Int>, val description: String
    )

    val SUPPLY_PACKS: List<SupplyPack> = listOf(
        SupplyPack("food", "干粮包", 20, 0, mapOf("粗粮饼" to 10), "十块粗粮饼，开局不挨饿"),
        SupplyPack("silver", "盘缠包", 50, 100, emptyMap(), "一百两盘缠，行走江湖有底气"),
        SupplyPack("herb", "药材包", 60, 0, mapOf("止血散" to 3), "三包止血散，伤病有备"),
        SupplyPack("spirit", "灵石包", 120, 0, mapOf("下品灵石" to 3), "三枚下品灵石，修行起步"),
        SupplyPack("book", "书箱包", 80, 0, mapOf("启蒙读本" to 1), "一箱书，读书人起步")
    )

    /** 兑换物资包：先校验继承点，后扣除入账，资产守恒。 */
    fun redeemPack(state: GameState, packId: String): String {
        val pack = SUPPLY_PACKS.firstOrNull { it.id == packId }
            ?: return "没有这个物资包。"
        if (state.inheritancePoints < pack.cost) {
            return "继承点不足：需 " + pack.cost + "，现有 " + state.inheritancePoints +
                "。成就与上一世积累可得继承点。"
        }
        state.inheritancePoints -= pack.cost
        state.silver += pack.silver
        pack.items.forEach { (item, count) -> addSupply(state, item, count) }
        return "已兑换「" + pack.name + "」：" + pack.description +
            "（继承点剩 " + state.inheritancePoints + "）"
    }

    // 开局物资饱和(1591):脏档物资MAX再增量回绕为负,继承点与广告
    // 当日名额已耗不可退且文本已兑换/干粮包与行囊矛盾;两写点饱和于
    // MAX,正常值与负脏值逐值不变,不设库存上限钳(上限无锚)。
    private fun addSupply(state: GameState, item: String, count: Int) {
        val owned = state.inventory[item] ?: 0
        state.inventory[item] =
            if (owned > Int.MAX_VALUE - count) Int.MAX_VALUE else owned + count
    }

    /** 花继承点指定身份；不足返回 false 不扣点。 */
    fun payChooseIdentity(state: GameState, origin: String): Boolean {
        val cost = chooseCost(origin)
        if (state.inheritancePoints < cost) return false
        state.inheritancePoints -= cost
        return true
    }

    // ---- 广告盈利预留接口（不卖数值） ----

    enum class AdReward(val label: String) {
        DRAW_CREDIT("抽取次数+1"),
        INHERITANCE_POINTS("继承点+20"),
        SUPPLY("干粮包")
    }

    /**
     * 激励广告提供方接口：真实 SDK 后接实现此接口；
     * 当前单机模拟实现直接回调成功。奖励仅抽取/点数/物资。
     */
    interface AdProvider {
        fun showRewarded(reward: AdReward, onResult: (Boolean) -> Unit)
    }

    object SimulatedAdProvider : AdProvider {
        override fun showRewarded(reward: AdReward, onResult: (Boolean) -> Unit) {
            onResult(true) // 单机模拟：真实广告 SDK 接入后替换
        }
    }

    const val AD_DAILY_LIMIT = 5

    /** 广告奖励入账：每日限额，先校验后结算。 */
    fun grantAdReward(state: GameState, reward: AdReward, today: Long): String {
        if (state.adRewardDay != today) {
            state.adRewardDay = today
            state.adRewardCount = 0
        }
        if (state.adRewardCount >= AD_DAILY_LIMIT) {
            return "今日广告奖励已达上限（" + AD_DAILY_LIMIT + "次），明日再来。"
        }
        state.adRewardCount += 1
        return when (reward) {
            AdReward.DRAW_CREDIT -> {
                // 广告抽取次数饱和(1631):脏档抽取次数MAX再加1回绕为负,
                // 广告名额已耗且抽取次数+1文本与现有负数矛盾、跨世携带
                // 负次数;饱和于MAX,正常值逐值不变,不设次数上限钳。
                if (state.adDrawCredits < Int.MAX_VALUE) state.adDrawCredits += 1
                "广告奖励：抽取次数+1（现有 " + state.adDrawCredits + " 次）"
            }
            AdReward.INHERITANCE_POINTS -> {
                // 广告继承点饱和(1627):脏档继承点MAX再加20回绕为负,
                // 广告名额已耗且继承点+20文本与现有负数矛盾、兑换与
                // 选身份门恒拒;饱和于MAX,正常值逐值不变,不设上限钳。
                state.inheritancePoints =
                    if (state.inheritancePoints > Int.MAX_VALUE - 20) Int.MAX_VALUE
                    else state.inheritancePoints + 20
                "广告奖励：继承点+20（现有 " + state.inheritancePoints + "）"
            }
            AdReward.SUPPLY -> {
                addSupply(state, "粗粮饼", 5)
                "广告奖励：干粮包（粗粮饼×5）"
            }
        }
    }

    fun summary(state: GameState): String =
        "继承点 " + state.inheritancePoints + " · 成就 " + state.achievements.size +
            "/" + ACHIEVEMENTS.size + " · 天赋 " +
            (state.talents.mapNotNull { talentOf(it)?.name }.joinToString("、")
                .ifBlank { "无" }) +
            " · 抽取次数 " + state.adDrawCredits
}
