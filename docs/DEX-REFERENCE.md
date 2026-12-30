# 搜狗输入法 20.19.0 — DEX 保留与恢复索引

- 原始 APK：`SogouInput_20.19.0_android_swap.apk`
- APK SHA-256：`a561ee35ee38491123a6525b190a39a1598a8b6a2445ae61b29c3345a59a47be`
- 处理策略：所有 DEX 原样保留；不得删除、改写、混淆或重命名。
- DEX 路径：APK 内部路径必须保持不变。

| 文件路径 | 大小（bytes） | SHA-256 |
|---|---:|---|
| `classes.dex` | 8657092 | `ac05627c4902bebf40c35f544a02b52818f147a8c2ca7ebef31031cb462c0dc1` |
| `assets/reflection.dex` | 2320 | `176c8a375c68cfc9f2243248c2f482788af7c703b1fa80aaeb67179e198f8dda` |
| `classes2.dex` | 9248112 | `ed12cdbc81f91cbcd49e1608b7096efa7e97865396eb439530ff29a2e3ef7620` |
| `classes3.dex` | 8296040 | `6a19ab0de0c3f89eb765a6c222968ac61651438779501e845362dfa628f109d0` |
| `classes4.dex` | 9309504 | `0f59ae296dd28a47aeb6c40e940fb4924292c7877a955b87e254698c8caaa065` |
| `classes5.dex` | 8971308 | `34459bae4d1dd51ef762ea07b463e1dbb598fda38917ab87c000b2d234bbd65b` |
| `classes6.dex` | 10547544 | `dd09c585e8d6a01572e2573ce684358273053b6b978d11e0a0bbb751c3c76951` |
| `classes7.dex` | 1723868 | `b1b74c367bfca90cbae0765af404d885fce03aac568166cdd2d9d6d90e5ae6e6` |

## 引用关系保护说明

- 保留 APK 中所有 DEX 文件及其原始路径。
- 保留 Manifest、Application、Service、Activity、Provider、Receiver 对 DEX 类的声明和引用。
- 保留 `assets/reflection.dex` 及其加载所需资源/配置；后续若修改反射加载入口，必须先做调用链审计。
- 修改版与原版逐项比较 DEX SHA-256；8 项必须全部一致，才算通过 DEX 保留检查。
- 任何因删除组件而导致 DEX 类引用缺失的改动，必须先用反编译和调用关系验证，不能直接清理。

## 重要说明

本索引只记录 APK 中 DEX 的文件级身份和保护要求，不代表已经完成 Java/Kotlin 调用链反编译分析。
