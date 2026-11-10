# MyIME

轻量、无广告的 Android 输入法。以常见输入法的使用体验为参考，独立开发，个人输入数据由用户自行管理。

## 功能

- 拼音：全拼、简拼、智能拼音、九键
- 其他输入：笔画、86 版五笔、小鹤双拼、英文和数字
- 不提供手写输入：离线手写模型识别率不足，已从键盘和构建流程中移除
- 候选与学习：候选排序、联想、常用语、自造词和个人词频
- 输入辅助：符号、Emoji、剪贴板
- 外观：内置皮肤，支持导入兼容的 .ssf / .zip 皮肤包
- 云同步：通过用户自己的 Cloudflare Worker 同步个人词频、常用语和自造词

> 输入法功能和词库仍在持续整理。第三方词库的来源与许可会单独核查；不代表所有现有词库均为原创或已完成授权审计。

## 安装

从 [GitHub Actions](https://github.com/ztesfyfi/shurufa-Android/actions) 下载最新测试版：

1. 打开最新一次成功的 **Android Test APK** 构建。
2. 在 Artifacts 下载 APK 压缩包并解压。
3. 安装 APK，在系统设置中启用 MyIME 并设为当前输入法。

测试版版本号从 **2.0bate1** 开始递增。Debug APK 用于测试，不代表正式发行版本。

## Cloudflare 同步

1. 将仓库中的 cloudflare-sync Worker 部署到自己的 Cloudflare。
2. 在输入法设置中填写 Worker 地址；如 Worker 配置了 SYNC_TOKEN，同时填写对应 Token。
3. 保存后可手动同步，也可开启后台定时同步。

同步内容包括个人词频、常用语和自造词。同步采用双向合并，不是单向覆盖。

**安全提示：** 当前 Worker 可按配置启用 Token。若未配置 Token，接口可能允许未认证访问；不要将免密 Worker 公开用于存放私人数据。

## 隐私

- 不接入搜狗账号或搜狗云服务。
- Cloudflare 同步目标由用户自行部署和配置。
- 请在部署前检查 Worker 的访问控制与 Cloudflare 账户设置。

## 从源码构建

需要 JDK 17、Gradle 8.9、Android SDK Platform 35 和 Build-Tools 35.0.0。

```bash
gradle assembleDebug
```

APK 输出位置：app/build/outputs/apk/debug/app-debug.apk。

## 反馈

请通过 [GitHub Issues](https://github.com/ztesfyfi/shurufa-Android/issues) 提交问题或建议。

## 许可与第三方资源

本仓库的代码、词库、皮肤及其他资源可能适用不同许可。使用或再分发前，请查看对应文件的来源说明和许可文件；未明确授权的第三方资源不应擅自再分发。