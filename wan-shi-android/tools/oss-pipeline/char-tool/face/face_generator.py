#!/usr/bin/env python3
"""万世人物脸部生产工具: characters.json 参数+种子 -> MPFB2(MakeHuman CC0资产) macro+脸部靶
-> 烘焙几何 -> GLB + 8脸近看渲染。MPFB代码GPL仅构建期工具,资产CC0,输出可商用闭源。
跑法: blender --background --factory-startup --python face_generator.py
前置: blender --command extension install-file -r user_default -e mpfb2-latest.zip
"""
import bpy, json, math, os, random, sys
from mathutils import Vector

ROOT = os.path.dirname(os.path.abspath(__file__))
TARGETS = os.path.join(ROOT, "mpfb/data/targets")
OUT = os.path.join(ROOT, "out"); os.makedirs(OUT, exist_ok=True)
SHEET = os.path.expanduser("~/workspace/your_files/char-tool"); os.makedirs(SHEET, exist_ok=True)
bpy.ops.preferences.addon_enable(module="bl_ext.user_default.mpfb")
from bl_ext.user_default.mpfb.services.humanservice import HumanService
from bl_ext.user_default.mpfb.services.targetservice import TargetService

SKIN = {"黝黑":(0.42,0.26,0.16),"麦色":(0.62,0.43,0.28),"中肤":(0.72,0.52,0.36),
        "白皙":(0.88,0.70,0.56),"冷白":(0.90,0.76,0.66)}
BUILD = {"slim":(0.35,0.30),"normal":(0.50,0.50),"sturdy":(0.78,0.55),"plump":(0.45,0.88)}
FACE_SHAPE = {  # 脸型 -> (靶路径, 权重) 列表
 "方脸":   [("head/head-square",0.7),("chin/chin-width-incr",0.5)],
 "瓜子脸": [("head/head-invertedtriangular",0.7),("chin/chin-triangle",0.5),("cheek/l-cheek-bones-incr",0.3),("cheek/r-cheek-bones-incr",0.3)],
 "圆脸":   [("head/head-round",0.8),("cheek/l-cheek-volume-incr",0.4),("cheek/r-cheek-volume-incr",0.4)],
 "圆润脸": [("head/head-round",0.9),("head/head-fat-incr",0.5),("cheek/l-cheek-volume-incr",0.6),("cheek/r-cheek-volume-incr",0.6)],
 "长脸":   [("head/head-oval",0.6),("head/head-scale-vert-incr",0.5),("chin/chin-height-incr",0.3)],
}
# 种子五官池: (靶名模板, 权重范围) l/r 成对同权重
DETAIL_POOL = [
 ("nose/nose-width1-{d}",0.5),("nose/nose-width2-{d}",0.5),("nose/nose-volume-{d}",0.45),
 ("nose/nose-hump-{d}",0.4),("nose/nose-point-width-{d}",0.45),("nose/nose-scale-vert-{d}",0.4),
 ("mouth/mouth-lowerlip-volume-{d}",0.45),("mouth/mouth-upperlip-volume-{d}",0.45),
 ("chin/chin-prominent-{d}",0.45),("chin/chin-width-{d}",0.45),
 ("forehead/forehead-temple-{d}",0.4),("eyebrows/eyebrows-angle-{d}",0.4),
]
PAIR_POOL = [  # {s}=l/r
 ("eyes/{s}-eye-scale-{d}",0.4),("eyes/{s}-eye-corner1-{d2}",0.35),
 ("cheek/{s}-cheek-bones-{d}",0.45),("cheek/{s}-cheek-volume-{d}",0.4),
]

def age_macro(age):
    pts=[(0,0.0),(2,0.08),(12,0.25),(25,0.50),(55,0.75),(90,1.0)]
    for (a0,v0),(a1,v1) in zip(pts,pts[1:]):
        if age<=a1: return v0+(v1-v0)*(age-a0)/(a1-a0)
    return 1.0

def target_path(rel):
    p=os.path.join(TARGETS,rel+".target.gz")
    return p if os.path.exists(p) else None

def load(obj, rel, w, applied):
    p=target_path(rel)
    if p and w>0.01:
        TargetService.load_target(obj,p,weight=w); applied.append([rel,round(w,2)])

def clean_scene():
    bpy.ops.object.select_all(action='SELECT'); bpy.ops.object.delete()
    for d in (bpy.data.meshes,bpy.data.cameras,bpy.data.lights):
        pass

def srgb(c): return tuple(v**2.2 for v in c)
def make_material(name,color,rough=0.55):
    m=bpy.data.materials.new(name); m.use_nodes=True
    bsdf=m.node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Base Color"].default_value=(*srgb(color),1)
    bsdf.inputs["Roughness"].default_value=rough
    if "Subsurface Weight" in bsdf.inputs: bsdf.inputs["Subsurface Weight"].default_value=0.25
    return m

def build_char(p):
    rng=random.Random(p["seed"]*7919)
    macro=TargetService.get_default_macro_info_dict()
    muscle,weight=BUILD[p["build"]]
    macro.update({"gender":0.0 if p["gender"]=="女" else 1.0,"age":age_macro(p["age"]),
                  "muscle":muscle,"weight":weight,"height":0.42+rng.uniform(0,0.16),
                  "proportions":0.5,"cupsize":0.45,"firmness":0.5})
    macro["race"]={"asian":1.0,"caucasian":0.0,"african":0.0}
    obj=HumanService.create_human(mask_helpers=True,detailed_helpers=False,extra_vertex_groups=True,
                                  feet_on_ground=True,scale=0.1,macro_detail_dict=macro)
    applied=[]
    for rel,w in FACE_SHAPE.get(p["face"],[]): load(obj,rel,w,applied)
    for tmpl,wmax in DETAIL_POOL:
        d=rng.choice(["incr","decr"]); load(obj,tmpl.format(d=d),rng.uniform(0.1,wmax),applied)
    for tmpl,wmax in PAIR_POOL:
        d=rng.choice(["incr","decr"]); d2=rng.choice(["up","down"]); w=rng.uniform(0.1,wmax)
        for s in ("l","r"): load(obj,tmpl.format(s=s,d=d,d2=d2),w,applied)
    if p["age"]>=50:
        load(obj,"head/head-age-incr",min(0.8,(p["age"]-45)/40),applied)
        for s in ("l","r"): load(obj,f"eyes/{s}-eye-bag-incr",0.5,applied)
        load(obj,"mouth/mouth-laugh-lines-in",0.5,applied)
    TargetService.bake_targets(obj)
    # 应用 mask 修饰器去掉 helper 几何
    bpy.context.view_layer.objects.active=obj
    for mod in list(obj.modifiers):
        try: bpy.ops.object.modifier_apply(modifier=mod.name)
        except Exception as e: print("mod apply fail",mod.name,e)
    obj.name=f"seed{p['seed']}_{p['name']}"
    obj.data.materials.clear()
    obj.data.materials.append(make_material("skin_"+str(p["seed"]),SKIN[p["skin"]]))
    for poly in obj.data.polygons: poly.use_smooth=True
    # 嘴唇材质(按 lips 顶点组)
    if "lips" in obj.vertex_groups:
        gi=obj.vertex_groups["lips"].index
        lip_mat=make_material("lips_"+str(p["seed"]),(0.55,0.25,0.22),0.45)
        obj.data.materials.append(lip_mat); li=len(obj.data.materials)-1
        for poly in obj.data.polygons:
            hits=sum(1 for vi in poly.vertices if any(g.group==gi and g.weight>0.3 for g in obj.data.vertices[vi].groups))
            if hits>=len(poly.vertices)//2+1: poly.material_index=li
    return obj,macro,applied

def head_center(obj):
    vs=[obj.matrix_world@v.co for v in obj.data.vertices]
    top=max(v.z for v in vs)
    head=[v for v in vs if v.z>top-0.30]
    c=sum(head,Vector())/len(head)
    return c,top,head

def add_hair(obj,p,center,top):
    """参数化发帽+发髻(占位层,正式发型资产另接): 按 hair 字段选髻位/双髻/高马尾"""
    hair_c=tuple(int(p["palette"]["hair"][i:i+2],16)/255 for i in (1,3,5))
    mat=make_material("hair_"+str(p["seed"]),hair_c,0.75)
    parts=[]
    def ball(name,loc,scale):
        bpy.ops.mesh.primitive_uv_sphere_add(segments=24,ring_count=16,location=loc)
        o=bpy.context.object; o.name=name; o.scale=scale
        bpy.ops.object.transform_apply(scale=True)
        o.data.materials.append(mat)
        for poly in o.data.polygons: poly.use_smooth=True
        parts.append(o); return o
    # 发帽: 略大于头顶的半球,后移上移露出脸
    ball("haircap",(center.x,center.y+0.05,top-0.068),(0.094,0.102,0.088))
    h=p["hair"]
    if "双髻" in h:
        for s in (-1,1): ball("bun",(center.x+s*0.085,center.y+0.01,top-0.045),(0.038,)*3)
    elif "高马尾" in h:
        ball("ponytail",(center.x,center.y+0.10,top-0.16),(0.035,0.045,0.16))
    elif "盘发" in h or "高髻" in h or "发髻" in h:
        ball("bun",(center.x,center.y+0.045,top-0.01),(0.045,0.045,0.04))
    # 眼球/虹膜/眉毛(参数化面部层)
    white=make_material("eyewhite",(0.95,0.93,0.90),0.25)
    iris=make_material("iris",(0.16,0.09,0.05),0.2)
    for s in (-1,1):
        bpy.ops.mesh.primitive_uv_sphere_add(segments=20,ring_count=14,
            location=(center.x+s*0.033,center.y-0.082,top-0.108))
        eye=bpy.context.object; eye.name="eyeball"; eye.scale=(0.0135,0.010,0.011)
        bpy.ops.object.transform_apply(scale=True); eye.data.materials.append(white); parts.append(eye)
        bpy.ops.mesh.primitive_uv_sphere_add(segments=16,ring_count=12,
            location=(center.x+s*0.033,center.y-0.090,top-0.108))
        ir=bpy.context.object; ir.name="iris"; ir.scale=(0.006,0.004,0.006)
        bpy.ops.object.transform_apply(scale=True); ir.data.materials.append(iris); parts.append(ir)
        bpy.ops.mesh.primitive_cube_add(location=(center.x+s*0.034,center.y-0.088,top-0.088))
        brow=bpy.context.object; brow.name="brow"; brow.scale=(0.020,0.005,0.004)
        brow.rotation_euler=(0,0,s*0.12); bpy.ops.object.transform_apply(scale=True)
        brow.data.materials.append(mat); parts.append(brow)
    return parts

def setup_render(center):
    sc=bpy.context.scene
    sc.render.engine='CYCLES'; sc.cycles.samples=16; sc.cycles.use_denoising=True; sc.cycles.device='CPU'
    sc.render.resolution_x=512; sc.render.resolution_y=512
    sc.world=bpy.data.worlds.new("W"); sc.world.use_nodes=True
    sc.world.node_tree.nodes["Background"].inputs[0].default_value=(0.75,0.78,0.82,1)
    sc.world.node_tree.nodes["Background"].inputs[1].default_value=0.35
    # 相机在脸前方(-Y),看向头部中心略下
    bpy.ops.object.camera_add(location=(center.x,center.y-0.62,center.z+0.02))
    cam=bpy.context.object; cam.data.lens=55
    direction=Vector((center.x,center.y,center.z-0.02))-cam.location
    cam.rotation_euler=direction.to_track_quat('-Z','Y').to_euler()
    sc.camera=cam
    for loc,energy in [((center.x-0.6,center.y-0.8,center.z+0.5),18),((center.x+0.7,center.y-0.4,center.z+0.2),8)]:
        bpy.ops.object.light_add(type='AREA',location=loc)
        li=bpy.context.object; li.data.energy=energy; li.data.size=0.6
        d=Vector(center)-li.location; li.rotation_euler=d.to_track_quat('-Z','Y').to_euler()

def main():
    chars=json.load(open(os.path.join(ROOT,"..","characters.json")))["characters"]
    stats=[]
    for p in chars:
        clean_scene()
        obj,macro,applied=build_char(p)
        center,top,head=head_center(obj)
        hair=add_hair(obj,p,center,top)
        setup_render(center)
        png=os.path.join(OUT,f"face_seed{p['seed']}.png")
        bpy.context.scene.render.filepath=png
        bpy.ops.render.render(write_still=True)
        # 导出 GLB(全身烘焙几何+发帽),Filament gltfio 可读
        bpy.ops.object.select_all(action='DESELECT')
        obj.select_set(True)
        for o in hair: o.select_set(True)
        glb=os.path.join(OUT,f"seed{p['seed']}_{p['name']}.glb")
        bpy.ops.export_scene.gltf(filepath=glb,export_format='GLB',use_selection=True,export_apply=True)
        tris=sum(len(poly.vertices)-2 for poly in obj.data.polygons)
        stats.append({"seed":p["seed"],"name":p["name"],"age":p["age"],"gender":p["gender"],"face":p["face"],
                      "macro":{k:(round(v,3) if isinstance(v,float) else v) for k,v in macro.items()},
                      "face_targets":applied,"verts":len(obj.data.vertices),"tris":tris,
                      "height_m":round(top,3),"glb":os.path.basename(glb),"glb_bytes":os.path.getsize(glb),
                      "png":os.path.basename(png)})
        print("DONE",p["seed"],p["name"],"verts",len(obj.data.vertices),"tris",tris,"h",round(top,3))
    json.dump(stats,open(os.path.join(OUT,"face_stats.json"),"w"),ensure_ascii=False,indent=1)
    print("ALL DONE",len(stats))

main()
