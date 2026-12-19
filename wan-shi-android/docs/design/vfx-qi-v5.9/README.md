# vfx-qi-v5.9 — 护体灵光 × 灵气外放 · 五行本命爆发（2026-12-20 凌晨，夜间定时任务轮）

> **单主题**：`?mode=aura`（护体灵光支线）走到「灵气外放」阶段（`uPulse` 脉冲 0..1 扩散段）的瞬间，五行各以本命形态爆发：**金→万剑齐发、木→万叶飞花、水→玄水化雨、火→红莲盛放、土→崩岩碎甲**；护体静态形态（v5.8）与雷/冰/风变异灵根（v5.7）不动。
>
> 定位：单文件 WebGL2 样张（`dist/qi-v4.html`），**未落 Android / Filament、无真机验收**。

## 本轮改动（只改模板，config / pipeline 未改）

1. **aura 块 `envE`**：`float envE = uAura.y * eK * (1.0 + 0.45 * pk);` —— 外放脉冲瞬间静态本命形态同步一亮；固定帧（`t=2.6&abs=1`，`pl=2.0`）`pk=0`，逐像素不变。
2. **FS_BG 脉冲块 `if (pl < 1.5)` → `if (uAura.x > 0.001)` 内**：
   - `float isE2 = step(0.001, uElemAura.x);` 五行护体时通用 22 瓣放射光丝 `×(1 - 0.74*isE2)` 让位；贴地气浪保留。
   - 新增 `if (isE2 > 0.5) { ... }` 五行本命外放分支：`bK = uAura.w * uElemAura.x * f0`（外放包络，随脉冲扩散衰减 `f0=(1-pl)^1.6*smoothstep(0,0.05,pl)`）。
   - **爆散坐标**：`mS=step(asp,1.0)`（竖屏标记）；`RBe = mix(vec2(0.72,0.69), vec2(0.46,0.62), mS)`（爆散外缘半展，竖屏按屏宽收拢）；`RU = mix(0.72,0.54,mS)`；`rB=length(rq/RBe)`、`aB=atan(rq.y/RBe.y, rq.x/RBe.x)`、`rH=0.16+0.84*pe`（主前沿随 `pe=1-(1-pl)^2` 外扩）；`rq=(p-d0)/vec2(1.0,0.955)` 复用脉冲块的丹田中心。
   - **径向扇区法**（金/水/火/土）：`si=floor((aB+off)/sp)`、`sid=mod(si,N)`（周期哈希，避免 ±π 接缝跳变）、扇区中心射线 `ac=(si+0.5)*sp-off`、`dW=normalize(vec2(cos(ac)*RBe.x, sin(ac)*RBe.y))`、`Lr=length(vec2(cos(ac)*RBe.x, sin(ac)*RBe.y))`、`Rw=dot(rq,dW)`（世界径向距离）、`Tw=dot(rq,vec2(-dW.y,dW.x))`（世界切向距离）、`rN=Rw/Lr`（归一化径向）。每像素只算一个候选形状（无嵌套循环），软边 + 宽柔晕。

| 元素 | 形态 | 关键常量 |
|---|---|---|
| 金 | **万剑齐发**：12 道金色剑光自丹田向四周迸射，剑尖朝外、柔晕剑身、剑脊亮线、剑尖星芒 | `sp=0.52360`、`off=0.2618`；`rT=0.16+0.84pe+0.12(h-0.5)`、`Lf=0.16+0.30pe+0.06(h-0.5)`、`sJ=(rN-(rT-Lf))/Lf`；`Wj=0.0235RU*(0.85+0.30h)`；`hwJ=Wj*(0.32+0.68*smoothstep(0.02,0.46,sJ))*pow(max(1-smoothstep(0.62,1,sJ),0),0.72)+1e-4`；`bdJ=1-smoothstep(0,1,dnJ)`、`haloJ=exp(-dnJ²*0.45)*0.30`；`spineJ=exp(-(Tw/(Wj*0.26))²)*bdJ`；`tipJ=exp(-((sJ-0.90)/0.09)²-(Tw/(Wj*0.42))²)`；`envJ=smoothstep(-0.05,0.22,sJ)*(1-smoothstep(0.92,1.10,sJ))`；`goldC=mix(uTint,uHot,0.45)*vec3(1.0,0.90,0.72)`；×`om*bK*0.92` |
| 木 | **万叶飞花**：10 片青叶沿外旋弧线飞散（深绿叶体 + 亮叶脉 + 侧脉微光）+ 10 点流萤 | `frac=0.12+0.82pe+0.16(h-0.5)`、`ak=k*0.62832+0.34+pe*(1.25+0.40h)`、叶心 `(cos ak*RBe.x, sin ak*RBe.y)*frac`；`aw=atan(sin ak*RBe.y, cos ak*RBe.x)`、`ta=aw+0.80+0.40sin(k*2.3+pe*3)`；`Lk=(0.086+0.044h)*RU`、`Wk=0.60Lk`；`hw=0.74*pow(max(1-bx²,0),0.58)*(0.80+0.20*(1-bx)*0.5)`；`bd=1-smoothstep(0.34,1,dn)`、`vein=exp(-(by*5.6)²)*bd`、`edge=smoothstep(0.58,0.95,dn)*bd`；`bodyM=mix(uTint,vec3(0.06,0.34,0.16),0.30)*bd*(0.30+0.34*sideV)+mix(uTint,uHot,0.55)*edge*0.24`；`+mix(uHot,white,0.20)*vein*0.46`；×`mix(1,0.55,mask)*bK*0.88`；流萤 `sz=0.0130RU`、`ak=k*2.39996+0.5+pe*(2.1+0.8h)`、×`om*bK*0.85` |
| 水 | **玄水化雨**：外扩破碎浪峰环 + 宽柔水雾环 + 16 路径向甩出的水珠（带内拖尾） | 浪峰 `exp(-((rH-rB)/0.055)²)*(0.40+0.60*pow(0.5+0.5sin(aB*10-t*3.1),2))`×`mix(uTint,white,0.42)*om*bK*0.62`；水雾 `exp(-((rB-rH*0.90)/0.17)²)*(0.62+0.38sin(aB*5-t*1.1+0.8))`×`mix(uTint,uHot,0.22)*(1-0.55mask)*bK*0.17`；水珠 `sp=0.39270`、`off=0.11`、`Rd=(0.20+0.80pe+0.14(h-0.5))*Lr`、`al=Rw-Rd`；`drop=exp(-(al/(0.030RU))²)+exp(min(al/(0.11RU),0))*0.42*step(al,0)`；`wd=0.0155RU*(0.72+0.40h)`；`(mix(uTint,uHot,0.48)*(coreS+haloS)+mix(uTint,white,0.55)*exp(-dnS²*3)*0.55)*drop*om*bK*0.90` |
| 火 | **红莲盛放**：12 道焰舌自腰腹向四周喷展（外焰赤红、瓣芯暖白、尖摇曳）+ 10 点余烬火星外飘 | `sp=0.52360`、`off=0.18`、`r0H=0.10`、`rTH=0.22+0.84pe+0.12(h-0.5)`；`sH=(rN-r0H)/(rTH-r0H)`；`W0=0.105RU*(0.78+0.36h)*(0.84+0.16(1-pe))`；`bend=sin(sid*2.1+0.7)*0.035RU`、`swayH=(bend+sin(t*5.6+sid*2.3+sc*3.4)*0.026RU)*sc²`；`hwH=W0*(pow(max(1-sc,0),0.68)*(0.30+0.70smoothstep(0,0.22,sc))+1e-3)`；`bdH=(1-smoothstep(0.38,1,dd))*smoothstep(-0.04,0.14,sH)*(1-smoothstep(0.90,1.04,sH))`；`coreH=exp(-dd²*5)*bdH*(1-0.45sc)`、`rimH=smoothstep(0.55,0.96,dd)*bdH`；`outerH=mix(uTint,uHot,0.12+0.40sc)`、`innerH=mix(uHot,white,0.20+0.18(1-sc))`；×`om*bK*flH*0.82`；余烬 `sz=0.0145RU`、`ak=k*2.39996+0.9+pe*(1.8+0.7h)`、×`om*bK*0.85` |
| 土 | **崩岩碎甲**：10 块五平面凸多边碎岩翻滚外抛（暗褐岩体 + 暖金受光棱 + 折线岩纹），后拖砂尘尾迹、身后暖晕、衬宽柔砂尘环 | `sp=0.62832`、`off=0.16`、`rC=0.16+0.86pe+0.16(h-0.5)`、`Rcv=rC*Lr`；砂尘尾迹 `exp(-(Tw/(0.015RU))²)*exp(-((Rw-Rcv*0.86)/(0.12RU))²)`×`mix(uTint,uHot,0.35)*om*bK*0.30`；局部 `qk=(Rw-Rcv,Tw)`、`rk=t*(1.9+0.9h)*sign+h*6`、`szk=0.064RU*(0.72+0.52h)`；背晕 `exp(-dot(un,un)*1.1)*om*bK*0.15`；五平面 `aj=h*6+j*1.2566+0.34sin(h*11.7+j*2.1)`、`hj=0.50+0.26h`；`bdT=1-smoothstep(-0.035,0.045,poly)`；`rockC=mix(uTint,vec3(0.088,0.064,0.042),0.50)*bdT*(0.26+0.68*lit*facet)`、`rimC=mix(uTint,uHot,0.66)*rimT*0.72`、`fisC=mix(uHot,white,0.10)*fiss*1.05`；×`om*bK*0.95`；砂尘环 `exp(-((rB-rH*0.90)/0.18)²)*(0.55+0.45sin(aB*6-t*1.3+0.7))`×`mix(uTint,uHot,0.18)*(1-0.50mask)*bK*0.17` |

## 看图迭代记录
- **金**：一次过。7 枚静态剑轮 + 12 道飞剑放射层次清楚，手机端剑形可读。
- **木**：初版 12 叶 / `Wk=0.48Lk` / `hw=0.56*sqrt` → 读成白绿细条「玻璃碴 / 针」，叶体被高亮叶脉盖住；改 10 叶、`Wk=0.60Lk`、`hw=0.74*pow(1-bx²,0.58)`、叶脉 0.64→0.46、整体 0.95→0.88 → 饱满叶形成立。
- **水**：一次过（浪峰环 + 水雾 + 16 路水珠拖尾）；仅把水雾 0.20→0.17 防灰糊。
- **火**：初版尖锥过白过直（像锯齿）；加 `bend`+`swayH∝sc²` 弯折、`W0 0.088→0.105`、外焰更红（`mix 0.24+0.44sc → 0.12+0.40sc`）、白芯 0.28→0.20、整体 0.88→0.82 → 焰舌有弯有红边。
- **土**：初版沿用 v5.8 暗岩体（`vec3(0.028…)` 0.72 混比）在亮爆散背景上只剩描边像空心金线多边形 → 提亮岩体 `mix(uTint, vec3(0.088,0.064,0.042), 0.50)*(0.26+0.68*lit*facet)`、`szk 0.056→0.064`、加背晕 0.15、rim 0.72、尾迹 0.22→0.30、砂尘环 0.15→0.17 → 有体量、有受光棱、有飞石拖尾。
- 竖屏：`RBe` 收拢至 x0.46 / y0.62（`asp=0.462`）、`RU=0.54`，五元素均不出屏边、不压脸；桌面 `RBe=(0.72,0.69)`、`RU=0.72`。

## 产物（dist/shots）
- 五行护体外放四联：`aura_pulse_{jin,mu,shui,huo,tu}_{0..3}_pl{10,28,50,78}_{desktop,mobile}.png`（40 张）+ `sheet_aura_pulse_{jin..tu}_{desktop,mobile}.png`（10 张：桌面 5760×900 / 手机 1560×844）。
- 汇总拼图：`sheet_v59_pulse_mobile_all.png`（1560×4220，五行×四帧手机）、`sheet_v59_pulse_desktop_key.png`（2280×1560，五行 pl28 桌面 760×780 裁切 3×2）、`sheet_v59_pulse_close_desktop.png`（2880×1120，五行 pl28 桌面 960×560 裁切 3×2）。
- 护体定帧 `aura_{jin..feng}_{desktop,mobile}.png` 与 `sheet_aura_{desktop,mobile}.png`（八灵根版）已重拍。
- 视频 `dist/video/qi_{jin..feng}.mp4`（14 帧 / 2.4s，v5.9 重出；引气支线）。

## 回归与哈希
- 引气 8 根×双端 16 图 vs v5.8 备份（`/tmp/bak_v58_shots/`）整图 maxdiff = 0；护体定帧 8 根×双端 16 图 vs v5.8 备份 maxdiff = 0（见下）。
- 模板 `preview/qi-v4.html`：116056 B，`d303da0768b2357b849f5b84797a005236eac453268723fff97468cbea1e9934`（v5.9）。
- 配置 `config/vfx_roots.json`：7272 B，`bb8bf6d40f367b06c7253acee3b40a2c23d2e47f84f317ac17de0f990898d8a5`（未改，8 roots / 5 tiers / 46 tune）。
- 流水线 `tools/vfx_pipeline.py`：22277 B，`47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`（未改）。
- 产物 `dist/qi-v4.html`：119037 B，`0f37e15bb4939a41ef8dabe503bbd75ec285ffa8567774fd253501bee2303e85`。

## 发布
- `all --frames 14`（`logs_v59.txt`，EXIT=1）：16 shots + 8 videos 完成，末尾 publish 仍报 lark-cli code 99991661（连续第六轮瞬态）；手动 `lark-cli apps +deploy --file-path ./qi-v4.html --app-id app_17m7ed11fbx` 一次成功 → release `7721045527693544427` finished。
- 线上 `curl -sL` 169706 B：`uElemAura` 10 处、`isE2` 3 处、`RBe` 28 处、五种形态中文注释各 2 处；`report` 补跑为 8 行。

## 未完成 / 诚实口径
- 仍是 WebGL2 单文件样张，**未落 Android / Filament、无真机验收**。
- 外放爆发全部为屏幕空间 2D 解析式（扇区/叶形/多边岩石），接 Filament 需改 3D mesh 与事件驱动（现由镜头时间 + `uPulse` 驱动）。
- 未做：雷/冰/风护体视频 `auravideo`；五行护体阶段四联 `auraseq`（外放四联本轮已补齐）；命中破坏支线；移动端性能实测；完整模板/配置/脚本正文 xz+base64 入仓；爆发强度常量（`bK` 系数、`RBe`/`RU` 等）内联模板，仅 `elemAuraK`/`auraBurstK`/`pulseDur`/`tYuan` 走 config。
