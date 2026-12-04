# 自定义主页编写规范

本文件规定 Acid Android 浏览器自定义主页的编写方式。主页是用户打开浏览器和新标签页时看到的页面。

---

## 1. 何时使用本规范

用户要求设计、修改、美化浏览器主页时使用。

涉及以下需求时不要动主页：修改浏览器设置 → 用设置面板；修改书签数据 → 编辑 `bookmarks.json`。

---

## 2. 先问清偏好，再动手

主页是高度个人化的界面。首次接到主页需求时，先向用户确认以下问题，不要直接开始写代码：

1. **风格倾向**：极简纯色 / 毛玻璃 / 深色科技 / 自然风景 / 二次元
2. **主色或壁纸**：指定颜色、指定图片，还是交给浏览器每日随机
3. **需要哪些组件**：时钟、日期、搜索框、书签、便签、天气、一言、倒计时
4. **布局**：居中单列 / 上下分区 / 卡片网格
5. **是否保留官方默认**：完全重做，还是在默认模板上调整

用户已明确说明的项直接采用，不必重复询问。

---

## 3. 文件结构

| 路径 | 说明 |
| :--- | :--- |
| `homepage/index.html` | 入口文件，必需 |
| `homepage/style.css` | 可选，样式 |
| `homepage/app.js` | 可选，脚本 |
| `homepage/icons/<域名>.png` | 可选，自定义图标 |

`homepage/` 目录在浏览器清理工作区临时文件时不会被删除。

### 默认模板标记

官方默认主页第一行含 `<!-- ACID_DEFAULT_HOMEPAGE -->`。浏览器检测到该标记时会用官方模板覆盖它。

**一旦为用户定制主页，必须删除这一行。** 删除后浏览器不再覆盖该文件，用户的定制内容在应用重启和版本升级后都会保留。

---

## 4. 必需的头部声明

```html
<!DOCTYPE html>
<html lang="zh-CN">
<head>
    <script src="https://acid-favicon.local/preload.js"></script>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no, viewport-fit=cover">
    <meta name="color-scheme" content="light dark">
    <!-- 声明由主页自行接管深色模式：禁用原生 #000000 强制覆盖和算法反色 -->
    <meta name="acid-theme-aware" content="true">
</head>
</html>
```

---

## 5. 原生搜索协议

浏览器拦截 `acid://search?q=...` 并交给用户当前配置的搜索引擎（Google、Bing、百度、DuckDuckGo 等）。

```javascript
function doSearch(keyword) {
    if (!keyword || !keyword.trim()) return;
    window.location.href = 'acid://search?q=' + encodeURIComponent(keyword.trim());
}
```

用表单提交：

```html
<form action="acid://search" method="get">
    <input type="text" name="q" placeholder="搜索或输入网址" autocomplete="off">
</form>
```

---

## 6. 特权主页 API（`window.acidHome`）

浏览器在可信本地主页（`<workspace>/homepage/**`）自动挂载高权限原生桥 `window.acidHome`（`v1.0`）。通过 `preload.js` 可在首屏第 0 毫秒同步使用，未引入 `preload.js` 时也会在加载阶段自动注入。

> 浏览器保留本地文件安全隔离（禁止跨 `file://` 目录随意 XHR），请统一使用 `window.acidHome` 读写书签、历史与发起免 CORS 请求，**不要**使用过时的 `XMLHttpRequest('GET', '../bookmarks.json')`。

### 6.1 书签读取、实时同步与增删

```javascript
function renderBookmarks(list) { /* 渲染书签网格 */ }

// 1. 首次加载：优先使用 preload 注入数据，或直接调用 acidHome.getBookmarks()
if (Array.isArray(window.__INITIAL_BOOKMARKS)) {
    renderBookmarks(window.__INITIAL_BOOKMARKS);
} else if (window.acidHome) {
    renderBookmarks(window.acidHome.getBookmarks());
}

// 2. 浏览器书签变更时实时推送
window.__updateAcidBookmarks = function (list) {
    renderBookmarks(list);
};

// 3. 在主页中直接增删书签（仅限 http/https）
// acidHome.addBookmark('GitHub', 'https://github.com', '开发/开源');
// acidHome.removeBookmark('https://github.com');
```

每个书签对象结构（`folder`、`time`、`cachedIcon` 为可选字段）：
```json
{
  "title": "GitHub",
  "url": "https://github.com",
  "folder": "开发/开源",
  "time": 1732523600000,
  "cachedIcon": "data:image/png;base64,..."
}
```

### 6.2 最近访问历史、常用站点、标签页与下载

```javascript
if (window.acidHome) {
    const recent = acidHome.getRecentHistory(12); // [{ title, url, time, cachedIcon? }]
    const topSites = acidHome.getTopSites(8);     // [{ title, url, time, visits, cachedIcon? }]
    const tabs = acidHome.getTabs();              // [{ id, title, url, active, isHome }]
    const downloads = acidHome.getDownloads(10);  // [{ id, fileName, url, status, ... }]
}
```

### 6.3 搜索引擎与原生面板联动

```javascript
if (window.acidHome) {
    const se = acidHome.getSearchEngine();        // { index, code, name, customUrl, engines }
    // acidHome.setSearchEngine('google');        // 支持 code ('google'|'baidu'|'bing'|'duckduckgo'|'custom') 或下标
    // acidHome.search('关键词');                 // 立即触发原生搜索
    // acidHome.openTab('https://github.com', false); // 前台/后台新建标签页
    // acidHome.openPanel('history');             // 可选: bookmarks | history | downloads | settings | agent | tabs | userscripts | skills | adblock | mcp | about
}
```

### 6.4 免 CORS 网络请求（替代跨域 fetch）

浏览器通过原生 HTTP 代发公网 `http://` / `https://` 请求（限制单次响应 2 MB、超时上限 20 秒），彻底不受 WebView `file://` CORS 限制：

```javascript
// 直接获取文本响应：{ ok, okStatus, status, url, text, headers }
const resp = await acidHome.fetch('https://wttr.in/?format=j1');

// 或直接解析 JSON（非 2xx 自动 reject）：
const weather = await acidHome.fetchJson('https://wttr.in/?format=j1');
const quote = await acidHome.fetchJson('https://v1.hitokoto.cn/?c=d&max_length=30');
```

### 6.5 专属持久化存储（`homepage/storage.json`）

不受 WebView `localStorage` 配额或清理缓存影响，保存在工作区 `homepage/storage.json`（上限 2 MB）：

```javascript
acidHome.storageSet('todos', [{ text: '写代码', done: false }]);
const todos = acidHome.storageGet('todos', []);
const keys = acidHome.storageKeys();
acidHome.storageRemove('todos');
```

### 可滚动书签区

头部和搜索框固定，书签区独立滚动：

```css
body { height: 100vh; margin: 0; display: flex; flex-direction: column; overflow: hidden; }
.header { flex-shrink: 0; }
.bookmarks {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
    -webkit-overflow-scrolling: touch;
}
```

### 图标

优先使用 `item.cachedIcon`（来自 `getBookmarks` / `getRecentHistory` / `getTopSites`），缺失时再通过内置代理加载 `https://acid-favicon.local/icon?host=<域名>`，失败则降级为首字母色块。

---

## 7. 深色模式（支持跟随系统 / 浅色 / 深色三态）

必须在 `<head>` 中加入 `<meta name="acid-theme-aware" content="true">`，原生就会停止注入 `#000000` 强制样式和算法反色，并在 `<html>` 实时同步 `data-acid-theme="dark" | "light"`：

```css
:root {
    --bg: #F8FAFC;
    --card: rgba(255, 255, 255, 0.85);
    --text: #0F172A;
    --muted: #64748B;
}

:root[data-acid-theme="dark"] {
    --bg: #0A0E14;
    --card: rgba(18, 24, 34, 0.85);
    --text: #F1F5F9;
    --muted: #94A3B8;
}

@media (prefers-color-scheme: dark) {
    :root:not([data-acid-theme="light"]) {
        --bg: #0A0E14;
        --card: rgba(18, 24, 34, 0.85);
        --text: #F1F5F9;
        --muted: #94A3B8;
    }
}
```

如需在 JS 中感知主题切换（例如更新 Canvas / 图表颜色）：

```javascript
if (window.acidHome) {
    const cur = acidHome.getTheme(); // { dark: boolean, theme: 'dark'|'light', mode: 'system'|'light'|'dark' }
    acidHome.onThemeChange(function (info) {
        console.log('主题变化:', info.dark, info.mode);
    });
}
```

---

## 8. 推荐免密钥公网接口（请通过 `acidHome.fetchJson(...)` 请求）

使用 `window.acidHome.fetchJson(url)` 即可在主页内无 CORS 限制地调用以下免密钥接口：

### 一言（随机句子）

```
https://v1.hitokoto.cn/?c=a&c=b&c=c&max_length=30     动漫游戏
https://v1.hitokoto.cn/?c=d&c=e&c=k&max_length=30     文学哲理
```

返回：`{"hitokoto": "句子", "from": "出处", "from_who": "作者"}`

### 今日诗词

```
https://v2.jinrishici.com/one.json
```

返回：`{"data": {"content": "...", "origin": {"title": "...", "author": "..."}}}`

### 壁纸

```
https://bing.biturl.top/?resolution=1920&format=image&index=0&mkt=zh-CN     必应每日
https://picsum.photos/1080/1920?blur=2                                      高斯模糊照片
https://picsum.photos/1080/1920                                             清晰照片
https://api.paugram.com/wallpaper/                                          二次元风景
```

### 天气

```
https://wttr.in/?format=j1
```

返回 JSON，含当前温度（°C）、天气状况、风速和预报。

---

## 9. 交付流程

1. 写入 `homepage/index.html`（删除 `<!-- ACID_DEFAULT_HOMEPAGE -->`）
2. 跳转验证：`browser(action='navigate', url='acid://home')`
3. 观察渲染：`browser(action='observe')`
4. 检查项：
   - 时钟、搜索框、书签正常显示
   - 无图片加载失败
   - 无横向滚动条
   - 深色模式下文字可读
5. 向用户说明已实现的组件与配色，告知点击主页按钮或新建标签页即可看到效果。
