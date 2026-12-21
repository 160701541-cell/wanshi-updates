package com.wanshi.game.gate

// 传送阵门: 短/长/跨星域, 单向/双向, 玩家NPC同规则. 纯逻辑 stage, 未接实体/界面.
object TeleportGate {
    enum class Tier { SHORT, LONG, CROSS_STAR }
    enum class Dir { ONE_WAY, TWO_WAY }

    data class ArrayNode(
        val id: String, val xM: Double, val yM: Double, val starDomain: String,
        val tier: Tier, val dir: Dir, val pairId: String?, // TWO_WAY 时配对端; ONE_WAY 为出口目标
        val online: Boolean = true, val destroyed: Boolean = false,
        val minRealm: Int = 0, val maxCargoKg: Double = 200.0
    )
    data class Traveller(val id: String, val realm: Int, val spiritStones: Long, val cargoKg: Double,
                         val alive: Boolean = true, val inCombat: Boolean = false)
    data class Quote(val ok: Boolean, val reasons: List<String>, val costStones: Long,
                     val channelSec: Double, val cooldownSec: Long, val distanceM: Double)
    data class Result(val ok: Boolean, val reasons: List<String>, val stonesLeft: Long,
                      val arrivedAt: String?, val cooldownUntilSec: Long)

    // 距离上限: 短阵 5km, 长阵 500km, 跨星域不限距但须异星域
    fun maxDistanceM(t: Tier): Double = when (t) { Tier.SHORT -> 5_000.0; Tier.LONG -> 500_000.0; Tier.CROSS_STAR -> Double.POSITIVE_INFINITY }
    // 费用: 基础 + 每km, 整数灵石(下品), 跨星域按极品阶梯折下品由调用方库存统一
    fun baseCost(t: Tier): Long = when (t) { Tier.SHORT -> 10L; Tier.LONG -> 500L; Tier.CROSS_STAR -> 100_000_000L } // 100极品=1亿下品
    fun perKmCost(t: Tier): Long = when (t) { Tier.SHORT -> 2L; Tier.LONG -> 5L; Tier.CROSS_STAR -> 0L }
    fun channelSec(t: Tier): Double = when (t) { Tier.SHORT -> 3.0; Tier.LONG -> 10.0; Tier.CROSS_STAR -> 60.0 }
    fun cooldownSec(t: Tier): Long = when (t) { Tier.SHORT -> 30L; Tier.LONG -> 600L; Tier.CROSS_STAR -> 86_400L }

    fun quote(from: ArrayNode, to: ArrayNode, who: Traveller, nowSec: Long, cooldownUntilSec: Long): Quote {
        val r = mutableListOf<String>()
        if (from.id.isBlank() || to.id.isBlank() || who.id.isBlank()) r += "blank-id"
        if (from.id == to.id) r += "same-array"
        if (!from.xM.isFinite() || !from.yM.isFinite() || !to.xM.isFinite() || !to.yM.isFinite()
            || !who.cargoKg.isFinite() || !from.maxCargoKg.isFinite()) r += "nan-or-inf"
        if (!who.alive) r += "dead"
        if (who.inCombat) r += "in-combat"
        if (!from.online || from.destroyed) r += "from-offline-or-destroyed"
        if (!to.online || to.destroyed) r += "to-offline-or-destroyed"
        if (from.tier != to.tier) r += "tier-mismatch"
        // 方向: 单向只许 from.pairId==to; 双向须互为配对
        when (from.dir) {
            Dir.ONE_WAY -> if (from.pairId != to.id) r += "one-way-target-mismatch"
            Dir.TWO_WAY -> if (from.pairId != to.id || to.pairId != from.id || to.dir != Dir.TWO_WAY) r += "two-way-pair-mismatch"
        }
        val dist = if (r.contains("nan-or-inf")) 0.0 else kotlin.math.hypot(to.xM - from.xM, to.yM - from.yM)
        if (from.tier == Tier.CROSS_STAR) {
            if (from.starDomain == to.starDomain) r += "cross-star-same-domain"
        } else {
            if (from.starDomain != to.starDomain) r += "cross-domain-needs-cross-star"
            if (dist > maxDistanceM(from.tier)) r += "distance-over-tier"
            if (dist < 1.0 && from.id != to.id) r += "distance-too-close"
        }
        if (who.realm < 0 || who.realm > 12) r += "realm-out-of-range"
        if (who.realm < from.minRealm || who.realm < to.minRealm) r += "realm-too-low"
        if (who.cargoKg < 0.0 || who.cargoKg > from.maxCargoKg) r += "cargo-over-limit"
        if (who.spiritStones < 0) r += "negative-stones"
        if (nowSec < cooldownUntilSec) r += "on-cooldown"
        val cost = baseCost(from.tier) + (perKmCost(from.tier) * kotlin.math.ceil(dist / 1000.0)).toLong()
        if (who.spiritStones in 0 until cost) r += "insufficient-stones"
        return Quote(r.isEmpty(), r, if (r.isEmpty()) cost else cost, channelSec(from.tier), cooldownSec(from.tier), dist)
    }

    // 引导结算: 受击/移动打断不扣费; 完成才原子扣费并起冷却
    fun travel(from: ArrayNode, to: ArrayNode, who: Traveller, nowSec: Long, cooldownUntilSec: Long,
               channelElapsedSec: Double, interrupted: Boolean): Result {
        val q = quote(from, to, who, nowSec, cooldownUntilSec)
        if (!q.ok) return Result(false, q.reasons, who.spiritStones, null, cooldownUntilSec)
        if (!channelElapsedSec.isFinite() || channelElapsedSec < 0.0) return Result(false, listOf("bad-channel-time"), who.spiritStones, null, cooldownUntilSec)
        if (interrupted) return Result(false, listOf("channel-interrupted"), who.spiritStones, null, cooldownUntilSec)
        if (channelElapsedSec < q.channelSec) return Result(false, listOf("channel-incomplete"), who.spiritStones, null, cooldownUntilSec)
        return Result(true, emptyList(), who.spiritStones - q.costStones, to.id, nowSec + q.cooldownSec)
    }
}
