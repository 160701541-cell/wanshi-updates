# 灵气入体 VFX v5.3：护体灵光支线（`?mode=aura`）

日期：2026-12-19 ｜ 制作：豆包 ｜ 线上：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （release `7720945806208257327` finished）

## 改动（本轮只做一个主题：护体灵光 / 灵气外放）
1. **入口**：页面右上角「引气入体 / 护体灵光」切换，或 `?mode=aura`。默认引气入体支线与 v5.2 逐像素回比：只有右上角新增按钮那块区域变化（差异 bbox 正好是按钮），着色器输出不变。
2. **阶段时间线**（不传 abs 时 18s 自动循环）：凝神 → 灵光起 → 护体 → 灵气外放。复用 tune 的 tDing / tYinQi / tXiShou0 / tXiShou1 / tYuan / pulseDur。
3. **贴体灵焰**：轮廓外 8 向 × 2 圈（cq 半径 0.0105 / 0.031）采样人物 alpha 得 haloN / haloF（减 mask），再叠两张流向纹理（纵向拉伸）用高对比 smoothstep 断成向上升腾的舔焰，rise 越往上越旺。→ 初版半径 0.016/0.046 且无高对比断口，看起来像一圈厚橙边“贴纸”；改细半径 + 火舌断口 + 亮边 0.40→0.27 后读成火舌包体。
4. **轮廓亮边 + 衣面浮光**：`edge × uAura.x × 0.27`（整圈包裹、朝上更亮）；衣面浮光 = `mask × 衣纹亮度 × 流纹`，像隔衣透出的护体灵光。
5. **绕体灵环 ×2**：椭圆环（0.270×0.070 与 0.320×0.088 ×chH），环面绕轴微摆，断弧 smoothstep + 5 颗沿环奔跑的光珠，两环反向；前弧（q.y<0）压住衣袍，后弧在 mask 内 ×0.03 被身体遮挡、体外 0.26–1.0 → 真三维包裹，不是正圆光环贴纸。
6. **灵气外放**：复用 uPulse 脉冲窗（tYuan=0.80），新增 22 瓣放射光丝 + 贴地气浪扁环（y×0.30）；aura 模式关掉引气专属的 uBeam / uCore 免串味；地面 AI 符环 ×(1 + 0.85·uAura.x)。
7. **配置**：新 uniform `uAura(vec4)`＝x 包体强度（auraBase×auraRimK，启用即 >0）/ y 贴身灵焰 / z 绕体灵环 / w 灵气外放；auraBase 在 JS 里算：阶段 sstep(pu,tDing,tYinQi) × 呼吸 × 品阶纯度(0.45+0.55·purity) × 灵气浓度(0.5+0.5·QI)，定帧 `?abs=1` 时阶段取 1。tune 新增 5 键（共 44）：`auraK 1.0 / auraRimK 1.0 / auraRingK 1.0 / auraBurstK 1.0 / auraRibK 0.5`（aura 模式 8 根气丝减半让位给灵环）。
8. **流水线**：新增 `aura`（五灵根定帧 + `sheet_aura_{view}.png`）、`auraseq`（`aura_seq_*` 四联 + sheet）、`aurapulse`（`aura_pulse_*` 外放四联 + sheet）、`auravideo`；`shot / seq / pulse / video / sweep` 均支持 `--mode aura`。顺手修了 sweep 把 mode 错传给 ts 的位置参数 bug；注意 `sweep` 走 AUTO 时间线（不带 abs=1），评估满档请用 `aura` 定帧。

## 产物 / 校验
- 五灵根手机五联 https://aka.doubaocdn.com/s/BOUUWtzcrJ ｜ 桌面五联 https://aka.doubaocdn.com/s/wJUq2rxhE0 ｜ 火·护体定帧（桌面）https://aka.doubaocdn.com/s/7KaEt0PBzl
- 火灵根阶段四联（手机：凝神→灵光起→护体→灵气外放）https://aka.doubaocdn.com/s/MiLuuTgI0l ｜ 灵气外放四联（手机：pl 10/28/50/78%）https://aka.doubaocdn.com/s/UWUT9si8id
- `all --frames 14`：build→shot 10 张→5 条 14 帧 mp4→publish→report；另跑 `aura`（10 张）、`auraseq --roots huo`、`aurapulse --roots huo --view both`；日志 logs_v53.txt / logs_v53_extra.txt 无 pageerror / FAIL / Traceback，#err 为空。
- 哈希：模板 73173B `6f1f3da665fc8258ee613408c629aa7a80a07edb0c9de8bd0d88253295b26370`｜config 5253B `7e38e22786de727921ed940fa605a14e1237bdb09b5d92f0b6d9c16898af83f8`（44 tune 键）｜pipeline 22277B `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`｜dist 74698B `a12db8e82253f04ca9d1e0f13a36ac42b8ab52c9b768d455e11947abf162d6d9`。
- 备份：`preview/.bak_v52.html`、`config/.bak_v52_roots.json`、`tools/.bak_v52_pipeline.py`。

## 诚实口径 / 待办
- 仍为 WebGL2 样张，未落 Android/Filament，无真机验收；贴体灵焰依赖当前立绘 alpha 轮廓（换立绘需重核半径）；绕体灵环是屏幕空间解析椭圆 + 前后弧遮挡，接 Filament 时建议变成 3D 环 mesh 或相机朝向条带；外放仍是镜头时间驱动（接引擎后改由“外放事件”驱动同一条 uPulse 曲线）。
- 未做：变异灵根（雷/冰/风）、命中破坏支线、移动端性能实测、部署文档已另起 VFX_QI_INFUSION_V5_2026-12-19.md（v4.3 旧文档保留原文）。
