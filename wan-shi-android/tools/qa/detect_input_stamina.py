#!/usr/bin/env python3
"""先检测再修复: 移动/镜头/技能/体力/狂点刷 复现检测 (2026-12-17真机判定)。
逐项查源码证据, FAIL=问题复现, PASS=已修。退出码0全过,1有复现。"""
import pathlib, re, sys
ROOT = pathlib.Path(__file__).resolve().parents[2]
def read(rel): return (ROOT/rel).read_text()
main = read("app/src/main/java/com/wanshi/game/MainActivity.kt")
controls = read("app/src/main/java/com/wanshi/game/ui/Controls.kt")
scene = read("app/src/main/java/com/wanshi/game/ui/Village3DScene.kt")
mesh = read("app/src/main/java/com/wanshi/game/render3d/VillageMesh.kt")
ctrl = read("app/src/main/java/com/wanshi/game/render3d/VillageFilamentController.kt")
settings = read("app/src/main/java/com/wanshi/game/settings/GameSettings.kt")
checks = []
def check(name, ok, evidence): checks.append((name, ok, evidence))

# 1 移动: 摇杆区不能挂触摸屏障(同节点先消费拖拽)
joy = main[main.index('contentDescription = "摇杆"'):main.index('contentDescription = "摇杆"')+600]
check("移动-摇杆屏障吞拖拽", ".consumeHudTouches()" not in joy.split("pointerInput")[0],
      "摇杆Box在pointerInput前挂consumeHudTouches" if ".consumeHudTouches()" in joy.split("pointerInput")[0] else "摇杆无屏障,拖拽自身consume")
# 2 移动方向相机相对
check("移动-相机相对方向", "worldMoveDir(joyDx, joyDy, camAzimuth)" in main,
      "worldMoveDir带camAzimuth" if "worldMoveDir(joyDx, joyDy, camAzimuth)" in main else "等距逆变换与镜头无关")
# 3 镜头左右/环绕死角
check("镜头-360环绕无±75死角", "coerceIn(-CAM_YAW_LIMIT" not in controls and "% 360f" in controls,
      "cameraYaw回绕" if "% 360f" in controls else "cameraYaw钳制±75")
# 4 镜头上下俯仰
m = re.search(r"CAM_PITCH_MIN = ([\d.]+)f.*?CAM_PITCH_MAX = ([\d.]+)f", controls, re.S)
check("镜头-俯仰范围", bool(m) and float(m.group(1))<=0.05 and float(m.group(2))>=1.0,
      f"pitch {m.group(1)}..{m.group(2)}" if m else "未找到")
# 5 镜头拖动区
check("镜头-全屏拖(除摇杆区)", "inJoystick" in scene and "size.width * 0.35f" not in scene,
      "除摇杆区全屏拖" if "inJoystick" in scene else "仅右65%拖")
# 6 地面黑: 基础层不投阴影
check("地面-基础层不投阴影", "loadAsset(parts.base, castShadow = false)" in ctrl,
      "base castShadow=false" if "castShadow = false" in ctrl else "大地/远山投影压黑地面")
# 7 远山锥体
check("远山-山脊非锥体", "m.ridge(" in mesh and "m.cone(mx" not in mesh,
      "ridge山脊" if "m.ridge(" in mesh else "cone锥体一排")
# 8 测试分区框默认关
check("测试框-默认隐藏", "val showTouchZones: Boolean = false" in settings,
      "showTouchZones默认false" if "showTouchZones: Boolean = false" in settings else "分区框默认开挡画面")
# 9 技能固定布局+按下反馈+不与竖排重叠
check("技能-固定布局按下反馈", "SkillButton(" in main and "collectIsPressedAsState" in main,
      "SkillButton固定偏移+按下态" if "SkillButton(" in main else "散装Box无按下反馈")
check("技能-右竖排不压技能弧", "右上横排小条" in main,
      "横排顶部" if "右上横排小条" in main else "竖排292dp压技能弧")
# 10 体力恢复入口
check("体力-休息键入口", '"休息恢复体力"' in main, "右下休息键" if '"休息恢复体力"' in main else "只提示先休息没入口")
check("体力-站立缓慢恢复", "idleRegenAccum" in main, "每8秒+1" if "idleRegenAccum" in main else "站着不恢复软锁")
# 11 狂点刷: 互动/修炼/休息必须有冷却门控, 不能连点刷
interact = main[main.index('SkillButton("互动"'):main.index('SkillButton("修炼"')]
check("狂点刷-互动冷却", "cooldownReady(lastInteractMs" in interact,
      "互动查冷却" if "cooldownReady" in interact else "互动连点每下都runAction刷对话/体力")
cult = main[main.index('SkillButton("修炼"'):main.index('SkillButton("跃"')]
check("狂点刷-修炼冷却", "lastActionMs" in cult or "cooldownReady" in cult,
      "修炼查冷却" if ("lastActionMs" in cult or "cooldownReady" in cult) else "修炼连点刷修为")
rest = main[main.index('SkillButton("休息"'):main.index('SkillButton("休息"')+700]
check("狂点刷-休息冷却", "lastActionMs" in rest or "cooldownReady" in rest,
      "休息查冷却" if ("lastActionMs" in rest or "cooldownReady" in rest) else "休息连点刷体力/时间")
atk = main[main.index('SkillButton("攻击"'):main.index('SkillButton("互动"')]
check("狂点刷-攻击冷却", "atkAction.enabled" in atk, "攻击enabled含冷却" if "atkAction.enabled" in atk else "攻击无冷却")

fails = 0
for name, ok, ev in checks:
    print(("PASS " if ok else "FAIL-复现 ") + name + " | " + ev)
    fails += 0 if ok else 1
print(f"== {len(checks)-fails}/{len(checks)} PASS, {fails} 项复现 ==")
sys.exit(1 if fails else 0)
