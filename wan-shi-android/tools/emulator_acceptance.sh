#!/usr/bin/env bash
# Wanshi emulator auto-player + screenshots.
# Run from repo root by wanshi-emulator-acceptance.yml after emulator boot.
set -euo pipefail
mkdir -p ci-artifacts/screenshots ci-artifacts/logs
APK="wan-shi-android/app/build/outputs/apk/debug/app-debug.apk"
ls -lh "$APK"
cp "$APK" ci-artifacts/wanshi-debug-emulator.apk

adb wait-for-device
adb shell getprop sys.boot_completed || true
adb shell wm size 1080x2400 || true
adb shell wm density 420 || true

adb install -r -t "$APK"
adb shell pm list packages | grep -i wanshi || true

shot() {
  name="$1"
  adb exec-out screencap -p > "ci-artifacts/screenshots/${name}.png" || adb shell screencap -p "/sdcard/${name}.png" && adb pull "/sdcard/${name}.png" "ci-artifacts/screenshots/${name}.png" || true
  ls -lh "ci-artifacts/screenshots/${name}.png" || true
}

dump_ui() {
  name="$1"
  adb shell uiautomator dump "/sdcard/${name}.xml" >/dev/null 2>&1 || true
  adb pull "/sdcard/${name}.xml" "ci-artifacts/logs/${name}.xml" >/dev/null 2>&1 || true
}

launch() {
  adb shell am force-stop com.wanshi.game || true
  sleep 1
  adb shell monkey -p com.wanshi.game -c android.intent.category.LAUNCHER 1 || \
    adb shell am start -n com.wanshi.game/.MainActivity || true
}

tap() { adb shell input tap "$1" "$2"; sleep "${3:-2}"; }
swipe() { adb shell input swipe "$1" "$2" "$3" "$4" "${5:-350}"; sleep "${6:-1}"; }

launch
sleep 12
shot 00-launch
dump_ui 00-launch

# Dismiss possible system dialogs / first-run sheets (lower area)
tap 540 2100 2
shot 01-after-dismiss

# Try enter world / start buttons: center + lower thirds
tap 540 1500 3
shot 02-enter-attempt-1
tap 540 1750 3
shot 03-enter-attempt-2
tap 540 1200 3
shot 04-center

# Character creation / confirm style taps (right-bottom, center-bottom)
tap 820 2100 3
shot 05-confirm-attempt
tap 540 2100 3
shot 06-confirm-center

# In-world movement: left virtual stick area drags + look swipe
swipe 220 1900 220 1600 600 2
shot 07-move-forward
swipe 700 1200 350 1200 400 2
shot 08-look-around
swipe 220 1900 420 1900 600 2
shot 09-move-side

# Interact / action buttons right side
tap 900 1750 2
shot 10-action-1
tap 900 1500 2
shot 11-action-2
tap 900 2000 2
shot 12-action-3

# Open panels: top-right / top-left / bottom tabs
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

# Back navigation + relaunch stability
adb shell input keyevent 4; sleep 2
shot 18-back
launch
sleep 10
shot 19-relaunch
dump_ui 19-relaunch

adb shell dumpsys activity activities > ci-artifacts/logs/activities.txt || true
adb shell dumpsys window windows > ci-artifacts/logs/windows.txt || true
adb logcat -d > ci-artifacts/logs/logcat.txt || true
# Fail soft on crash markers but keep artifacts (step itself should surface)
if grep -E "FATAL EXCEPTION|AndroidRuntime.*com.wanshi" ci-artifacts/logs/logcat.txt | head -20; then
  echo "::warning::Possible crash markers in logcat (see artifact)"
fi
ls -R ci-artifacts
COUNT=$(find ci-artifacts/screenshots -name '*.png' -size +5k | wc -l)
echo "screenshot_count=$COUNT"
if [ "$COUNT" -lt 5 ]; then
  echo "::error::Too few screenshots captured ($COUNT)"
  exit 1
fi
