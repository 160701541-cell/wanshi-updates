# T03 音频系统一期报告（程序化音效 / 环境 / BGM）

## 做了什么
- 新增 `ProceduralAudio.kt`：纯 Kotlin 确定性合成器，不依赖 `res/raw` 任何音频文件，15 个 cue 全部能直接生成 22050Hz / 单声道 / 16bit PCM。
- 新增 `ProceduralAudioBackend.kt`：实现 `AudioBackend`，用 `AudioTrack`（MODE_STATIC）直接播放合成 PCM，循环环境声/音乐用 `setLoopPoints` 原地循环，短音效按 `maxConcurrent` 上限抢占最旧声道。
- 新增 `ProceduralAudioTest.kt`：7 个 JVM 单测，覆盖 15 个 cue 可合成、时长与循环标记、非静音且不削波、确定性、循环首尾淡入淡出、角色时长区间、不同 cue 波形不重合。
- 原有 `AudioDirector` / `AudioCueCatalog` / `AndroidAudioBackend` / `AudioDirectorTest` 未改动，保持兼容。

## 参数表
| cue | 类别 | 时长 | 循环 | 合成方式 |
|---|---|---|---|---|
| village_ambience | AMBIENCE | 6000ms | 是 | 420Hz 低通噪声 + 2 次慢起伏 + 5 声鸟鸣 |
| wind_soft | AMBIENCE | 5000ms | 是 | 240Hz 低通噪声 + 3 次慢起伏 |
| forest_ambience | AMBIENCE | 6000ms | 是 | 600Hz 低通噪声 + 8 声鸟鸣 |
| interior_ambience | AMBIENCE | 5000ms | 是 | 130Hz 低通噪声 + 3 声木质吱呀 |
| rain_ambience | AMBIENCE | 6000ms | 是 | 900Hz 高通雨底噪 + 稀疏雨滴 |
| footstep | SFX | 170ms | 否 | 95Hz 衰变震 + 低通脉冲噪声 |
| interaction | SFX | 160ms | 否 | 620Hz 基音 + 1240Hz 泛音衰减 |
| tool | SFX | 300ms | 否 | 两次 240Hz 撞击（间隔 130ms）+ 噪声 |
| combat_hit | SFX | 260ms | 否 | 155→55Hz 下行扫频 + 噪声击打 |
| animal_call | SFX | 620ms | 否 | 两段扫频啁啾 900→1500Hz / 1100→1700Hz |
| npc_greeting | SFX | 380ms | 否 | 523.25Hz + 659.25Hz 两声提示音 |
| village_theme | MUSIC | 12000ms | 是 | D 宫五声拨弦旋律 + 146.83Hz 持续底音 |
| woodland_theme | MUSIC | 12000ms | 是 | A 宫低音区稀疏旋律 + 110Hz 底音 |
| interior_theme | MUSIC | 12000ms | 是 | C 宫舒缓旋律 + 130.81Hz 底音 |
| rain_theme | MUSIC | 12000ms | 是 | 羽调下行雨意旋律 + 98Hz 底音 |

- 采样率：22050Hz；声道：单声道；位深：16bit PCM。
- 峰值目标：环境 0.38、音乐 0.50、音效 0.60（相对 32767），不削波。
- 循环 cue 首尾各 18ms 渐入渐出，避免接缝爆音。

## 验收证据
- 代码提交：`3d59750`（ProceduralAudio.kt）、`2556c5c`（ProceduralAudioBackend.kt）、`0fa141d`（ProceduralAudioTest.kt）。
- 本地环境无 Gradle/Kotlin 编译器，JVM 单测未能在本地执行，需由 CI 或青鸾拉分支运行 `gradle testDebugUnitTest` 验证。

## 未完成 / 需青鸾整合（公共文件）
- `MainActivity` / 游戏生命周期接入：需要把 `AndroidAudioBackend(context)` 换成 `ProceduralAudioBackend()`，并在前后台切换调用 `AudioDirector.onPause()/onResume()`、销毁时 `close()`。这是公共文件，请青鸾整合。
- 真机音频焦点、后台恢复、低内存设备多轨 AudioTrack 并发压力测试还未做。
