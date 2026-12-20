package com.wanshi.game.render3d

/**
 * WS-CRASH-556DF431 守卫（纯逻辑，可单测）：
 * v0.4.36/code58 OnePlus(PKR110) Android16，启动 3s scene-vanish
 * （villageLoaded=false/buildings=0/actors=25/batches=0/swapDetach=0），
 * 9s native SIGABRT。无 tombstone 栈帧，native 精确行未定位（如实）；
 * 与 61040E66 不同形态（零 detach、村落从未加载完）。
 * code58 唯一新增 native 路径 = 书房 13 件 GLB（KHR_texture_basisu/KTX2 +
 * KHR_mesh_quantization，含 NPOT 贴图 512x384/640x880 等）与全村建筑
 * 在同一帧同步 createAsset/loadResources。嫌疑面按机制整类收口：
 * 1) GLB 预检：extensionsRequired 超出 Filament 1.65 gltfio 支持集的资产
 *    不进 native，降级跳过并落诊断（所有 loadAssetFile 同口径）；
 * 2) 加载阶段面包屑 + 熔断：进村落/书房加载前落盘阶段，崩溃后下次启动
 *    读到未完成阶段 -> 强制 OpenGL、书房阶段崩的跳过书房一次，
 *    不拿真机反复赌同一 abort；
 * 3) 村落基础层失败重试策略：退避重试而非永久 failed/永不重试，
 *    超限才走 Canvas 回退（scene-vanish 全类不许 abort、不许静默空场景）。
 */
object SceneLoadGuard {
    /** Filament 1.65 gltfio 已支持的 required 扩展（官方 README 扩展表）。 */
    val SUPPORTED_REQUIRED = setOf(
        "KHR_mesh_quantization", "KHR_texture_basisu", "KHR_texture_transform",
        "KHR_materials_emissive_strength", "KHR_materials_unlit",
        "KHR_lights_punctual", "KHR_materials_anisotropy",
        "KHR_materials_clearcoat", "KHR_materials_specular",
        "KHR_materials_transmission", "KHR_materials_variants",
        // code63 core7 蒙皮人: Filament 1.65 gltfio 官方支持 EXT_meshopt_compression
        // (lod-glb-compat 实查 AAR 解码器), 不加则 preflight 误拒 required 资产。
        "EXT_meshopt_compression",
        "KHR_draco_mesh_compression"
    )

    sealed class Preflight {
        object Ok : Preflight()
        data class Reject(val reason: String) : Preflight()
    }

    /** 解析 GLB JSON 块的 extensionsRequired 并核对支持集。不解析 BIN。 */
    fun preflight(bytes: ByteArray): Preflight {
        when (val h = GlbHeader.check(bytes)) {
            is GlbHeader.Result.Ok -> Unit
            else -> return Preflight.Reject(GlbHeader.describe(h))
        }
        if (bytes.size < 20) return Preflight.Reject("GLB 无 JSON 块")
        val jsonLen = readU32(bytes, 12)
        val jsonType = readU32(bytes, 16)
        if (jsonType != 0x4E4F534A) return Preflight.Reject("GLB 首块不是 JSON")
        if (jsonLen < 0 || 20L + jsonLen > bytes.size)
            return Preflight.Reject("GLB JSON 块越界 len=$jsonLen size=${bytes.size}")
        val json = String(bytes, 20, jsonLen, Charsets.UTF_8)
        val required = parseStringArray(json, "extensionsRequired")
        val unsupported = required.filter { it !in SUPPORTED_REQUIRED }
        if (unsupported.isNotEmpty())
            return Preflight.Reject("extensionsRequired 不支持: ${unsupported.joinToString(",")}")
        return Preflight.Ok
    }

    /** 极简 JSON 字符串数组提取（只认 "key":[...] 形态，够预检用）。 */
    internal fun parseStringArray(json: String, key: String): List<String> {
        val k = json.indexOf("\"$key\"")
        if (k < 0) return emptyList()
        val open = json.indexOf('[', k)
        val close = json.indexOf(']', k)
        if (open < 0 || close < open) return emptyList()
        return Regex("\"([^\"]+)\"").findAll(json.substring(open, close))
            .map { it.groupValues[1] }.toList()
    }

    private fun readU32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    enum class Phase { IDLE, VILLAGE, STUDY, DONE }

    data class Circuit(val forceOpenGl: Boolean, val skipStudyOnce: Boolean,
                       val reason: String)

    /**
     * 上次进程死在加载阶段（阶段未清且新鲜）-> 本次降级。
     * 阶段过期（>10 分钟，可能是正常杀进程）不熔断，避免永久降级。
     */
    fun circuit(prevPhase: Phase, prevAgeMs: Long): Circuit {
        if (prevAgeMs < 0 || prevAgeMs > PHASE_FRESH_MS)
            return Circuit(false, false, "prev phase stale ageMs=$prevAgeMs")
        return when (prevPhase) {
            Phase.VILLAGE -> Circuit(true, false,
                "prev crash suspected in village load, force OpenGL once")
            Phase.STUDY -> Circuit(true, true,
                "prev crash suspected in study load, force OpenGL + skip study once")
            else -> Circuit(false, false, "prev phase $prevPhase clean")
        }
    }

    const val PHASE_FRESH_MS: Long = 10L * 60L * 1000L

    /** 基础层失败重试：退避帧数，超限返回 -1 走回退。attempt 从 1 起。 */
    fun retryDelayFrames(attempt: Int): Int = when {
        attempt < 1 -> 60
        attempt > MAX_BASE_RETRIES -> -1
        else -> 60 shl (attempt - 1) // 60/120/240 帧约 1/2/4s@60Hz
    }

    const val MAX_BASE_RETRIES: Int = 3

    /** 书房分帧加载：每帧件数（13 件不再同帧挤爆 native 提交）。 */
    const val STUDY_PARTS_PER_FRAME: Int = 1
}
