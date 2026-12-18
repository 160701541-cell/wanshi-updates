#!/usr/bin/env python3
"""《万世》工业化资产管线：一条命令全流程（失败阻断版）。

开源核验 -> 统一化 -> 资产面数门禁(民居LOD0>8000硬拒) -> 村落生成
-> Blender细节 -> GLB压缩 -> 进APK资产 -> 串行构建测试 -> QA 8图门禁
-> 热更新清单。

纪律（GPT 首脑 P0 整改）:
- 任一阶段失败立即阻断后续阶段，exit 非 0，不冒充全绿；
- --skip-build/--quick 记 SKIPPED，all_ok=False（跳过=未验证）；
- QA 8 图不足 8 张硬失败；构建等待超时硬失败，不与并行线抢内存；
- 路径全部可由环境变量覆盖，不写死个人目录:
  WANSHI_REPO / WANSHI_WORKSPACE / WANSHI_SCENE_DIR / WANSHI_SAMPLES_DIR
  WANSHI_PIPELINE_OUT / WANSHI_TOOLCHAIN / WANSHI_QA_DIR / WANSHI_RELEASE_APK
  WANSHI_GRADLE_HOME
用法: python3 tools/pipeline/run_all.py [--skip-build] [--quick]
"""
import argparse, hashlib, json, os, shutil, subprocess, sys, time
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
REPO = Path(os.environ.get("WANSHI_REPO", SCRIPT_DIR.parents[1])).resolve()
WS = Path(os.environ.get("WANSHI_WORKSPACE", REPO.parents[1])).resolve()
SCENE = Path(os.environ.get("WANSHI_SCENE_DIR", WS / "your_files/scene-kit-test"))
SAMPLES = Path(os.environ.get("WANSHI_SAMPLES_DIR", WS / "your_files/open-tech-samples"))
OUT = Path(os.environ.get("WANSHI_PIPELINE_OUT", WS / "your_files/pipeline-out"))
TOOLCHAIN = Path(os.environ.get("WANSHI_TOOLCHAIN", WS / "toolchain"))
QA_DIR = Path(os.environ.get("WANSHI_QA_DIR", WS / "your_files/qa/v045-8"))
RELEASE_APK = Path(os.environ.get("WANSHI_RELEASE_APK", WS / "your_files/wanshi-release.apk"))
GRADLE_HOME = Path(os.environ.get("WANSHI_GRADLE_HOME", TOOLCHAIN / "gradle-home-v045"))
LOCK = TOOLCHAIN / "tmp/pipeline.lock"

def sha(p): return hashlib.sha256(Path(p).read_bytes()).hexdigest()
def run(cmd, cwd=None, timeout=3600, env=None):
    e = dict(os.environ); e.update(env or {})
    r = subprocess.run(cmd, shell=True, executable="/bin/bash", cwd=cwd, timeout=timeout,
                       capture_output=True, text=True, env=e)
    return r.returncode, (r.stdout + r.stderr)[-4000:]

class Pipe:
    def __init__(self):
        self.dir = OUT / time.strftime("%Y%m%d-%H%M%S")
        self.dir.mkdir(parents=True, exist_ok=True)
        self.stages = []
        self.blocked = False
    def stage(self, name, fn, skip_reason=None):
        if self.blocked:
            self.stages.append(dict(stage=name, status="BLOCKED", seconds=0,
                                    detail="前置阶段失败, 已阻断未执行"))
            print(f"== {name} == BLOCKED", flush=True); return False
        if skip_reason:
            self.stages.append(dict(stage=name, status="SKIPPED", seconds=0,
                                    detail=skip_reason + "（跳过=未验证, 不计全绿）"))
            print(f"== {name} == SKIPPED {skip_reason}", flush=True); return True
        t = time.time(); print(f"== {name} ==", flush=True)
        try:
            detail, status = fn(), "OK"
        except Exception as ex:
            detail, status = f"FAIL: {ex}", "FAIL"
            self.blocked = True
        dt = round(time.time() - t, 1)
        self.stages.append(dict(stage=name, status=status, seconds=dt,
                                detail=str(detail)[:2000]))
        print(f"   {status} {dt}s {str(detail)[:300]}", flush=True)
        return status == "OK"
    def report(self):
        total = round(sum(s["seconds"] for s in self.stages), 1)
        all_ok = all(s["status"] == "OK" for s in self.stages)
        rep = dict(total_seconds=total, stages=self.stages, all_ok=all_ok,
                   repo=str(REPO))
        (self.dir / "report.json").write_text(json.dumps(rep, ensure_ascii=False, indent=1))
        icon = {"OK": "✅", "FAIL": "❌", "SKIPPED": "⏭️", "BLOCKED": "⛔"}
        md = [f"# 管线报告 {self.dir.name} 总耗时 {total}s 全绿={all_ok}"]
        md += [f"- {icon[s['status']]} [{s['status']}] {s['stage']} {s['seconds']}s {s['detail'][:200]}"
               for s in self.stages]
        (self.dir / "report.md").write_text("\n".join(md))
        print("\n".join(md)); return rep

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--skip-build", action="store_true")
    ap.add_argument("--quick", action="store_true")
    ap.add_argument("--wait-build", type=int, default=1800)
    args = ap.parse_args()
    if LOCK.exists() and time.time() - LOCK.stat().st_mtime < 7200:
        print("管线锁存在,另一轮在跑,退出"); return 2
    LOCK.parent.mkdir(parents=True, exist_ok=True); LOCK.touch()
    p = Pipe()
    try:
        def fetch():
            need = ["gate-tower.glb", "wood_planks_diff_1k.jpg", "OPEN_SOURCE_STACK.md"]
            got = {}
            for n in need:
                f = SAMPLES / n
                assert f.exists() and f.stat().st_size > 0, f"缺 {n},需按OPEN_SOURCE_STACK拉取"
                got[n] = f"{f.stat().st_size}B sha{sha(f)[:12]}"
            return f"CC0样本核验 {got}"
        def colorgate():
            rc, out = run(f"python3 {SCRIPT_DIR}/gate.py")
            assert rc == 0, f"颜色/部件/比例门禁红: {out}"
            rc2, out2 = run(f"python3 {SCRIPT_DIR}/generators.py preview {p.dir}/pipeline-preview.png")
            assert rc2 == 0, out2
            return out.strip().replace("\n", "; ") + "; 预览图 pipeline-preview.png"
        p.stage("0-自动补色/参数化建模门禁", colorgate)

        p.stage("1-开源资产拉取核验", fetch)

        def unify():
            src, dst = SAMPLES / "gate-tower.glb", p.dir / "gate-tower-unified.glb"
            rc, out = run(f"source {TOOLCHAIN}/env.sh && gltfpack -i {src} -o {dst}")
            assert rc == 0 and dst.exists(), out
            return f"gate-tower {src.stat().st_size}->{dst.stat().st_size}B"
        p.stage("2-统一化压缩", unify)

        def validate():
            models = REPO / "app/src/main/assets/models"
            rc, out = run(f"python3 {SCRIPT_DIR}/validate_assets.py --dir {models} "
                          f"{p.dir}/gate-tower-unified.glb")
            assert rc == 0, f"资产面数门禁硬拒: {out}"
            return out.strip().replace("\n", "; ")
        p.stage("3-资产面数门禁(民居LOD0≤8000)", validate)

        def village():
            rc, out = run(f"python3 {SCENE}/gen_village_v4.py", cwd=SCENE)
            assert rc == 0, out
            shutil.copy(SCENE / "scene_v4.json", p.dir / "scene_v4.json")
            return out.strip().splitlines()[-1] if out.strip() else "scene_v4.json产出"
        p.stage("4-村落生成v4", village)

        def blender():
            rc, out = run(f"source {TOOLCHAIN}/env.sh && blender -b --python {SCENE}/blender_detail_v3.py",
                          timeout=1800)
            assert rc == 0, out
            shutil.copy(SCENE / "blender-detail-v3.png", p.dir / "village.png")
            return "blender-detail-v3.png重渲染"
        p.stage("5-Blender细节", blender,
                skip_reason="--quick 跳过渲染" if args.quick else None)

        def glb():
            src = SCENE / "village-detailed-v2.glb"; dst = p.dir / "village-packed.glb"
            assert src.exists(), f"缺 {src}"
            rc, out = run(f"source {TOOLCHAIN}/env.sh && gltfpack -i {src} -o {dst}")
            assert rc == 0 and dst.exists(), out
            return f"village {src.stat().st_size//1048576}MB->{dst.stat().st_size//1024}KB"
        p.stage("6-GLB压缩", glb)

        def into_apk():
            dst = REPO / "app/src/main/assets/models/gate-tower.glb"
            shutil.copy(p.dir / "gate-tower-unified.glb", dst)
            return f"{dst} {dst.stat().st_size}B sha{sha(dst)[:12]}"
        p.stage("7-进APK资产", into_apk)

        def build():
            t0 = time.time()
            while True:
                rc, out = run("pgrep -f 'GradleMain.*assemble|GradleMain.*testDebug' | wc -l")
                if int(out.strip() or 9) == 0: break
                assert time.time() - t0 < args.wait_build, \
                    f"等并行Gradle线超时{args.wait_build}s, 硬失败不抢内存"
                time.sleep(30)
            cmd = (f"cd {REPO} && source {TOOLCHAIN}/env.sh && "
                   f"export GRADLE_USER_HOME={GRADLE_HOME} && "
                   f"JAVA_TOOL_OPTIONS='-Djava.io.tmpdir={TOOLCHAIN}/tmp' "
                   f"timeout 3000 {TOOLCHAIN}/gradle/gradle-8.9/bin/gradle --offline "
                   f"--no-daemon --max-workers=1 --console=plain "
                   f":app:testDebugUnitTest :app:assembleDebug :app:assembleRelease")
            rc, out = run(cmd, timeout=3300)
            (p.dir / "build.log").write_text(out)
            assert rc == 0, out[-1500:]
            apks = list(REPO.glob("app/build/outputs/apk/**/*.apk"))
            assert apks, "构建成功但无APK产物"
            return "; ".join(f"{a.name} {a.stat().st_size}B sha{sha(a)[:12]}" for a in apks)
        p.stage("8-串行构建测试", build,
                skip_reason="--skip-build 跳过Gradle" if args.skip_build else None)

        def shots():
            pngs = sorted(QA_DIR.glob("*.png")) if QA_DIR.exists() else []
            assert len(pngs) >= 8, \
                f"QA 8图门禁未过: {QA_DIR} 仅{len(pngs)}张, 需≥8张横屏验收图"
            return f"QA 8图门禁过: {len(pngs)}张 {[x.name for x in pngs[:8]]}"
        p.stage("9-QA8图门禁", shots)

        def hot():
            assert RELEASE_APK.exists(), f"无release APK {RELEASE_APK}"
            return (f"release {RELEASE_APK.stat().st_size}B sha{sha(RELEASE_APK)[:16]}; "
                    "清单脚本tools/hotupdate/make_manifest.py, 发布待整批验收后执行")
        p.stage("10-热更新清单", hot)
    finally:
        LOCK.unlink(missing_ok=True)
    rep = p.report()
    return 0 if rep["all_ok"] else 1

if __name__ == "__main__":
    sys.exit(main())
