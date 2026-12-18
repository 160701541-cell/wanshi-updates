#!/usr/bin/env python3
"""《万世》灵气入体 VFX 自动流水线
config/vfx_roots.json  ──▶  build  ──▶  dist/qi-v4.html
                              ├─ shot    （五行 × 桌面/竖屏 截图）
                              ├─ video   （五行 动画 mp4）
                              ├─ publish （lark-cli 发布上线并等 finished）
                              └─ report  （dist/report.md）

用法：
  python3 tools/vfx_pipeline.py all
  python3 tools/vfx_pipeline.py build
  python3 tools/vfx_pipeline.py shot  --roots jin,huo
  python3 tools/vfx_pipeline.py video --roots jin --frames 24
  python3 tools/vfx_pipeline.py publish
"""
import argparse, json, os, re, subprocess, sys, time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent          # vfx-qi-v1
TEMPLATE = ROOT / "preview" / "qi-v4.html"
CFG = ROOT / "config" / "vfx_roots.json"
DIST = ROOT / "dist"
HTML = DIST / "qi-v4.html"
SHOTS = DIST / "shots"
VIDEO = DIST / "video"
APP_ID = "app_17m7ed11fbx"

DESKTOP = (1440, 900)
MOBILE = (390, 844)
VID_W, VID_H = 540, 960


def roots_cfg():
    d = json.loads(CFG.read_text(encoding="utf-8"))
    return d["roots"] if isinstance(d, dict) else d


# ── build ────────────────────────────────────────────────
def build(roots=None):
    DIST.mkdir(exist_ok=True)
    html = TEMPLATE.read_text(encoding="utf-8")
    rs = roots_cfg()
    if roots:
        rs = [r for r in rs if r["key"] in roots] or rs
    js = json.dumps(rs, ensure_ascii=False, indent=1)
    a = html.index("  var ROOTS = [")
    m = re.search(r"\n\s*\];", html[a:])          # 兼容紧凑/展开两种数组收尾
    b = a + m.end()
    html = html[:a] + "  var ROOTS = " + js + ";" + html[b:]
    HTML.write_text(html, encoding="utf-8")
    print(f"[build] {HTML}  roots={[r['key'] for r in rs]}")
    return rs


# ── playwright ───────────────────────────────────────────
def _chrome():
    for c in ("/usr/local/bin/chromium", "/usr/bin/chromium", "/usr/bin/chromium-browser"):
        if os.path.exists(c): return c
    return None


def _page(pw, w, h):
    br = pw.chromium.launch(executable_path=_chrome(),
                            args=["--no-sandbox", "--disable-gpu", "--enable-unsafe-swiftshader",
                                  "--disable-dev-shm-usage"])
    pg = br.new_page(viewport={"width": w, "height": h}, device_scale_factor=1)
    return br, pg


def shot(roots=None):
    from playwright.sync_api import sync_playwright
    SHOTS.mkdir(parents=True, exist_ok=True)
    rs = roots_cfg()
    if roots:
        rs = [r for r in rs if r["key"] in roots]
    errs = []
    with sync_playwright() as pw:
        br, pg = _page(pw, *DESKTOP)
        pg.on("pageerror", lambda e: errs.append(str(e)))
        for r in rs:
            for name, (w, h) in (("desktop", DESKTOP), ("mobile", MOBILE)):
                pg.set_viewport_size({"width": w, "height": h})
                pg.goto(f"file://{HTML}?root={r['key']}&t=2.6")   # 冻结在吸气峰值帧，保证前后对比可复现
                pg.wait_for_timeout(1300)
                out = SHOTS / f"{r['key']}_{name}.png"
                pg.screenshot(path=str(out))
                print(f"[shot] {out.name}")
        br.close()
    if errs:
        print("[shot] PAGE ERRORS:", errs); sys.exit(1)


def video(roots=None, frames=24, fps=10, dur=2.4):
    from playwright.sync_api import sync_playwright
    VIDEO.mkdir(parents=True, exist_ok=True)
    rs = roots_cfg()
    if roots:
        rs = [r for r in rs if r["key"] in roots]
    with sync_playwright() as pw:
        br, pg = _page(pw, VID_W, VID_H)
        for r in rs:
            fd = VIDEO / f"_{r['key']}_frames"
            fd.mkdir(exist_ok=True)
            pg.goto(f"file://{HTML}?root={r['key']}")
            pg.wait_for_timeout(1300)
            for i in range(frames):
                t = dur * i / (frames - 1)
                pg.evaluate(f"window.__fixedT = {t:.4f}")
                pg.wait_for_timeout(45)
                pg.screenshot(path=str(fd / f"f_{i:03d}.png"))
            out = VIDEO / f"qi_{r['key']}.mp4"
            subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-framerate", str(fps),
                            "-i", str(fd / "f_%03d.png"), "-c:v", "libx264", "-pix_fmt", "yuv420p",
                            "-crf", "18", str(out)], check=True)
            print(f"[video] {out}")
        br.close()


def publish():
    p = subprocess.run(["lark-cli", "apps", "+deploy", "--file-path", "./qi-v4.html", "--app-id", APP_ID],
                       capture_output=True, text=True, cwd=str(DIST))
    m = re.search(r'"release_id":\s*"(\d+)"', p.stdout)
    if not m:
        print(p.stdout[-800:], p.stderr[-400:]); sys.exit(1)
    rid = m.group(1)
    print("[publish] release", rid)
    for _ in range(20):
        time.sleep(2)
        q = subprocess.run(["lark-cli", "apps", "+release-get", "--app-id", APP_ID, "--release-id", rid],
                           capture_output=True, text=True).stdout
        st = re.search(r'"status":\s*"(\w+)"', q)
        if st and st.group(1) == "finished":
            u = re.search(r'"online_url":\s*"([^"]+)"', q)
            print("[publish] finished", u.group(1) if u else "")
            return rid, (u.group(1) if u else "")
    print("[publish] timeout"); sys.exit(1)


def report(online="https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx"):
    rs = roots_cfg()
    lines = ["# 灵气入体 VFX 流水线产物", ""]
    if online: lines += [f"线上样张：{online}", ""]
    lines += ["| 灵根 | 桌面 | 竖屏 | 视频 |", "|---|---|---|---|"]
    for r in rs:
        k = r["key"]
        lines.append(f"| {r['label']} | shots/{k}_desktop.png | shots/{k}_mobile.png | video/qi_{k}.mp4 |")
    (DIST / "report.md").write_text("\n".join(lines), encoding="utf-8")
    print("[report] dist/report.md")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["build", "shot", "video", "publish", "report", "all"])
    ap.add_argument("--roots", default="")
    ap.add_argument("--frames", type=int, default=24)
    ap.add_argument("--no-video", action="store_true")
    ap.add_argument("--no-publish", action="store_true")
    a = ap.parse_args()
    rs = [x for x in a.roots.split(",") if x] or None
    if a.cmd == "build": build(rs)
    elif a.cmd == "shot": shot(rs)
    elif a.cmd == "video": video(rs, a.frames)
    elif a.cmd == "publish": publish()
    elif a.cmd == "report": report()
    else:
        build(rs); shot(rs)
        if not a.no_video: video(rs, a.frames)
        online = ""
        if not a.no_publish: _, online = publish()
        report(online)


if __name__ == "__main__":
    main()
