# -*- coding: utf-8 -*-
"""拼样本大图 + 验证GLB(魔数/大小/三角面/材质贴图UV)。
跑法: python3 compose_samples.py   (在 blender_char_tool.py 全量跑完后)
输出: ~/workspace/your_files/char-tool/char-3d-samples.png + out/render3d/glb_verify.json
"""
import json, os, struct
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.abspath(__file__))
RENDER = os.path.join(ROOT, "out", "render3d")
GLB_DIR = os.path.expanduser("~/workspace/your_files/char-tool/glb")
OUT = os.path.expanduser("~/workspace/your_files/char-tool/char-3d-samples.png")
FONT = "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"

def font(sz):
    return ImageFont.truetype(FONT, sz)

def verify_glb(path):
    with open(path, "rb") as f:
        data = f.read()
    magic, version, length = struct.unpack("<III", data[:12])
    assert magic == 0x46546C67, f"{path} 魔数不对 {magic:#x}"   # 'glTF'
    clen, ctype = struct.unpack("<II", data[12:20])
    assert ctype == 0x4E4F534A  # JSON
    gltf = json.loads(data[20:20 + clen])
    tris = 0
    for mesh in gltf.get("meshes", []):
        for prim in mesh["primitives"]:
            idx = prim.get("indices")
            if idx is not None:
                tris += gltf["accessors"][idx]["count"] // 3
            else:
                tris += gltf["accessors"][prim["attributes"]["POSITION"]]["count"] // 3
    mats = gltf.get("materials", [])
    pbr_tex = sum(1 for m in mats
                  if "baseColorTexture" in m.get("pbrMetallicRoughness", {}))
    pbr_factor = sum(1 for m in mats
                     if "baseColorFactor" in m.get("pbrMetallicRoughness", {}))
    rough = sum(1 for m in mats
                if "roughnessFactor" in m.get("pbrMetallicRoughness", {}))
    uv_prims = sum(1 for mesh in gltf.get("meshes", []) for prim in mesh["primitives"]
                   if "TEXCOORD_0" in prim["attributes"])
    prims = sum(len(m["primitives"]) for m in gltf.get("meshes", []))
    return {
        "file": os.path.basename(path), "bytes": len(data), "version": version,
        "declared_length_ok": length == len(data), "tris": tris,
        "meshes": len(gltf.get("meshes", [])), "nodes": len(gltf.get("nodes", [])),
        "materials": len(mats), "materials_with_baseColorTexture": pbr_tex,
        "materials_with_baseColorFactor": pbr_factor,
        "materials_with_roughnessFactor": rough,
        "images_embedded": len(gltf.get("images", [])),
        "primitives": prims, "primitives_with_UV": uv_prims,
        "skins": len(gltf.get("skins", [])), "animations": len(gltf.get("animations", [])),
    }

def label_bar(draw, x, y, w, text, h=54, bg=(38, 34, 28), fg=(245, 238, 220), sz=30):
    draw.rectangle([x, y, x + w, y + h], fill=bg)
    tw = draw.textlength(text, font=font(sz))
    draw.text((x + (w - tw) / 2, y + (h - sz) / 2 - 2), text, font=font(sz), fill=fg)

def main():
    with open(os.path.join(ROOT, "characters.json"), encoding="utf-8") as f:
        chars = json.load(f)["characters"]
    with open(os.path.join(RENDER, "stats3d.json"), encoding="utf-8") as f:
        stats = {c["name"]: c for c in json.load(f)["characters"]}

    verify = [verify_glb(os.path.join(GLB_DIR, c["name"] + ".glb")) for c in chars]
    with open(os.path.join(RENDER, "glb_verify.json"), "w", encoding="utf-8") as f:
        json.dump(verify, f, ensure_ascii=False, indent=1)
    for v in verify:
        print(f"[GLB验证] {v['file']} {v['bytes']/1024:.0f}KB tris={v['tris']} "
              f"材质{v['materials']}(贴图{v['materials_with_baseColorTexture']}/"
              f"因子{v['materials_with_baseColorFactor']}/rough{v['materials_with_roughnessFactor']}) "
              f"内嵌图{v['images_embedded']} UV面{v['primitives_with_UV']}/{v['primitives']}")

    row = Image.open(os.path.join(RENDER, "row_front.png")).convert("RGB")
    hero = {v: Image.open(os.path.join(RENDER, f"hero_{v}.png")).convert("RGB")
            for v in ("front", "side", "back", "top")}
    close = Image.open(os.path.join(RENDER, "closeup.png")).convert("RGB")

    W = row.width                       # 2560
    title_h, row_label_h = 96, 64
    # 第二排: 四角度 + 特写, 等高缩放拼满宽度
    panels = [("绣娘·正面", hero["front"]), ("绣娘·侧面", hero["side"]),
              ("绣娘·背面", hero["back"]), ("绣娘·俯视", hero["top"]),
              ("富户夫人·脸部衣服特写", close)]
    panel_h = 880
    scaled = []
    for text, im in panels:
        w = int(im.width * panel_h / im.height)
        scaled.append((text, im.resize((w, panel_h), Image.LANCZOS)))
    total_pw = sum(im.width for _, im in scaled)
    if total_pw != W:  # 按比例缩放到整宽
        k = W / total_pw
        panel_h = int(panel_h * k)
        scaled = [(t, im.resize((int(im.width * k), panel_h), Image.LANCZOS))
                  for t, im in scaled]
    panel_label_h = 56
    foot_h = 120
    H = title_h + row.height + row_label_h + panel_h + panel_label_h + foot_h
    canvas = Image.new("RGB", (W, H), (38, 34, 28))
    d = ImageDraw.Draw(canvas)
    d.text((36, 22), "万世人物生产工具 · 真3D样本（Blender 参数化生成 + Cycles 渲染）",
           font=font(46), fill=(250, 243, 224))
    y = title_h
    canvas.paste(row, (0, y)); y += row.height
    # 8人逐个标注(按站位等分)
    names = [c["name"] for c in chars]
    seg = W / len(names)
    for i, c in enumerate(chars):
        st = stats.get(c["name"], {})
        text = f"{c['name']} · {c['job']} · wear {st.get('wear', '?')}"
        label_bar(d, int(i * seg), y, int(seg), text, h=row_label_h, sz=29)
    y += row_label_h
    x = 0
    for text, im in scaled:
        canvas.paste(im, (x, y))
        label_bar(d, x, y + panel_h, im.width, text, h=panel_label_h, sz=28)
        x += im.width
    y += panel_h + panel_label_h
    d.text((36, y + 14),
           "每人一个真GLB（glTF PBR：baseColor纹样贴图+roughness，UV齐全）→ your_files/char-tool/glb/",
           font=font(32), fill=(235, 228, 205))
    d.text((36, y + 62),
           "未完成：骨骼蒙皮/动作未做（静态网格，进游戏前需绑骨+权重+LOD）",
           font=font(32), fill=(235, 200, 160))
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    canvas.save(OUT)
    print(f"[SAMPLES] {OUT} {canvas.width}x{canvas.height} {os.path.getsize(OUT)//1024}KB")

if __name__ == "__main__":
    main()
