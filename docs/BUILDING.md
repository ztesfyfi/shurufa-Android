# 构建、发布与贡献指南

## 1. 环境要求

| 工具 | 版本/要求 |
|---|---|
| JDK | 17 |
| Gradle | 8.9（CI 使用 Gradle Setup Action） |
| Android SDK Platform | 35 |
| Android Build Tools | 35.0.0 |
| Node.js | 20+（Cloudflare Worker 自动化测试） |
| Python | 3（构建粤拼词库） |

Android 项目使用 Android Gradle Plugin 8.6.1。首次构建需要下载 Gradle、Android SDK 组件和依赖。

## 2. 本地构建与测试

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

粤拼词库由 CI 从固定的 Rime Cantonese commit 下载并转换。若本地要完整构建包含粤拼的 APK，应先按 .github/workflows/android-test-apk.yml 中的方式下载两个源 YAML 到 build/jyutping/，再运行 python3 scripts/build_jyutping.py。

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
