# Shurufa（MyIME）

**Shurufa** 是项目与仓库名称，**MyIME** 是 Android 应用当前使用的产品名称。Shurufa 是一款轻量、无广告的 Android 输入法，独立开发，个人输入数据由用户自行管理。

## 产品目标与优先级

本项目以「轻量、稳定、适合日常中文输入的自用 Android 输入法」为目标，不以复刻其他输入法为目标。

**主指标：日常中文输入的首候选命中率与手感稳定性。** 任何像素级对齐或辅助功能扩张，都不得拖慢主路径问题修复。

开发优先级：

1. **P0 输入正确性：** 候选准确度与首屏质量、空格/回车/回删语义、自造词学习和清空一致性、生僻字硬过滤。
2. **P1 输入手感与稳定：** 键盘生命周期稳定、打字态界面克制、词库加载失败可恢复、降低输入服务耦合。
3. **P2 辅助能力：** 云同步、皮肤、U 拆字及其他进阶工具。它们不得阻塞或降低主输入路径体验。

搜狗等产品只作为通用交互体验参考；「搜狗 1:1 迁移/像素级对齐」不是项目目标。相关探索应归档，不作为主线验收条件。

## 许可范围

本仓库中由项目维护者原创并有权许可的源代码及项目文档，采用 **Apache License 2.0（Apache-2.0）**，详见根目录 [LICENSE](LICENSE)。

**此许可不自动覆盖第三方或来源/授权尚未核实的内容。** 词库、字形/拆字数据、Emoji 数据、皮肤、字体、图片、音效、模型、依赖项及其他外部资源，均以其各自适用的许可和再分发条件为准。请查阅 [第三方资源与许可台账](docs/THIRD_PARTY_NOTICES.md)。标记为待审计的资源不因本仓库添加 Apache-2.0 LICENSE 而获得新的授权，也不应据此推定可自由再分发。

## 功能

- 拼音：全拼、简拼、智能拼音、九键
- 其他输入：笔画、86 版五笔、小鹤双拼、英文和数字
- 不提供手写输入：离线手写模型识别率不足，已从键盘和构建流程中移除
- 候选与学习：候选排序、联想、常用语、自造词和个人词频
- 个人词库：TXT/TSV/Rime YAML 导入、含拼音和权重的 TSV 导出，支持手动添加单字/词和本地缺失字反馈
- 生僻字输入：拼音、五笔、笔画扩展字符覆盖，独立 U 拆字模式，候选翻页与生僻字标记
- 输入辅助：符号、Emoji、剪贴板
- 外观：内置皮肤，支持导入兼容的 .ssf / .zip 皮肤包
- 云同步：通过用户自己的 Cloudflare Worker 同步个人词频、常用语和自造词

> 输入法功能和词库仍在持续整理。第三方词库的来源与许可会单独核查；不代表所有现有词库均为原创或已完成授权审计。

## 安装

正式版从 [GitHub Releases](https://github.com/ztesfyfi/shurufa-Android/releases) 获取，版本号采用 **2.x** 格式（当前最新为 **2.1.1**）。测试版 APK 可从 [GitHub Actions](https://github.com/ztesfyfi/shurufa-Android/actions) 的 Artifacts 下载；Debug APK 仅用于测试，不代表正式发行版。

1. 打开 [Releases](https://github.com/ztesfyfi/shurufa-Android/releases) 中的最新版本，下载 APK。
2. 安装 APK，在系统设置中启用 MyIME 并设为当前输入法。

## 生僻字与 U 拆字输入

- 设置中选择「U 拆字」后，直接输入部件的拼音顺序，例如「从」可按「人 + 人」输入 `renren`。U 模式根据固定版本 BabelStone IDS.TXT 的结构数据生成候选。
- 候选栏保留常用首屏；「更多」页面按页浏览后续候选，生僻字会带「·」标记，TalkBack 内容描述会说明「生僻字」。
- 拼音、五笔、笔画生成器覆盖 CJK 扩展区；Android 内部按 Unicode code point 识别单字，支持补充平面字符的候选和上屏。实际字形仍取决于系统字体是否包含该字。
- 设置中可手动添加「拼音 + 汉字/词」，也可把打不出的字暂存到本机并导出 TXT；反馈不会自动上传。

## 个人词库导入导出

在设置 → 个人词库中使用「导入词库（TXT / TSV / Rime YAML）」或「导出用户词库」。统一格式为 `拼音<TAB>词<TAB>权重`，例如 `ni hao<TAB>你好<TAB>8000`。也支持一行一个汉字/词的 TXT，应用会使用主词库为每个字尝试补拼音；多音字请优先使用带拼音的 TSV，以避免自动选音不准确。导入会合并，不会清空原有用户词。

旧版两列 `拼音<TAB>词` 会自动迁移为三列格式。

## Cloudflare 同步

1. 将仓库中的 cloudflare-sync Worker 部署到自己的 Cloudflare。
2. 在 Cloudflare Worker 中必须配置至少 32 个字符的 `SYNC_TOKEN` Secret。
3. 在输入法设置中填写 HTTPS Worker 地址和同一个 Token。
4. 保存后可手动同步，也可开启后台定时同步。

同步内容包括个人词频、常用语和自造词。同步采用双向合并，不是单向覆盖。

**升级顺序：** 请先将新版 Worker 部署到 Cloudflare 并配置 SYNC_TOKEN，再更新 Android App。旧版免密 Worker/客户端组合不能继续用于新版同步。

**安全要求：** 当前加固版本默认强制 Token。Worker 未配置至少 32 个字符的 `SYNC_TOKEN`、Token 为空或校验失败时，数据 API 一律拒绝访问（HTTP 401）。必须使用 HTTPS，不要将 Token 提交到仓库、公开日志或截图。

## 隐私

- 不接入搜狗账号或搜狗云服务。
- Cloudflare 同步目标由用户自行部署和配置。
- 请在部署前配置强 Token，并检查 Worker 的访问控制与 Cloudflare 账户设置。

## 从源码构建

需要 JDK 17、Gradle 8.9、Android SDK Platform 35 和 Build-Tools 35.0.0。构建与发布说明见 [docs/BUILDING.md](docs/BUILDING.md)，架构说明见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)，贡献指南见 [CONTRIBUTING.md](CONTRIBUTING.md)。

```bash
gradle assembleDebug
```

APK 输出位置：app/build/outputs/apk/debug/app-debug.apk。

## 开发与贡献

- [架构说明](docs/ARCHITECTURE.md)
- [构建与发布指南](docs/BUILDING.md)
- [更新日志](CHANGELOG.md)
- [贡献指南](CONTRIBUTING.md)
- [第三方资源与许可台账](docs/THIRD_PARTY_NOTICES.md)

## 反馈

请通过 [GitHub Issues](https://github.com/ztesfyfi/shurufa-Android/issues) 提交问题或建议。

## 许可与第三方资源

对搜狗输入法等产品的参考仅限通用交互体验，不复制专有资源或实现，详见 [搜狗体验参考与合规边界](docs/SOGOU_MIGRATION_BOUNDARY.md)。

代码与项目文档适用 Apache-2.0；第三方资源不适用该许可，除非其权利人另有明确授权。详细边界见上方「许可范围」及第三方资源台账。
