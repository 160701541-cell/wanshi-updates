package com.wanshi.game

/**
 * P1.2 家庭成员实体化：家人不再是静态文本，而是带稳定 ID、实际地点、
 * 职业日程、健康/经济简表与家庭职责的实体。日程是纯函数（成员+时辰），
 * 不依赖 Android，可 JVM 测试；出身 note 仍只是背景，不冒充模拟。
 *
 * [FamilyMember.location] 是其日常营生地点（田地/集市/书斋/山林等）；
 * 清晨、午间、傍晚与夜间按日程归家（远在青河县/临江府者留在当地）。
 * 已故成员的实际地点恒为牌位所在（location），祭拜逻辑不变。
 */
object FamilyEntities {
    private val farLocations = setOf("青河县", "临江府")

    fun homeLocation(member: FamilyMember): String =
        if (member.location in farLocations) member.location else "住处"

    /** Where the member actually is at [hour] (0..23, wraps). */
    fun actualLocation(member: FamilyMember, hour: Int): String {
        if (!member.alive) return member.location
        val h = ((hour % 24) + 24) % 24
        return when (h) {
            in 21..23, in 0..4 -> homeLocation(member)   // 夜里歇息
            in 5..7 -> homeLocation(member)              // 晨起操持
            in 12..13 -> homeLocation(member)            // 午间用饭小憩
            in 18..20 -> homeLocation(member)            // 收工归家
            else -> member.location                      // 白天营生
        }
    }

    /** What the member is doing at [hour], for the life-page summary. */
    fun activity(member: FamilyMember, hour: Int): String {
        if (!member.alive) return "牌位供奉于" + member.location
        val h = ((hour % 24) + 24) % 24
        return when (h) {
            in 21..23, in 0..4 -> "已经歇下"
            in 5..7 -> "晨起操持家务"
            in 12..13 -> "用饭小憩"
            in 18..20 -> "收工归家，料理晚饭"
            else -> workActivity(member)
        }
    }

    private fun workActivity(member: FamilyMember): String = when {
        member.occupation.contains("农户") || member.occupation.contains("老农") -> "在田地里劳作"
        member.occupation.contains("猎户") || member.occupation.contains("打猎") -> "在山林里巡猎设套"
        member.occupation.contains("行商") || member.occupation.contains("伙计") -> "在外跑货看摊"
        member.occupation.contains("掌柜") || member.occupation.contains("商人") -> "守着铺子招呼客人"
        member.occupation.contains("塾师") -> "在私塾里教书"
        member.occupation.contains("抄书") -> "替人抄书贴补家用"
        member.occupation.contains("绣娘") -> "做绣活贴补家用"
        member.occupation.contains("浆洗") -> "替人浆洗缝补"
        member.occupation.contains("祠堂") -> "看守祠堂，整理残卷"
        member.age <= 14 -> "帮家里做活"
        else -> "忙于" + member.occupation + "的活计"
    }

    fun healthLabel(member: FamilyMember): String = when {
        !member.alive -> "已故"
        member.health >= 85 -> "康健"
        member.health >= 65 -> "尚可"
        member.health >= 40 -> "欠安"
        else -> "病弱"
    }

    fun wealthLabel(member: FamilyMember): String = when {
        !member.alive -> "—"
        member.wealth >= 100 -> "宽裕"
        member.wealth >= 40 -> "小有积蓄"
        member.wealth >= 10 -> "勉强温饱"
        else -> "拮据"
    }

    /** One-line entity summary for the life page family card. */
    fun fatigueLabel(member: FamilyMember): String = when {
        !member.alive -> "—"
        member.fatigue >= 85 -> "疲惫不堪"
        member.fatigue >= 60 -> "颇为劳累"
        member.fatigue >= 30 -> "略有倦意"
        else -> "精神尚好"
    }

    fun summary(member: FamilyMember, hour: Int): String =
        "现于" + actualLocation(member, hour) + "，" + activity(member, hour) +
            " · 健康" + healthLabel(member) + " · 家计" + wealthLabel(member) +
            " · " + fatigueLabel(member) +
            (if (member.alive) " · 营生" + Skills.levelLabel(member.proficiency.coerceAtLeast(0)) else "") +
            " · " + member.duty
}
