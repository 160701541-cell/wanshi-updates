package com.wanshi.game.render3d

import com.google.android.filament.Engine
import com.google.android.filament.Scene
import com.google.android.filament.gltfio.Animator
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import java.nio.ByteBuffer

/**
 * 蒙皮人物接线 (Filament 1.65 gltfio 官方 API, 先学后做):
 * - AssetLoader.createAsset(ByteBuffer) 建资产; ResourceLoader.loadResources
 *   同步上传纹理/几何 (async 路径 asyncBeginLoad+asyncUpdateLoad 逐帧推进,
 *   本 stage 先同步, 与 VillageFilamentController.loadAsset 现有口径一致)。
 * - Animator 从 FilamentInstance 取 (asset.instance.animator): 每个实例独立
 *   动画帧; 从 asset 取则所有实例共享一帧 (官方 FilamentInstance.h 说明)。
 *   NPC 各自动作必须走 instance。
 * - 每帧顺序 (官方 Animator.h): applyAnimation(cur) ->
 *   applyCrossFade(prevIndex, prevTime, alpha) -> updateBoneMatrices()。
 *   alpha=0 全 prev, alpha=1 全 cur。蒙皮与动画正交: 无动画也要
 *   updateBoneMatrices 才会把骨骼变换写进 RenderableManager.setBones。
 * - MPFB 静态 GLB 实测 0 animations (A 姿); CC0 重定向版
 *   adult-male-anim.glb 实测 6 clip 全带 wanshi_ 前缀 (idle/walk/run/
 *   attack/sit/kneel), AnimPlayback.resolve 整类别名解析逻辑名。
 *   首包核心 7 (person_{male,female}_core7.glb, 穿衣 53 骨) 再加
 *   wanshi_meditate (Mesh2Motion CC0 真盘腿打坐); 修炼动作映射
 *   meditate, 不再拿 kneel 跪姿冒充打坐 (kneel 保留作跪拜/跪修)。
 *   无 clip 时只 updateBoneMatrices 保持 bind pose, 不报错不假装有动画。
 */

/** 纯逻辑播放状态机: 无 Filament 依赖, 单测覆盖。时间单位秒。 */
class AnimPlayback(
    rawDurations: Map<String, Float>,
    fadeSec: Float = 0.25f,
) {
    /** clip 名 -> 时长秒; 空表 = 静态 bind pose。零/负/NaN/Inf 时长整类剔除:
     *  坏 clip 若留表, advance 时间无界增长或 NaN 毒化状态永不恢复。 */
    private val durations: Map<String, Float> =
        rawDurations.filterValues { it.isFinite() && it > 0f }
    private val fade: Float =
        if (fadeSec.isFinite() && fadeSec > 0f) fadeSec else 0f
    var current: String? = null; private set
    var currentTime: Float = 0f; private set
    var previous: String? = null; private set
    var previousTime: Float = 0f; private set
    /** 0=全 previous, 1=全 current; 无过渡时恒 1。 */
    var fadeAlpha: Float = 1f; private set
    var loop: Boolean = true
    var finished: Boolean = false; private set

    val hasClips: Boolean get() = durations.isNotEmpty()

    /**
     * 逻辑名 -> GLB 实际 clip 名。重定向导出实测 (adult-male-anim.glb,
     * 4925956B/53 joints) clip 全带 wanshi_ 前缀: wanshi_idle/walk/run/
     * attack/sit/kneel; 调用方按逻辑名 idle/walk/... 请求。整类别名在此
     * 一处解析, 禁止调用方各自拼前缀 (拼错 = 未知 clip 静默站桩)。
     * 实际名直请求也通; 两名同指一 clip 时不重启 (见 play)。
     */
    fun resolve(name: String): String? = when {
        name in durations -> name
        "wanshi_$name" in durations -> "wanshi_$name"
        else -> null
    }

    companion object {
        /** 首包核心 7 逻辑名 (core7 GLB 实测 clip 全带 wanshi_ 前缀):
         *  idle/walk/run/attack/sit/kneel/meditate。meditate=真盘腿打坐,
         *  sit=椅坐占位悬空无椅, kneel=跪姿, 三者禁止互相冒充。 */
        val CORE_LOGICAL_CLIPS = listOf(
            "idle", "walk", "run", "attack", "sit", "kneel", "meditate")
    }

    fun durationOf(name: String): Float? = resolve(name)?.let { durations[it] }

    /** 切 clip: 同名重复请求不重启 (每帧可安全调用); 未知 clip 返回 false 不动状态。 */
    fun play(name: String, loop: Boolean = true): Boolean {
        val resolved = resolve(name) ?: return false
        if (resolved == current && !finished) { this.loop = loop; return true }
        // 无过渡 (首播/坏 fadeSec) 不留 previous: 否则 alpha=1 时 advance
        // 永不清除, 状态脏且后续逻辑误判在过渡中。
        val fading = current != null && fade > 0f
        previous = if (fading) current else null
        previousTime = if (fading) currentTime else 0f
        current = resolved; currentTime = 0f
        fadeAlpha = if (fading) 0f else 1f
        this.loop = loop; finished = false
        return true
    }

    fun advance(dtSec: Float) {
        val cur = current ?: return
        val dur = durations[cur] ?: return
        // 切后台大 dt 钳制防跳帧; NaN 必须显式挡: coerceIn(NaN) 仍 NaN,
        // 一帧毒化 currentTime/fadeAlpha 后永不恢复 (人物冻结/消失类闪退前兆)。
        val dt = when {
            dtSec.isNaN() -> 0f
            dtSec == Float.POSITIVE_INFINITY -> 0.1f
            else -> dtSec.coerceIn(0f, 0.1f)
        }
        if (fadeAlpha < 1f) {
            fadeAlpha = (fadeAlpha + dt / fade).coerceAtMost(1f)
            previous?.let { p ->
                val pd = durations[p] ?: 0f
                previousTime = if (pd > 0f) (previousTime + dt) % pd else 0f
            }
            if (fadeAlpha >= 1f) previous = null
        }
        currentTime += dt
        if (dur > 0f && currentTime >= dur) {
            if (loop) currentTime %= dur
            else { currentTime = dur; finished = true }
        }
    }
}

/** Filament 胶水层: 一个蒙皮资产 + 其 Animator。主线程/渲染线程调用。 */
class SkinnedActor private constructor(
    val asset: FilamentAsset,
    private val animator: Animator,
    val playback: AnimPlayback,
    private val clipIndex: Map<String, Int>,
) {
    val jointCountNote: String get() = "clips=${clipIndex.keys}"
    private var destroyed = false

    /** 每帧: 推进状态机 -> 官方三步。无 clip 时只刷骨矩阵 (bind pose)。 */
    fun update(dtSec: Float) {
        if (destroyed) return // 销毁后残帧调用不碰已释放 Animator
        playback.advance(dtSec)
        val cur = playback.current
        if (cur != null) {
            animator.applyAnimation(clipIndex.getValue(cur), playback.currentTime)
            val prev = playback.previous
            if (prev != null && playback.fadeAlpha < 1f) {
                animator.applyCrossFade(
                    clipIndex.getValue(prev), playback.previousTime, playback.fadeAlpha)
            }
        }
        animator.updateBoneMatrices()
    }

    fun destroy(scene: Scene?, loader: AssetLoader?) {
        if (destroyed) return // 换村/切后台重复销毁幂等, 防 double-free 闪退
        destroyed = true
        scene?.removeEntities(asset.entities)
        loader?.destroyAsset(asset)
    }

    companion object {
        /** 最近一次 load 失败原因 (诊断/HUD 可读), 成功不清除供对账。 */
        @Volatile var lastLoadError: String = "none"
        /**
         * 从 GLB 字节加载。失败返回 null 并打日志, 调用方回退旧部件人,
         * 永不静默空场景 (与 loadAssetFile 现有口径一致)。
         */
        fun load(
            engine: Engine, scene: Scene?,
            assetLoader: AssetLoader, resourceLoader: ResourceLoader,
            bytes: ByteArray, label: String,
        ): SkinnedActor? {
            if (bytes.isEmpty()) {
                lastLoadError = "empty bytes $label"
                android.util.Log.e("Wanshi3D", "gltfio empty bytes: $label")
                return null
            }
            // 单资产隔离 (fix-0827): meshopt/KTX2 解码或 loadResources 抛错
            // 只废这一个蒙皮人回退旧部件, 禁止冒泡整场景 Canvas。
            val asset = try {
                val buffer = ByteBuffer.allocateDirect(bytes.size).put(bytes).apply { flip() }
                val created = assetLoader.createAsset(buffer) ?: run {
                    lastLoadError = "createAsset null $label ${bytes.size}B"
                    android.util.Log.e("Wanshi3D", "gltfio parse failed: $label ${bytes.size}B")
                    return null
                }
                resourceLoader.loadResources(created)
                created.releaseSourceData()
                created
            } catch (t: Throwable) {
                lastLoadError = "$label ${t.javaClass.simpleName}:${t.message ?: ""}"
                android.util.Log.e("Wanshi3D", "skinned load degraded $label", t)
                return null
            }
            val rm = engine.renderableManager
            for (entity in asset.entities) {
                val inst = rm.getInstance(entity)
                if (inst != 0) {
                    rm.setCastShadows(inst, true)
                    rm.setReceiveShadows(inst, true)
                }
            }
            scene?.addEntities(asset.entities)
            // instance 级 animator: 每 NPC 独立动画帧
            val animator = asset.instance.animator
            val index = HashMap<String, Int>()
            val durations = HashMap<String, Float>()
            for (i in 0 until animator.animationCount) {
                val name = animator.getAnimationName(i)
                val dur = animator.getAnimationDuration(i)
                // 重名保留首个 (后写覆盖会让首 clip 永不可达且索引悄悄换人);
                // 坏时长不登记, 与 AnimPlayback 剔除口径一致, 两表永不脱节。
                if (name.isNullOrEmpty() || name in index ||
                    !dur.isFinite() || dur <= 0f) {
                    android.util.Log.w("Wanshi3D",
                        "skinned skip clip $label #$i name=$name dur=$dur")
                    continue
                }
                index[name] = i
                durations[name] = dur
            }
            android.util.Log.i("Wanshi3D",
                "skinned loaded $label ${bytes.size}B entities=${asset.entities.size} " +
                    "clips=${index.keys}")
            val actor = SkinnedActor(asset, animator, AnimPlayback(durations), index)
            // idle 必播: 加载当帧进 idle 刷骨矩阵, 首帧不停 bind/A 姿;
            // 解析失败出声打 clip 表, 不许静默站桩。
            if (!actor.playback.play("idle")) {
                android.util.Log.e("Wanshi3D",
                    "skinned idle unresolved: $label clips=${index.keys}")
            }
            actor.update(0f)
            return actor
        }
    }
}
