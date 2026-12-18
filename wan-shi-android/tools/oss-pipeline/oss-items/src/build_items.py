#!/usr/bin/env python3
"""万世物品批量管线: params.json 参数表+种子 -> bpy 参数化结构件 + GN_Wear 几何节点磨损
-> GLB (PBR 贴图内嵌, CC0 源) + Eevee 三角度近看渲染。Blender 4.2 headless。
用法: blender -b --python build_items.py -- [--only bucket,table] [--no-render]"""
import bpy, bmesh, json, math, os, random, sys
from mathutils import Vector

ROOT = os.path.expanduser("~/workspace/wanshi-oss-items")
TEX = os.path.join(ROOT, "textures")
PARAMS = json.load(open(os.path.join(ROOT, "src/params.json")))
ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
ONLY = None
for a in ARGS:
    if a.startswith("--only="):
        ONLY = set(a.split("=", 1)[1].split(","))
NO_RENDER = "--no-render" in ARGS

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.unit_settings.system = 'METRIC'

# ---------- materials (PBR: CC0 diffuse/rough/normal, wear baked in prep_textures) ----------
METALLIC = {"iron_rust": 0.85, "iron_edge": 0.9}
EMISSIVE = {"paper_red": ((1.0, 0.45, 0.25), 0.55), "paper_cream": ((1.0, 0.8, 0.55), 0.4)}
MATS = {}
def material(name):
    if name in MATS:
        return MATS[name]
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    bsdf = nt.nodes["Principled BSDF"]
    bsdf.inputs["Metallic"].default_value = METALLIC.get(name, 0.0)
    bsdf.inputs["Roughness"].default_value = 1.0
    def tex(suffix, srgb=True):
        n = nt.nodes.new("ShaderNodeTexImage")
        n.image = bpy.data.images.load(os.path.join(TEX, f"{name}_{suffix}.jpg"))
        if not srgb:
            n.image.colorspace_settings.name = 'Non-Color'
        return n
    nt.links.new(tex("diff").outputs["Color"], bsdf.inputs["Base Color"])
    nt.links.new(tex("rough", False).outputs["Color"], bsdf.inputs["Roughness"])
    nm = nt.nodes.new("ShaderNodeNormalMap"); nm.inputs["Strength"].default_value = 0.65
    nt.links.new(tex("nor", False).outputs["Color"], nm.inputs["Color"])
    nt.links.new(nm.outputs["Normal"], bsdf.inputs["Normal"])
    if name in EMISSIVE:
        col, strength = EMISSIVE[name]
        bsdf.inputs["Emission Color"].default_value = (*col, 1)
        bsdf.inputs["Emission Strength"].default_value = strength
    MATS[name] = m
    return m

def plain_material(name, color, rough=0.6, metallic=0.0, emission=None, estr=0.0):
    if name in MATS:
        return MATS[name]
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*color, 1)
    b.inputs["Roughness"].default_value = rough
    b.inputs["Metallic"].default_value = metallic
    if emission:
        b.inputs["Emission Color"].default_value = (*emission, 1)
        b.inputs["Emission Strength"].default_value = estr
    MATS[name] = m
    return m

# ---------- Geometry Nodes wear displacement (seeded) ----------
def make_gn_wear():
    ng = bpy.data.node_groups.new("GN_Wear", 'GeometryNodeTree')
    ng.interface.new_socket("Geometry", in_out='INPUT', socket_type='NodeSocketGeometry')
    s = ng.interface.new_socket("Strength", in_out='INPUT', socket_type='NodeSocketFloat')
    s.default_value = 0.002
    sc = ng.interface.new_socket("Scale", in_out='INPUT', socket_type='NodeSocketFloat')
    sc.default_value = 14.0
    sd = ng.interface.new_socket("Seed", in_out='INPUT', socket_type='NodeSocketFloat')
    sd.default_value = 1.0
    ng.interface.new_socket("Geometry", in_out='OUTPUT', socket_type='NodeSocketGeometry')
    gin = ng.nodes.new("NodeGroupInput"); gout = ng.nodes.new("NodeGroupOutput")
    noise = ng.nodes.new("ShaderNodeTexNoise"); noise.noise_dimensions = '4D'
    noise.inputs["Detail"].default_value = 3.0
    normal = ng.nodes.new("GeometryNodeInputNormal")
    sub = ng.nodes.new("ShaderNodeMath"); sub.operation = 'SUBTRACT'
    sub.inputs[1].default_value = 0.5
    mul = ng.nodes.new("ShaderNodeMath"); mul.operation = 'MULTIPLY'
    mul.inputs[1].default_value = 2.0
    mul2 = ng.nodes.new("ShaderNodeMath"); mul2.operation = 'MULTIPLY'
    scale_v = ng.nodes.new("ShaderNodeVectorMath"); scale_v.operation = 'SCALE'
    setpos = ng.nodes.new("GeometryNodeSetPosition")
    L = ng.links.new
    L(gin.outputs["Geometry"], setpos.inputs["Geometry"])
    L(gin.outputs["Seed"], noise.inputs["W"])
    L(gin.outputs["Scale"], noise.inputs["Scale"])
    L(noise.outputs["Fac"], sub.inputs[0]); L(sub.outputs[0], mul.inputs[0])
    L(mul.outputs[0], mul2.inputs[0]); L(gin.outputs["Strength"], mul2.inputs[1])
    L(normal.outputs["Normal"], scale_v.inputs["Vector"])
    L(mul2.outputs[0], scale_v.inputs["Scale"])
    L(scale_v.outputs["Vector"], setpos.inputs["Offset"])
    L(setpos.outputs["Geometry"], gout.inputs["Geometry"])
    return ng

GN_WEAR = make_gn_wear()
def add_gn_wear(obj, strength, seed, scale=14.0):
    mod = obj.modifiers.new("GN_Wear", 'NODES')
    mod.node_group = GN_WEAR
    for item in GN_WEAR.interface.items_tree:
        if item.in_out == 'INPUT' and item.name == "Strength":
            mod[item.identifier] = strength
        if item.in_out == 'INPUT' and item.name == "Seed":
            mod[item.identifier] = float(seed % 97)
        if item.in_out == 'INPUT' and item.name == "Scale":
            mod[item.identifier] = scale
    return mod

# ---------- part helpers ----------
CUR = {"col": None, "item": "", "rng": random.Random(0)}
def finish(obj, mat, uv_scale=1.0, smooth=False, bevel=0.0):
    if mat:
        obj.data.materials.append(material(mat) if isinstance(mat, str) else mat)
    if uv_scale != 1.0 and obj.data.uv_layers:
        for loop in obj.data.uv_layers.active.data:
            loop.uv = (loop.uv[0] * uv_scale, loop.uv[1] * uv_scale)
    if smooth:
        for p in obj.data.polygons:
            p.use_smooth = True
    if bevel > 0:
        mod = obj.modifiers.new("bev", 'BEVEL')
        mod.width = bevel; mod.segments = 2; mod.limit_method = 'ANGLE'
    for c in list(obj.users_collection):
        c.objects.unlink(obj)
    CUR["col"].objects.link(obj)
    return obj

def box(name, loc, size, mat, rot=(0, 0, 0), bevel=0.003, uv=1.0):
    bpy.ops.mesh.primitive_cube_add(location=loc, rotation=rot)
    o = bpy.context.active_object; o.name = f"{CUR['item']}__{name}"
    o.dimensions = size
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    return finish(o, mat, uv_scale=uv, bevel=bevel)

def cyl(name, loc, r, h, mat, r2=None, verts=28, rot=(0, 0, 0), uv=1.0, smooth=True):
    bpy.ops.mesh.primitive_cone_add(vertices=verts, radius1=r, radius2=r if r2 is None else r2,
                                    depth=h, location=loc, rotation=rot)
    o = bpy.context.active_object; o.name = f"{CUR['item']}__{name}"
    return finish(o, mat, uv_scale=uv, smooth=smooth)

def torus(name, loc, R, r, mat, rot=(0, 0, 0), scale=(1, 1, 1), uv=2.0):
    bpy.ops.mesh.primitive_torus_add(major_radius=R, minor_radius=r, major_segments=40,
                                     minor_segments=10, location=loc, rotation=rot)
    o = bpy.context.active_object; o.name = f"{CUR['item']}__{name}"
    o.scale = scale
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    return finish(o, mat, uv_scale=uv, smooth=True)

def lathe(name, profile, mat, seg=44, uv_u=3.0, uv_v=2.0):
    """profile: [(r,z),...] revolved about Z. UV u around, v along profile."""
    verts, faces, uvs = [], [], []
    cum = [0.0]
    for i in range(1, len(profile)):
        cum.append(cum[-1] + math.hypot(profile[i][0]-profile[i-1][0], profile[i][1]-profile[i-1][1]))
    for j, (r, z) in enumerate(profile):
        for i in range(seg + 1):
            a = 2 * math.pi * i / seg
            verts.append((r * math.cos(a), r * math.sin(a), z))
    for j in range(len(profile) - 1):
        for i in range(seg):
            a = j * (seg + 1) + i; b = a + seg + 1
            faces.append((a, a + 1, b + 1, b))
    me = bpy.data.meshes.new(name); me.from_pydata(verts, [], faces); me.update()
    uv = me.uv_layers.new(name="UVMap")
    for poly in me.polygons:
        for li in poly.loop_indices:
            v = me.loops[li].vertex_index
            j, i = divmod(v, seg + 1)
            uv.data[li].uv = (i / seg * uv_u, cum[j] * uv_v)
    o = bpy.data.objects.new(f"{CUR['item']}__{name}", me)
    scene.collection.objects.link(o)
    return finish(o, mat, smooth=True)

def tube(name, points, radius, mat, uv=2.0, taper=0.0):
    cu = bpy.data.curves.new(name, 'CURVE'); cu.dimensions = '3D'
    cu.bevel_depth = radius; cu.bevel_resolution = 3; cu.fill_mode = 'FULL'
    if taper:
        cu.taper_object = None
    sp = cu.splines.new('BEZIER'); sp.bezier_points.add(len(points) - 1)
    for bp, p in zip(sp.bezier_points, points):
        bp.co = p; bp.handle_left_type = bp.handle_right_type = 'AUTO'
    o = bpy.data.objects.new(f"{CUR['item']}__{name}", cu)
    scene.collection.objects.link(o)
    bpy.context.view_layer.objects.active = o; o.select_set(True)
    bpy.ops.object.convert(target='MESH')
    o = bpy.context.active_object
    return finish(o, mat, uv_scale=uv, smooth=True)

def prism(name, pts2d, thickness, mat, loc=(0, 0, 0), rot=(0, 0, 0), uv=1.5):
    """Extrude 2D polygon (x,z) along Y by thickness."""
    n = len(pts2d); t = thickness / 2
    verts = [(x, -t, z) for x, z in pts2d] + [(x, t, z) for x, z in pts2d]
    faces = [tuple(range(n - 1, -1, -1)), tuple(range(n, 2 * n))]
    for i in range(n):
        j = (i + 1) % n
        faces.append((i, j, n + j, n + i))
    me = bpy.data.meshes.new(name); me.from_pydata(verts, [], faces); me.update()
    uv = me.uv_layers.new(name="UVMap")
    for poly in me.polygons:
        for li in poly.loop_indices:
            v = verts[me.loops[li].vertex_index]
            uv.data[li].uv = ((v[0] + v[1]) * uv, v[2] * uv)
    o = bpy.data.objects.new(f"{CUR['item']}__{name}", me)
    scene.collection.objects.link(o)
    o.location = loc; o.rotation_euler = rot
    return finish(o, mat, bevel=0.002)

def arc_points(center, R, a0, a1, n=9, plane='xz'):
    pts = []
    for i in range(n):
        a = a0 + (a1 - a0) * i / (n - 1)
        if plane == 'xz':
            pts.append((center[0] + R * math.cos(a), center[1], center[2] + R * math.sin(a)))
        else:
            pts.append((center[0], center[1] + R * math.cos(a), center[2] + R * math.sin(a)))
    return pts

# ---------- item builders (parametric, seeded) ----------
def build_bucket(p, rng, wear, seed):
    n, rt, rb, h = p["staves"], p["r_top"], p["r_bottom"], p["height"]
    tilt = math.atan2(rt - rb, h)
    for i in range(n):
        a = 2 * math.pi * i / n
        rm = (rt + rb) / 2
        w = 2 * math.pi * rm / n * 0.96
        o = box(f"stave{i}", (rm * math.cos(a), rm * math.sin(a), h / 2),
                (0.016, w, h), "wood_dark", rot=(0, 0, 0), bevel=0.002, uv=1.2)
        o.rotation_euler = (math.sin(a) * tilt, -math.cos(a) * tilt, a + rng.uniform(-0.004, 0.004))
    cyl("bottom", (0, 0, 0.018), rb + 0.004, 0.02, "wood_dark", uv=1.5)
    for z, r in [(0.07, rb + 0.012), (h - 0.055, rt + 0.006)]:
        lathe(f"hoop{z}", [(r, z - 0.014), (r + 0.004, z - 0.014), (r + 0.004, z + 0.014), (r, z + 0.014), (r, z - 0.014)], "iron_rust", uv_u=6, uv_v=3)
    tube("rope_handle", arc_points((0, 0, h - 0.02), rt - 0.01, 0.15, math.pi - 0.15), 0.009, "rope", uv=4)

def build_water_jar(p, rng, wear, seed):
    prof = [(0.001, 0.005), (0.15, 0.005), (0.20, 0.02), (0.255, 0.14), (0.28, 0.30),
            (0.265, 0.45), (0.225, 0.56), (0.19, 0.615), (0.195, 0.65), (0.175, 0.65),
            (0.17, 0.60), (0.20, 0.50), (0.235, 0.35), (0.22, 0.18), (0.15, 0.07), (0.001, 0.06)]
    body = lathe("body", prof, "ceramic_gray", uv_u=4, uv_v=2.2)
    add_gn_wear(body, 0.0022 * wear + 0.0006, seed, scale=9)
    torus("rim", (0, 0, 0.648), 0.185, 0.014, "ceramic_gray", uv=4)
    lid = cyl("lid", (0.035, 0.02, 0.672), 0.185, 0.022, "wood_dark", r2=0.17, uv=1.6)
    lid.rotation_euler = (0.05, -0.04, rng.uniform(0, 3))
    cyl("lid_knob", (0.035, 0.02, 0.70), 0.028, 0.035, "wood_handle", r2=0.02)

def build_bowl(p, rng, wear, seed):
    prof = [(0.001, 0.012), (0.032, 0.012), (0.036, 0.0), (0.045, 0.0), (0.048, 0.014),
            (0.068, 0.035), (0.082, 0.062), (0.084, 0.07), (0.078, 0.07), (0.066, 0.045),
            (0.045, 0.026), (0.001, 0.022)]
    body = lathe("body", prof, "ceramic_brown", uv_u=3, uv_v=3)
    add_gn_wear(body, 0.0009 * wear + 0.0003, seed, scale=22)
    torus("blue_rim", (0, 0, 0.068), 0.0815, 0.0035, "ceramic_blue", uv=4)

def build_wine_pot(p, rng, wear, seed):
    prof = [(0.001, 0.004), (0.055, 0.004), (0.085, 0.03), (0.095, 0.09), (0.082, 0.15),
            (0.05, 0.19), (0.038, 0.215), (0.042, 0.24), (0.034, 0.24), (0.03, 0.20), (0.001, 0.19)]
    body = lathe("body", prof, "ceramic_brown", uv_u=3, uv_v=2.5)
    add_gn_wear(body, 0.0014 * wear + 0.0004, seed, scale=16)
    spout = cyl("spout", (0.105, 0, 0.165), 0.020, 0.13, "ceramic_brown", r2=0.011,
                rot=(0, math.radians(-52), 0), uv=1.5)
    tube("handle", [(-0.04, 0, 0.215), (-0.115, 0, 0.20), (-0.13, 0, 0.13), (-0.085, 0, 0.085)],
         0.0105, "ceramic_brown", uv=2)
    cyl("cork", (0, 0, 0.252), 0.027, 0.03, "cork", r2=0.032)

def build_table(p, rng, wear, seed):
    L, W, H = p["length"], p["width"], p["height"]
    pw = W / p["top_planks"]
    for i in range(p["top_planks"]):
        y = -W / 2 + pw * (i + 0.5)
        box(f"top{i}", (rng.uniform(-0.002, 0.002), y, H - 0.018), (L, pw - 0.006, 0.036),
            "wood_dark", bevel=0.004, uv=1.4)
    for sx in (-1, 1):
        box(f"apron_x{sx}", (sx * (L/2 - 0.09), 0, H - 0.085), (0.03, W - 0.16, 0.10), "wood_dark", uv=1.2)
        for sy in (-1, 1):
            box(f"leg{sx}{sy}", (sx * (L/2 - 0.09), sy * (W/2 - 0.09), (H - 0.036) / 2),
                (0.062, 0.062, H - 0.036), "wood_dark", bevel=0.005, uv=1.1)
    for sy in (-1, 1):
        box(f"apron_y{sy}", (0, sy * (W/2 - 0.09), H - 0.085), (L - 0.15, 0.03, 0.10), "wood_dark", uv=1.4)
        box(f"stretcher{sy}", (0, sy * (W/2 - 0.09), 0.16), (L - 0.18, 0.028, 0.045), "wood_dark", uv=1.3)

def build_bench(p, rng, wear, seed):
    L, W, H = p["length"], p["width"], p["height"]
    for i in range(2):
        box(f"top{i}", (0, -W/4 + i * W/2, H - 0.016), (L, W/2 - 0.006, 0.032), "wood_light", bevel=0.004, uv=1.4)
    for sx in (-1, 1):
        for sy in (-1, 1):
            leg = box(f"leg{sx}{sy}", (sx * (L/2 - 0.13), sy * (W/2 - 0.045), (H - 0.032) / 2),
                      (0.05, 0.045, H - 0.03), "wood_light", bevel=0.004, uv=1.1)
            leg.rotation_euler = (sy * 0.07, -sx * 0.06, 0)
        box(f"cross{sx}", (sx * (L/2 - 0.13), 0, 0.13), (0.035, W - 0.06, 0.04), "wood_light", uv=1.1)
    box("stretcher", (0, 0, 0.13), (L - 0.26, 0.03, 0.04), "wood_light", uv=1.3)

def build_chair(p, rng, wear, seed):
    sw, sh, bh = p["seat_w"], p["seat_h"], p["back_h"]
    for i in range(3):
        box(f"seat{i}", (0, -0.14 + i * 0.14, sh - 0.015), (sw, 0.134, 0.03), "wood_dark", bevel=0.004, uv=1.2)
    for sx in (-1, 1):
        box(f"front_leg{sx}", (sx * 0.19, 0.175, sh / 2), (0.045, 0.045, sh), "wood_dark", bevel=0.004, uv=1.1)
        post = box(f"back_post{sx}", (sx * 0.19, -0.19, bh / 2), (0.045, 0.045, bh), "wood_dark", bevel=0.004, uv=1.1)
        post.rotation_euler = (-0.045, 0, 0)
        box(f"side_stretcher{sx}", (sx * 0.19, 0, 0.15), (0.028, 0.36, 0.035), "wood_dark", uv=1.1)
    box("front_stretcher", (0, 0.175, 0.17), (0.36, 0.028, 0.035), "wood_dark", uv=1.1)
    box("top_rail", (0, -0.212, bh - 0.045), (0.46, 0.035, 0.09), "wood_dark", bevel=0.008, uv=1.2)
    box("mid_slat", (0, -0.203, 0.68), (0.38, 0.028, 0.11), "wood_dark", bevel=0.005, uv=1.2)
    box("low_slat", (0, -0.196, 0.55), (0.38, 0.028, 0.06), "wood_dark", bevel=0.004, uv=1.2)

def build_basket(p, rng, wear, seed):
    rt, rb, h, n = p["r_top"], p["r_bottom"], p["height"], p["strips"]
    cyl("bottom", (0, 0, 0.012), rb, 0.024, "bamboo_dark", uv=2)
    tilt = math.atan2(rt - rb, h)
    for i in range(n):
        a = 2 * math.pi * i / n
        rm = (rt + rb) / 2
        o = box(f"strip{i}", (rm * math.cos(a), rm * math.sin(a), h / 2 + 0.01),
                (0.006, 2 * math.pi * rm / n * 0.62, h), "bamboo", bevel=0.0015, uv=1.6)
        o.rotation_euler = (math.sin(a) * tilt, -math.cos(a) * tilt, a)
    for k in range(4):
        z = 0.045 + k * (h - 0.08) / 3
        r = rb + (rt - rb) * (z / h) + 0.004
        torus(f"weave{k}", (0, 0, z), r, 0.0075, "bamboo_dark" if k % 2 else "bamboo", uv=6)
    torus("rim", (0, 0, h + 0.008), rt + 0.002, 0.011, "bamboo_dark", uv=6)
    tube("handle", arc_points((0, 0, h - 0.01), rt - 0.015, 0.1, math.pi - 0.1), 0.011, "bamboo_dark", uv=4)

def build_lantern(p, rng, wear, seed):
    r, h = p["r"], p["height"]
    prof = []
    for i in range(13):
        t = i / 12
        prof.append((max(0.02, r * math.sin(math.pi * (0.08 + 0.84 * t)) ** 0.8), 0.10 + h * t))
    body = lathe("paper", prof, "paper_red", seg=40, uv_u=3, uv_v=1.6)
    add_gn_wear(body, 0.0012 * wear, seed, scale=10)
    for k in range(p["ribs"]):
        a = 2 * math.pi * k / p["ribs"]
        rib = torus(f"rib{k}", (0, 0, 0.10 + h / 2), r * 0.985, 0.0032, "bamboo_dark",
                    rot=(0, math.pi / 2, 0), scale=(1, 1, 1), uv=3)
        rib.scale = (1, 1, h / (2 * r) * 0.92)
        bpy.context.view_layer.objects.active = rib
        bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
        rib.rotation_euler = (0, 0, a)
    cyl("cap_top", (0, 0, 0.10 + h + 0.016), 0.055, 0.032, "wood_dark", r2=0.045, uv=1.2)
    cyl("cap_bottom", (0, 0, 0.084), 0.045, 0.032, "wood_dark", r2=0.055, uv=1.2)
    tube("hang_cord", [(0, 0, 0.10 + h + 0.03), (0.004, 0, 0.10 + h + 0.10)], 0.004, "rope")
    cyl("tassel_head", (0, 0, 0.062), 0.016, 0.02, "cloth_red")
    cyl("tassel", (0, 0, 0.028), 0.007, 0.05, "cloth_red", r2=0.015, verts=16, uv=2)

def build_oil_lamp(p, rng, wear, seed):
    prof = [(0.001, 0.002), (0.045, 0.002), (0.052, 0.012), (0.02, 0.03), (0.016, 0.075),
            (0.03, 0.10), (0.068, 0.118), (0.072, 0.132), (0.066, 0.136), (0.04, 0.122), (0.001, 0.118)]
    body = lathe("body", prof, "ceramic_gray", uv_u=3, uv_v=3)
    add_gn_wear(body, 0.0008 * wear + 0.0003, seed, scale=24)
    oil = cyl("oil", (0, 0, 0.124), 0.052, 0.004,
              plain_material("oil_surface", (0.16, 0.10, 0.03), rough=0.12))
    cyl("wick", (0.035, 0, 0.132), 0.004, 0.018, "cloth_red", rot=(0, 0.5, 0), verts=10)
    flame_prof = [(0.001, 0), (0.008, 0.008), (0.010, 0.022), (0.006, 0.04), (0.001, 0.058)]
    flame = lathe("flame", flame_prof,
                  plain_material("flame", (1.0, 0.55, 0.12), rough=0.4,
                                 emission=(1.0, 0.5, 0.1), estr=3.2), seg=20)
    flame.location = (0.042, 0, 0.136); flame.scale = (1, 0.62, 1)

def build_hoe(p, rng, wear, seed):
    lean = math.radians(24)
    handle = cyl("handle", (0, 0.20, 0.56), 0.018, p["handle_len"], "wood_handle",
                 r2=0.015, rot=(lean, 0, 0), uv=2.2)
    add_gn_wear(handle, 0.0012 * wear, seed, scale=18)
    blade = box("blade", (0, -0.085, 0.085), (p["blade_w"], 0.008, 0.19), "iron_rust",
                rot=(math.radians(38), 0, 0), bevel=0.002, uv=1.6)
    box("blade_edge", (0, -0.148, 0.012), (p["blade_w"], 0.006, 0.035), "iron_edge",
        rot=(math.radians(38), 0, 0), bevel=0.001, uv=1.6)
    cyl("socket", (0, -0.015, 0.155), 0.026, 0.09, "iron_rust", rot=(lean, 0, 0), uv=1.5)

def build_sickle(p, rng, wear, seed):
    cyl("handle", (0, 0, p["handle_len"] / 2), 0.016, p["handle_len"], "wood_handle",
        r2=0.014, uv=2)
    cyl("ferrule", (0, 0, p["handle_len"] + 0.012), 0.018, 0.03, "iron_rust", uv=1.5)
    R, w = p["blade_r"], 0.038
    pts = []
    for i in range(13):
        a = math.radians(-78 + i * 13.5)
        rr = R - w * (i / 12) ** 2 * 0.55
        pts.append((0.02 + rr * math.sin(a) + 0.10, p["handle_len"] + 0.02 + (rr) * math.cos(a) * 0.92))
    pts2 = []
    for i in range(12, -1, -1):
        a = math.radians(-78 + i * 13.5)
        rr = R - w - w * (i / 12) ** 2 * 0.3
        pts2.append((0.02 + rr * math.sin(a) + 0.10, p["handle_len"] + 0.02 + rr * math.cos(a) * 0.92))
    blade = prism("blade", pts + pts2, 0.0045, "iron_edge", uv=2.2)
    blade.location.x -= 0.10

def build_axe(p, rng, wear, seed):
    tube("handle", [(0, 0, 0.01), (0.012, 0, 0.24), (0.006, 0, 0.48), (-0.004, 0, p["handle_len"])],
         0.019, "wood_handle", uv=2.4)
    head_pts = [(-0.055, 0.60), (0.045, 0.615), (0.115, 0.655), (0.125, 0.70),
                (0.115, 0.745), (0.045, 0.775), (-0.055, 0.785)]
    prism("head", head_pts, 0.042, "iron_rust", uv=1.8)
    edge_pts = [(0.098, 0.645), (0.128, 0.70), (0.098, 0.755), (0.108, 0.70)]
    prism("edge", edge_pts, 0.030, "iron_edge", uv=1.8)
    cyl("wedge_top", (-0.004, 0, 0.715), 0.020, 0.05, "wood_dark", rot=(0, 0, 0), uv=1.2)

def build_chest(p, rng, wear, seed):
    L, W, H = p["length"], p["width"], p["height"]
    body_h = H - 0.07
    for i in range(3):
        z = 0.06 + i * (body_h - 0.06) / 3 + (body_h - 0.06) / 6
        hh = (body_h - 0.06) / 3 - 0.005
        for sy in (-1, 1):
            box(f"front{i}{sy}", (0, sy * (W/2 - 0.013), z), (L, 0.026, hh), "wood_dark", bevel=0.002, uv=1.5)
        for sx in (-1, 1):
            box(f"side{i}{sx}", (sx * (L/2 - 0.013), 0, z), (0.026, W - 0.05, hh), "wood_dark", bevel=0.002, uv=1.3)
    box("bottom", (0, 0, 0.03), (L, W, 0.06), "wood_dark", bevel=0.004, uv=1.4)
    for i in range(3):
        box(f"lid{i}", (0, -W/3 + i * W/3, body_h + 0.025), (L + 0.02, W/3 - 0.005, 0.05),
            "wood_dark", bevel=0.005, uv=1.5)
    for sx in (-0.24, 0.24):
        box(f"lid_batten{sx}", (sx, 0, body_h + 0.058), (0.055, W + 0.01, 0.018), "wood_light", bevel=0.003, uv=1.2)
        for sy in (-1, 1):
            box(f"band{sx}{sy}", (sx, sy * (W/2 + 0.002), H/2), (0.045, 0.006, H - 0.02), "iron_rust", bevel=0.001, uv=1.6)
        box(f"band_top{sx}", (sx, 0, H + 0.002), (0.045, W + 0.01, 0.006), "iron_rust", bevel=0.001, uv=1.6)
    box("lock_plate", (0, W/2 + 0.006, body_h - 0.02), (0.09, 0.01, 0.13), "iron_rust", bevel=0.003, uv=1.4)
    torus("lock_ring", (0, W/2 + 0.022, body_h - 0.085), 0.032, 0.006, "iron_edge",
          rot=(math.pi/2 - 0.25, 0, 0), uv=2)

def build_straw_hat(p, rng, wear, seed):
    r, h = p["r"], p["height"]
    prof = [(0.001, h), (0.05, h - 0.012), (0.11, h * 0.62), (0.17, h * 0.30), (r, 0.012),
            (r - 0.004, 0.004), (0.17, h * 0.30 - 0.008), (0.11, h * 0.62 - 0.008),
            (0.05, h - 0.02), (0.001, h - 0.012)]
    body = lathe("body", prof, "straw", seg=48, uv_u=6, uv_v=2.4)
    add_gn_wear(body, 0.0016 * wear + 0.0004, seed, scale=20)
    for k, rr in enumerate([0.075, 0.125, 0.175, 0.212]):
        z = h * (1 - (rr / r) ** 1.35) + 0.004
        torus(f"ring{k}", (0, 0, z), rr, 0.0028, "bamboo_dark", uv=6)
    torus("head_ring", (0, 0, 0.045), 0.082, 0.009, "bamboo_dark", uv=4)
    tube("strap", arc_points((0, 0, 0.05), 0.085, math.pi + 0.2, 2 * math.pi - 0.2, plane='yz'),
         0.004, "cloth_red", uv=2)

BUILDERS = {k[6:]: v for k, v in list(globals().items()) if k.startswith("build_")}
