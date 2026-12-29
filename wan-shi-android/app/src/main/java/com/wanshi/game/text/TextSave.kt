package com.wanshi.game.text

import java.security.MessageDigest

/**
 * 文字层存档（batch4 D路，纯 Kotlin，无 Android 依赖）。
 *
 * 老存档进文字版不丢的三层保证：
 * 1) 引擎存档（SaveCodec schema v2）原样不动：文字状态以 `text.*`
 *    前缀键骑在同一 SharedPreferences（wanshi-save-v2）里。对
 *    SaveCodec 而言它们是未知字段——decode 收进 unknownFields、
 *    MainActivity.save() 原样写回；SaveCodec 校验和只算已知键，
 *    text.* 不污染引擎校验和（SaveGame.kt scoped 校验已核）。
 * 2) 备份槽（wanshi-save-backup）轮转复制全部键，text.* 随之备份；
 *    本文件 [TextSaveCodec.decodeWithBackup] 实现主档文字校验和坏
 *    时回退备份文字块（与引擎 checksum 回退同口径）。
 * 3) 文字块自带 schemaVersion + 迁移链 + 字段只增：v0=老档无
 *    text.* 键（进文字版即空手牌/空账本/空纪事，引擎人生不丢）；
 *    v1=机会牌手牌+账本+纪事；v2（当前）=+ink story state+
 *    内容包版本。更新版本写入的未知 text.* 键原样保留往返，
 *    版本标记不降级。逐字段独立回退：一块坏不重置整个人生。
 *
 * 宿主接线（MainActivity，本路无权改、父代理整合时接）：
 * - 读：`val textSave = TextSaveCodec.decodeWithBackup(prefs.all
 *   .mapValues { it.value?.toString() }, backupPrefs.all
 *   .mapValues { it.value?.toString() })`，state 喂文字主屏；
 *   warnings 非空走 BugReport.recordSaveWarning 同通道留痕。
 * - 写：save() 内在 SaveCodec.encode 之后
 *   `for ((k, v) in TextSaveCodec.encode(textState)) editor.putString(k, v)`
 *   （preservedSaveFields 先写、此处后写覆盖旧 text.*，顺序不可反）。
 * - 清档：suppressSave 墓碑同引擎；显式新人生时 textState 置空
 *   [TextSaveState] 并清 preservedSaveFields 里的 text.* 键，
 *   防旧人生手牌/纪事混入新人生。
 *
 * 快照类型与 TextCards/TextLedger 解耦（存 templateId+标题快照、
 * 账本数值快照）：模板被内容包下线、账本类重构都不破存档；
 * 宿主按 id 回查 TextEventRegistry，查不到用标题快照展示并明示
 * 「此牌已下线」，不静默消失。
 */

/** 一张已抽机会牌的存档快照（对应 OpportunityCard）。 */
data class CardSnapshot(
    val templateId: String,
    val title: String,
    val weight: Int,
    val matchedTags: Set<String> = emptySet(),
)

/** 自身账快照（对应 SelfLedger，字段同名同域）。 */
data class SelfLedgerSnapshot(
    val karma: Int = 0,
    val notoriety: Int = 0,
    val injury: Int = 0,
    val wanted: Boolean = false,
)

/** 关系账快照（对应 RelationLedger，字段同名同域）。 */
data class RelationLedgerSnapshot(
    val npcName: String,
    val favor: Int,
    val grudge: Int,
    val trust: Int,
)

/** 纪事一条（成册回看；kind 如 日常/大势/惩罚/回响，宿主定词表）。 */
data class JournalEntrySnapshot(
    val day: Int,
    val hour: Int,
    val kind: String,
    val text: String,
)

/** 文字层全部可存状态。字段只增：新字段必须带默认值并升 schema。 */
data class TextSaveState(
    val schemaVersion: Int = TextSaveCodec.CURRENT_SCHEMA_VERSION,
    // 机会牌：当前手牌 + 抽牌种子/时地（同种子复现，防读档刷牌）
    val hand: List<CardSnapshot> = emptyList(),
    val handSeed: Long = 0L,
    val handDay: Int = 0,
    val handHour: Int = 0,
    val handLocation: String = "",
    val chosenTemplateId: String = "",
    // 账本
    val selfLedger: SelfLedgerSnapshot = SelfLedgerSnapshot(),
    val relations: List<RelationLedgerSnapshot> = emptyList(),
    // 纪事（上限见 TextSaveCodec.JOURNAL_CAP，超限丢最旧，同引擎口径）
    val journal: List<JournalEntrySnapshot> = emptyList(),
    // ink story state：ink 运行时 SaveState 的 JSON 原文，不透明保存；
    // inkStoryId 标识所属故事分片，内容包换版后对不上时宿主丢弃
    // state 重开该故事并明示，不拿旧 state 喂新故事。
    val inkStoryId: String = "",
    val inkStateJson: String = "",
    // 当前生效内容包版本（TextContentUpdate），0=内置包
    val contentPackVersion: Int = 0,
    // 更新版本写入的未知 text.* 键，原样往返
    val unknownFields: Map<String, String> = emptyMap(),
)

object TextSaveCodec {
    const val CURRENT_SCHEMA_VERSION = 2
    const val KEY_PREFIX = "text."
    const val JOURNAL_CAP = 500
    const val RELATIONS_CAP = 2000
    const val HAND_CAP = 12
    /** ink state 超过此长度 decode 给 warning（仍加载，不截断 JSON）。 */
    const val INK_STATE_WARN_CHARS = 512_000

    val KNOWN_KEYS: Set<String> = setOf(
        "text.schemaVersion", "text.hand", "text.handMeta",
        "text.selfLedger", "text.relations", "text.journal",
        "text.inkStoryId", "text.inkState", "text.contentPackVersion",
        "text.checksum",
    )

    data class Result(
        val state: TextSaveState,
        /** 文字块来源版本；0=老档无文字块（新进文字版）。 */
        val sourceVersion: Int,
        val unknownVersion: Boolean,
        val warnings: List<String>,
        /** 实际执行的迁移步骤（无迁移为空）。 */
        val migrationSteps: List<String>,
        /** true=主档文字块校验坏、已回退备份槽文字块。 */
        val usedBackup: Boolean = false,
    )

    // ---- 编码：长度前缀 "v2:" 格式与 SaveCodec 集合字段同族，
    // 任意特殊字符（换行/分隔符/emoji）安全往返。 ----
    private fun encodeFields(fields: List<String>): String =
        fields.joinToString(separator = "", prefix = "v2:") { "${it.length}:${it}" }

    private fun decodeFields(encoded: String?): List<String>? {
        if (encoded == null) return null
        if (!encoded.startsWith("v2:")) return null
        val out = mutableListOf<String>()
        var i = 3
        while (i < encoded.length) {
            val colon = encoded.indexOf(':', i)
            if (colon < 0) return null
            val len = encoded.substring(i, colon).toIntOrNull() ?: return null
            if (len < 0 || colon + 1 + len > encoded.length) return null
            out += encoded.substring(colon + 1, colon + 1 + len)
            i = colon + 1 + len
        }
        return out
    }

    /** 文字块校验和：SHA-256 前 16 hex，覆盖全部 text.* 已知键（除自身）。 */
    fun checksum(fields: Map<String, String>): String {
        val md = MessageDigest.getInstance("SHA-256")
        for ((k, v) in fields.toSortedMap()) {
            if (k == "text.checksum" || k !in KNOWN_KEYS) continue
            md.update("$k=$v;".toByteArray(Charsets.UTF_8))
        }
        return md.digest().joinToString("") { "%02x".format(it) }.take(16)
    }

    fun encode(state: TextSaveState): Map<String, String> {
        val journal = if (state.journal.size > JOURNAL_CAP)
            state.journal.takeLast(JOURNAL_CAP) else state.journal
        val relations = if (state.relations.size > RELATIONS_CAP)
            state.relations.take(RELATIONS_CAP) else state.relations
        val hand = if (state.hand.size > HAND_CAP)
            state.hand.take(HAND_CAP) else state.hand
        val fields = linkedMapOf<String, String>()
        // 未知键先放、已知键后写覆盖，防未知区伪造已知键。
        fields.putAll(state.unknownFields.filterKeys {
            it.startsWith(KEY_PREFIX) && it !in KNOWN_KEYS
        })
        fields["text.schemaVersion"] =
            maxOf(state.schemaVersion, CURRENT_SCHEMA_VERSION).toString()
        fields["text.hand"] = encodeFields(hand.flatMap {
            listOf(it.templateId, it.title, it.weight.toString(),
                encodeFields(it.matchedTags.sorted()))
        })
        fields["text.handMeta"] = encodeFields(listOf(
            state.handSeed.toString(), state.handDay.toString(),
            state.handHour.toString(), state.handLocation,
            state.chosenTemplateId))
        fields["text.selfLedger"] = encodeFields(listOf(
            state.selfLedger.karma.toString(),
            state.selfLedger.notoriety.toString(),
            state.selfLedger.injury.toString(),
            state.selfLedger.wanted.toString()))
        fields["text.relations"] = encodeFields(relations.flatMap {
            listOf(it.npcName, it.favor.toString(),
                it.grudge.toString(), it.trust.toString())
        })
        fields["text.journal"] = encodeFields(journal.flatMap {
            listOf(it.day.toString(), it.hour.toString(), it.kind, it.text)
        })
        fields["text.inkStoryId"] = state.inkStoryId
        fields["text.inkState"] = state.inkStateJson
        fields["text.contentPackVersion"] = state.contentPackVersion.toString()
        fields["text.checksum"] = checksum(fields)
        return fields
    }

    /**
     * 迁移链（纯函数）：把任意旧版 text.* 字段补齐到当前版。
     * 只补缺、不覆盖；无 text.* 键的老档（v0）补全套空默认。
     * 高于当前版不迁移（未知键保留、标记不降级）。
     */
    fun migrate(raw: Map<String, String?>): Pair<Map<String, String>, List<String>> {
        val fields = raw.filterValues { it != null }
            .mapValues { it.value!! }
            .filterKeys { it.startsWith(KEY_PREFIX) }
            .toMutableMap()
        val steps = mutableListOf<String>()
        val hasText = fields.keys.any { it != "text.schemaVersion" }
        var version = fields["text.schemaVersion"]?.toIntOrNull()
            ?: if (hasText) 1 else 0
        if (version < 0) version = 0
        if (version > CURRENT_SCHEMA_VERSION) return fields to steps
        // v0 -> v1：老档首次进文字版，补手牌/账本/纪事空默认。
        if (version < 1) {
            val empty = encodeFields(emptyList())
            val defaults = mapOf(
                "text.hand" to empty,
                "text.handMeta" to encodeFields(listOf("0", "0", "0", "", "")),
                "text.selfLedger" to encodeFields(listOf("0", "0", "0", "false")),
                "text.relations" to empty,
                "text.journal" to empty,
            )
            val added = defaults.keys.filter { it !in fields }
            added.forEach { fields[it] = defaults.getValue(it) }
            steps += "text-save v0->v1: 老档进文字版，补空默认 ${added.size} 键"
            version = 1
        }
        // v1 -> v2：补 ink story state 与内容包版本（空/内置包）。
        if (version < 2) {
            val defaults = mapOf(
                "text.inkStoryId" to "",
                "text.inkState" to "",
                "text.contentPackVersion" to "0",
            )
            val added = defaults.keys.filter { it !in fields }
            added.forEach { fields[it] = defaults.getValue(it) }
            steps += "text-save v1->v2: 补 ink/内容包键 ${added.size} 个"
            version = 2
        }
        fields["text.schemaVersion"] = CURRENT_SCHEMA_VERSION.toString()
        return fields to steps
    }

    fun decode(raw: Map<String, String?>): Result {
        val warnings = mutableListOf<String>()
        val presentAll = raw.filterValues { it != null }.mapValues { it.value!! }
        val present = presentAll.filterKeys { it.startsWith(KEY_PREFIX) }
        val hasText = present.keys.any { it != "text.schemaVersion" }
        val declared = present["text.schemaVersion"]?.toIntOrNull()
        if (present.containsKey("text.schemaVersion") && declared == null) {
            warnings += "text schemaVersion unreadable; treating as legacy text save"
        }
        val sourceVersion = declared ?: if (hasText) 1 else 0
        val unknownVersion = sourceVersion > CURRENT_SCHEMA_VERSION || sourceVersion < 0
        if (unknownVersion) {
            warnings += "unknown text schema version $sourceVersion; loading known fields only"
        }
        // 校验和在迁移前验（迁移补键会改变字段集）：只验当前版且
        // 带校验和的块；旧版无校验和不误报（同 SaveCodec 口径）。
        val savedChecksum = present["text.checksum"]
        if (sourceVersion == CURRENT_SCHEMA_VERSION && hasText && savedChecksum == null) {
            warnings += "text checksum missing; text save may be corrupted"
        } else if (savedChecksum != null && savedChecksum != checksum(present)) {
            warnings += "text checksum mismatch; text save may be corrupted"
        }

        val (fields, steps) = migrate(present)
        val unknownFields = fields.filterKeys { it !in KNOWN_KEYS }

        fun block(key: String, group: Int): List<List<String>> {
            val flat = decodeFields(fields[key])
            if (flat == null) {
                if (fields.containsKey(key)) {
                    warnings += "$key unreadable; using empty default"
                }
                return emptyList()
            }
            if (flat.size % group != 0) {
                warnings += "$key truncated (fields=${flat.size}); using complete entries only"
            }
            return flat.chunked(group).filter { it.size == group }
        }
        fun intOr(text: String, key: String, default: Int, range: IntRange? = null): Int {
            val v = text.toIntOrNull()
            if (v == null) {
                warnings += "$key unreadable; using default $default"
                return default
            }
            val clamped = if (range == null) v else v.coerceIn(range)
            if (clamped != v) warnings += "$key clamped from $v to $clamped"
            return clamped
        }

        val hand = block("text.hand", 4).take(HAND_CAP).map { g ->
            CardSnapshot(
                templateId = g[0], title = g[1],
                weight = intOr(g[2], "text.hand.weight", 1, 0..100_000),
                matchedTags = decodeFields(g[3])?.toSet() ?: emptySet(),
            )
        }.filter { it.templateId.isNotBlank() }
        val meta = decodeFields(fields["text.handMeta"]) ?: emptyList()
        val selfFlat = decodeFields(fields["text.selfLedger"]) ?: emptyList()
        val self = if (selfFlat.size >= 4) SelfLedgerSnapshot(
            karma = intOr(selfFlat[0], "text.selfLedger.karma", 0, 0..100),
            notoriety = intOr(selfFlat[1], "text.selfLedger.notoriety", 0, 0..100),
            injury = intOr(selfFlat[2], "text.selfLedger.injury", 0, 0..100),
            wanted = selfFlat[3].toBooleanStrictOrNull() ?: false,
        ) else {
            if (fields.containsKey("text.selfLedger")) {
                warnings += "text.selfLedger unreadable; using empty ledger"
            }
            SelfLedgerSnapshot()
        }
        val relations = block("text.relations", 4).take(RELATIONS_CAP).map { g ->
            RelationLedgerSnapshot(
                npcName = g[0],
                favor = intOr(g[1], "text.relations.favor", 0, -100..100),
                grudge = intOr(g[2], "text.relations.grudge", 0, 0..100),
                trust = intOr(g[3], "text.relations.trust", 0, 0..100),
            )
        }.filter { it.npcName.isNotBlank() }
        val journalAll = block("text.journal", 4).map { g ->
            JournalEntrySnapshot(
                day = intOr(g[0], "text.journal.day", 0),
                hour = intOr(g[1], "text.journal.hour", 0, 0..23),
                kind = g[2], text = g[3],
            )
        }
        val journal = if (journalAll.size > JOURNAL_CAP) {
            warnings += "text.journal over cap ${journalAll.size}>$JOURNAL_CAP; oldest dropped"
            journalAll.takeLast(JOURNAL_CAP)
        } else journalAll
        val inkState = fields["text.inkState"] ?: ""
        if (inkState.length > INK_STATE_WARN_CHARS) {
            warnings += "text.inkState oversize ${inkState.length} chars; loaded as-is"
        }

        val state = TextSaveState(
            schemaVersion = maxOf(sourceVersion, CURRENT_SCHEMA_VERSION),
            hand = hand,
            handSeed = meta.getOrNull(0)?.toLongOrNull() ?: 0L,
            handDay = meta.getOrNull(1)?.let { intOr(it, "text.handMeta.day", 0) } ?: 0,
            handHour = meta.getOrNull(2)?.let { intOr(it, "text.handMeta.hour", 0, 0..23) } ?: 0,
            handLocation = meta.getOrNull(3) ?: "",
            chosenTemplateId = meta.getOrNull(4) ?: "",
            selfLedger = self,
            relations = relations,
            journal = journal,
            inkStoryId = fields["text.inkStoryId"] ?: "",
            inkStateJson = inkState,
            contentPackVersion = fields["text.contentPackVersion"]
                ?.let { intOr(it, "text.contentPackVersion", 0, 0..Int.MAX_VALUE) } ?: 0,
            unknownFields = unknownFields,
        )
        return Result(state, sourceVersion, unknownVersion, warnings, steps)
    }

    /**
     * 主档+备份双槽读：主档文字块 checksum 坏且备份槽文字块完好
     * 时回退备份（usedBackup=true）；老档无文字块不触发回退。
     */
    fun decodeWithBackup(
        primary: Map<String, String?>,
        backup: Map<String, String?>,
    ): Result {
        val main = decode(primary)
        val mainCorrupt = main.warnings.any { it.contains("text checksum") }
        if (!mainCorrupt) return main
        val backupHasText = backup.keys.any {
            it.startsWith(KEY_PREFIX) && it != "text.schemaVersion"
        }
        if (!backupHasText) return main
        val bak = decode(backup)
        if (bak.warnings.any { it.contains("text checksum") }) return main
        return bak.copy(
            warnings = main.warnings + "text save fell back to backup slot",
            usedBackup = true,
        )
    }
}
