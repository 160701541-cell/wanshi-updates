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

    /**
     * 一份存档是否完整可信（轮转进备份/作为回退目标的共同判据）：
     * - 无 saveInitialized（空档/已清档/截断到只剩外来键）：不可信，
     *   绝不轮转覆盖好备份、绝不作为回退目标复活已清存档。
     * - 有 checksum：相符才可信（快速路径不全量 decode，save() 高频
     *   调用不付全字段解码成本）；不符=损坏/篡改/新版字段，不可信。
     * - 无 checksum（旧档）：核心键 name/age/year 齐全且 decode 无
     *   unreadable/unknown schema 警告才可信；缺可选键走默认仍可信
     *   （旧档缺键兼容不误伤），截断档（只剩 saveInitialized）不可信。
     * 旧 shouldRotateBackup 只查 checksum 警告：截断档/旧档 unreadable/
     * 未知 schema 无 checksum 警告时会把坏档轮转覆盖唯一好备份。
     */
    fun isIntactSave(save: Map<String, String?>): Boolean {
        if (save["saveInitialized"] == null) return false
        SaveCodec.verifyChecksum(save)?.let { return it }
        if (save["name"] == null || save["age"] == null ||
            save["year"] == null) return false
        val result = SaveCodec.decode(save)
        // checksum 警告一并拦：现行 schema 档 checksum 被删/截断时
        // verifyChecksum=null 走到此处，核心键齐也不得当旧档轮转。
        return result.warnings.none {
            it.contains("checksum") || it.contains("unreadable") ||
                it.contains("unknown schema")
        }
    }

    /** 当前主档是否值得轮转进备份槽：主档完整才轮转，坏档不覆盖好备份。 */
    fun shouldRotateBackup(primary: Map<String, String?>): Boolean =
        isIntactSave(primary)

    /** SharedPreferences 可原样复制的值类型（备份轮转全类型，含 StringSet）。 */
    fun copyableValue(value: Any?): Boolean = when (value) {
        is Int, is Long, is Float, is Boolean, is String, is Set<*> -> true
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

    /**
     * 值得生成 WS-SAVE 码的存档警告（纯函数，land-1542/L1-reanchor）。
     * 旧档缺键走安全默认、不产生 warning（SaveCodec.intField 缺键直接回默认），
     * 故不在此列、绝不因缺键弹窗或回退备份；只有键在但值坏
     * （checksum 不符/缺失 / unreadable / 钳制 / 未知 schema 版本）才上报。
     */
    fun reportableSaveWarnings(warnings: List<String>): List<String> =
        warnings.filter { w ->
            w.contains("checksum") || w.contains("unreadable") ||
                w.contains("clamped") || w.contains("unknown schema")
        }

    /** WS-SAVE 指纹（纯函数）：同类损坏同码，数值抹掉防每次钳值不同换码。 */
    fun saveIssueFingerprint(
        warnings: List<String>, sourceVersion: Int, usedBackup: Boolean
    ): String = reportableSaveWarnings(warnings)
        .map { it.replace(Regex("\\d+"), "#") }
        .sorted().joinToString(";") +
        "|src=" + sourceVersion + "|backup=" + usedBackup
}
