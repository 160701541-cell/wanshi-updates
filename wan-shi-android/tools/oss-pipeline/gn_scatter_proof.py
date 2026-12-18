import bpy, random, os, json
bpy.ops.wm.read_factory_settings(use_empty=True)
# ground
bpy.ops.mesh.primitive_plane_add(size=24, location=(0,0,0))
ground=bpy.context.object; ground.name="Ground"
mat=bpy.data.materials.new("GroundMat"); mat.use_nodes=True
mat.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value=(0.25,0.45,0.2,1)
ground.data.materials.append(mat)
# instance source: cone tree
bpy.ops.mesh.primitive_cone_add(vertices=8, radius1=0.5, depth=1.8, location=(0,0,0.9))
tree=bpy.context.object; tree.name="TreeSrc"
tm=bpy.data.materials.new("TreeMat"); tm.use_nodes=True
tm.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value=(0.1,0.35,0.12,1)
tree.data.materials.append(tm)
# GN on ground: distribute + instance + realize
mod=ground.modifiers.new("Scatter","NODES")
ng=bpy.data.node_groups.new("ScatterGN","GeometryNodeTree")
mod.node_group=ng
ng.interface.new_socket("Geometry",in_out='INPUT',socket_type='NodeSocketGeometry')
ng.interface.new_socket("Geometry",in_out='OUTPUT',socket_type='NodeSocketGeometry')
inp=ng.nodes.new("NodeGroupInput"); out=ng.nodes.new("NodeGroupOutput")
dist=ng.nodes.new("GeometryNodeDistributePointsOnFaces")
dist.distribute_method='POISSON'; dist.inputs["Density Max"].default_value=1.2
dist.inputs["Distance Min"].default_value=0.9; dist.inputs["Seed"].default_value=42
inst=ng.nodes.new("GeometryNodeInstanceOnPoints")
objinfo=ng.nodes.new("GeometryNodeObjectInfo"); objinfo.inputs["Object"].default_value=tree
join=ng.nodes.new("GeometryNodeJoinGeometry")
real=ng.nodes.new("GeometryNodeRealizeInstances")
ng.links.new(inp.outputs[0],dist.inputs["Mesh"])
ng.links.new(dist.outputs["Points"],inst.inputs["Points"])
ng.links.new(objinfo.outputs["Geometry"],inst.inputs["Instance"])
ng.links.new(inp.outputs[0],join.inputs[0]); ng.links.new(inst.outputs[0],join.inputs[0])
ng.links.new(join.outputs[0],real.inputs[0]); ng.links.new(real.outputs[0],out.inputs[0])
tree.hide_render=True; tree.hide_viewport=True
# evaluate count
dg=bpy.context.evaluated_depsgraph_get(); ev=ground.evaluated_get(dg)
mesh=ev.to_mesh(); tris=sum(len(p.vertices)-2 for p in mesh.polygons)
print("GN_PROOF tris=",tris,"verts=",len(mesh.vertices))
outdir=os.path.expanduser("~/workspace/wanshi-oss-pipeline/out")
bpy.ops.object.select_all(action='DESELECT'); ground.select_set(True)
bpy.context.view_layer.objects.active=ground
bpy.ops.export_scene.gltf(filepath=os.path.join(outdir,"gn_scatter.glb"),export_format='GLB',use_selection=True,export_apply=True)
# camera+sun+cycles cpu render
bpy.ops.object.camera_add(location=(14,-14,12),rotation=(1.05,0,0.785))
bpy.context.scene.camera=bpy.context.object
bpy.ops.object.light_add(type='SUN',location=(5,-5,10))
sc=bpy.context.scene; sc.render.engine='CYCLES'; sc.cycles.samples=16; sc.cycles.device='CPU'
sc.render.resolution_x=640; sc.render.resolution_y=480
sc.render.filepath=os.path.join(outdir,"gn_scatter.png")
bpy.ops.render.render(write_still=True)
print("GN_PROOF_DONE", os.path.getsize(os.path.join(outdir,"gn_scatter.glb")), os.path.getsize(sc.render.filepath))
