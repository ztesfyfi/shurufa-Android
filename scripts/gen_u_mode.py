#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Build U-mode component-pinyin lookup from the pinned BabelStone IDS database.

Output: component-pinyin<TAB>target-character<TAB>weight
IDS sequences are factual character-structure descriptions; see THIRD_PARTY_NOTICES.md.
"""
import argparse
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PINYIN = ROOT / "app/src/main/assets/pinyin_words.tsv"
OUTPUT = ROOT / "app/src/main/assets/u_components.tsv"
CJK_RANGES = (
    (0x3400, 0x4DBF), (0x4E00, 0x9FFF),
    (0x20000, 0x2A6DF), (0x2A700, 0x2B73F), (0x2B740, 0x2B81F),
    (0x2B820, 0x2CEAF), (0x2CEB0, 0x2EBEF), (0x2EBF0, 0x2EE5D),
    (0x30000, 0x3134A), (0x31350, 0x323AF),
    (0x30000, 0x3134A), (0x31350, 0x3347F),
)
IDC = set(chr(cp) for cp in range(0x2FF0, 0x3000)) | {"㇯"}
ALIASES = {
    "亻": "ren", "⺅": "ren", "氵": "shui", "⺡": "shui",
    "扌": "shou", "⺘": "shou", "艹": "cao", "⺾": "cao",
    "忄": "xin", "⺖": "xin", "讠": "yan", "訁": "yan",
    "纟": "si", "糹": "si", "钅": "jin", "釒": "jin",
    "饣": "shi", "飠": "shi", "宀": "mian", "冖": "mi",
    "刂": "dao", "灬": "huo", "犭": "quan", "礻": "shi",
    "衤": "yi", "⻊": "zu", "⻌": "zou", "辶": "zou",
    "阝": "fu", "⻖": "fu", "⻏": "yi", "月": "yue",
    "⺮": "zhu", "⺹": "lao", "⺨": "quan", "⺩": "yu",
    "⺪": "xue", "⺬": "shi", "⺰": "si", "⺲": "wang",
    "⺳": "you", "⺶": "yang", "⺷": "yang", "⺽": "jiu",
    "⻂": "yi", "⻃": "xi", "⻄": "xi", "⻆": "jiao",
    "⻈": "yan", "⻉": "bei", "⻋": "che", "⻍": "zou",
    "⻐": "jin", "⻑": "chang",
}

def is_cjk(ch):
    cp = ord(ch)
    return any(lo <= cp <= hi for lo, hi in CJK_RANGES)

def read_pinyin():
    mapping, weights = {}, {}
    for line in PINYIN.read_text(encoding="utf-8").splitlines():
        cols = line.split("\t")
        if len(cols) < 3 or len(cols[1]) != 1:
            continue
        ch = cols[1]
        if not is_cjk(ch):
            continue
        try:
            weight = int(cols[2])
        except ValueError:
            weight = 0
        if ch not in weights or weight > weights[ch]:
            mapping[ch] = cols[0].replace(" ", "")
            weights[ch] = weight
    mapping.update(ALIASES)
    return mapping, weights

def extract_leaves(expr):
    if "{" in expr or "}" in expr or "？" in expr or "?" in expr:
        return []
    return [ch for ch in expr if ch not in IDC and ch not in "[]{}? 〾"]

def clean_ids(raw):
    value = raw.strip()
    if not value.startswith("^"):
        return ""
    value = value[1:].split("$", 1)[0]
    value = re.sub(r"\([A-Z]+\)$", "", value)
    return value.lstrip("〾")

def build(ids_path):
    if not PINYIN.is_file():
        raise SystemExit("pinyin_words.tsv is required before U-mode generation")
    component_codes, char_weights = read_pinyin()
    rows = {}
    count = 0
    with open(ids_path, encoding="utf-8-sig") as source:
        for raw in source:
            if not raw or raw.startswith("#"):
                continue
            fields = raw.rstrip("\r\n").split("\t")
            if len(fields) < 3:
                continue
            target = fields[1].strip()
            if len(target) != 1 or not is_cjk(target):
                continue
            count += 1
            for raw_expr in fields[2:]:
                expr = clean_ids(raw_expr)
                if not expr:
                    continue
                leaves = extract_leaves(expr)
                if len(leaves) < 2 or len(leaves) > 6:
                    continue
                codes = [component_codes.get(ch) for ch in leaves]
                if any(not code for code in codes):
                    continue
                code = "".join(codes)
                if not code.isascii() or not code.isalpha() or len(code) > 36:
                    continue
                weight = max(1, min(15000, char_weights.get(target, 20)))
                key = (code, target)
                rows[key] = max(weight, rows.get(key, 0))
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text("".join(f"{code}\t{word}\t{weight}\n"
                              for (code, word), weight in sorted(rows.items())),
                      encoding="utf-8")
    if len(rows) < 1000:
        raise SystemExit(f"U-mode output unexpectedly small: {len(rows)} (IDS records {count})")
    print(f"Read {count} IDS records; generated {len(rows)} U-mode decompositions "
          f"({OUTPUT.stat().st_size} bytes)")

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("ids_txt")
    args = parser.parse_args()
    build(args.ids_txt)

if __name__ == "__main__":
    main()
