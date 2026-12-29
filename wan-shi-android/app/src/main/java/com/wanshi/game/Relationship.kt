package com.wanshi.game

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * P1.1 统一关系模型。
 *
 * 旧版把 NPC 好感、家人亲近都塞在单个 affinity 数值里，mood（情绪）
 * 又常被当关系读。本模型把关系拆成亲近/信任/敬重/怨恨四维，带稳定
 * 双方 ID、关系类型与最近互动时间；mood 仍是 NPC 自身情绪，不进关系。
 *
 * 兼容策略：[PersonState.affinity] 与 [FamilyMember.affinity] 保留为
 * closeness 的镜像，现有阈值事件、意愿拒绝、主线门槛与 UI 层级判定
 * 继续读镜像；所有关系变化必须经 [Relationships] 统一入口写入，
 * 保证四维与镜像永不脱节。旧存档没有关系字段时由旧 affinity 推导，
 * 不丢已有关系进度。
 */
/**
 * D26 关系五类（参照《明末》五类五档，只学分类法）：亲族/姻亲/师生/
 * 同年（同科/同批入门）/同乡（同籍贯），其余归 OTHER。存档仍存 kind
 * 字符串（旧值 "npc"/"家人·父亲"/"同乡"/"隐藏·旧识" 均可解析），
 * 枚举只是统一读口径，不改存档格式大版本。
 * publicKind=true 的类（同乡/同年）是公开关系，未探查也可见；
 * 亲族/姻亲/师生需探查（打听/神识）才在二度关系里露面（雾规则）。
 */
enum class RelationKind(val label: String, val publicKind: Boolean) {
    KIN("亲族", false), INLAW("姻亲", false), TEACHER("师生", false),
    CLASSMATE("同年", true), NATIVE("同乡", true), OTHER("其他", false);

    companion object {
        /** 旧存档/播种字符串 -> 五类；无法归类归 OTHER，永不抛错。 */
        fun parse(kind: String): RelationKind {
            val head = kind.removePrefix(RelationGraph.HIDDEN_PREFIX)
                .substringBefore('·').trim()
            return when (head) {
                "亲族", "家人", "KIN" -> KIN
                "姻亲", "INLAW" -> INLAW
                "师生", "师徒", "TEACHER" -> TEACHER
                "同年", "同科", "CLASSMATE" -> CLASSMATE
                "同乡", "NATIVE" -> NATIVE
                else -> OTHER
            }
        }
    }
}

data class RelationshipState(
    val fromId: String = Relationships.PLAYER_ID,
    val toId: String,
    /** 关系类型字符串：新写 "亲族·父亲"/"师生"/"同乡" 等，旧值兼容见 [RelationKind.parse]。 */
    val kind: String,
    /** 亲近 -100..100（家人实际 0..100），即旧 affinity。 */
    var closeness: Int = 0,
    /** 信任 0..100：愿不愿意说实话、托付事情。 */
    var trust: Int = 0,
    /** 敬重 0..100。 */
    var respect: Int = 0,
    /** 怨恨 0..100，与亲近独立：可以既亲近又记仇。 */
    var resentment: Int = 0,
    /** 最近互动的绝对天数（见 Relationships.absoluteDay）；-1 表示从未互动。 */
    var lastInteractionDay: Long = -1,
    /**
     * D24 快状态：当下怒气 0..1。过夜 ×0.05 基本消散（睡一觉消气），
     * 与慢状态 resentment 分离——消气不等于忘仇。旧存档无此字段=0。
     */
    var anger: Double = 0.0,
    /**
     * D24 慢状态精确值：resentment 的小数累积器（每日 ×0.995，
     * Int 直接乘会因取整永不衰减）。-1=未初始化，结算时由 resentment 推导。
     */
    var resentmentExact: Double = -1.0,
    /** D24 亲近精确值（久疏微衰累积器）；999=未初始化，由 closeness 推导。 */
    var closenessExact: Double = 999.0
) {
    fun kindEnum(): RelationKind = RelationKind.parse(kind)

    /** D26 五档亲疏 0..4（陌生/点头/相识/熟络/亲近），怨恨覆盖见 [label]。 */
    fun tier(): Int = when {
        closeness >= 70 -> 4
        closeness >= 40 -> 3
        closeness >= 20 -> 2
        closeness >= 5 -> 1
        else -> 0
    }

    fun tierLabel(): String =
        if (resentment >= 40) "心怀怨恨"
        else listOf("陌生", "点头之交", "相识", "熟络", "亲近")[tier()]

    fun label(): String = when {
        resentment >= 40 -> "心怀怨恨"
        closeness >= 90 -> "至亲至信"
        closeness >= 70 -> "亲近"
        trust >= 70 && closeness >= 40 -> "推心置腹"
        closeness >= 40 -> "熟络"
        closeness >= 20 -> "相识"
        closeness >= 5 -> "点头之交"
        closeness <= -10 -> "交恶"
        else -> "陌生"
    }

    /** 统一变更：四维钳制，[atDay] 非负时刷新最近互动时间。 */
    fun apply(
        closenessDelta: Int = 0, trustDelta: Int = 0,
        respectDelta: Int = 0, resentmentDelta: Int = 0, atDay: Long = -1
    ): RelationshipState {
        closeness = (closeness + closenessDelta).coerceIn(-100, 100)
        trust = (trust + trustDelta).coerceIn(0, 100)
        respect = (respect + respectDelta).coerceIn(0, 100)
        resentment = (resentment + resentmentDelta).coerceIn(0, 100)
        // 精确累积器已初始化时同增量跟随，防结算时被旧小数拉回。
        if (closenessExact != 999.0) {
            closenessExact = (closenessExact + closenessDelta).coerceIn(-100.0, 100.0)
        }
        if (resentmentExact >= 0.0) {
            resentmentExact = (resentmentExact + resentmentDelta).coerceIn(0.0, 100.0)
        }
        if (atDay >= 0) lastInteractionDay = maxOf(lastInteractionDay, atDay)
        return this
    }
}

object Relationships {
    const val PLAYER_ID = "player"
    private const val VERSION = "v1"
    private const val FIELD_SEP = "\u001F"
    private const val RECORD_SEP = "\u001E"

    /** 与既有事件判定一致的绝对天数（一年 360 天、一月 30 天）。 */
    fun absoluteDay(state: GameState): Long =
        (state.year - 1286) * 360L + (state.month - 1) * 30L + state.day

    fun familyId(member: FamilyMember): String = LifeBackgrounds.stableId(member)

    /** 旧 affinity 推导四维：信任/敬重按亲近折算，负好感转为怨恨。 */
    fun derive(toId: String, kind: String, legacyAffinity: Int, memoryCount: Int = 0): RelationshipState {
        val closeness = legacyAffinity.coerceIn(-100, 100)
        val positive = closeness.coerceAtLeast(0)
        return RelationshipState(
            toId = toId, kind = kind, closeness = closeness,
            trust = (positive / 2 + memoryCount.coerceIn(0, 10) * 5).coerceIn(0, 100),
            respect = (positive / 3).coerceIn(0, 100),
            resentment = if (closeness < 0) -closeness else 0
        )
    }

    /**
     * 确保每个 NPC/家人都有关系记录；缺失时由旧 affinity 推导（旧存档
     * 迁移路径）。若镜像被旧代码/测试直接改过，以镜像为准同步亲近，
     * 其余三维保留。
     */
    fun ensure(state: GameState) {
        state.people.forEach { person ->
            val existing = state.relationships[person.id]
            if (existing == null) {
                state.relationships[person.id] =
                    derive(person.id, "npc", person.affinity, person.memories.size)
            } else if (existing.closeness != person.affinity) {
                existing.closeness = person.affinity.coerceIn(-100, 100)
            }
        }
        state.family.forEach { member ->
            val id = familyId(member)
            val existing = state.relationships[id]
            if (existing == null) {
                state.relationships[id] = derive(id, "亲族·" + member.relation, member.affinity)
            } else if (existing.closeness != member.affinity) {
                existing.closeness = member.affinity.coerceIn(0, 100)
            }
        }
        // D26 师生：已拜师且师父在人物表里，关系类标师生（不覆盖亲族）。
        if (state.masterId.isNotBlank()) {
            state.people.firstOrNull { it.id == state.masterId }?.let { master ->
                val rel = state.relationships[master.id]
                if (rel != null && rel.kindEnum() == RelationKind.OTHER) {
                    state.relationships[master.id] = rel.copy(kind = "师生")
                }
            }
        }
    }

    fun ofPerson(state: GameState, person: PersonState): RelationshipState {
        ensure(state)
        return state.relationships.getValue(person.id)
    }

    fun ofFamily(state: GameState, member: FamilyMember): RelationshipState {
        ensure(state)
        return state.relationships.getValue(familyId(member))
    }

    /** NPC 关系变化的唯一入口：更新四维并同步 affinity 镜像。 */
    fun changePerson(
        state: GameState, person: PersonState,
        closenessDelta: Int = 0, trustDelta: Int = 0,
        respectDelta: Int = 0, resentmentDelta: Int = 0
    ): RelationshipState {
        val relationship = ofPerson(state, person)
        relationship.apply(closenessDelta, trustDelta, respectDelta, resentmentDelta, absoluteDay(state))
        person.affinity = relationship.closeness
        return relationship
    }

    /** 家人关系变化的唯一入口：亲近钳制 0..100 并同步镜像。 */
    fun changeFamily(
        state: GameState, member: FamilyMember,
        closenessDelta: Int = 0, trustDelta: Int = 0,
        respectDelta: Int = 0, resentmentDelta: Int = 0
    ): RelationshipState {
        val relationship = ofFamily(state, member)
        relationship.apply(closenessDelta, trustDelta, respectDelta, resentmentDelta, absoluteDay(state))
        relationship.closeness = relationship.closeness.coerceIn(0, 100)
        member.affinity = relationship.closeness
        return relationship
    }

    /** 只刷新最近互动时间（如被拒绝交谈也算一次互动）。 */
    fun touchPerson(state: GameState, person: PersonState) {
        ofPerson(state, person).apply(atDay = absoluteDay(state))
    }


    /**
     * 关系表键：玩家条目沿用目标 ID（旧存档/SaveGame 直读口径不变），
     * NPC-NPC 条目用 "from>to"。旧版一律以目标 ID 为键，NPC 之间
     * 同目标多条记录互相覆盖，关系网根本存不下。
     */
    fun key(fromId: String, toId: String): String =
        if (fromId == PLAYER_ID) toId else "$fromId>$toId"

    /** 任意两人之间的关系记录（缺失时新建陌生记录，不推导镜像）。 */
    fun between(
        state: GameState, fromId: String, toId: String, kind: String = "npc"
    ): RelationshipState = state.relationships.getOrPut(key(fromId, toId)) {
        RelationshipState(fromId = fromId, toId = toId, kind = kind)
    }

    /**
     * 任意两人关系变化入口（NPC-NPC 用；玩家对 NPC 仍走 changePerson
     * 同步 affinity 镜像）。from 为玩家且目标是 NPC 时同步镜像防脱节。
     */
    fun changeBetween(
        state: GameState, fromId: String, toId: String,
        closenessDelta: Int = 0, trustDelta: Int = 0,
        respectDelta: Int = 0, resentmentDelta: Int = 0
    ): RelationshipState {
        val relationship = between(state, fromId, toId)
        relationship.apply(
            closenessDelta, trustDelta, respectDelta, resentmentDelta,
            absoluteDay(state)
        )
        if (fromId == PLAYER_ID) {
            state.people.firstOrNull { it.id == toId }?.affinity = relationship.closeness
        }
        return relationship
    }

    // ---- D24 Equilibrium 快慢状态（Apache-2.0 机制，只学参数不引码）----
    /** 快状态过夜保留率：怒气睡一觉只剩 5%。 */
    const val ANGER_OVERNIGHT_KEEP = 0.05
    /** 慢状态每日保留率：怨恨约 138 天半衰，记仇比消气慢两个量级。 */
    const val RESENTMENT_DAILY_KEEP = 0.995
    /** 久疏亲近每日向 0 微衰 0.1%（亲族减半，血缘不因疏远清零）。 */
    const val CLOSENESS_IDLE_KEEP = 0.999
    const val CLOSENESS_IDLE_KEEP_KIN = 0.9995
    const val MOOD_NEUTRAL = 60

    /**
     * 每日结算（WorldEngine.settleNewDay 调用，relationshipSettleDay
     * 守卫防同一天重复结算）：mood 过夜向中性回归 95%、anger ×0.05、
     * resentment ×0.995、久疏（>30 天未互动）closeness 微衰。
     * 玩家与 NPC 同一公式（对称）；亲近变化同步 affinity 镜像。
     */
    fun settleDay(state: GameState) {
        val today = absoluteDay(state)
        if (state.relationshipSettleDay >= today) return
        state.relationshipSettleDay = today
        ensure(state)
        state.people.forEach { person ->
            person.mood = (MOOD_NEUTRAL +
                (person.mood - MOOD_NEUTRAL) * ANGER_OVERNIGHT_KEEP)
                .roundToInt().coerceIn(0, 100)
        }
        state.relationships.values.forEach { rel ->
            rel.anger = (rel.anger * ANGER_OVERNIGHT_KEEP).coerceIn(0.0, 1.0)
            // 精确值与 Int 值脱节（外部直改）时以 Int 为准重锚，防旧小数拉回。
            if (rel.resentmentExact < 0.0 ||
                abs(rel.resentmentExact - rel.resentment) > 1.5) {
                rel.resentmentExact = rel.resentment.toDouble()
            }
            rel.resentmentExact *= RESENTMENT_DAILY_KEEP
            rel.resentment = rel.resentmentExact.roundToInt().coerceIn(0, 100)
            if (rel.lastInteractionDay >= 0 && today - rel.lastInteractionDay > 30) {
                if (rel.closenessExact == 999.0 ||
                    abs(rel.closenessExact - rel.closeness) > 1.5) {
                    rel.closenessExact = rel.closeness.toDouble()
                }
                val keep = if (rel.kindEnum() == RelationKind.KIN)
                    CLOSENESS_IDLE_KEEP_KIN else CLOSENESS_IDLE_KEEP
                rel.closenessExact *= keep
                rel.closeness = rel.closenessExact.roundToInt().coerceIn(-100, 100)
            }
        }
        // 亲近镜像同步（玩家条目）：NPC 与家人都回写 affinity。
        state.people.forEach { person ->
            state.relationships[person.id]?.let { person.affinity = it.closeness }
        }
        state.family.forEach { member ->
            state.relationships[familyId(member)]?.let {
                member.affinity = it.closeness.coerceIn(0, 100)
            }
        }
    }

    /**
     * 同一句冒犯的增益过滤：旧怨越深越易怒、信任越高越能忍。
     * severity 0..1（默认 0.8 为当面辱骂量级）；anger 快涨、resentment
     * 慢积（默认辱骂约 +15 点），过夜后 anger 消、resentment 留。
     * NPC-NPC 与玩家-NPC 共用（对称），玩家自身无 mood 字段不走此路。
     */
    fun insult(rel: RelationshipState, severity: Double = 0.8, atDay: Long = -1) {
        val sev = severity.coerceIn(0.0, 1.0)
        val gain = (1.0 + rel.resentment / 400.0 - rel.trust / 400.0)
            .coerceIn(0.5, 1.5)
        rel.anger = (rel.anger + sev * gain).coerceIn(0.0, 1.0)
        if (rel.resentmentExact < 0.0 ||
            abs(rel.resentmentExact - rel.resentment) > 1.5) {
            rel.resentmentExact = rel.resentment.toDouble()
        }
        // 默认辱骂（sev=0.8）怨恨 +15 点，与原型 +0.15 同量级。
        rel.resentmentExact = (rel.resentmentExact + 18.75 * sev * gain)
            .coerceIn(0.0, 100.0)
        rel.resentment = rel.resentmentExact.roundToInt().coerceIn(0, 100)
        if (atDay >= 0) rel.lastInteractionDay = maxOf(rel.lastInteractionDay, atDay)
    }

    /** 玩家冒犯 NPC 的入口：怒气/怨恨 + mood 当场下跌，镜像同步。 */
    fun applyInsult(state: GameState, person: PersonState, severity: Double = 0.8) {
        val rel = ofPerson(state, person)
        insult(rel, severity, absoluteDay(state))
        person.mood = (person.mood - (20.0 * severity).roundToInt()).coerceIn(0, 100)
        person.affinity = rel.closeness
    }

    /** D26 设定关系类（婚配/同科等事件接线口）：保留四维与细分后缀。 */
    fun setKind(
        state: GameState, fromId: String, toId: String,
        kind: RelationKind, detail: String = ""
    ): RelationshipState {
        val rel = between(state, fromId, toId)
        val updated = rel.copy(
            kind = if (detail.isBlank()) kind.label else kind.label + "·" + detail)
        state.relationships[key(fromId, toId)] = updated
        return updated
    }

    fun encode(relationships: Map<String, RelationshipState>): String =
        (listOf(VERSION) + relationships.values
            .sortedBy { key(it.fromId, it.toId) }.map { rel ->
            listOf(
                rel.fromId, rel.toId, rel.kind, rel.closeness.toString(),
                rel.trust.toString(), rel.respect.toString(),
                rel.resentment.toString(), rel.lastInteractionDay.toString(),
                // D24 追加字段（旧解码器只读前 8 个，天然兼容）：
                rel.anger.toString(), rel.resentmentExact.toString(),
                rel.closenessExact.toString()
            ).joinToString(FIELD_SEP) { escape(it) }
        }).joinToString(RECORD_SEP)

    /** 损坏/缺失数据返回空表，调用方回退到旧 affinity 推导。 */
    fun decode(encoded: String?): Map<String, RelationshipState> {
        if (encoded.isNullOrBlank()) return emptyMap()
        val parts = encoded.split(RECORD_SEP)
        if (parts.firstOrNull() != VERSION) return emptyMap()
        val result = linkedMapOf<String, RelationshipState>()
        parts.drop(1).filter { it.isNotEmpty() }.forEach { record ->
            val f = record.split(FIELD_SEP).map { unescape(it) }
            if (f.size < 8 || f[1].isBlank()) return@forEach
            val closeness = f[3].toIntOrNull() ?: return@forEach
            val trust = f[4].toIntOrNull() ?: return@forEach
            val respect = f[5].toIntOrNull() ?: return@forEach
            val resentment = f[6].toIntOrNull() ?: return@forEach
            val lastDay = f[7].toLongOrNull() ?: return@forEach
            result[key(f[0].ifBlank { PLAYER_ID }, f[1])] = RelationshipState(
                fromId = f[0].ifBlank { PLAYER_ID }, toId = f[1],
                kind = f[2].ifBlank { "npc" },
                closeness = closeness.coerceIn(-100, 100),
                trust = trust.coerceIn(0, 100), respect = respect.coerceIn(0, 100),
                resentment = resentment.coerceIn(0, 100),
                lastInteractionDay = lastDay.coerceAtLeast(-1),
                // 旧存档只有 8 字段：anger=0、精确值未初始化，结算时推导。
                anger = (f.getOrNull(8)?.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 1.0),
                resentmentExact = f.getOrNull(9)?.toDoubleOrNull() ?: -1.0,
                closenessExact = f.getOrNull(10)?.toDoubleOrNull() ?: 999.0
            )
        }
        return result
    }

    private fun escape(value: String): String = value
        .replace("\\", "\\\\")
        .replace(FIELD_SEP, "\\u001F")
        .replace(RECORD_SEP, "\\u001E")
        .replace("\n", "\\n")

    private fun unescape(value: String): String {
        if (!value.contains('\\')) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when {
                    value[i + 1] == '\\' -> { out.append('\\'); i += 2 }
                    value[i + 1] == 'n' -> { out.append('\n'); i += 2 }
                    value.startsWith("\\u001F", i) -> { out.append(FIELD_SEP); i += 6 }
                    value.startsWith("\\u001E", i) -> { out.append(RECORD_SEP); i += 6 }
                    else -> { out.append(c); i += 1 }
                }
            } else {
                out.append(c); i += 1
            }
        }
        return out.toString()
    }
}
