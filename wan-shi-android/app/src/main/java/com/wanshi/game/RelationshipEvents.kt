package com.wanshi.game

import kotlin.math.min

/**
 * Events unlocked by relationship state: NPC affinity + long-term memory,
 * and family closeness. Each event fires once per character/relative; the
 * fired ids live in [GameState.relationshipEvents] and are persisted by
 * MainActivity, so rewards cannot be farmed by reloading.
 *
 * WorldEngine calls [check] after every successful action, so the loop is:
 * talk/visit -> relationship changes -> event unlocks -> journal + reward.
 */
object RelationshipEvents {
    const val NPC_TRUSTED_AFFINITY = 10
    const val NPC_TRUSTED_MEMORIES = 3
    const val NPC_CONFIDANT_AFFINITY = 25
    const val FAMILY_BOND_AFFINITY = 95
    const val FAMILY_DISTANT_AFFINITY = 60
    const val FAMILY_DISTANT_DAY = 7

    /** Fire any newly-unlocked events; returns their texts for the result message. */
    fun check(state: GameState): List<String> {
        Relationships.ensure(state)
        RelationGraph.seedNpcWeb(state) // 线30: NPC-NPC 关系网幂等播种
        val fired = mutableListOf<String>()
        state.people.forEach { person ->
            val trustedId = "npc_trusted_" + person.id
            if (trustedId !in state.relationshipEvents &&
                person.affinity >= NPC_TRUSTED_AFFINITY &&
                person.memories.size >= NPC_TRUSTED_MEMORIES
            ) {
                state.relationshipEvents.add(trustedId)
                state.silver += 10
                fired += record(
                    state,
                    person.name + "把你当成了自己人，临走时硬塞给你十两银子：" +
                        "「手头紧就先拿着，咱们这交情不用急着还。」"
                )
            }
            val confidantId = "npc_confidant_" + person.id
            if (confidantId !in state.relationshipEvents &&
                person.affinity >= NPC_CONFIDANT_AFFINITY &&
                person.memories.any { it.importance >= 3 }
            ) {
                state.relationshipEvents.add(confidantId)
                Relationships.changePerson(state, person, closenessDelta = 2, trustDelta = 2)
                state.health = min(100, state.health + 5)
                fired += record(
                    state,
                    person.name + "压低声音，把先前托付你的事又细细交代了一遍，" +
                        "末了拍拍你的肩：「这事我只信得过你。」你心里一暖，气血也顺了些。"
                )
            }
        }
        state.family.forEach { member ->
            if (!member.alive) return@forEach
            val bondId = "family_bond_" + member.relation
            if (bondId !in state.relationshipEvents && member.affinity >= FAMILY_BOND_AFFINITY) {
                state.relationshipEvents.add(bondId)
                state.health = min(100, state.health + 5)
                state.stamina = min(100, state.stamina + 10)
                fired += record(
                    state,
                    member.relation + member.name + "特意做了一桌你爱吃的菜，饭桌上笑声不断。" +
                        "这一顿家常饭，比什么补药都养人。"
                )
            }
            val distantId = "family_distant_" + member.relation
            val daysElapsed = (state.year - 1286) * 360 + (state.month - 1) * 30 + state.day
            if (distantId !in state.relationshipEvents &&
                member.affinity <= FAMILY_DISTANT_AFFINITY && member.visits == 0 &&
                daysElapsed >= FAMILY_DISTANT_DAY
            ) {
                state.relationshipEvents.add(distantId)
                Relationships.changeFamily(state, member, closenessDelta = 1)
                fired += record(
                    state,
                    "你收到" + member.relation + member.name + "托人捎来的一封短笺，" +
                        "只写了几句家常，末尾说：有空回来坐坐。字迹有些生疏，情意却不假。"
                )
            }
        }
        return fired
    }

    private fun record(state: GameState, text: String): String {
        state.journal.add(0, text)
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
        return text
    }

    fun encode(triggered: List<String>): String = triggered.joinToString(",")

    /** Unknown or malformed ids are dropped; missing data means none fired yet. */
    fun decode(encoded: String?): List<String> {
        if (encoded.isNullOrBlank()) return emptyList()
        val valid = Regex("^(npc_trusted|npc_confidant)_npc_[a-z_]+$|^family_(bond|distant)_.+$|^life_[a-z_]+$")
        return encoded.split(",").map { it.trim() }.filter { valid.matches(it) }.distinct()
    }
}
