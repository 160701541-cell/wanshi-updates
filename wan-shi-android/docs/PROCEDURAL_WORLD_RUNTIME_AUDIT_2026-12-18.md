# 万世程序化世界运行时审计与实施基线

审计日期：2026-12-18  
基线分支：main  
实施分支：work/procedural-world-runtime-foundation

## 1. 审计结论

项目已经存在多套程序化生成能力，但目前存在明显的“生成器与正式可玩场景脱节”风险。下一步不是重新发明地形算法，也不是先增加人工地图配置，而是把已有生成器接入统一世界数据管线，并以 Android 正式运行时作为交付目标。

本文件只记录本次读取到的代码事实与实施门禁，不代表任何代码接线或真机验收已经完成。

## 2. 已核实的代码事实

### Android Kotlin 正式仓库

仓库：`160701541-cell/wanshi-updates`，默认分支 `main`。

- `WorldGen.kt` 已有基于种子的建筑外观参数、人物基因、山脊点、树木和矿脉生成。
- `SettlementGen.kt` 已有种子驱动的聚落数据生成。基础链条声明为 seed → terrain/river → roads → plots → buildings → population/land；当前实现中，基础 `generate` 仍以归一化二维坐标、随机河线/道路线和地块避让为主。
- `SettlementGen.L1` 已有米制村庄样板、道路角度、住宅/公共建筑、畜群、农田条带、建筑装配与多种子约束验证。它是当前最接近可落地的聚落样板，必须优先复用，而不是另起一套聚落算法。
- `WorldStream.kt` 已定义 128m chunk、三档 LOD、预加载集合、差异化状态 DeltaStore 和内存缓存等基础数据结构。
- Android 至少存在两条不同的场景路径，不能混为一谈：`WorldScreen.kt` 的“此刻所在”地图卡片使用轻量 `ProceduralScene` 预览；该预览中仍有固定数量房屋（46个）及屏幕归一化坐标散布。它不是主3D村庄场景。
- 主3D村庄场景路径为 `Village3DScene.kt` → `IsoProceduralScene`（定义于 `IsoScene.kt`）。该路径已经实际调用 `SettlementGen.L1.assembly(seed)`、`SettlementGen.L1.streetIso(seed)` 和 `farmlandStrips()`，并使用 `WorldGen` 生成建筑/人物变体，生态由 `Ecology` 提供。故不能声称正式3D村庄完全没有接入聚落生成器。
- 本分支已新增 `ProceduralWorldData`，并将主3D场景的 L1 建筑实例位置/尺寸改为从 `SettlementPlan` 米制坐标投影；旧 `SettlementGen.L1.assembly` 暂时仅保留为材质/形制视觉变体来源。该接线已提交，但尚未通过编译、单测或真机验证。
- `WorldStream.kt` 有分块/LOD/缓存数据结构，但本次仍未证明它已驱动 `IsoProceduralScene` 的真实可见区加载。
- 新增 `ProceduralWorldData.WorldSeed` 使用 UTF-8 FNV-1a 和分域派生；但 `WorldGen.worldSeed`、`WorldGen.buildings`、`WorldGen.trees` 等通用路径仍使用 `String.hashCode()`，全局世界种子尚未统一。
- `IsoProceduralScene` 目前仍单独通过 `SettlementGen.L1.streetIso(seed)` 生成主街投影；统一 `SettlementPlan.roads` 尚未成为主街渲染的唯一权威数据源。

### Godot / Canglan 仓库

仓库：`160701541-cell/canglan-world`，默认分支 `main`。

- `godot3d/scripts/terrain/heightfield.gd` 是明确标注为离线生成的高度场工具，避免在手机主线程生成 2K/8K 高度图；其坐标约定为北 -Z、西 -X，单位米，中心城区目标高程 26m，水位规则 12m。
- `godot3d/scripts/valley_terrain_500.gd` 使用原生 Terrain3D，配置 2km 地形、512m区域、8级 clipmap、动态碰撞和河流网格；该路径依赖 Terrain3D 原生库及 `res://assets/terrain/canglan_2km` 下打包的地形资源。
- `docs/NATIVE_TERRAIN_APK_INTEGRATION.md` 记录了 Terrain3D APK 接入约束、离线生成资源、原生库和真机验收要求；文档描述了 Godot 原生APK整合路径，不构成 Kotlin APK 已集成证明。
- `godot3d/scripts/world_partition.gd` 文件头明确标注为“ARCHITECTURE NOT IMPLEMENTATION”；256m cell / 128 cells per region 和距离细节策略只是架构策略函数，不是已运行的巨型世界分区流式引擎。
- 当前 Android Kotlin 仓库与 Godot 仓库是不同运行时/不同代码路径。本次审计未找到可证明 Godot Terrain3D 生成结果已被 Kotlin Android 正式场景直接消费的证据。不得把 Godot 仓库中的 Terrain3D 能力计作 Kotlin APK 已具备能力。

## 3. 技术决策

1. **不重写已存在的地形算法。** 先核验 Godot Terrain3D 离线产物、资源格式、坐标系、原生依赖、授权与性能证据，再决定是迁移数据、复用烘焙资源，还是保留为独立世界编辑/预览工具。
2. **Android 正式运行时先建立统一世界数据契约。** 生成器输出纯数据，不直接依赖 Compose Canvas；渲染层只消费 WorldChunk / SettlementPlan 等稳定模型。
3. **优先把 SettlementGen.L1 接到正式场景。** 第一阶段只做一个确定性柳溪镇样板：地形轮廓/高程采样、河道与洪泛缓冲区、道路中心线、地块、建筑入口、住宅/公共建筑、农田和生态点位均共享同一世界坐标。
4. **WorldGen 负责外观变体，不负责空间拓扑。** 建筑位置与朝向由聚落布局和道路/地块决定；WorldGen 只补充建筑语法参数、材质、磨损、财富等级等。
5. **WorldStream 从接口升级为真正的运行时管线。** 先验证 chunk key、确定性子种子、生成缓存、差异化存档是否有真实调用者，再接入异步加载与 LOD；不能只保留未被调用的抽象。
6. **世界生成与世界模拟分离。** 初次生成确定地形/生态/道路/建筑初始状态；后续人口、经济、天气、修建、破坏、植被变化写入持久化 delta，回访不得重新随机覆盖。

## 4. 分阶段实施

### PG0 — 接线与数据契约（当前优先级）

- 建立 `WorldSeed`、`WorldCoord`、`WorldChunk`、`TerrainSample`、`RiverSegment`、`RoadSegment`、`SettlementPlan`、`BuildingInstance`、`EcologyInstance` 的稳定数据模型。
- 统一世界种子和确定性子种子派生规则；避免 Kotlin `String.hashCode()` 被误用为跨版本永久世界标识。
- 编写生成器适配层，将 `SettlementGen.L1` 与 `WorldGen` 的输出转换为统一世界数据。
- 为同种子可复现、不同种子差异、道路连入口、建筑不重叠、河道洪泛缓冲、土地预算、持久化 delta 建立测试。

### PG1 — 柳溪镇运行时样板

- 移除正式场景中固定数量、屏幕归一化坐标的房屋散布作为世界权威数据源。
- 正式场景读取 PG0 生成的世界数据；相机、玩家移动、碰撞和交互均使用同一米制坐标。
- 保留现有美术资产；程序化布局决定资产实例的地点、朝向、尺度与变体。
- 生成失败时显示可诊断错误，不得静默退回随机摆放。

### PG2 — 地形与水文数据复用

- 对 Godot 离线高度场与 Terrain3D 资源做格式/坐标/比例/高程基准审计。
- 若 Android 渲染器可消费烘焙高度/材质数据，则优先复用离线产物；否则使用同一生成规范在构建机导出 Android 可读格式。
- 手机端只做分块读取、局部采样和必要的低成本修正；不在主线程生成整张大尺寸高度图。
- 河道、坡度、洪泛区、道路选线、聚落选址必须引用同一高度/水文模型。

### PG3 — 分块与性能

- 128m chunk 仅作为当前候选值，须通过设备基准测试确认。
- 生成与资源解码放后台线程；主线程只提交就绪资源。
- LOD、可见性裁剪、实例化、缓存上限和内存回收必须有统计数据。
- 建立低端 Android 设备的帧时间、内存、加载延迟和卡顿预算。

### PG4 — 世界演化与存档

- 初始世界数据按种子确定；动态变化按实体 ID 记录 delta。
- 地形/道路/建筑/生态的生成版本写入存档元数据，支持版本迁移。
- 局部重算必须保持未受影响实体 ID 与历史状态。
- 回访区域必须恢复玩家改造、建筑损坏、资源采集与生态变化。

## 5. 验收门禁

- 同一世界种子、同一生成版本：世界数据哈希一致。
- 不同世界种子：地形/道路/聚落结构存在统计上有效的差异。
- 至少 100 个测试种子：硬约束零违规。
- 河流、坡度、洪泛区、道路、建筑入口和地块拓扑一致。
- 玩家移动、碰撞、交互与渲染坐标一致，无悬空、穿地、道路断头。
- 生成失败可定位、可复现、可回归；不允许随机回退掩盖问题。
- Android 构建、自动化测试通过；真机性能与视觉验收通过后才可计入交付。
- 项目总 QA 仍按既定标准：低于 90/100 不交付，目标 92/100。

## 6. 本次审计的明确缺口

- 已证明主3D村庄场景调用 `SettlementGen.L1` 和 `WorldGen`；尚未证明它通过新建的统一 `ProceduralWorldData` 契约消费数据。
- 尚未证明 `WorldStream` 驱动主3D场景的分块加载。
- 已核实 Godot 侧有 Terrain3D 原生运行时接入脚本与离线高度场生成工具；但没有证据表明这些资源/原生库已被当前 Android Kotlin APK 使用。
- 尚未对高度场资源进行二进制格式、空间坐标和版本兼容测试。
- 尚未执行本分支代码修改、Android 构建、CI 或真机测试。

## 7. 本分支实施进展与下一步

### 已提交（未验收）

- 新增 `ProceduralWorldData.kt`：稳定世界种子、分域子种子、米制坐标、聚落/建筑/道路/兽群数据模型，并适配现有 L1 生成器。
- `IsoScene.kt` 的 L1 建筑实例位置、尺寸和入口已改为从统一 `SettlementPlan` 投影；现有 `Placed` 结构暂时作为渲染兼容层，旧装配仅提供视觉变体。
- 新增 `ProceduralWorldDataTest.kt`：覆盖种子稳定性、域分离、L1拓扑、同种子可复现、不同种子差异、建筑坐标/尺寸保真、主街端点一致性和建筑 ID 唯一。
- 当前分支对应最新提交尚无可核实的 Actions workflow run；不得把没有运行记录解释为通过。

### 复核发现

- `WorldSeed` 目前只用于新 L1 数据接线；`WorldGen` 通用建筑/树木等路径仍使用 `String.hashCode()`，应抽取统一稳定哈希/派生规则并建立跨路径测试。
- `IsoScene` 仍单独调用 `SettlementGen.L1.streetIso(seed)` 绘制主街；下一步应让主街消费 `SettlementPlan.roads`，并用投影等价测试锁定坐标方向和长度。
- `WorldStream` 仍是独立的纯逻辑模块；尚无证据表明其预取集合、LOD、缓存和 DeltaStore 已接入主3D场景生命周期。
- Android `TerrainReclaim.heightM` 已有确定性高度场及河谷切割，但尚未证明主3D地表、河流、道路和聚落选址都消费同一高度/水文数据。
- Godot 地形脚本已按仓库树定位并读取；`world_partition.gd` 明确是架构说明而非实现，必须防止把它误报为已完成世界流式系统。

### 下一步顺序

1. 统一 `WorldGen` 的字符串种子派生，消除通用生成路径对 `String.hashCode()` 的依赖；保留兼容迁移策略，避免旧存档无提示换世界。
2. 将 `SettlementPlan.roads` 接入主街渲染，验证道路端点、朝向、长度与旧投影一致。
3. 定位并审计 Godot 高度场/地形分区真实文件；同时核对 Android `TerrainReclaim` 的采样与主场景地表接线。
4. 设计并实现最小可运行 chunk 生命周期：可见区计算、后台生成、就绪提交、离屏卸载、Delta 恢复；先单测，再接主场景。
5. 取得对应最新提交的 Android 构建和单测结果后，才考虑将 PR 从 draft 转为 ready；真机 QA 仍是最终门禁。


## 8. Godot 地形复用审计补充

- 高度场为离线工具，输出 `Image.FORMAT_RF` 高度图、RF control 图、RGBA8 颜色图，以及高程范围/覆盖统计；初始 2048，最大 8192。它不是可直接供 Kotlin `TerrainReclaim.heightM` 调用的共享库。
- Godot 高度场以北 -Z、西 -X、米制坐标定义；中心城区目标高程 26m，水位规则 12m。Android `TerrainReclaim` 则使用另一套多频正弦+河谷切割公式，并将村中心台地局部压平。两者地形函数、原点/高度基准和水系定义不同，当前不能声称数据一致。
- Godot `valley_terrain_500.gd` 运行时通过 `ClassDB` 实例化 Terrain3D，读取打包的 `terrain_assets.tres` 和 region 数据，依赖原生 Terrain3D 类与资源。其 2km 地形、512m region、8级 clipmap、碰撞构建与河流网格属于 Godot 运行时。
- `world_partition.gd` 文件明确声明“ARCHITECTURE NOT IMPLEMENTATION”；其256m cell与区域层级只是策略/坐标辅助，不是已实现的大世界加载器。
- 结论：可复用的是已验证的世界坐标约定、离线高度/材质数据导出思路和地形约束；不能直接把 Godot Terrain3D Node、原生库或 region 资源当作 Kotlin Compose Canvas 的可用渲染对象。若要跨运行时复用，需定义明确的中立二进制高度/控制数据格式、坐标原点/轴向/高程基准、版本号和采样测试，再由 Kotlin 渲染器独立读取。


## 本轮增量实施记录（2026-12-18）

### 已提交的两项接线

1. **世界种子版本兼容**
   - 保留 `WorldGen.worldSeed(worldId)` 原实现，确保旧存档及仍调用旧接口的生成路径不因本次变更自动重排。
   - 新增 `worldSeedV2(worldId)` 与 `domainSeedV2(worldId, domain, index)`，通过 `ProceduralWorldData.WorldSeed` 的 UTF-8 稳定哈希及分域派生生成新世界种子。
   - 当前没有存档生成版本字段的完整迁移证据，因此V2接口暂不替换旧建筑、树木、矿脉等既有调用路径。后续必须先确认存档元数据和旧档回归策略，再逐域迁移。

2. **L1主街道路数据接线**
   - `IsoScene` 的主街端点现在由 `l1Plan.roads` 的 MAIN 道路端点投影得出。
   - 保留现有道路面、车辙、横向石板、雪地脚印、灯柱等绘制表现，尽量避免视觉回归。
   - 旧 `SettlementGen.L1.streetIso` 不再是主街渲染运行时的数据来源，仅在单元测试中作为投影一致性基准。

3. **测试增量**
   - 新增旧世界种子公式保持不变、V2稳定性、分域隔离和索引隔离测试。
   - 新增道路计划端点投影与既有等距投影一致性测试。
   - 测试源码已提交；截至记录时，PR head没有对应的 pull_request Actions 运行记录，不能标记为测试通过。

### 当前仍未完成

- `WorldGen.buildings/trees/veins` 的旧地点哈希路径仍保留，等待存档版本化迁移设计。
- `WorldStream` 仍未接入主3D场景生命周期；不得将其逻辑模块描述为已经实现真实区块加载。
- Android 与 Godot 仍未共享统一高度场资产格式；两套高度函数不能混称同一地形。
- 仍需验证Android构建、单元测试、性能和真机表现。PR保持draft，不合并。

## CI门禁修正（本轮）

- .github/workflows/wanshi-android.yml 新增 pull_request 触发条件，使工作分支的Android代码变更可以进入同一构建流程，不再只依赖main分支push或手动dispatch。
- 移除单元测试步骤的 continue-on-error: true。此前即使 gradle testDebugUnitTest 失败，workflow仍可能显示整体成功；修正后测试失败会使job失败，符合交付门禁。
- 该工作流修改已提交到PR分支，但截至本次核验，最新PR head仍没有对应的 pull_request Actions run。门禁修正本身尚未被实际运行验证。
- 当前仍需等待GitHub Actions在PR事件下触发；不能把增加触发条件视为CI已通过。

## 2026-12-18 Delta codec hardening follow-up

- Replaced the ambiguous delimiter-only delta snapshot format with a versioned `wsd1` record format.
- Each chunk key, entity ID and change payload is UTF-8 encoded with URL-safe Base64; tabs, newlines, separators, equals signs and non-ASCII text no longer corrupt record boundaries.
- Encoding sorts chunk/entity keys for deterministic snapshots.
- Decoder retains a v0 compatibility path and upgrades legacy data to v1 on the next encode.
- Added round-trip coverage for Unicode and embedded delimiters/newlines, deterministic re-encoding, and legacy migration.
- Important boundary: this is still a pure in-memory codec. It is **not yet connected to SharedPreferences/files/database**, and does not prove durable world-delta persistence. The existing MainActivity save pipeline currently persists GameState and VillageLoop snapshots only.


## 2026-12-18 DeltaStore durable-slot integration follow-up

- `MainActivity.WanshiApp` now restores `WorldStream.DeltaStore` from a dedicated Android SharedPreferences file named `wanshi-world-deltas-v1` (key: `payload`).
- The existing save routine writes the deterministic `wsd1` payload to that separate slot. Keeping it separate avoids changing `SaveCodec` schema/checksum inputs and keeps the existing character-save backup rotation unchanged.
- The slot is durable across process restarts under Android SharedPreferences semantics; this is a persistence adapter connection, not proof of end-to-end world-state persistence.
- Important remaining gap: repository search/audit has not established a production gameplay mutation path calling `DeltaStore.record`, nor a chunk restore/render path consuming `DeltaStore.changes`. Until both are connected, the saved payload may remain empty and player construction/destruction changes are not yet guaranteed to survive reload.
- Latest code must pass a new CI run after this commit; emulator screenshots and on-device lifecycle/restart testing remain required.


## 2026-12-18 Stable building identity to chunk-delta test

- The L1 renderer-neutral `ProceduralWorldData.BuildingInstance.id` is already deterministic and seed-scoped (`l1-village-<seed>-building-<index>`). It is the intended entity key for future construction/destruction/renovation deltas; renderer display names or pixel positions must not be used as persistent identity.
- Added JVM regression test `generatedBuildingIdentityAndChunkDeltaSurviveRoundTrip`: it generates an L1 building, derives its 128m chunk from the authoritative meter-space center, records a destroyed-state delta under the generated building ID, serializes/restores the store, and asserts both chunk and entity identity survive.
- Scope boundary: this proves the data-key contract and codec round-trip only. It does not create a gameplay demolition event, mutate the rendered building list, or restore a modified building in `IsoProceduralScene`. Those runtime mutation/render-consumption paths remain unimplemented.


## 2026-12-18 性能与移动连续性复核补充

### 主3D Canvas 计时边界

- `IsoScene.kt` 在 Canvas draw lambda 入口记录 `frameStartNs`，在本帧场景构建、图元生成、排序/flush 和粒子绘制之后计算 `frameMs`，并更新 `IsoDrawStats.frameMsEma/frameMsMax`。
- 该计时是场景 Canvas 回调的总耗时指标，不等同于 Android 系统完整帧时长，也不是 GPU 完成时间；不能单独据此归因主线程、GPU 或合成器。
- 当前计时没有拆分地形/建筑/人物生成、精灵缓存构建、排序、Canvas drawPath/drawImage、粒子层等子阶段；`lastFramePrimitives`、`lastFrameBatches`、`lastFrameCulled` 与缓存命中统计可用于关联分析，但不能代替分段耗时。
- 性能排查下一步应先增加低开销分段采样/聚合，记录 P50/P95/P99，而不是直接削减建筑、地形或人物细节。需同时用 Android Studio System Trace/Perfetto 观察主线程、RenderThread、GPU 与音频线程，避免将 Canvas 回调耗时误报为完整帧时长。

### 玩家移动连续性代码边界

- `MainActivity.kt` 移动协程目标周期为 16ms；每次以系统时钟差计算 `rawDt`，并限制在 0–50ms。摇杆移动使用 `speed * dt` 米制积分；动作赶路使用 `min(distance, 3.4m/s * rawDt)` 限制单步位移；A* 路径按累计米制距离采样。
- A* 路径结束时会将坐标设置为路线末端；按当前积分方式，正常情况下该末端修正应不超过最后一个积分步长，但尚无自动化测试证明这一点。
- 场景触摸手势在 `IsoScene.kt` 以 Compose pointerInput 处理，HUD 消费的事件会屏蔽场景 tap/相机手势；目前已有逻辑分支，但缺少触摸事件到移动协程、玩家米制坐标、最终绘制脚点的端到端连续性测试。
- 现有单测覆盖米制尺度和部分移动规划，不覆盖真实触摸事件注入、协程调度延迟、寻路终点与渲染脚点连续性。不得据此宣称瞬移问题已彻底修复。

### 当前诊断结论

- 旧模拟器记录的约 8 FPS / 133ms 平均帧时间和 ANR 仍是待解释的性能证据。
- 当前代码可观测到 Canvas 总耗时与图元/批次计数，但没有足够证据定位耗时归属；必须结合系统级 trace 与分段采样。
- 任何性能优化必须保留场景几何质量目标，以数据证明收益，并执行画质/布局回归；不允许仅以降低建筑细节或减少世界内容作为默认方案。


## Follow-up: CPU stage instrumentation — 2026-12-18

The Canvas callback now records separate per-callback CPU submission timings:

- `primitiveBuildMsFrame`: time from the beginning of static/dynamic scene primitive generation to immediately before `Iso.flush()`;
- `sortMsFrame`: cumulative time spent sorting primitive lists inside `drawItems()` (including building-sprite and static-cache passes);
- `batchDrawMsFrame`: cumulative CPU time spent issuing the grouped Canvas draw calls inside `drawItems()`;
- `postDrawMsFrame`: time after `Iso.flush()` for ground texture tiling, celestial/weather effects, nameplates and particle submission.

The debug overlay exposes these stage values on a second line. The existing total `frameMs` remains a wall-clock duration for the Compose Canvas draw callback and does not measure GPU completion, Android presentation, RenderThread scheduling, or the full display frame. The new stage values are also CPU-side submission timings, not GPU timings. `sortMsFrame` and `batchDrawMsFrame` accumulate nested calls made while building cached building sprites as well as the main frame flush, so they should be interpreted as per-callback cumulative work, not mutually exclusive wall-clock partitions. They must not be summed with `primitiveBuildMsFrame` as if all values represented disjoint intervals.

No quality reduction or geometry removal was introduced. The instrumentation must be exercised on device with the same scene, camera, weather and asset state before using it to select optimization targets. P50/P95/P99 collection and Perfetto/System Trace correlation remain outstanding.

**Verification:** source instrumentation only; no Gradle build, emulator run, or device timing is claimed for this commit.


## Follow-up: bounded movement integration — 2026-12-18

- Added a pure `PlayerMovementIntegrator` for visible joystick and click-to-walk steps. Both paths now cap each integration delta at 50 ms and calculate movement in physical metres before converting back to normalized scene coordinates.
- Click-to-walk retains the existing 0.35 m arrival radius and 3.4 m/s target speed. The helper clamps each step to the remaining target distance, so it cannot overshoot the target in a single integration step.
- The movement loop now uses `System.nanoTime()` rather than wall-clock `currentTimeMillis()` for elapsed-time measurement. This avoids clock adjustments changing the movement delta; the existing 50 ms cap remains.
- Added JVM tests for bounded directional displacement, anisotropic normalized-axis conversion, target-step no-overshoot, and arrival-radius behavior.

These tests validate the extracted movement math, not the complete touchscreen-to-render pipeline. Pointer injection, Compose scheduling, route endpoint correction, and rendered footpoint continuity still need instrumentation/integration coverage. No claim is made that the reported in-game teleport issue is resolved.

## Follow-up: Canvas CPU stage timings — 2026-12-18

`IsoScene` now records per-callback primitive-build time, cumulative primitive sort time, cumulative batched draw submission time, and post-flush texture/weather/nameplate/particle submission time. The debug overlay displays the stage values. These are CPU-side Canvas callback measurements only; they do not represent GPU completion, RenderThread time, Android presentation latency, or the full display frame. Nested sprite-cache and static-cache `drawItems()` calls contribute to the cumulative sort/draw values, so those metrics overlap with the primitive-build interval and must not be summed as disjoint wall-clock phases.

No scene geometry or visual content was removed. The metrics require device sampling under controlled scene/camera/weather/asset conditions before optimization decisions. P50/P95/P99 collection and Perfetto/System Trace correlation remain outstanding.

**Verification boundary:** source and test changes only. No Gradle build, JVM test run, emulator acceptance, or physical-device measurement is claimed for this revision.
