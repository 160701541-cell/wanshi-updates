#!/usr/bin/env bash
# vfx-qi-v6.0 源码还原脚本（GitHub 上大文件以 xz+base64 分片入仓）
# 用法：bash restore.sh [输出目录]；默认输出到 ./restored/
set -euo pipefail
SRC="$(cd "$(dirname "$0")" && pwd)"
OUT="${1:-$SRC/restored}"
mkdir -p "$OUT"

cat "$SRC"/qi-v4.html.xz.b64.part* | base64 -d | xz -d > "$OUT/qi-v4.html"
echo "4ed36fa843a5351041c24e3c146ee7d0dccec79584bcebfeab65ec974cf2e3f2  $OUT/qi-v4.html" | sha256sum -c -

cat "$SRC"/vfx_pipeline.py.xz.b64.part* | base64 -d | xz -d > "$OUT/vfx_pipeline.py"
echo "47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4  $OUT/vfx_pipeline.py" | sha256sum -c -

base64 -d "$SRC/vfx_roots.json.xz.b64" | xz -d > "$OUT/vfx_roots.json"
echo "bb8bf6d40f367b06c7253acee3b40a2c23d2e47f84f317ac17de0f990898d8a5  $OUT/vfx_roots.json" | sha256sum -c -

echo "OK：模板/流水线/配置已还原并校验通过。"
echo "说明：模板为 preview/qi-v4.html 源文件；dist/qi-v4.html 由流水线 build 生成（v6.0 产物 sha256=930807bc7ced6b9268ffb03de7e8e53ff0b25249d6ced60a2847587d10a81e90）。"
echo "重建命令：python3 $OUT/vfx_pipeline.py build  （需按本地目录把 vfx_roots.json 放 config/、模板放 preview/）"
