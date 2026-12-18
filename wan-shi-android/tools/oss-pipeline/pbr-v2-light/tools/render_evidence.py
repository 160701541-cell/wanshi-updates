"""Blender Cycles 近似渲染证据：场景参数全部读管线生成的 JSON 预设，
不手调单场景。用法: blender -b --python render_evidence.py -- <json> <outdir>
注意: 这是参数可视化证据, 不是 Filament 真机截图。"""
import bpy, json, math, os, sys
argv = sys.argv[sys.argv.index("--") + 1:]
presets = {(p["hour"], p["weather"]): p for p in json.load(open(argv[0]))}
outdir = argv[1]; os.makedirs(outdir, exist_ok=True)

def mat(name, rgb, rough=0.9, metallic=0.0):
    m = bpy.data.materials.new(name); m.use_nodes = True
    bsdf = m.node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Base Color"].default_value = (*rgb, 1)
    bsdf.inputs["Roughness"].default_value = rough
    bsdf.inputs["Metallic"].default_value = metallic
    return m

def box(name, loc, scale, material):
    bpy.ops.mesh.primitive_cube_add(location=loc)
    o = bpy.context.object; o.name = name; o.scale = scale
    bpy.ops.object.transform_apply(scale=True)
    o.data.materials.append(material); return o

def build_scene(p):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    sc.render.engine = "CYCLES"; sc.cycles.samples = 32
    sc.cycles.device = "CPU"; sc.cycles.use_denoising = True
    sc.render.resolution_x, sc.render.resolution_y = 720, 405
    sc.view_settings.view_transform = "Standard"
    # 世界 = IBL 天空色 * 强度比例 (管线 ibl/30000)
    world = bpy.data.worlds.new("W"); sc.world = world; world.use_nodes = True
    bg = world.node_tree.nodes["Background"]
    bg.inputs[0].default_value = (*p["sky"], 1)
    bg.inputs[1].default_value = max(p["ibl"] / 30000.0, 0.02) * 1.2
    ground = mat("ground", (0.42, 0.48, 0.30), 0.95)
    wall = mat("wall", (0.90, 0.85, 0.76), 0.92)
    roof = mat("roof", (0.24, 0.29, 0.34), 0.80)
    wood = mat("wood", (0.45, 0.32, 0.20), 0.75)
    box("ground", (0, 8, -0.1), (30, 16, 0.1), ground)
    for i, x in enumerate((-12, -4, 4, 12)):
        box(f"house{i}", (x, 6, 1.6), (2.6, 2.2, 1.6), wall)
        r = box(f"roof{i}", (x, 6, 3.6), (3.0, 2.6, 0.5), roof)
        r.rotation_euler[0] = 0.0
        box(f"tree{i}", (x + 3.4, 3.5, 1.8), (0.18, 0.18, 1.8), wood)
        bpy.ops.mesh.primitive_ico_sphere_add(radius=1.5, location=(x + 3.4, 3.5, 4.2))
        bpy.context.object.data.materials.append(mat(f"leaf{i}", (0.25, 0.48, 0.22), 0.9))
    # 河面: 粗糙度/反射色直接取管线 WaterSpec
    water = mat("water", tuple(p["waterReflect"]), p["waterRough"])
    box("river", (0, -4.5, 0.02), (30, 3.2, 0.02), water)
    # 主光: 太阳或月光, 强度按 lux/20000 缩放, 曝光增益进 filmic exposure
    key = max(p["sun"], p["moon"])
    bpy.ops.object.light_add(type="SUN", location=(0, 0, 20))
    sun = bpy.context.object
    sun.data.energy = key / 20000.0
    sun.data.color = tuple(p["sunColor"]) if p["sun"] > 0 else (0.62, 0.72, 1.0)
    sun.rotation_euler = (math.radians(52), math.radians(18), math.radians(-35))
    sun.data.angle = math.radians(2.5)  # PCSS/DPCF 软边近似
    if p["lanternCd"] > 0:
        for x in (-10, 0, 10):
            bpy.ops.object.light_add(type="POINT", location=(x, 1.5, 3.0))
            pt = bpy.context.object
            pt.data.energy = p["lanternCd"] / 60.0
            pt.data.color = (1.0, 0.62, 0.32)
    sc.view_settings.exposure = math.log2(max(p["exposureGain"], 0.05)) - 1.2
    bpy.ops.object.camera_add(location=(0, -24, 11))
    cam = bpy.context.object; sc.camera = cam
    cam.rotation_euler = (math.radians(68), 0, 0)
    cam.data.lens = 32

for label, key in [("noon12", (12, 0)), ("dusk19", (19, 0)), ("night22", (22, 0))]:
    build_scene(presets[key])
    bpy.context.scene.render.filepath = os.path.join(outdir, f"light-{label}.png")
    bpy.ops.render.render(write_still=True)
    print("rendered", label, presets[key]["effectiveLux"])
