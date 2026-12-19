# 民居垂直切片视觉验收档案（待验收）

资产: house_minju_slice（Blender 工程 build_house.py 程序化建模 + Kenney CC0 家具）
尺寸: 面宽 7.2m / 进深 5.4m / 墙高 3.0m / 台基 0.45m / 脊高 5.25m / 门洞 1.2x2.1m
材质: 白灰泥墙 / 深木梁柱 / 青瓦屋面 / 石台基 / 纸窗(夜发光) / 红柱灯笼，PBR 粗糙度见台账
室内: 床/桌椅/衣柜/灶台/水缸/书案/地毯（Kenney Furniture Kit CC0）
碰撞: HouseSlice.kt 墙段 AABB（门洞可通行、窗下墙阻挡、家具占地），单测 HouseSliceTest
交付链: assets-archive/models/house.glb.b64 -> Gradle decodeHouseAsset ->
  generated/houseAssets/models/house.glb -> APK assets/models/house.glb ->
  VillageFilamentController.loadAssetFile 真加载（logcat: Wanshi3D loaded assets/models/house.glb）
门禁: tools/asset_gate.py 对真实 APK 校验，必需资产缺失阻断构建

## 证据槽位（缺失如实标记，不冒充合格）
- [x] Blender 昼外景 / 夜外景 / 昼内景渲染（house-slice-c/preview，外部渲染非游戏画面）
- [ ] Blender 夜内景 / 入口视角
- [ ] 游戏内真实 APK 截图（近景/室内/昼夜）——待模拟器/真机
- [ ] 真机帧率/内存
- 状态: 待验收。档案建成 != 模型合格，GLB 进包 != Filament 加载合格，
  编译成功 != 实机通过。外部视觉验收前不批量生产第二栋。
