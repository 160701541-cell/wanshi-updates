package com.wanshi.game.gate

// 热更新门（stage 纯逻辑，未合入主源）：自动检测→后台下载→校验→弹窗→覆盖安装，顺序与拒绝具名。
// 铁律：APK 先上传读回、manifest 最后（发布侧）；客户端只认 manifest，校验不过绝不弹窗绝不装。
object HotUpdateGate {
    const val AUTO_CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000   // 自动检测间隔 6h，不靠用户去设置手动点
    const val MAX_APK_BYTES = 2L * 1024 * 1024 * 1024       // 2GB 上限，超限视为清单异常
    const val SPACE_FACTOR = 2L                              // 可用空间须 >= 2×APK（下载+安装暂存）

    data class Manifest(val versionCode: Int, val versionName: String,
                        val sizeBytes: Long, val sha256: String, val signerSha256: String)
    sealed class Decision {
        data class Download(val m: Manifest) : Decision()          // 后台下载，不打扰
        object UpToDate : Decision()
        data class Reject(val reason: String) : Decision()
        data class Defer(val reason: String) : Decision()          // 条件不满足，稍后自动重试
    }

    private val hex64 = Regex("^[0-9a-f]{64}$")

    fun decide(installedCode: Int, installedSigner: String, m: Manifest?,
               freeBytes: Long, metered: Boolean, userAllowedMetered: Boolean,
               checkingAlready: Boolean): Decision {
        if (checkingAlready) return Decision.Defer("已有检测/下载在进行，去重不并发")
        if (m == null) return Decision.Defer("清单拉取失败，保留现版稍后自动重试")
        if (m.versionCode <= 0) return Decision.Reject("清单 versionCode 非法:${m.versionCode}")
        if (m.versionName.isBlank()) return Decision.Reject("清单 versionName 为空")
        if (m.sizeBytes <= 0) return Decision.Reject("清单 size 非法:${m.sizeBytes}")
        if (m.sizeBytes > MAX_APK_BYTES) return Decision.Reject("清单 size 超 2GB 上限，疑清单损坏")
        if (!hex64.matches(m.sha256)) return Decision.Reject("清单 sha256 格式非法")
        if (!hex64.matches(m.signerSha256)) return Decision.Reject("清单签名指纹格式非法")
        if (m.versionCode < installedCode) return Decision.Reject("清单版本低于已装(${m.versionCode}<$installedCode)，拒绝降级")
        if (m.versionCode == installedCode) return Decision.UpToDate
        // 固定签名：签名不一致装了必失败且要卸载丢档，下载前就拒
        if (m.signerSha256 != installedSigner) return Decision.Reject("签名与已装不一致，拒绝下载（防被迫卸载）")
        if (freeBytes < m.sizeBytes * SPACE_FACTOR) return Decision.Defer("可用空间不足 2 倍包体，清理后自动重试")
        if (metered && !userAllowedMetered) return Decision.Defer("计量网络且未授权，等非计量网络自动下载")
        return Decision.Download(m)
    }

    // 下载完成校验：大小+sha256 全对才许弹窗提醒安装；任一不符删包重下，绝不拿坏包弹窗
    fun verifyDownload(m: Manifest, downloadedBytes: Long, actualSha256: String): String? = when {
        downloadedBytes < m.sizeBytes -> "下载未完成($downloadedBytes/${m.sizeBytes})，断点续传"
        downloadedBytes > m.sizeBytes -> "下载体积超清单，删包重下"
        actualSha256 != m.sha256 -> "sha256 不一致，删包重下绝不安装"
        else -> null // null=校验通过，可弹窗
    }

    // 断点续传偏移：已下字节须在 [0,size) 内；等于 size 走校验；超 size 或负数从头下
    fun resumeOffset(m: Manifest, partialBytes: Long): Long =
        if (partialBytes in 1 until m.sizeBytes) partialBytes else 0L

    // 自动检测到期判定：首次启动(last=0)立即查；时钟回拨(last>now)也查，不被假时间卡死
    fun autoCheckDue(nowMs: Long, lastCheckMs: Long): Boolean =
        lastCheckMs <= 0 || lastCheckMs > nowMs || nowMs - lastCheckMs >= AUTO_CHECK_INTERVAL_MS

    // 发布侧顺序状态机：APK 上传→读回校验→manifest 最后推；跳步/倒序具名拒绝
    enum class PublishStep { APK_UPLOADED, APK_READBACK_OK, MANIFEST_PUSHED }
    fun publishOrderOk(done: List<PublishStep>, next: PublishStep): String? {
        val expect = PublishStep.values().getOrNull(done.size)
            ?: return "发布已完成，重复步骤拒绝"
        if (done != PublishStep.values().take(done.size)) return "已完成步骤乱序，整批重走"
        return if (next == expect) null else "顺序错误：应先 $expect 再 $next（APK 先传读回、manifest 最后）"
    }
}
