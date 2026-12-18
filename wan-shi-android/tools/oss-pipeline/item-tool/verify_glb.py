#!/usr/bin/env python3
"""GLB验证:魔数glTF/版本/JSON块/网格/材质/贴图/UV/三角面(索引计数)。"""
import json, os, struct, glob
OUT = os.path.expanduser("~/workspace/your_files/item-tool/glb")
for path in sorted(glob.glob(os.path.join(OUT, "*.glb"))):
    data = open(path, "rb").read()
    magic, ver, length = struct.unpack("<III", data[:12])
    clen, ctype = struct.unpack("<II", data[12:20])
    gltf = json.loads(data[20:20 + clen])
    tris = 0; has_uv = False
    for mesh in gltf.get("meshes", []):
        for prim in mesh["primitives"]:
            if "TEXCOORD_0" in prim.get("attributes", {}): has_uv = True
            if "indices" in prim:
                tris += gltf["accessors"][prim["indices"]]["count"] // 3
    print(f"{os.path.basename(path):24s} magic={data[:4]} ver={ver} bytes={len(data)} "
          f"meshes={len(gltf.get('meshes',[]))} mats={len(gltf.get('materials',[]))} "
          f"images={len(gltf.get('images',[]))} uv={has_uv} tris_idx={tris} "
          f"len_ok={length==len(data)}")
