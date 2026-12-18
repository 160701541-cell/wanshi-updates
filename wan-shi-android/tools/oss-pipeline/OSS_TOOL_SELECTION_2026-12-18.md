# 万世开源生产工具全套选型（2026-12-18 实查）

## 一句话结论
开源生产工具有，而且成套。**本机现在就能跑的主力是 Blender Geometry Nodes + bpy 无头脚本 + Godot + gltfpack/gltf-transform/KTX**（已装已验，GN 散布实跑出 GLB+渲染图）。AI 图生 3D（TRELLIS/Hunyuan3D/SF3D/TripoSR）许可证各异、且**本机无 GPU、内存 7.8GB，本地跑不了像样的**，只能走免费云端 GPU 或以后有卡再本地；其中许可证最干净的是 **TripoSR（MIT）与 TRELLIS/TRELLIS.2（MIT）**，Hunyuan3D 与 SF3D 是社区许可证有附加条款，不能当纯开源用。

## 本机实测条件（2026-12-18）
- CPU 4 核，内存 7.8Gi（可用约 1.3Gi），磁盘余 132G，**无 NVIDIA GPU、无 /dev/dri**。
- 已装已验：Blender 4.2.9 LTS（默认）+ 5.3.1、Godot 4.4.1、gltfpack 0.22、gltf-transform 4.5.1、KTX 4.3.2（`~/workspace/toolchain/TOOLCHAIN.md` 登记）。
- 实跑证据：`gn_scatter_proof.py` 用 Geometry Nodes 在地面 Poisson 散布实例、Realize、导出 GLB（303KB）+ Cycles CPU 渲染 PNG，全程无头约 38 秒。图：`wanshi-oss-pipeline/out/gn_scatter.png`（只是工具通路证明，美术粗糙不冒充成品）。

## 逐个工具：许可证 / 本地可跑性 / 万世用途 / 裁决

| 工具 | 干什么 | 许可证 | 硬件要求 | 本机 | 裁决 |
|---|---|---|---|---|---|
| Blender Geometry Nodes + bpy | 程序化建模/散布/实例化/批量生成、UV、材质、骨骼、渲染验收 | GPL（源码 v2+，二进制 v3；Cycles Apache-2.0）。**做出的模型/GLB 归我们**，插件若发布须 GPL 兼容 | CPU 可跑，Cycles CPU 慢但能验图 | ✅ 已装双版本，实跑通 | **主力生产工具**：建筑/植被/物品/地形散布全走参数表→GN/bpy→GLB |
| Houdini（对照） | 工业级全节点程序化/VFX 模拟 | 专有。Apprentice 免费但**非商用+水印**；Indie 约 $299/年（收入 <$100K） | CPU/GPU 均可 | ❌ 没装、不能商用免费版 | **不用**。替代 = Blender GN + Sverchok（开源参数插件，Grasshopper 式）+ 自写 bpy 生成器。万世不需要 FLIP/Pyro 级模拟 |
| Godot 4.4.1 | 程序化场景预览、快速验收、空间版原型 | MIT，做的游戏归我们，无分成 | CPU 可跑，headless 可用 | ✅ 已装 | **预览/验收层**，不替代 APK 的 Filament；参数同一份 JSON 两边消费 |
| Unity | 程序化（C#）、资产商店 | 专有。Personal 免费（收入/融资 ≤$200K），Pro 约 $2,310/席/年 | 需账号/编辑器，体积大 | ❌ 没装 | **不用**。闭源+账号+收费门槛，与免费路线冲突；程序化能力 Godot/Blender 已覆盖 |
| Meshroom / AliceVision | 照片摄影测量：多张照片→带纹理网格 | MPL-2.0，商用允许（改源码文件级 copyleft） | 完整稠密重建需 NVIDIA CUDA（CC≥5.0）；无卡只有 Draft Meshing 粗模；Meshing 建议约 32GB 内存 | ❌ 无 GPU、内存不够 | **暂缓**。以后拍真实古建/器物照片扫描时走云端 GPU；现在不接 |
| Instant Meshes | 自动四边面重拓扑（扫描/AI 高模→可 UV 可蒙皮低模） | BSD-3-Clause，商用允许 | CPU，C++/TBB；上游 2022 后少更新；有 pyinstantmeshes Python 绑定（BSD-3） | ⚠️ 未装，CPU 可编译/装绑定 | **接入后处理**：AI/扫描高模进游戏前重拓扑。先试 pyinstantmeshes，装不上再源码编译 |
| TripoSR | 单图→3D（顶点色，可烘纹理出 GLB） | **MIT（代码+权重）**，商用无上限无地域限制 | 官方约 6GB VRAM；有 CPU fallback；权重约 1.68GB | ⚠️ 无 GPU，CPU 理论可跑但本机内存紧、会很慢，未实测不宣称 | **AI 首选（许可证）**。本地先小图 CPU 试跑计时，不行走免费云端；产出必须再过重拓扑+UV+PBR 后处理 |
| TRELLIS / TRELLIS.2（微软） | 单图→高质量网格/高斯，2 代出 PBR GLB（贴图至 4K） | **MIT（代码+权重）**；注意个别子模块/DINOv3 编码器另有条款，接入时逐项登记 | v1 官方 ≥16GB VRAM，TRELLIS.2 ≥24GB（A100/H100 验证） | ❌ 本机跑不了 | **质量天花板、云端用**。免费云端 GPU（HF Spaces ZeroGPU 官方 demo 等）批量生关键资产，下载 GLB 回本地后处理；账号/额度待核实，不承诺 |
| Hunyuan3D 2.1（腾讯） | 单图→形状+PBR 纹理，质量强 | **腾讯社区许可证，非 OSI 开源**：排除欧盟/英国/韩国，月活 >100 万须另行授权 | 形状约 10GB、纹理约 21GB、合计约 29GB VRAM | ❌ 本机跑不了 | **慎用**。国内免费测试可试，但地域+月活条款是长期雷；能用 TRELLIS/TripoSR 就不用它做主力资产 |
| Stable Fast 3D（SF3D） | 单图→UV 展开带纹理低模 GLB，去光照 albedo+材质参数 | **Stability 社区许可证**：年收入 <$100 万免费商用但须注册，超限须企业授权；权重 HF gated 需接受条款 | 约 6GB VRAM，CPU fallback | ⚠️ 无 GPU，未实测 | **备选**。输出形态最贴游戏（UV+PBR），但许可证+gated 不如 TripoSR 干净；用前先注册登记 |
| xatlas / trimesh / meshoptimizer(gltfpack) / glTF Transform | UV 展开打包 / 网格校验修复 / 简化 LOD 压缩 / GLB 处理 | 均 MIT | CPU | ✅ gltfpack、gltf-transform 已装；xatlas/trimesh 待装 | **后处理标配**：AI/扫描模型→重拓扑→xatlas UV→PBR 图集→gltfpack LOD/压缩→KTX 纹理 |

## 选型接入万世管线（分工，不手搓）

```
参数表/图纸（materials.json / city_plan / characters.json / item_params.json，已有）
        │
        ├─ A. 程序化生成（本机主力，CPU）：
        │    Blender GN + bpy 批量生成建筑/植被/物品/人物部件 → GLB
        │    Godot 同参数预览验收
        │
        ├─ B. AI 生成（云端 GPU，本地后处理）：
        │    参考图 → TRELLIS.2（质量）/ TripoSR（MIT 批量）→ GLB 高模
        │    → Instant Meshes 重拓扑 → xatlas UV → PBR/磨损图集 → gltfpack LOD
        │
        ├─ C. 扫描（以后）：Meshroom 照片扫描 → 同 B 后处理
        │
        └─ 统一门禁：面数/DrawCall 预算、尺寸比例、许可证登记（SBOM）、
             Blender 多角度渲染图 + Filament 模拟器截图，双图判定才进包
```

铁律：
1. **许可证先行**：每个工具/模型/资产登记许可证再用；社区许可证（Hunyuan/SF3D）单独标注条款，不混进 MIT 资产包宣称开源。
2. **AI 产出不是成品**：图生 3D 背面是猜的、拓扑乱、比例不准，必须过重拓扑/UV/尺寸校准/磨损/LOD 才进游戏。
3. **本机只做 CPU 能做的**：GN 程序化、后处理、渲染验收；AI 生成走免费云端，额度/账号没核实前不承诺产能。
4. **参数一份、两边消费**：同一 JSON 驱动 Blender 生成与 Kotlin 运行时落位，禁止两边各写一套。

## 未完成 / 待核实（如实）
- TripoSR/SF3D 本机 CPU 实跑未做（内存紧），速度与成败未知，下一步小图试跑计时。
- Instant Meshes / xatlas / trimesh 未安装验证。
- 免费云端 GPU（HF Spaces/Kaggle/Colab）账号与额度未核实，TRELLIS 云端批量产能未验证。
- GN 证明图美术粗糙，仅通路证据；建筑/人物/物品的 GN 生成器本体由并行施工线做。
- 本报告许可证信息来自 2026-12-18 网络实查（官方仓库/README/许可证文本转述），正式商用前须再读原文登记。
