# 灵气入体 VFX v5.2：丹田凝丹·气旋核心

日期：2026-12-19 ｜ 制作：豆包 ｜ 线上：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （release `7720930786510621625`）

## 改动（本轮一个主题：双掌之间的内丹气旋）
把原来双掌处的一团糊光，换成一枚会转的「气旋珠」：
1. **丹体轮廓**：`disk = 1 - smoothstep(0.86,1.08, rr2)`，丹体内部先把散光压 34%（`col *= 1 - 0.34·disk`），像半透明墨玉珠 —— 不压这一档时整块手部过曝，旋臂完全读不出来；压太狠（0.60）会变灰泡泡，最终取 0.34。
2. **双旋臂**：对数螺线 `pow(0.5+0.5·cos(2·ang − swirl·ln(rr2+0.11) − spin), 2.6)`，`spin=t·coreSpin` 旋转，`coreSwirl 5.5` 绕出约一圈半；`wob = 0.70+0.30·sin(3·ang + rr2·5 − t·1.3)` 让两臂粗细不匀，避免像画出来的符号。旋臂内暖外冷（`armC = mix(uHot, uTint, smoothstep(0.25,0.95,rr2)·0.55)`），核与晕仍是暖白。
3. **亮核 + 外缘**：`nuc = exp(-rr2²·30)·0.80 + exp(-rr2²·4.5)·0.10`（第一版核给到 0.58×白 0.55，泛光后直接糊回白球，收到 0.46×白 0.38 才既亮又有旋臂）；外缘一圈薄光 `rim`（0.07）+ 内部极淡体积光 `veil`；核周四向细芒只在吸满时显出来。
4. **俯视透视**：`cg = vec2(gu.x, gu.y/0.88)` 纵向压扁 12%，气旋是坐在掌心的一只盘，不是贴脸的圆片。
5. **阶段驱动**：`ck = coreK·(0.22+0.78·uAbs)·(0.72+0.28·breath)·(0.30+0.70·uQi)·(1+0.80·pulseGlowK·pk)` —— 入定只有极淡的影，引气渐显，吸收凝实，周天圆满脉冲时随丹田光一起一亮。尺寸随呼吸 8%、随脉冲 30% 微鼓。
6. 新 uniform `uCore(vec4: K/R/扭转/转速)`，tune 新增 4 键（共 39）：`coreK 1.0 / coreR 0.050 / coreSwirl 5.5 / coreSpin 3.0`。

## 迭代与验证
- 经过 5 版看图迭代：V1 无明显变化（手部过曝）→ V2 加暗核 0.60 变灰泡泡 → V3 改对数螺线 + 暗核 0.34 旋臂读出但纯白 → V4 收核加彩臂 → V5 压扁 0.88 + 调核/臂配比定稿。
- 产物：五灵根手机五联 https://aka.doubaocdn.com/s/9SnVMx4tDG ｜ 桌面五联 https://aka.doubaocdn.com/s/xniWYb9Ylh ｜ 火灵根阶段四联 https://aka.doubaocdn.com/s/aq1TOpCCpk ｜ 五灵根上手特写横条 https://aka.doubaocdn.com/s/fVd8x7ADEi
- 全量重跑 `all --frames 14`：shot 10 张、5 条 14 帧 mp4、publish、report；另重拍 stages(huo)/combos(huo)/seq(huo,jin)/pulse(huo)；无 pageerror、#err 为空（logs_v52.txt / logs_v52_extra.txt）。
- 校验：模板 `b30c572c…e5d8`（66413B）｜config `adcc3c58…e4f6`（5147B，39 tune 键）｜pipeline `565d83bb…285d`（未改）｜dist `c0965309…ee81`（67853B）。
- 备份：`preview/.bak_v51.html`、`config/.bak_v51_roots.json`、`tools/.bak_v51_pipeline.py`。

## 诚实口径 / 待办
- 仍为 WebGL2 样张，未落 Android/Filament，无真机验收。
- 内丹气旋是屏幕空间解析绘制（贴在双掌锚点 cq=(0.5,0.405)），转成 Filament 时同样建议做成朝向相机的小面片 shader（billboard quad）复用同一公式，与光柱一起在同一批接入。
- 未完成：变异灵根（雷/冰/风）、护体/外放/命中支线、移动端性能实测、事件驱动脉冲、部署文档 VFX_QI_INFUSION_V4_2026-12-18.md 仍停在 v4.x 口径。
