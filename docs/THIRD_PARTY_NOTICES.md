# 第三方资源来源与许可审计

> 审计状态：进行中。此文件记录当前仓库可从源码和构建脚本直接确认的信息，不把“公开可下载”推定为“允许再分发”。未完成授权核验的资源应视为**待审计**，不得据此宣称项目全部资源均可自由分发。

## 审计规则

每项资源必须记录：上游项目/作者、固定版本或提交、原始文件、许可证及版本、署名要求、修改方式、再分发条件、证据链接。仅有来源线索而没有可核实许可文本时，状态仍为待审计。

## 资源清单

| 资源/文件 | 当前可确认的来源线索 | 当前许可状态 | 当前处理 |
|---|---|---|---|
| 粤拼：构建时下载的 `jyut6ping3.chars.dict.yaml`、`jyut6ping3.words.dict.yaml` | Rime Cantonese；固定提交 `ac277184f161f297c2031b497588975234019f9d`；见 `scripts/build_jyutping.py` | CC BY 4.0；仓库内已有署名和转换说明 | 已记录；继续核对上游 LICENSE 与署名完整性 |
| 粤拼许可说明 | `app/src/main/assets/licenses/Jyutping-CC-BY-4.0.txt` | CC BY 4.0；固定版本 README/schema 提供 CanCLID 项目归属及贡献者名单 | 已补充贡献者姓名、上游版本、转换修改说明及许可 URI；构建 APK 时随包提供 |
| 拼音词库：pinyin_words.tsv | Rime Ice 固定提交 `1b6b7d8f02889df9a7fb17e6597bcb4b3835c8f9` 的 6 个 `cn_dicts/*.dict.yaml` 文件；生成脚本 `scripts/gen_pinyin.py`；上游来源明细见固定版本 `others/docs/Credits.md` | **复合数据、多重许可，不能笼统标成 GPL-3.0**：Rime Ice 仓库 LICENSE 为 GPL-3.0；Credits 另列 Unihan（Unicode License v3）、简化字八股文（LGPL-3.0）、THUOCL（MIT）、腾讯词向量（CC BY 3.0，@Huandeep 整理）、华宇野风（Public Domain），并列出现代汉语常用词表和通用规范汉字表但未在该 Credits 文件中单独给出许可 | 已补充 `Rime-Ice-THIRD-PARTY-NOTICE.txt` 与 `THUOCL-MIT.txt`；Unicode-3.0.txt 与 Rime-Wubi-LGPL-3.0.txt 分别覆盖相同版本的上游许可正文。腾讯数据保留 CC BY 3.0 URI 和署名说明。现代汉语常用词表、通用规范汉字表的原始许可链仍待核实；复合 TSV 逐行来源无法仅凭 Credits 证明，发布前继续审查。pinyin_extra.tsv 仅作为显式可选扩展，不再自动导入历史词库 |
| 笔画词库：stroke_source.dict.yaml → stroke_words.tsv | 与 rime/rime-stroke 固定提交 `1e8fff9b9494ddec23b0cbc526bcfd8171a6fd48` 的 `stroke.dict.yaml` 规范化换行后内容完全一致（3,055,112 字符）；文件头注明 CNS11643 主码表、北大中文论坛附码表、宋天 Ext J 扩充；生成脚本 scripts/gen_stroke.py | **上游许可已核实，底层附码表来源保留说明**：固定上游仓库 `LICENSE` 为 LGPL-3.0，`AUTHORS` 对 CNS 数据及宋天扩充作了 LGPL 再分发说明；CNS11643 官方数据另适用政府资料开放授权条款第 1 版并要求署名。北大论坛附码表的独立原始授权材料未单独找到，但该内容已包含在上游明确以 LGPL-3.0 发布的完整词表中 | 以固定上游版本为来源，随包提供 Rime Stroke LGPL-3.0 文本和 CNS11643 署名 notice；保留北大论坛整理者归属说明，不再把整份词表简单标为“未核实许可”，但记录原始论坛授权证据缺口 |
| U 模式拆字数据：u_components.tsv | BabelStone IDS.TXT（Unicode 16.0，97,680 条），由 Andrew West 整理；固定镜像提交 `6d0989b007bdfa566a864419448b125799ef5f9f`；由 `scripts/gen_u_mode.py` 生成 | IDS 结构序列为事实数据；上游文件说明其不受版权保护，可个人/商业使用，无需许可或署名（仍在文档中致谢原作者） | 仅提取可映射到拼音的部件并生成检索表；IDS 描述具有地区字形差异，不保证所有部件均能拼音映射；最终显示取决于系统字体 |
| 五笔词库（本次构建生成） | rime/rime-wubi 的 wubi86.dict.yaml；固定提交 `3c3ae84262477f41dadb20aff6bc2b39fa3b38de`；`AUTHORS` 将字典归于 acevery（Yu Yuwei），由 ibus-table 派生，并基于王永民原作；见 `scripts/gen_wubi.py` | 上游仓库 LGPL-3.0；AUTHORS 对原始作品标注 Public Domain | APK assets 已附 `Rime-Wubi-LGPL-3.0.txt` 和新增 `Rime-Wubi-NOTICE.txt`，保留派生来源与作者归属 |
| Emoji：`emoji.tsv` | Unicode Emoji 17.0 官方 `emoji-test.txt`；固定 URL `https://www.unicode.org/Public/17.0.0/emoji/emoji-test.txt`；SHA-256 `1d8a944f88d7952f7ef7c5167fef3c67995bcae24543949710231b03a201acda`；生成脚本 `scripts/gen_emoji.py` | Unicode License v3（SPDX：Unicode-3.0）；官方许可文本已加入 `app/src/main/assets/licenses/Unicode-3.0.txt` | 构建时校验版本头和 SHA-256，重新生成到临时文件，并与提交的 `emoji.tsv` 逐字节比较；CI 通过后可确认可复现。颜文字为项目手写清单，不来自 Unicode 数据 |
| 内置皮肤：`app/src/main/assets/skins/*.json`（8 款） | 已检查 8 个 JSON，内容仅为键盘背景、按键、文字、描边、强调色的十六进制颜色值，`bgImage` 均为空；未发现图片、字体或外部资源引用 | 未发现第三方图像/字体素材；颜色配置看起来是项目内参数，但原创性仍需维护者确认 | 目前作为纯色主题配置保留；由维护者确认配色为自行设计/选取，若来源于第三方主题则补充作者与许可 |
| 搜狗 `.ssf` / `.zip` 导入 | 用户自行选择并导入的外部皮肤包；解析器位于 `SogouSkin.java` | 导入包的许可由各自作者决定，不因解析器存在而获得再分发权 | 仅限用户自行导入/使用；不得将用户导入资源自动打包或上传到项目服务器 |

## 本轮固定上游与许可文件

- Rime Ice：https://github.com/iDvel/rime-ice，固定提交 1b6b7d8f02889df9a7fb17e6597bcb4b3835c8f9，LICENSE 为 GNU GPL-3.0。用于本轮构建生成的拼音词库，包含 41448 大字表。对应许可文本已放入 app/src/main/assets/licenses/Rime-Ice-GPL-3.0.txt。
- Rime Ice 固定版本的 `others/docs/Credits.md` 另列出词库组成来源及各自许可：Unihan（Unicode License v3）、华宇野风（Public Domain）、简化字八股文（LGPL-3.0）、THUOCL（MIT）、腾讯词向量（CC BY 3.0，@Huandeep 整理）；同时列出现代汉语常用词表、通用规范汉字表，但未在该 Credits 文件中为二者分别提供许可文本。已新增 `app/src/main/assets/licenses/Rime-Ice-THIRD-PARTY-NOTICE.txt` 和 `THUOCL-MIT.txt`；腾讯 CC BY 3.0 许可 URI 及署名/修改说明记入 notice。该生成词库为多来源合并产物，不能仅凭 Rime Ice 仓库 LICENSE 将每条数据归为 GPL-3.0；未明确的来源授权继续标记待核实。
- BabelStone IDS：https://www.babelstone.co.uk/CJK/IDS.HTML；镜像 https://github.com/mandel59/babelstone-ids，固定提交 `6d0989b007bdfa566a864419448b125799ef5f9f`。IDS.TXT 文件头说明 IDS 序列属于事实数据、不受版权保护，可个人或商业使用，无需许可或署名；项目仍记录作者与来源。
- Unicode Emoji：官方 Emoji 17.0 `emoji-test.txt` 固定 SHA-256 为 `1d8a944f88d7952f7ef7c5167fef3c67995bcae24543949710231b03a201acda`。生成器会校验版本头与哈希；Android Test APK 和 Signed Release 工作流会重新生成临时 TSV，并与已提交 `emoji.tsv` 执行逐字节比较。Unicode License v3（SPDX：Unicode-3.0）文本已放入 `app/src/main/assets/licenses/Unicode-3.0.txt`。最终可复现状态以最新两个工作流均通过为准。参考：https://www.unicode.org/Public/17.0.0/emoji/emoji-test.txt、https://www.unicode.org/license.txt。
- 皮肤：已逐一检查 8 个 `skins/*.json`，均只含十六进制颜色参数且 `bgImage` 为空，未发现外部图片或字体文件引用。暂未发现需要单独附带的第三方素材许可；仍需维护者确认这些配色方案并非从其他主题包直接复制。
- Rime Stroke：https://github.com/rime/rime-stroke，固定提交 `1e8fff9b9494ddec23b0cbc526bcfd8171a6fd48`。本仓 `scripts/stroke_source.dict.yaml` 与该提交的 `stroke.dict.yaml` 在统一换行符后逐字符一致（3,055,112 字符），没有额外拼接或改写上游内容。上游 `LICENSE` 为 GNU LGPL-3.0；`AUTHORS` 列出四季的風、雪齋、Kunki Chou，并说明 CNS11643 主码表依 CNS 授权声明后以 LGPL 再分发，宋天的 Ext J 超集扩充也标注 LGPL。上游文件头同时将附码表来源归于北大中文论坛并列出孙海峰、徐孟罗、唐捺之、谢振斌。项目已将 LGPL-3.0 文本加入 `app/src/main/assets/licenses/Rime-Stroke-LGPL-3.0.txt`。证据：固定提交的 `stroke.dict.yaml`、`AUTHORS`、`LICENSE`。 已新增 `Rime-Stroke-NOTICE.txt` 将上述作者、CNS11643、北大论坛附码表及宋天归属随 APK 一并保留。
- CNS11643 全字库：https://www.cns11643.gov.tw/pageView.jsp?ID=59&SN=&lang=zh；官方授权页明确列出「政府資料開放授權條款－第1版」，允许重制、编辑、公开传输及其他利用，并要求公开使用时注明来源。署名通知已加入 `app/src/main/assets/licenses/CNS11643-Open-Government-Data-License-1.0-NOTICE.txt`。完整条款：https://data.gov.tw/license。
- **保留说明**：北大中文论坛附码表的原始论坛帖子/单独授权文本尚未独立找到。当前再分发依据是其已包含在固定 Rime Stroke 上游提交中，且该上游仓库以 LGPL-3.0 发布；本项目保留文件头所列来源与整理者，不把“上游许可”扩大解释为对原始论坛权利链的独立法律意见。若要进一步消除该缺口，仍可联系上游维护者或原整理者确认。
- Rime Wubi：https://github.com/rime/rime-wubi，固定提交 3c3ae84262477f41dadb20aff6bc2b39fa3b38de，LICENSE 为 GNU LGPL-3.0。用于本轮构建生成的 86 五笔词库。对应许可文本已放入 app/src/main/assets/licenses/Rime-Wubi-LGPL-3.0.txt。
- Rime Wubi 固定提交 `AUTHORS` 还注明 `wubi86.dict.yaml` 由 acevery（Yu Yuwei）从 ibus-table 派生，并基于王永民（Wang Yongmin）的 Public Domain 原作。新增 `Rime-Wubi-NOTICE.txt`，与 LGPL-3.0 文本一起随 APK 保留该来源说明。
- 构建流程从固定提交下载上游原始词表，不使用浮动的 main/master。Rime Ice GPL-3.0 许可会随生成词库进入 APK；这不是宽松许可，发布前必须按 GPL-3.0 要求履行相应义务。
- pinyin_words.tsv 已由固定版本 Rime Ice 重新生成并提交；生成流程不再把旧词库自动复制成 pinyin_extra.tsv，避免来源不明的数据继续混入新构建。

## 项目代码许可

仓库根目录 `LICENSE` 已采用 **Apache License 2.0（Apache-2.0）**，仅适用于项目维护者原创且有权许可的源代码及项目文档。该许可证不覆盖第三方词库、字形/拆字数据、Emoji、皮肤、字体、图片、音效、模型或依赖项；这些资源仍须分别遵守各自许可、署名和再分发条件。

## 审计完成标准

- [ ] 每个词库均能追溯到上游仓库、固定版本/提交和原始文件。
- [ ] 每个来源均已核实许可证原文、版本、署名及再分发条件。
- [ ] 对多来源合并词库，逐个来源核验，不以其中一个许可证覆盖其他来源。
- [ ] 对不允许再分发或无法核实授权的资源，替换、移除或停止随 APK 分发。
- [ ] APK 中保留所需的 NOTICE、署名和许可文本。
- [x] 根目录 Apache-2.0 LICENSE 与第三方资源许可边界已在 README 和本文件中明确；仍需持续核验每项资源。

## 当前审计结论

截至本次审计，笔画源文件已确认与固定 Rime Stroke 提交内容一致，上游仓库以 LGPL-3.0 发布；CNS11643 主码表还须按政府资料开放授权条款第 1 版署名。北大中文论坛附码表保留原始帖子/独立授权证据缺口。粤拼、五笔及 U 模式的来源与许可记录见上文。拼音词库已进一步拆分核对 Rime Ice Credits 中列出的多重数据许可，并补充 THUOCL MIT 文本与复合来源 notice；但现代汉语常用词表、通用规范汉字表的单独授权链，以及合并后 TSV 的逐条来源映射仍未完全核实，不能宣称拼音词库许可审计完成。Emoji 已追溯至 Unicode Emoji 17.0 官方 `emoji-test.txt`，固定 SHA-256 和生成脚本校验已加入；最新 Android CI 与测试 APK 构建均通过。8 款内置皮肤目前仅发现纯色参数，未发现第三方图像/字体，但仍需维护者确认配色原创性。该结论不是法律意见，也不构成对任何待审计资源的授权确认。

- 粤拼：固定 Rime Cantonese 版本的 `jyut6ping3.schema.yaml` 列出贡献者，README 说明项目由 CanCLID 开发维护并将主数据按 CC BY 4.0 发布。APK 中 `Jyutping-CC-BY-4.0.txt` 已记录贡献者名单、转换修改说明和许可 URI。
