# 序列帧特效进游戏施工证据 (2026-12-18)

用户判定: 特效静态看不出来, 要放进游戏里面. 本批把四套序列帧
(引气入体/法宝飞剑/雷法/阵法, 16帧4x4图集15fps) 接进 Filament
同场景与人物动作合演, 不再只交静态样本图.

## 接线
- `render3d/VfxSequence.kt` (新增): 图集运行时纯 Kotlin 程序化生成
  RGBA PNG (源码即资产, 与 PbrAtlas 同口径, 不带二进制入仓);
  GLB 单资产 16 帧节点共用一张图集, 自发光 BLEND 材质.
- `VillageFilamentController.syncVfx`: 期望集 = 动作映射
  (打坐修炼=引气入体+玩家脚下阵法, 攻击=飞剑环绕护体, NPC 修士打坐
  同步引气) + `Frame.vfxCues` 显式触发 (雷法/阵法技能系统喂入);
  并发上限 6 守 batches, 每槽 1 draw; 逐帧只切帧节点可见层+根变换
  (公告板朝相机/阵法地面慢转/飞剑环绕), 不逐帧 create/destroy
  native 资产; 图集后台线程预热不堵首帧; stop() 完整销毁特效资产.
- `Village3DScene.playerAction` + `MainActivity` 演出分类映射:
  玩家修炼/战斗/休息/劳作/交谈动作真传进 3D 层 (此前玩家 Actor
  action 恒默认 0, 姿态与特效都无从触发).

## 如实边界
- glTF BLEND+emissive 近似加色辉光, 非真 Additive (需自定义
  filamat 材质); 亮背景下辉光会被压暗, 真机判定为准.
- 雷法/阵法显式触发入口已备 (`vfxCues`), 技能系统尚未喂入 cues;
  当前游戏内可见的是修炼引气+阵法、攻击飞剑、NPC 打坐引气.
- 未升版未进包: 待 CI 单测日志 + 模拟器/真机同场景截图判定
  (修炼/攻击两场景), 未判定不称达标/顶级.
- 本地 harness 真跑: 动作映射/帧号/GLB 16 帧结构 PASS,
  图集生成耗时与体积见 TEAM_CHAT 本批留言.
