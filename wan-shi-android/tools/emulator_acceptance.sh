#!/usr/bin/env bash
# Wanshi emulator auto-player + screenshots.
# Run from repo root by wanshi-emulator-acceptance.yml after emulator boot.
# No set -e: adb device may go offline after app launch; every adb op is
# tolerant and we wait/reconnect instead of aborting the whole run.
set -uo pipefail
mkdir -p ci-artifacts/screenshots ci-artifacts/logs
APK="wan-shi-android/app/build/outputs/apk/debug/app-debug.apk"
ls -lh "$APK" || true
cp "$APK" ci-artifacts/wanshi-debug-emulator.apk || true

save_logcat() {
  tag="${1:-latest}"
  timeout 20 adb logcat -d > "ci-artifacts/logs/logcat-${tag}.txt" 2>/dev/null || true
  timeout 20 adb logcat -d > ci-artifacts/logs/logcat.txt 2>/dev/null || true
  adb devices > ci-artifacts/logs/adb-devices.txt 2>&1 || true
}

# Wait up to ~90s for device to come back online; save logcat if it was offline.
wait_device() {
  for i in $(seq 1 6); do
    state=$(timeout 10 adb get-state 2>/dev/null || echo offline)
    if [ "$state" = "device" ]; then
      return 0
    fi
    echo "::warning::adb state=$state, waiting for reconnect ($i/6)"
    save_logcat "offline-$i"
    timeout 15 adb wait-for-device 2>/dev/null || true
    sleep 5
  done
  echo "::warning::adb device still offline after wait"
  save_logcat "offline-final"
  return 0
}

wait_device
adb shell getprop sys.boot_completed || true
adb shell wm size 1080x2400 || true
adb shell wm density 420 || true

adb install -r -t "$APK" || { wait_device; adb install -r -t "$APK" || true; }
adb shell pm list packages | grep -i wanshi || true
adb shell dumpsys package com.wanshi.game 2>/dev/null | grep -E "versionCode|versionName" | head -4 || true

shot() {
  name="$1"
  wait_device
  timeout 20 adb exec-out screencap -p > "ci-artifacts/screenshots/${name}.png" 2>/dev/null || true
  if [ ! -s "ci-artifacts/screenshots/${name}.png" ]; then
    wait_device
    timeout 20 adb shell screencap -p "/sdcard/${name}.png" || true
    timeout 20 adb pull "/sdcard/${name}.png" "ci-artifacts/screenshots/${name}.png" || true
  fi
  ls -lh "ci-artifacts/screenshots/${name}.png" || true
  save_logcat "$name" || true
  return 0
}

dump_ui() {
  name="$1"
  wait_device
  timeout 20 adb shell uiautomator dump "/sdcard/${name}.xml" >/dev/null 2>&1 || true
  timeout 20 adb pull "/sdcard/${name}.xml" "ci-artifacts/logs/${name}.xml" >/dev/null 2>&1 || true
  return 0
}

launch() {
  wait_device
  timeout 15 adb shell am force-stop com.wanshi.game || true
  sleep 1
  timeout 15 adb shell monkey -p com.wanshi.game -c android.intent.category.LAUNCHER 1 || \
    timeout 15 adb shell am start -n com.wanshi.game/.MainActivity || true
  return 0
}

tap() { wait_device; adb shell input tap "$1" "$2" || true; sleep "${3:-2}"; return 0; }
swipe() { wait_device; adb shell input swipe "$1" "$2" "$3" "$4" "${5:-350}" || true; sleep "${6:-1}"; return 0; }

# 2026-12-18 修复：#42 截图全程被全屏提示 Got it + Pixel Launcher ANR Wait
# + 游戏更新弹窗稍后再说三层挡住，旧脚本竖屏坐标(540,2100)在横屏2400x1080
# 全部点空。改为 dump UI 按文本找按钮中心逐个点掉，最多6轮。
dismiss_dialogs() {
  for round in 1 2 3 4 5 6; do
    wait_device
    adb shell uiautomator dump /sdcard/dismiss.xml >/dev/null 2>&1 || true
    adb pull /sdcard/dismiss.xml ci-artifacts/logs/dismiss-$round.xml >/dev/null 2>&1 || true
    coords=$(python3 - "ci-artifacts/logs/dismiss-$round.xml" <<'PYEOF'
import re,sys
try: data=open(sys.argv[1],encoding="utf-8",errors="ignore").read()
except Exception: sys.exit(0)
for label in ("Got it","Wait","稍后再说","跳过此版本"):
    m=re.search(r'text="'+re.escape(label)+r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',data)
    if m:
        x1,y1,x2,y2=map(int,m.groups()); print(label,(x1+x2)//2,(y1+y2)//2); break
PYEOF
)
    if [ -z "$coords" ]; then echo "dismiss: no dialog round $round"; return 0; fi
    echo "dismiss: tapping $coords"
    xy=$(echo "$coords" | awk '{print $(NF-1), $NF}'); set -- $xy; adb shell input tap "$1" "$2" || true; sleep 3
  done
  return 0
}

launch
sleep 12
dismiss_dialogs
shot 00-launch
dump_ui 00-launch

tap 1200 900 2
shot 01-after-dismiss
dismiss_dialogs
tap 1200 620 3
shot 02-enter-attempt-1
tap 1200 760 3
shot 03-enter-attempt-2
dismiss_dialogs
tap 1200 540 3
shot 04-center
tap 2050 900 3
shot 05-confirm-attempt
tap 1200 900 3
shot 06-confirm-center
dismiss_dialogs
swipe 330 880 330 620 600 2
shot 07-move-forward
swipe 1600 540 900 540 400 2
shot 08-look-around
swipe 330 880 560 880 600 2
shot 09-move-side
tap 2200 780 2
shot 10-action-1
tap 2200 620 2
shot 11-action-2
tap 2050 900 2
shot 12-action-3
tap 2250 150 2
shot 13-top-right
tap 150 150 2
shot 14-top-left
tap 600 1010 2
shot 15-bottom-tab-1
tap 1200 1010 2
shot 16-bottom-tab-2
tap 1800 1010 2
shot 17-bottom-tab-3

wait_device
adb shell input keyevent 4 || true; sleep 2
shot 18-back
launch
sleep 10
dismiss_dialogs
shot 19-relaunch
dump_ui 19-relaunch

# Baseline emulator pass above uses Canvas fallback. Force the real Filament
# path once so native renderer startup/frame failures are visible in logcat.
adb logcat -c || true
if timeout 20 adb shell "run-as com.wanshi.game sh -c 'mkdir -p shared_prefs && echo \"<map><string name=\\\"mode\\\">filament</string></map>\" > shared_prefs/wanshi-render.xml'"; then
  echo "filament_mode=forced" > ci-artifacts/logs/20-filament-mode.txt
  launch
  sleep 20
  state=$(timeout 10 adb get-state 2>/dev/null || echo offline)
  echo "adb_state_after_filament=$state" > ci-artifacts/logs/20-filament-status.txt
  if [ "$state" = "device" ]; then
    timeout 15 adb exec-out screencap -p > ci-artifacts/screenshots/20-filament-forced.png 2>/dev/null || true
    timeout 15 adb shell uiautomator dump /sdcard/20-filament-forced.xml >/dev/null 2>&1 || true
    timeout 15 adb pull /sdcard/20-filament-forced.xml ci-artifacts/logs/20-filament-forced.xml >/dev/null 2>&1 || true
    timeout 10 adb shell pidof com.wanshi.game > ci-artifacts/logs/20-filament-pid.txt 2>&1 || true
    timeout 20 adb shell dumpsys meminfo com.wanshi.game > ci-artifacts/logs/20-filament-meminfo.txt 2>&1 || true
    timeout 20 adb logcat -d > ci-artifacts/logs/logcat-filament.txt 2>&1 || true
  else
    echo "device_offline_after_filament=1" >> ci-artifacts/logs/20-filament-status.txt
  fi
else
  echo "filament_mode=unable_to_force" > ci-artifacts/logs/20-filament-mode.txt
fi

wait_device
timeout 20 adb shell dumpsys activity activities > ci-artifacts/logs/activities.txt 2>/dev/null || true
timeout 20 adb shell dumpsys window windows > ci-artifacts/logs/windows.txt 2>/dev/null || true
save_logcat final || true
if grep -E "FATAL EXCEPTION|Fatal signal|ANR in com.wanshi.game|am_crash|am_anr|AndroidRuntime.*com.wanshi" ci-artifacts/logs/logcat.txt > ci-artifacts/logs/crash-markers.txt 2>/dev/null; then
  echo "::error::Crash/ANR markers detected; emulator acceptance must fail"
  cat ci-artifacts/logs/crash-markers.txt | head -40
  exit 1
fi
ls -R ci-artifacts || true
COUNT=$(find ci-artifacts/screenshots -name '*.png' -size +5k | wc -l)
echo "screenshot_count=$COUNT"
if [ "$COUNT" -lt 5 ]; then
  echo "::error::Too few screenshots captured ($COUNT)"
  exit 1
fi
