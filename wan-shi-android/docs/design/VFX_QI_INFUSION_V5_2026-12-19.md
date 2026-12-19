# 灵气入体 VFX 部署口径 v6.0（2026-12-20 凌晨）

> 本文档取代 `VFX_QI_INFUSION_V4_2026-12-18.md`（该文停在 v4.3/v4.5，保留原文作历史）。本轮（v6.0）为夜间定时任务轮，单主题：**护体灵光 × 灵气外放 · 变异灵根本命爆发（雷/冰/风）**；v5.9 五行本命爆发原样保留。

## 在线样张与入口
- 地址：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （最新 release `7721066306644413368` finished）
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
| 引气入体（默认） | 入定→引气→吸收→周天圆满 | 12k 无状态光尘（五行专属形态 + 雷芒/冰晶/风丝）+ 8 根真三维螺旋气丝 + 丹田隔衣透光 + 中脉光柱（uBeam）+ 内丹气旋珠（uCore）+ 非对称呼吸/周天脉冲冲击环 + 雷弧 / 霜华菱晶 / 风带风刃（uVar）+ 热扰动折射/bloom/ACES 分级（v5.9 未动，像素回归 maxdiff=0） |
| 护体灵光（`?mode=aura`） | 凝神→灵光起→护体→灵气外放 | 贴体灵焰 + 轮廓亮边/衣面浮光 + 两道绕体水平灵环（按元素 `eRingMul` 让位）+ **v5.7 变异专属**：雷→环身雷笼、冰→扩环冰盾、风→风带/风刃绕体；**v5.8 五行专属（uElemAura）**：金→锐金剑轮（7 枚金刃放射剑轨 + 剑罡弧）、木→青木灵叶环（外 10 顺转 + 内 8 反转双叶环）、水→垂珠水帘（3 层起伏水纹环 + 12 路垂落水珠细流）、火→红莲焰瓣环（9 瓣莲焰绕腰环立）、土→悬岩碎甲（7 块五平面凸多边棱岩 + 暖金棱边 + 岩纹裂隙）；竖屏 `eW=min(1,(asp*0.62)/(0.30*chH))≈0.71` 统一收拢。**v5.9 五行本命外放（灵气外放阶段 `pl<1.5`）**：脉冲瞬间五行各以本命形态爆发——金→万剑齐发（12 道金色剑光径向迸射）、木→万叶飞花（10 片青叶外旋飞散 + 10 流萤）、水→玄水化雨（外扩破碎浪峰环 + 水雾环 + 16 路带拖尾水珠）、火→红莲盛放（12 道焰舌放射喷展 + 10 余烬）、土→崩岩碎甲（10 块五平面棱岩翻滚外抛 + 砂尘尾迹/背晕 + 砂尘环）；五行时通用 22 瓣光丝 `×(1-0.74*isE2)` 让位、贴地气浪保留；外放瞬间静态本命形态 `envE×(1+0.45*pk)` 同步一亮。**v6.0 变异本命外放（灵气外放阶段 `pl<1.5`，`isV2=step(0.001,uVarAura)`）**：脉冲瞬间雷/冰/风各以本命形态爆发——雷→霆击裂空（12 道锯齿雷蛇自丹田迸射：一维值噪声折线 + 分叉细枝 + 蛇首电芒；破碎电弧环；14 点紫白电屑）、冰→玄冰爆裂（12 枚六棱长晶放射：六边形 SDF 冰体/亮棱/中脊折光/冰屑拖尾；六出霜环；16 点六角冰星）、风→罡风环爆（3 股螺旋风痕 + 9 枚弯月风刃外扩飞旋 + 细风环）；变异时通用 22 瓣光丝 `×(1-0.74*isV2)` 让位、贴地气浪保留；`isB2=max(isE2,isV2)` 统一接管 |

## 数据源与流水线
- 唯一数据源：`vfx-qi-v1/config/vfx_roots.json`（`roots[8]` / `tiers[5]` / `tune` 46 键，含 `elemAuraK/varAuraK/auraBurstK/pulseDur/tYuan` 等）。
- 模板：`vfx-qi-v1/preview/qi-v4.html`（单文件 WebGL2，贴图 media.doubao.com 外链）。v5.8 新增 uniform `uElemAura`（vec2：x=倍率 `MODE && !varId ? elemAuraK : 0`，y=form；FS 声明 / `Ubg` 列表 / `gl.uniform2f` 三处同步）；`isE=step(0.001,uElemAura.x)`。v5.9 只在模板内改动：① aura 块 `envE = uAura.y*eK*(1.0+0.45*pk)`（静态帧 pk=0 不变）；② 脉冲块 `if(uAura.x>0.001)` 内 `isE2=step(0.001,uElemAura.x)`、通用光丝 `×(1-0.74*isE2)`，新增 `if(isE2>0.5)` 五行本命外放分支：`bK=uAura.w*uElemAura.x*f0`；爆散坐标 `RBe=mix(vec2(0.72,0.69),vec2(0.46,0.62),step(asp,1.0))`、`RU=mix(0.72,0.54,mS)`、`rB=length(rq/RBe)`、`aB=atan(rq.y/RBe.y,rq.x/RBe.x)`、`rH=0.16+0.84*pe`；径向扇区法 `si=floor((aB+off)/sp)`、`sid=mod(si,N)`（周期哈希防 ±π 接缝）、`dW=normalize(vec2(cos(ac)*RBe.x,sin(ac)*RBe.y))`、`Lr=length(...)`、`Rw=dot(rq,dW)`、`Tw=dot(rq,vec2(-dW.y,dW.x))`、`rN=Rw/Lr`（详见 `vfx-qi-v5.9/README.md`）。
- v6.0 仍只改模板：① 脉冲块 `if(uAura.x>0.001)` 内新增 `isV2=step(0.001,uVarAura)`、`isB2=max(isE2,isV2)`，通用光丝 `×(1-0.74*isB2)`；② 五行分支后新增 `else if(isV2>0.5)` 变异本命外放三支（按 `uVar` 区间：雷 `<1.5`、冰 `<2.5`、风 else），共用 `bK=uAura.w*uVarAura*f0`、`RBe=mix(vec2(0.72,0.69),vec2(0.46,0.62),mS)`、`RU=mix(0.72,0.54,mS)`、`rH=0.16+0.84*pe`；雷用径向扇区 12 道 + 折线值噪声 `jag=mix(v0,v1,jf)+0.36*v2`（`nz=se*4.4+hL*9`）与 `LenL=(0.30+0.10*mS)+(0.24+0.04*mS)*pe`；冰用径向扇区 12 枚六棱长晶 `hxD=max(|ux|,0.5|ux|+0.866|uy|)` + `rC×(1+0.14*mS)` 竖屏外推 + 隔衣透出 `omI=mix(1,0.50,mask)` + `Lb×(1+0.12*mS)`；风用 `phS=aB/2π*3+log(rB+0.38)*1.50-t*0.26` 螺旋风痕 + 9 枚新月风刃（`dOut/dIn` 双圆相减 + `eK2/bodyK/tailK`）。
- `tools/vfx_pipeline.py`：`build|shot|video|publish|report|stages|combos|seq|pulse|sweep|all|aura|auraseq|aurapulse|auravideo`；v5.5–v6.0 均未改脚本。
- 一键 `python3 tools/vfx_pipeline.py all --frames 14` → dist 构建 + 8 灵根双端截图 + 8 条 mp4 + 发布 + report；v5.9 另出 `aurapulse --roots jin,mu,shui,huo,tu --view both` 五行护体外放四联 40 张 `shots/aura_pulse_{root}_{0..3}_pl{10,28,50,78}_{desktop,mobile}.png` + 10 张 `sheet_aura_pulse_{root}_{desktop,mobile}.png`（桌面 5760×900 / 手机 1560×844）；v6.0 另出 `aurapulse --roots lei,bing,feng --view both` 24 张 + 6 张。汇总拼图 `sheet_v59_pulse_mobile_all.png`、`sheet_v59_pulse_desktop_key.png`、`sheet_v59_pulse_close_desktop.png`、`sheet_v60_pulse_mobile_all.png`、`sheet_v60_pulse_desktop_key.png`、`sheet_v60_pulse_close_desktop.png`；`sheet_aura_{desktop,mobile}.png` 维持八灵根版（`sheet_v60_aura_*` 同版副本）。
- 校验哈希（v6.0）：模板 128032B `4ed36fa843a5351041c24e3c146ee7d0dccec79584bcebfeab65ec974cf2e3f2`｜config 7272B `bb8bf6d40f367b06c7253acee3b40a2c23d2e47f84f317ac17de0f990898d8a5`（未改）｜pipeline 22277B `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`（未改）｜dist 131013B `930807bc7ced6b9268ffb03de7e8e53ff0b25249d6ced60a2847587d10a81e90`。
- 历史哈希（v5.9）：模板 116056B `d303da0768b2357b849f5b84797a005236eac453268723fff97468cbea1e9934`｜config 7272B `bb8bf6d4…`｜pipeline 22277B `47baef34…`｜dist 119037B `0f37e15bb4939a41ef8dabe503bbd75ec285ffa8567774fd253501bee2303e85`。
- 历史哈希（v5.8）：模板 103733B `aba7bce3…`｜config 7272B `bb8bf6d4…`｜dist 106714B `ace548f9…`。

## 发布记录
- v6.0：`all --frames 14`（logs_v60.txt，EXIT=1）16 张截图 + 8 条视频完成后，publish 仍报 lark-cli code 99991661（瞬态，连续第七轮）；手动 `lark-cli apps +deploy` 一次成功 → release `7721066306644413368` finished；curl 181682 B 含 `isV2`(3)、`isB2`(2)、`uVarAura`(9)、`uElemAura`(10)、「霆击裂空」「玄冰爆裂」「罡风环爆」「五行本命外放」「变异本命外放」（各 1–2）；report 补跑。
- 回归（v6.0）：引气 8 根×双端 16 图 + 护体定帧 8 根×双端 16 图 + 五行护体外放 40 图（共 72 图）vs v5.9 备份 `/tmp/bak_v59_shots/` 逐像素 maxdiff=0（72/72）。
- v5.9：release `7721045527693544427` finished；回归：引气 16 图 + 护体 16 图 vs v5.8 备份 maxdiff=0。
- v5.8：release `7721025915685915940` finished；v5.7：`7721011463624035545`；v5.6：`7720992111895071674`；v5.5：`7720976451755477977`；v5.4：`7720960523433315271`。

## 接入建议（待青鸾定）
- 全部仍是 WebGL2 样张，未写 Android/Filament `.mat`，无真机验收。uBeam/uCore/uAura/uVar/uVarAura/uElemAura 都是屏幕空间解析项；v5.8 五行专属形态、v5.9 五行本命外放、v6.0 变异本命外放全为 2D 解析式（扇区剑形/叶形/浪峰环+水珠列/焰舌/五平面多边岩/锯齿雷蛇/六棱冰晶/螺旋风痕+弯月风刃），接 Filament 建议改 3D mesh/条带/粒子系统以支持相机旋转；脉冲/外放爆发/雷弧换帧/冰晶轨道/风刃公转/剑轮叶环公转现由镜头时间 + `uPulse` 驱动，接引擎后改事件驱动。
- 护体灵焰需要人物 alpha 轮廓，换立绘后要重核采样半径（0.0105 / 0.031 cq）。
- 后处理自带热扰动折射（`tune.hazeK=0.0085`）会让锐利几何边缘在定帧里略有波动感；v5.8–v6.0 未改全局后处理。

## 未完成
- 雷/冰/风护体视频（`auravideo` 未跑）；五行/变异护体阶段四联 `auraseq` 未跑（外放四联 v5.9 五行、v6.0 变异均已补）；命中破坏支线未做；移动端性能实测未做（12000 光尘 + 8 气丝 + 双灵环 + 剑轮/叶环/水帘/焰瓣/棱岩/风带/风刃/雷弧/霜晶 + 外放爆发）；事件驱动未改；完整 110KB+ 模板/配置/脚本正文经 xz+base64 入仓未做；形态常量与爆发强度常量（`LenL`/`wb`/`rC`/`Lb`/`Lw`/`RBe`/`RU`/`bK` 系数等）仍内联模板，仅 `elemAuraK`/`varAuraK`/`auraBurstK`/`pulseDur`/`tYuan` 走 config；青鸾对 v4.3–v6.0 及真机读图评论的审计回复尚未到。
