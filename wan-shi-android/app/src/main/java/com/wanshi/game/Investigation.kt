package com.wanshi.game

/**
 * P3.3 investigation mechanics.
 *
 * Five executable investigation actions — observe, search, inquire,
 * compare, track — layered on the P3.2 clue records. Every action
 * validates first (location, stamina, target presence, clue
 * prerequisites, same-day anti-farming cooldown) and settles second:
 * a rejected investigation spends no time and no stamina.
 *
 * Findings are recorded as first-class [QuestClue]s with source, day,
 * location, credibility and verification state. Inquiring goes through
 * the P1.4 willingness gate and the P2.3 fact gate, so an NPC only
 * ever yields what they experienced or heard — never omniscience.
 * Comparing a hearsay clue against physical evidence verifies it;
 * comparing two unsupported rumours debunks the weaker one.
 *
 * Investigation can genuinely advance the main quest: observing or
 * searching the Linjiang trading house while on stage 8 (with the
 * cargo document in hand) completes that node through the same graph
 * gates as the scripted path, and tracking in the forest on stage 3
 * does the same. The original scripted routes keep working unchanged.
 */
object Investigation {

    enum class Kind(val label: String, val minutes: Int, val staminaCost: Int) {
        OBSERVE("观察", 20, 3),
        SEARCH("搜查", 45, 8),
        INQUIRE("询问", 20, 2),
        COMPARE("比对", 30, 4),
        TRACK("追踪", 60, 12)
    }

    /** Minimum stamina required before the action may start. */
    private fun minStamina(kind: Kind): Int = when (kind) {
        Kind.OBSERVE -> 8
        Kind.SEARCH -> 15
        Kind.INQUIRE -> 5
        Kind.COMPARE -> 8
        Kind.TRACK -> 20
    }

    private val searchLocations = setOf("溪边", "山林", "镇外田地", "山中古观", "临江府")
    private val trackLocations = setOf("溪边", "山林", "镇外田地", "临江府")

    /** A discoverable finding at a location for one action kind. */
    private data class Finding(
        val clueId: String,
        val title: String,
        val credibility: Int,
        val verified: Boolean,
        val text: String
    )

    private val findings: Map<Pair<Kind, String>, Finding> = mapOf(
        (Kind.OBSERVE to "溪边") to Finding(
            "inv_stream_ash", "溪边灰烬与车辙", 70, false,
            "你沿溪边细看：石缝边有新近的灰烬，滩涂上压着一道车辙，往山林方向去了。"
        ),
        (Kind.SEARCH to "溪边") to Finding(
            "inv_stream_ash", "溪边灰烬与车辙", 75, false,
            "你翻遍旧渡口的石缝与芦苇丛，摸到一层未被水冲净的灰烬，旁边的车辙还很新鲜。"
        ),
        (Kind.OBSERVE to "集市") to Finding(
            "inv_market_pack", "集市药材包摊位", 65, false,
            "你在集市转了一圈，留意到卖药材包的摊子换了位置，摊主对来历讳莫如深。"
        ),
        (Kind.OBSERVE to "临江府") to Finding(
            "trading_house_suspicion", "商行货仓夜有进出", 70, false,
            "你守在商行对街观察：货仓白天上锁，墙根却有新鲜车辙，夜里显然有人进出。"
        ),
        (Kind.SEARCH to "临江府") to Finding(
            "trading_house_suspicion", "商行货仓夜有进出", 75, false,
            "你绕到商行后巷搜查，货仓侧门锁芯有新近撬动的痕迹，墙根车辙纵横。"
        ),
        (Kind.SEARCH to "山林") to Finding(
            "inv_forest_camp", "山林临时藏身点痕迹", 70, false,
            "你在林间搜查，发现一处临时藏身点的余烬与丢弃的药篓绳，绳结是药农的打法。"
        ),
        (Kind.TRACK to "山林") to Finding(
            "inv_trail_marks", "废弃山道新痕", 72, false,
            "你俯身追踪：脚印与拖痕沿废弃山道延伸，间或有药材碎屑，像是有人负重夜行。"
        ),
        (Kind.TRACK to "溪边") to Finding(
            "inv_trail_marks", "废弃山道新痕", 68, false,
            "你顺着滩涂上的痕迹追踪，脚印在芦苇丛后转向山林，步幅沉重，像背着东西。"
        ),
        (Kind.SEARCH to "镇外田地") to Finding(
            "inv_field_tracks", "药圃外陌生脚印", 66, false,
            "你在药圃外围搜查，田埂上有几枚不属于农户的窄底脚印，停留过又匆匆离开。"
        ),
        (Kind.OBSERVE to "山中古观") to Finding(
            "inv_temple_watch", "古观守夜人换班", 68, false,
            "你远远观察古观：守夜人子时换班，后墙有一段矮墙，墙外草木有攀爬的痕迹。"
        ),
        (Kind.SEARCH to "山中古观") to Finding(
            "inv_temple_watch", "古观守夜人换班", 70, false,
            "你绕古观外墙搜查，后墙矮处砖缝松动，墙外留着攀爬的脚印。"
        )
    )

    /** Classify a command, or null when it is not an investigation. */
    fun classify(input: String): Kind? {
        val command = input.trim()
        return when {
            command.contains("比对") || command.contains("核对线索") -> Kind.COMPARE
            command.contains("盘问") ||
                (command.contains("询问") && command.contains("线索")) -> Kind.INQUIRE
            command.contains("追踪") || command.contains("跟踪") -> Kind.TRACK
            command.contains("搜查") || command.contains("搜寻") ||
                command.contains("翻找") -> Kind.SEARCH
            command.contains("观察") || command.contains("环顾") ||
                command.contains("查看四周") || command.contains("调查") -> Kind.OBSERVE
            else -> null
        }
    }

    fun isInvestigationCommand(input: String): Boolean = classify(input) != null

    /**
     * Attempt an investigation action. Returns null when [input] is not
     * an investigation command so the engine can fall through to other
     * rules; otherwise a settled or rejected [ActionOutcome].
     */
    fun perform(state: GameState, input: String): ActionOutcome? {
        val kind = classify(input) ?: return null
        QuestGraph.ensure(state)
        val rejection = rejection(state, kind, input)
        if (rejection != null) return ActionOutcome(rejection, 0, false)
        return when (kind) {
            Kind.OBSERVE, Kind.SEARCH, Kind.TRACK -> performFieldwork(state, kind)
            Kind.INQUIRE -> performInquire(state, input)
            Kind.COMPARE -> performCompare(state)
        }
    }

    /** Validate-before-settle gate; null means the action may proceed. */
    fun rejection(state: GameState, kind: Kind, input: String): String? {
        val locationGate = when (kind) {
            Kind.SEARCH -> if (state.location !in searchLocations)
                "这里没有值得搜查的痕迹。请前往溪边、山林、镇外田地、山中古观或临江府搜查。" else null
            Kind.TRACK -> if (state.location !in trackLocations)
                "这里没有可追踪的痕迹。请前往溪边、山林、镇外田地或临江府追踪。" else null
            else -> null
        }
        if (locationGate != null) return locationGate
        if (state.stamina < minStamina(kind)) {
            return "体力不足（" + kind.label + "需要" + minStamina(kind) +
                "，现有" + state.stamina + "），先休息恢复体力。"
        }
        if (kind == Kind.COMPARE && state.questClues.none { !it.verified }) {
            return "你手头没有未验证的线索可比对。先通过观察、搜查、询问或追踪收集线索。"
        }
        if (kind == Kind.INQUIRE) {
            val named = state.people.firstOrNull { input.contains(it.name) }
            if (named != null && named.location != state.location) {
                return named.name + "现在在" + named.location + "，不在你所在的" +
                    state.location + "。你需要先过去找他。"
            }
            if (named == null && state.people.none { it.location == state.location }) {
                return "这里暂时没有可询问的人。"
            }
        }
        val key = cooldownKey(state, kind, input)
        if (state.investigationLog[key] == Relationships.absoluteDay(state)) {
            return "你今天已经在这里" + kind.label + "过了，再查也查不出新东西。明日再来，或换个法子。"
        }
        return null
    }

    private fun cooldownKey(state: GameState, kind: Kind, input: String): String {
        val target = if (kind == Kind.INQUIRE) {
            state.people.firstOrNull { input.contains(it.name) }?.id ?: "anyone"
        } else state.location
        return kind.name + ":" + target
    }

    private fun markDone(state: GameState, kind: Kind, input: String = "") {
        state.investigationLog[cooldownKey(state, kind, input)] =
            Relationships.absoluteDay(state)
    }

    private fun recordClue(
        state: GameState, clueId: String, title: String, source: String,
        credibility: Int, verified: Boolean
    ): Boolean {
        if (state.questClues.any { it.id == clueId }) return false
        state.questClues.add(
            QuestClue(
                id = clueId, title = title, source = source,
                acquiredDay = Relationships.absoluteDay(state),
                location = state.location,
                credibility = credibility.coerceIn(0, 100),
                verified = verified
            )
        )
        return true
    }

    /** Observe / search / track: fieldwork at the current location. */
    private fun performFieldwork(state: GameState, kind: Kind): ActionOutcome {
        markDone(state, kind)
        val finding = findings[kind to state.location]
        // Main-quest advancement through investigation: the same graph
        // gates as the scripted path decide, so this never skips proof.
        val questLine = advanceQuestByInvestigation(state, kind)
        if (finding == null) {
            return ActionOutcome(
                "你在" + state.location + kind.label + "了半天，没有发现值得记录的线索。" +
                    (questLine ?: ""),
                kind.minutes, questLine != null, -kind.staminaCost
            )
        }
        val isNew = recordClue(
            state, finding.clueId, finding.title,
            source = state.location + kind.label + "亲见",
            credibility = finding.credibility, verified = finding.verified
        )
        val clueLine = if (isNew) {
            "\n记录线索：「" + finding.title + "」（来源：" + state.location + kind.label +
                "亲见 · 可信度 " + finding.credibility + " · 未验证）"
        } else "\n这与你已记录的线索「" + finding.title + "」互相印证，没有新发现。"
        return ActionOutcome(
            finding.text + clueLine + (questLine ?: ""),
            kind.minutes, true, -kind.staminaCost
        )
    }

    /**
     * Investigation routes into existing quest nodes. Returns a suffix
     * line when a node completed, null otherwise. Stage 8 needs the
     * cargo document (graph gate); stage 3 needs the talisman clue.
     */
    private fun advanceQuestByInvestigation(state: GameState, kind: Kind): String? {
        val node = QuestGraph.node(maxOf(state.mainQuestStage, 1)) ?: return null
        val applicable = when (node.stage) {
            8 -> state.location == "临江府" &&
                (kind == Kind.OBSERVE || kind == Kind.SEARCH)
            3 -> state.location == "山林" && kind == Kind.TRACK
            else -> false
        }
        if (!applicable) return null
        if (QuestGraph.gateFailure(state, node) != null) return null
        state.mainQuestStage = node.nextStage
        QuestGraph.completeNode(state, node)
        val line = when (node.stage) {
            8 -> "你把货单与货仓的异状对上：商行管事的否认站不住脚，夜探货仓的时机到了。"
            else -> "痕迹指向废弃山道深处，你顺着它摸到了临时藏身点。"
        }
        state.journal.add(0, "主线·调查推进：" + node.title + "已查清。")
        return "\n" + line + "（主线推进：" + MainQuestEngine.title(state.mainQuestStage) + "）"
    }

    /** Inquire: willingness + fact gate decide what the NPC yields. */
    private fun performInquire(state: GameState, input: String): ActionOutcome {
        val target = state.people.firstOrNull { input.contains(it.name) }
            ?: state.people.firstOrNull { it.location == state.location }
            ?: return ActionOutcome("这里暂时没有可询问的人。", 0, false)
        val topic = input.substringAfter("：", "").trim()
            .ifBlank { input }
        val relationship = Relationships.ofPerson(state, target)
        val decision = NpcWillingness.decide(target, topic, relationship)
        if (!decision.willing) {
            return ActionOutcome(
                target.name + "（" + target.occupation + "）说道：「" +
                    decision.refusal + "」",
                0, false
            )
        }
        markDone(state, Kind.INQUIRE, input)
        val subject = FactGate.subjectOf(topic) ?: "镇上消息"
        val entry = FactGate.lookup(state, target, subject)
        if (entry == null || entry.kind == KnowledgeKind.UNKNOWN) {
            return ActionOutcome(
                target.name + "摇头道：「「" + subject + "」这事我没亲历，也没听过可靠的说法，" +
                    "不敢乱讲。」（不知道，未记录线索）",
                10, false, -1
            )
        }
        val day = Relationships.absoluteDay(state)
        val credibility = entry.effectiveCredibility(day)
        val experienced = entry.kind == KnowledgeKind.EXPERIENCED
        val source = if (experienced) target.name + "亲历"
            else target.name + "听说（源自" + entry.source + "）"
        val clueId = "inv_heard_" + target.id + "_" + subject
        val isNew = recordClue(
            state, clueId, subject + "·" + target.name + "的说法",
            source = source, credibility = credibility, verified = experienced
        )
        val clueLine = if (isNew) {
            "\n记录线索：「" + subject + "·" + target.name + "的说法」（来源：" + source +
                " · 可信度 " + credibility +
                if (experienced) " · 已验证）" else " · 未验证，可用比对核实）"
        } else "\n这与你已记录的说法一致，没有新线索。"
        return ActionOutcome(
            target.name + "（" + target.occupation + "）说道：「" + entry.text + "」" + clueLine,
            Kind.INQUIRE.minutes, true, -Kind.INQUIRE.staminaCost
        )
    }

    /**
     * Compare: physical evidence verifies the weakest unverified clue;
     * with no evidence, two unsupported rumours debunk the weaker one.
     */
    private fun performCompare(state: GameState): ActionOutcome {
        val unverified = state.questClues.filter { !it.verified }
        if (unverified.isEmpty()) {
            return ActionOutcome("你手头没有未验证的线索可比对。", 0, false)
        }
        markDone(state, Kind.COMPARE)
        val target = unverified.minByOrNull { it.credibility }!!
        val evidence = state.questClues.firstOrNull {
            it.verified && it.evidenceItem.isNotBlank() &&
                (state.inventory[it.evidenceItem] ?: 0) > 0
        }
        return if (evidence != null) {
            val index = state.questClues.indexOfFirst { it.id == target.id }
            val upgraded = target.copy(
                credibility = minOf(95, target.credibility + 25),
                verified = true,
                source = target.source + "；经「" + evidence.title + "」比对验证"
            )
            state.questClues[index] = upgraded
            ActionOutcome(
                "你把「" + target.title + "」与随身的「" + evidence.title +
                    "」逐项比对，细节对得上。这条线索已验证，可信度升至 " +
                    upgraded.credibility + "。",
                Kind.COMPARE.minutes, true, -Kind.COMPARE.staminaCost
            )
        } else if (unverified.size >= 2) {
            state.questClues.removeAll { it.id == target.id }
            state.journal.add(0, "调查·比对证伪：「" + target.title + "」与其它说法矛盾，已剔除。")
            ActionOutcome(
                "你把几条未验证的说法摊开比对，「" + target.title +
                    "」与其它线索自相矛盾，多半是谣传，已从记录中剔除。",
                Kind.COMPARE.minutes, true, -Kind.COMPARE.staminaCost
            )
        } else {
            ActionOutcome(
                "你反复比对「" + target.title + "」，手头没有实物证据，也没有第二条说法可对照，" +
                    "暂时无法验证。先去收集更多线索或证据。",
                Kind.COMPARE.minutes, false, -Kind.COMPARE.staminaCost
            )
        }
    }

    // ---- persistence (own codec; corrupt data resets the cooldown) ----

    private const val VERSION = "v1"
    private const val FIELD_SEP = "\u001F"
    private const val RECORD_SEP = "\u001E"

    fun encodeLog(log: Map<String, Long>): String =
        (listOf(VERSION) + log.entries.sortedBy { it.key }.map {
            it.key.replace("%", "%25").replace(FIELD_SEP, "%1F")
                .replace(RECORD_SEP, "%1E") + FIELD_SEP + it.value
        }).joinToString(RECORD_SEP)

    fun decodeLog(encoded: String?): Map<String, Long> {
        if (encoded.isNullOrBlank()) return emptyMap()
        val records = encoded.split(RECORD_SEP)
        if (records.firstOrNull() != VERSION) return emptyMap()
        val result = linkedMapOf<String, Long>()
        records.drop(1).forEach { record ->
            val fields = record.split(FIELD_SEP)
            if (fields.size == 2) {
                val day = fields[1].toLongOrNull()
                if (day != null && fields[0].isNotBlank()) {
                    result[fields[0].replace("%1E", RECORD_SEP)
                        .replace("%1F", FIELD_SEP).replace("%25", "%")] = day
                }
            }
        }
        return result
    }
}
