#!/usr/bin/env python3
"""程序化PBR贴图生成(PIL):木纹/竹/青砖/灰泥/瓦/石/布/纸签(汉字)/陶釉/铁锈。
输出 ~/workspace/wanshi-item-tool/textures/*.png,供Blender材质+GLB嵌入。种子确定性。"""
import random, math, os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

OUT = os.path.expanduser("~/workspace/wanshi-item-tool/textures")
os.makedirs(OUT, exist_ok=True)
FONT = "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"
def font(sz): return ImageFont.truetype(FONT, sz)
def save(img, name): img.save(os.path.join(OUT, name + ".png")); print(name, img.size)

def noise_base(w, h, base, var, seed, blur=1.2):
    r = random.Random(seed)
    img = Image.new("RGB", (w, h), base); px = img.load()
    for y in range(h):
        for x in range(w):
            n = r.randint(-var, var)
            px[x, y] = tuple(max(0, min(255, c + n)) for c in base)
    return img.filter(ImageFilter.GaussianBlur(blur)) if blur else img

def wood(name, base, dark, light, seed, planks=0):
    W = H = 512; r = random.Random(seed)
    img = noise_base(W, H, base, 10, seed); d = ImageDraw.Draw(img, "RGBA")
    for i in range(90):  # 木纹长条
        y = r.uniform(0, H); amp = r.uniform(1, 5); per = r.uniform(120, 300)
        col = dark if r.random() < 0.65 else light
        pts = [(x, y + amp * math.sin(x / per * 6.28 + i)) for x in range(0, W, 16)]
        d.line(pts, fill=col + (r.randint(50, 130),), width=r.randint(1, 3))
    for i in range(5):  # 木结
        cx, cy = r.uniform(0, W), r.uniform(0, H)
        for rad in range(14, 2, -3):
            d.ellipse([cx - rad, cy - rad * .6, cx + rad, cy + rad * .6], outline=dark + (120,), width=2)
    if planks:
        for i in range(1, planks):
            y = H * i // planks; d.line([(0, y), (W, y)], fill=(40, 26, 14, 200), width=3)
            d.line([(0, y + 3), (W, y + 3)], fill=light + (90,), width=2)
    save(img, name)

def cloth(name, base, seed, pattern=None):
    W = H = 256; r = random.Random(seed)
    img = noise_base(W, H, base, 7, seed, 0.6); d = ImageDraw.Draw(img, "RGBA")
    for x in range(0, W, 3): d.line([(x, 0), (x, H)], fill=(0, 0, 0, 28), width=1)
    for y in range(0, H, 3): d.line([(0, y), (W, y)], fill=(255, 255, 255, 22), width=1)
    if pattern == "dots":
        for _ in range(90):
            x, y = r.uniform(0, W), r.uniform(0, H); rad = r.uniform(3, 7)
            d.ellipse([x - rad, y - rad, x + rad, y + rad], fill=(240, 244, 250, 200))
    if pattern == "stripe":
        for x in range(0, W, 42): d.rectangle([x, 0, x + 10, H], fill=(255, 240, 200, 160))
    save(img, name)

def pottery(name, base, seed, bands=None, speckle=0):
    W = H = 256; r = random.Random(seed)
    img = noise_base(W, H, base, 6, seed); d = ImageDraw.Draw(img, "RGBA")
    if bands:
        for (y0, y1, col) in bands: d.rectangle([0, y0 * H, W, y1 * H], fill=col + (235,))
    for _ in range(speckle):
        x, y = r.uniform(0, W), r.uniform(0, H)
        d.ellipse([x - 2, y - 2, x + 2, y + 2], fill=(60, 45, 30, 140))
    save(img, name)

# 木
wood("wood_dark", (122, 79, 43), (82, 50, 24), (168, 118, 70), 11)
wood("wood_mid", (156, 106, 58), (110, 70, 34), (200, 150, 92), 12)
wood("wood_light", (196, 152, 96), (150, 108, 60), (232, 196, 140), 13)
wood("wood_plank", (150, 102, 56), (104, 66, 32), (196, 146, 88), 14, planks=4)
wood("wood_old", (128, 104, 76), (92, 72, 48), (170, 146, 108), 15, planks=3)
# 竹:竖篾条+节
img = noise_base(256, 256, (206, 172, 104), 8, 21); d = ImageDraw.Draw(img, "RGBA"); r = random.Random(21)
for x in range(0, 256, 18):
    d.line([(x, 0), (x, 256)], fill=(140, 108, 52, 170), width=3)
    d.line([(x + 3, 0), (x + 3, 256)], fill=(240, 214, 150, 120), width=2)
for y in (60, 170): d.rectangle([0, y, 256, y + 7], fill=(150, 116, 58, 190))
save(img, "bamboo")
# 青砖
img = noise_base(512, 512, (96, 104, 112), 9, 31); d = ImageDraw.Draw(img, "RGBA"); r = random.Random(31)
bh, bw = 42, 128
for row in range(512 // bh + 1):
    off = (row % 2) * bw // 2
    for col in range(-1, 5):
        x, y = col * bw + off, row * bh
        tint = r.randint(-14, 14)
        d.rectangle([x + 3, y + 3, x + bw - 3, y + bh - 3],
                    fill=(96 + tint, 106 + tint, 116 + tint, 255), outline=(150, 146, 134, 255), width=4)
save(img, "brick_blue")
# 白灰泥
img = noise_base(512, 512, (238, 228, 204), 7, 41); d = ImageDraw.Draw(img, "RGBA"); r = random.Random(41)
for _ in range(26):
    x, y, rad = r.uniform(0, 512), r.uniform(0, 512), r.uniform(20, 90)
    d.ellipse([x - rad, y - rad, x + rad, y + rad], fill=(214, 198, 168, 46))
for _ in range(8):  # 雨痕
    x = r.uniform(0, 512); d.line([(x, 0), (x + r.uniform(-8, 8), r.uniform(120, 340))], fill=(170, 156, 128, 70), width=r.randint(3, 8))
save(img, "plaster")
# 瓦
img = noise_base(256, 256, (88, 92, 100), 8, 51); d = ImageDraw.Draw(img, "RGBA")
for x in range(0, 256, 32):
    d.rectangle([x, 0, x + 30, 256], fill=(96, 100, 108, 255))
    d.line([(x + 15, 0), (x + 15, 256)], fill=(140, 146, 154, 160), width=6)
    d.line([(x, 0), (x, 256)], fill=(52, 56, 62, 255), width=4)
for y in range(0, 256, 64): d.line([(0, y), (256, y)], fill=(60, 64, 70, 190), width=5)
save(img, "tile")
# 石
img = noise_base(512, 512, (150, 148, 142), 13, 61); d = ImageDraw.Draw(img, "RGBA"); r = random.Random(61)
for _ in range(40):
    x, y, rad = r.uniform(0, 512), r.uniform(0, 512), r.uniform(14, 70)
    d.ellipse([x - rad, y - rad * .7, x + rad, y + rad * .7], fill=(120, 118, 110, 60))
for _ in range(14):
    x, y = r.uniform(0, 512), r.uniform(0, 512)
    pts = [(x + i * r.uniform(6, 20), y + r.uniform(-14, 14)) for i in range(6)]
    d.line(pts, fill=(96, 94, 88, 150), width=2)
save(img, "stone")
# 布
cloth("cloth_red", (178, 44, 38), 71)
cloth("cloth_blue", (44, 78, 150), 72, "dots")
cloth("cloth_green", (52, 122, 84), 73)
cloth("cloth_purple", (110, 62, 138), 74)
cloth("cloth_cream", (238, 226, 196), 75, "stripe")
cloth("cloth_teal", (36, 128, 130), 76)
cloth("cloth_pink", (226, 140, 150), 77)
cloth("cloth_brown", (128, 88, 56), 78)
# 陶
pottery("pottery_bluewhite", (244, 246, 248), 81, bands=[(0.08, 0.16, (36, 76, 160)), (0.8, 0.88, (36, 76, 160))])
d = ImageDraw.Draw(Image.open(os.path.join(OUT, "pottery_bluewhite.png")), "RGBA")
img = Image.open(os.path.join(OUT, "pottery_bluewhite.png")); d = ImageDraw.Draw(img, "RGBA"); r = random.Random(82)
for _ in range(26):
    x, y = r.uniform(0, 256), r.uniform(60, 196)
    for a in range(5):
        px, py = x + 9 * math.cos(a * 1.256), y + 9 * math.sin(a * 1.256)
        d.ellipse([px - 6, py - 6, px + 6, py + 6], fill=(50, 96, 180, 190))
    d.ellipse([x - 4, y - 4, x + 4, y + 4], fill=(240, 200, 80, 255))
save(img, "pottery_bluewhite")
pottery("pottery_celadon", (148, 186, 160), 83, bands=[(0.1, 0.15, (104, 150, 124))])
pottery("pottery_brown", (128, 82, 52), 84, speckle=260)
pottery("pottery_black", (62, 58, 56), 85, speckle=160)
pottery("pottery_redclay", (172, 96, 62), 86, speckle=200)
# 铁/锈
img = noise_base(256, 256, (86, 88, 94), 8, 91); d = ImageDraw.Draw(img, "RGBA"); r = random.Random(91)
for _ in range(60):
    x, y = r.uniform(0, 256), r.uniform(0, 256)
    d.line([(x, y), (x + r.uniform(20, 80), y + r.uniform(-4, 4))], fill=(150, 154, 160, 90), width=1)
save(img, "iron_dark")
img = noise_base(256, 256, (96, 84, 78), 9, 92); d = ImageDraw.Draw(img, "RGBA"); r = random.Random(92)
for _ in range(150):
    x, y, rad = r.uniform(0, 256), r.uniform(0, 256), r.uniform(4, 26)
    col = r.choice([(186, 96, 40), (150, 70, 32), (204, 124, 58), (110, 58, 34)])
    d.ellipse([x - rad, y - rad * .7, x + rad, y + rad * .7], fill=col + (r.randint(90, 200),))
save(img, "iron_rust")
# 纸签类(汉字)
def paper_text(name, bg, fg, text, w=256, h=256, vertical=False, border=None):
    img = noise_base(w, h, bg, 6, hash(name) % 999); d = ImageDraw.Draw(img, "RGBA")
    if border: d.rectangle([8, 8, w - 9, h - 9], outline=border, width=6)
    if vertical:
        sz = min(w - 30, (h - 30) // max(1, len(text)))
        f = font(sz); total = sz * len(text); y = (h - total) // 2
        for ch in text:
            d.text((w // 2, y + sz // 2), ch, font=f, fill=fg, anchor="mm"); y += sz
    else:
        sz = min(w - 40, h - 40) // max(1, len(text)) if len(text) > 1 else min(w, h) - 60
        if len(text) == 1: sz = min(w, h) - 56
        f = font(int(sz))
        d.text((w // 2, h // 2), text, font=f, fill=fg, anchor="mm")
    save(img, name)

paper_text("paper_jiu", (196, 40, 34), (20, 16, 14), "酒", border=(240, 210, 150))
paper_text("paper_fu", (200, 42, 36), (250, 214, 110), "福", border=(250, 214, 110))
paper_text("lantern_red", (214, 52, 40), (252, 220, 130), "福")
paper_text("seal_strip", (238, 228, 198), (30, 26, 22), "封条", w=128, h=384, vertical=True, border=(196, 40, 34))
paper_text("price_tag", (240, 232, 204), (40, 32, 24), "价", w=128, h=192, vertical=False, border=(150, 60, 40))
for i, nm in enumerate(["当归", "黄芪", "甘草", "枸杞", "茯苓", "白术", "陈皮"]):
    paper_text(f"label_med{i}", (242, 234, 208), (36, 30, 24), nm, w=128, h=192, vertical=True, border=(140, 90, 50))
# 账本页
img = noise_base(256, 256, (244, 238, 216), 5, 101); d = ImageDraw.Draw(img, "RGBA")
for x in range(24, 256, 26): d.line([(x, 16), (x, 240)], fill=(180, 90, 70, 170), width=2)
f = font(20); r = random.Random(101)
for x in range(28, 240, 26):
    for y in range(24, 230, 26):
        if r.random() < 0.8: d.text((x + 11, y), r.choice("银钱米布茶酒盐油"), font=f, fill=(40, 36, 30), anchor="mm")
save(img, "book_page")
# 炊饼/面粉/稻草/地面
img = noise_base(256, 256, (250, 242, 226), 5, 111); d = ImageDraw.Draw(img, "RGBA"); r = random.Random(111)
for _ in range(40):
    x, y, rad = r.uniform(0, 256), r.uniform(0, 256), r.uniform(8, 30)
    d.ellipse([x - rad, y - rad, x + rad, y + rad], fill=(238, 222, 192, 70))
save(img, "bun")
save(noise_base(256, 256, (248, 246, 240), 4, 112), "flour")
img = noise_base(256, 256, (198, 164, 92), 10, 113); d = ImageDraw.Draw(img, "RGBA"); r = random.Random(113)
for _ in range(260):
    x, y = r.uniform(0, 256), r.uniform(0, 256)
    d.line([(x, y), (x + r.uniform(-8, 8), y + r.uniform(24, 60))], fill=r.choice([(226, 196, 120, 200), (164, 128, 62, 200)]), width=2)
save(img, "straw")
img = noise_base(512, 512, (178, 160, 132), 10, 121); d = ImageDraw.Draw(img, "RGBA"); r = random.Random(121)
for _ in range(500):
    x, y = r.uniform(0, 512), r.uniform(0, 512)
    d.ellipse([x - 3, y - 2, x + 3, y + 2], fill=(150, 132, 104, 120))
save(img, "ground")
print("TEXTURES_DONE", len(os.listdir(OUT)))
