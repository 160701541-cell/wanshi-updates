#!/usr/bin/env python3
"""自动识别补色: 部件按语义从 palette.json 取色; 扫描 Kotlin 源码,
散落内联 c(0x......) 未登记语义的报警(缺色/野色), 并给出最近语义色建议。
用法: autocolor.py scan <VillageMesh.kt> [--json]
      autocolor.py assign <语义名>   # 缺语义 exit 1 报警
"""
import json, re, sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
PALETTE = json.loads((HERE / "palette.json").read_text())
ROLES = PALETTE["roles"]

def assign(role: str) -> str:
    if role not in ROLES:
        print(f"缺色报警: 语义 '{role}' 未登记色板, 禁止手搓内联色", file=sys.stderr)
        sys.exit(1)
    return ROLES[role]

def _rgb(h): return tuple(int(h[i:i+2], 16) for i in (0, 2, 4))

def nearest(hex6: str):
    r = _rgb(hex6)
    best = min(ROLES.items(), key=lambda kv: sum((a-b)**2 for a, b in zip(r, _rgb(kv[1]))))
    dist = sum((a-b)**2 for a, b in zip(r, _rgb(best[1]))) ** 0.5
    return best[0], best[1], round(dist, 1)

def scan(path: Path):
    src = path.read_text()
    inline = re.findall(r"c\(0x([0-9A-Fa-f]{6})\)", src)
    registered = {v.upper() for v in ROLES.values()}
    unreg = {}
    for h in inline:
        if h.upper() not in registered:
            unreg[h.upper()] = unreg.get(h.upper(), 0) + 1
    used_roles = {r for r, v in ROLES.items() if v.upper() in {h.upper() for h in inline}}
    return {
        "file": str(path), "inline_total": len(inline),
        "distinct_inline": len({h.upper() for h in inline}),
        "unregistered": {h: {"count": n, "nearest_role": nearest(h)[0],
                             "nearest_hex": nearest(h)[1], "dist": nearest(h)[2]}
                         for h, n in sorted(unreg.items())},
        "roles_total": len(ROLES), "roles_used_inline": sorted(used_roles),
    }

if __name__ == "__main__":
    if len(sys.argv) >= 3 and sys.argv[1] == "assign":
        print(assign(sys.argv[2]))
    elif len(sys.argv) >= 3 and sys.argv[1] == "scan":
        rep = scan(Path(sys.argv[2]))
        print(json.dumps(rep, ensure_ascii=False, indent=1))
        if rep["unregistered"]:
            print(f"报警: {len(rep['unregistered'])} 种未登记野色, 应改语义取色", file=sys.stderr)
    else:
        print(__doc__); sys.exit(2)
