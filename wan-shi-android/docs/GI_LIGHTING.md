# 光照线：全局光照 / IBL / 烘焙 / SSAO / 阴影 / 昼夜连续渐变（2026-12-18 青鸾光照线）

## 根因（天突然黑）
1. `NightLighting.params(hour:Int)` + `updateSun` 整点调用：天空/太阳/曝光一帧整档切换。
2. `SkyWeather.sky` day/dusk/night 三档色：16:30/19:30/05:00/07:00 天幕跳色。
3. 天空穹顶整点重建：日月位置一帧跳；天空盒每小时新建不 destroy（泄漏）。
4. 无 IBL：44000 无影方向光硬顶环境光，背光面死灰、阴影对比被冲没。
5. SSAO 只开开关走引擎默认参数；阴影无级联分割/bias 规格。

## 本批接入（Filament 真光源，预算守恒）
- `render3d/GlobalIllumination.kt`（新）：连续时间参数管线。太阳高度角驱动、
  关键帧 smoothstep + 强度对数插值；环境预算拆 IBL 68%（2-band SH，
  天空色+地面暖灰反弹）/ 弱补光 18% / 余量回补主光，正午 eff=100000、
  夜 ≤30% 不变，不爆白不死黑。含 SSAO/阴影分档规格、烘焙规格、
  `validateAll()` 连续性+预算门禁（1440 分钟×5 天气）。
- `VillageFilamentController.updateLighting`：每帧按 `Frame.hourFloat`
  节流（>0.004 游戏小时）连续驱动太阳 SUN（投影）/月光/IBL
  `IndirectLight.irradiance(2, SH)`/补光/灯笼点光/曝光/天空盒色；
  IBL 与天空盒色差超阈才重建并 destroy 旧句柄。SSAO 全参数按档
  （半径/bias/power/intensity/resolution/bilateral/quality）；
  太阳阴影加 practical 级联分割 + constant/normal bias。
  穹顶重建粒度整点→0.25 游戏小时；删除 updateSky 里 sunDim 双重压暗。
- `SkyWeather.sky`：天幕色关键帧连续插值，锚点色与旧三档一致。
- `tools/gi-lighting/bake_lightmap.py`：静态烘焙（AABB 半球遮挡 AO +
  一次反弹顶点乘子；UV2 就绪后切 8px/m 2048 lightmap 图集）。
- `GlobalIlluminationTest`：连续性/天幕连续/IBL-SSAO-阴影规格门禁。

## 样本证据（参数可视化，非真机截图）
- 六时段 Blender Cycles 样本、24h 曲线、烘焙 AO 热力图：
  `~/workspace/your_files/gi-lighting/`（gi-day-night-samples.png 等）
- 门禁实跑：GI VALIDATE PASS；黄昏 eff/10min 68486→22668 单调渐暗；
  天幕色最大跳变 0.0142/min；烘焙样本 285 点 AO 0.619–1.000。

## 未完成 / 待验收
- 未进包未升版（等主线整批出包热更新）；模拟器黄昏序列截图
  （17:30/18:00/18:30/19:00/19:30 天空亮度单调）与真机判定仍缺。
- IBL 无 radiance cubemap（镜面真倒影需 cmgen KTX，后续批）；
  烘焙顶点乘子未接 VillageMesh（需图纸 AABB 导出接线）；
  MEDIUM 档 SSAO 规格已备但 QualityProfile 仍关（开需帧率实测）；
  月光投影未开（防白天无谓阴影图开销）。
