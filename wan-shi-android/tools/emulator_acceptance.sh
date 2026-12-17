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
  for i in $(seq 1 18); do
    state=$(timeout 10 adb get-state 2>/dev/null || echo offline)
    if [ "$state" = "device" ]; then
      return 0
    fi
    echo "::warning::adb state=$state, waiting for reconnect ($i/18)"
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

shot() {
  name="$1"
  wait_device
  adb exec-out screencap -p > "ci-artifacts/screenshots/${name}.png" 2>/dev/null || true
  if [ ! -s "ci-artifacts/screenshots/${name}.png" ]; then
    wait_device
    adb shell screencap -p "/sdcard/${name}.png" || true
    adb pull "/sdcard/${name}.png" "ci-artifacts/screenshots/${name}.png" || true
  fi
  ls -lh "ci-artifacts/screenshots/${name}.png" || true
  save_logcat "$name" || true
  return 0
}

dump_ui() {
  name="$1"
  wait_device
  adb shell uiautomator dump "/sdcard/${name}.xml" >/dev/null 2>&1 || true
  adb pull "/sdcard/${name}.xml" "ci-artifacts/logs/${name}.xml" >/dev/null 2>&1 || true
  return 0
}

launch() {
  wait_device
  adb shell am force-stop com.wanshi.game || true
  sleep 1
  adb shell monkey -p com.wanshi.game -c android.intent.category.LAUNCHER 1 || \
    adb shell am start -n com.wanshi.game/.MainActivity || true
  return 0
}

tap() { wait_device; adb shell input tap "$1" "$2" || true; sleep "${3:-2}"; return 0; }
swipe() { wait_device; adb shell input swipe "$1" "$2" "$3" "$4" "${5:-350}" || true; sleep "${6:-1}"; return 0; }

launch
sleep 12
shot 00-launch
dump_ui 00-launch

tap 540 2100 2
shot 01-after-dismiss
tap 540 1500 3
shot 02-enter-attempt-1
tap 540 1750 3
shot 03-enter-attempt-2
tap 540 1200 3
shot 04-center
tap 820 2100 3
shot 05-confirm-attempt
tap 540 2100 3
shot 06-confirm-center

swipe 220 1900 220 1600 600 2
shot 07-move-forward
swipe 700 1200 350 1200 400 2
shot 08-look-around
swipe 220 1900 420 1900 600 2
shot 09-move-side
tap 900 1750 2
shot 10-action-1
tap 900 1500 2
shot 11-action-2
tap 900 2000 2
shot 12-action-3
tap 980 180 2
shot 13-top-right
tap 100 180 2
shot 14-top-left
tap 270 2250 2
shot 15-bottom-tab-1
tap 540 2250 2
shot 16-bottom-tab-2
tap 810 2250 2
shot 17-bottom-tab-3

wait_device
adb shell input keyevent 4 || true; sleep 2
shot 18-back
launch
sleep 10
shot 19-relaunch
dump_ui 19-relaunch

wait_device
adb shell dumpsys activity activities > ci-artifacts/logs/activities.txt 2>/dev/null || true
adb shell dumpsys window windows > ci-artifacts/logs/windows.txt 2>/dev/null || true
save_logcat final || true
if grep -E "FATAL EXCEPTION|AndroidRuntime.*com.wanshi" ci-artifacts/logs/logcat.txt 2>/dev/null | head -20; then
  echo "::warning::Possible crash markers in logcat (see artifact)"
fi
ls -R ci-artifacts || true
COUNT=$(find ci-artifacts/screenshots -name '*.png' -size +5k | wc -l)
echo "screenshot_count=$COUNT"
if [ "$COUNT" -lt 5 ]; then
  echo "::error::Too few screenshots captured ($COUNT)"
  exit 1
fi
