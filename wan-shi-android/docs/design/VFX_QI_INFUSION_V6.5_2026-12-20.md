# 《万世》灵气入体 VFX · v6.5 部署说明（2026-12-20）

## 版本定位
v6.5 = v6.4 之上的单点视觉增强：**灵击命中新增「受击点冲击波空气透镜折射环」**。在既有加法发光闪爆之外，补一层折射——冲击波压缩空气形成环形透镜，沿波前法线推扭石碑/人物/背景并带通道错位色散与断弧焦散边。不改变玩法逻辑或流水线命令；配置只新增 1 个 tune 键 `hitShockK`。

## 线上
- 地址：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
- release：`7721342263171812567`（finished）
- 线上文件 208531 B；校验串：`冲击波「空气透镜」`×1、`swRim`×3、`swCa`×4、`uHit3`×13、`swSc`×5、`uImpScr`×6、`hitShockK`×6、`hStreak`×4、`swAge < 1.15`×1；旧 `dot(cd, cd) * 3.2`×0。

## 接入要点（给 Android/Filament 侧参考）
- 触发：命中后经过时间 `swAge`（0 → 1.15 s），强度 `uHit3.z = hitShockK`（config `tune.hitShockK`，默认 1.0，0 关闭）。
- 坐标：以受击点屏幕 uv `uImpScr` 为圆心；`hd = (uv0 - uImpScr) * vec2(asp,1) / swSc`，`hd.y *= 0.93`（略压扁为椭圆），竖屏 `swSc = mix(1.0, 0.50, step(asp,1.0))` 收拢防止出屏。
- 波前：`swR = (0.06 + 0.40*(1 - pow(1 - p, 2.2))) * (1 + 0.050*sin(2θ+1.1) + 0.028*sin(5θ-0.7+2p))`；`p = swAge/1.15`；波前宽度 `swW = mix(0.050, 0.024, p)` 由厚变薄。
- 轮廓：`xd = (hr - swR)/swW`；非对称衰减 `prof = xd>0 ? exp(-xd²*3.2) : exp(-xd²*0.55)`（外缘陡、内侧缓）；焦散亮边 `rimP = exp(-((xd+0.35)*2.1)²)`；断弧 `am = smoothstep(0.30, 0.82, 0.62 + 0.22*sin(3θ+0.9+1.4p) + 0.16*sin(7θ-1.3+2.6p))`。
- 合成（屏幕空间后处理）：
  1. 采样推扭：`swD = vec2(hn.x/asp, hn.y) * prof * (0.42+0.58*am) * swA * swSc * 0.017`，`ud = uv + duv + swD`；
  2. 色散边：`swCa = vec2(hn.x/asp, hn.y) * rimP * am * swA0 * swSc * 0.0055`，R/B 通道分别沿 `±swCa` 采样；
  3. 焦散亮边（bloom 后叠加）：`c += mix(uFxTint, vec3(1.0), 0.45) * swRim * 0.18`，`swRim = rimP * am * swA0 * swSc`；
  4. 避让闪爆：`swA0 = swA * clamp(1 - 2.4*uHit2.z, 0, 1)`，白热闪爆期间折射与色散让位，不叠亮洗白石碑；
  5. 包络：`swA = pow(1 - p, 1.35) * smoothstep(0, 0.025, swAge) * uHit3.z`。
- 时段：仅 `0 ≤ swAge < 1.15` 生效；命中前 `hitAge=-1` 与余波 `after`（age 2.88s）严格不触发。
- 给 Filament 的落地建议：屏幕空间阶段可用后处理 shader 直接照搬；若做真 3D，可替换为以受击点为中心的环形折射探针（折射率沿波前高斯分布 + 轻微色散）。

## 验证摘要
- 8 灵根 × 双端命中五联 80 帧 + 16 单根拼图 + 2 总表重拍；vs v6.4：`charge`/`fly`/`after` 全部 `maxdiff=0`；`impact`/`hit` 全部按预期变化（桌面 impact max 145–159 / hit max 106–139；手机 impact max 119–144 / hit max 50–68）。
- 冲击帧石碑区亮度（huo 桌面）mean 164.6→166.2、p95 238.0→237.7、frac>245 0.0011 不变；手机 mean 165.1→164.4，无洗白回归。全屏均值亮度 |Δ|≤0.005，标准差基本不变。
- 非命中回归（huo 引气 + 护体 `?mode=aura` 双端）vs v6.4：全部 `maxdiff=0 / mean 0.0`。
- 配置：tune 53→54 键，新增 `hitShockK: 1.0`；流水线未改并保持逐字节一致。
- `dist/report.md` 已重出。

## 源码
- `vfx-qi-v6.5/README.md`
- `vfx-qi-v6.5/payload/`（模板 10 片 + 流水线 2 片 + 配置 1 片 + `restore.sh` + `SHA256SUMS` + `RESTORE.md`）
- 还原：`cd payload && bash restore.sh`（自动 `sha256sum -c` 校验）。
- v6.4 及更早版本源码见 `vfx-qi-v6.4/` 等目录；`dist/qi-v4.html` 是构建产物不入仓。

## 未完成 / 诚实口径
- 未落 Android / Filament、无真机验收；仍是 WebGL2 单文件样张。
- 冲击波折射环是屏幕空间 2D 后处理，不是 3D 体积折射。
- 命中视频本轮重录火/雷两根；其余 6 根命中视频未做。
- 引气/护体 `qi_*.mp4` 仍 v6.0；`intro_*.mp4` 仍 v6.2；雷/冰/风护体视频、`auraseq`、移动端性能实测、事件驱动未做。
- v5.3–v6.5 均待用户验收；仓库旧 V4 部署文档仍停 v4.3。