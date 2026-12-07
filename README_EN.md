# Acid Browser

**Acid Browser** is an Android browser built directly on top of the system `WebView` with zero AndroidX or large third-party SDK dependencies. It integrates an in-app AI Agent loop, a local sandbox workspace, a userscript engine, an ABP-compatible ad blocker, a WebDAV backup/sync center, and a local MCP gateway.

[English](README_EN.md) | [中文说明](README.md)

---

## Agent Interaction & Context Design

### 1. In-Page DOM Semantic Tree & Native Input Loop
- **Semantic Handles (`[e1..eN]`)**: The injected `agent_bridge.js` walks visible, unoccluded interactive nodes to produce compact `[e1..eN]` element handles and a paginated page text excerpt. Visible modal overlays (`dialog[open]`, `[role="dialog"]`, `[role="alertdialog"]`, etc.) are scanned first so their controls sit at the front of the `[e1..eN]` list.
- **Native Touch & Verified Form Input**: `click` resolves element geometry and dispatches native Android `MotionEvent` taps on foreground tabs (or DOM clicks on background tabs) with self-healing locators and post-click effect re-checks; `fill` supports controlled inputs (React/Vue) with readback verification; `scroll` automatically falls back to the largest visible scrollable container when the document body is not vertically scrollable.
- **Closed-Loop Observation**: Every state-changing `browser` action automatically appends the updated page observation and `[e1..eN]` handles.

### 2. Visual Observation & Workspace Image Inspection
- **GPU Viewport Capture**: `screenshot` uses `PixelCopy` with coordinate spaces automatically aligned to Mobile or Desktop mode, optional off-DOM `[e1..eN]` overlays (`som=true`), and optional workspace export (`save_path`).
- **Direct Local Image Reading**: `read` decodes and attaches local raster images inside `acid_workspace/` (`.jpg`, `.jpeg`, `.png`, `.webp`, `.gif`, `.bmp`) visually into model context.
- **High-Watermark Image Retention**: Multimodal images remain intact across normal sessions to preserve prompt-cache prefixes and enable side-by-side image comparison; only when exceeding `30` images or `16 MiB` Base64 payloads are the oldest chunks offloaded in batches (`10` images / `8 MiB`), always retaining the newest image. Non-DOM tool outputs over `8192` chars fold cleanly after `12` subsequent messages.

### 3. Foreground Anti-Touch Lock & Human Takeover
- **Anti-Touch Lock**: While the Agent drives the foreground tab, touches on that WebView and its navigation chrome are locked while users remain free to browse other tabs.
- **Human Takeover**: For logins, CAPTCHAs, SMS codes, or payments, the Agent pauses via `request_takeover` (or the user taps **Take Over**). Users can resume directly or send typed steering instructions from the Agent drawer.

---

## Browser Features

- **Browsing & Tabs**: Address bar navigation and search (`acid://search?q=...`, customizable search engines), 2-column thumbnail tab overview with active-Agent tab protection, per-tab Desktop (`1280px` + Desktop UA) / Mobile toggle, and startup tab session restore.
- **Bookmarks & History**: Bookmark folders, multi-select batch move/delete, Netscape HTML & JSON import/export; unlimited SQLite WAL browsing history with pagination, search, time-bucket grouping, single/batch deletion, and a read-only `history.json` recent snapshot in the workspace.
- **Custom Homepage**: Local HTML/CSS/JS homepage (`homepage/index.html`) backed by the privileged `window.acidHome` bridge (theme sync, Top Sites, bookmarks CRUD, search engine selection, and local storage).
- **Appearance & Privacy**: 3-state theme (System / Light / OLED Black Dark), display-cutout fullscreen mode, live-preview webpage text zoom, Incognito mode, Do Not Track (DNT), image blocking, long-press context menu, and 3-level third-party app launch interception (enforced as block during Agent automation).
- **Ad Blocker**: Built-in rule set, online ABP/EasyList subscriptions, and live-reloaded custom rules (`||domain^`, `@@||whitelist^`, `domain##selector`).
- **Userscripts**: Native `==UserScript==` metadata (`@name`, `@match`, `@exclude`, `@run-at`, `@grant`, `@require`, `@unwrap`), code/URL import, `.user.js` link interception, single `.user.js` & batch ZIP export with preset detection, menu commands, and the built-in `anti_app_hijack.user.js`.
- **Download Manager**: Built-in multi-threaded chunked downloader or system `DownloadManager`, cloud-drive header/Cookie support, category filters, shared-file-safe single/batch deletion, system share, APK install, and update check.
- **WebDAV & Backup Center**: WebDAV sync (`PROPFIND`/`MKCOL`/`PUT`/`GET`) and local backup import/export with merge or overwrite restore modes, Zip-Slip validation, and secret isolation.
- **Agent Chat, Skills & MCP**: Persistent multi-session chat drawer, OpenAI-compatible provider directory and custom endpoints (including unauthenticated local Ollama/vLLM), per-session model and reasoning-effort selector, up to 5 chat attachments (`uploads/`), Markdown skills (`homepage_dev.md`, `userscript_dev.md`, `cloud_drive_download.md`), and a local JSON-RPC 2.0 MCP server (`GET /sse`, `POST /mcp`, bound to `127.0.0.1:3090` with Bearer auth and optional LAN toggle, plus `scripts/acid-mcp-stdio-bridge.py`).

---

## Agent Tools & Actions

The in-app Agent uses all 5 tools from `AcidSandboxTools`. The MCP server defaults to exposing only `browser`, and can optionally expose all 5 tools from the same registry by disabling "Expose browser Tool Only" in MCP settings:

| Tool | Description |
| :--- | :--- |
| `browser` | Inspect and automate the live WebView via `action` |
| `read` | Read line-numbered UTF-8 text files (`offset`/`limit`) or visually inspect local raster images (`.jpg`, `.jpeg`, `.png`, `.webp`, `.gif`, `.bmp`) inside `acid_workspace/` |
| `write` | Create or overwrite workspace files (live-validates/installs `userscripts/*.user.js`; hot-reloads `settings.json` / `bookmarks.json`) |
| `edit` | Exact literal string replacement in existing workspace text files (`replace_all` supported) |
| `bash` | Execute Android `/system/bin/sh -c` commands inside `acid_workspace/` (toybox utilities, `curl`, `grep`, `sed`, `awk`, `file`) |

### `browser` Actions

| `action` | Purpose | Key Parameters |
| :--- | :--- | :--- |
| `observe` | Extract `[e1..eN]` interactive handles (priority overlay scan first) and paginated text excerpt | `selector`, `offset`, `limit`, `text_offset`, `text_limit`, `viewport_only` |
| `screenshot` | Capture viewport image with automatic mobile/desktop coordinate alignment | `som` (off-DOM `[e1..eN]` boxes), `save_path` |
| `navigate` | Load HTTP(S) URL or workspace `file://` path | `url` |
| `click` | Tap element (foreground `MotionEvent` / background DOM click, self-healing locator) | `ref` / `text` (+ `exact`) / `selector` / `x`, `y`, `coord_space` |
| `fill` | Fill input or `contenteditable` element with readback verification (React/Vue safe) | `ref` / `selector`, `text`, `clear`, `submit` |
| `select` | Pick option in a `<select>` dropdown | `ref`, `text` |
| `scroll` | Scroll viewport, target container, or auto-detected largest scrollable container | `direction` (`down`/`up`/`left`/`right`/`top`/`bottom`), `amount`, `ref` |
| `wait` | Wait for DOM stability, selector, text presence/disappearance, network idle, or fixed delay | `condition` (`stable`/`selector`/`text`/`gone`/`networkidle`/`ms`), `selector`, `text`, `quiet_ms`, `ms`, `timeout_ms` |
| `eval` | Execute JavaScript on the page (`async/await` supported; large inline `data:*;base64,` payloads omitted cleanly) | `code` |
| `upload` | Upload non-protected workspace file(s) to webpage file picker | trigger (`ref`/`text`/`selector`/`x`/`y`) + `file_path` or `file_paths` |
| `download` | Open built-in multi-threaded download sheet (auto-injects cloud-drive UA/Cookie headers) | `url`, `file_name`, `user_agent` |
| `set_mode` | Switch active tab between Desktop (`1280px`) and Mobile mode | `mode` (`desktop` / `mobile`) |
| `tabs` | List, open, switch, or close tabs | `tab_action` (`list`/`new`/`switch`/`close`), `tab_id`, `url` |
| `back` | Navigate back in current tab history | — |
| `reload` | Reload current page | — |
| `request_takeover` | Pause loop for manual human intervention | `reason` |

---

## Sandbox Workspace Layout

```text
/data/user/0/com.acid.browser/files/acid_workspace/
├── settings.json                 # Global browser settings (live hot-reload)
├── bookmarks.json                # Bookmarks store (live hot-reload)
├── history.json                  # Read-only snapshot of recent browsing history
├── uploads/                      # User-attached chat files
├── homepage/
│   └── index.html                # Custom local homepage entry
├── skills/
│   ├── homepage_dev.md           # Homepage customization skill
│   ├── userscript_dev.md         # Userscript authoring skill
│   └── cloud_drive_download.md   # Cloud-drive direct download skill
├── userscripts/
│   ├── anti_app_hijack.user.js   # Built-in anti-app-hijack & copy-unlock script
│   └── userscript_storage.json   # GM_* persistent storage
└── adblock/
    ├── builtin_rules.txt         # Built-in adblock rule copy
    ├── custom_rules.txt          # Custom adblock rules
    └── subscriptions.txt         # Cached subscription rules
```

---

## Build & Test

### Prerequisites
- Linux / macOS
- JDK 8+ (`javac`, `java`)
- Node.js (for JS bridge regression tests)
- Android SDK Build Tools (`aapt`, `dx`, `zipalign`, `apksigner`) and `android.jar` (`minSdkVersion` `24`)

### Commands
```bash
# Run full JVM + JS test suite, compile, package, and sign APK (build/Acid-browser.apk)
./build.sh

# Run JVM and JS bridge regression tests only
./test.sh
```
