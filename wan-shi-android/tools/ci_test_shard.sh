#!/usr/bin/env bash
# 单测分片 (batch5 D路): 按测试类名排序后取模分片, 每片生成 --tests 过滤。
# 用法 (在 wan-shi-android/ 下): bash tools/ci_test_shard.sh <shard> <total>
# 扫 app/src/test 下 .kt/.java: package声明 + 文件名=类名 (本仓惯例)。
# 已知局限 (日志明示, 不假装全覆盖): 一文件多顶层测试类只过滤到文件名类;
# 嵌套类随外层 --tests 一并跑 (Gradle行为)。分片类数打进日志供核对总数。
set -uo pipefail
SHARD="${1:?shard index}"; TOTAL="${2:?shard total}"
cd "$(dirname "$0")/.."
mapfile -t CLASSES < <(python3 - <<'PYEOF'
import os,re
out=[]
for root,_,files in os.walk("app/src/test"):
    for f in sorted(files):
        if f.endswith((".kt",".java")):
            src=open(os.path.join(root,f),encoding="utf-8",errors="ignore").read(4000)
            m=re.search(r'^\s*package\s+([\w.]+)',src,re.M)
            if m: out.append(m.group(1)+"."+os.path.splitext(f)[0])
print("\n".join(sorted(set(out))))
PYEOF
)
echo "test classes total=${#CLASSES[@]} shard=$SHARD/$TOTAL"
ARGS=()
for i in "${!CLASSES[@]}"; do
  if [ $((i % TOTAL)) -eq "$SHARD" ]; then ARGS+=(--tests "${CLASSES[$i]}"); fi
done
echo "shard classes=$(( ${#ARGS[@]} / 2 ))"
printf '  %s\n' "${ARGS[@]}" | grep -v '^  --tests$' || true
if [ "${#ARGS[@]}" -eq 0 ]; then
  echo "::warning::shard $SHARD has no test classes, skipping (total classes=${#CLASSES[@]})"
  exit 0
fi
exec gradle testDebugUnitTest --build-cache --parallel "${ARGS[@]}"
