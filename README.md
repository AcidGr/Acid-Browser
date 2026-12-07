# Acid Browser

**Acid Browser** 是一款基于 Android 系统原生 `WebView` 构建的浏览器，无 AndroidX 或第三方大型 SDK 依赖，内置自主 AI Agent 对话循环、本地沙盒工作区、用户脚本引擎、ABP 广告拦截引擎、WebDAV 备份同步中心与本地 MCP 服务网关。

[English](README_EN.md) | [中文说明](README.md)

---

## 目录

- [Agent 交互与上下文机制](#agent-交互与上下文机制)
- [浏览器功能](#浏览器功能)
- [Agent 工具与动作](#agent-工具与动作)
- [快速上手与模型配置](#快速上手与模型配置)
- [沙盒工作区目录](#沙盒工作区目录)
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
- **GPU 视口截图**：`screenshot` 通过 `PixelCopy` 捕获当前视口画面，自动对齐桌面/手机模式坐标空间；支持 `som=true` 仅在返回的图像本身绘制 `[e1..eN]` 标注框（不修改网页 DOM），并支持 `save_path` 保存原分辨率截图至工作区。
- **本地看图工具**：`read` 可直接解码并将工作区内的栅格图片（`.jpg`、`.jpeg`、`.png`、`.webp`、`.gif`、`.bmp`）作为视觉内容送入模型上下文。
- **高水位图片保留与上下文管理**：常规会话保留全部多模态图片以维持 Prompt Cache 前缀稳定，仅在超出高水位上限（`30` 张图或 `16 MiB` Base64）时按 `10` 张 / `8 MiB` 步长卸载最老批次（保留最新一张）；非 DOM 大输出超过 `8192` 字符且距队尾超过 `12` 条消息时自动头尾折叠。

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
- **浏览历史**：采用无限容量 SQLite WAL 存储，支持分页加载、关键词检索、按「今天 / 昨天 / 最近 7 天 / 更早以前」分组及单选/批量删除，并同步导出最近记录只读快照至工作区 `history.json`。
- **自定义流光主页**：内置自定义 HTML/CSS/JS 主页入口（`homepage/index.html`），通过特权桥接接口 `window.acidHome` 提供主题同步、常用站点、书签增删改查、搜索引擎切换与本地存储能力。

### 界面、隐私与防护
- **三态主题与全屏**：支持跟随系统、日间、OLED 纯黑夜间三种主题模式；全屏模式适配异形屏挖孔并保留右下角退出按钮；支持全局网页字号百分比实时预览缩放。
- **无痕与隐私保护**：无痕模式不写入历史库、禁用表单保存与磁盘缓存、退出自动清理临时会话与 Cookie；提供 DNT 请求头、无图省流模式、长按网页元素上下文菜单，以及三级第三方 App 唤端拦截（拦截 / 询问 / 允许；Agent 运行期间强制拦截）。
- **ABP 广告拦截引擎**：内置规则库、支持在线订阅规则更新与自定义规则编辑（`||domain^`、`@@||whitelist^`、`domain##selector`），保存后热重载生效。

### 用户脚本与下载管理
- **用户脚本（Userscripts）**：支持 `==UserScript==` 元数据（`@name`、`@match`、`@exclude`、`@run-at`、`@grant`、`@require`、`@unwrap` 等）、代码/URL 导入与 `.user.js` 链接拦截、单脚本与批量 ZIP 导出（含预设脚本识别）、脚本菜单命令，内置防跳 App 与解除复制限制脚本 `anti_app_hijack.user.js`。
- **下载管理器**：支持内置多线程分块断点续传下载器与系统 `DownloadManager` 切换、网盘直链请求头与 Cookie 适配、文件类型筛选、共享文件安全删除、系统分享、APK 安装与在线检查更新。

### WebDAV 与备份中心
- **WebDAV 同步与本地备份**：支持 `PROPFIND`/`MKCOL`/`PUT`/`GET` 同步以及工作区备份包的导出/导入（支持合并或覆盖恢复、Zip-Slip 校验与密钥/凭据隔离）。

### AI 对话窗、技能与本地 MCP
- **多会话悬浮对话窗**：支持会话持久化恢复、运行中实时重引导、接管暂停后带指令恢复，以及每会话独立模型与思考深度（Reasoning Effort）切换。
- **多模型接入**：内置主流模型厂商目录并支持自定义 OpenAI 兼容端点（含 Ollama / vLLM 等本地无鉴权服务），支持 `/models` 列表拉取与连通性测试。
- **多模态附件与本地技能**：单次对话支持最多 5 个手机附件（图片作为视觉输入，文件拷贝至 `uploads/`）；内置 Markdown 技能包（`homepage_dev.md`、`userscript_dev.md`、`cloud_drive_download.md`）并支持自定义导入。
- **本地 MCP 服务网关**：提供遵循 Model Context Protocol（JSON-RPC 2.0）的 `GET /sse` 与 `POST /mcp` 端点，默认监听 `127.0.0.1:3090` 并强制 Bearer Token 鉴权（支持开关局域网绑定与重置令牌），仓库 `scripts/acid-mcp-stdio-bridge.py` 提供 stdio 客户端桥接。

---

## Agent 工具与动作

应用内 Agent 使用 `AcidSandboxTools` 注册的全部 5 个工具；本地 MCP 网关默认仅对外暴露 `browser` 工具（可在 MCP 设置中关闭「仅允许暴露 browser 工具」后开放全部 5 个工具）：

| 工具名 | 说明 |
| :--- | :--- |
| `browser` | 网页感知与自动化入口，通过 `action` 参数执行具体浏览器动作 |
| `read` | 读取沙盒工作区内的 UTF-8 文本文件（按行切片 `offset`/`limit`）或直接视觉查看本地栅格图片（`.jpg`、`.jpeg`、`.png`、`.webp`、`.gif`、`.bmp`） |
| `write` | 创建或覆写工作区文本文件；写入 `userscripts/<name>.user.js` 时自动校验脚本头并安装，写入 `settings.json` / `bookmarks.json` 自动热重载 |
| `edit` | 对工作区已有文本文件执行精确字符串替换（支持 `replace_all`） |
| `bash` | 在沙盒工作区目录运行 Android `/system/bin/sh -c` 命令（内置 toybox、`curl`、`grep`、`sed`、`awk`、`file`） |

### `browser` 工具支持的 `action`

| `action` | 功能说明 | 关键参数 |
| :--- | :--- | :--- |
| `observe` | 提取当前页面 `[e1..eN]` 交互元素（含模态浮层优先排序）与分页正文摘录 | `selector`、`offset`、`limit`、`text_offset`、`text_limit`、`viewport_only` |
| `screenshot` | 截取当前可见视口图像并自动对齐坐标空间 | `som`（仅在返回图像绘制 `[e1..eN]` 框）、`save_path` |
| `navigate` | 在目标标签页打开 HTTP(S) 网页或工作区 `file://` 文件 | `url` |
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

## 快速上手与模型配置

1. 安装构建产物 `build/Acid-browser.apk`。
2. 在底部菜单「☰」进入 **「模型配置」**：
   - 可选用内置厂商目录（填入 API Key 后装载模型），或添加自定义 OpenAI 兼容服务（Base URL 填至 `/v1`，本地无鉴权服务如 `http://127.0.0.1:11434/v1` 可留空密钥）；
   - 支持从 `/models` 同步模型列表、手动添加模型 ID 与连通性测试。
3. 点击右上角 Agent 图标打开悬浮对话窗，选择模型与思考深度后即可下达任务。

---

## 沙盒工作区目录

设置、书签、历史快照、主页、技能、用户脚本与广告规则保存在应用私有沙盒工作区：

```text
/data/user/0/com.acid.browser/files/acid_workspace/
├── settings.json                 # 全局浏览器设置（支持热重载）
├── bookmarks.json                # 书签数据（支持热重载）
├── history.json                  # 最近浏览历史只读快照
├── uploads/                      # 对话附件暂存目录
├── homepage/
│   └── index.html                # 自定义主页入口
├── skills/
│   ├── homepage_dev.md           # 主页定制技能
│   ├── userscript_dev.md         # 用户脚本开发技能
│   └── cloud_drive_download.md   # 网盘直链下载技能
├── userscripts/
│   ├── anti_app_hijack.user.js   # 内置防跳 App 与解除复制限制脚本
│   └── userscript_storage.json   # 脚本 GM_* 持久化存储
└── adblock/
    ├── builtin_rules.txt         # 内置过滤规则副本
    ├── custom_rules.txt          # 自定义广告拦截规则
    └── subscriptions.txt         # 在线订阅规则缓存
```

---

## 权限说明

应用仅申请以下 5 项基础权限，无需 Root、无障碍服务或系统悬浮窗权限：

| 权限名称 | 用途说明 |
| :--- | :--- |
| `INTERNET` | 网页浏览、模型 API 请求、WebDAV 同步、规则订阅与更新检查 |
| `ACCESS_NETWORK_STATE` | 网络连接状态检测与局域网 IP 获取 |
| `READ_EXTERNAL_STORAGE` | 读取本地已下载文件与备份导入 |
| `WRITE_EXTERNAL_STORAGE` | 保存下载文件与备份导出至存储 |
| `REQUEST_INSTALL_PACKAGES` | 在下载管理或更新弹窗中安装 APK |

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
