# Stickman Survival Series Prompt
源：@cliffscalez 帖 2124958786901426297（2026-11-23 发，2026-11-24 菲菲核实）
原帖宣称：一个火柴人生存频道 48.6K 订阅、仅 14 条视频、最高 Short 800 万播放。原帖未给频道名，无法独立核实，按线索口径记。

## 原文提示词（逐字存）
Act as a scriptwriter and animator for a faceless stickman survival Shorts series.

Series premise: [e.g. a zombie apocalypse starts while you're at a supermarket]
Main character: [name + one visual trait, e.g. green cap]
Part: 1

STEP 1: Write a 60-second narration (150 words max):
1. HOOK: second-person and counterintuitive («If X starts while you're at Y, don't do the obvious thing»)
2. The character's first instinct, cut with a dry «Don't.»
3. A practical mini-guide: time limit, priorities, real mechanics, the cost of each decision
4. Concrete numbers (cans, people, minutes)
5. Short one-word rule lines («Nothing.» «Silence.»)
6. One planted mistake that pays off in the next part
7. ENDING: «There was only one problem.» + a concrete threat already present

STEP 2: Write a shot list. A new shot every 2-3 seconds, mixing top-down map, wide shot, close-up, object insert, over-the-shoulder. At least 3 settings.

STEP 3: Build a single HTML file with a 9:16 canvas that plays it:
- stick figures drawn in code with joints, side view
- flat layered backgrounds with fog, dark red/orange sunset palette
- simple camera moves (zoom, pan)
- bold burned-in captions synced to the narration
- a Play button and a timer
- no external libraries

All characters, names and story must be original.

## 菲菲适配要点
- 与爆款 5 拍的区别：5 拍是 20-30s 单梗循环扣；生存系列是 60s 连载悬念，第 6 步埋错、第 7 步用已出现的威胁收尾，逼看 Part 2。
- 与对话短剧的区别：对话短剧单场景防漂移；生存系列故意 ≥3 场景、2-3 秒一切镜，用俯视地图/特写/物件插入换景别，避免单场景闷。
- 落地路线：Step 3 的单文件 HTML Canvas 只作快速预览/分镜预演，成品仍按技能定版走 A 模型引擎分场生成，或 B 代码引擎确定性逐帧渲染；不要把 HTML 预览当成片交付。
- 中文版旁白：150 词英文 ≈ 中文 220-260 字 / 60 秒，沿用本机节奏定版（配音 0 秒起、speed 112、零静默）。
