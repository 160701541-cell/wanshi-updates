#!/usr/bin/env python3
"""边界测试矩阵门禁：校验矩阵完整性 + 结果登记口径。

用法:
  python3 boundary_matrix_check.py [矩阵md路径] [--results 结果json]
结果 json 形如 {"A1":"PASS","B1":"FAIL",...}；未登记视为未跑。
P0 任一 FAIL/未跑 -> 退出码 1（整批打回/未验收口径）。
"""
import json, re, sys, pathlib

REQUIRED = {  # 类别 -> 必须覆盖的关键词（用户2026-12-18 22:37原话拆项）
    "A": ["0/6/12/18/23", "天气", "溢出"],
    "B": ["狂点", "长按", "多指", "切后台", "横竖屏", "低内存"],
    "C": ["轮回", "存档损坏", "断网", "热更新中断"],
    "D": ["天顶", "贴墙", "穿模", "场景边缘", "夜里无光"],
    "E": ["闪退", "bug 码"],
}

def main() -> int:
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    path = pathlib.Path(args[0]) if args else pathlib.Path(__file__).parent.parent / "docs/BOUNDARY_TEST_MATRIX.md"
    text = path.read_text(encoding="utf-8")
    rows = re.findall(r"^\| ([A-E]\d+) \|(.+)\| (P[012]) \|$", text, re.M)
    ids = [r[0] for r in rows]
    errors = []
    if len(ids) != len(set(ids)):
        errors.append("编号重复")
    for cat, kws in REQUIRED.items():
        if not any(i.startswith(cat) for i in ids):
            errors.append(f"缺类别 {cat}")
        for kw in kws:
            if kw not in text:
                errors.append(f"缺覆盖项: {kw}")
    for rid, body, _lvl in rows:
        if body.count("|") < 3:
            errors.append(f"{rid} 列不全（关联/复现/期望/证据）")
    print(f"矩阵项数: {len(rows)}  P0={sum(1 for r in rows if r[2]=='P0')} P1={sum(1 for r in rows if r[2]=='P1')} P2={sum(1 for r in rows if r[2]=='P2')}")
    if errors:
        print("矩阵完整性 FAIL:"); [print(" -", e) for e in errors]; return 1
    print("矩阵完整性 PASS")
    if "--results" in sys.argv:
        res = json.loads(pathlib.Path(sys.argv[sys.argv.index("--results")+1]).read_text(encoding="utf-8"))
        p0 = [r[0] for r in rows if r[2] == "P0"]
        bad = [i for i in p0 if res.get(i) != "PASS"]
        print(f"P0 已PASS {len(p0)-len(bad)}/{len(p0)}；未过/未跑: {bad or '无'}")
        if bad:
            print("结论: 整批打回/未验收（P0未闭环）"); return 1
        print("结论: P0全过，可进整批验收（仍需真机判定）")
    return 0

if __name__ == "__main__":
    sys.exit(main())
