# 《万世》灵击命中 VFX 样张 · v6.6（2026-12-20）

> 单主题：**灵击弹体两层重做** —— 蓄势从「光球+单断环」升级为「向心坍缩聚灵」（对数螺旋气丝 ×4 + 向内塌缩压缩环 ×2 + 被卷入灵屑 ×10 + 弹核呼吸）；飞射从「细彗尾」升级为「弓形激波 + 三层彗尾 + 残影 ×2 + 尾迹星屑 ×5」。只改模板 `preview/qi-v4.html` 与 `config/vfx_roots.json`（新增 1 个 tune 键 `hitOrbK`），流水线 `tools/vfx_pipeline.py` 未动。

## 1. 本轮改动（只动一个变量：命中支线弹体层）

新强度键 `tune.hitOrbK`（默认 1.0，0 关闭整层弹体）复用既有 uniform `uHit3` 的 w 分量（x=命中后秒数 hitAge / y=hitDebrisK / z=hitShockK / w=hitOrbK）。三处同步：JS `var hitOrbK = (TUNE.hitOrbK === undefined) ? 1.0 : TUNE.hitOrbK;`、`gl.uniform4f(Ubg.uHit3, hitMode ? hitAge : -1.0, hitDebrisK, hitShockK, hitOrbK)`、FS_BG 内 `float orbK = (uHit3.w > 0.001) ? uHit3.w : 1.0;`（uHit3 声明与 Ubg 列表 v6.3 已在，无需新增 uniform）。

### 蓄势 `uHit.y > 0.001`（`SRC = d0 + vec2(0.020, -0.150*chH)`，双掌前衣面；`rad = (0.011 + 0.024*ck)*scl`）

```glsl
float ccore = exp(-rn * rn / 0.15);                       // 白核（注意是 /0.15 不是 *0.15）
float cb = 0.92 + 0.08 * sin(t * 11.0);                   // 弹核呼吸
// ① 向心螺旋气丝 ×4：对数螺旋自外向内收拢
float sa = cang + t * 1.9 + log(rn + 0.35) * 3.2;
float arm = pow(0.5 + 0.5 * sin(sa * 4.0), 5.0);
float armEnv = smoothstep(0.62, 1.05, rn) * exp(-rn * 0.85) * (0.50 + 0.50 * smoothstep(3.5, 1.1, rn));
float casp = arm * armEnv * 0.95;
// ② 向内塌缩压缩环 ×2：r = 2.20 - 1.25*ph，宽 0.050+0.032*ph，角向断弧
float ph1 = fract(t * 1.15 + 0.15);  float rq1 = 2.20 - 1.25 * ph1;
// ③ 被卷入的灵屑 ×10：角扇区哈希 si=floor((cang+t*1.15)/0.6283185)，mod(si,10) 防接缝
float pr = fract(rn * 0.44 + hs * 3.7 + t * 0.95);
col += (mix(uTint, uHot, 0.45) * (cglow * 0.34 + cring * 0.16 + casp + ccol * 0.40 + cdust * 0.50)
        + mix(uHot, vec3(1.0), 0.55) * ccore * 0.58 * cb) * ck * orbK * mix(1.0, 0.52, mask);
```

### 飞射 `uHit.z < 1.5`（`fd = normalize(IMP - SRC)`，沿 fd 插值 `pos = SRC + dv*uHit.z`，`headR = 0.027*scl`）

```glsl
// ① 弓形激波：顶点在弹头前方 cApex=headR*1.02，双翼向后张开（约 25° 半角）
float dBack = cApex - al;                                 // 顶点之前为负、向后为正
float cd2 = abs(lt) - dBack * 0.46;
float cw2 = (0.0038 + 0.0052 * smoothstep(0.0, 0.14 * scl, dBack)) * scl;
float cone = exp(-(cd2*cd2)/(cw2*cw2)) * smoothstep(-0.010*scl, 0.022*scl, dBack)
           * exp(-max(dBack, 0.0)/(0.060*scl)) * (1.0 - smoothstep(0.13*scl, 0.20*scl, dBack));
// ② 三层彗尾：白热轴丝 twC 0.006scl / 灵色主鞘 twM 0.020scl / 外晕尾 twO 0.046scl
float wv = ((0.006*scl*sin(bt*52.0 - t*18.0) + 0.003*scl*sin(bt*27.0 + t*11.0)) * smoothstep(0.0, 0.04*scl, bt) * (0.30 + 0.70*btn)
         + 0.007*scl*sin(btn*3.4 + t*6.0)*btn);           // 双频摆动 + 缓摆 S 尾
// ③ 残影 ×2：rp + fd*(0.075+0.075*fk)*scl 处渐小渐淡拖影
// ④ 尾迹星屑 ×5：沿尾迹散落、pow(sin^3) 闪烁
col += (mix(uHot, vec3(1.0), 0.72) * (core * 0.80 + trCore * 0.40)
        + mix(uTint, uHot, 0.36) * (sheath * 0.38 + head * 0.26 + trMid * 0.46)
        + mix(uTint, uHot, 0.12) * (trOut * 0.26 + gh)
        + mix(uTint, vec3(1.0), 0.48) * (cone * 0.30 + mx * 0.36 * mix(uTint, uHot, 0.45))) * orbK * mix(1.0, 0.58, mask);
```

- 命中爆发仍交给下方脉冲块的五行/变异本命形态；`impact`/`hit`/`after` 三帧不受本轮影响。
- 迭代（单变量看真图）：① `ccore` 初版误写 `exp(-rn*rn*0.15)` → 蓄势帧整片洗白，改回 `/0.15` 后收紧；② 弹体上移到掌心 (0.092chH) 被手部过曝(R≈237)吞没且 bloom 泛滥 → 改回掌前衣面 -0.150chH；③ 激波锥初版 `abs(lt) - (al+…)*0.46` 朝前并拉出两条出屏亮线 → 改朝后 `dBack = cApex - al` 的弓形激波；④ 白核整体压到 v6.5 量级（huo 飞射帧 frac>240 0.0006→0.0007，jin 0.0135→0.0175）。

## 2. 回归验证（逐像素）

- 八灵根 × 双端命中五联 80 帧 vs v6.5 备份 `/tmp/bak_v65_shots_all/`：`impact` / `hit` / `after` 全部 `maxdiff=0`；仅 `charge` / `fly` 变化：
  - 桌面 `charge` max 85–103 / 变化像素 257k–310k；`fly` max 47–77 / 108k–116k；
  - 手机 `charge` max 86–107 / 变化像素 87k–106k；`fly` max 50–61 / 25k–28k。
- 非命中回归 vs v6.5 旧构建 `/tmp/v65_dist.html`（huo 引气 + 护体 `?mode=aura`，桌面/竖屏，注意护体必须带 `t=2.6&abs=1` 定帧）：全部 `maxdiff=0`。

## 3. 文件与哈希

| 文件 | 字节 | SHA-256 |
|---|---|---|
| `preview/qi-v4.html` | 159035 | `8380ac8d6688f4e7e10934a1bb6ad3b9e34cbdf74f4aac391f93ac3eab790e66` |
| `config/vfx_roots.json` | 6032 | `5a4d20232bdab67f422ad76df586f0a289f1c3fc42002255111cf570aac826a7` |
| `tools/vfx_pipeline.py`（未改） | 32462 | `1add7dc31feb07e8e997e5f76b7410506235d0e6362d1661dbd061138829bc3b` |
| `dist/qi-v4.html`（build 产物，不入仓） | 162178 | `7e6db30c1373f9ce1928834191731b6539c3c11cb6efb774d9fa78503dcd0dda` |

配置：tune 54→55 键，新增 `hitOrbK: 1.0`（0=关闭弹体层）。

## 4. 线上发布

- 样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
- release：`7721372135332367630`（status `finished`）
- curl 线上 212921 B：`hitOrbK`×7、`cApex`×2、`uHit3.w`×2、`hitShockK`×6、`hitDebrisK`×6、`float ra = 0.14 * sin(t * 0.24)`×1。
- `dist/report.md` 已重出。

## 5. 源码全量入仓（本目录）

`payload/` 含 15 个文件：模板 10 片、流水线 2 片、配置 1 片、`restore.sh`、`SHA256SUMS`；`payload/RESTORE.md` 有分片清单与还原命令。做法：本地 `xz -9e | base64` 按 ~5800 字符切分片 → GitHub MCP `push_files` 写入 → 逐片拉回 `cmp` 校验 → 空目录跑 `bash restore.sh` 实测 3 项 `sha256sum -c` OK 且与工作文件逐字节一致。

| 分片 | 字节 | git blob SHA |
|---|---|---|
| `qi-v4.html.xz.b64.part01` | 5801 | `50c4dd07ffb7119f7718c8cc2d90c46e9eecd541` |
| `qi-v4.html.xz.b64.part02` | 5801 | `6ef8b6b3c73aeea5431d42e8fd2aa92d8b61a0f2` |
| `qi-v4.html.xz.b64.part03` | 5801 | `98ca39f2cfbc54ec9f0501ebfb44ce6d5f3eec14` |
| `qi-v4.html.xz.b64.part04` | 5801 | `937bfb92f18d102909bc2eb3383ab6d91633c3fe` |
| `qi-v4.html.xz.b64.part05` | 5801 | `5d11825ab6fd9609f678e9f7fc91074a82c3ec7b` |
| `qi-v4.html.xz.b64.part06` | 5801 | `f652bf919faf6d962f9e3e5d038691ab6026c642` |
| `qi-v4.html.xz.b64.part07` | 5801 | `d7c3047430b61fc20a9798ac1b4903519b6c6747` |
| `qi-v4.html.xz.b64.part08` | 5801 | `29911c03a293e1ffa81689fb2ce54c4dd99a4f7e` |
| `qi-v4.html.xz.b64.part09` | 5801 | `9bdbb411f514fb3eb43d4ee8bde44e11f241c252` |
| `qi-v4.html.xz.b64.part10` | 4425 | `6184f64542cc558415566c9a4c7540ef87cc5e67` |
| `restore.sh` | 669 | `a187f4eb5fd94a1ab40d5f5e1250f0e59ed40d04` |
| `SHA256SUMS` | 267 | `51388841391565f2aa2d2b115b1d5545e9b89e48` |
| `vfx_pipeline.py.xz.b64.part01` | 5801 | `f12bbbad1caaabea7e7ef11fcbb0070da2a73196` |
| `vfx_pipeline.py.xz.b64.part02` | 3265 | `10745336280709704b14629ccd642e230cc60d3a` |
| `vfx_roots.json.xz.b64.part01` | 1777 | `c843fe5e6b18c9d587467cd922d5598a63373771` |

## 6. 未完成 / 诚实口径

- 仍是 **WebGL2 单文件样张**，未落 Android / Filament，无真机验收。
- 激波锥、彗尾、残影、星屑均为屏幕空间 2D 合成，不是 3D 体积特效。
- 金灵根飞射帧受整屏高亮底色影响，形态可读性弱于火/水；`hitOrbK=1.0` 口味待用户验收拍板。
- 命中视频 `hit_huo.mp4` / `hit_lei.mp4` 仍为 v6.5 未重录，其余 6 根命中视频未做；`intro_*.mp4` 仍 v6.2；雷/冰/风护体视频、`auraseq`、移动端性能实测、事件驱动未做。
- 形态/爆发/石碑/裂纹/弹体/前奏多数常量仍内联模板；`hitOrbK`、`hitShockK`、`hitFlashK`、`hitDebrisK` 可在 config 调口味。
- v5.3–v6.6 均待用户验收；仓库旧 V4 部署文档仍停 v4.3（以独立 V6.x 文档承接）。
