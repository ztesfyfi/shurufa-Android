# 构建、发布与贡献指南

## 1. 环境要求

| 工具 | 版本/要求 |
|---|---|
| JDK | 17 |
| Gradle | 8.9（CI 使用 Gradle Setup Action） |
| Android SDK Platform | 35 |
| Android Build Tools | 35.0.0 |
| Node.js | 20+（Cloudflare Worker 自动化测试） |
| Python | 3（构建拼音、五笔、笔画、U 拆字及粤拼词库） |

Android 项目使用 Android Gradle Plugin 8.6.1。首次构建需要下载 Gradle、Android SDK 组件和依赖。

## 2. 本地构建与测试

运行输入引擎单元测试及词库生成器检查：

~~~bash
python3 -m unittest discover -s tests -v
~~~

运行输入引擎单元测试：

~~~bash
gradle testDebugUnitTest --no-daemon
~~~

构建 Debug APK：

~~~bash
gradle assembleDebug --no-daemon
~~~

输出：

app/build/outputs/apk/debug/app-debug.apk

运行 Cloudflare Worker 鉴权测试（Node.js 20+，无需第三方 npm 依赖）：

~~~bash
node --test cloudflare-sync/worker/index.test.js
~~~

完整词库由固定上游版本生成，和 Android 测试/Release CI 使用同一套步骤：

~~~bash
# 生成拼音词库（含 Rime Ice 41448 大字表）
python3 scripts/gen_pinyin.py --dict-dir build/rime-ice

# 生成 86 五笔词库（固定 Rime Wubi commit）
mkdir -p build/rime-wubi
curl -fL https://raw.githubusercontent.com/rime/rime-wubi/3c3ae84262477f41dadb20aff6bc2b39fa3b38de/wubi86.dict.yaml -o build/rime-wubi/wubi86.dict.yaml
python3 scripts/gen_wubi.py build/rime-wubi/wubi86.dict.yaml

# 从仓库内带来源说明的 scripts/stroke_source.dict.yaml 生成扩展笔画词库
python3 scripts/gen_stroke.py

# 生成 U 拆字数据（BabelStone IDS，固定提交）
curl -fL https://raw.githubusercontent.com/mandel59/babelstone-ids/6d0989b007bdfa566a864419448b125799ef5f9f/IDS.TXT -o build/IDS.TXT
python3 scripts/gen_u_mode.py build/IDS.TXT

# 生成粤拼词库时，按 CI workflow 下载固定版本源 YAML，再执行：
python3 scripts/build_jyutping.py
~~~

生成后的文件位于 app/src/main/assets/。Rime Ice 拼音词库按 GPL-3.0 分发，Rime Wubi 词库按 LGPL-3.0 分发；BabelStone IDS 结构数据按其文件头声明可自由使用；对应许可证文本随 APK assets 一起提供。构建前请阅读 docs/THIRD_PARTY_NOTICES.md。不要将旧的来源未核实 pinyin_words.tsv 自动复制为 pinyin_extra.tsv；个人自造词应通过 App 的 TSV 导出/导入迁移。

## 3. 正式签名 Release

正式版只能由 .github/workflows/android-release.yml 在推送稳定版本 Tag 时构建并发布。Tag 格式：

vMAJOR.MINOR.PATCH，例如 v2.1.0。

Release 工作流会：
1. 运行 Worker 鉴权测试和输入引擎回归测试。
2. 获取固定版本的粤拼词库并转换。
3. 使用 GitHub Actions Secrets 中的正式签名 JKS 构建 assembleRelease。
4. 检查包名、版本号和 APK 签名。
5. 生成 SHA-256、构建信息及签名证书信息。
6. 将 APK 和校验文件发布到 GitHub Releases。

### 必需的 GitHub Actions Secrets

在仓库 Settings → Secrets and variables → Actions 添加：

| Secret 名称 | 内容 |
|---|---|
| MYIME_KEYSTORE_BASE64 | 正式 JKS/keystore 文件的 Base64 内容 |
| MYIME_KEYSTORE_PASSWORD | keystore 密码 |
| MYIME_KEY_ALIAS | 签名 alias |
| MYIME_KEY_PASSWORD | alias 对应的 key 密码 |

私钥和密码不得提交到仓库、写入 Gradle 文件或打印到 Actions 日志。应离线备份 JKS，并确保后续所有版本继续使用同一签名证书。**如果不能确认历史 APK 的签名证书，不要直接发布会覆盖旧版的正式 APK；应先比对现有 Release APK 的证书指纹。**

当前仓库没有提交正式签名私钥；没有配置上述 Secrets 时，正式 Release 工作流会主动失败，不会退回 Debug 签名或生成冒充正式版的 APK。

版本号规则：
- Tag 的 v 前缀不写入 Android versionName，例如 v2.1.0 → 2.1.0。
- versionCode 按 MAJOR × 1,000,000 + MINOR × 1,000 + PATCH 计算。
- 当前 Debug 测试版版本号由测试工作流单独递增；不要将 Debug APK 当作 Release APK。

## 4. 贡献流程

1. 从最新 main 创建功能分支；不要直接推送到 main。
2. 一个 PR 尽量只处理一个主题，说明用户可见变化、风险和兼容性。
3. 修改词库、皮肤、Emoji 或其他资源时，同一 PR 必须更新 docs/THIRD_PARTY_NOTICES.md，记录上游、固定版本、许可证、署名和再分发条件。
4. 修改 Cloudflare Worker 时，必须增加/更新 Node 测试，覆盖未认证、错误 Token、有效 Token 和错误请求。
5. 提交前运行 Android 单元测试、Worker 测试和 Debug 构建。
6. 不提交 keystore、密码、用户词频、剪贴板内容、个人常用语或真实 Token。
7. PR 合并前确认 CI 成功；涉及输入法核心行为时补充真机验证记录。

## 5. 安全与隐私

- 输入法不应记录或上传用户原始输入文本、候选内容和剪贴板内容。
- Cloudflare 同步必须使用 HTTPS 和至少 32 字符的 SYNC_TOKEN。
- 崩溃诊断如后续实现，应默认本地保存，用户主动导出；不得默认上传输入内容。
- 词库和皮肤包应视为数据，不执行其中的脚本或可执行文件。
