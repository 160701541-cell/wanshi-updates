#!/usr/bin/env python3
"""《万世》PBR 材质管线生成器：materials-params.json -> src/PbrParams.kt。

生产工具不是手搓：颜色只准改参数表（饱和/对比/色偏/AO/粗糙度全是参数），
本工具批量校验 16 格并生成 Kotlin 参数表；PbrAtlas 引擎按参数产图。
校验门禁不过 -> 非零退出，不生成。

用法: python3 tools/gen_pbr_params.py [--check]
"""
import colorsys
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
PARAMS = ROOT / "materials-params.json"
OUT_KT = ROOT / "src" / "PbrParams.kt"
REPORT = ROOT / "out" / "params-gate-report.json"

PATTERNS = {"plaster", "brick", "roof", "thatch", "wood", "slab", "dirt",
            "grass", "leaf", "rammed", "cloth", "water", "snow", "field",
            "bark", "generic"}
RANGES = {  # 字段: (下限, 上限) —— 门禁，防参数写飞
    "repeatM": (0.3, 6.0), "rough": (0.05, 1.0), "normalStr": (0.0, 3.0),
    "hueDeg": (0, 360), "tintSat": (0.0, 0.4), "contrast": (0.0, 0.9),
    "gamma": (0.8, 1.8), "ao": (0.0, 1.0), "targetMean": (0.65, 0.97),
    "satBoost": (0.9, 1.4), "wear": (0.0, 1.0),
    "wearHueDeg": (0, 360), "wearSat": (0.0, 0.6),
}


def tint_multiplier(hue_deg, tint_sat):
    """色偏乘子由参数换算（HSV->RGB，max 通道归一到 1.05 留高光头寸）。"""
    r, g, b = colorsys.hsv_to_rgb((hue_deg % 360) / 360.0, tint_sat, 1.0)
    return [round(c * 1.05, 4) for c in (r, g, b)]


def validate(doc):
    errors, rows = [], []
    g = doc.get("global", {})
    if g.get("grid") != 4:
        errors.append("global.grid 必须为 4（4x4 图集口径）")
    if g.get("tilePx") not in (64, 128, 256):
        errors.append("global.tilePx 必须为 64/128/256")
    if not (0.9 <= g.get("globalSatBoost", 0) <= 1.4):
        errors.append("global.globalSatBoost 超出 [0.9,1.4]")
    tiles = doc.get("tiles", [])
    if len(tiles) != 16:
        errors.append(f"tiles 必须 16 格，实际 {len(tiles)}")
    if sorted(t.get("id") for t in tiles) != list(range(16)):
        errors.append("tile id 必须恰为 0..15")
    for t in tiles:
        name = t.get("name", "?")
        if t.get("pattern") not in PATTERNS:
            errors.append(f"{name}: 未知 pattern {t.get('pattern')}")
        for field, (lo, hi) in RANGES.items():
            v = t.get(field)
            if not isinstance(v, (int, float)) or not (lo <= v <= hi):
                errors.append(f"{name}.{field}={v} 超出 [{lo},{hi}]")
        tint = tint_multiplier(t["hueDeg"], t["tintSat"])
        spread = max(tint) - min(tint)
        # 门禁: 有色偏的材料乘子通道差须与 tintSat 同量级（防色偏参数失效）
        if t["tintSat"] > 0.05 and spread < t["tintSat"] * 0.8:
            errors.append(f"{name}: tint 通道差 {spread:.3f} 与 tintSat 不符")
        # 门禁: 深色材料(均值低)必须有 AO/对比撑层次，防糊成一片
        if t["targetMean"] < 0.85 and (t["ao"] < 0.4 or t["contrast"] < 0.35):
            errors.append(f"{name}: targetMean<0.85 但 ao/contrast 太低，层次不足")
        rows.append({"id": t["id"], "name": name, "cn": t["cn"],
                     "tintMultiplier": tint, "tintSpread": round(spread, 4)})
    profiles = doc.get("wearProfiles", [])
    if len(profiles) < 3:
        errors.append("wearProfiles 至少 3 档（新/中/旧）")
    wears = [pr.get("wear") for pr in profiles]
    if any(not isinstance(w, (int, float)) or not (0 <= w <= 1) for w in wears):
        errors.append("wearProfiles.wear 必须在 [0,1]")
    elif wears != sorted(wears):
        errors.append("wearProfiles 必须按 wear 升序（新->旧）")
    return errors, rows


def emit_kt(doc):
    g = doc["global"]
    tiles = sorted(doc["tiles"], key=lambda t: t["id"])

    def arr(field, fmt="{:.3f}f"):
        return ", ".join(fmt.format(t[field]) for t in tiles)

    lines = [
        "package com.wanshi.game.render3d",
        "",
        "/**",
        " * 由 tools/gen_pbr_params.py 从 materials-params.json 生成，禁止手改。",
        " * 改颜色 = 改参数表后重跑生成器（校验门禁在生成器里）。",
        " */",
        "object PbrParams {",
        f"    const val GRID = {g['grid']}",
        f"    const val TILE_PX = {g['tilePx']}",
        f"    const val GLOBAL_SAT_BOOST = {g['globalSatBoost']:.3f}f",
        f"    val REPEAT_M = floatArrayOf({arr('repeatM')})",
        f"    val ROUGH = floatArrayOf({arr('rough')})",
        f"    val NORMAL_STR = floatArrayOf({arr('normalStr')})",
        f"    val HUE_DEG = floatArrayOf({arr('hueDeg', '{:.1f}f')})",
        f"    val TINT_SAT = floatArrayOf({arr('tintSat')})",
        f"    val CONTRAST = floatArrayOf({arr('contrast')})",
        f"    val GAMMA = floatArrayOf({arr('gamma')})",
        f"    val AO = floatArrayOf({arr('ao')})",
        f"    val TARGET_MEAN = floatArrayOf({arr('targetMean')})",
        f"    val SAT_BOOST = floatArrayOf({arr('satBoost')})",
        f"    val WEAR = floatArrayOf({arr('wear')})",
        f"    val WEAR_HUE_DEG = floatArrayOf({arr('wearHueDeg', '{:.1f}f')})",
        f"    val WEAR_SAT = floatArrayOf({arr('wearSat')})",
        "    val WEAR_PROFILE_NAMES = arrayOf(" +
            ", ".join(f'"{pr["name"]}"' for pr in doc["wearProfiles"]) + ")",
        "    val WEAR_PROFILE_CN = arrayOf(" +
            ", ".join(f'"{pr["cn"]}"' for pr in doc["wearProfiles"]) + ")",
        "    val WEAR_PROFILE_WEAR = floatArrayOf(" +
            ", ".join(f"{pr['wear']:.3f}f" for pr in doc["wearProfiles"]) + ")",
        "    val NAMES = arrayOf(" + ", ".join(f'"{t["name"]}"' for t in tiles) + ")",
        "}",
        "",
    ]
    return "\n".join(lines)


def main():
    doc = json.loads(PARAMS.read_text(encoding="utf-8"))
    errors, rows = validate(doc)
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    REPORT.write_text(json.dumps(
        {"tiles": rows, "errors": errors, "pass": not errors},
        ensure_ascii=False, indent=2), encoding="utf-8")
    for r in rows:
        print(f"tile {r['id']:2d} {r['name']:11s} {r['cn']:6s} "
              f"tint={r['tintMultiplier']} spread={r['tintSpread']}")
    if errors:
        print("GATE FAIL:")
        for e in errors:
            print(" -", e)
        return 1
    print("GATE PASS: 16 tiles")
    if "--check" not in sys.argv:
        OUT_KT.parent.mkdir(parents=True, exist_ok=True)
        OUT_KT.write_text(emit_kt(doc), encoding="utf-8")
        print(f"wrote {OUT_KT.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
