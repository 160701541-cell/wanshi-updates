# 灵气入体 VFX 部署口径 v5.6（2026-12-19 夜）

> 本文档取代 `VFX_QI_INFUSION_V4_2026-12-18.md`（该文停在 v4.3/v4.5，保留原文作历史）。

## 在线样张与入口
- 地址：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （最新 release `7720992111895071674` finished）
- 参数：`?root=jin|mu|shui|huo|tu|lei|bing|feng`｜`?tier=1..5`（单=天灵根，双/三=真灵根，四/五=伪灵根；雷/冰/风灵根为变异天灵根，品阶行置灰）｜`?mode=aura`（护体灵光支线；不传即引气入体）｜`?qi=0..1`（环境灵气浓度）｜`?abs=0..1`（吸收程度，固定帧）｜`?t=秒`（冻结时间）
- 页面右上角「引气入体 / 护体灵光」切换；底部一排 8 个灵根键（金木水火土雷冰风；手机 11px 一行放下）、二排品阶，`?abs` 不传时走 18s 自动阶段并在底部显示阶段字幕。

## 灵根体系
- 五行：金 form0 / 木 form1 / 水 form2 / 火 form3 / 土 form4，色相与形态参数在 `config/vfx_roots.json`。
- 变异灵根（独立于五行，天生单一属性 → 「变异天灵根」，不参与双/三/四/五品阶组合）：
  - **雷** `?root=lei`：`variant:true`、`varId:1`、`form:5`；tint [0.58,0.40,1.0] / hot [0.86,0.80,1.0]。光尘 form=5：斜向拉丝 + 分帧瞬移跳动 + 高频爆闪 + 值噪声锯齿断口。紫电雷弧（FS_BG uVar=1）：5 道值噪声折线电弧，`floor(t*5+k*1.37)` 分帧换向/换长度，亮帧全开灭帧留余辉，贴身段隔衣透出 ×0.45。
  - **冰** `?root=bing`（v5.5 新增）：`variant:true`、`varId:2`、`form:6`；tint [0.50,0.78,1.0] / hot [0.84,0.95,1.0]。光尘 form=6：六出冰晶，如雪缓落、轻摆、缓慢自转、棱面反光游移；FS_SPR：六边形棱晶 + 六棱分面明暗 + 棱边高光。FS_BG uVar=2：六出霜华（两层冰棱针：6 根主针 + 转 30° 的 6 根短针反向缓转，根粗尖细、冷晕、尖端截断）+ 绕体浮冰菱晶 ×5（细长菱形 SDF，半透明冰青体 + 锐棱边 + 内脊线，椭圆轨道缓转，按 zk 判前后 + 衣面遮挡做真三维）。
  - **风** `?root=feng`（v5.6 新增）：`variant:true`、`varId:3`、`form:7`；tint [0.42,0.90,0.76] / hot [0.82,1.0,0.92] / core [0.95,1.0,0.97]。光尘 form=7：青白风丝沿切向拉长（str 1.9–2.8）、高频掠行轻颤 + 快闪；FS_SPR：抛物线弯脊 + 凸侧锐利前缘 + 尾端渐隐。FS_BG uVar=3 三层：① 穿场风丝 ×3（横向 S 形细流线，头亮尾淡，压到人物只留淡痕）；② 绕体风带（双股螺旋，`ay=dy*8.6+t*2.15+k*π`、`zz=cos(ay)` 判前后：身前近大亮、身后细暗且被人物 mask 遮挡；每股带伴随细丝 + 沿带奔流气流粒）；③ 掠体弯月风刃 ×3（新月 SDF 两圆相减沿倾斜椭圆轨道绕身飞掠，凸侧前缘亮线 + 刃体自凹向外渐亮 + 尾端渐淡 + 两道拖尾流线；`zk=sin(ak)` 判前后，身后段被 mask 遮挡）。竖屏适配 `wSc=min(1,(asp*0.40)/(0.20*chH))`、`wScB=min(1,(asp*0.42)/(0.34*chH))` 收拢轨道与刃体，桌面为 1。
  - 雷/冰/风共用 uniform `uVar`（0=无，1=雷，2=冰，3=风）；FS_BG 用区间条件：雷 `uVar>0.5 && uVar<1.5`、冰 `uVar>1.5 && uVar<2.5`、风 `uVar>2.5`；FS_SPR：雷 `4.5..5.5`、冰 `5.5..6.5`、风 `>6.5`。
  - 三个变异灵根驱动同构：`env=(0.30+0.80*uAbs)*smoothstep(0.06,0.42,uAbs)*(0.35+0.75*uQi)*(0.80+0.20*breath)*(1+0.85*uPulseK.x*pk)` → 入定无专属项 → 引气起 → 吸收/周天圆满最旺、脉冲爆闪。

## 两套支线
| 支线 | 阶段（18s 自动循环） | 核心视觉 |
|---|---|---|
| 引气入体（默认） | 入定→引气→吸收→周天圆满 | 12k 无状态光尘（五行专属形态 + 雷芒/冰晶/风丝）+ 8 根真三维螺旋气丝 + 丹田隔衣透光 + 中脉光柱（uBeam）+ 内丹气旋珠（uCore）+ 非对称呼吸/周天脉冲冲击环 + 雷弧 / 霜华菱晶 / 风带风刃（uVar）+ 热扰动折射/bloom/ACES 分级 |
| 护体灵光（`?mode=aura`） | 凝神→灵光起→护体→灵气外放 | 贴体灵焰 + 轮廓亮边/衣面浮光 + 两道绕体水平灵环 + 外放 22 瓣放射光丝与贴地气浪（雷/冰/风灵根同样叠加 uVar 专属项，尚未逐个看图验） |

## 数据源与流水线
- 唯一数据源：`vfx-qi-v1/config/vfx_roots.json`（`roots[8]` / `tiers[5]` / `tune` 44 键，含 `variant`/`varId`/`form`）。
- 模板：`vfx-qi-v1/preview/qi-v4.html`（单文件 WebGL2，贴图 media.doubao.com 外链）。
- `tools/vfx_pipeline.py`：`build|shot|video|publish|report|stages|combos|seq|pulse|sweep|all|aura|auraseq|aurapulse|auravideo`；v5.5/v5.6 均未改脚本，build 自动注入 8 roots。
- 一键 `python3 tools/vfx_pipeline.py all --frames 14` → dist 构建 + 8 灵根双端截图 + 8 条 mp4 + 发布 + report；风灵根另有 `seq/pulse/stages --roots feng` 产物与手工八灵根拼图 `sheet_v56_{mobile,desktop}.png`。
- 校验哈希（v5.6）：模板 89310B `f633df72707fdc73f76459b51a3c2d4abfd4b1f396ca594231cec63cee43174e`｜config 7229B `2b85526a588f95a750da34a3d788898f138534c705f7c92176781a4323f4182b`｜pipeline 22277B `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`（未改）｜dist 92256B `31e5e97409285c88a66fdba18bd2eb74c32a01bd9404e561579873c44433a655`。
- 历史哈希（v5.5）：模板 82365B `4be238b4…`｜config 6569B `eb70ecc8…`｜dist 84836B `f8335f7e…`。

## 发布记录
- v5.6：`all --frames 14`（logs_v56.txt）16 张截图 + 8 条视频完成后，publish 再报 lark-cli code 99991661（瞬态，连续第三轮）；手动 `lark-cli apps +deploy` 一次成功 → release `7720992111895071674` finished；curl 校验线上含 `"key": "feng"`、`uVar > 2.5`、`wScB`、`uVar > 0.5 && uVar < 1.5`、`uVar > 1.5 && uVar < 2.5`、`vForm > 6.5`。
- 旧 7 灵根回归：与 v5.5 备份逐像素对比（UI 以上区域）双端 maxdiff=0。
- v5.5：release `7720976451755477977` finished；v5.4：release `7720960523433315271` finished。

## 接入建议（待青鸾定）
- 全部仍是 WebGL2 样张，未写 Android/Filament `.mat`，无真机验收。uBeam/uCore/uAura/uVar 都是屏幕空间解析项；uVar 雷弧为 2D 折线解析式、冰晶为 2D 菱形/棱针解析式、风带/风刃/风丝为 2D 螺旋线与新月 SDF，接 Filament 建议改 3D mesh/条带以支持相机旋转；脉冲/外放/雷弧换帧/冰晶轨道/风刃公转现由镜头时间驱动，接引擎后改事件驱动。
- 护体灵焰需要人物 alpha 轮廓，换立绘后要重核采样半径（0.0105 / 0.031 cq）。

## 未完成
- 风/雷/冰灵根护体支线（`?mode=aura&root=…`）阶段四联/外放四联尚未单独看图；命中破坏支线未做；移动端性能实测未做（12000 光尘 + 8 气丝 + 双灵环 + 风带/风刃/雷弧/霜晶）；事件驱动未改；完整 89KB 模板/配置/脚本正文经 xz+base64 入仓未做；青鸾对 v4.3–v5.6 及真机读图评论的审计回复尚未到。
