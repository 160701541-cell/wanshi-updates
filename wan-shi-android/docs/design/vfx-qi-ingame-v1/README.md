# vfx-qi-ingame-v1 — 引气入体游戏内实时特效 V1（2026-12-21）

**结论**：本轮不再做 WebGL 样张，直接把「引气入体」做成《万世》Android 主画面的游戏内实时叠加层——玩家点「行止 → 修炼」打坐，主画面 `Village3DScene` 里立刻出现灵气丝/丹田光/符环/周天脉冲/八灵根粒子。基线 `944b541`，本地 Gradle 编译 + Robolectric NATIVE 真界面截屏验收通过（纯逻辑 8/8、真界面 3/3），真机/Filament 路径未验收（见诚实边界）。

## 1. 归档内容（payload_00..04.txt = tar.xz base64 分片）

```bash
# 在 wanshi-updates 仓库根目录执行
for i in 00 01 02 03 04; do
  curl -sfL "https://raw.githubusercontent.com/160701541-cell/wanshi-updates/main/wan-shi-android/docs/design/vfx-qi-ingame-v1/payload_$i.txt"
done | tr -d '\n' | base64 -d > /tmp/qi-ingame-v1.tar.xz
sha256sum /tmp/qi-ingame-v1.tar.xz
# 期望：2d569140e5132b7e112738f01b2fb2296df2bcaba908fb2420f782d10c6c048c
tar -xJf /tmp/qi-ingame-v1.tar.xz -C .
git apply wan-shi-android/docs/design/vfx-qi-ingame-v1/Village3DScene.patch
```

恢复出来的文件（已回读 GitHub 分片核对 SHA-256 一致）：

| 文件 | SHA-256 |
|---|---|
| `wan-shi-android/app/src/main/java/com/wanshi/game/ui/QiInfusionVfx.kt`（新增 ~42KB） | `091f1c4d76ae7ecd3f31d02396b03a2c3b3d159877e90a50f3a0d804d9a93def` |
| `wan-shi-android/app/src/main/java/com/wanshi/game/ui/Village3DScene.kt`（补丁 +31/−6 行） | 应用后 `6455eee785988e4aafe9bec705f80527a2246ef0030b40a16454c4d8daa36f99` |
| `wan-shi-android/app/src/test/java/com/wanshi/game/QiInfusionVfxTest.kt` | `c00227d236f63a2bed5a8642715ed10af6df599523ac260ef6cf165ca7da60cc` |
| `wan-shi-android/app/src/test/java/com/wanshi/game/QiInfusionIngameQaTest.kt` | `e34901d84f9b98459e8e7a8b66165ac7f10c1f8f567fc0cd44cea5b2099b900f` |
| `wan-shi-android/docs/design/vfx-qi-ingame-v1/DESIGN.md` | 完整设计/证据/边界说明 |

## 2. 改动摘要

- 新增 `QiInfusionVfx.kt`：Compose `Canvas` + `BlendMode.Plus` 实时层。`QiAnchorMath` 双投影（Filament `RIG`：`VillageMesh`+`ThirdPersonCamera.rig`+`Occlusion.project`；Iso 回退 `ISO`：与 `IsoScene.Iso.p/oy/s` 同式）。`QiTiming` 4.6s 吸→驻→舒 + 驻舒瞬间周天脉冲。`QiStyles` 32 属性+未知 33 项映射到 9 种形态（金针芒/木流萤/水垂珠/火舌余烬/土砂旋尘/雷折屑/冰六角晶/风弧丝/混沌光点），速度/高度/丝密度按灵根独立。绘制：地层符环、背光灵轮、天地双漏斗灵气丝（4 地气+4 天气+2~7 细丝，三段加色+深度前后透视+沿丝亮珠）、丹田隔衣透光（白核+色晕+十字镜头光）、周天脉冲（丹田环+足下环+淡竖光柱）。
- 修改 `Village3DScene.kt`：`playerElement` 上移；`if (isCultivatingAction(playerAction))` 时在 Iso 回退层与 Filament 层分别挂 `QiInfusionOverlay(mode=ISO/RIG)`；仅 `GaitPose.ACTION_CULTIVATE(2)` 生效，其余玩法零改动。
- QA 定帧钩子 `QiInfusionQa.timeSec / elementOverride` 默认 null 不影响正常玩法。

## 3. 验证（本地实测，非真机）

- `QiInfusionVfxTest` 8/8；`QiInfusionIngameQaTest` 3/3（`GraphicsMode.NATIVE`，sdk 35）：
  - 横屏 915×412dp@xhdpi（1830×824px）：真实 `MainActivity` → 点「行止」→ 点「修炼」→ 基线 vs 1.55/2.50/2.96/3.70s 特效像素差异 8699/10975/11877/12273 px（阈值 1500），吸/驻/脉冲/舒两两不同，顶部角色面板仍在。
  - 竖屏 390×844dp@xxhdpi（1170×2532px）：生效，基线 vs 1.55s 差异 9452 px。
  - 八灵根逐一切换截图差异均显著。
- 截图证据在本机 `/home/user/Doubao/chats/38461040340974082/vfx-qi-v1/ingame-evidence/`（含 `land_*.png` `port_*.png` `root_0_金.png`…`root_7_风.png`、特写拼图 `ingame_v1_landscape_phases_crop.jpg` `ingame_v1_eight_roots_crop.jpg`）。

## 4. 诚实边界（未完成/未验证）

1. 未上真机/模拟器（本机无 KVM）；真机 Filament 3D 路径用 `mode=RIG` 实现并编译通过，但未实机截屏确认；所有截图来自 Iso 回退 + 真实 HUD。
2. 旧 `VfxSequence` 的 `QI_ABSORB` 引气公告板未改动，真机 Filament 下是否与新叠层同场打架未确认。
3. 仅接玩家打坐修炼入口；护体随行/灵气外放/NPC/攻击命中/双修未接。
4. 横屏人物约 110px 高，八灵根形态几何在小尺度下可读性一般（当前靠配色+轮廓），下一轮单变量调大粒子/漏斗并前后对比。
5. v6.8 试验版仅在本地 `vfx-qi-v1/preview/qi-v4.html`，未发布；线上样张仍是 v6.7（`app_17m7ed11fbx`）。
6. 仓库快照既有单测编译红 `ProfessionsTest.kt:234` 引用不存在的 `SaveGame`，本归档不含它，也未顺手改它。
