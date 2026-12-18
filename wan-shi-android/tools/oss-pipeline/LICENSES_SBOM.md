# 许可证登记 SBOM（生产工具，2026-12-18）

口径：工具/资产用前先登记；社区许可证不混称纯开源；权重与大资产不入仓。明细见 `tool_registry.json` 与 `OSS_TOOL_SELECTION_2026-12-18.md`，正式商用前再读原文。

| 组件 | 用途 | 许可证 | 入仓形态 |
|---|---|---|---|
| Blender Geometry Nodes + bpy | 程序化生成主力 | GPL（产出模型/GLB 归项目；发布插件须 GPL 兼容） | 仅自写脚本 |
| Godot 4.4.1 | 预览/验收 | MIT | 不入仓 |
| gltfpack/meshoptimizer、glTF-Transform、xatlas、trimesh | GLB 后处理/UV/校验 | MIT | 不入仓 |
| Instant Meshes / pyinstantmeshes | 重拓扑 | BSD-3-Clause | 未装，未入仓 |
| TripoSR | 图生 3D | MIT（代码+权重） | 权重不入仓，未本地实跑 |
| TRELLIS/TRELLIS.2 | 图生 3D 质量档 | MIT（子模块/DINOv3 另查） | 云端用，权重不入仓 |
| Hunyuan3D 2.1 | 图生 3D | 腾讯社区许可证（排除 EU/UK/KR，>100 万 MAU 另授权） | 慎用，不入仓 |
| Stable Fast 3D | 图生 3D | Stability 社区许可证（<$1M 收入、注册、gated 权重） | 备选，不入仓 |
| Meshroom/AliceVision | 摄影测量 | MPL-2.0 | 暂缓，不入仓 |
| Houdini / Unity | 对照 | 专有 | 不用 |
| ambientCG / Poly Haven 贴图 | PBR CC0 来源 | CC0 1.0（Poly Haven logo/站点文本除外） | 只登记来源/参数，原图不入仓，见 `pbr-v2-color/CC0_SOURCES.md`、`item-tool/cc0_sources.json`、`item-tool/OPEN_ASSETS.md` |
| MakeHuman / MPFB | 人物/脸部 | 资产 CC0、代码 GPL 系（接入时逐项核原文） | 第三方代码/资产不 vendoring 入仓；本地 `.part` 未下完 |
| motion-design / muse-video / muse-video-prompt / stickman-video-director 技能 | 视频剪辑/动效 | MIT（各技能目录 LICENSE 为准） | 已在 `docs/skills/`，不重复推 |
| gamedev-input/performance/procedural-gen 技能 | 输入/性能/程序化 | Apache-2.0 | 已在 `docs/skills/`，不重复推 |
| 本目录自写脚本与参数表 | 万世生产工具 | 项目自有 | 脚本/参数/文档入仓 |
