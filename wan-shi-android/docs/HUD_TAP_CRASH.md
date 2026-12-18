# UI/HUD 点按闪退专线（2026-12-18）

## 大白话原理
按钮本身不会闪退。闪退发生在"交接点"：手指点下去 -> 按钮把点击交给下一层
（引擎结算 / 存档编码 / 切页重组 / 布局计算）-> 那一层抛异常且没人接 ->
异常冒到系统 -> 进程被杀。看起来就是"按一下就闪退"。
修法不是把异常吞掉装没事，而是交接点隔离：单次点击异常只废这一次，
记录标签+异常类型供 bug 码定位，游戏继续活着。

## 探查范围与证据（主线 MainActivity 2051 行实读）
- 任务条/选中条/菜单/结果浮签/状态胶囊/技能弧（主副槽+行止托盘）/摇杆/镜头区
- 狂点/边界点/弹窗叠加/切页/死亡轮回/背包商店入口

## 找到的崩溃路径
1. **无隔离（主因类）**：HudChip/HudSlotButton 的 onClick 直通业务，
   runAction 直通 WorldEngine.perform + save()，全程无 try/catch。
   引擎或存档任何异常 = 点按闪退。
2. **NaN 布局**：HudBar 用 coerceIn 钳分数，coerceIn 对 NaN 无效
   （比较全 false 原样放行），NaN 进 fillMaxWidth 布局期抛异常。
   体力上限为 0 时除法产出 Inf/NaN，正是此路。
3. **存档编码**：save() 里 value.toInt()，字段异常即抛，点任何触发存档的按钮都崩。
4. 已排除：ContextActions.actions 恒含攻击/互动/修炼/跃四项，
   .first{} 不会空；FilamentSliceActivity 已在 Manifest 声明；
   HudLayoutV2 尺寸有下限钳制。摇杆/镜头热区重叠是误触问题不是闪退源。

## 本批施工
- 新增 ui/HudTapGuard.kt：safeTap 异常隔离+记录、sanitizeFraction/Dp
  NaN 净化、Debouncer 狂点防抖（纯逻辑可单测）。
- MainActivity：HudChip/HudSlotButton 两中央交接点接 safeTap；
  HudBar 分数净化；体力分数除零守卫；runAction 引擎异常隔离+面包屑；
  save() toIntOrNull。
- 新增 HudTapGuardTest 5 测：隔离、NaN/Inf/负/超界、防抖。

## 未定位/未完成（如实）
- 用户具体按的哪个按钮未确认，根因未定位到单条堆栈；
  本批是交接点隔离+已知崩溃路径封堵，不冒充根因修复。
- 未编译验证（本机无 kotlinc/Gradle 环境），待 CI 真跑。
- 菜单/底栏/弹窗内直写 clickable 未全量接守卫（中央两件覆盖技能弧/面板芯片，
  其余多为切页布尔赋值，风险低但未清零）。
- 真机复现：装新版后狂点各按钮/切页/轮回/背包商店，
  若仍闪退复制 bug 码（已含 runAction-crash 面包屑）定位。
