#!/usr/bin/env python3
"""《万世》材料生产线（第一批）。

输入规划图纸(city_plan.py) + 材料库(materials.json) + 物品目录(items.json),
批量产出:
  1) 料单 BOM: 每种材料总用量/单价/总价(文/两)/来源/工序 —— 世界经济可查账,
     建筑不是凭空冒出来的, 料从采石场/砖窑/林场/布庄来。
  2) 预制件实例清单: 每地块 kind+材料+物品, 按 (kind,材料) 分组批处理,
     给出 DrawCall 与三角面估算, Kotlin/VillageMesh 照清单批量生成,
     禁止手摆单个建筑。
  3) 光源清单: 灯笼位+光强, 夜里必须真亮(黑板: 有灯笼没光=打回)。

用法:
  production_line.py build plans/liuxi_plan.json --out plans/liuxi_bom.json
  production_line.py check plans/liuxi_plan.json   # 图纸+材料+物品全门禁
"""
import argparse, json, os, sys
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import city_plan  # noqa: E402


def load(name):
    with open(os.path.join(HERE, name), encoding="utf-8") as f:
        return json.load(f)


def build(plan):
    mats = {m["id"]: m for m in load("materials.json")["materials"]}
    items = {i["id"]: i for i in load("items.json")["items"]}
    palette = None
    pal_path = os.path.join(HERE, "palette.json")
    if os.path.exists(pal_path):
        palette = set(load("palette.json")["roles"])
    errs = city_plan.check(plan)
    for m in mats.values():
        if palette:
            for role in m["palette"]:
                if role not in palette:
                    errs.append(f"材料 {m['id']} 色板角色不存在 {role}")
    for it in items.values():
        if it["material"] not in mats:
            errs.append(f"物品 {it['id']} 材料未登记 {it['material']}")
    if errs:
        return None, errs

    bom = defaultdict(float)
    for p in plan["plots"]:
        for mid, qty in p["materials"].items():
            bom[mid] += qty
        for it in p["items"]:
            bom[items[it["item"]]["material"]] += it["qty"] * 0.5
    for r in plan["roads"]:
        (x1, y1), (x2, y2) = r["pts"]
        length = ((x2 - x1) ** 2 + (y2 - y1) ** 2) ** 0.5
        bom[r["material"]] += length * r["width"]
    bom["vegetation"] += len(plan["vegetation"])

    bom_rows, total_wen = [], 0
    for mid, qty in sorted(bom.items()):
        m = mats[mid]
        cost = round(qty * m["price_wen"])
        total_wen += cost
        bom_rows.append(dict(material=mid, name=m["name"], qty=round(qty, 1),
                             unit=m["unit"], price_wen=m["price_wen"], cost_wen=cost,
                             source=m["source"], process=m["process"],
                             palette=m["palette"], rough=m["rough"], metal=m["metal"],
                             texture=m["texture"]))
    prefabs = []
    for p in plan["plots"]:
        prefabs.append(dict(plot=p["id"], kind=p["kind"], name=p["name"],
                            x=p["x"], y=p["y"], w=p["w"], d=p["d"], facing=p["facing"],
                            entrance=p["entrance"], materials=p["materials"],
                            items=p["items"], npc_slots=p["npc_slots"]))
    groups = Counter((pf["kind"], mid) for pf in prefabs for mid in pf["materials"])
    tris = 0
    for pf in prefabs:
        for mid, qty in pf["materials"].items():
            tris += qty * mats[mid]["tri_per_m2"]
    manifest = dict(
        version=1, town=plan["town"], seed=plan["seed"],
        bom=bom_rows, total_cost_wen=total_wen,
        total_cost_taels=round(total_wen / 1000, 1),
        prefabs=prefabs, lights=plan["lights"], vegetation=plan["vegetation"],
        roads=plan["roads"], zones=plan["zones"], river=plan["river"],
        estimate=dict(plots=len(prefabs), prefab_groups=len(groups),
                      draw_calls_est=len(groups) + len(plan["roads"]) + 6,
                      triangles_est=int(tris), lights=len(plan["lights"]),
                      note="估算口径: 按(kind,材料)合批; 真机 DrawCall 以 HUD 实测为准, 预算160"),
    )
    return manifest, []


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    for name in ("build", "check"):
        p = sub.add_parser(name); p.add_argument("plan")
        p.add_argument("--out")
    a = ap.parse_args()
    with open(a.plan, encoding="utf-8") as f:
        plan = json.load(f)
    manifest, errs = build(plan)
    if errs:
        print("FAIL", "; ".join(errs[:10])); return 1
    e = manifest["estimate"]
    print(f"PASS plots={e['plots']} groups={e['prefab_groups']} "
          f"draw_est={e['draw_calls_est']} tris_est={e['triangles_est']} "
          f"lights={e['lights']} cost={manifest['total_cost_wen']}文"
          f"({manifest['total_cost_taels']}两) materials={len(manifest['bom'])}")
    if a.cmd == "build":
        out = a.out or a.plan.replace("_plan.json", "_bom.json")
        with open(out, "w", encoding="utf-8") as f:
            json.dump(manifest, f, ensure_ascii=False, indent=1)
        print("wrote", out, os.path.getsize(out), "bytes")
    return 0


if __name__ == "__main__":
    sys.exit(main())
