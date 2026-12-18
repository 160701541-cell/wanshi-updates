#!/usr/bin/env python3
"""万世物品真3D生产工具(Blender Python):参数表+种子驱动,15件批量GLB+渲染样本。
用法: blender -b --factory-startup -noaudio --python build_items_3d.py -- --seed 7 --age 12 --wealth 0.45
来源策略(见OPEN_ASSETS.md/cc0_sources.json):中式特征件程序化自建;通用件用Poly Haven CC0
(中式茶桌/圈椅/条案/木箱/木灯笼/旧书架,缩放+wear+换纸面);表面材质ambientCG CC0 1K
(旧木板/灰泥/砖/粗布/屋瓦)+程序化贴图(gen_textures.py)。Quaternius只用CC0包(QAL禁再分发,
本批铁砧走itch手动未取,程序化自建);OpenGameArt只CC0(本批未用);Kenney风格不合未用。
wear=clamp(0.42*min(age/30,1)+0.34*use_freq+0.24*(1-wealth)+jitter(seed)) -> 褪色/粗糙/锈斑/剥落/缺瓦/补丁几何。"""
import bpy, json, math, os, random, sys
from mathutils import Vector

BASE = os.path.dirname(os.path.abspath(__file__))
TEX = os.path.join(BASE, "textures"); CACHE = os.path.join(BASE, "cc0_cache")
OUT = os.path.expanduser("~/workspace/your_files/item-tool")
GLB_DIR = os.path.join(OUT, "glb"); RENDER_DIR = os.path.join(OUT, "renders")
os.makedirs(GLB_DIR, exist_ok=True); os.makedirs(RENDER_DIR, exist_ok=True)
argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
def arg(name, default):
    return type(default)(argv[argv.index(name) + 1]) if name in argv else default
SEED = arg("--seed", 7); AGE = arg("--age", 12.0); WEALTH = arg("--wealth", 0.45)
ONLY = argv[argv.index("--only") + 1].split(",") if "--only" in argv else None
PARAMS = {i["id"]: i for i in json.load(open(os.path.join(BASE, "item_params.json")))["items"]}

def wear_of(item):
    r = random.Random(SEED * 1000 + hash(item["id"]) % 997)
    w = 0.42 * min(AGE / 30, 1) + 0.34 * item["wear_profile"]["use_freq"] + 0.24 * (1 - WEALTH) + r.uniform(-.05, .05)
    return max(0.0, min(1.0, w))

# ---------- 材质 ----------
_mat_cache = {}
def _img(path):
    im = bpy.data.images.load(path, check_existing=True)
    if max(im.size) > 512:  # GLB体积控制:贴图压到512
        s = 512 / max(im.size); im.scale(int(im.size[0] * s), int(im.size[1] * s))
    return im

def mat(name, tex=None, color=(1, 1, 1), rough=0.8, metal=0.0, wear=0.0,
        repeat=(1, 1), acg=None, alpha=1.0, emission=None, tint=None):
    key = (name, round(wear, 2), tint, repeat)
    if key in _mat_cache: return _mat_cache[key]
    m = bpy.data.materials.new(name); m.use_nodes = True
    nt = m.node_tree; bsdf = nt.nodes["Principled BSDF"]
    bsdf.inputs["Roughness"].default_value = min(1.0, rough + wear * 0.25)
    bsdf.inputs["Metallic"].default_value = metal
    bsdf.inputs["Alpha"].default_value = alpha
    if alpha < 1: m.surface_render_method = 'DITHERED'
    # wear褪色:向灰褐去饱和
    t = tint or color
    gray = sum(t) / 3
    t = tuple(c + (gray * 0.92 - c) * wear * 0.55 for c in t)
    t = tuple(c * (1 - wear * 0.18) for c in t)
    src = None
    if acg:
        d = os.path.join(CACHE, acg)
        col = [f for f in os.listdir(d) if "_Color" in f][0]
        src = nt.nodes.new("ShaderNodeTexImage"); src.image = _img(os.path.join(d, col))
        for suf, sock, noncolor in (("_Roughness", "Roughness", True), ("_NormalGL", "Normal", True)):
            f = [x for x in os.listdir(d) if suf in x]
            if not f: continue
            tn = nt.nodes.new("ShaderNodeTexImage"); tn.image = _img(os.path.join(d, f[0]))
            tn.image.colorspace_settings.name = 'Non-Color'
            if suf == "_NormalGL":
                nm = nt.nodes.new("ShaderNodeNormalMap"); nm.inputs["Strength"].default_value = 0.7
                nt.links.new(tn.outputs["Color"], nm.inputs["Color"])
                nt.links.new(nm.outputs["Normal"], bsdf.inputs[sock])
            else:
                nt.links.new(tn.outputs["Color"], bsdf.inputs[sock])
    elif tex:
        src = nt.nodes.new("ShaderNodeTexImage"); src.image = _img(os.path.join(TEX, tex + ".png"))
    if src:
        if repeat != (1, 1):
            tc = nt.nodes.new("ShaderNodeTexCoord"); mp = nt.nodes.new("ShaderNodeMapping")
            mp.inputs["Scale"].default_value = (repeat[0], repeat[1], 1)
            nt.links.new(tc.outputs["UV"], mp.inputs["Vector"])
            for n in nt.nodes:
                if n.type == 'TEX_IMAGE': nt.links.new(mp.outputs["Vector"], n.inputs["Vector"])
        if t != (1, 1, 1):
            mix = nt.nodes.new("ShaderNodeMixRGB"); mix.blend_type = 'MULTIPLY'; mix.inputs[0].default_value = 1
            mix.inputs[2].default_value = (*t, 1)
            nt.links.new(src.outputs["Color"], mix.inputs[1])
            nt.links.new(mix.outputs["Color"], bsdf.inputs["Base Color"])
        else:
            nt.links.new(src.outputs["Color"], bsdf.inputs["Base Color"])
    else:
        bsdf.inputs["Base Color"].default_value = (*t, 1)
    if emission:
        bsdf.inputs["Emission Color"].default_value = (*emission, 1)
        bsdf.inputs["Emission Strength"].default_value = 0.55
    _mat_cache[key] = m
    return m

W = 0.0  # 当前件wear,build前设置
def M_wood(dark=False, repeat=(1, 1)):
    return mat("wood_dark" if dark else "wood_mid", tex="wood_dark" if dark else "wood_mid", rough=.72, wear=W, repeat=repeat)
def M_plank(repeat=(1, 1)): return mat("acg_planks", acg="Planks037A", rough=.85, wear=W, repeat=repeat, tint=(1.05, .98, .9))
def M_bamboo(): return mat("bamboo", tex="bamboo", rough=.65, wear=W)
def M_iron(rust=False): return mat("iron_rust" if rust else "iron_dark", tex="iron_rust" if rust else "iron_dark", rough=.55, metal=.75, wear=W)
def M_plain(name, color, rough=.8, metal=0.0, alpha=1.0, emission=None):
    return mat(name, color=color, rough=rough, metal=metal, wear=W, alpha=alpha, emission=emission)
def M_tex(name, rough=.8, tint=None, repeat=(1, 1), emission=None):
    return mat(name, tex=name, rough=rough, wear=W, tint=tint, repeat=repeat, emission=emission)

# ---------- 几何helpers ----------
def _fin(o, material, smooth=False, bevel=0.0):
    if material: o.data.materials.append(material)
    if smooth:
        for p in o.data.polygons: p.use_smooth = True
    if bevel:
        mod = o.modifiers.new("bev", 'BEVEL'); mod.width = bevel; mod.segments = 1
    return o

def box(loc, dims, material, rot=(0, 0, 0), bevel=0.003):
    bpy.ops.mesh.primitive_cube_add(location=loc, rotation=rot)
    o = bpy.context.object; o.dimensions = dims
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    return _fin(o, material, bevel=min(bevel, min(dims) * 0.3) if bevel else 0)

def cyl(loc, r, h, material, rot=(0, 0, 0), verts=24, r2=None):
    if r2 is None:
        bpy.ops.mesh.primitive_cylinder_add(vertices=verts, radius=r, depth=h, location=loc, rotation=rot)
    else:
        bpy.ops.mesh.primitive_cone_add(vertices=verts, radius1=r, radius2=r2, depth=h, location=loc, rotation=rot)
    return _fin(bpy.context.object, material, smooth=True)

def sph(loc, scale, material, rot=(0, 0, 0)):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=18, ring_count=12, location=loc, rotation=rot)
    o = bpy.context.object; o.scale = scale
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    return _fin(o, material, smooth=True)

def torus(loc, R, r, material, rot=(0, 0, 0)):
    bpy.ops.mesh.primitive_torus_add(major_radius=R, minor_radius=r, major_segments=22, minor_segments=8,
                                     location=loc, rotation=rot)
    return _fin(bpy.context.object, material, smooth=True)

def plane(loc, size, material, rot=(0, 0, 0)):
    bpy.ops.mesh.primitive_plane_add(location=loc, rotation=rot)
    o = bpy.context.object; o.dimensions = (size[0], size[1], 0)
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    if material: o.data.materials.append(material)
    return o

def tube(p1, p2, r, material, verts=12):
    a, b = Vector(p1), Vector(p2); d = b - a
    bpy.ops.mesh.primitive_cylinder_add(vertices=verts, radius=r, depth=d.length, location=(a + b) / 2)
    o = bpy.context.object
    o.rotation_mode = 'QUATERNION'; o.rotation_quaternion = Vector((0, 0, 1)).rotation_difference(d.normalized())
    return _fin(o, material, smooth=True)

def lathe(profile, material, loc=(0, 0, 0), seg=36, scale=(1, 1, 1)):
    """profile=[(r,z),...] 旋转体,带UV。"""
    verts, faces, uvs = [], [], []
    for i in range(seg + 1):
        a = 2 * math.pi * i / seg
        for j, (r, z) in enumerate(profile):
            verts.append((loc[0] + r * math.cos(a) * scale[0], loc[1] + r * math.sin(a) * scale[1], loc[2] + z * scale[2]))
            uvs.append((i / seg * 3, j / max(1, len(profile) - 1)))
    n = len(profile)
    for i in range(seg):
        for j in range(n - 1):
            a, b = i * n + j, (i + 1) * n + j
            faces.append((a, b, b + 1, a + 1))
    me = bpy.data.meshes.new("lathe"); me.from_pydata(verts, [], faces); me.update()
    uv = me.uv_layers.new(name="UVMap")
    for loop in me.loops: uv.data[loop.index].uv = uvs[loop.vertex_index]
    o = bpy.data.objects.new("lathe", me); bpy.context.collection.objects.link(o)
    return _fin(o, material, smooth=True)

def rust_patches(center, spread, n, seed, rmax=0.03):
    r = random.Random(seed)
    for _ in range(n):
        p = tuple(center[i] + r.uniform(-spread[i], spread[i]) for i in range(3))
        sph(p, (r.uniform(.01, rmax), r.uniform(.01, rmax), .004), M_tex("iron_rust", rough=.95))

def import_cc0(model_id, target_dims, loc=(0, 0, 0), rot_z=0.0, max_tris=6000):
    """导入Poly Haven CC0 glTF,按参数表尺寸缩放落地,减面,贴图压512,wear粗糙度。"""
    before = set(bpy.data.objects)
    path = os.path.join(CACHE, model_id, f"{model_id}_1k.gltf")
    bpy.ops.import_scene.gltf(filepath=path)
    objs = [o for o in bpy.data.objects if o not in before]
    for im in bpy.data.images:
        if max(im.size) > 512:
            s = 512 / max(im.size); im.scale(int(im.size[0] * s), int(im.size[1] * s))
    meshes = [o for o in objs if o.type == 'MESH']
    # 减面
    total = sum(len(o.data.polygons) for o in meshes)
    if total > max_tris:
        for o in meshes:
            mod = o.modifiers.new("dec", 'DECIMATE'); mod.ratio = max(0.25, max_tris / total)
    # 包围盒缩放
    bpy.context.view_layer.update()
    pts = [o.matrix_world @ Vector(c) for o in meshes for c in o.bound_box]
    mn = Vector((min(p[i] for p in pts) for i in range(3)))
    mx = Vector((max(p[i] for p in pts) for i in range(3)))
    size = mx - mn
    root = bpy.data.objects.new(f"cc0_{model_id}", None)
    bpy.context.collection.objects.link(root)
    for o in objs:
        if o.parent is None: o.parent = root
    root.scale = tuple(target_dims[i] / size[i] if size[i] > 0 else 1 for i in range(3))
    root.rotation_euler = (0, 0, rot_z)
    bpy.context.view_layer.update()
    pts = [o.matrix_world @ Vector(c) for o in meshes for c in o.bound_box]
    mn2 = Vector((min(p[i] for p in pts) for i in range(3)))
    mx2 = Vector((max(p[i] for p in pts) for i in range(3)))
    root.location += Vector((loc[0] - (mn2.x + mx2.x) / 2, loc[1] - (mn2.y + mx2.y) / 2, loc[2] - mn2.z))
    for o in meshes:
        for ms in o.material_slots:
            if ms.material and ms.material.use_nodes:
                for nd in ms.material.node_tree.nodes:
                    if nd.type == 'BSDF_PRINCIPLED':
                        nd.inputs["Roughness"].default_value = min(1, nd.inputs["Roughness"].default_value + W * .2)
    return objs

# ---------- 15件builders(尺寸照item_params.json,米) ----------
def b_steamer():
    # 木架台面(锚点:摊台顶面)
    box((0, 0, .30), (.72, .58, .04), M_plank())
    for x in (-.32, .32):
        for y in (-.24, .24): box((x, y, .14), (.05, .05, .28), M_wood(True))
    z = .32
    for layer in range(3):  # 三层笼身:竹壁+篾环+底格
        cyl((0, 0, z + .045), .21, .09, M_bamboo(), verts=36)
        for dz in (.012, .045, .078): torus((0, 0, z + dz), .212, .006, M_tex("bamboo", tint=(.8, .68, .45)))
        cyl((0, 0, z + .004), .20, .008, M_tex("bamboo", tint=(.9, .8, .6)), verts=36)
        z += .09
    cyl((0, 0, z + .003), .19, .006, M_tex("cloth_cream"), verts=32)  # 笼屉布
    r = random.Random(SEED)
    for i in range(7):  # 炊饼x7(顶层露面,盖半开斜靠)
        a = i / 7 * 6.28; rad = 0 if i == 0 else .115
        p = (rad * math.cos(a), rad * math.sin(a), z + .028)
        sph(p, (.046, .046, .028), M_tex("bun", rough=.95))
        sph((p[0], p[1], p[2] + .024), (.02, .02, .008), M_plain("bun_top", (.98, .94, .86), .95))
    # 笼盖穹顶斜靠一侧
    lathe([(.22, 0), (.215, .02), (.18, .05), (.11, .075), (.03, .085), (.001, .087)],
          M_bamboo(), loc=(.34, -.18, .33), seg=36)
    torus((.34, -.18, .425), .035, .007, M_wood(True))
    return "程序化"

def b_medicine():
    Wd, D, H = 1.8, .45, 1.65
    box((0, .02, H / 2 + .06), (Wd, D - .04, H - .12), M_wood(True))          # 柜体
    box((0, 0, H + .02), (Wd + .08, D + .06, .05), M_plank())                  # 柜顶
    box((0, -.01, .09), (Wd + .04, D + .02, .06), M_wood(True))                # 底座
    for x in (-.82, .82):
        for y in (-.16, .16): box((x, y, .03), (.09, .09, .06), M_wood(True))  # 马蹄脚
    r = random.Random(SEED + 2)
    for col in range(7):
        for row in range(5):
            x = -.75 + col * .25; z = .30 + row * .275
            open_ = (col, row) in ((2, 3), (5, 1))  # 两抽屉半开露药材
            dy = -.10 if open_ else 0
            box((x, -D / 2 - .005 + dy, z), (.23, .025, .255), M_plank())      # 抽屉面
            box((x, -D / 2 - .02 + dy, z), (.19, .006, .215), M_tex("wood_light"))  # 面框内板
            plane((x, -D / 2 - .026 + dy, z + .045), (.085, .13),
                  M_tex(f"label_med{(col * 5 + row) % 7}", rough=.9), rot=(math.pi / 2, 0, 0))  # 药名签
            torus((x, -D / 2 - .035 + dy, z - .075), .026, .0045, M_iron(), rot=(0, 0, 0))     # 铜拉环
            cyl((x, -D / 2 - .025 + dy, z - .048), .012, .012, M_plain("brass", (.72, .55, .25), .35, .9),
                rot=(math.pi / 2, 0, 0))
            if open_:
                box((x, -D / 2 + .12 + dy, z - .11), (.21, .34, .02), M_tex("wood_light"))
                for sx in (-.1, .1): box((x + sx, -D / 2 + .12 + dy, z - .05), (.015, .34, .1), M_tex("wood_light"))
                sph((x, -D / 2 + .10 + dy, z - .075), (.085, .13, .035),
                    M_plain("herb", (.45, .38, .2) if col == 2 else (.62, .3, .22), 1))
    # 柜顶:研钵+药包+戥子
    lathe([(.02, 0), (.07, .01), (.085, .05), (.08, .075), (.07, .07), (.055, .04)],
          M_tex("stone", rough=.9), loc=(-.62, -.05, H + .045), seg=28)
    tube((-.55, -.02, H + .10), (-.44, .04, H + .13), .012, M_tex("stone"))
    box((.45, 0, H + .10), (.16, .13, .11), M_tex("paper_jiu", tint=(.9, .85, .8)))
    tube((.05, -.1, H + .06), (.38, -.1, H + .06), .004, M_wood(True))
    cyl((.36, -.1, H + .035), .035, .008, M_plain("brass", (.72, .55, .25), .35, .9), verts=20)
    return "程序化+CC0材质(旧木板)"

def b_anvil():
    cyl((-.32, 0, .225), .21, .45, M_tex("wood_old", repeat=(2, 1)), verts=28)  # 木墩
    torus((-.32, 0, .44), .205, .012, M_iron(rust=True))
    # 铁砧:底座/腰/砧面/砧角
    box((-.32, 0, .475), (.34, .2, .05), M_iron(rust=True))
    box((-.32, 0, .545), (.2, .14, .09), M_iron())
    box((-.34, 0, .625), (.5, .155, .07), M_iron())                              # 砧面
    cyl((-.03, 0, .625), .001, .22, M_iron(), rot=(0, math.pi / 2, 0), verts=20, r2=.07)  # 砧角锥
    box((-.52, 0, .625), (.1, .155, .07), M_iron(rust=True))
    rust_patches((-.34, -.08, .63), (.2, .005, .03), int(4 + W * 14), SEED + 3)
    # 风箱:箱体+推拉杆+出风管
    box((.38, .02, .30), (.72, .42, .52), M_plank())
    box((.38, -.20, .30), (.76, .04, .56), M_wood(True))
    box((.38, .24, .30), (.76, .04, .56), M_wood(True))
    for dz in (-.18, .18): box((.38, -.225, .30 + dz), (.78, .02, .07), M_wood(True))
    cyl((.38, -.225, .30), .07, .025, M_plain("hole", (.08, .06, .05), 1), rot=(math.pi / 2, 0, 0), verts=24)
    tube((.10, -.30, .30), (.72, -.30, .30), .021, M_wood(True))                # 拉杆(抽出)
    box((.76, -.30, .30), (.05, .16, .05), M_wood(True))                        # 拉手
    tube((.05, .02, .42), (-.14, .02, .50), .035, M_tex("pottery_brown"))       # 出风管接炉向
    for x in (.08, .68):
        for y in (-.16, .2): box((x, y, .03), (.06, .06, .06), M_wood(True))
    # 铁锤靠木墩+热铁条
    tube((-.12, -.22, .02), (-.30, -.16, .46), .018, M_tex("wood_light"))
    box((-.315, -.155, .50), (.07, .07, .14), M_iron(rust=True), rot=(.3, 0, 0))
    box((-.36, 0, .668), (.3, .035, .014), M_plain("hot_iron", (.95, .42, .12), .5, .2, emission=(1, .35, .08)))
    sph((.72, .28, .07), (.11, .11, .07), M_plain("coal", (.1, .1, .11), .95))  # 煤堆
    sph((.60, .33, .05), (.08, .08, .05), M_plain("coal", (.14, .13, .13), .95))
    return "程序化(Quaternius CC0铁砧itch手动未取)"

def b_table_chairs():
    import_cc0("chinese_tea_table", (1.05, .78, .74), loc=(0, .05, 0))
    import_cc0("chinese_armchair", (.56, .52, .98), loc=(-.05, -.78, 0), rot_z=math.pi)  # 前椅背对镜头侧
    import_cc0("chinese_armchair", (.56, .52, .98), loc=(.12, .85, 0), rot_z=0.12)
    # 桌面茶具小件(程序化)
    lathe([(.03, 0), (.055, .01), (.06, .045), (.05, .07), (.028, .075)],
          M_tex("pottery_celadon", rough=.35), loc=(-.18, .02, .745), seg=28)
    for x in (.14, .28):
        lathe([(.02, 0), (.038, .008), (.045, .04), (.042, .042)],
              M_tex("pottery_bluewhite", rough=.3), loc=(x, -.08, .745), seg=24)
    return "CC0资产(Poly Haven中式茶桌+圈椅x2)"

def b_bowl_teapot():
    box((0, 0, .025), (.52, .36, .05), M_plank())                                # 托盘/桌面段
    box((0, 0, .058), (.46, .3, .012), M_tex("cloth_blue"))
    # 茶壶:壶身lathe+壶嘴+提梁+盖钮
    lathe([(.001, 0), (.045, .002), (.068, .02), (.072, .05), (.058, .085), (.04, .1), (.042, .108)],
          M_tex("pottery_celadon", rough=.28), loc=(-.11, .02, .064), seg=36)
    tube((-.045, .02, .115), (.015, .02, .165), .013, M_tex("pottery_celadon", rough=.28))
    cyl((.02, .02, .168), .008, .02, M_tex("pottery_celadon", rough=.28), rot=(0, .9, 0), verts=14, r2=.013)
    torus((-.11, .02, .185), .052, .007, M_tex("bamboo"), rot=(0, 0, 0))        # 提梁(半环近似全环入壶)
    sph((-.11, .02, .182), (.016, .016, .013), M_tex("pottery_brown", rough=.4))
    for i, (x, y) in enumerate(((.10, -.07), (.17, .06))):                       # 饭碗x2青花
        lathe([(.028, 0), (.032, .006), (.055, .03), (.062, .058), (.06, .06), (.052, .035), (.03, .018)],
              M_tex("pottery_bluewhite", rough=.25), loc=(x, y, .064), seg=32)
        cyl((x, y, .112), .05, .006, M_plain("rice", (.97, .95, .9), .95), verts=28)  # 米饭面
        sph((x, y, .115), (.042, .042, .014), M_plain("rice", (.98, .96, .92), .95))
    for x, y in ((.02, -.12), (-.02, .13)):                                      # 茶盏x2+茶汤
        lathe([(.018, 0), (.02, .005), (.036, .028), (.038, .042), (.034, .04), (.026, .02)],
              M_tex("pottery_bluewhite", rough=.25), loc=(x, y, .064), seg=28)
        cyl((x, y, .100), .03, .004, M_plain("tea", (.55, .32, .1), .15), verts=24)
    tube((.06, -.13, .13), (.22, -.16, .145), .0035, M_wood(True))               # 筷子
    tube((.06, -.115, .13), (.22, -.145, .145), .0035, M_wood(True))
    return "程序化"

def b_lantern():
    objs = import_cc0("wooden_lantern_01", (.36, .36, .52), loc=(0, 0, .42), max_tris=5000)
    # 换纸面:玻璃材质->红纸福字发光
    paper = M_tex("lantern_red", rough=.85, emission=(.85, .25, .12))
    for o in objs:
        if o.type != 'MESH': continue
        for i, ms in enumerate(o.material_slots):
            if ms.material and 'glass' in ms.material.name.lower():
                o.material_slots[i].material = paper
    tube((0, 0, .94), (0, 0, 1.28), .006, M_plain("cord", (.35, .1, .08), .9))  # 吊绳
    box((0, 0, 1.30), (.5, .06, .05), M_wood(True))                              # 檐枋段
    for i in range(13):                                                          # 流苏
        a = i / 13 * 6.28
        tube((.03 * math.cos(a), .03 * math.sin(a), .42), (.055 * math.cos(a), .055 * math.sin(a), .26),
             .0035, M_plain("tassel", (.8, .16, .12), .9), verts=6)
    sph((0, 0, .40), (.028, .028, .035), M_plain("tassel", (.85, .2, .14), .85))
    # 烛光点光源位置示意(小发光球,不导出光源)
    sph((0, 0, .66), (.02, .02, .03), M_plain("flame", (1, .72, .3), .4, emission=(1, .6, .2)))
    return "CC0骨架(Poly Haven木灯笼)+程序化换纸面流苏"

def b_cloth():
    # 木架两层
    for x in (-.46, .46):
        box((x, 0, .30), (.05, .4, .6), M_wood(True))
    for z in (.12, .38, .62): box((0, 0, z), (.97, .42, .035), M_plank())
    cols = [(.72, .16, .14), (.16, .3, .62), (.18, .48, .32), (.44, .24, .56), (.9, .82, .62), (.14, .5, .52)]
    r = random.Random(SEED + 7)
    for i, c in enumerate(cols):  # 布匹卷x6 CC0粗布染色
        shelf = i // 3; x = -.30 + (i % 3) * .30; z = .185 + shelf * .26
        m = mat(f"acg_fabric_{i}", acg="Fabric086", rough=.92, wear=W, tint=tuple(min(1.6, v * 1.9) for v in c))
        cyl((x, 0, z), .062, .40, m, rot=(math.pi / 2, 0, 0), verts=28)
        cyl((x, -.205, z), .062, .006, M_tex("cloth_cream", tint=c), rot=(math.pi / 2, 0, 0), verts=28)
        torus((x, -.21, z), .038, .005, M_tex("cloth_cream", tint=tuple(v * .8 for v in c)), rot=(0, 0, 0))
        plane((x + .07, -.16, z - .07), (.055, .09), M_tex("price_tag", rough=.9), rot=(.25, 0, .1))
    # 展开布幅垂挂(蓝印花)带褶:分段波浪面
    verts, faces, uvs = [], [], []
    for ix in range(25):
        x = -.42 + ix * .035
        for iz in range(9):
            z = .60 - iz * .055
            y = -.24 - .018 * math.sin(ix * 1.7) * (iz / 8) - iz * .004
            verts.append((x, y, z)); uvs.append((ix / 24 * 3, iz / 8))
    for ix in range(24):
        for iz in range(8):
            a = ix * 9 + iz; faces.append((a, a + 9, a + 10, a + 1))
    me = bpy.data.meshes.new("drape"); me.from_pydata(verts, [], faces); me.update()
    uv = me.uv_layers.new(name="UVMap")
    for loop in me.loops: uv.data[loop.index].uv = uvs[loop.vertex_index]
    o = bpy.data.objects.new("drape", me); bpy.context.collection.objects.link(o)
    o.data.materials.append(M_tex("cloth_blue", rough=.92))
    sol = o.modifiers.new("sol", 'SOLIDIFY'); sol.thickness = .004
    # wear补丁
    if W > .25: plane((.18, -.262, .30), (.09, .09), M_tex("cloth_brown"), rot=(math.pi / 2, 0, .2))
    return "程序化+CC0材质(粗布染色)"

def b_farm():
    box((0, .16, .65), (1.15, .05, 1.3), M_plank(repeat=(2, 2)))                 # 靠墙板段
    # 锄头斜靠
    tube((-.42, -.18, .02), (-.30, .10, 1.28), .021, M_tex("wood_light"))
    box((-.28, .11, 1.33), (.20, .025, .13), M_iron(rust=True), rot=(.5, 0, -.15))
    # 镰刀挂墙:弧刃(分段tube)+柄
    tube((-.02, .12, .78), (-.02, .12, 1.02), .016, M_wood(True))
    pts = [(-.02 + .17 * math.sin(a), .115, 1.02 + .17 * (1 - math.cos(a)) * .55) for a in
           [i / 8 * 2.2 for i in range(9)]]
    for a, b in zip(pts, pts[1:]): tube(a, b, .011, M_iron(), verts=8)
    # 犁:木辕+犁铧+扶手
    tube((.18, -.28, .06), (.52, .10, .62), .026, M_wood(True))
    tube((.52, .10, .62), (.62, .12, .30), .02, M_wood(True))
    box((.16, -.30, .07), (.30, .16, .03), M_iron(rust=True), rot=(.35, 0, .5))
    cyl((.05, -.38, .05), .005, .22, M_iron(), rot=(1.2, 0, .6), verts=12, r2=.06)
    # 扁担+箩筐x2
    tube((-.55, -.34, .52), (.55, -.34, .52), .02, M_bamboo())
    for x in (-.45, .45):
        tube((x, -.34, .52), (x, -.34, .34), .006, M_plain("rope", (.55, .44, .3), 1))
        lathe([(.10, 0), (.15, .03), (.17, .16), (.175, .24), (.165, .24), (.15, .15)],
              M_bamboo(), loc=(x, -.34, .08), seg=28)
        torus((x, -.34, .325), .172, .009, M_tex("bamboo", tint=(.82, .7, .48)))
        sph((x, -.34, .30), (.13, .13, .05), M_plain("grain", (.82, .68, .38), 1))
    rust_patches((.16, -.36, .09), (.1, .02, .03), int(3 + W * 10), SEED + 8)
    return "程序化"

def b_wine():
    lathe([(.001, 0), (.13, 0), (.185, .05), (.21, .16), (.205, .28), (.165, .40), (.105, .48),
           (.085, .52), (.095, .545), (.10, .55)], M_tex("pottery_brown", rough=.5), seg=40)
    for z, r_ in ((.16, .212), (.28, .207), (.40, .168)):  # 弦纹
        torus((0, 0, z), r_, .006, M_tex("pottery_brown", tint=(.8, .72, .66)))
    for s in (-1, 1):  # 双耳
        torus((s * .165, 0, .44), .045, .013, M_tex("pottery_brown"), rot=(0, math.pi / 2, 0))
    cyl((0, 0, .565), .105, .035, M_tex("cloth_red", rough=.95), verts=32)       # 红布封口
    cyl((0, 0, .545), .11, .018, M_plain("mud_seal", (.58, .48, .36), 1), verts=32)  # 封泥
    torus((0, 0, .535), .102, .008, M_plain("rope", (.6, .48, .32), 1))
    plane((0, -.203, .27), (.16, .20), M_tex("paper_jiu", rough=.9), rot=(math.pi / 2 - .12, 0, 0))  # 酒字贴
    # 旁置酒提+小坛
    lathe([(.001, 0), (.07, 0), (.105, .04), (.11, .1), (.085, .16), (.055, .19), (.06, .20)],
          M_tex("pottery_redclay", rough=.55), loc=(.36, .12, 0), seg=32)
    cyl((.36, .12, .205), .062, .02, M_tex("cloth_red"), verts=24)
    tube((-.30, -.18, .02), (-.30, -.18, .20), .011, M_bamboo())
    cyl((-.30, -.18, .035), .045, .07, M_bamboo(), verts=20)
    return "程序化"

def b_water():
    lathe([(.001, 0), (.24, 0), (.33, .06), (.365, .22), (.36, .42), (.325, .58), (.30, .66),
           (.315, .68), (.30, .68), (.285, .60), (.30, .45)], M_tex("pottery_black", rough=.42), seg=44)
    for z, r_ in ((.22, .368), (.42, .363)): torus((0, 0, z), r_, .008, M_tex("pottery_black", tint=(1.25, 1.2, 1.1)))
    cyl((0, 0, .60), .295, .008, M_plain("water", (.16, .38, .44), .06, alpha=.92), verts=40)  # 水面
    for rr in (.08, .16, .24): torus((.04, -.03, .606), rr, .0022, M_plain("ripple", (.65, .85, .88), .2))
    # 木盖半掩斜置
    cyl((.16, .10, .70), .30, .028, M_plank(), rot=(.16, -.10, 0), verts=36)
    box((.16, .10, .725), (.34, .05, .025), M_wood(True), rot=(.16, -.10, .4))
    # 水瓢挂缸沿
    sph((-.30, -.20, .60), (.075, .075, .045), M_tex("bamboo", tint=(1.05, .95, .7)))
    tube((-.30, -.20, .62), (-.40, -.30, .74), .011, M_bamboo())
    cyl((-.30, -.20, .625), .058, .006, M_plain("water", (.16, .38, .44), .06, alpha=.92), verts=24)
    # 缸底苔藓/水渍wear
    cyl((0, 0, .035), .345, .07, M_plain("algae", (.3, .42, .26), 1), verts=40)
    return "程序化"

def b_mill():
    box((0, 0, .16), (.78, .78, .32), M_tex("stone", repeat=(2, 1)))            # 磨台石座
    cyl((0, 0, .38), .36, .12, M_tex("stone", repeat=(3, 1)), verts=40)          # 下磨盘
    torus((0, 0, .445), .30, .018, M_tex("stone", tint=(.85, .85, .82)))         # 出粉槽沿
    cyl((0, 0, .515), .35, .14, M_tex("stone", repeat=(3, 1)), verts=40)         # 上磨盘
    cyl((0, 0, .60), .055, .05, M_plain("hole", (.16, .15, .14), 1), verts=24)   # 磨眼
    cyl((0, 0, .615), .045, .03, M_tex("flour", rough=1), verts=24)              # 眼内麦粒粉
    r = random.Random(SEED + 11)
    for i in range(24):  # 齿槽放射纹(顶面凹槽条)
        a = i / 24 * 6.28
        box((.24 * math.cos(a), .24 * math.sin(a), .587), (.16, .014, .006),
            M_tex("stone", tint=(.72, .72, .7)), rot=(0, 0, a), bevel=0)
    # 磨架+推杆
    tube((.30, 0, .55), (.78, -.30, .55), .024, M_wood(True))
    tube((.78, -.30, .55), (.78, -.30, .10), .02, M_tex("wood_light"))
    box((.33, 0, .55), (.09, .09, .09), M_wood(True))
    cyl((0, 0, .66), .022, .16, M_wood(True), verts=16)                          # 中轴
    # 面粉堆+簸箕+麦粒袋
    cyl((.42, .38, .035), .16, .07, M_tex("flour", rough=1), verts=28, r2=.02)
    lathe([(.05, 0), (.20, .02), (.24, .06), (.23, .065)], M_bamboo(), loc=(-.48, -.38, 0), seg=32)
    sph((-.48, -.38, .055), (.17, .17, .035), M_plain("wheat", (.8, .64, .34), 1))
    sph((.55, -.42, .13), (.17, .14, .14), M_tex("cloth_brown", rough=1))
    torus((.55, -.42, .26), .07, .012, M_plain("rope", (.6, .48, .32), 1))
    return "程序化"

def b_counter():
    import_cc0("wooden_bookshelf_worn", (1.9, .38, 1.9), loc=(0, .34, 0), max_tris=6000)   # 货架
    import_cc0("chinese_console_table", (1.6, .42, .92), loc=(0, -.28, 0), max_tris=6000)  # 柜台(条案)
    r = random.Random(SEED + 12)
    goods_cols = [(.72, .2, .16), (.2, .42, .66), (.24, .55, .34), (.85, .62, .2), (.55, .3, .62), (.9, .85, .7)]
    for i in range(12):  # 货品x12:瓶罐包袱分色(架上两层+台面)
        layer = i // 6; x = -.78 + (i % 6) * .31; z = 1.02 + layer * .52; y = .30
        c = goods_cols[i % 6]
        if i % 3 == 0:
            lathe([(.001, 0), (.05, 0), (.065, .06), (.04, .15), (.028, .19), (.034, .21)],
                  M_plain(f"goods_{i}", c, .35), loc=(x, y, z), seg=24)
        elif i % 3 == 1:
            cyl((x, y, z + .09), .062, .18, M_tex("pottery_brown", tint=tuple(v * 1.4 for v in c)), verts=24)
            cyl((x, y, z + .19), .066, .025, M_wood(True), verts=24)
        else:
            sph((x, y, z + .085), (.085, .075, .085), M_plain(f"goods_{i}", c, .95))
            torus((x, y, z + .16), .035, .008, M_plain("rope", (.6, .48, .32), 1))
    # 台面:算盘+账本+戥秤
    box((-.45, -.28, .945), (.34, .16, .028), M_wood(True), rot=(0, 0, .15))
    for i in range(9):
        x = -.58 + i * .032
        tube((x, -.345, .965), (x + .02, -.215, .965), .0025, M_iron(), verts=6)
        for j in range(4):
            sph((x + .004 + j * .004, -.325 + j * .026, .968), (.011, .011, .009),
                M_tex("wood_dark"), )
    box((.18, -.30, .94), (.24, .17, .025), M_tex("book_page", rough=.9), rot=(0, 0, -.2))
    box((.18, -.30, .928), (.25, .18, .012), M_tex("cloth_blue"), rot=(0, 0, -.2))
    tube((.55, -.38, .95), (.55, -.38, 1.22), .008, M_wood(True))
    tube((.38, -.38, 1.20), (.72, -.38, 1.20), .005, M_wood(True))
    for x in (.40, .70):
        cyl((x, -.38, 1.10), .055, .012, M_plain("brass", (.72, .55, .25), .35, .9), verts=20)
        tube((x, -.38, 1.20), (x, -.38, 1.11), .0025, M_plain("rope", (.6, .48, .32), 1), verts=6)
    return "CC0资产(Poly Haven旧书架+中式条案)+程序化货品"

def b_crate():
    import_cc0("wooden_crate_02", (.62, .45, .40), loc=(0, 0, 0), max_tris=5000)
    box((0, 0, .425), (.64, .47, .045), M_plank())                               # 箱盖
    for x in (-.28, .28): box((x, 0, .45), (.06, .48, .02), M_wood(True))
    for x in (-.30, .30):                                                        # 铁角包边
        for y in (-.21, .21): box((x, y, .20), (.035, .035, .42), M_iron(rust=True))
    box((0, -.235, .36), (.09, .02, .12), M_plain("brass", (.66, .5, .24), .4, .85))  # 铜扣
    plane((.14, -.238, .24), (.085, .30), M_tex("seal_strip", rough=.9), rot=(math.pi / 2, 0, 0))  # 封条
    # 旁叠小箱+麻袋
    box((.52, .18, .16), (.42, .34, .32), M_plank(), rot=(0, 0, .18))
    sph((-.5, .22, .15), (.19, .16, .16), M_tex("cloth_brown", rough=1))
    torus((-.5, .22, .30), .08, .013, M_plain("rope", (.6, .48, .32), 1))
    rust_patches((.3, -.22, .3), (.02, .01, .15), int(2 + W * 8), SEED + 13)
    return "CC0资产(Poly Haven木箱)+程序化盖封条"

def b_stove():
    brick = mat("acg_brick", acg="Bricks097", rough=.95, wear=W, repeat=(2, 1), tint=(.62, .72, .88))
    box((0, .05, .325), (1.0, .62, .65), brick)                                  # 灶体青砖(调色)
    box((0, .05, .675), (1.06, .68, .05), mat("acg_plaster_s", acg="Plaster001", rough=.95, wear=W))  # 灶台面灰泥
    # 灶口拱形:黑洞+拱砖环+柴火+火光
    cyl((0, -.27, .26), .17, .06, M_plain("firebox", (.07, .05, .04), 1), rot=(math.pi / 2, 0, 0), verts=28)
    torus((0, -.30, .26), .175, .028, brick, rot=(0, 0, 0))
    for i in range(5):
        a = -.5 + i * .25
        tube((a * .18, -.30, .13), (a * .05, -.16, .24), .02, M_tex("wood_dark"), verts=10)
    sph((0, -.24, .20), (.09, .05, .07), M_plain("flame", (1, .5, .14), .5, emission=(1, .42, .08)))
    sph((0, -.24, .27), (.05, .035, .06), M_plain("flame2", (1, .78, .3), .5, emission=(1, .65, .18)))
    # 铁锅+汤面+锅耳+锅铲
    lathe([(.10, 0), (.22, .02), (.275, .09), (.285, .15), (.275, .155), (.25, .10), (.16, .05)],
          M_iron(rust=True), loc=(-.12, .02, .66), seg=40)
    cyl((-.12, .02, .775), .24, .008, M_plain("soup", (.82, .58, .3), .18), verts=36)
    for s in (-1, 1): torus((-.12 + s * .29, .02, .79), .032, .008, M_iron(), rot=(0, math.pi / 2, 0))
    tube((.05, -.06, .80), (.30, -.22, .92), .009, M_iron())
    box((.33, -.24, .94), (.09, .07, .012), M_iron(), rot=(.4, 0, -.6))
    # 烟囱段+蒸汽感小罐+柴堆
    box((.36, .28, .92), (.26, .26, .52), brick)
    box((.36, .28, 1.20), (.32, .32, .05), M_tex("tile", rough=.9))
    lathe([(.001, 0), (.06, 0), (.075, .06), (.05, .12), (.055, .135)],
          M_tex("pottery_brown", rough=.5), loc=(.34, -.14, .70), seg=28)
    for i in range(6):
        tube((-.72, -.18 + (i % 3) * .09, .05 + (i // 3) * .09), (-.38, -.16 + (i % 3) * .09, .05 + (i // 3) * .09),
             .032, M_tex("wood_old"), verts=12)
    rust_patches((-.12, -.26, .74), (.15, .01, .05), int(3 + W * 12), SEED + 14)
    return "程序化+CC0材质(砖/灰泥)"

def b_wall():
    plaster = mat("acg_plaster", acg="Plaster001", rough=.96, wear=W, repeat=(2.4, 1.6), tint=(1.02, .98, .9))
    brick = mat("acg_brick_w", acg="Bricks097", rough=.95, wear=W, repeat=(2, 1), tint=(.6, .7, .86))
    box((0, 0, .20), (3.0, .38, .40), M_tex("stone", repeat=(3, 1)))             # 条石台基
    box((0, 0, 1.70), (3.0, .24, 2.6), plaster)                                  # 白灰泥墙(层高3.0)
    # 木柱x3+横枋
    for x in (-1.42, 0, 1.42): cyl((x, -.10, 1.70), .085, 2.6, M_wood(True), verts=20)
    box((0, -.13, 2.92), (3.05, .10, .14), M_wood(True))
    box((0, -.13, .48), (3.05, .08, .10), M_wood(True))
    # 木窗:框+窗棂格+窗纸透光+窗台
    wx, wz = -.72, 1.75
    box((wx, -.14, wz), (.98, .07, 1.18), M_wood(True))
    plane((wx, -.165, wz), (.86, 1.06), M_plain("win_paper", (.98, .92, .78), .9, emission=(.9, .75, .45)),
          rot=(math.pi / 2, 0, 0))
    for i in range(5): box((wx - .36 + i * .18, -.175, wz), (.028, .03, 1.06), M_wood(True), bevel=0)
    for i in range(6): box((wx, -.175, wz - .45 + i * .18), (.86, .03, .028), M_wood(True), bevel=0)
    box((wx, -.20, wz - .63), (1.06, .16, .06), M_tex("stone"))
    # 木门半开
    box((.78, -.13, 1.42), (.92, .06, 2.0), M_plank())
    for i in range(4): box((.45 + i * .22, -.17, 1.42), (.03, .02, 1.9), M_wood(True), bevel=0)
    torus((.48, -.19, 1.45), .05, .009, M_iron(rust=True))
    plane((.78, -.168, 2.18), (.30, .30), M_tex("paper_fu", rough=.9), rot=(math.pi / 2, 0, .03))
    # 屋檐:坡屋面基+瓦垄筒瓦列+檐口滴水,坡30°
    roof = mat("acg_roof", acg="RoofingTiles013A", rough=.92, wear=W, repeat=(3, 1), tint=(.85, .9, 1.0))
    box((0, .18, 3.28), (3.3, 1.05, .07), roof, rot=(math.radians(30), 0, 0))
    r = random.Random(SEED + 15)
    missing = int(W * 8)
    for i in range(22):  # 筒瓦垄
        x = -1.55 + i * .148
        if r.random() < missing / 22: continue  # wear缺瓦
        tube((x, -.28, 3.02), (x, .62, 3.54), .052, M_tex("tile", rough=.85), verts=12)
    box((0, .66, 3.58), (3.34, .16, .12), M_tex("tile", tint=(.8, .82, .86)))    # 屋脊
    for i in range(22):  # 檐口滴水瓦当
        cyl((-1.55 + i * .148, -.30, 3.00), .055, .03, M_tex("tile", tint=(.9, .92, .95)),
            rot=(math.pi / 2 - .5, 0, 0), verts=16)
    # 椽子出檐
    for i in range(13): tube((-1.5 + i * .25, -.05, 2.96), (-1.5 + i * .25, -.34, 2.86), .028, M_wood(True), verts=10)
    # wear剥落露砖(面积∝wear^1.5)+苔藓带+雨痕
    for i in range(int(2 + W ** 1.5 * 16)):
        x, z = r.uniform(-1.4, 1.4), r.uniform(.55, 2.7)
        if abs(x - wx) < .55 and abs(z - wz) < .65: continue
        if abs(x - .78) < .5 and z < 2.45: continue
        box((x, -.125, z), (r.uniform(.12, .34), .012, r.uniform(.1, .28)), brick, rot=(0, 0, r.uniform(-.2, .2)), bevel=0)
    box((0, -.20, .42), (3.0, .02, .12), M_plain("moss", (.32, .46, .26), 1), bevel=0)
    return "程序化+CC0材质(灰泥/砖/屋瓦)"

BUILDERS = {"steamer_buns": b_steamer, "medicine_cabinet": b_medicine, "anvil_bellows": b_anvil,
            "table_chairs": b_table_chairs, "bowl_teapot": b_bowl_teapot, "lantern": b_lantern,
            "cloth_bolts": b_cloth, "farm_tools": b_farm, "wine_jar": b_wine, "water_vat": b_water,
            "millstone": b_mill, "counter_shelf": b_counter, "crate": b_crate,
            "stove_pot": b_stove, "building_wall": b_wall}
SOURCE = {}  # builder返回值填充

# ---------- 导出+渲染 ----------
def clear_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    _mat_cache.clear()

def bbox(objs):
    bpy.context.view_layer.update()
    pts = [o.matrix_world @ Vector(c) for o in objs if o.type == 'MESH' for c in o.bound_box]
    mn = Vector((min(p[i] for p in pts) for i in range(3)))
    mx = Vector((max(p[i] for p in pts) for i in range(3)))
    return mn, mx

def tri_count():
    dg = bpy.context.evaluated_depsgraph_get()
    total = 0
    for o in bpy.context.scene.objects:
        if o.type != 'MESH': continue
        ev = o.evaluated_get(dg); me = ev.to_mesh()
        total += sum(len(p.vertices) - 2 for p in me.polygons)
        ev.to_mesh_clear()
    return total

def look_at(cam, target):
    d = Vector(target) - cam.location
    cam.rotation_euler = d.to_track_quat('-Z', 'Y').to_euler()

def setup_render(center, radius):
    sc = bpy.context.scene
    sc.render.engine = 'CYCLES'
    sc.cycles.samples = 14; sc.cycles.use_adaptive_sampling=True; sc.cycles.adaptive_threshold=0.04; sc.cycles.use_denoising = True
    sc.cycles.device = 'CPU'; sc.cycles.max_bounces = 4
    sc.render.resolution_x = 520; sc.render.resolution_y = 400
    sc.view_settings.view_transform = 'Standard'
    world = bpy.data.worlds.new("W"); sc.world = world; world.use_nodes = True
    bg = world.node_tree.nodes["Background"]
    bg.inputs[0].default_value = (.78, .82, .88, 1); bg.inputs[1].default_value = .55
    # 地面(不入GLB:导出后才加)
    bpy.ops.mesh.primitive_plane_add(size=radius * 7, location=(center[0], center[1], -0.001))
    g = bpy.context.object
    g.data.materials.append(mat("ground", tex="ground", rough=1, repeat=(6, 6)))
    bpy.ops.object.light_add(type='SUN', location=(center[0] + 3, center[1] - 3, 5))
    sun = bpy.context.object; sun.data.energy = 3.2; sun.data.angle = .12
    sun.rotation_euler = (math.radians(52), 0, math.radians(38))
    bpy.ops.object.light_add(type='AREA', location=(center[0] - 2.5, center[1] - 2.5, 3))
    fill = bpy.context.object; fill.data.energy = 180; fill.data.size = 3
    look_at(fill, center)
    bpy.ops.object.camera_add()
    cam = bpy.context.object; sc.camera = cam; cam.data.lens = 42
    return cam

def render_view(cam, center, radius, az_deg, el_deg, path, dist_mul=1.0, target=None):
    az, el = math.radians(az_deg), math.radians(el_deg)
    dist = radius * 3.1 * dist_mul
    t = Vector(target or center)
    cam.location = t + Vector((dist * math.cos(el) * math.sin(az),
                               -dist * math.cos(el) * math.cos(az), dist * math.sin(el)))
    look_at(cam, t)
    bpy.context.scene.render.filepath = path
    bpy.ops.render.render(write_still=True)
    print("RENDERED", path)

def main():
    manifest = {"seed": SEED, "age": AGE, "wealth": WEALTH, "items": []}
    extra_views = {"medicine_cabinet", "steamer_buns", "building_wall"}
    for item_id, builder in BUILDERS.items():
        if ONLY and item_id not in ONLY: continue
        global W
        item = PARAMS[item_id]; W = wear_of(item)
        clear_scene()
        source = builder()
        objs = list(bpy.context.scene.objects)
        mn, mx = bbox(objs); center = (mn + mx) / 2
        dims = [round(mx[i] - mn[i], 3) for i in range(3)]
        tris = tri_count()
        glb = os.path.join(GLB_DIR, item_id + ".glb")
        bpy.ops.export_scene.gltf(filepath=glb, export_format='GLB', export_apply=True, export_yup=True, export_image_format='JPEG')
        radius = max(dims) * .62 + .12
        cam = setup_render(center, radius)
        render_view(cam, center, radius, 32, 24, os.path.join(RENDER_DIR, item_id + ".png"))
        if item_id in extra_views:
            render_view(cam, center, radius, 0, 8, os.path.join(RENDER_DIR, item_id + "_front.png"))
            render_view(cam, center, radius, 88, 14, os.path.join(RENDER_DIR, item_id + "_side.png"))
            render_view(cam, center, radius, 25, 68, os.path.join(RENDER_DIR, item_id + "_top.png"))
            render_view(cam, center, radius, 30, 18, os.path.join(RENDER_DIR, item_id + "_close.png"),
                        dist_mul=.52, target=(center[0], mn[1], center[2]))
        rec = {"id": item_id, "name": item["name"], "source": source, "wear": round(W, 3),
               "size_param_m": item["size_m"], "bbox_m": dims, "tris": tris,
               "glb": os.path.basename(glb), "glb_bytes": os.path.getsize(glb),
               "use": item["use"], "use_class": item["use_class"]}
        manifest["items"].append(rec)
        print("ITEM_DONE", json.dumps(rec, ensure_ascii=False))
    json.dump(manifest, open(os.path.join(OUT, "item3d_manifest.json"), "w"), ensure_ascii=False, indent=1)
    print("ALL_DONE", len(manifest["items"]))

main()
