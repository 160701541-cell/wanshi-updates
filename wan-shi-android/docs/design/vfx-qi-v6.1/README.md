# vfx-qi-v6.1 — 灵击命中支线 `?mode=hit`（2026-12-20 凌晨，夜间定时任务轮）

> **单主题**：新增第三条支线「灵击命中」。`?mode=hit`（或右上角「灵击命中」）下：人物在掌心凝出灵弹 → 飞射 → 命中右侧「试招石碑」→ 受击瞬间白热爆闪 + 石碑放射裂纹 + 八灵根本命爆发（复用 v5.9/v6.0 的五行/变异本命形态，爆发中心移到石碑受击点并收拢尺度）+ 镜头震动/泛光/色散增强 → 余波裂纹残光。v5.x 引气入体、护体灵光支线保留不动。
>
> 定位：单文件 WebGL2 样张（`dist/qi-v4.html`），**未落 Android / Filament、无真机验收**；试招石碑贴图为 `image_gen` 生成的透明底 PNG（577×720），走 `media.doubao.com` 外链。
>
> **源码已全量入仓**：`payload/` 下有模板 `qi-v4.html.xz.b64.part01..09`、流水线 `vfx_pipeline.py.xz.b64.part01..02`、配置 `vfx_roots.json.xz.b64.part01`、一键还原脚本 `restore.sh`、清单 `RESTORE.md` 与 `SHA256SUMS`。

## 本轮改动

### 1. 模板 `preview/qi-v4.html`（+ AI 贴图 `t-target`）
- **模式入口**：`MODE = (mode==='aura')?1 : ((mode==='hit')?2 : 0)`；右上角按钮加第三个「灵击命中」；副标题/阶段文案三分支（凝神→聚灵→凝势→灵击→命中→余波）。`<img id="t-target">` 载入试招石碑（`https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/Co0vbNcdRogCZdxmgk7cTLnFnbb`，file_token `Co0vbNcdRogCZdxmgk7cTLnFnbb`，610220 B，577×720 RGBA）；`IMG` 增加 `target:'t-target'`，`setup()` 循环自动建 `tex.target`（unit 6）。
- **双人站位布局**：FS_BG/VS_RIB/FS_RIB/VS_SPR/FS_SPR/VS_BOKEH/FS_BOKEH 新增 `uniform vec2 uCam`（x 相机横移，y 人物缩放）；hit 模式桌面 `camX=0.20, chScale=1.0`，手机 `camX=0.14, chScale=0.72`；非 hit 模式 `(0,1)` 严格不变。
- **试招石碑（FS_BG）**：`uTarget` 采样 + 落地椭圆影（`col*=1-0.68*exp(-dot(shp,shp))`）；碑体 `tv.rgb*vec3(0.30,0.315,0.355)+微冷底`（初版 0.40 偏亮抢脸 → 压到 0.30）；四邻 alpha 轮廓光 `mix(uTint,uHot,0.32)*tEdge*tDirT*0.30`；受击裂纹 `postK=uHit.w`：受击点 `IMP=TC+vec2(-tSz.x*0.24,0.006)`，极坐标 10 扇区（`secC=0.6283185`，`lenC=0.17+0.30*hC1`，角度抖动 `wob` 防规整星形），`lineC` 细亮裂线 + 中心焦痕 + 白热余辉，随 `postK` 衰减。
- **蓄势灵弹 + 飞射彗尾（FS_BG）**：掌心源点 `SRC=d0+vec2(0.020,-0.150*chH)`，`scl=chH/0.86`；`uHit.y` 蓄势：径向光晕+核+旋转环+星芒；`uHit.z` 飞射：`pos=SRC+dv*uHit.z`，沿飞行方向椭圆头 `head` + 白热核 `core` + 正弦摆尾的细彗尾 `trail`（改为无 `pow` 的乘法/清 clamp 写法，尾部近头宽、尾梢窄）；过人物轮廓 `mix(1,0.55,mask)`。
- **命中爆发**：脉冲块 `bC=mix(d0,IMP,hitM)`、`bSc=mix(1.0, mix(0.64,0.54,step(asp,1.0)), hitM)`（桌面 0.64 显形态、竖屏 0.54 不出屏）；hit 专用白热爆闪 `hCore+hStar(二/六瓣星芒)+hHalo` 与 14 粒朝右半圆飞散的光屑（攻击特效允许实体碎屑）；`aW=uAura.w+uHit2.x*hitM` 驱动通用放射光丝与五行/变异本命爆发形态（复用 v5.9/v6.0 全部分支，爆发中心即石碑）；贴地气浪仍用 `uAura.w`。
- **后处理（FS_COMP）**：新增 `uHit2=(hitBurst,hitShake,hitFlash,hitCa)` 与 `uFxTint`；镜头冲击微震 `uv += vec2(sin(t*97),cos(t*83))*0.0042*uHit2.y`；色散 `0.013*(1+3*uHit2.w)`；hit 全屏冲击泛光 `mix(uFxTint,1,0.42)*uHit2.z*(0.14+0.40*exp(-dot(cd,cd)*3.2))*...`（初版 0.30+0.78 过曝糊屏 → 降到 0.14+0.40 并加快 JS 衰减）。
- **命中时序（JS）**：`flyA=y0-hitFlyDur`；`hitCharge=sstep(pu,tDing,flyA)`（飞射后快速衰减）；`hitFlight=(pu-flyA)/hitFlyDur` 仅 `[flyA,y0)`；`hitPost=(0.55+0.45*exp(-(pu-y0)/0.14))*(1-sstep(pu,0.94,1.0))`；脉冲 `pl` 段 `hitBurst=hitBurstK`、`hitShake=pow(max(0,1-pl),2.4)*sstep(pl,0,0.05)*hitShakeK`、`hitFlash=exp(-pl*20)*sstep(pl,0,0.04)*hitFlashK`、`hitCa=exp(-pl*6.5)*sstep(pl,0,0.04)`。
- **修复后处理饱和度暗斑**：FS_COMP `mix(vec3(lr), c, uSat)` 里的 `lr` 是 ACES 前线性亮度；灵弹白热核 `lr≈3+`，`uSat≈1.12` 时外推成负值 → 白核中心出现灰黑噪点斑。改为 `mix(vec3(min(lr,0.98)), c, uSat)`，正常像素（lr≤0.98）完全不变。定位过程：逐层剥离飞射块（`dbg_nofly/dbg_noproy` 斑点消失）→ 拆 `core/head/trail` 单层均无斑点 → 发现只在叠加出高亮时出现 → 逐段截断 FS_COMP，最后锁定 `lr` 外推。

### 2. 配置 `config/vfx_roots.json`
- `tune` 46→50 键，新增：`hitFlyDur:0.055`、`hitBurstK:0.72`、`hitShakeK:0.8`、`hitFlashK:0.5`。

### 3. 流水线 `tools/vfx_pipeline.py`
- 新增 `hitseq`（蓄势/飞射/命中/余波四阶段，`?mode=hit&abs=1`，同页 `window.__fixedT` 换帧；输出 `hit_{root}_{charge,fly,hit,after}_{desktop,mobile}.png`、`sheet_hit_{root}_{view}.png`、`sheet_hit_all_{view}.png`）。
- 新增 `hitvideo`（蓄势末段→余波逐帧，`dist/video/hit_{root}.mp4`）。
- 修复 `shot(roots, mode)` 的文件前缀：`aura_` 硬编码改为 `f"{mode}_"`，避免 `--mode hit` 覆盖引气定帧。
- `--mode` 增加 `hit`；`report` 表格加「灵击命中四联」列。

## 看图迭代记录（每轮只动一个主题）
1. 首测（火/金/木/水/土桌面 + 火手机）：布局/石碑/裂纹成立；命中瞬间全屏橙雾过曝、人物被洗白 → 降 `hitBurstK 1.0→0.72`、`hitFlashK 1.0→0.5`、`hitShakeK 1.0→0.8`、JS 闪光衰减 `exp(-13pl)→exp(-20pl)`、FS 爆闪核 1.05→0.68 / 星芒 0.80→0.42 / 光屑 0.70→0.52、comp 泛光 (0.30+0.78)→(0.14+0.40)。
2. 石碑偏亮偏冷抢人物脸 → `tBody` 0.40→0.30/0.315/0.355，落地影 0.58→0.68。
3. 爆发尺度桌面 0.54 略小（土块小、焰舌细）→ `bSc` 桌面 0.64、竖屏保持 0.54。
4. 飞射拖尾初版像软蛇/宽块 → 改细锐彗尾（近头宽 0.022scl、尾梢收窄 34%、长度 0.32scl、纵向摆动 0.011scl）。
5. 灵弹白核中心灰黑斑点 → 根因是 FS_COMP 饱和度 `lr` 外推（见上），`min(lr,0.98)` 修复；放大 4–6 倍确认斑点消失。
6. 全量八灵根桌面 + 手机拼图复核：八根形态/裂纹/爆发均成立，竖屏不出屏不压脸；顶部第三按钮与灵根 8 键/品阶 5 键布局正常。

## 产物（dist/shots、dist/video）
- `hit_{jin,mu,shui,huo,tu,lei,bing,feng}_{charge,fly,hit,after}_{desktop,mobile}.png` 64 张 + `sheet_hit_{root}_{desktop,mobile}.png` 16 张 + `sheet_hit_all_{desktop,mobile}.png` 2 张。
- 汇总（本仓产物外）：`sheet_v61_hit_desktop_key.png`、`sheet_v61_hit_close_desktop.png`、`sheet_v61_hit_mobile_key.png`。
- 视频：`dist/video/hit_huo.mp4`、`hit_lei.mp4`（`hitvideo --frames 20`）；后台已重拍三按钮版引气定帧 `{root}_{desktop,mobile}.png`；引气/护体视频 `qi_{root}.mp4` 仍为 v6.0 版，本轮未重跑。
- 真图：本次仓库/Issue 直接贴本机产物路径；`hitseq`/`hitvideo` 可由 `python3 tools/vfx_pipeline.py hitseq --view both` 与 `hitvideo --roots huo,lei` 重出。

## 源码入仓（payload）
- 目录：`wan-shi-android/docs/design/vfx-qi-v6.1/payload/`
- 分片：`qi-v4.html.xz.b64.part01..09`（5801×8 + 2761 B）、`vfx_pipeline.py.xz.b64.part01..02`（5801 + 2713 B）、`vfx_roots.json.xz.b64.part01`（1777 B）、`restore.sh`、`SHA256SUMS`。
- 还原：`cd payload && bash restore.sh` → `restored/{qi-v4.html,vfx_pipeline.py,vfx_roots.json}`，随后 `sha256sum -c SHA256SUMS`（已从远端强制拉取后实测：3 项 `OK`，字节数与 sha256 与上表一致）。
- 各分片 blob sha 见 `payload/RESTORE.md`。

## 回归与哈希
- 哈希（v6.1）：
  - 模板 `preview/qi-v4.html`：138974 B，`bc66da29373272a733600cc544dea0866ea9425f85b7fbe4740c5eaeae061b30`（较 v6.0 +10942 B）
  - 配置 `config/vfx_roots.json`：7363 B，`67972e8500736200f6882f8fd39e8d94b9c77fb0df3fc376c82845f2395fb078`（8 roots / 5 tiers / 50 tune）
  - 流水线 `tools/vfx_pipeline.py`：27484 B，`4ce8828fc68a4f59b73defba7260627c892a1f8982074bdd32ddceb6a03a1c3b`
  - 产物 `dist/qi-v4.html`：142030 B，`917bc3db8692c9ecec17c4f4008bedf846d2a7d67d32a95a0f044ed74e269aed`
- 回归（vs v6.0 备份 `/tmp/v60dist.html`，实测）：
  - 引气桌面 8 根 + 引气手机前 4 根：除右上角新增「灵击命中」按钮 UI 框（约 6100 px 桌面 / 3700 px 手机）外，画面像素 maxdiff=0。
  - 护体定帧 6 图（aura jin/mu/shui/huo 桌面、jin/mu 手机）：除顶部 UI 外，差异集中在金/木/水/火刃口极亮处（lr>0.98 被 clamp 修复；aura_jin_d 约 4.5k px），属修复暗斑的预期变化。
  - 脉冲/护体外放/阶段定帧（pulse_huo、aurapulse_huo、seq_jin）：除顶部 UI 外无差异。
  - 注：回归中 `ind_bing_d` 旧版页面当次渲染全黑（备份加载异常，非画面差异），新版正常；未计入像素对比。
- 备份：`preview/.bak_v60.html`、`config/.bak_v60_roots.json`、`/tmp/bak_v60_shots/`（350 文件）。

## 发布
- 线上样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
- 发布：`lark-cli apps +deploy --file-path ./qi-v4.html --app-id app_17m7ed11fbx` → release `7721269881111858123`（status `finished`）。
- curl 线上复核：192736 B，含 `灵击命中`×14、`t-target`×2、`uHit2`×11、`uCam`×23、`hitCharge`×4、`min(lr, 0.98)`×1、`hitBurstK": 0.72`。
- `dist/report.md` 已重出（含灵击命中四联列）。

## 未完成 / 诚实口径
- 仍是 WebGL2 单文件样张，**未落 Android / Filament、无真机验收**；v5.3–v6.1 均待用户验收。
- 试招石碑为屏幕空间 2D 贴图 + 解析裂纹，非 3D 模型/材质；灵弹与命中爆发为屏幕空间解析式，接 Filament 需改 3D 弹体/粒子/贴花与事件驱动。
- 未做：雷/冰/风护体视频 `auravideo`、五行/变异护体阶段四联 `auraseq`、移动端性能实测、事件驱动；`hitvideo` 只跑了火/雷两条；石碑/裂纹/弹体常量仍多内联模板（仅 hitFlyDur/hitBurstK/hitShakeK/hitFlashK 走 config）；青鸾对 v4.3–v6.1 评论及真机读图评论的审计回复尚未到。
