# DEX 类与方法定义索引器

工具：`scripts/audit_dex_definitions.py`

## 当前能力

- 读取 DEX string_ids、type_ids、proto_ids、method_ids、class_defs。
- 从 class_data_item 解析直接方法和虚方法定义，输出方法名、所属类、返回类型、访问标志、code_off 和 method_id。
- 支持 `--class-filter` 按类描述符关键字筛选。
- 输入 APK 只读，结果可输出 JSON。

## 用法

```bash
python3 scripts/audit_dex_definitions.py /path/to/SogouInput_20.20.0.apk --json definitions.json
python3 scripts/audit_dex_definitions.py /path/to/SogouInput_20.20.0.apk --class-filter sogou --json sogou-classes.json
python3 -m unittest discover -s tests -p "test_audit_dex_*.py" -v
```

## 限制

这是定义索引，不是完整反编译器或调用图生成器。当前不解码 code_item 指令，不解析反射字符串、不跟踪 invoke 指令，也不识别运行时动态加载路径。类/方法名可能经过混淆；字符串解码对非 ASCII MUTF-8 内容采用替换解码，类描述符等 ASCII 标识可用于初步筛选。

后续必须使用成熟 DEX 工具对结果交叉验证，再追踪方法指令和 `assets/reflection.dex` 的加载者。不得仅凭类名命中就删除模块。


## 方法调用点扫描（新增）

工具：`scripts/audit_dex_calls.py`

```bash
python3 scripts/audit_dex_calls.py /path/to/SogouInput_20.20.0.apk --json invoke-sites.json
python3 scripts/audit_dex_calls.py /path/to/SogouInput_20.20.0.apk --class-filter sogou --json sogou-invoke-sites.json
```

该工具读取 `code_item` 指令流，按 DEX 指令宽度逐条前进，识别 `invoke-virtual/super/direct/static/interface` 及 range 形式、`invoke-polymorphic` 和 `invoke-custom`。`invoke-custom` 单独记录 call_site_idx，不误当成 method_id。

每个已解析调用点输出调用方类/方法、目标方法所属类/名称/参数与返回类型描述符、指令偏移和 opcode。遇到未知/保留 opcode、越界方法索引或截断指令时失败关闭，不做猜测。

### 重要限制

- 这是调用点清单，不是完整调用图。虚方法/接口方法需要运行时类型信息才能解析最终分派目标。
- 反射、JNI、本地库调用、动态 DEX 加载、字符串拼接类名等路径不会被静态 invoke 扫描完整覆盖。
- `invoke-custom` 仅报告 call-site 索引，尚未解码 call_site_ids 与 bootstrap method。
- 遇到未支持的新版本扩展时会报错，不能把失败报告解释成“没有调用”。
- 本工具不修改 APK，也不建议仅凭单个调用点删除类、SDK 或资源。

### 解析正确性修正

复核 DEX 格式时发现 `method_id_item` 的字段布局为 `ushort class_idx + ushort proto_idx + uint name_idx`，此前定义索引器误按两个 uint 读取。现已改为按标准字段宽度解析，并增加专门回归测试。旧的定义索引 JSON 应重新生成。
