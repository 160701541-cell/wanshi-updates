# vfx-qi-v6.3 — 灵击命中：「受击石碑崩裂碎石」物理破坏层（2026-12-20 傍晚，夜间定时任务轮）

> **单主题**：给灵击命中支线 `?mode=hit` 的受击石碑加上物理破坏层：石碑自受击点 `IMP` 崩出 16 块崩裂碎石，沿重力抛物线飞出（80% 向前右喷、20% 回溅向施法者），落台静止并残留在余波帧；断口初带灵根炽光随后冷却回冷石。攻击特效允许实体粒子，符合既有铁律「实体粒子只属于攻击特效；灵气不是实体粒子」。
>
> 顺带修复一个既有 bug：贴地气环旋转原为 `float ra = t * 0.10;`，在 `t≈15s` 后会把扁椭圆转成竖条，命中竖屏 after（t=17.28）人物缩小时会露出一条从胯下垂到屏底的橙色尾巴（v6.2 基准图 `/tmp/bak_v62_shots/hit_huo_hit_mobile.png` 可见）；改为 `float ra = 0.14 * sin(t * 0.24);`（±8° 缓慢摆动，永不变竖）。
>
> 定位：单文件 WebGL2 样张（`dist/qi-v4.html`），**未落 Android / Filament、无真机验收**。
>
> **源码已全量入仓**：`payload/` 下有模板 `qi-v4.html.xz.b64.part01..10`、流水线 `vfx_pipeline.py.xz.b64.part01..02`、配置 `vfx_roots.json.xz.b64.part01`、一键还原脚本 `restore.sh`、清单 `RESTORE.md` 与 `SHA256SUMS`（从远端 raw 拉回 15 片实测 `cmp` 全部一致，`restore.sh` 3 项 `OK` 且与工作文件逐字节一致）。

## 本轮改动

### 1. 模板 `preview/qi-v4.html`
- **新 uniform（三处同步）**：`uniform vec4 uHit3`：x=`age`（命中后秒数，未命中 `<0`）、y=`hitDebrisK`；同步加入 `Ubg` 名字列表，并在 `frame()` 上传 `gl.uniform4f(Ubg.uHit3, hitMode ? hitAge : -1.0, hitDebrisK, 0, 0)`。
- **JS**：`hitAge=-1.0`；`hitDebrisK=(TUNE.hitDebrisK===undefined)?1.0:TUNE.hitDebrisK`；命中后 `if(pu>=y0) hitAge=(pu-y0)*cyc`。
- **FS_BG 碎石层**（`if(hitM>0.5)` 内、裂纹块之后）：16 块碎石循环——
  - 起点：`org = IMP + vec2((h1-.5)*tSz.x*.46, (h2-.5)*tSz.y*.86 - .01)`（分布在受击点附近的碑面上）；
  - 初速：80% 向前右喷 `(0.20+0.44*h4, (h3-.5)*1.10+0.16)`，20% 背面溅向施法者（负 vx）；
  - 重力：`grav=1.05+0.25*h6`，抛物线飞行，落地时间 `tf` 后贴地静止，余波帧残留成碎岩堆；
  - 尺寸：`sz3=chH*(0.0105+0.0185*h4²)*(0.82+0.36*h5)*mix(1.0,1.8,mS3)`（竖屏 ×1.8，保证手机屏幕上读得出）；
  - 旋转：`ang3=(h2-.5)*5+spin*ta`；形状：五平面凸多边形 SDF（`p0..p4`，内负外正），不是圆/方块/菱形贴片；
  - 冷石质感：法线 `fn3` 视差明暗 `lit3=clamp(0.44+0.56*dot(fn3,(-0.55,0.84)))` + 分面 `facet3`；`rock3=mix(uTint,vec3(.31,.35,.43),.94)*(.07+.66*lit3*facet3)`（94% 冷灰蓝，与碑体基座融合）；冷边 `rim3*(...)` +0.07；
  - 断口炽光：朝冲击点断口 `heat3`，`hot3=exp(-age3*4.2)`，初亮后迅速冷却回冷石；
  - 合成与可见窗：`col=mix(col,rock3,bd3*vis3)`；`vis3=smoothstep(0,0.035,age)*(1-smoothstep(3.06,3.42,age))*uHit3.y`。
  - 独立开关：`uHit3.y` = `hitDebrisK`（tune），设 0 即可整体关掉碎石层。
- **颜色迭代**：初版石屑偏粉白像水晶（实测像素 max 246,222,228）→ 改 94% 冷灰蓝混色、压低高光、减 rim → 最终与碑体基座冷灰蓝融合，不复用碑体贴图，仍是独立几何块。
- **旧 bug 修复 · 贴地气环摆动**：`float ra = t * 0.10;` → `float ra = 0.14 * sin(t * 0.24);`。经独立探针排查确认竖屏「橙色尾巴」来自 BG 地环旋转（非丝带/光尘/虚斑）；改后地环 ±8° 缓慢摆动，所有模式 t=2.6 定帧气环角度约由 15° 变约 4.7°（预期变化；若需逐像素不变可改为仅 hit 模式启用，待用户意见）。

### 2. 配置 `config/vfx_roots.json`
- `tune` 52→53 键：新增 `hitDebrisK: 1.0`（0 = 关闭碎石层，1 = 默认）。8 roots / 5 tiers 未动；序列化保持 `indent=1, ensure_ascii=False`。

### 3. 流水线 `tools/vfx_pipeline.py`
- `hitseq` 由四联改五联：`us=[fly_a-(fly_a-td)*.08, fly_a+hf*.55, y0+pd*.045, y0+pd*.22, 1-(1-y0)*.20]`，`labels=["charge","fly","impact","hit","after"]`；八灵根 huo 实际 t=12.54 / 13.95 / 14.53 / 15.03 / 17.28。其中 `hit` 帧专看「命中瞬间闪爆+碎石初喷」，`after` 帧专看落地碎岩堆残留。
- 修复命中竖屏截图黑屏：原 `goto` 后等 1400ms、每帧 950/650ms，在新增 shader 循环后偶发页面未 ready 就截图导致 390×844 全黑；改为 `goto` 后 2600ms、每帧 1100ms。`hitvideo` 同样把 1300→2200ms、45→55ms。
- `hitseq` docstring 与 `report` 表头由「四联」更新为「五联」（构建产物 `dist/qi-v4.html` 不受影响）。

## 看图迭代记录（每轮只动一个变量）
1. 初版碎石切入：石屑偏粉白、像水晶发光 → 调冷石基调（`mix(uTint, 冷灰蓝, .94)`）、压低高光、减 rim，与碑体基座融合。
2. 竖屏 after 帧「橙色尾巴」：独立探针定位为地环 `ra = t*0.10` 长期旋转变竖 → 改 `0.14*sin(t*0.24)` 缓慢摆动；尾巴消失。
3. 竖屏命中帧偶发全黑：确认是截图等待不足而非 shader 错误 → 加等待；全量 80 张命中五联双端复核无黑帧。
4. 全量八灵根 `hitseq --view both` 完成，复核桌面总表、手机总表及火/木/雷/冰特写：各根碎石形态、飞行、落台与断口炽光均成立；手机可辨、不出屏、不压脸。

## 产物（dist/shots、dist/video）
- 单帧：`hit_{jin,mu,shui,huo,tu,lei,bing,feng}_{charge,fly,impact,hit,after}_{desktop,mobile}.png` 共 80 张。
- 单根拼图：`sheet_hit_{root}_{desktop,mobile}.png` 16 张；总表 `sheet_hit_all_desktop.png`（1800×1800，3987887 B）、`sheet_hit_all_mobile.png`（800×2768，2698569 B），另存 jpg 压缩版 `sheet_hit_all_desktop.jpg`（599464 B）、`sheet_hit_all_mobile.jpg`（423985 B）。
- 特写裁切（无 UI）：`sheet_v63_hit_close_key4.jpg`（1017×1684，火/木/雷/冰 × impact/hit/after）、`sheet_v63_hit_close_all.jpg`（1017×3368，八根全量）。
- 引气定帧：`{root}_{desktop,mobile}.png` 16 张已重拍（用于回归对比）。
- 视频：`dist/video/hit_huo.mp4`（1149719 B，540×960 / 8fps / 40 帧 / 5.0s，17:03:32）、`dist/video/hit_lei.mp4`（1190181 B，540×960 / 8fps / 40 帧 / 5.0s，17:09:39）；`hitvideo --roots huo,lei --frames 40`；已抽帧确认闪爆→碎石喷出→落台。
- `dist/report.md` 重出（表头「灵击命中五联」）。
- 复现：`python3 tools/vfx_pipeline.py build && python3 tools/vfx_pipeline.py hitseq --view both`；`python3 tools/vfx_pipeline.py hitvideo --roots huo,lei --frames 40`。

## 回归与哈希
- 哈希（v6.3）：
  - 模板 `preview/qi-v4.html`：149939 B，`d25b6730a6f7df75923a29707bc04ce25bd27f0bf185d080668f0cc5265dbec6`（较 v6.2 +3711 B）
  - 配置 `config/vfx_roots.json`：5994 B，`1beac7c63c3f39a6d00b4e453ba0dc989837907f5dbaa7b7af7ab295a844b107`（8 roots / 5 tiers / 53 tune）
  - 流水线 `tools/vfx_pipeline.py`：32462 B，`1add7dc31feb07e8e997e5f76b7410506235d0e6362d1661dbd061138829bc3b`（含五联文档/表头同步；32449 B `fea7b681…` 版为修标签前）
  - 构建产物 `dist/qi-v4.html`：153048 B，`4db45713ba4a1f44093c1fde13dd747001a22eda467e59f3fcd96ec91c31ac14`
- v6.2 基准哈希：模板 146228 B `4cdfdd15…`；配置 5973 B `8c5a12f2…`；流水线 32451 B `9edf20cd…`；构建 149318 B `e5c2c18e…`。
- 回归（vs `/tmp/bak_v62_shots`，逐像素）：八灵根引气双端 16 图除贴地气环外 maxdiff=0；差异仅在贴地气环带（桌面 bbox x≈384–1054,y≈785–899，diffpx≈2 万，maxdiff 42–79；手机 bbox x 0–389,y≈629–769，diffpx≈2.2–2.3 万，maxdiff 43–88），为地环摆动修复的预期变化。
- 备份：`preview/.bak_v62.html`、`config/.bak_v62_roots.json`、`tools/.bak_v62_pipeline.py`、`/tmp/bak_v62_shots/`、`/tmp/v62_dist.html`。

## 源码入仓（payload）
- 目录：`wan-shi-android/docs/design/vfx-qi-v6.3/payload/`
- 分片：`qi-v4.html.xz.b64.part01..10`（5801×9 + 913 B）、`vfx_pipeline.py.xz.b64.part01..02`（5801 + 3265 B）、`vfx_roots.json.xz.b64.part01`（1761 B）、`restore.sh`（669 B）、`SHA256SUMS`（267 B）、`RESTORE.md`。
- 还原：`cd payload && bash restore.sh` → `restored/{qi-v4.html,vfx_pipeline.py,vfx_roots.json}`，随后 `sha256sum -c SHA256SUMS`。本地 `/tmp/v63_restore_test` 实测 3 项 `OK` 且 `cmp` 逐字节一致；从远端 raw 拉回 15 片到 `/tmp/v63_remote_test` 复核：15 片 `cmp` 全部一致，`restore.sh` 3 项 `OK` 且与工作文件逐字节一致。
- 各分片 blob sha 与目标文件哈希见 `payload/RESTORE.md`。

## 发布
- 线上样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
- 发布：`python3 tools/vfx_pipeline.py publish` → release `7721311028017368294`（status `finished`），发布日志 `logs_v63_publish.txt`。
- curl 线上复核：203791 B（含平台注入外壳），含 `uHit3`×7、`hitDebrisK`×5、`受击崩裂碎石`×1、`float ra = 0.14 * sin(t * 0.24)`×1、`hitAge = (pu - y0) * cyc`×1；旧串 `float ra = t * 0.10` 为 0。
- `dist/report.md` 已重出。

## 未完成 / 诚实口径
- 仍是 WebGL2 单文件样张，**未落 Android / Filament、无真机验收**；v5.3–v6.3 均待用户验收。
- 碎石是屏幕空间 2D SDF 几何块 + 视差明暗，不是 3D 刚体/破碎网格；落 Filament 需换真实断块网格/碎屑粒子与物理或烘焙动画。
- 本轮 `hitvideo` 只重出火/雷两根；金木水土冰风命中的视频未出。
- 跨轮未做：雷/冰/风护体视频 `auravideo`、五行/变异护体阶段四联 `auraseq`、移动端性能实测、事件驱动；引气/护体 `qi_*.mp4` 仍为 v6.0 版（`video()` 不录前奏）；形态/爆发/石碑/裂纹/弹体/前奏多数常量仍内联模板（hit 既有 4 键 + introDur/introQi + 本轮 hitDebrisK 走 config）；仓库旧 V4 部署文档仍停 v4.3；青鸾对 v4.3–v6.2 评论及真机读图评论的审计回复未到。
- 待用户拍板：地环摆动修复让所有模式 t=2.6 定帧气环角度由约 15° 变约 4.7°（修旧 bug 的预期变化，如需旧帧逐像素不变可改为仅 hit 模式启用）；碎石密度/大小/冷石配色；`introDur=2.8s`、`introQi=0.14` 口味；四/五灵根灰浊程度与 `hazeK=0.0085`。
