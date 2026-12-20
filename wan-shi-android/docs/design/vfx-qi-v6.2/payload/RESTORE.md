# vfx-qi-v6.2 payload 还原说明

## 一键还原

```bash
cd wan-shi-android/docs/design/vfx-qi-v6.2/payload
bash restore.sh
# 输出 restored/{qi-v4.html,vfx_pipeline.py,vfx_roots.json} 并自动执行 sha256sum -c SHA256SUMS
```

实测（从远端 `main` 拉取后执行）：3 项全部 `OK`，且 `cmp` 与本地工作文件逐字节一致。

## 目标文件 SHA-256

| 文件 | 字节 | SHA-256 |
|---|---:|---|
| restored/qi-v4.html | 146228 | 4cdfdd155ad383601ec7d2bfdee924bb1af9a1890f8e10e62729fdcd5c2df601 |
| restored/vfx_pipeline.py | 32451 | 9edf20cdf7b5745547ba8197509516f39f3209e10d1059bfbc884c2d38df8773 |
| restored/vfx_roots.json | 5973 | 8c5a12f28355ad6420253c05d692d03adc6147d89c6e3f79e1f8f06dc635fbc4 |

> 注：v6.2 修正了起手前奏里坐姿先于灵息气帘显形的短暂叠影（JS `seatK` 起亮改为 `iDur*0.31→0.37`，与气帘 `sweepK` 同起点），因此模板 sha 为修正后的 `4cdfdd15…`；`vfx_pipeline.py`、`vfx_roots.json` 未受修正影响。

## 分片清单（git blob sha / 字节）

| 文件 | 字节 | blob sha |
|---|---:|---|
| qi-v4.html.xz.b64.part01 | 5801 | 824ab12583825261736bb0520dfc25dc06635876 |
| qi-v4.html.xz.b64.part02 | 5801 | 7fc46170fafc76d9d2a9b5a07acc215e5f5632d4 |
| qi-v4.html.xz.b64.part03 | 5801 | 3db4e4d223ac1f03ade46eb6a82109595fdffde8 |
| qi-v4.html.xz.b64.part04 | 5801 | e914da4887e18eef93593b5a3d741cd75fa34cae |
| qi-v4.html.xz.b64.part05 | 5801 | 1820f6ab21a5789368f01b4db301c2c02b0dbc23 |
| qi-v4.html.xz.b64.part06 | 5801 | b3752c8b6b0447f8838788b2ae754d9f210f071b |
| qi-v4.html.xz.b64.part07 | 5801 | 8a060632b4191796a893f9e2076b84c54138b839 |
| qi-v4.html.xz.b64.part08 | 5801 | 1dfe0eb2801269ef81356ca160d5fb4dca5ce14b |
| qi-v4.html.xz.b64.part09 | 5281 | 215976ff50fb17df0997a26845ed99458e1dc735 |
| vfx_pipeline.py.xz.b64.part01 | 5801 | 3e5ca829e403a2c2cdd00a0b1b3634687c42be3f |
| vfx_pipeline.py.xz.b64.part02 | 3241 | daea6a2c5e042ab1cf9ea6940b3a56a658488d2d |
| vfx_roots.json.xz.b64.part01 | 1753 | 6a34e1ad1dfa7c93b32af41543570046a3ee5947 |
| restore.sh | 643 | 421ad2e04b5e52c7792b085ccc6b5728c78ee1e3 |
| SHA256SUMS | 267 | 91cf6e62d8709e1682bccf4595351423748f7d76 |

## 对应版本

- 线上样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx ，release `7721290279059459019`（v6.2 起手落座前奏，含叠影修正）。
- 仍为 WebGL2 单文件样张，未落 Android / Filament、无真机验收。
