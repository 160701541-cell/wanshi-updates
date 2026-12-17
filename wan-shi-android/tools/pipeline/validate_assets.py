#!/usr/bin/env python3
"""资产面数门禁（美术圣经 §面数预算 LOD0）。

民居 LOD0 > 8000 三角面硬拒（exit 1）；其余类别按圣经预算同样硬拒：
宗门大殿 30000 / 村民 6000 / 树 3000 / 小物件 800。
类别按文件名关键词判定，未知类别只报告不放行冒充（标注 UNKNOWN，
不计入通过结论，由调用方决定）。GLB 解析：JSON chunk + accessor 计数，
三角形 = indices.count/3（无索引则 POSITION.count/3），仅 mode=4/缺省。
用法: validate_assets.py <file.glb> [...]  或  --dir <目录>
"""
import json, struct, sys
from pathlib import Path

BUDGETS = [  # (类别, 关键词, LOD0 三角上限)
    ("民居", ("house", "minju", "民居", "dwelling", "residence"), 8000),
    ("宗门大殿", ("sect", "宗门", "hall", "dadian"), 30000),
    # 城门楼圣经未单列预算, 暂同大型建筑档 30000, 待 GPT 首脑裁决确认
    ("城门楼(暂同大殿档)", ("gate-tower", "gate", "城门"), 30000),
    ("村民", ("villager", "npc", "村民", "character"), 6000),
    ("树", ("tree", "树"), 3000),
    ("小物件", ("prop", "item", "小物件"), 800),
]

def glb_triangles(path: Path) -> int:
    data = path.read_bytes()
    if len(data) < 20 or data[:4] != b"glTF":
        raise ValueError(f"{path.name}: 非 GLB 文件")
    clen, ctype = struct.unpack_from("<I4s", data, 12)
    if ctype != b"JSON":
        raise ValueError(f"{path.name}: 首 chunk 非 JSON")
    gltf = json.loads(data[20:20 + clen])
    accessors = gltf.get("accessors", [])
    total = 0
    for mesh in gltf.get("meshes", []):
        for prim in mesh.get("primitives", []):
            if prim.get("mode", 4) != 4:
                continue
            if "indices" in prim:
                total += accessors[prim["indices"]]["count"] // 3
            else:
                total += accessors[prim["attributes"]["POSITION"]]["count"] // 3
    return total

def category(name: str):
    low = name.lower()
    for cat, keys, budget in BUDGETS:
        if any(k in low for k in keys):
            return cat, budget
    return None, None

def validate(paths):
    failures, lines = [], []
    for p in paths:
        p = Path(p)
        try:
            tris = glb_triangles(p)
        except Exception as ex:
            failures.append(str(ex)); lines.append(f"❌ {p.name}: {ex}"); continue
        cat, budget = category(p.name)
        if cat is None:
            lines.append(f"⚠️ {p.name}: {tris} 三角, 类别 UNKNOWN 未判定预算")
        elif tris > budget:
            failures.append(f"{p.name} {cat} LOD0 {tris} > {budget} 硬拒")
            lines.append(f"❌ {p.name}: {cat} LOD0 {tris} 三角 > 预算 {budget}, 硬拒入库")
        else:
            lines.append(f"✅ {p.name}: {cat} LOD0 {tris} 三角 ≤ 预算 {budget}")
    return failures, lines

def main(argv):
    paths = []
    rest = list(argv)
    if "--dir" in rest:
        i = rest.index("--dir"); d = Path(rest[i + 1]); del rest[i:i + 2]
        paths = sorted(d.glob("*.glb"))
        if not paths:
            print(f"❌ {d} 无 GLB"); return 1
    paths += [a for a in rest if not a.startswith("--")]
    if not paths:
        print(__doc__); return 2
    failures, lines = validate(paths)
    print("\n".join(lines))
    if failures:
        print(f"门禁失败 {len(failures)} 项, 禁止入库/进包"); return 1
    print("门禁通过"); return 0

if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
