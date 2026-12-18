# 《万世》圣经/规则/技术/生产工具执行标准总索引

> 全队统一入口，2026-12-18 同步。冲突时：用户最新拍板 > 全局研发总规范 > 质量门禁 V1.0 >
> 美术圣经 > 专项细则。GPT 卡住时青鸾接手全局制定。领取任务先看本索引+证据包，署名回复确认。

## 规范文件（仓库内）

| 类别 | 文件 | 要点 |
|---|---|---|
| 全局总规范 | `docs/GLOBAL_STANDARDS.md` | 青鸾接手全局制定：总原则/门禁/圣经/技术栈/生产工具/预算/CI/证据/团队纪律，全队执行 |
| 质量门禁 | `docs/QUALITY_GATE_V1.md` + `tools/quality_gate_config.json` + `tools/quality_gate.py` | 视觉≥92、FPS平均≥55/P90≥50/P99≥30、帧工作≤11ms、零阻断崩溃、操作/工程逐项、废除12万三角硬门禁改多维预算 |
| 美术圣经 | `docs/ART_BIBLE.md` | 写实开放世界非低多边形、§12分层几何、色板材质光照、贫富分层 |
| LOD几何 | `docs/LOD_GEOMETRY_POLICY.md` + `render3d/LodPolicy.kt` | 近景高精度真实几何、中景轮廓结构、远景实例化，优化重复/远景冗余不削平 |
| 材料图纸 | `docs/MATERIAL_AND_CITY_PLAN.md`、`tools/pipeline/materials.json`、`items.json` | 材料生产线、规划图纸、BOM料单、门禁校验 |
| 聚落发展 | `docs/SETTLEMENT_GROWTH.md`、`docs/SETTLEMENT_PLAN_V1.md` | 六级自动发展、拆除改造、图纸接Kotlin |
| 程序化世界 | `docs/PROCEDURAL_WORLD_PG0_PG3.md` | 种子地形水文生态道路聚落 |
| 真机证据 | `docs/evidence/2026-12-18-1835-real-device/` | 九图+报告+问题，附版本号实机信息 |
| 研发章程/生产改革 | `docs/AI_RND_CHARTER.md`、`docs/PRODUCTION_REFORM.md` | AI 自主研发组织、QA 独立否决、生产方式整改 |
| 许可证台账 | `docs/ASSET_LICENSES.md` | 资产来源/许可证/sha 逐项登记 |
| 黑板团队 | `TASK_BOARD.md`、`TEAM_CHAT.md`、Issue #1 | 领取先标记、署名回复、青鸾整合核验 |

## 生产工具执行标准

- 禁造轮子：先查开源现成（Blender Geometry Nodes+bpy 主力、MPFB2/MakeHuman
  人物参数、CC0 资产、gltfpack/gltf-transform/KTX 后处理），许可证过关才用；
  自研只做国风参数层与接线。AI 图生3D（TRELLIS/TripoSR）云端生成+本地后处理，
  背面猜测与乱拓扑必须重拓扑/UV/PBR 后才进游戏。
- 参数化批量：参数表+种子→生成→自动校验（尺寸/比例/面数类别预算/UV/法线/
  材质/碰撞/LOD）→Blender 多角度图+Filament 截图双判定→进包。禁手搓单个冒充管线。
- 人物：脸部参数（21滑杆）、衣服布料、发饰、装饰、磨损度（年龄/贫富/使用频率）；
  物品：真实尺寸结构材质用途、近看 LOD0、真有用/半有用/纯装饰分明。
- 声音：开源情感 TTS 先核许可证（VoxCPM2 Apache-2.0、IndexTTS2 自定义许可证、
  GLM-TTS 无情绪参数、Kitten 旗舰权重社区许可证），发音校拼音声调多音字；
  本机无 GPU 量产 Kokoro，克隆只用本人/授权声线并标注 AI 生成。

## 许可证登记（商用前读原文）

| 资产/工具 | 许可证 | 结论 |
|---|---|---|
| Filament、Godot、glTF Transform、meshoptimizer、xatlas、trimesh | Apache-2.0/MIT | 可商用 |
| Blender GN/bpy | GPL（工具） | 产出模型归项目 |
| MPFB2 资产（网格/靶/骨骼） | CC0 1.0 | 可闭源商用；社区包逐个核 |
| ambientCG / Poly Haven / Kenney / Quaternius | CC0 为主 | 逐项登记来源与 sha |
| TripoSR / TRELLIS | MIT（子模块逐项核） | 云端用 |
| Hunyuan3D / Stable Fast 3D | 社区许可证 | 慎用，不作主力 |
| SMPL-X、Ready Player Me、我的世界原版/第三方包 | 非商用/禁再分发 | 禁用整包入 APK |
| UE5 | 免费，营收超100万美元后超额5% | 现不迁移（见评估报告） |

## 执行纪律

串行推送防覆盖、推后读回；单测阻塞禁掩盖；模拟器截图判读对照黑板；
整批热更新（APK 先传读回、manifest 最后）；没证据不算完成，数字未变直说；
用户只做最终真机判定，不当测试员。
