#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Build the Android stroke TSV from the checked-in attributed Rime stroke source."""
from pathlib import Path
from collections import Counter

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "scripts" / "stroke_source.dict.yaml"
PINYIN = ROOT / "app/src/main/assets/pinyin_words.tsv"
OUTPUT = ROOT / "app/src/main/assets/stroke_words.tsv"


def cjk_ideograph(ch):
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
    if not SOURCE.is_file():
        raise SystemExit(f"Missing stroke source: {SOURCE}")

    common = Counter()
    if PINYIN.is_file():
        for line in PINYIN.read_text(encoding="utf-8").splitlines():
            fields = line.split("\t")
            if len(fields) >= 2:
                for ch in fields[1]:
                    if cjk_ideograph(ch):
                        common[ch] += 1

    rows = {}
    body = False
    for raw in SOURCE.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if line == "...":
            body = True
            continue
        if not body or not line or line.startswith("#"):
            continue
        fields = line.split("\t")
        if len(fields) < 2:
            continue
        word, code = fields[0].strip(), fields[1].strip().lower()
        if not cjk_ideograph(word) or not code or any(ch not in "hspnz?" for ch in code):
            continue
        try:
            source_weight = int(fields[2]) if len(fields) > 2 else 0
        except ValueError:
            source_weight = 0
        weight = max(1, source_weight, 500 + min(common.get(word, 0) * 10, 5000))
        key = (code, word)
        rows[key] = max(weight, rows.get(key, 0))

    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text("".join(f"{code}\t{word}\t{weight}\n"
                              for (code, word), weight in sorted(rows.items())),
                      encoding="utf-8")
    if len(rows) < 10000 or OUTPUT.stat().st_size < 100000:
        raise SystemExit("Generated stroke dictionary is unexpectedly small")
    ext_a = sum(1 for _, word in rows if 0x3400 <= ord(word) <= 0x4DBF)
    supplementary = sum(1 for _, word in rows if ord(word) > 0xFFFF)
    print(f"Generated {len(rows)} stroke entries ({ext_a} CJK Extension A, {supplementary} supplementary, "
          f"{OUTPUT.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
