# -*- coding: utf-8 -*-
"""
由 Unicode 官方 Emoji 17.0 emoji-test.txt 生成输入法表情面板数据：
    app/src/main/assets/emoji.tsv   每行「分类<TAB>表情 表情 ...」

用法：
    python gen_emoji.py path/to/emoji-test.txt

处理规则：
- 只取 fully-qualified（完整序列），保留肤色变体；跳过 Component 组
- 重新归到 10 个中文分类，爱心单独成一类
- 最后一类「颜文字」是手写清单，不来自 Unicode
"""
import hashlib
import os
import sys
from collections import OrderedDict

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_OUT = os.path.join(HERE, "app", "src", "main", "assets", "emoji.tsv")
SOURCE_VERSION = "17.0"
SOURCE_SHA256 = "1d8a944f88d7952f7ef7c5167fef3c67995bcae24543949710231b03a201acda"

GROUPS = OrderedDict([
    ("Smileys & Emotion", "表情"),
    ("People & Body", "手势"),
    ("Animals & Nature", "动物"),
    ("Food & Drink", "食物"),
    ("Activities", "活动"),
    ("Travel & Places", "旅行"),
    ("Objects", "物件"),
    ("Symbols", "符号"),
    ("Flags", "旗帜"),
])

HEART_SUBS = {"heart"}
SKIP_SUBS = {"component"}

KAOMOJI = [
    "(＾▽＾)",
    "(￣▽￣)",
    "(・∀・)",
    "(๑•̀ㅂ•́)و",
    "(｡•́︿•̀｡)",
    "(╯°□°）╯︵┻━┻",
    "ヽ(°▽°)ノ",
    "(づ｡◕‿‿◕｡)づ",
    "(=^･ω･^=)",
    "(*/ω＼*)",
    "(๑´ㅂ`๑)",
    "(；一_一)",
    "(◕‿◕)",
    "(๑>ᴗ<๑)",
    "(≧∇≦)",
    "(=ﾟωﾟ)ﾉ",
    "(￣ε￣ʃ♡ƪ)",
    "(´･ω･`)",
    "(ノ°Д°）ノ",
    "(＃￣ω￣)",
    "(￣^￣)",
    "(・_・;)",
    "(´;ω;`)",
    "(¬_¬)",
    "(→_→)",
    "(←_←)",
    "(↑_↑)",
    "(⊙_⊙)",
    "(°ロ°)",
    "(O_O)",
    "(o_O)",
    "(>_<)",
    "(T_T)",
    "(TT_TT)",
    "(╥﹏╥)",
    "(ಥ_ಥ)",
    "(ง•̀_•́)ง",
    "(๑•̀ㅁ•́๑)✧",
    "(ﾉ◕ヮ◕)ﾉ*:･ﾟ✧",
    "ヽ(￣ω￣(￣ω￣〃)ゞ",
    "(*´∀`)~♥",
    "(´▽`ʃ♡ƪ)",
    "(",
    "˘ω˘",
    ")",
    "(っ˘ω˘ς)",
    "(๑˃̵ᴗ˂̵)",
    "(≧ω≦)",
    "(＠_＠)",
    "(+_+)",
    "(・ω・)",
    "(´・ω・`)",
    "(´；ω；`)",
    "(｡ﾟωﾟ｡)",
    "(๑￫ܫ￩)",
    "(๓´˘`๓)",
    "(｡◕‿◕｡)",
    "(◍•ᴗ•◍)",
    "(✿◠‿◠)",
    "(◕‿◕✿)",
    "(๑❛ᴗ❛๑)",
    "(≖ᴗ≖)",
    "ψ(｀∇´)ψ",
    "(ง'̀-'́)ง",
    "(ﾉಥ益ಥ)ﾉ",
    "(>ω<)",
    "(/ω＼)",
    "(⁄",
    "⁄>⁄",
    "▽",
    "⁄<⁄",
    "⁄)",
    "(,•_•,)",
    "(づ￣",
    "³￣)づ",
    "(っ´ω`)ﾉ(╥ω╥)",
    "(๑•́",
    "₃",
    "•̀๑)",
    "(",
    "ﾟ∀ﾟ)o彡°",
    "ヾ(≧▽≦*)o",
    "(*ﾟ∀ﾟ*)",
    "(",
    "´_ゝ`)",
    "(・へ・)",
    "(￣～￣)",
    "(¬‿¬)",
    "ᕕ(",
    "ᐛ",
    ")ᕗ",
    "(ง",
    "•̀_•́)ง",
    "(っ°Д°;)っ",
    "_(:з」∠)_",
    "_(┐「ε:)_",
]


def parse(path):
    cats = OrderedDict((name, []) for name in [
        "表情", "手势", "人物", "人物动作", "职业", "奇幻人物",
        "人物活动", "运动", "休息", "家庭", "身体",
        "动物", "食物", "活动", "旅行", "物件", "符号", "旗帜",
        "爱心", "颜文字",
    ])
    cats["颜文字"] = list(KAOMOJI)
    PEOPLE_SUBGROUPS = {
        "hand-fingers-open": "手势", "hand-fingers-partial": "手势",
        "hand-single-finger": "手势", "hand-fingers-closed": "手势",
        "hands": "手势", "hand-prop": "手势", "person": "人物",
        "person-gesture": "人物动作", "person-role": "职业",
        "person-fantasy": "奇幻人物", "person-activity": "人物活动",
        "person-sport": "运动", "person-resting": "休息",
        "family": "家庭", "body-parts": "身体", "person-symbol": "人物",
    }
    group = sub = None
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line.startswith("# group:"):
                group = line.split(":", 1)[1].strip()
                continue
            if line.startswith("# subgroup:"):
                sub = line.split(":", 1)[1].strip()
                continue
            if not line or line.startswith("#"):
                continue
            if "fully-qualified" not in line:
                continue
            code_part, name_part = line.split(";", 1)
            chars = "".join(chr(int(c, 16)) for c in code_part.split())
            name = name_part.split("#")[1].strip().lower() if "#" in name_part else ""
            group = group or ""
            if group == "Component" or sub in SKIP_SUBS:
                continue
            if sub in HEART_SUBS or "heart" in name:
                cats["爱心"].append(chars)
            elif group == "People & Body":
                cats[PEOPLE_SUBGROUPS.get(sub, "人物")].append(chars)
            elif group in GROUPS:
                cats[GROUPS[group]].append(chars)
    return cats


def main():
    src = sys.argv[1] if len(sys.argv) > 1 else None
    if not src or not os.path.isfile(src):
        raise SystemExit("用法: python gen_emoji.py path/to/emoji-test.txt")
    out = sys.argv[2] if len(sys.argv) > 2 else DEFAULT_OUT
    digest = hashlib.sha256()
    with open(src, "rb") as source_file:
        for chunk in iter(lambda: source_file.read(1024 * 1024), b""):
            digest.update(chunk)
    actual_sha256 = digest.hexdigest()
    if actual_sha256 != SOURCE_SHA256:
        raise SystemExit(
            "Emoji source SHA-256 mismatch: expected %s, got %s"
            % (SOURCE_SHA256, actual_sha256)
        )
    with open(src, encoding="utf-8") as source_file:
        version_line = next(
            (line.strip() for line in source_file if line.startswith("# Version:")),
            None,
        )
    if version_line != "# Version: " + SOURCE_VERSION:
        raise SystemExit(
            "Expected Unicode Emoji %s source, got %r"
            % (SOURCE_VERSION, version_line)
        )
    cats = parse(src)
    lines = []
    total = 0
    for name, items in cats.items():
        # 同一分类内去重，保留首次出现顺序
        uniq = list(dict.fromkeys(items))
        total += len(uniq)
        lines.append(name + "\t" + " ".join(uniq))
        print("  %-4s %d 个" % (name, len(uniq)))
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")
    print("合计 %d 个表情，%.1f KB -> %s" % (total, os.path.getsize(out) / 1024.0, out))


if __name__ == "__main__":
    main()
