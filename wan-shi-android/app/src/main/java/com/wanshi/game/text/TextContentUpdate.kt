package com.wanshi.game.text

import java.security.MessageDigest

/**
 * 热更新内容下发接口 + MOD 白名单校验 + 扩展点全登记（batch4 D路，
 * 纯 Kotlin，无 Android 依赖，JVM 可单测）。
 *
 * 与 APK 热更新（manifest.json 通道，既有）的分工：APK 通道换程序，
 * 本通道只换数据内容——ink 故事 JSON 分片、事件模板、台词种子。
 * 内容包永远是数据：不含代码、不执行脚本，校验不过整包拒绝、
 * 继续用旧包（[TextContentUpdate.evaluate] 返回 KeepOld），
 * 绝不半包生效。宿主下载/落盘/指针切换不在本文件（无 Android
 * 依赖），接口契约：
 * 1) 宿主拉 manifest.json（HTTPS 官方通道）→ [parseManifest]；
 * 2) 按分片表下载到 staging 目录（文件名用 shard.path）；
 * 3) 把分片字节喂 [evaluate]：Accept 才把 staging 原子改名为
 *    packs/<version>/ 并改指针（SharedPreferences 键
 *    [POINTER_KEY]，同时记 [PREVIOUS_KEY] 供回滚）；KeepOld 则
 *    删 staging、旧包照常，原因明示给玩家/日志，不静默。
 * 4) 启动读指针加载内容包；指针指向的包校验再失败（文件被清/
 *    损坏）→ 回退上一版，再失败回退 APK 内置包（version 0）。
 * 真实性说明：本层做完整性校验（SHA-256+大小+结构），不做签名
 * 验真——来源真实性靠 HTTPS 官方通道，与 APK manifest 同口径；
 * 若日后要防通道劫持，需加签名公钥验签（扩展点登记表已列）。
 *
 * MOD：玩家自备数据包，默认关（GameSettings.textModEnabled）。
 * [validateMod] 白名单：只收 ink/事件/台词三类 JSON 数据分片，
 * 路径锁 mods/<modId>/、禁可执行扩展名、禁覆盖官方分片 id、
 * 权限声明只认三项、体积上限严于官方包。MOD 内容与官方模板
 * 同注册表投放时 id 强制 mod: 前缀，冲突不顶替官方。
 */

// ---------- 最小严格 JSON 解析（manifest / ink 分片结构校验用） ----------

/** JSON 值：Map<String,Any?> / List<Any?> / String / Long / Double / Boolean / null。 */
object MiniJson {
    class ParseException(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value(0)
        p.ws()
        if (!p.atEnd()) throw ParseException("trailing content at ${p.pos}")
        return v
    }

    private class Parser(val s: String) {
        var pos = 0
        fun atEnd() = pos >= s.length
        fun ws() { while (pos < s.length && s[pos] in " \t\n\r") pos++ }
        private fun fail(msg: String): Nothing = throw ParseException("$msg at $pos")

        fun value(depth: Int): Any? {
            if (depth > 64) fail("nesting too deep")
            ws()
            if (atEnd()) fail("unexpected end")
            return when (s[pos]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> num()
            }
        }

        private fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, pos)) fail("bad literal")
            pos += word.length
            return v
        }

        private fun obj(depth: Int): Map<String, Any?> {
            pos++ // {
            val out = linkedMapOf<String, Any?>()
            ws()
            if (!atEnd() && s[pos] == '}') { pos++; return out }
            while (true) {
                ws()
                if (atEnd() || s[pos] != '"') fail("object key must be string")
                val key = str()
                ws()
                if (atEnd() || s[pos] != ':') fail("expected ':'")
                pos++
                out[key] = value(depth + 1)
                ws()
                if (atEnd()) fail("unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return out }
                    else -> fail("expected ',' or '}'")
                }
            }
        }

        private fun arr(depth: Int): List<Any?> {
            pos++ // [
            val out = mutableListOf<Any?>()
            ws()
            if (!atEnd() && s[pos] == ']') { pos++; return out }
            while (true) {
                out += value(depth + 1)
                ws()
                if (atEnd()) fail("unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return out }
                    else -> fail("expected ',' or ']'")
                }
            }
        }

        private fun str(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) fail("unterminated string")
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) fail("unterminated escape")
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) fail("bad \\u escape")
                                val hex = s.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16) ?: fail("bad \\u escape")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> fail("bad escape \\$e")
                        }
                    }
                    else -> {
                        if (c.code < 0x20) fail("control char in string")
                        sb.append(c)
                    }
                }
            }
        }

        private fun num(): Any {
            val start = pos
            if (!atEnd() && s[pos] == '-') pos++
            while (!atEnd() && s[pos].isDigit()) pos++
            var isDouble = false
            if (!atEnd() && s[pos] == '.') {
                isDouble = true; pos++
                while (!atEnd() && s[pos].isDigit()) pos++
            }
            if (!atEnd() && (s[pos] == 'e' || s[pos] == 'E')) {
                isDouble = true; pos++
                if (!atEnd() && (s[pos] == '+' || s[pos] == '-')) pos++
                while (!atEnd() && s[pos].isDigit()) pos++
            }
            val text = s.substring(start, pos)
            if (text.isEmpty() || text == "-") fail("bad number")
            return if (isDouble) text.toDoubleOrNull() ?: fail("bad number")
            else text.toLongOrNull() ?: text.toDoubleOrNull() ?: fail("bad number")
        }
    }
}

// ---------- 内容包 manifest ----------

enum class ShardKind(val label: String, val pathPrefix: String) {
    INK_JSON("ink故事", "ink/"),
    EVENT_TEMPLATES("事件模板", "events/"),
    SEED_LINES("台词种子", "lines/"),
}

data class ContentShard(
    val id: String,
    val kind: ShardKind,
    /** 包内相对路径，如 ink/liuxi_main.json；白名单校验见 validateShardPath。 */
    val path: String,
    val sha256: String,
    val bytes: Long,
)

data class ContentManifest(
    val packId: String,
    /** 内容包版本，单调递增；0=APK 内置包（不下发）。 */
    val version: Int,
    /** 需要的最低 APK versionCode；高于当前程序则整包拒绝。 */
    val minAppVersionCode: Int,
    val shards: List<ContentShard>,
    val notes: String = "",
)

/** 已安装内容包记录（宿主指针文件内容）。 */
data class InstalledPack(
    val packId: String = "builtin",
    val version: Int = 0,
    val previousVersion: Int = 0,
)

sealed class UpdateDecision {
    /** 校验全过：宿主原子切换指针到 [manifest]，旧版记 previous 供回滚。 */
    data class Accept(val manifest: ContentManifest, val totalBytes: Long) : UpdateDecision()
    /** 任一校验失败：整包拒绝、继续用旧包，[reason] 明示不静默。 */
    data class KeepOld(val reason: String) : UpdateDecision()
}

object TextContentUpdate {
    const val POINTER_KEY = "textContentPackVersion"
    const val PREVIOUS_KEY = "textContentPackPreviousVersion"
    const val MAX_SHARDS = 64
    const val MAX_TOTAL_BYTES = 20L * 1024 * 1024
    const val MAX_SHARD_BYTES = 8L * 1024 * 1024
    const val MOD_MAX_TOTAL_BYTES = 5L * 1024 * 1024
    const val MOD_MAX_SHARDS = 16

    private val ID_REGEX = Regex("[a-z0-9][a-z0-9_-]{2,31}")
    private val SHA256_REGEX = Regex("[0-9a-f]{64}")
    private val EXECUTABLE_EXT = setOf(
        "dex", "so", "jar", "class", "apk", "js", "lua", "py", "sh",
        "exe", "dll", "wasm", "kt", "java",
    )
    /** MOD 可声明的权限白名单（与分片种类一一对应）。 */
    val MOD_ALLOWED_PERMISSIONS = setOf("text.ink", "text.events", "text.lines")

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /**
     * 分片路径白名单：相对路径、落在种类目录下、.json 结尾、
     * 无 .. / 绝对路径 / 反斜杠 / 空段。返回拒绝原因，null=通过。
     */
    fun validateShardPath(kind: ShardKind, path: String, modId: String? = null): String? {
        if (path.isBlank()) return "分片路径为空"
        if (path.startsWith("/") || path.contains('\\') || path.contains(":")) {
            return "分片路径非法（绝对路径/反斜杠/盘符）: $path"
        }
        val segments = path.split("/")
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
            return "分片路径含空段或 .. : $path"
        }
        val ext = path.substringAfterLast('.', "").lowercase()
        if (ext in EXECUTABLE_EXT) return "分片是可执行文件类型 .$ext，内容包只收数据: $path"
        if (ext != "json") return "分片只收 .json 数据: $path"
        val expectedPrefix = if (modId == null) kind.pathPrefix
            else "mods/$modId/${kind.pathPrefix}"
        if (!path.startsWith(expectedPrefix)) {
            return "分片路径须在 $expectedPrefix 下: $path"
        }
        return null
    }

    /** 解析 manifest JSON；结构不对抛 IllegalArgumentException 带原因。 */
    fun parseManifest(json: String): ContentManifest {
        val root = try {
            MiniJson.parse(json)
        } catch (e: MiniJson.ParseException) {
            throw IllegalArgumentException("manifest JSON 不可解析: ${e.message}")
        }
        val obj = root as? Map<*, *>
            ?: throw IllegalArgumentException("manifest 根须为对象")
        fun reqString(key: String): String =
            (obj[key] as? String)?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("manifest 缺字符串字段 $key")
        fun reqInt(key: String): Int = when (val v = obj[key]) {
            is Long -> v.toInt()
            is Double -> if (v == v.toInt().toDouble()) v.toInt()
                else throw IllegalArgumentException("manifest 字段 $key 须为整数")
            else -> throw IllegalArgumentException("manifest 缺整数字段 $key")
        }
        val shardList = obj["shards"] as? List<*>
            ?: throw IllegalArgumentException("manifest 缺 shards 数组")
        val shards = shardList.mapIndexed { i, item ->
            val so = item as? Map<*, *>
                ?: throw IllegalArgumentException("shards[$i] 须为对象")
            fun s(key: String): String = (so[key] as? String)
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("shards[$i] 缺字符串字段 $key")
            val kindName = s("kind")
            val kind = ShardKind.values().firstOrNull { it.name == kindName }
                ?: throw IllegalArgumentException("shards[$i] 未知 kind: $kindName")
            val bytes = when (val v = so["bytes"]) {
                is Long -> v
                is Double -> v.toLong()
                else -> throw IllegalArgumentException("shards[$i] 缺 bytes")
            }
            ContentShard(s("id"), kind, s("path"), s("sha256").lowercase(), bytes)
        }
        return ContentManifest(
            packId = reqString("packId"),
            version = reqInt("version"),
            minAppVersionCode = reqInt("minAppVersionCode"),
            shards = shards,
            notes = obj["notes"] as? String ?: "",
        )
    }

    /**
     * ink 编译 JSON 结构校验：根对象须含 inkVersion 与 root
     * （inklecate 产物形态）。只验结构不执行，运行时由 ink 引擎加载。
     */
    fun validateInkShard(bytes: ByteArray): String? {
        val text = try {
            String(bytes, Charsets.UTF_8)
        } catch (e: Exception) {
            return "ink 分片非 UTF-8"
        }
        val root = try {
            MiniJson.parse(text)
        } catch (e: MiniJson.ParseException) {
            return "ink 分片 JSON 不可解析: ${e.message}"
        }
        val obj = root as? Map<*, *> ?: return "ink 分片根须为对象"
        if (obj["inkVersion"] == null) return "ink 分片缺 inkVersion（非 ink 编译产物？）"
        if (obj["root"] == null) return "ink 分片缺 root（非 ink 编译产物？）"
        return null
    }

    /**
     * 下发决策：manifest + 已下载分片字节 + 已装包 + 当前程序版本。
     * 任一不过 → KeepOld（失败用旧包）；全过 → Accept。
     * 分片字节以 shard.id 为键由宿主喂入。
     */
    fun evaluate(
        manifest: ContentManifest,
        shardBytes: Map<String, ByteArray>,
        installed: InstalledPack,
        appVersionCode: Int,
    ): UpdateDecision {
        fun keep(reason: String) = UpdateDecision.KeepOld(reason)
        if (!ID_REGEX.matches(manifest.packId)) {
            return keep("内容包 id 非法: ${manifest.packId}")
        }
        if (manifest.version <= 0) return keep("内容包版本须 >0（0 为内置包）")
        if (manifest.version <= installed.version) {
            return keep("内容包 v${manifest.version} 不高于已装 v${installed.version}，不降级不重装")
        }
        if (manifest.minAppVersionCode > appVersionCode) {
            return keep("内容包需程序 versionCode≥${manifest.minAppVersionCode}，当前 $appVersionCode，先更新程序")
        }
        if (manifest.shards.isEmpty()) return keep("内容包无分片")
        if (manifest.shards.size > MAX_SHARDS) {
            return keep("分片数 ${manifest.shards.size} 超上限 $MAX_SHARDS")
        }
        val ids = manifest.shards.map { it.id }
        if (ids.toSet().size != ids.size) return keep("分片 id 重复")
        val paths = manifest.shards.map { it.path }
        if (paths.toSet().size != paths.size) return keep("分片路径重复")
        var total = 0L
        for (shard in manifest.shards) {
            if (!ID_REGEX.matches(shard.id)) return keep("分片 id 非法: ${shard.id}")
            validateShardPath(shard.kind, shard.path)?.let { return keep(it) }
            if (!SHA256_REGEX.matches(shard.sha256)) {
                return keep("分片 ${shard.id} sha256 格式非法")
            }
            if (shard.bytes <= 0 || shard.bytes > MAX_SHARD_BYTES) {
                return keep("分片 ${shard.id} 大小 ${shard.bytes} 超限（0<$MAX_SHARD_BYTES）")
            }
            total += shard.bytes
            if (total > MAX_TOTAL_BYTES) {
                return keep("内容包总大小超上限 $MAX_TOTAL_BYTES")
            }
            val bytes = shardBytes[shard.id]
                ?: return keep("分片 ${shard.id} 未下载齐，整包不用")
            if (bytes.size.toLong() != shard.bytes) {
                return keep("分片 ${shard.id} 大小不符：实 ${bytes.size} ≠ manifest ${shard.bytes}")
            }
            if (sha256Hex(bytes) != shard.sha256) {
                return keep("分片 ${shard.id} sha256 校验失败，整包拒绝用旧包")
            }
            if (shard.kind == ShardKind.INK_JSON) {
                validateInkShard(bytes)?.let { return keep("分片 ${shard.id}: $it") }
            } else {
                // 事件/台词分片也须是合法 JSON（数据层统一口径）。
                try {
                    MiniJson.parse(String(bytes, Charsets.UTF_8))
                } catch (e: MiniJson.ParseException) {
                    return keep("分片 ${shard.id} JSON 不可解析: ${e.message}")
                }
            }
        }
        return UpdateDecision.Accept(manifest, total)
    }

    // ---------- MOD 白名单 ----------

    data class ModManifest(
        val modId: String,
        val name: String,
        val version: Int,
        val author: String = "",
        val permissions: Set<String> = emptySet(),
        val shards: List<ContentShard> = emptyList(),
    )

    data class ModVerdict(val accepted: Boolean, val reasons: List<String>)

    /**
     * MOD 白名单校验（纯校验不加载）：id 规范、权限只认三项、
     * 分片只收三类 JSON 数据且路径锁 mods/<modId>/、sha256 必备、
     * 不得冒用官方分片 id（[officialShardIds]）、体积上限严于官方。
     * 全部问题一次列全，不挤牙膏。
     */
    fun validateMod(
        mod: ModManifest,
        shardBytes: Map<String, ByteArray>,
        officialShardIds: Set<String> = emptySet(),
    ): ModVerdict {
        val reasons = mutableListOf<String>()
        if (!ID_REGEX.matches(mod.modId)) {
            reasons += "MOD id 非法（小写字母数字_-，3..32 位）: ${mod.modId}"
        }
        if (mod.name.isBlank()) reasons += "MOD 名称为空"
        if (mod.version <= 0) reasons += "MOD 版本须 >0"
        val badPerms = mod.permissions - MOD_ALLOWED_PERMISSIONS
        if (badPerms.isNotEmpty()) {
            reasons += "MOD 声明了白名单外权限: ${badPerms.sorted().joinToString(",")}" +
                "（只认 ${MOD_ALLOWED_PERMISSIONS.sorted().joinToString(",")}）"
        }
        // 声明权限与实际分片种类须一致：没声明就塞分片同样拒绝。
        val kindPerm = mapOf(
            ShardKind.INK_JSON to "text.ink",
            ShardKind.EVENT_TEMPLATES to "text.events",
            ShardKind.SEED_LINES to "text.lines",
        )
        if (mod.shards.isEmpty()) reasons += "MOD 无分片"
        if (mod.shards.size > MOD_MAX_SHARDS) {
            reasons += "MOD 分片数 ${mod.shards.size} 超上限 $MOD_MAX_SHARDS"
        }
        var total = 0L
        for (shard in mod.shards) {
            val perm = kindPerm.getValue(shard.kind)
            if (perm !in mod.permissions) {
                reasons += "分片 ${shard.id} 是 ${shard.kind.label} 但 MOD 未声明权限 $perm"
            }
            if (shard.id in officialShardIds) {
                reasons += "分片 id ${shard.id} 与官方分片重名，MOD 不得顶替官方内容"
            }
            if (!shard.id.startsWith("mod:")) {
                reasons += "MOD 分片 id 须 mod: 前缀: ${shard.id}"
            }
            validateShardPath(shard.kind, shard.path, modId = mod.modId)
                ?.let { reasons += it }
            if (!SHA256_REGEX.matches(shard.sha256)) {
                reasons += "分片 ${shard.id} sha256 格式非法（MOD 分片必须带校验和）"
            }
            if (shard.bytes <= 0 || shard.bytes > MAX_SHARD_BYTES) {
                reasons += "分片 ${shard.id} 大小 ${shard.bytes} 超限"
            }
            total += shard.bytes.coerceAtLeast(0)
            val bytes = shardBytes[shard.id]
            if (bytes == null) {
                reasons += "分片 ${shard.id} 字节缺失"
            } else {
                if (bytes.size.toLong() != shard.bytes) {
                    reasons += "分片 ${shard.id} 大小不符：实 ${bytes.size} ≠ 声明 ${shard.bytes}"
                } else if (sha256Hex(bytes) != shard.sha256) {
                    reasons += "分片 ${shard.id} sha256 校验失败"
                }
                if (shard.kind == ShardKind.INK_JSON) {
                    validateInkShard(bytes)?.let { reasons += "分片 ${shard.id}: $it" }
                }
            }
        }
        if (total > MOD_MAX_TOTAL_BYTES) {
            reasons += "MOD 总大小 $total 超上限 $MOD_MAX_TOTAL_BYTES"
        }
        return ModVerdict(reasons.isEmpty(), reasons)
    }
}

// ---------- 扩展点全登记表 ----------

enum class ExtensionStatus(val label: String) {
    WIRED("已接线可用"),
    INTERFACE_READY("接口已备·待宿主接线"),
    PLACEHOLDER("占位待填真数据"),
    PLANNED("已登记未施工"),
}

/**
 * 一个扩展点：id/名称/落点文件/怎么扩/状态。新增系统必须在此
 * 登记一行（id 全局唯一，构造期校验），防扩展点散落无人知。
 */
data class ExtensionPoint(
    val id: String,
    val name: String,
    val location: String,
    val howToExtend: String,
    val status: ExtensionStatus,
)

object ExtensionRegistry {
    val points: List<ExtensionPoint> = listOf(
        ExtensionPoint("event-templates", "事件模板注册表",
            "text/TextEvents.kt TextEventRegistry",
            "新增 EventTemplate 登记进 all/grandFramework 即进机会牌池；id 唯一、层级/触发标签/投放层必填",
            ExtensionStatus.WIRED),
        ExtensionPoint("opportunity-cards", "机会牌抽牌与权重",
            "text/TextCards.kt TextCards",
            "调 weightOf 标签权重/pool 分层；新情境标签经 CardContext.extraTags 注入",
            ExtensionStatus.WIRED),
        ExtensionPoint("ledger-penalty", "账本档位与惩罚区",
            "text/TextLedger.kt TextLedger/PenaltyZones",
            "档位文案改 tier 函数；新惩罚区加 PenaltyZone 枚举+判定+允许指令",
            ExtensionStatus.WIRED),
        ExtensionPoint("gameplay-entries", "玩法16项入口注册表",
            "text/TextLedger.kt GameplayRegistry",
            "新玩法加 GameplayEntry（真指令或明示未开放，构造期校验假按钮）",
            ExtensionStatus.WIRED),
        ExtensionPoint("intent-verbs", "自由输入动词表",
            "text/TextIntent.kt TextIntentParser",
            "新动词加 VerbDef 并对引擎子系统核路由状态（已核/待核/未开放明示）",
            ExtensionStatus.WIRED),
        ExtensionPoint("npc-reply-offline", "NPC离线回应与种子台词",
            "text/TextNpcReply.kt TextNpcReply/SeedLine",
            "batch4整合：MainActivity 从 assets/ink/dialogue-seeds.tsv 加载 SeedCorpus 注入离线闲谈 reply(seedLines) 混排（引擎先结算，种子只补闲谈句不落账）",
            ExtensionStatus.WIRED),
        ExtensionPoint("npc-reply-llm", "NPC大模型通道",
            "text/TextNpcReply.kt LlmChannel/GatedDialogue",
            "换模型改 ChannelConfig（https+模型名校验）；答非所问校验门与离线兜底不变",
            ExtensionStatus.INTERFACE_READY),
        ExtensionPoint("npc-memory", "NPC记忆/关系/主动事件",
            "text/TextNpcReply.kt NpcMemory/NpcProactive/EventChain/ForeshadowTable",
            "新记忆种类加 MemoryKind；事件链/伏笔表登记后由宿主推进结算",
            ExtensionStatus.INTERFACE_READY),
        ExtensionPoint("world-gen", "百州百国世界生成",
            "text/TextWorld.kt",
            "地貌/气候/制度/政宗关系词表数据驱动扩；详细层地点按州分片加节点",
            ExtensionStatus.WIRED),
        ExtensionPoint("factions", "势力表（宗门/门派/旁门/宗教/皇权链）",
            "text/TextWorld.kt",
            "占位势力 named=false 填真名真数据即转正，不改代码结构",
            ExtensionStatus.PLACEHOLDER),
        ExtensionPoint("npc-gen", "关键NPC生成器",
            "text/TextNpcGen.kt TextNpcGen",
            "职业配比表/户型生成参数数据驱动；详细层上限按性能预算调",
            ExtensionStatus.WIRED),
        ExtensionPoint("population", "统计层人口演化",
            "text/TextPopulation.kt",
            "统计单位细化到府县、年结算事件种类扩；接触实例化/回收留痕口径不变",
            ExtensionStatus.WIRED),
        ExtensionPoint("text-ui-pages", "文字版页面与组件",
            "ui/TextModeScreen.kt + ui/text/*",
            "batch4整合：MainActivity 填 TextHostState 引擎真值，TextDataAssembly 组装22页真数据；新页按 TextDesign/TextComponents 拼",
            ExtensionStatus.WIRED),
        ExtensionPoint("text-settings", "文字版设置项",
            "settings/GameSettings.kt",
            "新设置只加 GameSettings 并升 settings schema、迁移链补缺键；未知键自动保留",
            ExtensionStatus.WIRED),
        ExtensionPoint("save-schema", "存档 schema 迁移",
            "引擎 SaveCodec（schema v2）+ text/TextSave.kt（文字块 v2）",
            "batch4整合：MainActivity 读/写/清档三处接 TextSaveCodec（备份回退/preserved后写覆盖/新人生清text.*）；字段只增+升版本+迁移链",
            ExtensionStatus.WIRED),
        ExtensionPoint("content-packs", "热更新内容包（ink分片/事件/台词）",
            "text/TextContentUpdate.kt",
            "发新包：分片+manifest(sha256/大小/minAppVersionCode)走官方通道，校验不过用旧包",
            ExtensionStatus.INTERFACE_READY),
        ExtensionPoint("ink-stories", "ink 故事分片与 story state",
            "内容包 ink/ 分片 + TextSaveState.inkStateJson",
            "inklecate 编译 JSON 入包；state 不透明存档，故事换版对不上 id 丢弃重开明示",
            ExtensionStatus.INTERFACE_READY),
        ExtensionPoint("mods", "玩家 MOD（数据型）",
            "text/TextContentUpdate.kt validateMod + GameSettings.textModEnabled",
            "MOD 只收三类 JSON 数据、路径锁 mods/<id>/、权限白名单、id 强制 mod: 前缀",
            ExtensionStatus.INTERFACE_READY),
        ExtensionPoint("content-signing", "内容包签名验真",
            "text/TextContentUpdate.kt（现为 sha256 完整性+HTTPS 来源）",
            "防通道劫持时加公钥验签一步进 evaluate，manifest 增 signature 字段只增不破",
            ExtensionStatus.PLANNED),
        ExtensionPoint("online-mode", "联机接口位",
            "引擎 gameMode single/online 字段 + 文字指令层",
            "文字指令天然可同步；联机时钟/PK/云存档待宿主施工",
            ExtensionStatus.PLANNED),
        ExtensionPoint("hd2d-return", "HD-2D 美术回归接口",
            "MainActivity + GameSettings.textModeEnabled",
            "HD-2D 代码保留、设置可切回、状态与文字版同源引擎",
            ExtensionStatus.WIRED),
        ExtensionPoint("api-keys", "API 密钥存储",
            "宿主加密存储（不进 GameSettings/存档）",
            "新通道密钥只进加密存储，设置模型与存档永不落密钥",
            ExtensionStatus.WIRED),
    )

    init {
        val ids = points.map { it.id }
        require(ids.toSet().size == ids.size) { "扩展点 id 重复" }
        require(points.all {
            it.id.isNotBlank() && it.name.isNotBlank() &&
                it.location.isNotBlank() && it.howToExtend.isNotBlank()
        }) { "扩展点登记字段不全" }
    }

    fun byStatus(status: ExtensionStatus): List<ExtensionPoint> =
        points.filter { it.status == status }

    /** 登记表全文（设置/关于页或日志可直接展示）。 */
    fun render(): String = buildString {
        appendLine("【扩展点登记表】共 ${points.size} 项")
        for (p in points) {
            appendLine("- ${p.id}｜${p.name}｜${p.status.label}｜${p.location}")
            appendLine("  扩法：${p.howToExtend}")
        }
    }.trimEnd()
}
