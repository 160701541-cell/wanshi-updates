#!/usr/bin/env python3
"""D5 植被生成器预览/扫测工具（与 Kotlin VegetationGen 同散布规格镜像）。

用法: vegetation_preview.py [--seed 12345] [--out preview.png]
输出: 四季俯视密度图 + 近景侧视样本（草簇/花丛/芦苇/灌木/树分层），
并打印各层计数与三角估算、DrawCall 增量（静态+0/风吹层<=4）。
Kotlin 为权威实现；本脚本哈希/密度/分区与 VegetationGen.kt 逐项对齐，
改生成器参数须同步此处，预览图只作样本证据不冒充真机截图。
"""
import argparse, math, sys

def i32(x):
    x &= 0xFFFFFFFF
    return x - 0x100000000 if x >= 0x80000000 else x

def khash(seed, k):
    h = i32(seed * 374761393 + k * 668265263)
    h = i32((h ^ (h >> 13)) * 1274126177)
    return ((h ^ (h >> 16)) & 0xFFFF) / 65535.0

SEASONS = ["SPRING", "SUMMER", "AUTUMN", "WINTER"]
FLOWER_RATE = {"SPRING": 1.0, "SUMMER": 0.7, "AUTUMN": 0.35, "WINTER": 0.0}
GRASS_RATE = {"SPRING": 1.0, "SUMMER": 1.0, "AUTUMN": 0.85, "WINTER": 0.45}
BASE = {  # kind -> zone -> base density (VegetationGen.densityAt)
    "GRASS": {"RIVERBANK": .85, "YARD": .7, "ROADSIDE": .55, "FIELD_EDGE": .65, "FOREST": .5, "OPEN": .6},
    "FLOWER": {"ROADSIDE": .5, "YARD": .55, "RIVERBANK": .45, "FIELD_EDGE": .4, "OPEN": .35, "FOREST": .15},
    "REED": {"RIVERBANK": .9},
    "SHRUB": {"FOREST": .55, "RIVERBANK": .4, "ROADSIDE": .3, "YARD": .35, "OPEN": .3, "FIELD_EDGE": .2},
    "TREE": {"FOREST": .6, "RIVERBANK": .35, "OPEN": .25, "FIELD_EDGE": .18, "YARD": .12, "ROADSIDE": 0},
}
LAYERS = [("TREE", 13, 56), ("SHRUB", 9, 64), ("REED", 2.6, 180),
          ("FLOWER", 3.6, 420), ("GRASS", 2.4, 1600)]
TRI = {"GRASS": 5, "FLOWER": 19, "REED": 19, "SHRUB": 150, "TREE": 470}  # 单件估算

# 与 VillageMesh 种子场景同分区/排除（米制，河 z=54）
ZONES = [("FOREST", 0, -71, 105, 14, 1.25), ("RIVERBANK", 0, 43.5, 105, 3.0),
         ("ROADSIDE", 0, -8.8, 95, 1.7), ("ROADSIDE", 0, 8.8, 95, 1.7),
         ("YARD", 0, -16.5, 82, 3.2), ("YARD", 0, 17.5, 82, 3.5),
         ("FIELD_EDGE", 0, 66, 100, 2.6), ("OPEN", -90, -2, 13, 36),
         ("OPEN", 90, -2, 13, 36)]
ZONES = [z if len(z) == 6 else z + (1.0,) for z in ZONES]
EXCL = [(0, 0, 5.5, 66), (50, 0, 34, 12.5), (-42, -10.5, 30, 3.6),
        (-34, 10.5, 30, 3.6), (0, -49, 21, 16), (0, 38, 8.5, 4.5),
        (-13, 11, 5.5, 5), (0, 54, 5, 10)] + \
       [(hx, -24, 7.5, 6.5) for hx in (-66, -46, -25, 25, 46, 66)] + \
       [(hx, 26, 7.5, 6.5) for hx in (-58, -38, -18, 19, 39, 59)]

def moisture(z, river_z=54.0):
    return min(1.0, math.exp(-abs(z - river_z) / 18.0))

def density(kind, zone, moist, season):
    base = BASE[kind].get(zone, 0)
    if base <= 0:
        return 0.0
    mf = (0.25 + 0.75 * moist) if kind == "REED" else \
         (0.55 + 0.45 * moist) if kind in ("FLOWER", "GRASS") else (0.7 + 0.3 * moist)
    seasonal = FLOWER_RATE[season] if kind == "FLOWER" else \
        GRASS_RATE[season] if kind == "GRASS" else \
        (0.7 if season == "WINTER" else 1.0) if kind == "REED" else 1.0
    return min(1.0, base * mf * seasonal)

def scatter(seed, season):
    out, woody = [], []
    for li, (kind, spacing, cap) in enumerate(LAYERS):
        cand = []
        for zi, (zk, cx, cz, hw, hd, zd) in enumerate(ZONES):
            nx = max(1, int(hw * 2 / spacing)); nz = max(1, int(hd * 2 / spacing))
            for gx in range(nx + 1):
                for gz in range(nz + 1):
                    key = li * 1000003 + zi * 10007 + gx * 131 + gz
                    x = cx - hw + gx * spacing + (khash(seed, key * 3 + 1) - .5) * spacing * .9
                    z = cz - hd + gz * spacing + (khash(seed, key * 3 + 2) - .5) * spacing * .9
                    if any(abs(x - ex) <= ew and abs(z - ez) <= ed for ex, ez, ew, ed in EXCL):
                        continue
                    p = density(kind, zk, moisture(z), season) * zd
                    if p <= 0 or khash(seed, key * 3 + 3) >= p:
                        continue
                    cand.append((khash(seed, key + 99), kind, x, z, key))
        cand.sort(key=lambda t: t[0])
        placed = 0
        for _, kind, x, z, key in cand:
            if placed >= cap:
                break
            if kind in ("TREE", "SHRUB"):
                min_d = 7.0 if kind == "TREE" else 3.5
                if any((wx - x) ** 2 + (wz - z) ** 2 < min_d ** 2 for wx, wz in woody):
                    continue
                woody.append((x, z))
            out.append((kind, x, z, key)); placed += 1
    return out

def stats(placements):
    from collections import Counter
    n = Counter(k for k, *_ in placements)
    tri = sum(n[k] * TRI[k] for k in n)
    return n, tri

SEASON_COL = {  # palette.json 语义色
    "SPRING": {"GRASS": (143, 184, 78), "FLOWER": (232, 122, 154), "REED": (122, 154, 82),
               "SHRUB": (85, 133, 62), "TREE": (78, 154, 62), "bg": (111, 168, 67)},
    "SUMMER": {"GRASS": (111, 168, 67), "FLOWER": (232, 90, 74), "REED": (85, 133, 62),
               "SHRUB": (53, 96, 46), "TREE": (62, 107, 52), "bg": (106, 160, 66)},
    "AUTUMN": {"GRASS": (194, 178, 128), "FLOWER": (242, 193, 78), "REED": (176, 154, 104),
               "SHRUB": (138, 90, 58), "TREE": (201, 138, 74), "bg": (168, 154, 96)},
    "WINTER": {"GRASS": (200, 210, 200), "FLOWER": (233, 237, 240), "REED": (176, 154, 104),
               "SHRUB": (150, 175, 155), "TREE": (140, 170, 145), "bg": (225, 232, 235)},
}
RADIUS = {"GRASS": 2, "FLOWER": 3, "REED": 3, "SHRUB": 6, "TREE": 11}

def render(seed, out_path):
    from PIL import Image, ImageDraw
    W, H, panel = 1280, 900, 300
    img = Image.new("RGB", (W, H), (240, 238, 230))
    d = ImageDraw.Draw(img)
    d.text((16, 10), f"D5 vegetation generator preview seed={seed} (top-down density, "
                     f"mirror of VegetationGen.kt; not a device screenshot)", fill=(30, 30, 30))
    for si, season in enumerate(SEASONS):
        pl = scatter(seed, season)
        n, tri = stats(pl)
        print(f"{season}: " + " ".join(f"{k}={n.get(k,0)}" for k, *_ in LAYERS)
              + f" vegTri~{tri} draw+<=4")
        ox, oy = 16 + (si % 2) * 632, 40 + (si // 2) * 340
        col = SEASON_COL[season]
        d.rectangle([ox, oy, ox + 616, oy + panel], fill=col["bg"], outline=(90, 90, 90))
        # 主街/大道/河流参照
        def px(x): return ox + (x + 115) / 230 * 616
        def pz(z): return oy + (z + 88) / 176 * panel
        d.rectangle([px(-98), pz(-5.5), px(98), pz(5.5)], fill=(176, 141, 87))
        d.rectangle([px(-4.5), pz(-64), px(4.5), pz(64)], fill=(176, 141, 87))
        d.rectangle([px(-115), pz(47.5), px(115), pz(60.5)], fill=(78, 150, 168))
        for kind in ("GRASS", "FLOWER", "REED", "SHRUB", "TREE"):
            r = RADIUS[kind]
            for k, x, z, _ in pl:
                if k == kind:
                    d.ellipse([px(x) - r, pz(z) - r, px(x) + r, pz(z) + r], fill=col[kind])
        d.text((ox + 8, oy + 6), f"{season} grass={n.get('GRASS',0)} flower={n.get('FLOWER',0)} "
               f"reed={n.get('REED',0)} shrub={n.get('SHRUB',0)} tree={n.get('TREE',0)} tri~{tri}",
               fill=(20, 20, 20))
    # 近景侧视样本条：分层高度对照（草0.4/花0.5/芦苇1.3/灌木1.1/树5m）+ 风吹双帧叶尖
    oy = 736
    d.rectangle([16, oy, 1264, 884], fill=(214, 232, 240), outline=(90, 90, 90))
    d.line([16, 864, 1264, 864], fill=(110, 85, 64), width=3)
    d.text((24, oy + 8), "near sample (side): grass/flower/reed/shrub/tree layers, "
           "wind t=0 vs t=0.9 tip offset", fill=(20, 20, 20))
    import random
    rng = random.Random(seed)
    for i in range(90):  # 草簇
        x = 40 + i * 13 + rng.uniform(-4, 4); h = rng.uniform(14, 24)
        for t, c in ((0, (111, 168, 67)), (0.9, (160, 200, 110))):
            lean = 3.5 * math.sin(t * 1.7) + rng.uniform(-2, 2)
            d.line([x, 864, x + lean, 864 - h], fill=c, width=2)
    for i in range(26):  # 花
        x = 60 + i * 46 + rng.uniform(-8, 8); h = rng.uniform(20, 30)
        d.line([x, 864, x + 2, 864 - h], fill=(85, 133, 62), width=2)
        fc = [(232, 122, 154), (232, 90, 74), (242, 193, 78)][i % 3]
        d.ellipse([x - 4, 864 - h - 8, x + 6, 864 - h + 2], fill=fc)
    for i in range(14):  # 芦苇
        x = 980 + i * 18; h = rng.uniform(52, 72)
        d.line([x, 864, x + 6, 864 - h], fill=(122, 154, 82), width=3)
        d.line([x + 6, 864 - h, x + 7, 864 - h + 14], fill=(138, 90, 58), width=5)
    for cx in (300, 620):  # 灌木
        for dx, dy, r, c in ((-26, -18, 30, (53, 96, 46)), (0, -30, 36, (85, 133, 62)),
                             (26, -18, 30, (85, 133, 62)), (0, -48, 28, (127, 174, 86))):
            d.ellipse([cx + dx - r, 864 + dy - r, cx + dx + r, 864 + dy + r], fill=c)
    for cx in (460, 820):  # 树
        d.line([cx, 864, cx, 788], fill=(110, 85, 64), width=9)
        for dx, dy, r, c in ((0, -96, 52, (62, 107, 52)), (-38, -78, 38, (78, 154, 62)),
                             (38, -78, 38, (78, 154, 62)), (8, -122, 40, (127, 174, 86))):
            d.ellipse([cx + dx - r, 864 + dy - r, cx + dx + r, 864 + dy + r], fill=c)
    img.save(out_path)
    print("wrote", out_path)

if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--seed", type=int, default=12345)
    ap.add_argument("--out", default="vegetation_preview.png")
    a = ap.parse_args()
    render(a.seed, a.out)
