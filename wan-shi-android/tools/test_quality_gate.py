#!/usr/bin/env python3
import json, pathlib, subprocess, sys, tempfile
root=pathlib.Path(__file__).resolve().parents[2]
def run(*args): return subprocess.run([sys.executable,str(root/"wan-shi-android/tools/quality_gate.py"),"--root",str(root),*args],capture_output=True,text=True)
assert run("--mode","dev").returncode==0
assert run("--mode","release").returncode==1  # no evidence blocks release
ev={"visual_score":92,"avg_fps":58,"p90_fps":52,"p99_fps":34,"frame_work_ms":10.5,"blocking_crashes":0,
    "operation":{"joystick":True},"engineering":{"compile":True},"device":"Ace 5 Pro","version":"v0.4.29/code51"}
with tempfile.NamedTemporaryFile("w",suffix=".json",delete=False) as f: json.dump(ev,f); p=f.name
r=run("--mode","release","--evidence",p)
# legacy 120k tests may still block release until migrated; evidence checks themselves must pass
assert "evidence FAIL" not in r.stdout, r.stdout
print("quality_gate self-test PASS")
