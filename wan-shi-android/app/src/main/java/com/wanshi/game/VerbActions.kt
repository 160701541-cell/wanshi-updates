package com.wanshi.game

import kotlin.random.Random

/**
 * 《万世》batch6 · 自由输入六动词真结算子系统（纯 Kotlin，无 Android 依赖）。
 *
 * 下毒 / 告状 / 写信 / 传谣 / 救火 / 赌博：此前 TextIntent 标 UNAVAILABLE
 * （全引擎触发表无此词），本文件给真指令 + 真落账，WorldEngine.perform
 * 在 Consequences 犯罪路由之前分发到 [command]（防「下毒」被抽象作恶
 * 触发表借名拦截、具名目标生死不落账）。
 *
 * 状态落账口径（不新增 GameState 字段，避构造器槽位上限，见
 * WorldEngine 类体字段注释）：
 * - 只写 GameState 既有字段：silver / health / reputation / notoriety /
 *   karma / karmicDebt / bountyOrders / townSecurity / injuryLevel /
 *   inventory / journal / people(PersonState.mood/fatigue/affinity/
 *   wealth/lastMemory) / eventCooldowns / karmaLedger。
 * - 子系统自有账本编码进既有持久字段（restoreFrom 均已拷贝、随存档走）：
 *   · karmaLedger 条目前缀 "verb6|"：待送达书信、待扩散流言。
 *     存档键说明：无新存档键；读档后条目原样保留，[settlePending]
 *     按绝对天推进。旧档无 verb6 条目即空账，向后兼容。
 *   · eventCooldowns 键前缀 "verb6:"：同目标冷却、赌博累计次数（成瘾隐患）。
 * - PersonState 无 health 字段：中毒落 fatigue/mood，不虚构目标血条；
 *   目标生死仍走战斗/寿元系统，本文件不直接杀人。
 *
 * 确定性：所有概率结算用 Random(seed xor 动词盐 xor 绝对天 xor 目标名哈希)，
 * 同 seed+同日+同目标必同结果（可复现、可回归）；perform 默认 seed 为
 * day*31+hour，同日同时辰重打同一指令结果不变，防刷。
 *
 * success 语义与引擎一致：true=动作已执行并落账（赌输/救火失败也算
 * 执行）；false=门禁拒绝（缺物/缺银/地点不对/对象不在场），不落账、
 * 不耗时（minutesSpent=0），文案明示缺什么。
 */
object VerbActions {

    private val TRIGGERS = listOf(
        "下毒", "投毒", "下药",
        "告状", "状告", "报官", "申冤", "喊冤",
        "写信", "寄信", "传书", "捎信",
        "传谣", "造谣", "散布谣言", "传假消息", "放出风声",
        "救火", "灭火",
        "赌博", "赌钱", "押注",
    )

    fun isVerbCommand(input: String): Boolean {
        val s = input.trim()
        return TRIGGERS.any { s.startsWith(it) }
    }

    /** 本子系统内部绝对天（仅账本自洽，不与 Relationships.absoluteDay 混用）。 */
    fun absDay(state: GameState): Long =
        state.year.toLong() * 360 + (state.month - 1).toLong() * 30 + state.day

    private fun rng(state: GameState, seed: Int, salt: Int, key: String): Random =
        Random(seed xor salt xor absDay(state).toInt() xor key.hashCode())

    private fun journal(state: GameState, text: String) {
        state.journal.add(0, text)
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }

    private fun targetOf(state: GameState, input: String): PersonState? =
        state.people.filter { input.contains(it.name) }.maxByOrNull { it.name.length }

    private fun clampAffinity(p: PersonState) {
        p.affinity = p.affinity.coerceIn(-100, 100)
        p.mood = p.mood.coerceIn(0, 100)
        p.fatigue = p.fatigue.coerceIn(0, 100)
        if (p.wealth < 0) p.wealth = 0
    }

    fun command(state: GameState, raw: String, seed: Int): ActionOutcome {
        val input = raw.trim()
        // 先结算到期的书信回信/流言扩散，再执行本指令（回信不靠玩家记得查）。
        val pending = settlePending(state, seed)
        val outcome = when {
            input.startsWith("下毒") || input.startsWith("投毒") || input.startsWith("下药") ->
                poison(state, input, seed)
            input.startsWith("告状") || input.startsWith("状告") || input.startsWith("报官") ||
                input.startsWith("申冤") || input.startsWith("喊冤") ->
                sue(state, input, seed)
            input.startsWith("写信") || input.startsWith("寄信") ||
                input.startsWith("传书") || input.startsWith("捎信") ->
                writeLetter(state, input, seed)
            input.startsWith("传谣") || input.startsWith("造谣") ||
                input.startsWith("散布谣言") || input.startsWith("传假消息") ||
                input.startsWith("放出风声") ->
                rumor(state, input, seed)
            input.startsWith("救火") || input.startsWith("灭火") ->
                fireRescue(state, input, seed)
            input.startsWith("赌博") || input.startsWith("赌钱") || input.startsWith("押注") ->
                gamble(state, input, seed)
            else -> ActionOutcome("这件事暂无可执行的法子。", 0, false)
        }
        return if (pending.isEmpty()) outcome
        else outcome.copy(message = pending.joinToString("\n") + "\n" + outcome.message)
    }

    // ---------------- 下毒 ----------------
    // 真指令：下毒{target}。须行囊有「毒药」且目标在场（下进其饮食）；
    // 成效看药理 herbalism；揭发风险与隐秘（悄悄/偷偷）相关；
    // 落账：毒药-1、目标 fatigue/mood、karmicDebt+8、karma-5；
    // 被揭发另加 notoriety/reputation/bountyOrders/townSecurity/affinity。
    private fun poison(state: GameState, input: String, seed: Int): ActionOutcome {
        val target = targetOf(state, input)
            ?: return ActionOutcome("下毒须指明对象，如「下毒张三」。未执行、未落账。", 0, false)
        if (target.location != state.location) return ActionOutcome(
            target.name + "不在你所在之处（其在" + target.location + "），够不着其饮食。未执行。", 0, false)
        val poisonCount = state.inventory["毒药"] ?: 0
        if (poisonCount <= 0) return ActionOutcome(
            "行囊中没有毒药，无从下手。先去弄到毒药再说。未执行、未落账。", 0, false)
        // 同目标同日只下一次，防连刷毒杀。
        val cdKey = "verb6:poison:" + target.name
        if (state.eventCooldowns[cdKey] == absDay(state)) return ActionOutcome(
            "今日已对" + target.name + "下过手，再动手必露马脚。未执行。", 0, false)
        state.eventCooldowns[cdKey] = absDay(state)
        state.inventory["毒药"] = poisonCount - 1
        state.karmicDebt = (state.karmicDebt + 8).coerceIn(0, 100)
        state.karma -= 5
        val stealth = listOf("悄悄", "偷偷", "暗中").any { input.contains(it) }
        val r = rng(state, seed, 0x504F49, target.name)
        val effectiveChance = (45 + state.herbalism).coerceIn(10, 80)
        val effective = r.nextInt(100) < effectiveChance
        val detectChance = (if (effective) 30 else 45) - (if (stealth) 15 else 0)
        val detected = r.nextInt(100) < detectChance.coerceIn(5, 90)
        val sb = StringBuilder()
        if (effective) {
            target.fatigue += 40
            target.mood -= 30
            target.lastMemory = "近日饮食后腹痛乏力，疑心有人做手脚"
            sb.append("你将毒药下进").append(target.name)
                .append("的饮食。不久其面色发青、乏力腹痛，药性发作了（其疲劳+40、心绪-30）。")
        } else {
            target.mood -= 10
            sb.append(target.name)
                .append("尝出饮食异味，只抿一口便搁下，毒药白费了（毒药-1）。")
        }
        sb.append("此乃伤人性命的勾当，因果业障+8、功德-5。")
        if (detected) {
            state.notoriety += 10
            state.reputation = (state.reputation - 8).coerceIn(0, 100)
            state.townSecurity = (state.townSecurity - 3).coerceIn(0, 100)
            target.affinity -= 40
            target.lastMemory = "认定是你下毒害他"
            val order = "下毒嫌疑|" + target.name + "|" + absDay(state)
            if (order !in state.bountyOrders) state.bountyOrders.add(order)
            sb.append("\n事发了：有人瞧见你动手脚，").append(target.name)
                .append("认定是你所为。恶名+10、名声-8、治安-3，官府已记下下毒嫌疑（悬赏令+1），")
                .append(target.name).append("与你交恶（亲近-40）。")
        } else {
            sb.append("\n一时无人察觉是你所为，但业障已记在账上。")
        }
        clampAffinity(target)
        journal(state, sb.toString())
        return ActionOutcome(sb.toString(), 45, true, -5)
    }

    // ---------------- 告状 ----------------
    // 真指令：告状{target}。须在有里正/衙门之地（柳溪镇/青河县/临江府），
    // 耗讼费银2；凭据=查过此人（investigationLog 含其名）+学识+名声，
    // 无凭据官府不受理（只耗讼费与时辰，目标听闻亲近-5）；
    // 受理后判赔：目标家财一成（上限50两）转归玩家，目标亲近-30、名声+2。
    private val COURT_PLACES = setOf("柳溪镇", "青河县", "临江府")
    private fun sue(state: GameState, input: String, seed: Int): ActionOutcome {
        val target = targetOf(state, input)
            ?: return ActionOutcome("告状须指明被告，如「告状张三」。未执行、未落账。", 0, false)
        if (state.location !in COURT_PLACES) return ActionOutcome(
            "此处无里正衙门受理词讼。去柳溪镇寻里正，或去青河县、临江府击鼓。未执行。", 0, false)
        if (state.silver < 2) return ActionOutcome(
            "告状须备纸笔讼费2两，你银两不足。未执行、未落账。", 0, false)
        val cdKey = "verb6:sue:" + target.name
        if (state.eventCooldowns[cdKey] == absDay(state)) return ActionOutcome(
            "今日已就" + target.name + "递过状子，衙门不会一日两审。未执行。", 0, false)
        state.eventCooldowns[cdKey] = absDay(state)
        state.silver -= 2
        val evidence = state.investigationLog.keys.count { it.contains(target.name) } * 20 +
            state.literacy / 2 + state.reputation / 5
        val r = rng(state, seed, 0x535545, target.name)
        val acceptChance = (15 + evidence).coerceIn(5, 90)
        val accepted = evidence >= 10 && r.nextInt(100) < acceptChance
        val sb = StringBuilder()
        if (!accepted) {
            target.affinity -= 5
            clampAffinity(target)
            sb.append("你递上状子告").append(target.name)
                .append(if (evidence < 10) "，却拿不出像样的凭据（先查清其行迹再来），官府不予受理。"
                        else "，官府看了凭据仍觉不足，未予受理。")
                .append("讼费2两已耗，").append(target.name).append("听闻此事，心里记了一笔（亲近-5）。")
            journal(state, sb.toString())
            return ActionOutcome(sb.toString(), 90, true, -6)
        }
        val compensation = minOf(target.wealth / 10, 50)
        target.wealth -= compensation
        state.silver += compensation
        target.affinity -= 30
        target.mood -= 15
        state.reputation = (state.reputation + 2).coerceIn(0, 100)
        clampAffinity(target)
        sb.append("官府受理了你告").append(target.name).append("的状子，凭据确凿，判其赔付你")
            .append(compensation).append("两（讼费2两已扣，净得")
            .append(compensation - 2).append("两）。你的名声+2，")
            .append(target.name).append("赔了银子又丢脸面，与你结怨（亲近-30）。")
        journal(state, sb.toString())
        return ActionOutcome(sb.toString(), 120, true, -8)
    }

    // ---------------- 写信 ----------------
    // 真指令：写信给{target}。耗宣纸1（无纸则银2购纸墨），邮程按收信人
    // 所在地远近计天；学识<5 须请人代笔另耗银3。书信入 verb6 账本，
    // settlePending 到期送达、再过邮程回信落 affinity（+6，异地+8）。
    private val POST_DAYS = mapOf(
        "柳溪镇" to 1, "集市" to 1, "镇外田地" to 1, "溪边" to 1,
        "山林" to 2, "医馆" to 1, "作坊" to 1, "书斋" to 1, "静室" to 1,
        "住处" to 1, "青河县" to 2, "临江府" to 4, "北境边塞" to 7,
        "南疆药谷" to 6, "东海渔港" to 5, "修仙坊市" to 5,
    )
    private fun writeLetter(state: GameState, input: String, seed: Int): ActionOutcome {
        val target = targetOf(state, input)
            ?: return ActionOutcome("写信须指明收信人，如「写信给张三」。未执行、未落账。", 0, false)
        val paper = state.inventory["宣纸"] ?: 0
        val ghostwrite = if (state.literacy < 5) 3 else 0
        val paperCost = if (paper > 0) 0 else 2
        val totalCost = paperCost + ghostwrite
        if (state.silver < totalCost) return ActionOutcome(
            "写信耗纸墨邮资" + totalCost + "两" +
                (if (ghostwrite > 0) "（含请人代笔3两，你学识不足5）" else "") +
                "，你银两不足。未执行、未落账。", 0, false)
        if (paper > 0) state.inventory["宣纸"] = paper - 1
        state.silver -= totalCost
        val postDays = if (target.location == state.location) 1
            else POST_DAYS[target.location] ?: 3
        val today = absDay(state)
        state.karmaLedger.add(
            "verb6|letter|" + target.name + "|" + (today + postDays) + "|" +
                (today + postDays * 2) + "|0")
        val sb = StringBuilder()
        sb.append("你").append(if (ghostwrite > 0) "请人代笔" else "提笔")
            .append("写信给").append(target.name).append("（")
            .append(if (paper > 0) "耗宣纸1张" else "购纸墨耗银2两")
            .append(if (ghostwrite > 0) "、代笔3两" else "")
            .append("），托人捎往").append(target.location)
            .append("，邮程约").append(postDays).append("日，回信再等")
            .append(postDays).append("日。")
        journal(state, sb.toString())
        return ActionOutcome(sb.toString(), 40, true, -3)
    }

    // ---------------- 传谣 ----------------
    // 真指令：传谣{target}。在场听众决定扩散面；落账 karmicDebt+3、
    // karma-3、目标 mood/wealth 受损；反噬概率随听众与名声：被识破则
    // reputation-6、notoriety+3、目标亲近-25。流言入账本，次日再扩散一轮。
    private fun rumor(state: GameState, input: String, seed: Int): ActionOutcome {
        val target = targetOf(state, input)
            ?: return ActionOutcome("传谣须指明所指之人，如「传谣张三」。未执行、未落账。", 0, false)
        val cdKey = "verb6:rumor:" + target.name
        if (state.eventCooldowns[cdKey] == absDay(state)) return ActionOutcome(
            "今日关于" + target.name + "的风言风语已放出去了，再传便惹眼。未执行。", 0, false)
        state.eventCooldowns[cdKey] = absDay(state)
        val audience = state.people.count { it.location == state.location && it.name != target.name }
        val reach = 1 + audience
        state.karmicDebt = (state.karmicDebt + 3).coerceIn(0, 100)
        state.karma -= 3
        target.mood -= 5 + reach * 2
        val wealthLoss = minOf(target.wealth / 20, reach * 2)
        target.wealth -= wealthLoss
        val r = rng(state, seed, 0x52554D, target.name)
        val backlashChance = (20 + audience * 5 - state.reputation / 10).coerceIn(5, 70)
        val backlash = r.nextInt(100) < backlashChance
        val sb = StringBuilder()
        sb.append("你在").append(state.location).append("放出关于").append(target.name)
            .append("的风言风语，").append(reach).append("人听进了耳朵。")
            .append(target.name).append("心绪受扰（心绪-").append(5 + reach * 2)
            .append("），营生也受牵连（家财-").append(wealthLoss)
            .append("两）。造谣伤人，业障+3、功德-3。")
        if (backlash) {
            state.reputation = (state.reputation - 6).coerceIn(0, 100)
            state.notoriety += 3
            target.affinity -= 25
            target.lastMemory = "查出是你散布谣言中伤他"
            sb.append("\n谣言源头被查到了你头上：名声-6、恶名+3，")
                .append(target.name).append("与你交恶（亲近-25）。")
        } else {
            target.affinity -= 5
            sb.append("\n一时没人查到源头，但流言明日还会再扩散一轮。")
            state.karmaLedger.add(
                "verb6|rumor|" + target.name + "|" + (absDay(state) + 1) + "|" + reach)
        }
        clampAffinity(target)
        journal(state, sb.toString())
        return ActionOutcome(sb.toString(), 30, true, -2)
    }

    // ---------------- 救火 ----------------
    // 真指令：救火。玩家喊救火即当下本地有火情（柴垛/灶房走水），
    // 火势由 seed 定；同地同日只结算一次防刷声望。行囊有清水可泼水
    // 增效并耗1份。落账：体力-25（outcome）、烧伤 health/injuryLevel、
    // 成功 reputation/townSecurity/在场亲近，失败治安受损。
    private fun fireRescue(state: GameState, input: String, seed: Int): ActionOutcome {
        val cdKey = "verb6:fire:" + state.location
        if (state.eventCooldowns[cdKey] == absDay(state)) return ActionOutcome(
            state.location + "今日火情已处置过，眼下无火可救。未执行。", 0, false)
        if (state.stamina < 25) return ActionOutcome(
            "你体力不足25，冲进火场只会送命。先休息恢复。未执行。", 0, false)
        state.eventCooldowns[cdKey] = absDay(state)
        val r = rng(state, seed, 0x464952, state.location)
        val severity = 1 + r.nextInt(3) // 1小火 2中火 3大火
        val water = state.inventory["清水"] ?: 0
        val usedWater = water > 0
        if (usedWater) state.inventory["清水"] = water - 1
        val successChance = (75 - severity * 12 + (if (usedWater) 15 else 0) +
            state.health / 10).coerceIn(10, 95)
        val success = r.nextInt(100) < successChance
        val burnChance = severity * 12
        val burned = r.nextInt(100) < burnChance
        val sb = StringBuilder()
        sb.append(state.location).append(
            when (severity) { 1 -> "一处柴垛走水，火势不大。"
                2 -> "一间灶房起火，火苗窜上房梁。"
                else -> "火势凶猛，半条巷子都映红了。" })
        if (usedWater) sb.append("你泼上行囊里的清水（清水-1），")
        else sb.append("你提桶往返取水，")
        if (success) {
            val repGain = 3 + severity * 2
            state.reputation = (state.reputation + repGain).coerceIn(0, 100)
            state.townSecurity = (state.townSecurity + 2).coerceIn(0, 100)
            var thanked = 0
            for (p in state.people) {
                if (p.location == state.location) { p.affinity += 3; clampAffinity(p); thanked++ }
            }
            val reward = if (severity >= 2) severity * 3 else 0
            state.silver += reward
            sb.append("与众人合力把火扑灭了。名声+").append(repGain)
                .append("、治安+2，在场").append(thanked).append("人记你的情（亲近各+3）")
                .append(if (reward > 0) "，里正赏银" + reward + "两。" else "。")
        } else {
            state.townSecurity = (state.townSecurity - 4).coerceIn(0, 100)
            sb.append("火势没压住，烧毁了几间棚屋才自行熄灭。治安-4，众人心有余悸。")
        }
        if (burned) {
            val dmg = 4 + severity * 3
            state.health = (state.health - dmg).coerceAtLeast(1)
            if (severity >= 2 && state.injuryLevel < 1) state.injuryLevel = 1
            sb.append("\n你被火燎伤，气血-").append(dmg)
                .append(if (severity >= 2) "，落下轻伤（伤势1级），须静养或就医。" else "。")
        }
        journal(state, sb.toString())
        return ActionOutcome(sb.toString(), 60, true, -25)
    }

    // ---------------- 赌博 ----------------
    // 真指令：赌博{注额}（无数字默认10两，上限200）。须在有赌摊之地
    // （集市/柳溪镇/青河县/临江府/东海渔港）；骰子押大小，胜率45%，
    // 赢赔1.9倍（庄家抽水一成），输注额全失。累计次数入 eventCooldowns，
    // 每满5次名声-2 并警示成瘾隐患；大注另有官府查赌风险。
    private val GAMBLE_PLACES = setOf("集市", "柳溪镇", "青河县", "临江府", "东海渔港")
    private fun gamble(state: GameState, input: String, seed: Int): ActionOutcome {
        if (state.location !in GAMBLE_PLACES) return ActionOutcome(
            "此处没有赌摊。去集市、青河县、临江府或东海渔港才有局。未执行。", 0, false)
        val stake = Regex("\\d+").find(input)?.value?.toIntOrNull() ?: 10
        if (stake <= 0) return ActionOutcome("注额须为正数，如「赌博10」。未执行。", 0, false)
        if (stake > 200) return ActionOutcome(
            "赌摊单注上限200两，庄家不敢接更大的。未执行。", 0, false)
        if (state.silver < stake) return ActionOutcome(
            "你银两不足" + stake + "两，下不了注。未执行、未落账。", 0, false)
        val countKey = "verb6:gambleCount"
        val count = (state.eventCooldowns[countKey] ?: 0L) + 1
        state.eventCooldowns[countKey] = count
        val r = rng(state, seed, 0x47414D, state.location + ":" + count)
        val win = r.nextInt(100) < 45
        val sb = StringBuilder()
        sb.append("你在").append(state.location).append("赌摊押注").append(stake).append("两赌大小。")
        if (win) {
            val payout = stake * 19 / 10 // 1.9倍，庄家抽水一成
            state.silver += payout - stake
            sb.append("骰子开出你押的一面，庄家赔付").append(payout)
                .append("两（抽水一成），净赢").append(payout - stake).append("两。")
        } else {
            state.silver -= stake
            sb.append("骰子不向着你，").append(stake).append("两归了庄家。")
        }
        if (stake >= 100 && r.nextInt(100) < 8) {
            val fine = minOf(state.silver, 20)
            state.silver -= fine
            state.notoriety += 2
            sb.append("\n官府查赌的差役正撞见大注局，罚银").append(fine).append("两、恶名+2。")
        }
        if (count % 5L == 0L) {
            state.reputation = (state.reputation - 2).coerceIn(0, 100)
            sb.append("\n你已累计赌了").append(count)
                .append("局，街坊开始议论你好赌（名声-2）。久赌必输，成瘾是隐患——")
                .append("再赌下去，输掉的就不只是银子了。")
        }
        journal(state, sb.toString())
        return ActionOutcome(sb.toString(), 45, true, -4)
    }

    // ---------------- 到期结算（书信/流言） ----------------
    /**
     * 推进 verb6 账本到期项，返回叙事行（调用方入 journal/拼文案）。
     * perform 路由前调用一次即可：书信送达→回信落亲近；流言次日扩散。
     * 幂等：到期项结算后即改 stage/移除，重复调用不重复落账。
     */
    fun settlePending(state: GameState, seed: Int = 0): List<String> {
        val today = absDay(state)
        val out = mutableListOf<String>()
        val it = state.karmaLedger.iterator()
        val updated = mutableListOf<String>()
        while (it.hasNext()) {
            val entry = it.next()
            if (!entry.startsWith("verb6|")) continue
            val parts = entry.split("|")
            when {
                parts.size == 6 && parts[1] == "letter" -> {
                    val name = parts[2]
                    val deliverDay = parts[3].toLongOrNull() ?: continue
                    val replyDay = parts[4].toLongOrNull() ?: continue
                    val stage = parts[5].toIntOrNull() ?: 0
                    val target = state.people.firstOrNull { p -> p.name == name }
                    if (stage == 0 && today >= deliverDay) {
                        it.remove()
                        updated.add("verb6|letter|$name|$deliverDay|$replyDay|1")
                        val line = "你写给" + name + "的信已送达" +
                            (target?.let { t -> t.location } ?: "远方") + "。"
                        out.add(line); journal(state, line)
                    } else if (stage == 1 && today >= replyDay) {
                        it.remove()
                        if (target != null) {
                            val gain = if (target.location == state.location) 6 else 8
                            target.affinity += gain
                            target.mood += 5
                            target.lastMemory = "收到你的来信并回了信"
                            clampAffinity(target)
                            val line = name + "的回信到了，字里行间透着亲近（亲近+" + gain + "）。"
                            out.add(line); journal(state, line)
                        } else {
                            val line = "写给" + name + "的信石沉大海，没有回音。"
                            out.add(line); journal(state, line)
                        }
                    }
                }
                parts.size == 5 && parts[1] == "rumor" -> {
                    val name = parts[2]
                    val spreadDay = parts[3].toLongOrNull() ?: continue
                    val reach = parts[4].toIntOrNull() ?: 1
                    if (today >= spreadDay) {
                        it.remove()
                        val target = state.people.firstOrNull { p -> p.name == name }
                        if (target != null) {
                            target.mood -= reach
                            clampAffinity(target)
                            val line = "关于" + name + "的流言又扩散了一圈，其心绪再受扰（心绪-" + reach + "）。"
                            out.add(line); journal(state, line)
                        }
                    }
                }
            }
        }
        state.karmaLedger.addAll(updated)
        return out
    }
}
