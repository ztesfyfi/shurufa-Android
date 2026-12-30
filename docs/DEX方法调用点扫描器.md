# DEX 方法调用点扫描器

工具：`scripts/audit_dex_calls.py`

## 当前能力

- 读取标准 DEX 的 `class_defs`、`class_data_item`、`method_ids`、`proto_ids` 和字符串表。
- 定位每个已定义方法的 `code_item`，解码指令边界，提取 `invoke-virtual/super/direct/static/interface`、对应 `/range` 形式，以及 `invoke-polymorphic` 和 `invoke-custom` 调用点。
- 对普通方法调用解析目标方法的类、名称和完整参数/返回类型描述符。
- 处理 packed-switch、sparse-switch、fill-array-data payload，避免把 payload 中看似 opcode 的数据误判成调用指令。
- 对未知/保留 opcode、截断指令、越界 method_idx、非法 code_off 采取失败关闭策略。
- 支持按调用者类名或方法名筛选，支持 JSON 报告；输入 APK 只读。

## 用法

```bash
python3 scripts/audit_dex_calls.py /path/to/SogouInput_20.20.0.apk --json callsites.json
python3 scripts/audit_dex_calls.py /path/to/SogouInput_20.20.0.apk --class-filter sogou.voice --json voice-calls.json
python3 -m unittest discover -s tests -p "test_audit_dex_*.py" -v
```

## 输出解释

- `caller_class` / `caller`：包含调用指令的方法。
- `invoke_sites`：该方法内的调用点列表。
- `target`：普通 invoke 指令引用的目标方法（来自当前 DEX 的 method_ids 表）。
- `invoke-custom`：只记录 call_site_idx，不将其伪装成普通方法调用；动态调用目标需进一步解析 call_site_ids、method_handles 和 bootstrap 信息。

## 重要限制

这是一份 **DEX 静态调用点索引**，不是完整调用图，也不代表目标方法一定在运行时执行。

- 对 virtual/interface 调用，method_id 是声明引用，实际实现可能由运行时分派决定。
- 反射、JNI/native、回调注册、事件总线、动态 DEX 加载和服务端下发逻辑尚未解析。
- 当前只扫描指令数组，不解码 try/catch handler 的语义，也不模拟控制流或可达性。
- 标准 DEX 保留/未知 opcode 会报错，避免错误宽度导致后续指令错位；遇到厂商扩展或优化 DEX 时需先识别格式。
- 不能只凭调用点或类名就删除广告、语音、手写模块。必须结合 Manifest 组件、资源入口、配置开关、跨模块调用和运行时行为复核。

下一步应将扫描结果与 Manifest 组件/资源入口关联，再优先检查广告展示 gate、语音入口、手写识别初始化与统计上报调用链。笔画输入路径必须单独保护。


## 本轮指令宽度修正

复核标准 DEX 指令格式后，修正 `move/from16`、`move/16` 与 `move-wide` 对应格式的 code-unit 宽度；这些指令分别可能占用 2 或 3 个 code unit，不能统一按 1 处理。新增逐项测试，确保解析器越过操作数后仍能正确落在下一条指令边界。最新 CI 对全部 DEX 审计工具执行编译检查及 16 项回归测试，结果通过。
