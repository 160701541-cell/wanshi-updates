#!/usr/bin/env python3
"""检测: 旗舰机吃满配置 (2026-12-17 用户: 一加Ace5Pro原神可玩,要吃满)。
旧版应 FAIL: NPC只渲染5/默认后端/无120帧请求/无自动档位/远距700。
修复后 PASS。用法: python3 detect_quality_tier.py [工程根]"""
import pathlib, sys
root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else ".")
src = root / "app/src/main/java/com/wanshi/game"
def read(p): return p.read_text(encoding="utf-8") if p.exists() else ""
qt = read(src / "render3d/QualityTier.kt")
ctrl = read(src / "render3d/VillageFilamentController.kt")
scene = read(src / "ui/Village3DScene.kt")
checks = [
    ("自动档位检测(内存/核心/刷新率/Vulkan)", "fun detect" in qt and "maxRefreshHz" in qt and "vulkanVersion" in qt),
    ("满配档120帧", "targetFps = 120" in qt),
    ("满配NPC上限>=24(非5)", "npcCap = 24" in qt and "npcCap" in scene),
    ("Vulkan优先+回退", "Engine.Backend.VULKAN" in ctrl and "Engine.Backend.OPENGL" in ctrl),
    ("高画质阴影PCSS+4096阴影图", "PCSS" in ctrl and "shadowMapSize = 4096" in qt),
    ("远距>=1400m", "farPlaneM = 1500" in qt and "profile.farPlaneM" in ctrl),
    ("请求120Hz显示模式", "preferredRefreshRate" in scene and "setFrameRate" in scene),
    ("MSAA/AO/Bloom按档", "MultiSampleAntiAliasingOptions" in ctrl and "AmbientOcclusionOptions" in ctrl),
]
bad = 0
for name, ok in checks:
    print(("PASS" if ok else "FAIL"), name)
    bad += 0 if ok else 1
print(f"{len(checks)-bad}/{len(checks)} PASS")
sys.exit(1 if bad else 0)
