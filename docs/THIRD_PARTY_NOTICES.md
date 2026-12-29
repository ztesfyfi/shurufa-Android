# 第三方资源来源与许可审计

> 审计状态：进行中。此文件记录当前仓库可从源码和构建脚本直接确认的信息，不把“公开可下载”推定为“允许再分发”。未完成授权核验的资源应视为**待审计**，不得据此宣称项目全部资源均可自由分发。

## 审计规则

每项资源必须记录：上游项目/作者、固定版本或提交、原始文件、许可证及版本、署名要求、修改方式、再分发条件、证据链接。仅有来源线索而没有可核实许可文本时，状态仍为待审计。

## 资源清单

| 资源/文件 | 当前可确认的来源线索 | 当前许可状态 | 当前处理 |
|---|---|---|---|
| 粤拼：构建时下载的 `jyut6ping3.chars.dict.yaml`、`jyut6ping3.words.dict.yaml` | Rime Cantonese；固定提交 `ac277184f161f297c2031b497588975234019f9d`；见 `scripts/build_jyutping.py` | CC BY 4.0；仓库内已有署名和转换说明 | 已记录；继续核对上游 LICENSE 与署名完整性 |
| 粤拼许可说明 | `app/src/main/assets/licenses/Jyutping-CC-BY-4.0.txt` | 声明 CC BY 4.0，署名 Rime Cantonese contributors | 保留；发布包需包含可访问的署名/许可文本 |
| 拼音词库：pinyin_words.tsv | Rime Ice：cn_dicts/8105.dict.yaml、base.dict.yaml、ext.dict.yaml、tencent.dict.yaml、41448.dict.yaml、others.dict.yaml；固定提交 1b6b7d8f02889df9a7fb17e6597bcb4b3835c8f9；生成脚本 gen_pinyin.py | GPL-3.0；上游 LICENSE 已核对 | 已重新生成并提交（247,272 条：46,272 单字 + 201,000 多字词，含 41448 大字表）；APK assets 附 Rime-Ice-GPL-3.0.txt。pinyin_extra.tsv 仅作为显式可选扩展，不再自动导入历史词库 |
| 笔画词库：stroke_source.dict.yaml → stroke_words.tsv | 基于 rime/rime-stroke；文件头注明主码表来自 CNS11643 全字库、Kunki Chou 整理，附码表来自北大中文论坛（孙海峰、徐孟罗、唐捺之、谢振斌），Ext J 超集扩充来自宋天；生成脚本 gen_stroke.py | **部分核实、仍有保留项**：rime-stroke 仓库 LICENSE 为 LGPL-3.0，AUTHORS 明确记载 CNS 数据依其授权声明后以 LGPL 再分发，宋天数据标注 LGPL；CNS11643 官方数据另适用政府资料开放授权条款第 1 版并要求署名。北大中文论坛附码表的原始许可/再授权证据尚未独立找到 | 已将 Rime Stroke LGPL-3.0 文本及 CNS11643 署名通知加入 APK assets；在北大论坛附码表授权确认前，笔画词库不标记为完全清权，正式发行前需取得确认或剔除该部分 |
| U 模式拆字数据：u_components.tsv | BabelStone IDS.TXT（Unicode 16.0，97,680 条），由 Andrew West 整理；固定镜像提交 `6d0989b007bdfa566a864419448b125799ef5f9f`；由 `gen_u_mode.py` 生成 | IDS 结构序列为事实数据；上游文件说明其不受版权保护，可个人/商业使用，无需许可或署名（仍在文档中致谢原作者） | 仅提取可映射到拼音的部件并生成检索表；IDS 描述具有地区字形差异，不保证所有部件均能拼音映射；最终显示取决于系统字体 |
| 五笔词库（本次构建生成） | rime/rime-wubi 的 wubi86.dict.yaml；固定提交 3c3ae84262477f41dadb20aff6bc2b39fa3b38de；见 gen_wubi.py | LGPL-3.0；上游 LICENSE 已核对 | 构建时固定提交下载并转换；APK assets 中附 Rime-Wubi-LGPL-3.0.txt |
| Emoji：`emoji.tsv` | 当前文件为按类别分组的 Unicode emoji 字符/序列清单，没有发现自带位图或矢量表情图；未找到生成脚本、上游版本或原始来源 | **来源版本待审计**。Unicode 官方 FAQ 说明字符本身可直接用于产品；但若该清单复制/改编自 Unicode 发布目录中的数据文件，则数据文件适用 Unicode License v3，仍需确定实际来源与版本 | 仅打包 Unicode 字符序列，不含第三方表情图片；保留来源未明状态，后续追溯生成来源或以固定版本官方数据重建，并附 Unicode License v3 |
| 内置皮肤：`app/src/main/assets/skins/*.json`（8 款） | 已检查 8 个 JSON，内容仅为键盘背景、按键、文字、描边、强调色的十六进制颜色值，`bgImage` 均为空；未发现图片、字体或外部资源引用 | 未发现第三方图像/字体素材；颜色配置看起来是项目内参数，但原创性仍需维护者确认 | 目前作为纯色主题配置保留；由维护者确认配色为自行设计/选取，若来源于第三方主题则补充作者与许可 |

| 搜狗 `.ssf` / `.zip` 导入 | 用户自行选择并导入的外部皮肤包；解析器位于 `SogouSkin.java` | 导入包的许可由各自作者决定，不因解析器存在而获得再分发权 | 仅限用户自行导入/使用；不得将用户导入资源自动打包或上传到项目服务器 |

## 本轮固定上游与许可文件

- Rime Ice：https://github.com/iDvel/rime-ice，固定提交 1b6b7d8f02889df9a7fb17e6597bcb4b3835c8f9，LICENSE 为 GNU GPL-3.0。用于本轮构建生成的拼音词库，包含 41448 大字表。对应许可文本已放入 app/src/main/assets/licenses/Rime-Ice-GPL-3.0.txt。
- BabelStone IDS：https://www.babelstone.co.uk/CJK/IDS.HTML；镜像 https://github.com/mandel59/babelstone-ids，固定提交 `6d0989b007bdfa566a864419448b125799ef5f9f`。IDS.TXT 文件头说明 IDS 序列属于事实数据、不受版权保护，可个人或商业使用，无需许可或署名；项目仍记录作者与来源。\n- Unicode Emoji：`emoji.tsv` 当前只有 Unicode emoji 字符/序列和本地分类，没有内置图像。Unicode FAQ 说明字符本身无需额外许可即可用于产品；Unicode 发布目录中的数据文件则通常适用 Unicode License v3。因仓库尚无生成脚本和来源版本记录，当前不把该 TSV 宣称为已完成许可审计。参考：https://unicode.org/faq/font_keyboard.html、https://www.unicode.org/copyright.html、https://www.unicode.org/license.txt。
- 皮肤：已逐一检查 8 个 `skins/*.json`，均只含十六进制颜色参数且 `bgImage` 为空，未发现外部图片或字体文件引用。暂未发现需要单独附带的第三方素材许可；仍需维护者确认这些配色方案并非从其他主题包直接复制。
- Rime Stroke：https://github.com/rime/rime-stroke；上游 `AUTHORS` 明确列出四季的風、雪齋、Kunki Chou，并说明 CNS11643 数据依据其授权声明以 LGPL 再分发；宋天的超集扩充亦标注 LGPL。上游 `LICENSE` 为 GNU LGPL-3.0。项目已将该许可证文本加入 `app/src/main/assets/licenses/Rime-Stroke-LGPL-3.0.txt`。证据：`AUTHORS`、`LICENSE`。
- CNS11643 全字库：https://www.cns11643.gov.tw/pageView.jsp?ID=59&SN=&lang=zh；官方授权页明确列出「政府資料開放授權條款－第1版」，允许重制、编辑、公开传输及其他利用，并要求公开使用时注明来源。署名通知已加入 `app/src/main/assets/licenses/CNS11643-Open-Government-Data-License-1.0-NOTICE.txt`。完整条款：https://data.gov.tw/license。
- **未关闭项**：Rime `stroke.dict.yaml` 文件头注明附码表来自北大中文论坛，并列出整理者，但在本轮可核验的 Rime `AUTHORS` 中未找到该论坛来源独立授权/再授权的明确说明。因此，不能仅凭仓库整体 LGPL 声明就断言该附码表权利链已完整；需向上游维护者/原整理者确认，或识别并移除该附码表部分后再作为清权资源发布。
- Rime Wubi：https://github.com/rime/rime-wubi，固定提交 3c3ae84262477f41dadb20aff6bc2b39fa3b38de，LICENSE 为 GNU LGPL-3.0。用于本轮构建生成的 86 五笔词库。对应许可文本已放入 app/src/main/assets/licenses/Rime-Wubi-LGPL-3.0.txt。
- 构建流程从固定提交下载上游原始词表，不使用浮动的 main/master。Rime Ice GPL-3.0 许可会随生成词库进入 APK；这不是宽松许可，发布前必须按 GPL-3.0 要求履行相应义务。
- pinyin_words.tsv 已由固定版本 Rime Ice 重新生成并提交；生成流程不再把旧词库自动复制成 pinyin_extra.tsv，避免来源不明的数据继续混入新构建。

## 项目代码许可

仓库根目录当前未发现 `LICENSE` 文件。**项目代码许可证尚未明确**，不能默认视为 MIT、Apache-2.0 或 GPL。应由项目维护者选择代码许可证后再新增根目录 LICENSE；第三方词库、皮肤、Emoji 数据仍需分别遵守各自许可，不能被项目代码许可证覆盖。

## 审计完成标准

- [ ] 每个词库均能追溯到上游仓库、固定版本/提交和原始文件。
- [ ] 每个来源均已核实许可证原文、版本、署名及再分发条件。
- [ ] 对多来源合并词库，逐个来源核验，不以其中一个许可证覆盖其他来源。
- [ ] 对不允许再分发或无法核实授权的资源，替换、移除或停止随 APK 分发。
- [ ] APK 中保留所需的 NOTICE、署名和许可文本。
- [ ] 根目录代码 LICENSE 与第三方资源许可边界清晰。

## 当前审计结论

截至本次审计，笔画词库的 CNS11643 主码表及宋天扩充部分已有官方/上游授权依据：CNS11643 采用政府资料开放授权条款第 1 版并需署名，Rime Stroke 仓库以 LGPL-3.0 发布且 AUTHORS 对相关数据作出来源说明。北大中文论坛附码表的原始授权链仍未独立核实，因此整份笔画词库暂不视为完全清权。粤拼、拼音、五笔及 U 模式的来源与许可记录见上文；Emoji 清单的实际上游版本仍待追溯；8 款内置皮肤目前仅发现纯色参数，未发现第三方图像/字体，但仍需维护者确认配色原创性。该结论不是法律意见，也不构成对任何待审计资源的授权确认。
