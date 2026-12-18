#!/usr/bin/env python3
"""Wanshi quality gate V1.0 checker. dev: report/WARN; release: evidence required, FAIL blocks."""
import argparse, json, pathlib, re, sys
ROOT = pathlib.Path(__file__).resolve().parents[2]  # repo root (wan-shi-android/tools -> repo)
APP = ROOT / "wan-shi-android"
def load(p): return json.loads(pathlib.Path(p).read_text(encoding="utf-8"))
def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--mode", choices=["dev","release"], default="dev")
    ap.add_argument("--evidence"); ap.add_argument("--root", default=str(ROOT)); a = ap.parse_args()
    root = pathlib.Path(a.root); app = root / "wan-shi-android"; fails=[]; warns=[]; oks=[]
    def ok(m): oks.append(m)
    def bad(m): (fails if a.mode=="release" else warns).append(m)
    cfg_path = app/"tools/quality_gate_config.json"
    if not cfg_path.exists(): fails.append("missing quality_gate_config.json"); cfg={}
    else:
        cfg=load(cfg_path); ok("config present")
        exp=[("visual.min_score",cfg.get("visual",{}).get("min_score"),92),
             ("performance.avg_fps_min",cfg.get("performance",{}).get("avg_fps_min"),55),
             ("performance.p90_fps_min",cfg.get("performance",{}).get("p90_fps_min"),50),
             ("performance.p99_fps_min",cfg.get("performance",{}).get("p99_fps_min"),30),
             ("performance.frame_work_ms_60fps_max",cfg.get("performance",{}).get("frame_work_ms_60fps_max"),11),
             ("stability.blocking_crashes_max",cfg.get("stability",{}).get("blocking_crashes_max"),0)]
        for name,val,want in exp:
            if val==want: ok(f"threshold {name}={val} want {want}")
            else: fails.append(f"threshold {name}={val} want {want}")
        for cat in ["building","character","vegetation","terrain","road","lighting","scene"]:
            if cat in cfg.get("asset_budgets",{}): ok(f"asset budget category {cat}")
            else: fails.append(f"missing asset budget category {cat}")
    docs=cfg.get("global_standards",{}).get("required_docs",["docs/GLOBAL_STANDARDS.md","docs/QUALITY_GATE_V1.md","docs/ART_BIBLE.md","docs/LOD_GEOMETRY_POLICY.md","docs/STANDARDS_INDEX.md"])
    for doc in docs:
        if (app/doc).exists(): ok(f"doc {doc}")
        else: fails.append(f"missing doc {doc}")
    gdoc=app/"docs/GLOBAL_STANDARDS.md"
    if gdoc.exists():
        gt=gdoc.read_text(encoding="utf-8",errors="ignore")
        for sec in cfg.get("global_standards",{}).get("required_sections",[]):
            if sec in gt: ok(f"global standards section {sec}")
            else: fails.append(f"global standards missing section {sec}")
    legacy=[]
    for p in app.rglob("*.kt"):
        if "test" in str(p).lower():
            t=p.read_text(encoding="utf-8",errors="ignore")
            if "120000" in t or "120_000" in t: legacy.append(str(p.relative_to(root)))
    if legacy: bad(f"legacy 120k triangle hard gate in tests (migrate to multidimensional budget): {legacy}")
    else: ok("no legacy 120k hard gate in tests")
    if a.evidence:
        ev=load(a.evidence)
        checks=[("visual_score>=92",ev.get("visual_score",0)>=92),
                ("avg_fps>=55",ev.get("avg_fps",0)>=55),("p90_fps>=50",ev.get("p90_fps",0)>=50),
                ("p99_fps>=30",ev.get("p99_fps",0)>=30),("frame_work_ms<=11",ev.get("frame_work_ms",999)<=11),
                ("blocking_crashes==0",ev.get("blocking_crashes",1)==0),
                ("operation_all_true",all(ev.get("operation",{}).values()) and bool(ev.get("operation"))),
                ("engineering_all_true",all(ev.get("engineering",{}).values()) and bool(ev.get("engineering"))),
                ("device_evidence_with_version",bool(ev.get("device")) and bool(ev.get("version")))]
        for name,passed in checks:
            if passed: ok(f"evidence {name}")
            else: fails.append(f"evidence FAIL {name}")
    else:
        bad("no evidence JSON (visual/perf/stability/operation/engineering unverified)")
    for m in oks: print("PASS",m)
    for m in warns: print("WARN",m)
    for m in fails: print("FAIL",m)
    print(f"quality-gate mode={a.mode} pass={len(oks)} warn={len(warns)} fail={len(fails)}")
    return 1 if fails else 0
if __name__=="__main__": sys.exit(main())
