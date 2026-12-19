package com.wanshi.game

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
data class RelationshipState(
    val fromId: String = Relationships.PLAYER_ID,
    val toId: String,
    /** 关系类型：NPC 为 "npc"，家人为 "家人·父亲" 等。 */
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
    var lastInteractionDay: Long = -1
) {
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
                state.relationships[id] = derive(id, "家人·" + member.relation, member.affinity)
            } else if (existing.closeness != member.affinity) {
                existing.closeness = member.affinity.coerceIn(0, 100)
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

    fun encode(relationships: Map<String, RelationshipState>): String =
        (listOf(VERSION) + relationships.values
            .sortedBy { key(it.fromId, it.toId) }.map { rel ->
            listOf(
                rel.fromId, rel.toId, rel.kind, rel.closeness.toString(),
                rel.trust.toString(), rel.respect.toString(),
                rel.resentment.toString(), rel.lastInteractionDay.toString()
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
                lastInteractionDay = lastDay.coerceAtLeast(-1)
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
