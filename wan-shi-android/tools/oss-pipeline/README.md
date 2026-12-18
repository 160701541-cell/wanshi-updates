# 万世生产工具登记（oss-pipeline）

2026-12-18 全技术同步：只入仓脚本/参数表/文档/许可证登记，不入仓大二进制、模型权重、贴图原图、GLB/OBJ 产物（按参数+脚本在本地/CI 再生成）。

## 本目录新增
| 路径 | 内容 | 状态 |
|---|---|---|
| `tool_registry.json` + `OSS_TOOL_SELECTION_2026-12-18.md` | 开源生产工具选型与登记（Blender GN 主力、Godot 预览、TripoSR/TRELLIS 云端、Hunyuan/SF3D 社区许可证慎用） | 已实查，本机 GN 实跑通 |
| `gn_scatter_proof.py` | Blender Geometry Nodes 散布无头证明脚本 | 实跑出 GLB+渲染（产物不入仓） |
| `pbr-v2-color/` | PBR 材质参数表、CC0 来源、生成/对比脚本、门禁报告 | 参数层，未宣称进包画面达标 |
| `pbr-v2-light/` | 光影预设（高档）、验证报告、接入说明、证据渲染脚本 | 参数层，接入见 `integration/APPLY.md` |
| `char-tool/` | 人物参数表 `characters.json`、种子生成器、Blender 人物工具、脸部生成脚本、样本参数/统计 | 样本验证版，未接 Filament 蒙皮骨骼 |
| `item-tool/` | 物品参数表、生成/纹理/CC0 拉取/GLB 校验脚本、开放资产登记 | 2D/参数样本为主，未全接真 3D 进包 |
| `oss-items/` | OSS 物品线脚本与参数（CC0 贴图原图不入仓，按脚本拉取） | 完成部分 |
| `oss-village/params.json` | OSS 村落/建筑参数 | 完成部分 |
| `LICENSES_SBOM.md` | 许可证登记 SBOM | 见该文件 |

## 已在仓、核对登记不重复覆盖（2026-12-18 读回 main 核对）
- 视频剪辑/动效技能：`wan-shi-android/docs/skills/` 下 `motion-design/`、`muse-video/`、`muse-video-prompt/`、`stickman-video-director/`（及 gamedev-input/performance/procedural-gen）已在仓，本次不重复推。
- 图纸材料生产线：`wan-shi-android/tools/pipeline/`（settlement.py、city_plan.py、production_line.py、materials.json、palette.json、vegetation_preview.py 等）与 `docs/MATERIAL_AND_CITY_PLAN.md`、`docs/SETTLEMENT_PLAN_V1.md` 已在仓。
- 程序化世界：`docs/PROCEDURAL_WORLD_PG0_PG3.md` 已在仓（PG0–PG3，未接渲染/玩法消费）。
- NPC 动作/气泡、曝光：已进主线代码与提交历史（如气泡换行防重叠、夜曝光预算），本次不另推副本。
- 植被：`tools/pipeline/vegetation_preview.py`、`docs/skills/vegetation-tool-task.md` 已在仓；GN 散布证明见本目录。

## 未完成/未入仓（如实）
- `wanshi-oss-char` 本地只有未下完的 MakeHuman 系统资产包（`.part`）与空目录，无完成脚本，未入仓；MPFB/MakeHuman 第三方代码与资产不 vendoring 入仓，用时按 `LICENSES_SBOM.md` 拉取登记。
- AI 图生 3D 权重（TripoSR/TRELLIS 等）不入仓；本机无 GPU，未本地实跑。
- char/item 工具产物（OBJ/PNG/GLB）与 CC0 贴图原图不入仓。
