package com.wanshi.game

import kotlin.random.Random

/**
 * P4.29 高自由度与因果后果（用户拍板边界）。
 *
 * 玩家可为善可作恶：杀人/劫掠/行窃/欺诈/私通等以抽象判定
 * 呈现；亲密内容用金庸式隐晦暗示——擦边、留白、点到为止，
 * 不写露骨细节，成人场所如青楼以听曲饮酒、红颜知己、淡出
 * 处理（文案规范见 docs/development/INTIMACY_STYLE.md）。
 *
 * 核心是因果记账，世界不会装作没看见：
 * - 受害者背景势力报复、官府通缉、仇人追杀、名声崩坏；
 * - 因果业力（state.karma）影响机缘与渡劫；
 * - 作恶被揭发上悬赏榜：官府/江湖/修仙/地下多方悬赏令，
 *   NPC 与联机玩家可接赏追杀（单机由赏金猎人结算）；
 * - 黑市：地下渠道价格高于明面，可销赃/买禁物/雇凶/买情报，
 *   有黑吃黑风险；
 * - 正道围剿 / 魔道招揽双向剧情：恶名高则正道围剿、
 *   魔道递橄榄枝；名声高则正道敬重、魔道忌惮。
 * 自由度高，但世界记账。
 */
object Consequences {

    data class CrimeDef(
        val id: String, val name: String, val notoriety: Int,
        val karma: Int, val reputationLoss: Int, val baseGain: Int
    )

    val CRIMES: List<CrimeDef> = listOf(
        CrimeDef("theft", "行窃", 8, -3, 5, 30),
        CrimeDef("fraud", "欺诈", 12, -5, 8, 80),
        CrimeDef("robbery", "劫掠", 25, -12, 18, 150),
        CrimeDef("murder", "杀人", 45, -30, 35, 0),
        CrimeDef("affair", "私通", 6, -4, 10, 0)
    )

    fun isCrimeCommand(input: String): Boolean =
        listOf("行窃", "偷窃", "欺诈", "行骗", "劫掠", "打劫", "杀人", "行凶", "私通")
            .any { input.contains(it) }

    fun isBlackMarketCommand(input: String): Boolean =
        listOf("黑市", "销赃", "买禁物", "雇凶", "买情报").any { input.contains(it) }

    fun isBrothelCommand(input: String): Boolean =
        listOf("青楼", "勾栏", "听曲", "红颜").any { input.contains(it) }

    fun crimeOf(input: String): CrimeDef = when {
        input.contains("杀人") || input.contains("行凶") -> CRIMES[3]
        input.contains("劫掠") || input.contains("打劫") -> CRIMES[2]
        input.contains("欺诈") || input.contains("行骗") -> CRIMES[1]
        input.contains("私通") -> CRIMES[4]
        else -> CRIMES[0]
    }

    /** 悬赏令记录：发布方|赏金|罪名|发布日。 */
    data class Bounty(val issuer: String, val amount: Int, val crime: String, val day: Long) {
        fun encode(): String = listOf(issuer, amount.toString(), crime, day.toString())
            .joinToString("|")
    }

    fun bounties(state: GameState): List<Bounty> = state.bountyOrders.mapNotNull {
        val p = it.split("|")
        if (p.size < 4) null else Bounty(
            p[0], p[1].toIntOrNull() ?: return@mapNotNull null, p[2],
            p[3].toLongOrNull() ?: 0
        )
    }

    fun totalBounty(state: GameState): Int = bounties(state).sumOf { it.amount }

    /**
     * 作恶结算（抽象判定）：收益、被揭发概率（治安/名声/境界）、
     * 揭发后多方悬赏与势力报复；未揭发也记因果业力。
     */
    fun commitCrime(state: GameState, input: String, seed: Int): ActionOutcome {
        val crime = crimeOf(input)
        val rng = Random(seed * 31L + crime.id.hashCode())
        val today = Relationships.absoluteDay(state)
        // 私通：金庸式留白——只写情意与后果，不写细节。
        if (crime.id == "affair") {
            state.karma += crime.karma
            val discovered = rng.nextDouble() < 0.35
            if (state.spouseName.isNotBlank() && discovered) {
                state.reputation = (state.reputation - crime.reputationLoss).coerceAtLeast(0)
                state.notoriety += crime.notoriety
                return ActionOutcome(
                    "月上柳梢，人约黄昏。只是世上没有不透风的墙——" +
                        "风言风语传到" + state.spouseName + "耳中，家中气氛降至冰点，" +
                        "你的名声也受了损。因果记账，来日方长。", 120, true
                )
            }
            return ActionOutcome(
                "月上柳梢，人约黄昏。有些情意，点到为止便好。" +
                    "你整了整衣衫回家，心里却记着这笔因果。", 120, true
            )
        }
        val gain = if (crime.baseGain > 0)
            rng.nextInt(crime.baseGain / 2, crime.baseGain + 1) else 0
        state.silver += gain
        state.karma += crime.karma
        // 抽象「杀人」无夺宝/自卫事实，按滥杀无辜积业障；
        // 有事实的致死点走 Karma.classify 分类后结算。
        val debtText = if (crime.id == "murder")
            Karma.settleLethal(state) else ""
        state.notoriety += crime.notoriety
        // 揭发概率：治安高、名声高（惹眼）更易暴露；境界高更难被抓现行。
        val exposeChance = (0.25 + state.townSecurity * 0.004 +
            state.reputation * 0.001 - Cultivation.realmIndex(state) * 0.05)
            .coerceIn(0.05, 0.85)
        val exposed = rng.nextDouble() < exposeChance
        val sb = StringBuilder()
        sb.append("你").append(crime.name).append("得手")
        if (gain > 0) sb.append("，得银").append(gain).append("两")
        sb.append("。")
        if (exposed) {
            state.reputation = (state.reputation - crime.reputationLoss).coerceAtLeast(0)
            // 多方悬赏：官府必发，江湖/修仙/地下按罪行追加。
            val issuers = mutableListOf("官府")
            if (crime.notoriety >= 12) issuers += "江湖"
            if (crime.notoriety >= 25) issuers += "修仙宗门"
            if (crime.notoriety >= 45) issuers += "地下势力"
            for (issuer in issuers) {
                val amount = crime.notoriety * 10 + rng.nextInt(0, 100)
                state.bountyOrders += Bounty(issuer, amount, crime.name, today).encode()
            }
            state.factionStanding["官府"] =
                ((state.factionStanding["官府"] ?: 0) - crime.notoriety).coerceAtLeast(-100)
            sb.append("事情败露！").append(issuers.joinToString("、"))
                .append("已发悬赏令，总赏金").append(totalBounty(state))
                .append("两，赏金猎人闻风而动。名声崩坏，因果业力加重。")
        } else {
            sb.append("暂时无人知晓。但天知地知，因果业力已记下这一笔——" +
                "机缘与渡劫时，自会清算。")
        }
        if (debtText.isNotEmpty()) sb.append(debtText)
        // 双向剧情：恶名高则魔道招揽、正道围剿预警。
        if (state.notoriety >= 80) {
            sb.append(" 魔道中人递来橄榄枝：何不入我道，共图大事？" +
                "与此同时，正道各派已在商议围剿之事。")
        }
        return ActionOutcome(sb.toString(), 90, true)
    }

    /**
     * 黑市：价格高于明面（销赃价高、禁物价贵），可销赃/买禁物/
     * 雇凶/买情报；有黑吃黑风险（确定性种子判定）。
     */
    fun blackMarket(state: GameState, input: String, seed: Int): ActionOutcome {
        val rng = Random(seed * 17L + 5)
        val today = Relationships.absoluteDay(state)
        if (state.blackMarketDay == today) {
            return ActionOutcome("黑市今日已散，地下渠道一日一市，明日再来。", 0, false)
        }
        state.blackMarketDay = today
        val doubleCross = rng.nextDouble() < 0.18
        if (doubleCross) {
            val loss = minOf(state.silver.coerceAtLeast(0), rng.nextInt(20, 120)).coerceAtLeast(0)
            state.silver -= loss
            state.health = (state.health - 8).coerceAtLeast(0)
            return ActionOutcome(
                "黑吃黑！交易刚成，对方翻脸动手，你拼死脱身，" +
                    "损失银" + loss + "两，气血-8。地下世界，从不讲规矩。", 60, false
            )
        }
        return when {
            input.contains("销赃") -> {
                // C6：不可交易物（上/极品灵石）不得经黑市销赃绕过
                // tradable 门禁——原写法取首件库存直卖 40-119 两，
                // 极品灵石会被贱卖销毁（非套利、是资产灭失绕过）。
                val loot = state.inventory.entries.firstOrNull {
                    it.value > 0 && ItemCatalog.find(it.key)?.tradable != false
                }
                    ?: return ActionOutcome("你身上没有可销的赃物。", 30, false)
                val price = 40 + rng.nextInt(0, 80) // 高于明面收购价
                state.inventory[loot.key] = loot.value - 1
                if ((state.inventory[loot.key] ?: 0) <= 0) state.inventory.remove(loot.key)
                state.silver += price
                // 1583:黑市销赃恶名入账饱和不回绕(合1579口径),
                // 脏档notoriety解码仅钳>=0近MAX旧+=3翻负,
                // 悬赏/围剿/招揽阈值判定全错位。改Long加钳
                // MAX,负值不钳0,得银/扣货/文案逐字不变。
                state.notoriety = (state.notoriety.toLong() + 3)
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                ActionOutcome("黑市销赃：" + loot.key + "卖得" + price +
                    "两（明面至多一半）。来路不问，风险自担。", 60, true)
            }
            input.contains("买禁物") -> {
                val price = 200
                if (state.silver < price) return ActionOutcome(
                    "禁物价高：需银" + price + "两，你只有" + state.silver + "两。", 30, false)
                state.silver -= price
                // 黑市禁物灵石饱和(1563):脏档下品灵石MAX再+2回绕为负,
                // 付银200却灵石反消失;饱和于MAX,正常值与负脏值逐值不变。
                val ownedStones = state.inventory["下品灵石"] ?: 0
                state.inventory["下品灵石"] =
                    if (ownedStones > Int.MAX_VALUE - 2) Int.MAX_VALUE
                    else ownedStones + 2
                state.notoriety += 5
                ActionOutcome("黑市买入禁物：下品灵石×2，花银" + price +
                    "两。官府查到，便是罪证。", 60, true)
            }
            input.contains("雇凶") -> {
                val price = 300
                if (state.silver < price) return ActionOutcome(
                    "雇凶需银" + price + "两，你只有" + state.silver + "两。", 30, false)
                state.silver -= price
                state.karma -= 15
                state.notoriety += 10
                val debtText = Karma.settleLethal(state, teammateDealtKillingBlow = true)
                ActionOutcome("你付了定金，地下杀手接单而去。借刀杀人，" +
                    "因果仍记在你头上——业力-15。" + debtText, 60, true)
            }
            else -> { // 买情报
                val price = 50
                if (state.silver < price) return ActionOutcome(
                    "情报需银" + price + "两，你只有" + state.silver + "两。", 30, false)
                state.silver -= price
                val tip = PopulationPool.records(state).firstOrNull()?.let {
                    it.kind + "「" + it.name + "」正在" + it.region + "活动"
                } ?: "近期天下大体相安，暗流在看不见处涌动"
                ActionOutcome("黑市情报：" + tip + "。花银" + price + "两。", 60, true)
            }
        }
    }

    /**
     * 青楼听曲（金庸式隐晦）：听曲饮酒、红颜知己、淡出处理。
     * 后果真实：花银、名声（有家室更甚）、心境与因果。
     */
    fun brothel(state: GameState, seed: Int): ActionOutcome {
        val cost = 30
        if (state.silver < cost) return ActionOutcome(
            "勾栏听曲也要银子：需" + cost + "两，你只有" + state.silver + "两。", 30, false)
        state.silver -= cost
        state.stamina = (state.stamina + 5).coerceAtMost(120)
        val married = state.spouseName.isNotBlank()
        if (married) {
            state.reputation = (state.reputation - 3).coerceAtLeast(0)
            state.karma -= 2
        }
        return ActionOutcome(
            "勾栏院里，丝竹声声。红颜知己抱琴而歌，一曲《阳关三叠》唱得满座动容。" +
                "酒过三巡，夜色渐深……后面的事，不必细说。" +
                "花银" + cost + "两，心境稍宽" +
                if (married) "，只是家中那位若知道了，怕又是一场风波。" else "。",
            120, true
        )
    }

    /**
     * 每日后果结算：赏金猎人追杀、正道围剿、仇人报复。
     * 确定性种子；悬赏越高越危险，境界越高越能反杀。
     */
    fun settleDay(state: GameState): List<String> {
        val today = Relationships.absoluteDay(state)
        if (state.bountyHunterDay == today) return emptyList()
        state.bountyHunterDay = today
        val messages = mutableListOf<String>()
        val bounty = totalBounty(state)
        if (bounty <= 0) return messages
        val rng = Random(today * 131L + bounty)
        val huntChance = (bounty / 5000.0).coerceIn(0.02, 0.35)
        if (rng.nextDouble() < huntChance) {
            val power = Cultivation.realmIndex(state) * 30 + state.martialPower / 2
            if (power >= 60 || rng.nextDouble() < 0.4) {
                messages += "赏金猎人夜袭，你仗着修为将其击退。悬赏榜上，你的名字又添了一笔血债。"
                // 1595:赏金猎人击退恶名入账饱和不回绕(合1591口径),
                // 脏档notoriety解码仅钳>=0近MAX旧+=5翻负,
                // 悬赏/围剿/招揽阈值判定全错位。改Long加钳
                // MAX,负值不钳0,文案/概率/分支逐字不变。
                state.notoriety = (state.notoriety.toLong() + 5)
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            } else {
                val loss = minOf(state.silver.coerceAtLeast(0), bounty / 4).coerceAtLeast(0)
                state.silver -= loss
                state.health = (state.health - 15).coerceAtLeast(0)
                messages += "赏金猎人追杀而至，你负伤突围，损失银" + loss +
                    "两，气血-15。悬赏未消，追杀不止。"
            }
        }
        if (state.notoriety >= 120 && rng.nextDouble() < 0.1) {
            messages += "正道各派发出围剿令：魔头人人得而诛之。魔道那边，却把你的名号供上了香案。"
        }
        return messages
    }

    /** 因果业力对机缘/渡劫的影响说明（数值在各系统结算时引用 karma）。 */
    fun karmaLabel(state: GameState): String = when {
        state.karma >= 50 -> "功德深厚，机缘亲近，渡劫有护"
        state.karma >= 10 -> "与人为善，福报渐积"
        state.karma > -10 -> "因果平平"
        state.karma > -50 -> "业力缠身，机缘疏远"
        else -> "罪孽深重，天劫必至，机缘断绝"
    }

    fun summary(state: GameState): String =
        "名声 " + state.reputation + " · 恶名 " + state.notoriety +
            " · 悬赏 " + totalBounty(state) + "两（" + bounties(state).size +
            "道悬赏令）· 因果：" + karmaLabel(state) +
            " · 业障 " + state.karmicDebt + "/" + Karma.CAP
}
