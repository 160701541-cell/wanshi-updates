package com.wanshi.game

/**
 * VerifyError 根因修复 (code57 模拟器实证): startNewLife 原为 WanshiApp 内局部函数,
 * 捕获 25 个 MutableState, 合成方法寄存器数溢出, ART verifier 拒绝 MainActivityKt
 * (invocation expected 1 argument registers, signature has 2+), setContent 首帧崩。
 * code56 只把核心抽顶层仍在同一文件/同一类且包装仍是局部函数, 仍崩。
 * 本修复: 核心移独立文件独立 object, 入口单参数 Request 打包, 包装改 lambda
 * (独立类, 捕获为字段), 合成方法参数与寄存器降到个位数。
 */
object NewLifeCore {
    data class Request(
        val state: GameState,
        val origin: String,
        val mode: String,
        val talentIds: List<String>,
        val packIds: List<String>,
        val rebirthPath: Reincarnation.Path?
    )

    fun start(req: Request): String {
            val state = req.state
            val origin = req.origin
            val mode = req.mode
            val talentIds = req.talentIds
            val packIds = req.packIds
            val rebirthPath = req.rebirthPath
        // P4.27 身份池：指定稀有身份花继承点；点数不足则随机开局。
        var chosenOrigin = origin
        if (StartPools.chooseCost(origin) > 0 &&
            !StartPools.payChooseIdentity(state, origin)
        ) {
            chosenOrigin = StartPools.drawIdentity(System.currentTimeMillis())
        }
        val fresh = GameState(
            name = listOf("沈知远", "顾清和", "林照野", "苏晚棠", "陆行舟").random(),
            age = 16,
            background = chosenOrigin
        )
        // 身份决定初始地点/资源/关系/已接触系统。
        Origins.applyTo(fresh)
        // 天赋池：正负搭配落到真实状态。
        if (talentIds.isNotEmpty()) StartPools.applyTalents(fresh, talentIds)
        // 跨世携带：继承点/成就/抽取次数（新档为 0）。
        fresh.inheritancePoints = state.inheritancePoints
        fresh.achievements.clear(); fresh.achievements.addAll(state.achievements)
        fresh.adDrawCredits = state.adDrawCredits
        fresh.gameMode = if (mode == "online") "online" else "single"
        val reincarnating = state.dead && rebirthPath != Reincarnation.Path.FRESH
        if (state.dead && rebirthPath == Reincarnation.Path.FRESH) {
            // 彻底新开局：全新角色无前世记忆，世界亦新，
            // 只保留继承点/成就等元进度。
            fresh.rebirthPath = "fresh"
            fresh.pastLifeMemories.clear()
            fresh.memoryAwakening = 0
        } else if (reincarnating) {
            // 转世重生：保留前世记忆，按路径入世（投胎/夺舍/身穿/承继）。
            val previous = GameState()
            previous.restoreFrom(state)
            val hasHeir = Succession.livingChildren(previous).isNotEmpty()
            val chosenPath = rebirthPath ?: if (hasHeir) {
                Reincarnation.Path.HEIR
            } else {
                Reincarnation.Path.SOUL_REBIRTH
            }
            Lifespan.applyReincarnation(previous, fresh, chosenPath)
            if (chosenPath == Reincarnation.Path.SOUL_REBIRTH &&
                StartPools.chooseCost(chosenOrigin) > 0
            ) {
                // 投胎花继承点选的出身优先于随机落位（记忆保留）。
                val memories = fresh.pastLifeMemories.toList()
                val awakening = fresh.memoryAwakening
                fresh.background = chosenOrigin
                Origins.applyTo(fresh)
                fresh.age = 12
                fresh.rebirthPath = "soul_rebirth"
                fresh.pastLifeMemories.clear()
                fresh.pastLifeMemories.addAll(memories)
                fresh.memoryAwakening = awakening
                fresh.family.clear(); fresh.childhood.clear()
                LifeBackgrounds.ensure(fresh)
                if (talentIds.isNotEmpty()) StartPools.applyTalents(fresh, talentIds)
            }
        }
        // 开局物资包兑换（继承点校验在 redeemPack 内，轮回结算后扣点）。
        packIds.forEach { StartPools.redeemPack(fresh, it) }
        val carriedJournal = fresh.journal.toList()
        state.restoreFrom(fresh)
        state.journal.clear()
        // P4.23 继承/绝代结算纪事保留。
        state.journal.addAll(carriedJournal)
        state.journal.add(
            "新的人生开始了。出身：" + fresh.background + "，" +
                WorldClock.modeLabel(state) + "（" + WorldClock.connectionLabel(state) +
                "）。第一卷主线：溪山失踪案。"
        )
        if (fresh.family.isNotEmpty()) {
            state.journal.add(
                "你的家人：" + fresh.family.joinToString("、") { it.relation + it.name } +
                    "。" + LifeBackgrounds.forOrigin(fresh.background, fresh.name).homeNote
            )
        }
        return if (reincarnating) {
            "轮回转世：第" + state.lifeNumber + "世开始。前世如梦，故人似曾相识。"
        } else {
            "新的人生已经开始。"
        }
    }
}
