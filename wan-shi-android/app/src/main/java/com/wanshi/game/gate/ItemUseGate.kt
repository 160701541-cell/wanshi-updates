package com.wanshi.game.gate

// Item use feedback gate: every item in bag must be usable or named-rejected,
// never silent no-op (blackboard: "items in game none usable").
// Atomic: validate ALL gates before deducting count/durability/cooldown.
// Effects clamped, full-stat waste rejected unless forced, quest items protected.
import kotlin.math.*

enum class ItemKind { CONSUMABLE, EQUIP, TOOL, QUEST, PLACEABLE, MATERIAL }

data class ItemDef(val id: String, val kind: ItemKind,
    val healHp: Double = 0.0, val restoreMp: Double = 0.0, val feedHunger: Double = 0.0,
    val cooldownMs: Long = 800, val maxDurability: Int = 0, val expired: Boolean = false)

data class ActorState(val alive: Boolean, val hp: Double, val hpMax: Double,
    val mp: Double, val mpMax: Double, val hunger: Double, // 0 starving .. 100 full
    val inCombat: Boolean = false, val handsFree: Boolean = true)

data class UseResult(val ok: Boolean, val newCount: Int, val newDurability: Int,
    val hp: Double, val mp: Double, val hunger: Double, val events: List<String>)

class ItemUseGate {
    companion object {
        const val BATCH_MAX = 10          // one tap uses at most 10, anti狂点误吞整组
        const val COMBAT_POTION_CD_MS = 3000L
        const val EXPIRED_POISON_HP = 5.0 // expired food: still edible, named risk
    }
    private val lastUseMs = mutableMapOf<String, Long>() // per item id cooldown
    private var equippedId: String? = null

    fun equipped(): String? = equippedId

    /** count/durability are caller's inventory truth; result carries new values.
     *  On any reject, count/durability/stats returned UNCHANGED (atomic). */
    fun use(nowMs: Long, def: ItemDef, count: Int, durability: Int,
            actor: ActorState, wantQty: Int = 1, force: Boolean = false): UseResult {
        fun reject(reason: String) = UseResult(false, count, durability,
            actor.hp, actor.mp, actor.hunger, listOf("reject:$reason:${def.id}"))
        if (!actor.hp.isFinite() || !actor.mp.isFinite() || !actor.hunger.isFinite() ||
            actor.hpMax <= 0 || actor.mpMax < 0 || count < 0 || durability < 0)
            return reject("invalid-input")
        if (!actor.alive) return reject("dead")
        if (count <= 0) return reject("not-owned")
        if (wantQty <= 0) return reject("invalid-qty")
        val qty = min(wantQty, min(count, BATCH_MAX))

        return when (def.kind) {
            ItemKind.QUEST -> reject("quest-protected")       // never consume quest item
            ItemKind.MATERIAL -> reject("material-not-usable") // named, points to crafting
            ItemKind.EQUIP -> {
                if (!actor.handsFree && equippedId != def.id) return reject("hands-busy")
                if (equippedId == def.id) { equippedId = null
                    UseResult(true, count, durability, actor.hp, actor.mp, actor.hunger,
                        listOf("unequip:${def.id}")) }
                else { val prev = equippedId; equippedId = def.id
                    UseResult(true, count, durability, actor.hp, actor.mp, actor.hunger,
                        listOfNotNull(prev?.let { "unequip:$it" }, "equip:${def.id}")) }
            }
            ItemKind.TOOL, ItemKind.PLACEABLE -> {
                if (def.maxDurability > 0 && durability <= 0) return reject("broken")
                val cd = cooldownLeft(nowMs, def, actor); if (cd > 0) return reject("cooldown:$cd")
                lastUseMs[def.id] = nowMs
                val nd = if (def.maxDurability > 0) durability - 1 else durability
                val ev = mutableListOf(if (def.kind == ItemKind.TOOL) "tool-use:${def.id}" else "place:${def.id}")
                if (def.maxDurability > 0 && nd == 0) ev += "broke:${def.id}"
                else if (def.maxDurability > 0 && nd * 5 <= def.maxDurability) ev += "durability-low:${def.id}:$nd"
                // placeable consumes one from stack; tool does not
                UseResult(true, if (def.kind == ItemKind.PLACEABLE) count - 1 else count,
                    nd, actor.hp, actor.mp, actor.hunger, ev)
            }
            ItemKind.CONSUMABLE -> {
                val cd = cooldownLeft(nowMs, def, actor); if (cd > 0) return reject("cooldown:$cd")
                // waste gate: all stats this item restores already full -> reject, no silent吞药
                val useful = (def.healHp > 0 && actor.hp < actor.hpMax) ||
                    (def.restoreMp > 0 && actor.mp < actor.mpMax) ||
                    (def.feedHunger > 0 && actor.hunger < 100.0)
                if (!useful && !force) return reject("already-full")
                if (def.healHp == 0.0 && def.restoreMp == 0.0 && def.feedHunger == 0.0 && !force)
                    return reject("no-effect")
                lastUseMs[def.id] = nowMs
                var hp = actor.hp; var mp = actor.mp; var hunger = actor.hunger
                val ev = mutableListOf<String>()
                repeat(qty) {
                    hp = min(actor.hpMax, hp + def.healHp)
                    mp = min(actor.mpMax, mp + def.restoreMp)
                    hunger = min(100.0, hunger + def.feedHunger)
                }
                if (def.expired) { hp = max(1.0, hp - EXPIRED_POISON_HP); ev += "expired-risk:${def.id}" }
                ev += "use:${def.id}x$qty"
                if (hp > actor.hp) ev += "hp+${(hp - actor.hp).toInt()}"
                if (mp > actor.mp) ev += "mp+${(mp - actor.mp).toInt()}"
                if (hunger > actor.hunger) ev += "hunger+${(hunger - actor.hunger).toInt()}"
                if (wantQty > qty) ev += "qty-clamped:$qty"
                UseResult(true, count - qty, durability, hp, mp, hunger, ev)
            }
        }
    }

    private fun cooldownLeft(nowMs: Long, def: ItemDef, actor: ActorState): Long {
        val last = lastUseMs[def.id] ?: return 0
        val cd = if (actor.inCombat && def.kind == ItemKind.CONSUMABLE)
            max(def.cooldownMs, COMBAT_POTION_CD_MS) else def.cooldownMs
        return max(0L, cd - (nowMs - last))
    }

    /** Drop/sell guard: quest items can never leave bag via drop/sell. */
    fun canDiscard(def: ItemDef): Boolean = def.kind != ItemKind.QUEST
}
