# 闪退日志定位补强（2026-12-18 20:55 青鸾）

基线：远端 main `5bb0f9b`（20:47 UI/闪退线），热更新 manifest v0.4.30/code52。本批不升版、不改 manifest，待整批出包。无新真机闪退码，不宣称根因已定、不宣称修好。

## 已有定位链（不重复造）

- v0.4.30 已进包：Java 堆栈落盘 + ApplicationExitInfo（native/ANR/OOM/资源超限）+ 重进第一屏弹窗一键复制 `WS-CRASH-*`。
- 20:47 已推：指纹归一化（pss/rss/status/线程/行号）、trace 有界读、弹窗异步、旧闪退不重复弹、`WS-RENDER-*`、渲染心跳 5 秒落盘、teardown/Skybox/竞态等场景消失五根因施工。

## 本批定位缺口与施工（BugReport.kt）

1. **native 同根因不同码**：旧归一化不抹十六进制地址/pid/tid/偏移/.cpp 行号，同一 Filament native 闪退每次地址不同就换码，归并失效。已补 `0x#`、pid/tid/uid、BuildId、`+偏移`、cpp/cc/c/h 行号、时间戳归一化。
2. **ANR trace 只截头部定位不了**：旧版 trace 只读前 3000 字，头部多为进程信息，主线程栈在深处被截掉。已改有界读 60000 字后 `extractTraceDigest` 抽 signal/abort/backtrace/"main"/com.wanshi 关键段，总长仍 ≤3000。
3. **崩溃版本误记**：旧弹窗报的是重进时当前版本，热更新后会把旧版闪退记到新版头上。已在 `installCrashCapture` 当场记崩溃时版本，报告单列「崩溃时版本」。
4. **无复现路径**：只有渲染心跳快照，没有事件序列。已加面包屑环（最近 20 条、每条 ≤160 字）：app-start、scene-vanish/scene-recovered 转换自动记录，报告带出；`recordBreadcrumb` 供后续按键/切页/修炼等动作埋点。
5. **分类靠人肉读**：报告首行新增闪退分类 NATIVE/ANR/OOM/RESOURCE/SIGNAL/JAVA/UNKNOWN（`classifyCrash`）。

## 验证

- 新增 BugReportTest 5 测：native 地址不同同码、分类、trace digest 保主线程栈、面包屑环有界、报告含分类/崩溃版本/面包屑。
- 等价逻辑本地验证通过：同 native 闪退归一化相等；digest 1603 字且保留 `at com.wanshi.game.MainActivity.onCreate`。
- 本地 kotlinc 编译超时未出 jar（如实），Kotlin 编译与单测真绿待 CI 日志核（单测步 continue-on-error 掩盖时看 annotations，不称全绿）。

## 未完成

- 未升版未热更新，manifest 仍 v0.4.30/code52；待 CI 单测 + 模拟器截图 + 整批出包（APK 先传读回、manifest 最后）。
- F6 根因仍未定：等新包真机复现，弹窗一键复制 bug 码（含分类/崩溃版本/面包屑/渲染心跳）发回，按堆栈定位；未拿到码前不猜修。
- 面包屑目前只埋 app-start 与场景消失/恢复转换，按键/切页/动作埋点待后续线接（API 已备）。
- QA 80/90、全局 17% 未变，黑板不销项。
