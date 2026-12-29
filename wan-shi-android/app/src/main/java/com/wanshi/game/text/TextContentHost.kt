package com.wanshi.game.text

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 内容下发宿主接线层（batch6 分片3/5，纯 Kotlin，无 Android 依赖，
 * JVM 可单测）。batch4 的 [TextContentUpdate] 只做校验/登记，
 * manifest 自动检查一直未接 MainActivity；本文件补宿主侧状态机：
 *
 * 启动自动检查（节流/开关/离线明示/失败用旧包）→ 拉 manifest →
 * 版本比较 → 分片下载（进度）→ [TextContentUpdate.evaluate]
 * 全量校验（sha256/大小/结构/路径白名单）→ Accept 才经
 * [ContentPackStore.commit] 原子切指针 → 明示「重启生效」。
 * 任一步失败整包不用、旧包照常，原因进状态模型不静默。
 *
 * 真实性口径与 batch4 一致：sha256 完整性 + HTTPS 官方通道来源，
 * 不做签名验真（扩展点 content-signing 已登记 PLANNED）。
 *
 * 热更新源地址：batch4 隔离子集里没有 AutoUpdateHost 实现，
 * 既有 APK manifest 的 URL 无从核实，故本文件不编造地址——
 * [HttpContentFetcher] 的 baseUrl 由宿主注入（合并时从
 * AutoUpdateHost 既有常量取同一官方源），未注入时状态机明示
 * [ContentHostState.NotConfigured] 并继续用旧包，绝不猜 URL。
 *
 * 线程：[TextContentHost.check] 是同步阻塞调用，宿主须在 IO
 * 线程跑（MainActivity 钩子片段用 appScope+Dispatchers.IO）。
 * 状态经 listener 回调（在调用线程触发），UI 层自行切主线程
 * 写 Compose state。同一时刻只跑一轮检查，重入直接返回当前态。
 */

// ---------- 状态模型（UI 绑定） ----------

enum class ContentCheckTrigger(val label: String) {
    STARTUP("启动自动检查"),
    MANUAL("手动检查"),
}

/**
 * 宿主状态机对外状态。每个状态带 [label] 中文文案，UI 可直接
 * 展示；[installedVersion] 恒为当前真正生效的内容包版本
 * （0=APK 内置包），失败/离线/节流时不变——「失败用旧包」
 * 在状态层可见，不靠日志猜。
 */
sealed class ContentHostState {
    abstract val installedVersion: Int
    abstract val label: String

    /** 尚未检查（进程刚启动、自动检查未触发或已关闭前）。 */
    data class Idle(override val installedVersion: Int) : ContentHostState() {
        override val label = "内容包 v$installedVersion（尚未检查更新）"
    }

    /** 自动检查开关关（GameSettings.textContentAutoUpdate=false），手动仍可查。 */
    data class Disabled(override val installedVersion: Int) : ContentHostState() {
        override val label = "内容包自动检查已关闭，继续用 v$installedVersion（可在设置里手动检查）"
    }

    /** 官方源地址未注入：不猜 URL、不发请求，旧包照常。 */
    data class NotConfigured(override val installedVersion: Int) : ContentHostState() {
        override val label = "内容更新通道未配置，继续用内容包 v$installedVersion"
    }

    /** 节流期内跳过启动检查；[nextAllowedMs] 为下次允许自动检查时刻。 */
    data class Throttled(
        override val installedVersion: Int,
        val nextAllowedMs: Long,
    ) : ContentHostState() {
        override val label = "刚检查过内容更新，本次跳过，继续用 v$installedVersion"
    }

    data class Checking(
        override val installedVersion: Int,
        val trigger: ContentCheckTrigger,
    ) : ContentHostState() {
        override val label = "正在检查内容更新…"
    }

    /** 离线/超时：明示，不假装已最新，旧包照常，下次启动再查。 */
    data class Offline(
        override val installedVersion: Int,
        val reason: String,
    ) : ContentHostState() {
        override val label = "没连上内容更新通道（$reason），继续用内容包 v$installedVersion"
    }

    data class UpToDate(
        override val installedVersion: Int,
        val checkedAtMs: Long,
    ) : ContentHostState() {
        override val label = "内容包已是最新 v$installedVersion"
    }

    /** 发现新版、下载前一瞬（UI 可弹「有新内容」提示）。 */
    data class UpdateAvailable(
        override val installedVersion: Int,
        val newVersion: Int,
        val totalBytes: Long,
        val notes: String,
    ) : ContentHostState() {
        override val label = "发现新内容包 v$newVersion（${totalBytes / 1024}KB），开始下载…"
    }

    data class Downloading(
        override val installedVersion: Int,
        val newVersion: Int,
        val shardId: String,
        val doneShards: Int,
        val totalShards: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : ContentHostState() {
        /** 0..1 下载进度，UI 进度条直绑。 */
        val fraction: Float =
            if (totalBytes <= 0) 0f
            else (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        override val label =
            "正在下载内容包 v$newVersion：$doneShards/$totalShards 分片" +
                "（${downloadedBytes / 1024}/${totalBytes / 1024}KB）"
    }

    data class Verifying(
        override val installedVersion: Int,
        val newVersion: Int,
    ) : ContentHostState() {
        override val label = "正在校验内容包 v$newVersion（哈希/结构/白名单）…"
    }

    /**
     * 校验全过且指针已切：**重启游戏后生效**，本次运行仍用旧包
     * （[installedVersion] 仍是旧版，[pendingVersion] 为待生效版），
     * 不在运行中途换内容防状态撕裂。
     */
    data class ReadyToApply(
        override val installedVersion: Int,
        val pendingVersion: Int,
        val notes: String,
    ) : ContentHostState() {
        override val label =
            "新内容包 v$pendingVersion 已下载校验完成，重启游戏后生效" +
                "（本次继续用 v$installedVersion）" +
                if (notes.isNotBlank()) "：$notes" else ""
    }

    /** 失败用旧包：[reason] 明示，[retryable] 区分可重试/须先升级程序等。 */
    data class Failed(
        override val installedVersion: Int,
        val reason: String,
        val retryable: Boolean,
    ) : ContentHostState() {
        override val label = "内容更新没成（$reason），继续用内容包 v$installedVersion"
    }
}

// ---------- 拉取接口（注入式） ----------

/** 拉取失败分类：离线单独成类，状态机据此明示而非笼统失败。 */
enum class FetchFailureKind { OFFLINE, HTTP, TOO_LARGE, BAD_URL, IO }

class ContentFetchException(
    val kind: FetchFailureKind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * manifest/分片拉取接口。生产实现 [HttpContentFetcher]；
 * 测试注入 mock。实现须抛 [ContentFetchException] 分类失败，
 * 不许返回半截数据冒充成功。
 */
interface ContentFetcher {
    /** 拉 manifest JSON 文本。 */
    fun fetchManifest(): String

    /** 按 manifest 里的相对路径拉分片字节（路径已过白名单校验）。 */
    fun fetchShard(path: String): ByteArray
}

/**
 * 默认实现：HttpURLConnection 指向既有热更新官方源。
 * [baseUrl] 须为 https 目录地址（与 APK manifest 同源同目录，
 * 合并时从 AutoUpdateHost 既有常量注入，本文件不写死猜测值）；
 * [manifestPath] 为内容 manifest 在该目录下的相对路径，
 * 默认约定 content-manifest.json，发布侧须按此名上传或改注入值。
 * 硬约束：只许 https、连接/读超时、manifest 与分片大小上限
 * 流式截断（超限抛 TOO_LARGE 不整包读进内存）、相对路径
 * 禁 .. 与绝对路径（防 manifest 被篡改后越界拉取）。
 */
class HttpContentFetcher(
    baseUrl: String,
    private val manifestPath: String = DEFAULT_MANIFEST_PATH,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 30_000,
) : ContentFetcher {

    private val base: String = baseUrl.trim().trimEnd('/')

    init {
        require(base.startsWith("https://")) {
            "内容通道只许 https 官方源: $baseUrl"
        }
        require(relativePathOk(manifestPath)) { "manifest 路径非法: $manifestPath" }
    }

    override fun fetchManifest(): String =
        String(fetchBytes(manifestPath, MAX_MANIFEST_BYTES), Charsets.UTF_8)

    override fun fetchShard(path: String): ByteArray {
        if (!relativePathOk(path)) {
            throw ContentFetchException(
                FetchFailureKind.BAD_URL, "分片路径非法，拒绝拉取: $path")
        }
        return fetchBytes(path, TextContentUpdate.MAX_SHARD_BYTES)
    }

    private fun fetchBytes(relativePath: String, maxBytes: Long): ByteArray {
        val url = try {
            URL("$base/$relativePath")
        } catch (e: Exception) {
            throw ContentFetchException(
                FetchFailureKind.BAD_URL, "内容通道地址非法: $base/$relativePath", e)
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                // 不自动跟随跨协议跳转；同 https 跳转由系统处理后复核终址。
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw ContentFetchException(
                    FetchFailureKind.HTTP, "内容通道返回 HTTP $code")
            }
            if (conn.url.protocol != "https") {
                throw ContentFetchException(
                    FetchFailureKind.BAD_URL, "内容通道跳转到了非 https 地址，拒绝")
            }
            conn.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                val out = java.io.ByteArrayOutputStream()
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) {
                        throw ContentFetchException(
                            FetchFailureKind.TOO_LARGE,
                            "内容文件超大小上限 $maxBytes 字节: $relativePath")
                    }
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            }
        } catch (e: ContentFetchException) {
            throw e
        } catch (e: UnknownHostException) {
            throw ContentFetchException(
                FetchFailureKind.OFFLINE, "域名解析失败（多半没网）", e)
        } catch (e: SocketTimeoutException) {
            throw ContentFetchException(
                FetchFailureKind.OFFLINE, "连接超时（网络不通或太慢）", e)
        } catch (e: IOException) {
            // 连接被拒/断网等 IO 失败按离线明示，玩家可重试。
            throw ContentFetchException(
                FetchFailureKind.OFFLINE, "网络IO失败: ${e.message}", e)
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        const val DEFAULT_MANIFEST_PATH = "content-manifest.json"
        const val MAX_MANIFEST_BYTES = 256L * 1024

        fun relativePathOk(path: String): Boolean =
            path.isNotBlank() && !path.startsWith("/") &&
                !path.contains('\\') && !path.contains("://") &&
                path.split("/").none { it.isEmpty() || it == "." || it == ".." }
    }
}

// ---------- 落盘/指针接口（宿主实现，纯接口在此） ----------

/**
 * 已装包指针与提交接口。Android 侧实现（README 钩子片段给出
 * SharedPreferences 版）：指针键用 [TextContentUpdate.POINTER_KEY]/
 * [TextContentUpdate.PREVIOUS_KEY]，分片落 filesDir/content-packs/
 * <version>/，staging 写齐再改名+切指针，任一步失败抛异常且
 * 旧指针不动（失败用旧包）。[lastCheckMs]/[recordCheck] 供节流
 * 跨进程保留。
 */
interface ContentPackStore {
    fun installed(): InstalledPack
    fun lastCheckMs(): Long
    fun recordCheck(atMs: Long)

    /** 原子提交已校验通过的包，返回提交后的已装记录。 */
    fun commit(manifest: ContentManifest, shardBytes: Map<String, ByteArray>): InstalledPack
}

/** 内存实现：单测与无落盘环境用，语义与宿主实现一致。 */
class InMemoryContentPackStore(
    initial: InstalledPack = InstalledPack(),
) : ContentPackStore {
    private var current: InstalledPack = initial
    private var lastCheck: Long = 0L
    var committedBytes: Map<String, ByteArray> = emptyMap()
        private set

    override fun installed(): InstalledPack = current
    override fun lastCheckMs(): Long = lastCheck
    override fun recordCheck(atMs: Long) { lastCheck = atMs }
    override fun commit(
        manifest: ContentManifest,
        shardBytes: Map<String, ByteArray>,
    ): InstalledPack {
        committedBytes = shardBytes
        current = InstalledPack(
            packId = manifest.packId,
            version = manifest.version,
            previousVersion = current.version,
        )
        return current
    }
}

// ---------- 宿主状态机 ----------

class TextContentHost(
    /** null=官方源地址未注入，状态机明示 NotConfigured 不发请求。 */
    private val fetcher: ContentFetcher?,
    private val store: ContentPackStore,
    /** 当前程序 versionCode（manifest minAppVersionCode 比较用）。 */
    private val appVersionCode: Int,
    /** 自动检查开关真源：GameSettings.textContentAutoUpdate。 */
    private val autoUpdateEnabled: () -> Boolean = { true },
    /** MOD 开关真源：GameSettings.textModEnabled（默认关）。 */
    private val modEnabled: () -> Boolean = { false },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    /** 启动自动检查节流间隔；手动检查不受节流。 */
    private val throttleMs: Long = DEFAULT_THROTTLE_MS,
    private val listener: (ContentHostState) -> Unit = {},
) {
    @Volatile
    var state: ContentHostState = ContentHostState.Idle(store.installed().version)
        private set

    private val busy = AtomicBoolean(false)

    private fun emit(next: ContentHostState): ContentHostState {
        state = next
        runCatching { listener(next) } // UI 回调崩不许带崩检查线程
        return next
    }

    /**
     * 跑一轮检查（同步阻塞，宿主放 IO 线程）。全状态机：
     * 开关/未配置/节流短路 → Checking → 离线/HTTP/解析失败明示
     * 用旧包 → 版本比较（不高于已装=UpToDate；需更高程序版本=
     * Failed 明示先更新程序，不白下载）→ 下载前预检（分片数/
     * 路径白名单/总大小）→ UpdateAvailable → 逐分片 Downloading
     * 进度 → Verifying 全量校验 → KeepOld=Failed 用旧包 /
     * Accept=commit 切指针 → ReadyToApply（重启生效）。
     * 节流计时只记「真连上通道并拿到可解析 manifest」的轮次：
     * 离线不记，下次启动立刻可重试，不被节流挡住。
     */
    fun check(trigger: ContentCheckTrigger): ContentHostState {
        val installed = store.installed()
        if (!busy.compareAndSet(false, true)) return state // 重入：不并发双查
        try {
            if (trigger == ContentCheckTrigger.STARTUP && !autoUpdateEnabled()) {
                return emit(ContentHostState.Disabled(installed.version))
            }
            val f = fetcher
                ?: return emit(ContentHostState.NotConfigured(installed.version))
            val now = clockMs()
            if (trigger == ContentCheckTrigger.STARTUP) {
                val last = store.lastCheckMs()
                if (last > 0 && now - last in 0 until throttleMs) {
                    return emit(ContentHostState.Throttled(
                        installed.version, last + throttleMs))
                }
            }
            emit(ContentHostState.Checking(installed.version, trigger))

            val manifestJson = try {
                f.fetchManifest()
            } catch (e: ContentFetchException) {
                return emit(fetchFailureState(installed.version, e))
            } catch (e: Exception) {
                return emit(ContentHostState.Failed(
                    installed.version, "拉取内容清单异常: ${e.message}", retryable = true))
            }
            val manifest = try {
                TextContentUpdate.parseManifest(manifestJson)
            } catch (e: IllegalArgumentException) {
                store.recordCheck(now)
                return emit(ContentHostState.Failed(
                    installed.version, "内容清单不可用: ${e.message}", retryable = false))
            }
            store.recordCheck(now)

            // 版本比较：不降级不重装；需更高程序版本先明示不下载。
            if (manifest.version <= installed.version) {
                return emit(ContentHostState.UpToDate(installed.version, now))
            }
            if (manifest.minAppVersionCode > appVersionCode) {
                return emit(ContentHostState.Failed(
                    installed.version,
                    "新内容包 v${manifest.version} 需程序 versionCode≥" +
                        "${manifest.minAppVersionCode}，当前 $appVersionCode，先更新程序",
                    retryable = false))
            }
            // 下载前预检：结构性问题不浪费流量（全量校验仍在下载后）。
            precheck(manifest)?.let { reason ->
                return emit(ContentHostState.Failed(
                    installed.version, reason, retryable = false))
            }

            val totalBytes = manifest.shards.sumOf { it.bytes }
            emit(ContentHostState.UpdateAvailable(
                installed.version, manifest.version, totalBytes, manifest.notes))

            val shardBytes = LinkedHashMap<String, ByteArray>()
            var downloaded = 0L
            for ((index, shard) in manifest.shards.withIndex()) {
                val bytes = try {
                    f.fetchShard(shard.path)
                } catch (e: ContentFetchException) {
                    // 下载中途断：整包不用、旧包照常，不半包生效。
                    return emit(fetchFailureState(installed.version, e))
                } catch (e: Exception) {
                    return emit(ContentHostState.Failed(
                        installed.version,
                        "分片 ${shard.id} 下载异常: ${e.message}", retryable = true))
                }
                shardBytes[shard.id] = bytes
                downloaded += bytes.size
                emit(ContentHostState.Downloading(
                    installedVersion = installed.version,
                    newVersion = manifest.version,
                    shardId = shard.id,
                    doneShards = index + 1,
                    totalShards = manifest.shards.size,
                    downloadedBytes = downloaded,
                    totalBytes = totalBytes,
                ))
            }

            emit(ContentHostState.Verifying(installed.version, manifest.version))
            return when (val decision = TextContentUpdate.evaluate(
                manifest, shardBytes, installed, appVersionCode)) {
                is UpdateDecision.KeepOld -> emit(ContentHostState.Failed(
                    installed.version, decision.reason, retryable = false))
                is UpdateDecision.Accept -> {
                    try {
                        store.commit(manifest, shardBytes)
                    } catch (e: Exception) {
                        return emit(ContentHostState.Failed(
                            installed.version,
                            "内容包落盘失败: ${e.message}", retryable = true))
                    }
                    emit(ContentHostState.ReadyToApply(
                        installedVersion = installed.version,
                        pendingVersion = manifest.version,
                        notes = manifest.notes))
                }
            }
        } finally {
            busy.set(false)
        }
    }

    private fun fetchFailureState(
        installedVersion: Int,
        e: ContentFetchException,
    ): ContentHostState = when (e.kind) {
        FetchFailureKind.OFFLINE ->
            ContentHostState.Offline(installedVersion, e.message ?: "离线")
        FetchFailureKind.TOO_LARGE, FetchFailureKind.BAD_URL ->
            ContentHostState.Failed(
                installedVersion, e.message ?: "内容通道异常", retryable = false)
        FetchFailureKind.HTTP, FetchFailureKind.IO ->
            ContentHostState.Failed(
                installedVersion, e.message ?: "内容通道异常", retryable = true)
    }

    /** 下载前结构预检，返回拒绝原因（null=可下载）。 */
    private fun precheck(manifest: ContentManifest): String? {
        if (manifest.shards.isEmpty()) return "内容包无分片"
        if (manifest.shards.size > TextContentUpdate.MAX_SHARDS) {
            return "分片数 ${manifest.shards.size} 超上限 ${TextContentUpdate.MAX_SHARDS}"
        }
        var total = 0L
        for (shard in manifest.shards) {
            TextContentUpdate.validateShardPath(shard.kind, shard.path)
                ?.let { return it }
            if (shard.bytes <= 0 || shard.bytes > TextContentUpdate.MAX_SHARD_BYTES) {
                return "分片 ${shard.id} 大小 ${shard.bytes} 超限"
            }
            total += shard.bytes
            if (total > TextContentUpdate.MAX_TOTAL_BYTES) {
                return "内容包总大小超上限 ${TextContentUpdate.MAX_TOTAL_BYTES}"
            }
        }
        return null
    }

    /**
     * MOD 白名单校验入口：开关关（默认）直接拒绝明示；开关开
     * 走 [TextContentUpdate.validateMod] 全量白名单（只收三类
     * JSON 数据、路径锁 mods/<id>/、权限白名单、mod: 前缀、
     * 不顶替官方分片、sha256 必备）。纯校验不加载不执行，
     * 加载投放仍由宿主在校验通过后另行接线（未接项见 README）。
     */
    fun validateModPack(
        mod: TextContentUpdate.ModManifest,
        shardBytes: Map<String, ByteArray>,
        officialShardIds: Set<String> = emptySet(),
    ): TextContentUpdate.ModVerdict {
        if (!modEnabled()) {
            return TextContentUpdate.ModVerdict(
                accepted = false,
                reasons = listOf("MOD 未开启（设置 textModEnabled 默认关），不校验不加载"))
        }
        return TextContentUpdate.validateMod(mod, shardBytes, officialShardIds)
    }

    companion object {
        /** 启动自动检查节流：6 小时内不重复查（手动不受限）。 */
        const val DEFAULT_THROTTLE_MS = 6L * 60 * 60 * 1000

        /** 版本比较：>0 有新版，=0 同版，<0 通道版本更旧（不降级）。 */
        fun compareVersions(remote: Int, installed: Int): Int =
            remote.compareTo(installed)
    }
}
