package com.wanshi.game

/**
 * P2.5 curated offline corpus management.
 *
 * This is an offline, rule-driven dialogue system, not a large-model
 * free-form conversation. Lines are pooled by occupation, region,
 * identity, personality, relationship and situation; selection is a
 * deterministic function of that state plus the caller's seed, so the
 * same state always yields the same line and unit tests can pin it.
 * Sensitive subjects never draw from the generic pools here: fact
 * gating (P2.3) and willingness (P1.4) run before this corpus, and
 * [forContext] itself refuses to invent specifics about them.
 */
object DialogueLibrary {
    private val lines = mapOf(
        "农户" to listOf(
            "今年雨水来得迟，田里的秧苗怕是要再等几日。","你若要买米，等秋收后价格会松些。","村口那条路昨夜被山洪冲坏了一截。",
            "地里活计看着简单，真做起来一天也闲不下来。","今年虫害比往年重，乡里几户人家都在想法子。",
            "你问收成？还得看接下来半个月的天色。","我家那头老牛最近不肯吃草，怕是病了。",
            "镇上新开的粮铺价钱高些，不过秤倒是公道。","农忙时节请短工，一天至少得管两顿饭。",
            "山脚那块地没人敢种，说是夜里常有怪声。","孩子想去县学，可家里还缺一笔束脩。",
            "庄稼人不怕辛苦，就怕忙了一年遇上天灾。","我听说南边在修水渠，若成了往后能省不少力。",
            "今年若能留些余粮，冬天就不用向人借粮了。","你若去河边，记得看着水势，近来涨得快。"
        ),
        "商贩" to listOf(
            "客官先看看货，价钱都能商量。","这批布是从南边来的，路上耽搁了半个月。","最近药材紧俏，收货价又涨了。",
            "做生意讲究回头客，一锤子买卖做不长久。","这几日过路客少，摊位钱却没少收。",
            "你要的货我未必有，先说清规格和数量。","账目我都记着，赊账也得有个期限。",
            "城里新出了告示，外地货入市要多一道验看。","这件东西来路清楚，你若不放心可以当面验货。",
            "别看今天便宜，过几日商队一走就未必买得到了。","我不怕你还价，就怕你问半天什么也不买。",
            "西街那家铺子最近换了东家，规矩也变了。","这年头运费比货钱还难算，路上风险太多。",
            "若是长期采买，我可以给你另算一份价。","听说北边商道不太平，几支商队都改走水路了。"
        ),
        "工匠" to listOf(
            "木料还没阴干，急着做容易变形。","这把刀能不能开刃，得看你要用在什么地方。","手艺活最忌赶工，尺寸差一分都不成。",
            "你先说用途，我才好挑合适的料子。","修旧物比做新物费心，拆开后才知道里面坏在哪儿。",
            "这活我能接，但工钱和交货日子得先说定。","铁料最近涨价，旧价钱做不了新活。",
            "做工要留余量，太紧太松都容易出问题。","学徒眼下手还生，精细活暂时不能交给他。",
            "若要赶在集日前拿货，今天就得定下尺寸。","我这门手艺是跟父亲学的，算起来做了三十多年。",
            "工具要常磨，钝了再好的料也做不出好东西。","你拿来的东西缺了关键零件，单靠修补不牢靠。",
            "工钱可以谈，但材料不能偷减。","后院堆着些边角料，你若不嫌弃可以看看。"
        ),
        "读书人" to listOf(
            "县学下月有一场月考，你可有意一试？","书读得多，不代表就懂得人情世故。","听说府城新来了位讲学先生。",
            "经义文章各有章法，初学者不妨先把字写端正。","我正抄一卷旧书，纸张不够，得再去买些。",
            "科举取士看文章，也看平日积累，临时抱佛脚终究有限。","县里新修了学舍，听说还缺几名教习。",
            "你若想识字，我可以先教你常用字，不必急着读经。",
            "这篇文章立意不错，只是论证还不够扎实。","近日有位游学先生路过，讲学时谈到了边地风俗。",
            "读书不是为了压过旁人，先要明白自己所求为何。",
            "我家中藏书不多，若有合适的旧书也愿意收。","县试的日子尚未定下，别轻信街头传言。",
            "文章写得再好，也得经得起事实推敲。","若有空闲，不妨去县学听一堂公开讲课。"
        ),
        "医者" to listOf(
            "先说症状，莫要自己乱抓药。","药性相冲，方子不能照着旁人的抄。","近来风寒多发，夜里记得添衣。",
            "看病要问清来由，不能只凭脸色下判断。","这味药眼下缺货，若非急用可以等两日。",
            "伤口若反复发热，恐怕不是简单的皮肉伤。","药材要辨真伪，发霉变色的万不可入药。",
            "我今日还要出诊，若等不及可以先去请村里的赤脚郎中。",
            "病人忌讳不少，但该问的病情还是得问清楚。","药方我写在纸上，煎煮的火候也要照着做。",
            "最近山里湿气重，关节疼的人多了起来。","有些病症拖不得，省下诊钱反倒可能花更多。",
            "我不敢保证药到病除，只能按症候一步步调方。","若是外伤，先把伤口清理干净再谈用药。",
            "镇上药柜的存货有限，大病还得去县城寻医。"
        ),
        "修士" to listOf(
            "灵气稀薄之地，修行更要讲究吐纳节律。","凡俗银钱在坊市未必好使，先问清规矩。","道途漫长，切莫因一时境界自乱心神。",
            "你若尚未引气入体，先别急着寻高阶功法。","灵石与银钱并非处处通兑，各地坊市规矩不同。",
            "山中夜里不太平，没把握就不要独自深入。","修行重根基，急于求成往往适得其反。",
            "坊市下旬有小型交换会，入场需验身份。","灵药采摘有时令，过了时候药性便会衰减。",
            "我只是路过此地，不代表附近就没有其他修士。","凡俗事务也有因果，修士不该随意践踏规矩。",
            "功法适不适合自己，比名头响不响亮重要。","最近附近灵气有些波动，尚不知是何缘故。",
            "若要寻师访道，先弄清对方门路与来历。","修为不足时，谨慎本身也是一种本事。"
        ),
        "旅人" to listOf(
            "我从东边来，沿途听说北境商道不太平。","前面有个渡口，天黑后就不再摆渡。","各地口音不同，问路最好找本地人。",
            "我走过不少地方，还是头一回见这里的集市这么早开门。",
            "官道上有处桥面松了，赶车最好绕行。","南边今年收成不错，沿路粮价比去年低些。",
            "我只在此地歇一晚，明早还要赶路。","客栈住满了，晚来的人恐怕得找民居借宿。",
            "路上遇见一支送亲队伍，吹吹打打走了半日。","若要去府城，搭商队比独自走官道稳妥。",
            "这附近的山路岔口多，第一次走很容易绕远。","我带的货不多，倒是听了不少沿途消息。",
            "过了前面的驿站，下一处补给点要走半天。","各地风俗不同，入村前最好先问问规矩。",
            "最近路上盘查严了，通行文书要放在顺手处。"
        ),
        "渔户" to listOf(
            "水面看着平静，水下有没有鱼还得下网才知道。","清早的鱼最活泛，过了晌午就难钓了。",
            "渔网破了个口子，今天得先补网再出船。","溪水涨的时候鱼往浅滩跑，退水时又钻回深潭。",
            "打鱼看天吃饭，风大浪急的日子只能守在岸边。","我家祖辈都在这条溪上讨生活，水性是打小练的。",
            "鱼价随集市人气走，赶集日总能多卖几文。","夜里下网要留神，暗礁边上最容易挂网。"
        ),
        "药农" to listOf(
            "药圃里的苗怕旱也怕涝，得天天看着。","采药讲究时令，早采药性不足，晚采又老了。",
            "山里的草药认不准千万别入口，长得像的毒草不少。","今年雨水足，药材长势比往年好些。",
            "晒药要挑晴天，阴干的药性又不一样。","药农靠山吃饭，可山里的东西也不能采绝了。",
            "镇上医馆收药看品相，碎叶烂根的价钱差一半。","孩子读书要钱，我这药圃就是一家子的指望。"
        ),
        "猎户" to listOf(
            "山里下套要看兽道，乱放只会白忙活。","这季节野兽膘肥，皮毛也最厚实。",
            "猎户进山先看风向，逆风才不会惊了猎物。","弓弦受潮就没了力道，得时常保养。",
            "山深处我也不敢乱闯，有些地方是猛兽的领地。","打猎不能贪多，留着种兽明年才有得打。",
            "兽皮要趁新鲜硝制，拖久了就发臭。","雪天好追踪，可也最容易迷路。"
        ),
        "县城商贩" to listOf(
            "县城铺面租金年年涨，薄利也得硬撑着。","衙门告示贴出来之前，行情总先动一动。",
            "县里大户采买讲究账期，小本生意周转最难。","这批货过县卡验看时耽搁了两日。",
            "青河县集日人多，平日就靠老主顾撑着。","价钱我报的是实价，县城里比价容易得很。"
        ),
        "府城商贩" to listOf(
            "府城码头船一到，货价就跟着晃。","临江府商行规矩严，赊账要有人作保。",
            "府城里眼线多，进货出货都得留个心眼。","这趟货走水路，运费省些，日子却没准头。",
            "大商行压价狠，我们小铺子只能靠货真。","府城夜市散得晚，收摊回家都半夜了。"
        ),
        "边塞商贩" to listOf(
            "边塞做买卖，先看关口放不放行。","这批皮货是跟牧民换的，成色你自己验。",
            "风沙天商队停摆，货压在手里干着急。","边军盘查严，来路不清的货我一概不碰。",
            "塞外价钱随季节走，入冬前最紧俏。","跑边塞的命都拴在路上，赚的是辛苦钱。"
        ),
        "渔港商贩" to listOf(
            "渔船靠岸的时辰没准，收鱼得守着码头等。","海货讲究新鲜，离水半日价钱就跌一半。",
            "盐价一涨，腌鱼的成本跟着涨。","风浪大的日子船不出港，铺子里就没货。",
            "东海渔港人杂，秤上最忌做手脚。","这批干货晒得透，存到冬天也不坏。"
        ),
        "边军守卒" to listOf(
            "守塞的日子就是巡哨、操练、等换防。","夜里烽火台有动静，全营都得起来。",
            "军饷迟发的时候，弟兄们就靠家书撑着。","塞外风硬，站一班岗脸都吹裂了。",
            "没有军令，谁也不能擅自出关。","我这条命是边塞的，家里就盼我平安回去。"
        ),
        "药谷医者" to listOf(
            "药谷的药材讲究采摘时辰，差一个时辰药性就变。","谷里规矩：救人先问症，不问来历。",
            "这味药谷外难寻，你且珍惜着用。","医者手里是命，方子错一味都不行。",
            "南疆湿热，瘴气重的时候病人最多。","学医先学认药，认错一味就是害人。"
        ),
        "采药人" to listOf(
            "进山采药先看天，雨后崖壁最滑。","好药都在险处，采药人拿命换钱。",
            "这株年份够了，再留一年药性更足。","山里毒虫多，裤脚扎紧再走。",
            "药商压价狠，可我们不卖又存不住。","祖辈传的药路，外人我不带。"
        ),
        "船老大" to listOf(
            "行船看水看风，经验比胆子管用。","这段水道暗礁多，夜里我绝不开船。",
            "船工的工钱按航程算，风浪耽搁不扣钱。","货装多少有讲究，超载翻船不是玩笑。",
            "江上讨生活，敬水也敬命。","靠岸先补淡水，再谈下一趟买卖。"
        ),
        "化形妖修" to listOf(
            "山中修行岁月长，人间烟火倒也新鲜。","我不害人，你也莫要招惹山里的生灵。",
            "化形不易，根基比皮相重要。","灵气汇聚之地，自有生灵守着。",
            "人修有门派，妖修靠机缘，各走各的道。","夜里山中不太平，没事早些回村。"
        ),
        "修士商贩" to listOf(
            "坊市规矩先说清：灵石结算，概不赊欠。","这批灵材来路有坊市印记，你大可放心验看。",
            "凡俗银钱换灵石要看当日牌价，涨跌无常。","没有身份玉牌的散修，只能在外围摊位转转。",
            "灵药讲究年份，年份差一年价钱差一截。","坊市里莫要显露财货，出了坊市更要小心。",
            "我只做正经买卖，来路不明的东西不收。","下旬有小型交换会，好东西多半在那时露面。"
        )
    )

    private val friendly = listOf("你来了？坐下说吧。","这阵子倒常听人提起你。","有事尽管说，能帮的我会帮。")
    private val guarded = listOf("你找我有什么事？","此事我不便多说。","我还有事要忙，长话短说吧。")
    private val cold = listOf("我们之间没什么好谈的。","你还是去问别人吧。","我不想再提上回的事。")

    // ---- P2.5 state dimensions ----

    /** Everything corpus selection is allowed to depend on. */
    data class CorpusContext(
        val occupation: String,
        val region: String,
        val identity: String,
        val personality: String,
        val relationship: String,
        val situation: String,
        val location: String,
        val intent: DialogueIntent = DialogueIntent.CHAT,
        val topic: String = "",
        val wealthTier: String = "温饱"
    )

    private val regionLines = mapOf(
        "柳溪镇" to listOf(
            "柳溪镇不大，谁家有个动静，不出半日半镇子都知道。",
            "镇上日子安稳，就是消息传得慢些。",
            "溪边柳树又抽芽了，镇上人还是老样子过日子。"
        ),
        "青河县" to listOf(
            "县城里规矩多，衙门、商行、坊市各有各的门道。",
            "青河县比镇上热闹，价钱也比镇上高些。",
            "县里消息灵通，可真假也更难分辨。"
        ),
        "临江府" to listOf(
            "临江府码头人来人往，商行林立，水深得很。",
            "府城里说话做事都得留三分余地。",
            "江上船只日夜不停，府城的夜市也开得晚。"
        ),
        "山野" to listOf(
            "山里清静，就是路不好走，天黑前得找好落脚处。",
            "野地里说话不用避人，可也得提防野兽。",
            "山风一吹，什么烦心事都淡了些。"
        ),
        "坊市" to listOf(
            "坊市里鱼龙混杂，眼睛放亮些总没错。",
            "这里的东西讲究来历和年份，凡俗眼光看不准。",
            "坊市开市有定时，错过了就得等下一回。"
        )
    )

    private val identityLines = mapOf(
        "乡里人" to listOf(
            "乡里乡亲的，有事招呼一声便是。",
            "咱庄户人家，日子就是一锄头一锄头刨出来的。"
        ),
        "行商" to listOf(
            "走南闯北惯了，见人先看三分脸色。",
            "买卖人讲究和气，话不说死，路才走得宽。"
        ),
        "读书人" to listOf(
            "读书人说话讲究分寸，不敢妄言。",
            "圣贤书里的话，落到日子里又是另一回事。"
        ),
        "医者" to listOf(
            "医者看人先看气色，你今日精神倒还好。",
            "身体是本钱，忙什么也别忘了歇息。"
        ),
        "修士" to listOf(
            "修行之人看重因果，话出口便收不回。",
            "凡俗烟火我也不全然躲开，只是自有分寸。"
        ),
        "手艺人" to listOf(
            "手艺人靠手吃饭，话说得再好不如活做得好。",
            "我这双手比嘴利索，有事直说便是。"
        )
    )

    private val personalityLines = mapOf(
        "谨慎" to listOf(
            "这事我得想想，不能随口应承。",
            "话先说在前头，我只讲我确知的。"
        ),
        "爽直" to listOf(
            "我说话直，你别往心里去。",
            "有话直说，绕弯子我不习惯。"
        ),
        "温和" to listOf(
            "慢慢说，不急，坐下喝口水。",
            "都是乡里乡亲的，和气些好。"
        ),
        "寡言" to listOf(
            "嗯。",
            "……你说，我听着。"
        ),
        "热心" to listOf(
            "这事包在我身上，能帮的我一定帮。",
            "你来找我算是找对人了，咱们慢慢想办法。"
        )
    )

    private val relationshipLines = mapOf(
        "陌生" to listOf("你我素不相识，先说清来意吧。", "阁下是？恕我眼拙。"),
        "点头之交" to listOf("哦，是你啊，今日怎么有空过来？", "见过几面，也算面熟了。"),
        "相识" to listOf("你来了，近来可好？", "咱们也算熟人了，有话直说。"),
        "熟络" to listOf("你小子总算想起我了，坐坐坐。", "跟我就别客套了，说吧，什么事？"),
        "亲近" to listOf("你来了就好，我正惦记着你呢。", "自家人不说两家话，坐下慢慢聊。"),
        "至亲至信" to listOf("你我之间，还有什么不能说的。", "你一来，我这心里就踏实了。"),
        "推心置腹" to listOf("有些话我只跟你说，你听了别往外传。", "你既问起，我便不瞒你。"),
        "交恶" to listOf("哼，你还有脸来。", "我跟你没什么好说的。"),
        "心怀怨恨" to listOf("上回的事我还没忘，你今日又想做什么？", "话先说清，免得又生出误会。")
    )

    private val situationLines = mapOf(
        "清晨" to listOf("一大早的，你倒是勤快。", "晨光正好，正适合说正事。"),
        "白日" to listOf("这会儿正忙，你长话短说。", "白日里人多眼杂，有些话不便细说。"),
        "傍晚" to listOf("天快黑了，有事抓紧说。", "忙了一天，总算能喘口气了。"),
        "夜里" to listOf("夜深了，你怎么这时候过来？", "夜里安静，正好说些白日不便说的话。"),
        "疲惫" to listOf("我今日实在乏了，话说短些吧。", "眼皮都打架了，你挑要紧的说。"),
        "心情低落" to listOf("我今日心里不痛快，话说重了你别介意。", "唉，你先坐吧，我缓一缓。"),
        "心情不错" to listOf("今日心情好，你有什么事尽管说。", "哈哈，你来得巧，我正高兴着呢。")
    )

    private val sensitiveMarkers = listOf(
        "玄色印记", "账册", "货单", "印记药材", "秘密", "私事", "幕后", "收货人"
    )

    /** Region bucket for a world location. */
    fun regionOf(location: String): String = when (location) {
        "青河县" -> "青河县"
        "临江府" -> "临江府"
        "修仙坊市", "静室" -> "坊市"
        Regions.NORTH -> "北境"
        Regions.SOUTH -> "南疆"
        Regions.EAST -> "东海"
        "山林", "溪边", "山中古观", "镇外田地" -> "山野"
        else -> "柳溪镇"
    }

    /** Social identity bucket, from occupation and standing. */
    fun identityOf(person: PersonState): String = when (person.occupation) {
        "商贩", "修士商贩", "旅人", "边塞商贩", "渔港商贩" -> "行商"
        "边军守卒" -> "边军"
        "药谷医者" -> "医者"
        "采药人" -> "采药人"
        "船老大" -> "船家"
        "读书人" -> "读书人"
        "医者" -> "医者"
        "修士" -> "修士"
        "工匠" -> "手艺人"
        else -> "乡里人"
    }

    /** Stable personality per NPC id: same person, same temperament. */
    fun personalityOf(person: PersonState): String {
        // P4.9: 百州 NPC 性格由引擎人设框架锁定。
        Regions.personaOf(person)?.let { return it.personality }
        val pool = listOf("谨慎", "爽直", "温和", "寡言", "热心")
        return pool[Math.floorMod(person.id.hashCode(), pool.size)]
    }

    /** Situation bucket from clock and the NPC's own state. */
    fun situationOf(state: GameState, person: PersonState): String = when {
        person.fatigue >= 75 -> "疲惫"
        person.mood < 25 -> "心情低落"
        person.mood >= 80 -> "心情不错"
        state.hour in 5..7 -> "清晨"
        state.hour in 18..20 -> "傍晚"
        state.hour >= 21 || state.hour <= 3 -> "夜里"
        else -> "白日"
    }

    fun contextOf(
        state: GameState, person: PersonState,
        relationship: RelationshipState?,
        intent: DialogueIntent, topic: String
    ): CorpusContext = CorpusContext(
        occupation = person.occupation,
        region = regionOf(state.location),
        identity = identityOf(person),
        personality = personalityOf(person),
        relationship = relationship?.label() ?: affinityTier(person.affinity),
        situation = situationOf(state, person),
        location = state.location,
        intent = intent,
        topic = topic.trim(),
        wealthTier = DialogueCorpusPack.wealthTier(person.wealth)
    )

    /**
     * Deterministic state hash: identical context + seed always picks
     * the same line; changing any dimension re-rolls the selection.
     */
    fun stateHash(context: CorpusContext, seed: Int): Int {
        var hash = seed
        listOf(
            context.occupation, context.region, context.identity,
            context.personality, context.relationship, context.situation,
            context.location, context.intent.name, context.topic
        ).forEach { hash = hash * 31 + it.hashCode() }
        return hash
    }

    private fun pick(pool: List<String>, hash: Int, salt: Int): String =
        pool[Math.floorMod(hash + salt * 7919, pool.size)]

    /**
     * State-driven corpus line. Composition is relationship opening +
     * one dimension flavour (region/identity/personality/situation,
     * chosen by hash) + occupation line, so replies visibly differ by
     * who/where/how-close. Sensitive subjects get a guarded non-answer:
     * specifics belong to FactGate, never to the generic corpus.
     */
    fun forContext(context: CorpusContext, seed: Int): String {
        if (sensitiveMarkers.any { context.topic.contains(it) }) {
            val guardedPool = listOf(
                "这事我不便多说，你也莫要四处打听。",
                "我知道的有限，不敢乱讲，怕误了你的事。",
                "这种事，知道得越少越安稳。"
            )
            return pick(guardedPool, stateHash(context, seed), 0)
        }
        val hash = stateHash(context, seed)
        val opening = relationshipLines[context.relationship]
            ?.let { pick(it, hash, 1) }
        val flavourPool = when (Math.floorMod(hash, 4)) {
            0 -> regionLines[context.region]
            1 -> identityLines[context.identity]
            2 -> personalityLines[context.personality]
            else -> situationLines[context.situation]
        }
        val flavour = flavourPool?.let { pick(it, hash, 2) }
        val occupationLine = DialogueCorpusPack.select(
            occupation = context.occupation,
            region = context.region,
            relationship = context.relationship,
            situation = context.situation,
            seed = hash,
            topic = context.topic,
            wealthTier = context.wealthTier,
            personality = context.personality
        ) ?: forOccupation(context.occupation, hash)
        val renderedLine = DialogueTemplates.fill(occupationLine, place = context.location)
        return listOfNotNull(opening, flavour, renderedLine)
            .distinct().joinToString(" ")
    }

    fun forOccupation(occupation: String, seed: Int): String {
        // Unknown occupations fall back to traveller lines, never to a
        // flattening of every pool (which leaked other trades' facts).
        val pool = lines[occupation] ?: lines.getValue("旅人")
        return pool[Math.floorMod(seed, pool.size)]
    }

    fun forPerson(person: PersonState, seed: Int): String {
        val context = CorpusContext(
            occupation = person.occupation,
            region = regionOf(person.location),
            identity = identityOf(person),
            personality = personalityOf(person),
            relationship = affinityTier(person.affinity),
            situation = when {
                person.fatigue >= 75 -> "疲惫"
                person.mood < 25 -> "心情低落"
                person.mood >= 80 -> "心情不错"
                else -> "白日"
            },
            location = person.location,
            wealthTier = DialogueCorpusPack.wealthTier(person.wealth)
        )
        return forContext(context, seed)
    }

    fun forTopic(person: PersonState, topic: String, seed: Int): String {
        val normalized = topic.trim()
        if (sensitiveMarkers.any { normalized.contains(it) }) {
            return forContext(
                CorpusContext(
                    occupation = person.occupation,
                    region = regionOf(person.location),
                    identity = identityOf(person),
                    personality = personalityOf(person),
                    relationship = affinityTier(person.affinity),
                    situation = "白日",
                    location = person.location,
                    topic = normalized
                ), seed
            )
        }
        val curated = DialogueCorpusPack.select(
            occupation = person.occupation,
            region = regionOf(person.location),
            relationship = affinityTier(person.affinity),
            situation = "市集",
            seed = seed,
            topic = normalized,
            wealthTier = DialogueCorpusPack.wealthTier(person.wealth),
            personality = personalityOf(person)
        )
        if (curated != null) return curated
        val pool = when {
            normalized.contains("消息") || normalized.contains("新鲜事") ->
                listOf("近来镇上确有些新消息，不过真假还得再核实。", "这几日往来的人多了，听到的说法也不完全一样。", "若想打听确切消息，最好再问问常在外走动的人。")
            normalized.contains("生意") || normalized.contains("买卖") || normalized.contains("价") ->
                when (person.occupation) {
                    "商贩", "修士商贩" -> listOf("做买卖先看货源，再看销路，压货太多反而周转不开。", "价钱会随时节和来货变化，今天的行情不能当成明天的准数。", "若是长期往来，货量稳定比一时压价更重要。")
                    "工匠" -> listOf("接活前要把材料、工期和工钱说清，免得事后生出争执。", "眼下手艺活不算少，只是好材料不容易寻。", "若你有合用的材料，我倒可以谈谈加工的价钱。")
                    else -> listOf("这阵子大家花钱都谨慎，能省的地方尽量省些。", "镇上的买卖离不开收成和商路，哪头有变化都会传过来。", "我不常做生意，具体行情还得问铺子里的人。")
                }
            normalized.contains("近况") || normalized.contains("可好") ->
                listOf("日子还是照常过，只是每天都有些琐碎事情要忙。", "最近还算平顺，暂时没有什么大事。", "有劳挂念，眼下尚能应付。")
            else -> listOf("你说的这件事，我得想一想。", "这话题倒有些意思，你不妨再说具体些。", "我知道的也有限，不敢随意给你下定论。")
        }
        return pool[Math.floorMod(seed, pool.size)] + " " + forPerson(person, seed + 11)
    }

    /** Human-readable relationship tier, shared by people/family UI. */
    fun affinityTier(affinity: Int): String = when {
        affinity >= 90 -> "至亲至信"
        affinity >= 70 -> "亲近"
        affinity >= 40 -> "熟络"
        affinity >= 20 -> "相识"
        affinity >= 5 -> "点头之交"
        affinity <= -10 -> "交恶"
        else -> "陌生"
    }

    fun occupations(): Set<String> = lines.keys
    fun totalLines(): Int = lines.values.sumOf { it.size } +
        regionLines.values.sumOf { it.size } +
        identityLines.values.sumOf { it.size } +
        personalityLines.values.sumOf { it.size } +
        relationshipLines.values.sumOf { it.size } +
        situationLines.values.sumOf { it.size } +
        friendly.size + guarded.size + cold.size + DialogueCorpusPack.entries.size

    /** Pool sizes per dimension, for corpus coverage checks. */
    fun poolSizes(): Map<String, Int> = mapOf(
        "occupation" to lines.values.sumOf { it.size },
        "region" to regionLines.values.sumOf { it.size },
        "identity" to identityLines.values.sumOf { it.size },
        "personality" to personalityLines.values.sumOf { it.size },
        "relationship" to relationshipLines.values.sumOf { it.size },
        "situation" to situationLines.values.sumOf { it.size },
        "curated" to DialogueCorpusPack.entries.size
    )
}
