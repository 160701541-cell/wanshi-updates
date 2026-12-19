package com.wanshi.game.render3d

import android.content.Context
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceView
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.utils.Utils
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.MaterialProvider
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.android.UiHelper
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin

private const val TAG = "Wanshi3D"

/**
 * T11 真3D垂直切片: Filament 加载民居 GLB, 轨道相机(旋转/俯角/缩放)。
 * 只读渲染, 不改游戏权威状态。触摸由 Activity 分区处理后喂入 orbit()/zoom()。
 *
 * 失败路径全部落 statusText 并打 logcat：模型缺失和模型损坏分开报，
 * 不允许出现“界面开着但什么都看不到”的静默状态。
 */
class FilamentSceneController(private val context: Context, private val surfaceView: SurfaceView) {
    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: View? = null
    private var camera: Camera? = null
    private var swapChain: SwapChain? = null
    private var asset: FilamentAsset? = null
    private var materialProvider: MaterialProvider? = null
    private var assetLoader: AssetLoader? = null
    private var resourceLoader: ResourceLoader? = null
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var sunEntity = 0
    private var running = false
    private val frameGuard = FramePairGuard()

    /** 最近一次加载的结论，供界面直接显示；启动成功也是可判读的文案。 */
    var statusText: String = "初始化中"
        private set

    var azimuthDeg = 30f
    var pitchDeg = 20f
    var distance = 19f

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            Choreographer.getInstance().postFrameCallback(this)
            val r = renderer ?: return
            val sc = swapChain ?: return
            val v = view ?: return
            updateCamera()
            // 线8闪退边界: 与 Village 同守卫, 配对+重入+连败熔断。
            // 旧帧体无 catch, render 异常跳过 endFrame 后下一帧 native panic。
            frameGuard.runFrame(
                begin = { r.beginFrame(sc, frameTimeNanos) },
                render = { r.render(v) },
                end = { r.endFrame() },
            )
        }
    }

    fun orbit(dAzimuth: Float, dPitch: Float) {
        azimuthDeg += dAzimuth
        pitchDeg = (pitchDeg + dPitch).coerceIn(5f, 75f)
    }

    fun zoom(factor: Float) {
        distance = (distance / factor).coerceIn(7f, 45f)
    }

    fun start() {
        // 线8: start 重入守卫 (Village 已有, 本切片漏): 狂点切页重复 start
        // 会建第二个 Engine + 双 postFrameCallback 同 Renderer 双 beginFrame panic。
        if (running) return
        frameGuard.reset()
        Filament.init()
        Gltfio.init()
        Utils.init()
        val e = Engine.create().also { engine = it }
        renderer = e.createRenderer()
        scene = e.createScene()
        view = e.createView()
        camera = e.createCamera(EntityManager.get().create())
        view?.scene = scene
        view?.camera = camera
        // 天空与太阳光(昼)
        scene?.skybox = Skybox.Builder().color(0.62f, 0.74f, 0.86f, 1f).build(e)
        sunEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.SUN)
            .color(1f, 0.95f, 0.88f).intensity(110000f)
            .direction(-0.45f, -1f, -0.35f).castShadows(true)
            .build(e, sunEntity)
        scene?.addEntity(sunEntity)
        // 环境光
        val ambient = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(0.75f, 0.82f, 0.95f).intensity(25000f)
            .direction(0.3f, -1f, 0.4f).castShadows(false)
            .build(e, ambient)
        scene?.addEntity(ambient)

        materialProvider = UbershaderProvider(e)
        assetLoader = AssetLoader(e, materialProvider!!, EntityManager.get())
        resourceLoader = ResourceLoader(e)

        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                destroySwapChainSafely()
                swapChain = engine?.createSwapChain(surface)
            }
            override fun onDetachedFromSurface() {
                SwapChainGuard.processWide.onDetach(System.currentTimeMillis())
                destroySwapChainSafely()
            }
            override fun onResized(width: Int, height: Int) {
                view?.viewport = Viewport(0, 0, width, height)
                val aspect = width.toDouble() / height.coerceAtLeast(1)
                camera?.setProjection(45.0, aspect, 0.1, 200.0, Camera.Fov.VERTICAL)
            }
        }
        uiHelper.attachTo(surfaceView)

        // 模型失败是明确错误，往上抛；不吞掉，也不留空场景。
        loadGlb(DEFAULT_MODEL)

        running = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun loadGlb(path: String) {
        val bytes = readAsset(path)
        val header = GlbHeader.check(bytes)
        if (header !is GlbHeader.Result.Ok) {
            val detail = GlbHeader.describe(header)
            statusText = "模型不可用：assets/$path · $detail"
            Log.e(TAG, statusText)
            throw ModelInvalidException(path, detail)
        }
        Log.i(TAG, "GLB 头校验通过：assets/$path ${bytes.size} 字节")

        val buffer = ByteBuffer.allocateDirect(bytes.size).put(bytes).apply { flip() }
        val a = assetLoader?.createAsset(buffer)
        if (a == null) {
            statusText = "模型解析失败：assets/$path · Filament createAsset 返回 null"
            Log.e(TAG, statusText)
            throw ModelInvalidException(path, "Filament createAsset 返回 null")
        }
        asset = a
        resourceLoader?.loadResources(a)
        a.releaseSourceData()
        scene?.addEntities(a.entities)
        statusText = "Filament 真3D · assets/$path · ${bytes.size} 字节 · ${a.entities.size} 实体"
        Log.i(TAG, statusText)
    }

    private fun readAsset(path: String): ByteArray =
        try {
            context.assets.open(path).use { it.readBytes() }
        } catch (e: java.io.IOException) {
            statusText = "模型缺失：assets/$path"
            Log.e(
                TAG,
                "$statusText（CI 构建会用 tools/gen_house_glb.py 自动生成本文件；本地构建请先跑一次该脚本）",
                e
            )
            throw ModelMissingException(path, e)
        }

    private fun updateCamera() {
        val az = Math.toRadians(azimuthDeg.toDouble())
        val pi = Math.toRadians(pitchDeg.toDouble())
        val x = distance * cos(pi) * sin(az)
        val y = distance * sin(pi) + 1.6
        val z = distance * cos(pi) * cos(az)
        camera?.lookAt(x, y, z, 0.0, 1.8, 0.0, 0.0, 1.0, 0.0)
    }

    // WS-CRASH-61040E66 同类修复: 1.65 destroySwapChain 不等驱动线程,
    // 裸销毁与在飞帧竞态 native abort。摘引用->flushAndWait->销毁。
    private fun destroySwapChainSafely() {
        val sc = swapChain ?: return
        swapChain = null
        val e = engine ?: return
        runCatching { e.flushAndWait() }
        e.destroySwapChain(sc)
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        uiHelper.detach()
        val e = engine ?: return
        runCatching { e.flushAndWait() }
        asset?.let { assetLoader?.destroyAsset(it) }
        materialProvider?.destroyMaterials()
        materialProvider?.destroy()
        assetLoader?.destroy()
        resourceLoader?.destroy()
        destroySwapChainSafely()
        renderer?.let { e.destroyRenderer(it) }
        view?.let { e.destroyView(it) }
        scene?.let { e.destroyScene(it) }
        camera?.let { e.destroyCameraComponent(it.entity) }
        runCatching { e.flushAndWait() }
        e.destroy()
        engine = null
    }

    companion object {
        /** 默认样板模型；主线靠 CI 生成，见 .github/workflows/wanshi-android.yml。 */
        const val DEFAULT_MODEL = "models/house.glb"
    }
}

/** assets 里没有这个模型文件（主线未入库二进制时的典型情况）。 */
class ModelMissingException(val assetPath: String, cause: Throwable?) :
    IllegalStateException("模型资源缺失: assets/$assetPath", cause)

/** 文件存在但不是可用的 GLB，或 Filament 无法解析它。 */
class ModelInvalidException(val assetPath: String, val detail: String) :
    IllegalStateException("模型不可用: assets/$assetPath — $detail")
