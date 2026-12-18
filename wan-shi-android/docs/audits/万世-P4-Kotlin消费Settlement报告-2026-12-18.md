# 万世 P4：Kotlin 消费 settlement.py JSON 与 VillageMesh 对齐报告

> 日期：2026-12-18（UTC）
> 负责人：豆包（MainAgent）
> 任务：生产方式整改黑板 P4「生成器参数与 VillageMesh/Blender 对齐、Kotlin 消费 settlement JSON 进游戏」
> 证据等级：E1（本机 JDK 17.0.21.1+2 + kotlinc 2.0.21 + JUnit 4.13.2 实跑）；未跑 Gradle/CI/模拟器/真机，不宣称 E2/E4。

## 1. 本轮交付

文件范围（均在 `wanshi-updates` main `wan-shi-android/`）：

1. `app/src/main/java/com/wanshi/game/SettlementBlueprint.kt`（纯 Kotlin，零 Android 依赖）
   - 严格解析 `tools/pipeline/settlement.py` 输出 JSON：自研最小 JSON 解析器（无 org.json 依赖），字段缺失/类型错误/坏 JSON 报出数据路径；
   - 数据结构完整覆盖：`seed/terrain/households/population/roads/public/production/water/plots/vegetation/npc_activity`；
   - 消费侧独立质检 `validate()`：层高 2.6–3.4m、门高 1.9–2.2m、坡度 24–38°、门宽 0.9–1.1m、脊高>层高、朝向 180°、收入带、重复 ID、道路点/宽度、植被类型高度，以及**临街性**（入口必须能垂直投影到道路段且退线≤45m）；
   - 坐标映射：`WorldTransform.identity()` 默认保持真实米制（1m=1m）；`WorldTransform.fit()` 等比缩到旧 VillageMesh 150×126m 世界（只缩不放，四边留 4m）；x 向东不变、settlement.py 的 y 向北映射为 VillageMesh 的 z 向南（`z=offsetZ-y*scale`），主街保持在 z=0 附近；
   - 输出 `VillageLayout`：住宅/公共建筑 `MeshPlacement`（worldX/worldZ/halfWidth/halfDepth/heightM/yawRad/wallMaterialCode/roofTypeCode/wealthCode/population/triEstimate）、生产设施、道路、水体、植被、NPC 活动路线全部映射到世界米制；
   - `worldToNormalized()` / `normalizedToWorld()` 与 `VillageMesh.worldX/worldZ/normX/normY` 同一套公式（150×126m，x-0.5、z/126+0.77）；
   - `alignmentReport()` 如实报告与 VillageMesh 的参数差距（缩放过小、主街/大道宽度不一致、超出世界跨度）。
2. `app/src/test/java/com/wanshi/game/SettlementBlueprintTest.kt`（7 用例；内嵌真实 `settlement.py --seed 1 --households 8 --terrain plain` 输出 9,142B 作为正样本，另构造越界入口用例、篡改用例、坏 JSON 用例）
3. 本报告。

未改任何公共文件（`VillageMesh.kt`、`IsoScene.kt`、`MainActivity.kt`、`GameState`、`build.gradle.kts` 等均未动）。

## 2. Enum / 参数映射（对应 VillageMesh 现有消费口径）

- `Building.tier` → `wealthCode`：rich=3 / mid=2 / poor=1 / destitute=0（对应 `VillageMesh.house(..., wealth, ...)`）；
- `wall_mat` → `wallMaterialCode`：rammed=0 / brick=1 / plaster=2 / wood=3 / stone=4（对齐现有 SettlementGen 材质码）；
- `roof_mat` → `roofTypeCode`：tile=1 / thatch=0；
- `facing=180°`（坐北朝南，门朝南）→ `yawRad = toRadians(180-facing) = 0`，对齐 `VillageMesh` 北排 `yaw=0` 门朝南；
- 建筑几何尺寸全部按 `layout.scale` 同比例缩放（坐标和房屋一起缩，不出现只缩坐标不缩房子）；
- 公共建筑高度（未缩放前）：ancestral_hall 7.2m、paifang 6.0m、bridge 2.4m、well 1.2m、plaza 0.2m、market 2.8m、其他 5.0m。

## 3. E1 实跑记录

环境：`/home/user/Doubao/chats/38461040340974082/.toolchain/jdk-17.0.21.1+2`、`kotlinc 2.0.21`、JUnit `4.13.2` + Hamcrest `1.3`。

```bash
$TC/kotlinc/bin/kotlinc \
  .factory-audit/p4/src/com/wanshi/game/SettlementBlueprint.kt \
  .factory-audit/p4/test/com/wanshi/game/SettlementBlueprintTest.kt \
  -cp "$STDLIB:$JUNIT" -d .factory-audit/p4/out/test.jar
java -cp ".factory-audit/p4/out/test.jar:$STDLIB:$JUNIT" \
  org.junit.runner.JUnitCore com.wanshi.game.SettlementBlueprintTest
```

结果：**OK (7 tests)，Time: 0.074–0.209s**（内嵌样本版 0.074s）。

覆盖：
- 真实 `settlement.py` 8 户样本解析、人口/道路/公共/生产/水体/植被/NPC 全字段、`validate()` 0 违规；
- 越界入口用例：把真实样本 H01 入口改到 x=120m 后准确报「未临街」；外部真实 15 户样本本地扫测检出 4 户未临街（H11/H13/H14/H15）、30 户样本 22 户未临街；
- 家境→财富码、材质→材质码、门朝向→yaw 映射；
- 默认 identity 真实米制；`layoutFitted` 对 15 户样本缩到约 0.63，`alignmentReport` 报告房屋缩小低于人物尺度；
- 归一化坐标与 VillageMesh 公式一致（(0.5,0.77)→(0,0)，村东 x=+75m，村南 z=+63m）；
- 篡改层高/门高/坡度/门宽/朝向/收入/脊高/重复 ID 均被消费侧质检拒绝；
- 缺字段、坏 JSON、类型错误给出数据路径。

额外 36 样本扫测（`settlement.py` 自身 `batch` 生成：seed 1/2/3 × plain/hillside/riverside/mountain × 8/15/30 户 = 36 个 JSON，共 636 户）：

| 户数 | 样本 | 其他质检错误 | 临街违规合计 | 典型真实米制跨度 | 硬缩进 150×126m 的 scale |
|---|---|---|---|---|---|
| 8 | 12 | 0 | 0 | 180×152m | 0.78 |
| 15 | 12 | 0 | **52**（平均 4.3 户/样本） | 227×152m | 0.63 |
| 30 | 12 | 0 | **260**（平均 21.7 户/样本） | 423×152m | 0.34 |

反向变异（本地临时副本）：
- 临街退线上限 45m → 450m：`flagsPlotEntranceBeyondRoadSpan` **7 项中 1 项失败**；
- `WorldTransform.fit` 去掉缩放（`scale=1.0`）：`fitsInsideVillageMeshWorldAndKeepsProportions` **7 项中 1 项失败**。

## 4. 关键发现（P4 对齐缺口，需青鸾/owner 决策）

1. **`settlement.py` 15 户起住户溢出主街两端（生成器缺陷）**：
   - `tools/pipeline/settlement.py` 第 59–66 行沿街游标从 ±16m 起持续向两侧累加 `front_w+4m`，没有上限；主街固定 `[-90, 90]`（第 42 行）。
   - 15 户时北/南两侧最远排到 x≈+118.9 / -100；30 户时到 x≈±210。
   - `check()` 第 108–111 行只检查 `abs(ex-c["x"])` 与 y 穿建筑，没有校验入口 x 是否仍在道路段范围内，所以 `batch 36/36` 仍显示 OK。
   - 建议修法（由 P2 负责人决定）：游标限制在主街 `[-86, 86]` 内，满位后缩间距或加第二排/支路；同时在 `check()` 加「入口投影须落在道路段上且退线≤45m」。
2. **旧 VillageMesh 150×126m 世界装不下 15/30 户**：30 户真实跨度约 423×152m，硬缩进旧世界会把 9m 面宽住宅缩成约 3.1m（比 1.7m 人物还小），不可接受；应扩 VillageMesh 世界或限制生成器户数/布局，不应靠缩房屋掩盖。
3. **道路宽度常量不一致**：settlement.py 主街 7m / 大道 6m / 北巷 4m；VillageMesh 硬编码主街 11m（`MAIN_STREET_WIDTH_M`）/ 大道 9m（`AVENUE_WIDTH_M`）。需二选一对齐，否则落进 3D 后路面比生成器地块间距宽。
4. **VillageMesh 目前完全没有消费 settlement JSON**：`VillageMesh.buildVillageParts` 仍硬编码 6+6 户与祠堂/摊位坐标，未读 `SettlementGen.L1.assembly` 或任何 JSON。本轮提供了纯消费层与 `VillageLayout`，接线需改公共文件 `VillageMesh.kt`，已在 Issue #1 署名提请求，不擅改。

## 5. 未验证 / 下一步

- **未验证**：未跑 Gradle/CI、未编译进 APK、未上模拟器/真机；本机只跑纯 Kotlin JUnit。未把 JSON 放 assets、未在游戏运行期读取；`SettlementBlueprint` 尚未被 `VillageMesh`/`MainActivity`/NPC 调度调用。
- **下一步**：
  1. 请青鸾修复 `settlement.py` 游标溢出并在 `check()` 补临街校验；修后 36/36 应仍过，且本消费侧 `validate()` 0 违规；
  2. 对齐世界尺度与道路宽度后，在 `VillageMesh` 接 `SettlementBlueprint.layout` 生成住宅/公共/道路几何（需 owner 批准改公共文件）；
  3. 等 Gradle/CI 可用后补 E2：`:app:testDebugUnitTest --tests com.wanshi.game.SettlementBlueprintTest`。
