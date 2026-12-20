# 《万世》灵气入体 VFX · v6.6 部署说明（2026-12-20）

## 版本定位
v6.6 = v6.5 之上的单点视觉增强：**灵击命中弹体层「蓄势向心螺旋聚灵 + 飞射弓形激波/多层彗尾/残影/星屑」重做**。原有弹核、命中爆发、碎石、闪爆、折射环均不动；只改 `preview/qi-v4.html` 的弹体块并新增 1 个 tune 键 `hitOrbK`（经 `uHit3.w` 传入）。不改变玩法逻辑或流水线命令。

## 线上
- 地址：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
- release：`7721372135332367630`（finished）
- 线上文件 212921 B；校验串：`hitOrbK`×7、`cApex`×2、`uHit3.w`×2、`hitShockK`×6、`hitDebrisK`×6、`float ra = 0.14 * sin(t * 0.24)`×1。

## 接入要点（给 Android/Filament 侧参考）
- 触发：`?mode=hit` 时间线。蓄势强度 `uHit.y`（由 0→1 蓄势），飞射进度 `uHit.z`（0→1.5 之间沿 SRC→IMP 直线插值；≥1.5 进入命中爆发）；强度总开关 `uHit3.w = hitOrbK`（默认 1.0，0 关闭弹体层）。两者都再乘人体遮挡系数 `mix(1.0, 0.52, mask)`（蓄势）/ `mix(1.0, 0.58, mask)`（飞射），体现弹体在衣面之前、贴身处被遮挡的纵深。
- 出发/落点：`SRC = d0 + vec2(0.020, -0.150*chH)`（双掌前衣面；不要放到掌心高度——手部过曝会吞掉弹体并引发 bloom 泛滥）；`IMP` 为受击点；`fd = normalize(IMP - SRC)`，`nr` 为其法向；尺度 `scl = chH / 0.86`，`headR = 0.027*scl`。
- 蓄势（`uHit.y>0.001`）：`rad = (0.011+0.024*ck)*scl`、`rn = |p-SRC|/rad`、`cang = atan`。
  1. 向心螺旋气丝 ×4：`sa = cang + t*1.9 + log(rn+0.35)*3.2`，`arm = pow(0.5+0.5*sin(sa*4),5)`，`armEnv = smoothstep(0.62,1.05,rn)*exp(-rn*0.85)*(0.50+0.50*smoothstep(3.5,1.1,rn))`，权重 0.95；
  2. 向内塌缩压缩环 ×2：相位 `ph = fract(t*1.15 + 0.15/0.65)`，`rq = 2.20 - 1.25*ph`，宽 `0.050+0.032*ph`，角向断弧 `0.45+0.55*brk`，权重 0.40；
  3. 被卷入灵屑 ×10：`gi=(cang+t*1.15)/0.6283185`，`si=floor(gi)`，`hs=fract(sin(mod(si,10)*71.3+2.1)*43758.5453)`（**必须 mod 10** 防 ±π 接缝），`pr=fract(rn*0.44+hs*3.7+t*0.95)`，径向高斯 `exp(-((pr-0.5)/0.16)²)`，权重 0.50；
  4. 弹核白核 `ccore = exp(-rn*rn/0.15)`（**除 0.15**，写成乘会整片洗白），呼吸 `0.92+0.08*sin(t*11)`，权重 `0.58*cb`；基色 `mix(uTint,uHot,0.45)`。
- 飞射（`uHit.z<1.5`）：
  1. 弓形激波：顶点在弹头前 `cApex=headR*1.02`，`dBack=cApex-al`（顶点之前为负、向后为正），`cd2=abs(lt)-dBack*0.46`（约 25° 半角向后张开），宽 `(0.0038+0.0052*smoothstep(0,0.14*scl,dBack))*scl`，包络 `smoothstep(-0.010scl,0.022scl,dBack)*exp(-max(dBack,0)/(0.060scl))*(1-smoothstep(0.13scl,0.20scl,dBack))`，权重 0.30；**方向不能朝前**（朝前会拉出两条出屏亮线）；
  2. 三层彗尾：`bt=max(-al,0)`、`btn=clamp(bt/(0.30*scl),0,1.2)`，摆动 `wv` = 双频细振 `0.006scl*sin(bt*52-t*18)+0.003scl*sin(bt*27+t*11)`（近核起振）+ 缓摆 S 尾 `0.007scl*sin(btn*3.4+t*6)*btn`；半宽 `twC=0.006scl` 轴丝 / `twM=0.020scl` 主鞘 / `twO=0.046scl` 外晕；衰减 `exp(-btn*4.2 / 2.8 / 2.1)`；
  3. 残影 ×2：沿 `-fd` 偏移 `(0.075+0.075*k)*scl`，尺寸 `0.72-0.26*k`，权重 `0.22-0.10*k`；
  4. 尾迹星屑 ×5：`al+(0.045+0.22*h1)*scl`、`lt+(h2-0.5)*0.075*scl`，尺寸 `0.0058scl*(0.7+0.5*h2)`，闪烁 `pow(0.5+0.5*sin(t*13+k*2.3+h1*9),3)`。
  合成：`mix(uHot,white,0.72)*(core*0.80+trCore*0.40) + mix(uTint,uHot,0.36)*(sheath*0.38+head*0.26+trMid*0.46) + mix(uTint,uHot,0.12)*(trOut*0.26+gh) + mix(uTint,white,0.48)*(cone*0.30+mx*0.36*mix(uTint,uHot,0.45))`。
- 给 Filament 的落地建议：蓄势用粒子系统做向心对数螺旋（角速度 + 径向向内速度）+ 两圈缩放/淡出的圆环 mesh；飞射用拖尾 ribbon（3 层不同宽度/亮度）+ 弹头处两枚延迟采样的 ghost + 朝后扩张的锥形激波 mesh（法线朝外、边缘衰减）；`hitOrbK` 可直接映射为材质参数强度。

## 验证摘要
- 八灵根 × 双端命中五联 80 帧 + 16 单根拼图 + 2 总表重拍；vs v6.5：`impact`/`hit`/`after` 全部 `maxdiff=0`；`charge`/`fly` 按预期变化（桌面 charge max 85–103 / 257k–310k px，fly max 47–77 / 108k–116k px；手机 charge max 86–107 / 87k–106k px，fly max 50–61 / 25k–28k px）。
- 非命中回归（huo 引气定帧 + 护体 `?mode=aura`，带 `t=2.6&abs=1`，双端）vs v6.5 旧构建：全部 `maxdiff=0`。
- 配置：tune 54→55 键，新增 `hitOrbK: 1.0`；流水线未改并保持逐字节一致。
- `dist/report.md` 已重出。

## 源码
- `vfx-qi-v6.6/README.md`
- `vfx-qi-v6.6/payload/`（模板 10 片 + 流水线 2 片 + 配置 1 片 + `restore.sh` + `SHA256SUMS` + `RESTORE.md`）
- 还原：`cd payload && bash restore.sh`（自动 `sha256sum -c` 校验）。
- v6.5 及更早版本源码见 `vfx-qi-v6.5/` 等目录；`dist/qi-v4.html` 是构建产物不入仓。

## 未完成 / 诚实口径
- 未落 Android / Filament、无真机验收；仍是 WebGL2 单文件样张。
- 激波锥、彗尾、残影、星屑均为屏幕空间 2D 合成，不是 3D 体积特效。
- 金灵根飞射帧形态可读性弱于火/水；`hitOrbK=1.0` 口味待用户验收拍板。
- 命中视频 `hit_huo.mp4` / `hit_lei.mp4` 仍 v6.5 未重录，其余 6 根未做；`intro_*.mp4` 仍 v6.2；雷/冰/风护体视频、`auraseq`、移动端性能实测、事件驱动未做。
- v5.3–v6.6 均待用户验收；仓库旧 V4 部署文档仍停 v4.3。
