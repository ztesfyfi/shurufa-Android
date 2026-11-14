# sogou-study · 搜狗输入法逆向学习快照

> 这是 `com.sohu.inputmethod.sogou` **20.20.0 / versionCode 2650**（官网渠道包）的
> 反编译学习资料，属于个人研究用途。
>
> ⚠️ **本仓库为私有仓库，请保持私有**。压缩包里是搜狗的专有代码反编译产物，
> 版权归原权利人；不要公开、不要转发、不要重打包分发，也不要把代码搬进商业项目。
> 本目录下的 Markdown 分析文档是原创整理，可以随便用。

## 快照里有什么

| 文件 | 大小 | 内容 |
|---|---|---|
| `sogou-jadx-sources.zip` | 40.3 MB | jadx 1.5.6 全量反编译结果：**37,428 个 .java**（解压后 241 MB） |
| `sogou-dex-packages.zip` | 5.2 MB | `apkanalyzer dex packages` 的完整类/方法清单（解压后 59 MB / 66 万行），检索用 |
| `AndroidManifest.解码版.xml` | 0.17 MB | apktool 解出的明文清单（IME 服务、465 个 activity、59 权限、11 进程） |
| `apktool.yml` | — | apktool 的解码参数记录 |
| `assets-raw-清单.txt` | — | 76 个 `sgim_*.bin` 词库/模型文件，含字节数和文件头 hex |
| `搜狗输入法-结构分析.md` | — | 分层、JNI 接口、词库格式、工程手法、可借鉴点 |
| `关键片段.md` | — | 没被混淆的骨架：清单声明、服务回调、JNI 命名分布、上屏兜底 |
| `操作手册.md` | — | 工具用法、关键类速查表、建议的学习顺序 |
| `打开jadx-gui.cmd` | — | 本地工作区用的 GUI 启动器（写死了 JDK 17 路径，按需改） |
| `SHA256.txt` | — | 全部文件的校验和 |

## 故意没传的东西

- **APK 本体**（98.5 MB）：按你的要求不传。官网可下，本地桌面也有一份。
- **反编译工具**：jadx / apktool 是开源工具，体积大且随时能下，按 `操作手册.md` 里的
  GitHub Release 地址取即可，不占仓库空间。
- **apktool 解出的 res/assets 全量**（211 MB）：都是 APK 里原样拷出来的资源，
  信息量低，压缩后仍很大；只留下明文清单和 `assets/raw` 文件清单。

## 还原成本地工作区

```bash
git clone <本仓库> sogou-study && cd sogou-study
mkdir -p re-sogou/out
unzip sogou-jadx-sources.zip -d re-sogou/out/jadx/          # → sources/*.java
unzip sogou-dex-packages.zip  -d re-sogou/out/              # → dex_packages.txt
```

把 APK 放到 `re-sogou/apk/sogou-20.20.0.apk`、工具放到 `re-sogou/tools/`，
就是完整工作区，可以直接跑 `操作手册.md` 里的所有命令。

## 一句话结论

`SogouIME`（629 行）→ `BaseInputMethodService`（389 行）→
`PinyinInputLogic`（4,873 行）→ `IMECoreInterface`（5,879 行）→
`IMENativeInterface`（**353 个 native 方法**）→ `libsogouime64.so`（12.9 MB）。
**拼音切分与排序算法在 native 里，Java 层只是壳**；87% 的类名被混淆，
所以这份快照真正有价值的是分层结构与接口约定，不是逐行可读的算法实现。
