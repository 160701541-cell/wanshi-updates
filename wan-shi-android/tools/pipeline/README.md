# 工业化资产管线

一条命令全流程，不再手搓单个、原地踏步：

```bash
python3 tools/pipeline/run_all.py            # 全流程
python3 tools/pipeline/run_all.py --skip-build --quick   # 并行构建忙时
```

九阶段：1 开源资产拉取核验（CC0 清单见 docs/OPEN_SOURCE_STACK.md）→
2 统一化（美术圣经 docs/ART_BIBLE.md：色板/材质/面数，gltfpack）→
3 村落生成 v4（常识审计断言/贫富分层/宅院进深/收入账本/大世界背景）→
4 Blender 细节渲染 → 5 GLB 压缩 → 6 进 APK 资产（assets/models）→
7 串行构建测试（等其他 Gradle 线结束防 OOM，全量 test+debug+release）→
8 截图验收（村落预览+QA 8 图门禁）→ 9 热更新清单（验收后发布 wanshi-updates）。

每阶段计时落盘，报告在 ~/workspace/your_files/pipeline-out/<时间戳>/report.md，
失败阶段如实标记不冒充全绿。管线锁防并发。

## 自动识别补色 + 参数化建模（2026-12-18）
- `palette.json` 语义色板（33 语义色）+ 必备部件表 + 比例区间 + 门禁阈值，唯一颜色来源。
- `autocolor.py scan <VillageMesh.kt>` 扫散落内联色，未登记野色报警并给最近语义色；`assign <语义>` 缺色 exit 1。
- `generators.py` 房屋/摊位/树/人物按尺寸参数生成部件表，部件自动语义补色，比例（门高/层高/坡度/身高）自动校验；`preview out.png` 一键出图验收。
- `gate.py` CI 门禁：颜色数≥20、部件完整、比例达标、野色=0，任一不达标 exit 1。CI workflow 加一步 `python3 wan-shi-android/tools/pipeline/gate.py`。
