package com.wanshi.game.blackboard

/**
 * 修炼动作与地点合理性施工（cultivate-land-1222，隔离 stage，未进包）。
 *
 * 现网缺陷（HEAD 968abce 实查）：
 * 1) BlackboardWiring.placeKind 关键词表漏真实地点：住处/溪边/书斋/南疆药谷/
 *    山中古观/东海渔港 全落 else=STREET → 在自己住处修炼被当大街拒绝；
 *    修仙坊市含「市」误判 MARKET 尚可，但医馆/作坊与大街无区别。
 * 2) 门禁只有 HUD performCultivate 一处；文字指令 WorldEngine「修炼」分支
 *    只做闹市打折/1/3 打断，大街照样入定——同一行为两套真值。
 * 3) performCultivate 传 inCombat=false、crowd=0 硬编码，战斗/人群门禁形同虚设；
 *    且 lastActionMs 在判定前赋值，被拒绝也吃冷却。
 * 4) runAction 先设 playerPerf 再结算：被拒绝/被打断也播打坐；修炼演出目标点
 *    固定 (0.78,0.80)，等于在大街场景里走去角落打坐，与「原位修炼」相悖；
 *    PlayerPerformance.frameAt 修炼与休息同为 CrowdAction.REST，2D 层无区别。
 *
 * 本文件为纯逻辑单一真值：地点分类、场所加成、会话状态机（动作相位）。
 * 落仓方式见 patch.txt：placeKind 改委托本表，WorldEngine 与 HUD 共用 verdict。
 */
object CultivateSite {

    /** Travel.destinations 全部 17 处真实地点的场所分类（精确表优先于关键词）。 */
    private val EXACT: Map<String, PlaceKind> = mapOf(
        "柳溪镇" to PlaceKind.STREET,
        "青河县" to PlaceKind.STREET,
        "临江府" to PlaceKind.STREET,
        "集市" to PlaceKind.MARKET,
        "修仙坊市" to PlaceKind.MARKET,
        "镇外田地" to PlaceKind.FIELD,
        "溪边" to PlaceKind.FOREST,
        "山林" to PlaceKind.FOREST,
        "南疆药谷" to PlaceKind.FOREST,
        "山中古观" to PlaceKind.TEMPLE,
        "静室" to PlaceKind.HOME_ROOM,
        "住处" to PlaceKind.HOME_ROOM,
        "书斋" to PlaceKind.HOME_ROOM,
        "医馆" to PlaceKind.INN_ROOM,
        "作坊" to PlaceKind.WORKSHOP,
        "北境边塞" to PlaceKind.ROAD,
        "东海渔港" to PlaceKind.MARKET
    )

    /**
     * 地点名 -> 场所。精确表命中直接返回；未收录地点走关键词兜底，
     * 顺序：静处类（洞府/宗门/寺观/静室住处）先于嘈杂类，防「山中古观」
     * 被「山」吞成 FOREST、「修仙坊市」被当静处。未知地点默认 STREET
     * （拒绝并给去处，宁可误拒不可大街入定）。
     */
    fun placeKindFor(location: String): PlaceKind {
        EXACT[location.trim()]?.let { return it }
        return when {
            location.contains("洞府") -> PlaceKind.CAVE
            location.contains("宗门") -> PlaceKind.SECT_HALL
            location.contains("道观") || location.contains("古观") ||
                location.contains("寺") || location.contains("庙") -> PlaceKind.TEMPLE
            location.contains("静室") || location.contains("住处") ||
                location.contains("家中") || location.contains("书斋") ||
                location.contains("客栈") -> PlaceKind.HOME_ROOM
            location.contains("山巅") || location.contains("山顶") -> PlaceKind.MOUNTAIN
            location.contains("药谷") || location.contains("溪") ||
                location.contains("山") || location.contains("林") ||
                location.contains("野外") -> PlaceKind.FOREST
            location.contains("集市") || location.contains("市集") ||
                location.contains("坊市") || location.contains("渔港") -> PlaceKind.MARKET
            location.contains("作坊") -> PlaceKind.WORKSHOP
            location.contains("田") || location.contains("村外") -> PlaceKind.FIELD
            location.contains("官道") || location.contains("边塞") ||
                location.contains("路") -> PlaceKind.ROAD
            else -> PlaceKind.STREET
        }
    }

    /**
     * 场所修为加成（与 WorldEngine 旧 site 口径对齐：静室+2、清静+1、
     * 普通0、闹市-1），但由 PlaceKind 单源导出，HUD/引擎/文案不再各写一套。
     * 门禁已拒绝的场所（STREET/MARKET/ROAD）返回 -1 仅供文案/旧存档兼容，
     * 正常路径不会结算到这里。
     */
    fun siteBonus(place: PlaceKind): Int = when (place) {
        PlaceKind.SECT_HALL, PlaceKind.CAVE, PlaceKind.MOUNTAIN -> 2
        PlaceKind.TEMPLE, PlaceKind.FOREST -> 1
        PlaceKind.HOME_ROOM, PlaceKind.INN_ROOM -> 1
        PlaceKind.FIELD, PlaceKind.WORKSHOP -> 0
        PlaceKind.STREET, PlaceKind.MARKET, PlaceKind.ROAD -> -1
    }

    /** 地点级加成：静室灵脉旧口径 +2 保留（同为 HOME_ROOM 的住处/书斋 +1）。 */
    fun siteBonusFor(location: String): Int =
        if (location.trim() == "静室") 2 else siteBonus(placeKindFor(location))

    /** HUD 与文字指令共用的唯一判定入口。 */
    fun verdictFor(location: String, speedMs: Float, inCombat: Boolean,
                   crowdWithin8m: Int, stamina: Int): CultivateVerdict =
        CultivationGate.judge(placeKindFor(location), speedMs, inCombat, crowdWithin8m, stamina)

    /** 被拒绝不吃冷却：只有真正入定才记 lastActionMs。 */
    fun shouldConsumeCooldown(verdict: CultivateVerdict): Boolean = verdict.allowed

    /** 修炼原位进行：演出目标点=当前位置，不走去固定角落。 */
    fun perfTarget(fromX: Float, fromY: Float): Pair<Float, Float> = fromX to fromY
}

/**
 * 打坐会话状态机（动作层单一真值）：入定 3s（坐下过渡）→引气循环
 * （吸4s/屏2s/呼4s）→收功 1.5s。渲染层只读 [poseAction] 播 GaitPose：
 * SETTLING/BREATHING=2 打坐，CLOSING=7 坐姿起身过渡，DONE/INTERRUPTED=8 站立。
 * 移动（>0.05m/s，与门禁同阈值）/战斗/受击打断，已得修为保留不清零。
 * 非有限 dt 不推进、不产 NaN（边界矩阵）。
 */
class CultivateSession(val verdict: CultivateVerdict) {
    enum class Phase { SETTLING, BREATHING, CLOSING, DONE, INTERRUPTED }

    var phase: Phase = if (verdict.allowed) Phase.SETTLING else Phase.INTERRUPTED
        private set
    var phaseElapsedS: Float = 0f; private set
    var qiGained: Float = 0f; private set

    companion object {
        const val SETTLE_SEC = 3f
        const val CLOSE_SEC = 1.5f
        const val MOVE_INTERRUPT_MS = 0.05f
        const val POSE_CULTIVATE = 2   // GaitPose.ACTION_CULTIVATE
        const val POSE_SIT = 7         // GaitPose.ACTION_SIT
        const val POSE_STAND = 8       // GaitPose.ACTION_STAND
    }

    /** 当前应播姿态 id；被拒绝的会话恒站立，绝不播打坐。 */
    val poseAction: Int get() = when (phase) {
        Phase.SETTLING, Phase.BREATHING -> POSE_CULTIVATE
        Phase.CLOSING -> POSE_SIT
        Phase.DONE, Phase.INTERRUPTED -> POSE_STAND
    }

    /** 呼吸相位 0..1：胸腔起伏/引气粒子/光晕同源驱动。 */
    val breath01: Float get() {
        if (phase != Phase.BREATHING) return 0f
        val t = phaseElapsedS % 10f
        return when { t < 4f -> t / 4f; t < 6f -> 1f; else -> 1f - (t - 6f) / 4f }
    }

    fun tick(dtSec: Float, speedMs: Float = 0f, inCombat: Boolean = false) {
        if (!dtSec.isFinite() || dtSec <= 0f) return
        if (phase == Phase.SETTLING || phase == Phase.BREATHING) {
            if (inCombat || (speedMs.isFinite() && speedMs > MOVE_INTERRUPT_MS)) {
                phase = Phase.INTERRUPTED; return
            }
        }
        phaseElapsedS += dtSec
        when (phase) {
            Phase.SETTLING ->
                if (phaseElapsedS >= SETTLE_SEC - 1e-6f) { phase = Phase.BREATHING; phaseElapsedS = 0f }
            Phase.BREATHING -> qiGained += verdict.qiRatePerMin / 60f * dtSec
            Phase.CLOSING ->
                if (phaseElapsedS >= CLOSE_SEC - 1e-6f) phase = Phase.DONE
            else -> {}
        }
    }

    /** 主动收功：引气/入定中转收功过渡，不瞬跳站立。 */
    fun close() {
        if (phase == Phase.BREATHING || phase == Phase.SETTLING) {
            phase = Phase.CLOSING; phaseElapsedS = 0f
        }
    }

    /** 受击/被推搡打断：修为保留。 */
    fun interrupt() {
        if (phase == Phase.SETTLING || phase == Phase.BREATHING) phase = Phase.INTERRUPTED
    }
}
