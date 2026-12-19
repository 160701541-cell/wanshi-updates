#!/usr/bin/env python3
"""Asset integrity gate. Exit 1 if any REQUIRED asset missing/invalid.
Optional missing = warning (fallback exists in code), never counted as present.
External = declared, not required in APK, must have url+sha256.
Checks: manifest<->APK/dir entries, bytes+sha256 prefix, GLB structure
(magic/version/length/JSON chunk, buffer/image/texture/material refs,
external uri existence), scene refs, load-parse success rate.
Usage: asset_gate.py --manifest M.json (--apk A.apk | --assets-dir DIR) [--scene-refs S.json] [--strict-optional]
"""
import argparse, hashlib, json, os, struct, sys, zipfile

def load_entries(manifest):
    m = json.load(open(manifest))
    out = []
    for e in m.get("entries", []):
        e = dict(e)
        e.setdefault("requirement", "optional")  # legacy 54: procedural fallback exists
        out.append(e)
    for e in m.get("requiredAssets", []):
        e = dict(e); e["requirement"] = "required"; out.append(e)
    return m, out

class Source:
    def __init__(self, apk=None, assets_dir=None):
        self.apk, self.dir = apk, assets_dir
        self.names = set()
        if apk:
            self.z = zipfile.ZipFile(apk)
            self.names = {n[len("assets/"):] for n in self.z.namelist() if n.startswith("assets/")}
        else:
            for root, _, files in os.walk(assets_dir):
                for f in files:
                    self.names.add(os.path.relpath(os.path.join(root, f), assets_dir))
    def read(self, path):
        if self.apk:
            return self.z.read("assets/" + path)
        return open(os.path.join(self.dir, path), "rb").read()
    def exists(self, path):
        return path in self.names

def check_glb(data, src, base_dir):
    errs = []
    if len(data) < 20 or data[:4] != b"glTF":
        return ["bad magic"], {}
    ver, length = struct.unpack_from("<II", data, 4)
    if ver != 2: errs.append(f"version={ver}")
    if length != len(data): errs.append(f"length field {length} != file {len(data)}")
    clen, ctype = struct.unpack_from("<II", data, 12)
    if ctype != 0x4E4F534A: errs.append("first chunk not JSON")
    try:
        g = json.loads(data[20:20+clen])
    except Exception as ex:
        return errs + [f"JSON parse: {ex}"], {}
    for i, b in enumerate(g.get("buffers", [])):
        uri = b.get("uri")
        if uri and not uri.startswith("data:") and not src.exists(os.path.join(base_dir, uri)):
            errs.append(f"buffer[{i}] external uri missing: {uri}")
    for i, im in enumerate(g.get("images", [])):
        uri = im.get("uri")
        if uri and not uri.startswith("data:") and not src.exists(os.path.join(base_dir, uri)):
            errs.append(f"image[{i}] external uri missing: {uri}")
    ntex, nimg, nmat = len(g.get("textures", [])), len(g.get("images", [])), len(g.get("materials", []))
    for i, t in enumerate(g.get("textures", [])):
        if t.get("source", 0) >= nimg: errs.append(f"texture[{i}] source out of range")
    for i, m in enumerate(g.get("materials", [])):
        pbr = m.get("pbrMetallicRoughness", {})
        for k in ("baseColorTexture", "metallicRoughnessTexture"):
            if k in pbr and pbr[k].get("index", 0) >= ntex:
                errs.append(f"material[{i}].{k} index out of range")
        if "normalTexture" in m and m["normalTexture"].get("index", 0) >= ntex:
            errs.append(f"material[{i}].normalTexture index out of range")
    tris = 0
    for mesh in g.get("meshes", []):
        for p in mesh.get("primitives", []):
            acc = g["accessors"][p["indices"]] if "indices" in p else g["accessors"][p["attributes"]["POSITION"]]
            tris += acc["count"] // 3
    if tris == 0: errs.append("zero triangles (empty/placeholder)")
    info = {"triangles": tris, "materials": nmat, "textures": ntex, "images": nimg,
            "meshes": len(g.get("meshes", [])), "skins": len(g.get("skins", [])),
            "animations": len(g.get("animations", []))}
    return errs, info

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--manifest", required=True)
    ap.add_argument("--apk"); ap.add_argument("--assets-dir")
    ap.add_argument("--scene-refs"); ap.add_argument("--strict-optional", action="store_true")
    a = ap.parse_args()
    assert bool(a.apk) ^ bool(a.assets_dir), "exactly one of --apk/--assets-dir"
    _, entries = load_entries(a.manifest)
    src = Source(a.apk, a.assets_dir)
    fails, warns, ok, glb_ok, glb_total = [], [], 0, 0, 0
    for e in entries:
        path, req = e["path"], e["requirement"]
        if req == "external":
            if not e.get("url") or not e.get("sha256"):
                fails.append(f"EXTERNAL {path}: missing url/sha256 declaration")
            else:
                print(f"EXTERNAL {path} (not in APK by design)")
            continue
        if not src.exists(path):
            msg = f"MISSING {req} {path}"
            (fails if req == "required" or a.strict_optional else warns).append(msg)
            print(msg); continue
        data = src.read(path)
        if e.get("bytes") and len(data) != e["bytes"]:
            fails.append(f"SIZE {path}: {len(data)} != manifest {e['bytes']}"); continue
        if e.get("sha256") and not hashlib.sha256(data).hexdigest().startswith(e["sha256"]):
            fails.append(f"SHA {path} mismatch"); continue
        if path.endswith((".glb", ".gltf")):
            glb_total += 1
            errs, info = check_glb(data, src, os.path.dirname(path))
            if errs:
                fails.append(f"GLB {path}: {'; '.join(errs)}"); print(f"GLB FAIL {path} {errs}"); continue
            glb_ok += 1
            print(f"GLB OK {path} {len(data)}B {info}")
        else:
            print(f"OK {path} {len(data)}B")
        ok += 1
    if a.scene_refs:
        for ref in json.load(open(a.scene_refs)).get("refs", []):
            if not src.exists(ref):
                fails.append(f"SCENE-REF missing {ref}"); print(f"SCENE-REF MISSING {ref}")
            else:
                print(f"SCENE-REF OK {ref}")
    rate = f"{glb_ok}/{glb_total}" if glb_total else "n/a"
    print(f"SUMMARY present_ok={ok} required_fails={len(fails)} optional_missing={len(warns)} glb_parse={rate}")
    for w in warns: print("WARN", w)
    for f in fails: print("FAIL", f)
    print("GATE", "FAIL" if fails else "PASS")
    return 1 if fails else 0

if __name__ == "__main__":
    sys.exit(main())
