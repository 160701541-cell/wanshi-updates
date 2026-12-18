#!/usr/bin/env python3
"""渲染前后对比图：按 glTF 色彩数学模拟显示色（光照=1，无色调映射近似）。
v1: 顶点 sRGB 数值当 linear；v2: 提饱和后转 linear。纹理 PNG 按 sRGB 解码相乘。"""
import colorsys, json, pathlib
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = pathlib.Path('/home/hatch/workspace/your_files/pbr-texture')
OUT.mkdir(parents=True, exist_ok=True)
params = json.loads((ROOT/'materials-params.json').read_text())
tiles = {t['name']: t for t in params['tiles']}
GSB = params['global']['globalSatBoost']

def font(sz):
    for p in ['/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc',
              '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf']:
        try: return ImageFont.truetype(p, sz)
        except Exception: pass
    return ImageFont.load_default()

def s2l(c): return c/12.92 if c <= 0.04045 else ((c+0.055)/1.055)**2.4
def l2s(c): return c*12.92 if c <= 0.0031308 else 1.055*c**(1/2.4)-0.055

atlas_v1 = Image.open('/home/hatch/workspace/wanshi-pbr-texture/atlas-albedo.png').convert('RGB')
def tile_crop(atlas, tile_id, px):
    col, row = tile_id % 4, tile_id // 4
    return atlas.crop((col*px, row*px, col*px+px, row*px+px))

def swatch(atlas, tile_id, px, hexv, mode, size=220):
    """mode: v1=错误色彩, v2=加深管线; 返回 size x size 显示图(纹理2x2平铺)"""
    crop = tile_crop(atlas, tile_id, px).resize((size//2, size//2), Image.BILINEAR)
    srgb = [((hexv>>16)&255)/255, ((hexv>>8)&255)/255, (hexv&255)/255]
    name = [t['name'] for t in params['tiles'] if t['id']==tile_id][0]
    if mode == 'v1':
        vlin = srgb[:]  # bug: sRGB 数值当 linear
    else:
        boost = GSB * tiles[name]['satBoost']
        luma = 0.2126*srgb[0]+0.7152*srgb[1]+0.0722*srgb[2]
        vlin = [s2l(min(1, max(0, luma+(c-luma)*boost))) for c in srgb]
    pxs = []
    for (r, g, b) in crop.getdata():
        alb = [s2l(r/255), s2l(g/255), s2l(b/255)]
        pxs.append(tuple(int(min(1, l2s(vlin[i]*alb[i]))*255) for i in range(3)))
    img = Image.new('RGB', (size//2, size//2)); img.putdata(pxs)
    big = Image.new('RGB', (size, size))
    for dy in (0, size//2):
        for dx in (0, size//2): big.paste(img, (dx, dy))
    return big

def sat_of(hexv):
    r, g, b = [((hexv>>s)&255)/255 for s in (16, 8, 0)]
    return colorsys.rgb_to_hsv(r, g, b)[1]

MATS = [('白灰泥 PLASTER', 0xF0E6D2, 0), ('青砖 BRICK', 0x6B7280, 1),
        ('黛瓦 TILE', 0x3E4A56, 2), ('茅草 THATCH', 0xB09A68, 3),
        ('梁柱木 WOOD', 0x8A6844, 4), ('青石板 STONE', 0x9A968C, 5),
        ('草地 GRASS', 0x6FA843, 7), ('树冠 LEAF', 0x4E9A3E, 8),
        ('朱漆 VERMILION', 0xB03A2E, 10), ('河水 RIVER', 0x4E96A8, 11)]
atlas_v2 = Image.open(ROOT/'out/atlas-v2-albedo.png').convert('RGB')

# 图1 v1 vs v2
S, LBL, HDR = 220, 230, 64
img = Image.new('RGB', (LBL + S*3 + 40, HDR + S*len(MATS)), (24, 24, 28))
d = ImageDraw.Draw(img)
for i, t in enumerate(['设计色(色板)', 'v1 显示(发淡)', 'v2 显示(加深管线)']):
    d.text((LBL + i*S + 30, 18), t, fill=(255, 255, 255), font=font(26))
for r, (label, hexv, tid) in enumerate(MATS):
    y = HDR + r*S
    d.text((12, y+70), label, fill=(255, 255, 255), font=font(26))
    d.text((12, y+110), f"设计饱和 {sat_of(hexv):.2f}", fill=(180, 180, 190), font=font(24))
    img.paste(Image.new('RGB', (S, S), tuple((hexv>>s)&255 for s in (16, 8, 0))), (LBL, y))
    img.paste(swatch(atlas_v1, tid, 64, hexv, 'v1', S), (LBL+S, y))
    img.paste(swatch(atlas_v2, tid, 128, hexv, 'v2', S), (LBL+S*2, y))
img.save(OUT/'pbr-v1-vs-v2-color.png')
print('saved pbr-v1-vs-v2-color.png', img.size)

# 图2 磨损新旧: 6 材料 x 5 档
profiles = params['wearProfiles']
wear_atlases = [Image.open(ROOT/f"out/atlas-wear-{p['name']}.png").convert('RGB')
                for p in profiles]
WMATS = MATS[:6]
img2 = Image.new('RGB', (LBL + S*len(profiles) + 40, HDR + S*len(WMATS)), (24, 24, 28))
d = ImageDraw.Draw(img2)
for i, p in enumerate(profiles):
    d.text((LBL + i*S + 16, 8), p['cn'], fill=(255, 255, 255), font=font(28))
    d.text((LBL + i*S + 16, 40), f"wear={p['wear']}", fill=(180, 180, 190), font=font(22))
for r, (label, hexv, tid) in enumerate(WMATS):
    y = HDR + r*S
    d.text((12, y+90), label, fill=(255, 255, 255), font=font(26))
    for i, atlas in enumerate(wear_atlases):
        img2.paste(swatch(atlas, tid, 128, hexv, 'v2', S), (LBL+i*S, y))
img2.save(OUT/'pbr-wear-new-vs-old.png')
print('saved pbr-wear-new-vs-old.png', img2.size)

# 图3 图集 v1 vs v2 + CC0 小样
cc0r = Image.open(ROOT/'cc0-sample/grey_roof_tiles_02_diff_1k.jpg').convert('RGB').resize((440, 440))
cc0w = Image.open(ROOT/'cc0-sample/wood_planks_diff_1k.jpg').convert('RGB').resize((440, 440))
img3 = Image.new('RGB', (440*4+50, HDR+440), (24, 24, 28))
d = ImageDraw.Draw(img3)
for i, t in enumerate(['v1 图集 256', 'v2 图集 512(维护档)', 'CC0 黛瓦小样', 'CC0 木板小样']):
    d.text((10+i*450, 16), t, fill=(255, 255, 255), font=font(28))
img3.paste(atlas_v1.resize((440, 440), Image.NEAREST), (10, HDR))
img3.paste(atlas_v2.resize((440, 440), Image.BILINEAR), (460, HDR))
img3.paste(cc0r, (910, HDR)); img3.paste(cc0w, (1360, HDR))
img3.save(OUT/'pbr-atlas-v1-v2-cc0.png')
print('saved pbr-atlas-v1-v2-cc0.png', img3.size)
