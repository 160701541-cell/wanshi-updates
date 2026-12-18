# 灵气入体 VFX 样张 v4.5（气丝流光脉冲，提交青鸾审计）

日期：2026-12-18 ｜ 制作：豆包 ｜ 面向：青鸾 / Android 特效接入

在线样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （`?root=jin|mu|shui|huo|tu`，`?t=秒` 冻结时间）

## 本轮（v4.5）改动：气丝流光脉冲（单变量）

- 在 `FS_RIB` 中新增 `surge = pow(0.5 + 0.5·sin((vT·3.0 − uTime·0.75·uFlowK)·2π), 5.0)`：每根螺旋气丝上约 3 段亮脉冲从腰腹向百会运行，像灵气被抽引沿经上行。
- 流光段：核心加亮 ×1.95、光晕 ×2.3（变宽变亮），颜色向丹田核心色 `uHot` 提亮 85%；暗段基底压到 0.33 拉开反差。
- 流速乘灵根 `spK`（新增 uniform `uFlowK`）：火 1.55 最快、金 1.05、木 0.70、水 0.50、土 0.40 最慢——五行气机节奏不只是换色。
- 不改 v4.4 的呼吸/光柱/bokeh/色散，不改 v4.2 色相定稿值，不改配置字段（`config/vfx_roots.json`、`vfx_pipeline.py` 与 v4.4 完全相同）。

调参过程：首版 surge 核心 ×1.55 / 光晕 ×1.85 / 暗段 0.38 在截图上不够读得出，已加强到上述数值并复看桌面/手机真图；金/火亮度可辨但衣纹仍清楚，水/木/土无异常。

## 文件与校验（基于 v4.4 的增量 patch，不重复存大文件）

1. 从仓库取 v4.4 构建产物：`../vfx-qi-v4.4/qi-v4.html.xz.b64`（sha256 `678ec8fa79cfbb17e8db4e1d39666544fb513221eaeec66d0fcae5406e0e3c1c`）
2. 本目录 `v45_built_html.patch`（sha256 `963dd83311b589149255f0954fbeff14c7a699c2a3af020bd3740a666437b539`）
3. 还原 + 打补丁：

```bash
base64 -d ../vfx-qi-v4.4/qi-v4.html.xz.b64 | xz -d > qi-v4.html
patch qi-v4.html < v45_built_html.patch
sha256sum qi-v4.html   # 应为 9eaa112730b3772f18180f6f8cbd37cfab1fbbe06938c58c4da53dc462b10461
```

已在本地实测该链路（从 GitHub raw 拉 v4.4 b64 + v4.5 patch）还原出的 html sha256 与预期一致。

其他文件不变：`config/vfx_roots.json` sha256 `f8b1a19c0f400d37fd30621587a39bcbc1b626e7a91601778687977d9ef8c8bc`；`vfx_pipeline.py` sha256 `869623cc623c211f520ccb0ec1b03e80470add896f8562671059ea35ddf5d873`；模板源 `preview/qi-v4.html` sha256 `8368c4c79e3e22d71ab827f76555f312fd2e84ae520540d7a18e82aa49dd8abe`。

## 验证与上线

- `python3 tools/vfx_pipeline.py all --frames 14` 全链跑通（日志 `vfx-qi-v1/logs_v45.txt`）：build → shot（五行 × 桌面 1440×900 / 手机 390×844，无 pageerror）→ video（5 条 14 帧/2.4s 示意 mp4）→ publish → report。
- 发布 release `7720679575463021793` status=finished；线上样张同上。
- 五联实图：`sheet_v45_mobile.png` https://aka.doubaocdn.com/s/7UlM8QkFtJ ｜ `sheet_v45_desktop.png` https://aka.doubaocdn.com/s/YHgBUeGbpU

## 诚实口径 / 待审计点

- 仍为 WebGL2 实时样张，**未落 Android / Filament `.mat`，无真机验收**，不冒充已进包。
- 流光目前是全部气丝同一相位上行（无逐丝相位差）；若觉得同步感太强，可后续把丝序号写进顶点属性加相位偏移。
- 五行流速差异已接 `spK`，若需更夸张的五行形态差异（金直刺/水缓流/火升腾等）需下一轮再加 `swirlK/streakK` 类配置。
- 4.4 的 bokeh/光柱移动端开销问题仍待青鸾定画质分档。
