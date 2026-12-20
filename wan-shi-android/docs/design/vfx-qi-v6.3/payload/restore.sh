#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p restored
# qi-v4.html: 10 part(s)
cat qi-v4.html.xz.b64.part01 qi-v4.html.xz.b64.part02 qi-v4.html.xz.b64.part03 qi-v4.html.xz.b64.part04 qi-v4.html.xz.b64.part05 qi-v4.html.xz.b64.part06 qi-v4.html.xz.b64.part07 qi-v4.html.xz.b64.part08 qi-v4.html.xz.b64.part09 qi-v4.html.xz.b64.part10 | base64 -d | xz -d > restored/qi-v4.html
# vfx_pipeline.py: 2 part(s)
cat vfx_pipeline.py.xz.b64.part01 vfx_pipeline.py.xz.b64.part02 | base64 -d | xz -d > restored/vfx_pipeline.py
# vfx_roots.json: 1 part(s)
cat vfx_roots.json.xz.b64.part01 | base64 -d | xz -d > restored/vfx_roots.json
sha256sum -c SHA256SUMS
