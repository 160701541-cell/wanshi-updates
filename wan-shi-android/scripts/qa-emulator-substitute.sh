#!/usr/bin/env bash
# 《万世》交付前模拟器替代验收：Robolectric 真实渲染 + 自动点按 + 六页截图。
# 用法：在 wan-shi-android 目录下执行，或传入项目目录为第一个参数。
set -euo pipefail
PROJECT_DIR="${1:-$(cd "$(dirname "$0")/.." && pwd)}"
OUT_DIR="${WANSHI_QA_OUT:-$HOME/workspace/your_files/qa/emulator-substitute}"
mkdir -p "$OUT_DIR" "$HOME/workspace/qa-emulator-substitute/tmp"
export WANSHI_QA_TMP="$HOME/workspace/qa-emulator-substitute/tmp"
export TMPDIR="$WANSHI_QA_TMP"
cd "$PROJECT_DIR"
# 本机工具链（云端 VM）：JDK17 + Gradle 8.9 + IPv4 栈（见开发状态文档）。
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/toolchain/jdk17}"
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:--Djava.net.preferIPv4Stack=true}"
GRADLE="${GRADLE:-$HOME/workspace/toolchain/gradle/gradle-8.9/bin/gradle}"
WANSHI_QA_OUT="$OUT_DIR" "$GRADLE" :app:testDebugUnitTest \
  --tests "*EmulatorSubstituteQaTest*" --max-workers=1 \
  --console=plain
echo "QA 截图输出：$OUT_DIR"
ls -1 "$OUT_DIR"
