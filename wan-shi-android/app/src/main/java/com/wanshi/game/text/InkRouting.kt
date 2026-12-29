package com.wanshi.game.text

/**
 * 《万世》ink 路由层（batch5 C路，2026-12-29）。
 *
 * 事件触发 / 对话桥段 -> ink knot 的映射与跳转，架在 [InkSession] 之上：
 *  - 事件：[TextEventRegistry] 模板 id 或种子触发键 -> events.ink knot；
 *  - 对话：桥段键 / [PlayerAction] / [ReplyTopic] / 职业组 -> dialogue.ink knot；
 *  - 跳转前经 [InkSession.syncVars] 注入槽位（npc_name/favor/grudge/trust 等），
 *    数值真相仍在引擎账本，脚本查账/扣款/落账走 EXTERNAL 白名单
 *    （[InkExternals.WHITELIST]），本文件不持有、不改任何数值。
 *
 * ink 缺失回落手搓（明示，不静默装 ink 已生效）：
 *  session 为空（main.ink.json 未编译/未下发）、触发键无 knot 映射、
 *  jumpTo 抛异常（knot 名与编译产物对不上等）、推进空拍，四种情形一律
 *  执行调用方传入的 fallback（手搓层 TextEvents/TextNpcReply 产物），
 *  并在 [InkRoutedBeat.sourceLabel] 写明回落原因，宿主须原样进日志/UI 角标。
 *
 * knot 名与 A路编译产物（assets/ink/main.ink.json，inklecate 编译
 * main.ink INCLUDE 四分片）对齐清单见 [InkRouting.ALL_KNOTS] 与
 * assets/ink/README-C5.md；改 knot 名必须三处同步（.ink/映射表/README）。
 */

/** 一次路由结果：要么 ink 一拍（含选项），要么手搓兜底文本，二者必居其一。 */
data class InkRoutedBeat(
    /** 实际命中的 knot；无映射回落时为 null。 */
    val knot: String?,
    /** ink 推进结果；回落手搓时为 null。 */
    val beat: InkBeat?,
    /** 手搓兜底文本；走 ink 时为 null。 */
    val fallbackText: String?,
    /** 来源明示："ink" 或 "ink…·手搓兜底"（含回落原因）。 */
    val sourceLabel: String,
) {
    val isInk: Boolean get() = beat != null
    val text: String get() = beat?.text ?: fallbackText.orEmpty()
}

object InkRouting {

    const val SOURCE_INK = "ink"
    const val FALLBACK_NO_SESSION = "ink分片缺失(main.ink.json未编译/未下发)·手搓兜底"
    const val FALLBACK_UNMAPPED = "无ink knot映射·手搓兜底"
    const val FALLBACK_EMPTY = "ink空拍·手搓兜底"
    // 异常回落标签拼异常信息：ink异常(<msg>)·手搓兜底

    // ================= 事件映射 =================

    /**
     * 模板 id -> knot（语义精确对齐才登记，宁缺毋滥）：
     *  daily-fire 邻里走水 / daily-revenge 仇家寻仇 / rel-trust 信任托付 /
     *  hazard-famine 饥荒。未登记模板（139 中其余 135）触发时回落手搓明示，
     *  逐个转 ink 后在此登记，不拿近似 knot 冒充。
     */
    val EVENT_KNOT_BY_TEMPLATE_ID: Map<String, String> = linkedMapOf(
        "daily-fire" to "event_daily_fire",
        "daily-revenge" to "event_grudge_confront",
        "rel-trust" to "event_rel_trust",
        "hazard-famine" to "event_hazard_famine",
    )

    /**
     * 种子触发键 -> knot：event_caravan_late（商队迟到）与
     * event_market_bargain（坊市捡漏）在 TextEventRegistry 无精确模板
     * （daily-caravan 是商队过境、daily-opportunity 是偶遇机缘，均非同义），
     * 故只按触发键路由，不冒充模板映射；宿主机会牌/场景触发时用此键。
     */
    val EVENT_KNOT_BY_TRIGGER: Map<String, String> = linkedMapOf(
        "caravan_late" to "event_caravan_late",
        "grudge_confront" to "event_grudge_confront",
        "market_bargain" to "event_market_bargain",
        "daily_fire" to "event_daily_fire",
        "rel_trust" to "event_rel_trust",
        "hazard_famine" to "event_hazard_famine",
    )

    fun eventKnot(templateIdOrTrigger: String): String? =
        EVENT_KNOT_BY_TEMPLATE_ID[templateIdOrTrigger]
            ?: EVENT_KNOT_BY_TRIGGER[templateIdOrTrigger]

    // ================= 对话映射 =================

    /** 桥段键 -> knot（dialogue.ink 全部叙事 knot 均已登记）。 */
    val DIALOGUE_KNOT_BY_KEY: Map<String, String> = linkedMapOf(
        "opening" to "dialogue_opening",
        "chat_start" to "dialogue_chat_start",
        "debate_dao" to "dialogue_debate_dao",
        "gift_response" to "dialogue_gift_response",
        "rumor" to "dialogue_rumor",
        "farmer" to "dialogue_farmer",
        "merchant" to "dialogue_merchant",
        "cultivator" to "dialogue_cultivator",
        "hunter" to "dialogue_hunter",
        "scholar" to "dialogue_scholar",
    )

    /**
     * 玩家行动 -> 对话 knot：仅赠礼已转 ink；其余行动（偷窃被抓/救人/
     * 杀人目击等）返回 null，宿主回落 [NpcActionReaction.react] 手搓明示。
     * 注意 dialogue_gift_response 含 apply_relation 落账，真实赠礼时只能
     * jump 一次，预览/重演/读档回放禁止重复路由（引擎幂等未接）。
     */
    fun dialogueKnotForAction(action: PlayerAction): String? = when (action) {
        PlayerAction.GIFT_GIVEN -> "dialogue_gift_response"
        else -> null
    }

    /** 话题 -> 对话 knot：仅闲聊开场已转 ink；打听/求助/交易等仍走手搓/GLM。 */
    fun dialogueKnotForTopic(topic: ReplyTopic): String? = when (topic) {
        ReplyTopic.CHAT -> "dialogue_chat_start"
        else -> null
    }

    /** 职业组 -> 职业话术 knot；无种子池的职业组返回 null 回落手搓。 */
    fun dialogueKnotForOccupation(group: TextNpcGen.OccupationGroup): String? = when (group) {
        TextNpcGen.OccupationGroup.FARMER -> "dialogue_farmer"
        TextNpcGen.OccupationGroup.MERCHANT -> "dialogue_merchant"
        TextNpcGen.OccupationGroup.CULTIVATOR -> "dialogue_cultivator"
        TextNpcGen.OccupationGroup.FISHER_HUNTER -> "dialogue_hunter"
        TextNpcGen.OccupationGroup.SCHOLAR_OFFICIAL -> "dialogue_scholar"
        // 工匠/雇工脚夫/僧道游侠/无业老幼：职业话术种子池未建，回落手搓
        TextNpcGen.OccupationGroup.CRAFTSMAN,
        TextNpcGen.OccupationGroup.LABORER,
        TextNpcGen.OccupationGroup.MONK_WANDERER,
        TextNpcGen.OccupationGroup.NONE -> null
    }

    // ================= 槽位同步 =================

    /**
     * 引擎 -> ink 槽位注入（world_bible.ink VAR + dialogue.ink 赠礼槽位）。
     * favor/grudge/trust 为账本镜像，供 dialogue_opening 等读槽位的种子用；
     * 新 knot 查账优先 ledger_* EXTERNAL，二者不一致时以账本为准。
     */
    fun npcVars(
        profile: NpcProfile,
        rel: NpcRelation,
        playerName: String,
        placeName: String,
        giftName: String? = null,
        giftTier: Int? = null,
    ): Map<String, Any> {
        val vars = linkedMapOf<String, Any>(
            "npc_name" to profile.name,
            "player_name" to playerName,
            "place_name" to placeName,
            "favor" to rel.favor,
            "grudge" to rel.grudge,
            "trust" to rel.trust,
            "realm_tier" to profile.realmTier,
        )
        if (giftName != null) vars["gift_name"] = giftName
        if (giftTier != null) vars["gift_tier"] = giftTier.coerceIn(0, 100)
        return vars
    }

    // ================= 路由跳转 =================

    /**
     * 事件触发路由：[templateIdOrTrigger] 为 TextEventRegistry 模板 id
     * 或种子触发键；[fallback] 为手搓事件文本（宿主现行产物），
     * ink 缺失/无映射/异常/空拍时执行并明示。
     */
    fun routeEvent(
        session: InkSession?,
        templateIdOrTrigger: String,
        vars: Map<String, Any> = emptyMap(),
        fallback: () -> String,
    ): InkRoutedBeat = route(session, eventKnot(templateIdOrTrigger), vars, fallback)

    /** 对话桥段路由：[key] 为 [DIALOGUE_KNOT_BY_KEY] 桥段键。 */
    fun routeDialogue(
        session: InkSession?,
        key: String,
        vars: Map<String, Any> = emptyMap(),
        fallback: () -> String,
    ): InkRoutedBeat = route(session, DIALOGUE_KNOT_BY_KEY[key], vars, fallback)

    /** 已解析 knot 名的通用路由（行动/话题/职业映射解析后走此入口）。 */
    fun routeKnot(
        session: InkSession?,
        knot: String?,
        vars: Map<String, Any> = emptyMap(),
        fallback: () -> String,
    ): InkRoutedBeat = route(session, knot, vars, fallback)

    private fun route(
        session: InkSession?,
        knot: String?,
        vars: Map<String, Any>,
        fallback: () -> String,
    ): InkRoutedBeat {
        if (knot == null) return InkRoutedBeat(null, null, fallback(), FALLBACK_UNMAPPED)
        if (session == null) return InkRoutedBeat(knot, null, fallback(), FALLBACK_NO_SESSION)
        return try {
            if (vars.isNotEmpty()) session.syncVars(vars)
            val beat = session.jumpTo(knot)
            if (beat.isEmpty) InkRoutedBeat(knot, null, fallback(), FALLBACK_EMPTY)
            else InkRoutedBeat(knot, beat, null, SOURCE_INK)
        } catch (e: Exception) {
            InkRoutedBeat(knot, null, fallback(), "ink异常(${e.message})·手搓兜底")
        }
    }

    // ================= knot 清单（与 A路编译产物对齐） =================

    /** events.ink 叙事 knot（种子 3 + batch5 新增 3）。 */
    val EVENT_KNOTS: List<String> = listOf(
        "event_caravan_late", "event_grudge_confront", "event_market_bargain",
        "event_daily_fire", "event_rel_trust", "event_hazard_famine",
    )

    /** dialogue.ink 叙事 knot（种子 7 + batch5 新增 3）。 */
    val DIALOGUE_KNOTS: List<String> = listOf(
        "dialogue_opening", "dialogue_farmer", "dialogue_merchant",
        "dialogue_cultivator", "dialogue_hunter", "dialogue_scholar",
        "dialogue_rumor",
        "dialogue_chat_start", "dialogue_debate_dao", "dialogue_gift_response",
    )

    /** scenes.ink 叙事 knot（batch5 未改，与 batch4 种子一致）。 */
    val SCENE_KNOTS: List<String> = listOf(
        "scene_market_morning", "scene_inn_night_rain", "scene_sect_gate",
        "scene_town_gate", "scene_fields", "scene_forest", "scene_creek",
        "scene_cultivator_market",
    )

    /** world_bible.ink 叙事 knot（batch5 未改，与 batch4 种子一致）。 */
    val BIBLE_KNOTS: List<String> = listOf(
        "bible_world", "bible_province", "bible_nation",
        "bible_town", "bible_faction", "bible_character",
    )

    /** events.ink EXTERNAL fallback 函数 knot（非叙事，编译产物 Functions 计数）。 */
    val EXTERNAL_FALLBACK_FUNCTIONS: List<String> = listOf(
        "ledger_favor", "ledger_grudge", "ledger_trust",
        "player_silver", "player_realm_tier", "player_karma",
        "spend_silver", "apply_relation",
    )

    /** main.ink 全编译叙事 knot 清单（30 = 事件6+对话10+场景8+圣经6）。 */
    val ALL_KNOTS: List<String> = EVENT_KNOTS + DIALOGUE_KNOTS + SCENE_KNOTS + BIBLE_KNOTS

    /**
     * 覆盖率自报（不冒充）：已映射模板 / 注册表模板总数。
     * 宿主日志与验收报告用此口径，数字随登记增长。
     */
    fun coverageLabel(): String {
        val mapped = EVENT_KNOT_BY_TEMPLATE_ID.keys.count { id ->
            TextEventRegistry.all.any { it.id == id } ||
                TextEventRegistry.grandFramework.any { it.id == id }
        }
        return "ink事件映射 $mapped/${TextEventRegistry.all.size} 模板" +
            "（另种子触发键 ${EVENT_KNOT_BY_TRIGGER.size}、对话 knot ${DIALOGUE_KNOTS.size}）"
    }
}
