# Acid Browser

**Acid Browser** 是一款基于 Android 系统原生 `WebView` 构建的轻量浏览器，无 AndroidX 或第三方大型 SDK 依赖，内置自主 AI Agent 对话循环、应用私有工作区（`acid_workspace/`）、用户脚本支持、轻量 ABP 子集广告拦截、WebDAV 备份同步以及本地 MCP 服务网关。

[English](README_EN.md) | [中文说明](README.md)

---

## 目录

- [Agent 交互与上下文机制](#agent-交互与上下文机制)
- [浏览器功能](#浏览器功能)
- [Agent 工具与动作](#agent-工具与动作)
- [安全边界与已知限制](#安全边界与已知限制)
- [快速上手与模型配置](#快速上手与模型配置)
- [应用私有工作区目录](#应用私有工作区目录)
- [权限说明](#权限说明)
- [构建与测试](#构建与测试)
- [致谢](#致谢)

---

## Agent 交互与上下文机制

### 1. 页内 DOM 语义树与原生操控闭环
- **语义句柄（`[e1..eN]`）**：页内注入脚本 `agent_bridge.js` 遍历可见且未被遮挡的可交互节点，生成紧凑的 `[e1..eN]` 句柄表与分页正文摘录；存在打开的模态浮层（`dialog[open]`、`[role="dialog"]`、`[role="alertdialog"]` 等）时优先将浮层元素排在 `[e1..eN]` 前列。
- **原生触摸与受控填表**：`click` 解析目标元素几何中心后，在前台标签页派发 Android 原生 `MotionEvent` 点击（后台标签页使用 DOM 点击），具备元素重定位自愈与点击效果二次检测；`fill` 兼容 React/Vue 受控组件并执行回读校验；未指定容器的 `scroll` 在整页不可滚时自动回退到页面内最大的可滚动容器。
- **闭环状态回传**：状态变更动作执行后自动附带最新的页面观测快照与 `[e1..eN]` 列表。

### 2. 视觉观测与本地看图
- **GPU 视口截图**：`screenshot` 通过 `PixelCopy` 捕获当前视口画面，自动对齐桌面/手机模式坐标空间（输出长边限制为 `1536px`）；支持 `som=true` 仅在返回的图像本身绘制 `[e1..eN]` 标注框（不修改网页 DOM），并支持 `save_path` 将该对齐分辨率的截图保存至工作区。
- **本地看图工具**：`read` 可直接解码并将工作区内的栅格图片（`.jpg`、`.jpeg`、`.png`、`.webp`、`.gif`、`.bmp`）作为视觉内容送入模型上下文。
- **上下文保留策略**：对话历史与多模态图片在会话内完整保留，以维持 Prompt Cache 前缀稳定（仅执行工具调用协议对齐，以及在 `eval` 返回结果中折叠超大的内联 `data:*;base64,` 载荷）。对于超长或高图量任务，建议按需新建会话。

### 3. 前台防误触锁定与人工接管
- **防误触锁定**：Agent 驱动当前前台标签页期间锁定该页网页触控与地址栏编辑控件，用户仍可切换到其他标签页正常浏览。
- **人工接管（Takeover）**：遇到登录密码、短信验证码、图形验证或支付确认时，Agent 通过 `request_takeover`（或用户点击顶部「点此接管」）暂停循环并释放页面控制权；操作完成后可直接恢复或附加补充指令继续执行。

---

## 浏览器功能

### 浏览与标签页
- **地址栏与搜索**：支持网址直达与多引擎关键词搜索（可自定义搜索模板），支持 `acid://search?q=...` 快捷查询。
- **多标签页管理**：双列缩略图网格概览，支持新建、切换、单页关闭、一键关闭其他空闲标签页（Agent 绑定标签页受关闭保护），支持启动时自动恢复上次标签页会话。
- **电脑 / 手机模式**：一键切换 `1280px` 桌面视口与桌面 User-Agent，桌面模式状态按标签页独立隔离。

### 书签、历史与主页
- **书签管理**：支持文件夹分组、多选批量移动/删除、实时搜索、Netscape HTML 与 JSON 导入/导出。
- **浏览历史**：基于 SQLite WAL 持久化存储（不设固定条数上限），支持分页加载、关键词检索、按「今天 / 昨天 / 最近 7 天 / 更早以前」分组及单选/批量删除，并同步导出最近 1000 条只读快照至工作区 `history.json`。
- **可定制本地主页**：内置本地 HTML/CSS/JS 主页入口（`homepage/index.html`），通过桥接接口 `window.acidHome` 提供主题同步、常用站点、书签增删改查、搜索引擎切换与本地存储能力。

### 界面、隐私与防护
- **三态主题与全屏**：支持跟随系统、日间、OLED 纯黑夜间三种主题模式；全屏模式适配异形屏挖孔并保留右下角退出按钮；支持全局网页字号百分比实时预览缩放。
- **无痕与隐私保护**：无痕模式不写入历史库、禁用表单保存与磁盘缓存、退出时清理临时会话与 Cookie；提供 DNT 请求头、无图省流模式、长按网页元素上下文菜单，以及三级第三方 App 唤端拦截（拦截 / 询问 / 允许；Agent 运行期间强制拦截）。
- **轻量广告拦截**：内置基础规则库，支持在线订阅规则更新与自定义规则编辑（覆盖 `||domain^`、`@@||whitelist^`、`domain##selector` 等常见 ABP 子集语法，不涵盖全部高级扩展语法），保存后热重载生效。

### 用户脚本与下载管理
- **用户脚本（Userscripts）**：支持常见 `==UserScript==` 元数据（`@name`、`@match`、`@exclude`、`@run-at`、`@grant`、`@require`、`@unwrap` 等）、代码/URL 导入与 `.user.js` 链接拦截、完整源码子页编辑、单脚本与批量 ZIP 导出（含预设脚本识别）、脚本菜单命令，内置防跳 App 与解除复制限制脚本 `anti_app_hijack.user.js`。
- **下载管理器**：支持内置多线程分块断点续传下载器与系统 `DownloadManager` 切换、针对常见国内网盘的基础请求头与 Cookie 适配（受限于第三方站点策略变动，不保证长期有效）、文件类型筛选、共享文件安全删除、系统分享、APK 安装与在线检查更新。

### WebDAV 与备份中心
- **WebDAV 同步与本地备份**：支持 `PROPFIND`/`MKCOL`/`PUT`/`GET` 同步以及工作区备份包的导出/导入（支持合并或覆盖恢复、Zip-Slip 路径校验与本地密钥/凭据隔离）。

### AI 对话窗、技能与本地 MCP
- **多会话悬浮对话窗**：支持会话持久化恢复、运行中实时重引导、接管暂停后带指令恢复，以及每会话独立模型与思考深度（Reasoning Effort）切换。
- **多模型接入**：内置主流模型厂商目录并支持自定义 OpenAI 兼容端点（含 Ollama / vLLM 等本地无鉴权服务），支持 `/models` 列表拉取与连通性测试。
- **多模态附件与本地技能**：单次对话支持最多 5 个手机附件（图片作为视觉输入，文件拷贝至 `uploads/`）；内置 Markdown 技能文档（`homepage_dev.md`、`userscript_dev.md`、`cloud_drive_download.md`），支持完整源码编辑与自定义导入。
- **本地 MCP 服务网关**：提供遵循 Model Context Protocol（JSON-RPC 2.0）的 `GET /sse` 与 `POST /mcp` 端点，默认监听 `127.0.0.1:3090` 并开启 Bearer Token 鉴权（开启局域网访问且未开启认证时，服务端会自动拒绝非回环来源请求）；仓库 `scripts/acid-mcp-stdio-bridge.py` 提供 stdio 客户端桥接。

---

## Agent 工具与动作

应用内 Agent 默认可使用 `AcidSandboxTools` 注册的 5 个工具；可在 **「设置 → AI 与自动化 → 允许使用 bash 工具」** 中关闭 `bash`（该开关仅保存在本地 `SharedPreferences`，不导出至 `settings.json`，因此 Agent 无法通过改写配置文件自行重新开启 `bash`）。

本地 MCP 网关默认仅对外暴露 `browser` 工具；在 MCP 设置中关闭「仅允许暴露 browser 工具」后，会暴露除 `browser` 外的其余工作区工具——具体暴露清单受全局 `bash` 开关约束（`bash` 开启时开放 `read`/`write`/`edit`/`bash`；关闭时仅开放 `read`/`write`/`edit`，运行时切换开关会通过 `notifications/tools/list_changed` 通知已连接的客户端）：

| 工具名 | 说明 |
| :--- | :--- |
| `browser` | 网页感知与自动化入口，通过 `action` 参数执行具体浏览器动作 |
| `read` | 读取 `acid_workspace/` 内的 UTF-8 文本文件（按行切片 `offset`/`limit`）或直接视觉查看本地栅格图片（`.jpg`、`.jpeg`、`.png`、`.webp`、`.gif`、`.bmp`） |
| `write` | 创建或覆写工作区文本文件；写入 `userscripts/<name>.user.js` 时自动校验脚本头并安装，写入 `settings.json` / `bookmarks.json` 自动热重载 |
| `edit` | 对工作区已有文本文件执行精确字符串替换（支持 `replace_all`） |
| `bash` | 在应用进程权限下通过 `/system/bin/sh -c` 执行命令（默认工作目录为 `acid_workspace/`，含 toybox、`curl`、`grep`、`sed`、`awk`、`file`；可在设置中关闭） |

### `browser` 工具支持的 `action`

| `action` | 功能说明 | 关键参数 |
| :--- | :--- | :--- |
| `observe` | 提取当前页面 `[e1..eN]` 交互元素（含模态浮层优先排序）与分页正文摘录 | `selector`、`offset`、`limit`、`text_offset`、`text_limit`、`viewport_only` |
| `screenshot` | 截取当前可见视口图像并自动对齐坐标空间（长边上限 `1536px`） | `som`（仅在返回图像绘制 `[e1..eN]` 框）、`save_path` |
| `navigate` | 在目标标签页打开 HTTP(S) 网页、`workspace://...` 或工作区内 `file://` 文件 | `url` |
| `click` | 点击页面元素（前台原生触摸 / 后台 DOM 点击，含重定位自愈） | `ref` / `text`（可配 `exact`） / `selector` / `x`、`y`、`coord_space` |
| `fill` | 向输入框或富文本区域填值并回读校验 | `ref` / `selector`、`text`、`clear`、`submit` |
| `select` | 在 `<select>` 下拉框中选择指定值或文本选项 | `ref`、`text` |
| `scroll` | 滚动视口、指定容器或页面内最大可滚动区域 | `direction`（`down`/`up`/`left`/`right`/`top`/`bottom`）、`amount`、`ref` |
| `wait` | 等待 DOM 稳定、元素出现、文本出现/消失、网络空闲或固定延时 | `condition`（`stable`/`selector`/`text`/`gone`/`networkidle`/`ms`）、`selector`、`text`、`quiet_ms`、`ms`、`timeout_ms` |
| `eval` | 在页面执行 JavaScript（支持 `async/await` 与语法校验）并折叠超大内联 Base64 返回 | `code` |
| `upload` | 将工作区非受保护文件上传至网页文件选择器 | 点击目标（`ref`/`text`/`selector`/`x`/`y`）+ `file_path` 或 `file_paths` |
| `download` | 拉起内置多线程下载确认页（自动匹配常见网盘 UA 与 Cookie） | `url`、`file_name`、`user_agent` |
| `set_mode` | 切换当前标签页桌面（`1280px`）或手机模式 | `mode`（`desktop`/`mobile`） |
| `tabs` | 列出、新建、切换或关闭标签页 | `tab_action`（`list`/`new`/`switch`/`close`）、`tab_id`、`url` |
| `back` | 当前标签页后退 | — |
| `reload` | 刷新当前标签页 | — |
| `request_takeover` | 暂停自动化循环并交由人工处理 | `reason` |

---

## 安全边界与已知限制

使用本项目的 AI Agent、用户脚本或本地 MCP 能力前，请务必了解以下系统边界与风险：

1. **`bash` 工具无内核级路径、权限或网络隔离（重点风险）**
   - 在非 Root Android 环境下，`bash` 直接通过 `/system/bin/sh -c` 启动子进程，继承与浏览器主进程相同的应用 UID 权限，**仅将初始工作目录（`cwd`）设为 `acid_workspace/`，无法阻断对应用自身私有目录的访问或外部网络请求**。
   - 当浏览包含恶意提示词注入（Prompt Injection）的不可信网页、或在 MCP 模式下对外开放了全部工具时，恶意指令若触发 `bash`，可读取 `shared_prefs`（含模型 API Key 密文/配置、MCP Token）或 `app_webview/Default/Cookies*` 等应用私有文件，或通过 `curl` 发起任意网络请求。
   - **安全建议**：如果不需要命令行处理能力，建议在 **「设置 → AI 与自动化」** 中关闭 **「允许使用 bash 工具」**（关闭后应用内 Agent 与外部 MCP 网关会同步隐藏并拒绝执行 `bash`）；保持开启时，请勿在不可信网页上运行无人值守的 Agent 自动化任务。

2. **工作区工具的边界范围**
   - `read`、`write`、`edit` 与 `upload` 均在 Java 应用层执行了 `acid_workspace/` 规范路径边界校验，并对 `settings.json`、`userscripts/`、`adblock/` 等受保护配置施加了上传/注入检查，但它们属于**应用代码层约束**，而非操作系统容器级沙箱。

3. **用户脚本与自定义主页边界**
   - 受限于 Android 系统 `WebView` 机制，用户脚本注入在网页主 JS 上下文中运行（不具备桌面浏览器扩展那样的独立 Isolated World 隔离）；本地主页则拥有 `window.acidHome` 特权桥接接口。**请勿安装、导入来源不明的第三方用户脚本或自定义主页。**

4. **无痕模式定位**
   - 无痕模式运行在同一应用进程内的 `WebView` 实例上，主要提供不记录本地浏览历史、禁用表单保存/磁盘缓存以及退出时清理临时会话与 Cookie 的轻量隐私能力；它不具备独立多进程隔离，也不能代替专业反指纹或强隐私浏览器使用。

5. **本地 MCP 服务与网络边界**
   - MCP 服务默认仅绑定回环地址 `127.0.0.1:3090`、默认开启 Bearer Token 认证且默认仅暴露 `browser` 工具。开启「允许局域网连接」时通信采用明文 HTTP（无 TLS 加密），请仅在可信局域网环境中使用并保持 Token 认证开启。

6. **上下文长度与运行范围限制**
   - `AcidAgentLoop` 不对历史对话或截图做自动摘要压缩，长会话会持续累积 Token 消耗与内存占用，复杂长任务建议分段新建会话。
   - 本项目不包含无障碍（AccessibilityService）或跨 App 系统级操控能力，所有自动化能力均限定在本应用 `WebView` 与其私有工作区内。

---

## 快速上手与模型配置

1. 安装构建产物 `build/Acid-browser.apk`。
2. 在底部菜单「☰」进入 **「模型配置」**：
   - 可选用内置厂商目录（填入 API Key 后装载模型），或添加自定义 OpenAI 兼容服务（Base URL 填至 `/v1`，本地无鉴权服务如 `http://127.0.0.1:11434/v1` 可留空密钥）；
   - 支持从 `/models` 同步模型列表、手动添加模型 ID 与连通性测试。
3. 点击顶部菜单入口打开悬浮对话窗，选择模型与思考深度后即可下达任务。

---

## 应用私有工作区目录

设置、书签、历史快照、主页、技能、用户脚本与广告规则保存在应用私有工作区：

```text
/data/user/0/com.acid.browser/files/acid_workspace/
├── settings.json                 # 全局浏览器设置（支持热重载；不包含安全开关如 bash/MCP 状态）
├── bookmarks.json                # 书签数据（支持热重载）
├── history.json                  # 最近浏览历史只读快照（最多 1000 条）
├── userscript_storage.json       # 用户脚本 GM_* 持久化存储
├── uploads/                      # 对话附件暂存目录
├── homepage/
│   └── index.html                # 本地主页入口
├── skills/
│   ├── homepage_dev.md           # 主页定制技能
│   ├── userscript_dev.md         # 用户脚本开发技能
│   └── cloud_drive_download.md   # 网盘直链下载技能
├── userscripts/
│   └── anti_app_hijack.user.js   # 内置防跳 App 与解除复制限制脚本
└── adblock/
    ├── custom_rules.txt          # 自定义广告拦截规则
    └── subscriptions.txt         # 在线订阅规则缓存
```

---

## 权限说明

应用仅声明以下 8 项权限，无需 Root、无障碍服务或系统悬浮窗权限（其中摄像头与麦克风仅在用户手动触发时按需申请，绝不在启动时申请或后台静默授权，Agent 自动化运行期间自动拒绝）：

| 权限名称 | 用途说明 |
| :--- | :--- |
| `INTERNET` | 网页浏览、模型 API 请求、WebDAV 同步、规则订阅与更新检查 |
| `ACCESS_NETWORK_STATE` | 网络连接状态检测与局域网 IP 获取 |
| `READ_EXTERNAL_STORAGE` | 读取本地已下载文件与备份导入 |
| `WRITE_EXTERNAL_STORAGE` | 保存下载文件与备份导出至存储 |
| `REQUEST_INSTALL_PACKAGES` | 在下载管理或更新弹窗中安装 APK |
| `CAMERA` | 按需用于网页实时摄像头（人脸验证/扫码）与网页拍照上传（可按域名弹窗确认并在设置中全局关闭） |
| `RECORD_AUDIO` | 按需用于网页实时语音/带语音活体检测与录像上传（仅在请求音频采集时按需申请） |
| `MODIFY_AUDIO_SETTINGS` | 配合 `WebView` 网页实时音视频采集进行音频路由控制 |

---

## 构建与测试

### 环境要求
- Linux / macOS
- JDK 8+（`javac`、`java`）
- Node.js（运行 JS Bridge 回归测试）
- Android SDK Build Tools（`aapt`、`dx`、`zipalign`、`apksigner`）及 `android.jar`（`minSdkVersion` 为 `24`）

### 常用命令
```bash
# 运行全部 JVM 与 JS 回归测试，编译并输出签名 APK（build/Acid-browser.apk）
./build.sh

# 仅运行 JVM 与 JS 回归测试
./test.sh
```

## 致谢

本项目已链接认可 [LINUX DO](https://linux.do) 社区，感谢社区支持与反馈。
