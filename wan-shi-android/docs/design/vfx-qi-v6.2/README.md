# vfx-qi-v6.2 — 默认引气支线「起手落座」前奏（2026-12-20 下午，夜间定时任务轮）

> **单主题**：在默认引气入体支线的自动时间线最前面，加入 2.8 s 前奏「起手 → 落座 → 入定」：冷开场渐显立姿剪影 → 下坐 → 一股半透明灵息气帘自足下上卷（帘上仍是立姿、帘下已显坐姿，擦除式换姿，不叠影）→ 气帘过冠、坐姿由暗渐亮、落座地尘环扩散 → 入定；随后 `tEff = t - introDur` 无缝接回原有 `cycDur=18s` 引气周期。`?abs=1` 定帧、护体灵光 `?mode=aura`、灵击命中 `?mode=hit` 不触发前奏，逐像素不变。
>
> 定位：单文件 WebGL2 样张（`dist/qi-v4.html`），**未落 Android / Filament、无真机验收**；立姿为 `image_gen`（seedream_5.5）生成的透明底 PNG（560×1295 RGBA），走 `media.doubao.com` 外链。
>
> **源码已全量入仓**：`payload/` 下有模板 `qi-v4.html.xz.b64.part01..09`、流水线 `vfx_pipeline.py.xz.b64.part01..02`、配置 `vfx_roots.json.xz.b64.part01`、一键还原脚本 `restore.sh`、清单 `RESTORE.md` 与 `SHA256SUMS`（叠影修正后已更新并远端实测还原 3 项 OK）。

## 本轮改动

### 1. 模板 `preview/qi-v4.html`（+ AI 贴图 `t-stand`）
- **新贴图**：`<img id="t-stand">` 载入立姿修士（外链 `https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/LKJobVLo9oeVh8xLcIYcJHUWnAb`，file_token `LKJobVLo9oeVh8xLcIYcJHUWnAb`；`image_gen` 透明底原图 1330×1773 → 裁边 747×1728 → 缩至 560×1295 RGBA）。`IMG` 增加 `stand:'t-stand'`，`Ubg` 新增 `uStand`（TEXTURE7，与既有贴图绑定方式一致）。
- **新 uniform（三处同步）**：FS_BG 声明并上传 `uIntro(vec4: 立姿不透明度 standK / 坐姿不透明度 seatK / 立姿下沉 standY / 坐姿受光 litK)`、`uIntro2(vec4: 气帘上卷进度 sweepY / 气帘强度 sweepK / 地尘 dustK / 0)`。
- **起手立势（FS_BG）**：`STAND_ASP=0.43230`；立姿压暗成冷剪影 `vec3(0.068,0.078,0.105)+vec3(0.0035,0.0045,0.0065)`（初版立姿太亮像正片主角，现压到 0.068–0.105 的冷剪影），四向 alpha 冷色轮廓光 `mix(vec3(.62,.72,.94), mix(uTint,uHot,.20), .28)` + 极缓吐纳微动 + 足下接触暗影；`sIn=uIntro.x*(sweepK>0.001 ? 1-wSeat : 1)`。
- **灵息气帘 · 擦除式换姿**：`introWipeSeat(py,chH,Dy)`：`sy = mix(Dy-0.46chH, Dy+0.63chH, sweepY)`，`wSeat = 1 - smoothstep(sy-0.11chH, sy+0.045chH, py)`——帘下坐姿、帘上立姿；气帘本体用 `uFlow` 可平铺流纹 + 多股 `strands` + 细亮芯 `core` 加色叠加，色 `veilC = mix(mix(uTint,uHot,0.28), vec3(.92,.94,1.0), 0.26)`（五行/变异各自本命色偏暖冷混合，不抢纯白）；不用规则点阵星屑（初版点阵+橙光条被否）。落座时地尘椭圆环 `uIntro2.z` 扩散。
- **坐姿受光与专属光效隔离**：`mask *= uIntro.y * wSeat`；`litK<0.999` 时 body 在暗剪影 `silBody` 与原色间 `mix(silBody, body, litK)`；坐姿专属光效（地灵环 / 头后光晕 / 丹田外侧 / 宽域光晕）乘 `seatVis`；`uCore/uBeam/uBeamFil` 由 JS 乘 `seatReady`，`uBrK/uBokehK` 乘 `pVis`，`uQi/uHaze` 改用 `qiEff`——目的：起手阶段坐姿的丹田光/头后柔光/气旋/光尘完全不外溢，不把立姿的脸/衣染红（火灵根实测）。
- **JS frame 前奏时间线**（仅 `introOn = (MODE===0 && ABS_AUTO)`；`iDur = TUNE.introDur ?? 2.8`、`iQi = TUNE.introQi ?? 0.14`）：
  - `t < iDur` 时：`tEff=0`（不推进引气周期）；`qiEff = QI*(iQi+(1-iQi)*sstep(t, iDur*.50, iDur))`；`ABS_E=0`（杀丹田/气丝/周天脉冲/光柱/凝丹）；`sit=sstep(t,iDur*.34,iDur*.62)`、`standIn=sstep(t,0,.50)`、`standK=standIn*(1-sstep(t,iDur*.62,iDur*.74))`、`standY=-0.055*chH*sit`、`seatK=sstep(t,iDur*.31,iDur*.37)`、`litK=.18+.82*sstep(t,iDur*.44,iDur*.74)`、`sweepY=sstep(t,iDur*.34,iDur*.68)`、`sweepK=sstep(t,iDur*.31,iDur*.37)*(1-sstep(t,iDur*.64,iDur*.72))`、`dustK=exp(-((t-iDur*.58)/(iDur*.15))²)*sstep(t,iDur*.40,iDur*.56)`、`seatReady=seatK*(sweepK>0.001 ? sstep(sweepY,.28,.72) : sstep(t,iDur*.64,iDur*.74))`、`pVis=sstep(t,iDur*.46,iDur*.96)`。
  - 阶段文案：前奏新增「起 手 / 落 座 / 入 定」（`t<iDur*.34` / `<iDur*.62` / 其余）；`t ≥ iDur` 后所有前奏因子回默认（standK=0, seatK=1, standY=0, litK=1, sweepY=2, sweepK=0, dustK=0, seatReady=1, pVis=1）并 `tEff=t-iDur`，保证旧帧逐像素不变。
- **叠影修正**：初版 `seatK=sstep(t,iDur*.28,iDur*.35)` 起亮早于气帘 `sweepK`（.31），在 t≈0.80–0.868 s 间坐姿先显形、叠在立姿上（桌面 89k/192k 差异像素、手机 46k/101k、maxdiff 110；六联采样点 0.35/0.95 刚好错过，是抽视频帧才发现的）。单变量改为 `seatK=sstep(t,iDur*.31,iDur*.37)`（与气帘同起点，气帘未起前坐姿不显形）；改后 t=0.82 / 0.868 叠影消失，其余 10 个采样时刻（0.35/0.78/0.90/0.95/1.0/1.15/1.32/1.62/2.6/3.2）逐个 maxdiff=0。

### 2. 配置 `config/vfx_roots.json`
- `tune` 50→52 键，新增：`introDur:2.8`、`introQi:0.14`（前奏时长 / 起手静默底噪比例；口味待用户反馈，可只调这两键再 `build`）。roots / tiers 未动。

### 3. 流水线 `tools/vfx_pipeline.py`
- 新增 `intro(roots, view)`：每根六帧 `t=[0.35, 0.95, 1.32, 1.62, 2.6, 7.66]` / labels `lishi, qishou, luozuo, huaxing, ruding, yinqi`；不传 `abs` 走自动时间线、同页 `window.__fixedT` 换帧（等 1400/900/600ms；手机 390×844 每帧 600ms）；输出 `intro_{root}_{i}_{label}_{view}.png`、`sheet_intro_{root}_{view}.png`、`sheet_intro_all_{view}.png`；默认 `view=mobile`，需显式 `--view both`。
- 新增 `introvideo(roots, frames=48, fps=8)`：t=0 → `introDur+4=6.8s` 逐帧冻结渲染 → `dist/video/intro_{root}.mp4`（540×960 / 8fps / 48 帧；每帧约 8.5 s，单根约 7 分钟）。
- `report` 表格增加「起手入定六联」列。

## 看图迭代记录（每轮只动一个变量）
1. 初版：立姿立绘直接渐显太亮像正片主角 → 压暗成冷剪影（0.068/0.078/0.105）+ 冷色定向轮廓光；起手点阵星屑 + 横贯橙光条难看 → 删点阵、改气帘上卷擦除、收窄叠流纹。
2. 全页交叉淡化会立/坐叠影 → 改 `introWipeSeat` 擦除式（帘上立姿、帘下坐姿），淡入淡出仅保留在帘边一窄条。
3. 火灵根立姿脸被坐姿头部柔光 / 丹田外溢 / 光尘染红、气旋穿帮 → 引入 `seatVis` / `seatReady` / 前奏 `ABS_E=0` / `qiEff` 渐起 / `pVis` 抑制；火桌面+手机关键帧复核成立。
4. 全量八灵根 `intro --view both`：桌面 48 帧 + 手机 48 帧拼图复核：八根色相/气帘色/落座/入定/引气均成立；竖屏不出屏、不压脸；起手立姿不染脸；八键+品阶 5 键布局正常。
5. 视频抽帧发现 t≈0.82–0.868 s 立/坐叠影 → 单变量改 `seatK` 与气帘同起点；逐帧对比确认仅该两帧有变化且叠影消失，视频/拼图重出。

## 产物（dist/shots、dist/video）
- `intro_{jin,mu,shui,huo,tu,lei,bing,feng}_{0..5}_{lishi,qishou,luozuo,huaxing,ruding,yinqi}_{desktop,mobile}.png` 96 张。
- `sheet_intro_{root}_{desktop,mobile}.png` 16 张 + `sheet_intro_all_{desktop,mobile}.png` 2 张（桌面 2160×1800、手机 960×2768）。
- 视频：`dist/video/intro_huo.mp4`、`dist/video/intro_lei.mp4`（`introvideo --roots huo,lei --frames 48`；540×960 / 8fps / 48 帧）。
- `dist/report.md` 重出（含起手入定六联列）。
- 复现：`python3 tools/vfx_pipeline.py intro --view both`；`python3 tools/vfx_pipeline.py introvideo --roots huo,lei --frames 48`。

## 源码入仓（payload）
- 目录：`wan-shi-android/docs/design/vfx-qi-v6.2/payload/`
- 分片：`qi-v4.html.xz.b64.part01..09`（5801×8 + 5281 B）、`vfx_pipeline.py.xz.b64.part01..02`（5801 + 3241 B）、`vfx_roots.json.xz.b64.part01`（1753 B）、`restore.sh`（643 B）、`SHA256SUMS`（267 B）、`RESTORE.md`。
- 还原：`cd payload && bash restore.sh` → `restored/{qi-v4.html,vfx_pipeline.py,vfx_roots.json}`，随后 `sha256sum -c SHA256SUMS`。叠影修正后重新打包：仅 `part01`/`part09`/`SHA256SUMS` 变化（其余 11 片 blob sha 与首次上传一致），已带旧 sha 更新；**从远端 `main` 重新 sparse clone 后实测：3 项全部 `OK`，`cmp` 与本地工作文件逐字节一致**。
- 各分片 blob sha 与目标文件哈希见 `payload/RESTORE.md`。

## 回归与哈希
- 哈希（v6.2，修正后）：
  - 模板 `preview/qi-v4.html`：146228 B，`4cdfdd155ad383601ec7d2bfdee924bb1af9a1890f8e10e62729fdcd5c2df601`（修正前 146138 B `04a78527…`；较 v6.1 +7254 B）
  - 配置 `config/vfx_roots.json`：5973 B，`8c5a12f28355ad6420253c05d692d03adc6147d89c6e3f79e1f8f06dc635fbc4`（8 roots / 5 tiers / 52 tune；roots/tiers 与 v6.1 完全一致，tune 仅 +introDur/+introQi，文件因序列化空白更紧凑而字节减少）
  - 流水线 `tools/vfx_pipeline.py`：32451 B，`9edf20cdf7b5745547ba8197509516f39f3209e10d1059bfbc884c2d38df8773`
  - 构建产物 `dist/qi-v4.html`：149318 B，`e5c2c18ebcef1e670b1af2ad42997168828584fd771206aac2f5b2e46efe777a`
- 回归（vs v6.1 备份 `preview/.bak_v61.html` + `config/.bak_v61_roots.json` 重建旧页 `/tmp/v61proj/dist/qi-v4.html`）：
  - `huo_desktop`、`huo_mobile`、`hit_huo_hit_desktop`、`aura_huo_desktop` 逐像素 maxdiff=0 / diffpx=0（`?abs=1` 定帧不触发前奏）。
  - 叠影修正前后（`/tmp/v62a_dist.html` vs `dist/qi-v4.html`，huo，桌面+手机 ×12 时刻）：仅 t=0.82/0.868 两帧有差（叠影消失），其余 10 帧 maxdiff=0。
- 备份：`preview/.bak_v61.html`、`config/.bak_v61_roots.json`、`preview/.bak_v62a.html`（修正前 v6.2 模板）、`/tmp/v62a_dist.html`、`/tmp/bak_v61_shots/`。

## 发布
- 线上样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
- 发布：叠影修正后 `lark-cli apps +deploy --file-path ./qi-v4.html --app-id app_17m7ed11fbx` → release `7721290279059459019`（status `finished`）。注：修正前曾发布过 release `7721286151734463433`，已被本次取代。
- curl 线上复核：200061 B（含平台注入脚本），含 `seatK = sstep(t, iDur * 0.31, iDur * 0.37)`×2、`introWipeSeat`×2、`uIntro2`×15、`uStand`×8、`t-stand`×2、`introDur": 2.8`、`introQi": 0.14`、`起 手`×1；旧串 `0.28, iDur * 0.35` 为 0。
- `dist/report.md` 已重出。

## 未完成 / 诚实口径
- 仍是 WebGL2 单文件样张，**未落 Android / Filament、无真机验收**；v5.3–v6.2 均待用户验收。
- 立姿是屏幕空间 2D AI 贴图（非 3D 模型/骨骼动画），前奏是屏幕空间气帘擦除 + 亮度/遮挡调度，不是真正的 3D 角色起身/落座动画；接 Filament 需换 3D 姿态/动画与 3D 气帘粒子和事件驱动。
- 未做：雷/冰/风护体视频 `auravideo`、五行/变异护体阶段四联 `auraseq`、移动端性能实测、事件驱动；引气/护体 `qi_*.mp4` 仍为 v6.0 版（`video()` 带 `abs=1` 不录前奏）；前奏多数常量仍内联模板（仅 `introDur`/`introQi` 走 config）；`hitvideo` 只跑火/雷；仓库旧 V4 部署文档仍停 v4.3；青鸾对 v4.3–v6.2 评论及真机读图评论的审计回复尚未到。
- 待用户拍板：`introDur=2.8s`、`introQi=0.14` 是否合口味；四/五灵根伪灵根灰浊程度、`hazeK=0.0085` 是否整体调低；手机 8 键 + 三按钮布局空间紧。
