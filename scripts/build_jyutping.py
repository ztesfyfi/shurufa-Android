#!/usr/bin/env python3
"""Convert CC BY 4.0 Rime Cantonese dictionaries to MyIME's offline TSV."""
from pathlib import Path
import re

ROOT = Path("build/jyutping")
OUTPUT = Path("app/src/main/assets/jyutping_words.tsv")
SOURCES = ("jyut6ping3.chars.dict.yaml", "jyut6ping3.words.dict.yaml")
tone = re.compile(r"[1-6]")

rows = {}
for name in SOURCES:
    path = ROOT / name
    if not path.is_file():
        raise SystemExit(f"Missing source dictionary: {path}")
    body = False
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if line == "...":
            body = True
            continue
        if not body or not line or line.startswith("#"):
            continue
        fields = line.split("\t")
        if len(fields) < 2:
            continue
        word, code = fields[0].strip(), fields[1].strip()
        if not word or not code:
            continue
        syllables = [tone.sub("", part.lower()) for part in code.split()]
        if not syllables or any(not re.fullmatch(r"[a-z]{1,6}", s) for s in syllables):
            continue
        clean_code = " ".join(syllables)
        weight = 100
        if len(fields) > 2:
            match = re.match(r"(\d+(?:\.\d+)?)%", fields[2].strip())
            if match:
                weight = max(1, int(float(match.group(1)) * 1000))
            else:
                try:
                    weight = max(1, int(fields[2].strip()))
                except ValueError:
                    pass
        key = (clean_code, word)
        rows[key] = max(weight, rows.get(key, 0))

OUTPUT.parent.mkdir(parents=True, exist_ok=True)
OUTPUT.write_text("".join(f"{code}\t{word}\t{weight}\n"
                          for (code, word), weight in sorted(rows.items())),
                  encoding="utf-8")
if len(rows) < 1000 or OUTPUT.stat().st_size < 100_000:
    raise SystemExit("Converted Cantonese dictionary is unexpectedly small")
print(f"Converted {len(rows)} Jyutping entries ({OUTPUT.stat().st_size} bytes)")
