package com.wanshi.game.render3d

import com.google.android.filament.ACESToneMapper
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.View

/**
 * 技术补齐(2026-12-20 用户拍板): 顶级手游渲染后期整套接线。
 * 此前现状: 方向光阴影/IBL(SH)/雾/bloom/曝光/SSAO 已接线, 但
 * 色调映射只靠引擎默认(无色彩分级)、无景深、无暗角、无屏幕空间反射,
 * 画面平、灰、无空气感。本文件补齐缺口, API 对照 filament-android
 * 1.65.0 classes.jar javap 实证, 不凭记忆。
 */
object RenderPostFx {

    /**
     * 色彩分级: 显式 ACES 色调映射 + 饱和/鲜艳/对比。
     * 治灰黑: saturation 1.14 / vibrance 1.10 / contrast 1.06,
     * 曝光仍由 Camera.setExposure 预算表管, 这里 exposure=1 不叠第二层。
     * 返回句柄须在 destroy 时 engine.destroyColorGrading。
     */
    fun buildColorGrading(engine: Engine, tier: QualityTier): ColorGrading =
        ColorGrading.Builder()
            .quality(
                if (tier == QualityTier.ULTRA || tier == QualityTier.HIGH)
                    ColorGrading.QualityLevel.HIGH
                else ColorGrading.QualityLevel.MEDIUM
            )
            .toneMapper(ACESToneMapper())
            .exposure(1.0f)
            .contrast(1.06f)
            .vibrance(1.10f)
            .saturation(1.14f)
            .gamutMapping(true)
            .build(engine)

    /** 暗角: 轻压四角聚光中央世界, 不抢戏。 */
    fun applyVignette(view: View) {
        view.setVignetteOptions(View.VignetteOptions().apply {
            enabled = true
            midPoint = 0.62f
            roundness = 0.55f
            feather = 0.55f
            color = floatArrayOf(0f, 0f, 0f)
        })
    }

    /**
     * 景深: 只 HIGH/ULTRA 开(低档保帧)。焦点距离由相机
     * setFocusDistance 跟随第三人称目标距离(控制器逐帧给),
     * cocScale 保守, 远景柔化拉纵深, 不糊主体。
     */
    fun applyDepthOfField(view: View, tier: QualityTier) {
        view.setDepthOfFieldOptions(View.DepthOfFieldOptions().apply {
            enabled = tier == QualityTier.ULTRA || tier == QualityTier.HIGH
            cocScale = 1.0f
            maxApertureDiameter = 0.012f
            nativeResolution = tier == QualityTier.ULTRA
        })
    }

    /**
     * 屏幕空间反射: 只 ULTRA 开(水面/湿石板/铜器反光)。
     * IBL 目前只有 2-band SH 漫反射, 无 specular reflections 立方体贴图,
     * SSR 先补近距反射; 真 IBL 反射图(cmgen/IBLPrefilter)列后续。
     */
    fun applyScreenSpaceReflections(view: View, tier: QualityTier) {
        view.setScreenSpaceReflectionsOptions(
            View.ScreenSpaceReflectionsOptions().apply {
                enabled = tier == QualityTier.ULTRA
                thickness = 0.1f
                bias = 0.01f
                maxDistance = 30f
                stride = 2f
            }
        )
    }
}
