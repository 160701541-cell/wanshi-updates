package com.wanshi.game

import kotlin.random.Random

/**
 * P4.6 衰老、疾病与家庭生命周期。
 *
 * 年龄随游戏年份增长（玩家年龄已由日结算跨年递增，家人年龄在此
 * 同步递增；不改时间流速，实时化后按服务器年份平移即可）。
 * 衰老压低体力上限与健康恢复、家人营生收入；疾病按年龄/健康/
 * 季节确定性触发，医馆求医、草药与家人照料可医治。婚嫁/生育/
 * 离世有条件、低频、只结算一次地触发并写入纪事，离世成员转入
 * 已有祭拜机制，新生成员加入家庭实体。
 */
object LifeCycle {
    /** 体力上限：40 岁后逐年下降，修行积累可抵消一部分。 */
    fun staminaCap(age: Int, cultivation: Int): Int {
        val agePenalty = ((age - 40).coerceAtLeast(0) / 2)
        val cultivationBonus = (cultivation / 50).coerceAtMost(20)
        return (100 - agePenalty + cultivationBonus).coerceIn(50, 100)
    }

    fun staminaCap(state: GameState): Int =
        (staminaCap(state.age, state.cultivation) +
            Martial.staminaCapBonus(state) - state.disability * 5 -
            state.maimed * 3).coerceIn(40, 140)

    /** 每日健康自然恢复量：年轻恢复快，年老恢复慢，患病不恢复。 */
    fun dailyHealthRecovery(age: Int, illness: Int): Int = when {
        illness > 0 -> 0
        age < 30 -> 2
        age < 50 -> 1
        else -> 0
    }

    fun illnessLabel(illness: Int): String = when (illness) {
        1 -> "微恙"
        2 -> "重病"
        else -> "康健"
    }

    /**
     * 每日生命周期结算（日结算时调用）：跨年家人增岁、疾病触发/
     * 恢复、年度婚嫁生育离世。返回纪事条目；同日重复调用由调用方
     * 的日结算边界保证只进一次，事件本身另有防重复标记。
     */
    fun settleDay(state: GameState, crossedYear: Boolean): List<String> {
        LifeBackgrounds.ensure(state)
        val events = mutableListOf<String>()
        val absoluteDay = Seasons.absoluteDay(state.year, state.month, state.day)
        if (crossedYear) {
            state.family.filter { it.alive }.forEach { it.age++ }
            events += yearlyEvents(state)
        }
        settlePlayerIllness(state, absoluteDay, events)
        state.family.filter { it.alive }.forEach { member ->
            settleMemberIllness(state, member, absoluteDay, events)
        }
        // Aging caps current stamina; illness drains it daily.
        state.stamina = state.stamina.coerceAtMost(staminaCap(state))
        if (state.playerIllness > 0) {
            state.stamina = (state.stamina - 5 * state.playerIllness).coerceAtLeast(0)
            state.health = (state.health - state.playerIllness).coerceAtLeast(0)
        } else if (state.health < 100 && state.hunger < 90) {
            state.health = (state.health +
                dailyHealthRecovery(state.age, 0)).coerceAtMost(100)
        }
        return events
    }

    private fun illnessRisk(age: Int, health: Int, winter: Boolean): Int {
        var risk = 1
        if (age >= 60) risk += 3 else if (age >= 45) risk += 1
        if (health < 40) risk += 3 else if (health < 70) risk += 1
        if (winter) risk += 1
        return risk
    }

    private fun settlePlayerIllness(
        state: GameState, absoluteDay: Long, events: MutableList<String>
    ) {
        val rng = Random(absoluteDay * 7919L + 17L)
        if (state.playerIllness == 0) {
            val winter = Seasons.of(state).season == Seasons.Season.WINTER
            if (rng.nextInt(1000) < illnessRisk(state.age, state.health, winter)) {
                state.playerIllness = if (state.health < 40 || state.age >= 65) 2 else 1
                events += "你近日" + if (state.playerIllness == 2) {
                    "病势沉重，起身都费力，最好去医馆请陈郎中看看。"
                } else {
                    "偶感风寒，身体微恙，服些草药或去医馆看看便好。"
                }
            }
        } else if (rng.nextInt(100) < if (state.playerIllness == 1) 25 else 8) {
            state.playerIllness--
            if (state.playerIllness == 0) events += "你的病渐渐好了，气色恢复如常。"
        }
    }

    private fun settleMemberIllness(
        state: GameState, member: FamilyMember, absoluteDay: Long,
        events: MutableList<String>
    ) {
        val rng = Random(member.id.hashCode() * 1000003L + absoluteDay * 131L)
        if (member.illness == 0) {
            val winter = Seasons.of(state).season == Seasons.Season.WINTER
            if (rng.nextInt(1000) < illnessRisk(member.age, member.health, winter)) {
                member.illness = if (member.health < 40 || member.age >= 65) 2 else 1
                events += "家里捎来消息：" + member.relation + member.name +
                    (if (member.illness == 2) "病得不轻" else "偶感微恙") +
                    "，有空回去照料，或请郎中看看。"
            }
        } else {
            // Yesterday's care (P1.3) speeds recovery; illness wears health.
            val careBonus = if (member.lastCareDay == absoluteDay - 1) 30 else 0
            if (rng.nextInt(100) < (if (member.illness == 1) 25 else 8) + careBonus) {
                member.illness--
                if (member.illness == 0) {
                    events += member.relation + member.name + "的病好了，家里松了口气。"
                }
            } else {
                member.health = (member.health - member.illness).coerceAtLeast(0)
            }
        }
    }

    /**
     * 年度家庭事件：婚嫁（适龄未婚家人）、生育（已婚家人添丁）、
     * 离世（高龄且健康堪忧）。每类每人只结算一次，频率克制。
     */
    fun yearlyEvents(state: GameState): List<String> {
        val events = mutableListOf<String>()
        val year = state.year
        // Death first: the very old with failing health may pass.
        state.family.filter { it.alive && it.age >= 70 }.forEach { member ->
            val rng = Random(member.id.hashCode() * 31L + year * 17L)
            val risk = (member.age - 65) + if (member.health < 30) 20 else 0 +
                if (member.illness == 2) 15 else 0
            if (rng.nextInt(100) < risk) {
                member.alive = false
                member.illness = 0
                events += member.relation + member.name + "于" + year +
                    "年安然离世，享年" + member.age + "岁。家人为其操办后事，" +
                    "往后可在住处祭拜追忆。"
                // P4.10 家人遗产分配（遗嘱优先，遗产税后归继承人）。
                Civics.familyEstateEvent(state, member)?.let { events += it }
            }
        }
        // Marriage: one eligible unmarried relative per year at most.
        val candidate = state.family.firstOrNull {
            it.alive && !it.married && it.age in 20..35 &&
                it.relation in setOf("兄长", "弟弟", "姐姐", "妹妹", "哥哥", "弟", "妹")
        }
        if (candidate != null) {
            val rng = Random(candidate.id.hashCode() * 13L + year * 7L)
            if (rng.nextInt(100) < 35) {
                candidate.married = true
                events += candidate.relation + candidate.name + "于" + year +
                    "年成婚，家里办了喜酒，亲友都来道贺。"
            }
        }
        // Birth: a married relative may welcome a child, capped family size.
        val parent = state.family.firstOrNull {
            it.alive && it.married && it.age in 22..40
        }
        if (parent != null && state.family.size < 10) {
            val rng = Random(parent.id.hashCode() * 19L + year * 11L)
            if (rng.nextInt(100) < 30) {
                val childName = listOf("小满", "阿禾", "青禾", "小石", "阿棠")[
                    ((year + parent.id.hashCode()) % 5 + 5) % 5
                ]
                val relation = if (parent.relation.contains("姐") ||
                    parent.relation.contains("妹")) "外甥" else "侄儿"
                if (state.family.none { it.name == childName && it.relation == relation }) {
                    state.family += FamilyMember(
                        name = childName, relation = relation, age = 0,
                        occupation = "孩童", affinity = 60,
                        note = parent.relation + parent.name + "的孩子，" + year + "年生。"
                    )
                    LifeBackgrounds.ensure(state)
                    events += parent.relation + parent.name + "家添了新丁，取名" +
                        childName + "，满月酒上你也去道了喜。"
                }
            }
        }
        return events
    }

    /**
     * 医馆求医：先校验后结算。重病诊金高；银钱不足可用草药抵
     * 微恙。返回结果文案，null 表示无病不需医治。
     */
    fun clinicCost(illness: Int): Int = when (illness) {
        2 -> 30
        1 -> 10
        else -> 0
    }

    fun summary(state: GameState): String =
        "年龄" + state.age + "岁 · 健康" + state.health + " · " +
            illnessLabel(state.playerIllness) +
            " · " + Medical.summary(state) +
            " · 体力上限" + staminaCap(state)
}
