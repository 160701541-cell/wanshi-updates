package com.wanshi.game

/**
 * 职业职位统一表（线31职业，基线 ffc5ed2）。
 *
 * 根因：NPC 职业是 [PersonState.occupation] 裸字符串，消费方各写一份
 * when 且覆盖不一致——19 名具名 NPC 里边塞商贩/药谷医者/渔港商贩/
 * 化形妖修时薪落 else=0（财富 2600/900/5200 却无账本收入）、
 * PopulationPool 六原型（江湖人/剑客/隐士/皇帝/王爷/尚书）活动泛称、
 * 非营业时段落「柳溪镇」瞬移、Crowd 选模靠 contains 猜（猎户/渔户/
 * 工匠/边军守卒全落书生、医者落老者）。玩家侧更无打工入口，
 * 白身只能摆摊（本钱 50 两）或读书修炼，短工营生不存在。
 *
 * 本表是唯一真相源：收入/活动/归属地/场景选模/玩家打工同表派生，
 * 不新增存档字段。旧时薪逐值保留防经济漂移（农渔药猎 1、商贩医者
 * 县城商贩 2、工匠府城商贩 3、修士商贩 4，其余旧 0 仍 0）；
 * 新增时薪只补表外四职业，按既有财富档对齐：边塞商贩（2600）3、
 * 渔港商贩（5200）3、药谷医者（900，医者 600 为 2）2、
 * 化形妖修 0（妖族不以银钱营生，明示非漏填）。
 * 皇帝/王爷/尚书时薪 0：俸禄走 Court 账，不在此凭空发钱。
 */
object Professions {

    enum class Track { FARM, TRADE, SCHOLAR, HUNT, CRAFT, MEDICINE, SECT, COURT, JIANGHU, NONE }

    data class ProfessionDef(
        val name: String,
        val track: Track,
        /** NPC 每工作时辰收入（两）；8..17 时除午休共 8 时。 */
        val hourlyIncome: Int,
        /** 营业/劳作地点（与 ActionRules.scheduledLocation 营业分支一致）。 */
        val workplace: String,
        /** 非营业时段归属地：本地职业柳溪镇，区域职业留在本区域不瞬移。 */
        val region: String,
        /** 场景选模（Crowd.Role），替代 contains 猜测。 */
        val role: Crowd.Role,
        /** 衣着层 0粗布 1细布 2绸缎 3锦袍/法衣；住所层同序。 */
        val dressTier: Int,
        val housingTier: Int,
        val gate: String,
        val morning: String,
        val work: String,
        val afternoon: String
    )

    private fun def(
        name: String, track: Track, hourly: Int, workplace: String, region: String,
        role: Crowd.Role, dress: Int, housing: Int, gate: String,
        morning: String, work: String, afternoon: String
    ) = ProfessionDef(name, track, hourly, workplace, region, role, dress, housing, gate, morning, work, afternoon)

    val TABLE: List<ProfessionDef> = listOf(
        // ---- 柳溪镇本地九职业（旧时薪/旧活动文案逐字保留）----
        def("农户", Track.FARM, 1, "镇外田地", "柳溪镇", Crowd.Role.FARMER, 0, 0, "出身或置田",
            "去田间查看农活", "在田间劳作", "继续农事"),
        def("渔户", Track.FARM, 1, "溪边", "柳溪镇", Crowd.Role.FARMER, 0, 0, "临水而居",
            "整理渔网、准备出船", "在溪河撒网捕鱼", "收网、整理渔获"),
        def("药农", Track.MEDICINE, 1, "镇外田地", "柳溪镇", Crowd.Role.FARMER, 0, 0, "药学入门",
            "查看药圃与草药长势", "照料药田、采收药材", "晾晒药材、整理药圃"),
        def("猎户", Track.HUNT, 1, "山林", "柳溪镇", Crowd.Role.JIANGHU, 0, 0, "弓具齐备",
            "检查猎具、准备进山", "在山林布置猎套", "收拾猎获、返回镇上"),
        def("商贩", Track.TRADE, 2, "集市", "柳溪镇", Crowd.Role.VENDOR, 1, 1, "摆摊本钱50两",
            "整理货物、准备开市", "在集市经营摊铺", "招呼客人与盘点"),
        def("工匠", Track.CRAFT, 3, "作坊", "柳溪镇", Crowd.Role.FARMER, 1, 1, "拜师学艺",
            "整理工具与材料", "接活做工", "继续手艺活"),
        def("读书人", Track.SCHOLAR, 0, "书斋", "柳溪镇", Crowd.Role.SCHOLAR, 1, 1, "识字≥20（靠功名津贴）",
            "晨读", "读书或授课", "访友或研读"),
        def("医者", Track.MEDICINE, 2, "医馆", "柳溪镇", Crowd.Role.SCHOLAR, 1, 1, "药学≥30",
            "整理药柜", "坐堂问诊", "出诊或采买药材"),
        def("修士", Track.SECT, 0, "静室", "柳溪镇", Crowd.Role.CULTIVATOR, 2, 2, "测灵根拜门（靠宗门月例）",
            "晨间吐纳", "修炼或外出办事", "修炼、访友或处理委托"),
        // ---- 区域十职业（前四为旧表外补齐时薪）----
        def("修士商贩", Track.SECT, 4, "修仙坊市", "修仙坊市", Crowd.Role.CULTIVATOR, 2, 2, "修为入门+坊市摊位",
            "清点灵材、备好摊位", "在坊市经营灵材摊位", "与同道互通有无"),
        def("县城商贩", Track.TRADE, 2, "青河县", "青河县", Crowd.Role.VENDOR, 1, 1, "商会会员或产业tier≥2",
            "清点粮木、准备开市", "在县城经营铺面", "盘点账目、联络货源"),
        def("府城商贩", Track.TRADE, 3, "临江府", "临江府", Crowd.Role.VENDOR, 2, 2, "产业tier≥3",
            "查看府城行情", "在府城打理生意", "宴请同行、谈大宗买卖"),
        def("边塞商贩", Track.TRADE, 3, "北境边塞", "北境边塞", Crowd.Role.VENDOR, 1, 1, "边贸路引",
            "清点皮货马匹", "在边塞互市做买卖", "与军需官核对账目"),
        def("边军守卒", Track.COURT, 0, "北境边塞", "北境边塞", Crowd.Role.OFFICIAL, 1, 1, "投军（军饷另账）",
            "晨操点卯", "戍守烽火台、巡查边墙", "操练军阵、修缮器械"),
        def("药谷医者", Track.MEDICINE, 2, "南疆药谷", "南疆药谷", Crowd.Role.SCHOLAR, 1, 1, "药学≥50",
            "查看百草堂药材", "坐堂诊治、配制药引", "进谷采药、炮制药材"),
        def("采药人", Track.MEDICINE, 0, "南疆药谷", "南疆药谷", Crowd.Role.FARMER, 0, 0, "药学入门（靠卖药）",
            "背起药篓进谷", "在药谷采挖草药", "晾晒分拣今日药材"),
        def("渔港商贩", Track.TRADE, 3, "东海渔港", "东海渔港", Crowd.Role.VENDOR, 2, 2, "渔港收购行市",
            "等渔船靠岸收货", "在渔港收购海货", "发运珍珠海产往府城"),
        def("船老大", Track.TRADE, 0, "东海渔港", "东海渔港", Crowd.Role.FARMER, 1, 1, "自有船只（靠船运分成）",
            "查看潮汐、检修船只", "带后生出海捕鱼", "修补渔网、结算鱼获"),
        def("化形妖修", Track.JIANGHU, 0, "山林", "山林", Crowd.Role.CULTIVATOR, 2, 1, "妖族化形（不以银钱营生）",
            "巡视山林领地", "守山林、吐纳修炼", "查看兽群动向"),
        // ---- 人口池六原型（时薪 0 明示：俸禄/江湖收入不走时薪账）----
        def("江湖人", Track.JIANGHU, 0, "柳溪镇", "柳溪镇", Crowd.Role.JIANGHU, 1, 0, "江湖声望",
            "打听江湖消息", "在江湖上行走办事", "与同道切磋联络"),
        def("剑客", Track.JIANGHU, 0, "柳溪镇", "柳溪镇", Crowd.Role.JIANGHU, 1, 0, "剑术入门",
            "晨起练剑", "行走江湖、接委托", "磨剑养气"),
        def("隐士", Track.SCHOLAR, 0, "山林", "山林", Crowd.Role.ELDER, 1, 1, "避世隐居",
            "采菊东篱、读书抚琴", "隐居山林、不问世事", "访友清谈"),
        def("皇帝", Track.COURT, 0, "临江府", "临江府", Crowd.Role.OFFICIAL, 3, 3, "天命所归（俸禄走国库）",
            "早朝听政", "批阅奏章、临朝理政", "召见重臣议事"),
        def("王爷", Track.COURT, 0, "临江府", "临江府", Crowd.Role.OFFICIAL, 3, 3, "宗室分封（俸禄走宗人府）",
            "查看封地文书", "打理王府与封地事务", "宴客议事"),
        def("尚书", Track.COURT, 0, "临江府", "临江府", Crowd.Role.OFFICIAL, 2, 2, "科举入仕（俸禄走Court账）",
            "赴衙点卯", "在部衙处理公务", "批阅公文、召见属吏"),
        def("孩童", Track.NONE, 0, "柳溪镇", "柳溪镇", Crowd.Role.CHILD, 0, 0, "未成年",
            "跟着大人起身", "玩耍或帮家里打下手", "午睡后玩耍")
    )

    fun defOf(occupation: String): ProfessionDef? = TABLE.firstOrNull { it.name == occupation }

    /** 时薪：未知职业 0，与旧 else 分支一致，不凭空发钱。 */
    fun hourlyIncome(occupation: String): Int = defOf(occupation)?.hourlyIncome ?: 0

    /** 非营业归属地：未知职业回柳溪镇（旧默认），区域职业不瞬移。 */
    fun regionOf(occupation: String): String = defOf(occupation)?.region ?: "柳溪镇"

    /** 场景选模：表内职业查表，未知走旧 contains 兜底（僧/掌柜/官差等）。 */
    fun roleOf(occupation: String): Crowd.Role = defOf(occupation)?.role ?: when {
        occupation.contains("修士") || occupation.contains("妖修") -> Crowd.Role.CULTIVATOR
        occupation.contains("商") || occupation.contains("掌柜") -> Crowd.Role.VENDOR
        occupation.contains("农") || occupation.contains("匠") -> Crowd.Role.FARMER
        occupation.contains("医") || occupation.contains("郎中") -> Crowd.Role.SCHOLAR
        occupation.contains("官") || occupation.contains("差") || occupation.contains("军") -> Crowd.Role.OFFICIAL
        occupation.contains("僧") -> Crowd.Role.MONK
        occupation.contains("猎") || occupation.contains("侠") || occupation.contains("剑") -> Crowd.Role.JIANGHU
        else -> Crowd.Role.SCHOLAR
    }

    /**
     * 时段活动文案（单源）：5..7 晨、8..11 上午、14..17 下午；
     * 商贩集市日上午文案与旧版逐字一致。未知职业用旧泛称。
     */
    fun activityOf(occupation: String, hour: Int, marketDay: Boolean): String {
        val d = defOf(occupation)
        return when (hour) {
            in 5..7 -> d?.morning ?: "开始一天的事务"
            in 8..11 -> if (occupation == "商贩" && marketDay) "集市日摊前人来人往"
                else d?.work ?: "处理日常事务"
            in 14..17 -> d?.afternoon ?: "处理个人事务"
            else -> "处理私事"
        }
    }

    // ---- 职位（村职/宗门职级设计值，进包真机验收前不算已玩到）----

    data class PostDef(
        val name: String, val dailySilver: Int,
        val minReputation: Int, val minLiteracy: Int, val minExamRank: Int,
        val promoteTo: String
    )

    val VILLAGE_POSTS: List<PostDef> = listOf(
        PostDef("更夫", 3, 30, 0, 0, "保长"),
        PostDef("保长", 4, 45, 10, 0, "里正"),
        PostDef("里正", 6, 55, 20, 0, "村长"),
        PostDef("村长", 8, 65, 25, 1, "衙役/主簿（县试）"),
        PostDef("私塾先生", 10, 50, 45, 1, "县学训导"),
        PostDef("衙役", 8, 40, 10, 0, "捕头"),
        PostDef("捕头", 12, 55, 15, 0, "典史"),
        PostDef("主簿", 12, 50, 35, 1, "县丞（入仕）"),
        PostDef("典史", 14, 60, 25, 1, "县丞（入仕）")
    )

    val SECT_POSTS: List<PostDef> = listOf(
        PostDef("杂役弟子", 2, 0, 0, 0, "外门弟子（贡献≥100）"),
        PostDef("外门弟子", 5, 0, 0, 0, "内门弟子（贡献≥500+修为门槛）"),
        PostDef("内门弟子", 12, 0, 0, 0, "执事（贡献≥1500）"),
        PostDef("执事", 25, 0, 0, 0, "长老（贡献≥4000+境界门槛）"),
        PostDef("长老", 60, 0, 0, 0, "掌门（宗门大比/推举）"),
        PostDef("掌门", 120, 0, 0, 0, "—")
    )

    /** 玩家当前职位派生（不新增存档字段）：官职>宗门>产业>功名>商会>出身。 */
    fun playerTitle(state: GameState): String = when {
        state.courtRank >= 1 -> Court.rankLabel(state)
        state.sectRank >= 1 && state.sectId.isNotEmpty() ->
            SECT_POSTS[(state.sectRank - 1).coerceIn(0, SECT_POSTS.lastIndex)].name
        state.villagePost.isNotEmpty() -> state.villagePost
        state.businessTier >= 1 ->
            Business.TIERS[state.businessTier.coerceIn(0, Business.TIERS.lastIndex)] +
                if (state.businessType.isNotEmpty()) "·" + state.businessType else ""
        state.examRank >= 1 -> Civics.rankLabel(state)
        state.guildMember -> "商会会员"
        else -> Origins.defOf(state.background)?.name ?: "白身"
    }

    /** 当前声望/识字/功名下可争取的村职（职位查询展示用）。 */
    fun eligibleVillagePosts(state: GameState): List<PostDef> = VILLAGE_POSTS.filter {
        state.reputation >= it.minReputation && state.literacy >= it.minLiteracy &&
            state.examRank >= it.minExamRank
    }

    // ---- 玩家打工（短工营生）：同表时薪×4时辰，地点/门槛/体力真实约束 ----

    data class JobDef(
        val keyword: String, val occupation: String, val workplace: String,
        val skill: String, val gate: (GameState) -> String?
    )

    val JOBS: List<JobDef> = listOf(
        JobDef("农活", "农户", "镇外田地", Skills.GATHER) { null },
        JobDef("渔活", "渔户", "溪边", Skills.GATHER) { null },
        JobDef("药圃", "药农", "镇外田地", Skills.GATHER) { null },
        JobDef("猎活", "猎户", "山林", Skills.GATHER) { null },
        JobDef("摊位", "商贩", "集市", Skills.TRADE) { null },
        JobDef("作坊", "工匠", "作坊", Skills.CRAFT) { s ->
            if (Skills.levelOf(s, Skills.CRAFT) >= 1) null
            else "作坊帮工要手艺入门（制作熟练度≥10），先做些简单制作练手。"
        },
        JobDef("医馆", "医者", "医馆", Skills.GATHER) { s ->
            if (s.herbalism >= 10) null
            else "医馆帮工要懂些药理（药学≥10），先采药读书打基础。"
        }
    )

    const val JOB_MINUTES = 240
    const val JOB_STAMINA = 18

    fun isJobCommand(input: String): Boolean =
        listOf("打工", "找活", "做短工", "帮工赚钱", "职业", "职位", "营生门路",
            "任职", "辞职")
            .any { input.contains(it) }

    fun command(state: GameState, input: String): ActionOutcome {
        if (input.contains("辞职")) return resignPost(state)
        if (input.contains("任职")) return appointPost(state, input)
        if (input.contains("职业") || input.contains("职位") || input.contains("营生门路")) {
            return ActionOutcome(summary(state), 0, true)
        }
        val job = JOBS.firstOrNull { input.contains(it.keyword) }
            ?: JOBS.firstOrNull { it.workplace == state.location }
            ?: return ActionOutcome(
                "这里没有短工可做。去镇外田地做农活、溪边做渔活、集市帮摊位、" +
                    "作坊/医馆帮工，或输入「职业」看门路。", 0, false)
        if (state.location != job.workplace) {
            return ActionOutcome(
                "「" + job.keyword + "」的活在" + job.workplace + "，你现在在" +
                    state.location + "，先赶过去再说。", 0, false)
        }
        job.gate(state)?.let { return ActionOutcome(it, 0, false) }
        if (state.stamina < JOB_STAMINA) {
            return ActionOutcome(
                "体力不足（打工半日需" + JOB_STAMINA + "，现有" + state.stamina +
                    "），先休息吃饭再来。", 0, false)
        }
        // 工钱=同表时薪×4时辰（雇工日价8两为整日，半日农活4两对齐）。
        // 付款方守恒（preland-1443）：由同职业最富具名NPC作雇主真扣账，
        // Δ玩家银 == -Δ雇主财富；雇主银钱不足则拒工不发钱、不扣体力，
        // 禁止旧版 state.silver+=wage 无付款方铸币。
        val wage = hourlyIncome(job.occupation) * (JOB_MINUTES / 60)
        val employer = state.people
            .filter { it.occupation == job.occupation }
            .maxByOrNull { it.wealth }
        if (employer == null || employer.wealth < wage) {
            return ActionOutcome(
                "雇主银钱不足（需" + wage + "两），今日无人雇短工，换个营生或等雇主周转。",
                0, false)
        }
        employer.wealth -= wage
        // 打工工钱饱和(1659):silver解码无钳,脏档近MAX裸加回绕为负、
        // 雇主已扣账而玩家银翻负守恒破;Long加钳MAX,溢出余量丢弃。
        state.silver = (state.silver.toLong() + wage)
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return ActionOutcome(
            "你在" + job.workplace + "做半日" + job.keyword + "（" + job.occupation +
                "的活计），雇主" + employer.name + "付讫工钱 +" + wage + "两。" +
                Skills.gainText(state, job.skill, 2),
            JOB_MINUTES, true, -JOB_STAMINA)
    }

    /**
     * NPC 时薪结算（preland-1443 付款方守恒）：收入由商贩池支付——
     * 与 ActionRules 买卖同一市场银池（买家付银入商贩财富）。
     * 付款方=除本人外最富商贩，实付=min(应得,付款方财富)，
     * ΣΔ财富恒为0；付款方枯竭则少付/不付，fail-closed 不铸币。
     * 登记：商贩池回流靠玩家买卖与后续消费清仓线，未接前池子
     * 约一年量级见底、收入自动降为0——这是守恒真相，不许改回铸币。
     * 皇帝/王爷/尚书时薪0（俸禄走 Court 账，未核实真有俸禄结算，
     * 现状为明示零收入，不得称守恒已闭环）。
     */
    fun settleHourlyIncome(state: GameState, person: PersonState): Int {
        val due = hourlyIncome(person.occupation)
        if (due <= 0) return 0
        val payer = state.people
            .filter { it !== person && it.occupation.contains("商贩") }
            .maxByOrNull { it.wealth } ?: return 0
        val paid = minOf(due, payer.wealth.coerceAtLeast(0))
        payer.wealth -= paid
        // 1571:时薪入受薪者wealth饱和不回绕(合1021/1039/
        // 1555/1559/1563/1567口径),paid=min(due,付款方财富)>=0
        // 但wealth解码无钳:近MAX旧+=paid翻负,受薪者反成负翁
        // 且付款方已扣账双边不一致。改Long加钳MAX,负wealth
        // 不钳0,付款/返回值逐字不变(饱和余数无账另刀)。
        person.wealth = (person.wealth.toLong() + paid)
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return paid
    }

    fun summary(state: GameState): String {
        val posts = eligibleVillagePosts(state)
        val arrears = state.payArrears.values.sum()
        return "当前职位：" + playerTitle(state) +
            (if (arrears > 0) "（欠薪" + arrears + "两，池中有钱先补欠）" else "") +
            "\n短工门路：镇外田地农活/药圃、溪边渔活、山林猎活、集市摊位、" +
            "作坊帮工（制作入门）、医馆帮工（药学≥10）；输入「打工农活」等，半日结工钱。" +
            "\n可争取村职：" + if (posts.isEmpty()) "暂无（声望" + state.reputation +
                "，更夫需声望30）"
            else posts.joinToString("、") { it.name + "（" + it.dailySilver + "两/日→" + it.promoteTo + "）" }
    }

    // ---- 统一俸禄单账：只转移不铸币，池子见底欠薪有状态 ----

    enum class PayPool(val label: String) {
        VILLAGE("村公账"), SECT("宗门账"), COURT("国库")
    }

    data class PayResult(val paid: Int, val arrears: Int, val due: Int)

    fun poolBalance(state: GameState, pool: PayPool): Int = when (pool) {
        PayPool.VILLAGE -> state.villageFund
        PayPool.SECT -> state.sectFund
        PayPool.COURT -> state.courtTreasury
    }

    private fun addPool(state: GameState, pool: PayPool, delta: Int) {
        when (pool) {
            PayPool.VILLAGE -> state.villageFund += delta
            PayPool.SECT -> state.sectFund += delta
            PayPool.COURT -> state.courtTreasury += delta
        }
    }

    /**
     * 俸禄唯一入口。应付=本期due+该池旧欠；实付=min(应付,池余额)。
     * 池扣多少玩家银加多少：Δsilver+Δpool=0。未付部分记入
     * payArrears[pool]（负债状态，非银两），下次结算先补欠。
     * 禁任何无付款方 silver+=（Court 俸/封地税已改走此口）。
     */
    fun settlePay(state: GameState, pool: PayPool, dueSilver: Int): PayResult {
        val due = dueSilver.coerceAtLeast(0)
        val owed = due + (state.payArrears[pool.name] ?: 0).coerceAtLeast(0)
        val paid = minOf(owed, poolBalance(state, pool).coerceAtLeast(0))
        addPool(state, pool, -paid)
        state.silver += paid
        val arrears = owed - paid
        if (arrears > 0) state.payArrears[pool.name] = arrears
        else state.payArrears.remove(pool.name)
        return PayResult(paid, arrears, due)
    }

    /** 池回流：只从已有 NPC 财富转移（富户摊提），不铸币、不刮穷人。 */
    private fun refillPools(state: GameState) {
        state.people.forEach { p ->
            if (p.wealth > 100) { p.wealth -= 1; state.villageFund += 1 }
            if (p.occupation.contains("修士") && p.wealth > 500) {
                p.wealth -= 2; state.sectFund += 2
            }
            if (p.occupation.contains("商贩") && p.wealth > 1000) {
                p.wealth -= 5; state.courtTreasury += 5
            }
        }
    }

    /** 日结：村职/宗门职日俸；无职但有旧欠也结算（辞职不清欠）。 */
    fun settleDailyPostPay(state: GameState): List<String> {
        refillPools(state)
        val lines = mutableListOf<String>()
        val villageDue = VILLAGE_POSTS.firstOrNull { it.name == state.villagePost }
            ?.dailySilver ?: 0
        val sectDue = if (state.sectRank >= 1 && state.sectId.isNotEmpty())
            SECT_POSTS[(state.sectRank - 1).coerceIn(0, SECT_POSTS.lastIndex)]
                .dailySilver else 0
        listOf(PayPool.VILLAGE to villageDue, PayPool.SECT to sectDue)
            .forEach { (pool, due) ->
                if (due > 0 || (state.payArrears[pool.name] ?: 0) > 0) {
                    val r = settlePay(state, pool, due)
                    lines += pool.label + "发俸" + r.paid + "两" +
                        if (r.arrears > 0) "，欠薪" + r.arrears + "两待补" else ""
                }
            }
        return lines
    }

    /** 任职：门槛+空缺+无现职三校验，拒绝必有文案不静默。 */
    fun appointPost(state: GameState, input: String): ActionOutcome {
        if (state.villagePost.isNotEmpty()) return ActionOutcome(
            "你已任" + state.villagePost + "，先「辞职」再另谋他职。", 0, false)
        val post = VILLAGE_POSTS.firstOrNull { input.contains(it.name) }
            ?: return ActionOutcome("任职哪一职？可争取：" +
                eligibleVillagePosts(state).joinToString("、") { it.name }
                    .ifEmpty { "暂无" } + "。", 0, false)
        if (post !in eligibleVillagePosts(state)) return ActionOutcome(
            post.name + "门槛未达：需声望" + post.minReputation + "/识字" +
                post.minLiteracy + "/功名" + post.minExamRank + "（现声望" +
                state.reputation + "/识字" + state.literacy + "/功名" +
                state.examRank + "）。", 0, false)
        val holder = state.people.firstOrNull { it.occupation == post.name }
        if (holder != null) return ActionOutcome(
            post.name + "已有" + holder.name + "在任，无空缺。", 0, false)
        state.villagePost = post.name
        state.postSinceDay = Relationships.absoluteDay(state)
        return ActionOutcome("你任" + post.name + "，日俸" + post.dailySilver +
            "两由村公账支付，池空则记欠薪。", 60, true)
    }

    fun resignPost(state: GameState): ActionOutcome {
        if (state.villagePost.isEmpty()) return ActionOutcome(
            "你无村职在身，无可辞。", 0, false)
        val old = state.villagePost
        state.villagePost = ""; state.postSinceDay = -1
        return ActionOutcome("你辞去" + old + "，日俸停发（旧欠薪仍待补）。",
            60, true)
    }

    /** 收入档→衣/住层 0..3，与 ProfessionDef.dressTier/housingTier 同标尺：
     *  职位日俸越高层越高，贫富分层随收入同步（渲染消费另批接线）。 */
    fun tierOfDailySilver(dailySilver: Int): Int = when {
        dailySilver >= 60 -> 3
        dailySilver >= 15 -> 2
        dailySilver >= 4 -> 1
        else -> 0
    }

    fun playerDailySilver(state: GameState): Int {
        val village = VILLAGE_POSTS.firstOrNull { it.name == state.villagePost }
            ?.dailySilver ?: 0
        val sect = if (state.sectRank >= 1 && state.sectId.isNotEmpty())
            SECT_POSTS[(state.sectRank - 1).coerceIn(0, SECT_POSTS.lastIndex)]
                .dailySilver else 0
        val court = if (state.courtRank >= 1) state.courtRank * 10 else 0
        return maxOf(village, sect, court)
    }

    fun playerPayTier(state: GameState): Int =
        tierOfDailySilver(playerDailySilver(state))
}
