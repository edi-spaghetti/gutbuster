"""Build the hanzi -> pinyin table the app searches with (app/src/main/resources/app/gutbuster/pinyin.txt).
One line per syllable: "rou 肉柔揉...". Each character gets its most common reading, tones dropped.
Needs: pip install pypinyin"""
import sys
from collections import defaultdict
from pypinyin import pinyin, Style

# Food-context readings where the most common reading is wrong for menus.
OVERRIDE = {"茄": "qie", "卷": "juan", "炸": "zha", "粥": "zhou", "饨": "tun", "馄": "hun", "腊": "la", "汁": "zhi"}

by = defaultdict(list)
for cp in range(0x4E00, 0x9FFF + 1):
    c = chr(cp)
    p = OVERRIDE.get(c) or pinyin(c, style=Style.NORMAL, heteronym=False, errors="ignore")
    if isinstance(p, list):
        if not p or not p[0]: continue
        p = p[0][0]
    p = p.replace("ü", "v").lower()
    if p.isascii() and p.isalpha(): by[p].append(c)
out = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/resources/app/gutbuster/pinyin.txt"
with open(out, "w", encoding="utf-8", newline="\n") as f:
    for p in sorted(by): f.write(p + " " + "".join(by[p]) + "\n")
print(len(by), "syllables,", sum(map(len, by.values())), "characters")
