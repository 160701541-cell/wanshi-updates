# 《万世》灵击命中 VFX 样张 · v6.5（2026-12-20）

> 单主题：**受击点冲击波「空气透镜」折射环** —— 在 v6.4 加法发光闪爆之外，补一层真正的折射：命中瞬间从受击点 `IMP` 向外推出一圈冲击波，波前压缩空气形成环形透镜，把石碑 / 人物 / 背景沿波前推扭，带色散边与断弧焦散，不是正圆亮环。只改模板 `preview/qi-v4.html` 与 `config/vfx_roots.json`（新增 1 个 tune 键），流水线 `tools/vfx_pipeline.py` 未动。

## 1. 本轮改动（只动一个变量：受击点冲击波折射层）

新 uniform `uHit3`（vec4）：x = 命中后秒数 `hitAge`（非命中/命中前为 -1）、y = 碎石强度 `hitDebrisK`、z = 冲击波折射强度 `hitShockK`（v6.5）。三处同步：`FS_COMP` 声明、`Ucomp` 名字列表、`frame()` 里 `gl.uniform4f(Ubg.uHit3, ...)` 与 `gl.uniform4f(Ucomp.uHit3, ...)`。

核心 GLSL（`FS_COMP`，采样前计算位移与色散，bloom 后加焦散边）：

```glsl
if (swAge >= 0.0 && swAge < 1.15 && uHit3.z > 0.001) {
  swP = swAge / 1.15;
  swSc = mix(1.0, 0.50, step(asp, 1.0));                 // 竖屏半径收拢
  hd = (uv0 - uImpScr) * vec2(asp, 1.0) / swSc;
  hd.y *= 0.93;
  hr = length(hd); hn = hd / hr; ang2 = atan(hd.y, hd.x);
  swR = 0.06 + 0.40 * (1.0 - pow(1.0 - swP, 2.2));       // 先快后慢的波前半径
  swR *= 1.0 + 0.050 * sin(ang2 * 2.0 + 1.1) + 0.028 * sin(ang2 * 5.0 - 0.7 + swP * 2.0);
  swW = mix(0.050, 0.024, swP);
  xd = (hr - swR) / swW;
  prof = (xd > 0.0) ? exp(-xd * xd * 3.2) : exp(-xd * xd * 0.55);   // 非对称：外缘陡、内侧缓
  rimP = exp(-pow((xd + 0.35) * 2.1, 2.0));              // 焦散亮边
  am = smoothstep(0.30, 0.82, 0.62 + 0.22 * sin(ang2 * 3.0 + 0.9 + swP * 1.4)
                + 0.16 * sin(ang2 * 7.0 - 1.3 + swP * 2.6));         // 断弧
  swA = pow(1.0 - swP, 1.35) * smoothstep(0.0, 0.025, swAge) * uHit3.z;
  swA0 = swA * clamp(1.0 - 2.4 * uHit2.z, 0.0, 1.0);     // 闪爆白热期避让
  swMag = prof * (0.42 + 0.58 * am) * swA * swSc * 0.017;
  swDir = vec2(hn.x / asp, hn.y);
  swD = swDir * swMag;                                   // 沿波前法线推扭
  swCa = swDir * rimP * am * swA0 * swSc * 0.0055;       // 色散边
  swRim = rimP * am * swA0 * swSc;
}
ud = uv + duv + swD;
c = vec3(texture(uScene, ud + ca + swCa).r,
         texture(uScene, ud).g,
         texture(uScene, ud - ca - swCa).b);
// bloom 之后：
c += mix(uFxTint, vec3(1.0), 0.45) * swRim * 0.18;
```

- JS 新增 `var hitShockK = (TUNE.hitShockK === undefined) ? 1.0 : TUNE.hitShockK;`；`config/vfx_roots.json` 的 `tune` 新增 `"hitShockK": 1.0`（53→54 键；0 关闭折射层）。
- 非命中 / 命中前 `charge`/`fly`（`hitAge=-1`）与 `after`（age 2.88 > 1.15）严格不触发。
- 迭代（单变量看真图）：初版 life 1.6s、r=0.055+0.92·(1-p^2.6)、amp 0.020、rim 0.10、swCa 0.0085 → 命中帧环过大（r≈0.73 屏高跑出石碑，只在人物左侧留弧像水波伪影）；改紧凑版 life 1.15s、r=0.06+0.40·(1-p^2.2)、非对称 prof、rimP、rim 0.26、竖屏 swSc 0.50；冲击帧焦散边把石碑叠亮洗白（mid 帧人物袍底彩边其实来自既有 hitCa 色散，非本轮 swCa）→ 加 `swA0` 闪爆期间避让、`hd.y*=0.93`、波前半径起伏、`swRim*=swSc`、swCa 0.0055、rim 0.18 定稿。

## 2. 效果数据（冲击帧 8 灵根 × 双端，vs v6.4）

- 冲击帧石碑区亮度（huo 桌面）mean 164.6→166.2、p95 238.0→237.7、frac>245 0.0011 不变；手机 mean 165.1→164.4 —— 无洗白回归。
- 全屏均值亮度 |Δ|≤0.005（如桌面 huo hit 0.305→0.302、impact 0.340→0.338；手机 jin hit 0.265→0.267），标准差基本不变 —— 折射为主，不洗白、不压暗。

## 3. 回归验证（逐像素）

- 非命中回归（huo 引气定帧 + 护体 `?mode=aura`，桌面/竖屏）：vs v6.4 备份全部 `maxdiff=0 / mean 0.0`。
- 命中五联 80 帧 vs v6.4 备份 `/tmp/bak_v64_shots_all/`，8 根 × 双端 `charge`/`fly`/`after` 全部 `maxdiff=0`；`impact`/`hit` 全部按预期变化：
  - 桌面 `impact` max 145–159 / 变化像素 69k–88k；`hit` max 106–139 / 101k–126k；
  - 手机 `impact` max 119–144 / 14k–16k；`hit` max 50–68 / 15k–20k。

## 4. 文件与哈希

| 文件 | 字节 | SHA-256 |
|---|---|---|
| `preview/qi-v4.html` | 154661 | `80dd8e48690601e208c5dc5d88b652d3c23c71b1d31a4fd5fe58f9656f3e5110` |
| `config/vfx_roots.json` | 6014 | `8a36ee92d320bc4713c604748f651d07ba5e6ebe4c7a38cebf19f34e0b1d35e4` |
| `tools/vfx_pipeline.py`（未改） | 32462 | `1add7dc31feb07e8e997e5f76b7410506235d0e6362d1661dbd061138829bc3b` |
| `dist/qi-v4.html`（build 产物，不入仓） | 157788 | `d7cac4155ee96d968e38d357fd94259521bd9c4b5eb874021857c820985a142a` |

## 5. 线上发布

- 样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
- release：`7721342263171812567`（status `finished`）
- curl 线上 208531 B：`冲击波「空气透镜」`×1、`swRim`×3、`swCa`×4、`uHit3`×13、`swSc`×5、`uImpScr`×6、`hitShockK`×6、`hStreak`×4、`swAge < 1.15`×1；旧串 `dot(cd, cd) * 3.2`×0。
- `dist/report.md` 已按 v6.5 重出。

## 6. 源码全量入仓（本目录）

`payload/` 含 15 个文件：模板 10 片、流水线 2 片、配置 1 片、`restore.sh`、`SHA256SUMS`；`payload/RESTORE.md` 有分片清单与还原命令。做法：本地 `xz -9e | base64` 按 ~5800 字符切分片 → GitHub MCP `push_files` 分批一次多文件单 commit 写入 → 逐片拉回 `cmp` 校验 → 空目录跑 `bash restore.sh` 实测 3 项 `sha256sum -c` OK 且与工作文件逐字节一致。

| 分片 | 字节 | git blob SHA |
|---|---|---|
| `qi-v4.html.xz.b64.part01` | 5801 | `18a17d2e95ca222de2ad55e4d9b7afb10974948c` |
| `qi-v4.html.xz.b64.part02` | 5801 | `6122b3e8f2b7fdd0056e1ef33158987187e5e9f0` |
| `qi-v4.html.xz.b64.part03` | 5801 | `150a9ccc4167d71576a20ca8a651584d4834f50d` |
| `qi-v4.html.xz.b64.part04` | 5801 | `98a159710cd100fa5c6a41ce2af7562e163f431c` |
| `qi-v4.html.xz.b64.part05` | 5801 | `a9995038ea8d88bf5d8c3a70ec756d14cfdc17cd` |
| `qi-v4.html.xz.b64.part06` | 5801 | `152650738d6c30447c6d38981949b18ad771aa42` |
| `qi-v4.html.xz.b64.part07` | 5801 | `b58e261f6edd3e76bea0ea7f044b88584c7579c4` |
| `qi-v4.html.xz.b64.part08` | 5801 | `7c4d8cd7a7cf1fe9d5d2b2ea34da12648af6a7db` |
| `qi-v4.html.xz.b64.part09` | 5801 | `7849c170905dc3419e981969a90ad046a88d2dc0` |
| `qi-v4.html.xz.b64.part10` | 2789 | `0ac981e742b0d3ed6655976d4993a401abd80cae` |
| `restore.sh` | 669 | `a187f4eb5fd94a1ab40d5f5e1250f0e59ed40d04` |
| `SHA256SUMS` | 267 | `070dcb6561bb714c131c094e08cf4c8cc355eb6e` |
| `vfx_pipeline.py.xz.b64.part01` | 5801 | `f12bbbad1caaabea7e7ef11fcbb0070da2a73196` |
| `vfx_pipeline.py.xz.b64.part02` | 3265 | `10745336280709704b14629ccd642e230cc60d3a` |
| `vfx_roots.json.xz.b64.part01` | 1773 | `6f6ff991b846a13b784767f3d72c876348f33259` |

## 7. 未完成 / 诚实口径

- 仍是 **WebGL2 单文件样张**，未落 Android / Filament，无真机验收。
- 冲击波折射环是屏幕空间 2D 后处理（沿波前法线采样推扭 + 通道错位色散），不是 3D 体积折射 / 真实镜头畸变。
- 命中视频 `hit_huo.mp4` / `hit_lei.mp4` 本轮按 v6.5 重录（40 帧），其余 6 根命中视频仍未做。
- 引气/护体 `qi_*.mp4` 仍 v6.0；`intro_*.mp4` 仍 v6.2；雷/冰/风护体视频、`auraseq`、移动端性能实测、事件驱动未做。
- 形态/爆发/石碑/裂纹/弹体/前奏多数常量仍内联模板；`hitShockK`、`hitFlashK`、`hitDebrisK` 可在 config 调口味。
- v5.3–v6.5 均待用户验收；仓库旧 V4 部署文档仍停 v4.3（以独立 V6.3/V6.4/V6.5 文档承接）。