# SettlementPlanV1 统一聚落图纸 schema

> 生产方式整改 P1/P4 落地（2026-12-18）。一份图纸、四个消费方，禁止各手搓一套坐标/字段：
> 生成 `tools/pipeline/settlement.py` → 加载 `SettlementPlanLoader` → 适配 `SettlementPlanAdapter`
> → 渲染 `VillageMesh.buildVillageParts(plan, winter)`。Blender/空间侧消费同一 JSON。

## 1. 标识与版本

- `schema`: `"wanshi.settlement-plan"`，`version`: `1`。
- 旧版 settlement.py 输出（无 schema/version 字段）按 V1 读入；schema/version 不符
  Kotlin Loader 与 Python check 均直接拒绝，不静默降级。改字段语义必须升 version。

## 2. 坐标与单位

- 米制。`x` 向东，`y` 向北，河在负 `y`（村南），主街沿 `y=0` 东西向。
- VillageMesh 映射：世界 `x = 图纸 x`，`z = -图纸 y`（z 向南为正），真实米制 1m=1m 不硬缩。
- `facing=180` 坐北朝南（门朝南，VillageMesh yaw=0），V1 只支持此朝向。

## 3. 字段

| 字段 | 类型 | 说明 |
|---|---|---|
| seed / terrain / households / population | int/str/int/int | households 必须等于 plots 数 |
| roads[] | {id, pts:[[x,y]...], width} | 折线道路；路宽与 VillageMesh 对齐：主街 11m、大道 9m、后巷 5m、连接巷 4m |
| public[] / production[] | {kind, x, y, w, d} | kind: ancestral_hall/plaza/market/well/paifang/bridge/fields/mill/kiln 等 |
| water | {river_y, width, flow} | 河中心线 y、河宽、流向 |
| plots[] | {id, x, y, facing, side, ground_h, entrance:[x,y], population, income_taels, building} | 一户一地块 |
| plots[].building | {tier, front_w, depth, floor_h, roof_slope, ridge_h, door_w, door_h, roof_mat, wall_mat, yards, parts[], tris} | tier: rich/mid/poor/destitute |
| vegetation[] | {kind, x, y, h} | kind: tree/bamboo/shrub |
| npc_activity[] | {home, activity, path:[[x,y]...]} | home 为 plots[].id |

建筑参数区间（生成与消费双侧校验）：层高 2.6–3.4m、门高 1.9–2.2m、门宽 0.9–1.1m、
屋面坡度 24–38°、脊高 > 层高；收入带 rich 90–260 / mid 20–80 / poor 8–20 /
destitute 2–8 两，与家境形制严格对应。

## 4. 道路校验（生成器入口 + Kotlin 消费侧同口径）

`settlement.py check` / `SettlementBlueprint.validateRoads` 同一套规则：

1. 路网连通：道路线段相交图为单连通分量，孤立道路报错并点名；
2. 临街：每户入口须能投影到某条道路段内（投影落在段内，不是端点外推）且退线 ≤45m；
3. 入户路：入口到最近道路投影点的线段不穿他人建筑占地盒；
4. 建筑不压路：占地盒按道路半宽膨胀后不得与任一道路段相交；
5. 道路 id 不重复、每条 ≥2 点、宽度 >0。

生成器入口：`settlement.py generate()` 产出前自检，不过抛错不产出；
`SettlementGen.generate()` / `SettlementGen.L1.generate()` 把道路违规写入
`violations`（归一化示意深度关建筑压路项、L1 支巷未建模关入户路项，调用处写明）。
VillageMesh 图纸入口全量校验，带病图纸抛错，禁止把生成器缺陷画进世界。

## 5. 生成器容量

settlement.py 沿街游标封顶 |x|≤86m，满位溢出第二排（北后排/南后排+后巷路网）；
设计容量 30 户（batch 8/15/30 × 4 地形 × 3 种子 = 36 样本），超容量大声抛错
「排布溢出」，禁止再排到街外（旧版 15 户 4 户、30 户 22 户未临街的缺陷已修）。

## 6. Kotlin 入口

```kotlin
val plan = SettlementPlanLoader.load(json)          // 解析+全量校验
val parts = VillageMesh.buildVillageParts(plan, winter)
val fromL1 = SettlementPlanAdapter.fromL1(SettlementGen.L1.generate(seed))
val json2 = SettlementPlanAdapter.toJson(plan)      // 与 settlement.py 同字段回写
```

`SettlementPlanV1` 是 `SettlementBlueprint.Blueprint` 的类型别名（同一数据结构，
不另起一套）。图纸跨度超出 VillageMesh 150×126m 归一化世界时
`SettlementBlueprint.alignmentReport` 如实报告，几何仍按真实米制落位。
