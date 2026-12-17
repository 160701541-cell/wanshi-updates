#!/usr/bin/env python3
"""检测: 签名冲突 + NPC漂移/玩家木头人 (2026-12-17真机判定)。
先检测再修复: 旧版应FAIL, 修复后PASS。
用法: python3 detect_signing_gait.py [工程根]"""
import pathlib, re, sys
root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else ".")
src = root / "app/src/main/java/com/wanshi/game"
def read(p): return p.read_text(encoding="utf-8") if p.exists() else ""
gradle = read(root / "app/build.gradle.kts")
mesh = read(src / "render3d/VillageMesh.kt")
ctrl = read(src / "render3d/VillageFilamentController.kt")
scene = read(src / "ui/Village3DScene.kt")
checks = [
    ("固定debug签名keystore(非CI随机)", "wanshi-fixed-debug" in gradle and "signingConfigs" in gradle),
    ("人物分部件(躯干/双臂/双腿)", "buildPersonParts" in mesh),
    ("步态摆臂摆腿(非仅bob)", "legSwing" in ctrl and "armSwing" in ctrl),
    ("真朝向heading(非左右两档)", "headingRad" in ctrl and "1.5708f else" not in ctrl),
    ("NPC速度方向喂入", "atan2(vx, vz)" in scene),
    ("NPC上限按档(低端守预算/旗舰放开)", "npcCap" in scene),
]
bad = 0
for name, ok in checks:
    print(("PASS" if ok else "FAIL"), name)
    bad += 0 if ok else 1
print(f"{len(checks)-bad}/{len(checks)} PASS")
sys.exit(1 if bad else 0)
