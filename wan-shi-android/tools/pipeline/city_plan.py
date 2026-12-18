#!/usr/bin/env python3
"""《万世》城市规划图纸生成器（材料生产线第一批）。

先有图纸再施工: 分区/道路/地块/建筑位置朝向/物品清单/材料用量/光源位
全部在图纸里定死, 运行时只照图批量生成, 禁止手摆、禁止边摆边想。
与 settlement.py 对齐: 祠堂北中轴、坐北朝南、富近轴贫靠边、田近水、
路连每户入口不穿院。材料只准选 materials.json, 物品只准选 items.json,
颜色只准引用 palette.json 语义角色(经材料间接引用, 图纸内无内联色)。

用法:
  city_plan.py generate --seed 1 --out plans/liuxi_plan.json
  city_plan.py check plans/liuxi_plan.json
  city_plan.py batch          # 多种子批量回归
"""
import argparse, json, math, os, random, sys

HERE = os.path.dirname(os.path.abspath(__file__))
SHOPS = [("药铺", "herb"), ("面摊", "noodle"), ("茶棚", "tea"), ("杂货", "grocery"),
         ("铁匠", "smith"), ("客栈", "inn"), ("布庄", "cloth"), ("花摊", "flower")]
SHOP_ITEMS = ["counter", "shelf", "goods_pile", "signboard", "banner", "awning",
              "lantern_pair", "table_chair", "crate", "wine_jar", "planter"]
TIER_MAT = {  # 贫富分层材料: 一眼分得清, 不许同形只换色
    "rich": dict(wall="brick_blue", roof="tile_roof", yards=3),
    "mid": dict(wall="plaster_white", roof="tile_roof", yards=1),
    "poor": dict(wall="rammed_earth", roof="thatch", yards=1),
    "destitute": dict(wall="rammed_earth", roof="thatch", yards=0),
}


def load(name):
    with open(os.path.join(HERE, name), encoding="utf-8") as f:
        return json.load(f)


def rect(x, y, w, d):
    return dict(x=round(x, 2), y=round(y, 2), w=w, d=d)


def generate(seed=1, town="柳溪镇"):
    rng = random.Random(seed)
    zones = [
        dict(id="commercial", name="商业街", **rect(-45, 0, 70, 26)),
        dict(id="market", name="集市", **rect(38, -12, 44, 20)),
        dict(id="civic", name="祠堂广场", **rect(0, 34, 34, 30)),
        dict(id="residential", name="居住", **rect(0, -34, 150, 30)),
        dict(id="fields", name="农田", **rect(0, -62, 170, 24)),
        dict(id="riverbank", name="河岸", **rect(0, -82, 200, 14)),
        dict(id="workshop", name="工坊", **rect(-72, 26, 30, 22)),
    ]
    roads = [
        dict(id="main_street", name="主街", pts=[[-95, 0], [95, 0]], width=7, material="stone_slab"),
        dict(id="avenue", name="南大道", pts=[[0, 0], [0, -76]], width=6, material="stone_slab"),
        dict(id="north_lane", name="北巷", pts=[[0, 0], [0, 22]], width=4, material="earth_road"),
        dict(id="south_lane", name="南巷", pts=[[-70, -24], [70, -24]], width=4, material="earth_road"),
        dict(id="market_lane", name="集市巷", pts=[[38, 0], [38, -22]], width=4, material="earth_road"),
        dict(id="workshop_lane", name="工坊巷", pts=[[-84, 0], [-84, 37]], width=4, material="earth_road"),
        dict(id="back_lane", name="后巷", pts=[[-95, 19], [95, 19]], width=4, material="earth_road"),
    ]
    plots, lights = [], []

    def add(plot):
        plots.append(plot)
        for it in plot["items"]:
            if it["item"] == "lantern_pair":
                lights.append(dict(plot=plot["id"], x=plot["entrance"][0],
                                   y=plot["entrance"][1], material="lantern",
                                   candela=12000, night_only=True))  # 与NightLighting一致; 旧220000cd灯下爆白

    # 祠堂北中轴 + 广场(大道止于广场, 不穿祠堂)
    add(dict(id="ancestral_hall", kind="ancestral_hall", name="祠堂", zone="civic",
             **rect(0, 42, 22, 14), facing=180, entrance=[0, 34],
             materials={"brick_blue": 120, "tile_roof": 180, "wood_beam": 6,
                        "stone_foundation": 18, "paper_sign": 4},
             items=[{"item": "altar", "qty": 1}, {"item": "lantern_pair", "qty": 2},
                    {"item": "signboard", "qty": 1}], npc_slots=2))
    add(dict(id="plaza", kind="plaza", name="广场", zone="civic",
             **rect(0, 24, 30, 14), facing=180, entrance=[0, 17],
             materials={"stone_slab": 420, "vegetation": 8},
             items=[{"item": "planter", "qty": 4}, {"item": "lantern_pair", "qty": 2}],
             npc_slots=12))
    add(dict(id="well", kind="well", name="水井", zone="commercial",
             **rect(14, 7, 3, 3), facing=180, entrance=[14, 5],
             materials={"stone_foundation": 2, "wood_beam": 0.2},
             items=[{"item": "well", "qty": 1}], npc_slots=3))
    # 西段主街两侧 8 家店面(规划定死位置/朝向/物品/材料, 不手摆)
    for i, (name, trade) in enumerate(SHOPS):
        side = 1 if i % 2 == 0 else -1
        x = -72 + (i // 2) * 17 + rng.uniform(-0.6, 0.6)
        y = side * 10.5
        add(dict(id=f"shop_{trade}", kind="shopfront", name=name, trade=trade,
                 zone="commercial", **rect(x, y, 13, 9), facing=180 if side > 0 else 0,
                 entrance=[round(x, 2), side * 5.5],
                 materials={"plaster_white": 85, "tile_roof": 105, "wood_beam": 2.4,
                            "wood_plank": 26, "cloth_awning": 12, "paper_sign": 3,
                            "paper_window": 6, "lantern": 2, "stone_foundation": 6},
                 items=[{"item": k, "qty": 2 if k in ("shelf", "goods_pile", "crate") else 1}
                        for k in SHOP_ITEMS],
                 npc_slots=3))
    # 东段集市 10 摊
    for i in range(10):
        x = 22 + (i % 5) * 9.5
        y = -9 if i < 5 else -17
        add(dict(id=f"stall_{i+1:02d}", kind="stall", name=f"摊位{i+1}", zone="market",
                 **rect(x, y, 5, 4), facing=0 if i < 5 else 180,
                 entrance=[round(x, 2), y + (3 if i < 5 else -3)],
                 materials={"wood_plank": 6, "cloth_awning": 8, "bamboo": 4, "lantern": 1},
                 items=[{"item": "stall_table", "qty": 1}, {"item": "goods_pile", "qty": 3},
                        {"item": "crate", "qty": 2}, {"item": "lantern_pair", "qty": 1}],
                 npc_slots=2))
    # 居住: 富近轴(北/临街) 贫靠边(南/村边), 材料按层
    tiers = (["rich"] * 3 + ["mid"] * 6 + ["poor"] * 10 + ["destitute"] * 4)
    rng.shuffle(tiers)
    order = {"rich": 0, "mid": 1, "poor": 2, "destitute": 3}
    tiers.sort(key=lambda t: order[t])
    slots = [-76, -60, -44, -28, 28, 44, 60, 76, 90]  # 北排第二排槽位
    rich_slots = [-28, 28, 44]  # 富户近中轴
    mid_slots = [x for x in slots if x not in rich_slots]
    for i, tier in enumerate(tiers):
        m = TIER_MAT[tier]
        w = {"rich": 16, "mid": 11, "poor": 7.5, "destitute": 5}[tier]
        d = {"rich": 12, "mid": 8.5, "poor": 6, "destitute": 4}[tier]
        if tier == "rich":
            x = rich_slots.pop(0); y, ent_y = 22 + d / 2, 20.5
        elif tier == "mid":
            x = mid_slots.pop(0); y, ent_y = 22 + d / 2, 20.5
        else:
            j = i - 9  # 南排网格槽位, 不重叠
            x = -60 + (j % 7) * 18 + rng.uniform(-1, 1)
            y, ent_y = -31 - (j // 7) * 9, -25.5
        items = [{"item": "bed", "qty": 2}, {"item": "stove", "qty": 1},
                 {"item": "water_vat", "qty": 1}, {"item": "lantern_pair", "qty": 1}]
        if tier == "rich":
            items += [{"item": "cart", "qty": 1}, {"item": "crate", "qty": 4}]
        if tier in ("poor", "destitute"):
            items += [{"item": "haystack", "qty": 1}, {"item": "chicken_coop", "qty": 1},
                      {"item": "fence", "qty": 6}]
        add(dict(id=f"house_{i+1:02d}", kind="house", name=f"{tier}户", tier=tier,
                 zone="residential", **rect(x, y, w, d), facing=180,
                 entrance=[round(x, 2), ent_y],
                 materials={m["wall"]: round(w * 3.0 * 2, 1), m["roof"]: round(w * d * 1.25, 1),
                            "wood_beam": round(w * 0.18, 2), "wood_plank": 10,
                            "paper_window": 4, "lantern": 1,
                            "stone_foundation": round(w * 0.5, 1)},
                 items=items, npc_slots=4, yards=m["yards"]))
    # 工坊/田/桥/牌坊
    add(dict(id="smithy", kind="workshop", name="铁匠坊", zone="workshop",
             **rect(-84, 42, 10, 8), facing=180, entrance=[-84, 37],
             materials={"brick_blue": 60, "tile_roof": 80, "iron": 20, "wood_beam": 2},
             items=[{"item": "anvil", "qty": 1}, {"item": "stove", "qty": 1},
                    {"item": "crate", "qty": 3}], npc_slots=2))
    add(dict(id="mill", kind="workshop", name="磨坊", zone="riverbank",
             **rect(12, -70, 8, 7), facing=0, entrance=[10, -65],
             materials={"plaster_white": 55, "tile_roof": 62, "wood_beam": 2.2},
             items=[{"item": "millstone", "qty": 1}, {"item": "crate", "qty": 4}], npc_slots=2))
    add(dict(id="bridge", kind="bridge", name="石拱桥", zone="riverbank",
             **rect(0, -82, 8, 16), facing=180, entrance=[0, -73],
             materials={"stone_foundation": 40, "stone_slab": 90, "lantern": 2},
             items=[{"item": "lantern_pair", "qty": 2}], npc_slots=0))
    add(dict(id="paifang", kind="paifang", name="牌坊", zone="riverbank",
             **rect(0, -68, 10, 2), facing=180, entrance=[0, -66],
             materials={"brick_blue": 24, "tile_roof": 16, "wood_beam": 1.2, "paper_sign": 2},
             items=[{"item": "signboard", "qty": 1}, {"item": "lantern_pair", "qty": 1}],
             npc_slots=0))
    for i in range(6):
        add(dict(id=f"field_{i+1}", kind="field", name=f"田{i+1}", zone="fields",
                 **rect([-86, -58, -30, 30, 58, 86][i], -58, 24, 18), facing=180,
                 entrance=[[-86, -58, -30, 30, 58, 86][i], -48],
                 materials={"field_soil": 0.65, "water": 30},
                 items=[], npc_slots=3))
    # 街边绿植带/行道树(规划间距, 不挡门)
    veg = []
    for x in range(-88, 92, 11):
        for side in (1, -1):
            veg.append(dict(kind="planter", x=x, y=side * 4.6, material="vegetation"))
    for x in range(-84, 88, 21):
        veg.append(dict(kind="tree", x=x, y=16.5, material="vegetation"))
        veg.append(dict(kind="tree", x=x + 7, y=-21, material="vegetation"))
    return dict(version=1, town=town, seed=seed, unit="m", north="+y",
                zones=zones, roads=roads, plots=plots, lights=lights, vegetation=veg,
                river=dict(y=-82, width=12, material="water"))


def check(plan):
    mats = {m["id"] for m in load("materials.json")["materials"]}
    items = {i["id"] for i in load("items.json")["items"]}
    errs = []
    plots = plan["plots"]
    for a in range(len(plots)):
        for b in range(a + 1, len(plots)):
            p, q = plots[a], plots[b]
            if (abs(p["x"] - q["x"]) < (p["w"] + q["w"]) / 2 - 0.01 and
                    abs(p["y"] - q["y"]) < (p["d"] + q["d"]) / 2 - 0.01):
                errs.append(f"地块重叠 {p['id']} x {q['id']}")
    road_pts = []
    for r in plan["roads"]:
        if r["material"] not in mats:
            errs.append(f"道路 {r['id']} 材料未登记 {r['material']}")
        (x1, y1), (x2, y2) = r["pts"]
        steps = int(max(abs(x2 - x1), abs(y2 - y1))) + 1
        for s in range(steps + 1):
            road_pts.append((x1 + (x2 - x1) * s / steps, y1 + (y2 - y1) * s / steps,
                             r["width"] / 2))
    for p in plots:
        for mid in p["materials"]:
            if mid not in mats:
                errs.append(f"{p['id']} 材料未登记 {mid}")
        for it in p["items"]:
            if it["item"] not in items:
                errs.append(f"{p['id']} 物品未登记 {it['item']}")
        if p["kind"] in ("house", "shopfront", "ancestral_hall") and p["facing"] not in (0, 180):
            errs.append(f"{p['id']} 朝向非法 {p['facing']}")
        ex, ey = p["entrance"]
        if p["kind"] not in ("field", "bridge", "paifang", "ancestral_hall", "plaza"):  # 祠堂经广场连通
            if min(math.hypot(ex - rx, ey - ry) - hw for rx, ry, hw in road_pts) > 9:
                errs.append(f"{p['id']} 入口不接路网")
        if any(it["item"] == "lantern_pair" for it in p["items"]):
            if not any(l["plot"] == p["id"] for l in plan["lights"]):
                errs.append(f"{p['id']} 有灯笼无光源位")
    hall = next(p for p in plots if p["id"] == "ancestral_hall")
    if hall["x"] != 0 or hall["y"] < 30:
        errs.append("祠堂不在北中轴")
    rich = [abs(p["x"]) for p in plots if p.get("tier") == "rich"]
    dest = [p["y"] for p in plots if p.get("tier") == "destitute"]
    if rich and max(rich) > 60:
        errs.append("富户离中轴太远")
    if dest and min(dest) > -26:
        errs.append("赤贫未靠村边")
    for p in plots:
        if p["kind"] == "field" and abs(p["y"] - plan["river"]["y"]) > 32:
            errs.append(f"{p['id']} 田离水太远")
    return errs


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    g = sub.add_parser("generate"); g.add_argument("--seed", type=int, default=1)
    g.add_argument("--out", required=True)
    c = sub.add_parser("check"); c.add_argument("file")
    sub.add_parser("batch")
    a = ap.parse_args()
    if a.cmd == "generate":
        plan = generate(a.seed)
        errs = check(plan)
        if errs:
            print("FAIL", errs); return 1
        os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
        with open(a.out, "w", encoding="utf-8") as f:
            json.dump(plan, f, ensure_ascii=False, indent=1)
        print(f"OK {a.out} plots={len(plan['plots'])} lights={len(plan['lights'])} "
              f"veg={len(plan['vegetation'])}")
        return 0
    if a.cmd == "check":
        with open(a.file, encoding="utf-8") as f:
            errs = check(json.load(f))
        print("PASS" if not errs else "FAIL " + "; ".join(errs))
        return 0 if not errs else 1
    bad = 0
    for seed in range(1, 37):
        errs = check(generate(seed))
        if errs:
            bad += 1; print(seed, errs[:3])
    print(f"batch {36-bad}/36 PASS")
    return 0 if bad == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
