# Dictionary and asset scripts

The repository-level build scripts live here so the project root stays focused on Android/Gradle configuration.

## Active generators

- `gen_pinyin.py`: builds the offline pinyin TSV from the pinned Rime Ice source.
- `gen_wubi.py`: converts the pinned Rime Wubi 86 dictionary to TSV.
- `gen_stroke.py`: converts the attributed stroke source into the app TSV.
- `gen_u_mode.py`: converts the pinned BabelStone IDS data into U-mode lookup entries.
- `gen_emoji.py`: converts a supplied Unicode emoji-test input into the local emoji panel TSV.
- `add_modern.py`: appends the maintained modern-word additions to the pinyin TSV.
- `build_jyutping.py`: converts the pinned Rime Cantonese source files.

Run scripts from the repository root, for example:

```bash
python3 scripts/gen_pinyin.py --dict-dir build/rime-ice
python3 scripts/gen_stroke.py
```

## Legacy tools

`legacy/gen_dict.py` and `legacy/extra_words.py` are retained only as historical, deprecated utilities. They depend on old external workspace inputs and are not part of the release dictionary pipeline. Do not use them to generate release assets.
