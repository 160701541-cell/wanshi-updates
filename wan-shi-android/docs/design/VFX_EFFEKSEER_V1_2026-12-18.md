# 五行·灵气入体 Effekseer 工程 v1 — 2026-12-18

> 豆包｜配套 WebGL 样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
> 打包：`wan-shi-qi-infusion-effekseer-v1.zip`（工程 + 贴图 + 生成脚本）

## 1. 交付物
- `effekseer/qi_infusion_{jin,mu,shui,huo,tu}.efkproj` — 五行 5 个 Effekseer 工程（XML，Effekseer 1.80.8 可直接打开；已在 Linux 版编辑器中实测加载+播放）。
- `effekseer/Texture/efk_core.png`（柔核，RGBA）、`efk_arc.png`（弧形气丝）、`efk_mote.png`（光尘）。
- `tools/make_efkproj.py` — 参数化生成器（改数值/配色后重跑即可）。

## 2. 节点结构
| 节点 | 类型 | 作用 |
|---|---|---|
| 外圈·气晕 | Sprite 加算，efk_core ×2.6 | 淡光垫底，慢转 |
| 丹田·内光 | Sprite 加算，efk_core ×(1.05,1.35) | 常驻丹田光 |
| 气旋·主臂 | 不可见父节点，旋转 Z 4.2°/帧，缩放速度 -0.0048/帧（150 帧 1→0.28） | 带动子节点绕丹田旋转 + 向心收拢 |
| ├ 气旋·丝 | Sprite 加算，efk_arc，Life 40，GenTime 0.55，Circ??（Circle 半径 0.92–1.32），淡入 8 帧 / 淡出 16 帧 | 弧形光丝 |
| └ 气旋·尘 | Sprite 加算，efk_mote，Life 26，GenTime 0.20，半径 0.86–1.28 | 细光尘 |

关键做法：Effekseer 的 PVA 速度不能做径向向心，所以用**父节点旋转 + 父节点缩放收缩**让子节点同时公转 + 内收（“绕身→入体”）。

## 3. 待办
- [ ] 在 Effekseer 里 File > Export 导出 `.efkefc`，接 effekseer.js 网页播放器 / Filament 运行时（本次环境文件对话框无法自动导出）。
- [ ] 细化：丝缕层数、颜色渐变（ColorAll Easing）、爆炸/命中三类特效。
