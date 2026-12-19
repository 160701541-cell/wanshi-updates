package com.wanshi.game

/**
 * P5.2 寿元与轮回转世（用户 2026-12-16 拍板）。
 *
 * 寿元按《凡人修仙传》尺度对齐（用户 2026-12-16 拍板）：
 * 凡人约九十上下、炼气百余年、筑基二百余年、结丹五百余年、
 * 元婴千余年、化神二千余年，炼虚以上理论长生以天劫为限
 * （此处取有限上限作引擎值）。基础寿元由出身与先天体质
 * （姓名确定性推导，同一角色恒定）浮动；修行积累分档为境界，
 * 境界显著延寿。界面只展示寿元预估区间，不精确到年。
 *
 * 防误死：离线同步不老死——世界时钟推进到寿元临界即停，
 * 等玩家上线处理（修炼延寿或坦然面对）；死亡前有衰老/病重
 * 预警纪事。死亡只在玩家在线行动结算时触发，触发后生成
 * 人生结算并等待轮回选择，重复结算不重复触发。
 *
 * 轮回：世数递增，重新选出身开始新一世；上一世纪事摘要、
 * 前世记忆碎片与因果标记带入（故人好感微调、前世遗赠线索
 * 入纪事），资产不直接继承防刷，主线可重走但有前世提示。
 */
object Lifespan {
    data class Realm(val label: String, val minCultivation: Int, val lifespanBonus: Int)

    /**
     * 境界链（用户设定原文，见 docs/development/SETTINGS_ABSORBED.md）：
     * 凡人/武道 -> 炼气 -> 筑基 -> 结丹 -> 元婴 -> 化神 -> 炼虚
     * -> 合体 -> 大乘 -> 渡劫/飞升；每境 12 层（用户 2026-12-16
     * 拍板，覆盖设定稿炼气 1-13 层/其余初-中-后的写法）。
     * 寿元上限按《凡人修仙传》尺度：凡人约 90、炼气 120、
     * 筑基 230、结丹 520、元婴 1100、化神 2200、炼虚 4500、
     * 合体 9000、大乘 18000、渡劫取大乘两倍作引擎上限。
     * lifespanBonus = 上限 - 90（凡人基础寿元中值）。
     * 武道/体修寿元加成见 Martial，取三线最高不叠加。
     * 前五境修为门槛与旧版一致，旧档境界不回退。
     */
    /** 凡人基础寿元中值（凡人修仙传凡俗尺度）。 */
    const val MORTAL_BASE_LIFESPAN = 90

    val REALMS = listOf(
        Realm("凡人", 0, 0),
        Realm("炼气", 50, 30),
        Realm("筑基", 150, 140),
        Realm("结丹", 400, 430),
        Realm("元婴", 1000, 1010),
        Realm("化神", 2500, 2110),
        Realm("炼虚", 6000, 4410),
        Realm("合体", 15000, 8910),
        Realm("大乘", 40000, 17910),
        Realm("渡劫", 100000, 35910)
    )

    /** 每境层数（用户拍板）。 */
    const val LAYERS_PER_REALM = 12

    fun realmOf(cultivation: Int): Realm =
        REALMS.lastOrNull { cultivation >= it.minCultivation } ?: REALMS.first()

    fun nextRealm(cultivation: Int): Realm? =
        REALMS.firstOrNull { cultivation < it.minCultivation }

    /** 先天体质浮动：由姓名确定性推导 -4..+4，同一角色恒定。 */
    fun constitution(name: String): Int =
        ((name.hashCode() % 9) + 9) % 9 - 4

    fun originBonus(background: String): Int = when {
        background.contains("修士") -> 4
        background.contains("猎户") -> 2
        background.contains("读书") -> 1
        background.contains("行商") -> -1
        else -> 0
    }

    /**
     * 寿元（年）：凡人约 82..98（凡人修仙传凡俗尺度），
     * 灵修境界逐档显著延长；武道/体修加成取三线最高不叠加。
     */
    fun lifespanYears(state: GameState): Int =
        MORTAL_BASE_LIFESPAN + constitution(state.name) +
            originBonus(state.background) +
            maxOf(Cultivation.realm(state).lifespanBonus,
                Martial.lifespanBonus(state))

    /** 寿元预估区间文案：不精确到年，保留未知感。 */
    fun estimateText(state: GameState): String {
        val lifespan = lifespanYears(state)
        val realm = Cultivation.realm(state)
        val remaining = lifespan - state.age
        val outlook = when {
            remaining <= 0 -> "寿元将尽，天命难违"
            remaining <= 5 -> "暮年将至，寿元所剩无几"
            remaining <= 15 -> "已入暮年，宜早做打算"
            else -> "寿元尚足"
        }
        val spread = maxOf(5, lifespan / 20)
        return "第" + state.lifeNumber + "世 · " + realm.label +
            " · 年龄" + state.age + "岁 · 寿元预估" +
            (lifespan - spread) + "~" + (lifespan + spread) + "岁 · " + outlook
    }

    fun isAtCriticalAge(state: GameState): Boolean =
        state.age >= lifespanYears(state) - 1

    /**
     * 离线/世界时钟同步的寿元上限（游戏日）：推进不得越过寿元
     * 临界年，停在临界等玩家上线。已临界返回 0。
     */
    fun maxSyncDays(state: GameState): Long {
        val yearsLeft = lifespanYears(state) - 1 - state.age
        if (yearsLeft < 0) return 0L
        val dayOfYear = (state.month - 1) * 30L + state.day
        return yearsLeft * 360L + (360L - dayOfYear)
    }

    /** 死亡判定：寿元耗尽，或重病且气血垂危。 */
    fun deathCause(state: GameState): String? = when {
        state.dead -> null
        Medical.fatalCause(state) != null && state.health <= 0 ->
            Medical.fatalCause(state)
        state.health <= 0 -> "气血耗尽"
        state.age >= lifespanYears(state) -> "寿元耗尽"
        state.playerIllness >= 2 && state.health <= 5 -> "重病不治"
        state.injuryLevel >= 3 && state.health <= 3 -> "重伤不治"
        else -> null
    }

    /**
     * 在线行动结算后检查死亡：只触发一次，生成人生结算摘要
     * 并置 dead，等待玩家选择轮回出身。返回结算文案或 null。
     */
    fun checkDeath(state: GameState): String? {
        if (state.dead) {
            // 旧档/异常路径已 dead 但结算文案为空：补齐，弹窗永不空白卡死。
            if (state.deathSummary.isBlank()) {
                state.deathSummary = lifeSummary(state, "气血耗尽")
            }
            return null
        }
        val cause = deathCause(state) ?: return null
        Medical.recordDeath(state, cause)
        state.dead = true
        val summary = lifeSummary(state, cause)
        state.deathSummary = summary
        state.journal.add(0, summary)
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
        return summary
    }

    fun lifeSummary(state: GameState, cause: String): String {
        val closest = state.people.maxByOrNull { it.affinity }
        val questText = when {
            state.mainQuestStage >= 10 -> "主线两卷已了"
            state.mainQuestStage >= 6 -> "主线行至第二卷"
            else -> "主线行至第一卷"
        }
        return "第" + state.lifeNumber + "世终了：" + state.name + "（" +
            state.background + "）享年" + state.age + "岁，" + cause + "。" +
            "境界" + Cultivation.realm(state).label + "（修行积累" +
            state.cultivation + "），身后银钱" + state.silver + "两，" +
            questText + "。" +
            (closest?.let {
                "生前最亲近之人是" + it.name + "（亲近" + it.affinity + "）。"
            } ?: "") +
            "轮回之门已开，可转世再入人间。"
    }

    /**
     * 轮回因果：把上一世摘要与标记写入新一世状态（fresh）。
     * 资产不继承；故人好感微调 +3（似曾相识），前世遗赠只给
     * 线索入纪事，不给银钱物品，防轮回刷资产。
     */
    /**
     * 转世入世：路径见 Reincarnation.Path。默认自动——有后代
     * 血脉承继，无后代魂穿投胎（保留前世记忆渐醒）。
     * 新开局（fresh）不走这里：全新角色无记忆、世界亦新。
     */
    fun applyReincarnation(
        previous: GameState, fresh: GameState,
        path: Reincarnation.Path? = null
    ) {
        // 幂等守卫(save-land-1222): 死亡弹窗狂点/重入不得重复结算
        // 继承点与纪事; fresh 已带本世结算标记则整段跳过。
        if (SaveGuard.alreadySettled(fresh, previous)) return
        // P4.27: 上一世成就/境界/寿终折算继承点，跨世成就保留。
        val gained = StartPools.carryToNextLife(previous, fresh)
        fresh.journal.add(0, SaveGuard.settleMarker(previous) +
            "【继承点】上一世结算 +" + gained +
            "，现有 " + fresh.inheritancePoints +
            " 点，可兑换身份/天赋抽取/开局物资。")
        val chosen = path ?: if (
            Succession.livingChildren(previous).isNotEmpty()
        ) Reincarnation.Path.HEIR else Reincarnation.Path.SOUL_REBIRTH
        Reincarnation.startNextLife(previous, fresh, chosen)
        Relationships.ensure(fresh)
        // 故人似曾相识的微调只给投胎（夺舍认脸、身穿无人识）。
        if (chosen == Reincarnation.Path.SOUL_REBIRTH) {
            fresh.people.forEach { person ->
                Relationships.changePerson(fresh, person, closenessDelta = 3)
            }
        }
        // 轮回出口保活：新一世绝不带着 dead/气血0/重病重伤出生，
        // 否则弹窗关了立刻再死，形成真机卡死循环。
        fresh.dead = false
        fresh.deathSummary = ""
        if (fresh.health < 50) fresh.health = 50
        if (fresh.stamina < 40) fresh.stamina = 40
        fresh.playerIllness = 0
        fresh.injuryLevel = 0
        if (fresh.hunger > 60) fresh.hunger = 60
    }

    /** 每日预警：进入暮年/寿元临界时克制写入纪事（每年至多一次）。 */
    fun settleDay(state: GameState, crossedYear: Boolean): List<String> {
        if (!crossedYear || state.dead) return emptyList()
        val remaining = lifespanYears(state) - state.age
        return when {
            remaining <= 1 -> listOf(
                "你感到大限将至，气血如残烛。修炼延寿或安排后事，都该趁早。"
            )
            remaining == 5 -> listOf(
                "镜中白发渐多，你已入暮年，寿元所剩无几。"
            )
            remaining == 15 -> listOf(
                "岁月不饶人，你渐觉精力不如从前，开始留意养生与修行。"
            )
            else -> emptyList()
        }
    }
}
