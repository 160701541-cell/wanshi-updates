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

# diag 验收模式开启 (install 后首 launch 前写 wanshi-debug diagFrame=1;
# 已有 weather/hour 等键时合并增键不覆盖; launch 的 force-stop 不清 prefs,
# 19-relaunch 自动带 diagMode 正好验 restored 对照)
adb shell run-as com.wanshi.game sh -c '
  mkdir -p shared_prefs
  f=shared_prefs/wanshi-debug.xml
  if [ -f "$f" ] && grep -q diagFrame "$f"; then exit 0; fi
  if [ -f "$f" ]; then
    sed -i "s|</map>|<string name=\"diagFrame\">1</string></map>|" "$f"
  else
    printf "%s\n" "<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>" "<map><string name=\"diagFrame\">1</string></map>" > "$f"
  fi' || true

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
  # diag sidecar 同帧配对 (顺序 png->diag.txt->logcat 同帧窗口):
  # 主路 pull 应用内原子文件, 兜底 logcat 最近一行 WS-DIAG。
  adb exec-out run-as com.wanshi.game cat files/diag-frame.txt \
      > "ci-artifacts/screenshots/${name}.diag.txt" 2>/dev/null || true
  if [ ! -s "ci-artifacts/screenshots/${name}.diag.txt" ]; then
    adb logcat -d -s WS-DIAG 2>/dev/null | tail -1 \
        > "ci-artifacts/screenshots/${name}.diag.txt" || true
  fi
  ls -lh "ci-artifacts/screenshots/${name}.diag.txt" || true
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
# 视角俯仰验收(2026-12-18真机判定不能往头顶看): 右半屏上滑两划到仰望极限看头顶天空,
# 再下滑两划到俯视,截图对照天空/地面占比判读
swipe 1600 850 1600 200 500 2
swipe 1600 850 1600 200 500 2
shot 08b-look-up-sky
swipe 1600 200 1600 850 500 2
swipe 1600 200 1600 850 500 2
shot 08c-look-down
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
# diag 71 保留位: 浮层可读性特写 (frame-number-1010, diag 落仓后启用)
shot 71-diag-overlay

wait_device
adb shell dumpsys activity activities > ci-artifacts/logs/activities.txt 2>/dev/null || true
adb shell dumpsys window windows > ci-artifacts/logs/windows.txt 2>/dev/null || true
save_logcat final || true
if grep -E "FATAL EXCEPTION|AndroidRuntime.*com.wanshi" ci-artifacts/logs/logcat.txt 2>/dev/null | head -20; then
  echo "::warning::Possible crash markers in logcat (see artifact)"
fi
ls -R ci-artifacts || true
# diag 完整性门: 每 png 须有非空同名 .diag.txt, 缺一整批打回 (不只 warning)
DIAG_MISSING=0
for png in ci-artifacts/screenshots/*.png; do
  if [ ! -s "${png%.png}.diag.txt" ]; then
    echo "::error::missing diag sidecar for $png"
    DIAG_MISSING=1
  fi
done
if [ "$DIAG_MISSING" -ne 0 ]; then exit 1; fi
COUNT=$(find ci-artifacts/screenshots -name '*.png' -size +5k | wc -l)
echo "screenshot_count=$COUNT"
if [ "$COUNT" -lt 5 ]; then
  echo "::error::Too few screenshots captured ($COUNT)"
  exit 1
fi
