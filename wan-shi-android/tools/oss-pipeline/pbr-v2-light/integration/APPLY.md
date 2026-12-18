# 光影/阴影/水面管线接入说明（未推送，隔离目录施工）

## 现状核查（仓库 160701541-cell/wanshi-updates，HEAD dc03e0c 时读，期间已推进到 17364d3）

| 项 | 现状 | 问题 |
|---|---|---|
| 阴影开关 | View.setShadowingEnabled(true)，ULTRA=PCSS/HIGH=DPCF/其余 PCF | 已有，不用重做 |
| ShadowOptions | mapSize/cascades/shadowFar/maxShadowDistance/stable/contact 已按档 | 无 cascadeSplitPositions（走默认分割）、无 constantBias/normalBias/polygonOffset（走默认） |
| 投影体 | 建筑/人物 cast=true，基础网格（地面/河/路/田）与植被 cast=false，全部 receive=true | 树冠在植被层不投影；地面不投影合理 |
| IBL | 全仓 IndirectLight 0 处 | 环境光靠 44000 无影方向光硬顶，阴影对比冲淡，水面无环境反射 |
| 曝光 | bceb544 NightLighting 预算表 + PBRNeutral | 已修爆白，本管线总预算与之逐格守恒，不回退 |
| 水面 | 基础网格内一张平面（z=54 与图纸 river 两处），共用 PBR 图集材质，WATER 格 rough=0.18 | 无独立材质参数、无流动、粗糙度不随天气、反射色不随时段 |

## 管线（生产工具，非手调场景）

`src/LightingPipeline.kt`：三张输入表（时段预算/天气修正/画质阴影）+ 全局系数，
`generate(hour, weather, tier)` 同一公式导出全部预设；
`validateAll()` 对 24h×5天气×4档=480 预设批量校验
（爆白上限、预算守恒、曝光增益、IBL 上限、灯笼地面照度、夜空亮度、
阴影对比 0.12..0.55、近级联 texel、级联分割递增、水面粗糙/耀斑、SH 系数），
另含黄昏单调、雪天压暗跨格检查。改效果只改表/系数后重跑生成器+测试。

关键拆分：旧环境预算按 IBL 68% / 弱补光 18% / 余量回补太阳或月光，
正午 IBL=29920（≈Filament 默认 30000 lux），总有效照度与旧表逐格相等。
阴影：practical 级联分割 lambda=0.65，constantBias=近级联 texel/2 钳制，
normalBias 按 mapSize，夜里月光投影仅 HIGH/ULTRA（管线字段 moonCastShadow）。
水面：粗糙度/法线/流速/alpha 随天气表，反射色=深水色与天空色菲涅尔混合
（夜里自动变暗），roughnessFactor=目标粗糙/PbrAtlas WATER 0.18。

## 接入步骤（整合者执行，本目录不推送）

1. `src/LightingPipeline.kt` 放入 `wan-shi-android/app/src/main/java/com/wanshi/game/render3d/`
   （包名已对齐）；`test/LightingPipelineTest.kt` 逻辑搬进 JUnit 或保留 main 门禁。
2. 对 `VillageFilamentController.kt` 应用 `VillageFilamentController.patch`
   （基于 dc03e0c 版生成，HEAD 已推进，应用前先 rebase 核对 updateSun/start 段）：
   IBL（irradiance+radiance 2-band SH）替代环境方向光大头、ShadowOptions
   吃管线分割/bias、月光夜投影、teardown 销毁 IndirectLight。
   注意：`cascadeSplitPositions`/`destroyIndirectLight`/`irradiance(2,FloatArray)`
   按 Filament 1.65 Java API 写，未在本机 Android 编译验证（隔离目录无完整工程），
   整合时以 CI 编译为准；若字段名有出入只改 patch 不改管线。
3. 水面独立资产（VillageMesh 侧，示意代码见下）：基础网格两处河面平面
   改为只留河床深色底，另建 `buildWater(spec, centerZ, widthM)` 分段平面
   （段宽=图集重复 4m，forceTile=PbrAtlas.WATER，顶点色=spec.reflectColor），
   `toGlb` 增加可选参数 roughnessFactor/normalScale/alpha 写入材质 JSON；
   控制器按 hour/weather 变化重建水资产（同 sky 重建节奏），
   每帧沿河流方向平移 `(tSec*flowSpeedMs) % 4f` 米实现流动（段宽=重复尺寸，
   回绕无缝；河面长度两端各加长 4m 防露边）。castShadow=false，receive=true。
4. 跑生成器出表存档 + 单测 + 模拟器三时段（正午/19时/22时）截图对照
   `generated/validation-report.md` 关键格，再进热更新。

## 水面示意代码（VillageMesh 内新增，未验证编译）

```kotlin
fun buildWater(spec: LightingPipeline.WaterSpec, centerZ: Float, widthM: Float,
               lengthM: Float = 348f): ByteArray {
    val m = Mesh(); m.forceTile = PbrAtlas.WATER
    val seg = PbrAtlas.repeatM(PbrAtlas.WATER) // 4m，与流动回绕对齐
    var x = -lengthM / 2
    while (x < lengthM / 2) {
        m.plane(x + seg / 2, 0.02f, centerZ, seg, widthM, spec.reflectColor)
        x += seg
    }
    return toGlb(m, alpha = spec.alpha, detail = true,
        roughnessFactor = spec.roughnessFactor, normalScale = spec.normalScale)
}
```

`toGlb` 材质 JSON 相应改：`"roughnessFactor":$roughnessFactor`、
`"normalTexture":{"index":2,"scale":$normalScale}`（默认 1/1 保持旧行为）。

## 未完成/风险

- 未做 Android 全量编译与真机/模拟器截图（隔离目录、无完整工程副本施工权）；
  证据图为 Blender Cycles 按管线参数的近似渲染 + 参数曲线，非 Filament 实机图。
- IBL 只有 SH 辐照度+radiance，无 cubemap 反射贴图：水面反射是天空色近似，
  不是真实倒影；要真倒影需 cmgen 环境 KTX 或平面反射，后续批次。
- 植被层 cast=false 未改（树影缺失）：开投影的 draw/shadow pass 成本需实测后再定档。
- SkyWeather.sunDim 仍在控制器叠加太阳（天气压暗双通道），管线预算守恒
  按 sunDim=1 口径；整合时确认阴雨雪雾 eff 只降不升（校验器雪天已覆盖）。
