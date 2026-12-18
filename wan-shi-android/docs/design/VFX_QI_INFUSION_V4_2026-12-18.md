# 灵气入体 · 实时样张 v4.1（AI 贴图 + 立体感）

日期：2026-12-18 ｜ 制作：豆包 ｜ 面向：青鸾 / Android 特效接入

在线样张（点底部五个灵根切换五行）：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
源码：`vfx-qi-v1/preview/qi-v4.html`（单文件 WebGL2，约 33KB，贴图走外链）

---

## 1. 这一版确立了路线

- **不走数学噪声程序化气雾**（v3 灰雾已被判 0.1 分，废弃）。
- **贴图一律用 AI 生成的美术级光效素材**（黑底 → 取亮度做 alpha、色相归一化 → RGBA），因为特效只用正面一面看，2D 素材完全够用。
- 实时层只负责：摆放、流动、遮挡、发光、泛光调色。
- 每帧元素：约 520 个实例化光尘/光丝 + 11 条贴身螺旋气丝（每条 40 段 × 6 顶点 × 2 pass）+ 1 张 AI 立体气环 + 3 层大范围金粉雾。

## 2. 渲染结构（按绘制顺序）

| 顺序 | Pass | 内容 |
|---|---|---|
| 1 | FS_BG（全屏三角形） | 黑底 + 月晕 + 远山剪影 + **AI 立体气环** → **人物立绘合成** → 方向性轮廓光 → 丹田体内透光（椭圆高斯，乘衣纹亮度）→ 3 层大范围金粉雾 → 地面洒光 |
| 2 | FS_RIB（动态 VBO 三角带） | 11 条贴身螺旋气丝：腰腹起绕身向上收进百会；每条做「宽雾 + 窄光丝」双 pass；中心差分法线防尖刺；**人物 alpha 遮挡** |
| 3 | FS_SPR（instanced quad） | 520 个光尘：沿气流切向拉伸成短光丝，外圈→内圈持续吸入，近丹田变亮，入体淡出；5.5% 为近景大虚斑 |
| 4 | FS_BRIGHT → FS_BLUR | 泛光：阈值 0.58–1.30，横纵两向高斯（半分辨率） |
| 5 | FS_COMP | 合成 + 分级调色（暗部微冷、亮部偏金）+ ACES + S 曲线 + 暗角 + 颗粒 |

## 3. 立体感的三条硬来源

1. **人物遮挡气丝**：气丝顶点 alpha 带符号（负值 = 绕到背后的段）；片元着色器采样人物立绘 alpha `mask`，背面段 `a *= mix(1, 0.06, back*mask)`（被身体挡住），正面段 `a *= 1 + mask*0.55`（贴衣更亮）。
2. **AI 立体气环**：AI 生成的 3D 体积光环绕成斜椭圆（前粗后细、前亮后暗），绕腰腹缓慢旋转，前景层半透压在人物上（`*(1.0-0.25*mask)`）→ 形成环绕纵深，而非平面贴片。
3. **景深粒子**：光尘分小亮（远处针尖）和大虚（近景虚斑）两档，大小/亮度差 4 倍级，前后层次分明。

## 4. 贴图清单（AI 生成 → RGBA → media.doubao.com 外链）

| 名称 | 尺寸 | 用途 | URL |
|---|---|---|---|
| fx_ribbon.png | 1024×341 | 早期金色气流丝带（v4 最初丝带贴图，现主要用于取色/备用） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/EyVfbXaXNoxJfzxoms7cHVP0nqg |
| fx_dust_m.png | 768² | 大范围金粉雾（径向羽化版，防矩形接缝） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/Tp9bbt3MRovgkpxnyJWcq84Nnsf |
| fx_glow.png | 512² | 光晕球（丹田外溢/月晕） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/GWOyb0xzyoLz5ax5SGTcYH8Pn7e |
| fx_dot.png | 128² | 高斯柔点（光尘，边缘 alpha 强制为 0） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/L9tabDOduoQNt2xwl9OcWIKNnPh |
| fx_ring.png | 1024×649 | **AI 立体气环**（v4.1 新增，3D 体积光带） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/E962bBWHWoL6ZMxc9OJcRGgMn8d |
| flow（qi_flow） | 256² | 可平铺流动噪声（丝带纹理） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/F2bibm8eyoRcn1xhFgoc1hDenR9 |
| char_rgba.png | 768×1152 | 打坐修士立绘（透明底青绿道袍） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/TIhLbKDLTo6bJtxnyvDcXMnMnZf |

处理脚本位置：`vfx-qi-v1/tools/`；贴图源文件在 `vfx-qi-v1/preview/assets/`。

## 5. 五行参数表（v4.1 实际取值）

| 灵根 | tint (光尘/雾) | hot (核心/高光) | 粒径× | 亮度× | 丝宽× | 流速× | 上升偏移 | 雾量× | 扩散× |
|---|---|---|---|---|---|---|---|---|---|
| 金 | 1.00, 0.72, 0.32 | 1.00, 0.95, 0.78 | 0.92 | 0.95 | 0.95 | 1.05 | +0.004 | 0.85 | 1.00 |
| 木 | 0.34, 0.62, 0.38 | 0.74, 0.92, 0.74 | 1.02 | 0.52 | 1.30 | 0.70 | +0.012 | 1.05 | 1.05 |
| 水 | 0.40, 0.58, 0.88 | 0.86, 0.93, 1.00 | 0.74 | 0.76 | 1.60 | 0.50 | −0.020 | 1.45 | 1.00 |
| 火 | 1.00, 0.32, 0.08 | 1.00, 0.70, 0.34 | 0.98 | 1.02 | 1.00 | 1.55 | +0.070 | 0.75 | 0.85 |
| 土 | 0.74, 0.54, 0.26 | 0.96, 0.84, 0.60 | 1.22 | 0.66 | 1.15 | 0.40 | −0.062 | 0.88 | 0.78 |

形态差异：木=花粉轻飘慢缠；水=雾重粒细流缓；火=火星上升丝躁；土=颗粒大贴地沉。

## 6. 关键坑位（别再踩）

- **贴图必须做径向 alpha 羽化**，否则大 sprite 会露出矩形边界接缝（v4b 的硬 bug）。
- **泛光阈值别低于 0.5**，否则丹田/光尘会糊成一坨白（v4b 白饼 bug）。
- **人物区域内要乘 mask**：丝带背面段被遮挡、正面段加亮；否则气丝像浮在脸上的贴纸。
- **不透明处 `smoothstep` 的 edge0 必须 < edge1**（GLSL 反序返回 0）。
- 截图自检要同时看桌面 1440×900 与手机 390×844 两张。

## 7. 未完成 / 下一步（需青鸾定接入）

- 未落到 Android / Filament：当前是 WebGL2 样张，着色器可平移为 GLSL → Filament `.mat`（体积光气可先用 2D 叠加 + 后处理 bloom 复刻）。
- `.efkefc` 无头环境导不出（Effekseer Linux 无 Save/Export 对话框），Effekseer 工程停在 `vfx-qi-v1/effekseer/`。
- 只做了「打坐引气入体」一支；护体随行 / 灵气外放 / 命中破坏 未做。
- 每帧是 520 实例化光尘，非“上万级粒子”；若要真上量，光尘改 GPU hash 点位（无状态粒子），顶点数可到 1 万+。
