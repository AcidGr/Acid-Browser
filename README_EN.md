# Acid Browser

**Acid Browser** is a lightweight Android browser built directly on top of the system `WebView` with zero AndroidX or large third-party SDK dependencies. It integrates an in-app AI Agent loop, an app-private workspace (`acid_workspace/`), userscript support, a lightweight ABP-subset ad blocker, WebDAV backup/sync, and a local MCP gateway.

[English](README_EN.md) | [中文说明](README.md)

---

## Table of Contents

- [Agent Interaction & Context Design](#agent-interaction--context-design)
- [Browser Features](#browser-features)
- [Agent Tools & Actions](#agent-tools--actions)
- [Security Boundaries & Known Limitations](#security-boundaries--known-limitations)
- [Quick Start & Model Setup](#quick-start--model-setup)
- [App-Private Workspace Layout](#app-private-workspace-layout)
- [Permissions](#permissions)
- [Build & Test](#build--test)
- [Acknowledgements](#acknowledgements)

---

## Agent Interaction & Context Design

### 1. In-Page DOM Semantic Tree & Native Input Loop
- **Semantic Handles (`[e1..eN]`)**: The injected `agent_bridge.js` walks visible, unoccluded interactive nodes to produce compact `[e1..eN]` element handles and a paginated page text excerpt. Visible modal overlays (`dialog[open]`, `[role="dialog"]`, `[role="alertdialog"]`, etc.) are scanned first so their controls sit at the front of the `[e1..eN]` list.
- **Native Touch & Verified Form Input**: `click` resolves element geometry and dispatches native Android `MotionEvent` taps on foreground tabs (or DOM clicks on background tabs) with self-healing locators and post-click effect re-checks; `fill` supports controlled inputs (React/Vue) with readback verification; `scroll` automatically falls back to the largest visible scrollable container when the document body is not vertically scrollable.
- **Closed-Loop Observation**: Every state-changing `browser` action automatically appends the updated page observation and `[e1..eN]` handles.

### 2. Visual Observation & Workspace Image Inspection
- **GPU Viewport Capture**: `screenshot` uses `PixelCopy` with coordinate spaces automatically aligned to Mobile or Desktop mode (longest edge capped at `1536px`), optional off-DOM `[e1..eN]` overlays (`som=true`), and optional workspace export (`save_path`) at that aligned resolution.
- **Direct Local Image Reading**: `read` decodes and attaches local raster images inside `acid_workspace/` (`.jpg`, `.jpeg`, `.png`, `.webp`, `.gif`, `.bmp`) visually into model context.
- **Context Retention Policy**: Conversation messages and multimodal images are kept intact across turns to preserve prompt-cache prefixes (only tool-call protocol alignment and large inline `data:*;base64,` folding in `eval` outputs are applied). Start a new session when working on long or image-heavy tasks.

### 3. Foreground Anti-Touch Lock & Human Takeover
- **Anti-Touch Lock**: While the Agent drives the foreground tab, touches on that WebView and its navigation chrome are locked while users remain free to browse other tabs.
- **Human Takeover**: For logins, CAPTCHAs, SMS codes, or payments, the Agent pauses via `request_takeover` (or the user taps **Take Over**). Users can resume directly or send typed steering instructions from the Agent drawer.

---

## Browser Features

- **Browsing & Tabs**: Address bar navigation and search (`acid://search?q=...`, customizable search engines), 2-column thumbnail tab overview with active-Agent tab protection, per-tab Desktop (`1280px` + Desktop UA) / Mobile toggle, and startup tab session restore.
- **Bookmarks & History**: Bookmark folders, multi-select batch move/delete, Netscape HTML & JSON import/export; persistent SQLite WAL browsing history (no fixed row cap) with pagination, search, time-bucket grouping, single/batch deletion, and a read-only `history.json` snapshot of the most recent 1,000 entries in the workspace.
- **Customizable Local Homepage**: Local HTML/CSS/JS homepage (`homepage/index.html`) backed by the `window.acidHome` bridge (theme sync, Top Sites, bookmarks CRUD, search engine selection, and local storage).
- **Appearance & Privacy**: 3-state theme (System / Light / OLED Black Dark), display-cutout fullscreen mode, live-preview webpage text zoom, Incognito mode, Do Not Track (DNT), image blocking, long-press context menu, and 3-level third-party app launch interception (enforced as block during Agent automation).
- **Lightweight Ad Blocker**: Built-in rule set, online subscriptions, and live-reloaded custom rules covering common ABP subset syntax (`||domain^`, `@@||whitelist^`, `domain##selector`; does not cover all advanced extended ABP directives).
- **Userscripts**: `==UserScript==` metadata (`@name`, `@match`, `@exclude`, `@run-at`, `@grant`, `@require`, `@unwrap`), code/URL import, `.user.js` link interception, full-sheet source editing, single `.user.js` & batch ZIP export with preset detection, menu commands, and the built-in `anti_app_hijack.user.js`.
- **Download Manager**: Built-in multi-threaded chunked downloader or system `DownloadManager`, basic cloud-drive UA/Cookie adaptation (subject to third-party site changes and not guaranteed indefinitely), category filters, shared-file-safe single/batch deletion, system share, APK install, and update check.
- **WebDAV & Backup Center**: WebDAV sync (`PROPFIND`/`MKCOL`/`PUT`/`GET`) and local backup import/export with merge or overwrite restore modes, Zip-Slip validation, and local secret/credential isolation.
- **Agent Chat, Skills & MCP**: Persistent multi-session chat drawer, OpenAI-compatible provider directory and custom endpoints (including unauthenticated local Ollama/vLLM), per-session model and reasoning-effort selector, up to 5 chat attachments (`uploads/`), Markdown skills (`homepage_dev.md`, `userscript_dev.md`, `cloud_drive_download.md`) with full-sheet editing, and a local JSON-RPC 2.0 MCP server (`GET /sse`, `POST /mcp`, bound to `127.0.0.1:3090` with Bearer token auth enabled by default and optional LAN toggle, plus `scripts/acid-mcp-stdio-bridge.py`).

---

## Agent Tools & Actions

The in-app Agent can access up to 5 tools from `AcidSandboxTools`. You can disable `bash` anytime under **Settings → AI & Automation → Allow bash Tool** (persisted strictly in local `SharedPreferences` and excluded from `settings.json` hot-reload so the Agent cannot re-enable `bash` via `write`/`edit`).

The local MCP server defaults to exposing only `browser`. Disabling "Expose browser Tool Only" in MCP settings exposes the remaining workspace tools subject to the global `bash` switch (`read`/`write`/`edit`/`bash` when `bash` is ON, or `read`/`write`/`edit` only when `bash` is OFF, notifying connected clients via `notifications/tools/list_changed`):

| Tool | Description |
| :--- | :--- |
| `browser` | Inspect and automate the live WebView via `action` |
| `read` | Read line-numbered UTF-8 text files (`offset`/`limit`) or visually inspect local raster images (`.jpg`, `.jpeg`, `.png`, `.webp`, `.gif`, `.bmp`) inside `acid_workspace/` |
| `write` | Create or overwrite workspace files (live-validates/installs `userscripts/*.user.js`; hot-reloads `settings.json` / `bookmarks.json`) |
| `edit` | Exact literal string replacement in existing workspace text files (`replace_all` supported) |
| `bash` | Execute Android `/system/bin/sh -c` commands under the app UID with `cwd` set to `acid_workspace/` (toybox utilities, `curl`, `grep`, `sed`, `awk`, `file`; disableable in Settings) |

### `browser` Actions

| `action` | Purpose | Key Parameters |
| :--- | :--- | :--- |
| `observe` | Extract `[e1..eN]` interactive handles (priority overlay scan first) and paginated text excerpt | `selector`, `offset`, `limit`, `text_offset`, `text_limit`, `viewport_only` |
| `screenshot` | Capture viewport image with automatic mobile/desktop coordinate alignment (`1536px` long-edge cap) | `som` (off-DOM `[e1..eN]` boxes), `save_path` |
| `navigate` | Load HTTP(S) URL, `workspace://...`, or workspace `file://` path | `url` |
| `click` | Tap element (foreground `MotionEvent` / background DOM click, self-healing locator) | `ref` / `text` (+ `exact`) / `selector` / `x`, `y`, `coord_space` |
| `fill` | Fill input or `contenteditable` element with readback verification (React/Vue safe) | `ref` / `selector`, `text`, `clear`, `submit` |
| `select` | Pick option in a `<select>` dropdown | `ref`, `text` |
| `scroll` | Scroll viewport, target container, or auto-detected largest scrollable container | `direction` (`down`/`up`/`left`/`right`/`top`/`bottom`), `amount`, `ref` |
| `wait` | Wait for DOM stability, selector, text presence/disappearance, network idle, or fixed delay | `condition` (`stable`/`selector`/`text`/`gone`/`networkidle`/`ms`), `selector`, `text`, `quiet_ms`, `ms`, `timeout_ms` |
| `eval` | Execute JavaScript on the page (`async/await` supported; large inline `data:*;base64,` payloads omitted cleanly) | `code` |
| `upload` | Upload non-protected workspace file(s) to webpage file picker | trigger (`ref`/`text`/`selector`/`x`/`y`) + `file_path` or `file_paths` |
| `download` | Open built-in multi-threaded download sheet (auto-injects basic cloud-drive UA/Cookie headers) | `url`, `file_name`, `user_agent` |
| `set_mode` | Switch active tab between Desktop (`1280px`) and Mobile mode | `mode` (`desktop` / `mobile`) |
| `tabs` | List, open, switch, or close tabs | `tab_action` (`list`/`new`/`switch`/`close`), `tab_id`, `url` |
| `back` | Navigate back in current tab history | — |
| `reload` | Reload current page | — |
| `request_takeover` | Pause loop for manual human intervention | `reason` |

---

## Security Boundaries & Known Limitations

Review the following design boundaries and risks before relying on the Agent, userscripts, or MCP gateway:

1. **`bash` Has No Kernel-Level Path, Permission, or Network Isolation (Primary Risk)**
   - On non-rooted Android devices, `bash` runs `/system/bin/sh -c` under the browser app's UID. It only sets the initial working directory (`cwd`) to `acid_workspace/` and **does not enforce filesystem, privilege, or network sandboxing**.
   - If a visited webpage triggers Prompt Injection—or if all tools are exposed over MCP—crafted commands passed to `bash` can read app-private data (such as `shared_prefs` containing encrypted/configured API keys and MCP tokens, or `app_webview/Default/Cookies*`) or make arbitrary outbound requests with `curl`.
   - **Mitigation**: If you do not need shell execution, turn off **Allow bash Tool** in **Settings → AI & Automation** (this immediately hides and blocks `bash` for both the in-app Agent and external MCP clients, and cannot be flipped back via `settings.json`). While `bash` is enabled, avoid running unattended automation on untrusted websites.

2. **Scope of Workspace Tool Enforcement**
   - `read`, `write`, `edit`, and `upload` enforce canonical `acid_workspace/` path checks and block protected config/script targets in Java application code, rather than inside an OS-level container.

3. **Userscript & Custom Homepage Trust Boundary**
   - Due to Android `WebView` architecture, userscripts execute in the webpage's main JS world (without desktop extension Isolated Worlds), and the local homepage exposes the privileged `window.acidHome` bridge. **Only install userscripts and custom homepages from sources you trust.**

4. **Incognito Mode Scope**
   - Incognito runs inside the same app process `WebView` and provides lightweight privacy (omits local history entries, disables form saving and disk cache, and clears temporary session data/cookies on exit). It does not provide multi-process isolation and is not intended as a hardened anti-fingerprinting browser.

5. **Local MCP Gateway & Network Exposure**
   - The MCP server defaults to `127.0.0.1:3090`, Bearer token auth ON, and `browser`-only tool exposure. LAN mode uses plain HTTP (no TLS) and automatically rejects non-loopback requests if auth is disabled; only enable LAN access on trusted local networks with Token Auth enabled.

6. **Context Length & Automation Scope**
   - `AcidAgentLoop` does not automatically summarize or prune historical messages or screenshots; long or image-heavy sessions increase token usage and memory footprint, so start a fresh session when appropriate.
   - Cross-app Android accessibility automation is out of scope; automation is strictly confined to web pages inside Acid Browser's `WebView` and its app-private workspace.

---

## Quick Start & Model Setup

1. Install the built APK (`build/Acid-browser.apk`).
2. Open the bottom menu (`☰`) → **Model Config** (`模型配置`):
   - Pick a built-in provider and enter your API key, or add a custom OpenAI-compatible endpoint (Base URL ending in `/v1`; unauthenticated local servers such as `http://127.0.0.1:11434/v1` can leave the key blank).
   - Fetch `/models` automatically or add model IDs manually and run connectivity tests.
3. Open the floating Agent drawer, pick a model and reasoning effort, and start a task.

---

## App-Private Workspace Layout

```text
/data/user/0/com.acid.browser/files/acid_workspace/
├── settings.json                 # Global browser settings (live hot-reload; excludes security toggles)
├── bookmarks.json                # Bookmarks store (live hot-reload)
├── history.json                  # Read-only snapshot of recent browsing history (up to 1,000 entries)
├── userscript_storage.json       # Userscript GM_* persistent storage
├── uploads/                      # User-attached chat files
├── homepage/
│   └── index.html                # Custom local homepage entry
├── skills/
│   ├── homepage_dev.md           # Homepage customization skill
│   ├── userscript_dev.md         # Userscript authoring skill
│   └── cloud_drive_download.md   # Cloud-drive direct download skill
├── userscripts/
│   └── anti_app_hijack.user.js   # Built-in anti-app-hijack & copy-unlock script
└── adblock/
    ├── custom_rules.txt          # Custom adblock rules
    └── subscriptions.txt         # Cached subscription rules
```

---

## Permissions

The app declares only 8 standard permissions and requires no Root, Accessibility Service, or System Overlay permission (camera and microphone permissions are requested strictly on demand upon user action, never at startup or silently in the background, and are always auto-denied during Agent automation):

| Permission | Purpose |
| :--- | :--- |
| `INTERNET` | Web browsing, model API requests, WebDAV sync, rule subscriptions, and update checks |
| `ACCESS_NETWORK_STATE` | Connectivity checks and LAN IP lookup |
| `READ_EXTERNAL_STORAGE` | Reading downloaded files and importing backups |
| `WRITE_EXTERNAL_STORAGE` | Saving downloads and exporting backups |
| `REQUEST_INSTALL_PACKAGES` | Installing APKs from Downloads or the update prompt |
| `CAMERA` | On-demand web camera capture (face verification / QR scanning) and camera file upload (per-origin prompt, globally toggleable in Settings) |
| `RECORD_AUDIO` | On-demand web microphone capture (voice liveness checks) and video capture upload |
| `MODIFY_AUDIO_SETTINGS` | Audio routing support for live `WebView` media capture |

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

## Acknowledgements

Linked and recognized by the [LINUX DO](https://linux.do) community. Thanks for all the support and feedback.
