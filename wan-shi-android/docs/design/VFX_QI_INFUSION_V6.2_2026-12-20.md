# 《万世》修仙灵气特效 WebGL2 样张部署文档（v6.2，2026-12-20）

> 本文件是部署文档 v6.x 续篇；历史沿革见同目录 `VFX_QI_INFUSION_V6.1_2026-12-20.md`、`VFX_QI_INFUSION_V5_2026-12-19.md` 与本地完整版 `VFX_QI_INFUSION_V4_2026-12-18.md`（正文至 v6.2）。

## 线上入口

- 样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （app_id `app_17m7ed11fbx`）
- 当前 release：`7721290279059459019`（v6.2，含叠影修正，status `finished`）；产物 `dist/qi-v4.html` 149318 B，sha256 `e5c2c18ebcef1e670b1af2ad42997168828584fd771206aac2f5b2e46efe777a`。修正前曾发布 `7721286151734463433`，已取代。
- 模式入口：默认 = 引气入体（自动时间线最前新增 2.8s「起手→落座→入定」前奏；`?abs=1` 定帧不触发）；`?mode=aura` / 右上按钮 = 护体灵光；`?mode=hit` / 右上按钮 = 灵击命中；`?root=jin|mu|shui|huo|tu|lei|bing|feng`、`?tier=1..5`。

## 版本要点（v5.4 → v6.2）

| 版本 | 主题 |
|---|---|
| v5.4–5.6 | 变异三灵根 雷/冰/风 |
| v5.7 | 护体灵光 × 变异 |
| v5.8 | 护体灵光 × 五行 |
| v5.9 | 护体 × 外放 · 五行本命爆发 |
| v6.0 | 护体 × 外放 · 变异本命爆发 |
| v6.1 | 灵击命中 `?mode=hit` |
| v6.2 | 默认引气支线「起手落座」前奏：冷开场立姿剪影 → 下坐 → 灵息气帘上卷擦除式换姿 → 过冠受光/落座地尘 → 入定 → 接回 18s 引气周期；新增 `introDur=2.8`、`introQi=0.14` 两 tune 键；`intro`/`introvideo` 子命令；叠影修正（`seatK` 与气帘同起点 0.31→0.37） |

## 本轮改动摘要（v6.2）

- 模板：`<img id="t-stand">` 立姿贴图（`image_gen` 透明底 560×1295 RGBA，file_token `LKJobVLo9oeVh8xLcIYcJHUWnAb`）；FS_BG 新 uniform `uStand`/`uIntro`/`uIntro2` + `introWipeSeat()` 擦除式换姿；立姿压暗冷剪影 + 冷轮廓光；灵息气帘 `uFlow` 流纹 + 多股 strands + 亮芯；坐姿 `litK` 渐亮、`seatVis/seatReady/pVis/qiEff` 隔离前奏期间丹田/光晕/气旋/光尘；前奏 `ABS_E=0`；阶段文案「起 手 / 落 座 / 入 定」；t≥iDur 所有前奏因子回默认保证旧帧逐像素不变。
- 配置：tune 50→52（+`introDur:2.8`、`introQi:0.14`）；roots/tiers 未动。
- 流水线：`intro(roots, view)`（六帧：立势/起手/落座/化形/入定/引气，`--view both` 出 96 张 + 拼图）、`introvideo(roots, frames=48, fps=8)`（t=0→6.8s，540×960）、`report` 加「起手入定六联」列。
- 叠影修正：初版 `seatK=sstep(t,iDur*.28,iDur*.35)` 早于气帘起点，t≈0.82–0.868s 坐姿叠在立姿上；改 `seatK=sstep(t,iDur*.31,iDur*.37)`，其余 10 个采样时刻 maxdiff=0。

## 源码与还原（全量入仓）

- v6.2 模板/配置/流水线/README：`wan-shi-android/docs/design/vfx-qi-v6.2/`
- 源码分片：`payload/qi-v4.html.xz.b64.part01..09`、`payload/vfx_pipeline.py.xz.b64.part01..02`、`payload/vfx_roots.json.xz.b64.part01`，附 `restore.sh`、`SHA256SUMS`、`RESTORE.md`（含各片 blob sha）。
- 还原：`cd wan-shi-android/docs/design/vfx-qi-v6.2/payload && bash restore.sh`（从远端 `main` 重新 sparse clone 后实测 3 个文件 sha256 全 `OK`，`cmp` 与本地工作文件逐字节一致）。
- 哈希：模板 146228 B `4cdfdd155ad383601ec7d2bfdee924bb1af9a1890f8e10e62729fdcd5c2df601`；配置 5973 B `8c5a12f28355ad6420253c05d692d03adc6147d89c6e3f79e1f8f06dc635fbc4`；流水线 32451 B `9edf20cdf7b5745547ba8197509516f39f3209e10d1059bfbc884c2d38df8773`。

## 本地流水线（复现）

```bash
cd /home/user/Doubao/chats/38461040340974082/vfx-qi-v1
python3 tools/vfx_pipeline.py build
python3 tools/vfx_pipeline.py intro --view both
python3 tools/vfx_pipeline.py introvideo --roots huo,lei --frames 48
python3 tools/vfx_pipeline.py all --frames 14
```

- 调参只改 `config/vfx_roots.json` 或 `preview/qi-v4.html`，禁止手改 `dist/qi-v4.html`。
- 立姿贴图：`image_gen`（seedream_5.5）生成，透明底原图 1330×1773 → 裁边 747×1728 → 560×1295 RGBA；外链 `https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/LKJobVLo9oeVh8xLcIYcJHUWnAb`（file_token `LKJobVLo9oeVh8xLcIYcJHUWnAb`）。

## 验收与诚实口径

- 本轮已做：八灵根 `intro --view both` 双端 × 六阶段 96 图 + 16 张单根拼图 + 2 张总拼图真图复核；火灵根桌面/手机关键帧局部 2× 放大复核；`intro_huo.mp4`/`intro_lei.mp4` 抽帧检查与叠影修正前后逐帧对比；v6.1→v6.2 像素回归（`huo_desktop`/`huo_mobile`/`hit_huo_hit_desktop`/`aura_huo_desktop` maxdiff=0）；线上 curl 字段校验。
- **未做 / 未落**：仍是 WebGL2 单文件样张，**未落 Android / Filament、无真机验收**；立姿是屏幕空间 2D AI 贴图，前奏是屏幕空间气帘擦除 + 亮度/遮挡调度，不是 3D 角色起身/落座动画；引气/护体 `qi_*.mp4` 仍为 v6.0 版（`video()` 带 abs=1 不录前奏）；雷/冰/风护体视频 `auravideo`、护体阶段四联 `auraseq`、移动端性能实测、事件驱动未做；前奏多数常量仍内联模板（仅 `introDur`/`introQi` 走 config）；v5.3–v6.2 均待用户验收。
