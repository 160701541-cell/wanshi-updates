# 《万世》灵气入体 VFX · v6.4 部署说明（2026-12-20）

## 版本定位
v6.4 = v6.3 之上的单点视觉质量修复：**灵击命中冲击帧从全屏灰橙闪白改为受击点焦点的电影化闪爆**。不改变任何玩法逻辑、配置结构或流水线命令。

## 线上
- 地址：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
- release：`7721327028141984754`（finished）
- 线上文件 205613 B；校验串：`uImpScr`×5、`hStreak`×4、`hRays`×2、`hS = mix(1.0, 0.68`×1、`uHit3`×7；旧 `dot(cd, cd) * 3.2`×0。

## 接入要点（给 Android/Filament 侧参考）
- 触发：命中瞬间 `hitFlash` 脉冲（`exp(-_pulse*20)*sstep(_pulse,0,0.04)*hitFlashK`，当前 `hitFlashK=0.5`）。
- 焦点：受击点 `IMP = TC + (-tSz.x*0.24, 0.006)`，其中桌面 `TC=(0.565,-0.135), tH=0.42`，竖屏 `TC=(0.470,-0.140), tH=0.36`，`tSz=(tH*0.8014, tH)`；再按 `p=(uv-0.5)*vec2(asp,1)/fit + (camX,0)` 反算到屏幕 uv。
- 合成层（屏幕空间，additive HDR）：
  1. 白热核：`exp(-r²*520)*0.62`，高白（tint 与白 0.75 混）；
  2. 近距球晕：`exp(-r²*26)*0.40*0.34`，暖色（tint 与白 0.18 混）；
  3. 放射光刺：`pow(0.5+0.5*sin(26θ+0.6),10) * exp(-r*5.6) * smoothstep(0.015,0.09,r) * (0.55+0.45*sin(11θ-1.2)) * 0.58`；
  4. 变形镜头横向光条：`exp(-y²*1400)*exp(-|x|*5.2)*0.62 + exp(-y²*9000)*exp(-|x|*2.2)*0.25`，乘 0.62；
  5. 空气曝光：`0.018*(0.62+0.55*bloomEnergy)`。
- 竖屏缩放 `hS=0.68`（半径同比收拢）；角色/石碑/UI 遮挡不参与闪爆（后处理层叠加在画面之上）。
- 参数仍由 `config/vfx_roots.json` 的 `tune.hitFlashK` 控制总强度；0=关闭。

## 验证摘要
- 8 灵根 × 双端命中五联 80 帧 + 16 单根拼图 + 2 总表重拍；`impact` 帧平均亮度 −0.10~−0.13、Top1/4 区 −0.10~−0.14、标准差全部上升（对比度提高）。
- 引气 `huo` 双端、护体 `huo` 双端 vs v6.3 重建页：`maxdiff=0`。
- 命中 `charge/fly/after` 32 图 vs v6.3：`maxdiff=0`；`hit` 帧只有旧全屏微光残差（`maxdiff 4–5`）；`impact` 帧为本轮改动。
- 配置/流水线未改：`vfx_roots.json` 5994 B、`vfx_pipeline.py` 32462 B 与 v6.3 一致。
- `dist/report.md` 已重出。

## 源码
- `vfx-qi-v6.4/README.md`
- `vfx-qi-v6.4/payload/`（模板 10 片 + 流水线 2 片 + 配置 1 片 + `restore.sh` + `SHA256SUMS` + `RESTORE.md`）
- 还原：`cd payload && bash restore.sh`（自动 `sha256sum -c` 校验）。
- v6.3 及更早版本源码见 `vfx-qi-v6.3/` 等目录；`dist/qi-v4.html` 是构建产物不入仓。

## 未完成 / 诚实口径
- 未落 Android / Filament、无真机验收；仍是 WebGL2 单文件样张。
- 闪爆是 2D 后处理，不是 3D 体积光。
- 命中视频仍为 v6.3；其余 6 根命中视频未做。
- v5.3–v6.4 均待用户验收；仓库旧 V4 部署文档仍停 v4.3。
