# 我的输入法（MyIME）· Android 自研版

纯 Java 编写的安卓输入法，**不依赖任何第三方库**，单个 APK 直接安装。
目前版本 **v1.17**（versionCode 27），在 realme RMX6688 / Android 16 上日常使用。

> 仓库历史：早期版本基于「同文输入法（Trime）+ RIME 配置注入」二次打包，因为无法替换界面、系统识别不稳定，已全部废弃。本仓库现仅保留自研源码。

---

## 功能

**键盘**
- 五笔输入：25 字母键 + `z` 万能键，4 码定长，空格上屏首选；词库来自 Rime 五笔 86（单字 2.5 万 + 词组 3 万）
- 双拼输入：小鹤方案，26 键，输入「声母键 + 韵母键」自动还原全拼再查词
- 拼音 9 键：2–9 九宫格（第 9 格为「分词」），数字串按全拼的九宫格编码前缀匹配
- 笔画输入：4 行 × 5 列，`，1一 2丨 3丿 ⌫` / `?4丶 5乙 6通配 换行` / `。7分词 8： 9； 0` / `符 123 空格 中·英 搜索`
- 拼音输入：26 键，对齐搜狗布局，键面字母大写显示、编码仍按小写走
- 英文输入：26 键，键面全英文（`space` / `Shift` / `Go`），第三行左端是大小写切换，每次进入默认小写
- 数字九宫格：4 行 × 5 列，1–9 居中三列、0 在第四行正中；点进数字/电话输入框会**自动弹出**
- 三种键盘都支持轻重音符号、中英切换、分词、搜索键

**候选与联想**
- 候选栏浮在首行工具栏之上（“负一屏”式），透明无底色，打字时覆盖工具栏，不额外占高度
- 笔画/拼音编码单独显示为键盘上方的胶囊标签，不挤占候选行
- 候选行最右的 `▾`：展开「更多候选」整页（4 列网格），不是收起键盘
- 上屏后自动联想，最多连点 10 次；联想进度只在底层记录，不显示
- 动态词频：同一个词累计 3 次直接置顶；**联想点出来的词也计入高频词**（整句 + 片段都记）

**输入辅助**
- 常用语：同一句话连续打 3 次自动收录；「＋存当前」一键收录当前光标前内容；长按删除；上限 60 条
- 剪贴板：保留最近 200 条，点一下直接上屏
- 符号：20 个分类（常用/中文/英文/网络/数字/角标/序号/音标/拼音/平假/片假/箭头/特殊/注音/部首/俄文/希腊/制表/土音/藏文），点哪个分类它自动排到第一个
- 表情：Unicode 15.1 全量 1980 个，分 10 类（表情/手势/爱心/动物/食物/活动/旅行/物件/符号/旗帜）+ 一页 82 条颜文字

**外观**
- 内置 8 套简约皮肤：极简白 / 极简黑 / 雾灰 / 雾霾蓝 / 抹茶绿 / 樱花粉 / 奶油黄 / 青墨
- **兼容搜狗皮肤包**（`.ssf` / `.zip`）：读取包里的 `skin.ini` 配色与背景图，导入即生效，长按可删除
- 键盘高度三档（紧凑 48 / 标准 56 / 宽大 64 dp）

**其它**
- 设置面板：键盘内 2 行 × 5 格（设置 / 常用语 / 剪贴板 / 语音 / 皮肤 / 主题布局 / 符号 / 表情 / 输入方式 / 关于）
- 版本号直接读 `PackageManager`，和安装包一致
- Cloudflare KV 三端同步：参数入口已留（地址 + Token），服务端代码见另一个仓库目录

---

## 自己编译

环境：**JDK 17** + **Gradle 8.9** + **Android SDK Platform 35** + **Build-Tools 35.0.0**

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
export GRADLE_USER_HOME=/path/to/gradle-home

gradle assembleDebug --offline
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

注意事项：
1. **项目路径不能含中文**（AGP 8.x 会直接报错），请放在纯英文路径下；
2. `buildToolsVersion` 必须显式写 `35.0.0`，并在 `$ANDROID_HOME/licenses/android-sdk-license` 放好许可文件；
3. 没有第三方依赖，`--offline` 也能编译（只要 SDK 和 Gradle 缓存就位）。

安装到手机：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime enable com.ztesfyfi.ime/.MyImeService
adb shell ime set com.ztesfyfi.ime/.MyImeService
```

> 部分 ROM（realme / ColorOS）会把默认输入法抢回系统输入法，需要补一条：
> `adb shell settings put secure default_input_method com.ztesfyfi.ime/.MyImeService`

---

## 词库

`app/src/main/assets/` 下两个 TSV，格式为 `编码 <TAB> 词 <TAB> 权重`：

| 文件 | 内容 |
|---|---|
| `pinyin_words.tsv` | 拼音词库（拼音码 → 词） |
| `stroke_words.tsv` | 笔画词库（`hspnz` 五笔形码 → 字/词） |

重新生成（需要 `pypinyin`）：

```bash
python gen_dict.py     # 由 stroke_source.dict.yaml + extra_words.py 生成上面两个 TSV
```

`extra_words.py` 里是分类词表（地名 / 游戏 / 网络 / 数码 / 美食 / 体育 / 职场），加减词改这里再跑一次即可。

---

## 皮肤格式

**内置皮肤**：`app/src/main/assets/skins/*.json`

```json
{
  "id": "01-jijianbai",
  "name": "极简白",
  "kbBg": "#F5F6F8",
  "keyBg": "#FFFFFF",
  "grayBg": "#EBEDF0",
  "stroke": "#DFE2E7",
  "text": "#16181C",
  "accent": "#2C6BED",
  "bgImage": ""
}
```

**搜狗皮肤**：直接把 `.ssf` / `.zip` 交给「设置 → 导入搜狗皮肤」，会解析 `skin.ini` 里的
`backgroundColor` / `keyColor` / `functionKeyColor` / `lineColor` / `fontColor` / `highlightColor`
以及 `portrait/bg_main.png` 背景图。示例见 `samples/简约夜樱.ssf`。

---

## 目录结构

```
app/src/main/java/com/ztesfyfi/ime/
├── MyImeService.java    主服务：五种键盘、面板、候选、联想、剪贴板、常用语
├── Dictionary.java      词库加载与查询（热词 → 等长精确码 → 更长码；拼音/笔画/五笔/九键）
├── ShuangPin.java       小鹤双拼 → 全拼
├── SettingsActivity.java 独立设置页：自检、默认方案、Cloudflare、皮肤导入、版本
├── Skin.java            皮肤数据模型
├── SkinStore.java       内置皮肤 + 导入皮肤的存取
└── SogouSkin.java       搜狗 .ssf 解析
```

---

## 版本

| 版本 | 变更 |
|---|---|
| 1.17 | 输入法窗口背景改透明（新增 ImeTheme），编码行不输入时的白条消失 |
| 1.16 | 候选栏去掉白底卡片与阴影，浮起的那一行改为全透明 |
| 1.15 | 按键控件由 Button 换成 TextView，文字水平+垂直严格居中，避开厂商主题给按钮加的字距和内边距 |
| 1.14 | 修复打开拼音 9 键必崩（3×3 第 9 格越界）；修正输入方式面板第二行错位 |
| 1.13 | 按键文字去字体留白、格内垂直居中；拼音键面字母改大写；英文键盘默认小写 |
| 1.12 | 新增五笔 / 小鹤双拼 / 拼音 9 键；英文键盘键面全英文；表情升到 Unicode 全量并加颜文字 |
| 1.11 | 笔画键盘标点列：问号与句号对调（第二行 `?`、第三行 `。`） |
| 1.10 | 英文键盘「123」位置改为大小写切换（长按仍出数字页） |
| 1.9 | 皮肤格文字颜色随底色自适应；词库扩地名/游戏/网络等 7 类 |
| 1.8 | 8 套内置皮肤 + 搜狗 `.ssf` / `.zip` 导入 |
| 1.7 | 联想上屏计入高频词（整句 + 片段），联想按词频排序 |
| 1.6 | 编码胶囊上浮；候选行 `▾` 展开「更多候选」页 |
| 1.5 | 数字九宫格；候选栏改浮起卡片；符号/表情页去掉底部按钮行 |
| 1.4 | 数字页独立；emoji/符号分类点选即置顶 |
| 1.3 | 键盘瘦身到约 1/3 屏；常用语移入键盘并自动学习 |
| 1.2 | 首行 5 图标工具栏、2×5 设置面板、版本号同步 |
| 0.1–1.1 | 笔画九宫格、拼音 26 键、联想、符号分类、剪贴板 |

---

## 许可证

本仓库为个人自用项目，代码可自由参考。内置词库中的搜狗常用词来源于公开词表，仅供个人学习使用。
