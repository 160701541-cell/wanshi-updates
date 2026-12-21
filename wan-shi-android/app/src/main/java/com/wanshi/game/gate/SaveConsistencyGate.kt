package com.wanshi.game.gate

// Village save consistency gate: validate a snapshot before load/overwrite.
// Never fabricate/repair silently: reject with named reasons; caller falls back to backup.
data class SaveNpc(val id: Long, val x: Double, val z: Double, val alive: Boolean, val ageYears: Double, val lifespanYears: Double)
data class SaveSnapshot(
    val version: Int, val worldDay: Long, val minuteOfDay: Double,
    val playerId: Long, val playerX: Double, val playerZ: Double,
    val copper: Long, val spiritStones: Long,
    val npcs: List<SaveNpc>, val itemCounts: Map<String, Int>,
    val relationRefs: Set<Long>, val checksumOk: Boolean, val truncated: Boolean
)
enum class SaveVerdict { ACCEPT, REJECT_USE_BACKUP, REJECT_NO_BACKUP }
data class SaveDecision(val verdict: SaveVerdict, val reasons: List<String>)

object SaveConsistencyGate {
    const val CURRENT_VERSION = 3
    const val WORLD_BOUND_M = 2000.0 // village slice bound; outside = corrupt/teleport, not clamp
    fun decide(s: SaveSnapshot?, backup: SaveSnapshot?): SaveDecision {
        val reasons = validate(s)
        if (reasons.isEmpty()) return SaveDecision(SaveVerdict.ACCEPT, emptyList())
        val backupOk = backup != null && validate(backup).isEmpty()
        return SaveDecision(if (backupOk) SaveVerdict.REJECT_USE_BACKUP else SaveVerdict.REJECT_NO_BACKUP, reasons)
    }
    fun validate(s: SaveSnapshot?): List<String> {
        if (s == null) return listOf("null-snapshot")
        val r = mutableListOf<String>()
        if (s.truncated) r += "truncated"
        if (!s.checksumOk) r += "checksum-mismatch"
        if (s.version > CURRENT_VERSION) r += "future-version-${s.version}"
        if (s.version < 1) r += "bad-version-${s.version}"
        if (s.worldDay < 0) r += "negative-day"
        if (!s.minuteOfDay.isFinite() || s.minuteOfDay < 0.0 || s.minuteOfDay >= 1440.0) r += "bad-minute"
        if (!finiteInBound(s.playerX) || !finiteInBound(s.playerZ)) r += "player-position"
        if (s.copper < 0) r += "negative-copper"
        if (s.spiritStones < 0) r += "negative-spirit-stones"
        val ids = s.npcs.map { it.id }
        if (ids.size != ids.toSet().size) r += "duplicate-npc-id"
        if (s.playerId in ids.toSet()) r += "player-id-collides-npc"
        for (n in s.npcs) {
            if (!finiteInBound(n.x) || !finiteInBound(n.z)) r += "npc-position-${n.id}"
            if (!n.ageYears.isFinite() || n.ageYears < 0.0) r += "npc-age-${n.id}"
            if (!n.lifespanYears.isFinite() || n.lifespanYears <= 0.0) r += "npc-lifespan-${n.id}"
            // alive past lifespan+5y grace = inconsistent (death/reincarnation not settled)
            if (n.alive && n.ageYears.isFinite() && n.lifespanYears.isFinite() && n.ageYears > n.lifespanYears + 5.0) r += "alive-past-lifespan-${n.id}"
        }
        for ((k, v) in s.itemCounts) if (v < 0) r += "negative-item-$k"
        val known = ids.toSet() + s.playerId
        for (ref in s.relationRefs) if (ref !in known) r += "dangling-relation-$ref"
        return r
    }
    // Clock must not go backwards vs previous accepted save (anti rollback-dupe).
    fun clockMonotonic(prev: SaveSnapshot, next: SaveSnapshot): Boolean {
        if (next.worldDay != prev.worldDay) return next.worldDay > prev.worldDay
        return next.minuteOfDay >= prev.minuteOfDay
    }
    private fun finiteInBound(v: Double) = v.isFinite() && kotlin.math.abs(v) <= WORLD_BOUND_M
}
