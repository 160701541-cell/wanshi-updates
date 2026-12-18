# -*- coding: utf-8 -*-
"""
万世人物生产工具 · 真3D版 (Blender Python)
参数表 characters.json + seed 确定性抖动 -> 圆润分层人物几何
  头(球体细分+眼眉鼻嘴耳腮红/胡须) / 发型发饰(发髻/簪/步摇/草帽/儒巾/头巾/高马尾/双髻)
  躯干衣服分层(交领内衬/外袍lathe圆润/腰带/宽袖窄袖+手/裙摆或裤腿绑腿/鞋)
  职业装饰(背篓/锄头/香囊/玉佩/钱袋/书卷/弓箭/佩剑)
  布料纹样贴图(程序化生成PNG) + wear磨损(褪色/污渍/补丁/下摆脏)
导出真GLB(glTF PBR, baseColor贴图+roughness) + Blender Cycles 渲染样本。

跑法: blender -b --factory-startup -P blender_char_tool.py
环境变量: ONLY=绣娘 只生成一人(调试); QUICK=1 低采样小图快速预览(不导出GLB)
"""
import bpy, json, math, os, random, sys
from mathutils import Vector, Matrix
import numpy as np

ROOT = os.path.dirname(os.path.abspath(__file__))
PARAMS = os.path.join(ROOT, "characters.json")
GLB_DIR = os.path.expanduser("~/workspace/your_files/char-tool/glb")
RENDER_DIR = os.path.join(ROOT, "out", "render3d")
TEX_DIR = os.path.join(ROOT, "out", "textures3d")
ONLY = os.environ.get("ONLY", "")
QUICK = os.environ.get("QUICK", "") == "1"
for d in (GLB_DIR, RENDER_DIR, TEX_DIR):
    os.makedirs(d, exist_ok=True)

# ---------------------------------------------------------------- 颜色/材质
def hex_rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i+2], 16) / 255.0 for i in (0, 2, 4))

def srgb2lin(c):
    return tuple((v / 12.92) if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4 for v in c)

def jitter_color(c, rng, amt=0.04):
    return tuple(max(0.0, min(1.0, v + rng.uniform(-amt, amt))) for v in c)

MAT_CACHE = {}
def mat(name, color_hex=None, rough=0.85, tex_image=None, metallic=0.0):
    key = (name, color_hex, rough, tex_image.name if tex_image else None, metallic)
    if key in MAT_CACHE:
        return MAT_CACHE[key]
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    bsdf = m.node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Roughness"].default_value = rough
    bsdf.inputs["Metallic"].default_value = metallic
    if tex_image is not None:
        tex = m.node_tree.nodes.new("ShaderNodeTexImage")
        tex.image = tex_image
        m.node_tree.links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
    elif color_hex:
        bsdf.inputs["Base Color"].default_value = (*srgb2lin(hex_rgb(color_hex)), 1.0)
    MAT_CACHE[key] = m
    return m

# ---------------------------------------------------------------- 布料纹样贴图(程序化, wear磨损)
def make_fabric_texture(p, wear, rng):
    """512x512 RGB, y向上(v=0为下摆)。返回 bpy image 并落盘PNG。"""
    S = 512
    base = np.array(hex_rgb(p["palette"]["robe"]), dtype=np.float64)
    trim = np.array(hex_rgb(p["palette"]["trim"]), dtype=np.float64)
    yy, xx = np.mgrid[0:S, 0:S].astype(np.float64)
    img = np.ones((S, S, 3)) * base
    # 织纹
    weave = ((xx // 2 + yy // 2) % 2) * 0.035 - 0.017
    img += weave[..., None]
    pat = p.get("pattern", "plain")
    light = np.clip(base * 1.45 + 0.12, 0, 1)
    dark = base * 0.62
    accent = np.clip(trim * 1.05, 0, 1)

    def tile_dist(step, ox=0, oy=0):
        dx = ((xx + ox) % step) - step / 2
        dy = ((yy + oy) % step) - step / 2
        return np.sqrt(dx * dx + dy * dy), dx, dy

    if pat == "floral":
        d, dx, dy = tile_dist(86)
        ang = np.arctan2(dy, dx)
        petal = d < (13 + 7 * np.cos(5 * ang))
        img[petal] = light * 0.55 + accent * 0.45
        img[d < 5] = accent
        d2, _, _ = tile_dist(86, 43, 43)
        img[d2 < 4] = light
    elif pat == "cloud":
        d, dx, dy = tile_dist(104)
        ring = (np.abs(d - 26) < 4.5) & (dy > -8)
        img[ring] = accent * 0.7 + light * 0.3
        ring2 = (np.abs(d - 15) < 3.5) & (dy > -4)
        img[ring2] = light
        d2, dx2, dy2 = tile_dist(104, 52, 52)
        img[(np.abs(d2 - 18) < 4) & (dy2 > -6)] = accent * 0.6 + light * 0.4
    elif pat == "diamond":
        g = (np.abs(((xx + yy) % 56) - 28) < 2.6) | (np.abs(((xx - yy) % 56) - 28) < 2.6)
        img[g] = accent * 0.75 + light * 0.25
        d, _, _ = tile_dist(56)
        img[d < 4] = accent
    elif pat == "stripe":
        band = (xx % 72) < 26
        img[band] = dark * 0.6 + base * 0.4
        img[(xx % 72) < 3] = accent
    elif pat == "medallion":
        d, dx, dy = tile_dist(170)
        img[np.abs(d - 52) < 6] = accent
        img[np.abs(d - 38) < 3] = light
        ang = np.arctan2(dy, dx)
        img[(d < 30) & (np.cos(8 * ang) > 0.55)] = accent * 0.65 + light * 0.35
        img[d < 9] = accent
        d2, _, _ = tile_dist(170, 85, 85)
        img[np.abs(d2 - 20) < 4] = accent * 0.8
    elif pat == "dark_pattern":
        d, _, _ = tile_dist(48)
        img[d < 5] = dark
        g = (np.abs(((xx + yy) % 48) - 24) < 1.8)
        img[g] = base * 0.82
    elif pat == "patch":
        for _ in range(5):
            cx, cy = rng.uniform(40, S - 40), rng.uniform(40, S - 40)
            w, h = rng.uniform(46, 84), rng.uniform(40, 70)
            m = (np.abs(xx - cx) < w / 2) & (np.abs(yy - cy) < h / 2)
            img[m] = np.clip(base * rng.uniform(0.72, 1.28) + rng.uniform(-0.03, 0.06), 0, 1)
            edge = m & ((np.abs(xx - cx) > w / 2 - 3) | (np.abs(yy - cy) > h / 2 - 3))
            stitch = edge & (((xx + yy) // 7) % 2 == 0)
            img[stitch] = np.array([0.92, 0.88, 0.78])

    # ---- wear 磨损: 褪色 + 污渍 + 补丁 + 下摆脏
    if wear > 0.02:
        grey = img.mean(axis=2, keepdims=True) * np.array([1.02, 0.99, 0.92])
        img = img * (1 - wear * 0.42) + grey * (wear * 0.42)
        img = np.clip(img + wear * 0.055, 0, 1)          # 晒褪发白
        for _ in range(int(wear * 14)):                   # 污渍
            cx, cy = rng.uniform(0, S), rng.uniform(0, S * 0.75)
            r = rng.uniform(14, 52)
            d = np.sqrt((xx - cx) ** 2 + (yy - cy) ** 2)
            a = np.clip(1 - d / r, 0, 1) ** 2 * wear * 0.30
            img = img * (1 - a[..., None]) + np.array([0.36, 0.30, 0.22]) * a[..., None]
        if wear > 0.32:                                   # 针脚补丁
            for _ in range(2 if wear > 0.6 else 1):
                cx, cy = rng.uniform(70, S - 70), rng.uniform(50, S * 0.55)
                w, h = rng.uniform(52, 80), rng.uniform(44, 66)
                m = (np.abs(xx - cx) < w / 2) & (np.abs(yy - cy) < h / 2)
                img[m] = np.clip(base * 0.78 + 0.10, 0, 1)
                edge = m & ((np.abs(xx - cx) > w / 2 - 3.5) | (np.abs(yy - cy) > h / 2 - 3.5))
                img[edge & (((xx + yy) // 6) % 2 == 0)] = np.array([0.93, 0.89, 0.79])
        hem = np.clip(1 - yy / (S * 0.16), 0, 1) ** 1.5 * wear * 0.38   # 下摆泥脏
        img = img * (1 - hem[..., None]) + np.array([0.34, 0.28, 0.20]) * hem[..., None]

    img = np.clip(img, 0, 1)
    rgba = np.ones((S, S, 4), dtype=np.float32)
    rgba[..., :3] = img.astype(np.float32)
    name = f"fabric_seed{p['seed']}_{p['name']}"
    if name in bpy.data.images:
        bpy.data.images.remove(bpy.data.images[name])
    image = bpy.data.images.new(name, S, S, alpha=False)
    image.pixels = rgba.ravel().tolist()   # Blender像素原点左下, 与yy向上一致
    path = os.path.join(TEX_DIR, name + ".png")
    image.filepath_raw = path
    image.file_format = 'PNG'
    image.save()
    image.pack()
    return image

def wear_of(p, rng):
    wealth_base = {"赤贫": 1.0, "贫": 0.78, "中等": 0.42, "殷实": 0.22, "富户": 0.10}
    job_use = {"农户": 1.0, "猎户": 0.9, "农家女": 0.8, "行商": 0.45, "绣娘": 0.35,
               "读书人": 0.3, "落魄修士": 0.55}
    w = (0.55 * wealth_base.get(p["wealth"], 0.4)
         + 0.35 * job_use.get(p["job"], 0.4)
         + 0.10 * min(p["age"], 70) / 70
         + rng.uniform(-0.05, 0.05))
    return max(0.0, min(1.0, p.get("wear", w)))

# ---------------------------------------------------------------- 几何助手
COLL = None
def _finish(obj, material, smooth=True):
    if material:
        obj.data.materials.append(material)
    if smooth:
        for poly in obj.data.polygons:
            poly.use_smooth = True
    # 移入当前人物集合
    for c in list(obj.users_collection):
        c.objects.unlink(obj)
    COLL.objects.link(obj)
    return obj

def ellipsoid(name, loc, scale, material, seg=28, rings=18, rot=(0, 0, 0)):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=seg, ring_count=rings, radius=1.0, location=loc)
    o = bpy.context.object; o.name = name
    o.scale = scale; o.rotation_euler = rot
    return _finish(o, material)

def rounded_box(name, loc, scale, material, rot=(0, 0, 0), bevel=0.012):
    bpy.ops.mesh.primitive_cube_add(location=loc)
    o = bpy.context.object; o.name = name
    o.dimensions = (scale[0] * 2, scale[1] * 2, scale[2] * 2)
    o.rotation_euler = rot
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    bev = o.modifiers.new("bev", 'BEVEL')
    bev.width = min(bevel, min(scale) * 0.85); bev.segments = 3
    # 简单UV已由cube自带
    return _finish(o, material, smooth=True)

def torus(name, loc, major, minor, material, rot=(0, 0, 0), scale=(1, 1, 1)):
    bpy.ops.mesh.primitive_torus_add(major_radius=major, minor_radius=minor,
                                     major_segments=36, minor_segments=12, location=loc)
    o = bpy.context.object; o.name = name
    o.rotation_euler = rot; o.scale = scale
    return _finish(o, material)

def tube(name, p1, p2, r1, r2, material, caps=True, seg=20):
    """两点间锥台(可带球帽) —— 手臂/袖子/裤腿/发束/道具杆。"""
    p1, p2 = Vector(p1), Vector(p2)
    d = p2 - p1; length = d.length
    bpy.ops.mesh.primitive_cone_add(vertices=seg, radius1=r1, radius2=r2, depth=length,
                                    location=(p1 + p2) / 2)
    o = bpy.context.object; o.name = name
    o.rotation_mode = 'QUATERNION'
    o.rotation_quaternion = Vector((0, 0, 1)).rotation_difference(d.normalized())
    _finish(o, material)
    if caps:
        ellipsoid(name + "_capA", p1, (r1, r1, r1), material, seg=20, rings=12)
        ellipsoid(name + "_capB", p2, (r2, r2, r2), material, seg=20, rings=12)
    return o

def lathe(name, profile, material, loc=(0, 0, 0), scale=(1, 1, 1), seg=40, cap=True):
    """profile=[(r,z),...] 自下而上回转成圆润衣身/裙摆/帽。带UV(u绕圈,v沿剖面)。"""
    verts, faces, uvs = [], [], []
    n = len(profile)
    for j, (r, z) in enumerate(profile):
        for i in range(seg + 1):
            a = 2 * math.pi * i / seg
            verts.append((r * math.cos(a), r * math.sin(a), z))
            uvs.append((i / seg * 3.0, j / (n - 1) * 1.6))   # 纹样重复3圈
    for j in range(n - 1):
        for i in range(seg):
            a = j * (seg + 1) + i; b = a + 1; c = a + seg + 1; dd = c + 1
            faces.append((a, c, dd, b))
    if cap:
        for j, flip in ((0, True), (n - 1, False)):
            r, z = profile[j]
            if r < 1e-4:
                continue
            ci = len(verts); verts.append((0, 0, z)); uvs.append((0.5, j / (n - 1)))
            base = j * (seg + 1)
            for i in range(seg):
                faces.append((ci, base + i + 1, base + i) if flip else (ci, base + i, base + i + 1))
    me = bpy.data.meshes.new(name)
    me.from_pydata(verts, [], faces)
    me.update()
    uv = me.uv_layers.new(name="UVMap")
    for loop in me.loops:
        uv.data[loop.index].uv = uvs[loop.vertex_index]
    o = bpy.data.objects.new(name, me)
    o.location = loc; o.scale = scale
    COLL.objects.link(o)
    if material:
        me.materials.append(material)
    for poly in me.polygons:
        poly.use_smooth = True
    return o

def arc_tube(name, center, radius, a0, a1, r, material, plane='XZ', steps=14):
    pts = []
    for i in range(steps + 1):
        a = a0 + (a1 - a0) * i / steps
        if plane == 'XZ':
            pts.append(Vector(center) + Vector((radius * math.cos(a), 0, radius * math.sin(a))))
        else:  # YZ
            pts.append(Vector(center) + Vector((0, radius * math.cos(a), radius * math.sin(a))))
    for i in range(steps):
        tube(f"{name}_{i}", pts[i], pts[i + 1], r, r, material, caps=(i == 0), seg=10)
    return pts

# ---------------------------------------------------------------- 人物构建
SKIN = {"黝黑": "#8a5a3b", "白皙": "#f2c9a4", "中肤": "#d9a06b", "麦色": "#c98d54", "冷白": "#f0d0b8"}
BUILD_W = {"slim": 0.88, "normal": 1.0, "sturdy": 1.10, "plump": 1.24}

def build_character(p):
    global COLL
    rng = random.Random(p["seed"])
    wear = wear_of(p, rng)
    name = p["name"]
    COLL = bpy.data.collections.new(f"CHAR_{name}")
    bpy.context.scene.collection.children.link(COLL)

    female = p["gender"] == "女"
    H = (1.60 if female else 1.71)
    if p["age"] < 18: H *= 0.94
    if p["age"] > 60: H *= 0.955
    H += rng.uniform(-0.025, 0.025)
    W = BUILD_W.get(p["build"], 1.0) * rng.uniform(0.97, 1.03)
    pal = p["palette"]
    fabric_img = make_fabric_texture(p, wear, rng)
    m_robe = mat(f"{name}_robe", rough=0.88, tex_image=fabric_img)
    m_trim = mat(f"{name}_trim", pal["trim"], rough=0.8)
    m_belt = mat(f"{name}_belt", pal["belt"], rough=0.75)
    m_hair = mat(f"{name}_hair", pal["hair"], rough=0.62)
    m_skin = mat(f"{name}_skin", SKIN.get(p["skin"], "#d9a06b"), rough=0.58)
    m_dark = mat("dark", "#241a14", rough=0.5)
    m_white = mat("eye_white", "#f7f3ea", rough=0.35)
    m_lip = mat("lip", "#b0503f" if female else "#9a5a48", rough=0.55)
    m_blush = mat("blush", "#e88a72", rough=0.7)
    m_gold = mat("gold", "#d9a83c", rough=0.32, metallic=0.85)
    m_silver = mat("silver", "#cfd4d8", rough=0.3, metallic=0.85)
    m_jade = mat("jade", "#3f9a6a", rough=0.35)
    m_wood = mat("wood", "#7a5636", rough=0.85)
    m_bamboo = mat("bamboo", "#b08d4f", rough=0.85)
    m_straw = mat("straw", "#c9a85c", rough=0.95)
    m_leather = mat("leather", "#5d3d24", rough=0.8)
    m_steel = mat("steel", "#b9c2ca", rough=0.28, metallic=0.9)
    m_red = mat("red_string", "#c22e2e", rough=0.7)
    m_paper = mat("paper", "#efe6cf", rough=0.9)

    # 骨架尺寸(米)
    head_rz = H * 0.086
    face_w = {"方脸": 1.06, "瓜子脸": 0.86, "圆脸": 1.0, "长脸": 0.90, "圆润脸": 1.04}.get(p["face"], 1.0)
    head_rx = head_rz * 0.88 * face_w * rng.uniform(0.97, 1.03)
    head_ry = head_rz * 0.92
    head_cz = H - head_rz
    shoulder_z, waist_z, hip_z = H * 0.795, H * 0.575, H * 0.515
    ankle_z = H * 0.065
    clothing = p["clothing"]
    long_skirt = "长裙" in clothing
    long_robe = ("长袍" in clothing) or ("大袖" in clothing)
    wide_sleeve = ("大袖" in clothing) or ("长袍" in clothing) or long_skirt
    if "劲装" in clothing or "短打" in clothing or "短褐" in clothing:
        wide_sleeve = False

    # ---------- 腿/鞋(先建,裙摆可遮)
    shoe_col = {"草鞋": m_straw, "绣花鞋": mat(f"{name}_shoe", pal["robe"], rough=0.8),
                "皮靴": m_leather, "布鞋": mat("cloth_shoe", "#3c3630", rough=0.9),
                "草鞋绑腿": m_straw, "长靴": m_leather}.get(p["shoes"], m_leather)
    for s in (-1, 1):
        hip = (s * 0.088 * W, 0, hip_z)
        ank = (s * 0.098 * W, 0.005, ankle_z + 0.03)
        if not (long_skirt or long_robe):
            m_pants = mat(f"{name}_pants", pal["trim"] if p["wealth"] in ("贫",) else pal["belt"], rough=0.9)
            tube(f"裤腿{s}", hip, ank, 0.082 * W, 0.058 * W, m_pants)
            if "绑腿" in p["shoes"] or "绑腿" in clothing:
                for k in range(3):
                    z = ankle_z + 0.05 + k * 0.055
                    torus(f"绑腿{s}_{k}", (s * 0.098 * W, 0.004, z), 0.062 * W, 0.013, m_belt,
                          scale=(1, 1, 0.8))
        if "靴" in p["shoes"]:
            tube(f"靴筒{s}", (s * 0.098 * W, 0.004, ankle_z + 0.02),
                 (s * 0.098 * W, 0.004, ankle_z + 0.20), 0.066 * W, 0.072 * W, shoe_col)
        rounded_box(f"鞋{s}", (s * 0.098 * W, -0.045, 0.038), (0.052 * W, 0.105, 0.038), shoe_col,
                    bevel=0.02)
        # 翘头鞋尖
        rounded_box(f"鞋尖{s}", (s * 0.098 * W, -0.148, 0.055), (0.042 * W, 0.035, 0.022), shoe_col,
                    rot=(math.radians(-32), 0, 0), bevel=0.014)
        if p["shoes"] == "绣花鞋":
            ellipsoid(f"鞋花{s}", (s * 0.098 * W, -0.125, 0.078), (0.02, 0.02, 0.012), m_trim, seg=14, rings=10)

    # ---------- 裙摆 / 长袍下摆
    if long_skirt or long_robe:
        hem_z = ankle_z + 0.035
        hem_r = (0.265 if long_skirt else 0.245) * W
        prof = [(hem_r, hem_z), (hem_r * 0.94, hem_z + 0.10), (0.225 * W, hip_z - 0.06),
                (0.195 * W, waist_z - 0.02), (0.185 * W, waist_z + 0.05)]
        lathe("裙摆", prof, m_robe, scale=(1.10, 0.82, 1))
        # 裙摆下缘镶边
        torus("裙边", (0, 0, hem_z + 0.028), hem_r * 0.985, 0.014, m_trim, scale=(1.10, 0.82, 0.75))
        if long_skirt:  # 围裳/裙门前片
            panel_top, panel_bot = waist_z - 0.03, hem_z + 0.30
            rounded_box("裙门", (0, -0.188 * W, (panel_top + panel_bot) / 2),
                        (0.062 * W, 0.012, (panel_top - panel_bot) / 2), m_belt,
                        rot=(math.radians(-9), 0, 0), bevel=0.01)
            rounded_box("裙门边", (0, -0.222 * W, panel_bot + 0.020),
                        (0.062 * W, 0.010, 0.018), m_trim,
                        rot=(math.radians(-9), 0, 0), bevel=0.006)

    # ---------- 躯干外袍(圆润lathe, 椭圆截面)
    prof = [(0.205 * W, hip_z - 0.075), (0.20 * W, hip_z), (0.175 * W, waist_z),
            (0.19 * W, (waist_z + shoulder_z) / 2), (0.195 * W, shoulder_z - 0.03),
            (0.165 * W, shoulder_z + 0.035), (0.085 * W, shoulder_z + 0.075)]
    lathe("外袍躯干", prof, m_robe, scale=(1.13, 0.80, 1))
    # 肩部圆润垫
    for s in (-1, 1):
        ellipsoid(f"肩{s}", (s * 0.175 * W, 0, shoulder_z + 0.01), (0.085 * W, 0.075, 0.075), m_robe)

    # ---------- 交领内衬(V领两条斜襟 + 内衣三角)
    chest_y = -0.148 * W
    inner_col = m_trim if p["wealth"] not in ("贫", "赤贫") else mat("inner_plain", "#d8cdb4", rough=0.9)
    rounded_box("内衣", (0, chest_y + 0.012, shoulder_z - 0.045), (0.048 * W, 0.02, 0.058), inner_col,
                rot=(math.radians(10), 0, 0), bevel=0.012)
    for s in (-1, 1):
        rounded_box(f"交领{s}", (s * 0.046 * W, chest_y - 0.004, shoulder_z - 0.050),
                    (0.015, 0.011, 0.082), m_trim,
                    rot=(math.radians(8), 0, math.radians(s * 33)), bevel=0.008)
    torus("领口", (0, 0.01, shoulder_z + 0.062), 0.072 * W, 0.016, m_trim, scale=(1.05, 0.9, 0.8))

    # ---------- 腰带
    torus("腰带", (0, 0, waist_z + 0.012), 0.183 * W, 0.030 if "宽" in p["belt"] else 0.022,
          m_belt, scale=(1.13, 0.80, 0.95))
    if "草绳" in p["belt"]:
        torus("草绳2", (0, 0, waist_z - 0.022), 0.185 * W, 0.013, m_straw, scale=(1.13, 0.80, 0.9))
    rounded_box("带扣", (0, -0.152 * W, waist_z + 0.012), (0.034, 0.016, 0.026),
                m_gold if "玉" in p["belt"] or p["wealth"] == "富户" else m_belt, bevel=0.008)
    for s in (-1, 1):  # 垂带
        rounded_box(f"垂带{s}", (s * 0.045, -0.155 * W, waist_z - 0.085), (0.016, 0.008, 0.075),
                    m_belt, rot=(math.radians(4), 0, math.radians(s * 5)), bevel=0.006)

    # ---------- 手臂/袖子/手
    hand_pos = {}
    for s in (-1, 1):
        sh = Vector((s * 0.20 * W, 0, shoulder_z - 0.01))
        el = Vector((s * 0.285 * W, -0.015, waist_z + 0.075))
        wr = Vector((s * 0.305 * W, -0.045, hip_z + 0.005))
        if wide_sleeve:
            r_sh, r_el, r_wr = 0.082 * W, 0.098 * W, (0.125 if "大袖" in clothing else 0.105) * W
        else:
            r_sh, r_el, r_wr = 0.068 * W, 0.058 * W, 0.048 * W
        tube(f"袖上{s}", sh, el, r_sh, r_el, m_robe)
        tube(f"袖下{s}", el, wr, r_el, r_wr, m_robe)
        # 袖口镶边
        d = (wr - el).normalized()
        cuff = wr + d * 0.012
        t = torus(f"袖口{s}", cuff, r_wr * 0.97, 0.014, m_trim)
        t.rotation_mode = 'QUATERNION'
        t.rotation_quaternion = Vector((0, 0, 1)).rotation_difference(d)
        hand = wr + d * (0.075 if wide_sleeve else 0.06)
        hand_pos[s] = hand
        ellipsoid(f"手{s}", hand, (0.034, 0.030, 0.052), m_skin, seg=18, rings=12,
                   rot=(math.radians(18), 0, math.radians(s * -8)))
        ellipsoid(f"拇指{s}", hand + Vector((-s * 0.028, -0.018, -0.012)), (0.012, 0.012, 0.026),
                   m_skin, seg=12, rings=8, rot=(0, 0, math.radians(s * 24)))

    # ---------- 脖子/头/脸
    tube("脖子", (0, 0, shoulder_z + 0.03), (0, 0, head_cz - head_rz * 0.55),
         0.045 * W, 0.042 * W, m_skin, caps=False)
    ellipsoid("头", (0, 0, head_cz), (head_rx, head_ry, head_rz), m_skin, seg=36, rings=24)
    # 下颌/下巴微收(瓜子脸更明显)
    chin_k = 0.72 if p["face"] == "瓜子脸" else 0.85
    ellipsoid("下巴", (0, -head_ry * 0.18, head_cz - head_rz * 0.78),
              (head_rx * chin_k, head_ry * 0.78, head_rz * 0.42), m_skin, seg=24, rings=16)
    for s in (-1, 1):
        ellipsoid(f"耳{s}", (s * head_rx * 0.99, 0.005, head_cz - 0.005),
                  (0.016, 0.026, 0.034), m_skin, seg=16, rings=12)
        # 眼: 眼白+虹膜+高光
        ex, ey, ez = s * head_rx * 0.38, -head_ry * 0.90, head_cz + head_rz * 0.10
        ellipsoid(f"眼白{s}", (ex, ey, ez), (0.019, 0.010, 0.0135), m_white, seg=18, rings=12)
        ellipsoid(f"虹膜{s}", (ex, ey - 0.0075, ez), (0.0095, 0.006, 0.0095), m_dark, seg=16, rings=12)
        ellipsoid(f"眼光{s}", (ex + 0.004, ey - 0.012, ez + 0.005), (0.0032, 0.0025, 0.0032),
                  mat("highlight", "#ffffff", rough=0.2), seg=10, rings=8)
        # 眉: 压扁圆环埋入额头只露弧
        brow = torus(f"眉{s}", (ex, -head_ry * 0.84, ez + head_rz * 0.34), 0.020, 0.0040, m_hair,
                     rot=(math.radians(90), 0, math.radians(s * 4)), scale=(1.3, 1, 0.5))
        if female or p["age"] < 20:  # 腮红
            ellipsoid(f"腮红{s}", (s * head_rx * 0.58, -head_ry * 0.80, head_cz - head_rz * 0.22),
                      (0.024, 0.008, 0.015), m_blush, seg=16, rings=10)
        if female and p["wealth"] in ("殷实", "富户"):  # 耳坠
            ellipsoid(f"耳坠{s}", (s * head_rx * 1.0, 0.005, head_cz - 0.062),
                      (0.009, 0.009, 0.016), m_jade if p["wealth"] == "殷实" else m_gold, seg=12, rings=10)
    # 鼻/嘴
    ellipsoid("鼻", (0, -head_ry * 0.97, head_cz - head_rz * 0.16), (0.013, 0.016, 0.022), m_skin,
              seg=16, rings=12)
    torus("嘴", (0, -head_ry * 0.80, head_cz - head_rz * 0.40), 0.016, 0.0042, m_lip,
          rot=(math.radians(90), 0, 0), scale=(1.25, 1, 0.45))
    if p["age"] >= 55 and not female:  # 胡须
        m_beard = mat(f"{name}_beard", pal["hair"], rough=0.9)
        ellipsoid("胡须", (0, -head_ry * 0.55, head_cz - head_rz * 0.86),
                  (head_rx * 0.62, head_ry * 0.55, head_rz * 0.55), m_beard, seg=22, rings=16)
        for s in (-1, 1):
            ellipsoid(f"八字胡{s}", (s * 0.026, -head_ry * 0.90, head_cz - head_rz * 0.40),
                      (0.026, 0.010, 0.009), m_beard, seg=14, rings=10,
                      rot=(0, 0, math.radians(s * -18)))

    # ---------- 头发基底 + 发型
    hair = p["hair"]
    ellipsoid("发盖", (0, head_ry * 0.30, head_cz + head_rz * 0.34),
              (head_rx * 1.07, head_ry * 1.06, head_rz * 1.02), m_hair, seg=32, rings=22)
    if female:  # 两侧垂发+后发
        for s in (-1, 1):
            ellipsoid(f"侧发{s}", (s * head_rx * 0.92, head_ry * 0.28, head_cz - head_rz * 0.35),
                      (0.030, 0.045, head_rz * 0.85), m_hair, seg=18, rings=12)
        ellipsoid("后发", (0, head_ry * 0.82, head_cz - head_rz * 0.30),
                  (head_rx * 0.92, 0.045, head_rz * 0.95), m_hair, seg=24, rings=16)
    bun_pos = None
    if "双髻" in hair:
        for s in (-1, 1):
            bp = (s * head_rx * 0.78, head_ry * 0.10, head_cz + head_rz * 0.92)
            ellipsoid(f"双髻{s}", bp, (0.042, 0.042, 0.042), m_hair, seg=20, rings=14)
            torus(f"红头绳{s}", bp, 0.040, 0.009, m_red, rot=(math.radians(90), 0, 0))
    elif "高马尾" in hair:
        base = Vector((0, head_ry * 0.55, head_cz + head_rz * 0.95))
        ellipsoid("马尾根", base, (0.045, 0.045, 0.05), m_hair, seg=18, rings=12)
        pts = [base, base + Vector((0, 0.10, 0.045)), base + Vector((0, 0.155, -0.06)),
               base + Vector((0, 0.165, -0.24)), base + Vector((0, 0.15, -0.42))]
        for i in range(len(pts) - 1):
            tube(f"马尾{i}", pts[i], pts[i + 1], 0.042 - i * 0.007, 0.035 - i * 0.007, m_hair)
        torus("发带", base + Vector((0, 0.015, 0.01)), 0.047, 0.011, m_trim,
              rot=(math.radians(72), 0, 0))
        for s in (-1, 1):  # 鬓角长发
            tube(f"鬓发{s}", (s * head_rx * 0.88, -head_ry * 0.25, head_cz + head_rz * 0.35),
                 (s * head_rx * 0.95, -head_ry * 0.10, head_cz - head_rz * 0.85),
                 0.016, 0.010, m_hair)
    elif "高髻" in hair:
        bun_pos = (0, head_ry * 0.30, head_cz + head_rz * 1.18)
        ellipsoid("高髻", bun_pos, (0.062, 0.058, 0.075), m_hair, seg=24, rings=16)
        torus("髻底", (0, head_ry * 0.28, head_cz + head_rz * 0.92), 0.058, 0.014, m_hair,
              rot=(math.radians(18), 0, 0))
    elif "盘发" in hair:
        bun_pos = (0, head_ry * 0.62, head_cz + head_rz * 0.78)
        ellipsoid("盘发髻", bun_pos, (0.058, 0.052, 0.058), m_hair, seg=24, rings=16)
    else:  # 发髻/束发
        bun_pos = (0, head_ry * 0.42, head_cz + head_rz * 1.02)
        ellipsoid("发髻", bun_pos, (0.046, 0.046, 0.05), m_hair, seg=22, rings=16)
        torus("束发带", (0, head_ry * 0.40, head_cz + head_rz * 0.88), 0.046, 0.010,
              m_belt if not female else m_red, rot=(math.radians(22), 0, 0))

    # ---------- 发饰
    acc = p["hair_accessory"]
    if "草帽" in acc:
        lathe("草帽", [(0.005, 0.085), (0.075, 0.075), (0.115, 0.035), (0.20, 0.004), (0.225, -0.012)],
              m_straw, loc=(0, head_ry * 0.12, head_cz + head_rz * 0.78), scale=(1, 1, 1), seg=36)
        torus("帽带", (0, head_ry * 0.12, head_cz + head_rz * 0.80), 0.118, 0.010, m_belt)
    if "儒巾" in acc:
        rounded_box("儒巾", (0, head_ry * 0.22, head_cz + head_rz * 0.86),
                    (head_rx * 0.98, head_ry * 0.95, head_rz * 0.52),
                    mat("rujin", "#2e2a33", rough=0.85), bevel=0.03)
        for s in (-1, 1):  # 巾后垂带
            rounded_box(f"巾带{s}", (s * 0.045, head_ry * 1.02, head_cz + head_rz * 0.35),
                        (0.026, 0.010, 0.11), mat("rujin", "#2e2a33", rough=0.85),
                        rot=(math.radians(-6), 0, math.radians(s * 6)), bevel=0.008)
    if "头巾" in acc:
        ellipsoid("头巾", (0, head_ry * 0.16, head_cz + head_rz * 0.34),
                  (head_rx * 1.12, head_ry * 1.10, head_rz * 0.92),
                  mat(f"{name}_scarf", pal["trim"], rough=0.9), seg=28, rings=18)
        ellipsoid("巾结", (head_rx * 0.95, head_ry * 0.35, head_cz + head_rz * 0.45),
                  (0.026, 0.026, 0.026), mat(f"{name}_scarf", pal["trim"], rough=0.9), seg=14, rings=10)
        rounded_box("巾尾", (head_rx * 1.02, head_ry * 0.55, head_cz - head_rz * 0.1),
                    (0.024, 0.009, 0.10), mat(f"{name}_scarf", pal["trim"], rough=0.9),
                    rot=(math.radians(-8), 0, math.radians(-10)), bevel=0.007)
    if bun_pos and ("簪" in acc or "钗" in acc):
        pin_mat = m_gold if "金" in acc else (m_jade if "玉" in acc else m_silver)
        bp = Vector(bun_pos)
        tube("发簪", bp + Vector((-0.115, 0.01, 0.028)), bp + Vector((0.105, -0.01, 0.045)),
             0.006, 0.0035, pin_mat, caps=False, seg=10)
        ellipsoid("簪头", bp + Vector((-0.125, 0.012, 0.026)), (0.017, 0.017, 0.017), pin_mat,
                   seg=14, rings=10)
        if "步摇" in acc:  # 垂珠链
            for k in range(4):
                ellipsoid(f"步摇珠{k}", bp + Vector((-0.125 - 0.004 * k, 0.012, -0.005 - 0.030 * k)),
                          (0.0085, 0.0085, 0.0085), m_jade if k % 2 else m_gold, seg=12, rings=10)
            ellipsoid("步摇坠", bp + Vector((-0.14, 0.012, -0.145)), (0.013, 0.006, 0.022),
                      m_gold, seg=14, rings=10)
    if "绢花" in acc and bun_pos:
        bp = Vector(bun_pos) + Vector((0.075, -0.035, 0.045))
        for k in range(5):
            a = 2 * math.pi * k / 5
            ellipsoid(f"绢花瓣{k}", bp + Vector((0.020 * math.cos(a), -0.006, 0.020 * math.sin(a))),
                      (0.016, 0.008, 0.016), mat("flower_pink", "#e88ca0", rough=0.8), seg=12, rings=8)
        ellipsoid("绢花心", bp + Vector((0, -0.010, 0)), (0.010, 0.008, 0.010),
                  mat("flower_core", "#e8b83c", rough=0.8), seg=12, rings=8)

    # ---------- 职业装饰
    deco = p["decorations"]
    if "背篓" in deco:
        bk_z = (waist_z + shoulder_z) / 2
        lathe("背篓", [(0.105, -0.17), (0.125, -0.06), (0.145, 0.08), (0.155, 0.16)],
              m_bamboo, loc=(0, 0.205 * W, bk_z), scale=(1.05, 0.78, 1), seg=28)
        torus("篓口", (0, 0.205 * W, bk_z + 0.16), 0.153, 0.013, m_wood, scale=(1.05, 0.78, 0.8))
        for k in range(3):  # 编织横纹
            torus(f"篓纹{k}", (0, 0.205 * W, bk_z - 0.09 + k * 0.09), 0.128 + k * 0.011, 0.006,
                  m_wood, scale=(1.05, 0.78, 0.8))
        for s in (-1, 1):  # 肩带
            tube(f"篓带{s}", (s * 0.10 * W, 0.14, shoulder_z + 0.03),
                 (s * 0.11 * W, -0.125 * W, waist_z + 0.10), 0.014, 0.014, m_leather, caps=False, seg=10)
        # 篓里柴草/菜
        ellipsoid("篓中物", (0.02, 0.205 * W, bk_z + 0.175), (0.11, 0.085, 0.045),
                  mat("greens", "#5d7a3a", rough=0.95), seg=18, rings=12)
    if "锄头" in deco:
        tube("锄柄", (-0.16, 0.17, hip_z - 0.05), (0.14, 0.20, shoulder_z + 0.28),
             0.016, 0.014, m_wood, seg=12)
        rounded_box("锄刃", (0.17, 0.20, shoulder_z + 0.30), (0.075, 0.012, 0.045), m_steel,
                    rot=(0, 0, math.radians(-38)), bevel=0.006)
    if "弓箭" in deco:
        arc_tube("弓", (-0.10, 0.20, (waist_z + shoulder_z) / 2), 0.34,
                 math.radians(-62), math.radians(62), 0.013, m_wood, plane='YZ')
        tube("弓弦", (-0.10, 0.20 + 0.34 * math.cos(math.radians(62)),
                      (waist_z + shoulder_z) / 2 + 0.34 * math.sin(math.radians(62))),
             (-0.10, 0.20 + 0.34 * math.cos(math.radians(62)),
              (waist_z + shoulder_z) / 2 - 0.34 * math.sin(math.radians(62))),
             0.0028, 0.0028, m_paper, caps=False, seg=6)
        tube("箭壶", (0.13, 0.185, waist_z - 0.02), (0.16, 0.20, shoulder_z + 0.02),
             0.045, 0.05, m_leather, seg=16)
        for k in range(3):
            off = Vector(((k - 1) * 0.022, 0, 0))
            tube(f"箭杆{k}", Vector((0.16, 0.20, shoulder_z)) + off,
                 Vector((0.175, 0.215, shoulder_z + 0.20)) + off, 0.004, 0.004, m_bamboo,
                 caps=False, seg=8)
            ellipsoid(f"箭羽{k}", Vector((0.175, 0.215, shoulder_z + 0.185)) + off,
                      (0.016, 0.004, 0.028), mat("fletch", "#d8d2c4", rough=0.9), seg=10, rings=8)
    if "佩剑" in deco:
        top = Vector((-0.185 * W, -0.055, waist_z + 0.045))
        tip = Vector((-0.30 * W, 0.045, hip_z - 0.30))
        tube("剑鞘", top, tip, 0.026, 0.018, mat("scabbard", "#26303c", rough=0.55), seg=14)
        d = (top - tip).normalized()
        tube("剑柄", top, top + d * 0.115, 0.015, 0.013, m_leather, seg=12)
        guard = torus("剑格", top + d * 0.008, 0.032, 0.008, m_gold)
        guard.rotation_mode = 'QUATERNION'
        guard.rotation_quaternion = Vector((0, 0, 1)).rotation_difference(d)
        ellipsoid("剑首", top + d * 0.125, (0.016, 0.016, 0.016), m_gold, seg=12, rings=10)
        ellipsoid("剑穗", top + d * 0.10 + Vector((0, 0, -0.055)), (0.014, 0.014, 0.045),
                   m_red, seg=12, rings=10)
    if "书卷" in deco:
        hp = hand_pos[1]
        rounded_box("书卷", hp + Vector((0.01, -0.035, 0.01)), (0.075, 0.022, 0.105),
                    mat("book_cover", "#4a5d6e", rough=0.85),
                    rot=(math.radians(-14), 0, math.radians(-10)), bevel=0.008)
        rounded_box("书页", hp + Vector((0.012, -0.052, 0.012)), (0.066, 0.008, 0.096), m_paper,
                    rot=(math.radians(-14), 0, math.radians(-10)), bevel=0.004)
    if "香囊" in deco:
        sp = Vector((0.13 * W, -0.155 * W, waist_z - 0.055))
        ellipsoid("香囊", sp, (0.034, 0.022, 0.042), mat(f"{name}_sachet", pal["belt"], rough=0.85),
                  seg=18, rings=12)
        torus("香囊口", sp + Vector((0, 0, 0.042)), 0.016, 0.007, m_red)
        tube("香囊绳", sp + Vector((0, 0, 0.045)), Vector((0.10 * W, -0.14 * W, waist_z + 0.02)),
             0.004, 0.004, m_red, caps=False, seg=8)
        ellipsoid("香囊穗", sp + Vector((0, 0, -0.075)), (0.013, 0.013, 0.038), m_red, seg=12, rings=10)
    if "玉佩" in deco:
        jp = Vector((-0.125 * W, -0.165 * W, waist_z - 0.06))
        torus("玉佩", jp, 0.027, 0.0095, m_jade, rot=(math.radians(90), 0, 0))
        tube("玉佩绳", jp + Vector((0, 0, 0.03)), Vector((-0.09 * W, -0.145 * W, waist_z + 0.02)),
             0.0038, 0.0038, m_red, caps=False, seg=8)
        ellipsoid("玉佩穗", jp + Vector((0, 0, -0.065)), (0.011, 0.011, 0.034),
                  mat("tassel_teal", "#3f7d74", rough=0.85), seg=12, rings=10)
    if "钱袋" in deco:
        mp = Vector((0.165 * W, -0.085 * W, waist_z - 0.065))
        ellipsoid("钱袋", mp, (0.052, 0.045, 0.058), mat("money_bag", "#8c6a3c", rough=0.9),
                  seg=20, rings=14)
        torus("钱袋口", mp + Vector((0, 0, 0.055)), 0.024, 0.009, m_leather)
        ellipsoid("钱袋结", mp + Vector((0, 0, 0.078)), (0.020, 0.018, 0.022),
                  mat("money_bag", "#8c6a3c", rough=0.9), seg=14, rings=10)

    info = {"name": name, "seed": p["seed"], "height_m": round(H, 3), "wear": round(wear, 3),
            "collection": COLL.name, "objects": len(COLL.objects)}
    print(f"[CHAR] {name} H={H:.2f} wear={wear:.2f} objects={len(COLL.objects)}")
    return info

# ---------------------------------------------------------------- 场景/渲染
def setup_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    sc.render.engine = 'CYCLES'
    sc.cycles.samples = 24 if QUICK else 64
    sc.cycles.use_adaptive_sampling = True
    sc.cycles.adaptive_threshold = 0.03
    sc.cycles.use_denoising = True
    sc.cycles.device = 'CPU'
    sc.view_settings.view_transform = 'Standard'   # 颜色饱和, 不走AgX的灰
    sc.view_settings.exposure = 0.15
    # 世界: 天空渐变
    world = bpy.data.worlds.new("World"); sc.world = world
    world.use_nodes = True
    nt = world.node_tree
    bg = nt.nodes["Background"]
    grad = nt.nodes.new("ShaderNodeTexGradient")
    ramp = nt.nodes.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements[0].position = 0.485
    ramp.color_ramp.elements[0].color = (*srgb2lin(hex_rgb("#dfe8dd")), 1)
    ramp.color_ramp.elements[1].position = 0.56
    ramp.color_ramp.elements[1].color = (*srgb2lin(hex_rgb("#7fb2d9")), 1)
    coord = nt.nodes.new("ShaderNodeTexCoord")
    nt.links.new(coord.outputs["Generated"], grad.inputs["Vector"])
    nt.links.new(grad.outputs["Color"], ramp.inputs["Fac"])
    nt.links.new(ramp.outputs["Color"], bg.inputs["Color"])
    bg.inputs["Strength"].default_value = 0.85
    # 地面
    bpy.ops.mesh.primitive_plane_add(size=60, location=(0, 0, 0))
    ground = bpy.context.object; ground.name = "地面"
    ground.data.materials.append(mat("ground", "#7d9a58", rough=1.0))
    # 石板路(人物脚下)
    bpy.ops.mesh.primitive_plane_add(size=1, location=(0, -0.1, 0.004))
    road = bpy.context.object; road.name = "石板路"
    road.scale = (7.5, 0.95, 1)
    road.data.materials.append(mat("stone_road", "#b8ab90", rough=0.95))
    # 太阳 + 补光
    sun_data = bpy.data.lights.new("Sun", 'SUN')
    sun_data.energy = 3.6; sun_data.angle = 0.06
    sun_data.color = (1.0, 0.94, 0.84)
    sun = bpy.data.objects.new("Sun", sun_data)
    sun.rotation_euler = (math.radians(52), math.radians(8), math.radians(-38))
    sc.collection.objects.link(sun)
    fill_data = bpy.data.lights.new("Fill", 'AREA')
    fill_data.energy = 260; fill_data.shape = 'DISK'; fill_data.size = 6
    fill = bpy.data.objects.new("Fill", fill_data)
    fill.location = (0, -7, 4.5)
    fill.rotation_euler = (math.radians(62), 0, 0)
    sc.collection.objects.link(fill)
    cam_data = bpy.data.cameras.new("Cam"); cam_data.lens = 42
    cam = bpy.data.objects.new("Cam", cam_data)
    sc.collection.objects.link(cam)
    sc.camera = cam
    return sc, cam

def look_at(cam, loc, target):
    cam.location = loc
    d = Vector(target) - Vector(loc)
    cam.rotation_euler = d.to_track_quat('-Z', 'Y').to_euler()

def render_to(sc, path, res_x, res_y):
    sc.render.resolution_x = res_x; sc.render.resolution_y = res_y
    sc.render.resolution_percentage = 100
    sc.render.filepath = path
    sc.render.image_settings.file_format = 'PNG'
    bpy.ops.render.render(write_still=True)
    print(f"[RENDER] {path} {res_x}x{res_y}")

def tri_count(coll):
    dg = bpy.context.evaluated_depsgraph_get()
    total = 0
    for o in coll.objects:
        if o.type != 'MESH':
            continue
        ev = o.evaluated_get(dg)
        me = ev.to_mesh()
        me.calc_loop_triangles()
        total += len(me.loop_triangles)
        ev.to_mesh_clear()
    return total

def main():
    with open(PARAMS, encoding="utf-8") as f:
        data = json.load(f)
    chars = data["characters"]
    if ONLY:
        chars = [c for c in chars if c["name"] == ONLY]
    sc, cam = setup_scene()
    infos, colls = [], {}
    spacing = 0.92
    x0 = -spacing * (len(chars) - 1) / 2
    for i, p in enumerate(chars):
        info = build_character(p)
        coll = bpy.data.collections[info["collection"]]
        colls[p["name"]] = coll
        for o in coll.objects:      # 并排站位(导出GLB前移回原点)
            o.location.x += x0 + i * spacing
        info["x"] = x0 + i * spacing
        infos.append(info)

    # ---- 导出GLB(每人移回原点单独导出)
    if not QUICK:
        for info in infos:
            coll = colls[info["name"]]
            for o in coll.objects:
                o.location.x -= info["x"]
            bpy.ops.object.select_all(action='DESELECT')
            for o in coll.objects:
                o.select_set(True)
            bpy.context.view_layer.objects.active = list(coll.objects)[0]
            path = os.path.join(GLB_DIR, f"{info['name']}.glb")
            bpy.ops.export_scene.gltf(filepath=path, export_format='GLB', use_selection=True,
                                      export_apply=True, export_yup=True,
                                      export_image_format='AUTO')
            info["glb"] = path
            info["glb_bytes"] = os.path.getsize(path)
            info["tris"] = tri_count(coll)
            for o in coll.objects:
                o.location.x += info["x"]
            print(f"[GLB] {path} {info['glb_bytes']}B tris={info['tris']}")

    # ---- 渲染: 8人并排正面
    total_w = max(spacing * (len(chars) - 1) + 1.1, 3.6)
    look_at(cam, (0, -total_w * 0.98, 1.12), (0, 0, 0.86))
    render_to(sc, os.path.join(RENDER_DIR, "row_front.png"),
              640 if QUICK else 2560, 420 if QUICK else 1020)

    if not QUICK:
        # ---- 至少1人四角度: 选绣娘(发饰/裙/香囊玉佩齐全); 隐藏其他人
        hero_name = "绣娘" if "绣娘" in colls else infos[0]["name"]
        hero = next(i for i in infos if i["name"] == hero_name)
        for info in infos:
            hide = info["name"] != hero_name
            for o in colls[info["name"]].objects:
                o.hide_render = hide
        hx, hh = hero["x"], hero["height_m"]
        views = {
            "hero_front": ((hx, -3.1, 1.02), (hx, 0, 0.84)),
            "hero_side":  ((hx + 3.1, -0.15, 1.02), (hx, 0, 0.84)),
            "hero_back":  ((hx, 3.1, 1.05), (hx, 0, 0.84)),
            "hero_top":   ((hx, -1.55, 3.35), (hx, 0, 0.55)),
        }
        for vn, (loc, tgt) in views.items():
            look_at(cam, loc, tgt)
            render_to(sc, os.path.join(RENDER_DIR, vn + ".png"), 760, 940)
        # ---- 脸部+衣服近看特写(富户夫人: 步摇/大袖/纹样; 没有则用hero)
        close_name = "富户夫人" if "富户夫人" in colls else hero_name
        close = next(i for i in infos if i["name"] == close_name)
        for info in infos:
            hide = info["name"] != close_name
            for o in colls[info["name"]].objects:
                o.hide_render = hide
        cx, ch = close["x"], close["height_m"]
        look_at(cam, (cx + 0.34, -1.02, ch * 0.93), (cx, 0, ch * 0.80))
        render_to(sc, os.path.join(RENDER_DIR, "closeup.png"), 980, 980)
        for info in infos:
            for o in colls[info["name"]].objects:
                o.hide_render = False

    with open(os.path.join(RENDER_DIR, "stats3d.json"), "w", encoding="utf-8") as f:
        json.dump({"characters": infos}, f, ensure_ascii=False, indent=1)
    print("[DONE]", json.dumps(infos, ensure_ascii=False))

if __name__ == "__main__":
    main()
