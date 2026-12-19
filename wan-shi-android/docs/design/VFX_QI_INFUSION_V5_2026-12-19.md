# 灵气入体 VFX 部署口径 v5.3（2026-12-19）

> 本文档取代 `VFX_QI_INFUSION_V4_2026-12-18.md`（该文停在 v4.3/v4.5，保留原文作历史）。

## 在线样张与入口
- 地址：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （release `7720945806208257327` finished）
- 参数：`?root=jin|mu|shui|huo|tu`｜`?tier=1..5`（单=天灵根，双/三=真灵根，四/五=伪灵根）｜`?mode=aura`（护体灵光支线；不传即引气入体）｜`?qi=0..1`（环境灵气浓度）｜`?abs=0..1`（吸收程度，固定帧）｜`?t=秒`（冻结时间）
- 页面右上角「引气入体 / 护体灵光」可切换支线；底部一排五行、二排品阶，`?abs` 不传时走 18s 自动阶段并在底部显示阶段字幕。

## 两套支线
| 支线 | 阶段（18s 自动循环） | 核心视觉 |
|---|---|---|
| 引气入体（默认） | 入定→引气→吸收→周天圆满 | 12k 无状态光尘（五行专属形态：金针/木流萤/水珠/火余烬/土砂尘）+ 8 根真三维螺旋气丝 + 丹田隔衣透光 + 中脉光柱（uBeam）+ 内丹气旋珠（uCore）+ 非对称呼吸/周天脉冲冲击环 + 热扰动折射/bloom/ACES 分级 |
| 护体灵光（`?mode=aura`） | 凝神→灵光起→护体→灵气外放 | 贴体灵焰（轮廓 alpha 光场 + 流纹舔焰）+ 轮廓亮边/衣面浮光 + 两道绕体水平灵环（前弧遮衣、后弧被身遮，真三维）+ 外放 22 瓣放射光丝与贴地气浪 |

## 数据源与流水线
- 唯一数据源：`vfx-qi-v1/config/vfx_roots.json`（`roots[5]` / `tiers[5]` / `tune` 共 44 键：引气 39 + 护体 `auraK/auraRimK/auraRingK/auraBurstK/auraRibK`）。
- 模板：`vfx-qi-v1/preview/qi-v4.html`（单文件 WebGL2，贴图 media.doubao.com 外链，本次 73173B）。
- `tools/vfx_pipeline.py`：`build|shot|video|publish|report|stages|combos|seq|pulse|sweep|all|aura|auraseq|aurapulse|auravideo`；`--mode aura` 可用于 shot/seq/pulse/video/sweep。
- 一键 `python3 tools/vfx_pipeline.py all --frames 14` → dist 构建 + 五灵根双端截图 + 5 条 mp4 + 发布 + report；护体支线另跑 `aura` / `auraseq --roots huo` / `aurapulse --roots huo --view both`。
- 校验哈希：模板 `6f1f3da665fc8258ee613408c629aa7a80a07edb0c9de8bd0d88253295b26370`｜config `7e38e22786de727921ed940fa605a14e1237bdb09b5d92f0b6d9c16898af83f8`｜pipeline `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`｜dist `a12db8e82253f04ca9d1e0f13a36ac42b8ab52c9b768d455e11947abf162d6d9`。

## 接入建议（待青鸾定）
- 全部仍是 WebGL2 样张，未写 Android/Filament `.mat`，无真机验收。着色器公式可平移：uBeam/uCore/uAura 都是屏幕空间解析项；绕体灵环建议改成 3D 环 mesh（或相机朝向条带）做深度测试；脉冲/外放现在由镜头时间 mod cycDur 触发，接引擎后改由“周天圆满 / 外放”事件驱动同一条 uPulse 曲线。
- 护体灵焰需要人物 alpha 轮廓，换立绘后要重核采样半径（0.0105 / 0.031 cq）。

## 未完成
- 变异灵根（雷 / 冰 / 风）、命中破坏支线、移动端性能实测（12000 光尘 + 8 气丝 + 双灵环）、事件驱动脉冲、v5 口径同步回旧 v4 文档（已以本文取代）。
