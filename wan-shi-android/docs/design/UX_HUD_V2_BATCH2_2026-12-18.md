# HUD V2 第二批落地（2026-12-18）

主提交：`de3cfbd5343e02fb0dbd4c4bdbe5b82fe5befc63`（提交人 hud-v2-bot，基于青鸾 ba4a5d71 等最新主线 rebase 后提交）。

## 已改内容

1. **右上收口**：主画面右上只留「时 · 地点 时辰 · 天气」胶囊 + 44dp 圆形「☰」。原常驻的 ⏸/视角/反馈 三键从主画面移除；暂停/倍速/视角控制/反馈全部收进 ☰ 菜单（「时速」循环切换、「视角控制」打开控制面板、「反馈」复制 bug 码）。控制面板内新增「收起」键；飞行中才临时出现「落地」键与高度读数。
2. **小地图**：改为 84dp 圆形（`HudLayoutV2.MINIMAP_DP`），顶部小「北」、底部「地图 ›」，点按直达大地图；FPS 浮层下移，不再压小地图。
3. **右下操作簇接入 HudLayoutV2**：删掉旧的 208×168 固定盒子与散写 offset，改为 `BoxWithConstraints + HudLayoutV2.layout(maxWidth, maxHeight, mode, trayOpen)` 取固定槽位矩形摆放：
   - 探索：主槽 60dp「跃」右 12 底 8；「行止」56×44 在跃上方 12dp 间隙；托盘展开后「修炼」「休息」46dp 往左排，互不重叠；
   - 选中目标（互动）：主槽 60dp「互动」+ 副槽 46dp「跃」；
   - 战斗：主槽 60dp「攻击」+ 副槽 46dp「跃」，无行止；
   - 旧「行止」与「跃」重叠（截图里的行/跃叠字）根因消除。
4. **测试同步**：`EmulatorSubstituteQaTest` 的 `openControlPanel()` 从「直接点视角」改为「点 ☰ → 点视角控制 → 断言近景键可达」；首屏断言由「视角显示」改为「☰ 显示」。

## 验证

- HUD V2 Batch2 流水线 run `50251943581` **SUCCESS**（4m19s）：应用补丁 → `gate.py` → `gradle testDebugUnitTest --info`（含 Robolectric 替身 UI 验收）→ `gradle assembleDebug` → 全绿后提交并 rebase 推送 `de3cfbd`。
- 首次 run `50250938673` 在「Commit only if green」步失败：测试/构建/gate 已全绿，仅因青鸾同时推了 `1d86c176`/`ba4a5d71` 导致 `git push` 非快进；加 `git pull --rebase` 后重跑成功，不是代码或测试问题。
- 清理：一次性流水线 `hud-v2-batch2-apply.yml` 已删除（`e3f363bf`）。
- 未验证：真机/模拟器 E4 画面与点击实测；需重出 APK 后确认右上只剩时辰+☰、右下 60/46dp 槽位不叠、圆形小地图可点。

## 下一步

1. 底部九页签收口成统一「行游录」5 页签（地图/任务/行囊/人物/纪事）+ 设置齿轮，人物页二级分段属性/功法招式/关系；
2. 对话/修炼态 HUD 按 `HudLayoutV2.Mode.DIALOGUE/CULTIVATE` 隐藏杂项；
3. 真机 E4 验收：进角色、进地图、回世界、跃/行止不重叠、视角可从菜单打开。
