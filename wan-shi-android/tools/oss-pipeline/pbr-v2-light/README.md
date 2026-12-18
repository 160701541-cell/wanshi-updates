# 任务B 光影阴影水面（隔离施工，未推送）
- src/LightingPipeline.kt 管线生成器+批量校验（纯Kotlin）
- src/GeneratePresets.kt 生成器入口 -> generated/ 预设表CSV/JSON/校验报告
- test/LightingPipelineTest.kt 门禁测试（含爆白负例）
- integration/APPLY.md 接入说明+水面示意；VillageFilamentController.patch/.patched.kt
- tools/render_evidence.py Blender近似渲染（读管线JSON）
- upstream/ 仓库dc03e0c读回的只读副本
复跑: kotlinc src/LightingPipeline.kt src/GeneratePresets.kt -include-runtime -d generated/lighting-pipeline.jar && java -jar generated/lighting-pipeline.jar generated
