# 《万世》修仙灵气特效 WebGL2 样张部署文档（v6.1，2026-12-20）

> 本文件是部署文档在 v6.x 之后的续篇；历史沿革见同目录 `VFX_QI_INFUSION_V5_2026-12-19.md`（正文至 v5.9）与本地完整版 `VFX_QI_INFUSION_V4_2026-12-18.md`（正文至 v6.1）。

## 线上入口

- 样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （app_id `app_17m7ed11fbx`）
- 当前 release：`7721269881111858123`（v6.1，status `finished`）；产物 `dist/qi-v4.html` 142030 B，sha256 `917bc3db8692c9ecec17c4f4008bedf846d2a7d67d32a95a0f044ed74e269aed`。
- 模式入口：默认 = 引气入体；`?mode=aura` / 右上按钮 = 护体灵光；`?mode=hit` / 右上按钮 = 灵击命中（v6.1 新增）；`?root=jin|mu|shui|huo|tu|lei|bing|feng`、`?tier=1..5`。

## 版本要点（v5.4 → v6.1）

| 版本 | 主题 |
|---|---|
| v5.4–5.6 | 变异三灵根 雷/冰/风 |
| v5.7 | 护体灵光 × 变异 |
| v5.8 | 护体灵光 × 五行 |
| v5.9 | 护体 × 外放 · 五行本命爆发 |
| v6.0 | 护体 × 外放 · 变异本命爆发 |
| v6.1 | 灵击命中 `?mode=hit`：掌心凝弹 → 飞射彗尾 → 命中 AI 试招石碑 → 白热爆闪/十扇区放射裂纹/八灵根本命爆发/镜头震动泛光色散/余波残光 |

## 源码与还原（全量入仓）

- v6.1 模板/配置/流水线/README：`wan-shi-android/docs/design/vfx-qi-v6.1/`
- 源码分片：`payload/qi-v4.html.xz.b64.part01..09`、`payload/vfx_pipeline.py.xz.b64.part01..02`、`payload/vfx_roots.json.xz.b64.part01`，附 `restore.sh`、`SHA256SUMS`、`RESTORE.md`。
- 还原：`cd wan-shi-android/docs/design/vfx-qi-v6.1/payload && bash restore.sh`（实测 3 个文件 sha256 全 `OK`）。

## 本地流水线（复现）

```bash
cd /home/user/Doubao/chats/38461040340974082/vfx-qi-v1
python3 tools/vfx_pipeline.py build
python3 tools/vfx_pipeline.py shot --roots jin,mu,shui,huo,tu,lei,bing,feng --mode hit --view both
python3 tools/vfx_pipeline.py hitseq --view both
python3 tools/vfx_pipeline.py hitvideo --roots huo,lei --frames 20
python3 tools/vfx_pipeline.py all --frames 14
```

- 调参只改 `config/vfx_roots.json` 或 `preview/qi-v4.html`，禁止手改 `dist/qi-v4.html`。
- 试招石碑贴图：`image_gen` 生成，577×720 RGBA，外链 `https://media.doubao.com/space/api/box/stream/download/all_by_mount_point/Co0vbNcdRogCZdxmgk7cTLnFnbb`（file_token `Co0vbNcdRogCZdxmgk7cTLnFnbb`）。

## 验收与诚实口径

- 本轮已做：八灵根 `?mode=hit` 双端 × 四阶段 64 图真图复核、桌面特写/手机合图、火/雷命中视频、v6.0→v6.1 像素回归（非 hit 引气除新增按钮 UI 外 maxdiff=0）、线上 curl 字段校验。
- **未做**：未落 Android / Filament，无真机验收；石碑为 2D 贴图 + 屏幕空间解析裂纹，接 Filament 需重做 3D 弹体/粒子/贴花/事件驱动；引气/护体 `qi_*.mp4` 仍为 v6.0 版未重跑；雷/冰/风护体视频与护体四联 `auraseq` 未跑；移动端性能实测未做；v5.3–v6.1 均待用户验收。
