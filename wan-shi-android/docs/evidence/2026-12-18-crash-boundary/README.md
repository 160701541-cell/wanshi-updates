# 闪退边界矩阵审计 2026-12-18（青鸾）

用户判定：没测边界、明显 bug 通过、一堆闪退。本批只做定位链审计与补缺，
**闪退根因仍未定位**（没拿到真机 bug 码），不冒充修好、不销项。

## 矩阵（审计时现状 → 本批施工）

| 类型 | 日志 | bug码 | 重进弹窗 | 一键复制 | 缺口与施工 |
|---|---|---|---|---|---|
| 启动 Java 崩溃 | handler 落盘堆栈 | WS-CRASH | CrashGate | 有 | install 在 onCreate 中段，之前崩溃靠退出记录；新增 app-start/app-ready 配对识别启动循环 streak≥3 |
| 启动 native/初始化失败 | ApplicationExitInfo reason=7/5/2 trace digest | WS-CRASH | 有（须能进首屏） | 有 | classify 新增 INIT；启动循环每次都崩在首屏前则弹窗永远出不来，靠 streak 面包屑+反馈按钮，仍是已知盲区 |
| 切场景/切页 | 渲染心跳 5 秒落盘 WS-RENDER | WS-RENDER | 场景消失不弹窗 | 反馈按钮 | recordBreadcrumb 此前无外部调用方！新增 tab= 面包屑 |
| 切后台 | 无 | 无 | 低内存被杀有 | 有 | 新增 app-pause/app-resume/app-destroy 面包屑 |
| 低内存 | reason=3/9、OOM 分类 | WS-CRASH | 有 | 有 | onTrimMemory 此前 0 实现；新增 trim-memory 级别面包屑 |
| native | reason=2/5、地址归一化同码 | WS-CRASH | 有 | 有 | 退出历史 8→16 条，防正常退出挤掉异常记录 |
| ANR | reason=6、trace 关键段提取 | WS-CRASH | 有 | 有 | 已有；弹窗 IO 异步不堵首帧 |
| 热更新后首启 | 崩溃时版本字段 | WS-CRASH | 有 | 有 | **真 bug**：旧版每次启动无条件覆盖 crash_version，热更新首启把旧版闪退记到新版。已改：有未看崩溃保留旧值；新增 first-launch-after-update 面包屑 |
| 存档损坏 | SaveCodec warnings+备份槽回退 | 此前无 | 无（静默回退） | 此前误分类 MISC | 新增 save-warning 落盘+面包屑，反馈生成 WS-SAVE 码 |

## 已有定位链（不重复造）

Java 堆栈落盘、ApplicationExitInfo（SDK≥30）、指纹归一化同根因同码、
trace 有界读+关键段提取、渲染心跳、场景消失 WS-RENDER、旧闪退不重复弹。

## 已知盲区（如实）

- SDK<30 无 ApplicationExitInfo，native/ANR/低内存只能靠面包屑+心跳。
- 启动循环崩在 setContent 前：CrashGate 出不来，用户只能靠反馈按钮/清数据；
  streak 证据在面包屑里，下次能进游戏时弹窗会标注疑启动闪退循环。
- 闪退根因未定位：须真机复现后一键复制 bug 码发回，按堆栈修。
- 本批未升版未进包，待整批热更新+真机复测，不称修好。
