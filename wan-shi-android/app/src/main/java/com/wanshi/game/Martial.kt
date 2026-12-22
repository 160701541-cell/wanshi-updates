package com.wanshi.game

/**
 * P4.13 武道线与体修线（双轨凡俗修行）。
 *
 * 武道体系参照金庸武侠语境的通行层次（用户 2026-12-16 拍板
 * “比如金庸的”，来源见 docs/development/SETTINGS_ABSORBED.md）：
 * 不入流 -> 三流（内力初生）-> 二流（十二正经通、小周天）
 * -> 一流（奇经八脉渐通）-> 绝顶（任督二脉通、大周天）
 * -> 宗师（开山立派、刚柔并济）-> 先天（返璞归真，
 * 五绝/扫地僧/张三丰一档，为武道天花板）。不用玄幻网文的
 * 陆地神仙/破碎虚空夸张命名于武道线。每境同样 12 层。
 * 与修仙（凡人修仙传尺度）对应：三流≈炼气下、二流≈炼气、
 * 一流≈筑基下、绝顶≈筑基、宗师≈结丹下、先天≈结丹；
 * 武道寿元上限依次约 100/110/140/200/280/400 年，先天之后
 * 再进一步须转灵修或体修深造。
 *
 * 体修线按用户设定原文（xinyanshuo REV207 §2）：
 * 锻皮 -> 炼筋 -> 淬骨 -> 换血 -> 通脉 -> 先天 -> 宗师
 * -> 大宗师 -> 陆地神仙。关系：体修是横练外功的肉身锤炼线，
 * 武道是内功真气线，灵修是灵气线；三线可兼修，但共享
 * 时间、体力与丹药资源（淬体丹既可炼化修为也可淬体），
 * 形成资源竞争。猎户/武道出身适配武道与体修，农户次之。
 *
 * 寿元取三线最高档加成不叠加（防兼修刷寿元）；战斗、体力
 * 上限受武道/体修档位加成。突破先校验后结算，失败受伤，
 * 拒绝不扣资源。引擎决定档位事实，模型只在框架内表达。
 */
object Martial {
    data class MartialRealm(
        val label: String, val minPower: Int, val lifespanCap: Int,
        val note: String
    )

    /** 武道境界（金庸语境通行层次），每境 12 层。 */
    val MARTIAL_REALMS = listOf(
        MartialRealm("不入流", 0, 90, "粗通拳脚，未生内力"),
        MartialRealm("三流", 20, 100, "内力初生，十二正经渐通"),
        MartialRealm("二流", 60, 110, "十二正经全通，小周天运转"),
        MartialRealm("一流", 150, 140, "奇经八脉渐通，名动一方"),
        MartialRealm("绝顶", 350, 200, "任督二脉打通，大周天成"),
        MartialRealm("宗师", 800, 280, "刚柔并济，开山立派"),
        MartialRealm("先天", 1800, 400, "返璞归真，武道天花板")
    )

    /** 体修阶段（设定原文 REV207 §2），每阶 12 层。 */
    val BODY_STAGES = listOf(
        MartialRealm("未锻体", 0, 90, "寻常肉身"),
        MartialRealm("锻皮", 15, 95, "皮膜坚韧，抗击打"),
        MartialRealm("炼筋", 45, 100, "筋骨强健，力道大增"),
        MartialRealm("淬骨", 100, 110, "骨骼如铁"),
        MartialRealm("换血", 220, 130, "气血旺盛，恢复力强"),
        MartialRealm("通脉", 450, 160, "经脉拓宽，气血如潮"),
        MartialRealm("先天", 900, 220, "肉身先天，刀剑难伤"),
        MartialRealm("宗师", 1800, 320, "肉身宗师，力压同阶"),
        MartialRealm("大宗师", 3600, 500, "肉身大宗师"),
        MartialRealm("陆地神仙", 7200, 900, "肉身成圣，人间极境")
    )

    fun martialIndex(state: GameState): Int =
        state.martialBreakthroughs.coerceIn(0, MARTIAL_REALMS.lastIndex)

    fun bodyIndex(state: GameState): Int =
        state.bodyBreakthroughs.coerceIn(0, BODY_STAGES.lastIndex)

    fun martialRealm(state: GameState): MartialRealm = MARTIAL_REALMS[martialIndex(state)]
    fun bodyStage(state: GameState): MartialRealm = BODY_STAGES[bodyIndex(state)]

    private fun layerOf(power: Int, realms: List<MartialRealm>, index: Int): Int {
        val current = realms[index]
        val next = realms.getOrNull(index + 1)
        val span = if (next != null) next.minPower - current.minPower
            else current.minPower
        if (span <= 0) return Lifespan.LAYERS_PER_REALM
        val progress = (power - current.minPower).coerceAtLeast(0)
        return (1 + progress * Lifespan.LAYERS_PER_REALM / span)
            .coerceIn(1, Lifespan.LAYERS_PER_REALM)
    }

    fun martialLayer(state: GameState): Int =
        layerOf(state.martialPower, MARTIAL_REALMS, martialIndex(state))

    fun bodyLayer(state: GameState): Int =
        layerOf(state.bodyPower, BODY_STAGES, bodyIndex(state))

    /** 寿元加成（年）：相对凡人基础 90，取武道/体修较高者。 */
    fun lifespanBonus(state: GameState): Int = maxOf(
        martialRealm(state).lifespanCap,
        bodyStage(state).lifespanCap
    ) - Lifespan.MORTAL_BASE_LIFESPAN

    /** 战斗加成：武道内力主攻防，体修肉身主防御体力。 */
    fun attackBonus(state: GameState): Int =
        martialIndex(state) * 3 + bodyIndex(state) * 2

    fun defenceBonus(state: GameState): Int =
        martialIndex(state) * 2 + bodyIndex(state) * 3

    fun speedBonus(state: GameState): Int =
        martialIndex(state) + bodyIndex(state) / 2

    fun staminaCapBonus(state: GameState): Int =
        (bodyIndex(state) * 4 + martialIndex(state) * 2).coerceAtMost(40)

    fun summary(state: GameState): String =
        "武道：" + martialRealm(state).label + "第" + martialLayer(state) +
            "层（内力" + state.martialPower + "，" + martialRealm(state).note +
            "） · 体修：" + bodyStage(state).label + "第" + bodyLayer(state) +
            "层（气血" + state.bodyPower + "）"

    /** 出身适配：猎户最适武道体修，农户次之，读书人最弱。 */
    fun aptitudePercent(state: GameState): Int = when {
        state.background.contains("猎户") -> 120
        state.background.contains("农户") -> 110
        state.background.contains("修士") -> 105
        state.background.contains("读书") -> 90
        else -> 100
    }

    fun isMartialCommand(input: String): Boolean =
        input.contains("习武") || input.contains("练内功") ||
            input.contains("练功") || input.contains("突破武道") ||
            input.contains("冲关")

    fun isBodyCommand(input: String): Boolean =
        input.contains("锻体") || input.contains("横练") ||
            input.contains("炼体") || input.contains("突破体修") ||
            input.contains("淬体进阶")

    /** 习武：积累内力，受体力门槛与出身适配。 */
    fun trainMartial(state: GameState): ActionOutcome {
        val rejection = ActionRules.gateRejection(
            state, setOf(state.location), 15, "", "习武"
        )
        if (rejection != null) return ActionOutcome(rejection, 0, false)
        if (state.playerIllness >= 2 || state.injuryLevel >= 3) {
            return ActionOutcome("伤病沉重，不宜练功，先调养身体。", 0, false)
        }
        val gained = (6 * aptitudePercent(state) / 100).coerceAtLeast(3)
        // 内力饱和(1651):脏档内力MAX再+gained回绕为负,突破门
        // 反判内力未足且summary显负;饱和于MAX,正常值逐值不变。
        state.martialPower =
            if (state.martialPower > Int.MAX_VALUE - gained) Int.MAX_VALUE
            else state.martialPower + gained
        val next = MARTIAL_REALMS.getOrNull(martialIndex(state) + 1)
        val hint = if (next != null && state.martialPower >= next.minPower) {
            "内力已足，可尝试「突破武道」冲" + next.label + "。"
        } else ""
        return ActionOutcome(
            "你吐纳运功、演练招式，内力积累+" + gained + "。" + hint +
                "（" + summary(state) + "）",
            90, true, -12
        )
    }

    fun martialCommand(state: GameState, input: String): ActionOutcome =
        if (input.contains("突破武道") || input.contains("冲关")) {
            breakthroughMartial(state)
        } else {
            trainMartial(state)
        }

    fun bodyCommand(state: GameState, input: String): ActionOutcome {
        if (input.contains("突破体修") || input.contains("淬体进阶")) {
            return breakthroughBody(state)
        }
        val rejection = ActionRules.gateRejection(
            state, setOf(state.location), 20, "", "锻体"
        )
        if (rejection != null) return ActionOutcome(rejection, 0, false)
        if (state.playerIllness >= 2 || state.injuryLevel >= 3) {
            return ActionOutcome("伤病沉重，不宜横练，先调养身体。", 0, false)
        }
        val gained = (6 * aptitudePercent(state) / 100).coerceAtLeast(3)
        // 气血饱和(1651):脏档气血MAX再+gained回绕为负,淬体门
        // 反判气血未足且summary显负;饱和于MAX,正常值逐值不变。
        state.bodyPower =
            if (state.bodyPower > Int.MAX_VALUE - gained) Int.MAX_VALUE
            else state.bodyPower + gained
        val next = BODY_STAGES.getOrNull(bodyIndex(state) + 1)
        val hint = if (next != null && state.bodyPower >= next.minPower) {
            "气血已足，可尝试「突破体修」入" + next.label + "。"
        } else ""
        return ActionOutcome(
            "你负重奔行、击打木桩横练肉身，气血积累+" + gained + "。" +
                hint + "（" + summary(state) + "）",
            90, true, -18
        )
    }

    fun breakthroughMartial(state: GameState): ActionOutcome {
        val next = MARTIAL_REALMS.getOrNull(martialIndex(state) + 1)
            ?: return ActionOutcome(
                "你已至先天之境，武道天花板。再进一步，须转灵修或体修深造。",
                0, false
            )
        if (state.martialPower < next.minPower) {
            return ActionOutcome(
                "内力未足：冲" + next.label + "需内力" + next.minPower +
                    "，现有" + state.martialPower + "。先习武积累。",
                0, false
            )
        }
        if (state.health < 50 || state.playerIllness > 0 || state.injuryLevel >= 2) {
            return ActionOutcome("气血伤病未愈，强行冲关恐走火入魔。", 0, false)
        }
        state.martialAttempts += 1
        val chance = (55 + (aptitudePercent(state) - 100) / 2 +
            (state.health - 70) / 5 - martialIndex(state) * 4).coerceIn(20, 95)
        val roll = ((state.name.hashCode() * 17 + state.martialAttempts * 29 +
            state.martialPower) % 100 + 100) % 100
        return if (roll < chance) {
            state.martialBreakthroughs += 1
            state.health = (state.health + 5).coerceAtMost(100)
            Relationships.ensure(state)
            state.people.forEach { person ->
                Relationships.changePerson(state, person, respectDelta = 3)
            }
            state.journal.add(0, "武道突破至" + next.label + "（" + state.age + "岁）。")
            trimJournal(state)
            ActionOutcome(
                "经脉轰鸣，内力贯通——武道突破至" + next.label + "！" +
                    next.note + "，寿元与战力随之提升。",
                180, true, -25
            )
        } else {
            state.injuryLevel = (state.injuryLevel + 1).coerceAtMost(3)
            state.health = (state.health - 10).coerceAtLeast(0)
            state.martialPower = (state.martialPower - 5)
                .coerceAtLeast(martialRealm(state).minPower)
            ActionOutcome(
                "冲关" + next.label + "失败，内力反噬受了内伤。（胜算" +
                    chance + "%）调养后再试。",
                180, false, -30
            )
        }
    }

    fun breakthroughBody(state: GameState): ActionOutcome {
        val next = BODY_STAGES.getOrNull(bodyIndex(state) + 1)
            ?: return ActionOutcome("肉身已至陆地神仙，人间极境。", 0, false)
        if (state.bodyPower < next.minPower) {
            return ActionOutcome(
                "气血未足：入" + next.label + "需气血" + next.minPower +
                    "，现有" + state.bodyPower + "。先锻体积累。",
                0, false
            )
        }
        if (state.health < 50 || state.playerIllness > 0 || state.injuryLevel >= 2) {
            return ActionOutcome("气血伤病未愈，不宜强行淬体进阶。", 0, false)
        }
        // 资源竞争：淬体丹既可炼化修为（灵修）也可淬体进阶（体修）。
        val pill = state.inventory["淬体丹"] ?: 0
        val meat = state.inventory["兽肉"] ?: 0
        if (pill <= 0 && meat < 2) {
            return ActionOutcome(
                "淬体进阶需淬体丹×1 或兽肉×2 补气血，行囊里不足。",
                0, false
            )
        }
        if (pill > 0) state.inventory["淬体丹"] = pill - 1
        else state.inventory["兽肉"] = meat - 2
        state.bodyAttempts += 1
        val chance = (55 + (aptitudePercent(state) - 100) / 2 +
            (state.health - 70) / 5 - bodyIndex(state) * 3).coerceIn(20, 95)
        val roll = ((state.name.hashCode() * 13 + state.bodyAttempts * 31 +
            state.bodyPower) % 100 + 100) % 100
        return if (roll < chance) {
            state.bodyBreakthroughs += 1
            state.health = (state.health + 8).coerceAtMost(100)
            state.journal.add(0, "体修突破至" + next.label + "（" + state.age + "岁）。")
            trimJournal(state)
            ActionOutcome(
                "气血翻涌，筋骨齐鸣——体修突破至" + next.label + "！" +
                    next.note + "，体力上限与防御提升。",
                180, true, -25
            )
        } else {
            state.injuryLevel = (state.injuryLevel + 1).coerceAtMost(3)
            state.health = (state.health - 12).coerceAtLeast(0)
            ActionOutcome(
                "淬体入" + next.label + "失败，筋骨受损。（胜算" + chance +
                    "%）补给已消耗，调养后再试。",
                180, false, -30
            )
        }
    }

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }
}
