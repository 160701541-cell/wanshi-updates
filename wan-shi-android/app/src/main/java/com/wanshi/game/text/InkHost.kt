package com.wanshi.game.text

import com.wanshi.game.Cultivation
import com.wanshi.game.GameState
import com.wanshi.game.Relationships

/**
 * 《万世》ink 宿主接线（batch5 B路，2026-12-30）。
 *
 * InkBridge.kt 是端口层（BladeInkStory/InkSession/InkFallback），本文件是
 * 宿主层：引擎账本真实现 [EngineInkLedger] + 变量双向同步/提议校验 +
 * beat/兜底状态 [InkHostController]。MainActivity 只做 assets 加载、
 * 组装注入 TextHostState、指令路由（ink:choose:N / ink:jump:<knot>）。
 *
 * 数值铁律（ink-eval 定案）：ink 脚本只说话/分支/提议；好感/旧怨/信任/
 * 银两/业障真相全在引擎 GameState。写账只有 EXTERNAL 白名单两条路
 * （spend_silver / apply_relation），经本文件校验钳制后落引擎账本；
 * 脚本给 ink VAR 赋值只登记提议、永不落账（见 onVariableProposal）。
 *
 * 脚本 VAR 表与 assets/ink/world_bible.ink 声明逐一对齐（12 个）：
 * player_name/place_name/npc_name/hour_label/weather_label/season_label
 * （字符串槽位）+ favor/grudge/trust/silver/realm_tier/karma（数值镜像，
 * 引擎→ink 单向注入，脚本读数以 EXTERNAL 查询为真相）。
 */

object InkHostConfig {
    /** 编译产物路径：inklecate main.ink -> main.ink.json（A路编译步产出）。 */
    const val ASSET_PATH = "ink/main.ink.json"

    /** 存档 inkStoryId：与 main.ink 全局 tag version:seed1 对齐；换版改此值，
     *  旧 state 与新故事对不上时宿主丢弃重开并明示（TextSave 口径）。 */
    const val STORY_ID = "main-seed1"

    /** 全部 VAR 声明（world_bible.ink 12 + dialogue.ink 赠礼槽位 2，
     *  syncVars 只注入表内变量；gift_tier 0..100 与引擎赠礼 severity 同口径）。 */
    val SCRIPT_VARS: List<String> = listOf(
        "player_name", "place_name", "npc_name",
        "hour_label", "weather_label", "season_label",
        "favor", "grudge", "trust", "silver", "realm_tier", "karma",
        "gift_name", "gift_tier",
    )

    /** 数值镜像变量的合法域（提议校验 + 注入钳制同口径）。 */
    val NUMERIC_VAR_RANGES: Map<String, IntRange> = mapOf(
        "favor" to -100..100,
        "grudge" to 0..100,
        "trust" to 0..100,
        "silver" to 0..10_000_000,
        "realm_tier" to 0..6,
        "karma" to 0..100,
        "gift_tier" to 0..100,
    )

    /** 种子事件 knot 白名单（ink:jump 只许跳表内，防指令流任意跳脚本）。 */
    val JUMPABLE_KNOTS: Map<String, String> = linkedMapOf(
        "event_caravan_late" to "商队迟到",
        "event_grudge_confront" to "旧怨寻仇",
        "event_market_bargain" to "坊市捡漏",
        "dialogue_opening" to "与人搭话",
        "dialogue_rumor" to "市井流言",
        // batch5 C路新增 6 knot（路由映射见 InkRouting）
        "event_daily_fire" to "邻里走水",
        "event_rel_trust" to "信任托付",
        "event_hazard_famine" to "饥荒年景",
        "dialogue_chat_start" to "交谈开场",
        "dialogue_debate_dao" to "论道",
        "dialogue_gift_response" to "赠礼回应",
    )

    /** 单次 apply_relation 各维增量钳制（防脚本/MOD 一拍刷满关系）。 */
    const val RELATION_DELTA_CAP = 30

    /** 单次 spend_silver 上限（超限拒绝，脚本走穷/失败分支）。 */
    const val SPEND_SILVER_CAP = 100_000
}

/**
 * InkLedger 真实现：直读/直写引擎 GameState。
 * 好感=relationships[id].closeness（缺记录回落 person.affinity 镜像，
 * 与 MainActivity 组装口径一致）；旧怨=resentment、信任=trust；
 * 银两=state.silver；境界=Cultivation.realmIndex 钳 0..6；
 * 业障=state.karmicDebt 钳 0..100（state.karma 是功德，不混）。
 * 关系落账走 Relationships.changePerson/changeFamily 唯一入口
 * （四维钳制+affinity 镜像同步+lastInteractionDay），不手改字段。
 * onChanged：落账后回调宿主存档/刷新（EXTERNAL 在 advance 中途触发，
 * 宿主只置脏标记，advance 返回后统一 save，防重入）。
 */
class EngineInkLedger(
    private val state: GameState,
    private val onChanged: () -> Unit = {},
) : InkLedger {

    private fun person(npcName: String) =
        state.people.firstOrNull { it.name == npcName }

    private fun familyMember(npcName: String) =
        state.family.firstOrNull { it.name == npcName }

    private fun familyRel(npcName: String) = familyMember(npcName)?.let { member ->
        state.relationships.values.firstOrNull {
            it.kind == "家人·" + member.relation
        }
    }

    override fun favor(npcName: String): Int {
        person(npcName)?.let { p ->
            return (state.relationships[p.id]?.closeness ?: p.affinity)
                .coerceIn(-100, 100)
        }
        return (familyMember(npcName)?.affinity ?: 0).coerceIn(-100, 100)
    }

    override fun grudge(npcName: String): Int {
        person(npcName)?.let { p ->
            return (state.relationships[p.id]?.resentment ?: 0).coerceIn(0, 100)
        }
        return (familyRel(npcName)?.resentment ?: 0).coerceIn(0, 100)
    }

    override fun trust(npcName: String): Int {
        person(npcName)?.let { p ->
            return (state.relationships[p.id]?.trust ?: 0).coerceIn(0, 100)
        }
        return (familyRel(npcName)?.trust ?: 0).coerceIn(0, 100)
    }

    override fun playerSilver(): Int = state.silver.coerceAtLeast(0)

    override fun playerRealmTier(): Int =
        Cultivation.realmIndex(state).coerceIn(0, 6)

    override fun karma(): Int = state.karmicDebt.coerceIn(0, 100)

    /** 真扣银两：金额须 1..上限且余额足才扣；不足/坏值不扣返回 false。 */
    override fun spendSilver(amount: Int, reason: String): Boolean {
        if (amount <= 0 || amount > InkHostConfig.SPEND_SILVER_CAP) return false
        if (state.silver < amount) return false
        state.silver -= amount
        journal("支出银两 $amount 两" +
            if (reason.isNotBlank()) "（$reason）" else "")
        onChanged()
        return true
    }

    /**
     * 关系落账：各维增量先钳 ±[InkHostConfig.RELATION_DELTA_CAP]，
     * 再经引擎唯一入口二次钳制到各维合法域；查无此人不落账，
     * 返回当前好感（脚本据此继续叙事，不崩）。返回落账后好感。
     */
    override fun applyRelationDelta(
        npcName: String, favor: Int, grudge: Int, trust: Int, reason: String,
    ): Int {
        val cap = InkHostConfig.RELATION_DELTA_CAP
        val dFavor = favor.coerceIn(-cap, cap)
        val dGrudge = grudge.coerceIn(-cap, cap)
        val dTrust = trust.coerceIn(-cap, cap)
        val p = person(npcName)
        val member = if (p == null) familyMember(npcName) else null
        when {
            p != null -> Relationships.changePerson(
                state, p,
                closenessDelta = dFavor,
                trustDelta = dTrust,
                resentmentDelta = dGrudge,
            )
            member != null -> Relationships.changeFamily(
                state, member,
                closenessDelta = dFavor,
                trustDelta = dTrust,
                resentmentDelta = dGrudge,
            )
            else -> return favor(npcName)
        }
        if (dFavor != 0 || dGrudge != 0 || dTrust != 0) {
            journal("与${npcName}关系变化：好感${signed(dFavor)}" +
                " 旧怨${signed(dGrudge)} 信任${signed(dTrust)}" +
                if (reason.isNotBlank()) "（$reason）" else "")
            onChanged()
        }
        return favor(npcName)
    }

    private fun signed(v: Int): String = if (v > 0) "+$v" else v.toString()

    private fun journal(text: String) {
        state.journal.add(0, state.dateText() + " · " + text)
        while (state.journal.size > 200) {
            state.journal.removeAt(state.journal.lastIndex)
        }
    }
}

/** 一拍宿主结果：beat 为 null=手搓兜底，sourceLabel 明示来源不冒充。 */
data class InkHostBeat(
    val beat: InkBeat?,
    /** "ink" / "ink分片缺失·手搓兜底" / "ink空拍·手搓兜底" / "ink异常(...)·手搓兜底" */
    val sourceLabel: String,
    /** tags 解析：mood/scene/sfx 等（兜底时为空）。 */
    val tags: Map<String, String> = beat?.tags ?: emptyMap(),
) {
    val isInk: Boolean get() = beat != null
    val mood: String get() = tags["mood"].orEmpty()
    val scene: String get() = tags["scene"].orEmpty()
    val sfx: String get() = tags["sfx"].orEmpty()
}

/**
 * ink 会话宿主控制器：持有 InkSession（可空=分片缺失/构造异常），
 * 负责变量双向、推进/选择/跳转的兜底包装、存档往返。
 * 构造由 MainActivity 完成（assets 读 main.ink.json -> BladeInkStory
 * -> InkSession(port, EngineInkLedger)），异常在此之前捕获并把原因
 * 作为 loadError 传入，advance 时明示回落手搓层，不崩不白屏。
 */
class InkHostController(
    private val session: InkSession?,
    private val ledger: InkLedger?,
    /** 分片缺失/构造异常原因；session 非空时为空串。 */
    val loadError: String = "",
) {
    val isReady: Boolean get() = session != null

    /** EXTERNAL 实际绑定数（白名单 8 个，验收计数）。 */
    val boundExternalCount: Int get() = session?.boundExternals?.size ?: 0

    /** 脚本变量提议记录（校验结论逐条留痕，宿主转面包屑）。 */
    val proposalLog = mutableListOf<String>()

    /** 账本被 EXTERNAL 改动过（宿主 advance 后据此 save+刷新）。 */
    var ledgerDirty: Boolean = false

    // syncVars 注入会触发 blade-ink 变量观察回调；注入期间置位，
    // 观察回调据此区分「引擎注入」与「脚本赋值提议」，防自触发刷屏。
    private var syncing = false

    init {
        // ink->引擎观察：数值镜像变量全观察。脚本赋值只登记提议并校验，
        // 永不落账——落账只有 EXTERNAL 两条路；下一次 syncFromEngine
        // 会用引擎真值覆盖镜像，伪造值活不过一拍。
        session?.let { s ->
            s.onVariableProposal = { name, value ->
                if (!syncing) {
                    proposalLog += validateProposal(name, value)
                    if (proposalLog.size > 50) proposalLog.removeAt(0)
                }
            }
            runCatching {
                s.observe(*InkHostConfig.NUMERIC_VAR_RANGES.keys.toTypedArray())
            }.onFailure {
                proposalLog += "observe 注册失败：${it.message}（提议校验降级，EXTERNAL 落账不受影响）"
            }
        }
    }

    /**
     * 提议校验（纯判定，不落账）：未知变量/非数值/越域逐条拒绝并说明；
     * 域内提议亦只登记——数值真相在引擎，脚本要改账走 EXTERNAL。
     */
    fun validateProposal(name: String, value: Any?): String {
        val range = InkHostConfig.NUMERIC_VAR_RANGES[name]
            ?: return "提议拒绝：变量 $name 不在数值镜像表，未落账"
        val num = when (value) {
            is Int -> value
            is Number -> value.toInt()
            is String -> value.toIntOrNull()
            else -> null
        } ?: return "提议拒绝：$name=$value 非数值，未落账"
        if (num !in range) {
            return "提议拒绝：$name=$num 越域 $range，未落账（下拍引擎真值覆盖）"
        }
        return "提议登记：$name=$num（未落账，改账须走 EXTERNAL 校验）"
    }

    /**
     * 引擎->ink：进场景/推进前注入全部 12 个脚本 VAR。
     * npcName 为当前交谈/在场对象（favor/grudge/trust 镜像其三值），
     * 无对象时 npc_name 保留脚本默认、三值镜像归零口径（陌生人）。
     * 单个变量注入失败（如分片版本 VAR 表漂移）跳过该变量不整拍崩，
     * 失败逐条进 proposalLog 明示。
     */
    fun syncFromEngine(
        state: GameState,
        npcName: String,
        hourLabel: String,
        weatherLabel: String,
        seasonLabel: String,
        giftName: String = "薄礼",
        giftTier: Int = 0,
    ) {
        val s = session ?: return
        val vars: Map<String, Any> = linkedMapOf(
            "player_name" to state.name.ifBlank { "无名客" },
            "place_name" to state.location,
            "npc_name" to npcName.ifBlank { "周掌柜" },
            "hour_label" to hourLabel,
            "weather_label" to weatherLabel,
            "season_label" to seasonLabel,
            "favor" to (ledger?.favor(npcName) ?: 0),
            "grudge" to (ledger?.grudge(npcName) ?: 0),
            "trust" to (ledger?.trust(npcName) ?: 0),
            "silver" to (ledger?.playerSilver() ?: state.silver),
            "realm_tier" to (ledger?.playerRealmTier() ?: 0),
            "karma" to (ledger?.karma() ?: state.karmicDebt.coerceIn(0, 100)),
            "gift_name" to giftName.ifBlank { "薄礼" },
            "gift_tier" to giftTier.coerceIn(0, 100),
        )
        syncing = true
        try {
            vars.forEach { (k, v) ->
                runCatching { s.syncVars(mapOf(k to v)) }.onFailure {
                    proposalLog += "syncVars 注入失败 $k：${it.message}（已跳过）"
                }
            }
        } finally {
            syncing = false
        }
    }

    /** 推进一拍；分片缺失/空拍/异常回落手搓并明示来源（InkFallback 口径）。 */
    fun advanceOrFallback(): InkHostBeat {
        val s = session ?: return InkHostBeat(
            null,
            if (loadError.isNotBlank()) "ink分片缺失($loadError)·手搓兜底"
            else "ink分片缺失·手搓兜底",
        )
        return try {
            val beat = s.advance()
            if (beat.isEmpty) InkHostBeat(null, "ink空拍·手搓兜底")
            else InkHostBeat(beat, "ink")
        } catch (e: Exception) {
            InkHostBeat(null, "ink异常(${e.message})·手搓兜底")
        }
    }

    /** 点选推进：下标越界/异常回落手搓明示，不崩。 */
    fun chooseOrFallback(index: Int): InkHostBeat {
        val s = session ?: return advanceOrFallback()
        return try {
            val beat = s.choose(index)
            if (beat.isEmpty) InkHostBeat(null, "ink空拍·手搓兜底")
            else InkHostBeat(beat, "ink")
        } catch (e: Exception) {
            InkHostBeat(null, "ink异常(${e.message})·手搓兜底")
        }
    }

    /** 跳 knot（白名单外拒绝明示）；事件种子入口用。 */
    fun jumpOrFallback(knot: String): InkHostBeat {
        if (knot !in InkHostConfig.JUMPABLE_KNOTS) {
            return InkHostBeat(null, "ink跳转拒绝($knot 不在白名单)·手搓兜底")
        }
        val s = session ?: return advanceOrFallback()
        return try {
            val beat = s.jumpTo(knot)
            if (beat.isEmpty) InkHostBeat(null, "ink空拍·手搓兜底")
            else InkHostBeat(beat, "ink")
        } catch (e: Exception) {
            InkHostBeat(null, "ink异常(${e.message})·手搓兜底")
        }
    }

    /**
     * C路路由接入：事件触发（模板 id/触发键）经 [InkRouting.routeEvent]
     * 跳 knot；无映射/分片缺失/异常/空拍回落手搓并明示来源。
     * 调用前宿主须先 [syncFromEngine] 注入槽位（route 内不再重复同步，
     * vars 传空）。fallback 文本不进 beat（叙事区走手搓场景段），
     * 仅 sourceLabel 明示回落原因。
     */
    fun routeEventOrFallback(templateIdOrTrigger: String): InkHostBeat {
        val routed = InkRouting.routeEvent(session, templateIdOrTrigger) { "" }
        return InkHostBeat(routed.beat, routed.sourceLabel)
    }

    /** C路路由接入：交谈桥段键经 [InkRouting.routeDialogue] 跳 knot。 */
    fun routeDialogueOrFallback(key: String): InkHostBeat {
        val routed = InkRouting.routeDialogue(session, key) { "" }
        return InkHostBeat(routed.beat, routed.sourceLabel)
    }

    /**
     * 存档导出：(inkStoryId, INKBRIDGE1 头 + state JSON) 入 TextSave
     * 的 inkStoryId/inkStateJson 字段。session 缺失返回 null，
     * 宿主保留存档里旧 ink state 不清（分片回来可续）。
     */
    fun saveState(): Pair<String, String>? {
        val s = session ?: return null
        return runCatching { InkHostConfig.STORY_ID to s.save() }.getOrNull()
    }

    /**
     * 存档导入：老档无 ink 字段（空串）=新故事正常开局；storyId 对不上
     * （内容包换版）丢弃旧 state 重开；state 损坏拒绝加载。三种情况
     * 都返回明示文案（null=真恢复成功），绝不拿坏 state 喂故事崩启动。
     */
    fun restoreState(storyId: String, stateJson: String): String? {
        val s = session ?: return "ink分片缺失，存档 ink state 未恢复（保留待分片回来）"
        if (stateJson.isBlank()) return null // 老档/新人生：从故事开头走
        if (storyId != InkHostConfig.STORY_ID) {
            return "ink故事版本已换（存档 $storyId ≠ 当前 ${InkHostConfig.STORY_ID}），旧 ink state 已丢弃重开"
        }
        return try {
            s.load(stateJson)
            null
        } catch (e: Exception) {
            "ink存档 state 损坏已丢弃重开（${e.message}）"
        }
    }
}
