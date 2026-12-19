# 灵气入体 VFX v5.0：吸→驻→舒 非对称呼吸 + 周天圆满脉冲释放

日期：2026-12-19 ｜ 制作：豆包 ｜ 线上：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （release `7720897807729839327`）

## 改动（一个主题：呼吸节奏与脉冲释放）
1. **非对称呼吸**：原来 `breath = 0.5-0.5cos(t·1.1)` 是对称正弦；改为 JS `breathAt(t)` 按 `TUNE.respDur/respRise/respHold` 算：吸（快速涨）→ 驻（屏息持满）→ 舒（缓落），作为 `uBreath` 传给 FS_BG 和光尘/光斑。
2. **周天圆满脉冲**：进入周天圆满（`tYuan=0.80`）后 `pulseDur=0.16` 个周期内触发一次：
   - 放射灵光 ×(1+pulseFlashK·e^(−5.5·pl))、丹田光 ×(1+pulseGlowK·e^(−5.5·pl)) 的亮闪；
   - 从丹田向外扩散的冲击环：先快后缓 `pe=1−(1−pl)²`，三瓣+七瓣角向调制 `smoothstep(0.24,0.82)` 产生被气浪撕开的断弧，`om=1−0.68·mask` 让环在人物衣下被遮住只透出暗光，整环尺度 `phH=chH·(0.35+0.65·fit)` 保证竖屏不顶满屏；外沿 tint 冷环 + 内沿 hot 暖环做色散。
3. 新增 tune 键：`respDur 5.71 / respRise 0.30 / respHold 0.12 / tYuan 0.80 / pulseDur 0.16 / pulseFlashK 1.5 / pulseGlowK 0.9 / pulseRingK 0.20 / pulseRingW 0.014`（共 30 键）；uniform `uBreath / uPulse / uPulseK(vec4)`。
4. 流水线：`seq` 的第四帧（周天圆满）改采样到脉冲亮起时刻 `tYuan+pulseDur·0.30`；新增子命令 `pulse --roots huo --view desktop|mobile|both`，按 config 的四档脉冲进度出四联 `sheet_pulse_{root}_{view}.png`。

## 产物 / 校验
- 脉冲四联（桌面 5760×900）https://aka.doubaocdn.com/s/y9wUSlCWZg ｜ 手机 https://aka.doubaocdn.com/s/qj1uuJjPbe
- 火灵根阶段四联（新版，第4帧带冲击环）https://aka.doubaocdn.com/s/snuWVd7wxE
- 五灵根手机五联（v5.0 重拍）https://aka.doubaocdn.com/s/AfZK37z8Az
- 5 灵根单图、三档、品阶、时序（huo/jin）、pulse（huo）全重拍；5 条 14 帧 mp4 重烘（14:22–14:27）；无 pageerror、#err 为空。
- 校验：模板 `f46fe34a…afd9`｜pipeline `565d83bb…285d`｜config `1a2f8280…47f`｜dist `555f4ce1…63c`。
- 备份：`preview/.bak_v49.html`、`config/.bak_v49_roots.json`、`tools/.bak_v49_pipeline.py`。

## 诚实口径 / 待办
- WebGL2 样张，未落 Android/Filament，无真机验收。
- 脉冲目前用镜头时间 `t mod cycDur` 触发；接引擎后应由“周天完成”事件驱动同一条 uPulse 曲线。
- 变异灵根（雷/冰/风）、护体随行/灵气外放/命中破坏支线、移动端 12000 光尘性能实测仍未做。
