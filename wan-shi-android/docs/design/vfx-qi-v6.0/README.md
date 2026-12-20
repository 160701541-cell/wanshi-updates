# vfx-qi-v6.0 — 护体灵光 × 灵气外放 · 变异灵根本命爆发（2026-12-20 凌晨，夜间定时任务轮）

> **单主题**：`?mode=aura` 走到「灵气外放」瞬间（`uPulse` 脉冲 `pl<1.5` 扩散段），雷/冰/风三个变异灵根各以本命形态爆发：**雷→霆击裂空、冰→玄冰爆裂、风→罡风环爆**；v5.9 五行本命爆发、v5.8 五行护体、v5.7 变异护体与引气支线不动。至此「护体 × 外放」八灵根全谱系各自有形（五行 v5.9 + 变异 v6.0）。
>
> 定位：单文件 WebGL2 样张（`dist/qi-v4.html`），**未落 Android / Filament、无真机验收**。
>
> **源码已全量入仓**：`payload/` 下有模板 `qi-v4.html.xz.b64.part01..08`、流水线 `vfx_pipeline.py.xz.b64.part01..02`、配置 `vfx_roots.json.xz.b64`、一键还原脚本 `restore.sh` 与清单 `RESTORE.md`（分片拼接还原后 sha256 与本仓哈希逐一匹配，见 `payload/RESTORE.md`）。

## 本轮改动（只改模板，config / pipeline 未改）
1. 脉冲块 `if (uAura.x > 0.001)` 内：新增 `float isV2 = step(0.001, uVarAura);`（变异护体时 `tune.varAuraK=1`）、`float isB2 = max(isE2, isV2);`；通用 22 瓣放射光丝 `×(1 - 0.74 * isB2)` 让位（五行/变异都接管），贴地气浪保留。
2. 五行 `if (isE2 > 0.5) {...}` 之后新增 `else if (isV2 > 0.5) { ... }` 变异本命外放三支（按 `uVar` 区间：雷 `<1.5`、冰 `<2.5`、风 else）：
   - 共用：`bK = uAura.w * uVarAura * f0`（外放包络，随脉冲扩散衰减）；`mS = step(asp, 1.0)`；`RBe = mix(vec2(0.72,0.69), vec2(0.46,0.62), mS)`；`RU = mix(0.72,0.54,mS)`；`rB = length(rq/RBe)`、`aB = atan(rq.y/RBe.y, rq.x/RBe.x)`、`rH = 0.16+0.84*pe`；`omI = mix(1.0,0.50,mask)`（冰晶隔衣透出）。
   - **雷 · 霆击裂空**：径向扇区 12 道 `spL=0.52360`、`off=0.2618`、`sid=mod(si,12)`；`hL=fract(sin(sid*57.3+2.6)*43758.5453)`；`rS=0.14+0.84pe+0.10(hL-0.5)`、`LenL=(0.30+0.10*mS)+(0.24+0.04*mS)*pe+0.08(hL-0.5)`、`sL=(rN-rS)/LenL`；一维值噪声折线 `nz=se*4.4+hL*9`、`j0=floor(nz)`、`jf=fract(nz)`、`v0/v1=fract(sin((sid*13.7+j0)*91.7)*43758.5453)-0.5`、`jag=mix(v0,v1,jf)+0.36*v2`；`ampL=0.052*RU*(0.62+0.55hL)*(0.30+0.70*smoothstep(0,0.30,se))`、`lat=Tw-jag*ampL`、`wb=0.0102*RU*(0.80+0.35hL)`、`coreL=exp(-dnL²)`、`haloL=exp(-dnL²*0.12)*0.34`、`tipL=exp(-((sL-0.93)/0.07)²-dnL²*0.30)`、`flL=0.68+0.32*sin(t*14+sid*2.7+sL*5)`；分叉细枝（`hBr>0.40`，`sF=0.30+0.26hBr`、`dirB=(hash-0.5)*1.9`、`latB=Tw-(jag*ampL+brT*LenL*Lr*dirB*0.44)`、`wb*0.68`、`envB=smoothstep(0,0.03,brT)*(1-smoothstep(0.09,0.19,brT))`）；颜色 `boltC=mix(uTint,uHot,0.40)`，芯白 `mix(boltC,white,0.58)`；×`om*bK*0.90`（分叉 ×0.70）。
   - **雷 · 破碎电弧环 + 电屑**：`arcR=exp(-((rB-rH)/0.022)²)`、`segR=pow(0.5+0.5*sin(aB*13-t*6.5+1.4),3.4)`（平滑弧段，非硬 step 方块）、`haloR=exp(-((rB-rH)/0.075)²)*0.16`；14 点电屑 `szL=0.0120RU`、`ak=k*2.39996+0.5+pe*(1.9+0.8h1)`、`rd=0.22+0.80pe+0.14(h2-0.5)`、`fl2=pow(0.5+0.5*sin(t*13+k*3.1),4)`。
   - **冰 · 玄冰爆裂**：径向扇区 12 枚 `spB=0.52360`、`off=0.2618`；`rC=(0.16+0.80pe+0.13(hB-0.5))*(1+0.14*mS)`（竖屏外推离身）；`Lb=(0.088+0.052hB2)*RU*(0.72+0.42pe)*(1+0.12*mS)`、`Wb=Lb*(0.29+0.13hB)`；`tilt=(hB-0.5)*0.8+sin(t*0.9+sid*1.9)*0.24`、`lb=rot((Rw-Rcv,Tw),-tilt)`、`ux=lb.x/Lb, uy=lb.y/Wb`；六边形 SDF `hxD=max(|ux|, 0.5|ux|+0.866|uy|)`（两端尖六棱长晶）；`bdB=1-smoothstep(0.84,1.02,hxD)`、`glowB=exp(-(ux²*0.85+uy²*2.4))*0.16`、`rimB=smoothstep(0.73,0.98,hxD)*bdB`、`ridgeB=exp(-(uy*4.4)²)*bdB`、`facetB=0.55+0.45*sin((ux*3.2+uy*2.4)*1.7+hB*9+t*0.35)`、`glintB=pow(0.5+0.5*sin(t*2.6+sid*2.3),5)`、`attB=0.58+0.42*smoothstep(-1.0,0.5,ux)`、`trailB=exp(-((ux+1.18)/0.36)²)*exp(-(uy/0.20)²)*(1-bdB)`；`iceC=mix(uTint,vec3(0.04,0.20,0.46),0.55)`、`bodyB=iceC*bdB*(0.18+0.40*facetB)*attB`、`rimC=mix(uTint,white,0.54)*rimB*(0.66+0.50glintB)*attB`、`ridgeC=mix(uTint,uHot,0.45)*ridgeB*0.30*attB`；×`omI*bK*0.90`。
   - **冰 · 六出霜环 + 六角冰星**：`ringB=exp(-((rB-rH)/0.030)²)*(0.22+0.78*pow(0.5+0.5*sin(aB*12+t*1.7),3))`、`flakeB=exp(-((rB-rH)/0.085)²)*pow(0.5+0.5*sin(aB*6-t*0.9),6)*0.45`、`haloRingB=exp(-((rB-rH*0.94)/0.12)²)*0.13`；16 点六角冰星 `szB=0.0115RU`、`hx2=max(|lk.x|*0.866+|lk.y|*0.5,|lk.y|)`、`spB2=exp(-hx2²*2.6)+exp(-dot(lk,lk)*0.55)*0.25`、`gl2=0.45+0.55*pow(0.5+0.5*sin(t*3.1+k*2.7),3)`，×`om*bK*0.80`。
   - **风 · 罡风环爆**：3 股螺旋风痕 `wSp=0.011*RU`、`phS=aB/6.28318*3+log(rB+0.38)*1.50-t*0.26`、`armS=|fract(phS)-0.5|`、`dSp=armS*(6.28318/3)*(rB*RBe.x+0.06)`、`streakS=exp(-(dSp/wSp)²)`、`glowS=exp(-(dSp/(wSp*3.4))²)*0.20`、`envS=smoothstep(rH*0.96,rH*1.14,rB)*(1-smoothstep(rH+0.22,rH+0.58,rB))`、`flowS=0.55+0.45*sin(phS*12.566-t*7.5+rB*8)`；×`om*bK*0.72`；细风环 `ringW=exp(-((rB-rH)/0.020)²)*(0.35+0.65*pow(0.5+0.5*sin(aB*4-t*5.5),2))`×`0.42`；9 枚弯月风刃 `spK=0.69813`、`off=0.15`、`acK=(siK+0.5)*spK-0.15+(pe-0.3)*0.55`、`rK=0.30+0.66pe+0.08(hK-0.5)`、`Lw=(0.120+0.058hK)*RU`、`Rbw=0.72Lw`、`hbw=(0.26+0.08hK)Lw`、双圆相减 `dOut=|(lxk,lyk+Rbw-hbw)|-Rbw`、`dIn=|(lxk,lyk+Rbw)|-Rbw`、`bdK=smoothstep(edgeW,-edgeW,dOut)*smoothstep(-edgeW,edgeW,dIn)`（`edgeW=0.0045RU`）、`rrK=clamp(-dOut/hbw,0,1)`、`eK2=exp(-((rrK-0.88)/0.24)²)`、`bodyK=0.20+0.54*pow(rrK,1.6)`、`tailK=exp(-((lyk+hbw*0.45)/(0.14Lw))²)*smoothstep(-1.30Lw,-0.05Lw,lxk)*(1-smoothstep(0.25Lw,0.95Lw,lxk))`、`flK=0.72+0.28*sin(t*6.4+sidK*2.1+pe*4)`、`bladeC=mix(uTint,uHot,0.34)`，亮线 `mix(uTint,white,0.46)`；×`om*bK*0.88`。

## 看图迭代记录（每轮一个变量）
- 首版：雷的「破碎电弧环」用 `step(0.40, pow(...))` 硬阈值 → 环上出现方块状像素块；改平滑幂 `pow(...,3.4)` + 略窄 `0.022` + halo 0.16 → 弧段自然。
- 冰：首版偏白、偏胖且手机上晶体几乎全被躯干遮挡 → `Wb` 0.34→0.29、冰体混青蓝 0.46→0.55 并提亮体部 0.14→0.18、亮棱白度 0.60→0.54、霜环改六瓣 `pow(...,3)`、`szB 0.0135→0.0115`；竖屏 `rC×(1+0.14mS)`、`Lb×(1+0.12mS)`、`omI=mix(1,0.50,mask)` → 手机端冰晶在肩/臂/膝侧通透可见。
- 风：首版风刃偏大偏白、螺旋风痕糊在膝上 → `Lw 0.150+0.070→0.120+0.058`、`bodyK 0.24+0.62→0.20+0.54`、`bladeC 0.42→0.34`、白线 0.56→0.46；风痕 `wSp 0.013→0.011`、`envS` 起点外移、整体 0.82→0.72、白高光 0.26→0.20。
- 雷：竖屏雷蛇偏短 → `LenL` 加 `mS` 加长（手机 ≈0.525）、`wb 0.0088→0.0102`。
- 竖屏：`RBe=(0.46,0.62)`、`RU=0.54`，三形态均不出屏边、不压脸；桌面 `RBe=(0.72,0.69)`、`RU=0.72`。

## 产物（dist/shots）
- 变异护体外放四联：`aura_pulse_{lei,bing,feng}_{0..3}_pl{10,28,50,78}_{desktop,mobile}.png`（24 张）+ `sheet_aura_pulse_{lei,bing,feng}_{desktop,mobile}.png`（6 张：桌面 5760×900 / 手机 1560×844）。
- 汇总拼图：`sheet_v60_pulse_desktop_key.png`（2340×780，三根 pl28 桌面 780×780 裁切）、`sheet_v60_pulse_close_desktop.png`（3120×580）、`sheet_v60_pulse_mobile_all.png`（1560×2532，三根×四帧手机）。
- 护体定帧 `aura_{jin..feng}_{desktop,mobile}.png`、`sheet_aura_{desktop,mobile}.png`（八灵根版）与五行外放 40+10 张已按 v6.0 模板重拍（像素与 v5.9 相同）。视频 `dist/video/qi_{jin..feng}.mp4`（14 帧 / 2.4s）重出。
- 真图：桌面三根 pl28 合图 https://aka.doubaocdn.com/s/hZLtRdpZxG ｜桌面特写 https://aka.doubaocdn.com/s/R7RobzM0pu ｜雷桌面 1440×900 全帧 https://aka.doubaocdn.com/s/B3CyO1zkPT ｜手机四联 雷 https://aka.doubaocdn.com/s/xaNsUHc1Ud ｜冰 https://aka.doubaocdn.com/s/TyBrNy1zoo ｜风 https://aka.doubaocdn.com/s/vmX8F8qgSg 。

## 回归与哈希
- 回归（实测）：引气 8 根×双端 16 图 + 护体定帧 8 根×双端 16 图 + 五行护体外放 40 图，共 72 图 vs v5.9 备份 `/tmp/bak_v59_shots/` 逐像素（含底 UI）**maxdiff=0，72/72**。
- 模板 `preview/qi-v4.html`：128032 B，`4ed36fa843a5351041c24e3c146ee7d0dccec79584bcebfeab65ec974cf2e3f2`（v6.0，较 v5.9 +11976 B）。
- 配置 `config/vfx_roots.json`：7272 B，`bb8bf6d40f367b06c7253acee3b40a2c23d2e47f84f317ac17de0f990898d8a5`（未改，8 roots / 5 tiers / 46 tune）。
- 流水线 `tools/vfx_pipeline.py`：22277 B，`47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`（未改）。
- 产物 `dist/qi-v4.html`：131013 B，`930807bc7ced6b9268ffb03de7e8e53ff0b25249d6ced60a2847587d10a81e90`。
- 备份：`preview/.bak_v59.html`、`config/.bak_v59_roots.json`、`/tmp/bak_v59_shots/`（102 文件）。

## 发布
- `all --frames 14`（`logs_v60.txt`，EXIT=1）：16 shots + 8 videos（01:07–01:20）完成，末尾 publish 仍报 lark-cli code 99991661（连续第七轮瞬态）；手动 `lark-cli apps +deploy --file-path ./qi-v4.html --app-id app_17m7ed11fbx` 一次成功 → release `7721066306644413368` finished。
- 线上 `curl -sL` 181682 B：`isV2` 3 处、`isB2` 2 处、`uVarAura` 9 处、`uElemAura` 10 处、「霆击裂空」「玄冰爆裂」「罡风环爆」「五行本命外放」「变异本命外放」各 1–2 处；`report` 补跑。

## 源码入仓（payload/）
- 模板 `qi-v4.html.xz.b64.part01..08`（8 片，xz 后 33968 B → base64 45292 B）、流水线 `vfx_pipeline.py.xz.b64.part01..02`、配置 `vfx_roots.json.xz.b64`（单文件）、`restore.sh`、`RESTORE.md`。
- 还原：`cd payload && bash restore.sh` → 输出 `./restored/{qi-v4.html,vfx_pipeline.py,vfx_roots.json}` 并自动 `sha256sum -c`（已在本地实测，三文件 sha256 与上文一致）。
- 分片逐个写入后均比对 GitHub 返回的 blob sha 与本地 `git hash-object` 一致；`dist/qi-v4.html` 为 build 产物不入仓，可用还原后的模板 + 配置跑 `python3 vfx_pipeline.py build` 重生成。

## 未完成 / 诚实口径
- 仍是 WebGL2 单文件样张，**未落 Android / Filament、无真机验收**；v5.3–v6.0 均待用户验收。
- 外放爆发全部为屏幕空间 2D 解析式（扇区折线雷蛇 / 六边形冰晶 / 螺旋风痕+弯月风刃），接 Filament 需改 3D mesh/条带/粒子与事件驱动（现由镜头时间 + `uPulse` 驱动）。
- 未做：雷/冰/风护体视频 `auravideo`；五行/变异护体阶段四联 `auraseq`；命中破坏支线；移动端性能实测；形态/爆发常量（`LenL`/`wb`/`rC`/`Lb`/`Lw`/`RBe`/`RU`/`bK` 系数）仍内联模板，仅 `varAuraK`/`elemAuraK`/`auraBurstK`/`pulseDur`/`tYuan` 走 config；青鸾对 v4.3–v6.0 评论的审计回复尚未到。
