import bpy, math, os, sys
from mathutils import Vector
argv=sys.argv[sys.argv.index('--')+1:]
OUTDIR=argv[0]
bpy.ops.wm.read_factory_settings(use_empty=True)
sc=bpy.context.scene
sc.render.engine='CYCLES'; sc.cycles.samples=4; sc.cycles.use_denoising=True; sc.cycles.device='CPU'
sc.render.resolution_x=640; sc.render.resolution_y=480
sc.view_settings.view_transform='AgX'; sc.view_settings.look='AgX - Base Contrast'; sc.view_settings.exposure=-0.25
world=bpy.data.worlds.new('W'); sc.world=world; world.use_nodes=True
world.node_tree.nodes['Background'].inputs[0].default_value=(0.45,0.55,0.65,1)
world.node_tree.nodes['Background'].inputs[1].default_value=0.55

def mat(name,rgb,rough=0.85,emit=None,estr=0):
    m=bpy.data.materials.new(name); m.use_nodes=True
    b=m.node_tree.nodes['Principled BSDF']
    lin=tuple(c/12.92 if c<=0.04045 else ((c+0.055)/1.055)**2.4 for c in rgb)
    b.inputs['Base Color'].default_value=(*lin,1); b.inputs['Roughness'].default_value=rough
    b.inputs['Specular IOR Level'].default_value=0.18
    # noise variation to avoid flat toy color
    nt=m.node_tree; tc=nt.nodes.new('ShaderNodeTexCoord'); nz=nt.nodes.new('ShaderNodeTexNoise')
    nz.inputs['Scale'].default_value=3.0; nz.inputs['Detail'].default_value=5
    nt.links.new(tc.outputs['Object'],nz.inputs['Vector'])
    rp=nt.nodes.new('ShaderNodeValToRGB'); rp.color_ramp.elements[0].color=(0.72,0.70,0.68,1); rp.color_ramp.elements[1].color=(1.05,1.03,1.0,1)
    nt.links.new(nz.outputs['Fac'],rp.inputs['Fac'])
    mx=nt.nodes.new('ShaderNodeMixRGB'); mx.blend_type='MULTIPLY'; mx.inputs['Fac'].default_value=1
    mx.inputs[1].default_value=(*lin,1); nt.links.new(rp.outputs['Color'],mx.inputs[2]); nt.links.new(mx.outputs['Color'],b.inputs['Base Color'])
    if emit: b.inputs['Emission Color'].default_value=(*emit,1); b.inputs['Emission Strength'].default_value=estr
    return m
PLASTER=mat('plaster',(0.72,0.66,0.56),0.92)   # muted, not white
PLASTER_IN=mat('plaster_in',(0.66,0.58,0.47),0.95)
BRICK=mat('brick',(0.38,0.42,0.45),0.9)
TILE=mat('tile',(0.20,0.23,0.26),0.82)
WOOD=mat('wood',(0.32,0.21,0.13),0.8)
WOOD2=mat('wood2',(0.45,0.32,0.19),0.85)
RED=mat('red',(0.45,0.10,0.08),0.75)
STONE=mat('stone',(0.42,0.42,0.40),0.95)
GROUND=mat('ground',(0.45,0.40,0.30),0.97)
PAPER=mat('paper',(0.85,0.78,0.62),0.94,emit=(1,0.75,0.45),estr=0.25)
FABRIC=mat('fabric',(0.25,0.35,0.38),0.95)
FABRIC2=mat('fabric2',(0.55,0.38,0.25),0.95)
CERAMIC=mat('ceramic',(0.35,0.45,0.42),0.45)
IRON=mat('iron',(0.15,0.15,0.16),0.5)
LEAF=mat('leaf',(0.22,0.38,0.20),0.9)

def box(name,loc,scale,material,rot=(0,0,0)):
    bpy.ops.mesh.primitive_cube_add(location=loc,rotation=rot)
    o=bpy.context.object; o.name=name; o.dimensions=scale
    bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
    if material: o.data.materials.append(material)
    pass # bevel removed for CPU speed
    return o
def cyl(name,loc,radius,depth,material,rot=(0,0,0)):
    bpy.ops.mesh.primitive_cylinder_add(location=loc,radius=radius,depth=depth,rotation=rot,vertices=20)
    o=bpy.context.object; o.name=name
    if material: o.data.materials.append(material)
    return o

# Ground street + yard (continuous, no loading boundary)
box('ground',(0,0,-0.05),(40,30,0.1),GROUND)
for i in range(-6,7): box(f'slab{i}',(i*1.05,-5.2,0.02),(0.95,2.6,0.06),STONE)
# House: interior 7 x 5 m, walls 0.24 thick, height 3.0, front wall y=-2.5 with door gap x[-0.55,0.55], windows
# back/side walls
box('wall_back',(0,2.5,1.5),(7.24,0.24,3.0),PLASTER)
box('wall_left',(-3.5,0,1.5),(0.24,5.24,3.0),PLASTER)
box('wall_right',(3.5,0,1.5),(0.24,5.24,3.0),PLASTER)
# front segments
# front wall with real window holes (x -2.6..-1.4 and 1.4..2.6, z 1.2..2.3)
for cx,w in [(-3.11,1.02),(-0.975,0.85),(0.975,0.85),(3.11,1.02)]:
    box('front_seg',(cx,-2.5,1.5),(w,0.24,3.0),PLASTER)
for cx in (-2.0,2.0):
    box('front_win_low',(cx,-2.5,0.6),(1.2,0.24,1.2),PLASTER)
    box('front_win_high',(cx,-2.5,2.65),(1.2,0.24,0.7),PLASTER)
box('ceiling',(0,0,3.08),(7.24,5.24,0.12),WOOD2)
box('front_top',(0,-2.5,2.6),(1.1,0.24,0.8),PLASTER)
# brick skirt
for loc,scale in [((0,-2.66,0.35),(7.3,0.1,0.7)),((0,2.66,0.35),(7.3,0.1,0.7)),((-3.66,0,0.35),(0.1,5.3,0.7)),((3.66,0,0.35),(0.1,5.3,0.7))]:
    box('skirt',loc,scale,BRICK)
# interior floor wood planks + threshold stone (walk-over, no teleport)
box('floor',(0,0,0.03),(7.0,5.0,0.06),WOOD2)
box('threshold',(0,-2.5,0.05),(1.3,0.5,0.1),STONE)
# roof: two slabs + ridge, eaves; ceiling beams visible inside
for s in (-1,1):
    box('roof',(0,s*1.55,3.85),(8.2,3.6,0.14),TILE,rot=(s*math.radians(28),0,0))
box('ridge',(0,0,4.72),(8.2,0.35,0.22),TILE)
for i in range(-3,4): box('beam',(i*1.0,0,3.02),(0.14,5.0,0.16),WOOD)
for i in range(-7,8):
    for s in (-1,1): box('tile_rib',(i*0.5,s*1.55,3.94),(0.07,3.55,0.05),TILE,rot=(s*math.radians(28),0,0))
# windows front: paper lattice (light enters)
for cx in (-2.0,2.0):
    box('win_paper',(cx,-2.5,1.75),(1.2,0.06,1.1),PAPER)
    for dx in (-0.6,-0.3,0,0.3,0.6): box('win_bar',(cx+dx,-2.56,1.75),(0.05,0.05,1.15),WOOD)
    for dz in (-0.55,0,0.55): box('win_barh',(cx,-2.56,1.75+dz),(1.25,0.05,0.05),WOOD)
# Door: hinged at x=-0.55, origin offset via parent empty; angle set per shot
hinge=bpy.data.objects.new('door_hinge',None); sc.collection.objects.link(hinge); hinge.location=(-0.55,-2.5,0)
door=box('door',(0,0,1.1),(1.08,0.07,2.2),RED)
door.parent=hinge; door.location=(0.54,0,1.1)
for dz in (0.45,1.1,1.75):
    stud=cyl('stud',(0,0,0),0.035,0.04,IRON,rot=(math.radians(90),0,0)); stud.parent=hinge; stud.location=(0.85,-0.06,dz)
ring=cyl('ring',(0,0,0),0.09,0.03,IRON,rot=(math.radians(90),0,0)); ring.parent=hinge; ring.location=(0.92,-0.08,1.05)
# Interior partition with doorway (bedroom right), no door loading
box('part1',(1.2,1.35,1.5),(0.16,2.3,3.0),PLASTER_IN)
box('part2',(1.2,-1.85,1.5),(0.16,1.3,3.0),PLASTER_IN)
box('part_top',(1.2,-0.55,2.6),(0.16,1.3,0.8),PLASTER_IN)
# Furniture living: table, stools, cabinet, stove, jars, scroll
box('table',(-1.6,0.6,0.78),(1.5,0.9,0.08),WOOD)
for dx,dy in [(-0.65,-0.35),(0.65,-0.35),(-0.65,0.35),(0.65,0.35)]: box('tleg',(-1.6+dx,0.6+dy,0.38),(0.09,0.09,0.76),WOOD)
for x,y in [(-2.5,0.6),(-0.7,0.6),(-1.6,-0.25),(-1.6,1.45)]: cyl('stool',(x,y,0.28),0.19,0.56,WOOD2)
cyl('teapot',(-1.75,0.55,0.92),0.11,0.18,CERAMIC); cyl('cup',(-1.35,0.75,0.87),0.05,0.09,CERAMIC); cyl('cup2',(-1.35,0.4,0.87),0.05,0.09,CERAMIC)
box('cabinet',(-3.05,2.05,1.0),(0.75,0.45,2.0),WOOD)
for i in range(3): box('shelf',(-3.05,1.8,0.6+i*0.55),(0.65,0.06,0.05),WOOD2)
for i in range(4): cyl('jar',(-3.25+i*0.16,1.78,1.25),0.06,0.22,CERAMIC)
box('scroll',(-1.2,2.34,1.9),(0.7,0.05,1.3),PAPER)
box('stove',(-2.9,-1.7,0.45),(0.9,0.9,0.9),BRICK); cyl('pot',(-2.9,-1.7,1.0),0.28,0.22,IRON)
for i in range(3): cyl('firewood',(-2.1,-2.05+i*0.14,0.12),0.06,0.7,WOOD2,rot=(0,math.radians(90),0))
# Bedroom: bed, quilt, pillow, wardrobe, desk lamp
box('bed',(2.45,1.55,0.35),(1.7,2.1,0.35),WOOD); box('mattress',(2.45,1.55,0.58),(1.55,1.95,0.16),FABRIC); box('quilt',(2.45,1.25,0.68),(1.5,1.3,0.1),FABRIC2); box('pillow',(2.45,2.25,0.7),(0.7,0.4,0.14),PAPER)
box('wardrobe',(3.05,-1.6,1.05),(0.7,0.9,2.1),WOOD); box('desk',(2.2,-2.0,0.75),(1.2,0.6,0.07),WOOD)
# Lanterns inside/outside (point lights)
def lantern(x,y,z,name):
    cyl(name,(x,y,z),0.16,0.32,mat(name+'m',(0.65,0.18,0.10),0.7,emit=(1,0.45,0.15),estr=1.6))
    ld=bpy.data.lights.new(name+'l','POINT'); ld.energy=55; ld.color=(1,0.62,0.35); ld.shadow_soft_size=0.25
    lo=bpy.data.objects.new(name+'l',ld); sc.collection.objects.link(lo); lo.location=(x,y,z)
lantern(-1.6,0.6,2.35,'lantern_in'); lantern(2.45,0.2,2.35,'lantern_bed'); lantern(-1.0,-3.1,2.3,'lantern_out'); lantern(1.0,-3.1,2.3,'lantern_out2')
# Neighbor houses + tree + well for seamless street context (simplified masses)
for cx,cy,ry in [(-8,-1,0.15),(8.5,0.5,-0.1),(-7,6,0.4)]:
    box('nb',(cx,cy,1.4),(5,4,2.8),PLASTER,rot=(0,0,ry))
    box('nb_roof',(cx,cy,3.4),(5.8,4.6,0.18),TILE,rot=(math.radians(18),0,ry))
cyl('tree_trunk',(5.2,-4.2,1.2),0.18,2.4,WOOD)
for dx,dy,dz,s in [(0,0,3.2,1.5),(0.8,0.3,2.8,1.1),(-0.8,-0.2,2.9,1.0)]:
    bpy.ops.mesh.primitive_ico_sphere_add(location=(5.2+dx,-4.2+dy,dz),radius=s,subdivisions=2)
    o=bpy.context.object; o.data.materials.append(LEAF); o.scale=(1,1,0.75)
cyl('well',(-4.8,-4.6,0.45),0.55,0.9,STONE)
# Sun
ld=bpy.data.lights.new('sun','SUN'); ld.energy=3.2; ld.angle=math.radians(4.5); ld.color=(1,0.9,0.78)
lo=bpy.data.objects.new('sun',ld); sc.collection.objects.link(lo); lo.rotation_euler=(math.radians(52),0,math.radians(-35))
# Character placeholder (scale reference, simple robed figure) positions per shot
char=[]
def make_char(x,y,ry):
    for o in char: bpy.data.objects.remove(o,do_unlink=True)
    char.clear()
    bpy.ops.mesh.primitive_cone_add(location=(x,y,0.85),radius1=0.34,radius2=0.16,depth=1.7,vertices=16)
    robe=bpy.context.object; robe.data.materials.append(FABRIC); char.append(robe)
    bpy.ops.mesh.primitive_uv_sphere_add(location=(x,y,1.88),radius=0.17)
    head=bpy.context.object; head.data.materials.append(mat('skin',(0.78,0.60,0.48),0.7)); char.append(head)
    bpy.ops.mesh.primitive_uv_sphere_add(location=(x,y+0.03,2.02),radius=0.13)
    hair=bpy.context.object; hair.data.materials.append(mat('hair',(0.08,0.07,0.07),0.9)); hair.scale=(1,1,0.8); char.append(hair)

cam_data=bpy.data.cameras.new('cam'); cam=bpy.data.objects.new('cam',cam_data); sc.collection.objects.link(cam); sc.camera=cam
cam_data.lens=28; cam_data.clip_end=200
def look(cam,loc,target):
    cam.location=loc; d=Vector(target)-Vector(loc); cam.rotation_euler=d.to_track_quat('-Z','Y').to_euler()
shots=[
 ('01_street', 0,   (0,-1.9,0),   (4.6,-9.5,3.2),(0,-1.5,1.4)),   # street, door closed
 ('02_threshold',-105,(0,-2.5,0),  (2.2,-6.2,2.0),(0,-0.5,1.3)),   # door pushed open, at threshold
 ('03_inside',  -105,(-0.6,-0.9,0),(-3.05,-2.0,2.1),(1.2,1.4,0.9)), # inside living looking to bedroom
 ('04_lookout', -105,(0.4,-1.2,0), (2.9,1.9,2.0),(-0.6,-4.5,1.2)), # inside looking out to street
]
os.makedirs(OUTDIR,exist_ok=True)
for name,angle,(cx,cy,_),cloc,target in shots:
    hinge.rotation_euler=(0,0,math.radians(angle))
    make_char(cx,cy,0)
    look(cam,cloc,target)
    sc.render.filepath=os.path.join(OUTDIR,name+'.png')
    bpy.ops.render.render(write_still=True)
    print('SHOT',name)
# export GLB whole seamless scene (interior+exterior one asset)
bpy.ops.export_scene.gltf(filepath=os.path.join(OUTDIR,'seamless_house.glb'),export_format='GLB')
print('DONE')
