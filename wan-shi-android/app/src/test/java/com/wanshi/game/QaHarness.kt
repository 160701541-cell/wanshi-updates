package com.wanshi.game

import kotlin.random.Random

/**
 * QA 严格测试框架（用户要求：细分暴力测试 + 长期游玩测试）。
 * 不变量检查器：每一步行动后全量校验，任何越界即记为 bug。
 */
object QaHarness {

    /** 返回全部不变量违例；空 = 健康。 */
    fun violations(state: GameState): List<String> {
        val v = mutableListOf<String>()
        fun chk(cond: Boolean, msg: String) { if (!cond) v.add(msg) }
        // 日期时钟
        chk(state.month in 1..12, "month=${state.month}")
        chk(state.day in 1..31, "day=${state.day}")
        chk(state.hour in 0..23, "hour=${state.hour}")
        chk(state.minute in 0..59, "minute=${state.minute}")
        chk(state.age in 0..100000, "age=${state.age}")
        chk(state.year in 0..1000000, "year=${state.year}")
        // 生命体征
        chk(state.health in 0..1000, "health=${state.health}")
        chk(state.stamina in 0..200, "stamina=${state.stamina}")
        chk(state.hunger in 0..200, "hunger=${state.hunger}")
        if (!state.dead) chk(state.health > 0, "alive but health=${state.health}")
        // 资产守恒基础：银两不得为负（欠款走 loanSilver/taxDebt 单独记）
        chk(state.silver >= 0, "silver=${state.silver}")
        chk(state.silver < 2_000_000_000, "silver overflow=${state.silver}")
        chk(state.loanSilver >= 0, "loanSilver=${state.loanSilver}")
        chk(state.taxDebt >= 0, "taxDebt=${state.taxDebt}")
        // 背包/市场
        state.inventory.forEach { (k, n) -> chk(n in 0..1_000_000, "inventory[$k]=$n") }
        state.marketStock.forEach { (k, n) -> chk(n in 0..10_000_000, "marketStock[$k]=$n") }
        state.marketPrices.forEach { (k, n) -> chk(n in 1..2_000_000_000, "marketPrices[$k]=$n") } // 极品灵石哨兵价2e9
        // NPC 状态
        state.people.forEach { p ->
            chk(p.mood in -100..200, "npc ${p.name} mood=${p.mood}")
            chk(p.fatigue in -50..200, "npc ${p.name} fatigue=${p.fatigue}")
            chk(p.affinity in -1000..1000, "npc ${p.name} affinity=${p.affinity}")
            chk(p.wealth >= -1_000_000, "npc ${p.name} wealth=${p.wealth}")
            chk(p.memories.size <= 500, "npc ${p.name} memories=${p.memories.size}")
        }
        // 纪事/集合膨胀
        chk(state.journal.size <= 1000, "journal=${state.journal.size}")
        chk(state.people.size <= 500, "people=${state.people.size}")
        chk(state.children.size <= 200, "children=${state.children.size}")
        // 修为/技能数值爆炸
        chk(state.cultivation in 0..100_000_000, "cultivation=${state.cultivation}")
        chk(state.literacy in 0..1_000_000, "literacy=${state.literacy}")
        chk(state.martialPower in 0..1_000_000, "martialPower=${state.martialPower}")
        chk(state.nationalFortune in -100..200, "nationalFortune=${state.nationalFortune}")
        chk(state.townSecurity in -100..200, "townSecurity=${state.townSecurity}")
        chk(state.alertLevel in 0..1000, "alertLevel=${state.alertLevel}")
        chk(state.injuryLevel in 0..10, "injuryLevel=${state.injuryLevel}")
        chk(state.playerIllness in 0..10, "playerIllness=${state.playerIllness}")
        return v
    }

    /** 存档往返：编码→解码→关键字段一致 + 体积上限。返回违例。 */
    fun saveRoundTripViolations(state: GameState): List<String> {
        val v = mutableListOf<String>()
        val encoded = SaveCodec.encode(state)
        val bytes = encoded.values.sumOf { it.length }
        if (bytes > 2_000_000) v.add("save bytes=$bytes")
        val decoded = SaveCodec.decode(encoded)
        val restored = decoded.state
        if (decoded.warnings.isNotEmpty()) v.add("decode warnings=${decoded.warnings.take(3)}")
        if (restored.silver != state.silver) v.add("silver ${state.silver}->${restored.silver}")
        if (restored.health != state.health) v.add("health ${state.health}->${restored.health}")
        if (restored.location != state.location) v.add("location ${state.location}->${restored.location}")
        if (restored.age != state.age) v.add("age ${state.age}->${restored.age}")
        if (restored.lifeNumber != state.lifeNumber) v.add("life ${state.lifeNumber}->${restored.lifeNumber}")
        if (restored.inventory != state.inventory) v.add("inventory mismatch")
        if (restored.dead != state.dead) v.add("dead ${state.dead}->${restored.dead}")
        return v
    }

    /** 指令池：正常玩法 + 刷子行为 + 垃圾输入 + 极端数值。 */
    val commandPool: List<String> = listOf(
        // 日常营生
        "读书", "采药", "钓鱼", "砍柴", "采矿", "种田", "休息", "睡觉", "吃饭", "赶集",
        "探望家人", "习武", "锻体", "修炼", "闭关", "打听消息", "摆摊", "做工",
        // 交易（含极端数量）
        "买白米1", "买白米3", "买白米999", "买白米0", "买白米-5", "卖鲜鱼1", "卖鲜鱼99",
        "卖木料1", "买种子1", "买下品灵石1", "卖下品灵石1", "看物价", "加入商会",
        "钱庄借贷", "还贷", "买田", "买房", "雇工", "黑市销赃",
        // 对话刷子
        "和周掌柜说话", "问周掌柜近况", "和赵伯说话", "问青衣修士修行", "和钱掌柜说话",
        "送礼给周掌柜", "请教青衣修士", "拜师青衣修士",
        // 移动
        "去集市", "去山林", "去溪边", "去青河县", "去临江府", "去修仙坊市", "去镇外田地",
        "去北境边塞", "去南疆药谷", "去东海渔港", "回柳溪镇", "去不存在的地方",
        // 修行/势力
        "检测灵根", "查看功法", "突破", "加入丐帮", "门派任务", "查看隐患",
        "勘探矿脉", "开采矿脉", "争夺矿脉", "灵植", "采摘灵芝", "怪物", "讨伐", "组队讨伐",
        "百州", "国家图鉴", "无主之地", "跨界贸易", "跨界购买上品灵石",
        // 犯罪/自由行动
        "偷窃", "抢劫", "杀人", "行骗", "造反", "起义", "称帝", "当皇帝", "成亲", "报仇",
        "写诗", "喝酒", "拜佛", "游历", "开酒楼", "租商铺",
        // 垃圾/极端输入
        "", " ", "啊啊啊", "12345", "买", "卖", "去", "和说话", "买白米999999999",
        "卖白米999999999", "!!!!", "a".repeat(500), "买白米1.5", "买白米一",
        "和不存在的人说话", "杀周掌柜", "给周掌柜999999银子"
    )

    data class RunReport(
        val steps: Int,
        val crashes: List<String>,
        val violationSamples: List<String>,
        val violationCount: Int,
        val deaths: Int,
        val finalAge: Int,
        val finalYear: Int,
        val saveBytes: Int
    )

    /**
     * 暴力 fuzz：随机指令连打 steps 步，每步查不变量。
     * 死亡后自动转世续跑（模拟玩家重开），统计死亡次数。
     */
    fun fuzz(seed: Int, steps: Int, state: GameState = GameState()): RunReport {
        val rng = Random(seed)
        val crashes = mutableListOf<String>()
        val samples = mutableListOf<String>()
        var violationCount = 0
        var deaths = 0
        var executed = 0
        for (i in 0 until steps) {
            val cmd = commandPool[rng.nextInt(commandPool.size)]
            try {
                WorldEngine.perform(state, cmd, seed = seed * 1_000_003 + i)
            } catch (t: Throwable) {
                crashes.add("step=$i cmd=「$cmd」 ${t.javaClass.simpleName}: ${t.message}")
                if (crashes.size >= 20) break
            }
            executed++
            val vs = violations(state)
            if (vs.isNotEmpty()) {
                violationCount += vs.size
                if (samples.size < 20) samples.add("step=$i cmd=「$cmd」 -> ${vs.take(3)}")
            }
            if (state.dead) {
                deaths++
                // 转世续跑：新一世保留世界年份推进
                val year = state.year
                val fresh = GameState()
                fresh.year = year
                fresh.lifeNumber = state.lifeNumber + 1
                state.restoreFrom(fresh)
            }
        }
        val saveBytes = try {
            SaveCodec.encode(state).values.sumOf { it.length }
        } catch (t: Throwable) {
            crashes.add("encode crash: ${t.message}"); -1
        }
        return RunReport(executed, crashes, samples, violationCount, deaths, state.age, state.year, saveBytes)
    }
}
