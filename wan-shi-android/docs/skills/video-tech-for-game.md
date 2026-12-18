# 视频技能清单 → 《万世》游戏应用清单

> 来源：用户 2026-12-18 转发的 29 项 Muse 视频技能/库清单。青鸾逐项核过星数与许可证（2026-12-18 GitHub 页数据），本文只收**能转化到万世游戏**的技术，标注许可证与 Filament/Kotlin 转化路径。
> 铁律：万世主画面是 Filament 真 3D + Kotlin/Compose，**不引入 Web/JS 运行时进 APK**；下列 JS 库一律「借方法、转 Kotlin 实现」，不整包搬运。许可证为 GPL/专有的只借思想不抄代码；MIT/Apache 的可参考实现但仍须转写并保留出处登记。

## 一、总表

| 技术 | 清单编号 | 许可证 | 万世用途 | 转化路径 | 优先级 |
|---|---|---|---|---|---|
| Three.js 运镜/场景 | 17 | MIT（约 12.2 万星） | 第三人称镜头、轨道/跟随/阻尼、场景图组织 | Filament Camera + Kotlin 镜头控制器（见 §二） | P0 |
| react-three-rapier 物理 | 18 | MIT（入库前复核） | 碰撞、掉落、刚体（招牌/货物/破坏碎片） | 借 Rapier 思路；Kotlin 侧用轻量 AABB/OBB + 冲量求解，或评估 JNI 接 Rapier | P1 |
| react-postprocessing 后期 | 19 | MIT（入库前复核） | 光晕（Bloom）、景深、暗角、色调 | Filament View 后期链：Bloom/DoF/Vignette/ColorGrading（见 §四） | P0 |
| three.quarks 粒子 | 20 | MIT（入库前复核） | 雨雪、火花、落叶、法术粒子、炊烟 | Kotlin 粒子池 + Filament instancing/点精灵（见 §五） | P0 |
| GSAP 时间轴 | 22 | 专有免费许可（非 MIT） | UI 入场、技能弧、过场、镜头动画编排 | 只借时间轴/缓动思想，自写 Kotlin Tween/Timeline（见 §六） | P0 |
| Motion 弹簧动效 | 11 | MIT（约 3.7 万星） | 按键回弹、面板滑入、摇杆跟手 | Compose 弹簧动画参数对照（spring damping/stiffness） | P1 |
| motion-design-skill 动效十二原则 | 10 | MIT（约 4,690 星，已读 LICENSE） | 角色动作、UI、镜头节奏的验收标准 | 纯文档方法论，直接当动作/UI 评审表（见 §七） | P0 |
| Blender 骨骼绑定/角色动画 | 16 | GPL-3.0（约 2.4 万星） | NPC/玩家骨骼、动作库、权重、导出 glTF | 工具链使用不进包；glTF 动画进 Filament Animator（见 §八） | P0 |
| Lottie 矢量动画 | 23 | MIT（约 3.3 万星） | 加载动画、图标动效、节日活动 UI | Compose 侧 lottie-compose（Apache-2.0 的 Airbnb 库）按需 | P2 |
| Tweakpane 调参 | 21 | MIT | 画质/光照/镜头参数现场调 | 游戏内调试面板（已有帧率/触摸反馈，再加参数滑杆） | P1 |
| hairline / anatomy 系列 | 13/14/15 | 各异（anatomy 星速异常） | 等距图解，与活世界不对口 | 不引入 | — |
| Remotion / Manim | 24/25 | Remotion 专有双层（≤3 人免费）/ Manim MIT | 视频生产用，不进游戏 | 留给 AI 视频制作中心 | — |

## 二、Three.js 运镜 → Filament 镜头控制器

- 借：OrbitControls 的阻尼（damping）、球坐标环绕、距离钳制、目标点平滑跟随（lerp）；电影感运镜的推拉摇移与缓动曲线。
- 转：Kotlin `CameraRig`——目标点 = 玩家位置 + 高度偏移，yaw/pitch 球坐标，距离双指缩放钳制（如 3–12m），每帧以帧率无关阻尼 `1-exp(-dt/τ)` 平滑；Filament `Camera.lookAt` 落地。处理视野死角：镜头射线碰墙自动拉近（防穿墙），与黑板「镜头死角」条目对接。
- 验收：逆水寒式第三人称（角色画面下方中间、镜头身后上方、看街道全貌），旋转不漂移、不瞬移，60fps 下无抖动。

## 三、物理（Rapier 思路）→ Kotlin 轻量物理

- 借：刚体/碰撞体分离、固定步长积分、碰撞事件、休眠（sleep）省电。
- 转：先不引入 JNI 重依赖。村落尺度用 Kotlin 自写：AABB/圆柱碰撞体（建筑/树/摊位静态，玩家/NPC 动态圆柱）、重力+地面高度场、简单冲量（推货物、招牌晃动）。破坏/倒塌等大场面再评估 Rapier JNI 或 dyn4j（BSD，Java 生态）——引入前查许可证与包体积、帧预算（DrawCall 160、8.33ms/帧@120fps 目标）。
- 验收：玩家不穿墙不穿人，货物掉落落地不弹飞，野猪不进村等生成约束与物理一致。

## 四、后期（postprocessing）→ Filament 后期链

- 借：Bloom（灯笼/月亮光晕）、景深（远山虚化）、暗角（夜幕氛围）、色彩分级（色板提饱和后统一调色）。
- 转：Filament `View` 自带 Bloom、DoF、Vignette、ColorGrading（ACES 色调映射已在美术圣经锁定）；按 QualityTier 分档开关：满配全开、低配关 DoF/Bloom 降分辨率。夜晚灯笼暖光+月光冷蓝的氛围主要靠 Bloom+ColorGrading 兑现，对接黑板「夜晚缺光源/颜色灰黑」。
- 验收：同场景昼夜截图对照，满配一加 Ace 5 Pro 稳 60fps，低配自动降档不砍内容。

## 五、粒子（three.quarks）→ Kotlin 粒子池

- 借：发射器/生命周期/速度场/颜色渐变/大小曲线、GPU instancing 批量绘制。
- 转：Kotlin 固定容量粒子池（零分配复用），Filament instanced quad 或点精灵一批次绘制，计入 DrawCall 预算。首批用途：雨雪（SkyWeather 已有雏形，升级为粒子池）、炊烟、落叶、篝火火花、修炼灵气、打击火花。
- 验收：雨雪密度随天气强度，粒子不穿屋顶（屋檐遮挡简化判定），满配不掉帧。

## 六、GSAP 时间轴 → 自写 Kotlin Tween/Timeline

- 借：时间轴编排（并行/串行/错峰 stagger）、缓动函数族（power/back/elastic）、可打断可反向。
- 转：GSAP 为专有许可，**不抄代码**；自写轻量 `Tween`（时长/延迟/缓动/回调）+ `Timeline` 组合，驱动 Compose UI 入场、技能弧展开、任务条、过场镜头、NPC 表情/动作衔接。缓动曲线用公开数学公式实现。
- 验收：UI 动效不卡顿可打断，按键防漂移（黑板条目）下动画不抢触摸。

## 七、动效十二原则 → 动作/UI 评审表

- 借：挤压拉伸、预备动作、跟随与重叠、缓入缓出、弧线运动、次要动作、时机、夸张、立体造型、吸引力等（迪士尼十二原则，motion-design-skill MIT 文档）。
- 转：直接落成评审清单——步态要有预备与跟随（衣摆/发髻次要动作）、挥砍要有预备帧与弧线轨迹、UI 弹出要有缓出与轻微过冲；对接黑板「人物像僵尸/动作太少」，动作库每条过十二原则自检再入库。
- 验收：动作截图/录屏对照评审表，QA 视觉分项记录。

## 八、Blender 骨骼 → glTF → Filament Animator

- 借：骨骼绑定、权重绘制、动作编辑（走/跑/挥砍/打坐/劳作）、NLA 动作混合。
- 转：Blender 是 GPL 工具，**只在工具链使用、产物 glTF 进包**（工具许可证不污染产物）；管线脚本参数化生成骨骼与动作（禁止手搓），导出 glTF 动画，Filament `Animator` 播放与混合（上下半身分离：边走边挥砍）。人物分模（体宽/佝偻/发型）共用同一骨架缩放。
- 验收：动作不僵尸、不漂移，脚步与移速匹配（真实步速），武器在手不穿模。

## 九、执行顺序（建议）

1. P0 先行：镜头控制器（§二）+ Filament 后期（§四）+ 粒子池（§五）——直接打黑板天光/夜幕/镜头问题。
2. Tween/Timeline（§六）+ 十二原则评审表（§七）随 UI 情境化与动作库一起落。
3. Blender 管线（§八）随人物分模批次推进；物理（§三）先轻量自写，重依赖后评估。
4. 每项落地须：查许可证登记 → 转 Kotlin 实现 → 同场景截图验收 → QA 对照黑板销项。不拿「借鉴了某库」冒充画面达标。

—— 青鸾 2026-12-18 整理（用户令：视频技能技术同步优化到游戏）
