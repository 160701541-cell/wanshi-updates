#!/usr/bin/env bash
# Wanshi emulator auto-player + screenshots.
# Run from repo root by wanshi-emulator-acceptance.yml after emulator boot.
# No set -e: adb device may go offline after app launch; every adb op is
# tolerant and we wait/reconnect instead of aborting the whole run.
set -uo pipefail
mkdir -p ci-artifacts/screenshots ci-artifacts/logs
# hud-gate-timeout fix (2026-12-29 v0.4.50 run 52539709377: 45min job timeout,
# annotations stuck hud gate round 1/6->2/6, no artifact): every adb op now
# has a hard timeout (uiautomator dump/input/screencap previously unbounded and
# can hang for minutes on swiftshader when the app main thread is saturated),
# the script self-terminates before the 45min job timeout so the always()
# artifact upload still runs, and each stage logs elapsed time.
SCRIPT_START=$(date +%s)
SCRIPT_DEADLINE_S="${SCRIPT_DEADLINE_S:-1500}"
elapsed() { echo $(( $(date +%s) - SCRIPT_START )); }
stamp() { echo "[t+$(elapsed)s] $*"; }
ADB_BIN="$(command -v adb || echo adb)"
adb() { timeout "${ADB_TIMEOUT:-60}" "$ADB_BIN" "$@"; }
check_deadline() {
  if [ "$(elapsed)" -gt "$SCRIPT_DEADLINE_S" ]; then
    echo "::error::script deadline ${SCRIPT_DEADLINE_S}s exceeded at $1; exiting so artifacts upload"
    save_logcat "deadline-$1" || true
    ls -R ci-artifacts || true
    exit 1
  fi
}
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
stamp "adb sanity: $($ADB_BIN devices 2>&1 | tr '\n' ' ')"
if ! adb shell getprop sys.boot_completed; then
  echo "::error::adb sanity failed: cannot talk to emulator; early fail"
  save_logcat "adb-sanity-fail" || true
  exit 1
fi
adb shell wm size 1080x2400 || true
adb shell wm density 420 || true

ADB_TIMEOUT=300 adb install -r -t "$APK" || { wait_device; ADB_TIMEOUT=300 adb install -r -t "$APK"; } || {
  echo "::error::APK install failed twice; early fail with logcat"
  save_logcat "install-fail" || true
  exit 1
}
stamp "APK installed"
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
  stamp "shot $name"
  check_deadline "shot-$name"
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
  # per-shot full logcat dump removed: 40 shots x up-to-20s timeouts starved
  # the hud gate; logcat is saved on gate failure / deadline / final instead.
  if [ "${SHOT_LOGCAT:-0}" = "1" ]; then save_logcat "$name" || true; fi
  return 0
}

dump_ui() {
  name="$1"
  wait_device
  adb shell uiautomator dump "/sdcard/${name}.xml" >/dev/null 2>&1 || true
  adb pull "/sdcard/${name}.xml" "ci-artifacts/logs/${name}.xml" >/dev/null 2>&1 || true
  return 0
}

# emu-gate 0015-1: dump 并把全部非空 content-desc 打进日志，下次失败只看日志判读三因
# (未进 HUD / 模式藏菜单 / semantics 未进 dump)；xml 留 ci-artifacts/logs/ 随 artifact 上传。
dump_descs() {
  name="$1"
  dump_ui "$name"
  echo "=== content-desc dump: $name (ci-artifacts/logs/${name}.xml) ==="
  python3 - "ci-artifacts/logs/${name}.xml" <<'PYEOF_DESC' || echo "::warning::dump_descs: cannot parse ci-artifacts/logs/${name}.xml"
import re,sys,collections
try: data=open(sys.argv[1],encoding="utf-8",errors="ignore").read()
except Exception as e: print(f"dump unreadable: {e}"); sys.exit(1)
descs=[d for d in re.findall(r'content-desc="([^"]*)"',data) if d]
for d,c in sorted(collections.Counter(descs).items()):
    print(f"desc x{c}: {d}")
print(f"desc total={len(descs)} distinct={len(set(descs))}")
PYEOF_DESC
  echo "=== end content-desc dump: $name ==="
}

# emu-gate 0015-2: HUD 状态门。菜单环前先证明已进 LIFE HUD，
# 标记 = 摇杆 或 打开大地图 任一 desc。未见：dismiss_dialogs + Back + 等待重试，
# 上限 HUD_GATE_MAX 轮（默认 6，env 可覆盖）；仍不见早失败 exit 1 保留 dump+截图+logcat，
# 不再让菜单 8 项 + 底栏 9 项级联全灭白跑。
HUD_GATE_MAX="${HUD_GATE_MAX:-6}"
wait_hud_gate() {
  round=1
  while [ "$round" -le "$HUD_GATE_MAX" ]; do
    stamp "hud gate round $round/$HUD_GATE_MAX"
    check_deadline "hud-gate-$round"
    dump_descs "pre-menu-$round"
    if grep -q 'content-desc="摇杆"\|content-desc="打开大地图"' \
        "ci-artifacts/logs/pre-menu-$round.xml" 2>/dev/null; then
      echo "hud gate: HUD marker found round $round/$HUD_GATE_MAX"
      cp "ci-artifacts/logs/pre-menu-$round.xml" ci-artifacts/logs/pre-menu.xml || true
      return 0
    fi
    echo "::warning::hud gate: no HUD marker round $round/$HUD_GATE_MAX"
    if [ "$round" -eq "$HUD_GATE_MAX" ]; then break; fi
    if [ "$round" -eq 3 ]; then
      # recovery: Back may have exited the app or a dialog loop may own the
      # top window (dump then shows only the dialog, no HUD markers).
      stamp "hud gate: relaunch recovery"
      launch; sleep 12; dismiss_dialogs; shot "14a-hud-gate-relaunch" || true
    fi
    dismiss_dialogs
    adb shell input keyevent 4 || true; sleep 2
    dismiss_dialogs
    sleep 3
    round=$((round + 1))
  done
  echo "::error::hud gate: HUD marker not found after $HUD_GATE_MAX rounds; early fail, pre-menu dump retained"
  shot "14b-pre-menu-hud-missing" || true
  save_logcat "pre-menu-hud-missing" || true
  ls -lh ci-artifacts/logs/pre-menu-*.xml 2>/dev/null || true
  exit 1
}

launch() {
  wait_device
  adb shell am force-stop com.wanshi.game || true
  sleep 1
  adb shell monkey -p com.wanshi.game -c android.intent.category.LAUNCHER 1 || \
    adb shell am start -n com.wanshi.game/.MainActivity || true
  return 0
}

# hud C: 干净帧启动 (monkey 带不了 extra, 必须 am start --ez; 调试帧用普通 launch, 两帧分两次 launch)
launch_clean() {
  wait_device
  adb shell am force-stop com.wanshi.game || true
  sleep 1
  adb shell am start -n com.wanshi.game/.MainActivity --ez wanshi_clean_hud true || true
  return 0
}

# hud C: 按 contentDescription 定位真实入口 (复用 dismiss_dialogs 的 dump+bounds 先例, 禁写死坐标)
# 找不到返回非零, 调用方拍 *-missing 帧, COUNT 门见 missing 即不过
tap_desc() {
  desc="$1"
  # emu-gate 0015-3: $2=1 才允许面板上滑重试（仅菜单已开点面板内 tab-* 时传），
  # 菜单未开上滑只会拖动世界污染现场，默认禁用。
  allow_swipe="${2:-0}"
  wait_device
  adb shell uiautomator dump /sdcard/tap_desc.xml >/dev/null 2>&1 || true
  adb pull /sdcard/tap_desc.xml ci-artifacts/logs/tap_desc.xml >/dev/null 2>&1 || true
  coords=$(python3 - "$desc" <<'PYEOF2'
import re,sys
try: data=open("ci-artifacts/logs/tap_desc.xml",encoding="utf-8",errors="ignore").read()
except Exception: sys.exit(1)
m=re.search(r'content-desc="'+re.escape(sys.argv[1])+r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',data)
if not m: sys.exit(1)
x1,y1,x2,y2=map(int,m.groups()); print((x1+x2)//2,(y1+y2)//2)
PYEOF2
)
  if [ -z "$coords" ] && [ "$allow_swipe" = "1" ]; then
    # 菜单面板限高 verticalScroll: QUEST/COMBAT/SETTINGS 在折叠下不在 dump 里,
    # 在面板区上滑后重试一次 (真入口仍按 desc 定位, 禁写死坐标点项)
    adb shell input swipe 2100 820 2100 320 400 || true; sleep 2
    adb shell uiautomator dump /sdcard/tap_desc.xml >/dev/null 2>&1 || true
    adb pull /sdcard/tap_desc.xml ci-artifacts/logs/tap_desc.xml >/dev/null 2>&1 || true
    coords=$(python3 - "$desc" <<'PYEOF3'
import re,sys
try: data=open("ci-artifacts/logs/tap_desc.xml",encoding="utf-8",errors="ignore").read()
except Exception: sys.exit(1)
m=re.search(r'content-desc="'+re.escape(sys.argv[1])+r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',data)
if not m: sys.exit(1)
x1,y1,x2,y2=map(int,m.groups())
if not (0<=x1<2400 and 0<=y1<1080): sys.exit(1)
print((x1+x2)//2,(y1+y2)//2)
PYEOF3
)
  fi
  if [ -z "$coords" ] && [ "$allow_swipe" != "1" ]; then
    echo "tap_desc: swipe retry disabled (menu not open): $desc"
  fi
  if [ -z "$coords" ]; then echo "::error::tap_desc not found: $desc"; return 1; fi
  echo "tap_desc $desc -> $coords"
  adb shell input tap $coords || true; sleep 2
  return 0
}

tap() { wait_device; adb shell input tap "$1" "$2" || true; sleep "${3:-2}"; return 0; }
swipe() { wait_device; adb shell input swipe "$1" "$2" "$3" "$4" "${5:-350}" || true; sleep "${6:-1}"; return 0; }

# 2026-12-18 修复：#42 截图全程被全屏提示 Got it + Pixel Launcher ANR Wait
# + 游戏更新弹窗稍后再说三层挡住，旧脚本竖屏坐标(540,2100)在横屏2400x1080
# 全部点空。改为 dump UI 按文本找按钮中心逐个点掉，最多6轮。
dismiss_dialogs() {
  for round in 1 2 3; do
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
dump_descs 00-launch
stamp "early hud probe done (marker presence in dump above distinguishes never-entered-HUD from later taps leaving HUD)"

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
# hud C: 页签真实入口 (旧 y=1010 假坐标三帧作废, LIFE 页无底栏点空充数)
# 菜单 8 项逐项: 开菜单 -> tap tab-<name> -> 帧; 回 LIFE 靠底栏 tab-LIFE
# emu-gate 0015: 先过 HUD 门并打印 pre-menu 全部 desc 再进菜单环，门不过已早失败保留 dump。
wait_hud_gate
dump_descs pre-menu
for tab in WORLD PEOPLE BAG JOURNAL CHARACTER QUEST COMBAT SETTINGS; do
  if tap_desc "打开功能菜单（地图/角色/行囊/纪事/设置）" && tap_desc "tab-$tab" 1; then
    shot "15-menu-tab-$tab"
  else
    dump_descs "menu-missing-$tab"
    shot "15-menu-tab-$tab-missing"
  fi
  tap_desc "tab-LIFE" || true
done
shot 16-menu-back-life
# 底栏九页逐项 (先经菜单进 WORLD 使底栏出现, 再逐项点底栏, 最后回 LIFE)
# LIFE 必须排最后: LIFE 首屏按设计无底栏 (MainActivity bottomBar
# selectedTab==LIFE && !showLifeDetail 时 return@Scaffold), 先点 LIFE
# 底栏即消失, 其余八页 tab-* 全部 tap_desc not found (#507 实证:
# 17-bottom-tab-LIFE 存在、其余八页 *-missing)。九页仍逐项真点,
# *-missing 门不变, 不是放水。
tap_desc "打开功能菜单（地图/角色/行囊/纪事/设置）" || true
tap_desc "tab-WORLD" || true
for tab in WORLD PEOPLE BAG JOURNAL CHARACTER QUEST COMBAT SETTINGS LIFE; do
  if tap_desc "tab-$tab"; then
    shot "17-bottom-tab-$tab"
  else
    shot "17-bottom-tab-$tab-missing"
  fi
done
# 环末已在 LIFE 首屏 (无底栏), 不再 tap tab-LIFE 制造假 not-found 日志。
shot 18-bottom-back-life

wait_device
adb shell input keyevent 4 || true; sleep 2
shot 18b-back
launch
sleep 10
dismiss_dialogs
shot 19-relaunch
dump_ui 19-relaunch
# diag 71 保留位: 浮层可读性特写 (frame-number-1010, diag 落仓后启用)
shot 71-diag-overlay
# hud C: 干净帧 (cleanHud extra 启动, 与 71 调试浮层帧对照; 帧率/触摸反馈应消失)
launch_clean
sleep 10
dismiss_dialogs
shot 23-clean-hud
dump_ui 23-clean-hud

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
# hud C COUNT 门: 启用集 EXPECTED 帧 (推导见 hud-stage-c README), 容忍 3 帧设备抖动;
# 任一 *-missing 帧 = 页签入口点不到, 整批不过 (frame-number 规则 5/6)
EXPECTED=40
if ls ci-artifacts/screenshots/*-missing.png >/dev/null 2>&1; then
  echo "::error::missing tab entry frames present"
  exit 1
fi
if [ "$COUNT" -lt $((EXPECTED - 3)) ]; then
  echo "::error::Too few screenshots captured ($COUNT < $((EXPECTED - 3)))"
  exit 1
fi
