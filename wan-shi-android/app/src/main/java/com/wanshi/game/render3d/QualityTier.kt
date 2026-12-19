package com.wanshi.game.render3d

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager

/**
 * 画质档位自动检测（2026-12-17 用户：一加 Ace 5 Pro 原神可玩，要求吃满配置）。
 *
 * 旧版对所有手机一刀切：NPC 只渲染 5 人（为凑 batches≤50）、默认图形后端、
 * 不请求高刷、远裁剪 700m、PCF 阴影。旗舰机性能被白白浪费。
 *
 * 现在按真实硬件分四档，满配档（ULTRA）给 120 帧请求、Vulkan 优先、
 * PCSS 软阴影+4096 阴影图、1500m 远距、24 名可见 NPC、MSAA4+AO+Bloom。
 * 低端机仍守旧预算，不因旗舰档拖垮。档位只影响渲染，不改世界模拟：
 * NPC 全员照常模拟/点选，只是可见渲染上限不同（走近即出现）。
 */
enum class QualityTier(val label: String) {
    LOW("流畅"), MEDIUM("均衡"), HIGH("高画质"), ULTRA("满配")
}

data class QualityProfile(
    val tier: QualityTier,
    /** 请求的目标帧率（同时请求同等刷新率显示模式，系统不支持则自动降）。 */
    val targetFps: Int,
    /** 可见 NPC 渲染上限（模拟人数不变）。 */
    val npcCap: Int,
    /** 相机远裁剪面（米）：满配看得见远山邻村全貌。 */
    val farPlaneM: Double,
    /** 阴影图尺寸与级联数。 */
    val shadowMapSize: Int,
    val shadowCascades: Int,
    /** 阴影覆盖距离（米）。 */
    val shadowDistanceM: Float,
    val msaaSamples: Int,
    val ambientOcclusion: Boolean,
    val bloom: Boolean,
    /** 动态分辨率下限：满配=1.0 原生分辨率不降，中低档允许降分辨率保帧。 */
    val dynamicResMinScale: Float,
    /** 本档 batches 预算（旗舰 GPU 可承受更多 draw，低端守 50）。 */
    val batchBudget: Int,
    /** 是否优先 Vulkan 后端（失败自动回退 OpenGL，不黑屏）。 */
    val preferVulkan: Boolean
) {
    /** 旧估算 batches：1 基础 + 16 建筑 + (玩家+NPC)×5 部件。
     *  不含植被层/天空/发光层/特效/妖兽, 只作历史口径, 封顶勿用它。 */
    fun estimatedBatches(): Int = 1 + 16 + (1 + npcCap) * 5

    /** 特效并发发射器上限 (粒子+序列帧合并限额, 玩家优先占槽)。 */
    val vfxCap: Int get() = when (tier) {
        QualityTier.LOW -> 2; QualityTier.MEDIUM -> 4
        QualityTier.HIGH -> 6; QualityTier.ULTRA -> 8
    }

    /** 妖兽渲染只数档位天花板 (生态模拟不降, 只降可见渲染)。 */
    val beastTierCeiling: Int get() = when (tier) {
        QualityTier.LOW -> 3; QualityTier.MEDIUM -> 5
        QualityTier.HIGH -> 8; QualityTier.ULTRA -> 8
    }

    /** 满配保留基线估算: 基础1+植被≤4+建筑16+(玩家+NPC)×部件+天空≤4。
     *  diag 实测 reserved (RenderDrawStats.freshReserved) 优先, 无实测才用它;
     *  人物改 7 部件时传 personParts=7, 公式随之过期失效须同步。 */
    fun reservedEstimate(personParts: Int = 5): Int =
        1 + 4 + 16 + (1 + npcCap) * personParts + 4

    /**
     * 妖兽动态封顶 (preland-1443): 先降兽数不降 NPC。
     * beastCap = min(档位天花板,
     *   floor((batchBudget - reserved - 发光层2 - vfxCap - 灵兽预留) / 每兽部件上限))
     * reserved 须为 diag 实测基线 (base+veg+buildings+actorsParts+sky,
     * 不含 glow/vfx/beast); 每兽 4-7 部件按最坏 7 计保证不爆预算,
     * 实测部件数更低时可传 maxPartsPerBeast 放宽。结果可为 0:
     * 满配估算下四档均为 0 (预算本身不够, 见施工单预算表), 不许
     * 靠抬预算或少计批数硬凑兽数, 须先降 reserved (合批) 或改预算口径。
     */
    fun beastCap(reservedBatches: Int, petReserved: Boolean = true,
                 maxPartsPerBeast: Int = 7): Int {
        val parts = maxPartsPerBeast.coerceAtLeast(1)
        val head = batchBudget - reservedBatches - GLOW_BATCHES - vfxCap -
            (if (petReserved) parts else 0)
        return minOf(beastTierCeiling, (head / parts).coerceAtLeast(0))
    }

    companion object {
        /** 夜晚发光层批数: 2 primitive (灯芯/窗纸), 白天无资产计 0。 */
        const val GLOW_BATCHES = 2

        val LOW = QualityProfile(
            QualityTier.LOW, targetFps = 30, npcCap = 5, farPlaneM = 700.0,
            shadowMapSize = 1024, shadowCascades = 2, shadowDistanceM = 60f,
            msaaSamples = 0, ambientOcclusion = false, bloom = false,
            dynamicResMinScale = 0.6f, batchBudget = 50, preferVulkan = false)
        val MEDIUM = QualityProfile(
            QualityTier.MEDIUM, targetFps = 60, npcCap = 10, farPlaneM = 900.0,
            shadowMapSize = 2048, shadowCascades = 3, shadowDistanceM = 90f,
            msaaSamples = 2, ambientOcclusion = false, bloom = true,
            dynamicResMinScale = 0.7f, batchBudget = 80, preferVulkan = true)
        val HIGH = QualityProfile(
            QualityTier.HIGH, targetFps = 90, npcCap = 16, farPlaneM = 1200.0,
            shadowMapSize = 2048, shadowCascades = 4, shadowDistanceM = 140f,
            msaaSamples = 4, ambientOcclusion = true, bloom = true,
            dynamicResMinScale = 0.8f, batchBudget = 110, preferVulkan = true)
        val ULTRA = QualityProfile(
            QualityTier.ULTRA, targetFps = 120, npcCap = 24, farPlaneM = 1500.0,
            shadowMapSize = 4096, shadowCascades = 4, shadowDistanceM = 200f,
            msaaSamples = 4, ambientOcclusion = true, bloom = true,
            dynamicResMinScale = 1.0f, batchBudget = 160, preferVulkan = true)

        fun of(tier: QualityTier): QualityProfile = when (tier) {
            QualityTier.LOW -> LOW
            QualityTier.MEDIUM -> MEDIUM
            QualityTier.HIGH -> HIGH
            QualityTier.ULTRA -> ULTRA
        }
    }
}

/** 设备硬件规格（纯数据，可单测）。vulkanVersion 为 Android 编码：major<<22|minor<<12。 */
data class DeviceSpec(
    val totalRamGb: Double,
    val cpuCores: Int,
    val maxRefreshHz: Float,
    val vulkanVersion: Int,
    val sdkInt: Int,
    val model: String = ""
) {
    val vulkanMajor: Int get() = vulkanVersion shr 22
    val vulkanMinor: Int get() = (vulkanVersion shr 12) and 0x3FF
}

object QualityDetector {
    /** Vulkan 1.1 编码值。 */
    const val VULKAN_1_1 = (1 shl 22) or (1 shl 12)

    /**
     * 按硬件定档。满配门槛对齐原神高画质机型（一加 Ace 5 Pro 一类）：
     * 120Hz 屏 + ≥10.5GB 上报内存(12GB机型) + ≥8 核 + Vulkan 1.1+ + Android 12+。
     * 任一不满足逐级降档，绝不给低端机硬上满配卡死。
     */
    fun detect(spec: DeviceSpec): QualityProfile {
        val tier = when {
            spec.maxRefreshHz >= 119f && spec.totalRamGb >= 10.5 &&
                spec.cpuCores >= 8 && spec.vulkanVersion >= VULKAN_1_1 &&
                spec.sdkInt >= 31 -> QualityTier.ULTRA
            spec.maxRefreshHz >= 89f && spec.totalRamGb >= 7.0 &&
                spec.cpuCores >= 8 && spec.vulkanVersion >= VULKAN_1_1 ->
                QualityTier.HIGH
            spec.totalRamGb >= 5.0 && spec.cpuCores >= 6 &&
                spec.vulkanVersion > 0 -> QualityTier.MEDIUM
            else -> QualityTier.LOW
        }
        // 目标帧率不超过屏幕最高刷新率（90Hz 屏不请求 120）。
        val base = QualityProfile.of(tier)
        val fpsCap = spec.maxRefreshHz.toInt().coerceAtLeast(30)
        return if (base.targetFps > fpsCap) base.copy(targetFps = fpsCap) else base
    }

    /** 从真机读规格。读不到的项给保守值，宁可降档不误判满配。 */
    fun readSpec(context: Context): DeviceSpec {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mem = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mem)
        val ramGb = if (mem.totalMem > 0) mem.totalMem / 1_073_741_824.0 else 4.0
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        val display = try {
            if (Build.VERSION.SDK_INT >= 30) context.display else wm?.defaultDisplay
        } catch (_: Throwable) {
            try { wm?.defaultDisplay } catch (_: Throwable) { null }
        }
        val maxHz = display?.supportedModes?.maxOfOrNull { it.refreshRate }
            ?: display?.refreshRate ?: 60f
        val vulkan = try {
            context.packageManager
                .getSystemAvailableFeatures()
                .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
                ?.version ?: 0
        } catch (t: Throwable) { 0 }
        return DeviceSpec(
            totalRamGb = ramGb,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            maxRefreshHz = maxHz,
            vulkanVersion = vulkan,
            sdkInt = Build.VERSION.SDK_INT,
            model = Build.MODEL ?: ""
        )
    }

    fun detect(context: Context): QualityProfile = detect(readSpec(context))
}
