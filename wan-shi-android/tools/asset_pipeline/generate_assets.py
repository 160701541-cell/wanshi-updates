#!/usr/bin/env python3
"""《万世》批量资产生产管线：程序化生成真文件资产落盘 assets/。

纹理：512x512 可平铺 PNG（周期值噪声 FBM + 形制图案：砖缝/瓦垄/棂格/木纹/茅草/田垄…）
音频：22050Hz 单声道 16bit WAV（与豆包 T03 ProceduralAudio 同 cueId/时长，文件优先、合成兜底）
清单：assets/manifest.json 记录每文件类别/字节/sha256，游戏 AssetPack 读取校验。
用法：python3 generate_assets.py [assets目录]
"""
import hashlib, json, math, os, struct, sys, wave
import numpy as np
from PIL import Image, ImageDraw

S = 512
ROOT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(
    os.path.dirname(__file__), "..", "..", "app", "src", "main", "assets")

def pnoise(rng, cells):
    """周期值噪声（可平铺），返回 SxS float 0..1"""
    g = rng.random((cells, cells)).astype(np.float32)
    ys, xs = np.mgrid[0:S, 0:S].astype(np.float32)
    fx, fy = xs / S * cells, ys / S * cells
    x0, y0 = fx.astype(int) % cells, fy.astype(int) % cells
    x1, y1 = (x0 + 1) % cells, (y0 + 1) % cells
    tx, ty = fx - np.floor(fx), fy - np.floor(fy)
    tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
    return ((g[y0, x0] * (1 - tx) + g[y0, x1] * tx) * (1 - ty) +
            (g[y1, x0] * (1 - tx) + g[y1, x1] * tx) * ty)

def fbm(rng, octaves=(4, 8, 16, 32, 64)):
    out, amp, tot = np.zeros((S, S), np.float32), 1.0, 0.0
    for c in octaves:
        out += pnoise(rng, c) * amp; tot += amp; amp *= 0.55
    return out / tot

def shade(base, n, lo=0.82, hi=1.12):
    f = lo + (hi - lo) * n
    return np.clip(np.array(base, np.float32)[None, None, :] * f[:, :, None], 0, 255)

def save(img_arr, path):
    Image.fromarray(np.clip(img_arr, 0, 255).astype(np.uint8)).save(path, optimize=True)

def tex(name, base, pattern=None, seed=1, lo=0.82, hi=1.12):
    rng = np.random.default_rng(seed)
    arr = shade(base, fbm(rng), lo, hi)
    if pattern:
        arr = pattern(arr, rng)
    grain = (rng.random((S, S)).astype(np.float32) - 0.5) * 14
    save(arr + grain[:, :, None], os.path.join(ROOT, "textures", name + ".png"))
    return name

def courses(brick_h, brick_w, mortar, tone=0.55):
    def f(arr, rng):
        yy, xx = np.mgrid[0:S, 0:S]
        row = yy // brick_h
        off = (row % 2) * (brick_w // 2)
        seam = (yy % brick_h < 3) | ((xx + off) % brick_w < 3)
        vary = 0.9 + 0.2 * ((row * 7 + (xx + off) // brick_w * 13) % 5) / 4
        arr = arr * vary[:, :, None]
        arr[seam] = np.array(mortar, np.float32) * tone + arr[seam] * (1 - tone)
        return arr
    return f

def tile_rows(arr, rng):
    xx = np.arange(S)[None, :].repeat(S, 0)
    ridge = 0.72 + 0.38 * (0.5 + 0.5 * np.sin(xx / 32 * 2 * math.pi))
    yy = np.arange(S)[:, None].repeat(S, 1)
    lip = np.where(yy % 64 < 5, 0.62, 1.0)
    return arr * (ridge * lip)[:, :, None]

def planks(vertical=True, w=64):
    def f(arr, rng):
        yy, xx = np.mgrid[0:S, 0:S]
        u = xx if vertical else yy
        seam = u % w < 3
        grain = 0.92 + 0.14 * np.sin((u * 1.7 + fbm(rng, (8, 32)) * 26))
        arr = arr * grain[:, :, None]
        arr[seam] *= 0.55
        return arr
    return f

def lattice(arr, rng):
    yy, xx = np.mgrid[0:S, 0:S]
    bar = (xx % 64 < 9) | (yy % 64 < 9) | ((xx + yy) % 128 < 7)
    paper = shade((238, 230, 210), fbm(rng), 0.94, 1.03)
    arr = np.where(bar[:, :, None], arr, paper)
    return arr

def strands(arr, rng):
    yy, xx = np.mgrid[0:S, 0:S]
    flow = 0.8 + 0.35 * np.sin((xx + fbm(rng, (16, 64)) * 40) / 3.1)
    band = np.where(yy % 85 < 6, 0.7, 1.0)
    return arr * (flow * band)[:, :, None]

def furrows(arr, rng):
    yy = np.arange(S)[:, None].repeat(S, 1)
    ridge = 0.74 + 0.4 * (0.5 + 0.5 * np.sin(yy / 42 * 2 * math.pi))
    return arr * ridge[:, :, None]

def speckle(colors, count, size=3):
    def f(arr, rng):
        for c in colors:
            m = rng.random((S, S)) > 1 - count / (S * S)
            for dy in range(size):
                arr[np.roll(m, dy, 0)] = np.array(c, np.float32)
        return arr
    return f

def ripples(arr, rng):
    yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)
    w = 0.86 + 0.2 * np.sin((xx * 0.11 + fbm(rng, (8, 16)) * 22) + yy * 0.05)
    return arr * w[:, :, None]

def sky(name, top, bot, seed, clouds=0.0, stars=0):
    rng = np.random.default_rng(seed)
    t = np.linspace(0, 1, S, dtype=np.float32)[:, None, None]
    arr = np.array(top, np.float32)[None, None, :] * (1 - t) + np.array(bot, np.float32)[None, None, :] * t
    arr = np.repeat(arr, S, axis=1)
    if clouds > 0:
        c = fbm(rng, (4, 8, 16))
        m = np.clip((c - (1 - clouds)) * 3.2, 0, 1)[:, :, None]
        arr = arr * (1 - m * 0.55) + np.array((252, 248, 240), np.float32) * (m * 0.55)
    if stars:
        ys, xs = rng.integers(0, S, stars), rng.integers(0, S, stars)
        arr[ys, xs] = (235, 240, 255)
    save(arr, os.path.join(ROOT, "textures", name + ".png"))
    return name

TEXTURES = []
def build_textures():
    B = [  # 建筑
        ("building_white_wall", (237, 230, 214), None),
        ("building_rammed_earth", (176, 148, 112), courses(42, 128, (120, 98, 70))),
        ("building_blue_brick", (96, 106, 118), courses(32, 96, (150, 152, 148))),
        ("building_grey_tile_roof", (78, 84, 92), tile_rows),
        ("building_thatch_roof", (158, 128, 78), strands),
        ("building_wood_plank", (128, 92, 58), planks(True, 64)),
        ("building_wood_beam", (92, 62, 38), planks(False, 128)),
        ("building_lattice_window", (70, 48, 30), lattice),
        ("building_stone_platform", (138, 136, 128), courses(85, 170, (96, 94, 88))),
        ("building_red_lacquer", (150, 44, 34), planks(True, 85)),
        ("building_courtyard_paving", (150, 144, 130), courses(64, 64, (104, 100, 90))),
        ("building_paper_screen", (240, 234, 216), lattice),
    ]
    G = [  # 地面
        ("ground_grass", (104, 138, 72), speckle([(74, 110, 48), (140, 170, 92)], 9000, 4)),
        ("ground_dirt_road", (168, 142, 104), speckle([(128, 104, 72), (196, 172, 132)], 5000, 2)),
        ("ground_stone_road", (142, 140, 132), courses(64, 128, (100, 98, 92))),
        ("ground_farmland", (122, 96, 62), furrows),
        ("ground_snow", (232, 236, 242), speckle([(255, 255, 255), (206, 216, 230)], 4000, 2)),
        ("ground_sand_bank", (204, 182, 138), ripples),
        ("ground_mud", (110, 88, 60), speckle([(84, 64, 42), (140, 116, 82)], 6000, 3)),
        ("ground_forest_floor", (88, 96, 58), speckle([(62, 74, 40), (128, 110, 66)], 9000, 3)),
    ]
    N = [  # 自然
        ("nature_tree_bark", (96, 72, 50), strands),
        ("nature_leaves", (78, 122, 58), speckle([(52, 94, 40), (116, 156, 76), (150, 178, 96)], 14000, 5)),
        ("nature_pine_needles", (52, 88, 58), speckle([(34, 64, 40), (84, 122, 78)], 14000, 4)),
        ("nature_bamboo", (110, 148, 84), planks(True, 42)),
        ("nature_reed", (168, 152, 96), strands),
        ("nature_rock", (128, 126, 120), None),
        ("nature_water", (72, 118, 138), ripples),
        ("nature_ice", (196, 218, 232), ripples),
    ]
    C = [  # 人物衣料
        ("cloth_blue", (62, 84, 122), planks(True, 6)),
        ("cloth_brown", (122, 90, 60), planks(True, 6)),
        ("cloth_white", (236, 230, 218), planks(True, 6)),
        ("cloth_silk_red", (168, 52, 48), ripples),
        ("cloth_skin_tone", (216, 176, 144), None),
        ("cloth_straw_hat", (196, 168, 104), strands),
    ]
    seed = 100
    for group, cat in ((B, "building"), (G, "ground"), (N, "nature"), (C, "cloth")):
        for name, base, pat in group:
            seed += 17
            TEXTURES.append((tex(name, base, pat, seed), cat))
    TEXTURES.append((sky("sky_dawn", (122, 160, 205), (246, 214, 178), 7, clouds=0.34), "sky"))
    TEXTURES.append((sky("sky_noon", (96, 152, 214), (214, 232, 240), 8, clouds=0.30), "sky"))
    TEXTURES.append((sky("sky_dusk", (88, 92, 150), (244, 168, 110), 9, clouds=0.36), "sky"))
    TEXTURES.append((sky("sky_night", (14, 22, 48), (52, 62, 96), 10, clouds=0.16, stars=900), "sky"))
    # 建筑纹理图集 4x3（每格256，图集1024x768）
    atlas = Image.new("RGB", (1024, 768))
    for i, (name, _) in enumerate([t for t in TEXTURES if t[1] == "building"][:12]):
        im = Image.open(os.path.join(ROOT, "textures", name + ".png")).resize((256, 256))
        atlas.paste(im, ((i % 4) * 256, (i // 4) * 256))
    atlas.save(os.path.join(ROOT, "textures", "atlas_building.png"), optimize=True)
    TEXTURES.append(("atlas_building", "atlas"))

# ---------------- 音频（同 T03 cueId/时长） ----------------
SR = 22050
CUES = {  # id: (秒, 类型)
    "village_ambience": (6, "amb"), "wind_soft": (5, "wind"), "forest_ambience": (6, "forest"),
    "interior_ambience": (5, "amb"), "rain_ambience": (6, "rain"),
    "footstep": (0.17, "step"), "interaction": (0.16, "blip"), "tool": (0.3, "knock"),
    "combat_hit": (0.26, "hit"), "animal_call": (0.62, "chirp"), "npc_greeting": (0.38, "voice"),
    "village_theme": (12, "theme"), "woodland_theme": (12, "theme"),
    "interior_theme": (12, "theme"), "rain_theme": (12, "theme"),
}
PENTA = [0, 2, 4, 7, 9, 12, 14, 16]

def lowpass(x, a):
    y = np.empty_like(x); acc = 0.0
    for i, v in enumerate(x):
        acc += a * (v - acc); y[i] = acc
    return y

def synth(cue, sec, kind):
    rng = np.random.default_rng(abs(hash(cue)) % 99991)
    n = int(SR * sec); t = np.arange(n) / SR
    noise = rng.standard_normal(n).astype(np.float32)
    if kind == "amb":
        x = lowpass(noise, 0.04) * 2.2 * (0.75 + 0.25 * np.sin(2 * math.pi * 0.13 * t))
        for f0 in (2400, 3100, 4200):  # 鸟鸣点缀
            for st in rng.uniform(0, sec - 0.3, 5):
                i0 = int(st * SR); m = int(0.18 * SR)
                x[i0:i0 + m] += 0.12 * np.sin(2 * math.pi * (f0 + 600 * np.linspace(0, 1, m)) * t[:m]) * np.hanning(m)
    elif kind == "wind":
        x = lowpass(noise, 0.015) * 3.0 * (0.6 + 0.4 * np.sin(2 * math.pi * 0.07 * t + 1))
    elif kind == "forest":
        x = lowpass(noise, 0.03) * 1.6
        for f0 in (2800, 3500, 1900):
            for st in rng.uniform(0, sec - 0.4, 7):
                i0 = int(st * SR); m = int(0.25 * SR)
                x[i0:i0 + m] += 0.16 * np.sin(2 * math.pi * f0 * t[:m] + 3 * np.sin(2 * math.pi * 9 * t[:m])) * np.hanning(m)
    elif kind == "rain":
        x = lowpass(noise, 0.35) * 0.55 + lowpass(noise, 0.02) * 1.4
    elif kind == "step":
        x = lowpass(noise, 0.12) * np.exp(-t * 26) * 2.4
    elif kind == "blip":
        x = np.sin(2 * math.pi * (880 + 440 * t / sec) * t) * np.exp(-t * 14) * 0.5
    elif kind == "knock":
        x = (np.sin(2 * math.pi * 180 * t) * np.exp(-t * 30) + lowpass(noise, 0.2) * np.exp(-t * 40)) * 0.8
    elif kind == "hit":
        x = (lowpass(noise, 0.25) * np.exp(-t * 18) + np.sin(2 * math.pi * 90 * t) * np.exp(-t * 12)) * 0.9
    elif kind == "chirp":
        f = 1600 + 900 * np.sin(2 * math.pi * 3.2 * t)
        x = np.sin(2 * math.pi * np.cumsum(f) / SR) * np.hanning(n) * 0.4
    elif kind == "voice":
        f0 = 150 + 40 * np.sin(2 * math.pi * 2.4 * t)
        x = sum(np.sin(2 * math.pi * np.cumsum(f0 * k) / SR) / k for k in (1, 2, 3)) * np.hanning(n) * 0.32
    else:  # theme 五声音阶拨弦+环境垫
        base = {"village_theme": 293.66, "woodland_theme": 329.63,
                "interior_theme": 261.63, "rain_theme": 246.94}[cue]
        x = lowpass(noise, 0.03) * 0.5
        step = 0.75; idx = 3
        for s0 in np.arange(0, sec - step, step):
            idx = int(np.clip(idx + rng.integers(-2, 3), 0, len(PENTA) - 1))
            f = base * 2 ** (PENTA[idx] / 12)
            i0 = int(s0 * SR); m = int(step * 1.8 * SR)
            tt = np.arange(min(m, n - i0)) / SR
            x[i0:i0 + len(tt)] += 0.34 * np.sin(2 * math.pi * f * tt) * np.exp(-tt * 3.2)
            x[i0:i0 + len(tt)] += 0.12 * np.sin(2 * math.pi * f * 2 * tt) * np.exp(-tt * 5)
    # 循环 cue 首尾交叉淡化防爆音
    if sec >= 5:
        fade = int(0.25 * SR)
        w = np.linspace(0, 1, fade, dtype=np.float32)
        x[:fade] = x[:fade] * w + x[-fade:] * (1 - w)
    peak = np.max(np.abs(x)) or 1
    return (x / peak * 0.82 * 32767).astype(np.int16)

def build_audio():
    out = []
    for cue, (sec, kind) in CUES.items():
        pcm = synth(cue, sec, kind)
        path = os.path.join(ROOT, "audio", cue + ".wav")
        with wave.open(path, "wb") as wf:
            wf.setnchannels(1); wf.setsampwidth(2); wf.setframerate(SR)
            wf.writeframes(pcm.tobytes())
        out.append((cue, "audio"))
    return out

def main():
    os.makedirs(os.path.join(ROOT, "textures"), exist_ok=True)
    os.makedirs(os.path.join(ROOT, "audio"), exist_ok=True)
    build_textures()
    entries = []
    for name, cat in TEXTURES:
        rel = f"textures/{name}.png"
        data = open(os.path.join(ROOT, rel), "rb").read()
        entries.append({"name": name, "path": rel, "category": cat,
                        "bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()[:16]})
    for cue, cat in build_audio():
        rel = f"audio/{cue}.wav"
        data = open(os.path.join(ROOT, rel), "rb").read()
        entries.append({"name": cue, "path": rel, "category": cat,
                        "bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()[:16]})
    manifest = {"version": 1, "generator": "tools/asset_pipeline/generate_assets.py",
                "fileCount": len(entries), "totalBytes": sum(e["bytes"] for e in entries),
                "entries": entries}
    with open(os.path.join(ROOT, "manifest.json"), "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=1)
    from collections import Counter
    print("files", len(entries), "bytes", manifest["totalBytes"],
          dict(Counter(e["category"] for e in entries)))

if __name__ == "__main__":
    main()
