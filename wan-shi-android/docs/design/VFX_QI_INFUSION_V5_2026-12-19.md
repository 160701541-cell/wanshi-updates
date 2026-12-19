# 灵气入体 VFX 部署口径 v5.5（2026-12-19 夜）

> 本文档取代 `VFX_QI_INFUSION_V4_2026-12-18.md`（该文停在 v4.3/v4.5，保留原文作历史）。

## 在线样张与入口
- 地址：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （最新 release `7720976451755477977` finished）
- 参数：`?root=jin|mu|shui|huo|tu|lei|bing`｜`?tier=1..5`（单=天灵根，双/三=真灵根，四/五=伪灵根；雷/冰灵根为变异天灵根，品阶行置灰）｜`?mode=aura`（护体灵光支线；不传即引气入体）｜`?qi=0..1`（环境灵气浓度）｜`?abs=0..1`（吸收程度，固定帧）｜`?t=秒`（冻结时间）
- 页面右上角「引气入体 / 护体灵光」切换；底部一排 7 个灵根键（金木水火土雷冰）、二排品阶，`?abs` 不传时走 18s 自动阶段并在底部显示阶段字幕。

## 灵根体系
- 五行：金 form0 / 木 form1 / 水 form2 / 火 form3 / 土 form4，色相与形态参数在 `config/vfx_roots.json`。
- 变异灵根（独立于五行，天生单一属性 → 「变异天灵根」，不参与双/三/四/五品阶组合）：
  - **雷** `?root=lei`：`variant:true`、`varId:1`、`form:5`；tint [0.58,0.40,1.0] / hot [0.86,0.80,1.0]。光尘 form=5：斜向拉丝 + 分帧瞬移跳动 + 高频爆闪 + 值噪声锯齿断口。紫电雷弧（FS_BG uVar=1）：5 道值噪声折线电弧，`floor(t*5+k*1.37)` 分帧换向/换长度，亮帧全开灭帧留余辉，贴身段隔衣透出 ×0.45。
  - **冰** `?root=bing`（v5.5 新增）：`variant:true`、`varId:2`、`form:6`；tint [0.50,0.78,1.0] / hot [0.84,0.95,1.0]。光尘 form=6：六出冰晶，如雪缓落、轻摆、缓慢自转、棱面反光游移；FS_SPR：六边形棱晶 + 六棱分面明暗 + 棱边高光。FS_BG uVar=2：六出霜华（两层冰棱针：6 根主针 + 转 30° 的 6 根短针反向缓转，根粗尖细、冷晕、尖端截断）+ 绕体浮冰菱晶 ×5（细长菱形 SDF，半透明冰青体 + 锐棱边 + 内脊线，椭圆轨道缓转，按 zk 判前后 + 衣面遮挡做真三维）。驱动 `envI=(0.28+0.82*uAbs)*smoothstep(0.06,0.42,uAbs)*(0.35+0.75*uQi)*(0.80+0.20*breath)*(1+0.85*uPulseK.x*pk)`：入定无霜晶 → 引气起 → 吸收/周天圆满最旺、脉冲爆闪。
  - 雷/冰共用 uniform `uVar`（0=无，1=雷，2=冰）；FS_BG 雷块条件 `uVar>0.5 && uVar<1.5`，冰块 `uVar>1.5`。

## 两套支线
| 支线 | 阶段（18s 自动循环） | 核心视觉 |
|---|---|---|
| 引气入体（默认） | 入定→引气→吸收→周天圆满 | 12k 无状态光尘（五行专属形态 + 雷芒/冰晶）+ 8 根真三维螺旋气丝 + 丹田隔衣透光 + 中脉光柱（uBeam）+ 内丹气旋珠（uCore）+ 非对称呼吸/周天脉冲冲击环 + 雷灵根紫电雷弧 / 冰灵根六出霜华与浮冰菱晶（uVar）+ 热扰动折射/bloom/ACES 分级 |
| 护体灵光（`?mode=aura`） | 凝神→灵光起→护体→灵气外放 | 贴体灵焰 + 轮廓亮边/衣面浮光 + 两道绕体水平灵环 + 外放 22 瓣放射光丝与贴地气浪（雷/冰灵根同样叠加 uVar 专属项） |

## 数据源与流水线
- 唯一数据源：`vfx-qi-v1/config/vfx_roots.json`（`roots[7]` / `tiers[5]` / `tune` 44 键，含 `variant`/`varId`/`form`）。
- 模板：`vfx-qi-v1/preview/qi-v4.html`（单文件 WebGL2，贴图 media.doubao.com 外链）。
- `tools/vfx_pipeline.py`：`build|shot|video|publish|report|stages|combos|seq|pulse|sweep|all|aura|auraseq|aurapulse|auravideo`；v5.5 未改脚本，build 自动注入 7 roots。
- 一键 `python3 tools/vfx_pipeline.py all --frames 14` → dist 构建 + 7 灵根双端截图 + 7 条 mp4 + 发布 + report；冰灵根另有 `seq/pulse/stages --roots bing` 产物与手工七灵根拼图 `sheet_v55_{mobile,desktop}.png`。
- 校验哈希（v5.5）：模板 82365B `4be238b4ecb9f3dd39e0e535aa309becd5527251940b1ec1ac0069bbae3c02e3`｜config 6569B `eb70ecc8e2f31e25a93e78ac8cdfa34bed9ccf19283c57c0dad8869a70c05844`｜pipeline 22277B `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`（未改）｜dist 84836B `f8335f7e7da8489548e174c2e15e3e79ce60d02780017c1de0c0cc4cc2a9aca0`。

## 发布记录
- v5.5：`all --frames 14`（logs_v55.txt）截图 14 张 + 视频 7 条完成后，publish 再报 lark-cli code 99991661（瞬态）；手动 `lark-cli apps +deploy` 一次成功 → release `7720976451755477977` finished；curl 校验线上含 `"key": "bing"`、`uVar > 1.5`、`uVar > 0.5 && uVar < 1.5`。
- 既有 6 灵根回归：与 v5.4 备份逐像素对比（UI 以上区域）双端 maxdiff=0。
- （历史）v5.4 发布曾遇同一 99991661 瞬态错误，隔约 1 分钟手动重发成功（release `7720960523433315271`）。

## 接入建议（待青鸾定）
- 全部仍是 WebGL2 样张，未写 Android/Filament `.mat`，无真机验收。uBeam/uCore/uAura/uVar 都是屏幕空间解析项；uVar 雷弧为 2D 折线解析式、冰晶为 2D 菱形/棱针解析式，接 Filament 建议改 3D mesh/条带以支持相机旋转；绕体灵环/浮冰菱晶建议改 3D mesh；脉冲/外放/雷弧换帧/冰晶轨道现由镜头时间驱动，接引擎后改事件驱动。
- 护体灵焰需要人物 alpha 轮廓，换立绘后要重核采样半径（0.0105 / 0.031 cq）。

## 未完成
- 变异灵根风（风刃/旋流）；雷/冰护体阶段四联；命中破坏支线；移动端性能实测（12000 光尘 + 8 气丝 + 双灵环 + 雷弧/霜晶）；事件驱动脉冲。
