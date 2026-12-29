package com.wanshi.game

/**
 * P4.27 开局身份系统深化（用户指正）。
 *
 * 开局身份决定难度与接触面，不另选难度：农民接触农事时令土地，
 * 宗门弟子接触修行门派，官宦接触朝堂科举，商人接触行情账本，
 * 江湖子弟接触武林门派。首屏信息层与行动入口随身份呈现；
 * 跨界接触有可见、可达成的门槛入口（农民修仙要测灵根/拜门，
 * 读书人科举入朝，凡人习武入门派，行商入商会），后期身份汇通
 * ——界面主身份随已获得的真实身份演进，而非只看出身。
 *
 * 纯 Kotlin 逻辑层，可 JVM 测试；出身字符串即存档 background
 * 字段，旧档五出身与普通人家全部兼容，无新增存档字段。
 */
object Origins {

    /** 身份接触的「世界」：决定首屏信息层与行动入口。 */
    enum class World(val label: String, val focusTitle: String) {
        FARM("农事", "农事 · 时令土地"),
        TRADE("商道", "商道 · 行情账本"),
        SCHOLAR("仕途", "仕途 · 科举朝堂"),
        HUNT("山野", "山野 · 猎户营生"),
        CULTIVATE("修行", "修行 · 宗门功法"),
        COURT("朝堂", "朝堂 · 官职政务"),
        JIANGHU("江湖", "江湖 · 武林门派")
    }

    data class OriginDef(
        val name: String,
        val world: World,
        /** 难度星级 1..5：由身份决定，不另选。 */
        val difficulty: Int,
        val difficultyLabel: String,
        val tagline: String,
        /** 开局能接触到什么、接触不到什么。 */
        val contactSurface: String,
        val startLocation: String,
        val silver: Int,
        val literacy: Int,
        val herbalism: Int,
        val cultivation: Int,
        val items: Map<String, Int>,
        val accentArgb: Long
    ) {
        val difficultyStars: String get() = "★".repeat(difficulty) + "☆".repeat(5 - difficulty)
        val resourceText: String
            get() = "银" + silver + "两 · 识字" + literacy +
                (if (herbalism > 0) " · 药学" + herbalism else "") +
                (if (cultivation > 0) " · 修为" + cultivation else "") +
                " · " + items.entries.joinToString("、") { it.key + "×" + it.value } +
                " · 起于" + startLocation
    }

    val ALL: List<OriginDef> = listOf(
        OriginDef(
            "农户人家", World.FARM, 4, "艰难",
            "三亩薄田，一间土坯房，靠天吃饭",
            "接触农事、时令、乡里与集市；修仙、朝堂、江湖都远在天边，要靠机缘与门槛一步步够",
            "柳溪镇", 12, 8, 3, 0, mapOf("粗粮饼" to 5), 0xFF9DBE8C
        ),
        OriginDef(
            "猎户之家", World.HUNT, 3, "清苦",
            "山脚木屋，弓箭兽皮，山里讨生活",
            "接触山野、猎物与草药，体魄见长；读书做官、修仙拜门都要另寻门路",
            "柳溪镇", 20, 8, 3, 0, mapOf("粗粮饼" to 3, "兽皮" to 1), 0xFFB8A888
        ),
        OriginDef(
            "读书人家", World.SCHOLAR, 3, "清贫",
            "书架比米缸满，祖辈的牌位供在堂屋",
            "接触私塾、科举与文人圈子；功名是正途，修仙江湖需另拜门庭",
            "柳溪镇", 28, 28, 0, 0, mapOf("粗粮饼" to 2, "启蒙读本" to 1), 0xFFA8C0D8
        ),
        OriginDef(
            "行商之家", World.TRADE, 2, "宽裕",
            "临街铺面，南来北往的货堆在楼下",
            "接触集市行情、商队与县城买卖；钱能开路，但功名与修为买不来",
            "柳溪镇", 65, 14, 0, 0, mapOf("粗粮饼" to 3, "粗布" to 2), 0xFFE0C078
        ),
        OriginDef(
            "落魄修士旁支", World.CULTIVATE, 5, "绝境",
            "破败老宅，祠堂里供着祖上修士的牌位",
            "知道修仙坊市在哪、灵石是什么，却身无长物；离修行最近，也最穷",
            "柳溪镇", 8, 12, 0, 2, mapOf("粗粮饼" to 2, "下品灵石" to 1), 0xFFC9A8FF
        ),
        OriginDef(
            "江湖门派子弟", World.JIANGHU, 2, "顺遂",
            "武当山门下长大，晨钟暮鼓，剑不离身",
            "接触武林门派、江湖声望与门派任务；修仙宗门与朝堂是另一个世界",
            "柳溪镇", 40, 16, 0, 0, mapOf("粗粮饼" to 3, "兽皮" to 1), 0xFF8FB8A8
        ),
        OriginDef(
            "商贾世家", World.TRADE, 1, "优渥",
            "临江府大商号的少东家，账房先生排成排",
            "接触府城行情、商会与钱庄借贷，起步有商会身份；声望与功名仍要自己挣",
            "临江府", 300, 24, 0, 0, mapOf("粗粮饼" to 4, "粗布" to 4), 0xFFF0D080
        ),
        OriginDef(
            "官宦之家", World.COURT, 1, "优渥",
            "县衙后院长大，父亲是青河县的县丞",
            "接触官府、科举与朝堂消息，已有童生功名；修仙江湖在体制之外",
            "青河县", 150, 40, 0, 0, mapOf("粗粮饼" to 3, "启蒙读本" to 1), 0xFFD8B878
        ),
        OriginDef(
            "王府子弟", World.COURT, 1, "优渥",
            "藩王府中长大，锦衣玉食，属官环绕",
            "接触王府、朝堂与封地治理，生来近皇权；修仙江湖是体制外的世界",
            "临江府", 500, 32, 0, 0, mapOf("粗粮饼" to 3, "启蒙读本" to 1), 0xFFF0C878
        ),
        OriginDef(
            "皇室宗亲", World.COURT, 1, "天潢贵胄",
            "皇族血脉，宗人府玉牒上有你的名字",
            "接触皇宫朝堂、宗室与天下大势；离大宝最近，也最危险，夺嫡之争步步杀机",
            "临江府", 800, 36, 0, 0, mapOf("粗粮饼" to 3, "下品灵石" to 1), 0xFFFFD76A
        ),
        OriginDef(
            "宗门弟子", World.CULTIVATE, 1, "顺遂",
            "青云宗外门弟子，山门之内，灵气充盈",
            "接触宗门任务、功法丹药与修士圈子，开局已入炼气门槛；凡俗亲情与江湖朝堂渐远",
            "修仙坊市", 60, 20, 2, 55, mapOf("粗粮饼" to 2, "下品灵石" to 2), 0xFFB8E0C8
        )
    )

    fun defOf(background: String): OriginDef? = ALL.firstOrNull { it.name == background }

    /**
     * 把出身落到新状态：初始地点/资源/关系/已接触系统。
     * 身份类字段直接写入真实系统状态（宗门/功名/门派/商会），
     * 不是只改文案——后续所有结算都认这些状态。
     */
    fun applyTo(state: GameState) {
        val def = defOf(state.background) ?: return
        state.location = def.startLocation
        state.silver = def.silver
        state.literacy = def.literacy
        state.herbalism = def.herbalism
        state.cultivation = def.cultivation
        state.inventory.clear()
        state.inventory.putAll(def.items)
        when (def.name) {
            "宗门弟子" -> {
                state.sectId = "qingyun"
                state.sectContribution = 20
                state.realmBreakthroughs = maxOf(state.realmBreakthroughs, 1)
                state.factionStanding["青云宗"] = 20
            }
            "官宦之家" -> {
                state.examRank = 1 // 童生功名
                state.factionStanding["官府"] = 25
            }
            "江湖门派子弟" -> {
                state.martialSectId = "wudang"
                state.jianghuReputation = 15
                state.martialPower = 30
            }
            "商贾世家" -> {
                state.guildMember = true
                state.factionStanding["商会"] = 20
            }
            "行商之家" -> state.factionStanding["商会"] = 8
            "王府子弟" -> {
                state.examRank = 1
                state.courtRank = 2
                state.factionStanding["官府"] = 40
                state.merit = 50
            }
            "皇室宗亲" -> {
                state.examRank = 2
                state.courtRank = 3
                state.factionStanding["官府"] = 60
                state.merit = 100
            }
            "落魄修士旁支" -> state.factionStanding["散修联盟"] = 5
        }
    }

    /**
     * 当前主身份世界：出身决定起点，已获得的真实身份决定现在。
     * 后期汇通——农民拜入宗门后界面转修行，读书人中举后转朝堂。
     */
    fun currentWorld(state: GameState): World = when {
        state.sectId.isNotBlank() || Cultivation.realmIndex(state) >= 1 -> World.CULTIVATE
        state.examRank >= 2 -> World.COURT
        state.martialSectId.isNotBlank() -> World.JIANGHU
        state.guildMember -> World.TRADE
        else -> defOf(state.background)?.world ?: World.FARM
    }

    /** 身份称谓：出身 + 已获得身份，如「农户人家出身 · 青云宗弟子」。 */
    fun identityTitle(state: GameState): String {
        val parts = mutableListOf(state.background + "出身")
        Sect.sectOf(state)?.let { parts += it.name + "弟子" }
        if (state.examRank > 0) parts += Civics.rankLabel(state) + "功名"
        Jianghu.sectOf(state)?.let { parts += it.name + "弟子" }
        if (state.guildMember) parts += "商会成员"
        return parts.joinToString(" · ")
    }

    /** 首屏身份信息层：按当前世界呈现该身份最关心的事。 */
    fun focusLines(state: GameState): List<String> = when (currentWorld(state)) {
        World.FARM -> listOf(
            Seasons.summary(state),
            Weather.summary(state),
            "田地与乡里：镇外田地可采药耕作，集市行情决定今年收成值多少钱。"
        )
        World.HUNT -> listOf(
            Weather.summary(state),
            "山野营生：山林可狩猎采药，兽皮药材拿到集市换银钱。",
            Beasts.summary(state)
        )
        World.TRADE -> listOf(
            Economy.summary(state),
            "行情账本：" + if (state.guildMember) "商会成员，进货有折扣，盐铁需许可。"
            else "尚未入商会，买卖全凭本钱与眼力。"
        )
        World.SCHOLAR -> listOf(
            Civics.summary(state),
            "科举正途：识字与读书熟练度决定考分，每年三月应试。"
        )
        World.COURT -> listOf(
            Civics.summary(state),
            "朝堂消息：官府态度 " + (state.factionStanding["官府"] ?: 0) +
                "，功名越高，话语权与免税越多。"
        )
        World.JIANGHU -> listOf(
            Jianghu.identityText(state),
            Martial.summary(state),
            "江湖规矩：门派任务攒声望，声望决定江湖地位。"
        )
        World.CULTIVATE -> listOf(
            Sect.identityText(state),
            Cultivation.realmText(state),
            Techniques.summary(state)
        )
    }

    data class IdentityAction(
        val glyph: String, val title: String, val subtitle: String, val command: String,
        /** false = 明示未开放的禁用态（LifeScreen 渲染禁用钮，不发指令）。 */
        val enabled: Boolean = true
    )

    /**
     * batch2b-4: 「探望家人」旧指令不含家人姓名/称谓，
     * FamilyInteractions.findMentioned 必然落空、最终回「暂无门路」假按钮。
     * 改为按当前家人生成真指令「探望<称谓>」（不在同一地点时引擎给
     * 「先过去再探望」真拒绝文案）；无在世家人时祭拜已故家人，
     * 完全无家人时明示未开放禁用，不再点了才知道是假的。
     */
    private fun familyAction(state: GameState): IdentityAction {
        val alive = state.family.firstOrNull { it.alive }
        if (alive != null) return IdentityAction(
            "家", "探望家人", "探望" + alive.relation + " · 温情叙话", "探望" + alive.relation
        )
        val deceased = state.family.firstOrNull()
        if (deceased != null) return IdentityAction(
            "家", "祭拜家人", "祭拜" + deceased.relation + " · 追忆故人", "祭拜" + deceased.relation
        )
        return IdentityAction("家", "探望家人", "暂无家人 · 未开放", "", enabled = false)
    }

    /** 首屏行动宫格：按身份呈现，不再所有人同一套。 */
    fun primaryActions(state: GameState): List<IdentityAction> = when (currentWorld(state)) {
        World.FARM -> listOf(
            IdentityAction("田", "去镇外田地", "耕作采药 · 看天吃饭", "去镇外田地"),
            IdentityAction("集", "赶集", "卖收成 · 买种子盐巴", "去集市"),
            familyAction(state),
            IdentityAction("药", "采药", "田边山野 · 补贴家用", "采药")
        )
        World.HUNT -> listOf(
            IdentityAction("猎", "进山狩猎", "弓箭兽皮 · 山里讨生活", "去山林"),
            IdentityAction("集", "赶集卖货", "兽皮药材 · 换银钱", "去集市"),
            familyAction(state),
            IdentityAction("药", "采药", "止血草药 · 猎户本事", "采药")
        )
        World.TRADE -> listOf(
            IdentityAction("市", "看行情", "集市买卖 · 低买高卖", "去集市"),
            IdentityAction("行", "前往临江府", "府城大生意 · 路途遥远", "去临江府"),
            familyAction(state),
            IdentityAction("账", "看物价账本", "行情物价 · 商会许可", "看物价")
        )
        World.SCHOLAR -> listOf(
            IdentityAction("读", "读书温习", "学识积累 · 科举根基", "读书"),
            IdentityAction("考", "参加科举", "每年三月 · 功名正途", "参加科举"),
            IdentityAction("斋", "去书斋", "借书会友 · 文人圈子", "去书斋"),
            familyAction(state)
        )
        World.COURT -> listOf(
            IdentityAction("考", "参加科举", "功名再进 · 入朝为官", "参加科举"),
            IdentityAction("税", "处理赋税", "田税商税 · 官府往来", "缴税"),
            IdentityAction("读", "读书温习", "学识积累 · 朝堂根基", "读书"),
            familyAction(state)
        )
        World.JIANGHU -> listOf(
            IdentityAction("武", "习武练功", "内功招式 · 江湖立身", "习武"),
            IdentityAction("派", "门派任务", "攒声望 · 门派贡献", "门派任务"),
            IdentityAction("体", "锻体", "筋骨皮膜 · 体修一线", "锻体"),
            familyAction(state)
        )
        World.CULTIVATE -> listOf(
            IdentityAction("修", "修炼", "闭关打坐 · 增长修为", "修炼"),
            IdentityAction("宗", "宗门任务", "贡献兑换 · 丹药功法", "做宗门任务"),
            IdentityAction("坊", "去修仙坊市", "灵材丹药 · 修士圈子", "去修仙坊市"),
            IdentityAction("破", "尝试突破", "境界进阶 · 寿元大增", "突破")
        )
    }

    data class Gateway(
        val title: String,
        val requirement: String,
        val met: Boolean,
        val command: String,
        val note: String
    )

    /**
     * 跨界门槛入口：想接触另一个世界，先过门槛。
     * 门槛可见、可达成；已跨过去的不再显示。
     */
    fun gateways(state: GameState): List<Gateway> {
        val out = mutableListOf<Gateway>()
        if (state.sectId.isBlank() && Cultivation.realmIndex(state) < 1) {
            out += Gateway(
                "修仙之路", "先检测灵根，再拜师或加入宗门",
                state.rootTested, "检测灵根",
                if (state.rootTested) "灵根已测，可拜师青衣修士或加入散修联盟"
                else "凡人不知灵根深浅，测过才知道有没有仙缘"
            )
        }
        if (state.examRank < 2) {
            val threshold = Civics.nextThreshold(state) ?: 60
            out += Gateway(
                "科举仕途", "考分需达 " + threshold + "（当前 " + Civics.examScore(state) + "）",
                Civics.examScore(state) >= threshold, "参加科举",
                "读书积累学识，每年三月应试；中秀才即入朝堂视野"
            )
        }
        if (state.martialSectId.isBlank()) {
            out += Gateway(
                "江湖门派", "习武入门，凭武道档位拜入门派",
                state.martialPower > 0, "习武",
                "丐帮门槛最低，少林武当需武道入门，华山要求更高"
            )
        }
        if (!state.guildMember) {
            out += Gateway(
                "商道商会", "攒够本钱与买卖熟练度，加入商会",
                state.silver >= 100, "去集市",
                "入商会进货有折扣，盐铁经营需许可；当前银钱 " + state.silver + " 两"
            )
        }
        return out
    }
}
