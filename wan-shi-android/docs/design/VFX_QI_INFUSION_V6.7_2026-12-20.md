# 《万世》VFX 样张 v6.7 — 灵击命中「余波 · 灵烬升腾」（2026-12-20 夜 · 定时任务轮）

## 一句话

在 v6.6 命中弹体层之后，补上**命中后的留韵**：受击裂纹区持续溢出灵根色余烬/光屑，上浮渐缓、侧向飘摆、高频明灭、初生白热渐冷为灵根色，余波帧石碑仍有十余颗余烬漂浮。

## 改动（单变量：余波余烬层）

- 仅动 `?mode=hit`：FS_BG `if (hitM > 0.5)` 内、受击裂纹块之后、崩裂碎石块之前新增 `if (uHit3.x >= 0.0 && uHit4.x > 0.001)` 余烬块（24 颗）。
- 新 uniform `uHit4`（vec4，x=`hitEmberK`）；模板三处同步（FS 声明 / `Ubg` 列表 / `gl.uniform4f` 上传）；`config/vfx_roots.json` 新增 `tune.hitEmberK: 1.0`（tune 55→56 键）；`tools/vfx_pipeline.py` 未动。
- 时间窗：`visE = smoothstep(0.14, 0.30, ageE) * (1.0 - smoothstep(3.28, 3.56, ageE)) * emK`；冲击帧 age=0.130s 严格为 0 → `impact` 逐像素不变；周期末前归零。
- 每颗余烬：`birthT = 0.03 + 2.50*h0`（0–2.5s 均匀错开）、`lifeE = min(1.55+1.45*h1, 3.56-birthT)`、出生点 `IMP + vec2(0.03+0.44h2², (h3-0.5)*0.64)*tH`、上浮 `tH*(0.085+0.150h4)*(1-exp(-ae*1.45))*1.65`、侧飘双频摆荡、纵长 1.9× 椭圆核+4.8× 柔晕、`cool=exp(-ae*1.05)` 冷却、`flE` 双频明灭、`fadeE` 淡入淡出、`mix(1.0,0.62,mask)` 人物遮挡。

## 验证（逐像素）

- `hitseq --view both` 80 单帧 + 16 单根拼图 + 2 总表重拍 vs `/tmp/bak_v66_shots/`：
  - 8 根 × 双端 `charge` / `fly` / `impact` 16/16 `maxdiff=0`；
  - `hit`：桌面 max 123–152 / diffpx 1843–2236；手机 max 77–117 / 490–848；
  - `after`：桌面 max 197–207 / diffpx 2678–3103；手机 max 184–196 / 746–1068。
- 非命中回归 vs v6.6 旧构建 `/tmp/v66_dist.html`（huo 引气、护体 `?mode=aura&t=2.6&abs=1`，双端）：4/4 `maxdiff=0`。
- 汇总图：`dist/shots/v67_after8_desktop.jpg`（1840×1000）、`v67_after8_mobile.jpg`（1680×1160）、`v67_overview_desktop.jpg`（1800×1800）、`v67_overview_mobile.jpg`（800×2768），单根五联 `sheet_hit_{root}_{view}.png`。

## 文件与哈希

| 文件 | 字节 | SHA-256 |
|---|---|---|
| `preview/qi-v4.html` | 161893 | `14d19cc0202efb446a2a54ac2d63dafaaa3cb254e0285b40ff6cf52a56d80a8f` |
| `config/vfx_roots.json` | 6052 | `390336084f2c70b1d7cacb0fd094816c9b0515a0d108c74c58a25937103c1ed6` |
| `tools/vfx_pipeline.py` | 32462 | `1add7dc31feb07e8e997e5f76b7410506235d0e6362d1661dbd061138829bc3b` |
| `dist/qi-v4.html`（不入仓） | 165054 | `be739dce794d87bdb7c65b6320245a07dd7d44a8b6f66155075121ed9ecac57f` |

备份：`preview/.bak_v66.html`、`config/.bak_v66_roots.json`、`tools/.bak_v66_pipeline.py`、`/tmp/v66_dist.html`、`/tmp/bak_v66_shots/`。

## 线上

- release `7721399950266584021` finished；https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx curl 215797 B，含 `uHit4`×5、`hitEmberK`×6、`余波·灵烬升腾`×1。

## 入仓

- `wan-shi-android/docs/design/vfx-qi-v6.7/payload/`（15 文件）+ `payload/RESTORE.md`；`vfx-qi-v6.7/README.md`；本文件 `VFX_QI_INFUSION_V6.7_2026-12-20.md`。

## 诚实口径 / 未完成

- 仍是 WebGL2 单文件样张，**未落 Android/Filament、无真机验收**；余烬是屏幕空间 2D 加法光点，不是 3D 粒子系统。
- 余烬未按五行形态分化（仅 tint/hot 换色）；`hitEmberK` 口味待拍板；`intro_*.mp4` 仍 v6.2；雷/冰/风护体视频、`auraseq`、移动端性能实测、事件驱动未做；形态/爆发/石碑/裂纹/弹体/余烬多数常量仍内联模板。
