# vfx-qi-v6.3 payload 还原说明

## 一键还原

```bash
cd wan-shi-android/docs/design/vfx-qi-v6.3/payload
bash restore.sh
# 输出 restored/{qi-v4.html,vfx_pipeline.py,vfx_roots.json} 并自动执行 sha256sum -c SHA256SUMS
```

本地实测（`/tmp/v63_restore_test`）与从远端 `main` raw 拉取 15 个分片后的 `/tmp/v63_remote_test` 均实测：15 片 `cmp` 全部一致，`bash restore.sh` 3 项 `OK`，且 `cmp` 与本地工作文件逐字节一致。

## 目标文件 SHA-256

| 文件 | 字节 | SHA-256 |
|---|---:|---|
| restored/qi-v4.html | 149939 | d25b6730a6f7df75923a29707bc04ce25bd27f0bf185d080668f0cc5265dbec6 |
| restored/vfx_pipeline.py | 32462 | 1add7dc31feb07e8e997e5f76b7410506235d0e6362d1661dbd061138829bc3b |
| restored/vfx_roots.json | 5994 | 1beac7c63c3f39a6d00b4e453ba0dc989837907f5dbaa7b7af7ab295a844b107 |

> 注：模板为 v6.3（`uHit3` 碎石层 + 地环 `ra = 0.14 * sin(t * 0.24)` 摆动修复）；配置 8 roots / 5 tiers / 53 tune（新增 `hitDebrisK: 1.0`）；流水线含 `hitseq` 五联与等待时间修复，`hitseq` docstring 与 `report` 表头已同步为「五联」（该文字修正不改模板/配置/构建产物）。构建产物 `dist/qi-v4.html` 153048 B，sha256 `4db45713ba4a1f44093c1fde13dd747001a22eda467e59f3fcd96ec91c31ac14`，由 `python3 tools/vfx_pipeline.py build` 生成、未入 payload（可本地还原后重建）。

## 分片清单（git blob sha / 字节）

| 文件 | 字节 | blob sha |
|---|---:|---|
| qi-v4.html.xz.b64.part01 | 5801 | f285dece66c7aaaeb7e8bafa27986b737394f21a |
| qi-v4.html.xz.b64.part02 | 5801 | 6122b3e8f2b7fdd0056e1ef33158987187e5e9f0 |
| qi-v4.html.xz.b64.part03 | 5801 | 150a9ccc4167d71576a20ca8a651584d4834f50d |
| qi-v4.html.xz.b64.part04 | 5801 | 98a159710cd100fa5c6a41ce2af7562e163f431c |
| qi-v4.html.xz.b64.part05 | 5801 | a9995038ea8d88bf5d8c3a70ec756d14cfdc17cd |
| qi-v4.html.xz.b64.part06 | 5801 | 152650738d6c30447c6d38981949b18ad771aa42 |
| qi-v4.html.xz.b64.part07 | 5801 | b58e261f6edd3e76bea0ea7f044b88584c7579c4 |
| qi-v4.html.xz.b64.part08 | 5801 | efa9f1197312b8811c5687c2f590a03d9f190411 |
| qi-v4.html.xz.b64.part09 | 5801 | 13f730d33881ea757838bd2323206c1caf8778d3 |
| qi-v4.html.xz.b64.part10 | 913 | 14c0b0c8ae01fa52314a00ea2ae7c85bb9a06970 |
| vfx_pipeline.py.xz.b64.part01 | 5801 | f12bbbad1caaabea7e7ef11fcbb0070da2a73196 |
| vfx_pipeline.py.xz.b64.part02 | 3265 | 10745336280709704b14629ccd642e230cc60d3a |
| vfx_roots.json.xz.b64.part01 | 1761 | 342bd51a2ec5c708a6df88e281c66e1e17be9834 |
| restore.sh | 669 | a187f4eb5fd94a1ab40d5f5e1250f0e59ed40d04 |
| SHA256SUMS | 267 | 2274334c5f582cd7e2caf861431dec0415b67f54 |

## 对应版本

- 线上样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx ，release `7721311028017368294`（v6.3 灵击命中·受击石碑崩裂碎石，含地环摆动修复）。
- 仍为 WebGL2 单文件样张，未落 Android / Filament、无真机验收。
