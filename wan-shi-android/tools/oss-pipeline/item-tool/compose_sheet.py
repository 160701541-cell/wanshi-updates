#!/usr/bin/env python3
"""拼样本大图:15件网格(名称/尺寸/wear/来源标注)+3件多角度。"""
import json, os
from PIL import Image, ImageDraw, ImageFont

OUT = os.path.expanduser("~/workspace/your_files/item-tool")
FONT = "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"
def f(sz): return ImageFont.truetype(FONT, sz)

man = json.load(open(os.path.join(OUT, "item3d_manifest.json")))
items = man["items"]
TW, TH, LH = 520, 400, 74
sheet = Image.new("RGB", (TW * 5, (TH + LH) * 3 + 70 + (TH + LH) * 3), (245, 242, 236))
d = ImageDraw.Draw(sheet)
d.rectangle([0, 0, TW * 5, 70], fill=(52, 42, 32))
d.text((24, 35), f"《万世》物品真3D样本  seed={man['seed']} age={man['age']} wealth={man['wealth']}  "
                 "Blender Cycles渲染 · GLB真模型(非2D预览)", font=f(30), fill=(250, 240, 220), anchor="lm")
for i, it in enumerate(items):
    x, y = (i % 5) * TW, 70 + (i // 5) * (TH + LH)
    im = Image.open(os.path.join(OUT, "renders", it["id"] + ".png")).convert("RGB")
    sheet.paste(im.resize((TW, TH)), (x, y))
    d.rectangle([x, y + TH, x + TW, y + TH + LH], fill=(255, 252, 246))
    d.text((x + 12, y + TH + 8), f"{it['name']}  {it['bbox_m'][0]}×{it['bbox_m'][1]}×{it['bbox_m'][2]}m  "
           f"wear={it['wear']}  {it['tris']} tris", font=f(23), fill=(40, 32, 24))
    d.text((x + 12, y + TH + 40), f"来源:{it['source']}", font=f(20), fill=(140, 70, 30))
# 多角度区
y0 = 70 + (TH + LH) * 3
d.rectangle([0, y0, TW * 5, y0 + 0], fill=(52, 42, 32))
views = [("front", "正面"), ("side", "侧面"), ("top", "俯视"), ("close", "近看")]
extra = [it for it in items if it["id"] in ("medicine_cabinet", "steamer_buns", "building_wall")]
# 复用主图作3/4角,共5格/行: 3/4+正+侧+俯+近
for r, it in enumerate(extra):
    y = y0 + r * (TH + LH)
    cells = [(it["id"] + ".png", "3/4角")] + [(f"{it['id']}_{v}.png", n) for v, n in views]
    for c, (fn, vn) in enumerate(cells):
        x = c * TW
        im = Image.open(os.path.join(OUT, "renders", fn)).convert("RGB")
        sheet.paste(im.resize((TW, TH)), (x, y))
        d.rectangle([x, y + TH, x + TW, y + TH + LH], fill=(240, 234, 222))
        d.text((x + 12, y + TH + 10), f"{it['name']} · {vn}", font=f(24), fill=(40, 32, 24))
        d.text((x + 12, y + TH + 42), f"wear={it['wear']}  来源:{it['source']}", font=f(19), fill=(140, 70, 30))
sheet.save(os.path.join(OUT, "item-3d-samples.png"))
print("SHEET", sheet.size)
