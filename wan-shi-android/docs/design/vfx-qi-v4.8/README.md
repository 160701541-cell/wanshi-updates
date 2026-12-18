# 灵气入体 VFX v4.8：引气入体阶段时间线（入定→引气→吸收→周天圆满）

日期：2026-12-19 ｜ 制作：豆包 ｜ 线上：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （release `7720704686307822815`）

## 一、本轮解决的问题
用户说“引气入体没有逻辑性”：之前无论何时都是一整套全量特效，没有“先坐下来入定→再聚气→再吸收入体→周天圆满”的过程。

## 二、阶段时间线（默认在线自动循环，18s 一周天）

| 阶段 | u 区间 | 视觉 | 驱动量 |
|---|---|---|---|
| 入定 | 0 – 0.14 | 只有环境灵气微尘缓慢飘浮，无气丝，丹田微光 | STG=0，abs=0.06 |
| 引气 | 0.14 – 0.40 | 气丝按序渐次聚出（由内圈到外圈、由主灵根到副灵根），光尘变亮并开始向内旋 | STG 0→1；门控 `(QI·STG·1.02 − i/8·0.95)/0.16` |
| 吸收 | 0.40 – 0.80 | 流光加快并沿丝上行、丹田呼吸变亮、吐纳涟漪扩散、热扰动增强、气丝收束贴身 | abs 0.06→1；`ABS_E=abs·(absFloor+absSpan·absK)` |
| 周天圆满 | 0.80 – 1.0 | abs=1 稳态，进入下一循环 | — |

实现：
- 不传 `?abs=` 时走自动时间线（`ABS_AUTO`）；传 `?abs=x` 则固定（截图/复现用）。所有阶段时长在 config：`tune.cycDur=18, tDing=0.14, tYinQi=0.40, tXiShou0=0.36, tXiShou1=0.80, absMin=0.06`。
- 页面底部新增阶段字幕：`入 定 / 引 气 / 吸 收 / 周天圆满`（固定 abs 截图时隐藏）。
- 光尘亮度叠加 `(0.62+0.38·uAbs)` → 入定阶段环境光尘更淡，与吸收后的灏气区分开（abs=1 时系数=1.0，与 v4.7 完全一致）。
- 管线：`shot/combos/video` 自动带 `&abs=1` 保持固定满档；新增 `seq` 子命令按 config 阶段时长取四帧并拼四联图。

## 三、验证

- `python3 tools/vfx_pipeline.py seq --roots huo,jin` → `seq_{root}_{0..3}_{ruding,yinqi,xishou,yuanman}_{desktop,mobile}.png` + `sheet_seq_{root}_{view}.png`（已逐帧肉眼看过：入定无丝、引气 3 丝、吸收 5–6 丝、圆满满丝）
- 五灵根 10 张、五联图 `sheet_v48_{mobile,desktop}.png`；三档图重拍；品阶图重拍；5 条 14 帧 mp4 重烘；均无 pageerror、#err 为空。
- 校验：模板 `fee9d6b3…6fde`｜`tools/vfx_pipeline.py` `6a7834d9…223d`｜`config/vfx_roots.json` `c9fc2ffc…df5c`｜`dist/qi-v4.html` `fe3663e1…0dd0`（57763 B）。

## 四、诚实口径 / 待办
- WebGL2 样张，未落 Android/Filament，无真机验收。
- 阶段时长为固定 18s 循环，未接角色打坐动作/动画事件（需引擎侧给「坐下完成 / 引气开始」事件，通过 `?abs=` 或 uAbs 驱动即可）。
- 变异灵根（雷/冰/风）仍未做；四/五灵根偏灰的观感待用户确认。
