# -*- coding: utf-8 -*-
"""
把 rime-wubi 的 wubi86.dict.yaml 转成输入法用的 TSV：码 \t 词 \t 权重

用法（需先下载 rime-wubi）：
    python gen_wubi.py path/to/wubi86.dict.yaml
默认输出 app/src/main/assets/wubi_words.tsv

裁剪策略：
- 丢掉 CJK 扩展 B 及以后的生僻字（显示不出来，纯占体积）
- 单字全留（BMP 内），词组按权重取前 3 万
- 权重压到 0–100 万区间，避免个别词条把候选排序拉死
"""
import os
import sys
from collections import Counter

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_OUT = os.path.join(HERE, "app", "src", "main", "assets", "wubi_words.tsv")
WORD_LIMIT = 30000


def parse(path):
    rows = []
    started = False
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not started:
                if line.strip() == "...":
                    started = True
                continue
            if not line or line.startswith("#"):
                continue
            p = line.split("\t")
            if len(p) < 2 or not p[0] or not p[1]:
                continue
            w = 0
            if len(p) > 2:
                try:
                    w = int(p[2])
                except ValueError:
                    w = 0
            rows.append((p[0], p[1], w))
    return rows


def keep_char(ch):
    # 保留 CJK 基本区、扩展 A 与补充平面汉字；Java 端按 Unicode code point 识别单字。
    if len(ch) != 1:
        return False
    cp = ord(ch)
    return (0x3400 <= cp <= 0x4DBF or 0x4E00 <= cp <= 0x9FFF
            or 0x20000 <= cp <= 0x2A6DF or 0x2A700 <= cp <= 0x2B73F
            or 0x2B740 <= cp <= 0x2B81F or 0x2B820 <= cp <= 0x2CEAF
            or 0x2CEB0 <= cp <= 0x2EBEF or 0x2EBF0 <= cp <= 0x2EE5D
            or 0x30000 <= cp <= 0x3134A or 0x31350 <= cp <= 0x323AF
            or 0x30000 <= cp <= 0x3134A or 0x31350 <= cp <= 0x3347F)


def main():
    src = sys.argv[1] if len(sys.argv) > 1 else None
    if not src or not os.path.isfile(src):
        raise SystemExit("用法: python gen_wubi.py path/to/wubi86.dict.yaml")
    out_path = sys.argv[2] if len(sys.argv) > 2 else DEFAULT_OUT

    rows = parse(src)
    chars, words = [], []
    for text, code, w in rows:
        if not code.isalpha() or len(code) > 4:
            continue
        if len(text) == 1:
            if keep_char(text):
                chars.append((text, code, w))
        else:
            words.append((text, code, w))

    words.sort(key=lambda r: -r[2])
    words = words[:WORD_LIMIT]

    merged = chars + words
    # 同一编码内按权重排序；权重压缩到 0–1,000,000
    top = max((w for _, _, w in merged), default=1) or 1
    seen = set()
    lines = []
    for text, code, w in merged:
        key = (code, text)
        if key in seen:
            continue
        seen.add(key)
        small = int(w * 1000000 / top)
        lines.append("%s\t%s\t%d" % (code, text, small))

    with open(out_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")

    print("原始 %d 条 -> 单字 %d / 词组 %d，输出 %d 条"
          % (len(rows), len(chars), len(words), len(lines)))
    print("码长分布", Counter(len(c) for _, c, _ in merged))
    print("文件 %.1f KB -> %s" % (os.path.getsize(out_path) / 1024.0, out_path))


if __name__ == "__main__":
    main()
