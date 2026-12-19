# v5.8 · 护体灵光 × 五行专属形态（锐金剑轮 / 青木灵叶环 / 垂珠水帘 / 红莲焰瓣环 / 悬岩碎甲）

日期：2026-12-19 夜（夜间定时任务轮，单主题：护体模式下的五行专属形态，与 v5.7 变异专属形态合成「护体 × 八灵根全谱系各自有形」）
线上样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx ｜ release `7721025915685915940` finished ｜ 入口 `?mode=aura&root=jin|mu|shui|huo|tu`

## 哈希（SHA-256）
| 文件 | 字节 | SHA-256 |
|---|---|---|
| `preview/qi-v4.html` | 103733 | `aba7bce32208ec121c956b24ffeb3bc3d4c10710a4384cd1e181973ea9038151` |
| `config/vfx_roots.json` | 7272 | `bb8bf6d40f367b06c7253acee3b40a2c23d2e47f84f317ac17de0f990898d8a5` |
| `tools/vfx_pipeline.py`（未改） | 22277 | `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4` |
| `dist/qi-v4.html` | 106714 | `ace548f90478fb855a9a5e5c53910bbbf259947a67a8979900cfd5dc49e0be2f` |

config：`roots[8]` / `tiers[5]` / `tune` 46 键（新增 `elemAuraK: 1.0`）。

## 本轮改动（只动「护体模式 × 五行灵根」一个变量）
- 新增 uniform `uElemAura`（vec2：x=倍率 `MODE && !ROOTS[cur].varId ? tune.elemAuraK : 0`；y=`ROOTS[cur].form` 0金1木2水3火4土；FS 声明 / `Ubg` 列表 / `gl.uniform2f` 三处同步）。`isE=step(0.001,uElemAura.x)`：引气支线与 雷/冰/风变异灵根均 =0 → 不进分支，逐像素不变。
- 五行基础两道绕体灵环按元素让位（`eRingMul`：金 0.35 / 木 0.85 / 水 0.20 / 火 0.45 / 土 0.42），专属形态顶上来；贴体灵焰、轮廓亮边、衣面浮光、外放光丝仍保留共用。
- **金 · 锐金剑轮**：7 枚金刃沿微倾椭圆剑轨公转（轨道 0.300chH×eW，胸腹高度），刃体切向再外旋 57°（`ta = tangent − 1.00`）→ 剑尖朝外探出轮廓的放射剑轮；剑身柔晕 + 亮脊 + 刃尖星芒 + 扫光；刃后拖旋转剑罡弧（`cos(7θ−t*4.83+0.95)^14`，很淡）；金色偏暖 `goldC = mix(tint,hot,0.45)*vec3(1.0,0.90,0.72)`。
- **木 · 青木灵叶环**：外环 10 叶顺转（外挑 `tangent−0.56`）+ 内环 8 叶反转（内含 `tangent+0.58`）组成月桂冠式双叶环；叶片深绿体 + 亮叶脉 + 叶缘微光 + 斜侧脉；R 0.295/0.208chH，叶长 0.096/0.064chH、叶宽 0.045/0.031chH。
- **水 · 垂珠水帘**：3 层起伏水纹环（`qn.y += 0.075 sin(4θ+…)`、`qn.x += 0.030 sin(3θ+…)`，浪尖细亮线 `crest` + 浪花碎点 `foam`，前弧亮/后弧隐/衣下遮）+ 12 路绕体垂落水珠细流（`xk=D.x+sin(θ)·0.255chH·eW`，`fract(dy*0.80+t·…+k…)` 成串下行水珠带拖尾，轻微摆荡 `±0.006chH`，按 zk 深度压暗/遮挡）。
- **火 · 红莲焰瓣环**：9 瓣莲焰绕腰环立（R 0.278chH，瓣高 0.190chH·dsc，半宽 0.052chH·eW），瓣形 `pow(1−v,0.60)*(0.34+0.66·smoothstep(0,0.24,v))` 尖顶阔中，按 `cos(ak)` 外倾 + 瓣尖摇曳；外焰赤红→瓣心暖白分区；底部 `smoothstep(−0.06,0.14,v)` 融化无平切；`zk` 判前后 + 衣下遮挡。
- **土 · 悬岩碎甲**：7 块五平面相交的凸多边棱岩缓转（`poly = max_j(dot(un,n_j)−h_j)`，尖角轮廓非圆润云朵）；暗褐岩体（`mix(tint,dark,0.72)*(0.18+0.48·lit·facet)`）+ 受光暖金棱边（`rimT·0.68`）+ 折线岩纹裂隙（`fiss`）；R 0.305chH，岩径 0.058chH·eW。
- 竖屏适配：`eW = min(1.0, (asp*0.62)/(0.30*chH))`（桌面=1，竖屏≈0.71）统一收拢轨道与物件尺寸；竖向幅度乘 `(0.42+0.58·eW)` 压扁，手机不裁边不压脸。
- 形态常量仍为模板内联（与 v5.4–v5.7 同口径）；`tune.elemAuraK` 为五行护体专属形态总倍率（默认 1.0）。

## 回归（逐像素）
- 引气支线 8 灵根 × 双端 16 图 vs v5.7 dist/shots 备份：整图（含底部 UI）maxdiff = 0（16/16）。
- 护体支线 变异灵根 雷/冰/风 × 双端 6 图 vs v5.7 备份：maxdiff = 0（6/6）。
- 五行护体为本轮改动对象（形态升级），未做旧图回比。

## 产物（`vfx-qi-v1/dist/`）
- 护体定帧 8 根：`shots/aura_{jin..feng}_{desktop,mobile}.png`；八灵根护体手机拼图 `shots/sheet_v58_aura_mobile.png`（3120×844）；桌面全拼 `shots/sheet_v58_aura_desktop.png`（11520×900）。
- 特写拼图：`shots/sheet_v58_close_desktop.png`（2970×1080，五元素桌面 1.5× 裁切）/ `shots/sheet_v58_close_mobile.png`（2775×450，手机 1.5× 裁切）。
- `shots/sheet_aura_{desktop,mobile}.png` 现为八灵根版；v5.7 的 `sheet_aura_var_*`、阶段四联 `sheet_aura_seq_{lei,bing,feng}_*`、外放四联 `sheet_aura_pulse_{lei,bing,feng}_*`、`aura_{lei,bing}_close_desktop.png` 保留。
- 引气支线全量：16 张 shot + `video/qi_{8根}.mp4` + `report.md`（`all --frames 14`）。
- 线上校验：curl 157383 B，含 `uniform vec2 uElemAura`、`elemAuraK`、`wJ` 及五种形态注释关键字（锐金剑轮/青木灵叶环/垂珠水帘/红莲焰瓣环/悬岩碎甲 各 2）。

## 复现命令
```
python3 tools/vfx_pipeline.py build
python3 tools/vfx_pipeline.py aura                    # 8 根护体定帧 + sheet_aura_*
python3 tools/vfx_pipeline.py all --frames 14         # 引气全量 + 发布（publish 若 99991661 则手动 deploy）
python3 tools/vfx_pipeline.py report                  # 手动 deploy 后补跑 report
```

## 实拍真图（aka.doubaocdn.com）
- 八灵根护体手机拼图：https://aka.doubaocdn.com/s/BYdqxTOUnJ
- 桌面定帧：金 https://aka.doubaocdn.com/s/HbieVj5S41 ｜ 木 https://aka.doubaocdn.com/s/FPyAKRwdRQ ｜ 水 https://aka.doubaocdn.com/s/14LPXt1Mut ｜ 火 https://aka.doubaocdn.com/s/2AfbOBtsn2 ｜ 土 https://aka.doubaocdn.com/s/WCctN0HGsQ
- 五元素桌面特写拼图：https://aka.doubaocdn.com/s/VIuRvejxdm ｜ 手机特写拼图：https://aka.doubaocdn.com/s/DmcY92spLv

## 诚实口径 / 未完成
- 仍是 WebGL2 单文件样张，未落 Android/Filament `.mat`，无真机验收；五行专属形态全为屏幕空间解析式（剑轮=旋转局部坐标剑形、叶环=双环椭圆轨道局部叶形、水帘=起伏环 + 垂落水珠列、焰瓣=环立局部瓣形、棱岩=五平面凸多边形），接 Filament 需改 3D mesh/条带与事件驱动。
- 全屏后处理自带热扰动折射（`uHazeK=0.0085`）会让锐利几何边缘在定帧里略有波动感，属既有镜头效果，未改（避免动全局变量）。
- 未做：雷/冰/风护体视频（`auravideo` 未跑）、五行护体阶段/外放四联（仅 huo v5.3 旧版、lei/bing/feng v5.7）、命中破坏支线、移动端性能实测、事件驱动、完整模板/配置/脚本正文 xz+base64 入仓；形态常量内联模板，仅 `elemAuraK` 走 config；青鸾对 v4.3–v5.8 审计回复尚未到。
