# 灵气入体 ・ 实时样张 v4.3（AI 贴图 + 立体感 + 1.2 万无状态光尘 + 配置驱动流水线）

日期：2026-12-18 ｜ 制作：豆包 ｜ 面向：青鸾 / Android 特效接入

在线样张（底部五个灵根切换五行，或 `?root=jin|mu|shui|huo|tu`；`?t=秒` 可冻结时间）：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
模板源码：`vfx-qi-v1/preview/qi-v4.html`（单文件 WebGL2，贴图走外链）；构建产物 `dist/qi-v4.html`
五行参数配置：`vfx-qi-v1/config/vfx_roots.json`（唯一数据源，build 时注入模板）

---

## 1. 路线（已定）

- **不走数学噪声程序化气雾**（v3 灰雾 0.1 分已废弃）；贴图一律用 AI 生成的美术级光效素材（黑底 → 亮度做 alpha、色相归一化 → RGBA），因为只从正面一面看。
- 实时层负责：摆放、流动、遮挡、发光、泛光调色。
- 每帧元素：**12000 个 GPU 无状态光尘**（参数写死在 VBO，位置/亮度在顶点着色器按 uTime 复算，CPU 每帧零循环）+ 11 条贴身螺旋气丝（每条 40 段 × 6 顶点 × 2 pass）+ 1 张 AI 立体气环 + 3 层大范围气雾。

## 2. 渲染结构（按绘制顺序）

| 顺序 | Pass | 内容 |
|---|---|---|
| 1 | FS_BG（全屏三角形） | 黑底 + 月晕 + 远山剪影 + **AI 立体气环（逐弧遮挡）** → **人物立绘合成** → 方向性轮廓光 → 丹田体内透光（椭圆高斯，乘衣纹亮度）→ 3 层大范围气雾 → 地面洒光 |
| 2 | FS_RIB（动态 VBO 三角带） | 11 条贴身螺旋气丝：腰腹起绕身向上收进百会；宽雾 + 窄光丝双 pass；中心差分法线防尖刺；**人物 alpha 遮挡** |
| 3 | FS_SPR（instanced quad × 12000） | 光尘：VS 复算「相位 0→1 半径外收内 + 角度旋进 2.55 rad」的吸向丹田螺旋；`rad` 用 pow(x,1.7) 内密外疏；亮度内亮外暗（1.75−1.25·rad）；3% 为近景大虚斑；FS 采样人物 alpha，躯体内 alpha×(1−0.72·mask) 防糊脸糊身 |
| 4 | FS_BRIGHT → FS_BLUR | 泛光：阈值 0.42–1.10（1.2 万粒后单粒更暗，阈值须下调才透亮），横纵两向高斯（半分辨率） |
| 5 | FS_COMP | 合成 + 每灵根独立分级（暗部/亮部乘子 + 饱和度）+ ACES + S 曲线 + 暗角 + 颗粒 |

## 3. 立体感的三条硬来源

1. **人物遮挡气丝**：气丝顶点 alpha 带符号（负值 = 绕到背后的段）；片元采样人物 alpha `mask`，背面段 `a *= mix(1, 0.06, back*mask)`，正面段 `a *= 1 + mask*0.55`。
2. **AI 立体气环 + 逐弧遮挡**：按旋转坐标 `rr.y` 分近侧（下半圈）/远侧——近侧 `smoothstep(-0.04,0.14,rr.y)` 压到身前并额外提亮贴衣，远侧乘 `1 - mask*0.92` 被身体挡住，形成真正“绕腰一圈”的纵深。
3. **景深粒子**：光尘分小亮（远处针尖）和大虚（近景虚斑）两档，大小/亮度差 4 倍级；外加人物 alpha 遮挡（躯体内 0.28 倍），粒子不会盖住脸和衣纹。

## 4. 贴图清单（AI 生成 → RGBA → media.doubao.com 外链）

| 名称 | 尺寸 | 用途 | URL |
|---|---|---|---|
| fx_ribbon.png | 1024×341 | 金色气流丝带（取色/备用） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/EyVfbXaXNoxJfzxoms7cHVP0nqg |
| fx_dust_m.png | 768² | 大范围气雾（径向羽化，防矩形接缝） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/Tp9bbt3MRovgkpxnyJWcq84Nnsf |
| fx_glow.png | 512² | 光晕球（丹田外溢/月晕） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/GWOyb0xzyoLz5ax5SGTcYH8Pn7e |
| fx_dot.png | 128² | 高斯柔点（光尘，边缘 alpha 强制为 0） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/L9tabDOduoQNt2xwl9OcWIKNnPh |
| fx_ring.png | 1024×649 | **AI 立体气环**（3D 体积光带） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/E962bBWHWoL6ZMxc9OJcRGgMn8d |
| flow（qi_flow） | 256² | 可平铺流动噪声（丝带纹理） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/F2bibm8eyoRcn1xhFgoc1hDenR9 |
| char_rgba.png | 768×1152 | 打坐修士立绘（透明底青绿道袍） | https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/TIhLbKDLTo6bJtxnyvDcXMnMnZf |

处理脚本：`vfx-qi-v1/tools/`；贴图源文件：`vfx-qi-v1/preview/assets/`。

## 5. 五行参数表（`config/vfx_roots.json`，v4.2 定稿值）

| 灵根 | tint | hot | core | gradeLo | gradeHi | mistW | sat | 粒径× | 亮度× | 丝宽× | 流速× | 上升 | 雾量× | 扩散× |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 金 | 0.97, 0.8, 0.4 | 1, 0.96, 0.84 | 1, 0.99, 0.965 | 0.97, 1, 1.06 | 1.035, 1.02, 0.98 | 0.38 | 1.2 | 0.92 | 0.92 | 0.95 | 1.05 | 0.004 | 0.76 | 1 |
| 木 | 0.22, 0.72, 0.41 | 0.52, 0.85, 0.66 | 0.68, 0.96, 0.78 | 0.95, 1.01, 1.05 | 1.01, 1.02, 0.97 | 0.11 | 1.3 | 1.02 | 0.58 | 1.3 | 0.7 | 0.012 | 1.05 | 1.05 |
| 水 | 0.25, 0.52, 0.93 | 0.66, 0.87, 1 | 0.68, 0.87, 1 | 0.93, 0.99, 1.1 | 0.91, 0.97, 1.08 | 0.22 | 1.18 | 0.74 | 0.72 | 1.6 | 0.5 | -0.02 | 1.45 | 1 |
| 火 | 1, 0.16, 0.03 | 1, 0.48, 0.18 | 1, 0.79, 0.59 | 1.03, 0.95, 0.97 | 1.05, 0.95, 0.91 | 0.06 | 1.5 | 0.98 | 1.02 | 1 | 1.55 | 0.07 | 0.6 | 0.85 |
| 土 | 0.52, 0.33, 0.15 | 0.76, 0.57, 0.3 | 0.88, 0.68, 0.42 | 0.96, 0.94, 0.91 | 1.01, 0.98, 0.92 | 0.15 | 1.1 | 1.22 | 0.58 | 1.15 | 0.4 | -0.062 | 0.88 | 0.78 |

v4.2 起新增字段：`core`（丹田核心色）、`gradeLo/gradeHi`（分级暗/亮乘子）、`mistW`（雾白化权重）、`sat`（饱和度）——五个灵根不只是换色相，连调色曲线、饱和度、雾白化都各自独立。
色相定稿（由 5 个并行子代理各自双端指标验收，`all_ok`）：金 48.0°｜木 155.4°｜水 210.6°｜火 15.9°｜土 36.6°（桌面与手机均达标，金↔土拉开 11.4°）。

**v4.3 光尘参数**：随机种子固定（mulberry32, seed=20261218），`ang` 0–2π，`rad` 0.13–0.73（pow 1.7，内密外疏），`sp` 0.10–0.45，`ph` 0–1，`sz` 0.0014–0.0048，`br` 0.085–0.245（按 1.2 万粒归一），3% 近景大虚斑（尺寸 ×4.2、亮度 ×0.30）。

## 6. 配置驱动自动流水线

`vfx-qi-v1/tools/vfx_pipeline.py`，一条命令从配置跑到上线：

```bash
cd vfx-qi-v1
python3 tools/vfx_pipeline.py all --frames 14          # build→shot→video→publish→report
python3 tools/vfx_pipeline.py all --roots jin,mu --no-video
python3 tools/vfx_pipeline.py shot --roots huo          # 只重截某几个灵根
```

| 子命令 | 作用 |
|---|---|
| `build` | 读 `config/vfx_roots.json` → 注入模板 ROOTS → 写 `dist/qi-v4.html` |
| `shot` | chromium(headless, swiftshader) 截桌面 1440×900 + 竖屏 390×844 → `dist/shots/{root}_{desktop,mobile}.png` |
| `video` | 用 `window.__fixedT` 冻结时间逐帧渲染 → ffmpeg 合成 → `dist/video/qi_{root}.mp4` |
| `publish` | `lark-cli apps +deploy --file-path ./qi-v4.html --app-id app_17m7ed11fbx`，轮询到 finished |
| `report` | 生成 `dist/report.md` 产物表 |

调参只改 `config/vfx_roots.json` 或模板，不手改产物 html。

## 7. 关键坑位（别再踩）

- **贴图必须做径向 alpha 羽化**，否则大 sprite 会露出矩形边界接缝。
- **泛光阈值别太高也别太低**：0.58 起会让 1.2 万粒偏灰发闷，0.30 以下会糊成白饼；现取 0.42–1.10。
- **人物区域内要乘 mask**：丝带背面段被遮挡、正面段加亮；气环按近/远弧段分开；光尘在躯体内乘 (1−0.72·mask)。
- **不透明处 `smoothstep` 的 edge0 必须 < edge1**（GLSL 反序返回 0）。
- **build 替换 ROOTS 数组要用 `\n\s*\];` 正则定界**，模板里数组可能是展开的 JSON（`\n];`）而不是紧凑 JS（`\n  ];`），否则会切掉后续代码导致 `SPR_COUNT is not defined`。
- **同一 interleaved VBO 拆两段 attribute 时 stride 必须写 32（8 float）**：写 0 会让第二段读到下一实例的数据，表现为粒子全挤成一团小点、或尺寸读到异常值变全屏 quad，swiftshader 下直接 goto 超时卡死。
- **VS 里算出的尺寸要 clamp**（`min(szz, 0.06)`），一个异常实例就能拖死整帧。
- **往 VS 迁移时要连带搬走 `var t0 = performance.now();`**（原本藏在 CPU 光尘块里），否则 `t0 is not defined` 刷屏。
- **同文档 hash 切换不重载** → 统一用 `?root=key` 查询参数加载。
- 截图自检要同时看桌面与竖屏两张。

## 8. 性能

- 12000 实例 = 72000 顶点/帧，仅一个 instanced draw call，CPU 每帧 0 次逐粒计算。
- 软件渲染（swiftshader，无 GPU）下页面加载 2.9s、单帧截图 ~1.2s；真实 GPU 上无压力。

## 9. 未完成 / 下一步（需青鸾定接入）

- 未落到 Android / Filament：当前是 WebGL2 样张，着色器可平移为 GLSL → Filament `.mat`。
- `.efkefc` 无头环境导不出（Effekseer Linux 无 Save/Export 对话框），Effekseer 工程停在 `vfx-qi-v1/effekseer/`。
- 只做了「打坐引气入体」一支；护体随行 / 灵气外放 / 命中破坏 未做。
- 木灵根丹田芯略偏亮薄荷白、火灵根 sat 1.5 贴线（余量 0.03–0.05），可选 `glowK` 收一档。
