#!/usr/bin/env python3
"""CI 门禁: 颜色数/部件完整度/比例/野色 任一不达标 exit 1 变红。
用法: gate.py [VillageMesh.kt路径]  (缺省按仓库相对路径找)
CI 接入: workflow 加一步 `python3 wan-shi-android/tools/pipeline/gate.py`
"""
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parent))
from autocolor import scan, PALETTE
from generators import all_models, validate

def main():
    here = Path(__file__).resolve().parent
    default = here.parents[1] / "app/src/main/java/com/wanshi/game/render3d/VillageMesh.kt"
    target = Path(sys.argv[1]) if len(sys.argv) > 1 else default
    errs = []
    models = all_models()
    colors = {p["color"] for m in models for p in m["parts"]}
    need = PALETTE["gate"]["min_distinct_colors"]
    if len(colors) < need:
        errs.append(f"颜色数 {len(colors)} < 门禁 {need}")
    for m in models:
        errs += validate(m)
    if target.exists():
        rep = scan(target)
        if len(rep["unregistered"]) > PALETTE["gate"]["max_unregistered_inline"]:
            errs.append(f"未登记野色 {list(rep['unregistered'])} 超门禁")
        print(f"扫描 {target.name}: 内联色 {rep['inline_total']} 处/{rep['distinct_inline']} 种, "
              f"野色 {len(rep['unregistered'])} 种")
    else:
        errs.append(f"扫描目标不存在 {target}")
    print(f"生成器模型 {len(models)} 个, distinct 颜色 {len(colors)} 种 (门禁≥{need})")
    if errs:
        print("门禁红:\n- " + "\n- ".join(errs)); return 1
    print("门禁绿: 颜色/部件/比例/野色 全达标"); return 0

if __name__ == "__main__":
    sys.exit(main())
