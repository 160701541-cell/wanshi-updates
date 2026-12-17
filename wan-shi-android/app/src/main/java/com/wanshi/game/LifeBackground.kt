package com.wanshi.game

/**
 * A relative who exists in the character's life from the start.
 *
 * [affinity] is closeness to the player (0..100), not a generic NPC mood.
 * [note] carries the relationship flavour (and, where relevant, life status
 * such as a parent who has already passed away) shown on the life page.
 */
data class FamilyMember(
    val name: String,
    val relation: String,
    var age: Int,
    val occupation: String,
    var affinity: Int,
    val location: String = "住处",
    val note: String = "",
    // Interaction state (see FamilyInteractions). Defaults keep old saves
    // and origin definitions valid; decode derives alive from the note
    // when the field is absent from a pre-interaction save.
    var alive: Boolean = true,
    var visits: Int = 0,
    var closenessRewarded: Boolean = false,
    // P1.2 entity fields. Blank/-1 means "derive on ensure/decode" so
    // origin definitions and old saves stay valid without losing progress.
    var id: String = "",
    var health: Int = -1,
    var wealth: Int = -1,
    var duty: String = "",
    // P1.3 interaction state: silver the player owes this member, and
    // absolute days of last daily-gated interactions (anti-farming).
    var debt: Int = 0,
    var lastGreetDay: Long = -1,
    var lastHelpDay: Long = -1,
    var lastCareDay: Long = -1,
    // P1.5 life progression: daily fatigue and the last absolute day
    // settled (anti double-settlement). -1 fatigue means derive.
    var fatigue: Int = -1,
    var lastSettledDay: Long = -1,
    // P4.3 营生熟练度. -1 means derive from age/occupation on ensure.
    var proficiency: Int = -1,
    // P4.6 lifecycle: illness grade 0..2 and married flag.
    var illness: Int = 0,
    var married: Boolean = false
)

/** One remembered episode from the character's childhood. */
data class ChildhoodEvent(
    val age: Int,
    val title: String,
    val description: String
)

/** Everything an origin gives a character beyond starting numbers and items. */
data class LifeBackground(
    val origin: String,
    val homeNote: String,
    val family: List<FamilyMember>,
    val childhood: List<ChildhoodEvent>
)

/**
 * Origin family/childhood definitions plus their save encoding.
 *
 * This file deliberately avoids Android and org.json types so the whole
 * persistence round-trip can be covered by plain JVM unit tests. The encoded
 * form is a versioned, escaped, separator-delimited string that MainActivity
 * stores in SharedPreferences alongside the other save fields.
 */
object LifeBackgrounds {
    val origins: List<String> = listOf(
        "农户人家", "猎户之家", "读书人家", "行商之家", "落魄修士旁支",
        "江湖门派子弟", "商贾世家", "官宦之家", "宗门弟子", "王府子弟", "皇室宗亲"
    )

    private const val VERSION = "v1"
    private const val FIELD_SEP = "\u001F"
    private const val RECORD_SEP = "\u001E"

    /**
     * Family and childhood for [origin]. Relatives share the player's surname
     * when [playerName] is known, so a new life reads as one household; the
     * generated names are then persisted, so later renames do not rewrite them.
     * Unknown origins (including the pre-origin default) get an ordinary
     * 柳溪镇 household rather than an empty family.
     */
    fun forOrigin(origin: String, playerName: String = ""): LifeBackground {
        val surname = playerName.trim().firstOrNull()?.toString() ?: "沈"
        return when (origin) {
            "农户人家" -> LifeBackground(
                origin = origin,
                homeNote = "镇外三亩薄田，一间土坯房，屋后种着半畦草药。",
                family = listOf(
                    FamilyMember(surname + "大山", "父亲", 42, "农户", 78, "镇外田地", "天不亮就下地，嘴上不说，心里最惦记你的前程。"),
                    FamilyMember("王秀兰", "母亲", 39, "农户", 88, "住处", "会用土方子治小病，你辨认草药的本事多半是她教的。"),
                    FamilyMember(surname + "小满", "妹妹", 11, "帮家里放鸭", 82, "住处", "总把攒下的野果分你一半，盼着你带她去镇上看灯会。"),
                    FamilyMember(surname + "老根", "祖父", 68, "退下来的老农", 70, "住处", "年轻时走过商，闲时爱讲青河县和临江府的见闻。")
                ),
                childhood = listOf(
                    ChildhoodEvent(6, "田埂上的第一课", "父亲把你架在肩上看麦浪，教你看云识天气：云往东，一场空；云往西，披蓑衣。"),
                    ChildhoodEvent(10, "母亲的草药筐", "你跟着母亲在田边采车前草和蒲公英，第一次分清了能治病的草和只能喂猪的草。"),
                    ChildhoodEvent(14, "旱年的半碗粥", "那年大旱，家里把稠粥留给你和妹妹。你第一次明白，粮食就是命。")
                )
            )
            "行商之家" -> LifeBackground(
                origin = origin,
                homeNote = "镇上临街的一间铺面，楼上住人，楼下堆着南来北往的货。",
                family = listOf(
                    FamilyMember(surname + "万金", "父亲", 44, "行商", 72, "集市", "常年在外跑货，回来总带些稀奇玩意儿，账算得比谁都精。"),
                    FamilyMember("钱玉娘", "母亲", 41, "掌柜", 85, "集市", "守着铺子十几年，谁家赊账、谁家添丁，她心里都有一本账。"),
                    FamilyMember(surname + "行远", "兄长", 21, "伙计", 66, "青河县", "跟着商队在外历练，写信回来总说县城的生意比镇上大得多。"),
                    FamilyMember("钱老掌柜", "外祖父", 66, "退下来的商人", 74, "住处", "把算盘拨得噼啪响，逢人便说：做买卖，先做人。")
                ),
                childhood = listOf(
                    ChildhoodEvent(6, "柜台后的算盘声", "你在柜台后听母亲拨算盘长大，十岁前就认全了秤星和铜钱的成色。"),
                    ChildhoodEvent(11, "第一次跟队", "父亲带你去青河县送货，你第一次见到修仙坊市的灯火，也第一次听说灵石。"),
                    ChildhoodEvent(14, "亏本的那批布", "家里进的粗布受了潮，母亲连夜晾晒改卖抹布。你学会了：货砸在手里，也要想办法。")
                )
            )
            "读书人家" -> LifeBackground(
                origin = origin,
                homeNote = "镇东一座小院，堂屋里供着祖辈的牌位，书架比米缸还满。",
                family = listOf(
                    FamilyMember(surname + "明德", "父亲", 45, "塾师", 76, "书斋", "在镇上私塾教书，束脩微薄，却从不肯收穷学生的一文钱。"),
                    FamilyMember("李清芬", "母亲", 42, "绣娘", 86, "住处", "靠绣活贴补家用，夜里就着油灯给你缝补衣裳，也教你背诗。"),
                    FamilyMember(surname + "望舒", "姐姐", 19, "帮人抄书", 80, "书斋", "字写得比你好，常替人抄经书账册，攒钱想去县里见世面。"),
                    FamilyMember(surname + "老先生", "祖父", 71, "老秀才", 68, "住处", "考了一辈子功名，临老只剩满架旧书和一句：读书人要有骨气。")
                ),
                childhood = listOf(
                    ChildhoodEvent(5, "描红与戒尺", "父亲握着你的手写下第一个字，写歪了便挨一下戒尺，你却越写越起劲。"),
                    ChildhoodEvent(10, "借来的半部书", "家里买不起新书，姐姐从许秀才处借来半部游记，你在油灯下读了三个晚上。"),
                    ChildhoodEvent(14, "替人写家书", "你第一次替不识字的邻居写家书，写完收了两个鸡蛋，觉得读书真能帮人。")
                )
            )
            "猎户之家" -> LifeBackground(
                origin = origin,
                homeNote = "山脚下一间木屋，檐下挂着兽皮和干肉，院里养着一条老猎犬。",
                family = listOf(
                    FamilyMember(surname + "铁弓", "父亲", 40, "猎户", 74, "山林", "箭法在十里八乡排得上号，进山前总要摸摸你的头：跟紧，别出声。"),
                    FamilyMember("赵山茶", "母亲", 38, "猎户", 84, "住处", "会硝皮、会设套，山里的草药哪样止血哪样有毒，她门儿清。"),
                    FamilyMember(surname + "阿野", "弟弟", 12, "学打猎", 79, "山林", "整天缠着你进山，梦想着猎一头大野猪，好在镇上出回风头。"),
                    FamilyMember("赵猎头", "舅父", 47, "猎户", 62, "山林", "和父亲搭伙多年，脾气火爆，却从不在猎物上占自家人便宜。")
                ),
                childhood = listOf(
                    ChildhoodEvent(6, "老猎犬大黄", "你骑着大黄在院里跑，它教你听山里的动静：鸟惊飞处，必有东西。"),
                    ChildhoodEvent(11, "第一次拉弓", "父亲给你削了张小弓，你射中了一只野兔，母亲把兔皮缝成了你的护腕。"),
                    ChildhoodEvent(14, "雪夜迷途", "你在山里追狍子迷了路，靠母亲教的法子辨苔藓方向，天亮前摸回了家。")
                )
            )
            "落魄修士旁支" -> LifeBackground(
                origin = origin,
                homeNote = "镇西一座破败的老宅，祠堂里供着祖上修士的牌位，香火时断时续。",
                family = listOf(
                    FamilyMember(surname + "鹤年", "父亲", 46, "没落旁支子弟", 65, "住处", "三年前病逝。临终前把一枚下品灵石塞进你手里，说：咱家不该断在这一代。", alive = false),
                    FamilyMember("云素心", "母亲", 43, "帮人浆洗", 90, "住处", "靠浆洗缝补撑起这个家，从不提当年的风光，只盼你平安。"),
                    FamilyMember(surname + "守拙", "叔父", 51, "看守祠堂", 58, "住处", "守着祠堂和半箱残卷，喝多了就念叨祖上在坊市里的旧事。"),
                    FamilyMember(surname + "灵犀", "妹妹", 13, "帮母亲做活", 87, "住处", "对灵气格外敏感，祠堂的残卷她看得比你还快，只是家里供不起她修炼。")
                ),
                childhood = listOf(
                    ChildhoodEvent(6, "祠堂里的残卷", "你在祠堂角落翻到祖上留下的吐纳残篇，照着念，竟觉得小腹微微发热。"),
                    ChildhoodEvent(11, "坊市门外", "叔父带你去青河县，你站在修仙坊市门外看修士御剑而过，攥紧了拳头。"),
                    ChildhoodEvent(13, "父亲的灵石", "父亲病逝那年，家里卖掉了最后一件像样的家具，只留下了那枚下品灵石。")
                )
            )
            "宗门弟子" -> LifeBackground(
                origin = origin,
                homeNote = "青云宗外门弟子舍，一张床、一张蒲团，窗外是云海与剑光。",
                family = listOf(
                    FamilyMember(surname + "守一", "父亲", 48, "宗门杂役", 70, "修仙坊市", "在宗门做杂役供你修行，见你穿上弟子服那天，哭得像个孩子。"),
                    FamilyMember("柳清漪", "母亲", 45, "坊市绣娘", 85, "修仙坊市", "在坊市做绣活，绣的云纹帕子修士也爱买，总给你留最好的料子。"),
                    FamilyMember("顾长风", "师兄", 22, "青云宗内门弟子", 64, "修仙坊市", "比你早入门六年，已是炼气后期，嘴上严厉，丹药却总多分你一颗。"),
                    FamilyMember("玄真长老", "传功长老", 98, "青云宗长老", 45, "山中古观", "传功时从不看人，只看心性；他说你这块料子，要慢慢磨。")
                ),
                childhood = listOf(
                    ChildhoodEvent(7, "测灵根那日", "测灵石亮起微光，父亲攥着你的手都在抖。杂役的孩子，也能修仙。"),
                    ChildhoodEvent(11, "第一次御剑", "师兄带你御剑掠过云海，你吓得闭眼，又忍不住睁开一条缝。"),
                    ChildhoodEvent(15, "外门大比", "你在大比中输给了世家子弟，长老却说：输得起的人，才走得远。")
                )
            )
            "官宦之家" -> LifeBackground(
                origin = origin,
                homeNote = "青河县衙后院，影壁上刻着「明镜高悬」，书房里堆满案卷与经史。",
                family = listOf(
                    FamilyMember(surname + "文渊", "父亲", 46, "青河县县丞", 72, "青河县", "为官清廉，俸禄不高，案头永远压着没批完的文书。"),
                    FamilyMember("苏婉清", "母亲", 43, "官宦夫人", 88, "青河县", "出身书香门第，人情往来、年节礼单，她都安排得滴水不漏。"),
                    FamilyMember(surname + "伯谦", "兄长", 20, "秀才", 68, "临江府", "已中秀才，在府学读书，写信总叮嘱你：功名路上，慢就是快。"),
                    FamilyMember("老仆忠伯", "老仆", 62, "县衙老仆", 76, "青河县", "看着你长大，县里哪家有冤、哪家有喜，他比衙役还清楚。")
                ),
                childhood = listOf(
                    ChildhoodEvent(6, "衙门升堂", "你躲在屏风后看父亲升堂断案，惊堂木一拍，你的心也跟着一震。"),
                    ChildhoodEvent(10, "童生试", "你考中童生那天，母亲做了一桌菜，父亲只说了一句：这才刚开始。"),
                    ChildhoodEvent(14, "灾年的粥棚", "父亲开仓放粮，你在粥棚帮忙盛粥，第一次看见官字底下压着多少人命。")
                )
            )
            "江湖门派子弟" -> LifeBackground(
                origin = origin,
                homeNote = "武当山脚下的小院，院里一排木人桩，檐下挂着师父的旧剑。",
                family = listOf(
                    FamilyMember(surname + "铁山", "父亲", 44, "武当派俗家弟子", 76, "柳溪镇", "年轻时闯过江湖，如今在镇上开武馆，教孩子们扎马步。"),
                    FamilyMember("白素心", "母亲", 41, "医馆帮手", 87, "医馆", "会接骨治伤，江湖人打打杀杀，最后都得来她这里躺着。"),
                    FamilyMember("张松溪", "师父", 58, "武当派长老", 66, "山中古观", "太极剑使得出神入化，收你为徒只因一句话：这孩子眼里有静气。"),
                    FamilyMember(surname + "小侠", "弟弟", 10, "武馆学徒", 81, "柳溪镇", "整天缠着你比剑，输了就哭，哭完继续比。")
                ),
                childhood = listOf(
                    ChildhoodEvent(5, "扎马步", "父亲让你扎马步，头顶放一碗水，洒了就重来。你扎了一整个夏天。"),
                    ChildhoodEvent(10, "拜师武当", "你在真武大殿前磕了三个头，师父递给你一把木剑：先学会收剑。"),
                    ChildhoodEvent(14, "第一次下山", "师父带你下山行侠，你第一次明白，江湖不只有快意，还有人情。")
                )
            )
            "商贾世家" -> LifeBackground(
                origin = origin,
                homeNote = "临江府东街的大宅，门房、账房、库房一应俱全，库里堆着南货北货。",
                family = listOf(
                    FamilyMember(surname + "富贵", "父亲", 50, "商号东家", 70, "临江府", "白手起家做到府城大商号，逢人便说：我儿不必再吃我吃过的苦。"),
                    FamilyMember("金玉娘", "母亲", 46, "商号主母", 86, "临江府", "管着内宅与几处铺面，账目比账房先生还清楚。"),
                    FamilyMember("钱账房", "账房先生", 55, "账房", 62, "临江府", "在商号做了三十年账，算盘珠子一响，哪笔账有问题他立刻知道。"),
                    FamilyMember(surname + "明珠", "妹妹", 13, "商号小姐", 84, "临江府", "对行情天生敏感，十三岁就敢跟父亲争一笔买卖该不该做。")
                ),
                childhood = listOf(
                    ChildhoodEvent(6, "库房里的算盘", "你在库房里拨算盘玩，账房先生说：少东家这手，比我当年还快。"),
                    ChildhoodEvent(11, "第一次查账", "你查出一笔对不上的账，父亲当众夸你，也当众罚了做假账的伙计。"),
                    ChildhoodEvent(14, "商会的席位", "你第一次随父亲进商会，坐在末席听大佬们谈盐铁许可与漕运。")
                )
            )
            "王府子弟", "皇室宗亲" -> LifeBackground(
                origin = origin,
                homeNote = if (origin == "皇室宗亲") "京城宗人府旁的大宅，朱门金钉，出入皆有侍卫。"
                    else "临江府藩王府，亭台楼阁，属官侍卫环绕。",
                family = listOf(
                    FamilyMember(surname + "承乾", "父亲", 48, "藩王", 68, "临江府", "手握封地兵权，朝中眼线遍布，对你寄予厚望也严加管束。"),
                    FamilyMember(if (origin == "皇室宗亲") "萧皇后" else "萧王妃", "母亲", 44, "王妃", 88, "临江府", "出身将门，骑射俱佳，府中上下无人敢怠慢。"),
                    FamilyMember(surname + "承泽", "兄长", 21, "世子", 55, "临江府", "世子之位在身，与你既是手足，也是潜在的对手。"),
                    FamilyMember(if (origin == "皇室宗亲") "老太监禄全" else "老太监福全", "老仆", 63, "王府总管", 74, "临江府", "宫里出来的老人，朝堂风声他总能先知道半日。")
                ),
                childhood = listOf(
                    ChildhoodEvent(6, if (origin == "皇室宗亲") "宗人府玉牒" else "王府玉牒", "你的名字被写入玉牒那天，父亲说：生在天家，福祸同源。"),
                    ChildhoodEvent(11, "第一次进宫", "你随父亲进宫朝贺，远远看见龙椅，第一次明白权力的形状。"),
                    ChildhoodEvent(15, "夺嫡风声", "府中幕僚夜谈，你在门外听见自己的名字被提起，心跳如鼓。")
                )
            )
            else -> LifeBackground(
                origin = origin,
                homeNote = "柳溪镇上一户普通人家，日子平淡，邻里和睦。",
                family = listOf(
                    FamilyMember(surname + "长青", "父亲", 43, "镇民", 75, "柳溪镇", "靠手艺吃饭，为人实在。"),
                    FamilyMember("周慧娘", "母亲", 40, "镇民", 86, "住处", "操持家务，记性极好，镇上的人情往来都装在她心里。"),
                    FamilyMember(surname + "小禾", "妹妹", 12, "帮家里做活", 80, "住处", "活泼好动，总想跟着你去镇外看看。")
                ),
                childhood = listOf(
                    ChildhoodEvent(7, "溪边的夏天", "你在溪边摸鱼捉虾长大，柳溪镇的每条巷子都留着你的脚印。"),
                    ChildhoodEvent(12, "集市的热闹", "赶集的日子是你童年最亮的光，糖人、杂耍和说书人的惊堂木。")
                )
            )
        }
    }

    /**
     * Fill in family/childhood when they are missing. This is the old-save
     * compatibility path: saves written before these fields existed restore
     * with empty lists and get the household derived from their saved origin
     * and name, instead of losing the feature or crashing.
     */
    fun ensure(state: GameState) {
        // 身穿异客无亲无故，不派生本地家人（见 Reincarnation.kt）。
        if (state.rebirthPath == "body_cross") return
        if (state.family.isEmpty() || state.childhood.isEmpty()) {
            val derived = forOrigin(state.background, state.name)
            if (state.family.isEmpty()) state.family.addAll(derived.family)
            if (state.childhood.isEmpty()) state.childhood.addAll(derived.childhood)
        }
        state.family.forEach { fillEntityDefaults(it) }
    }

    /** Stable family id; matches the P1.1 relationship id for seamless migration. */
    fun stableId(member: FamilyMember): String =
        member.id.ifBlank { "family:" + member.relation }

    /** Fill P1.2 entity fields derived from age/occupation/relation when absent. */
    fun fillEntityDefaults(member: FamilyMember) {
        if (member.id.isBlank()) member.id = stableId(member)
        if (member.health < 0) member.health = when {
            !member.alive -> 0
            member.age >= 65 -> 62
            member.age >= 50 -> 74
            member.age <= 14 -> 88
            else -> 84
        }
        if (member.wealth < 0) member.wealth = when {
            !member.alive -> 0
            member.occupation.contains("行商") || member.occupation.contains("掌柜") -> 120
            member.occupation.contains("商人") -> 80
            member.occupation.contains("塾师") -> 35
            member.occupation.contains("猎户") || member.occupation.contains("农户") -> 30
            member.age <= 14 -> 2
            else -> 18
        }
        if (member.duty.isBlank()) member.duty = when {
            !member.alive -> "牌位供奉于家中"
            member.relation == "父亲" || member.relation == "母亲" -> "操持家计，照看家人"
            member.age <= 14 -> "帮家里做些力所能及的活"
            member.occupation.contains("祠堂") -> "看守祠堂与祖上残卷"
            else -> "以" + member.occupation + "贴补家用"
        }
        if (member.proficiency < 0) {
            member.proficiency = Skills.familyDefaultProficiency(member)
        }
        if (member.fatigue < 0) member.fatigue = when {
            !member.alive -> 0
            member.age >= 65 -> 25
            member.age <= 14 -> 15
            else -> 20
        }
        member.health = member.health.coerceIn(0, 100)
        member.wealth = member.wealth.coerceIn(0, 100000)
        member.fatigue = member.fatigue.coerceIn(0, 100)
    }

    fun encodeFamily(family: List<FamilyMember>): String =
        (listOf(VERSION) + family.map { member ->
            listOf(
                member.name, member.relation, member.age.toString(), member.occupation,
                member.affinity.toString(), member.location, member.note,
                if (member.alive) "1" else "0", member.visits.toString(),
                if (member.closenessRewarded) "1" else "0",
                stableId(member), member.health.toString(),
                member.wealth.toString(), member.duty,
                member.debt.toString(), member.lastGreetDay.toString(),
                member.lastHelpDay.toString(), member.lastCareDay.toString(),
                member.fatigue.toString(), member.lastSettledDay.toString(),
                member.proficiency.toString(),
                member.illness.toString(),
                if (member.married) "1" else "0"
            ).joinToString(FIELD_SEP) { escape(it) }
        }).joinToString(RECORD_SEP)

    /** Malformed or missing data decodes to an empty list; [ensure] then refills it. */
    fun decodeFamily(encoded: String?): List<FamilyMember> =
        records(encoded).mapNotNull { fields ->
            if (fields.size < 7) return@mapNotNull null
            val age = fields[2].toIntOrNull() ?: return@mapNotNull null
            val affinity = fields[4].toIntOrNull() ?: return@mapNotNull null
            if (fields[0].isBlank() || fields[1].isBlank()) return@mapNotNull null
            FamilyMember(
                name = fields[0], relation = fields[1], age = age.coerceIn(0, 150),
                occupation = fields[3], affinity = affinity.coerceIn(0, 100),
                location = fields[5].ifBlank { "住处" }, note = fields[6],
                // Saves written before interaction fields existed have only
                // 7 fields; a relative whose note says they passed away
                // must not come back as visitable.
                alive = fields.getOrNull(7)?.let { it != "0" }
                    ?: !(fields[6].contains("病逝") || fields[6].contains("已故")),
                visits = fields.getOrNull(8)?.toIntOrNull()?.coerceIn(0, 9999) ?: 0,
                closenessRewarded = fields.getOrNull(9) == "1",
                // P1.2 fields absent in older saves -> derived below.
                id = fields.getOrNull(10) ?: "",
                health = fields.getOrNull(11)?.toIntOrNull() ?: -1,
                wealth = fields.getOrNull(12)?.toIntOrNull() ?: -1,
                duty = fields.getOrNull(13) ?: "",
                debt = fields.getOrNull(14)?.toIntOrNull()?.coerceIn(0, 100000) ?: 0,
                lastGreetDay = fields.getOrNull(15)?.toLongOrNull() ?: -1,
                lastHelpDay = fields.getOrNull(16)?.toLongOrNull() ?: -1,
                lastCareDay = fields.getOrNull(17)?.toLongOrNull() ?: -1,
                fatigue = fields.getOrNull(18)?.toIntOrNull() ?: -1,
                lastSettledDay = fields.getOrNull(19)?.toLongOrNull() ?: -1,
                proficiency = fields.getOrNull(20)?.toIntOrNull()?.coerceIn(-1, 100000) ?: -1,
                illness = fields.getOrNull(21)?.toIntOrNull()?.coerceIn(0, 2) ?: 0,
                married = fields.getOrNull(22) == "1"
            ).also { fillEntityDefaults(it) }
        }

    fun encodeChildhood(childhood: List<ChildhoodEvent>): String =
        (listOf(VERSION) + childhood.map { event ->
            listOf(event.age.toString(), event.title, event.description)
                .joinToString(FIELD_SEP) { escape(it) }
        }).joinToString(RECORD_SEP)

    fun decodeChildhood(encoded: String?): List<ChildhoodEvent> =
        records(encoded).mapNotNull { fields ->
            if (fields.size < 3) return@mapNotNull null
            val age = fields[0].toIntOrNull() ?: return@mapNotNull null
            if (fields[1].isBlank()) return@mapNotNull null
            ChildhoodEvent(age.coerceIn(0, 150), fields[1], fields[2])
        }

    private fun records(encoded: String?): List<List<String>> {
        if (encoded.isNullOrBlank()) return emptyList()
        val parts = encoded.split(RECORD_SEP)
        if (parts.firstOrNull() != VERSION) return emptyList()
        return parts.drop(1).filter { it.isNotEmpty() }
            .map { record -> record.split(FIELD_SEP).map { unescape(it) } }
    }

    private fun escape(value: String): String = value
        .replace("\\", "\\\\")
        .replace(FIELD_SEP, "\\u001F")
        .replace(RECORD_SEP, "\\u001E")
        .replace("\n", "\\n")

    private fun unescape(value: String): String {
        if (!value.contains('\\')) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when {
                    value[i + 1] == '\\' -> { out.append('\\'); i += 2 }
                    value[i + 1] == 'n' -> { out.append('\n'); i += 2 }
                    value.startsWith("\\u001F", i) -> { out.append(FIELD_SEP); i += 6 }
                    value.startsWith("\\u001E", i) -> { out.append(RECORD_SEP); i += 6 }
                    else -> { out.append(c); i += 1 }
                }
            } else {
                out.append(c); i += 1
            }
        }
        return out.toString()
    }
}
