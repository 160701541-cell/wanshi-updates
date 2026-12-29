#!/usr/bin/env bash
# Wanshi emulator acceptance — batch5 D路 CI提速版 (2026-12-30)
# 基线: 远端 main 9746d79e tools/emulator_acceptance.sh (396行/约40帧:
# 横屏HD-2D坐标点按轮次+菜单8项+底栏9项+relaunch+clean-hud)。
# 本版: 文字版竖屏只截关键5页, 去掉全部无关点按轮次:
#   01 文字主屏(P05) -> 02 人物账本(P08) -> 03 对话(P06)
#   -> 04 舆图(P10) -> 05 设置(P18)
# 导航只按 contentDescription 真入口点 (标记源: batch5 TextModeScreen
# 主导航-<title>/TextComponents 打开设置/人物-<name>/分段-<label>/
# 对话通道-/自由输入/选项-开始对话), 禁写死坐标点页面入口;
# 唯一坐标操作是竖屏上滑找折叠下入口 (开始对话在详情页滚动区下方)。
# hud gate 适配文字竖屏: 旧标记 摇杆/打开大地图 (HD-2D) 换为
# 主导航-世界 + 打开设置; 轮次 6->4, 脚本deadline 1500s->420s,
# adb单操作timeout 60s->20s, install 300s->180s。
# 前提: textModeEnabled 默认true、showTitle 默认false (batch5源码),
# 全新安装直达文字主屏; 若整合层改默认进标题页, gate会早失败留dump,
# 不要在此加标题页点按轮次充数, 先改默认或加debug extra直达。
set -uo pipefail
mkdir -p ci-artifacts/screenshots ci-artifacts/logs
SCRIPT_START=$(date +%s)
SCRIPT_DEADLINE_S="${SCRIPT_DEADLINE_S:-420}"
elapsed() { echo $(( $(date +%s) - SCRIPT_START )); }
stamp() { echo "[t+$(elapsed)s] $*"; }
ADB_BIN="$(command -v adb || echo adb)"
adb() { timeout "${ADB_TIMEOUT:-20}" "$ADB_BIN" "$@"; }
APK="${APK_PATH:-wan-shi-android/app/build/outputs/apk/debug/app-debug.apk}"
FAIL=0

save_logcat() {
  timeout 15 adb logcat -d > "ci-artifacts/logs/logcat-${1:-latest}.txt" 2>/dev/null || true
  cp "ci-artifacts/logs/logcat-${1:-latest}.txt" ci-artifacts/logs/logcat.txt 2>/dev/null || true
}
check_deadline() {
  if [ "$(elapsed)" -gt "$SCRIPT_DEADLINE_S" ]; then
    echo "::error::script deadline ${SCRIPT_DEADLINE_S}s exceeded at $1; exiting so artifacts upload"
    save_logcat "deadline-$1" || true
    ls -R ci-artifacts || true
    exit 1
  fi
}
wait_device() {
  for i in 1 2 3; do
    [ "$(timeout 10 adb get-state 2>/dev/null || echo offline)" = "device" ] && return 0
    echo "::warning::adb offline, wait $i/3"
    timeout 10 adb wait-for-device 2>/dev/null || true
    sleep 3
  done
  return 0
}
dump_ui() { # $1=name -> ci-artifacts/logs/$1.xml
  wait_device
  adb shell uiautomator dump "/sdcard/$1.xml" >/dev/null 2>&1 || true
  adb pull "/sdcard/$1.xml" "ci-artifacts/logs/$1.xml" >/dev/null 2>&1 || true
}
dump_descs() {
  dump_ui "$1"
  echo "=== content-desc dump: $1 ==="
  python3 - "ci-artifacts/logs/$1.xml" <<'PYEOF' || echo "::warning::cannot parse $1.xml"
import re,sys,collections
try: data=open(sys.argv[1],encoding="utf-8",errors="ignore").read()
except Exception as e: print(f"dump unreadable: {e}"); sys.exit(1)
descs=[d for d in re.findall(r'content-desc="([^"]*)"',data) if d]
for d,c in sorted(collections.Counter(descs).items()): print(f"desc x{c}: {d}")
print(f"desc total={len(descs)} distinct={len(set(descs))}")
PYEOF
}
# 按desc精确($2=exact)或前缀($2=prefix)找中心; $3=1允许竖屏上滑重试一次
tap_desc() {
  desc="$1"; mode="${2:-exact}"; allow_swipe="${3:-0}"
  for attempt in 1 2; do
    dump_ui tap_desc
    coords=$(python3 - "$desc" "$mode" <<'PYEOF'
import re,sys
try: data=open("ci-artifacts/logs/tap_desc.xml",encoding="utf-8",errors="ignore").read()
except Exception: sys.exit(1)
pat = re.escape(sys.argv[1]) if sys.argv[2]=="exact" else re.escape(sys.argv[1])+r'[^"]*'
m=re.search(r'content-desc="'+pat+r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',data)
if not m: sys.exit(1)
x1,y1,x2,y2=map(int,m.groups())
if not (0<=x1<1080 and 0<=y1<2400): sys.exit(1)  # 竖屏1080x2400界内才点
print((x1+x2)//2,(y1+y2)//2)
PYEOF
)
    if [ -n "$coords" ]; then
      echo "tap_desc [$mode] $desc -> $coords"
      adb shell input tap $coords || true; sleep 2; return 0
    fi
    if [ "$attempt" = "1" ] && [ "$allow_swipe" = "1" ]; then
      adb shell input swipe 540 1800 540 900 400 || true; sleep 2
    else break; fi
  done
  echo "::error::tap_desc not found [$mode]: $desc"
  return 1
}
dismiss_dialogs() { # 系统弹窗按文本点掉, 最多2轮 (旧版3轮x多处调用)
  for round in 1 2; do
    dump_ui "dismiss-$round"
    coords=$(python3 - "ci-artifacts/logs/dismiss-$round.xml" <<'PYEOF'
import re,sys
try: data=open(sys.argv[1],encoding="utf-8",errors="ignore").read()
except Exception: sys.exit(0)
for label in ("Got it","Wait","稍后再说","跳过此版本"):
    m=re.search(r'text="'+re.escape(label)+r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',data)
    if m:
        x1,y1,x2,y2=map(int,m.groups()); print((x1+x2)//2,(y1+y2)//2); break
PYEOF
)
    [ -z "$coords" ] && return 0
    echo "dismiss dialog tap $coords"
    adb shell input tap $coords || true; sleep 2
  done
}
shot() { # $1=name $2=标记正则(在dump的desc/text里须命中, 否则记FAIL不放水)
  name="$1"; marker="$2"
  stamp "shot $name"
  check_deadline "shot-$name"
  dump_ui "$name"
  if ! grep -Eq "$marker" "ci-artifacts/logs/$name.xml" 2>/dev/null; then
    echo "::error::$name marker not found: $marker (dump retained)"
    dump_descs "$name-missing"
    name="$name-missing"; FAIL=1
  fi
  wait_device
  adb exec-out screencap -p > "ci-artifacts/screenshots/${name}.png" 2>/dev/null || true
  if [ ! -s "ci-artifacts/screenshots/${name}.png" ]; then
    adb shell screencap -p "/sdcard/${name}.png" || true
    adb pull "/sdcard/${name}.png" "ci-artifacts/screenshots/${name}.png" || true
  fi
  # diag sidecar 照旧抓; 文字模式是否写diag-frame未证实, 缺失只warning
  # (旧版硬门; 整合层证实文字模式也写diag后再恢复硬门, 见README-CI-BATCH5-D)
  adb exec-out run-as com.wanshi.game cat files/diag-frame.txt \
      > "ci-artifacts/screenshots/${name}.diag.txt" 2>/dev/null || true
  [ -s "ci-artifacts/screenshots/${name}.diag.txt" ] || \
    echo "::warning::$name diag sidecar empty (text mode, not gated)"
  ls -lh "ci-artifacts/screenshots/${name}.png" || true
}

# ---- install + launch ----
wait_device
stamp "adb sanity: $($ADB_BIN devices 2>&1 | tr '\n' ' ')"
adb shell getprop sys.boot_completed >/dev/null || { echo "::error::adb sanity failed"; save_logcat adb-sanity-fail; exit 1; }
adb shell wm size 1080x2400 || true
adb shell wm density 420 || true
adb shell settings put system accelerometer_rotation 0 || true
adb shell settings put system user_rotation 0 || true
ls -lh "$APK" || { echo "::error::APK not found: $APK"; exit 1; }
ADB_TIMEOUT=180 adb install -r -t "$APK" || { wait_device; ADB_TIMEOUT=180 adb install -r -t "$APK"; } || {
  echo "::error::APK install failed twice"; save_logcat install-fail; exit 1; }
stamp "APK installed"
adb shell dumpsys package com.wanshi.game 2>/dev/null | grep -E "versionCode|versionName" | head -4 || true
adb shell am force-stop com.wanshi.game || true
adb shell am start -n com.wanshi.game/.MainActivity || true

# ---- hud gate (文字竖屏标记, 轮询代替固定sleep12) ----
HUD_GATE_MAX="${HUD_GATE_MAX:-4}"
round=1
while [ "$round" -le "$HUD_GATE_MAX" ]; do
  stamp "text hud gate round $round/$HUD_GATE_MAX"
  check_deadline "hud-gate-$round"
  sleep 4
  dismiss_dialogs
  dump_descs "pre-home-$round"
  if grep -q 'content-desc="主导航-世界"' "ci-artifacts/logs/pre-home-$round.xml" 2>/dev/null \
     && grep -q 'content-desc="打开设置"' "ci-artifacts/logs/pre-home-$round.xml" 2>/dev/null; then
    echo "text hud gate: portrait markers found round $round/$HUD_GATE_MAX"
    break
  fi
  echo "::warning::text hud gate: markers missing round $round/$HUD_GATE_MAX"
  if [ "$round" -eq "$HUD_GATE_MAX" ]; then
    echo "::error::text hud gate failed after $HUD_GATE_MAX rounds; early fail, dump retained"
    shot "00-text-home" 'content-desc="主导航-世界"'
    save_logcat hud-gate-fail
    exit 1
  fi
  round=$((round + 1))
done

# ---- 关键5页 (顺序按最短导航路径, 非任务列举序) ----
shot "01-text-home" 'content-desc="主导航-世界"'
# 人物账本: 主导航-人物 -> 第一个 人物-<name> -> P08详情(人际账本分段)
if tap_desc "主导航-人物" && tap_desc "人物-" prefix 1; then
  shot "02-person-ledger" 'content-desc="分段-人际账本"|content-desc="账本-'
else
  shot "02-person-ledger" 'content-desc="分段-人际账本"'
fi
# 对话: 详情页 选项-开始对话 (滚动区下方, 允许上滑重试)
if tap_desc "选项-开始对话" prefix 1; then
  shot "03-dialogue" 'content-desc="对话通道-|content-desc="自由输入"'
else
  shot "03-dialogue" 'content-desc="对话通道-'
fi
adb shell input keyevent 4 || true; sleep 2   # 回详情/列表, 主导航恒在
# 舆图
if tap_desc "主导航-舆图"; then
  shot "04-map" 'content-desc="分段-当前一带"|content-desc="舆图地点-'
else
  shot "04-map" 'content-desc="分段-当前一带"'
fi
# 设置: 状态行齿轮 打开设置 -> P18 (竖屏分段-画面)
if tap_desc "打开设置"; then
  shot "05-settings" 'content-desc="分段-画面"'
else
  shot "05-settings" 'content-desc="分段-画面"'
fi

save_logcat final || true
if grep -E "FATAL EXCEPTION|AndroidRuntime.*com.wanshi" ci-artifacts/logs/logcat.txt 2>/dev/null | head -20; then
  echo "::warning::Possible crash markers in logcat (see artifact)"
fi
ls -R ci-artifacts || true
COUNT=$(find ci-artifacts/screenshots -name '*.png' -size +5k | wc -l)
echo "screenshot_count=$COUNT expected=5 elapsed=$(elapsed)s"
# COUNT门: 恰5帧且无 *-missing, 少一帧/标记缺一页整批不过 (不容忍抖动放水)
if ls ci-artifacts/screenshots/*-missing.png >/dev/null 2>&1; then
  echo "::error::missing page frames present"; exit 1
fi
if [ "$COUNT" -ne 5 ] || [ "$FAIL" -ne 0 ]; then
  echo "::error::5-page gate failed count=$COUNT fail=$FAIL"; exit 1
fi
stamp "5-page portrait acceptance done"
