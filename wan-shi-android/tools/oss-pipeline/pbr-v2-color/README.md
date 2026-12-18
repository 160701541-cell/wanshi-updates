# PBR v2 颜色加深 + 磨损管线 + CC0（任务A，未推送）

工作目录 `~/workspace/wanshi-pbr-v2-color/`，未改共享目录、未推送。
对比图在 `~/workspace/your_files/pbr-texture/`：
`pbr-v1-vs-v2-color.png`、`pbr-wear-new-vs-old.png`、`pbr-atlas-v1-v2-cc0.png`。

## 1) 淡因量化（实测，非猜测）

| 因素 | 量化结果 | 占比判断 |
|---|---|---|
| **顶点色色彩空间错误（主因）** | 色板 hex/255 是 sRGB 数值直写 `COLOR_0`，glTF 规范 `COLOR_0` 为 linear，Filament 按 linear 解释再编码回 sRGB。草绿饱和 0.60→0.34、朱漆 0.74→0.46、黛瓦明度 V 0.34→0.51、河水 0.54→0.29 | 饱和约砍半，最大头 |
| albedo 明度乘顶点色 | v1 图集均值明度 0.75~0.96（近白），16 格中 6 格纯灰零色偏（灰泥/青砖/石板/夯土/布/通用），其余色偏通道差仅 ~0.09；乘完只把饱和从 0.34 拉回 ~0.41（草绿） | 补不回主因损失，缝隙灰还稀释饱和 |
| 顶点色板本身 | 青砖 0.16、石板 0.09、灰泥 0.13 本就低饱和（美术圣经灰调），错误色彩空间下再砍半到 0.08/0.04/0.06 | 灰调材料最显“没颜色” |
| 色调映射/曝光 | 本地目录无 Filament View/ColorGrading 代码，**未核实**。Filament 默认 ACES 会再压高光饱和；接入后若整体偏暗应调曝光，不要把颜色改回去 | 待整合方核对 |

模拟口径：光照=1、无色调映射，纹理按 sRGB 解码、顶点色按上表两路计算。真机光照/ACES 下绝对值会变，v1/v2 相对差不变。

## 2) 管线（生产工具，不是手搓）

```
materials-params.json（唯一事实源：16格 pattern/repeatM/rough/normalStr/
  hueDeg/tintSat 色偏、contrast/gamma 明度曲线、ao、targetMean、satBoost、
  wear 磨损敏感度、wearHueDeg/wearSat 磨损色 + 5 档 wearProfiles）
  -> tools/gen_pbr_params.py（校验门禁：参数范围/16格齐全/tint通道差/
     深色材料层次/wear档位升序，不过非零退出）
  -> src/PbrParams.kt（生成表，禁止手改）
  -> src/PbrAtlas.kt（通用引擎批量产 16 格 albedo/normal/MR）
```

改颜色只改参数表重跑生成器；本轮已实演两轮参数调优（饱和增益、tintSat、targetMean、磨损强度）。

引擎三件套：
1. `deepenVertexColor(srgb, tile)`：绕亮度按 `globalSatBoost × tile.satBoost` 提饱和 → sRGB→linear 写 `COLOR_0`。显示饱和恢复并略超设计值：草绿 0.34→0.66（设计 0.60）、朱漆 0.46→0.78（设计 0.74）、青砖 0.08→0.19（设计 0.16），给 ACES 留余量。
2. albedo 明度管线：S 曲线对比 → gamma 暗部加深 → 高度 AO 烘焙 → 归一化到 `targetMean`；色偏乘子由 hue/sat 参数 HSV 换算。
3. AO 写进 metallicRoughness 图 **R 通道**，材质加 `occlusionTexture` 同图读 R（roughness 读 G 不冲突）。图集 256→512（每格 128px，参数 `tilePx` 可一键回 64）。

### 磨损度 wear（0~1）
实际磨损 = 档位 × 材料敏感度。档位按年龄/贫富/使用频率：新宅富户 0.08 / 殷实维护 0.35（默认）/ 高频使用 0.65 / 旧宅贫户 0.82 / 废弃 1.0。
`albedoPngForWear(profileWear)` / `metallicRoughnessPngForWear(...)` 批量产变体并缓存。
效果全参数化：褪色（tintSat 随 wear 衰减）、污渍斑块（低频噪声 + 磨损色：黛瓦苔痕 hue110 / 通用锈蚀 hue22 sat0.45 / 墙面污渍）、划痕（高频细纹提亮）、剥落（高处掉皮露白、低处缝隙积垢）、越旧越粗糙 + AO 越强。
门禁实测：wear=0 恒等；黛瓦污渍量随 5 档单调递增（7.1→42.8→110.3→165.3→237.7）；5 档图集互不相同。
接入建议：按建筑 wealth/age 选 3 档变体（新/中/旧）共享，不要每栋一档（每档 albedo 200~333KB）。

### 验证证据
- `tools/gen_pbr_params.py`：GATE PASS 16 格，报告 `out/params-gate-report.json`。
- kotlinc 真编译 `PbrParams.kt+PbrAtlas.kt+test/Main.kt` 并运行：归类 14 项与 v1 一致、sRGB 锚点、8 色饱和回归、tint 通道差、磨损单调/缓存、三图 PNG 有效，**ALL PASS**。
- JUnit 版 `test/PbrAtlasV2Test.kt` 供入仓（本地无 JUnit jar，未真跑 JUnit 本体；harness 覆盖同一断言）。
- 体积：albedo 231KB / normal 255KB / MR 148KB（维护档，512 图集）。v1 三图约 190KB 量级、v2 约 634KB，**每份 GLB 内嵌一份**，建筑部件多时重复占内存——整合时建议共享纹理或 `tilePx` 回 64（参数一键）。

## 3) 接入补丁（整合方执行，本任务未改共享代码）

1. 拷入 `src/PbrAtlas.kt`、`src/PbrParams.kt`、`materials-params.json`、`tools/gen_pbr_params.py`；旧测试 `SIZE==256` 改 512。
2. `VillageMesh.Mesh.v()` 单点改顶点色（天空/人物同走此路，一并修正）：
   ```kotlin
   val t = if (forceTile >= 0) forceTile else PbrAtlas.tileForColor(color)
   val deep = PbrAtlas.deepenVertexColor(color, t)
   col.add(deep[0]); col.add(deep[1]); col.add(deep[2]); col.add(1f)
   ```
   注意只转一次：`c()/shade()/mix()` 保持 sRGB 空间运算，不要在色板处再转。
3. `toGlb` 材质 JSON 加 `"occlusionTexture":{"index":1,"strength":0.85}`（与 metallicRoughnessTexture 同 index=1）。
4. 按建筑新旧选磨损档：`PbrAtlas.albedoPngForWear(profileWear)` 替换默认 `albedoPng`（MR 同档）。
5. 真机复核曝光/ACES：若整体偏暗调 View 曝光，不要回滚色彩空间修正。

## 4) CC0 高清贴图（详见 CC0_SOURCES.md）

ambientCG 与 Poly Haven 均为 CC0 1.0（可商用、可再分发、无需署名），有免 key API。
已下载小样验证可达：Poly Haven `grey_roof_tiles_02`、`wood_planks` 1K diffuse JPG，
字节数与 API 完全一致（402212 / 609525），1024×1024，sha256 见 CC0_SOURCES.md。
ambientCG `Planks037A_1K-JPG.zip` HEAD 验证 200、5823702 字节（未整包下载）。

按格替换图集的正确姿势（重要）：
- CC0 diffuse **自带真实颜色**（木板均值 RGB 0.47/0.35/0.22、饱和 0.53），不能再乘饱和顶点色，否则双重上色。两条路线：
  A. **去色路线**（兼容现有顶点色体系）：管线把 CC0 图转明度+轻微色偏、归一化到该格 `targetMean`，法线用 nor_gl、粗糙度用 Rough、AO 用 AO 图打包进 MR 的 R/G 通道，逐格替换程序化纹样。顶点色/磨损/归类全不用改。
  B. **真色路线**：该格顶点色改近白、颜色全由贴图给；但同格多色（朱漆/布匹共用 CLOTH 格）会冲突，只适合木/瓦/砖/石/草等单色材料格。
- 形制警告：`grey_roof_tiles_02` 是西式石板瓦片，不是中式筒瓦垄形；直接上屋顶形制不对。瓦格优先 ambientCG `RoofingTiles013A` 一类圆弧瓦，或只取其明度肌理走 A 路线。
- **二进制入仓限制**：1K JPG 单图 0.4~0.9MB、一套 4 图约 2~4MB、5 种材料 10~20MB；PNG 版单图 5MB+ 不可取。仓库若限二进制，应：只入仓管线脚本+参数（下载 URL+sha256 锁定，CI/本地构建时拉取生成图集），或把处理后的 512 图集 PNG（约 0.6MB）入仓/走热更新资产。不要把原始 1K/2K 全套塞进 git 历史。

## 未完成
- 未接入 VillageMesh/未出包/未真机验证（任务限定只在 v2 目录）；曝光与 ACES 未核实。
- CC0 只下 2 张 diffuse 小样验证，法线/粗糙/AO 未下、去色打包工具未写（方案已定，见上 A 路线）。
- JUnit 本体未真跑（harness 同断言已跑通）。
