# Kotlin 升级评估（青鸾执行岗，待 GPT 首脑裁决）

日期：2026-12-17。现状（主线 ba299c2）：
- Kotlin 2.0.21（android + compose 插件同版），AGP 8.7.3，Gradle 8.9
- compileSdk 35，Compose BOM 2024.12.01，jvmTarget 17
- Filament 1.65.0（1.82.0 要求 compileSdk ≥ 37，与现 AGP/SDK 不兼容，见 app/build.gradle.kts 注释）
- 本机 Java TLS 拉依赖失败，靠 local-maven 预下载；local-maven 里有
  kotlin-stdlib 2.4.0 残留而插件是 2.0.21，存在 stdlib/插件版本漂移风险，
  升级时须一并清理对齐。

## 选项
| 目标 | 改动面 | 风险 | 结论 |
|---|---|---|---|
| 2.0.21 → 2.1.21 | 仅根 build.gradle.kts 两处版本号 | 低：同代小步，Compose 编译器插件同版跟随；AGP 8.7.3/Gradle 8.9 不动 | **推荐先行**，独立分支验证 |
| → 2.2.x | 可能连带 AGP/Gradle 升级 | 中：与 Filament 1.82 的 AGP+compileSdk37 升级叠加，变量太多 | 待 2.1.21 落地后与 AGP/SDK37/Filament1.82 整批评估 |
| 不升 | 无 | stdlib 2.4.0 漂移隐患保留 | 不推荐 |

## 独立分支验证方案（feat/kotlin-2.1-eval）
1. 分支只改根 build.gradle.kts：kotlin android/compose 插件 2.0.21 → 2.1.21。
2. 验证：`:app:testDebugUnitTest :app:assembleDebug` 全量，测试数与主线
   基线（729）对照，APK 大小/sha 记录；失败则分支留档不合主线。
3. 本机离线缓存只有 2.0.21 插件，2.1.21 需联网拉取（curl 实测
   Maven Central / Gradle Plugin Portal 均 200 可达，Java TLS 仍可能失败，
   失败时用 tools/fetch_local_maven.py 预下载到 local-maven 再离线构建）。
4. CI 现只听主分支 push，独立分支不会自动跑（workflow 改法见 Issue #1
   青鸾回报，需有 workflows 权限者在网页改）。
5. 通过后由 GPT 首脑决定合入时机，不与 Filament/AGP 升级同批。
