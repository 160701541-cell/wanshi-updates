package com.wanshi.game.gate

import java.security.MessageDigest

// 存档完整性门: 原子写计划/校验和/版本迁移/备份回退/损坏具名拒绝. 纯逻辑 stage, 未接文件IO/界面.
// 边界: 空档/截断/校验不符/未来版本/旧版迁移/双槽同坏/时钟回拨/超大档/连点并发写.
object SaveSlotGate {
    const val CURRENT_VERSION = 3
    const val MIN_MIGRATABLE = 1
    const val MAX_BYTES = 8 * 1024 * 1024 // 8MB 单槽上限, 超限拒绝不截断
    const val HEADER = "WANSHI_SAVE"

    data class Slot(
        val slotId: String, val version: Int, val savedAtSec: Long,
        val payload: ByteArray, val sha256Hex: String, val complete: Boolean = true
    )
    data class Verdict(val ok: Boolean, val reasons: List<String>, val migratedFrom: Int? = null)
    data class LoadPlan(val ok: Boolean, val reasons: List<String>, val useSlotId: String?,
                        val fallbackUsed: Boolean, val migratedFrom: Int?)
    // 原子写步骤: 写临时槽 -> 校验读回 -> 原子替换 -> 旧槽降为备份. 任一步失败旧档保持可用.
    data class WritePlan(val ok: Boolean, val reasons: List<String>, val steps: List<String>)

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun validate(s: Slot, nowSec: Long): Verdict {
        val r = mutableListOf<String>()
        if (s.slotId.isBlank()) r += "槽位ID为空"
        if (!s.complete) r += "写入未完成(截断档)"
        if (s.payload.isEmpty()) r += "载荷为空"
        if (s.payload.size > MAX_BYTES) r += "载荷超限${s.payload.size}>$MAX_BYTES"
        if (s.version > CURRENT_VERSION) r += "未来版本v${s.version}>当前v$CURRENT_VERSION,拒绝降级读取"
        if (s.version < MIN_MIGRATABLE) r += "版本v${s.version}过旧不可迁移"
        if (s.savedAtSec < 0) r += "存档时间为负"
        if (s.savedAtSec > nowSec + 300) r += "存档时间超前(时钟回拨或伪造)"
        if (s.payload.isNotEmpty() && sha256Hex(s.payload) != s.sha256Hex.lowercase()) r += "校验和不符(损坏)"
        val migrated = if (s.version in MIN_MIGRATABLE until CURRENT_VERSION) s.version else null
        return Verdict(r.isEmpty(), r, migrated)
    }

    // 主槽坏自动回退备份槽; 双坏具名拒绝, 绝不静默开新档覆盖.
    fun planLoad(primary: Slot?, backup: Slot?, nowSec: Long): LoadPlan {
        if (primary == null && backup == null)
            return LoadPlan(false, listOf("无存档"), null, false, null)
        if (primary != null) {
            val v = validate(primary, nowSec)
            if (v.ok) return LoadPlan(true, emptyList(), primary.slotId, false, v.migratedFrom)
            if (backup != null) {
                val bv = validate(backup, nowSec)
                if (bv.ok) return LoadPlan(true, listOf("主槽损坏已回退备份: " + v.reasons.joinToString(";")),
                    backup.slotId, true, bv.migratedFrom)
                return LoadPlan(false, listOf("主槽损坏: " + v.reasons.joinToString(";"),
                    "备份槽损坏: " + bv.reasons.joinToString(";")), null, false, null)
            }
            return LoadPlan(false, listOf("主槽损坏且无备份: " + v.reasons.joinToString(";")), null, false, null)
        }
        val bv = validate(backup!!, nowSec)
        return if (bv.ok) LoadPlan(true, listOf("主槽缺失已用备份"), backup.slotId, true, bv.migratedFrom)
               else LoadPlan(false, listOf("备份槽损坏: " + bv.reasons.joinToString(";")), null, false, null)
    }

    // 并发写: 已有写进行中则拒绝第二写(连点/切后台竞态), 不排队覆盖.
    fun planWrite(payload: ByteArray, version: Int, writeInProgress: Boolean, freeBytes: Long): WritePlan {
        val r = mutableListOf<String>()
        if (writeInProgress) r += "已有存档写入进行中,拒绝并发写"
        if (payload.isEmpty()) r += "载荷为空,拒绝覆盖旧档"
        if (payload.size > MAX_BYTES) r += "载荷超限,拒绝写入"
        if (version != CURRENT_VERSION) r += "写入版本须为当前v$CURRENT_VERSION"
        // 临时槽+备份共存需 2 倍空间
        if (freeBytes < payload.size.toLong() * 2) r += "可用空间不足(需2倍载荷保原子写与备份)"
        if (r.isNotEmpty()) return WritePlan(false, r, emptyList())
        return WritePlan(true, emptyList(), listOf(
            "写临时槽tmp", "读回校验sha256", "旧主槽降为备份", "临时槽原子替换为主槽", "记录版本与时间"))
    }
}
