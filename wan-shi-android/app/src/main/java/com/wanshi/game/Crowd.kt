package com.wanshi.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * 场景小人群系统（纯逻辑，可单测）：2.5D 场景里众多小人按日程
 * 走动/劳作/交谈/休息，程序化骨骼动作（见 pose），不是立牌贴图。
 * 小人有姓名/身份服饰/发型体型/全生命周期阶段（婴孩到白发佝偻、
 * 病卧），婚嫁/送葬/添丁按日确定性出现在场景里，生老病死看得见；
 * registry 供人物谱搜索定位，点小人可互动。
 * 生成确定性：同地点同日同人群，跨日轮换；人数随地点繁荣度与
 * 时辰变化，性能分级封顶（单 Canvas 绘制，无逐人 Composable）。
 */
object Crowd {

    enum class Role(val label: String, val robeArgb: Long, val trimArgb: Long, val hat: String) {
        FARMER("农夫", 0xFF7A6A4A, 0xFF5A4E36, "斗笠"),
        VENDOR("商贩", 0xFF8A5A3A, 0xFFD8B878, "幞头"),
        SCHOLAR("书生", 0xFFD8D2C0, 0xFF4A5A6A, "儒巾"),
        JIANGHU("江湖客", 0xFF3A4A5A, 0xFF9B5140, "束发"),
        CULTIVATOR("修士", 0xFFDCE8E2, 0xFF356B5B, "道髻"),
        WOMAN("妇人", 0xFFB87A8A, 0xFFF0D9D0, "发髻"),
        CHILD("孩童", 0xFF7AB87A, 0xFFF0D98A, "总角"),
        OFFICIAL("官差", 0xFF5A3A3A, 0xFFD8B878, "官帽"),
        MONK("僧人", 0xFFC98A4A, 0xFF8A5A2A, "光头"),
        ELDER("老者", 0xFF6A6A72, 0xFFB8B8C0, "白发")
    }

    /** 全生命周期阶段：身高/佝偻/发色随年龄变，一眼可辨。 */
    enum class LifeStage(
        val label: String, val heightScale: Float,
        val stoop: Float, val hairArgb: Long
    ) {
        BABY("婴孩", 0.32f, 0f, 0xFF2A2A2A),
        CHILD("孩童", 0.58f, 0f, 0xFF2A2A2A),
        YOUTH("少年", 0.82f, 0f, 0xFF1E1E24),
        ADULT("壮年", 1.0f, 0.02f, 0xFF1E1E24),
        MIDDLE("中年", 0.98f, 0.08f, 0xFF3A3A3A),
        OLD("老年", 0.88f, 0.34f, 0xFFE8E8E8)
    }

    enum class CrowdAction(val label: String) {
        WALK("赶路"), LABOR("劳作"), TALK("交谈"), REST("歇息"),
        LIE("病卧"), HELD("被抱着")
    }

    /** 作息：时辰×职业×年龄决定在干什么，动作与气泡都从这里出，
     * 不再随机抽动作（旧版夜里劳作交谈、孩童半夜赶集全是这么来的）。 */
    enum class Routine(val label: String, val action: CrowdAction) {
        SLEEP("睡觉", CrowdAction.REST), WAKE("晨起", CrowdAction.WALK),
        WORK("劳作", CrowdAction.LABOR), MARKET("摆摊", CrowdAction.LABOR),
        STUDY("读书", CrowdAction.TALK), CULTIVATE("打坐", CrowdAction.REST),
        PATROL("巡街", CrowdAction.WALK), PLAY("玩耍", CrowdAction.WALK),
        MEAL("吃饭", CrowdAction.TALK), NAP("午歇", CrowdAction.REST),
        HOME("回家", CrowdAction.WALK), REST("歇息", CrowdAction.REST),
        TALK("交谈", CrowdAction.TALK), ERRAND("赶路", CrowdAction.WALK)
    }

    /** 作息表。roll 0..1 只在该时辰允许的活动里选，不跨作息乱抽。
     * 夜睡 23-4（官差夜巡/修士打坐/江湖赶夜路为例外）、5晨起、
     * 6-8早饭晨作、9-11正业、12午饭、13午歇、14-17正业、
     * 18-19晚饭收摊、20归家、21-22睡前。孩童老人早睡晚起。 */
    fun routineOf(role: Role, stage: LifeStage, hour: Int, roll: Float): Routine {
        val h = ((hour % 24) + 24) % 24
        val youngOld = stage == LifeStage.CHILD || stage == LifeStage.OLD || role == Role.CHILD || role == Role.ELDER
        return when {
            h >= 23 || h < 4 -> when {
                role == Role.OFFICIAL && roll < 0.6f -> Routine.PATROL
                role == Role.CULTIVATOR && roll < 0.7f -> Routine.CULTIVATE
                role == Role.JIANGHU && roll < 0.35f -> Routine.ERRAND
                else -> Routine.SLEEP
            }
            h == 4 -> when {
                role == Role.MONK || role == Role.CULTIVATOR -> Routine.CULTIVATE
                role == Role.FARMER || role == Role.VENDOR -> if (roll < 0.5f) Routine.WAKE else Routine.SLEEP
                else -> Routine.SLEEP
            }
            h == 5 -> when {
                youngOld -> if (roll < 0.4f) Routine.WAKE else Routine.SLEEP
                role == Role.MONK || role == Role.CULTIVATOR -> Routine.CULTIVATE
                else -> Routine.WAKE
            }
            h in 6..8 -> when (role) {
                Role.VENDOR -> Routine.MARKET
                Role.FARMER, Role.WOMAN -> if (roll < 0.65f) Routine.WORK else Routine.MEAL
                Role.SCHOLAR -> Routine.STUDY
                Role.MONK -> if (roll < 0.5f) Routine.CULTIVATE else Routine.ERRAND
                Role.CHILD -> if (roll < 0.5f) Routine.PLAY else Routine.MEAL
                Role.OFFICIAL -> Routine.PATROL
                Role.CULTIVATOR -> if (roll < 0.6f) Routine.CULTIVATE else Routine.ERRAND
                else -> if (roll < 0.5f) Routine.MEAL else Routine.ERRAND
            }
            h in 9..11 || h in 14..17 -> when (role) {
                Role.VENDOR -> Routine.MARKET
                Role.FARMER, Role.WOMAN -> if (roll < 0.75f) Routine.WORK else Routine.TALK
                Role.SCHOLAR -> if (roll < 0.7f) Routine.STUDY else Routine.TALK
                Role.OFFICIAL -> Routine.PATROL
                Role.CHILD -> Routine.PLAY
                Role.ELDER -> if (roll < 0.5f) Routine.REST else Routine.TALK
                Role.MONK -> if (roll < 0.5f) Routine.CULTIVATE else Routine.ERRAND
                Role.CULTIVATOR -> if (roll < 0.5f) Routine.CULTIVATE else Routine.TALK
                else -> if (roll < 0.6f) Routine.ERRAND else Routine.TALK
            }
            h == 12 -> when (role) {
                Role.VENDOR -> Routine.MARKET // 午市正忙, 轮换吃饭不离摊
                Role.OFFICIAL -> if (roll < 0.5f) Routine.PATROL else Routine.MEAL
                else -> Routine.MEAL
            }
            h == 13 -> when {
                youngOld -> Routine.NAP
                role == Role.VENDOR -> Routine.MARKET
                role == Role.SCHOLAR -> Routine.STUDY
                roll < 0.45f -> Routine.NAP
                else -> Routine.REST
            }
            h in 18..19 -> when (role) {
                Role.VENDOR -> if (roll < 0.6f) Routine.MARKET else Routine.HOME
                Role.OFFICIAL -> Routine.PATROL
                Role.CHILD -> Routine.HOME
                else -> if (roll < 0.55f) Routine.MEAL else Routine.HOME
            }
            h == 20 -> when (role) {
                Role.OFFICIAL -> Routine.PATROL
                Role.CULTIVATOR -> Routine.CULTIVATE
                Role.SCHOLAR -> Routine.STUDY
                else -> if (roll < 0.5f) Routine.TALK else Routine.HOME
            }
            else -> when { // 21-22 睡前
                youngOld -> Routine.SLEEP
                role == Role.OFFICIAL && roll < 0.5f -> Routine.PATROL
                role == Role.CULTIVATOR -> Routine.CULTIVATE
                role == Role.SCHOLAR && roll < 0.5f -> Routine.STUDY
                roll < 0.35f -> Routine.TALK
                else -> Routine.SLEEP
            }
        }
    }

    /**
     * 作息标签的节气消费端：农户/农妇劳作时，标签由当前节气农事
     * 决定（如「芒种·抢收抢种」），不再全年一个「劳作」；其余职业
     * 与非劳作时段保持原标签。动作仍走 [Routine.action]，气泡侧
     * Village3DScene 对未知标签有 LABOR 兜底，不改其门禁。
     */
    fun routineLabel(role: Role, routine: Routine, info: Seasons.Info): String =
        if (routine == Routine.WORK && (role == Role.FARMER || role == Role.WOMAN))
            info.solarTerm + "·" + info.farmTask
        else routine.label

    enum class DayEvent(val label: String) {
        NONE(""), WEDDING("婚嫁"), FUNERAL("送葬"), BIRTH("添丁"), FAIR("赶集")
    }

    data class Agent(
        val seed: Int,
        val name: String,
        val role: Role,
        val stage: LifeStage,
        val action: CrowdAction,
        /** 地面纵深 0.58..0.94（越大越靠前、个头越大）。 */
        val laneY: Float,
        val x0: Float, val x1: Float,
        val speed: Float,
        val phase: Float,
        /** 体型宽窄 0.8 瘦 .. 1.3 胖。 */
        val bodyWidth: Float,
        val hasBaby: Boolean = false,
        val eventTag: String = "",
        /** v0.4.2 点选对话（可见修士等特殊在场者）。 */
        val dialogue: String = "",
        /** 作息状态（睡觉/晨起/劳作/午饭/收摊/夜巡/打坐…），气泡与动作同源。 */
        val routine: String = "",
        /** 与玩家亲密度（命名NPC），气泡称呼据此分陌生/熟络。 */
        val affinity: Int = 0,
        /** 命名 NPC 真职业（PersonState.occupation），气泡语料选取用；人群为空走 Role 兜底。 */
        val occupation: String = "",
        /** 命名 NPC 性格（DialogueLibrary.personalityOf），气泡语气权重用。 */
        val personality: String = "",
        /** 命名 NPC 贫富档（DialogueCorpusPack.wealthTier），气泡贫富门禁用。 */
        val wealthTier: String = "温饱"
    )

    data class Pos(val x: Float, val y: Float, val facing: Float, val moving: Boolean)

    /** 骨骼姿态（归一化，UI 按身高缩放绘制）：关节角度/位移随动作相位变。 */
    data class Pose(
        val bob: Float, val torsoLean: Float, val headNod: Float,
        val armSwingL: Float, val armSwingR: Float,
        val elbowL: Float, val elbowR: Float,
        val legSwingL: Float, val legSwingR: Float,
        val kneeL: Float, val kneeR: Float, val hipDrop: Float
    )

    private val SURNAMES = listOf(
        "沈", "顾", "林", "苏", "陆", "周", "赵", "钱", "孙", "李",
        "王", "张", "刘", "陈", "杨", "黄", "徐", "胡", "朱", "高")
    private val GIVEN = listOf(
        "二牛", "小满", "阿禾", "长生", "秀兰", "铁柱", "春花", "大山",
        "月娘", "阿福", "青山", "玉儿", "石头", "桂英", "明轩", "小翠",
        "老根", "杏儿", "文才", "招娣", "平安", "喜儿", "守义", "荷花")

    /** 地点繁荣度 0..100：决定小人数量与身份构成。 */
    fun prosperity(location: String, hour: Int, marketDay: Boolean): Int {
        var base = when {
            location.contains("临江府") || location.contains("京") -> 95
            location.contains("集市") || location.contains("坊市") -> 88
            location.contains("县") -> 78
            location.contains("镇") -> 62
            location.contains("渔港") || location.contains("边塞") -> 55
            location.contains("村") || location.contains("田地") -> 42
            location.contains("溪") || location.contains("书斋") -> 30
            location.contains("山") || location.contains("林") || location.contains("古观") -> 18
            else -> 48
        }
        if (marketDay && base >= 55) base += 10
        // 夜里街上人少，清晨与傍晚最热闹。
        base = when (hour) {
            in 0..4 -> base / 6
            5 -> base / 3
            in 6..8 -> (base * 0.85).toInt()
            in 9..16 -> base
            in 17..19 -> (base * 0.9).toInt()
            in 20..21 -> base / 2
            else -> base / 4
        }
        return base.coerceIn(2, 100)
    }

    /** 性能分级人数封顶：高 42 / 中 26 / 低 14 / 关 0。 */
    fun countFor(prosperity: Int, tier: Int): Int {
        val cap = when (tier) { 0 -> 0; 1 -> 14; 2 -> 26; else -> 42 }
        if (cap == 0) return 0
        return (2 + prosperity * cap / 100).coerceIn(2, cap)
    }

    fun dayEvent(location: String, absoluteDay: Long): DayEvent {
        val roll = (SceneDynamics.hash01(
            (absoluteDay * 31 + location.hashCode()).toInt()) * 100).toInt()
        return when {
            roll < 14 -> DayEvent.WEDDING
            roll < 26 -> DayEvent.FUNERAL
            roll < 38 -> DayEvent.BIRTH
            roll < 55 -> DayEvent.FAIR
            else -> DayEvent.NONE
        }
    }

    fun lifeEventText(state: GameState): String {
        val day = Seasons.absoluteDay(state.year, state.month, state.day)
        return when (dayEvent(state.location, day)) {
            DayEvent.WEDDING -> state.location + "今日有人家办喜事，迎亲队伍敲锣打鼓过街。"
            DayEvent.FUNERAL -> state.location + "今日有人家送葬，白衣队伍缓缓出城，路人侧身让道。"
            DayEvent.BIRTH -> state.location + "今日有人家添丁，抱婴的妇人被邻里围着道喜。"
            DayEvent.FAIR -> state.location + "今日逢集，街上人来人往，摊贩吆喝声不断。"
            DayEvent.NONE -> ""
        }
    }

    private fun roleFor(location: String, r: Float, stage: LifeStage): Role {
        if (stage == LifeStage.OLD && r < 0.5f) return Role.ELDER
        if (stage == LifeStage.CHILD || stage == LifeStage.YOUTH && r < 0.3f) return Role.CHILD
        val cultivatorBias = if (location.contains("坊市") || location.contains("古观")) 0.22f else 0.04f
        val officialBias = if (location.contains("县") || location.contains("府")) 0.10f else 0.02f
        return when {
            r < cultivatorBias -> Role.CULTIVATOR
            r < cultivatorBias + officialBias -> Role.OFFICIAL
            r < 0.30f -> Role.FARMER
            r < 0.48f -> Role.VENDOR
            r < 0.60f -> Role.WOMAN
            r < 0.72f -> Role.SCHOLAR
            r < 0.84f -> Role.JIANGHU
            r < 0.92f -> Role.MONK
            else -> Role.FARMER
        }
    }

    private fun stageFor(r: Float): LifeStage = when {
        r < 0.10f -> LifeStage.CHILD
        r < 0.24f -> LifeStage.YOUTH
        r < 0.62f -> LifeStage.ADULT
        r < 0.84f -> LifeStage.MIDDLE
        else -> LifeStage.OLD
    }

    /**
     * 生成当前场景人群（确定性）。tier: 0 关 1 低 2 中 3 高。
     * 保证生命周期可见：人多时必有孩童、老者，偶有病卧者；
     * 当日婚嫁/送葬/添丁事件小队并入人群。
     */
    fun agents(state: GameState, tier: Int = 3): List<Agent> {
        val day = Seasons.absoluteDay(state.year, state.month, state.day)
        val season = Seasons.of(state)
        val prosp = prosperity(state.location, state.hour, season.isMarketDay)
        val count = countFor(prosp, tier)
        if (count == 0) return namedAgents(state)
        val baseSeed = (day * 1000003L + state.location.hashCode() * 9176L).toInt()
        val list = namedAgents(state).toMutableList()
        for (i in 0 until count) {
            val seed = baseSeed + i * 7919
            fun h(k: Int) = SceneDynamics.hash01(seed + k * 131)
            var stage = stageFor(h(1))
            if (i == 0 && count >= 8) stage = LifeStage.OLD
            if (i == 1 && count >= 8) stage = LifeStage.CHILD
            val role = roleFor(state.location, h(2), stage)
            val routine = routineOf(role, stage, state.hour, h(3))
            val action = if (i == 2 && count >= 14) CrowdAction.LIE else routine.action
            val laneY = 0.60f + h(4) * 0.34f
            val x0 = 0.04f + h(5) * 0.85f
            val span = 0.25f + h(6) * 0.6f
            val x1 = if (h(7) < 0.5f) (x0 + span).coerceAtMost(0.97f)
                else (x0 - span).coerceAtLeast(0.03f)
            list += Agent(
                seed = seed,
                name = SURNAMES[(h(8) * SURNAMES.size).toInt().coerceIn(0, SURNAMES.size - 1)] +
                    GIVEN[(h(9) * GIVEN.size).toInt().coerceIn(0, GIVEN.size - 1)],
                role = role, stage = stage, action = action,
                laneY = if (action == CrowdAction.LIE) 0.66f else laneY,
                x0 = if (action == CrowdAction.LIE) 0.08f else x0,
                x1 = x1,
                speed = (0.018f + h(10) * 0.03f) *
                    (if (stage == LifeStage.CHILD) 1.5f else if (stage == LifeStage.OLD) 0.55f else 1f),
                phase = h(11) * 6.28f,
                bodyWidth = 0.8f + h(12) * 0.5f,
                hasBaby = role == Role.WOMAN && h(13) < 0.18f,
                routine = if (action == CrowdAction.LIE) "病卧"
                    else routineLabel(role, routine, season)
            )
        }
        // 当日生老病死事件小队：婚嫁红队 / 送葬白队 / 添丁抱婴。
        // 都是白天的事: 夜里(21-5)不出队, 不半夜迎亲送葬。
        when (if (state.hour in 6..20) dayEvent(state.location, day) else DayEvent.NONE) {
            DayEvent.WEDDING -> {
                list += eventAgent(baseSeed, 901, "新郎官", Role.SCHOLAR, LifeStage.ADULT,
                    0.30f, 0.78f, "婚嫁")
                list += eventAgent(baseSeed, 902, "新娘子", Role.WOMAN, LifeStage.YOUTH,
                    0.36f, 0.78f, "婚嫁")
                list += eventAgent(baseSeed, 903, "迎亲鼓手", Role.VENDOR, LifeStage.ADULT,
                    0.22f, 0.80f, "婚嫁")
                list += eventAgent(baseSeed, 904, "抬轿的", Role.FARMER, LifeStage.ADULT,
                    0.44f, 0.80f, "婚嫁")
            }
            DayEvent.FUNERAL -> {
                list += eventAgent(baseSeed, 911, "披麻孝子", Role.FARMER, LifeStage.MIDDLE,
                    0.34f, 0.76f, "送葬")
                list += eventAgent(baseSeed, 912, "抬棺的", Role.FARMER, LifeStage.ADULT,
                    0.42f, 0.78f, "送葬")
                list += eventAgent(baseSeed, 913, "送葬老妪", Role.ELDER, LifeStage.OLD,
                    0.26f, 0.74f, "送葬")
            }
            DayEvent.BIRTH -> {
                list += eventAgent(baseSeed, 921, "抱婴妇人", Role.WOMAN, LifeStage.ADULT,
                    0.40f, 0.82f, "添丁", hasBaby = true)
                list += eventAgent(baseSeed, 922, "道喜的邻里", Role.WOMAN, LifeStage.MIDDLE,
                    0.48f, 0.82f, "添丁")
            }
            else -> {}
        }
        // v0.4.2 可见修士进场景：驻留散修/宗门弟子/坊市摊/落魄借宿，
        // 按策划可见密度日程在场，骨骼小人+点选对话（SpiritRootNpc）。
        for ((vi, vis) in SpiritRootNpc.visibleToday(state).withIndex()) {
            val (vx, vlane, vact) = when (vis.kind) {
                SpiritRootNpc.VisibleKind.RESIDENT -> Triple(0.62f, 0.78f, CrowdAction.TALK)
                SpiritRootNpc.VisibleKind.DISCIPLE -> Triple(0.20f, 0.72f, CrowdAction.WALK)
                SpiritRootNpc.VisibleKind.MARKET_STALL -> Triple(0.34f, 0.85f, CrowdAction.TALK)
                else -> Triple(0.16f, 0.80f, CrowdAction.REST)
            }
            list += Agent(
                seed = baseSeed + 950 + vi * 37, name = vis.name,
                role = Role.CULTIVATOR, stage = LifeStage.ADULT, action = vact,
                laneY = vlane, x0 = vx, x1 = (vx + 0.45f).coerceAtMost(0.96f),
                speed = 0.030f, phase = vi * 1.3f, bodyWidth = 0.95f,
                // 境界/灵根不进名牌（2026-12-19 拍板）：eventTag 会经
                // describe/人物谱直达界面，只留身份，境界靠探查标记。
                eventTag = "修士可见·" + vis.kind.label,
                dialogue = vis.dialogue
            )
        }
        return list
    }

    /** 命名 NPC 进场景：与玩家同地点的熟人以骨骼小人按日程走动，
     * 名牌由渲染层避让绘制，点选交谈（eventTag=命名）。不再底部排纸片人。 */
    fun namedAgents(state: GameState): List<Agent> =
        state.people.filter { it.location == state.location }.take(6).mapIndexed { i, person ->
            val seed = person.id.hashCode()
            val role = Professions.roleOf(person.occupation)
            val stage = if (seed % 3 == 0) LifeStage.MIDDLE else LifeStage.ADULT
            val routine = routineOf(role, stage, state.hour,
                SceneDynamics.hash01(seed + state.hour * 131))
            Agent(
                seed = seed, name = person.name, role = role, stage = stage,
                action = routine.action,
                laneY = 0.62f + (i % 3) * 0.11f,
                x0 = 0.14f + i * 0.15f, x1 = (0.14f + i * 0.15f + if (routine.action == CrowdAction.WALK) 0.30f else -0.10f)
                    .coerceIn(0.05f, 0.95f),
                speed = 0.020f + (i % 3) * 0.006f,
                phase = (seed % 628) / 100f, bodyWidth = 0.92f + (seed % 5) * 0.07f,
                eventTag = "命名",
                routine = routineLabel(role, routine, Seasons.of(state)),
                affinity = person.affinity,
                occupation = person.occupation,
                personality = DialogueLibrary.personalityOf(person),
                wealthTier = DialogueCorpusPack.wealthTier(person.wealth)
            )
        }

    private fun eventAgent(
        baseSeed: Int, slot: Int, name: String, role: Role, stage: LifeStage,
        x: Float, laneY: Float, tag: String, hasBaby: Boolean = false
    ): Agent = Agent(
        seed = baseSeed + slot, name = name, role = role, stage = stage,
        action = if (tag == "添丁") CrowdAction.TALK else CrowdAction.WALK,
        laneY = laneY, x0 = x, x1 = (x + 0.45f).coerceAtMost(0.96f),
        speed = if (tag == "送葬") 0.012f else 0.022f,
        phase = slot * 0.7f, bodyWidth = 1f, hasBaby = hasBaby, eventTag = tag,
        routine = tag
    )

    /** 小人位置：行走者沿路径往返，劳作/交谈/休息/病卧原地。 */
    fun posAt(agent: Agent, tSec: Float): Pos {
        if (agent.action != CrowdAction.WALK) {
            return Pos(agent.x0, agent.laneY,
                if (SceneDynamics.hash01(agent.seed) < 0.5f) 1f else -1f, false)
        }
        val span = abs(agent.x1 - agent.x0).coerceAtLeast(0.05f)
        val period = 2f * span / agent.speed.coerceAtLeast(0.004f)
        val u = SceneDynamics.frac((tSec + agent.phase * 10f) / period)
        // 停步转身: 每段路程 smoothstep 缓入缓出, 端点速度->0 再掉头,
        // 不再三角波瞬时反向+满速侧滑 (僵尸漂移)。中段峰值 1.5 倍均速。
        val leg = if (u < 0.5f) u * 2f else 2f - u * 2f
        val tri = leg * leg * (3f - 2f * leg)
        val x = agent.x0 + (agent.x1 - agent.x0) * tri
        val facing = if ((agent.x1 > agent.x0) == (u < 0.5f)) 1f else -1f
        // 纵深随行走微变，营造斜穿街道感。
        val y = agent.laneY + sin((tri * PI).toDouble()).toFloat() * 0.02f
        return Pos(x, y, facing, true)
    }

    /**
     * 程序化骨骼姿态：步态摆臂屈膝、劳作弯腰挥臂、交谈手势点头、
     * 休息坐姿、病卧平躺。相位由时间驱动，动作连续不跳帧。
     */
    fun pose(agent: Agent, tSec: Float): Pose {
        val p = tSec + agent.phase
        return when (agent.action) {
            CrowdAction.WALK -> {
                val step = sin((p * 7.0).toDouble()).toFloat()
                val step2 = sin((p * 7.0 + PI).toDouble()).toFloat()
                Pose(
                    bob = abs(sin((p * 7.0).toDouble()).toFloat()) * 0.035f,
                    torsoLean = 0.06f + agent.stage.stoop,
                    headNod = sin((p * 3.5).toDouble()).toFloat() * 0.03f,
                    armSwingL = step * 0.55f, armSwingR = step2 * 0.55f,
                    elbowL = 0.35f + step2 * 0.15f, elbowR = 0.35f + step * 0.15f,
                    legSwingL = step * 0.6f, legSwingR = step2 * 0.6f,
                    kneeL = (0.5f + step2 * 0.5f) * 0.7f,
                    kneeR = (0.5f + step * 0.5f) * 0.7f,
                    hipDrop = 0f
                )
            }
            CrowdAction.LABOR -> {
                val chop = sin((p * 3.4).toDouble()).toFloat()
                Pose(
                    bob = chop * 0.02f,
                    torsoLean = 0.42f + chop * 0.18f + agent.stage.stoop,
                    headNod = chop * 0.08f,
                    armSwingL = -0.9f + chop * 0.7f, armSwingR = -0.9f + chop * 0.7f,
                    elbowL = 0.5f, elbowR = 0.5f,
                    legSwingL = 0.18f, legSwingR = -0.18f,
                    kneeL = 0.25f, kneeR = 0.25f, hipDrop = 0.04f
                )
            }
            CrowdAction.TALK -> {
                val gesture = sin((p * 2.6).toDouble()).toFloat()
                Pose(
                    bob = SceneDynamics.breathOffset(agent.seed % 7, tSec) * 0.006f,
                    torsoLean = 0.03f + agent.stage.stoop,
                    headNod = sin((p * 1.8).toDouble()).toFloat() * 0.09f,
                    armSwingL = -0.25f + gesture * 0.3f,
                    armSwingR = -0.55f - gesture * 0.35f,
                    elbowL = 0.7f, elbowR = 0.9f + gesture * 0.3f,
                    legSwingL = 0.06f, legSwingR = -0.06f,
                    kneeL = 0.08f, kneeR = 0.08f, hipDrop = 0f
                )
            }
            CrowdAction.REST -> Pose(
                bob = SceneDynamics.breathOffset(agent.seed % 7, tSec) * 0.008f,
                torsoLean = 0.12f + agent.stage.stoop,
                headNod = sin((p * 0.7).toDouble()).toFloat() * 0.05f,
                armSwingL = -0.15f, armSwingR = -0.15f,
                elbowL = 0.9f, elbowR = 0.9f,
                legSwingL = 0.85f, legSwingR = 0.85f,
                kneeL = 1.25f, kneeR = 1.25f, hipDrop = 0.30f
            )
            CrowdAction.LIE, CrowdAction.HELD -> Pose(
                bob = SceneDynamics.breathOffset(agent.seed % 7, tSec) * 0.01f,
                torsoLean = 1.45f, headNod = 0f,
                armSwingL = 0.1f, armSwingR = 0.1f, elbowL = 0.2f, elbowR = 0.2f,
                legSwingL = 0.05f, legSwingR = -0.05f, kneeL = 0.1f, kneeR = 0.1f,
                hipDrop = 0.55f
            )
        }
    }

    /** 点小人互动文案（身份/阶段/正在做什么/事件）。 */
    fun describe(agent: Agent, location: String): String {
        if (agent.dialogue.isNotEmpty()) return agent.name + "（" + agent.eventTag +
            "）在" + location + "。他说：「" + agent.dialogue + "」"
        val doing = when {
            agent.eventTag == "婚嫁" -> "正随迎亲队伍过街，喜气洋洋"
            agent.eventTag == "送葬" -> "正随送葬队伍缓行，神色肃穆"
            agent.eventTag == "添丁" -> "正围着新生的婴孩道喜"
            agent.hasBaby -> "怀里抱着襁褓中的婴孩，轻声哄着"
            agent.action == CrowdAction.LIE -> "病卧在墙根下，盖着薄被，气息微弱——找大夫来瞧瞧"
            agent.action == CrowdAction.WALK -> "正沿街赶路"
            agent.action == CrowdAction.LABOR -> "正埋头劳作，汗珠顺着脸颊往下淌"
            agent.action == CrowdAction.TALK -> "正与旁人交谈，说到兴起处比手画脚"
            else -> "正坐在路边歇息"
        }
        return agent.name + "（" + agent.role.label + " · " + agent.stage.label +
            "）在" + location + doing + "。"
    }

    /** 人物谱小人注册表：可搜索、可定位（高亮标记）。 */
    fun registry(state: GameState, tier: Int = 3): List<Agent> = agents(state, tier)

    fun find(state: GameState, query: String, tier: Int = 3): List<Agent> {
        val q = query.trim()
        if (q.isEmpty()) return registry(state, tier)
        return registry(state, tier).filter {
            it.name.contains(q) || it.role.label.contains(q) ||
                it.stage.label.contains(q) || it.eventTag.contains(q)
        }
    }
}
