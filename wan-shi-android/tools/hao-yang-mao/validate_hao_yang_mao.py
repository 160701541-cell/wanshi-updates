#!/usr/bin/env python3
"""Local structural validation for the first prompt-copywriting draft."""
import re
from datetime import datetime, timezone, timedelta
from pathlib import Path

ROOT = Path("/home/user/Doubao/chats/38460939769957890/repos/wanshi-updates/wan-shi-android")
OUT = ROOT / "docs" / "hao-yang-mao"
EXPECTED = [
    "01-抖音不露脸短视频脚本3条.md",
    "02-闲鱼接单商品文案.md",
    "03-小红书抖音图文推广文案.md",
    "04-变现提示词20条中英文版.md",
]
REQUIRED_BOUNDARIES = ["不刷单", "不押金", "不保证收入", "不伪造", "论文"]
RISK_PHRASES = ["保证出单", "日入", "稳赚", "100%", "包过", "包录用"]

errors = []
notes = []
files = {}
for name in EXPECTED:
    path = OUT / name
    if not path.exists():
        errors.append(f"缺少文件：{name}")
        continue
    files[name] = path.read_text(encoding="utf-8")

if files:
    prompt_text = files.get("04-变现提示词20条中英文版.md", "")
    prompt_ids = re.findall(r"^### H\d+", prompt_text, re.M)
    if len(prompt_ids) != 20:
        errors.append(f"提示词条数应为 20，实际 {len(prompt_ids)}")
    if prompt_text.count("**中文模板**") != len(prompt_ids):
        errors.append("存在缺少中文模板的提示词条目")
    if prompt_text.count("**英文原始提示词**") != len(prompt_ids):
        errors.append("存在缺少英文原始提示词的提示词条目")

    joined = "\n".join(files.values())
    for phrase in REQUIRED_BOUNDARIES:
        if phrase not in joined:
            errors.append(f"缺少合规边界表述：{phrase}")

    for phrase in RISK_PHRASES:
        for line in joined.splitlines():
            if phrase in line:
                notes.append(f"风险词复核：{phrase} → {line.strip()}")

shanghai = timezone(timedelta(hours=8))
now = datetime.now(shanghai).strftime("%Y-%m-%d %H:%M CST")
lines = [
    "# 提示词文案草稿本地校验",
    "",
    f"- 校验时间：{now}",
    f"- 分支：`feat/prompt-copywriting-xiaodou`",
    f"- 结果：{'通过' if not errors else '未通过'}",
    "",
    "## 文件清单",
]
for name, text in files.items():
    lines.append(f"- `{name}`：{len(text.encode('utf-8'))} bytes")

lines += ["", "## 校验项"]
if files:
    lines.append(f"- 中英提示词条数：{len(prompt_ids)} / 20")
    lines.append(f"- 中文模板条目：{prompt_text.count('**中文模板**')}")
    lines.append(f"- 英文原始条目：{prompt_text.count('**英文原始提示词**')}")
for phrase in REQUIRED_BOUNDARIES:
    lines.append(f"- 合规边界「{phrase}」：{'存在' if files and phrase in joined else '缺失'}")

if notes:
    lines += ["", "## 风险词人工复核"]
    lines.extend(f"- {note}" for note in notes)

if errors:
    lines += ["", "## 错误"]
    lines.extend(f"- {error}" for error in errors)

(OUT / "VALIDATION.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
print("\n".join(lines))
if errors:
    raise SystemExit(1)
