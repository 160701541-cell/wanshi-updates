package com.wanshi.game

import kotlin.math.pow

/**
 * 境界神识（用户 2026-12-18/19 拍板）：境界默认看不见。
 *
 * 规则：
 * - 同境界及以下一眼看穿（精确到层）；高境界默认只见气息，
 *   不显示真实境界，名牌/界面禁止直写对方境界（旧 Crowd
 *   eventTag 直写 realmLabel 即泄露，须改走 [displayLabel]）。
 * - 判断高境界靠两条路：战斗特征（御剑/千纸鹤/法天象地/
 *   神识化形等，见 [combatTell]）与神识探查（[probe]）。
 * - 探查在对方神识范围内必被发现；范围外探查高境界者
 *   几乎无感；对方敏捷高时有无方向的微弱提示。
 * - 探查/得知只标记「上次所知」[KnownRealm]，对方后来突破
 *   不自动更新；旧同辈如今看不穿，称呼改「前辈」[honorific]。
 *
 * 纯逻辑无状态：调用方传双方境界下标（与 Lifespan.REALMS
 * 对齐 0..9）、层数 1..12、距离（米）、敏捷 0..100。
 * NPC 的 SpiritRootNpc.layer 用 [realmIndexOfNpcLayer] 换算。
 */
object RealmSense {

    /** NPC 总层数（SpiritRootNpc.layer 0..20）→ 境界下标 0..9。 */
    fun realmIndexOfNpcLayer(layer: Int): Int = when {
        layer <= 0 -> 0
        layer <= 12 -> 1
        else -> (layer - 11).coerceAtMost(Lifespan.REALMS.lastIndex)
    }

    /**
     * 神识范围（米）：凡人无神识；炼气随层 10..120 米，
     * 其后每境约 ×4（筑基 480、结丹 ~2km、元婴 ~8km、
     * 化神 ~30km，炼虚以上以百里计）。层数在境内的增幅
     * 不超过该境基础的一半，避免高层低境压过低层高境。
     */
    fun senseRangeMeters(realmIndex: Int, layer: Int = 1): Double {
        if (realmIndex <= 0) return 0.0
        val base = 30.0 * 4.0.pow(realmIndex - 1)
        val layerBonus = 1.0 + (layer.coerceIn(1, 12) - 1) / 22.0
        return base * layerBonus
    }

    /** 战斗/日常外显特征：不探查也能凭此粗判境界段。 */
    fun combatTell(realmIndex: Int): String = when (realmIndex) {
        0 -> "气息平平，与常人无异"
        1 -> "袖中偶有千纸鹤/低阶法器微光"
        2 -> "可御剑而行，剑光护体"
        3 -> "出手灵压成形，异象环绕"
        4 -> "神识化形初显，灵压如渊"
        5 -> "法天象地，举手投足引动天地灵气"
        6 -> "神识化形如实质，虚空生莲"
        7 -> "气息与天地相合，返璞归真"
        8 -> "举手投足皆是法则痕迹"
        else -> "气息深不可测，如临天威"
    }

    /** 上次所知标记：只记探查/得知当时的境界与游戏日。 */
    data class KnownRealm(val realmIndex: Int, val layer: Int, val dayStamp: Long)

    enum class ProbeOutcome {
        /** 看穿：同/低境界，精确到层。 */
        SEEN_THROUGH,
        /** 探得下限：对方更高，只知至少高出探查者多少段气息。 */
        LOWER_BOUND_ONLY,
        /** 探不动：对方高出两境以上，神识如泥牛入海。 */
        UNFATHOMABLE,
        /** 无神识：凡人探查修士，什么也探不到。 */
        NO_SENSE
    }

    data class ProbeResult(
        val outcome: ProbeOutcome,
        /** 对方是否察觉被探查（范围内必察觉）。 */
        val detectedByTarget: Boolean,
        /** 对方敏捷高时的无方向微弱提示（未察觉来源）。 */
        val faintHintToTarget: Boolean,
        /** 可写入上次所知的标记；探不动时只记下限境界。 */
        val known: KnownRealm?
    )

    /**
     * 神识探查结算（确定性，无随机）。
     * @param agility 0..100，>=70 视为敏捷高。
     */
    fun probe(
        observerRealm: Int, observerLayer: Int,
        targetRealm: Int, targetLayer: Int,
        distanceMeters: Double, targetAgility: Int, dayStamp: Long
    ): ProbeResult {
        val targetRange = senseRangeMeters(targetRealm, targetLayer)
        val inTargetRange = distanceMeters <= targetRange
        // 范围内必被发现；范围外：探查者境界不低于对方时对方
        // 神识够不着、无感；探查者更高更无感。敏捷高者另有
        // 无方向微弱提示（只在未被明确发现时成立）。
        val detected = inTargetRange && targetRealm > 0
        val faint = !detected && targetAgility >= 70 && observerRealm > 0
        if (observerRealm <= 0) {
            return ProbeResult(ProbeOutcome.NO_SENSE, detected, faint, null)
        }
        val gap = targetRealm - observerRealm
        return when {
            gap <= 0 -> ProbeResult(
                ProbeOutcome.SEEN_THROUGH, detected, faint,
                KnownRealm(targetRealm, targetLayer, dayStamp)
            )
            gap == 1 -> ProbeResult(
                ProbeOutcome.LOWER_BOUND_ONLY, detected, faint,
                // 只知至少是探查者上一境，层数未知记 1。
                KnownRealm(targetRealm, 1, dayStamp)
            )
            else -> ProbeResult(
                ProbeOutcome.UNFATHOMABLE, detected, faint,
                KnownRealm(observerRealm + 1, 1, dayStamp)
            )
        }
    }

    /**
     * 界面显示文案：高境界且无上次所知 → 只给气息描述，
     * 绝不直写真实境界。有上次所知 → 标明「上次所知」，
     * 不冒充当前境界。
     */
    fun displayLabel(
        observerRealm: Int, targetRealm: Int, targetLayer: Int,
        known: KnownRealm?
    ): String {
        // 越界钳制: 脏数据/旧存档下标不许崩, 也不许借越界绕过遮蔽。
        val obs = observerRealm.coerceIn(0, Lifespan.REALMS.lastIndex)
        val tgt = targetRealm.coerceIn(0, Lifespan.REALMS.lastIndex)
        val layer = targetLayer.coerceIn(1, 12)
        if (tgt <= obs) {
            return Lifespan.REALMS[tgt].label +
                if (tgt > 0) "${layer}层" else ""
        }
        if (known != null) {
            val kr = known.realmIndex.coerceIn(0, Lifespan.REALMS.lastIndex)
            return "上次所知：" + Lifespan.REALMS[kr].label +
                if (kr > 0) "${known.layer.coerceIn(1, 12)}层" else ""
        }
        // 高境界无上次所知: 只给气息特征, combatTell 不含境界名。
        return "境界不明 · " + combatTell(tgt)
    }

    /**
     * 称呼判定：看不穿对方（对方更高）且曾经同辈/相识，
     * 改称前辈；看得穿或本就低辈分用本名/道友。
     */
    fun honorific(
        observerRealm: Int, targetRealm: Int, wasPeer: Boolean
    ): String = when {
        targetRealm > observerRealm && wasPeer -> "前辈"
        targetRealm > observerRealm + 1 -> "前辈"
        targetRealm == 0 && observerRealm == 0 -> ""
        else -> "道友"
    }
}
