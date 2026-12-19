# v5.6 变异灵根 · 风（`?root=feng`）

> 2026-12-19 夜夜间自动迭代轮。单主题：新增第 8 灵根「风」，其余 7 灵根与护体支线逐像素未动。

## 结论
- 新增 `?root=feng`，`variant:true` / `varId:3` / `form:7`，定名「风灵根 · 变异天灵根」（独立于五行，不参与品阶组合，品阶行置灰）。
- 配色：青碧 `tint [0.42,0.90,0.76]` / `hot [0.82,1.0,0.92]` / `core [0.95,1.0,0.97]`（与木的深翠、冰的天蓝区分）。
- 形态参数：`mistW 0.16, sat 1.18, szK 0.92, brK 0.96, wK 1.28, spK 1.70, rise 0.012, mist 1.0, spat 1.06, rayK 0.85, bokehK 1.10`。
- 线上样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx ，release `7720992111895071674` finished，curl 校验线上含 `"key": "feng"`、`uVar > 2.5`、`wScB`、以及雷/冰区间条件。

## 改动清单
### config/vfx_roots.json
- roots 追加第 8 项 `feng`（见上）；tiers 未改；tune 仍 44 键；pipeline 未改（22277 B）。

### preview/qi-v4.html
1. **光尘 form=7（VS_SPR / FS_SPR）**：风丝沿轨迹切向拉长（`rot=a1+0.35`、`str=1.9~2.8`）、高频掠行轻颤 + 快闪；FS_SPR 风丝 `vForm>6.5`：抛物线弯脊 + 凸侧锐利前缘 + 尾端渐隐。分支改区间：雷 `4.5..5.5`、冰 `5.5..6.5`、风 `>6.5`；VS_SPR 冰 `uForm<6.5` else 风。
2. **FS_BG `if (uVar > 2.5)` 风系三层**：
   - 穿场风丝 ×3：横向 S 形细流线头亮尾淡，压到人物只留淡痕（`1-0.62*mask`）。
   - 绕体风带（双股螺旋）：`ay=dy*8.6+t*2.15+k*π`，`cx=D.x+radH*sin(ay)`，`zz=cos(ay)` 判前后——身前近大而亮、身后变细变暗并被人物 mask 遮挡（`occH=mix(1, mix(0.10,1,smoothstep(-0.35,0.25,zz)), mask)`）；每股另带一条伴随细丝 + 沿带奔流气流粒。
   - 掠体弯月风刃 ×3：新月 SDF（外圆 − 内圆相减）沿倾斜椭圆轨道绕身飞掠，凸侧前缘亮线 `bEdge` + 刃体 `bBody` 自凹向外渐亮 + 尾端渐淡 + 两道拖尾流线；`zk=sin(ak)` 判前后，身后段被 mask 遮挡（`smoothstep(-0.30,0.20,zk)`）。
   - 驱动 `envW=(0.30+0.80*uAbs)*smoothstep(0.06,0.42,uAbs)*(0.35+0.75*uQi)*(0.80+0.20*breath)*(1+0.85*uPulseK.x*pk)`：入定无风 → 引气起 → 吸收越满越旺、脉冲爆闪。
3. **竖屏适配**：`wSc=min(1,(asp*0.40)/(0.20*chH))` 风带半径收拢到肩外；`wScB=min(1,(asp*0.42)/(0.34*chH))` 风刃轨道与刃体等比缩小、竖向轨道略压扁（`wVy=0.62+0.38*wScB`），桌面均为 1。
4. **条件收紧**：冰块改 `uVar>1.5 && uVar<2.5`（与雷 `0.5..1.5` 同规矩，避免以后加 varId 串味）；uniform 注释更新为 `0=无 1=雷 2=冰 3=风`。
5. **底部 8 键**：手机 `@media` `.roots{gap:2px;max-width:calc(100vw - 16px)}` `.root{font-size:11px;padding:6px 3px 5px}` → 390px 一行放下 8 键；桌面 15px/8px 18px 不变。

## 校验哈希（v5.6）
| 文件 | 大小 | sha256 |
|---|---|---|
| preview/qi-v4.html | 89310 B | `f633df72707fdc73f76459b51a3c2d4abfd4b1f396ca594231cec63cee43174e` |
| config/vfx_roots.json | 7229 B | `2b85526a588f95a750da34a3d788898f138534c705f7c92176781a4323f4182b` |
| tools/vfx_pipeline.py | 22277 B | `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`（未改） |
| dist/qi-v4.html | 92256 B | `31e5e97409285c88a66fdba18bd2eb74c32a01bd9404e561579873c44433a655` |

## 产物（dist/）
- 8 灵根 × 双端 16 张 shot：`shots/{jin,mu,shui,huo,tu,lei,bing,feng}_{desktop,mobile}.png`
- 8 条 mp4：`video/qi_{8}.mp4`（14 帧 / 2.4s；`qi_feng.mp4` 437715 B）
- 八灵根拼图：`shots/sheet_v56_mobile.png`（3120×844）、`shots/sheet_v56_desktop.png`（5760×450，半尺寸）
- 风灵根专项：`shots/feng_close_desktop.png`（1036×1008）、`sheet_seq_feng_mobile.png`（入定→引气→吸收→周天圆满）、`sheet_pulse_feng_mobile.png`（pl 10/28/50/78%）、`sheet_stage_feng_mobile.png`（qi 0.18/0.55/1.0）
- 日志：`logs_v56.txt`（all：16 shots + 8 videos 完成，末尾 publish 99991661 瞬态，EXIT=1，无 pageerror/Traceback）

## 回归
- 旧 7 灵根（金木水火土雷冰）双端截图与 v5.5 备份逐像素对比，切掉底部 UI 区域（桌面 y<765、手机 y<735）maxdiff = 0。

## 发布
- `all --frames 14` 末尾 publish 又报 lark-cli code 99991661（连续第三轮同一瞬态），脚本 EXIT=1；手动 `lark-cli apps +deploy --file-path ./qi-v4.html --app-id app_17m7ed11fbx` 一次成功 → release `7720992111895071674`，轮询 3 次（约 6s）finished；curl 线上校验通过；`report` 重新生成为 8 行。

## 诚实口径与未完成
- 仍是 WebGL2 单文件样张：**未落 Android / Filament `.mat`，无真机验收**。
- 风带 / 风刃 / 穿场风丝均为屏幕空间解析式（`zz` / `zk` 模拟前后遮挡），接 Filament 建议改 3D 条带/网格以支持相机旋转；脉冲、风刃公转、雷弧换帧、冰晶轨道现由镜头时间驱动，接引擎需改事件驱动。
- 未做：风灵根护体支线（`?mode=aura&root=feng`）阶段四联/外放四联、雷/冰护体阶段四联、命中破坏支线、移动端性能实测（12000 光尘 + 8 气丝 + 双灵环 + 风带/风刃）、完整 89KB 模板经 xz+base64 入仓、青鸾对 v4.3–v5.6 的审计回复（尚未到）。
