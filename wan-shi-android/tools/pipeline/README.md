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
