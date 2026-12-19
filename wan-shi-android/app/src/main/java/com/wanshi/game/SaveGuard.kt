package com.wanshi.game

/**
 * 存档轮回守卫（施工线16）：纯 Kotlin，可 JVM 单测。
 *
 * 修三处真缺陷（锚点 main 968abce）：
 * 1. MainActivity.save() 无条件把当前主档轮转进备份槽：主档已损坏时
 *    会覆盖掉唯一的好备份，checksum 回退形同虚设。
 *    -> [shouldRotateBackup]：仅当前主档 checksum 有效才轮转。
 * 2. 备份轮转只复制 Int/String，Float/Boolean/Long（如 hudButtonScale）
 *    静默丢失，回退后设置漂移。-> [copyableValue] 全类型放行，
 *    MainActivity 按类型 putXxx（见 patch.txt）。
 * 3. Lifespan.applyReincarnation 无幂等守卫：死亡弹窗狂点/重入会重复
 *    结算继承点与纪事。-> [reincarnationSettleKey] 以
 *    (lifeNumber, deathSummary 哈希) 为结算键，fresh 已带同键则跳过。
 *
 * 组装注（B1）：stage 原稿 settleMarker 为空串、alreadySettled 为
 * contains("")（journal 非空即恒真，首结算会被误拦），系标记文本丢失；
 * 此处按原意补回带键标记，其余逻辑与 stage 一致。
 */
object SaveGuard {

    /** 当前主档是否值得轮转进备份槽：无存档或 checksum 坏都不轮转。 */
    fun shouldRotateBackup(primary: Map<String, String?>): Boolean {
        if (primary["saveInitialized"] == null) return false
        val result = SaveCodec.decode(primary)
        return result.warnings.none { it.contains("checksum") }
    }

    /** SharedPreferences 可原样复制的值类型（备份轮转全类型）。 */
    fun copyableValue(value: Any?): Boolean = when (value) {
        is Int, is Long, is Float, is Boolean, is String -> true
        else -> false
    }

    /** 轮回结算幂等键：同一世同一次死亡只结算一次。 */
    fun reincarnationSettleKey(previous: GameState): String =
        "life" + previous.lifeNumber + ":" +
            previous.deathSummary.hashCode().toString(16) + ":" +
            previous.age + ":" + previous.year

    /** fresh 是否已结算过这一世（journal 标记即证据，重启后仍在）。 */
    fun alreadySettled(fresh: GameState, previous: GameState): Boolean =
        fresh.journal.any { it.contains(settleMarker(previous)) }

    fun settleMarker(previous: GameState): String =
        "[轮回结算:" + reincarnationSettleKey(previous) + "] "
}
