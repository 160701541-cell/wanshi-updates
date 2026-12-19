# 灵气入体 VFX · v5.5 里程碑（2026-12-19 夜）

主题：变异灵根 · 冰（`?root=bing`）—— 与 v5.4 雷并列的第二位变异灵根。

## 在线样张
- https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （release `7720976451755477977` finished）
- 入口：`?root=jin|mu|shui|huo|tu|lei|bing`、`?tier=1..5`、`?mode=aura`、`?qi=`、`?abs=`、`?t=`
- 页面右上角「引气入体 / 护体灵光」切换；底部一排 7 个灵根键（金木水火土雷冰）、二排品阶（变异灵根选中时置灰）。

## 本轮改动（单主题：冰）
- `config/vfx_roots.json`：roots 追加第 7 项（`variant:true`、`varId:2`、`form:6`）：
  `{"key":"bing","label":"冰","tint":[0.50,0.78,1.0],"hot":[0.84,0.95,1.0],"core":[0.97,0.99,1.0],"gradeLo":[0.93,0.97,1.08],"gradeHi":[1.03,1.02,1.01],"mistW":0.45,"sat":1.10,"szK":0.86,"brK":0.94,"wK":1.14,"spK":0.55,"rise":-0.035,"mist":1.10,"spat":1.02,"rayK":0.70,"bokehK":1.18}`
  tune 仍 44 键，pipeline 未改。
- 模板 `preview/qi-v4.html`：
  1. 光尘 form=6：六出冰晶，如雪缓落（`base.y` 缓降）、轻摆、缓慢自转、棱面反光游移（`sin(t*2.3+seed*47+ph*9)^8`）。
  2. FS_SPR form=6：六边形棱晶 `hx=max(|x|*0.866+|y|*0.5, |y|)`，内部六棱分面 `cos(atan*6+...)` + 棱边高光 + 核心亮斑。
  3. FS_BG `uVar=2`：
     - 六出霜华：两层自丹田绽出的冰棱针（6 根 + 转 30° 短针 6 根反向缓转），棱锥形（根粗尖细 `w=(0.0145*(1-rn)+0.0012)*chH`）、冷晕 `hl1`、尖端截断 `cut1=(1-smoothstep(0.50,1,rn))` —— 修掉初版拉成满屏白划痕的问题。
     - 绕体浮冰菱晶 ×5：细长菱形 SDF，半透明冰青体 + 锐棱边 + 内脊线，椭圆轨道缓转，`zk=sin(ak+0.5)` 判前后、衣面遮挡 `occK` 做真三维绕体。
     - 驱动 `envI=(0.28+0.82*uAbs)*smoothstep(0.06,0.42,uAbs)*(0.35+0.75*uQi)*(0.80+0.20*breath)*(1+0.85*uPulseK.x*pk)`：入定无霜晶 → 引气起 → 吸收/周天圆满最旺，脉冲爆闪。
  4. 雷弧块条件修正：`if (uVar > 0.5 && uVar < 1.5)`（v5.4 写法为 `>0.5`，冰 varId=2 会同时触发雷弧；已在 seq/pulse 截图发现并修复复验）。
  5. UI：手机 `.roots{gap:3px;flex-wrap:wrap;justify-content:center;max-width:calc(100vw - 20px)}`、`.root{font-size:12px;letter-spacing:0;padding:6px 4px 5px}` → 7 键在 390px 一行放下；hint 改「上排：五行／变异灵根 · 下排：灵根品阶（单/双/三＝天·真，四/五＝伪）」。
- 既有 6 灵根（金木水火土雷）着色器输出逐像素不变：与 v5.4 备份对比，桌面/手机 UI 以上区域 maxdiff=0。

## 校验哈希
| 文件 | 字节 | SHA-256 |
|---|---|---|
| preview/qi-v4.html | 82365 | 4be238b4ecb9f3dd39e0e535aa309becd5527251940b1ec1ac0069bbae3c02e3 |
| config/vfx_roots.json | 6569 | eb70ecc8e2f31e25a93e78ac8cdfa34bed9ccf19283c57c0dad8869a70c05844 |
| tools/vfx_pipeline.py | 22277 | 47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4（未改） |
| dist/qi-v4.html | 84836 | f8335f7e7da8489548e174c2e15e3e79ce60d02780017c1de0c0cc4cc2a9aca0 |

## 产物
- `dist/shots/{jin,mu,shui,huo,tu,lei,bing}_{desktop,mobile}.png`
- `dist/shots/sheet_v55_mobile.png`（7 灵根 2730×844）、`sheet_v55_desktop.png`（5040×450 半尺寸）
- `dist/shots/sheet_{seq,pulse,stage}_bing_mobile.png`、`seq_bing_0..3_*`、`pulse_bing_0..3_*`、`stage_bing_0..2_*`、`bing_close_desktop.png`
- `dist/video/qi_{jin,mu,shui,huo,tu,lei,bing}.mp4`（14 帧 / 2.4s / 10fps）
- `dist/report.md`（7 行）

## 发布记录
- `all --frames 14`（logs_v55.txt）14 张截图 + 7 条视频完成后，publish 再报 lark-cli code 99991661（瞬态）；手动 `lark-cli apps +deploy` 一次成功 → release `7720976451755477977` finished；curl 线上校验含 `"key": "bing"`、`uVar > 1.5`、`uVar > 0.5 && uVar < 1.5`。

## 诚实口径
- 全部仍是 WebGL2 单文件样张，未落 Android / Filament `.mat`，无真机验收。
- 霜华/浮冰菱晶是屏幕空间 2D 解析式（菱晶用 zk 模拟前后遮挡），接引擎建议改 3D 晶片/条带 mesh。
- 未完成：变异灵根风（风刃/旋流）；雷/冰护体阶段四联；命中破坏支线；移动端性能实测；事件驱动脉冲。
