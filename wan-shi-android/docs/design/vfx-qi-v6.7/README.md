# 《万世》灵击命中 VFX 样张 · v6.7（2026-12-20 夜）

> 单主题：**灵击命中「余波 · 灵烬升腾」** —— 命中后自受击裂纹区持续溢出灵根色余烬/光屑：上浮渐缓（热气流托起）、侧向飘摆、双频明灭、由白热渐冷为灵根色、纵向上飘拖尾；余波帧（命中后 2.88s）石碑上仍有十余颗余烬漂浮。只改模板 `preview/qi-v4.html` 与 `config/vfx_roots.json`（新增 1 个 tune 键 `hitEmberK`），流水线 `tools/vfx_pipeline.py` 未动。

## 1. 本轮改动（只动一个变量：命中后余波层）

新 uniform `uHit4`（vec4：x=灵烬升腾强度 `hitEmberK`，yzw 保留），三处同步：

- FS_BG 声明：`uniform vec4 uHit4;`
- JS `Ubg` 名字列表追加 `'uHit4'`
- `frame()` 上传：`gl.uniform4f(Ubg.uHit4, hitMode ? hitEmberK : 0.0, 0.0, 0.0, 0.0);`（`var hitEmberK = (TUNE.hitEmberK === undefined) ? 1.0 : TUNE.hitEmberK;`）

余烬块写在 `if (hitM > 0.5)` 内、受击裂纹块之后、崩裂碎石块之前（碎石覆盖余烬，保遮挡层次）：

```glsl
if (uHit3.x >= 0.0 && uHit4.x > 0.001) {
  float ageE = uHit3.x, emK = uHit4.x, mSE = step(asp, 1.0);
  // 冲击帧 age=0.13s 严格为 0 → impact 逐像素不变；周期末 3.56s 前归零
  float visE = smoothstep(0.14, 0.30, ageE) * (1.0 - smoothstep(3.28, 3.56, ageE)) * emK;
  for (int k = 0; k < 24; k++) {
    // 哈希 h0..h4 = fract(fk * 常数 + 偏移)
    float birthT = 0.03 + 2.50 * h0;                    // 冲击后 2.5s 内持续自裂纹溢出
    float lifeE  = min(1.55 + 1.45 * h1, 3.56 - birthT);
    float ae = ageE - birthT;  float an = ae / lifeE;
    vec2  b0 = IMP + vec2(0.03 + 0.44 * h2 * h2, (h3 - 0.5) * 0.64) * tH;   // 出生点：受击裂纹区
    float yE = b0.y + tH * (0.085 + 0.150 * h4) * (1.0 - exp(-ae * 1.45)) * 1.65;   // 上浮渐缓
    float xE = b0.x + tH * (0.018 + 0.060 * (h3 - 0.32)) * ae
             + tH * 0.020 * ae * (0.45 + 0.55 * h1) * sin(ae * (2.3 + 2.2 * h2) + h0 * 6.2832);
    yE += tH * 0.0065 * ae * sin(ae * (2.9 + 1.9 * h4) + h1 * 6.2832);
    float szE = tH * (0.0036 + 0.0044 * h4) * mix(0.88, 1.22, mSE) * (1.0 - 0.40 * an);
    float ex2 = dpE.x * dpE.x * 1.35 + dpE.y * dpE.y * 0.72;   // 纵向拉长 1.9×
    float coreE = exp(-ex2 / (szE * szE)), haloE = exp(-ex2 / (szE * szE * 4.8));
    float cool = exp(-ae * 1.05);                              // 冷却：初生白热 → 灵根色余烬
    float flE  = 0.30 + 0.70 * pow(0.5 + 0.5 * sin(ae * (9.0 + 9.0 * h3) + h0 * 23.0), 2.0);
    float fadeE = smoothstep(0.0, 0.10, ae) * (1.0 - smoothstep(0.55, 1.0, an));
    vec3 eBody = mix(uTint, uHot, 0.55 + 0.25 * cool);
    col += (eBody * haloE * 0.26 + mix(uHot, vec3(1.0), 0.22 + 0.40 * cool) * coreE * (0.58 + 0.42 * cool) * 0.92)
           * flE * fadeE * visE * mix(1.0, 0.62, mask);
  }
}
```

- 迭代（单变量看真图）：① 初版 `birthT = 0.03 + 1.5*h0²`、`lifeE = 1.25+1.75*h1` → 余波帧（age=2.88s）几乎无余烬、且 `visE` 从 `smoothstep(0.04,0.22)` 起 → 冲击帧 age=0.13 已有余烬，`impact` 被改（maxdiff=110/1674px）；② 改 `visE` 起点 `smoothstep(0.14, 0.30)` → impact 双端 maxdiff=0；③ 改 `birthT = 0.03 + 2.50*h0`（均匀错开至 2.5s）、`lifeE = 1.55+1.45*h1`，余波帧余烬 9–12 颗落在碑面裂纹区上方/碑顶上方；④ 初版核心/光晕偏软偏粉 → 光晕收紧 4.8×、核心纵向拉长 1.9×、白混比降为 `0.22+0.40*cool`、阴影像素 `mix(1.0, 0.62, mask)`。

## 2. 回归验证（逐像素）

- 八灵根 × 双端命中五联 80 帧重拍，vs v6.6 备份 `/tmp/bak_v66_shots/`：
  - `charge` / `fly` / `impact`：16/16 全部 `maxdiff=0`（未触及弹体层与冲击帧）；
  - `hit`：桌面 max 123–152 / 变化像素 1843–2236；手机 max 77–117 / 490–848；
  - `after`：桌面 max 197–207 / 变化像素 2678–3103；手机 max 184–196 / 746–1068。
- 非命中回归 vs v6.6 旧构建 `/tmp/v66_dist.html`（huo 引气 + 护体 `?mode=aura&t=2.6&abs=1`，桌面/竖屏）：4/4 `maxdiff=0`。

## 3. 文件与哈希

| 文件 | 字节 | SHA-256 |
|---|---|---|
| `preview/qi-v4.html` | 161893 | `14d19cc0202efb446a2a54ac2d63dafaaa3cb254e0285b40ff6cf52a56d80a8f` |
| `config/vfx_roots.json` | 6052 | `390336084f2c70b1d7cacb0fd094816c9b0515a0d108c74c58a25937103c1ed6` |
| `tools/vfx_pipeline.py`（未改） | 32462 | `1add7dc31feb07e8e997e5f76b7410506235d0e6362d1661dbd061138829bc3b` |
| `dist/qi-v4.html`（build 产物，不入仓） | 165054 | `be739dce794d87bdb7c65b6320245a07dd7d44a8b6f66155075121ed9ecac57f` |

配置：tune 55→56 键，新增 `hitEmberK: 1.0`（0=关闭余烬层）。

## 4. 线上发布

- 样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
- release：`7721399950266584021`（status `finished`）
- curl 线上 215797 B：`uHit4`×5、`hitEmberK`×6、`余波·灵烬升腾`×1、`uHit3`×17、`eBody`×2。
- `dist/report.md` 已重出。

## 5. 源码全量入仓（本目录）

`payload/` 含 15 个文件：模板 10 片、流水线 2 片、配置 1 片、`restore.sh`、`SHA256SUMS`；`payload/RESTORE.md` 有分片清单与还原命令。做法：本地 `xz -9e | base64` 按 ~5800 字符切分片 → GitHub MCP `push_files` 写入 → 逐片拉回 `cmp` 校验 → 空目录跑 `bash restore.sh` 实测 3 项 `sha256sum -c` OK 且与工作文件逐字节一致。

| 分片 | 字节 | git blob SHA |
|---|---|---|
| `qi-v4.html.xz.b64.part01` | 5801 | `66f2051e1266b93dd5bb4586e90d40eb5ca086d8` |
| `qi-v4.html.xz.b64.part02` | 5801 | `e1308db432fb092338a2f4b8d627d6ec8228296e` |
| `qi-v4.html.xz.b64.part03` | 5801 | `640a38ae40dfe93213d86fd3ddbe5ef503163dcc` |
| `qi-v4.html.xz.b64.part04` | 5801 | `e42129b0bc16b567f863d38c67a30837cb53572c` |
| `qi-v4.html.xz.b64.part05` | 5801 | `ffe7a4ae6e4c89b9e5efd38c3c6ca9ee468617dd` |
| `qi-v4.html.xz.b64.part06` | 5801 | `26017134c3ca627dd3f268c1d7904a592df4e0ec` |
| `qi-v4.html.xz.b64.part07` | 5801 | `35caf7e742fdd358a6e7436253f1db08b686799f` |
| `qi-v4.html.xz.b64.part08` | 5801 | `c3612f7e3797f05228bf7b2970de867c48c55374` |
| `qi-v4.html.xz.b64.part09` | 5801 | `28b5c9ee63fab8d4df568fa83bdb7cb26045b909` |
| `qi-v4.html.xz.b64.part10` | 5449 | `c9c2e891d0a77254896bab9afa27d9af5685e082` |
| `vfx_pipeline.py.xz.b64.part01` | 5801 | `f12bbbad1caaabea7e7ef11fcbb0070da2a73196` |
| `vfx_pipeline.py.xz.b64.part02` | 3265 | `10745336280709704b14629ccd642e230cc60d3a` |
| `vfx_roots.json.xz.b64.part01` | 1785 | `335e09a9862e027bc86ebffbd6ca68513aa80960` |
| `restore.sh` | 669 | `a187f4eb5fd94a1ab40d5f5e1250f0e59ed40d04` |
| `SHA256SUMS` | 267 | `bbf4df00cd9d5ddb8d1784ba5233d7ebf6cf1726` |

## 6. 未完成 / 诚实口径

- 仍是 **WebGL2 单文件样张**，未落 Android / Filament，无真机验收。
- 余烬为屏幕空间 2D 加法光点（24 颗循环、每颗独立寿命/轨迹/明灭），不是 3D 粒子系统；无碰撞/风场。
- 余烬仅用灵根 tint/hot 换色，未按五行形态区分（火为余烬、木似流萤、水/冰偏光屑、金偏火星、雷/风偏灵屑）；`hitEmberK=1.0` 口味待用户验收拍板。
- `intro_*.mp4` 仍 v6.2；雷/冰/风护体视频、`auraseq`、移动端性能实测、事件驱动未做；形态/爆发/石碑/裂纹/弹体/余烬多数常量仍内联模板；`hit_*.mp4` 命中视频本轮只重录火/雷（其余 6 根保留 v6.5）。
- v5.3–v6.7 均待用户验收；仓库旧 V4 部署文档仍停 v4.3（以独立 V6.x 文档承接）。
