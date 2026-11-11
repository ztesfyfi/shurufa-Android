# 搜狗输入法 1:1 界面迁移审计

> 基准 APK：`SogouInput_20.19.0_android_swap.apk`  
> SHA-256：`a561ee35ee38491123a6525b190a39a1598a8b6a2445ae61b29c3345a59a47be`  
> MyIME 包名：`com.ztesfyfi.ime`  
> 原版包名：`com.sohu.inputmethod.sogou`

## 迁移目标

以用户提供的搜狗 APK 为唯一界面基准，逐页面、逐控件、逐交互迁移。目标是视觉与操作 1:1 对齐，不再以“风格相似”或局部重排作为完成标准。

MyIME 继续使用自己的拼音、双拼、五笔、笔画等输入引擎与个人词库；搜狗 APK 作为界面、交互、布局和资源的参考来源。不得将搜狗 DEX 直接并入 MyIME，也不迁移广告、广告 SDK、斗图、语音输入、推送统计和商业推广链路。手写功能已明确取消。

## 原版 APK 结构初检

对上传 APK 的 ZIP 容器完成初步清点：

- 文件条目：14,661
- `assets/` 条目：7,190
- DEX：8 个（包含 `assets/reflection.dex`）
- 原生动态库：42 个
- XML 条目：3,481
- 主要资源目录：`theme/`、`emoji/`、`keyboard/`、`ToolbarCustomPage/`、`ToolboxPager/`、`KeyboardSwitchPager/`、`SettingPage/`、`foreign/`、`lottie/`

这些数量用于确认 APK 资源规模，不代表每个资源都应迁入。资源必须先按页面、用途、许可和是否属于已删除功能分类。

## 当前 MyIME 与 1:1 目标的差距

当前主输入界面主要由 `MyImeService.java` 中的程序化 View 组装；设置中心由 `SettingsActivity.java` 程序化组装。现有代码包含自定义候选栏、键盘、符号页、Emoji 页、剪贴板、常用语、皮肤等功能，但尚未建立与原版页面逐项对应的资源和交互映射。

因此，上一轮的键盘重排和图标工具栏只能视为过渡修改，不能作为 1:1 迁移完成。

## 页面迁移清单

| 模块 | 原版资源线索 | 迁移要求 |
|---|---|---|
| 键盘主体 | `assets/keyboard/`、`assets/theme/` | 26 键、9 键、双拼、五笔、笔画、英文键盘逐一比对 |
| 候选栏与编码区 | 键盘主题资源及原版交互 | 编码显示、候选顺序、精确切分、候选展开和上屏行为一致 |
| 顶部工具栏 | `assets/ToolbarCustomPage/`、`assets/ToolboxPager/` | 图标、尺寸、间距、排列、展开/收起和每个入口的动作一致 |
| Emoji | `assets/emoji/`、`assets/emoji_black/` | 分类、分页、最近使用、表情网格、选择与上屏行为一致 |
| 符号 | 键盘/主题资源及原版符号页面 | 分类、分页、常用、长按和上屏行为一致 |
| 输入方式切换 | `assets/KeyboardSwitchPager/` | 切换面板布局、选中态、预览图、切换结果一致；不提供手写入口 |
| 设置中心 | `assets/SettingPage/` | 设置首页、子页面、开关、选择器、说明弹层和状态反馈逐项迁移 |
| 皮肤/主题 | `assets/theme/` | 皮肤列表、预览、应用、深色模式及键盘渲染一致 |
| 剪贴板/常用语 | `assets/ToolboxPager/` 等 | 列表、空态、删除、置顶、插入和权限提示一致 |
| 弹窗/动效 | `assets/lottie/` 及各页面资源 | 仅迁移必要且不含广告/商业流程的动效与状态 |

## 执行顺序

1. 对 APK 进行静态资源和代码结构审计，建立原版页面入口、资源目录、关键控件和交互事件索引。
2. 对照 MyIME 源码，建立“原版页面/控件 → MyIME 类/方法/资源”的映射。
3. 先迁移键盘主体、候选栏、工具栏，再迁移 Emoji、符号、切换面板、皮肤和设置页面。
4. 每个页面完成后，以原版截图和相同设备尺寸逐项验收；不能只看整体观感。
5. 每批完成后构建 APK，记录版本、提交 SHA、构建结果和未通过项。

## 本轮已完成的仓库清理

- 删除仓库中残留的 Zinnia 手写识别 C++ 实现、JNI 桥接、CMake 文件及手写模型许可证/来源文件。
- 清理后 `app/src/main/cpp/` 不再包含手写原生源码。
- 保留“笔画输入”（stroke）；它与手写识别不是同一功能。
- 不删除搜狗 APK 内的手写资源作为审计对象，但这些资源不得迁入 MyIME。

## 尚未完成

- 尚未完成 DEX 级别的页面类/方法映射。
- 尚未完成 Android 资源表（ARSC）和二进制 XML 的完整解码。
- 尚未迁移原版键盘/Emoji/工具栏/设置资源到 MyIME。
- 尚未完成任何页面的 1:1 对照验收。

本文件是迁移审计记录，不代表迁移已完成。


## 第二轮资源结构核查

进一步检查发现，原版并非只有键盘预览图：`assets/theme/theme_default/1080/` 中包含可读的 INI 布局配置，直接描述键位、候选区、尺寸、间距和颜色。已确认的关键文件包括：

- `port/py_26.ini`：拼音 26 键的每个按键配置（主键、次键、角标、背景和文字样式）。
- `port/py_9.ini`：九键数字区、字母组、空格、退格、清空输入和回车键配置。
- `port/wubi.ini`：五笔键盘特殊键位映射。
- `layout/cands.ini`：编码区、候选网格、候选标签、候选词和功能区的尺寸/样式。
- `layout/config.ini`：1080 主题的 9 键/26 键间距参数。
- `layout/colors.ini`：默认主题颜色与文字颜色状态。
- `layout/texts.ini`：界面文案映射。

原版 DEX 字符串初检也确认存在独立页面/组件入口，例如 `SogouKeyboardComponent`、`KeyboardSwitchPager`、`ToolbarCustomPage`、`SettingPage`、`ClipboardPage`、`KeyboardSymbolPresenter`、`KeyboardEmojiPresenter` 等。它们将用于后续页面入口和交互映射；字符串索引不等于完整反编译结果。

本轮没有把原版资源直接批量塞进 APK：先确认资源语义和页面归属，避免把广告、手写、语音、斗图或商业推广资源误打包进 MyIME。下一阶段应先把上述 INI 解析成 MyIME 自己的数据模型，再由现有输入引擎提供按键动作。
