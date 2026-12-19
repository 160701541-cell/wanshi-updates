# 灵气入体 VFX 部署口径 v5.8（2026-12-19 夜）

> 本文档取代 `VFX_QI_INFUSION_V4_2026-12-18.md`（该文停在 v4.3/v4.5，保留原文作历史）。本轮（v5.8）为夜间定时任务轮，单主题：护体灵光 × 五行专属形态。

## 在线样张与入口
- 地址：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （最新 release `7721025915685915940` finished）
- 参数：`?root=jin|mu|shui|huo|tu|lei|bing|feng`｜`?tier=1..5`（单=天灵根，双/三=真灵根，四/五=伪灵根；雷/冰/风灵根为变异天灵根，品阶行置灰）｜`?mode=aura`（护体灵光支线；不传即引气入体）｜`?qi=0..1`（环境灵气浓度）｜`?abs=0..1`（吸收程度，固定帧）｜`?t=秒`（冻结时间）
- 页面右上角「引气入体 / 护体灵光」切换；底部一排 8 个灵根键（金木水火土雷冰风；手机 11px 一行放下）、二排品阶，`?abs` 不传时走 18s 自动阶段并在底部显示阶段字幕。

## 灵根体系
- 五行：金 form0 / 木 form1 / 水 form2 / 火 form3 / 土 form4，色相与形态参数在 `config/vfx_roots.json`。
- 变异灵根（独立于五行，天生单一属性 → 「变异天灵根」，不参与双/三/四/五品阶组合）：
  - **雷** `?root=lei`：`variant:true`、`varId:1`、`form:5`；tint [0.58,0.40,1.0] / hot [0.86,0.80,1.0]。光尘 form=5：斜向拉丝 + 分帧瞬移跳动 + 高频爆闪 + 值噪声锯齿断口。紫电雷弧（FS_BG uVar=1）：5 道值噪声折线电弧，`floor(t*5+k*1.37)` 分帧换向/换长度，亮帧全开灭帧留余辉，贴身段隔衣透出 ×0.45。**v5.7 护体模式**：`uVarAura>0` 时改「环身雷笼」——中心抬到胸腹之间、360° 环身扇面（0.18..6.10，底留缺口）、弧长 0.32–0.64chH×lSc、摆幅 0.052chH×lSc、亮度 ×1.24×aK；竖屏 `lSc=min(1,(asp*0.46)/(0.42*chH))≈0.38` 收拢不裁屏。
  - **冰** `?root=bing`（v5.5 新增）：`variant:true`、`varId:2`、`form:6`；tint [0.50,0.78,1.0] / hot [0.84,0.95,1.0]。光尘 form=6：六出冰晶，如雪缓落、轻摆、缓慢自转、棱面反光游移；FS_SPR：六边形棱晶 + 六棱分面明暗 + 棱边高光。FS_BG uVar=2：六出霜华（两层冰棱针）+ 绕体浮冰菱晶 ×5。**v5.7 护体模式**：霜华外扩（L1 0.275 / L2 0.17，亮度 0.74/0.43×aK）+ 菱晶扩环成「冰盾」（x 半径 0.345chH×wScI、竖向摆幅 0.115chH×wScI、转速 0.50、尺寸 ×1.22、亮度 1.02×aK）；`wScI=min(1,(asp*0.43)/(0.345*chH))`（桌面 1、竖屏≈0.41，竖屏晶体尺寸 ≥0.8）。
  - **风** `?root=feng`（v5.6 新增）：`variant:true`、`varId:3`、`form:7`；tint [0.42,0.90,0.76] / hot [0.82,1.0,0.92] / core [0.95,1.0,0.97]。光尘 form=7：青白风丝沿切向拉长、高频掠行轻颤 + 快闪；FS_SPR：抛物线弯脊 + 凸侧锐利前缘 + 尾端渐隐。FS_BG uVar=3 三层：① 穿场风丝 ×3；② 绕体风带（双股螺旋，`zz=cos(ay)` 判前后，伴随细丝 + 奔流气流粒）；③ 掠体弯月风刃 ×3（新月 SDF 沿倾斜椭圆轨道绕身飞掠）。竖屏适配 `wSc`/`wScB` 收拢轨道与刃体，桌面为 1。**v5.7 护体模式**：未改，实测本就绕体成立。
  - 雷/冰/风共用 uniform `uVar`（0=无，1=雷，2=冰，3=风）+ `uVarAura`（护体变异倍率：`MODE && varId ? tune.varAuraK : 0`）；FS_BG 用区间条件：雷 `uVar>0.5 && uVar<1.5`、冰 `uVar>1.5 && uVar<2.5`、风 `uVar>2.5`；FS_SPR：雷 `4.5..5.5`、冰 `5.5..6.5`、风 `>6.5`。
  - 三个变异灵根驱动同构：`env=(0.30+0.80*uAbs)*smoothstep(0.06,0.42,uAbs)*(0.35+0.75*uQi)*(0.80+0.20*breath)*(1+0.85*uPulseK.x*pk)` → 入定无专属项 → 引气起 → 吸收/周天圆满最旺、脉冲爆闪。

## 两套支线
| 支线 | 阶段（18s 自动循环） | 核心视觉 |
|---|---|---|
| 引气入体（默认） | 入定→引气→吸收→周天圆满 | 12k 无状态光尘（五行专属形态 + 雷芒/冰晶/风丝）+ 8 根真三维螺旋气丝 + 丹田隔衣透光 + 中脉光柱（uBeam）+ 内丹气旋珠（uCore）+ 非对称呼吸/周天脉冲冲击环 + 雷弧 / 霜华菱晶 / 风带风刃（uVar）+ 热扰动折射/bloom/ACES 分级（v5.8 未动，像素回归 maxdiff=0） |
| 护体灵光（`?mode=aura`） | 凝神→灵光起→护体→灵气外放 | 贴体灵焰 + 轮廓亮边/衣面浮光 + 两道绕体水平灵环（按元素 `eRingMul` 让位）+ 外放 22 瓣放射光丝与贴地气浪；**v5.7 变异专属**：雷→环身雷笼、冰→扩环冰盾、风→风带/风刃绕体；**v5.8 五行专属（uElemAura）**：金→锐金剑轮（7 枚金刃放射剑轨 + 剑罡弧）、木→青木灵叶环（外 10 顺转 + 内 8 反转双叶环）、水→垂珠水帘（3 层起伏水纹环 + 12 路垂落水珠细流）、火→红莲焰瓣环（9 瓣莲焰绕腰环立）、土→悬岩碎甲（7 块五平面凸多边棱岩 + 暖金棱边 + 岩纹裂隙）；竖屏 `eW=min(1,(asp*0.62)/(0.30*chH))≈0.71` 统一收拢 |

## 数据源与流水线
- 唯一数据源：`vfx-qi-v1/config/vfx_roots.json`（`roots[8]` / `tiers[5]` / `tune` 46 键，新增 `elemAuraK:1.0`；含 `variant`/`varId`/`form`/`varAuraK`）。
- 模板：`vfx-qi-v1/preview/qi-v4.html`（单文件 WebGL2，贴图 media.doubao.com 外链）。v5.8 新增 uniform `uElemAura`（vec2：x=倍率 `MODE && !varId ? elemAuraK : 0`，y=form；FS 声明 / `Ubg` 列表 / `gl.uniform2f` 三处同步）；`isE=step(0.001,uElemAura.x)` 为 0 时严格不进分支，专属形态写在 aura 块内 `if (isE>0.5)`，按 `wJ/wM/wS/wH/wT` 分元素执行。
- `tools/vfx_pipeline.py`：`build|shot|video|publish|report|stages|combos|seq|pulse|sweep|all|aura|auraseq|aurapulse|auravideo`；v5.5–v5.8 均未改脚本。
- 一键 `python3 tools/vfx_pipeline.py all --frames 14` → dist 构建 + 8 灵根双端截图 + 8 条 mp4 + 发布 + report；v5.8 另出 8 根护体定帧 `shots/aura_{jin..feng}_{desktop,mobile}.png`、八灵根护体手机拼图 `sheet_v58_aura_mobile.png`（3120×844）、桌面全拼 `sheet_v58_aura_desktop.png`（11520×900）、特写 `sheet_v58_close_desktop.png`（2970×1080）/`sheet_v58_close_mobile.png`（2775×450）；`sheet_aura_{desktop,mobile}.png` 现为八灵根版（5 元素 + 3 变异）。
- 校验哈希（v5.8）：模板 103733B `aba7bce32208ec121c956b24ffeb3bc3d4c10710a4384cd1e181973ea9038151`｜config 7272B `bb8bf6d40f367b06c7253acee3b40a2c23d2e47f84f317ac17de0f990898d8a5`｜pipeline 22277B `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`（未改）｜dist 106714B `ace548f90478fb855a9a5e5c53910bbbf259947a67a8979900cfd5dc49e0be2f`。
- 历史哈希（v5.7）：模板 90740B `303c4a88…`｜config 7250B `7e1b844a…`｜dist 93703B `81747610…`。

## 发布记录
- v5.8：`all --frames 14`（logs_v58.txt）16 张截图 + 8 条视频完成后，publish 仍报 lark-cli code 99991661（瞬态，连续第五轮）；手动 `lark-cli apps +deploy` 一次成功 → release `7721025915685915940` finished；curl 157383 B 含 `uniform vec2 uElemAura`(1)、`elemAuraK`(4)、`wJ`(3) 及五种形态关键字（各 2）；report 重生成为 8 行。
- 回归（v5.8）：引气 8 根×双端 16 图 vs v5.7 备份整图（含底 UI）maxdiff=0；护体变异 雷/冰/风×双端 6 图 vs v5.7 备份 maxdiff=0；五行护体为本轮改动对象未回比。
- v5.7：release `7721011463624035545` finished；v5.6：`7720992111895071674`；v5.5：`7720976451755477977`；v5.4：`7720960523433315271`。

## 接入建议（待青鸾定）
- 全部仍是 WebGL2 样张，未写 Android/Filament `.mat`，无真机验收。uBeam/uCore/uAura/uVar/uVarAura/uElemAura 都是屏幕空间解析项；v5.8 五行专属形态全为 2D 解析式（金=旋转局部坐标剑形、木=双环椭圆轨道局部叶形、水=起伏环 + 垂落水珠列、火=环立局部瓣形、土=五平面凸多边形），接 Filament 建议改 3D mesh/条带以支持相机旋转；脉冲/外放/雷弧换帧/冰晶轨道/风刃公转/剑轮叶环公转现由镜头时间驱动，接引擎后改事件驱动。
- 护体灵焰需要人物 alpha 轮廓，换立绘后要重核采样半径（0.0105 / 0.031 cq）。
- 后处理自带热扰动折射（`tune.hazeK=0.0085`）会让锐利几何边缘在定帧里略有波动感；v5.8 未改全局后处理。

## 未完成
- 雷/冰/风护体视频（`auravideo` 未跑）；五行护体阶段/外放四联（仅 huo v5.3 旧版、lei/bing/feng v5.7）；命中破坏支线未做；移动端性能实测未做（12000 光尘 + 8 气丝 + 双灵环 + 剑轮/叶环/水帘/焰瓣/棱岩/风带/风刃/雷弧/霜晶）；事件驱动未改；完整 90KB+ 模板/配置/脚本正文经 xz+base64 入仓未做；形态常量（金刃尺寸、叶环半径、水帘层高、焰瓣高宽、棱岩平面等）仍内联模板，仅 `elemAuraK`/`varAuraK` 走 config；青鸾对 v4.3–v5.8 及真机读图评论的审计回复尚未到。
