#!/usr/bin/env python3
"""参数化建模生成器: 房屋/摊位/树/人物按尺寸参数自动生成部件表,
每部件带语义色(autocolor.assign 自动补色), 比例自动校验。
不再手搓: 改参数即改模型, 部件缺失/比例越界直接报错。
用法: generators.py preview <out.png>   # 一键出图验收
      generators.py report              # 部件/颜色/比例报告 JSON
"""
import json, math, sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parent))
from autocolor import assign, PALETTE

def part(name, role, sx, sy, sz, x=0.0, y=0.0, z=0.0):
    return dict(name=name, role=role, color=assign(role),
                size=[round(sx,3), round(sy,3), round(sz,3)],
                pos=[round(x,3), round(y,3), round(z,3)])

def house(wealth=2, width=None, depth=None, wall_h=None, door_h=1.92):
    w = width or {3:10.8, 2:9.0, 1:6.5, 0:4.2}[wealth]
    d = depth or {3:7.0, 2:5.8, 1:4.6, 0:3.6}[wealth]
    wh = wall_h or {3:3.2, 2:3.0, 1:2.6, 0:2.2}[wealth]
    rise = d * 0.42
    slope = math.degrees(math.atan2(rise, d/2 + 0.65))
    wall = "wall.plaster" if wealth >= 2 else "wall.rammed"
    roof = "roof.tile" if wealth >= 2 else "roof.thatch"
    parts = [
        part("台基", "stone", w+1.15, 0.42, d+1.15, y=0.21),
        part("墙体", wall, w, wh, d, y=0.36+wh/2),
        part("墙裙", "wall.brick" if wealth >= 2 else "wall.rammed", w+0.06, 0.8, d+0.06, y=0.75),
        part("屋顶", roof, w+1.1, rise, d+1.3, y=0.36+wh+rise/2),
        part("屋脊", roof, w*0.96, 0.14, 0.34, y=0.36+wh+rise+0.07),
        part("门", "wood.dark", 1.06, door_h, 0.1, y=0.36+door_h/2, z=d/2+0.04),
        part("窗", "paper.window", 1.24, 1.16, 0.08, x=-w*0.32, y=1.78, z=d/2+0.04),
        part("窗", "paper.window", 1.24, 1.16, 0.08, x=w*0.32, y=1.78, z=d/2+0.04),
        part("柱廊", "wood", w, wh, 0.24, y=0.36+wh/2, z=d/2+0.55),
        part("灯笼", "lantern.red", 0.48, 0.48, 0.48, x=-w*0.32, y=0.36+wh-0.56, z=d/2+0.55),
        part("灯笼", "lantern.red", 0.48, 0.48, 0.48, x=w*0.32, y=0.36+wh-0.56, z=d/2+0.55),
        part("台阶", "stone", 1.9, 0.13, 0.55, y=0.18, z=d/2+0.92),
    ]
    return dict(kind="house", wealth=wealth, parts=parts,
                metrics=dict(width=w, depth=d, wall_h=wh, door_h=door_h,
                             roof_slope_deg=round(slope,1)))

def stall(seed=1):
    awning = ["cloth.brown", "cloth.blue", "accent.vermilion", "ground.grass"][seed % 4]
    parts = [part("摊台", "wood", 2.6, 1.1, 1.2, y=0.55),
             part("棚柱", "wood", 0.12, 2.5, 0.12, x=-1.25, y=1.25, z=0.75),
             part("棚柱", "wood", 0.12, 2.5, 0.12, x=1.25, y=1.25, z=0.75),
             part("棚顶", awning, 3.3, 0.55, 2.2, y=2.75)]
    for i, role in enumerate(["goods.orange", "goods.red", "ground.grass", "wall.plaster"]):
        parts.append(part("货物", role, 0.5, 0.42, 0.7, x=-0.95+i*0.63, y=1.42))
    parts.append(part("酒坛", "wall.brick", 0.7, 0.8, 0.7, x=1.7, y=0.4, z=0.5))
    return dict(kind="stall", parts=parts, metrics={})

def tree(scale=1.0, height=3.8):
    h = height * scale
    parts = [part("主干", "trunk", 0.4*scale, h, 0.4*scale, y=h/2),
             part("分叉枝", "trunk", 1.8*scale, h*0.38, 1.8*scale, y=h*0.85),
             part("树冠深层", "leaf.deep", 2.76*scale, 2.0*scale, 2.76*scale, y=h+0.63*scale),
             part("树冠中层", "leaf.mid", 2.16*scale, 1.8*scale, 2.16*scale, y=h+1.47*scale),
             part("树冠顶层", "leaf.top", 1.44*scale, 1.3*scale, 1.44*scale, y=h+1.93*scale),
             part("根盘", "ground.grass", 1.36*scale, 0.16, 1.36*scale, y=0.08),
             part("灌木", "leaf.bush.mid", 1.44*scale, 1.0*scale, 1.44*scale,
                  x=0.85*scale, y=0.5*scale, z=0.55*scale)]
    return dict(kind="tree", parts=parts, metrics=dict(height=h))

IDENTITY_CLOTH = {"农户": "cloth.brown", "读书人": "cloth.blue", "行商": "accent.vermilion",
                  "猎户": "leaf.deep", "修士": "wall.plaster"}
def person(identity="农户", height=1.7):
    cloth = IDENTITY_CLOTH[identity]
    leg, torso = height*0.48, height*0.32
    parts = [part("头", "skin", 0.24, 0.28, 0.24, y=height-0.14),
             part("发髻", "ink.dark", 0.14, 0.12, 0.14, y=height+0.04),
             part("躯干", cloth, 0.44, torso, 0.26, y=leg+torso/2),
             part("衣纹", "accent.gold", 0.46, 0.08, 0.28, y=leg+0.06),
             part("左臂", cloth, 0.13, torso*0.95, 0.13, x=-0.3, y=leg+torso/2),
             part("右臂", cloth, 0.13, torso*0.95, 0.13, x=0.3, y=leg+torso/2),
             part("左腿", "ink.dark", 0.16, leg, 0.16, x=-0.12, y=leg/2),
             part("右腿", "ink.dark", 0.16, leg, 0.16, x=0.12, y=leg/2)]
    return dict(kind="person", identity=identity, parts=parts,
                metrics=dict(height=height))

def validate(model):
    errs = []
    req = PALETTE["required_parts"][model["kind"]]
    have = {p["name"] for p in model["parts"]}
    for r in req:
        if r not in have: errs.append(f"{model['kind']} 缺部件 {r}")
    pr = PALETTE["proportions"]; m = model["metrics"]
    if "door_h" in m and not (pr["door_h_m"][0] <= m["door_h"] <= pr["door_h_m"][1]):
        errs.append(f"门高 {m['door_h']} 越界 {pr['door_h_m']}")
    if model["kind"] == "house" and model["wealth"] >= 1:
        if not (pr["wall_h_m"][0] <= m["wall_h"] <= pr["wall_h_m"][1]):
            errs.append(f"层高 {m['wall_h']} 越界 {pr['wall_h_m']}")
    if "roof_slope_deg" in m and not (pr["roof_slope_deg"][0] <= m["roof_slope_deg"] <= pr["roof_slope_deg"][1]):
        errs.append(f"屋顶坡度 {m['roof_slope_deg']}° 越界 {pr['roof_slope_deg']}")
    if model["kind"] == "person" and not (pr["person_h_m"][0] <= m["height"] <= pr["person_h_m"][1]):
        errs.append(f"身高 {m['height']} 越界 {pr['person_h_m']}")
    return errs

def all_models():
    return ([house(w) for w in (3, 2, 1, 0)] + [stall(s) for s in range(4)]
            + [tree(1.0), tree(1.4)] + [person(i) for i in IDENTITY_CLOTH])

def preview(out: Path):
    from PIL import Image, ImageDraw
    models = all_models()
    img = Image.new("RGB", (1600, 900), (135, 170, 200)); dr = ImageDraw.Draw(img)
    dr.rectangle([0, 620, 1600, 900], fill=(122, 154, 82))
    # 等距投影画部件盒: x右 z左下 y上
    def proj(x, y, z, ox, oy, s):
        return (ox + (x - z) * 0.866 * s, oy + (x + z) * 0.5 * s - y * s)
    def draw_box(p, ox, oy, s):
        sx, sy, sz = [v/2 for v in p["size"]]; x, y, z = p["pos"]
        base = tuple(int(p["color"][i:i+2], 16) for i in (0, 2, 4))
        faces = [([(x-sx,y+sy,z-sz),(x+sx,y+sy,z-sz),(x+sx,y+sy,z+sz),(x-sx,y+sy,z+sz)], 1.12),
                 ([(x-sx,y-sy,z+sz),(x+sx,y-sy,z+sz),(x+sx,y+sy,z+sz),(x-sx,y+sy,z+sz)], 0.92),
                 ([(x+sx,y-sy,z-sz),(x+sx,y-sy,z+sz),(x+sx,y+sy,z+sz),(x+sx,y+sy,z-sz)], 0.78)]
        for pts, f in faces:
            col = tuple(min(255, int(c*f)) for c in base)
            dr.polygon([proj(*q, ox, oy, s) for q in pts], fill=col, outline=(40,40,40))
    spots = [(300,620,26),(650,620,26),(950,640,34),(1150,660,34),
             (1350,680,60),(1450,680,60),(1500,690,60)]
    chosen = [models[0], models[4], models[8], models[9], models[10], models[11], models[14]]
    for m, (ox, oy, s) in zip(chosen, spots):
        for p in sorted(m["parts"], key=lambda p: p["pos"][1]):
            draw_box(p, ox, oy, s)
        dr.text((ox-30, oy+16), m["kind"], fill=(20,20,20))
    img.save(out)
    return out

if __name__ == "__main__":
    if len(sys.argv) >= 3 and sys.argv[1] == "preview":
        print(preview(Path(sys.argv[2])))
    else:
        models = all_models()
        print(json.dumps(dict(
            models=len(models),
            distinct_colors=len({p["color"] for m in models for p in m["parts"]}),
            errors=[e for m in models for e in validate(m)],
            parts={m["kind"]: len(m["parts"]) for m in models}),
            ensure_ascii=False, indent=1))
