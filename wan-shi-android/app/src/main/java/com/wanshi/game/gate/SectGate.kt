package com.wanshi.game.gate

/**
 * 宗门门（stage，未接调用方）。
 * 用户拍板：世俗江湖要有武林门派与宗教、职位体系、玩家与 NPC 规则对称。
 * 本门只做确定性结算：考核分/投票比由调用方传入，门内不掷骰，
 * 存档回放与单测可复现。境界档 realmTier: 0凡人 1炼气 2筑基 3金丹 4元婴 5化神+。
 * 灵根品阶 rootGrade: 0无灵根 1..3下品 4..6中品 7..9上品 10天灵根。
 */
object SectGate {

    enum class Rank { NONE, MISC, OUTER, INNER, CORE, ELDER, MASTER }

    data class Member(
        val id: String,
        val rank: Rank = Rank.NONE,
        val rootGrade: Int = 0,
        val realmTier: Int = 0,
        val contribution: Int = 0,       // 宗门贡献点，>=0
        val tenureDays: Int = 0,         // 入门天数
        val alive: Boolean = true,
        val expelled: Boolean = false,   // 被逐出（叛门/犯罪），终身禁再入本门
        val leftDay: Int = -1,           // 主动离门日，-1=未离
        val learned: Set<String> = emptySet(),
        val isPlayer: Boolean = false    // 仅登记，结算不读——对称铁律
    )

    sealed class Result {
        data class Ok(val member: Member, val note: String, val stones: Int = 0) : Result()
        data class Reject(val reason: String) : Result()
    }

    // 参数表（照单施工数值）
    const val ENTRY_AGE_MIN = 6
    const val ENTRY_AGE_MAX = 40        // 超龄除非已筑基（带艺投师）
    const val ROOT_OUTER_MIN = 4        // 中品灵根直入外门，下品先杂役
    const val DAILY_CONTRIB_CAP = 100   // 每日贡献封顶，防刷
    const val REJOIN_COOLDOWN_DAYS = 365 // 主动离门后投他门冷却
    const val LEAVE_REP_PENALTY = -30
    const val EXPEL_REP_PENALTY = -60

    // 晋升门槛：目标档 -> (贡献, 境界档, 在门天数)
    val PROMOTE_REQ: Map<Rank, Triple<Int, Int, Int>> = mapOf(
        Rank.OUTER to Triple(500, 1, 365),
        Rank.INNER to Triple(3000, 2, 730),
        Rank.CORE to Triple(10000, 3, 1095),
        Rank.ELDER to Triple(30000, 4, 3650)
    )

    // 月俸（下品灵石/月）
    val STIPEND: Map<Rank, Int> = mapOf(
        Rank.NONE to 0, Rank.MISC to 1, Rank.OUTER to 5, Rank.INNER to 20,
        Rank.CORE to 80, Rank.ELDER to 300, Rank.MASTER to 1000
    )

    // 功法兑换：品阶 1..5 -> (贡献价, 最低境界档, 最低身份档序)
    val TECHNIQUE_REQ: Map<Int, Triple<Int, Int, Int>> = mapOf(
        1 to Triple(100, 0, Rank.OUTER.ordinal),
        2 to Triple(500, 1, Rank.OUTER.ordinal),
        3 to Triple(2000, 2, Rank.INNER.ordinal),
        4 to Triple(8000, 3, Rank.CORE.ordinal),
        5 to Triple(30000, 4, Rank.ELDER.ordinal)
    )

    private fun corrupt(m: Member): String? = when {
        !m.alive -> "已身故"
        m.contribution < 0 -> "贡献为负，数据损坏"
        m.tenureDays < 0 -> "在门天数为负，数据损坏"
        m.rootGrade !in 0..10 -> "灵根品阶越界[0,10]"
        m.realmTier !in 0..9 -> "境界档越界[0,9]"
        else -> null
    }

    /** 入门：无灵根拒；下品杂役；中品以上外门；已筑基带艺投师直入内门。 */
    fun join(m: Member, age: Int, day: Int): Result {
        corrupt(m)?.let { return Result.Reject(it) }
        if (m.rank != Rank.NONE) return Result.Reject("已在门中")
        if (m.expelled) return Result.Reject("已被逐出，终身不得再入本门")
        if (age < ENTRY_AGE_MIN) return Result.Reject("年岁不足${ENTRY_AGE_MIN}，不收")
        if (age > ENTRY_AGE_MAX && m.realmTier < 2) return Result.Reject("超龄${ENTRY_AGE_MAX}且未筑基，不收")
        if (m.leftDay >= 0 && day - m.leftDay < REJOIN_COOLDOWN_DAYS)
            return Result.Reject("离门未满${REJOIN_COOLDOWN_DAYS}日，不得投他门")
        if (m.rootGrade == 0 && m.realmTier == 0) return Result.Reject("无灵根，无法修行，不收")
        val rank = when {
            m.realmTier >= 2 -> Rank.INNER
            m.rootGrade >= ROOT_OUTER_MIN -> Rank.OUTER
            else -> Rank.MISC
        }
        return Result.Ok(m.copy(rank = rank, tenureDays = 0, leftDay = -1), "入门为$rank")
    }

    /** 贡献入账：每日封顶，超额部分作废并明说，不静默吞。 */
    fun earn(m: Member, amount: Int, earnedToday: Int): Result {
        corrupt(m)?.let { return Result.Reject(it) }
        if (m.rank == Rank.NONE) return Result.Reject("非门中人，无贡献可记")
        if (amount <= 0) return Result.Reject("贡献入账须为正")
        if (earnedToday < 0) return Result.Reject("今日已得为负，数据损坏")
        val room = (DAILY_CONTRIB_CAP - earnedToday).coerceAtLeast(0)
        if (room == 0) return Result.Reject("今日贡献已达封顶$DAILY_CONTRIB_CAP")
        val got = minOf(amount, room)
        val note = if (got < amount) "贡献+$got（超每日封顶，作废${amount - got}）" else "贡献+$got"
        return Result.Ok(m.copy(contribution = m.contribution + got), note)
    }

    /**
     * 晋升：逐档进，不可跳档。CORE 须师尊点头 masterApproved，
     * ELDER 须长老会投票比 voteRatio>=0.6。MASTER 不走晋升（继位另议）。
     */
    fun promote(m: Member, masterApproved: Boolean = false, voteRatio: Double = 0.0): Result {
        corrupt(m)?.let { return Result.Reject(it) }
        if (voteRatio.isNaN() || voteRatio < 0.0 || voteRatio > 1.0) return Result.Reject("投票比越界[0,1]")
        val next = when (m.rank) {
            Rank.NONE -> return Result.Reject("非门中人，先入门")
            Rank.MISC -> Rank.OUTER
            Rank.OUTER -> Rank.INNER
            Rank.INNER -> Rank.CORE
            Rank.CORE -> Rank.ELDER
            Rank.ELDER -> return Result.Reject("长老之上是掌门继位，不走晋升")
            Rank.MASTER -> return Result.Reject("已是掌门")
        }
        val (contrib, realm, tenure) = PROMOTE_REQ.getValue(next)
        if (m.contribution < contrib) return Result.Reject("贡献${m.contribution}不足$contrib")
        if (m.realmTier < realm) return Result.Reject("境界档${m.realmTier}不足$realm")
        if (m.tenureDays < tenure) return Result.Reject("在门${m.tenureDays}日不足$tenure")
        if (next == Rank.CORE && !masterApproved) return Result.Reject("亲传须师尊点头")
        if (next == Rank.ELDER && voteRatio < 0.6) return Result.Reject("长老会投票比${voteRatio}不足0.6")
        return Result.Ok(m.copy(rank = next), "晋升$next")
    }

    /** 月俸：按档发放，杂役也有 1 块——门派养人不是白使唤。 */
    fun stipend(m: Member): Result {
        corrupt(m)?.let { return Result.Reject(it) }
        if (m.rank == Rank.NONE) return Result.Reject("非门中人，无月俸")
        val s = STIPEND.getValue(m.rank)
        return Result.Ok(m, "月俸${s}下品灵石", stones = s)
    }

    /** 兑换功法：贡献/境界/身份三门齐过才扣，拒绝不扣分。 */
    fun redeemTechnique(m: Member, techId: String, tier: Int): Result {
        corrupt(m)?.let { return Result.Reject(it) }
        val req = TECHNIQUE_REQ[tier] ?: return Result.Reject("功法品阶越界[1,5]")
        if (techId.isBlank()) return Result.Reject("功法 id 为空")
        if (techId in m.learned) return Result.Reject("已学过$techId，不重复扣贡献")
        val (price, realm, rankOrd) = req
        if (m.rank.ordinal < rankOrd) return Result.Reject("身份${m.rank}不足兑换${tier}品功法")
        if (m.realmTier < realm) return Result.Reject("境界档${m.realmTier}不足$realm，学了也练不了")
        if (m.contribution < price) return Result.Reject("贡献${m.contribution}不足$price")
        return Result.Ok(
            m.copy(contribution = m.contribution - price, learned = m.learned + techId),
            "兑换${tier}品功法$techId，贡献-$price"
        )
    }

    /** 传功：师者档位须高于受者，且师者本人已学该功法；不扣贡献（人情账另记）。 */
    fun teach(teacher: Member, student: Member, techId: String): Result {
        corrupt(teacher)?.let { return Result.Reject("师者：$it") }
        corrupt(student)?.let { return Result.Reject("受者：$it") }
        if (teacher.id == student.id) return Result.Reject("不能自传自授")
        if (student.rank == Rank.NONE) return Result.Reject("受者非门中人，传功即叛门")
        if (teacher.rank.ordinal <= student.rank.ordinal) return Result.Reject("师者档位须高于受者")
        if (techId !in teacher.learned) return Result.Reject("师者未学$techId，无可传")
        if (techId in student.learned) return Result.Reject("受者已学$techId")
        return Result.Ok(student.copy(learned = student.learned + techId), "传功$techId")
    }

    /** 主动离门：贡献清零、声誉-30、投他门冷却 365 日；掌门不可自离。 */
    fun leave(m: Member, day: Int): Result {
        corrupt(m)?.let { return Result.Reject(it) }
        if (m.rank == Rank.NONE) return Result.Reject("非门中人，无门可离")
        if (m.rank == Rank.MASTER) return Result.Reject("掌门不可自离，先传位")
        return Result.Ok(
            m.copy(rank = Rank.NONE, contribution = 0, tenureDays = 0, leftDay = day),
            "离门，贡献清零，声誉$LEAVE_REP_PENALTY"
        )
    }

    /** 逐出师门（叛门/重罪）：贡献清零、声誉-60、终身禁再入本门。 */
    fun expel(m: Member, day: Int): Result {
        corrupt(m)?.let { return Result.Reject(it) }
        if (m.rank == Rank.NONE) return Result.Reject("非门中人，无可逐")
        if (m.rank == Rank.MASTER) return Result.Reject("掌门不可逐，先废位")
        return Result.Ok(
            m.copy(rank = Rank.NONE, contribution = 0, tenureDays = 0, expelled = true, leftDay = day),
            "逐出师门，声誉$EXPEL_REP_PENALTY，终身禁再入"
        )
    }
}
