package com.wanshi.game.render3d

import com.google.android.filament.Engine
import com.google.android.filament.Texture
import com.google.android.filament.utils.IBLPrefilterContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * 技术补齐第二刀: IBL specular 环境反射立方体贴图。
 *
 * 此前 IndirectLight 只有 2-band SH irradiance(漫反射), 无 reflections——
 * 金属/水面/湿石板没有环境反射, 画面发灰发平的来源之一。
 *
 * 做法: 按当前天空色/太阳方向程序生成 HDR 等距柱状环境图
 * (天顶天空色 -> 地平线暖白 -> 地面橄榄灰反弹 + 太阳光晕 HDR 高光),
 * 经 filament-utils IBLPrefilterContext: EquirectangularToCubemap ->
 * SpecularFilter(GGX 预滤波 mip 链) 得到 reflections 纹理。
 * 随昼夜/天气更新, 但比 SH 重建更节流(天空色变化>0.06 或 20 秒),
 * 预滤波是 GPU pass, 不能跟 20Hz 光照节流同频。
 */
class IblReflections(private val engine: Engine) {

    private var context: IBLPrefilterContext? = null
    private var equirectToCube: IBLPrefilterContext.EquirectangularToCubemap? = null
    private var specularFilter: IBLPrefilterContext.SpecularFilter? = null

    /** 当前预滤波反射纹理; IndirectLight 重建时引用它, 替换后旧的才销毁。 */
    var texture: Texture? = null
        private set
    private var lastSky = floatArrayOf(-1f, -1f, -1f)
    private var lastBuildMs = 0L

    /**
     * 需要时重建并返回当前纹理(失败返回旧纹理或 null, 调用方无反射降级)。
     * skyColor/sunDirToSun/sunColor 与 GlobalIllumination.Params 同源。
     */
    fun maybeRebuild(skyColor: FloatArray, sunDirToSun: FloatArray, sunColor: FloatArray): Texture? {
        val now = System.currentTimeMillis()
        val delta = (0..2).maxOf { kotlin.math.abs(skyColor[it] - lastSky[it]) }
        if (texture != null && delta <= 0.06f && now - lastBuildMs < 20_000L) return texture
        return try {
            val ctx = context ?: IBLPrefilterContext(engine).also { context = it }
            val e2c = equirectToCube
                ?: IBLPrefilterContext.EquirectangularToCubemap(ctx).also { equirectToCube = it }
            val spec = specularFilter
                ?: IBLPrefilterContext.SpecularFilter(ctx).also { specularFilter = it }
            val equirect = buildEquirect(skyColor, sunDirToSun, sunColor)
            val cube = e2c.run(equirect)
            engine.destroyTexture(equirect)
            val filtered = spec.run(cube)
            engine.destroyTexture(cube)
            val old = texture
            texture = filtered
            lastSky = skyColor.copyOf()
            lastBuildMs = now
            // 旧纹理可能仍被旧 IndirectLight 引用; 调用方先建新 IndirectLight
            // 再销毁旧的, 这里延迟一拍: 旧纹理在下次重建/destroy 时释放。
            pendingDestroy?.let { engine.destroyTexture(it) }
            pendingDestroy = old
            filtered
        } catch (t: Throwable) {
            texture // 预滤波失败不崩: 沿用旧反射或无反射降级
        }
    }

    private var pendingDestroy: Texture? = null

    fun destroy() {
        pendingDestroy?.let { engine.destroyTexture(it) }; pendingDestroy = null
        texture?.let { engine.destroyTexture(it) }; texture = null
        specularFilter?.destroy(); specularFilter = null
        equirectToCube?.destroy(); equirectToCube = null
        context?.destroy(); context = null
        lastSky = floatArrayOf(-1f, -1f, -1f); lastBuildMs = 0L
    }

    /** 128x64 RGBA16F 等距柱状环境图: 天空渐变+地面反弹+太阳 HDR 光晕。 */
    private fun buildEquirect(sky: FloatArray, sunDir: FloatArray, sunColor: FloatArray): Texture {
        val w = 128; val h = 64
        val buf = ByteBuffer.allocateDirect(w * h * 8).order(ByteOrder.nativeOrder())
        val horizon = floatArrayOf(
            sky[0] * 0.55f + 0.28f, sky[1] * 0.55f + 0.26f, sky[2] * 0.55f + 0.20f)
        val ground = floatArrayOf(sky[0] * 0.30f + 0.05f, sky[1] * 0.32f + 0.05f, sky[2] * 0.22f + 0.02f)
        val sunUp = sunDir[1] > -0.05f
        for (y in 0 until h) {
            // v=0 天顶, v=0.5 地平线, v=1 地面
            val v = (y + 0.5f) / h
            val theta = v * Math.PI // 极角
            val dirY = cos(theta).toFloat()
            val sinTheta = sin(theta).toFloat()
            for (x in 0 until w) {
                val phi = (x + 0.5f) / w * 2.0 * Math.PI - Math.PI
                val dirX = (sinTheta * sin(phi)).toFloat()
                val dirZ = (sinTheta * cos(phi)).toFloat()
                val base = when {
                    dirY >= 0f -> {
                        val t = dirY.coerceIn(0f, 1f)
                        FloatArray(3) { horizon[it] + (sky[it] - horizon[it]) * t }
                    }
                    else -> {
                        val t = (-dirY).coerceIn(0f, 1f)
                        FloatArray(3) { horizon[it] * 0.7f + (ground[it] - horizon[it] * 0.7f) * t }
                    }
                }
                if (sunUp) {
                    val cosAng = (dirX * sunDir[0] + dirY * sunDir[1] + dirZ * sunDir[2])
                        .coerceIn(-1f, 1f)
                    val ang = acos(cosAng.toDouble()).toFloat()
                    // 太阳盘 HDR 高光(水面/金属闪点) + 宽光晕
                    val disc = if (ang < 0.06f) 24f else 0f
                    val glow = exp(-ang * ang / 0.08f) * 2.2f
                    val s = disc + glow
                    for (c in 0..2) base[c] += sunColor[c] * s
                }
                buf.putShort(floatToHalf(base[0]))
                buf.putShort(floatToHalf(base[1]))
                buf.putShort(floatToHalf(base[2]))
                buf.putShort(floatToHalf(1f))
            }
        }
        buf.flip()
        val tex = Texture.Builder()
            .width(w).height(h).levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.RGBA16F)
            .usage(Texture.Usage.SAMPLEABLE or Texture.Usage.UPLOADABLE)
            .build(engine)
        tex.setImage(engine, 0, Texture.PixelBufferDescriptor(
            buf, Texture.Format.RGBA, Texture.Type.HALF))
        return tex
    }

    companion object {
        /** IEEE 754 float -> half, 供 RGBA16F 上传。 */
        fun floatToHalf(f: Float): Short {
            val bits = java.lang.Float.floatToIntBits(f)
            val sign = (bits ushr 16) and 0x8000
            var exp = ((bits ushr 23) and 0xFF) - 112
            var mant = bits and 0x7FFFFF
            if (exp >= 31) return (sign or 0x7C00).toShort() // inf/溢出钳制
            if (exp <= 0) {
                if (exp < -10) return sign.toShort()
                mant = mant or 0x800000
                val shift = 14 - exp
                var half = mant ushr shift
                if ((mant ushr (shift - 1)) and 1 == 1 && half and 1 == 1) half++
                return (sign or half).toShort()
            }
            if (mant and 0x1000 != 0 && (mant and 0x2000 != 0)) {
                mant += 0x2000
                if (mant and 0x800000 != 0) { mant = 0; exp++ }
            }
            return (sign or (exp shl 10) or (mant ushr 13)).toShort()
        }
    }
}
