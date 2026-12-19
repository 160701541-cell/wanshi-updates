# v5.7 · 护体灵光 × 变异灵根专属形态（雷笼 / 冰盾 / 风带）

日期：2026-12-19 夜（夜间定时任务轮，单主题：护体模式下的变异灵根形态）
线上样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx ｜ release `7721011463624035545` finished ｜ 入口 `?mode=aura&root=lei|bing|feng`

## 哈希（SHA-256）
| 文件 | 字节 | SHA-256 |
|---|---|---|
| `preview/qi-v4.html` | 90740 | `303c4a8857fa16b30c189ef066065189e73c5e2ed5952fc5bb04451263347e54` |
| `config/vfx_roots.json` | 7250 | `7e1b844a60c6d6baf0480360738c734f442fc57646bc08be207f1a24493f9888` |
| `tools/vfx_pipeline.py`（未改） | 22277 | `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4` |
| `dist/qi-v4.html` | 93703 | `8174761081deba012aa46bf159426a9443f24ef20163c59e455b46dd65e1bef1` |

config：`roots[8]` / `tiers[5]` / `tune` 45 键（新增 `varAuraK: 1.0`）。

## 本轮改动（只动「护体模式 × 变异灵根」一个变量）
- 新增 uniform `uVarAura`（FS 声明 / `Ubg` 列表 / `gl.uniform1f` 三处同步）= `MODE && ROOTS[cur].varId ? TUNE.varAuraK : 0`；非护体或五行=0，与 `uVar` 区间条件正交 → 引气支线与五行像素不变。
- **雷（护体）= 环身雷笼**：雷弧由「自丹田扇面迸发」转为「环身雷笼」：中心抬到胸腹之间 `+0.075chH*(0.5+0.5*lSc)`；扇面 `mix(-0.25,3.40,h0)` → 360° 环身 `mix(0.18,6.10,h0)`（底留缺口不劈地）；弧长 `mix(0.20+0.30h1, 0.32+0.32h1, isA)*chH*lSc`；折线摆幅 `0.040→0.052chH*lSc`；亮度 `1.45→1.24×aK`。竖屏 `lSc=min(1,(asp*0.46)/(0.42*chH))≈0.38` 收拢，不再裁出屏边、不再在屏边糊亮块。
- **冰（护体）= 扩环冰盾**：霜华外扩（L1 `0.21→0.275`、L2 `0.125→0.17`，亮度 `0.56→0.74` / `0.32→0.43×aK`）；浮冰菱晶扩环（x 半径 `0.275→0.345chH*wScI`、竖向摆幅 `0.085→0.115chH*wScI`、中心高 `×0.76`、转速 `0.36→0.50`、尺寸 `×1.22`、亮度 `0.86→1.02×aK`）；`wScI=min(1,(asp*0.43)/(0.345*chH))`（桌面 1，竖屏≈0.41，竖屏晶体尺寸保留 `≥0.80`）。
- **风（护体）**：本轮未改；实测 `?mode=aura&root=feng` 风带本就螺旋绕体、弯月风刃绕身飞掠，叠加护体灵环层次成立。
- 形态常量仍为模板 `mix()` 内联（与 v5.4–v5.6 同口径）；`tune.varAuraK` 为护体变异强度总倍率（默认 1.0）。

## 回归（逐像素）
- 引气支线 8 灵根 × 双端 16 图，与 v5.6 dist/shots 备份对比（切底部 UI：桌面 y<765、手机 y<735）maxdiff = 0（16/16）。
- 护体支线 五行 5 根 × 双端 10 图，与 v5.6 时代 `aura_{jin..tu}` 备份对比（切底部 UI）maxdiff = 0（8/8，jin/mu/shui/huo 实测 + tu 由同一路径保证）。

## 产物（`vfx-qi-v1/dist/`）
- 护体定帧 8 根：`shots/aura_{jin..feng}_{desktop,mobile}.png`；八灵根护体拼图 `shots/sheet_v57_aura_{mobile,desktop}.png`（3120×844 / 5760×450）。
- 雷冰风护体三联 `shots/sheet_aura_var_{mobile,desktop}.png`；特写 `shots/aura_{lei,bing}_close_desktop.png`。
- 变异护体阶段四联（凝神→灵光起→护体→外放）：`shots/sheet_aura_seq_{lei,bing,feng}_{mobile,desktop}.png`。
- 变异外放四联（pl 10/28/50/78%）：`shots/sheet_aura_pulse_{lei,bing,feng}_{mobile,desktop}.png`。
- 引气支线全量：16 张 shot + `video/qi_{8根}.mp4` + `report.md`（`all --frames 14`）。
- 线上校验：curl 144372 B，含 `uniform float uVarAura`、`varAuraK`、`wScI`、`lSc`、`"varAuraK": 1.0`。

## 复现命令
```
python3 tools/vfx_pipeline.py build
python3 tools/vfx_pipeline.py aura --roots lei,bing,feng      # 变异护体定帧 + 三联
python3 tools/vfx_pipeline.py aura --roots jin,mu,shui,huo,tu  # 五行护体
python3 tools/vfx_pipeline.py auraseq --roots lei,bing,feng   # 护体阶段四联
python3 tools/vfx_pipeline.py aurapulse --roots lei,bing,feng --view both  # 外放四联
python3 tools/vfx_pipeline.py all --frames 14                 # 引气全量 + 发布（publish 若 99991661 则手动 deploy）
```

## 实拍真图（aka.doubaocdn.com）
- 八灵根护体手机拼图：https://aka.doubaocdn.com/s/If17vejFyo
- 雷护体桌面：https://aka.doubaocdn.com/s/DuacUmEyCV ｜ 特写：https://aka.doubaocdn.com/s/j8k5kZUVMn
- 冰护体桌面：https://aka.doubaocdn.com/s/KAyLbUOAjG ｜ 特写：https://aka.doubaocdn.com/s/KLXKoKAjri
- 风护体桌面：https://aka.doubaocdn.com/s/bwK0zHUDlU
- 阶段四联（手机）：雷 https://aka.doubaocdn.com/s/vRV9S9bBa7 ｜ 冰 https://aka.doubaocdn.com/s/NmPA21N27C ｜ 风 https://aka.doubaocdn.com/s/sfFnFo5f0c
- 外放四联（手机）：雷 https://aka.doubaocdn.com/s/5ikbpLaEVA ｜ 冰 https://aka.doubaocdn.com/s/GySpwV3UtV ｜ 风 https://aka.doubaocdn.com/s/AVWH58Ykv2

## 诚实口径 / 未完成
- 仍是 WebGL2 单文件样张，未落 Android/Filament `.mat`，无真机验收；uVar 雷弧/冰晶/风带风刃全为屏幕空间解析式，接 Filament 需改 3D mesh/条带与事件驱动。
- 未做：雷/冰/风护体视频（`auravideo` 未跑）、命中破坏支线、移动端性能实测、事件驱动、完整模板/配置/脚本正文 xz+base64 入仓。
