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

    /**
     * 存档三态（load 回退与轮转共用 isIntactSave 同一判据，不再各说各话）：
     * ABSENT=无 saveInitialized（空档/已清档/主档文件丢失，三者不可区分）；
     * INTACT=isIntactSave 为真（含旧档无 checksum 但核心可读、仅 clamped）；
     * CORRUPT=有存档标记但不完整（checksum 不符/旧档 unreadable/未知
     * schema/截断缺核心键）。旧 load 只认 checksum 警告触发回退：旧档
     * unreadable、截断档、未知 schema（无 checksum）主坏备好也不回退，
     * 玩家被钳制/默认继续且截断档连 warning 都没有、WS-SAVE 都不弹。
     */
    enum class Integrity { ABSENT, INTACT, CORRUPT }

    fun integrity(save: Map<String, String?>): Integrity = when {
        save["saveInitialized"] == null -> Integrity.ABSENT
        isIntactSave(save) -> Integrity.INTACT
        else -> Integrity.CORRUPT
    }

    /**
     * 是否回退备份槽：主档 CORRUPT 且备份 INTACT 才回退。ABSENT 主档
     * 绝不回退——旧版清档只清主档、备份留存，回退会复活已清存档；
     * 主档文件真丢失与已清档不可区分，宁可新开局不复活（登记取舍）。
     * 备份也须 INTACT：旧口径只查备份无 checksum 警告，截断备份/
     * 旧档 unreadable 备份会被接受、拿坏备份换坏主档。双坏不回退：
     * 主档钳制继续+弹码不崩，单备份槽无第三份可救（登记残余）。
     */
    fun shouldFallbackToBackup(
        primary: Map<String, String?>, backup: Map<String, String?>
    ): Boolean =
        integrity(primary) == Integrity.CORRUPT && isIntactSave(backup)

    /** 备份槽同步 commit 失败的合成警告（save() 上报 WS-SAVE 用）。 */
    const val BACKUP_COMMIT_FAILED_WARNING =
        "backup commit failed; primary save continued without a fresh backup"

    /**
     * load 上报警告：CORRUPT 主档若 decode 没产出可上报警告（截断档
     * 缺键走默认、warnings 为空），合成一条保证回退/钳制都有 WS-SAVE
     * 码可复制，不静默。已有可上报警告时原样返回；ABSENT/INTACT
     * 不合成（空档新开局、旧档缺键、仅 clamped 不新增弹窗）。
     */
    fun loadReportWarnings(
        primary: Map<String, String?>,
        warnings: List<String>, usedBackup: Boolean
    ): List<String> {
        if (integrity(primary) != Integrity.CORRUPT) return warnings
        if (reportableSaveWarnings(warnings).isNotEmpty()) return warnings
        return warnings + if (usedBackup)
            "primary save corrupt; truncated or missing core fields, fell back to backup slot"
        else
            "primary save corrupt; truncated or missing core fields, no intact backup"
    }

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
                w.contains("clamped") || w.contains("unknown schema") ||
            w.contains("primary save corrupt") || w.contains("backup commit failed")
        }

    /** WS-SAVE 指纹（纯函数）：同类损坏同码，数值抹掉防每次钳值不同换码。 */
    fun saveIssueFingerprint(
        warnings: List<String>, sourceVersion: Int, usedBackup: Boolean
    ): String = reportableSaveWarnings(warnings)
        .map { it.replace(Regex("\\d+"), "#") }
        .sorted().joinToString(";") +
        "|src=" + sourceVersion + "|backup=" + usedBackup
}
