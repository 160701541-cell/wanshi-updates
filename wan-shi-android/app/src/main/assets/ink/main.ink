// 《万世》ink 主入口（预写库首批）
// 分片 INCLUDE：世界圣经/场景/事件/对话。编译：inklecate main.ink -> main.ink.json
// 全量 8,471 条/约332万字编译产物估算 10-20MB JSON，须按州/系统分片加载、
// 不整包进内存（ink-eval 待实测）；首批种子单分片编译即可。转换与热更新
// 说明见 README-CONVERT.md。桥接层见 text/InkBridge.kt。
# title:万世 # version:seed1

INCLUDE world_bible.ink
INCLUDE scenes.ink
INCLUDE events.ink
INCLUDE dialogue.ink

-> scene_market_morning
