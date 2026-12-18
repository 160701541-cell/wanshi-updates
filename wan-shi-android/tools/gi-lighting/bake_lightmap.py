"""静态 GI 烘焙生产工具：AO + 一次反弹（解析半球遮挡）。

输入：建筑/摊位 AABB 列表 JSON [{min:[x,y,z],max:[x,y,z]}]（图纸生成器产出）
     + 待烘焙采样点 [{pos:[x,y,z],normal:[x,y,z]}]（顶点或 lightmap texel）
输出：每点烘焙乘子 RGB = AO * (天空色*天顶权重 + 地面反弹色*地平权重)
     写入顶点色乘子（现阶段）或 lightmap 图集（UV2 就绪后，规格见
     GlobalIllumination.BAKE_LIGHTMAP：8px/m、2048 图集）。

原理：对每点在法线半球撒 N 个余弦加权方向，射线与 AABB 求交，
未遮挡比例 = AO；遮挡方向按高度分天空/地面反弹 tint。
确定性种子，批量可复跑；改强度只改 BakeSpec 参数。
用法: python3 bake_lightmap.py --sample  # 生成样本街道烘焙热力图+统计
"""
import argparse, json, math, os, random

SKY_TINT = (0.75, 0.82, 0.95)
GROUND_TINT = (0.45, 0.38, 0.28)
AO_RADIUS = 7.0
AO_STRENGTH = 0.85
BOUNCE = 0.35


def ray_aabb(o, d, mn, mx, tmax):
    t0, t1 = 0.0, tmax
    for i in range(3):
        if abs(d[i]) < 1e-9:
            if o[i] < mn[i] or o[i] > mx[i]:
                return False
        else:
            inv = 1.0 / d[i]
            ta, tb = (mn[i] - o[i]) * inv, (mx[i] - o[i]) * inv
            if ta > tb:
                ta, tb = tb, ta
            t0, t1 = max(t0, ta), min(t1, tb)
            if t0 > t1:
                return False
    return True


def bake_point(pos, normal, aabbs, dirs):
    # 法线半球基
    n = normal
    up = (0, 0, 1) if abs(n[2]) < 0.9 else (1, 0, 0)
    tx = (up[1] * n[2] - up[2] * n[1], up[2] * n[0] - up[0] * n[2], up[0] * n[1] - up[1] * n[0])
    tl = math.sqrt(sum(c * c for c in tx)) or 1
    tx = tuple(c / tl for c in tx)
    ty = (n[1] * tx[2] - n[2] * tx[1], n[2] * tx[0] - n[0] * tx[2], n[0] * tx[1] - n[1] * tx[0])
    origin = tuple(pos[i] + n[i] * 0.03 for i in range(3))
    open_w = sky_w = gnd_w = total = 0.0
    for (u, v, w) in dirs:  # 余弦加权半球样本 (x,y,z) z=法线向
        d = tuple(tx[i] * u + ty[i] * v + n[i] * w for i in range(3))
        weight = w
        total += weight
        blocked = any(ray_aabb(origin, d, a["min"], a["max"], AO_RADIUS) for a in aabbs)
        if not blocked:
            open_w += weight
            if d[2] > 0.25:
                sky_w += weight
            else:
                gnd_w += weight
    ao = open_w / total if total else 1.0
    ao = 1.0 - AO_STRENGTH * (1.0 - ao)
    sky_f = sky_w / total if total else 0
    gnd_f = gnd_w / total if total else 0
    rgb = tuple(
        max(0.08, min(1.15, ao * (0.55 + BOUNCE * (SKY_TINT[i] * sky_f * 1.6 + GROUND_TINT[i] * gnd_f * 1.2))))
        for i in range(3))
    return ao, rgb


def hemisphere_dirs(n=64, seed=42):
    rng = random.Random(seed)
    dirs = []
    for _ in range(n):
        r = math.sqrt(rng.random())
        th = rng.random() * 2 * math.pi
        dirs.append((r * math.cos(th), r * math.sin(th), math.sqrt(max(0.0, 1 - r * r))))
    return dirs


def sample_street():
    """样本：一条街两侧建筑 + 地面网格采样，输出热力图与统计。"""
    aabbs = []
    for i, x in enumerate(range(-30, 31, 12)):
        aabbs.append({"min": [x - 4, 6, 0], "max": [x + 4, 12, 5 + (i % 3)]})
        aabbs.append({"min": [x - 4, -12, 0], "max": [x + 4, -6, 4 + (i % 2) * 2]})
    dirs = hemisphere_dirs()
    pts = []
    for gx in range(-34, 35, 2):
        for gy in range(-14, 15, 2):
            if any(a["min"][0] <= gx <= a["max"][0] and a["min"][1] <= gy <= a["max"][1] for a in aabbs):
                continue
            ao, rgb = bake_point((gx, gy, 0.0), (0, 0, 1), aabbs, dirs)
            pts.append({"x": gx, "y": gy, "ao": round(ao, 3), "rgb": [round(c, 3) for c in rgb]})
    outdir = os.path.join(os.path.dirname(__file__), "..", "generated")
    os.makedirs(outdir, exist_ok=True)
    with open(os.path.join(outdir, "bake-sample.json"), "w") as f:
        json.dump({"aabbs": aabbs, "points": pts}, f)
    aos = [p["ao"] for p in pts]
    print(f"bake sample: {len(pts)} pts, AO min={min(aos):.3f} mean={sum(aos)/len(aos):.3f} max={max(aos):.3f}")
    # 热力图
    from PIL import Image, ImageDraw
    W, H, S = 720, 320, 9
    img = Image.new("RGB", (W, H), (30, 30, 36))
    dr = ImageDraw.Draw(img)
    for a in aabbs:
        dr.rectangle([W/2 + a["min"][0]*S, H/2 - a["max"][1]*S,
                      W/2 + a["max"][0]*S, H/2 - a["min"][1]*S], fill=(120, 110, 100))
    for p in pts:
        c = tuple(int(v * 255) for v in p["rgb"])
        x, y = W/2 + p["x"]*S, H/2 - p["y"]*S
        dr.ellipse([x-5, y-5, x+5, y+5], fill=c)
    dr.text((10, 8), "Baked AO+bounce multiplier (street ground, dark=occluded corners)", fill=(255, 255, 255))
    path = os.path.expanduser("~/workspace/your_files/gi-lighting/bake-ao-sample.png")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)
    print("wrote", path)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--sample", action="store_true")
    args = ap.parse_args()
    if args.sample:
        sample_street()
