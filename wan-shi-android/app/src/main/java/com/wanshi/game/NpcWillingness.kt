package com.wanshi.game

/**
 * NPC willingness and refusal boundaries (core simulation rules).
 *
 * An NPC is not a vending machine for affinity: talking does not by itself
 * raise affinity, and refusal is a legitimate outcome. Affinity only grows
 * when a conversation covers a genuinely new, specific topic with a person
 * who is willing to talk; repeating the same topic or idle chatter does not
 * farm it. NPCs also guard what they could not know or should not share:
 * sensitive topics require established trust, and other people's private
 * affairs are refused outright.
 */
object NpcWillingness {

    data class Decision(
        val willing: Boolean,
        /** Affinity change to apply when willing; 0 for idle/repeat talk. */
        val affinityDelta: Int,
        /** Refusal line when not willing; empty otherwise. */
        val refusal: String = ""
    )

    private val sensitiveMarkers = listOf("秘密", "账册", "玄色印记", "货单", "私事", "家底")
    private val privateMarkers = listOf("别人家的私事", "他家私事", "她家私事", "别人的秘密")

    /**
     * [relationship] is the P1.1 four-dimensional state when available:
     * resentment can make even a close NPC refuse, and sensitive topics
     * are gated on trust (legacy closeness/memory paths still count, so
     * pre-P1.1 progress is not lost). Every refusal names its cause so
     * the player can trace why: 心怀怨恨 / 交恶 / 太过疲劳 / 心情低落 /
     * 信任不足.
     */
    fun decide(
        person: PersonState, topic: String,
        relationship: RelationshipState? = null
    ): Decision {
        val normalized = topic.trim()
        if (privateMarkers.any { normalized.contains(it) }) {
            return Decision(false, 0, "那是别人家的事，我不便替人说道。（别人私事）")
        }
        val resentment = relationship?.resentment ?: 0
        if (resentment >= 60) {
            return Decision(false, 0, "我们之间没什么好谈的，你还是去问别人吧。（心怀怨恨）")
        }
        if (person.affinity <= -10) {
            return Decision(false, 0, "我们之间没什么好谈的，你还是去问别人吧。（已经交恶）")
        }
        if (person.fatigue >= 90) {
            return Decision(false, 0, "我实在乏得很，今天先不聊了，改日再说。（太过疲劳）")
        }
        if (person.mood <= 10) {
            return Decision(false, 0, "我今日心里不痛快，不想说话。（心情低落）")
        }
        val sensitive = sensitiveMarkers.any { normalized.contains(it) }
        if (sensitive) {
            if (resentment >= 30) {
                return Decision(false, 0, "这事我不想跟你提。（心怀怨恨）")
            }
            val trust = relationship?.trust ?: 0
            val trusted = trust >= 10 || person.affinity >= 10 || person.memories.size >= 2
            if (!trusted) {
                return Decision(false, 0, "这事我不便多说。等我们再熟络些，你再来问吧。（信任不足）")
            }
        }
        // Idle chatter and repeating a known topic are fine to hear, but
        // they do not by themselves make the NPC like the player more.
        val casual = normalized.isBlank() || normalized == "随意聊聊"
        val repeated = person.memories.any { it.note == normalized || it.category == normalized }
        val delta = if (casual || repeated) 0 else 1
        return Decision(true, delta)
    }
}
