#!/usr/bin/env python3
"""Derive tinted/worn 512px PBR variants from Poly Haven CC0 1k sources.
Seeded wear overlay: stains, scratches, edge-lightening blotches on diffuse;
roughness pushed up in worn patches. Output textures/<mat>_{diff,rough,nor}.jpg"""
import os, random
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.expanduser("~/workspace/wanshi-oss-items")
SRC = os.path.join(ROOT, "textures/cc0_src")
OUT = os.path.join(ROOT, "textures")
S = 512

# mat -> (cc0 source id, tint rgb multiplier, brightness, rough_bias, wear_seed)
MATS = {
    "wood_dark":    ("brown_planks_03",    (0.92, 0.78, 0.62), 0.95, 0.05, 201),
    "wood_light":   ("old_wood_floor",     (1.05, 0.92, 0.74), 1.02, 0.02, 202),
    "wood_handle":  ("old_wood_floor",     (0.98, 0.84, 0.64), 0.92, 0.08, 203),
    "bamboo":       ("bamboo_wall",        (1.02, 0.94, 0.72), 1.00, 0.00, 204),
    "bamboo_dark":  ("bamboo_wall",        (0.72, 0.60, 0.42), 0.85, 0.06, 205),
    "iron_rust":    ("rusty_metal_02",     (0.78, 0.72, 0.68), 0.80, -0.10, 206),
    "iron_edge":    ("rusty_metal_02",     (1.15, 1.12, 1.08), 1.25, -0.35, 207),
    "ceramic_gray": ("clay_plaster",       (0.62, 0.58, 0.52), 0.85, 0.05, 208),
    "ceramic_brown":("clay_plaster",       (0.95, 0.62, 0.42), 0.95, 0.00, 209),
    "ceramic_blue": ("clay_plaster",       (0.45, 0.58, 0.85), 0.95, -0.25, 210),
    "paper_red":    ("decrepit_wallpaper", (1.35, 0.42, 0.34), 1.05, 0.10, 211),
    "paper_cream":  ("decrepit_wallpaper", (1.10, 0.98, 0.80), 1.12, 0.10, 212),
    "straw":        ("thatch_roof_angled", (1.08, 0.96, 0.68), 1.05, 0.08, 213),
    "rope":         ("bamboo_wall",        (0.80, 0.68, 0.50), 0.80, 0.15, 214),
    "cloth_red":    ("decrepit_wallpaper", (1.15, 0.38, 0.32), 0.85, 0.15, 215),
    "cork":         ("clay_plaster",       (1.05, 0.85, 0.60), 1.00, 0.15, 216),
}

def load(aid, kind):
    return Image.open(os.path.join(SRC, f"{aid}_{kind}_1k.jpg")).convert("RGB").resize((S, S), Image.LANCZOS)

for mat, (aid, tint, bright, rbias, seed) in MATS.items():
    rng = random.Random(seed)
    diff = np.asarray(load(aid, "Diffuse")).astype(np.float32)
    diff *= np.array(tint, np.float32) * bright
    # seeded wear: dark stains + pale rubbed patches + scratches
    overlay = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(overlay)
    for _ in range(26):  # stains (darken)
        x, y, r = rng.uniform(0, S), rng.uniform(0, S), rng.uniform(18, 90)
        d.ellipse([x-r, y-r*0.6, x+r, y+r*0.6], fill=rng.randint(18, 55))
    stain = np.asarray(overlay.filter(ImageFilter.GaussianBlur(14))).astype(np.float32) / 255.0
    diff *= (1.0 - stain[..., None] * 0.55)
    overlay2 = Image.new("L", (S, S), 0)
    d2 = ImageDraw.Draw(overlay2)
    for _ in range(20):  # rubbed pale patches
        x, y, r = rng.uniform(0, S), rng.uniform(0, S), rng.uniform(10, 55)
        d2.ellipse([x-r, y-r*0.5, x+r, y+r*0.5], fill=rng.randint(14, 42))
    for _ in range(46):  # scratches
        x, y = rng.uniform(0, S), rng.uniform(0, S)
        a, ln = rng.uniform(0, 6.28), rng.uniform(12, 90)
        d2.line([x, y, x+ln*np.cos(a), y+ln*np.sin(a)], fill=rng.randint(30, 80), width=1)
    pale = np.asarray(overlay2.filter(ImageFilter.GaussianBlur(3))).astype(np.float32) / 255.0
    diff += pale[..., None] * 90.0
    Image.fromarray(np.clip(diff, 0, 255).astype(np.uint8)).save(
        os.path.join(OUT, f"{mat}_diff.jpg"), quality=88)

    rough = np.asarray(load(aid, "Rough").convert("L")).astype(np.float32)
    rough = np.clip(rough + rbias * 255 + pale * 70 - stain * 30, 20, 250)
    Image.fromarray(rough.astype(np.uint8)).save(os.path.join(OUT, f"{mat}_rough.jpg"), quality=88)

    load(aid, "nor_gl").save(os.path.join(OUT, f"{mat}_nor.jpg"), quality=90)
    print(mat, "from", aid)
print("done", len(MATS), "materials")
