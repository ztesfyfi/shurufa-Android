# RIME 三端同步 · Cloudflare 部署手册

给不写代码的人用。全程在网页上点，不需要装任何开发工具。

---

## 它是怎么工作的

```
        ┌──────────────────────────┐
        │  Cloudflare Worker       │  ← 一个网址，负责鉴权和读写
        │  + KV（键值存储）         │
        └────────────┬─────────────┘
                     │ HTTPS
     ┌───────────────┼───────────────┐
     │               │               │
  Windows         Android          macOS
  小狼毫           同文输入法        鼠须管
```

每端跑一个小脚本：先问云端"哪些文件变了"，只下载变化的文件。
下载失败就用本地配置，不会影响打字。

**免费额度**：每天 10 万次请求、1000 次写入、1GB 存储。
你的配置总共几十 KB，一天同步几次，连零头都用不到。

---

## 两个使用者，二选一或都用

这套 Worker 现在服务两件事，**部署步骤完全一样**（建 KV → 建 Worker → 粘代码 → 绑 KV → 设密码）：

| 用途 | 客户端 | 说明 |
|---|---|---|
| RIME 配置同步 | `clients/` 下的脚本 | 同步小狼毫 / 鼠须管 / 同文的 `*.yaml`、`*.txt` |
| **手机输入法内建同步** | 「我的输入法」App 设置页 | 同步词频、常用语、自造词，双向合并 |

### 手机输入法（App 内建）怎么用

1. 按下面第一到第六步把 Worker 部署好，记下网址（`SYNC_TOKEN` 可设可不设）
2. 打开 App → 设置 → 最下面 **Cloudflare 同步** → 填网址和 Token
3. 点「立即同步（双向合并）」

App 只用一个文件：`myime-prefs.txt`，长这样（纯文本，网页上能直接改）：

```
MYIME-SYNC 1
!time	1699999999
[FREQ]
你好	3
我们	2
[PHRASES]
北京市海淀区中关村大街 1 号
[WORDS]
you hua shi	优化师
```

合并规则是**并集**，不覆盖：

- `[FREQ]` 词频：同一个词取两边大的次数
- `[PHRASES]` 常用语：两边合并，最多留 200 条
- `[WORDS]` 自造词：按词合并，最多留 1500 条

所以两台手机各打各的，同步几次就会收敛成两边词的合集。第一次用：一台先同步（把本机数据传上去），另一台再同步就会合并下来。

---

## 第一步：建一个 KV 存储

1. 打开 https://dash.cloudflare.com 登录（没有就注册，免费）
2. 左侧菜单找 **Storage & Databases**（可能叫「存储和数据库」）→ 点 **KV**
3. 点 **Create a namespace**（创建命名空间）
4. 名字填 `rime-kv`，点 Add

建好先放这儿，等会儿要用。

---

## 第二步：创建 Worker

1. 左侧菜单 → **Workers & Pages**（可能叫「计算 / Workers」）
2. 点 **Create** → 选 **Workers** → **Start with Hello World!**
3. 起个名字，随便，比如 `rime-sync`（这个名字会变成你的网址一部分）
4. 点 **Deploy**

部署完会出现一个网址，长这样：

```
https://rime-sync.你的账号.workers.dev
```

**把这个网址记下来**，后面每一步都要用。

---

## 第三步：把代码粘进去

1. 在刚建好的 Worker 页面，点右上角 **Edit code**（编辑代码）
2. 左边编辑区里有一段默认代码，**全选删掉**（Ctrl+A 然后 Delete）
3. 打开本项目里的 `worker/index.js`，全选复制，粘进去
4. 点右上角 **Deploy**（部署）

---

## 第四步：绑定 KV（这步漏了会报错）

1. 回到 Worker 页面，点 **Settings**（设置）
2. 找 **Bindings**（绑定）→ 点 **Add** → 选 **KV Namespace**
3. 填两个值：
   - **Variable name**：必须填 `RIME_KV`（一个字母都不能差）
   - **KV namespace**：选第一步建的 `rime-kv`
4. 保存

---

## 第五步：设置密码（可选，自己用可以跳过）

> **这一整步都可以不做。** 不设 `SYNC_TOKEN` 就是**免密模式**：Worker 收到请求不校验，
> 谁拿到这个网址谁都能读写。自己一个人用、网址又不公开（比如随手起的
> `rime-sync-a7f3.你的账号.workers.dev`，或者挂在自己域名下），这样最省事，
> App 里 Token 留空就行。
>
> 想稳一点再照下面设一个：多一层保险，代价是三个端都要填这个密码。
> 注意网址是 `https://`，不要用 `http://`，否则密码在网络上是明文。

1. 还在 **Settings** 页面，找 **Variables and Secrets**（变量和机密）
2. 点 **Add**，Type 选 **Secret**（机密）
3. Name 填 `SYNC_TOKEN`
4. Value 填一个你自己编的长密码，比如 32 位随机字符

   > 生成方法：随便敲一串无规律的字母数字，越长越好。
   > 这个密码会写进三个端的脚本里，**不要泄露，不要发到公开地方**。

5. 保存后按页面提示点击 **Deploy**，让新的 Secret 配置应用到 Worker；部署完成后再测试

### 变量名速查（最容易填错的地方）

这两个名字是**代码里直接读的**（`env.RIME_KV` / `env.SYNC_TOKEN`），大小写都不能变，
填错一个字母等于没设。

| 用途 | 在 Cloudflare 里选什么类型 | 变量名 / Name | 值 / Value |
|---|---|---|---|
| 存文件的 KV | **KV Namespace** 绑定 | `RIME_KV` | 选第一步建的 namespace（如 `rime-kv`） |
| 同步密码（可选） | **Secret**（或 Text，等价） | `SYNC_TOKEN` | 你自己编的随机串，跟手机端填的一致；**不设 = 免密模式** |

**改还是加？**

- 第一次部署 / 列表里还没有这两项 → 点 `Add` 新建
- 列表里已经有了 → 点那一行的 `Edit` 改
  - `RIME_KV`：通常只改它指向的 namespace，变量名本身别动
  - `SYNC_TOKEN`：Secret 的原值**看不到**，`Edit` 只能填新值覆盖；换密码后记得把手机设置页、`clients/` 里三个脚本一起改掉

**想生成一个够强的密码**

```bash
python -c "import secrets;print(secrets.token_hex(24))"
```

输出 48 位十六进制，直接粘进去。

**Token 填写规则**

- Cloudflare 的 Secret 名称必须是 `SYNC_TOKEN`，大小写完全一致。
- 这里的 Token 是你自己设置的**同步密码**，不是 Cloudflare 账户 API Token，也不是 Global API Key。
- Secret 的值只填密码本身，不要加引号、不要在前后加空格。
- Android 设置页和网页管理页建议也只填密码本身。
- 新版 Worker 同时兼容误把 `Bearer ` 前缀复制进去的情况；但仍建议统一只填 Token 本体。
- 如果刚修改 Secret，必须确认已对当前 Worker 点击 **Deploy**，不要只停留在编辑/保存状态。

**401 排查**

1. 确认设置的是 Worker 当前正在使用的环境（Production，而不是 Preview）。
2. 确认变量名是 `SYNC_TOKEN`，不是 `TOKEN`、`AUTH_TOKEN` 等其他名字。
3. Secret 值与客户端输入必须逐字符一致；不要把前后空格或换行复制进去。
4. 重新部署后再测试。不要把真实 Token 发到聊天、截图或公开日志中。

可在终端测试（把地址和 Token 换成自己的；不要把真实命令输出公开）：

```bash
curl -i "https://你的-worker-地址/api/health" \
  -H "Authorization: Bearer 你的Token"
```

- `200` 且返回 `{"ok":true,...}`：鉴权通过。
- `401`：请求已到 Worker，但 Token 不匹配，优先检查 Secret 名称、值和部署环境。
- `500` 且提示 KV 未绑定：检查 `RIME_KV` 绑定，与 Token 无关。
- `404`：检查 Worker 地址/路径或部署代码版本。

**保存后怎么确认对了**

- 浏览器打开 Worker 首页，输入 `SYNC_TOKEN`，能看到文件列表 → 两项都对
- 免密模式下：直接打开首页就该看到文件列表，不用输密码
- 或 `curl "https://你的域名/api/health" -H "Authorization: Bearer 你的token"` → 返回 `{"ok":true,...}`

---

## 第六步：验证部署成功

先访问 `https://你的-worker-地址/api/health`：

- 未设置 `SYNC_TOKEN`：应返回 HTTP 200，JSON 中 `auth` 为 `disabled`。
- 设置了 `SYNC_TOKEN`：浏览器直接访问会返回 HTTP 401；带正确 Bearer Token 的请求返回 HTTP 200，且 `auth` 为 `enabled`。
- 返回 HTTP 500 且提示 `KV 未绑定`：检查 Worker 的 KV Namespace 绑定变量名是否为 `RIME_KV`。



浏览器打开：

```
https://你的-worker-地址.workers.dev
```

应该看到一个叫「RIME 配置同步」的网页，有密码输入框和文件列表区域。

如果显示 **500 且提示 KV 未绑定** → 回第四步检查变量名是不是 `RIME_KV`
如果显示 **404** → Worker 代码没粘对，回第三步重来

---

## 第七步：填入你的网址和密码

打开这三个脚本，把顶部两行改成你自己的：

| 端 | 文件 | 改哪两行 |
|---|---|---|
| Windows | `clients/windows/sync.ps1` | `$BaseUrl` 和 `$Token` |
| macOS | `clients/macos/sync.sh` | `BASE_URL` 和 `TOKEN` |
| Android | `clients/android/sync.sh` | `BASE_URL` 和 `TOKEN` |

只改引号里的内容，引号本身别动。

---

## 第八步：把现有配置传上云（第一次必须做）

云端现在是空的。先从电脑上推一份上去：

1. 确保 `rime-config` 里的文件已经放进小狼毫的用户目录
   （右键任务栏输入法图标 → 用户文件夹）
2. 双击 `clients/windows/上传本机配置.bat`
3. 看到「已上传 xxx」就成功了

> 如果双击没反应或被拦截，右键这个 bat → 以管理员身份运行。
> 还不行就打开 PowerShell，把 bat 拖进去回车。

**验证**：浏览器打开 Worker 首页，输入 `SYNC_TOKEN`，应该能看到文件列表。

---

## 第九步：其他端拉下来

### Windows

双击 `同步.bat`。

想把「同步完自动重新部署」也做了，在 PowerShell 里运行：

```powershell
powershell -ExecutionPolicy Bypass -File sync.ps1 -Deploy
```

### macOS

```bash
bash clients/macos/sync.sh
```

### Android

1. 装 **Termux**（F-Droid 或应用商店）
2. 打开 Termux，先执行一次：
   ```
   termux-setup-storage
   ```
   手机弹窗点「允许」
3. 把 `sync.sh` 传到手机上（微信传文件、或数据线拷）
4. 在 Termux 里执行：
   ```
   bash /sdcard/Download/sync.sh
   ```

---

## 可选：换成自己的域名

**自定义域名仍然支持，且不需要把域名写进 Worker 代码。** Worker 根据 URL 路径处理接口，Cloudflare 会把绑定到该 Worker 的自定义域名请求转发过来；绑定完成后，Android 和其他客户端只需把 Base URL 改为你的自定义域名。

`xxx.workers.dev` 能用，但不好记。可以挂自己的域名，**Worker 代码一行都不用改**——
它只按路径匹配（`/api/files/...`、`/api/manifest`…），不看域名；客户端也只是在网址后面拼
`/api/files/myime-prefs.txt`。所以换域名只需要改「填网址」这一处。

### 做法一：自定义子域（推荐，零改动）

前提：域名的 DNS 托管在 Cloudflare（NS 指过去，不是随便一个外部域名指过来）。

1. 控制台 → `Workers & Pages` → 选中你的 Worker
2. `Settings` → **Domains & Routes**（域名与路由）→ `Add` → **Custom Domain**
3. 填 `sync.你的域名.com` → 保存
4. 等 1–2 分钟，Cloudflare 会自动建 DNS 记录并签发证书

然后把各端的网址换成：

```
https://sync.你的域名.com
```

浏览器直接打开这个域名，还是原来那个「RIME 配置同步」网页。

### 做法二：挂到已有域名的子路径

比如想用 `https://example.com/myime`，用 **Route**：模式填 `example.com/myime/*`，
该主机名要有一条**开启代理（橙色云）**的 DNS 记录。

> ⚠️ 这条路要改 Worker：现在代码是从路径开头匹配 `/api/files/`，
> 前面多一段 `/myime` 就匹配不上，会返回 404。
> 需要把 `worker/index.js` 里
> `const m = p.match(/^\/api\/files\/(.+)$/);`
> 改成允许前缀（或用 `p.indexOf('/api/files/')` 截取），重新部署一次。

### 注意事项

- 必须 `https`：Android 9+ 默认禁止明文 HTTP，客户端也只接受 http/https 开头
- 只填到域名，**不要带结尾 `/`**（带了会自动去掉），更不要填成 `.../api/files/...`
- 原来的 `workers.dev` 可以继续用，两者并存，KV 数据和 Token 都是同一份
- 换域名不影响鉴权：`SYNC_TOKEN` 不变
- `clients/` 里 macOS / Windows / Android 三个脚本的 `BASE_URL` 同样改一下就行

---

## 日常怎么用

### 改短语库（最常用）

**方式一：网页改（推荐，三端都能用）**

1. 手机或电脑浏览器打开 Worker 网址
2. 输入密码
3. 点 `custom_phrase.txt`
4. 改完点「保存当前文件」
5. **等 30 秒**（Cloudflare 有生效延迟）
6. 各端跑一次同步

**方式二：本地改**

1. 直接编辑用户目录里的 `custom_phrase.txt`
2. 跑 `上传本机配置.bat` 推上去
3. 其他端同步

### 同步频率

不用定时。你什么时候觉得「另一台设备上的短语该更新了」，就跑一次。
自用场景一天一两次足够。

---

## 出问题了看这里

| 现象 | 原因 | 解决 |
|---|---|---|
| 提示「连不上云端」 | 网址写错、或 Worker 被删了 | 浏览器打开 worker 网址确认能访问 |
| 网页输入密码后提示「密码不对」 | `SYNC_TOKEN` 填错 | 回第五步重新设置，注意别有空格 |
| 手机端提示「云端校验失败（401）」 | Worker 已配置非空 `SYNC_TOKEN`，但 App 里 Token 空着或填错了 | 填入一致的同步密码，或删除 `SYNC_TOKEN` Secret 并重新部署以恢复免密模式 |
| 显示 500「KV 未绑定」 | 变量名不是 `RIME_KV`，或类型选成了 Text（值里填了 `rime-kv` 这个字符串） | 回第四步：类型必须是 **KV Namespace** 绑定，变量名一字不差 |
| 自定义域名打开是 404 | 用了子路径但 Worker 没改匹配规则，或 DNS 没开代理 | 见「换成自己的域名」；子域方式不需要改代码 |
| 同步成功但输入法没变化 | 没重新部署 | 右键图标 → 重新部署 |
| 中文变乱码 | 文件编码不对 | 用 VS Code 另存为 UTF-8（无 BOM） |
| 提示写入失败 | 同一个文件 1 秒内改了两次 | 等 2 秒重试（KV 限制同一键每秒写 1 次） |
| 改了网页但别的设备拿不到 | 没等够时间 | KV 生效有延迟，等 30-60 秒 |

---

## 几个必须知道的限制

**1. 不要同步 `*.userdb`**

用户词频数据库是二进制的，多端同时写会损坏。脚本已经自动跳过它们，
只同步 `*.yaml` 和 `*.txt`。

**2. 三端不要同时改同一个文件**

比如 Windows 和手机都在这一刻改了 `custom_phrase.txt`，
后上传的会覆盖先上传的。改之前先同步一次。

**3. 覆盖前会自动备份**

每次同步，被覆盖的旧文件会存到用户目录的 `_backup/时间戳/` 里。
改坏了可以从那儿捞回来。

**4. macOS 和 Android 没有命令行部署接口**

RIME 在这两个平台上不提供命令行触发「重新部署」。
脚本只能把文件放好，最后一步要你手动点一下菜单。
Windows 端可以用 `-Deploy` 参数自动化。

---

## 文件说明

```
cloudflare-sync/
├── worker/
│   └── index.js                  服务端代码，粘到 Cloudflare 里
├── clients/
│   ├── windows/
│   │   ├── sync.ps1              同步脚本
│   │   ├── 同步.bat              双击拉取
│   │   └── 上传本机配置.bat       双击上传
│   ├── macos/
│   │   └── sync.sh
│   └── android/
│       └── sync.sh
└── README.md                     本文件
```

---

## 接口（想自己扩展时看）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/` | 网页版编辑器 |
| GET | `/api/manifest` | 文件列表（JSON，含哈希） |
| GET | `/api/manifest.txt` | 文件列表（纯文本，TAB 分隔） |
| GET | `/api/files/<名字>` | 下载文件 |
| PUT | `/api/files/<名字>` | 上传文件 |
| DELETE | `/api/files/<名字>` | 删除文件 |
| GET | `/api/health` | 健康检查（返回鉴权启用状态） |

默认不强制鉴权：没有配置非空 `SYNC_TOKEN` 时，API 免密访问，Android Token 留空即可。只有你主动在 Cloudflare 中添加非空 `SYNC_TOKEN` Secret 时，API 才要求请求头 `Authorization: Bearer <SYNC_TOKEN>`。首页本身不要求登录，但文件列表和读写接口仍按上述规则鉴权。

内容不变时 PUT 会返回 `changed:false`，不消耗 KV 写入额度。
