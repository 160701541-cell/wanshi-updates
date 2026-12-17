package com.wanshi.game.render3d

import android.content.Context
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

/**
 * T11 真3D垂直切片: Filament 加载民居 GLB, 轨道相机(旋转/俯角/缩放)。
 * 只读渲染, 不改游戏权威状态。触摸由 Activity 分区处理后喂入 orbit()/zoom()。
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
            if (r.beginFrame(sc, frameTimeNanos)) {
                r.render(v)
                r.endFrame()
            }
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
        loadGlb("models/house.glb")

        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                swapChain?.let { engine?.destroySwapChain(it) }
                swapChain = engine?.createSwapChain(surface)
            }
            override fun onDetachedFromSurface() {
                swapChain?.let { engine?.destroySwapChain(it) }
                swapChain = null
            }
            override fun onResized(width: Int, height: Int) {
                view?.viewport = Viewport(0, 0, width, height)
                val aspect = width.toDouble() / height.coerceAtLeast(1)
                camera?.setProjection(45.0, aspect, 0.1, 200.0, Camera.Fov.VERTICAL)
            }
        }
        uiHelper.attachTo(surfaceView)
        running = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun loadGlb(path: String) {
        val bytes = context.assets.open(path).use { it.readBytes() }
        val buffer = ByteBuffer.allocateDirect(bytes.size).put(bytes).apply { flip() }
        val a = assetLoader!!.createAsset(buffer) ?: return
        asset = a
        resourceLoader!!.loadResources(a)
        a.releaseSourceData()
        scene?.addEntities(a.entities)
    }

    private fun updateCamera() {
        val az = Math.toRadians(azimuthDeg.toDouble())
        val pi = Math.toRadians(pitchDeg.toDouble())
        val x = distance * cos(pi) * sin(az)
        val y = distance * sin(pi) + 1.6
        val z = distance * cos(pi) * cos(az)
        camera?.lookAt(x, y, z, 0.0, 1.8, 0.0, 0.0, 1.0, 0.0)
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        uiHelper.detach()
        val e = engine ?: return
        asset?.let { assetLoader?.destroyAsset(it) }
        materialProvider?.destroyMaterials()
        materialProvider?.destroy()
        assetLoader?.destroy()
        resourceLoader?.destroy()
        swapChain?.let { e.destroySwapChain(it) }
        renderer?.let { e.destroyRenderer(it) }
        view?.let { e.destroyView(it) }
        scene?.let { e.destroyScene(it) }
        camera?.let { e.destroyCameraComponent(it.entity) }
        e.destroy()
        engine = null
    }
}
