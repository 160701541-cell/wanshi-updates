package com.wanshi.game.gate

// 崩溃/bug码门 stage（纯逻辑，未合入主源、未接崩溃捕获/剪贴板/UI）。
// 治整类：闪退无码无法定位、同一崩溃每次新码对不上、bug码带手机号/token等隐私、
// 崩溃后重进不提示或反复弹、复制内容无界爆剪贴板、旧版本崩溃冒充新版、计数溢出。
// 口径：bug码=WS-CRASH-<8位十六进制>，由(异常类+首个自有栈帧+版本code)确定性哈希，
// 同因同版同码、异版异码；行号不入哈希（改行号不换码）；隐私字段整类剔除不靠逐个堵。
object CrashReportGate {
    const val MAX_COPY_CHARS = 2000
    const val MAX_COUNT = 9999

    data class Crash(
        val exceptionClass: String,
        val topOwnFrame: String,      // 如 com.wanshi.Village3DScene.render
        val line: Int,                 // 只展示，不入哈希
        val versionCode: Int,
        val versionName: String,
        val message: String = "",
    )

    // FNV-1a 32位，确定性、无随机、无时间参与
    fun bugCode(c: Crash): String {
        val key = "${c.exceptionClass}|${c.topOwnFrame}|${c.versionCode}"
        var h = 0x811c9dc5.toInt()
        for (b in key.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toInt() and 0xFF)
            h *= 0x01000193
        }
        return "WS-CRASH-%08X".format(h)
    }

    // 隐私整类剔除：11位手机号、长数字串(>=8)、token/key/password/secret 键值、邮箱
    fun redact(s: String): String {
        var r = s
        r = r.replace(Regex("(?i)(token|key|password|secret|passwd|auth)\\s*[:=]\\s*\\S+"), "$1=***")
        r = r.replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "***@***")
        r = r.replace(Regex("\\d{8,}"), "***")
        return r
    }

    // 一键复制载荷：具名、限长、已脱敏；超长截断并标注，不静默丢尾
    fun copyPayload(c: Crash, count: Int): String {
        val n = count.coerceIn(1, MAX_COUNT)
        val body = buildString {
            appendLine("万世bug码 ${bugCode(c)}")
            appendLine("版本 v${c.versionName}/code${c.versionCode} 次数 $n")
            appendLine("异常 ${c.exceptionClass} @ ${c.topOwnFrame}:${c.line.coerceAtLeast(0)}")
            if (c.message.isNotBlank()) appendLine("信息 ${redact(c.message)}")
        }.trimEnd()
        return if (body.length <= MAX_COPY_CHARS) body
        else body.take(MAX_COPY_CHARS - 8) + "\n[已截断]"
    }

    // 崩溃后重进：仅当有未展示的崩溃且版本与当前一致才首屏展示一次；
    // 旧版本崩溃只归档不弹（新版已修的不能吓玩家），展示后即清标记防反复弹。
    class PendingStore {
        private var pending: Crash? = null
        private var shown = false
        var archivedOldVersion = 0; private set
        var totalCount = 0; private set

        fun record(c: Crash) {
            pending = c; shown = false
            if (totalCount < MAX_COUNT) totalCount++   // 饱和不溢出回绕
        }

        /** 返回应首屏展示的崩溃；无/已展示/旧版返回 null。调用即消费。 */
        fun consumeForFirstScreen(currentVersionCode: Int): Crash? {
            val p = pending ?: return null
            if (shown) return null
            shown = true
            if (p.versionCode != currentVersionCode) { archivedOldVersion++; return null }
            return p
        }

        fun hasPending(): Boolean = pending != null && !shown
    }

    // 整批判定：任一闪退未定位（无码/无自有帧）整批打回，不许带病报完成
    fun batchVerdict(crashes: List<Crash>): List<String> {
        val bad = mutableListOf<String>()
        for (c in crashes) {
            if (c.exceptionClass.isBlank()) bad += "闪退无异常类未定位"
            if (c.topOwnFrame.isBlank()) bad += "${c.exceptionClass} 无自有栈帧未定位"
            if (c.versionCode <= 0) bad += "${c.exceptionClass} 版本code非法${c.versionCode}"
        }
        return bad
    }
}
