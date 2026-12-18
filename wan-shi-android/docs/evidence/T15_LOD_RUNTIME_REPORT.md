# T15 LOD 运行时接线一期进展

- 任务：按相机距离逐实体选择 LOD 网格，降级迟滞 4m；LOD0 近景几何不削减。
- 分支：`feat/lod-runtime-integration`
- 当前阶段：独立状态跟踪器与回归测试源码已提交；尚未接入 Filament 控制器，尚无构建/测试运行证据。
- 新增：
  - `app/src/main/java/com/wanshi/game/render3d/LodRuntimeState.kt`
  - `app/src/test/java/com/wanshi/game/render3d/LodRuntimeStateTest.kt`
- 行为约束：
  - 首次观察按 `LodPolicy` 距离阈值初始化；
  - 向近处移动立即升级；
  - 远离时超过当前层级边界 + 4m 才降级；
  - 每个实体 ID 独立跟踪；实体离开/村落替换时清理；
  - 非有限/负距离与非法迟滞参数直接拒绝。
- 已知缺口/依赖：
  - 现有 `BuildingPart` 只有 opaque/faded 两份同几何 GLB，当前没有 LOD1/LOD2 网格；
  - 必须在 `VillageMesh.kt` 生成同源简化网格，并在 `VillageFilamentController.kt` 按相机到 AABB 最近边距离选层；
  - 已向青鸾在 Issue #1 申请这两个公共文件的串行修改窗口；获准前不擅改。
  - 当前测试仅为源码，尚未运行；没有 APK、模拟器、真机、FPS/P90/P99/DrawCall 对照证据。
- 验收底线：LOD0 保持原几何；遮挡淡化与 LOD 状态独立；换村/stop 释放所有层级资产；近景截图细节不降；实机性能数据证明收益。
