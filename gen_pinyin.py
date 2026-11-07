#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成 pinyin_words.tsv（拼音词库，带音节边界，支持全拼 / 简拼）。

来源：
  - rime-ice cn_dicts/8105.dict.yaml（单字，带字频）
  - rime-ice cn_dicts/base.dict.yaml（华宇野风 + THUOCL 等，多字词为主）
  - rime-ice cn_dicts/others.dict.yaml（补充词，无权重）
  - pinyin_extra.tsv：自建词库（地方名 / 游戏 / 网络等），第一次运行时从旧
    pinyin_words.tsv 自动备份出来

输出格式：音节用空格分开的全拼  TAB  词  TAB  权重（0–15000）
    ni hao	你好	1200

Java 端读的时候会去掉空格得到全拼（前缀匹配），同时拿音节首字母做简拼匹配。

用法：
  python gen_pinyin.py                # 缺文件时自动下载
  python gen_pinyin.py --max-words 180000
"""
import argparse
import math
import os
import urllib.request
from collections import defaultdict

BASE = "https://raw.githubusercontent.com/iDvel/rime-ice/main/cn_dicts/"
FILES = ["8105.dict.yaml", "base.dict.yaml", "others.dict.yaml"]
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "app", "src", "main", "assets", "pinyin_words.tsv")
MAX_WEIGHT = 15000
MAX_CODE_LEN = 42
# 每个词长档的条数上限：常用词按权重从高到低取，生僻的扔掉
QUOTA = {1: 25000, 2: 35000, 3: 28000, 4: 18000, 5: 7000, 6: 7000}


def download(dict_dir):
    os.makedirs(dict_dir, exist_ok=True)
    for name in FILES:
        path = os.path.join(dict_dir, name)
        if os.path.exists(path) and os.path.getsize(path) > 200000:
            continue
        url = BASE + name
        print("下载", url)
        try:
            with urllib.request.urlopen(url, timeout=600) as r:
                data = r.read()
            with open(path, "wb") as f:
                f.write(data)
            print("  %.1f MB" % (len(data) / 1024.0 / 1024.0))
        except Exception as e:
            print("  失败：%s（%s）" % (name, e))


def read_rime(path):
    """返回 [(词, [音节...], 原始权重)]。"""
    try:
        raw = open(path, encoding="utf-8").read()
    except OSError:
        return []
    if raw.startswith("404"):
        return []
    body = raw.split("\n...\n", 1)
    body = body[1] if len(body) > 1 else raw
    rows = []
    for line in body.splitlines():
        if not line or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) < 2:
            continue
        word = parts[0].strip()
        syl = parts[1].strip().split()
        weight = 0
        if len(parts) > 2 and parts[2].strip().isdigit():
            weight = int(parts[2].strip())
        rows.append((word, syl, weight))
    return rows


def norm_syllable(s):
    """`ü` → `v`，去掉声调数字和标点。"""
    s = s.replace("ü", "v").replace("Ü", "v").lower()
    return "".join(ch for ch in s if ch.isascii() and ch.isalpha())


def ok_word(word):
    if not word or len(word) > 12:
        return False
    for ch in word:
        if "\u4e00" <= ch <= "\u9fff":
            continue
        if ch.isdigit() or (ch.isascii() and ch.isalpha()):
            continue
        return False
    return True


def scale(rows):
    """按 log 压到 0–MAX_WEIGHT，避免 8105 的千万级字频把词组全压死。"""
    top = max((w for _, _, w in rows), default=0)
    if top <= 0:
        return [(wd, sy, 1) for wd, sy, _ in rows]
    denom = math.log(1 + top)
    return [(wd, sy, max(1, int(MAX_WEIGHT * math.log(1 + w) / denom)))
            for wd, sy, w in rows]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dict-dir", default=os.path.join(HERE, "..", ".tmp_dict"))
    ap.add_argument("--max-words", type=int, default=0, help="总条数上限，0 表示按词长配额")
    args = ap.parse_args()

    download(args.dict_dir)

    # key = (无空格全拼, 词) -> [音节列表, 权重]
    merged = {}

    for name in FILES:
        rows = read_rime(os.path.join(args.dict_dir, name))
        if not rows:
            continue
        rows = scale(rows)
        for word, syl, weight in rows:
            syl = [x for x in (norm_syllable(s) for s in syl) if x]
            if not syl or not ok_word(word):
                continue
            code = "".join(syl)
            if not code or len(code) > MAX_CODE_LEN:
                continue
            key = (code, word)
            old = merged.get(key)
            if old is None:
                merged[key] = [syl, weight]
            elif weight > old[1]:
                old[1] = weight
        print("%s：累计 %d 条" % (name, len(merged)))

    # 自建词库：权重以它为准，音节信息优先用 rime 的
    extra = os.path.join(HERE, "pinyin_extra.tsv")
    if not os.path.exists(extra) and os.path.exists(OUT):
        with open(OUT, "rb") as src, open(extra, "wb") as dst:
            dst.write(src.read())
        print("已把现有词库备份为 pinyin_extra.tsv")
    added = 0
    if os.path.exists(extra):
        for line in open(extra, encoding="utf-8"):
            p = line.rstrip("\n").split("\t")
            if len(p) < 3 or not p[1]:
                continue
            code = p[0].replace(" ", "")
            try:
                weight = int(p[2])
            except ValueError:
                weight = 1
            key = (code, p[1])
            if key in merged:
                merged[key][1] = max(merged[key][1], weight)
            else:
                merged[key] = [p[0].split() if " " in p[0] else [code], weight]
                added += 1
        print("自建词库新增 %d 条，累计 %d 条" % (added, len(merged)))

    # 按词长配额裁剪：每个长度档按权重降序只留前 N 条
    by_len = defaultdict(list)
    for (code, word), (syl, weight) in merged.items():
        by_len[min(len(word), 6)].append(((code, word), syl, weight))

    kept = []
    for length in sorted(by_len):
        items = by_len[length]
        items.sort(key=lambda x: -x[2])
        quota = QUOTA.get(length, 20000)
        keep = items[:quota]
        kept.extend(keep)
        print("  %d 字：%d 条（保留 %d）" % (length, len(items), len(keep)))

    if args.max_words:
        kept.sort(key=lambda x: -x[2])
        kept = kept[:args.max_words]

    kept.sort(key=lambda x: x[0][0])
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        for (code, word), syl, weight in kept:
            f.write("%s\t%s\t%d\n" % (" ".join(syl), word, weight))

    multi = sum(1 for (c, w), _, _ in kept if len(w) > 1)
    size = os.path.getsize(OUT)
    print("写出 %s：%d 条（多字词 %d），%.2f MB"
          % (OUT, len(kept), multi, size / 1024.0 / 1024.0))


if __name__ == "__main__":
    main()
