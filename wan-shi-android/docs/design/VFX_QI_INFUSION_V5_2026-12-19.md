# 灵气入体 VFX 部署口径 v5.4（2026-12-19）

> 本文档取代 `VFX_QI_INFUSION_V4_2026-12-18.md`（该文停在 v4.3/v4.5，保留原文作历史）。

## 在线样张与入口
- 地址：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （最新 release `7720960523433315271` finished）
- 参数：`?root=jin|mu|shui|huo|tu|lei`｜`?tier=1..5`（单=天灵根，双/三=真灵根，四/五=伪灵根；雷灵根为变异天灵根，品阶行置灰）｜`?mode=aura`（护体灵光支线；不传即引气入体）｜`?qi=0..1`（环境灵气浓度）｜`?abs=0..1`（吸收程度，固定帧）｜`?t=秒`（冻结时间）
- 页面右上角「引气入体 / 护体灵光」切换；底部一排灵根（金木水火土雷）、二排品阶，`?abs` 不传时走 18s 自动阶段并在底部显示阶段字幕。

## 灵根体系
- 五行：金 form0 / 木 form1 / 水 form2 / 火 form3 / 土 form4，色相与形态参数在 `config/vfx_roots.json`。
- 变异灵根（本轮新增）：**雷** `?root=lei`，`variant:true`、`varId:1`、`form:5`，独立于五行、天生单一属性 → 「雷灵根 · 变异天灵根」。紫电色相 tint [0.58,0.40,1.0] / hot [0.86,0.80,1.0]。
  - 光尘 form=5：斜向拉丝 + 分帧瞬移跳动（`floor(t*9+seed)` 哈希换位）+ 高频爆闪，片元沿长度做值噪声锯齿折线断口。
  - 紫电雷弧（FS_BG，`uVar`）：5 道自丹田迸出的锯齿电弧（一维值噪声折线 + 高频第二层毛刺），`floor(t*5+k*1.37)` 分帧换向/换长度（扇面 -14°..195°），亮帧全开、灭帧留余辉；贴身段隔衣透出 ×0.45；驱动 `(0.30+0.80*uAbs)*smoothstep(0.06,0.42,uAbs)*(0.35+0.75*uQi)*(0.80+0.20*breath)*(1+0.9*uPulseK.x*pk)` → 凝神入定无弧、吸收越满电弧越旺、周天圆满随脉冲爆闪。

## 两套支线
| 支线 | 阶段（18s 自动循环） | 核心视觉 |
|---|---|---|
| 引气入体（默认） | 入定→引气→吸收→周天圆满 | 12k 无状态光尘（五行专属形态 + 雷芒）+ 8 根真三维螺旋气丝 + 丹田隔衣透光 + 中脉光柱（uBeam）+ 内丹气旋珠（uCore）+ 非对称呼吸/周天脉冲冲击环 + 雷灵根专属紫电雷弧（uVar）+ 热扰动折射/bloom/ACES 分级 |
| 护体灵光（`?mode=aura`） | 凝神→灵光起→护体→灵气外放 | 贴体灵焰 + 轮廓亮边/衣面浮光 + 两道绕体水平灵环 + 外放 22 瓣放射光丝与贴地气浪（雷灵根同样叠加雷弧） |

## 数据源与流水线
- 唯一数据源：`vfx-qi-v1/config/vfx_roots.json`（`roots[6]` / `tiers[5]` / `tune` 44 键，含 `variant`/`varId`/`form`）。
- 模板：`vfx-qi-v1/preview/qi-v4.html`（单文件 WebGL2，贴图 media.doubao.com 外链）。
- `tools/vfx_pipeline.py`：`build|shot|video|publish|report|stages|combos|seq|pulse|sweep|all|aura|auraseq|aurapulse|auravideo`；v5.4 未改脚本，build 自动注入 6 roots。
- 一键 `python3 tools/vfx_pipeline.py all --frames 14` → dist 构建 + 6 灵根双端截图 + 6 条 mp4 + 发布 + report；雷灵根另有 `seq/pulse/stages --roots lei` 产物与手工六灵根拼图 `sheet_v54_{mobile,desktop}.png`。
- 校验哈希：模板 77877B `621d8cd514875640df56d5eb2fb94b1aa315d33062cd3299f2f192b08f5a1aba`｜config 5908B `f313e7d14ad5267cfb68a6f1a43933d5a552a58f8c8d064f95aa360ed2e2f86b`｜pipeline 22277B `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`｜dist 79873B `239b5313950d7965620d2a6619f32f1c93ef6ec9a186ade1ebbb548ad7856685`。

## 发布记录
- `all --frames 14`（logs_v54.txt）首次 `publish` 调 lark-cli 报 code 99991661（瞬态）退出；约 1 分钟后手动 `lark-cli apps +deploy` 成功 → release `7720959133693414375` finished；加 abs 闸重建后再发 → release `7720960523433315271` finished（最终在线版，已 curl 校验线上含 `"key": "lei"` 与 `smoothstep(0.06, 0.42, uAbs)`）。

## 接入建议（待青鸾定）
- 全部仍是 WebGL2 样张，未写 Android/Filament `.mat`，无真机验收。uBeam/uCore/uAura/uVar 都是屏幕空间解析项；uVar 雷弧为 2D 折线解析式，接 Filament 建议改 3D 折线条带/mesh 以支持相机旋转；绕体灵环建议改 3D 环 mesh；脉冲/外放/雷弧换帧现由镜头时间驱动，接引擎后改事件驱动。
- 护体灵焰需要人物 alpha 轮廓，换立绘后要重核采样半径（0.0105 / 0.031 cq）。

## 未完成
- 变异灵根冰（晶粒/霜雾）、风（风刃/旋流）；雷灵根护体阶段四联；命中破坏支线；移动端性能实测（12000 光尘 + 8 气丝 + 双灵环 + 5 电弧）；事件驱动脉冲。
