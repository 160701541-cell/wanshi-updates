# 爆款 5 拍提示词（原文存档）

源：@AveryRunsAI 长文《I analyzed 500 viral faceless Shorts》（帖 2120192621070930308，2026-11-10，2026-11-22 菲菲抓取存档）
数据口径：500 条爆款动画 Shorts，合计 75.3 亿播放，作者自报、未独立复核。
用法：写 20–30 秒火柴人 Shorts 脚本时原样套用，只换 inputs 五项；一次让模型出 10 版。

## 提示词原文（英文，照抄）

```
<role>You write scripts for faceless animated YouTube Shorts that get millions of views.</role>

<inputs>
Character: <your recurring character>
Setting: <one location>
Situation: <the problem in one sentence>
Tone: <funny / wholesome / creepy / mind-blowing>
Voice-over: <yes or no>
</inputs>

<structure>
Write a 20–30 second script in exactly 5 beats, with timestamps:
1. Cold open (0–2 s): start mid-conflict. No intro, no greeting.
2. One setting, one rule (2–6 s): show the place and what is about to go wrong. It must work on mute.
3. Escalate in threes (6–18 s): the same action repeats 3 times, bigger each time.
4. The snap (18–22 s): break the pattern with a twist the viewer didn't see coming.
5. Loop button (22–30 s): end on a reaction or frame that connects back to the first second.
</structure>

<rules>
- 40–70 spoken words total. One line of dialogue per beat, max.
- For each beat, give: the visual, the on-screen text, the dialogue or sound effect.
- No "did you know", no "wait for it", no explaining the joke.
</rules>

<output>
The script, then 3 title options of 6 words or fewer, at least one starting with "When".
</output>
```

## 官方模板（2026-11-22 完整指南长文，帖 2124444676937621723）

Model Engine（A）：

```
Use Model Engine (A Mode) to turn the following topic or text into a stickman video:
[Enter a topic, paste your text, or describe your idea]

Requirements: 16:9 landscape, style A1.1 "classic black and white" Start with a 30-second video.

First, give me a story outline, an audio plan, and a storyboard.
After I approve them, provide self-contained video generation prompts for each scene.
```

Code Engine（B）：

```
Use Code Engine (B Mode) to turn the following topic or article into an engaging stickman video:
[Paste an article, a news story, or a link, or describe your topic]

Requirements: 16:9 landscape, 8 minutes, style B1 "Minimal Line Art," with voiceover, subtitles, and sound effects.

First, check that the local tools for image generation and rendering are set up. Then provide a complete script and a preview of the opening 20 seconds with audio.
After I approve both, automatically prepare all assets, write the code, and render the complete video locally.
```

安装句：

```
Help me install this skill:
https://github.com/kaomei/stickman-video-director

After installation, read SKILL.md and tell me you're ready.
```

收尾句（出片后）：

```
Create a thumbnail, video title, description, and pinned comment for the video we just made, using the approved visual style.
```

## 3 个官方坑（2026-11-22 指南）
1. Gemini 免费 key 生图报 quota，要付费 key，或用 Google Flow 里的 Nano Banana 免费生。
2. Flow 提示词不能出现真人名，改成角色描述。
3. Chrome 先允许 flow.google.com 多文件下载，不然片段看着下了其实没到。
