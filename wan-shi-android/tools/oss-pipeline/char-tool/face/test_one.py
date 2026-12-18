import bpy
bpy.ops.preferences.addon_enable(module="bl_ext.user_default.mpfb")
from bl_ext.user_default.mpfb.services.humanservice import HumanService
from bl_ext.user_default.mpfb.services.targetservice import TargetService
macro = TargetService.get_default_macro_info_dict()
macro.update({"gender":0.0,"age":0.9,"muscle":0.4,"weight":0.45,"height":0.45})
macro["race"]={"asian":1.0,"caucasian":0.0,"african":0.0}
obj = HumanService.create_human(mask_helpers=False, detailed_helpers=False, extra_vertex_groups=False, feet_on_ground=True, scale=0.1, macro_detail_dict=macro)
print("OBJ", obj.name, len(obj.data.vertices), len(obj.data.polygons))
print("DIMS", tuple(round(v,3) for v in obj.dimensions))
print("KEYS", [k.name for k in obj.data.shape_keys.key_blocks][:15] if obj.data.shape_keys else None)
zs=[v.co.z for v in obj.data.vertices]; print("Z range", min(zs), max(zs))
# evaluated (shape keys applied)
dg=bpy.context.evaluated_depsgraph_get(); ev=obj.evaluated_get(dg)
zs=[v.co.z for v in ev.data.vertices]; print("EVAL Z", min(zs), max(zs), "verts", len(ev.data.vertices))
