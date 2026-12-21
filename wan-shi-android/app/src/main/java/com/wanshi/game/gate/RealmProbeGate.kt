package com.wanshi.game.gate

import kotlin.math.abs

/**
 * 境界可见性 / 神识探查门 (stage 纯逻辑, 未合入主源)。
 * 依据 2026-12-19 用户拍板:
 *  - 境界默认看不见, 靠战斗特征与神识探查判断;
 *  - 同境界 / 低境界一眼看穿; 看不穿的旧同辈改称前辈;
 *  - 得知境界只标记"上次所知", 不自动更新;
 *  - 神识探查: 在对方神识范围内必被发现; 范围外高境界探查几乎无感,
 *    敏捷高者有无方向的微弱提示;
 *  - 玩家与 NPC 同一规则 (同一函数, 无身份分支)。
 * 境界用序数表示 (0=凡人,1=炼气,2=筑基,3=金丹,4=元婴,5=化神, 其上继续递增),
 * 每境 12 层; 本门不新编境界名, 只认序数与层数。
 */
object RealmProbeGate {
    const val LAYERS_PER_REALM = 12
    /** 敏捷达到此值, 范围外被探查时有微弱无方向提示。 */
    const val AGILITY_HINT_THRESHOLD = 80
    /** 神识范围 (米) = 基础 + 每境增量; 凡人无神识。 */
    const val SENSE_BASE_M = 30.0
    const val SENSE_PER_REALM_M = 70.0

    enum class Feature(val minRealm: Int) {
        PAPER_CRANE_OR_ARTIFACT(1),   // 炼气: 千纸鹤 / 法器
        SWORD_FLIGHT(2),              // 筑基: 御剑
        DHARMA_BODY(4),               // 法天象地 (高境特征, 序数下限)
        SENSE_MANIFESTATION(5)        // 神识化形 (更高境特征, 序数下限)
    }

    enum class Visibility { SEEN_THROUGH, UNKNOWN_SENIOR, LAST_KNOWN_STALE }
    enum class Detection { CERTAIN, FAINT_NO_DIRECTION, NONE }

    data class Person(
        val realm: Int,          // >=0
        val layer: Int,          // 1..12 (凡人 realm=0 时 layer 记 0)
        val agility: Int         // 0..100
    )

    data class View(
        val visibility: Visibility,
        /** 可见时的境界序数; 不可见为 null (界面不得显示真实境界)。 */
        val shownRealm: Int?,
        val shownLayer: Int?,
        /** 看不穿且曾是同辈/晚辈时改称前辈。 */
        val addressAsSenior: Boolean,
        val reasons: List<String>
    )

    data class ProbeResult(
        val ok: Boolean,
        /** 探查得知的境界; 探查失败/非法为 null。 */
        val learnedRealm: Int?,
        val learnedLayer: Int?,
        val detection: Detection,
        val reasons: List<String>
    )

    /** 上次所知标记: 只存得知那一刻的值与游戏日, 不随对方突破自动更新。 */
    data class Mark(val realm: Int, val layer: Int, val learnedDay: Long)

    fun senseRangeM(realm: Int): Double =
        if (realm <= 0) 0.0 else SENSE_BASE_M + SENSE_PER_REALM_M * (realm - 1)

    private fun valid(p: Person): Boolean =
        p.realm >= 0 && p.agility in 0..100 &&
            (if (p.realm == 0) p.layer == 0 else p.layer in 1..LAYERS_PER_REALM)

    /** 不探查、只凭境界差与旧标记看人。mark 为观察者对目标的上次所知 (可空)。 */
    fun look(observer: Person, target: Person, mark: Mark?, today: Long): View {
        if (!valid(observer) || !valid(target) || today < 0)
            return View(Visibility.UNKNOWN_SENIOR, null, null, false, listOf("invalid-input"))
        if (mark != null && (mark.realm < 0 || mark.learnedDay < 0 || mark.learnedDay > today))
            return View(Visibility.UNKNOWN_SENIOR, null, null, false, listOf("invalid-mark"))

        // 同境或低境: 一眼看穿 (含同境高层看低层、同境同层)。
        if (target.realm < observer.realm ||
            (target.realm == observer.realm && target.layer <= observer.layer)
        ) {
            return View(Visibility.SEEN_THROUGH, target.realm, target.layer, false,
                listOf("same-or-lower-realm"))
        }
        // 高于观察者: 默认看不见。旧标记只显示上次所知, 且明确标旧。
        if (mark != null) {
            // 曾与观察者同境或更低 (旧同辈), 如今看不穿 -> 改称前辈。
            val wasPeer = mark.realm <= observer.realm
            val stale = mark.realm != target.realm || mark.layer != target.layer
            return View(
                if (stale) Visibility.LAST_KNOWN_STALE else Visibility.UNKNOWN_SENIOR,
                mark.realm, mark.layer, wasPeer,
                listOf("last-known-only", if (stale) "mark-stale" else "mark-current-but-unverified")
            )
        }
        return View(Visibility.UNKNOWN_SENIOR, null, null, false, listOf("realm-hidden"))
    }

    /**
     * 神识探查。distanceM 为两人距离。
     *  - 凡人无神识, 不能探查;
     *  - 探查须在自己神识范围内才够得着对方;
     *  - 在对方神识范围内探查: 必被发现 (恰在边界上也算范围内);
     *  - 在对方范围外探查 (即探查者境界明显更高、神识更远): 对方几乎无感,
     *    仅敏捷 >= 阈值时有无方向微弱提示。
     */
    fun probe(prober: Person, target: Person, distanceM: Double): ProbeResult {
        if (!valid(prober) || !valid(target) || distanceM.isNaN() || distanceM.isInfinite() || distanceM < 0.0)
            return ProbeResult(false, null, null, Detection.NONE, listOf("invalid-input"))
        if (prober.realm == 0)
            return ProbeResult(false, null, null, Detection.NONE, listOf("mortal-no-sense"))
        if (distanceM > senseRangeM(prober.realm))
            return ProbeResult(false, null, null, Detection.NONE, listOf("out-of-prober-range"))

        val withinTargetSense = distanceM <= senseRangeM(target.realm)
        val detection = when {
            withinTargetSense -> Detection.CERTAIN
            target.agility >= AGILITY_HINT_THRESHOLD -> Detection.FAINT_NO_DIRECTION
            else -> Detection.NONE
        }
        return ProbeResult(true, target.realm, target.layer, detection,
            listOf(if (withinTargetSense) "within-target-sense" else "outside-target-sense"))
    }

    /** 由战斗特征推断境界下限: 只给"至少某境", 不冒充确切境界。 */
    fun inferFromFeatures(features: Set<Feature>): Int? =
        features.maxOfOrNull { it.minRealm }

    /** 特征与已知境界是否矛盾 (如自称炼气却御剑): 矛盾即伪装/标记已旧信号。 */
    fun featureContradicts(claimedRealm: Int, features: Set<Feature>): Boolean {
        val min = inferFromFeatures(features) ?: return false
        return claimedRealm < min
    }

    /** 探查成功后生成新标记; 失败不生成, 旧标记保持不动。 */
    fun markFrom(probe: ProbeResult, today: Long): Mark? {
        if (!probe.ok || today < 0) return null
        val r = probe.learnedRealm ?: return null
        val l = probe.learnedLayer ?: return null
        return Mark(r, l, today)
    }

    /** 标记年龄 (游戏日); 负数/未来标记非法返回 -1。 */
    fun markAgeDays(mark: Mark, today: Long): Long =
        if (today < mark.learnedDay) -1 else today - mark.learnedDay

    /** 两人境界差 (目标-观察者), 供称呼/眼界分层; 不暴露给界面当真实境界。 */
    fun realmGap(observer: Person, target: Person): Int = target.realm - observer.realm

    internal fun approxEq(a: Double, b: Double) = abs(a - b) < 1e-9
}
