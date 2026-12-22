package com.wanshi.game

/**
 * P4.19 五门派与旁门 14 门。
 *
 * 设定原文（xinyanshuo REV207 §5）：新设剑宗、丹谷、御兽门、
 * 符阁、体宗，派内道统、门规、资源与驻地决定招徒和声望；
 * 领地、护矿、交易、互助、冲突、兼并、分裂、闭关、传承
 * 与灭门都是自然事件（势力生命周期见 P4.20）。
 * REV207 §2 旁门 14 门：制符/御兽/灵植/丹道/炼器/阵法/
 * 傀儡/炼虫/医修/卜算/商修/剑修/音修/鬼修——不是点职业
 * 自动获得成品，材料须来自同一库存，术业有学习与失败代价。
 *
 * 层级区分：青云宗/散修联盟是修仙宗门（P4.8），少林武当
 * 丐帮华山是世俗武林门派（P4.14），五门派是修行道统门派
 * （各专一门旁门），三者可并存不互斥（体宗与武道亦可兼）。
 * 现行宗门名不改（吸收清单冲突处理 5）。
 */
object FiveSects {
    data class SectDef(
        val id: String, val name: String, val specialty: String,
        val home: String, val gateNote: String, val exchangeItem: String,
        val exchangeCost: Int
    )

    val SECTS = listOf(
        SectDef("jianzong", "剑宗", "剑修", "临江府",
            "需炼气或武道二流以上", "下品飞剑", 60),
        SectDef("dangu", "丹谷", "丹道", "南疆药谷",
            "需药学或丹道入门", "养气丹", 25),
        SectDef("yushoumen", "御兽门", "御兽", "山林",
            "需有灵兽相伴或妖族态度不恶", "灵兽血", 30),
        SectDef("fuge", "符阁", "制符", "修仙坊市",
            "需炼气入门", "中阶护身符", 40),
        SectDef("tizong", "体宗", "体修", "北境边塞",
            "需体修锻皮或武道三流以上", "淬体丹", 25)
    )

    data class SideDoor(
        val id: String, val name: String, val material: String,
        val product: String, val note: String
    )

    /** 旁门 14 门（原文照录），材料/成品走既有物品表守恒。 */
    val SIDE_DOORS = listOf(
        SideDoor("zhifu", "制符", "普通符纸", "低阶符箓", "符纸朱砂兽血，法力封印"),
        SideDoor("yushou", "御兽", "兽肉", "灵兽血", "驯养契约，兽栏感应"),
        SideDoor("lingzhi", "灵植", "低阶灵草", "凝露花", "播种土壤灵气照料"),
        SideDoor("dandao", "丹道", "低阶灵草", "聚气散", "配方火候，丹毒自负"),
        SideDoor("lianqi", "炼器", "钢锭", "铁剑", "炉火锤炼，器胚成型"), // mine增量：1铁矿石直出铁剑绕钢锭冶炼链，材料改钢锭
        SideDoor("zhenfa", "阵法", "下品灵石", "阵盘", "阵纹灵气，困守杀幻"),
        SideDoor("kuilei", "傀儡", "木料", "木傀儡", "机关灵纹，驱物代劳"),
        SideDoor("lianchong", "炼虫", "蛇胆", "蛊虫", "饲虫炼蛊，阴诡难防"),
        SideDoor("yixiu", "医修", "常见草药", "止血散", "望闻问切，药石针灸"),
        SideDoor("busuan", "卜算", "朱砂", "卦签", "观星望气，窥一线天机"),
        SideDoor("shangxiu", "商修", "白米", "商票", "货殖通商，财可通神"),
        SideDoor("jianxiu", "剑修", "铁剑", "剑意残卷", "一剑破万法，宁折不弯"),
        SideDoor("yinxiu", "音修", "木料", "琴谱", "丝竹入道，音攻惑心"),
        SideDoor("guixiu", "鬼修", "朱砂", "魂幡", "御鬼通幽，因果纠缠")
    )

    fun sectOf(state: GameState): SectDef? =
        SECTS.firstOrNull { it.id == state.fiveSectId }

    fun doorLevel(state: GameState, doorId: String): Int =
        ((state.sideDoors[doorId] ?: 0) / 30).coerceIn(0, 9)

    fun summary(state: GameState): String {
        val sect = sectOf(state)?.let {
            it.name + "弟子（贡献" + state.fiveSectContribution +
                "，专修" + it.specialty + "）"
        } ?: "未入五门派"
        val learned = SIDE_DOORS.filter { (state.sideDoors[it.id] ?: 0) > 0 }
            .joinToString("、") { it.name + doorLevel(state, it.id) + "阶" }
        return sect + " · 旁门：" +
            learned.ifBlank { "未学（用法「学旁门制符」「习练制符」）" } +
            "。五门派：" + SECTS.joinToString("、") { it.name } +
            "（用法「加入剑宗」「门派任务」「门派兑换」）"
    }

    fun isFiveSectCommand(state: GameState, input: String): Boolean =
        SECTS.any { input.contains(it.name) } ||
            input.contains("五门派") || input.contains("旁门") ||
            // 与武林门派任务消歧：双门派在身时用「五门派任务」。
            ((input.contains("门派任务") || input.contains("门派兑换")) &&
                state.fiveSectId.isNotBlank() &&
                state.martialSectId.isBlank()) ||
            SIDE_DOORS.any {
                input.contains("学" + it.name) ||
                    input.contains("习练" + it.name) ||
                    input.contains("练习" + it.name)
            }

    fun command(state: GameState, input: String): ActionOutcome {
        val door = SIDE_DOORS.firstOrNull {
            input.contains(it.name) &&
                (input.contains("学") || input.contains("习练") ||
                    input.contains("练习"))
        }
        if (door != null) {
            return if (input.contains("习练") || input.contains("练习")) {
                practice(state, door)
            } else learn(state, door)
        }
        val sect = SECTS.firstOrNull { input.contains(it.name) }
        return when {
            input.contains("门派任务") -> sectTask(state)
            input.contains("门派兑换") -> exchange(state)
            sect != null && (input.contains("加入") || input.contains("拜入")) ->
                join(state, sect)
            sect != null -> ActionOutcome(
                sect.name + "：驻地" + sect.home + "，专修" + sect.specialty +
                    "，" + sect.gateNote + "。兑换「" + sect.exchangeItem +
                    "」需贡献" + sect.exchangeCost + "。用法「加入" +
                    sect.name + "」。",
                0, true
            )
            else -> ActionOutcome(summary(state), 0, true)
        }
    }

    private fun joinRejection(state: GameState, sect: SectDef): String? {
        if (state.fiveSectId.isNotBlank()) {
            return "你已是" + (sectOf(state)?.name ?: "") +
                "弟子，改投他派须先了断师门恩怨（本切片暂不开放叛派）。"
        }
        return when (sect.id) {
            "jianzong" ->
                if (Cultivation.realmIndex(state) < 1 &&
                    state.martialBreakthroughs < 2)
                    "剑宗收徒需炼气或武道二流以上，你火候未到。" else null
            "dangu" ->
                if (state.herbalism < 10 &&
                    (state.sideDoors["dandao"] ?: 0) <= 0)
                    "丹谷收徒需药学根基（药学10）或丹道入门。" else null
            "yushoumen" ->
                if (state.petBeast.isBlank() &&
                    (state.factionStanding["妖族"] ?: 0) < 0)
                    "御兽门收徒需有灵兽相伴，或与妖族无恶。" else null
            "fuge" ->
                if (Cultivation.realmIndex(state) < 1)
                    "符阁收徒需炼气入门，方能以法力封印符纹。" else null
            "tizong" ->
                if (state.bodyBreakthroughs < 1 &&
                    state.martialBreakthroughs < 1)
                    "体宗收徒需体修锻皮或武道三流以上。" else null
            else -> null
        }
    }

    fun join(state: GameState, sect: SectDef): ActionOutcome {
        joinRejection(state, sect)?.let {
            return ActionOutcome(it, 0, false)
        }
        state.fiveSectId = sect.id
        state.fiveSectContribution = 0
        state.factionStanding[sect.name] =
            ((state.factionStanding[sect.name] ?: 0) + 10).coerceIn(-50, 50)
        // 入派传授专修旁门入门（道统传承）。
        val door = SIDE_DOORS.firstOrNull { it.name == sect.specialty }
        if (door != null && (state.sideDoors[door.id] ?: 0) <= 0) {
            state.sideDoors[door.id] = 5
        }
        state.journal.add(0, "拜入" + sect.name + "，专修" + sect.specialty + "。")
        trimJournal(state)
        return ActionOutcome(
            "你拜入" + sect.name + "（驻地" + sect.home + "），" +
                "得传" + sect.specialty + "入门。门派任务攒贡献，" +
                "可兑换" + sect.exchangeItem + "。",
            240, true, -15
        )
    }

    fun sectTask(state: GameState): ActionOutcome {
        val sect = sectOf(state)
            ?: return ActionOutcome("你未入五门派，无门派任务可接。", 0, false)
        val today = Relationships.absoluteDay(state)
        if (state.fiveSectTaskDay == today) {
            return ActionOutcome("今日门派任务已毕，明日再来。", 0, false)
        }
        if (state.stamina < 20) {
            return ActionOutcome("体力不足（需20），先休整。", 0, false)
        }
        state.fiveSectTaskDay = today
        val gained = 8 + doorLevel(state,
            SIDE_DOORS.firstOrNull { it.name == sect.specialty }?.id ?: "") * 2
        state.fiveSectContribution += gained
        return ActionOutcome(
            "你完成" + sect.name + "门派任务（护矿/采办/巡山），贡献+" +
                gained + "（现" + state.fiveSectContribution + "）。",
            240, true, -20
        )
    }

    fun exchange(state: GameState): ActionOutcome {
        val sect = sectOf(state)
            ?: return ActionOutcome("你未入五门派，无从兑换。", 0, false)
        if (state.fiveSectContribution < sect.exchangeCost) {
            return ActionOutcome(
                "兑换" + sect.exchangeItem + "需贡献" + sect.exchangeCost +
                    "，你只有" + state.fiveSectContribution + "。先做门派任务。",
                0, false
            )
        }
        state.fiveSectContribution -= sect.exchangeCost
        // 旁门产物饱和(1555):脏档兑换物MAX再+1回绕为负,兑换反消失;
        // 饱和于MAX,正常值逐值不变。
        val ownedExchange = state.inventory[sect.exchangeItem] ?: 0
        state.inventory[sect.exchangeItem] =
            if (ownedExchange > Int.MAX_VALUE - 1) Int.MAX_VALUE
            else ownedExchange + 1
        return ActionOutcome(
            "你以贡献" + sect.exchangeCost + "兑换" + sect.exchangeItem +
                "×1（贡献余" + state.fiveSectContribution + "）。",
            60, true
        )
    }

    /** 学旁门：拜师学艺耗银，本门专修免费传授（入派已入门）。 */
    fun learn(state: GameState, door: SideDoor): ActionOutcome {
        if ((state.sideDoors[door.id] ?: 0) > 0) {
            return ActionOutcome(
                "你已学" + door.name + "（" + doorLevel(state, door.id) +
                    "阶），用「习练" + door.name + "」精进。",
                0, false
            )
        }
        val cost = 40
        if (state.silver < cost) {
            return ActionOutcome(
                "学" + door.name + "需束脩" + cost + "两，你囊中不足。" +
                    "拜入专修门派可免费得传。",
                0, false
            )
        }
        state.silver -= cost
        state.sideDoors[door.id] = 5
        return ActionOutcome(
            "你拜师学得" + door.name + "入门（耗银" + cost + "两）：" +
                door.note + "。习练需材料「" + door.material + "」。",
            300, true, -15
        )
    }

    /**
     * 习练旁门：耗材料产成品（守恒，材料来自同一库存），
     * 熟练涨点，低阶有失败代价（材料损耗无成品）。
     */
    fun practice(state: GameState, door: SideDoor): ActionOutcome {
        val points = state.sideDoors[door.id] ?: 0
        if (points <= 0) {
            return ActionOutcome(
                "你尚未学" + door.name + "，先「学旁门" + door.name + "」。",
                0, false
            )
        }
        val today = Relationships.absoluteDay(state)
        if (state.sideDoorDay == today) {
            return ActionOutcome("今日已习练旁门，贪多嚼不烂，明日再练。", 0, false)
        }
        val material = state.inventory[door.material] ?: 0
        if (material <= 0) {
            return ActionOutcome(
                "习练" + door.name + "需材料「" + door.material +
                    "」，你行囊中没有。材料须真实备齐，不凭空生成。",
                0, false
            )
        }
        if (state.stamina < 15) {
            return ActionOutcome("体力不足（需15），先休整。", 0, false)
        }
        state.sideDoorDay = today
        state.inventory[door.material] = material - 1
        val level = doorLevel(state, door.id)
        // 确定性成败：阶位越高越稳，入门约六成。
        val seed = (state.name.hashCode() + today.toInt() * 13 +
            door.id.hashCode()) % 100
        val roll = ((seed % 100) + 100) % 100
        val success = roll < 60 + level * 5
        // 旁门熟练饱和(1551):脏档MAX再+6/+2回绕为负,已学反判未学;
        // 饱和于MAX,正常值逐值不变。
        val gain = if (success) 6 else 2
        state.sideDoors[door.id] =
            if (points > Int.MAX_VALUE - gain) Int.MAX_VALUE
            else points + gain
        return if (success) {
            // 旁门产物饱和(1555):同上,习练成品+1不回绕为负。
            val ownedProduct = state.inventory[door.product] ?: 0
            state.inventory[door.product] =
                if (ownedProduct > Int.MAX_VALUE - 1) Int.MAX_VALUE
                else ownedProduct + 1
            ActionOutcome(
                "你习练" + door.name + "，耗" + door.material +
                    "×1，成「" + door.product + "」×1。" + door.name +
                    "熟练+" + 6 + "（现" + doorLevel(state, door.id) + "阶）。",
                240, true, -15
            )
        } else {
            ActionOutcome(
                "你习练" + door.name + "失手，" + door.material +
                    "损耗无成品。术业有失败代价，熟练+2。",
                240, true, -15
            )
        }
    }

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) {
            state.journal.removeAt(state.journal.lastIndex)
        }
    }
}
