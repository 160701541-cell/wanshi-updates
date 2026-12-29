#!/usr/bin/env bash
# 本地类型自查 (batch5 D路, 交前跑, 免等CI一轮):
#   bash wan-shi-android/tools/typecheck.sh [改动文件...]
# 两模式自动选:
#  A) 完整仓库 (wan-shi-android/settings.gradle.kts 存在): gradle
#     :app:compileDebugKotlin 快检 (只编译不打包不跑单测, 热缓存约1-3分钟)。
#     这是真类型检查, 以它为准。
#  B) 隔离备料 (只有 files/ 覆盖层, 无settings): kotlinc 定向编译文字版
#     文件集, 无 Compose/Android 依赖 -> unresolved reference 属预期噪音;
#     只对 非unresolved 的 error (语法/文件内类型/重定义) 报红退出。
#     局限: unresolved级联可能掩盖真类型错误, B模式绿 != 类型全对,
#     整合进仓后必须再跑A模式或CI compile。
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"   # 仓库根 (wan-shi-android的父级)
APP="$ROOT/wan-shi-android"
if [ -f "$APP/settings.gradle.kts" ] && command -v gradle >/dev/null 2>&1; then
  echo "== typecheck A: gradle :app:compileDebugKotlin =="
  [ -d "$HOME/workspace/toolchain/gradle-home" ] && \
    export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/workspace/toolchain/gradle-home}"
  cd "$APP" && exec gradle :app:compileDebugKotlin --build-cache --parallel
fi
echo "== typecheck B: kotlinc定向 (隔离备料, unresolved为预期噪音) =="
KOTLINC="${KOTLINC:-}"
[ -z "$KOTLINC" ] && [ -x "$HOME/workspace/toolchain/kotlinc/bin/kotlinc" ] && \
  KOTLINC="$HOME/workspace/toolchain/kotlinc/bin/kotlinc"
[ -z "$KOTLINC" ] && KOTLINC="$(command -v kotlinc || true)"
[ -z "$KOTLINC" ] && { echo "::error::kotlinc not found (set KOTLINC=)"; exit 2; }
[ -d "$HOME/workspace/toolchain/jdk17" ] && export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/toolchain/jdk17}"
SRC="$APP/app/src/main/java/com/wanshi/game"
if [ "$#" -gt 0 ]; then FILES=("$@"); else
  FILES=(
    "$SRC/settings/GameSettings.kt"
    "$SRC/text/TextWorld.kt" "$SRC/text/TextNpcGen.kt" "$SRC/text/TextPopulation.kt"
    "$SRC/text/TextLedger.kt" "$SRC/text/TextEvents.kt" "$SRC/text/TextCards.kt"
    "$SRC/text/TextIntent.kt" "$SRC/text/TextNpcReply.kt" "$SRC/text/TextSave.kt"
    "$SRC/text/TextContentUpdate.kt" "$SRC/text/InkBridge.kt" "$SRC/text/InkHost.kt"
    "$SRC/text/InkRouting.kt"
    "$SRC/ui/TextModeScreen.kt" "$SRC/ui/text/TextDesign.kt" "$SRC/ui/text/TextModels.kt"
    "$SRC/ui/text/TextComponents.kt" "$SRC/ui/text/TextDataAssembly.kt"
    "$SRC/ui/text/TextPagesMain.kt" "$SRC/ui/text/TextPagesDetail.kt"
    "$SRC/ui/text/TextPagesFlow.kt"
  )
fi
LOG="$(mktemp /tmp/typecheck-XXXXXX.log)"
"$KOTLINC" -J-Xmx1g "${FILES[@]}" -d /tmp/typecheck-out.jar >"$LOG" 2>&1
echo "kotlinc exit=$? log=$LOG"
# 分类 (2026-12-30 batch5实测: 1906 error中unresolved 1797, 其余109全是
# unresolved级联的 cannot infer/overload ambiguity/argument mismatch,
# 按"非unresolved即红"会假红): B模式只对硬错误报红——语法/重定义类,
# 这类不依赖外部符号、不会被级联伪造; 其余计cascade噪音只报数。
TOTAL=$(grep -c "error:" "$LOG" || true)
UNRES=$(grep "error:" "$LOG" | grep -c "unresolved reference" || true)
HARD_RE='error: (expecting|unexpected token|redeclaration|conflicting overloads|duplicate|illegal|syntax)'
HARD=$(grep -Ec "$HARD_RE" "$LOG" || true)
echo "errors total=$TOTAL unresolved(expected)=$UNRES cascade(expected)=$((TOTAL-UNRES-HARD)) hard=$HARD"
grep -E "$HARD_RE" "$LOG" | head -50 || true
if [ "$HARD" -gt 0 ]; then
  echo "::error::hard syntax/redeclaration errors present, fix before submit"
  exit 1
fi
echo "typecheck B: no hard errors (级联噪音不判类型, 真类型以A模式/CI为准)"
