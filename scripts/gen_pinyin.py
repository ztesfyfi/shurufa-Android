#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成 pinyin_words.tsv（拼音词库，带音节边界，支持全拼 / 简拼）。

来源：
  - rime-ice cn_dicts/8105.dict.yaml（单字，带字频）
  - rime-ice cn_dicts/base.dict.yaml（华宇野风 + THUOCL 等，多字词为主）
  - rime-ice cn_dicts/ext.dict.yaml（扩展词，补专业词 / 地名 / 人名）
  - rime-ice cn_dicts/tencent.dict.yaml（腾讯词向量词表，覆盖面最广，无词频）
  - rime-ice cn_dicts/41448.dict.yaml（大字库补充字）
  - rime-ice cn_dicts/others.dict.yaml（补充词，无权重）
  - pinyin_extra.tsv：可选的本地扩展词库；不会自动从历史主词库复制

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
import sys
import urllib.request
from collections import defaultdict

RIME_ICE_REF = "1b6b7d8f02889df9a7fb17e6597bcb4b3835c8f9"
BASE = "https://raw.githubusercontent.com/iDvel/rime-ice/" + RIME_ICE_REF + "/cn_dicts/"
FILES = ["8105.dict.yaml", "base.dict.yaml", "ext.dict.yaml",
         "tencent.dict.yaml", "41448.dict.yaml", "others.dict.yaml"]
HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(HERE, "app", "src", "main", "assets", "pinyin_words.tsv")
MAX_WEIGHT = 15000
MAX_CODE_LEN = 42
# 每个词长档的条数上限：常用词按权重从高到低取，生僻的扔掉
QUOTA = {1: 80000, 2: 68000, 3: 55000, 4: 42000, 5: 18000, 6: 18000}
# 没有词频的词表（tencent / others）统一给这个权重：能查到，但排在带频次的词后面
FLOOR_WEIGHT = 30


def download(dict_dir):
    """下载缺的词表；已存在但明显偏小（上次被截断）的也重下。"""
    os.makedirs(dict_dir, exist_ok=True)
    for name in FILES:
        path = os.path.join(dict_dir, name)
        if os.path.exists(path) and os.path.getsize(path) > 5000:
            continue
        url = BASE + name
        for attempt in range(1, 4):
            print("下载 %s（第 %d 次）" % (name, attempt))
            try:
                with urllib.request.urlopen(url, timeout=900) as r:
                    want = int(r.headers.get("Content-Length") or 0)
                    data = r.read()
                if want and len(data) != want:
                    print("  只拿到 %d/%d 字节，重试" % (len(data), want))
                    continue
                if len(data) < 5000:
                    print("  文件太小，重试")
                    continue
                with open(path, "wb") as f:
                    f.write(data)
                print("  %.1f MB" % (len(data) / 1024.0 / 1024.0))
                break
            except Exception as e:
                print("  失败：%s" % e)
        else:
            print("  %s 放弃了，跳过" % name)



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
        cp = ord(ch)
        # CJK Unified Ideographs: BMP, Extensions A–I and current extension blocks.
        # Android strings are UTF-16, but the runtime index now keeps full code points.
        if (0x3400 <= cp <= 0x4DBF or 0x4E00 <= cp <= 0x9FFF
                or 0x20000 <= cp <= 0x2A6DF or 0x2A700 <= cp <= 0x2B73F
                or 0x2B740 <= cp <= 0x2B81F or 0x2B820 <= cp <= 0x2CEAF
                or 0x2CEB0 <= cp <= 0x2EBEF or 0x2EBF0 <= cp <= 0x2EE5D
                or 0x30000 <= cp <= 0x3134A or 0x31350 <= cp <= 0x323AF
                or 0x30000 <= cp <= 0x3134A or 0x31350 <= cp <= 0x3347F):
            continue
        if ch.isdigit() or (ch.isascii() and ch.isalpha()):
            continue
        return False
    return True


def scale(rows, top=None):
    """按 log 压到 0–MAX_WEIGHT，避免 8105 的千万级字频把词组全压死。

    top 是所有带词频词表的全局最大值：几张表量级差很多，必须放在一个尺子上压，
    否则 tencent 那种没有词频的表会把顺序搅乱。
    """
    if top is None:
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

    paths = [os.path.join(args.dict_dir, name) for name in FILES]

    # 第一遍只求全局最大词频，不留在内存里（几个词表加起来上百万行）
    top = 0
    for path in paths:
        for _, _, w in read_rime(path):
            if w > top:
                top = w
    print("全局最大词频 %d" % top)

    # key = (无空格全拼, 词) -> [音节列表, 权重]
    merged = {}

    for path in paths:
        rows = read_rime(path)
        if not rows:
            continue
        # 有词频的放一个尺子上压；没词频的（tencent / others）统一给地板权重，
        # 保证能查到，但不抢常用词的位置
        weighted = [(w, s, x) for (w, s, x) in rows if x > 0]
        plain = [(w, s, FLOOR_WEIGHT) for (w, s, x) in rows if x <= 0]
        for word, syl, weight in scale(weighted, top) + plain:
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
        print("%s：累计 %d 条" % (os.path.basename(path), len(merged)))

    # 自建词库：权重以它为准，音节信息优先用 rime 的
    # 可选的、来源清楚的本地扩展表。个人自造词应使用 App 的 user_words TSV，
    # 不再把历史主词库自动复制为扩展表，避免把来源未核实的旧数据继续混入发行包。
    extra = os.path.join(HERE, "pinyin_extra.tsv")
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
