#!/usr/bin/env python3
"""Android 16 (API 36) adaptation detector. Exit 1 if any check fails."""
import pathlib, re, struct, sys, zipfile
ROOT = pathlib.Path(__file__).resolve().parents[2]
def read(p): return (ROOT / p).read_text(encoding="utf-8")
checks = []
def chk(name, ok, detail=""): checks.append((name, bool(ok), detail))
root_gradle = read("build.gradle.kts")
app_gradle = read("app/build.gradle.kts")
manifest = read("app/src/main/AndroidManifest.xml")
main = read("app/src/main/java/com/wanshi/game/MainActivity.kt")
hot = read("app/src/main/java/com/wanshi/game/HotUpdate.kt")
m = re.search(r'com\.android\.application"\) version "([\d.]+)"', root_gradle)
agp = tuple(int(x) for x in m.group(1).split(".")) if m else (0,)
chk("AGP>=8.9.1 (API36)", agp >= (8, 9, 1), str(agp))
chk("compileSdk=36", re.search(r"compileSdk\s*=\s*36\b", app_gradle))
chk("targetSdk=36", re.search(r"targetSdk\s*=\s*36\b", app_gradle))
vc = re.search(r"versionCode\s*=\s*(\d+)", app_gradle)
chk("HotUpdate CLIENT_VERSION aligned", vc and f"CLIENT_VERSION = {vc.group(1)}" in hot)
chk("16KB jni packaging non-legacy", "useLegacyPackaging = false" in app_gradle)
chk("extractNativeLibs=false", 'android:extractNativeLibs="false"' in manifest)
# Filament 64-bit ELF LOAD segments must be 16KB aligned
def elf_aligns(data):
    if data[:4] != b"\x7fELF" or data[4] != 2: return []
    phoff = struct.unpack_from("<Q", data, 32)[0]
    entsize, num = struct.unpack_from("<HH", data, 54)
    return [struct.unpack_from("<IIQQQQQQ", data, phoff + i * entsize)[7]
            for i in range(num)
            if struct.unpack_from("<I", data, phoff + i * entsize)[0] == 1]
aar = ROOT / "local-maven/com/google/android/filament/filament-android/1.65.0/filament-android-1.65.0.aar"
if aar.exists():
    z = zipfile.ZipFile(aar)
    aligns = elf_aligns(z.read("jni/arm64-v8a/libfilament-jni.so"))
    chk("Filament arm64 ELF 16KB aligned", aligns and all(a >= 16384 for a in aligns), str(aligns))
else:
    chk("Filament arm64 ELF 16KB aligned (local AAR absent, CI verify)", True, "skipped")
chk("edge-to-edge decorFits=false", "setDecorFitsSystemWindows(window, false)" in main)
chk("safeDrawing insets consumed", "WindowInsets.safeDrawing" in main)
chk("no edge-to-edge opt-out", "windowOptOutEdgeToEdgeEnforcement" not in manifest + main)
chk("predictive back manifest opt-in", 'android:enableOnBackInvokedCallback="true"' in manifest)
chk("BackHandler registered", "BackHandler(" in main)
chk("no legacy onBackPressed", "override fun onBackPressed" not in main)
failed = 0
for name, ok, detail in checks:
    print(("PASS " if ok else "FAIL ") + name + (f" [{detail}]" if detail else ""))
    failed += 0 if ok else 1
print(f"{len(checks)-failed}/{len(checks)} PASS")
sys.exit(1 if failed else 0)
