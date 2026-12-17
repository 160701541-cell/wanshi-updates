#!/usr/bin/env python3
"""先检测再修复: 村落闭环/模拟器gradlew/DrawCall预算 (2026-12-17)。
FAIL=问题复现, PASS=已修。退出码0全过,1有复现。"""
import pathlib, sys
ROOT = pathlib.Path(__file__).resolve().parents[2]
def read(rel):
    p = ROOT / rel
    return p.read_text() if p.exists() else ""
main = read("app/src/main/java/com/wanshi/game/MainActivity.kt")
loop = read("app/src/main/java/com/wanshi/game/ui/VillageLoop.kt")
scene = read("app/src/main/java/com/wanshi/game/ui/Village3DScene.kt")
gradlew = ROOT / "gradlew"
checks = []
def check(name, ok, ev): checks.append((name, ok, ev))

# 村落闭环
check("闭环-选中目标存档恢复",
      "mutableStateOf(loopSnapshot?.selectedTarget)" in main,
      "selectedTargetName由loopSnapshot初始化" if "loopSnapshot?.selectedTarget" in main else "只保存不恢复,重进选中丢失")
check("闭环-镜头方位360存档",
      "CAM_YAW_LIMIT" not in loop.split("fun decode")[1] if "fun decode" in loop else False,
      "decode方位回绕不钳制" if "CAM_YAW_LIMIT" not in loop else "decode仍钳制±75,环绕后重进跳变")
check("闭环-点选不绕过互动距离",
      'runAction("询问" + named.name' not in main.split("onCrowdTap = { agent ->")[1].split("playerAgent =")[0]
      if "onCrowdTap = { agent ->" in main else False,
      "点选只选中,互动键查距离" if "点选只选中" in main else "点命名NPC隔街直接对话绕过4m门控")
check("闭环-目标气血不重置刷",
      "targetHpByName" in main,
      "气血按目标保存" if "targetHpByName" in main else "每次点选targetHp=90可反复刷倒地")
check("闭环-倒地后不可再攻击刷",
      "targetHp <= 0" in main,
      "倒地目标攻击拦截" if "targetHp <= 0" in main else "倒地后仍可攻击刷日志")

# 模拟器验收 gradlew
check("模拟器-gradlew存在可执行",
      gradlew.exists() and "exec gradle" in gradlew.read_text(),
      "gradlew委托系统gradle(setup-gradle提供)" if gradlew.exists() else "仓库无gradlew,模拟器workflow chmod必挂")

# DrawCall: base1+建筑16+玩家1+NPC渲染上限<=50
check("DrawCall-NPC渲染上限",
      "MAX_RENDERED_NPCS" in scene and "sortedBy" in scene,
      "只渲染最近NPC+选中/命名优先,远处仍模拟" if "MAX_RENDERED_NPCS" in scene else "42+人群全渲染+阴影遍估算202超预算50")
import re
m = re.search(r"MAX_RENDERED_NPCS = (\d+)", scene)
check("DrawCall-预算<=50",
      bool(m) and 1 + 16 + 1 + int(m.group(1)) <= 50,
      f"1+16+1+{m.group(1)}={18+int(m.group(1))}" if m else "无上限常量")

fails = 0
for name, ok, ev in checks:
    print(("PASS " if ok else "FAIL-复现 ") + name + " | " + ev)
    fails += 0 if ok else 1
print(f"== {len(checks)-fails}/{len(checks)} PASS, {fails} 项复现 ==")
sys.exit(1 if fails else 0)
