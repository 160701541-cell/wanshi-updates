# 我的世界材质包/光影包适配研究与第一批施工（青鸾 2026-12-18）

用户原话：现在所有东西都是白模没材质包没纹理，光影什么的，
能不能适配我的世界那些材质包光影包纹理包啥的。

## 结论先行

不能直接套，但能等价实现，且第一批已施工：

- **材质包/纹理包（Java 资源包）**：格式是 zip 目录 +
  `pack.mcmeta` + `assets/minecraft/textures/block/*.png`（物品在
  `item/`），同名路径覆盖原版。PBR 扩展走 labPBR 约定：同名
  `_n.png` 法线图、`_s.png` 高光图（通道打包平滑度/F0/孔隙/自发光），
  部分包带 `_e.png` 自发光。基岩版是另一套：`manifest.json` +
  `texture_set.json`，MER 图 R=金属度 G=自发光 B=粗糙度。
  两套通道语义不同，不能无损互转。
- **光影包**：本质是给 Iris/OptiFine 执行的 GLSL 程序集
  （gbuffers/composite/final 等），依赖 Minecraft 自己的渲染管线、
  G-buffer、方块 ID、阴影贴图约定。塞不进 Android Filament；
  只能借鉴效果思路（阴影/雾/水面/色调映射），用 Filament 的
  材质、光源、天空与后期重新实现。Iris 本体 LGPL-3.0，
  OptiFine 许可封闭；两者都不等于包内每个光影包可再分发。
- **许可证红线**：Mojang 原版贴图版权归 Mojang；绝大多数第三方
  材质包/光影包禁止再分发或各有限制。把现成包打进《万世》APK
  分发 = 侵权风险，不能做。可走的路只有两条：
  1. 原创/程序化生成贴图（本批路线，零许可证风险）；
  2. CC0 素材库（ambientCG、Poly Haven 均为 CC0，可商用可再分发，
     入库时仍登记来源与日期），按美术圣经统一色板尺度后使用；
  3. 未来可做「用户自备资源包导入器」：玩家自己提供 zip，
     本地解析 labPBR 通道映射到万世材料格，不随 APK 分发。

## 白模根因（核实）

仓库里早有纹理资产（`assets/textures/building_*.png` 等），但只被
Compose/Canvas 侧 `AssetPack.kt` 读取，Filament 主场景从没消费。
`VillageMesh.toGlb()` 此前只有 POSITION/NORMAL/COLOR_0/indices，
单材质 `roughnessFactor=0.9` 全场景统一，没有 TEXCOORD_0、
没有 baseColorTexture——纯顶点色平面就是白模感的直接原因。

## 第一批施工（本提交）

- 新增 `render3d/PbrAtlas.kt`：原创程序化 4x4 PBR 图集
  （256x256，每格 64px 一种材料：白灰泥/青砖/黛瓦/茅草/木板/
  青石板/土路/草地/叶簇/夯土/布料/水面/雪/田垄/树皮/通用颗粒），
  与 `tools/pipeline/materials.json` 的 pattern/scale_m/rough 口径对齐。
  三张图：albedo 明度肌理（乘顶点色，色相不变）+ 法线图
  （高度 Sobel 推导，OpenGL 约定）+ metallicRoughness
  （G=粗糙度按材料分档、水面 0.18 出镜面，B=金属度 0）。
  纯 Kotlin PNG 编码，确定性生成，字节全进程复用。
- `VillageMesh.Mesh` 增加 UV 与材料格：按顶点色语义归类材料
  （青砖低饱和蓝灰不误判成水等，单测守），世界空间投影 UV；
  大面（墙/屋面/地面）按纹理重复尺寸细分守肌理尺度，
  细分封顶守三角预算。人物强制布料格。
- `toGlb()` 嵌入三图 + TEXCOORD_0，材质走 glTF PBR 三通道；
  accessor 顺序保持旧序在前兼容旧解析器。天空/雾/降水不挂纹理；
  人物分部件第一批不内嵌图集（部件多、NPC 多，重复占显存，
  UV 已备，待共享材质批）。
- 顺手修复 HEAD 编译错误：曝光批把 `FIELD_A` 声明写进了
  SNOW 行尾注释里，整行被注释吞掉，VillageMesh 编译不过。

## 验收证据

- kotlinc 真编译 + JUnit `PbrAtlasTest` 4 测全绿（归类/图集/
  GLB 三通道/三角预算/天空人物不挂图）。
- 三角数 105192 → 118282（预算 120000 内）；图集三图合计
  约 170KB/GLB；生成耗时约 1.7s（基线同量级）。
- Blender Cycles 真渲染村落 GLB（base+16 建筑）截图：
  瓦纹、石板广场、木纹、砖砌井台、茅草顶均可见肌理；
  草地大面仍平（地面细分封顶，纹理尺度被放大）、主街石板偏粗、
  粉色棚顶是既有顶点色问题——如实记未完成，不称达标。
- 未做：Filament 真机/模拟器截图（等出包批）、人物衣料纹理上身、
  自发光（灯笼 emissive）、CC0 高清贴图替换程序化图集、
  用户自备资源包导入器、光影效果（阴影质量/水面反射/雾）专项。

## 下一批建议

1. 共享材质：控制器侧单份图集纹理 + material override，
   人物/植被全挂纹理且不重复占显存；或 matc 编译 .filamat
   走 triplanar 世界空间采样，根治大地面纹理尺度。
2. ambientCG/Poly Haven CC0 贴图按材料格替换（青砖/黛瓦/木纹
   优先），入库登记来源，统一色板防拼贴。
3. 灯笼/窗光 emissive 通道 + 夜光联动；水面法线流动。
4. 用户自备 Minecraft 资源包导入器（labPBR 通道拆解映射），
   只本地使用不分发，导入界面明示许可证风险。
