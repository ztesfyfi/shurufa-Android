# 更新日志

本文件记录 MyIME 的主要版本变更。更详细的每次发布内容见
[GitHub Releases](https://github.com/ztesfyfi/shurufa-Android/releases)。

## 未发布

- 架构：候选链路纯逻辑下沉——`CandidateQuery`（后台查询计划：双拼还原、九键
  组合覆盖、逐字单字补充）、`CandidateAssembler`（候选装配：逐字组词排序 +
  去重）、`PinyinSplit`（多音节切分枚举）。行为不变，均可 JVM 单测。
- 架构：`FreqTracker`/`ClipStore` 改走 `StringPrefs` 接口持久化（生产实现
  `SharedPrefsStore` 包装 SharedPreferences），个人数据层不再依赖
  `android.*`，为纯 JVM 单测铺路。
- 测试：新增 `CandidateAssemblerTest`、`PinyinSplitTest`、`CandidateQueryTest`、
  `FreqTrackerTest`、`ClipStoreTest` 共 20 个用例；逻辑层行覆盖 37.9% → 45.9%
  （装配/切分/查询计划类 100%）。
- 界面：键盘美化——键面改为纵向微渐变 + 极淡描边 + 统一 10dp 圆角（功能键/
  主色键同步），面板大格子 12dp 圆角渐变，九键数字角标颜色改为按皮肤自适应
  （替换硬编码判断），焦点框圆角同步。
- 界面：设置页美化——原生灰色按钮改为主色渐变圆角按钮（带禁用态与按压
  涟漪），输入框 12dp 圆角，卡片 16dp 圆角，标签页激活胶囊 12dp。
- 架构：把「个人数据」（ARCHITECTURE 第 5 层）从输入服务拆出为 5 个独立类——
  `UserWordsStore`（自造词，含后台解析与过期任务合并）、`FreqTracker`（动态词频 +
  降权词 + 快照视图）、`PhraseStore`（常用语 + 置顶 + 学习计数）、`ClipStore`
  （剪贴板历史 + 置顶）、`RecentSymbolsStore`（最近符号/表情）。行为不变，
  `MyImeService` 从 4,816 行降到 4,507 行。
- 构建：接入 JaCoCo 覆盖率。`gradle :app:jacocoTestReport` 输出 XML/HTML 报告，
  Android CI 会打印逻辑层覆盖率并上传报告工件（当前逻辑层行覆盖约 38%）。

## 2.1.1（2026-12-31）

- 修复候选查询积压与输入视图状态恢复问题。
- 合并过期的用户词库重载请求，避免重复加载。
- 补充平面（生僻 CJK 扩展区）字符不再进入默认候选，避免遮挡常用字。
- 统一空格与回车的上屏行为。
- 常用单字按使用频次优先排序（高频单字前置）。
- 已取消的候选查询任务从执行队列移除，修复候选生命周期稳定性。
- 键盘重建在输入视图启动期间合并执行，减少闪烁。
- 降低拼音查询的字典锁竞争，提升主路径查询性能。
- 新增仅 Debug 构建启用的输入法生命周期诊断日志。

## 2.1.0（2026-12-30）

- 完整离线输入模式：全拼、简拼、九键、笔画、86 版五笔、小鹤双拼、英文、数字。
- 统一个人词库（TXT/TSV/Rime YAML 导入，TSV 导出），扩展生僻字输入与 U 拆字模式。
- 候选排序内核重构：匹配分档 + 词频 + 使用加成（含时间衰减）。
- Cloudflare 云同步：强制鉴权、个人词频/常用语/自造词同步，部署文档补齐。
- 隐私基线与回归测试移植到当前主干。
- 联想候选新增独立关闭操作。

## 早期版本

- **v1.31 及更早**：自研版迭代（高频词前置、九键拼音键面、异步词库加载、
  WorkManager 后台同步等），发布于
  [Releases](https://github.com/ztesfyfi/shurufa-Android/releases)。
- 2.0 系列测试版（2.0-beta1 ~ 2.0-beta5）为 v1.x 到 v2.x 的过渡版本，
  已被 2.1.x 取代。
