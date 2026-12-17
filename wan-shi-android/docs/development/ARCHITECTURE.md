# 《万世》架构总纲

2026-12-16 架构治理第一批。用户批评属实：骨架没规划，API/设置全卡在一个地方，
没有分层、没有扩展接口、没有分类位置。本文是今后所有开发的落位规范，
新代码不按此落位不合入。

## 审计结论（治理前现状）

- 62 个 Kotlin 文件、约 2.15 万行，全部平铺在单一包 `com.wanshi.game`，无子包无分层目录。
- `MainActivity.kt` 1411 行：五屏 UI（人生/世界/人物/背包/纪事）+ 存档读写 +
  NPC API 配置表单全塞一处，API 设置藏在人生页底部，无独立设置系统。
- 设置散落三处：存档 SharedPreferences（wanshi-save-v2）、API 加密存储
  （wanshi-api-secure）、无游戏设置（音量/字号/动画等）概念。
- 系统间靠 WorldEngine 直接调用耦合，无系统注册表、无事件总线，
  新系统接入靠改引擎硬编码，没有固定位置与规范。
- 内容数据（物品/NPC/地点/功法）以代码表散在各系统文件里，无统一数据表层。

## 分层与依赖方向

依赖只能自上而下，禁止反向、禁止跨层直连（表现层不直连数据层细节）。

```
表现层 ui/          Compose 界面，只读状态、发指令，不写游戏规则
  ↓
系统层 systems/     各玩法系统（修炼/战斗/经济/外交/战争…），经注册表接入引擎
  ↓
引擎层 engine/      WorldEngine 调度、时间推进、事件总线、系统注册表
  ↓
数据层 data/        存档编解码、内容数据表（物品/NPC/地点/功法…）、资产守恒
核心层 core/        无依赖的公共契约：事件、注册表、品阶、确定性随机
设置层 settings/    游戏设置/API 配置/存档管理的统一模型与存储分类
接口层 api/         NPC 大模型接口、联机后端接口（只依赖 core 契约）
```

物理落位：新文件按层放子目录（`core/`、`settings/`、`ui/`、`systems/`、
`engine/`、`data/`、`api/`），包名随目录（`com.wanshi.game.core` 等）。
存量文件分批迁移；迁移受推送通道不能删文件所限，采用「新路径建文件 +
旧路径留迁移说明桩」或随功能改动顺带迁移，禁止一次性大爆炸。

## 模块清单（存量归类）

| 层 | 模块 |
|---|---|
| core | Grades（品阶）、SystemRegistry（系统注册表）、GameEventBus（事件总线） |
| data | SaveGame/SaveCodec、ItemCatalog、Regions、LifeBackground、DialogueLibrary |
| engine | WorldEngine、WorldClock、TimeProgression、ActionRules、FactGate |
| systems | Cultivation、Martial、Techniques、Alchemy、Combat、War、Stealth、Investigation、QuestGraph、MainQuest、Echoes、Economy、RegionalMarkets、Civics、Diplomacy、FactionLifecycle、Nations、Territory、Jianghu、Sect、FiveSects、Beasts、SecretRealms、Paths、Seasons、Weather、WorldEnvironment、Travel、LifeCycle、Lifespan、LifeEvents、Succession、FamilyEntity/FamilyInteraction/FamilyLife、Relationship*、NpcMemory、NpcWillingness、DialogueContext/DialogueIntent/DialogueConsequences、Skills |
| api | NpcApi（契约与人格框架）、NpcApiClient（OpenAI 兼容客户端+密钥加密存储） |
| settings | GameSettings（统一设置模型）、NpcApiSettings（API 配置存储，迁入中） |
| ui | MainActivity（入口与导航）、WanshiTheme、WanshiComponents、WanshiMap、ArtAssets/ArtIcons/UiAssets（美术资产）、BuildInfo |

## 扩展规范（新系统接入的固定位置）

1. 新玩法系统：在 `systems/` 建文件，实现纯逻辑（不依赖 Android/Compose），
   在 `SystemRegistry` 注册一条（id/名称/分类/说明），状态字段进 SaveGame
   并补编解码往返测试，指令入口经 ActionRules/WorldEngine 统一分发。
2. 跨系统通知：走 `GameEventBus` 发事件，禁止系统间直接互相调用改状态；
   状态结算仍归引擎统一入口（资产守恒、关系入口、战斗结算）。
3. 新内容（物品/NPC/地点/功法/丹方…）：加到 `data/` 对应数据表，
   不在系统代码里硬编码散落；数据表条目带品阶/分类字段。
4. 新设置项：加到 `settings/GameSettings` 模型并分类（画面/玩法/API/存档），
   设置界面统一渲染，禁止在各页面私设配置表单。
5. 新外部接口（联机/云存档/PK）：放 `api/`，只依赖 core 契约，
   失败必须显式降级提示，禁止假装在线。
6. 新界面：放 `ui/`，一个屏一个文件；MainActivity 只留入口、导航与状态持有。

## 设置系统分类

- 画面：字号、动画开关、深色主题（固定国风，后续可调）
- 玩法：世界时钟速度、偷袭预警提示、战报详略
- API：NPC 大模型接口（地址/模型/密钥，密钥只存本机加密存储）
- 存档：存档槽位、导出/导入、清除存档（危险操作二次确认）

## 治理批次

- 第一批（本批）：架构文档 + core 注册表/事件总线 + settings 统一模型 + 测试。
- 第二批：拆 MainActivity 五屏到 ui/ 独立文件，设置独立页（画面/玩法/API/存档四分类），
  API 表单从人生页迁出。
- 第三批：内容数据表化（物品/NPC/地点/功法抽 data/ 数据表），
  系统注册表与引擎调度对接，存量文件按层迁移。
