#!/usr/bin/env python3
"""Black-box visual/layout smoke audit for Wanshi emulator screenshots.

Checks measurable defects without relying on app-internal test hooks:
- screenshot dimensions and non-empty visual content
- required page labels present in UIAutomator's visible accessibility tree
- visible text/clickable bounds remain inside the display
- clickable controls meet a conservative minimum touch-target size
- sibling clickable targets do not substantially overlap
Writes a concise Markdown report and exits non-zero on hard failures.
"""
import argparse
import math
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from PIL import Image, ImageStat


def bounds_of(node):
    raw = node.attrib.get("bounds", "")
    try:
        left_top, right_bottom = raw.strip("[]").split("][")
        x1, y1 = map(int, left_top.split(","))
        x2, y2 = map(int, right_bottom.split(","))
        return x1, y1, x2, y2
    except Exception:
        return None


def area(b):
    return max(0, b[2] - b[0]) * max(0, b[3] - b[1])


def overlap_ratio(a, b):
    x1, y1 = max(a[0], b[0]), max(a[1], b[1])
    x2, y2 = min(a[2], b[2]), min(a[3], b[3])
    intersection = max(0, x2 - x1) * max(0, y2 - y1)
    return intersection / max(1, min(area(a), area(b)))


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--xml", required=True)
    p.add_argument("--image", required=True)
    p.add_argument("--expected", default="")
    p.add_argument("--width", type=int, required=True)
    p.add_argument("--height", type=int, required=True)
    p.add_argument("--density", type=float, default=1.0)
    p.add_argument("--report", required=True)
    args = p.parse_args()

    failures, warnings, passed = [], [], []
    root = ET.parse(args.xml).getroot()
    nodes = list(root.iter("node"))
    visible = [n for n in nodes if n.attrib.get("visible-to-user", "true") == "true"]
    texts = [n.attrib.get("text", "").strip() for n in visible]
    descriptions = [n.attrib.get("content-desc", "").strip() for n in visible]
    all_labels = " ".join(texts + descriptions)

    for token in [x.strip() for x in args.expected.split("|") if x.strip()]:
        if token not in all_labels:
            failures.append(f"Required visible label missing: {token}")
        else:
            passed.append(f"Visible label found: {token}")

    image = Image.open(args.image).convert("RGB")
    if image.size != (args.width, args.height):
        failures.append(f"Screenshot size {image.size} differs from display {(args.width, args.height)}")
    else:
        passed.append(f"Screenshot dimensions: {image.width}x{image.height}")
    stats = ImageStat.Stat(image)
    mean_luma = sum(stats.mean) / 3
    mean_stddev = sum(stats.stddev) / 3
    sample = image.resize((min(120, image.width), min(240, image.height)))
    unique_colors = len(sample.getcolors(sample.width * sample.height) or [])
    if mean_stddev < 5 or unique_colors < 24:
        failures.append(f"Screenshot appears blank/near-uniform (stddev={mean_stddev:.1f}, colors={unique_colors})")
    else:
        passed.append(f"Screenshot has visual content (mean RGB={mean_luma:.1f}, stddev={mean_stddev:.1f}, sampled colors={unique_colors})")

    min_touch = 40 * args.density
    clickable = []
    for n in visible:
        b = bounds_of(n)
        if not b:
            continue
        label = n.attrib.get("text") or n.attrib.get("content-desc") or n.attrib.get("class", "clickable")
        label = n.attrib.get("text") or n.attrib.get("content-desc") or n.attrib.get("class", "node")
        if n.attrib.get("clickable") == "true":
            clickable.append((n, b, label))
            w, h = b[2] - b[0], b[3] - b[1]
            if w < min_touch or h < min_touch:
                warnings.append(f"Small touch target ({w}x{h}px): {label[:50]}")
        if n.attrib.get("text", "").strip():
            if b[0] < 0 or b[1] < 0 or b[2] > args.width or b[3] > args.height:
                failures.append(f"Visible text outside display bounds: {label[:50]} {b}")

    # Only compare clickable nodes at the same XML depth: ancestor/child
    # overlaps are expected for Compose semantics merging and containers.
    parent = {child: par for par in root.iter() for child in par}
    for i, (a_node, a, a_label) in enumerate(clickable):
        for b_node, b, b_label in clickable[i + 1:]:
            if parent.get(a_node) is parent.get(b_node) and overlap_ratio(a, b) > 0.65:
                warnings.append(f"Overlapping sibling tap targets: {a_label[:28]} / {b_label[:28]}")

    if not clickable:
        failures.append("No clickable controls found in visible accessibility hierarchy")
    else:
        passed.append(f"Clickable controls detected: {len(clickable)}")

    lines = [f"# UI visual audit: {Path(args.image).name}", "", "## Passed"]
    lines += [f"- {x}" for x in passed] or ["- None"]
    lines += ["", "## Warnings"]
    lines += [f"- {x}" for x in warnings] or ["- None"]
    lines += ["", "## Failures"]
    lines += [f"- {x}" for x in failures] or ["- None"]
    Path(args.report).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
