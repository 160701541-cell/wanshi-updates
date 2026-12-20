# 《万世》灵击命中 VFX 样张 · v6.4（2026-12-20）

> 单主题：**灵击命中冲击帧「电影化闪爆」重做** —— 从全屏灰橙雾化改为以受击点 `IMP` 为焦点的白热核 + 近距球晕 + 细密放射光刺 + 变形镜头横向光条，全屏只留极淡空气曝光感；竖屏闪爆半径同比收拢。配置与流水线未改（与 v6.3 逐字节一致），只改模板 `preview/qi-v4.html`。

## 1. 本轮改动（只动一个变量：冲击帧闪光合成）

旧版（v6.3）`FS_COMP` 的命中闪光：
```glsl
c += mix(uFxTint, vec3(1.0), 0.42) * uHit2.z * (0.14 + 0.40 * exp(-dot(cd, cd) * 3.2)) * (0.72 + 0.55 * en);
```
- 以**屏幕中心**（`cd = uv0 - 0.5`）为中心，而受击点在画面右侧；
- 全屏基底 `0.14` 很重，命中后 1–2 帧整幅被抬成灰橙「洗白」，人物/石碑对比度被吃掉。

新版（v6.4）：
```glsl
float hf = uHit2.z;
if (hf > 0.0005) {
  float hS = mix(1.0, 0.68, step(asp, 1.0));           // 竖屏闪爆半径收拢
  vec2 hd = (uv0 - uImpScr) * vec2(asp, 1.0) / hS;     // 以受击点为原点
  float hr = length(hd);
  float hAng = atan(hd.y, hd.x);
  float hCore = exp(-hr * hr * 520.0);
  float hGlow = exp(-hr * hr * 26.0) * 0.40;
  float hRays = pow(0.5 + 0.5 * sin(hAng * 26.0 + 0.6), 10.0)
              * exp(-hr * 5.6) * smoothstep(0.015, 0.09, hr)
              * (0.55 + 0.45 * sin(hAng * 11.0 - 1.2));
  float hStreak  = exp(-hd.y * hd.y * 1400.0) * exp(-abs(hd.x) * 5.2) * 0.62;
  float hStreak2 = exp(-hd.y * hd.y * 9000.0) * exp(-abs(hd.x) * 2.2) * 0.25;
  vec3 fCol = mix(uFxTint, vec3(1.0), 0.55);
  vec3 fWarm = mix(uFxTint, vec3(1.0), 0.18);
  c += (mix(fCol, vec3(1.0), 0.75) * hCore * 0.62
      + fWarm * hGlow * 0.34
      + fWarm * hRays * 0.58
      + fCol * (hStreak + hStreak2) * 0.62) * hf;
  c += fWarm * hf * 0.018 * (0.62 + 0.55 * en);
}
```
- 新 uniform `uImpScr`（vec2）：受击点屏幕 uv。三处同步：`FS_COMP` 声明、`Ucomp` 名字列表、`frame()` 中 `gl.uniform2f(Ucomp.uImpScr, impScrX, impScrY)`。
- JS 侧按 `FS_BG` 同一套 `TC / tH / tSz / IMP` 与世界→屏幕变换反算：
  - `hT = (asp<=1)?0.36:0.42`；`hTC = (0.470,-0.140)`（竖屏）/ `(0.565,-0.135)`（桌面）；`impW = (hTC.x - hT*0.8014*0.24, hTC.y+0.006)`；
  - `impScrX = (impW.x - camX) * fit / asp + 0.5`，`impScrY = impW.y * fit + 0.5`。
- `TUNE.hitFlashK`（0.5）仍控制整体闪爆强度；0 可完全关闭闪光；`hitShakeK`、`hitBurstK` 未动。
- 迭代：白核 3.4/光晕 1.10 → 3.0/0.95 → 1.25/0.55 → 0.62/0.34（最终光刺与横向光条主导，石碑裂纹/碎石在冲击帧仍可辨，不再整屏白化）。

## 2. 效果数据（冲击帧 8 灵根 × 双端，vs v6.3）

| 指标 | v6.3 | v6.4 | 变化 |
|---|---|---|---|
| 桌面画面均值亮度 | 0.42–0.48 | 0.24–0.36 | −0.10 ~ −0.13 |
| 手机画面均值亮度 | 0.32–0.44 | 0.22–0.32 | −0.10 ~ −0.13 |
| 画面上 1/4 区均值（天空/背景） | 0.24–0.35 | 0.15–0.23 | 灰雾明显减少 |
| 画面标准差（对比度） | 0.17–0.22 | 0.17–0.25 | 全部 8 根上升 |

八灵根冲击帧总览复核：金/木/水/火/土/雷/冰/风双端均可见受击点白色核 + 横向光条 + 放射光刺，角色剪影与石碑轮廓比 v6.3 更清晰，竖屏不出屏、不压 UI。

## 3. 回归验证（逐像素）

- 引气定帧 `huo` 桌面/竖屏：v6.3 → v6.4 `maxdiff=0 / diffpx=0`（用 v6.3 旧 dist 重建页直接对比）。
- 护体定帧 `?mode=aura` `huo` 桌面/竖屏：`maxdiff=0 / diffpx=0`。
- 命中五联（8 根 × 2 端 = 80 帧）vs v6.3：
  - `charge` / `fly` / `after`：全部 `maxdiff=0`；
  - `hit`（命中后 0.22 脉冲）：旧版残留全屏微光（`hitFlash≈0.006`）被移除，`maxdiff 4–5`（全屏浮点级差异，肉眼不可见）；
  - `impact`（命中后 0.045 脉冲）：本轮主题，预期大幅变化。
- 本轮只改模板；`config/vfx_roots.json`（53 tune 键）、`tools/vfx_pipeline.py` 与 v6.3 逐字节一致。

## 4. 文件与哈希

| 文件 | 字节 | SHA-256 |
|---|---|---|
| `preview/qi-v4.html` | 151761 | `a57473ab82d88a77474d4480f9d3f584c44d3583f345c5462a72ff94ccb9cb20` |
| `config/vfx_roots.json` | 5994 | `1beac7c63c3f39a6d00b4e453ba0dc989837907f5dbaa7b7af7ab295a844b107` |
| `tools/vfx_pipeline.py` | 32462 | `1add7dc31feb07e8e997e5f76b7410506235d0e6362d1661dbd061138829bc3b` |
| `dist/qi-v4.html`（build 产物，不入仓） | 154870 | `0c1ae59c41055de09230efba89d66ad946c5f202faa2d1ce57501dba1b26499d` |

## 5. 线上发布

- 样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
- release：`7721327028141984754`（status `finished`）
- curl 线上 205613 B：`uImpScr`×5、`变形镜头横向光条`×1、`hStreak`×4、`hRays`×2、`hS = mix(1.0, 0.68`×1、`uHit3`×7；旧串 `dot(cd, cd) * 3.2`×0。
- `dist/report.md` 已重出。

## 6. 源码全量入仓（本目录）

`payload/` 含 15 个文件：模板 10 片、流水线 2 片、配置 1 片、`restore.sh`、`SHA256SUMS`；`payload/RESTORE.md` 有分片清单与还原命令。做法：本地 `xz -9e | base64` 按 ~5800 字符切分片 → GitHub MCP `push_files` 分批写入（v6.3 阶段为 `create_or_update_file` 串行）→ `raw.githubusercontent.com` 逐片拉回 `cmp` 校验 → 远端分片跑 `bash restore.sh` 校验 3 项 sha256 且与工作文件逐字节一致。

| 分片 | 字节 | git blob SHA |
|---|---|---|
| `qi-v4.html.xz.b64.part01` | 5801 | `0ead6d249ea6ba9268ed9ad5c499c2010c34a00e` |
| `qi-v4.html.xz.b64.part02` | 5801 | `6122b3e8f2b7fdd0056e1ef33158987187e5e9f0` |
| `qi-v4.html.xz.b64.part03` | 5801 | `150a9ccc4167d71576a20ca8a651584d4834f50d` |
| `qi-v4.html.xz.b64.part04` | 5801 | `98a159710cd100fa5c6a41ce2af7562e163f431c` |
| `qi-v4.html.xz.b64.part05` | 5801 | `a9995038ea8d88bf5d8c3a70ec756d14cfdc17cd` |
| `qi-v4.html.xz.b64.part06` | 5801 | `152650738d6c30447c6d38981949b18ad771aa42` |
| `qi-v4.html.xz.b64.part07` | 5801 | `b58e261f6edd3e76bea0ea7f044b88584c7579c4` |
| `qi-v4.html.xz.b64.part08` | 5801 | `22588cc083a394fe5c909e48ab556519b2560107` |
| `qi-v4.html.xz.b64.part09` | 5801 | `d8f556409dd0b2c4b08e8c3afd74f364490f5eca` |
| `qi-v4.html.xz.b64.part10` | 1713 | `e0ca9c5389f031225ff6b3920c8c2dc3f9210308` |
| `restore.sh` | 669 | `a187f4eb5fd94a1ab40d5f5e1250f0e59ed40d04` |
| `vfx_pipeline.py.xz.b64.part01` | 5801 | `f12bbbad1caaabea7e7ef11fcbb0070da2a73196` |
| `vfx_pipeline.py.xz.b64.part02` | 3265 | `10745336280709704b14629ccd642e230cc60d3a` |
| `vfx_roots.json.xz.b64.part01` | 1761 | `342bd51a2ec5c708a6df88e281c66e1e17be9834` |

## 7. 未完成 / 诚实口径

- 仍是 **WebGL2 单文件样张**，未落 Android / Filament，无真机验收。
- 闪爆为屏幕空间后处理（白热核/光晕/光刺/横向光条），不是 3D 体积光或实体镜头。
- 命中视频 `hit_huo.mp4` / `hit_lei.mp4` 仍为 v6.3 录制，未重录（冲击帧仅占 0.1s 内 1 帧）；其余 6 根命中视频仍未做。
- 冲击帧强亮区域仍会压掉部分灵石细节（峰值闪爆属性，持续约 2 帧）；属于 `hitFlashK` 口味项，可在 `config/vfx_roots.json` 调低。
- 引气/护体 `qi_*.mp4` 仍 v6.0；雷/冰/风护体视频、`auraseq`、移动端性能实测、事件驱动未做；v5.3–v6.4 待用户验收；仓库旧 V4 部署文档仍停 v4.3。
