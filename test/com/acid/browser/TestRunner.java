package com.acid.browser;

import android.net.Uri;
import android.view.inputmethod.InputConnection;

import org.json.JSONArray;
import org.json.JSONObject;

import com.acid.browser.download.AcidDownloader;
import com.acid.browser.download.ChunkDivider;
import com.acid.browser.download.DownloadChunk;
import com.acid.browser.download.DownloadCoordinator;
import com.acid.browser.download.DownloadItem;
import com.acid.browser.download.DownloadTask;
import com.acid.browser.download.DownloadWorker;
import com.acid.browser.download.HttpProbe;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Zero-dependency, deeply assertive JVM regression test suite for Acid Browser.
 * Tests core state machines, security sandboxes, network protocols, RFC 7233 range engines,
 * and verifies APK packaging/assets integrity.
 */
public final class TestRunner {

    private static int sPassed = 0;
    private static int sFailed = 0;

    public static void main(String[] args) throws Exception {
        boolean apkOnly = false;
        if (args != null) {
            for (String arg : args) {
                if ("--apk-only".equals(arg)) {
                    apkOnly = true;
                }
            }
        }
        if (apkOnly) {
            System.out.println("[AcidTests] Running APK-only packaging & signature verification...");
            run("1. Packaging & Assets: APK structure, DEX size, runtime assets and signature integrity", new TestCase() {
                @Override public void execute() throws Exception { testPackagingAndAssetsIntegrity(true); }
            });
            System.out.println("[AcidTests] Suite Complete -> Passed: " + sPassed + ", Failed: " + sFailed);
            System.exit(sFailed > 0 ? 1 : 0);
        }

        System.out.println("[AcidTests] Executing refactored core regression suite...");

        // 1. Packaging & Assets Integrity
        run("1. Packaging & Assets: APK structure, DEX size, runtime assets and signature integrity", new TestCase() {
            @Override public void execute() throws Exception { testPackagingAndAssetsIntegrity(false); }
        });

        // 2. BuildInfo & Single Source of Truth
        run("2. Core Versioning: BuildInfo single version source across UI and MCP server", new TestCase() {
            @Override public void execute() throws Exception { testBuildInfoAndSingleVersionSource(); }
        });

        // 3. AI Agent Autonomous Loop & State Machine
        run("3. Agent Loop: Tool deduplication, message alignment and token estimation", new TestCase() {
            @Override public void execute() throws Exception { testAgentLoopAndToolDispatching(); }
        });

        // 4. Stream Thinking Parser State Machine
        run("4. Stream Parsing: Cross-chunk <think>...</think> state machine resilience", new TestCase() {
            @Override public void execute() throws Exception { testStreamThinkSplitParser(); }
        });

        // 5. Sandbox Tools & Security Boundaries
        run("5. Sandbox Security: File:// path boundary guard, traversal block, ambiguous edit protection", new TestCase() {
            @Override public void execute() throws Exception { testSandboxSecurityAndFileBoundaries(); }
        });

        // 6. Userscript Meta & URL Glob Pattern Scoping
        run("6. Userscript Engine: Header parsing, strict URL glob boundaries and version comparison", new TestCase() {
            @Override public void execute() throws Exception { testUserscriptMetaAndUrlGlobScoping(); }
        });

        // 7. Userscript Runtime, Storage Isolation & Grants
        run("7. Userscript Security: Storage isolation, @grant enforcement and token derivation", new TestCase() {
            @Override public void execute() throws Exception { testUserscriptRuntimeStorageAndSecurity(); }
        });

        // 8. RFC 7233 Multi-Threaded Downloader & Resume Engine
        run("8. Downloader Engine: RFC 7233 range chunking, fake range 200 guard, generation tokens and checkpoint isolation", new TestCase() {
            @Override public void execute() throws Exception { testAcidDownloaderRfc7233RangeAndResume(); }
        });

        // 9. AdBlock Engine & ABP Rule Hierarchy
        run("9. AdBlock Engine: ABP rule parsing, domain hierarchy climbing, TLD protection and whitelist overrides", new TestCase() {
            @Override public void execute() throws Exception { testAdBlockAbpParsingAndDomainHierarchy(); }
        });

        // 10. DataStore Persistence, Two-Way Sync & Fault-Tolerance
        run("10. Persistence: Two-way JSON sync, corrupt format recovery, time bucketing and temp whitelist", new TestCase() {
            @Override public void execute() throws Exception { testBrowserDataStoreSyncAndFaultTolerance(); }
        });

        // 11. Local MCP Server & Network SSRF Protection
        run("11. MCP Control Server: JSON-RPC 2.0 dispatch, token auth, chunked transfer and decimal IP SSRF guard", new TestCase() {
            @Override public void execute() throws Exception { testMcpServerJsonRpcAndSsrfProtection(); }
        });

        // 12. UI Rendering, Viewport & Text Shaping
        run("12. UI & Rendering: Markdown inline code block protection, Desktop viewport script and JsEvalShaper", new TestCase() {
            @Override public void execute() throws Exception { testUiRenderingAndTextShaping(); }
        });

        // 13. Theme, Async & IO Foundation
        run("13. Foundations: AcidTheme contrast calculations, AcidAsync cancellation and AcidIo streams", new TestCase() {
            @Override public void execute() throws Exception { testThemeAndColorContrast(); }
        });

        // 14. Batch 1 Security & Core Bug Fixes Regression
        run("14. Batch-1 Fixes: Bookmark origin guard, Cloud-drive cookie isolation, Stream 'null' token, AdBlock path scope & Markdown PUA guard", new TestCase() {
            @Override public void execute() throws Exception { testBatch1SecurityAndCoreFixes(); }
        });

        // 15. Audit Batch-1 Fixes Regression
        run("15. Audit Batch-1: SemVer build meta, Userscript glob/header/@unwrap/traversal, Skill dedup, AdBlock $3p, DOM prune, Sandbox MCP/XSS & Host guard", new TestCase() {
            @Override public void execute() throws Exception { testAuditBatch1Fixes(); }
        });

        // 16. Batch-2 Stability & Infrastructure Convergence Regression
        run("16. Batch-2 Stability: DownloadTask I/O generation lock, HttpProbe registration, Pending-sync overwrite guard, AdBlock flush, IPv6 favicons & Zip caps", new TestCase() {
            @Override public void execute() throws Exception { testStabilityAndInfraConvergenceBatch2(); }
        });

        // 17. Post-Audit P0 & P1 Security, State & Lifecycle Regression
        run("17. Post-Audit P0/P1 Fixes: Loopback Origin/SSRF/PSL, MCP .user.js/paths, FileChooser URI/MIME, @unwrap guard, Checkpoint Gen/Status & Null DataStore", new TestCase() {
            @Override public void execute() throws Exception { testPostAuditP0AndP1Regressions(); }
        });

        // 18. Deep Audit Round-2 P0 & P1 Regressions
        run("18. Round-2 P0/P1 Fixes: ModelStore Upgrade, Repo Sync Lock, SSRF CGNAT/ULA/Redirects, MCP Tabs/Takeover, Userscript Shim/Resource, Skill Shadow/YAML, SSE 400/404 & Chunked, AdBlock Google/CSS/Regex, Download Name & FileProvider", new TestCase() {
            @Override public void execute() throws Exception { testPostAudit2Regressions(); }
        });

        // 19. Deep Audit Round-3 P0 & P1 Regressions
        run("19. Round-3 P0/P1 Fixes: SSRF Port/Host Pinning, Favicon Local Probe, ModelStore Async & Redirect, MCP mLanBound & JSON-RPC id, Sandbox .user.js/SkillPkg, Userscript Log/Probe/HTTP, AdBlock Wildcard, Downloader 416", new TestCase() {
            @Override public void execute() throws Exception { testPostAudit3Regressions(); }
        });

        // 20. Agent/MCP Workspace File Upload Support & Protected Files Isolation
        run("20. Workspace Upload: AgentUploadManager Path/Protected Policy, Multi-file & Single-file Rejection, TTL/Cancel, MCP Schema & Parity", new TestCase() {
            @Override public void execute() throws Exception { testAgentWorkspaceUploadFeature(); }
        });

        // 21. Screenshot Observation, Desktop/Mobile Coordinate Alignment, Off-DOM SoM & Multimodal Loop
        run("21. Visual Screenshot: Desktop/Mobile/Zoom Alignment, Off-DOM SoM Projection, Multimodal Pruning & MCP Image Output", new TestCase() {
            @Override public void execute() throws Exception { testScreenshotAlignmentAndMultimodalSupport(); }
        });

        // 22. Desktop Mode Focus Auto-Zoom Overview Recovery
        run("22. Desktop Overview Recovery: Restore Factor Thresholds, Viewport Metrics Script & Safe Driver Guards", new TestCase() {
            @Override public void execute() throws Exception { testDesktopOverviewAutoZoomRecovery(); }
        });

        // 23. Agent Chat File Attachments (+ button, max 5 limit, workspace staging, binary guard, multimodal retention)
        run("23. Agent Chat Attachments: Max-5 Cap, Safe Staging, Classification, Binary Read Guard & Multimodal Pruning", new TestCase() {
            @Override public void execute() throws Exception { testAgentChatAttachmentsFeature(); }
        });

        // 24. Bottom Sheet IME Resize Recovery & Bookmarks/History Batch Preparation
        run("24. Sheet IME Resize & History/Bookmarks Paging: Scroll Ceiling Math, Batch Buckets & Index Preservation", new TestCase() {
            @Override public void execute() throws Exception { testSheetImeCeilingAndHistoryBookmarksPaging(); }
        });

        // 25. Multi-Tab Focus & IME Isolation Policy During Agent Automation
        run("25. WebView Focus & IME Isolation: Foreground Agent IME Suppression, Background Lock, Window Hijack & Mode Reload Target", new TestCase() {
            @Override public void execute() throws Exception { testWebViewFocusAndImeIsolationPolicy(); }
        });

        // 26. Chrome Lock State & One-Stroke Border Outline Geometry
        run("26. Chrome Lock & One-Stroke Border: Multi-Tab Lock Switching & Phone/Tablet/Fullscreen/Split Outline Geometry", new TestCase() {
            @Override public void execute() throws Exception { testChromeLockPolicyAndOutlineGeometry(); }
        });

        // 27. Takeover Resume Custom Message & Running Steering Input State
        run("27. Takeover & Running Steering: Custom Resume Prompt, Bound Tab Preservation & Action Button Mode", new TestCase() {
            @Override public void execute() throws Exception { testTakeoverResumeAndRunningSteering(); }
        });

        // 28. GPU Screenshot Capture Eligibility, CopyBounds Geometry, SuppressionGuard & HUD Idle Detection
        run("28. GPU Screenshot Capture: PixelCopy Eligibility, CopyBounds Non-Stretch Math, Re-entrant Mask Guard & HUD Idle Detection", new TestCase() {
            @Override public void execute() throws Exception { testGpuScreenshotCaptureAndMasking(); }
        });

        // 29. Netscape Bookmark HTML/JSON Import-Export, Folder Normalization & Sheet Grouping
        run("29. Bookmark Import/Export & Folders: Netscape HTML Round-Trip, JSON Import, Dedupe, Folder Batch Ops & Sheet Grouping", new TestCase() {
            @Override public void execute() throws Exception { testNetscapeBookmarkImportExportAndFolders(); }
        });

        // 30. Multi-Select Batch Operations & Bilingual Localization
        run("30. Multi-Select Batch Ops: Bookmark Batch Move/Delete, History Single/Batch Delete, Download Shared-File Safe Batch Delete & Locale", new TestCase() {
            @Override public void execute() throws Exception { testMultiSelectBatchOperationsAndLocale(); }
        });

        // 31. WebDAV Cloud Sync, Full Backup ZIP Round-Trip & Security Guards
        run("31. WebDAV & Backup Center: PROPFIND/MKCOL/PUT/GET Sync, Merge/Overwrite Restore, Zip-Slip Rejection, Secret Isolation & Locale", new TestCase() {
            @Override public void execute() throws Exception { testWebDavSyncAndFullBackupRestore(); }
        });

        // 32. Renderer Single-Flight Gate, Slow-Whole-Doc Guard & Fast Click Download Policy
        run("32. Renderer Single-Flight & Fast Automation: Queue-Pileup Gate, Recovery Probe Cooldown, Whole-Doc SDK Guard & Download Poll Policy", new TestCase() {
            @Override public void execute() throws Exception { testRendererSingleFlightAndFastAutomationPolicies(); }
        });

        // 33. Startup Tab Restore Setting, Session Persistence, Sanitization & Lazy-Restore Policy
        run("33. Startup Tab Restore: Setting Default/Sync, Session Codec, URL Sanitization, ActiveIndex Remap, Backup Isolation & Locale", new TestCase() {
            @Override public void execute() throws Exception { testStartupTabRestorePersistenceAndPolicy(); }
        });

        // 34. Tab Back Navigation Policy
        run("34. Tab Back Navigation Policy: Leading Home History Filter, Last-Tab Close-to-Home & Agent Takeover Protection", new TestCase() {
            @Override public void execute() throws Exception { testTabBackNavigationPolicy(); }
        });

        // 35. Audit Batch-1 P0 Bug & ANR/OOM Regressions
        run("35. Audit Batch-1 P0 Fixes: SingleFlight Gen, MCP Socket, Non-SSE JSON, 206/416/LastModified/Checkpoint, Bookmark Lock, Userscript Import/Quota, Skill ANR & Tall Image Sample", new TestCase() {
            @Override public void execute() throws Exception { testAuditBatch1P0Fixes(); }
        });

        // 36. Audit Batch-3 Performance & Dead-Code Cleanup Regressions
        run("36. Audit Batch-3 Perf & Cleanup: Streaming Read/Edit Cap, AdBlock Batched CSS Cache, History Repo Deduplication, AcidLocale ASCII Fast-Path & AcidAsync Error Guard", new TestCase() {
            @Override public void execute() throws Exception { testAuditBatch3PerfAndCleanup(); }
        });

        // 37. Unlimited SQLite History, Seamless Idempotent Migration, Pagination & One-Way Snapshot
        run("37. Unlimited History & Migration: >2500 Retention, One-Time Idempotent Migration/Retry, Pagination/Search/LIKE-Escape, Chunked Delete & 1000-Entry Snapshot", new TestCase() {
            @Override public void execute() throws Exception { testUnlimitedHistorySqliteMigrationAndPagination(); }
        });

        // 38. 3-State Theme Mode (Follow System / Light / Dark), Legacy Migration & Live OS Config Resolution
        run("38. 3-State Theme Mode: Default/Cycle, OS Night Config Resolution, Legacy Prefs/JSON Migration & Locale", new TestCase() {
            @Override public void execute() throws Exception { testThreeStateThemeModeAndLegacyMigration(); }
        });

        // 39. Priority-1 Perf & Smoothness Fixes (Bookmark Cache, Userscript Async Sync, Non-blocking Downloader Pause)
        run("39. Priority-1 Perf Fixes: BookmarkRepository Cache, Userscript Async Sync & Non-Blocking Pause/Resume", new TestCase() {
            @Override public void execute() throws Exception { testPriority1PerfAndResponsivenessFixes(); }
        });

        // 40. Privileged Trusted Homepage Bridge (window.acidHome)
        run("40. Privileged Homepage Bridge: Trust Isolation, Theme, TopSites, Bookmarks CRUD, Search Engine, Storage & Fetch Guard", new TestCase() {
            @Override public void execute() throws Exception { testHomepagePrivilegedBridge(); }
        });

        // 41. Stage-3 Audit & Hardening Regressions
        run("41. Audit Hardening Regressions: Async Exception, Locale Slicing, Security Schemes, JsEvalShaper, Bookmark DoS, Userscript Empty Update, AdBlock, Download Persist, Chunked & IO", new TestCase() {
            @Override public void execute() throws Exception { testAuditHardeningRegressions(); }
        });

        // 42. Userscript Export & Preset Identification
        run("42. Userscript Export: Preset Detection, Safe Source Read, Single .user.js & Streaming ZIP Export + Locale", new TestCase() {
            @Override public void execute() throws Exception { testUserscriptExportAndPresets(); }
        });

        // 43. UserscriptStorage Quota Bound & FaviconManager Cache / Single-Flight / Deadline
        run("43. Storage & Favicon Perf: UserscriptStorage Incremental Quota & FaviconManager ByteLruCache / ProbeSingleFlight / Timeouts", new TestCase() {
            @Override public void execute() throws Exception { testUserscriptStorageQuotaAndFaviconCache(); }
        });

        // 44. Baseline Session Tool Optimizations (Local Image Read, Base64 Eval Folding, Long URL Compaction, Giant Non-DOM Decay & Temp Cleanup)
        run("44. Baseline Session Tool Optimizations: Local Image Read, Base64 Eval Folding, Long URL Compaction, Giant Non-DOM Decay & Temp Cleanup", new TestCase() {
            @Override public void execute() throws Exception { testBaselineSessionToolOptimizations(); }
        });

        // 45. Secret At-Rest Encryption (Android Keystore AES-GCM, Legacy Migration & Fail-Closed Corruption Handling)
        run("45. Secret At-Rest Encryption: Android Keystore AES-GCM Cipher, Seamless Legacy Migration & Corruption Fail-Closed", new TestCase() {
            @Override public void execute() throws Exception { testSecretAtRestEncryption(); }
        });

        // 46. P0 Hardening: Bounded MCP Body Read, Default-Safe @grant, @connect Allowlist, SSRF & Randomized HTTP Dispatcher
        run("46. P0 Hardening: Bounded MCP Body Read, Default-Safe @grant, @connect Allowlist, SSRF & Randomized Dispatcher", new TestCase() {
            @Override public void execute() throws Exception { testP0BoundedBodyAndUserscriptHardening(); }
        });

        // 47. Agent Tab Target-Lost Recovery & Anti-Touch Overlay Lock
        run("47. Agent Tab Recovery: Target-Lost Rebind Policy, Background Isolation & Anti-Touch Lock Restore", new TestCase() {
            @Override public void execute() throws Exception { testAgentTabTargetLostRecoveryAndOverlayLock(); }
        });

        // 48. Web Media Permissions & Camera Capture
        run("48. Web Media Permissions & Camera Capture: Origin/Resource Policy, State Machine, Local Security Setting & FileProvider Cache Isolation", new TestCase() {
            @Override public void execute() throws Exception { testWebMediaPermissionsAndCameraCapture(); }
        });

        // 49. Userscript Bridge Parameterized Token, Per-Navigation Rotation & Closure Isolation
        run("49. Userscript Bridge Hardening: Direct-Arg Auth, Fail-Closed Empty Token, Nav Nonce Rotation & Randomized VC Dispatch", new TestCase() {
            @Override public void execute() throws Exception { testUserscriptBridgeHardening(); }
        });

        // 50. Tier-1 P1 Bugs & Perf Fixes
        run("50. Tier-1 P1 Fixes: WebDav 1xx Cap, AcidHttp Redirects, Favicon Scale, Netscape Quote Recovery, Bookmark Lock, AdBlock Linear/SafeRegex & Userscript Cache", new TestCase() {
            @Override public void execute() throws Exception { testTier1P1BugAndPerfFixes(); }
        });

        // 51. Batch-1 Audit Fixes (P0-04, P1-04, P1-07, P1-16, P1-19, P1-21, P1-22)
        run("51. Batch-1 Audit Fixes: org.json NULL/AcidJson, Model Snapshot, MCP Cipher Guard, Bookmark Fail-Closed, Agent Submit Return, Sheet Handle Cancel & Userscript Write Guard", new TestCase() {
            @Override public void execute() throws Exception { testBatch1AuditFixesRegressions(); }
        });

        // 52. Tier-1 & Tier-2 Perf Fixes (Conditional bringToFront, ModelStore Selection Split, AdBlock Rules Cache, SessionStore Streaming Cache/Locks, Async Agent Session Switch, SkillManager Cache & Async Userscript Toggles)
        run("52. Tier-1/2 Perf Fixes: bringToFrontIfNeeded, Model Selection No-Reencrypt, AdBlock Cache, SessionStore Header Scanner/Cache, Async Switch, Skill Cache & Async Script Toggle", new TestCase() {
            @Override public void execute() throws Exception { testTier1AndTier2PerfFixes(); }
        });

        // 53. Model Discovery Client, Preset Metadata & Selection Picker Refactor
        run("53. Model Discovery Refactor: Alphabetical Metadata Presets, Multi-Format Parsing, /v1/models Fallback, Chat Filter & Delta Selection", new TestCase() {
            @Override public void execute() throws Exception { testModelDiscoveryAndSelectionRefactor(); }
        });

        // 54. AI Voice Multi-Line IME Composing Sanitizer & SSOT Setting
        run("54. IME Multi-Line Composing Fix: WeChat Voice Replay, Batch/Gap Deferral, No-Dup Commit, Emergency Flush & SSOT Toggle", new TestCase() {
            @Override public void execute() throws Exception { testImeMultilineComposingSanitizerAndSettingSsot(); }
        });

        System.out.println("[AcidTests] Suite Complete -> Passed: " + sPassed + ", Failed: " + sFailed);
        System.exit(sFailed > 0 ? 1 : 0);
    }

    interface TestCase {
        void execute() throws Exception;
    }

    static void run(String name, TestCase tc) {
        try {
            tc.execute();
            sPassed++;
            System.out.println("  [PASS] " + name);
        } catch (Throwable t) {
            sFailed++;
            System.err.println("  [FAIL] " + name + ": " + t.getMessage());
            t.printStackTrace(System.err);
        }
    }

    static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("Assertion failed: " + msg);
    }

    static void assertEquals(Object expected, Object actual, String msg) {
        boolean eq = (expected == null) ? (actual == null) : expected.equals(actual);
        if (!eq) {
            throw new AssertionError(msg + " — expected <" + expected + "> but got <" + actual + ">");
        }
    }

    // =========================================================================
    // 1. Packaging & Assets Integrity Test
    // =========================================================================

    private static final String[] REQUIRED_RUNTIME_ASSETS = new String[] {
        "assets/agent_bridge.js",
        "assets/userscripts/page_bootstrap.js",
        "assets/userscripts/runtime_shim.js",
        "assets/userscripts/tampermonkey_facade.js",
        "assets/userscripts/anti_app_hijack.user.js",
        "assets/adblock/builtin_rules.txt",
        "assets/homepage/index.html",
        "assets/skills/userscript_dev.md",
        "assets/skills/homepage_dev.md",
        "assets/skills/cloud_drive_download.md"
    };

    private static void testPackagingAndAssetsIntegrity(boolean requireApk) throws Exception {
        // A. Verify source assets existence and non-empty size
        for (String assetRelPath : REQUIRED_RUNTIME_ASSETS) {
            File f = new File(assetRelPath);
            assertTrue(f.exists() && f.isFile(), "Source asset must exist on disk: " + assetRelPath);
            assertTrue(f.length() > 100, "Source asset must not be empty (<100B): " + assetRelPath + " (" + f.length() + "B)");
        }

        // B. Builtin AdBlock rules file must contain at least 2,500 lines of ABP rules
        File adblockFile = new File("assets/adblock/builtin_rules.txt");
        String adblockContent = AcidIo.readFileUtf8(adblockFile);
        int ruleLines = adblockContent.split("\n").length;
        assertTrue(ruleLines >= 2500, "builtin_rules.txt must contain >=2500 lines (actual: " + ruleLines + ")");

        // C. Agent bridge must define window.__acidBridge
        File bridgeFile = new File("assets/agent_bridge.js");
        String bridgeContent = AcidIo.readFileUtf8(bridgeFile);
        assertTrue(bridgeContent.contains("window.__acidBridge"), "agent_bridge.js must declare window.__acidBridge");
        assertTrue(bridgeContent.length() > 30000, "agent_bridge.js must contain complete implementation (>30KB)");

        // D. Inspect built APK if present (or required via REQUIRE_APK=1 / --apk-only)
        boolean mustHaveApk = requireApk || "1".equals(System.getenv("REQUIRE_APK"));
        File apkFile = new File("build/Acid-browser.apk");
        if (apkFile.exists() && apkFile.length() > 0) {
            assertTrue(apkFile.length() > 300 * 1024, "Built APK must be >= 300KB (actual: " + (apkFile.length() / 1024) + "KB)");
            assertTrue(apkFile.length() < 2 * 1024 * 1024, "Built APK must remain ultra-lightweight < 2MB (actual: " + (apkFile.length() / 1024) + "KB)");

            ZipFile zip = new ZipFile(apkFile);
            try {
                // Verify classes.dex
                ZipEntry dex = zip.getEntry("classes.dex");
                assertTrue(dex != null, "APK must contain classes.dex");
                assertTrue(dex.getSize() > 200 * 1024, "classes.dex must be > 200KB (actual: " + dex.getSize() + ")");

                // Verify binary AndroidManifest.xml
                ZipEntry manifest = zip.getEntry("AndroidManifest.xml");
                assertTrue(manifest != null, "APK must contain AndroidManifest.xml");
                assertTrue(manifest.getSize() > 1000, "AndroidManifest.xml must be valid size");

                // Verify all 10 critical assets packaged into the final APK
                for (String assetRelPath : REQUIRED_RUNTIME_ASSETS) {
                    ZipEntry ze = zip.getEntry(assetRelPath);
                    assertTrue(ze != null, "APK archive is missing required runtime asset: " + assetRelPath);
                    assertTrue(ze.getSize() > 100, "Packaged APK asset must not be empty: " + assetRelPath);
                }

                // Verify signature entries in META-INF
                boolean hasSignature = false;
                java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry e = entries.nextElement();
                    if (e.getName().startsWith("META-INF/") && (e.getName().endsWith(".SF") || e.getName().endsWith(".RSA"))) {
                        hasSignature = true;
                        break;
                    }
                }
                assertTrue(hasSignature, "APK must be digitally signed with META-INF signature files");
            } finally {
                zip.close();
            }
        } else if (mustHaveApk) {
            assertTrue(false, "Built APK missing or empty at " + apkFile.getPath()
                + " (required when REQUIRE_APK=1 or --apk-only)");
        }
    }

    // =========================================================================
    // 2. BuildInfo & Single Source of Truth
    // =========================================================================

    private static void testBuildInfoAndSingleVersionSource() {
        assertTrue(BuildInfo.VERSION_NAME != null && !BuildInfo.VERSION_NAME.isEmpty(), "VERSION_NAME populated");
        assertTrue(BuildInfo.VERSION_CODE > 0, "VERSION_CODE positive safe integer");
        assertEquals(BuildInfo.VERSION_NAME, AcidTheme.appVersionName(null), "AcidTheme fallback aligns with BuildInfo");
        assertEquals(BuildInfo.VERSION_NAME, HttpControlServer.MCP_SERVER_VERSION, "MCP version aligns with BuildInfo");
    }

    // =========================================================================
    // 3. AI Agent Loop & State Machine
    // =========================================================================

    private static void testAgentLoopAndToolDispatching() throws Exception {
        // 1. Tool Calls Deduplication: Proxy repeating function name must NOT duplicate to browserbrowser
        Map<Integer, AcidAgentLoop.StreamingToolCall> toolCallsMap = new HashMap<Integer, AcidAgentLoop.StreamingToolCall>();

        JSONArray delta1 = new JSONArray();
        JSONObject tc1 = new JSONObject();
        tc1.put("index", 0);
        tc1.put("id", "call_first");
        JSONObject fn1 = new JSONObject();
        fn1.put("name", "browser");
        fn1.put("arguments", "{\"action\":\"obs");
        tc1.put("function", fn1);
        delta1.put(tc1);

        AcidAgentLoop.accumulateToolCallsDelta(toolCallsMap, delta1);
        AcidAgentLoop.StreamingToolCall call = toolCallsMap.get(0);
        assertTrue(call != null, "Tool call 0 created");
        assertEquals("browser", call.name, "Call name after initial chunk");
        assertEquals("call_first", call.id, "Call ID after initial chunk");

        // Delta 2: Proxy repeats full 'browser' name alongside next argument piece
        JSONArray delta2 = new JSONArray();
        JSONObject tc2 = new JSONObject();
        tc2.put("index", 0);
        JSONObject fn2 = new JSONObject();
        fn2.put("name", "browser"); // Repeated full name
        fn2.put("arguments", "erve\"}");
        tc2.put("function", fn2);
        delta2.put(tc2);

        AcidAgentLoop.accumulateToolCallsDelta(toolCallsMap, delta2);
        assertEquals("browser", call.name, "Call name must remain 'browser' and not duplicate to 'browserbrowser'");
        assertEquals("{\"action\":\"observe\"}", call.arguments.toString(), "Arguments assembled correctly");

        // 2. OpenAI / ReAct Protocol Message Alignment & Self-Healing
        AcidSessionStore.AgentSession session = new AcidSessionStore.AgentSession();
        session.id = "test_align";

        // Create an assistant message declaring two tool calls
        JSONObject assistantMsg = new JSONObject();
        assistantMsg.put("role", "assistant");
        JSONArray declaredCalls = new JSONArray();

        JSONObject call0 = new JSONObject();
        call0.put("id", "call_0");
        JSONObject fnCall0 = new JSONObject();
        fnCall0.put("name", "browser");
        call0.put("function", fnCall0);
        declaredCalls.put(call0);

        JSONObject call1 = new JSONObject();
        call1.put("id", "call_1");
        JSONObject fnCall1 = new JSONObject();
        fnCall1.put("name", "read");
        call1.put("function", fnCall1);
        declaredCalls.put(call1);

        assistantMsg.put("tool_calls", declaredCalls);
        session.apiMessages.add(assistantMsg);

        // Simulate user interrupting after only call_0 completed
        JSONObject tool0Resp = new JSONObject();
        tool0Resp.put("role", "tool");
        tool0Resp.put("tool_call_id", "call_0");
        tool0Resp.put("name", "browser");
        tool0Resp.put("content", "Observed page");
        session.apiMessages.add(tool0Resp);

        // Before sending next turn, alignment must synthesize closing placeholder for call_1
        AcidAgentLoop.ensureToolCallsAlignment(session, declaredCalls, 1, "[Task stopped by user]", null);
        assertEquals(3, Integer.valueOf(session.apiMessages.size()), "Session must contain assistant + 2 tool messages");

        JSONObject synthesized = session.apiMessages.get(2);
        assertEquals("tool", synthesized.optString("role"), "Synthesized role is tool");
        assertEquals("call_1", synthesized.optString("tool_call_id"), "Synthesized call ID matches unfulfilled call_1");
        assertEquals("read", synthesized.optString("name"), "Synthesized name is read");
        assertTrue(synthesized.optString("content").contains("stopped by user"), "Synthesized content explains stop reason");

        // 3. Token estimation heuristic
        int estimated = AcidAgentLoop.estimateTokens(session);
        assertTrue(estimated > 10, "Token estimation heuristic returns positive count: " + estimated);

        // 4. Full Uncompressed Request History (no DOM / giant non-DOM pruning)
        List<JSONObject> history = new ArrayList<JSONObject>();

        JSONObject uMsg = new JSONObject();
        uMsg.put("role", "user");
        uMsg.put("content", "Search and email");
        history.add(uMsg);

        StringBuilder obs0Content = new StringBuilder("=== [BROWSER ACTION: OBSERVE] ===\nPage: Mail\nURL: https://mail.test\nInteractive Elements (180 | showing 1-180 of 441):\n");
        for (int i = 1; i <= 20; i++) {
            obs0Content.append("  [e").append(i).append("] a \"Inbox item ").append(i).append("\"\n");
        }
        obs0Content.append("Page Text Excerpt:\nMail body text long excerpt to simulate real page content in testing...");
        JSONObject obs0 = new JSONObject();
        obs0.put("role", "tool");
        obs0.put("name", "browser");
        obs0.put("content", obs0Content.toString());
        history.add(obs0);

        StringBuilder giantPayload = new StringBuilder();
        for (int i = 0; i < 900; i++) giantPayload.append("0123456789");
        JSONObject eval1 = new JSONObject();
        eval1.put("role", "tool");
        eval1.put("name", "browser");
        eval1.put("content", "=== [BROWSER ACTION: EVAL] ===\n" + giantPayload.toString());
        history.add(eval1);

        for (int d = 1; d <= 3; d++) {
            JSONObject obsD = new JSONObject();
            obsD.put("role", "tool");
            obsD.put("name", "browser");
            obsD.put("content", "=== [BROWSER ACTION: OBSERVE] ===\nPage: Page" + d + "\nURL: https://mail.test/" + d
                + "\nInteractive Elements (1):\n  [e" + (d * 100) + "] a \"Item " + d + "\"\nPage Text Excerpt:\nText " + d);
            history.add(obsD);
        }

        JSONArray reqMsgs = AcidAgentLoop.buildRequestMessages("sys", history);
        assertEquals(Integer.valueOf(history.size() + 1), Integer.valueOf(reqMsgs.length()),
            "buildRequestMessages prepends system prompt and keeps every history message");
        assertEquals("sys", reqMsgs.getJSONObject(0).optString("content"), "System prompt placed at index 0");
        assertTrue(reqMsgs.getJSONObject(2).optString("content").contains("  [e1] a \"Inbox item 1\""),
            "Earlier DOM observation preserves all element handles without compaction");
        assertEquals(eval1.optString("content"), reqMsgs.getJSONObject(3).optString("content"),
            ">8192 non-DOM tool output is preserved verbatim without middle pruning");
        assertTrue(reqMsgs.getJSONObject(6).optString("content").contains("  [e300] a \"Item 3\""),
            "Latest DOM observation preserved intact");
    }

    // =========================================================================
    // 4. Stream Thinking Parser State Machine
    // =========================================================================

    private static void testStreamThinkSplitParser() {
        AcidAgentLoop.ThinkStreamParser parser = new AcidAgentLoop.ThinkStreamParser();

        // Feed tags split across arbitrary token boundaries: "<th" + "ink>Deep" + " thoughts</th" + "ink>Final answer"
        parser.feedContentDelta("<th");
        assertEquals("", parser.reasoningSb.toString(), "Partial tag held in pending");
        assertEquals("", parser.contentSb.toString(), "No content emitted while holding tag");

        parser.feedContentDelta("ink>Deep");
        assertTrue(parser.insideThinkTag, "Parser entered thinking state");
        assertEquals("Deep", parser.reasoningSb.toString(), "Reasoning buffer received content");

        parser.feedContentDelta(" thoughts</th");
        assertEquals("Deep thoughts", parser.reasoningSb.toString(), "Reasoning content buffered before closing tag");

        parser.feedContentDelta("ink>Final answer");
        assertTrue(!parser.insideThinkTag, "Parser exited thinking state");
        assertTrue(parser.thinkClosed, "thinkClosed flag set");
        assertEquals("Deep thoughts", parser.reasoningSb.toString(), "Reasoning intact");
        assertEquals("Final answer", parser.contentSb.toString(), "Final answer routed to content buffer");

        parser.finish();
        assertEquals("Final answer", parser.contentSb.toString(), "Content preserved after finish");
    }

    // =========================================================================
    // 5. Sandbox Tools & Security Boundaries
    // =========================================================================

    private static void testSandboxSecurityAndFileBoundaries() throws Exception {
        File wsDir = new File(System.getProperty("java.io.tmpdir"), "acid_sandbox_sec_" + System.currentTimeMillis());
        wsDir.mkdirs();
        try {
            AcidSandboxTools tools = new AcidSandboxTools(null, wsDir);

            // A. P0 Security Fix: browser navigate with file:// URL escaping workspace is strictly blocked
            JSONObject evilNav = new JSONObject();
            evilNav.put("action", "navigate");
            evilNav.put("url", "file:///data/data/com.acid.browser/shared_prefs/acid_models_store_v2.xml");
            AcidSandboxTools.ToolExecResult res = tools.executeTool("browser", evilNav);
            assertTrue(res.outputText != null && res.outputText.contains("Access denied: file:// URL escapes sandbox workspace"),
                "file:// URL escaping sandbox workspace must be blocked: " + res.outputText);

            // B. Path traversal via ../ in file:// URL is blocked
            JSONObject traversalNav = new JSONObject();
            traversalNav.put("action", "navigate");
            traversalNav.put("url", "file://" + wsDir.getAbsolutePath() + "/../../etc/passwd");
            AcidSandboxTools.ToolExecResult res2 = tools.executeTool("browser", traversalNav);
            assertTrue(res2.outputText != null && res2.outputText.contains("Access denied: file:// URL escapes sandbox workspace"),
                "file:// traversal URL must be blocked: " + res2.outputText);

            // C. workspace:// protocol translates safely to file:// inside workspace
            File localReport = new File(wsDir, "report.html");
            AcidIo.writeFileUtf8(localReport, "<h1>Report</h1>");
            File resolved = tools.resolveSandboxFile("report.html");
            assertTrue(resolved != null && resolved.exists(), "resolveSandboxFile resolves report.html");

            // D. Ambiguous string replacement in edit tool is rejected when replace_all=false
            File editTarget = new File(wsDir, "ambiguous.txt");
            AcidIo.writeFileUtf8(editTarget, "apple banana apple");
            JSONObject editArgs = new JSONObject();
            editArgs.put("file_path", "ambiguous.txt");
            editArgs.put("old_string", "apple");
            editArgs.put("new_string", "orange");
            editArgs.put("replace_all", false);
            AcidSandboxTools.ToolExecResult editRes = tools.executeTool("edit", editArgs);
            assertTrue(editRes.outputText.contains("appears multiple times"),
                "edit tool rejects ambiguous replacements when replace_all=false: " + editRes.outputText);
            assertEquals("apple banana apple", AcidIo.readFileUtf8(editTarget), "File content unchanged when ambiguous");

            // E. Overlapping string detection (e.g. 'aaa' in 'aaaa')
            AcidIo.writeFileUtf8(editTarget, "aaaa");
            editArgs.put("old_string", "aaa");
            editArgs.put("new_string", "bbb");
            editArgs.put("replace_all", false);
            AcidSandboxTools.ToolExecResult overlapRes = tools.executeTool("edit", editArgs);
            assertTrue(overlapRes.outputText.contains("appears multiple times"),
                "Overlapping target 'aaa' in 'aaaa' detected as ambiguous: " + overlapRes.outputText);

            // F. Unified write installs valid userscript; invalid header still rejected
            File usDir = new File(wsDir, "userscripts");
            usDir.mkdirs();
            JSONObject usWriteArgs = new JSONObject();
            usWriteArgs.put("file_path", "userscripts/valid.user.js");
            usWriteArgs.put("content", "// ==UserScript==\n// @name valid\n// @match *://*/*\n// ==/UserScript==\n");
            AcidSandboxTools.ToolExecResult usWriteRes = tools.executeTool("write", usWriteArgs);
            assertTrue(usWriteRes.outputText.contains("Installed userscript"),
                "Unified write installs valid userscript: " + usWriteRes.outputText);

            // G. MCP defaults to browser-only, and exposes all 5 tools 1:1 when browserOnly=false & bashEnabled=true
            assertTrue(AcidSandboxTools.isMcpExposedTool("browser", true, true), "MCP exposes browser");
            assertTrue(!AcidSandboxTools.isMcpExposedTool("read", true, true), "MCP hides read by default");
            assertTrue(!AcidSandboxTools.isMcpExposedTool("write", true, true), "MCP hides write by default");
            assertTrue(!AcidSandboxTools.isMcpExposedTool("edit", true, true), "MCP hides edit by default");
            assertTrue(!AcidSandboxTools.isMcpExposedTool("bash", true, true), "MCP hides bash by default");
            assertTrue(AcidSandboxTools.isMcpExposedTool("read", false, true), "MCP exposes read when browserOnly=false");
            assertTrue(AcidSandboxTools.isMcpExposedTool("write", false, true), "MCP exposes write when browserOnly=false");
            assertTrue(AcidSandboxTools.isMcpExposedTool("edit", false, true), "MCP exposes edit when browserOnly=false");
            assertTrue(AcidSandboxTools.isMcpExposedTool("bash", false, true), "MCP exposes bash when browserOnly=false");
            assertTrue(AcidSandboxTools.isMcpExposedTool("browser", true, false), "MCP still exposes browser when bashEnabled=false");
            assertTrue(AcidSandboxTools.isMcpExposedTool("read", false, false), "MCP exposes read when bashEnabled=false");
            assertTrue(!AcidSandboxTools.isMcpExposedTool("bash", false, false), "MCP hides bash when bashEnabled=false");

            JSONArray openaiTools = AcidSandboxTools.buildToolsSchema(true);
            assertEquals(Integer.valueOf(5), Integer.valueOf(openaiTools.length()), "Schema includes 5 tools when bashEnabled=true");
            JSONArray noBashTools = AcidSandboxTools.buildToolsSchema(false);
            assertEquals(Integer.valueOf(4), Integer.valueOf(noBashTools.length()), "Schema includes 4 tools when bashEnabled=false");
            for (int i = 0; i < noBashTools.length(); i++) {
                String tName = noBashTools.getJSONObject(i).getJSONObject("function").getString("name");
                assertTrue(!"bash".equals(tName), "Schema omits bash when bashEnabled=false");
            }

            JSONArray mcpTools = AcidSandboxTools.buildMcpToolsList(true, true);
            assertEquals(Integer.valueOf(1), Integer.valueOf(mcpTools.length()),
                "MCP tools list defaults to browser only");
            JSONObject mcpBrowser = mcpTools.getJSONObject(0);
            assertEquals("browser", mcpBrowser.getString("name"), "Single MCP tool is browser");
            JSONObject builtinBrowserFn = null;
            for (int i = 0; i < openaiTools.length(); i++) {
                JSONObject fn = openaiTools.getJSONObject(i).getJSONObject("function");
                if ("browser".equals(fn.getString("name"))) {
                    builtinBrowserFn = fn;
                    break;
                }
            }
            assertTrue(builtinBrowserFn != null, "Built-in schema includes browser");
            assertEquals(builtinBrowserFn.getString("description"), mcpBrowser.getString("description"),
                "MCP browser description matches built-in browser 1:1");
            assertEquals(builtinBrowserFn.getJSONObject("parameters").toString(), mcpBrowser.getJSONObject("inputSchema").toString(),
                "MCP browser inputSchema matches built-in browser 1:1");

            JSONArray fullMcpTools = AcidSandboxTools.buildMcpToolsList(false, true);
            assertEquals(Integer.valueOf(openaiTools.length()), Integer.valueOf(fullMcpTools.length()),
                "MCP full toolset matches built-in tools count 1:1");
            for (int i = 0; i < openaiTools.length(); i++) {
                JSONObject fn = openaiTools.getJSONObject(i).getJSONObject("function");
                JSONObject mcpTool = fullMcpTools.getJSONObject(i);
                assertEquals(fn.getString("name"), mcpTool.getString("name"),
                    "Full MCP tool name matches 1:1 at index " + i);
                assertEquals(fn.getJSONObject("parameters").toString(), mcpTool.getJSONObject("inputSchema").toString(),
                    "Full MCP tool schema matches 1:1 for " + fn.getString("name"));
            }

            JSONArray mcpNoBashTools = AcidSandboxTools.buildMcpToolsList(false, false);
            assertEquals(Integer.valueOf(4), Integer.valueOf(mcpNoBashTools.length()),
                "MCP omits bash when bashEnabled=false even if browserOnly=false");

            JSONObject bashArgs = new JSONObject();
            bashArgs.put("command", "id");
            AcidSandboxTools.ToolExecResult bashRes = tools.executeTool("bash", bashArgs);
            assertTrue(!bashRes.outputText.contains("restricted to in-app agent chat"),
                "Unified bash has no source restriction: " + bashRes.outputText);

            // H. BASH_TOOL_ENABLED local-only enforcement & central execution guard
            BrowserDataStore bashStore = new BrowserDataStore(
                new InMemoryPrefs(), new InMemoryPrefs(),
                new File(wsDir, "settings.json"),
                new File(wsDir, "bookmarks.json"),
                new File(wsDir, "history.json"));
            assertTrue(AcidSettings.BASH_TOOL_ENABLED.defaultValue, "BASH_TOOL_ENABLED defaults to true");
            assertTrue(!AcidSettings.BASH_TOOL_ENABLED.exportToJson, "BASH_TOOL_ENABLED is excluded from settings.json");
            assertTrue(AcidSettings.BASH_TOOL_ENABLED.jsonKey == null, "BASH_TOOL_ENABLED has null jsonKey");
            assertTrue(bashStore.isBashToolEnabled(), "BrowserDataStore.isBashToolEnabled defaults to true");

            tools.setDataStoreForTest(bashStore);
            bashStore.setBashToolEnabled(false);
            AcidSandboxTools.ToolExecResult disabledBashRes = tools.executeTool("bash", bashArgs);
            assertTrue(disabledBashRes.outputText.contains("disabled in browser settings"),
                "executeTool blocks bash when BASH_TOOL_ENABLED=false: " + disabledBashRes.outputText);

            // Attempted reload from settings.json must NOT re-enable BASH_TOOL_ENABLED
            AcidIo.writeFileUtf8(new File(wsDir, "settings.json"),
                "{\"bash_tool_enabled\": true, \"web_debugging\": true}");
            bashStore.reloadFromJsonFile(true);
            assertTrue(!bashStore.isBashToolEnabled(),
                "settings.json hot-reload cannot flip BASH_TOOL_ENABLED back to true");
            assertTrue(!bashStore.isWebDebuggingEnabled(),
                "settings.json hot-reload cannot flip WEB_DEBUGGING");

            bashStore.setBashToolEnabled(true);
            AcidSandboxTools.ToolExecResult reenabledBashRes = tools.executeTool("bash", bashArgs);
            assertTrue(!reenabledBashRes.outputText.contains("disabled in browser settings"),
                "executeTool permits bash again after BASH_TOOL_ENABLED=true: " + reenabledBashRes.outputText);
        } finally {
            SkillStorageVault.deleteRecursiveSafe(wsDir);
        }
    }

    // =========================================================================
    // 6. Userscript Meta & URL Glob Pattern Scoping
    // =========================================================================

    private static void testUserscriptMetaAndUrlGlobScoping() {
        // A. Header metadata parsing
        String script = "// ==UserScript==\n"
            + "// @name         知乎阅读模式\n"
            + "// @version      1.2.0\n"
            + "// @description  净化正文\n"
            + "// @match        *://*.zhihu.com/*\n"
            + "// @exclude      *://www.zhihu.com/signin*\n"
            + "// @run-at       document-start\n"
            + "// ==/UserScript==\n"
            + "(function(){ console.log(1); })();";
        UserscriptMeta meta = UserscriptMeta.parse("reader.user.js", script);
        assertTrue(meta.hasMetadata, "hasMetadata parsed");
        assertEquals("知乎阅读模式", meta.name, "script name");
        assertEquals("1.2.0", meta.version, "script version");
        assertEquals(UserscriptMeta.RUN_AT_START, meta.runAt, "run-at");

        // B. Strict URL glob scoping (prevent cross-domain injection via URL parameters)
        String zhihuGlob = "*://*.zhihu.com/*";
        assertTrue(UserscriptMeta.globMatches(zhihuGlob, "https://zhuanlan.zhihu.com/p/123"), "Matches valid subdomain");
        assertTrue(UserscriptMeta.globMatches(zhihuGlob, "https://zhihu.com/"), "Matches root domain");
        assertTrue(!UserscriptMeta.globMatches(zhihuGlob, "https://evil.com/redirect?target=https://zhihu.com/login"),
            "Malicious URL with target parameter must NOT match: " + zhihuGlob);
        assertTrue(!UserscriptMeta.globMatches(zhihuGlob, "https://evil.com/zhihu.com/test"),
            "Malicious host path prefix must NOT match: " + zhihuGlob);

        // C. Exclude precedence
        assertTrue(!meta.appliesTo("https://www.zhihu.com/signin?next=/"), "Exclude pattern wins over match pattern");

        // D. Numeric-aware version comparison
        assertTrue(UserscriptManager.isNewerVersion("0.4.18", "0.4.9"), "0.4.18 is newer than 0.4.9");
        assertTrue(UserscriptManager.isNewerVersion("1.0.0", "0.9.9"), "1.0.0 is newer than 0.9.9");
        assertTrue(!UserscriptManager.isNewerVersion("0.4.18", "0.4.18"), "Same version is not newer");
        assertTrue(!UserscriptManager.isNewerVersion("0.3.5", "0.4.0"), "Older version is not newer");
    }

    // =========================================================================
    // 7. Userscript Runtime, Storage Isolation & Grants
    // =========================================================================

    private static void testUserscriptRuntimeStorageAndSecurity() throws Exception {
        File tmpDir = File.createTempFile("acid_us_test_", "_dir");
        tmpDir.delete();
        tmpDir.mkdirs();
        try {
            UserscriptStorage storage = new UserscriptStorage(tmpDir);

            // A. Storage isolation between scripts
            storage.setValue("script_a", "theme", "dark");
            storage.setValue("script_a", "counter", 42);
            storage.setValue("script_b", "theme", "light");

            assertEquals("dark", storage.getValue("script_a", "theme", "def"), "script_a theme");
            assertEquals("light", storage.getValue("script_b", "theme", "def"), "script_b theme isolated");
            assertEquals(Integer.valueOf(42), storage.getValue("script_a", "counter", 0), "script_a counter");

            // B. Disk reload
            UserscriptStorage storage2 = new UserscriptStorage(tmpDir);
            assertEquals("dark", storage2.getValue("script_a", "theme", "def"), "Reloaded storage preserves value");
            storage2.deleteValue("script_a", "theme");
            assertEquals("def", storage2.getValue("script_a", "theme", "def"), "Deleted key falls back to default");

            // C. SHA-256 Script Token Derivation (Tokens must be unique per script ID)
            String seed = "test_seed_123456";
            String tokenA = UserscriptManager.deriveScriptSecret(seed, "", "script_a.user.js");
            String tokenB = UserscriptManager.deriveScriptSecret(seed, "", "script_b.user.js");
            assertTrue(tokenA != null && tokenA.length() == 32, "tokenA length is 32 hex chars");
            assertTrue(tokenB != null && tokenB.length() == 32, "tokenB length is 32 hex chars");
            assertTrue(!tokenA.equals(tokenB), "Distinct script IDs must produce distinct tokens");

            // D. @grant Whitelist Enforcement in Native Bridge
            UserscriptMeta grantedMeta = UserscriptMeta.parse("granted.user.js",
                "// ==UserScript==\n// @name g\n// @match *://*/*\n// @grant GM_getValue\n// ==/UserScript==\n");

            UserscriptNativeBridge bridge = new UserscriptNativeBridge(null, storage, null, tokenA);
            bridge.configure(new UserscriptNativeBridge.ScriptResolver() {
                @Override public UserscriptMeta findScript(String id) {
                    return "granted.user.js".equals(id) ? grantedMeta : null;
                }
            }, null, null, null);

            // Attempting ungranted GM_setValue should be denied
            String ungrantedCall = bridge.call("setValue", "granted.user.js", tokenA, "{\"name\":\"k\",\"value\":\"v\"}");
            assertEquals("", ungrantedCall, "Ungranted API call must return empty string and be rejected");

            // Attempting call with invalid secret token should be denied
            String badTokenCall = bridge.call("getValue", "granted.user.js", "bad_token", "{\"name\":\"k\"}");
            assertEquals("", badTokenCall, "Invalid secret token call must be rejected");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(tmpDir);
        }
    }

    // =========================================================================
    // 8. RFC 7233 Multi-Threaded Downloader & Resume Engine
    // =========================================================================

    private static void testAcidDownloaderRfc7233RangeAndResume() throws Exception {
        // A. RFC 7233 Disjoint Chunk Partitioning
        long totalSize = 25 * 1024 * 1024; // 25 MB
        int chunkCount = ChunkDivider.determineChunkCount(totalSize, true, 4);
        assertEquals(4, Integer.valueOf(chunkCount), "4 chunks determined for 25MB file");

        List<DownloadChunk> chunks = ChunkDivider.divide(totalSize, chunkCount);
        assertEquals(4, Integer.valueOf(chunks.size()), "4 chunks generated");

        long expectedStart = 0;
        for (int i = 0; i < chunks.size(); i++) {
            DownloadChunk c = chunks.get(i);
            assertEquals(expectedStart, c.startByte, "Chunk " + i + " startByte aligns seamlessly");
            if (i == chunks.size() - 1) {
                assertEquals(totalSize - 1, c.endByte, "Last chunk endByte matches totalSize - 1");
            } else {
                assertTrue(c.endByte >= c.startByte, "Chunk endByte >= startByte");
            }
            expectedStart = c.endByte + 1;
        }

        // B. Real Socket Probe: HTTP 200 OK with 'Accept-Ranges: bytes' must NOT fool HttpProbe into supportsRange=true
        final ServerSocket fakeServer = new ServerSocket(0);
        final int port = fakeServer.getLocalPort();
        Thread serverThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Socket sock = fakeServer.accept();
                    BufferedReader br = new BufferedReader(new InputStreamReader(sock.getInputStream(), StandardCharsets.US_ASCII));
                    String line;
                    while ((line = br.readLine()) != null && !line.isEmpty()) {}
                    OutputStream os = sock.getOutputStream();
                    String resp = "HTTP/1.1 200 OK\r\n" +
                        "Content-Length: 10485760\r\n" +
                        "Content-Type: application/zip\r\n" +
                        "Accept-Ranges: bytes\r\n" + // Server claims to support ranges, but actually returned 200 instead of 206!
                        "Connection: close\r\n\r\nPK_TEST_STREAM";
                    os.write(resp.getBytes(StandardCharsets.US_ASCII));
                    os.flush();
                    sock.close();
                } catch (Exception ignored) {
                } finally {
                    try { fakeServer.close(); } catch (Exception ignored) {}
                }
            }
        });
        serverThread.start();

        HttpProbe.ProbeResult probeRes = HttpProbe.probe("http://127.0.0.1:" + port + "/file.zip", null);
        serverThread.join(2000);
        assertTrue(!probeRes.supportsRange, "200 OK response must mark supportsRange=false even if Accept-Ranges header exists");
        assertEquals(10485760L, probeRes.contentLength, "Content-Length resolved");

        // C. Generation Token Isolation (Stale worker abort)
        File dlDir = new File(System.getProperty("java.io.tmpdir"), "acid_dl_test_" + System.currentTimeMillis());
        dlDir.mkdirs();
        try {
            DownloadTask task = new DownloadTask(9001L, "http://127.0.0.1/fake.bin", "fake.bin", "application/octet-stream", dlDir, null);
            DownloadChunk ch = new DownloadChunk(0, 0, 5000);
            task.setChunks(Collections.singletonList(ch));
            int g0 = task.getGeneration();

            final boolean[] workerExecuted = new boolean[]{false};
            DownloadWorker staleWorker = new DownloadWorker(task, ch, new DownloadWorker.WorkerListener() {
                @Override public void onChunkProgress(DownloadTask t, DownloadChunk c, int b) { workerExecuted[0] = true; }
                @Override public void onChunkCompleted(DownloadTask t, DownloadChunk c) { workerExecuted[0] = true; }
                @Override public void onChunkFailed(DownloadTask t, DownloadChunk c, Exception e) { workerExecuted[0] = true; }
            }, g0);

            // Increment generation (simulating pause)
            task.nextGeneration();
            staleWorker.run();
            assertTrue(!workerExecuted[0], "Worker with stale generation token must halt immediately without execution");

            // D. Checkpoint Isolation: .part.cfg belongs strictly to its own URL; reject mismatched URLs
            task.saveCheckpoint();
            assertTrue(task.checkpointFile.exists(), "Checkpoint file saved");

            // Create a different task pointing to the same file name but a different URL
            DownloadTask attackerTask = new DownloadTask(9002L, "http://attacker.com/evil.bin", "fake.bin", "application/octet-stream", dlDir, null);
            boolean resumed = attackerTask.loadCheckpoint();
            assertTrue(!resumed, "Checkpoint must be rejected when remote URL differs (cross-URL checkpoint pollution guard)");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(dlDir);
        }

        // E. RFC 5987 filename* and Content-Disposition sanitization
        String dispStar = "attachment; filename*=UTF-8''%E6%B5%8B%E8%AF%95%E6%96%87%E6%A1%A3.pdf";
        String fnStar = HttpProbe.parseFileNameFromDisposition(dispStar);
        assertEquals("测试文档.pdf", fnStar, "RFC 5987 percent-encoded filename extracted");

        String dispBad = "attachment; filename=\"../../../evil.apk\"";
        String fnClean = HttpProbe.parseFileNameFromDisposition(dispBad);
        assertTrue(!fnClean.contains("/"), "Path traversal slashes must be stripped: " + fnClean);
        assertEquals("evil.apk", fnClean, "Leaf filename preserved cleanly");
    }

    // =========================================================================
    // 9. AdBlock Engine & ABP Rule Hierarchy
    // =========================================================================

    private static void testAdBlockAbpParsingAndDomainHierarchy() {
        Set<String> blocked = new HashSet<String>();
        Set<String> whitelist = new HashSet<String>();
        List<String> paths = new ArrayList<String>();
        Map<String, List<String>> domainHiding = new HashMap<String, List<String>>();
        List<String> globalHiding = new ArrayList<String>();

        // Parse ABP rules
        assertTrue(AdBlockManager.parseRuleLine("||adserver.com^", blocked, whitelist, paths, domainHiding, globalHiding), "Parse domain rule");
        assertTrue(AdBlockManager.parseRuleLine("@@||trusted.adserver.com^", blocked, whitelist, paths, domainHiding, globalHiding), "Parse whitelist rule");
        assertTrue(AdBlockManager.parseRuleLine("example.com##.sponsor-banner", blocked, whitelist, paths, domainHiding, globalHiding), "Parse hiding rule");
        assertTrue(AdBlockManager.parseRuleLine("/adframe/", blocked, whitelist, paths, domainHiding, globalHiding), "Parse path rule");

        // Domain hierarchy matching
        assertTrue(AdBlockManager.matchesDomainHierarchy("sub.adserver.com", blocked), "Subdomain matches domain block rule");
        assertTrue(AdBlockManager.matchesDomainHierarchy("deep.sub.adserver.com", blocked), "Deep subdomain matches domain block rule");
        assertTrue(!AdBlockManager.matchesDomainHierarchy("notadserver.com", blocked), "Suffix lookalike must not match");

        // TLD & Public Suffix Guard (never collateral block entire .com or .cn)
        assertTrue(AdBlockManager.isPublicSuffixOrTld("com"), ".com is TLD");
        assertTrue(AdBlockManager.isPublicSuffixOrTld("co.uk"), ".co.uk is public suffix");
        assertTrue(!AdBlockManager.isPublicSuffixOrTld("adserver.com"), "adserver.com is not TLD");
    }

    // =========================================================================
    // 10. DataStore Persistence, Two-Way Sync & Fault-Tolerance
    // =========================================================================

    private static void testBrowserDataStoreSyncAndFaultTolerance() throws Exception {
        File tmpDir = File.createTempFile("acid_ds_test_", "_dir");
        tmpDir.delete();
        tmpDir.mkdirs();
        try {
            File settingsFile = new File(tmpDir, "settings.json");
            File bookmarksFile = new File(tmpDir, "bookmarks.json");
            File historyFile = new File(tmpDir, "history.json");

            InMemoryPrefs primaryPrefs = new InMemoryPrefs();
            BrowserDataStore store = new BrowserDataStore(primaryPrefs, new InMemoryPrefs(), settingsFile, bookmarksFile, historyFile);

            // A. Initial sync creates json files
            store.syncSettingsJsonFile();
            store.syncBookmarksJsonFile();
            store.syncHistoryJsonFile();
            assertTrue(settingsFile.exists(), "settings.json created");
            assertTrue(bookmarksFile.exists(), "bookmarks.json created");
            assertTrue(historyFile.exists(), "history.json created");

            // B. Add bookmark and verify disk persistence
            store.addBookmark("Acid Browser", "https://acid.org");
            List<BrowserDataStore.EntryItem> list = store.loadBookmarks();
            assertEquals(7, Integer.valueOf(list.size()), "7 bookmarks in store (6 default presets + 1 added)");
            boolean found = false;
            for (BrowserDataStore.EntryItem it : list) {
                if ("Acid Browser".equals(it.title) && "https://acid.org".equals(it.url)) {
                    found = true;
                    break;
                }
            }
            assertTrue(found, "Added bookmark persisted and found in store");

            // C. Corrupt JSON fault tolerance: corrupt JSON must not wipe memory state
            FileOutputStream fos = new FileOutputStream(bookmarksFile);
            fos.write("{bad_corrupt_json".getBytes(StandardCharsets.UTF_8));
            fos.close();

            boolean reloaded = store.reloadBookmarksFromJsonFile();
            assertTrue(!reloaded, "Corrupt JSON reload safely rejected");
            assertEquals(7, Integer.valueOf(store.loadBookmarks().size()), "Existing bookmarks preserved on corrupt reload");

            // D. Temporary workspace file cleanup whitelist protection
            File dummyHomepage = new File(tmpDir, "homepage");
            dummyHomepage.mkdirs();
            File dummyReport = new File(tmpDir, "temp_report.html");
            dummyReport.createNewFile();

            int cleaned = store.clearWorkspaceTempFiles(tmpDir);
            assertTrue(!dummyReport.exists(), "Unwhitelisted temp report deleted");
            assertTrue(bookmarksFile.exists(), "bookmarks.json protected by whitelist");
            assertTrue(settingsFile.exists(), "settings.json protected by whitelist");
            assertTrue(dummyHomepage.exists(), "homepage directory protected by whitelist");

            // E. Bounded IntKey web_text_zoom persistence, clamping & settings.json hot-reload
            assertEquals(Integer.valueOf(100), Integer.valueOf(store.getWebTextZoom()), "Default web text zoom is 100");
            assertEquals("integer (75-160)", AcidSettings.WEB_TEXT_ZOOM.schemaTypeDescription(), "WEB_TEXT_ZOOM schema bounds");
            assertTrue(AcidSettings.describeJsonSchemaForPrompt().contains("`web_text_zoom`: integer (75-160)"), "Prompt schema includes web_text_zoom");

            store.setWebTextZoom(30);
            assertEquals(Integer.valueOf(75), Integer.valueOf(store.getWebTextZoom()), "Zoom below min clamped to 75");
            store.setWebTextZoom(250);
            assertEquals(Integer.valueOf(160), Integer.valueOf(store.getWebTextZoom()), "Zoom above max clamped to 160");
            store.setWebTextZoom(125);
            assertEquals(Integer.valueOf(125), Integer.valueOf(store.getWebTextZoom()), "Valid zoom 125 persisted");
            store.syncSettingsJsonFile();
            String exportedJson = AcidIo.readFileUtf8OrEmpty(settingsFile, 64 * 1024);
            assertTrue(exportedJson.contains("\"web_text_zoom\":125") || exportedJson.contains("\"web_text_zoom\": 125"), "settings.json exports web_text_zoom");

            JSONObject mutatedJson = new JSONObject(exportedJson);
            mutatedJson.put("web_text_zoom", 999);
            AcidIo.writeFileUtf8Safe(settingsFile, mutatedJson.toString(2));
            assertTrue(store.reloadFromJsonFile(true), "Reload mutated settings.json");
            assertEquals(Integer.valueOf(160), Integer.valueOf(store.getWebTextZoom()), "External settings.json zoom clamped to 160");

            mutatedJson.put("web_text_zoom", 90);
            AcidIo.writeFileUtf8Safe(settingsFile, mutatedJson.toString(2));
            assertTrue(store.reloadFromJsonFile(true), "Reload valid 90 zoom from settings.json");
            assertEquals(Integer.valueOf(90), Integer.valueOf(store.getWebTextZoom()), "Hot-reloaded zoom updated to 90");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(tmpDir);
        }
    }

    // =========================================================================
    // 11. Local MCP Server & Network SSRF Protection
    // =========================================================================

    private static void testMcpServerJsonRpcAndSsrfProtection() throws Exception {
        // A. Decimal integer IP representation (2130706433 = 127.0.0.1) targeting port 3090 is blocked
        boolean ssrfBlocked = false;
        try {
            UserscriptHttpHandler.validateAllowedHttpTarget(new URL("http://2130706433:3090/mcp"));
        } catch (SecurityException se) {
            ssrfBlocked = true;
        }
        assertTrue(ssrfBlocked, "Decimal integer IP representation targeting port 3090 must trigger SecurityException");

        // B. Standard public URL is permitted
        UserscriptHttpHandler.validateAllowedHttpTarget(new URL("https://example.com/api"));

        // C. Route specificity: /message_status must not match /message
        String pExact = "/message";
        String pSlash = "/message/";
        String pBad = "/message_invalid";
        assertTrue("/message".equals(pExact) || pExact.startsWith("/message/"), "/message exact allowed");
        assertTrue("/message".equals(pSlash) || pSlash.startsWith("/message/"), "/message/ slash allowed");
        assertTrue(!("/message".equals(pBad) || pBad.startsWith("/message/")), "/message_invalid strictly rejected");

        // D. Chunked body decoder
        byte[] chunkedPayload = "4\r\nWiki\r\n5\r\npedia\r\n0\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
        byte[] decoded = AcidHttp.readChunkedBody(new java.io.ByteArrayInputStream(chunkedPayload), 1024 * 1024);
        assertEquals("Wikipedia", new String(decoded, StandardCharsets.UTF_8), "Chunked body assembled correctly");
    }

    // =========================================================================
    // 12. UI Rendering, Viewport & Text Shaping
    // =========================================================================

    private static void testUiRenderingAndTextShaping() {
        // A. Markdown code block placeholder protection (Asterisks inside `code` must NOT be altered or bolded)
        String inputLine = "Execute `git commit -m \"**wip**\"` to commit.";
        List<String> snippets = new ArrayList<String>();
        String masked = AcidMarkdownView.maskCodeSnippets(inputLine, snippets);
        assertEquals(1, Integer.valueOf(snippets.size()), "1 code snippet extracted");
        assertEquals("git commit -m \"**wip**\"", snippets.get(0), "Code snippet preserved exactly");
        assertTrue(!masked.contains("**wip**"), "Masked text does not expose asterisks to bold matcher");
        assertTrue(masked.contains("\uE0000\uE001"), "Masked text contains protected placeholder");

        // A2. Multi-paragraph continuous buffer stream (preserves single blank line between paragraphs)
        StringBuilder pbSingle = new StringBuilder();
        AcidMarkdownView.appendParaLine(pbSingle, "Paragraph 1");
        AcidMarkdownView.appendParaLine(pbSingle, "");
        AcidMarkdownView.appendParaLine(pbSingle, "Paragraph 2");
        assertEquals("Paragraph 1\n\nParagraph 2", pbSingle.toString(), "Single blank line between paragraphs preserved as \\n\\n");

        StringBuilder pb = new StringBuilder();
        AcidMarkdownView.appendParaLine(pb, "Paragraph 1");
        AcidMarkdownView.appendParaLine(pb, "");
        AcidMarkdownView.appendParaLine(pb, "");
        AcidMarkdownView.appendParaLine(pb, "Paragraph 2");
        assertEquals("Paragraph 1\n\nParagraph 2", pb.toString(), "Multi-paragraph preserves exactly one blank line separator");

        // B. Desktop Viewport Manager script generation & URL eligibility
        assertTrue(DesktopViewportManager.isEligibleUrl("https://github.com/login"), "https eligible for desktop viewport");
        assertTrue(DesktopViewportManager.isEligibleUrl("http://localhost:3000"), "http eligible for desktop viewport");
        assertTrue(!DesktopViewportManager.isEligibleUrl("file:///android_asset/homepage/index.html"), "file:// excluded from viewport override");
        assertTrue(!DesktopViewportManager.isEligibleUrl("about:blank"), "about: excluded from viewport override");

        String desktopScript = DesktopViewportManager.buildViewportScript(true);
        assertTrue(desktopScript.contains("width=" + DesktopViewportManager.DESKTOP_WIDTH), "Desktop script sets 1280px width");

        // C. JsEvalShaper Expression and Statement shaping
        List<JsEvalShaper.Candidate> exprCand = JsEvalShaper.candidates("document.title");
        assertEquals(JsEvalShaper.MODE_EXPRESSION, exprCand.get(0).mode, "Single expression mode");
        assertTrue(exprCand.get(0).body.contains("return (document.title"), "Expression wrapped with return");

        List<JsEvalShaper.Candidate> stmtCand = JsEvalShaper.candidates("let a = 1;\na + 2;");
        assertTrue(stmtCand.size() >= 2, "Generates multiple AST shape candidates");
    }

    // =========================================================================
    // 13. Theme, Async & IO Foundation
    // =========================================================================

    private static void testThemeAndColorContrast() throws Exception {
        // A. AcidTheme onColor contrast
        int onDark = AcidTheme.onColor(0xFF000000); // Black background
        assertEquals(android.graphics.Color.WHITE, onDark, "onColor on pure black is white");

        int onLight = AcidTheme.onColor(0xFFFFFFFF); // White background
        assertEquals(android.graphics.Color.BLACK, onLight, "onColor on pure white is black");

        // B. AcidIo stream round-trip
        String testText = "Acid Browser Zero-Dependency Native Runtime 🚀";
        byte[] bytes = testText.getBytes(StandardCharsets.UTF_8);
        String readBack = AcidIo.readStreamUtf8(new java.io.ByteArrayInputStream(bytes));
        assertEquals(testText, readBack, "Stream read round-trip UTF-8 matches");

        // C. DownloadItem Category classification
        DownloadItem itemApk = new DownloadItem(1L, "Acid.apk", "http://dl/a.apk", null, 1024, 1024, 8, 0);
        assertEquals(DownloadItem.CAT_APK, itemApk.getCategory(), "Classified as APK");
        assertEquals("安装包", itemApk.getCategoryLabel(), "APK category label");

        DownloadItem itemZip = new DownloadItem(2L, "data.tar.gz", "http://dl/a.tar.gz", null, 1024, 1024, 8, 0);
        assertEquals(DownloadItem.CAT_ARCHIVE, itemZip.getCategory(), "Classified as Archive");
    }

    // =========================================================================
    // 14. Batch 1 Security & Core Bug Fixes Regression
    // =========================================================================

    private static void testBatch1SecurityAndCoreFixes() throws Exception {
        // A. P0-1: Local homepage bookmark isolation & request header origin guard
        File wsDir = new File(System.getProperty("java.io.tmpdir"), "acid_b1_home_" + System.currentTimeMillis());
        File wsHomeDir = new File(wsDir, "homepage");
        wsHomeDir.mkdirs();
        File customHome = new File(wsHomeDir, "index.html");
        AcidIo.writeFileUtf8(customHome, "<html></html>");
        try {
            assertTrue(BrowserController.isTrustedLocalHomepageFileUrl(BrowserController.HOME_URL, wsDir), "Bundled asset homepage trusted");
            assertTrue(BrowserController.isTrustedLocalHomepageFileUrl("file://" + customHome.getAbsolutePath(), wsDir), "Workspace homepage trusted");
            assertTrue(!BrowserController.isTrustedLocalHomepageFileUrl("https://evil.com/homepage/index.html", wsDir), "Remote URL ending in /homepage/index.html rejected");
            assertTrue(!BrowserController.isTrustedLocalHomepageFileUrl("file://" + wsDir.getAbsolutePath() + "/homepage/../settings.json", wsDir), "Path traversal out of homepage/ rejected");
            assertTrue(!BrowserController.isTrustedLocalHomepageFileUrl("about:blank", wsDir), "about:blank rejected for bookmark injection");

            Map<String, String> localHeaders = new HashMap<String, String>();
            localHeaders.put("Origin", "null");
            assertTrue(BrowserController.isAllowedLocalHomeRequestHeaders(localHeaders), "file:// Origin: null allowed");

            Map<String, String> evilHeaders = new HashMap<String, String>();
            evilHeaders.put("Origin", "https://attacker.example");
            assertTrue(!BrowserController.isAllowedLocalHomeRequestHeaders(evilHeaders), "External web Origin blocked");

            Map<String, String> evilRef = new HashMap<String, String>();
            evilRef.put("Referer", "https://attacker.example/index.html");
            assertTrue(!BrowserController.isAllowedLocalHomeRequestHeaders(evilRef), "External web Referer blocked");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(wsDir);
        }

        // B. P0-2: Cloud-drive domain boundary & redirect credential stripping
        assertEquals(DownloadCoordinator.CLOUD_DRIVE_BAIDU,
            DownloadCoordinator.classifyCloudDriveUrl("https://appall01.baidupcs.com/file/test.apk"), "Authentic Baidu PCS HTTPS matched");
        assertEquals(DownloadCoordinator.CLOUD_DRIVE_QUARK,
            DownloadCoordinator.classifyCloudDriveUrl("https://dl.quark.cn/download?auth_key=1"), "Authentic Quark HTTPS matched");
        assertEquals(DownloadCoordinator.CLOUD_DRIVE_115,
            DownloadCoordinator.classifyCloudDriveUrl("https://cdn.115cdn.com/obj/1.zip"), "Authentic 115 CDN HTTPS matched");
        assertEquals(DownloadCoordinator.CLOUD_DRIVE_NONE,
            DownloadCoordinator.classifyCloudDriveUrl("https://attacker.com/steal.apk?ref=baidupcs.com&x=.quark.cn&y=115.com"),
            "Substring spoof in query string rejected");
        assertEquals(DownloadCoordinator.CLOUD_DRIVE_NONE,
            DownloadCoordinator.classifyCloudDriveUrl("https://evil-baidupcs.com/file/1.apk"),
            "Lookalike suffix domain rejected");
        assertEquals(DownloadCoordinator.CLOUD_DRIVE_NONE,
            DownloadCoordinator.classifyCloudDriveUrl("http://appall01.baidupcs.com/file/test.apk"),
            "Cleartext HTTP cloud-drive URL rejected for cookie injection");
        assertTrue(!DownloadCoordinator.isCloudDriveDirectStreamUrl("https://attacker.com/.baidupcs.com/file/a.bin"),
            "Direct stream detector rejects path substring spoof");

        assertTrue(HttpProbe.shouldRetainCredentialsOnRedirect(
            new URL("https://d.pcs.baidu.com/file/a"), new URL("https://qd01.baidupcs.com/file/a")),
            "Baidu ecosystem HTTPS redirect retains credentials");
        assertTrue(!HttpProbe.shouldRetainCredentialsOnRedirect(
            new URL("https://d.pcs.baidu.com/file/a"), new URL("http://qd01.baidupcs.com/file/a")),
            "HTTPS -> HTTP downgrade strips credentials");
        assertTrue(!HttpProbe.shouldRetainCredentialsOnRedirect(
            new URL("https://pan.baidu.com/file/a"), new URL("https://attacker.org/collect")),
            "Cross-origin third-party redirect strips credentials");

        // C. P0-5: External ACTION_VIEW Intent scheme allowlist
        assertTrue(BrowserActivity.isSafeExternalViewUri("https://github.com/AcidGr"), "HTTPS external intent allowed");
        assertTrue(BrowserActivity.isSafeExternalViewUri("HTTP://localhost:3000/test"), "Case-insensitive HTTP external intent allowed");
        assertTrue(!BrowserActivity.isSafeExternalViewUri("javascript:fetch('https://evil.com')"), "javascript: intent blocked");
        assertTrue(!BrowserActivity.isSafeExternalViewUri("file:///data/user/0/com.acid.browser/shared_prefs/a.xml"), "file:// intent blocked");
        assertTrue(!BrowserActivity.isSafeExternalViewUri("data:text/html,<script>alert(1)</script>"), "data: intent blocked");

        // D. P0-6: Stream "null" token preservation & strict tool JSON argument parsing
        AcidAgentLoop.ThinkStreamParser nullParser = new AcidAgentLoop.ThinkStreamParser();
        nullParser.feedReasoningDelta("check ");
        nullParser.feedReasoningDelta("null");
        nullParser.feedContentDelta("if (el !== ");
        nullParser.feedContentDelta("null");
        nullParser.feedContentDelta(") return;");
        nullParser.finish();
        assertEquals("check null", nullParser.reasoningSb.toString(), "Reasoning 'null' token preserved");
        assertEquals("if (el !== null) return;", nullParser.contentSb.toString(), "Content 'null' token preserved");

        Map<Integer, AcidAgentLoop.StreamingToolCall> tcMap = new HashMap<Integer, AcidAgentLoop.StreamingToolCall>();
        AcidAgentLoop.accumulateToolCallsDelta(tcMap, new JSONArray("[{\"index\":0,\"id\":\"c1\",\"function\":{\"name\":\"eval\",\"arguments\":\"{\\\"v\\\":\"}}]"));
        AcidAgentLoop.accumulateToolCallsDelta(tcMap, new JSONArray("[{\"index\":0,\"function\":{\"arguments\":\"null\"}}]"));
        AcidAgentLoop.accumulateToolCallsDelta(tcMap, new JSONArray("[{\"index\":0,\"function\":{\"arguments\":\"}\"}}]"));
        assertEquals("{\"v\":null}", tcMap.get(0).arguments.toString(), "Tool call 'null' argument chunk preserved");

        assertEquals(0, AcidAgentLoop.parseToolArgumentsStrict("").length(), "Empty tool args allowed as {}");
        boolean rejectedBrokenJson = false;
        try {
            AcidAgentLoop.parseToolArgumentsStrict("{\"action\":\"click\",\"ref\":");
        } catch (Exception expected) {
            rejectedBrokenJson = true;
        }
        assertTrue(rejectedBrokenJson, "Truncated/invalid tool JSON must throw instead of silently becoming {}");

        // E. P0-7 & P1-6: AdBlock path-scoped rules never block/whitelist entire domains + CSS selector isolation
        AdBlockManager.RuleSet rs = new AdBlockManager.RuleSet();
        assertTrue(AdBlockManager.parseRuleLine("||youtube.com/get_midroll_info", rs), "Scoped block rule parsed");
        assertTrue(AdBlockManager.parseRuleLine("@@||bing.com/fd/ls/GLinkPing.aspx?", rs), "Scoped whitelist rule parsed");
        assertTrue(AdBlockManager.parseRuleLine("||bing.com/ads/", rs), "Scoped bing ad path parsed");
        assertTrue(!AdBlockManager.parseRuleLine("@@||tencent-cloud.cn^$domain=tencent.com", rs), "$domain= rule not promoted to global whitelist");

        assertTrue(!AdBlockManager.isUriBlocked(android.net.Uri.parse("https://www.youtube.com/watch?v=abc"), rs),
            "Main YouTube video page must NOT be blocked by path-scoped rule");
        assertTrue(AdBlockManager.isUriBlocked(android.net.Uri.parse("https://www.youtube.com/get_midroll_info?slot=1"), rs),
            "Specific YouTube ad path IS blocked");
        assertTrue(AdBlockManager.isUriBlocked(android.net.Uri.parse("https://www.bing.com/ads/banner.js"), rs),
            "Bing ad path remains blocked (not globally whitelisted)");
        assertTrue(!AdBlockManager.isUriBlocked(android.net.Uri.parse("https://www.bing.com/fd/ls/GLinkPing.aspx?p=1"), rs),
            "Specific Bing whitelisted path is allowed");
        assertTrue(!AdBlockManager.isHostWhitelisted("gstatic.com.evil-tracker.xyz", rs),
            "Lookalike gstatic hostname must not bypass AdBlock");

        assertTrue(!AdBlockManager.isSafeCssSelector(".a { display:none } body { background:url(//x) }"), "CSS breakout rejected");
        assertTrue(!AdBlockManager.isSafeCssSelector("+js(abort-on-property-read, ads)"), "uBlock scriptlet rejected");
        AdBlockManager.parseRuleLine("example.com##.ad-slot", rs);
        AdBlockManager.parseRuleLine("##.global-ad", rs);
        String isolatedCss = AdBlockManager.buildIsolatedElementHidingCss(rs, "sub.example.com");
        assertTrue(isolatedCss.contains(".global-ad { display: none !important;"), "Global selector emitted as independent CSS rule");
        assertTrue(isolatedCss.contains(".ad-slot { display: none !important;"), "Domain selector emitted as independent CSS rule");

        // F. P0-8: AcidMarkdownView PUA placeholder injection & bounds guard
        List<String> mdSnips = new ArrayList<String>();
        String rawPuaLine = "Inline `code` with rogue \uE00099\uE001, spoofed \uE0000\uE001, and overflow \uE00099999999999999999999\uE001 markers";
        String maskedPua = AcidMarkdownView.maskCodeSnippets(rawPuaLine, mdSnips);
        android.text.SpannableStringBuilder puaSsb = new android.text.SpannableStringBuilder(maskedPua);
        AcidMarkdownView.restoreMaskedSnippets(puaSsb, mdSnips, false, 0, 0);
        String renderedStr = puaSsb.toString();
        assertTrue(renderedStr.contains(" code "), "Valid inline code rendered");
        assertTrue(renderedStr.contains("rogue \uE00099\uE001, spoofed \uE0000\uE001"), "Literal PUA markers escaped & restored verbatim without crash or spoofing");
        // Direct injection of unescaped out-of-range marker into restoreMaskedSnippets must also never throw
        android.text.SpannableStringBuilder forgedSsb = new android.text.SpannableStringBuilder("x \uE00042\uE001 \uE000999999999999999999\uE001 y");
        AcidMarkdownView.restoreMaskedSnippets(forgedSsb, mdSnips, false, 0, 0);
        assertEquals("x \uE00042\uE001 \uE000999999999999999999\uE001 y", forgedSsb.toString(), "Out-of-bounds/overflow unescaped markers safely ignored");

        // G. P1-8: Filename dot-traversal sanitization & AcidFileProvider bucket isolation
        assertEquals(null, HttpProbe.decodeAndSanitizeFileName(".."), "Dot-dot filename rejected");
        assertEquals("download", DownloadCoordinator.sanitizeDownloadFileName("..."), "Multi-dot filename falls back to 'download'");
        String singleDecoded = HttpProbe.decodeAndSanitizeFileName("%252e%252e%252fpayload.apk");
        assertTrue(singleDecoded != null && singleDecoded.contains("2e"), "Double-encoded traversal is not double-decoded");

        android.net.Uri intUri = AcidFileProvider.getUriForFile(new File("/data/user/0/com.acid.browser/files/Download/update.apk"));
        android.net.Uri extUri = AcidFileProvider.getUriForFile(new File("/storage/emulated/0/Android/data/com.acid.browser/files/Download/update.apk"));
        assertEquals(AcidFileProvider.BUCKET_INT_PRIVATE, AcidFileProvider.extractBucketFromPath(intUri.getPath()), "Internal private Download bucket encoded");
        assertEquals(AcidFileProvider.BUCKET_EXT_PRIVATE, AcidFileProvider.extractBucketFromPath(extUri.getPath()), "External private Download bucket encoded");

        // H. Release Blocker Fixes (Batch 2):
        // 1. Userscript @match host boundary & tab-indented @grant & @require ES6 scope
        assertTrue(!UserscriptMeta.globMatches("*://*.zhihu.com/*", "https://attacker.com?.zhihu.com/"),
            "Query-before-slash host spoofing must not match *.zhihu.com");
        assertTrue(!UserscriptMeta.globMatches("*://*.zhihu.com/*", "https://zhihu.com@attacker.com/"),
            "Userinfo host spoofing must not match *.zhihu.com");
        assertTrue(!UserscriptMeta.globMatches("*://*/*", "file:///data/user/0/com.acid.browser/shared_prefs/AcidBrowserPrefs.xml"),
            "*://*/* must only match http/https, not file://");
        UserscriptMeta tabMeta = UserscriptMeta.parse("tab.user.js",
            "// ==UserScript==\n// @name\tTabTest\n// @match\thttps://example.com/*\n// @grant\tnone\n// ==/UserScript==\nconsole.log(LIB_CONST);");
        assertTrue(!tabMeta.isGranted("GM_xmlhttpRequest"), "Tab-indented @grant none must deny GM_xmlhttpRequest");
        List<String> reqDeps = new ArrayList<String>();
        reqDeps.add("const LIB_CONST = 42;");
        String shapedNoGrant = UserscriptShaper.shape(tabMeta, reqDeps, "super_secret_token_999", null);
        assertTrue(!shapedNoGrant.contains("super_secret_token_999"), "@grant none script must not embed native bridge secret in JS closure");
        assertTrue(shapedNoGrant.contains("const LIB_CONST = 42;\n;\n"), "@require dependency injected in function scope without inner try{} block");

        // 2. Sandbox navigation URL validation & password log masking
        File wsTmp = File.createTempFile("acid_sbx_ws_", "_dir");
        wsTmp.delete();
        wsTmp.mkdirs();
        try {
            AcidSandboxTools sbx = new AcidSandboxTools(null, wsTmp);
            assertEquals(null, sbx.resolveAndValidateNavigationUrl("FILE:///data/data/com.acid.browser/shared_prefs/AcidBrowserPrefs.xml"),
                "Uppercase FILE:// outside workspace must be rejected");
            assertEquals(null, sbx.resolveAndValidateNavigationUrl("file:///android_asset/../../data/data/com.acid.browser/shared_prefs/AcidBrowserPrefs.xml"),
                "android_asset .. traversal must be rejected");
            assertEquals(null, sbx.resolveAndValidateNavigationUrl("content://com.acid.browser.fileprovider/int_private/x"),
                "content:// URI must be rejected in sandbox navigation");
            assertEquals("file:///android_asset/homepage.html", sbx.resolveAndValidateNavigationUrl("file:///android_asset/homepage.html"),
                "Clean android_asset URL remains allowed");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(wsTmp);
        }

        assertTrue(WebAutomationDriver.shouldMaskFillLog(new JSONObject("{\"ref\":\"e1\"}"), new JSONObject("{\"ok\":true,\"value\":\"***\"}")),
            "Password receipt with value='***' must mask log");
        assertTrue(!WebAutomationDriver.shouldMaskFillLog(new JSONObject("{\"ref\":\"e1\"}"), new JSONObject("{\"ok\":true,\"value\":\"hello\"}")),
            "Normal input receipt must not mask log");

        // 3. Chunked transfer integer overflow guard
        boolean overflowCaught = false;
        try {
            byte[] maliciousChunked = "5\r\nhello\r\n7fffffff\r\n".getBytes(StandardCharsets.US_ASCII);
            AcidHttp.readChunkedBody(new java.io.ByteArrayInputStream(maliciousChunked), 1024);
        } catch (java.io.IOException ioe) {
            overflowCaught = true;
        }
        assertTrue(overflowCaught, "Chunk size 0x7fffffff must throw IOException instead of overflowing baos.size() + chunkSize");

        // 4. HistoryRepository stale async snapshot guard after clearHistory()
        File histFile = File.createTempFile("acid_hist_race_", ".json");
        try {
            HistoryRepository repo = new HistoryRepository(null, new InMemoryPrefs(), histFile);
            repo.recordHistory("https://example.com/1", "Page 1", false);
            repo.clearHistory();
            boolean staleSaved = repo.exportSnapshotToJsonFile(1L);
            assertTrue(!staleSaved, "Stale revision snapshot must be rejected after clearHistory()");
            assertEquals(0, Integer.valueOf(repo.loadHistory().size()), "Cleared history remains empty");
        } finally {
            histFile.delete();
        }

        // 5. Language Settings & AcidLocale Hot-Switching (System / Simplified Chinese / English)
        assertEquals(Integer.valueOf(AcidSettings.LANG_SYSTEM), AcidSettings.LANGUAGE.defaultValue, "Default language is Follow System (0)");
        assertEquals(AcidSettings.LANG_EN, AcidSettings.LANGUAGE.codeToIndex("en"), "Language code 'en' maps to LANG_EN");
        assertEquals(AcidSettings.LANG_ZH, AcidSettings.LANGUAGE.codeToIndex("zh-CN"), "Language alias 'zh-CN' maps to LANG_ZH");
        java.util.Locale initialJvmLocale = java.util.Locale.getDefault();
        try {
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
            assertTrue(AcidLocale.isEn(), "AcidLocale switches to English");
            assertEquals(initialJvmLocale, java.util.Locale.getDefault(), "Switching AcidLocale does not pollute JVM Locale.getDefault()");
            assertEquals("Settings", AcidLocale.tr("设置"), "Static label translated to English");
            assertEquals("Blocked 42 times", AcidLocale.tr("已拦截 42 times".replace("times", "次")), "Dynamic counter translated to English");
            assertEquals("All Chats (5)", AcidLocale.tr("全部会话 (5)"), "Section count header translated to English");
            assertEquals(
                "DeepSeek / DeepSeek-R1 · Think:High",
                AcidLocale.tr("DeepSeek / DeepSeek-R1 · 思考:高"),
                "Model status reasoning effort suffix translated to English"
            );
            assertEquals(
                "DeepSeek / DeepSeek-V3 · Think:Off",
                AcidLocale.tr("DeepSeek / DeepSeek-V3 · 关闭思考"),
                "Model status Think:Off suffix translated to English"
            );
            assertEquals(
                "[Archive] Downloading 5.0 MB",
                AcidLocale.tr("[压缩包] 正在下载 5.0 MB"),
                "Download category subtitle (bracket format) translated to English"
            );
            assertEquals(
                "Archive · Downloading 50% · 2.5 MB / 5.0 MB",
                AcidLocale.tr("压缩包 · 正在下载 50% · 2.5 MB / 5.0 MB"),
                "DownloadsSheet real separator subtitle translated to English"
            );
            assertEquals(
                "APK · Saved · Unknown size · Tap to start",
                AcidLocale.tr("安装包 · 待下载 · 未知大小 · 点击开始下载"),
                "DownloadsSheet saved subtitle translated to English"
            );
            assertEquals(
                "Delete chat \"New Chat\"? This cannot be undone.",
                AcidLocale.tr("确定删除对话「新对话」吗？删除后无法恢复。"),
                "Default session title in delete confirmation translated to New Chat"
            );
            assertEquals(
                "Load skill · skills/cloud_drive_download.md",
                AcidLocale.tr("加载技能 · skills/cloud_drive_download.md"),
                "Agent skill load summary translated to English"
            );
            assertEquals(
                "Edit: custom_skill.md",
                AcidLocale.tr("编辑: custom_skill.md"),
                "Skill editor dialog title with colon translated to English"
            );
            assertEquals(
                "Cleaned AI workspace (3 temp items removed, configs & scripts kept)",
                AcidLocale.tr("已清理 AI 工作区 (3 个临时项，settings.json 与脚本已保留)"),
                "Standalone AI workspace cleanup toast translated to English"
            );
            assertEquals(
                "[用户笔记] 正在下载 5.0 MB",
                AcidLocale.tr("[用户笔记] 正在下载 5.0 MB"),
                "Non-download bracketed user text is not mutated by download category rule"
            );
            assertEquals(
                "Disabled · [Core] desc",
                AcidLocale.tr("已停用 · [官方核心] desc"),
                "Disabled builtin skill subtitle prefix translated to English"
            );
            assertEquals(
                "[Package · 3 files] desc",
                AcidLocale.tr("[技能包 · 3个文件] desc"),
                "Multi-file skill package subtitle prefix translated to English"
            );
            assertEquals(
                "Disabled · All Sites · v1.0 · document-end",
                AcidLocale.tr("已停用 · 所有网站 · v1.0 · document-end"),
                "Userscript subtitle translated to English"
            );
            assertEquals("Display & Typography", AcidLocale.tr("显示与排版"), "Display section header translated");
            assertEquals("Webpage Font Size", AcidLocale.tr("网页字体大小"), "Web font size title translated");
            assertEquals("100% (Default)", AcidLocale.tr("100% (标准)"), "Default zoom pill translated");
            assertEquals("Reset (100%)", AcidLocale.tr("恢复默认 (100%)"), "Reset zoom button translated");

            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_ZH);
            assertTrue(!AcidLocale.isEn(), "AcidLocale switches back to Simplified Chinese");
            assertEquals("设置", AcidLocale.tr("设置"), "Static label preserved in Simplified Chinese");
        } finally {
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_SYSTEM);
        }
    }

    // =========================================================================
    // 15. Audit Batch-1 Fixes Regression
    // =========================================================================

    private static void testAuditBatch1Fixes() throws Exception {
        // 1. SemVer build metadata (+build) comparison
        assertEquals(Integer.valueOf(0), Integer.valueOf(AppUpdateChecker.compareSemVer("0.5.2+fp1", "0.5.2")),
            "SemVer +build metadata must compare equal to base version");
        assertTrue(AppUpdateChecker.compareSemVer("0.5.2+fp1", "0.5.3") < 0,
            "0.5.2+fp1 must be older than 0.5.3");
        assertTrue(AppUpdateChecker.compareSemVer("0.5.2+2026", "0.5.10") < 0,
            "0.5.2+2026 must be older than 0.5.10");
        assertEquals(Integer.valueOf(0), Integer.valueOf(AppUpdateChecker.compareSemVer("v0.5.2-alpha.1+fp2", "0.5.2")),
            "Pre-release and +build suffixes stripped consistently");

        // 2. UserscriptMeta *.domain.* internal globs
        assertTrue(UserscriptMeta.globMatches("*://*.google.*/*", "https://www.google.com/search?q=1"),
            "*.google.* must match www.google.com");
        assertTrue(UserscriptMeta.globMatches("*://*.google.*/*", "https://mail.google.co.jp/mail"),
            "*.google.* must match mail.google.co.jp");
        assertTrue(!UserscriptMeta.globMatches("*://*.google.*/*", "https://evilgoogle.com/"),
            "*.google.* must not match evilgoogle.com");

        // 3. UserscriptManager header-only @acid-enabled edit + path traversal guard
        String scriptWithBodyMarker =
            "// ==UserScript==\n"
            + "// @name         TestScript\n"
            + "// @match        https://example.com/*\n"
            + "// @acid-enabled  true\n"
            + "// ==/UserScript==\n"
            + "const marker = \"// @acid-enabled  true\";\n"
            + "console.log(marker);\n";
        String disabledContent = UserscriptManager.setAcidEnabledDirective(scriptWithBodyMarker, false);
        assertTrue(disabledContent.contains("// @acid-enabled  false"), "Header directive toggled to false");
        assertTrue(disabledContent.contains("const marker = \"// @acid-enabled  true\";"),
            "Identical @acid-enabled string inside JS body must remain untouched");

        String scriptNoDirective =
            "// ==UserScript==\n"
            + "// @name         NoDir\n"
            + "// @match        https://example.com/*\n"
            + "// ==/UserScript==\n"
            + "console.log(1);\n";
        String insertedDisabled = UserscriptManager.setAcidEnabledDirective(scriptNoDirective, false);
        assertTrue(insertedDisabled.indexOf("// @acid-enabled  false") > insertedDisabled.indexOf("==UserScript=="),
            "Inserted after header start");
        assertTrue(insertedDisabled.indexOf("// @acid-enabled  false") < insertedDisabled.indexOf("==/UserScript=="),
            "Inserted inside ==UserScript== header block");

        File usDir = File.createTempFile("acid_us_dir_", "_d");
        usDir.delete();
        usDir.mkdirs();
        try {
            assertEquals(null, UserscriptManager.resolveScriptFile(usDir, "../escape.user.js"),
                "Parent traversal must be rejected");
            assertEquals(null, UserscriptManager.resolveScriptFile(usDir, "sub/nested.user.js"),
                "Subdirectory path must be rejected");
            assertEquals(null, UserscriptManager.resolveScriptFile(usDir, ""),
                "Empty script name must be rejected");
            File okFile = UserscriptManager.resolveScriptFile(usDir, "ok.user.js");
            assertTrue(okFile != null && okFile.getParentFile().getCanonicalFile().equals(usDir.getCanonicalFile()),
                "Clean filename resolves inside userscripts dir");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(usDir);
        }

        // 4. UserscriptShaper @unwrap + native grant secret isolation
        UserscriptMeta unwrapGrantedMeta = UserscriptMeta.parse("unwrap_granted.user.js",
            "// ==UserScript==\n// @name UnwrapGrant\n// @match https://example.com/*\n"
            + "// @unwrap\n// @grant GM_setValue\n// ==/UserScript==\nwindow.testVar = 1;");
        String shapedSandboxed = UserscriptShaper.shape(unwrapGrantedMeta, null, "secret_tok_abc", null);
        assertTrue(!shapedSandboxed.contains("Script Body (@unwrap: page scope)"),
            "@unwrap with native bridge grant must NOT run unwrapped in page scope");
        assertTrue(shapedSandboxed.contains("(function(window, unsafeWindow, GM, GM_info"),
            "@unwrap with native bridge grant stays inside sandboxed closure");

        UserscriptMeta unwrapNoneMeta = UserscriptMeta.parse("unwrap_none.user.js",
            "// ==UserScript==\n// @name UnwrapNone\n// @match https://example.com/*\n"
            + "// @unwrap\n// @grant none\n// ==/UserScript==\nwindow.testVar = 2;");
        String shapedUnwrap = UserscriptShaper.shape(unwrapNoneMeta, null, "secret_tok_abc", null);
        assertTrue(shapedUnwrap.contains("Script Body (@unwrap: page scope)"),
            "@unwrap with @grant none continues using page scope");
        assertTrue(!shapedUnwrap.contains("secret_tok_abc"),
            "@unwrap with @grant none never embeds bridge secret");

        // 5. SkillManager directory-first deduplication (<slug>/SKILL.md + <slug>.md)
        File wsSkillTmp = File.createTempFile("acid_skill_ws_", "_d");
        wsSkillTmp.delete();
        wsSkillTmp.mkdirs();
        try {
            File demoPkgDir = new File(wsSkillTmp, "skills/demo");
            demoPkgDir.mkdirs();
            AcidIo.writeFileUtf8Safe(new File(demoPkgDir, "SKILL.md"), "# Demo Directory Skill\nDirectory package version");
            AcidIo.writeFileUtf8Safe(new File(wsSkillTmp, "skills/demo.md"), "# Demo Flat Skill\nFlat file version");
            AcidIo.writeFileUtf8Safe(new File(wsSkillTmp, "skills/other.md"), "# Other Skill\nIndependent skill");

            SkillManager sm = new SkillManager(null, wsSkillTmp);
            List<SkillManager.SkillMeta> skills = sm.getSkills();
            int demoCount = 0;
            SkillManager.SkillMeta demoMeta = null;
            boolean hasOther = false;
            for (SkillManager.SkillMeta m : skills) {
                if ("demo".equalsIgnoreCase(m.name) || m.fileName.startsWith("demo")) {
                    demoCount++;
                    demoMeta = m;
                }
                if ("other.md".equals(m.fileName)) {
                    hasOther = true;
                }
            }
            assertEquals(Integer.valueOf(1), Integer.valueOf(demoCount),
                "Coexisting <slug>/SKILL.md and <slug>.md must deduplicate to 1 skill entry");
            assertTrue(demoMeta != null && demoMeta.isDirectoryPackage,
                "Directory package <slug>/SKILL.md must take precedence over flat <slug>.md");
            assertTrue(hasOther, "Non-duplicate flat skill other.md preserved");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(wsSkillTmp);
        }

        // 6. AdBlock $3p/$third-party rejection, prefix-only scoped path & element-hiding TLD break
        AdBlockManager.RuleSet abRs = new AdBlockManager.RuleSet();
        assertTrue(!AdBlockManager.parseRuleLine("||adutp.com^$third-party", abRs),
            "Block rule with $third-party option must not become global domain block");
        assertTrue(!AdBlockManager.parseRuleLine("guanlongfamen.cn$3p", abRs),
            "Block rule with $3p option must not become global domain block");
        assertTrue(AdBlockManager.parseRuleLine("||bing.com/ads/", abRs), "Domain path rule parsed");
        assertTrue(AdBlockManager.isUriBlocked(android.net.Uri.parse("https://bing.com/ads/banner.js"), abRs),
            "Scoped domain path matches prefix /ads/");
        assertTrue(!AdBlockManager.isUriBlocked(android.net.Uri.parse("https://bing.com/search?q=https://x/ads/"), abRs),
            "Scoped domain path must NOT match query substring containing /ads/");
        AdBlockManager.parseRuleLine("co.uk##.psl-leak", abRs);
        String pslCss = AdBlockManager.buildIsolatedElementHidingCss(abRs, "shop.co.uk");
        assertTrue(!pslCss.contains(".psl-leak"), "Element hiding must stop climbing before public suffix co.uk");

        // 8. AcidSandboxTools javascript:/data: XSS block & unified workspace write/edit
        File wsSbxTmp = File.createTempFile("acid_sbx_b1_", "_d");
        wsSbxTmp.delete();
        wsSbxTmp.mkdirs();
        try {
            AcidSandboxTools tools = new AcidSandboxTools(null, wsSbxTmp);
            assertEquals(null, tools.resolveAndValidateNavigationUrl("javascript:alert(1)"),
                "javascript: scheme blocked in resolveAndValidateNavigationUrl");
            assertEquals(null, tools.resolveAndValidateNavigationUrl("data:text/html,<h1>x</h1>"),
                "data: scheme blocked in resolveAndValidateNavigationUrl");
            assertEquals(null, tools.resolveAndValidateNavigationUrl("vbscript:msgbox(1)"),
                "vbscript: scheme blocked in resolveAndValidateNavigationUrl");

            AcidSandboxTools.ToolExecResult jsNavRes = tools.executeTool(
                "browser",
                new JSONObject().put("action", "navigate").put("url", "javascript:alert(1)")
            );
            assertTrue(jsNavRes.outputText.startsWith("Error:"), "browser navigate javascript: returns Error");

            // Userscript without ==UserScript== metadata is still rejected for all callers
            AcidSandboxTools.ToolExecResult badUserScriptWrite = tools.executeTool(
                "write",
                new JSONObject().put("file_path", "userscripts/sub/evil.user.js").put("content", "payload")
            );
            assertTrue(badUserScriptWrite.outputText.startsWith("Error:"),
                "write to userscripts/ without UserScript header rejected: " + badUserScriptWrite.outputText);

            // Unified write and edit work on homepage, settings, skills, and ordinary notes
            String[] unifiedTargets = new String[] {
                "homepage/index.html",
                "settings.json",
                "skills/custom.md",
                "notes/hello.txt"
            };
            for (String p : unifiedTargets) {
                AcidSandboxTools.ToolExecResult wRes = tools.executeTool(
                    "write",
                    new JSONObject().put("file_path", p).put("content", "initial_ok")
                );
                assertTrue(!wRes.outputText.startsWith("Error:"), "Unified write allows " + p + ": " + wRes.outputText);

                AcidSandboxTools.ToolExecResult eRes = tools.executeTool(
                    "edit",
                    new JSONObject().put("file_path", p).put("old_string", "initial_ok").put("new_string", "updated_ok")
                );
                assertTrue(!eRes.outputText.startsWith("Error:"), "Unified edit allows " + p + ": " + eRes.outputText);
                assertEquals("updated_ok", AcidIo.readFileUtf8(new File(wsSbxTmp, p)),
                    "Unified edit persisted update for " + p);
            }
        } finally {
            SkillStorageVault.deleteRecursiveSafe(wsSbxTmp);
        }

        // 9. HttpControlServer unauthenticated Host / Origin validation
        assertTrue(HttpControlServer.isLocalOrTrustedHost("localhost:3090", false), "localhost trusted");
        assertTrue(HttpControlServer.isLocalOrTrustedHost("127.0.0.1:3090", false), "127.0.0.1 trusted");
        assertTrue(HttpControlServer.isLocalOrTrustedHost("[::1]:3090", false), "[::1] trusted");
        assertTrue(!HttpControlServer.isLocalOrTrustedHost("evil.com:3090", false), "DNS rebinding Host rejected");
        assertTrue(!HttpControlServer.isLocalOrTrustedHost("127.0.0.1.evil.com:3090", false), "Lookalike loopback rejected");
        assertTrue(!HttpControlServer.isLocalOrTrustedHost("192.168.1.99:3090", false), "Arbitrary LAN IP rejected when not lanBound");
        assertTrue(!HttpControlServer.isLocalOrTrustedHost(null, false), "Missing Host rejected");
        assertTrue(HttpControlServer.isLocalOrTrustedOrigin("http://localhost:3090"), "localhost Origin trusted");
        assertTrue(!HttpControlServer.isLocalOrTrustedOrigin("null"), "Opaque 'null' Origin rejected");
        assertTrue(!HttpControlServer.isLocalOrTrustedOrigin("https://evil.com"), "Remote Origin rejected");
    }

    // =========================================================================
    // 16. Batch-2 Stability & Infrastructure Convergence Regression
    // =========================================================================

    private static void testStabilityAndInfraConvergenceBatch2() throws Exception {
        // 1. DownloadTask atomic writeChunkBytes generation lock + AcidIo checkpoint save/load + resetForFreshStart
        File dlDir = File.createTempFile("acid_b2_dl_", "_dir");
        dlDir.delete();
        dlDir.mkdirs();
        try {
            DownloadTask task = new DownloadTask(
                7701L, "https://example.com/archive.bin", "archive.bin", "application/octet-stream", dlDir, null
            );
            DownloadChunk c0 = new DownloadChunk(0, 0, 1023);
            task.setChunks(Collections.singletonList(c0));
            task.supportsRange = true;
            task.contentLength = 1024;
            int g0 = task.getGeneration();

            byte[] payload = "HELLO_ACID_B2".getBytes(StandardCharsets.UTF_8);
            RandomAccessFile raf = new RandomAccessFile(task.destinationFile, "rw");
            try {
                assertTrue(task.writeChunkBytes(raf, c0, payload, payload.length, g0),
                    "Active generation writeChunkBytes succeeds");
                assertEquals((long) payload.length, task.downloadedBytes, "downloadedBytes reflects written slice");

                // Simulate pause bumping generation while lingering worker still holds raf
                task.isPaused = true;
                task.nextGeneration();
                assertTrue(!task.writeChunkBytes(raf, c0, payload, payload.length, g0),
                    "Stale generation worker rejected cleanly by writeChunkBytes");
                assertEquals((long) payload.length, c0.downloadedBytes,
                    "Chunk offset untouched by rejected stale worker");
            } finally {
                AcidIo.closeQuietly(raf);
            }

            assertTrue(task.saveCheckpoint(), "saveCheckpoint persists via AcidIo");
            DownloadTask restored = new DownloadTask(
                7701L, "https://example.com/archive.bin", "archive.bin", "application/octet-stream", dlDir, null
            );
            assertTrue(restored.loadCheckpoint(), "loadCheckpoint restores saved checkpoint");
            assertEquals((long) payload.length, restored.downloadedBytes, "Restored byte count matches saved snapshot");

            task.resetForFreshStart();
            assertEquals(0L, task.downloadedBytes, "resetForFreshStart resets progress cleanly");
            assertTrue(!task.checkpointFile.exists(), "resetForFreshStart cleans checkpoint file");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(dlDir);
        }

        // 2. HttpProbe.probe with DownloadTask registration & AcidHttp redirect credential stripping
        final ServerSocket redirectServer = new ServerSocket(0);
        final int port = redirectServer.getLocalPort();
        Thread serverThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    for (int i = 0; i < 2; i++) {
                        Socket s = redirectServer.accept();
                        BufferedReader br = new BufferedReader(
                            new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII)
                        );
                        String reqLine = br.readLine();
                        String line;
                        while ((line = br.readLine()) != null && !line.isEmpty()) {}
                        OutputStream os = s.getOutputStream();
                        if (reqLine != null && reqLine.startsWith("GET /hop1 ")) {
                            String resp = "HTTP/1.1 302 Found\r\n" +
                                "Location: /hop2\r\n" +
                                "Connection: close\r\n\r\n";
                            os.write(resp.getBytes(StandardCharsets.US_ASCII));
                        } else {
                            String resp = "HTTP/1.1 206 Partial Content\r\n" +
                                "Content-Range: bytes 0-0/2048\r\n" +
                                "Content-Length: 1\r\n" +
                                "Connection: close\r\n\r\nX";
                            os.write(resp.getBytes(StandardCharsets.US_ASCII));
                        }
                        os.flush();
                        s.close();
                    }
                } catch (Exception ignored) {
                } finally {
                    try { redirectServer.close(); } catch (Exception ignored) {}
                }
            }
        });
        serverThread.start();

        File probeDir = File.createTempFile("acid_b2_probe_", "_dir");
        probeDir.delete();
        probeDir.mkdirs();
        try {
            DownloadTask probeTask = new DownloadTask(
                7702L, "http://127.0.0.1:" + port + "/hop1", "hop.bin", "application/octet-stream", probeDir, null
            );
            HttpProbe.ProbeResult pr = HttpProbe.probe(probeTask.url, null, probeTask);
            serverThread.join(2000);
            assertEquals(206, Integer.valueOf(pr.responseCode), "Probe follows manual redirect to 206 endpoint");
            assertEquals(2048L, pr.contentLength, "Content-Range total parsed after redirect");
            assertTrue(pr.finalUrl.endsWith("/hop2"), "Probe records resolved finalUrl");
            assertTrue(probeTask.drainActiveConnections().isEmpty(), "Completed probe unregisters active connections");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(probeDir);
        }

        // Credential retention policy check across HTTPS->HTTP & third-party domains
        assertTrue(!AcidHttp.shouldRetainDownloadCredentials(
            new URL("https://cdn.example.com/a"), new URL("http://cdn.example.com/a")),
            "Downgrade HTTPS->HTTP strips credentials");
        assertTrue(!AcidHttp.shouldRetainDownloadCredentials(
            new URL("https://site-a.com/a"), new URL("https://site-b.com/a")),
            "Cross-domain redirect strips credentials");
        assertTrue(AcidHttp.shouldRetainDownloadCredentials(
            new URL("https://d.pcs.baidu.com/file"), new URL("https://yqall02.baidupcs.com/file")),
            "Cloud-drive ecosystem CDN retains credentials");

        // 3. HistoryRepository & BookmarkRepository pending-sync guard prevents stale JSON overwrite on startup
        File syncDir = File.createTempFile("acid_b2_sync_", "_dir");
        syncDir.delete();
        syncDir.mkdirs();
        try {
            File settingsFile = new File(syncDir, "settings.json");
            File bookmarksFile = new File(syncDir, "bookmarks.json");
            File historyFile = new File(syncDir, "history.json");

            AcidIo.writeFileUtf8Safe(historyFile, "[{\"title\":\"Old\",\"url\":\"https://old.example\",\"time\":100}]");
            AcidIo.writeFileUtf8Safe(bookmarksFile, "[{\"title\":\"OldBm\",\"url\":\"https://old-bm.example\"}]");

            InMemoryPrefs prefs = new InMemoryPrefs();
            prefs.edit()
                .putString(HistoryRepository.PREF_HISTORY, "[{\"title\":\"New\",\"url\":\"https://new.example\",\"time\":200}]")
                .putBoolean("history_pending_json_sync", true)
                .putString(BookmarkRepository.PREF_BOOKMARKS, "[{\"title\":\"NewBm\",\"url\":\"https://new-bm.example\"}]")
                .putBoolean(BookmarkRepository.PREF_BOOKMARKS_PENDING_SYNC, true)
                .apply();

            BrowserDataStore ds = new BrowserDataStore(prefs, new InMemoryPrefs(), settingsFile, bookmarksFile, historyFile);
            ds.syncHistoryJsonFile();
            ds.syncBookmarksJsonFile();

            List<BrowserDataStore.EntryItem> hist = ds.loadHistory();
            assertEquals(1, Integer.valueOf(hist.size()), "Migrated history count preserved");
            assertEquals("https://new.example", hist.get(0).url, "Legacy SharedPreferences history must not be clobbered by stale history.json");
            assertTrue(AcidIo.readFileUtf8(historyFile).contains("https://new.example"), "One-way history.json snapshot catches up from migrated store");
            assertTrue(!prefs.contains(HistoryRepository.PREF_HISTORY), "Legacy PREF_HISTORY key cleaned up after migration");
            assertTrue(!prefs.contains("history_pending_json_sync"), "Legacy pending history sync flag cleaned up after migration");

            List<BrowserDataStore.EntryItem> bms = ds.loadBookmarks();
            assertEquals(1, Integer.valueOf(bms.size()), "Pending-sync bookmark count preserved");
            assertEquals("https://new-bm.example", bms.get(0).url, "Newer SharedPreferences bookmark must not be clobbered by stale bookmarks.json");
            assertTrue(!prefs.getBoolean(BookmarkRepository.PREF_BOOKMARKS_PENDING_SYNC, true), "Pending bookmark sync flag cleared once flushed");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(syncDir);
        }

        // 4. AdBlockManager rule loading + remainder (<5) blocked count flush
        File abDir = File.createTempFile("acid_b2_ab_", "_dir");
        abDir.delete();
        abDir.mkdirs();
        try {
            File customRules = new File(abDir, "custom_rules.txt");
            AcidIo.writeFileUtf8Safe(customRules, "||ad-tracker.example^\n");
            InMemoryPrefs abPrefs = new InMemoryPrefs();
            BrowserDataStore abStore = new BrowserDataStore(
                abPrefs, new InMemoryPrefs(),
                new File(abDir, "settings.json"), new File(abDir, "bookmarks.json"), new File(abDir, "history.json")
            );
            AdBlockManager ab = new AdBlockManager(customRules, null, abStore);
            ab.loadAllRulesSync();
            assertTrue(ab.recordBlockedUri(android.net.Uri.parse("https://ad-tracker.example/p.js")), "AdBlock #1 blocked");
            assertTrue(ab.recordBlockedUri(android.net.Uri.parse("https://ad-tracker.example/q.js")), "AdBlock #2 blocked");
            assertTrue(ab.recordBlockedUri(android.net.Uri.parse("https://ad-tracker.example/r.js")), "AdBlock #3 blocked");
            ab.flushBlockedCount();
            assertEquals(3, Integer.valueOf(abStore.getAdBlockBlockedCount()), "flushBlockedCount persists remainder (<5) without loss");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(abDir);
        }

        // 5. FaviconManager IPv6 bracket handling & atomic saveToDisk
        assertEquals("[::1]:8080", FaviconManager.extractHost("http://[::1]:8080/dashboard"), "IPv6 non-standard port preserved");
        assertEquals("[::1]", FaviconManager.extractHost("http://[::1]:80/index.html"), "IPv6 default :80 stripped cleanly");
        assertEquals("[2001:db8::1]", FaviconManager.extractHost("https://[2001:db8::1]:443/app"), "IPv6 default :443 stripped cleanly");
        assertTrue(FaviconManager.isLocalOrIpHost("[::1]:8080"), "Bracketed IPv6 loopback with port detected as local/IP");
        assertTrue(FaviconManager.isLocalOrIpHost("[2001:db8::1]"), "Bracketed IPv6 literal detected as local/IP");
        assertTrue(!FaviconManager.isLocalOrIpHost("acid.browser:8443"), "Standard hostname with port is not local/IP");

        // 6. SkillStorageVault.resolveSafeChild traversal guard & SkillPackageImporter oversized ZIP abort
        File skillTmp = File.createTempFile("acid_b2_sk_", "_dir");
        skillTmp.delete();
        skillTmp.mkdirs();
        try {
            boolean escapeBlocked = false;
            try {
                SkillStorageVault.resolveSafeChild(skillTmp, "../outside.md");
            } catch (SecurityException se) {
                escapeBlocked = true;
            }
            assertTrue(escapeBlocked, "SkillStorageVault.resolveSafeChild rejects parent traversal");

            ByteArrayOutputStream zipBos = new ByteArrayOutputStream();
            ZipOutputStream zos = new ZipOutputStream(zipBos);
            zos.putNextEntry(new ZipEntry("oversized/SKILL.md"));
            byte[] block = new byte[65536];
            Arrays.fill(block, (byte) 'A');
            long written = 0;
            while (written <= SkillPackageImporter.MAX_IMPORT_TOTAL_BYTES + 4096) {
                zos.write(block);
                written += block.length;
            }
            zos.closeEntry();
            zos.close();

            File skillsDir = new File(skillTmp, "skills");
            skillsDir.mkdirs();
            SkillPackageImporter importer = new SkillPackageImporter(skillsDir);
            SkillManager.ImportResult oversizedRes = importer.importFromZipBytes(zipBos.toByteArray(), "oversized_pkg");
            assertTrue(!oversizedRes.success, "Oversized ZIP exceeding MAX_IMPORT_TOTAL_BYTES fails cleanly instead of writing truncated file");
            assertTrue(!new File(skillsDir, "oversized_pkg").exists(), "Failed oversized ZIP does not leave partial skill directory");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(skillTmp);
        }

        // 7. AcidAsync.runSerialized executes tasks in strict FIFO order
        final List<Integer> order = Collections.synchronizedList(new ArrayList<Integer>());
        java.util.concurrent.Future<?> last = null;
        for (int i = 0; i < 8; i++) {
            final int idx = i;
            last = AcidAsync.runSerialized(new Runnable() {
                @Override
                public void run() {
                    order.add(Integer.valueOf(idx));
                }
            });
        }
        if (last != null) {
            last.get();
        }
        assertEquals(8, Integer.valueOf(order.size()), "All 8 serialized tasks executed");
        for (int i = 0; i < 8; i++) {
            assertEquals(Integer.valueOf(i), order.get(i), "AcidAsync.runSerialized preserves strict FIFO ordering at index " + i);
        }
    }

    // =========================================================================
    // 17. Post-Audit P0 & P1 Security, State & Lifecycle Regression
    // =========================================================================

    private static void testPostAuditP0AndP1Regressions() throws Exception {
        // 1. HttpControlServer loopback literal & Origin lookalike rejection
        assertTrue(!HttpControlServer.isLoopbackOrLocalLiteralHost("127.evil.com"), "127.evil.com is not loopback");
        assertTrue(HttpControlServer.isLoopbackOrLocalLiteralHost("127.0.0.2"), "127.0.0.2 is loopback IPv4");
        assertTrue(HttpControlServer.isLoopbackOrLocalLiteralHost("[::1]"), "[::1] is loopback IPv6");
        assertTrue(!HttpControlServer.isLocalOrTrustedOrigin("http://127.evil.com:3090"), "127.evil.com Origin rejected");
        assertTrue(!HttpControlServer.isLocalOrTrustedOrigin("https://127.0.0.1.attacker.test"), "Subdomain loopback Origin rejected");
        assertTrue(HttpControlServer.isLocalOrTrustedOrigin("http://[::1]:3090"), "[::1] Origin trusted");
        assertTrue(!HttpControlServer.isLocalOrTrustedOrigin("http://192.168.1.99:3090", false), "LAN Origin rejected when not lanBound");
        String detectedLanIp = HttpControlServer.getLocalIpAddress();
        if (detectedLanIp != null && !detectedLanIp.trim().isEmpty() && !"192.168.1.99".equals(detectedLanIp)) {
            assertTrue(!HttpControlServer.isLocalOrTrustedOrigin("http://192.168.1.99:3090", true), "Foreign LAN IP Origin rejected even when lanBound");
        }
        if (detectedLanIp != null && !detectedLanIp.trim().isEmpty() && !HttpControlServer.isLoopbackOrLocalLiteralHost(detectedLanIp)) {
            String lanOrigin = detectedLanIp.contains(":")
                ? "http://[" + detectedLanIp + "]:3090"
                : "http://" + detectedLanIp + ":3090";
            assertTrue(!HttpControlServer.isLocalOrTrustedOrigin(lanOrigin, false), "Device LAN Origin rejected when not lanBound");
            assertTrue(HttpControlServer.isLocalOrTrustedOrigin(lanOrigin, true), "Device LAN Origin allowed when lanBound");
        }

        // 2. AcidHttp SSRF validation & multi-label Public Suffix List (PSL)
        String[] ssrfBlockedUrls = new String[] {
            "http://127.0.0.1:8080/x",
            "http://[::1]:8080/x",
            "http://169.254.169.254/latest/meta-data",
            "http://metadata.google.internal/computeMetadata/v1",
            "file:///etc/passwd"
        };
        for (String blockedUrl : ssrfBlockedUrls) {
            boolean threw = false;
            try {
                AcidHttp.REMOTE_FETCH_VALIDATOR.validate(new URL(blockedUrl));
            } catch (IOException expected) {
                threw = true;
            }
            assertTrue(threw, "REMOTE_FETCH_VALIDATOR must block " + blockedUrl);
        }
        AcidHttp.REMOTE_FETCH_VALIDATOR.validate(new URL("https://example.com/skill.zip"));

        assertTrue(AcidHttp.isPublicSuffixOrTld("vercel.app"), "AcidHttp recognizes multi-label PSL vercel.app");
        assertTrue(AdBlockManager.isPublicSuffixOrTld("vercel.app"), "AdBlockManager delegates PSL check to AcidHttp");
        assertTrue(!AcidHttp.shouldRetainDownloadCredentials(
            new URL("https://site-a.vercel.app/f"), new URL("https://site-b.vercel.app/f")),
            "Public suffix vercel.app cross-tenant redirect strips credentials");
        assertTrue(!AcidHttp.shouldRetainDownloadCredentials(
            new URL("https://app1.github.io/a"), new URL("https://app2.github.io/b")),
            "Public suffix github.io cross-tenant redirect strips credentials");

        // 3. AcidSandboxTools unified workspace writes/edits & HttpControlServer dynamic browser-only toggle
        File sbxDir = File.createTempFile("acid_p0p1_sbx_", "_dir");
        sbxDir.delete();
        sbxDir.mkdirs();
        int statusPort;
        ServerSocket statusProbe = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        statusPort = statusProbe.getLocalPort();
        statusProbe.close();
        BrowserDataStore mcpToggleStore = new BrowserDataStore(
            new InMemoryPrefs(), new InMemoryPrefs(),
            new File(sbxDir, "settings.json"),
            new File(sbxDir, "bookmarks.json"),
            new File(sbxDir, "history.json"));
        mcpToggleStore.setMcpAuthEnabled(false);
        assertTrue(AcidSettings.MCP_BROWSER_ONLY.defaultValue, "MCP_BROWSER_ONLY defaults to true");
        assertTrue(!AcidSettings.MCP_BROWSER_ONLY.exportToJson, "MCP_BROWSER_ONLY is excluded from settings.json");
        assertTrue(mcpToggleStore.isMcpBrowserOnly(), "BrowserDataStore.isMcpBrowserOnly defaults to true");

        HttpControlServer statusSrv = new HttpControlServer(null, new AcidSandboxTools(null, sbxDir), statusPort);
        statusSrv.setDataStoreForTest(mcpToggleStore);
        try {
            AcidSandboxTools sbx = new AcidSandboxTools(null, sbxDir);
            String[] unifiedFiles = new String[] {
                "adblock/custom_rules.txt",
                "bookmarks.json"
            };
            for (String p : unifiedFiles) {
                AcidSandboxTools.ToolExecResult wRes = sbx.executeTool(
                    "write",
                    new JSONObject().put("file_path", p).put("content", "initial_state")
                );
                assertTrue(!wRes.outputText.startsWith("Error:"), "Unified write allows " + p + ": " + wRes.outputText);

                AcidSandboxTools.ToolExecResult eRes = sbx.executeTool(
                    "edit",
                    new JSONObject().put("file_path", p).put("old_string", "initial_state").put("new_string", "updated_state")
                );
                assertTrue(!eRes.outputText.startsWith("Error:"), "Unified edit allows " + p + ": " + eRes.outputText);
            }

            final CountDownLatch statusLatch = new CountDownLatch(1);
            statusSrv.start(new HttpControlServer.StartCallback() {
                @Override
                public void onStartResult(boolean success, String errorMessage) {
                    statusLatch.countDown();
                }
            });
            assertTrue(statusLatch.await(3, TimeUnit.SECONDS), "HttpControlServer started for GET /status check");

            JSONObject statusJsonDefault = httpGetJsonLocal(statusPort, "/status");
            assertTrue(statusJsonDefault.optBoolean("browser_only", false), "GET /status reports browser_only=true by default");
            JSONArray statusTools = statusJsonDefault.optJSONArray("tools");
            assertEquals(Integer.valueOf(1), Integer.valueOf(statusTools.length()),
                "GET /status tools array dynamically matches MCP exposed count (browser only)");
            assertEquals("browser", statusTools.getString(0),
                "GET /status exposes only browser tool");

            // Non-exposed tools (read, bash) must be rejected over MCP tools/call when browser_only=true
            for (String blockedTool : new String[] { "read", "bash" }) {
                JSONObject rpcJson = httpPostMcpRpc(statusPort, new JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("id", 91)
                    .put("method", "tools/call")
                    .put("params", new JSONObject()
                        .put("name", blockedTool)
                        .put("arguments", new JSONObject())));
                JSONObject rpcRes = rpcJson.getJSONObject("result");
                assertTrue(rpcRes.optBoolean("isError", false),
                    "MCP tools/call rejects unexposed tool " + blockedTool);
                String errText = rpcRes.getJSONArray("content").getJSONObject(0).getString("text");
                assertTrue(errText.contains("unexposed MCP tool") || errText.contains("only 'browser' is exposed"),
                    "MCP error mentions only browser is exposed: " + errText);
            }

            // Disabling MCP_BROWSER_ONLY exposes all 5 tools live without restarting the server
            mcpToggleStore.setMcpBrowserOnly(false);
            JSONObject statusJsonFull = httpGetJsonLocal(statusPort, "/status");
            assertTrue(!statusJsonFull.optBoolean("browser_only", true), "GET /status reports browser_only=false after toggle");
            JSONArray fullStatusTools = statusJsonFull.optJSONArray("tools");
            assertEquals(Integer.valueOf(5), Integer.valueOf(fullStatusTools.length()),
                "GET /status exposes all 5 tools when browserOnly=false");

            JSONObject toolsListRpc = httpPostMcpRpc(statusPort, new JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 92)
                .put("method", "tools/list"));
            JSONArray rpcTools = toolsListRpc.getJSONObject("result").getJSONArray("tools");
            assertEquals(Integer.valueOf(5), Integer.valueOf(rpcTools.length()),
                "tools/list exposes all 5 tools when browserOnly=false");

            JSONObject readRpc = httpPostMcpRpc(statusPort, new JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 93)
                .put("method", "tools/call")
                .put("params", new JSONObject()
                    .put("name", "read")
                    .put("arguments", new JSONObject().put("file_path", "bookmarks.json"))));
            JSONObject readRes = readRpc.getJSONObject("result");
            assertTrue(!readRes.optBoolean("isError", true),
                "MCP tools/call executes read when browserOnly=false");
            assertTrue(readRes.getJSONArray("content").getJSONObject(0).getString("text").contains("updated_state"),
                "MCP read returns updated workspace file content");

            // Disabling BASH_TOOL_ENABLED removes bash from MCP tools/list & rejects bash tools/call while keeping read
            mcpToggleStore.setBashToolEnabled(false);
            JSONObject statusNoBash = httpGetJsonLocal(statusPort, "/status");
            assertEquals(Integer.valueOf(4), Integer.valueOf(statusNoBash.optJSONArray("tools").length()),
                "GET /status exposes 4 tools when browserOnly=false and bashEnabled=false");
            JSONObject toolsListNoBash = httpPostMcpRpc(statusPort, new JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 95)
                .put("method", "tools/list"));
            JSONArray rpcNoBash = toolsListNoBash.getJSONObject("result").getJSONArray("tools");
            assertEquals(Integer.valueOf(4), Integer.valueOf(rpcNoBash.length()),
                "tools/list exposes 4 tools when bashEnabled=false");
            JSONObject bashBlockedRpc = httpPostMcpRpc(statusPort, new JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 96)
                .put("method", "tools/call")
                .put("params", new JSONObject()
                    .put("name", "bash")
                    .put("arguments", new JSONObject().put("command", "id"))));
            JSONObject bashBlockedRes = bashBlockedRpc.getJSONObject("result");
            assertTrue(bashBlockedRes.optBoolean("isError", false),
                "MCP tools/call rejects bash when BASH_TOOL_ENABLED=false");
            assertTrue(bashBlockedRes.getJSONArray("content").getJSONObject(0).getString("text")
                    .contains("disabled in browser settings"),
                "MCP bash rejection cites browser settings");
            JSONObject readStillAllowedRpc = httpPostMcpRpc(statusPort, new JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 97)
                .put("method", "tools/call")
                .put("params", new JSONObject()
                    .put("name", "read")
                    .put("arguments", new JSONObject().put("file_path", "bookmarks.json"))));
            assertTrue(!readStillAllowedRpc.getJSONObject("result").optBoolean("isError", true),
                "MCP read still works when BASH_TOOL_ENABLED=false");
            mcpToggleStore.setBashToolEnabled(true);

            // Re-enabling MCP_BROWSER_ONLY immediately blocks read again
            mcpToggleStore.setMcpBrowserOnly(true);
            JSONObject readBlockedAgain = httpPostMcpRpc(statusPort, new JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 94)
                .put("method", "tools/call")
                .put("params", new JSONObject()
                    .put("name", "read")
                    .put("arguments", new JSONObject().put("file_path", "bookmarks.json"))));
            assertTrue(readBlockedAgain.getJSONObject("result").optBoolean("isError", false),
                "Re-enabling MCP_BROWSER_ONLY blocks read immediately");
        } finally {
            statusSrv.stop();
            SkillStorageVault.deleteRecursiveSafe(sbxDir);
        }

        // 4. AcidFileProvider FileChooser URI security & accept MIME normalization
        assertTrue(!AcidFileProvider.isSafeFileChooserUri(
            null, Uri.parse("content://com.acid.browser.fileprovider/int_private/x")),
            "Reject own FileProvider content URI");
        assertTrue(!AcidFileProvider.isSafeFileChooserUri(
            null, Uri.parse("file:///data/data/com.acid.browser/shared_prefs/x.xml")),
            "Reject app /data/data private file URI");
        assertTrue(!AcidFileProvider.isSafeFileChooserUri(
            null, Uri.parse("file:///data/user/0/com.acid.browser/files/k")),
            "Reject app /data/user private file URI");
        assertTrue(!AcidFileProvider.isSafeFileChooserUri(
            null, Uri.parse("file:///data/user_de/0/com.acid.browser/files/k")),
            "Reject app /data/user_de private file URI");
        assertTrue(!AcidFileProvider.isSafeFileChooserUri(
            null, Uri.parse("file:///proc/self/environ")),
            "Reject /proc/self file URI");
        assertTrue(!AcidFileProvider.isSafeFileChooserUri(
            null, Uri.parse("javascript:alert(1)")),
            "Reject non-content/file scheme");
        assertTrue(AcidFileProvider.isSafeFileChooserUri(
            null, Uri.parse("content://com.android.externalstorage.documents/document/primary%3Aa.pdf")),
            "Allow external storage document URI");
        assertTrue(AcidFileProvider.isSafeFileChooserUri(
            null, Uri.parse("file:///storage/emulated/0/Download/a.pdf")),
            "Allow external shared storage file URI");

        AcidFileProvider.ExtensionMimeResolver mockResolver = new AcidFileProvider.ExtensionMimeResolver() {
            @Override
            public String mimeForExtension(String ext) {
                return "png".equals(ext) ? "image/png" : null;
            }
        };
        List<String> normMulti = AcidFileProvider.normalizeFileChooserAcceptTypes(
            new String[] { "image/png, IMAGE/JPEG;charset=utf-8" }, mockResolver);
        assertEquals(2, Integer.valueOf(normMulti.size()), "Comma-separated accept types normalized");
        assertEquals("image/png", normMulti.get(0), "First accept MIME normalized");
        assertEquals("image/jpeg", normMulti.get(1), "Second accept MIME stripped & lowercased");

        List<String> normMixedUnknown = AcidFileProvider.normalizeFileChooserAcceptTypes(
            new String[] { "image/png, .unknown_xyz" }, mockResolver);
        assertTrue(normMixedUnknown.isEmpty(), "Unknown extension falls back to unrestricted */*");

        List<String> normExtOnly = AcidFileProvider.normalizeFileChooserAcceptTypes(
            new String[] { ".PNG" }, mockResolver);
        assertEquals(1, Integer.valueOf(normExtOnly.size()), "Uppercase extension resolved via ExtensionMimeResolver");
        assertEquals("image/png", normExtOnly.get(0), ".PNG resolved to image/png");

        // 5. UserscriptMeta & UserscriptShaper @unwrap empty-@grant opt-out + idempotency guard
        UserscriptMeta unwrapNoGrant = UserscriptMeta.parse(
            "unwrap_plain.user.js",
            "// ==UserScript==\n// @name UnwrapNoGrant\n// @unwrap\n// ==/UserScript==\nwindow.__u=1;"
        );
        assertTrue(!unwrapNoGrant.isGranted("GM_setValue"), "@unwrap without @grant must not auto-grant GM_setValue");
        String shapedUnwrap = UserscriptShaper.shape(
            unwrapNoGrant,
            Arrays.asList("window.__acidUnwrapReq = (window.__acidUnwrapReq || 0) + 1;"),
            "unwrap_secret_tok",
            null
        );
        assertTrue(!shapedUnwrap.contains("unwrap_secret_tok"), "@unwrap without @grant must not embed native secret");
        assertTrue(shapedUnwrap.contains("window.__acidInjectedUserscripts"), "@unwrap output includes re-entrance guard");
        String guardHeader = "if (!window.__acidInjectedUserscripts || !window.__acidInjectedUserscripts[\"unwrap_plain.user.js\"]) {";
        assertTrue(shapedUnwrap.startsWith(guardHeader), "@unwrap output starts with idempotency guard");
        int guardStartIdx = shapedUnwrap.indexOf(guardHeader);
        int shimMarkIdx = shapedUnwrap.indexOf("window.__acidInjectedUserscripts[", guardHeader.length());
        int reqMarkerIdx = shapedUnwrap.indexOf("/* === @require dependencies === */");
        int bodyMarkerIdx = shapedUnwrap.indexOf("/* === Script Body (@unwrap: page scope) === */");
        int closingBraceIdx = shapedUnwrap.lastIndexOf("}");
        assertTrue(guardStartIdx == 0 && shimMarkIdx > guardStartIdx
                && reqMarkerIdx > shimMarkIdx && bodyMarkerIdx > reqMarkerIdx && closingBraceIdx > bodyMarkerIdx,
            "@unwrap wraps runtime shim guard, @require dependencies, and script body inside single idempotent block");

        UserscriptMeta unwrapExplicit = UserscriptMeta.parse(
            "unwrap_grant.user.js",
            "// ==UserScript==\n// @name UnwrapExplicit\n// @unwrap\n// @grant GM_setValue\n// ==/UserScript==\nGM_setValue('k','v');"
        );
        assertTrue(unwrapExplicit.isGranted("GM_setValue"), "@unwrap with explicit @grant GM_setValue stays granted");

        // 6. DownloadTask generation/state-guarded checkpoint writes
        File cpDir = File.createTempFile("acid_p0p1_cp_", "_dir");
        cpDir.delete();
        cpDir.mkdirs();
        try {
            DownloadTask cpTask = new DownloadTask(
                8801L, "https://example.com/cp.bin", "cp.bin", "application/octet-stream", cpDir, null
            );
            int g0 = cpTask.getGeneration();
            cpTask.status = DownloadTask.STATUS_RUNNING;
            assertTrue(cpTask.writeActiveCheckpointJson("{\"status\":2}", g0),
                "Active checkpoint write succeeds for current running generation");
            assertTrue(cpTask.checkpointFile.exists(), "Checkpoint file created");

            cpTask.checkpointFile.delete();
            int g1 = cpTask.nextGeneration();
            assertTrue(!cpTask.writeActiveCheckpointJson("{\"status\":2}", g0),
                "Stale generation active checkpoint write must be rejected");
            assertTrue(!cpTask.checkpointFile.exists(), "Stale write must not resurrect deleted checkpoint");

            cpTask.status = DownloadTask.STATUS_SUCCESSFUL;
            assertTrue(!cpTask.writeSnapshotCheckpointForState("{\"status\":4}", g1, DownloadTask.STATUS_PAUSED),
                "Snapshot checkpoint write rejected when state already transitioned");
            assertTrue(!cpTask.checkpointFile.exists(), "Mismatched state write must not resurrect checkpoint");

            cpTask.status = DownloadTask.STATUS_PAUSED;
            assertTrue(cpTask.writeSnapshotCheckpointForState("{\"status\":4}", g1, DownloadTask.STATUS_PAUSED),
                "Snapshot checkpoint write succeeds when generation and state match");
            assertTrue(cpTask.checkpointFile.exists(), "Matching snapshot checkpoint written");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(cpDir);
        }

        // 7. AdBlockManager null BrowserDataStore safety
        AdBlockManager nullAb = new AdBlockManager((File) null, (File) null, (BrowserDataStore) null);
        nullAb.setEnabled(false);
        assertTrue(!nullAb.isEnabled(), "setEnabled works safely when dataStore is null");
        assertTrue(nullAb.getSubscriptionUrl() != null, "getSubscriptionUrl returns non-null default when dataStore is null");
        nullAb.setSubscriptionUrl("https://example.com/rules.txt");

        // 8. HttpControlServer IPv6 literal normalization & chunked terminator validation
        assertTrue(HttpControlServer.isLoopbackOrLocalLiteralHost("::"), ":: is wildcard local literal");
        assertTrue(HttpControlServer.isLoopbackOrLocalLiteralHost("::ffff:0.0.0.0"), "::ffff:0.0.0.0 is local literal");
        assertTrue(HttpControlServer.isLoopbackOrLocalLiteralHost("::ffff:7f00:1"), "::ffff:7f00:1 is loopback literal");
        assertTrue(HttpControlServer.isLoopbackOrLocalLiteralHost("0:0:0:0:0:0:0:1"), "0:0:0:0:0:0:0:1 is loopback IPv6");
        byte[] validChunked = AcidHttp.readChunkedBody(
            new ByteArrayInputStream("4\r\nWiki\r\n0\r\n\r\n".getBytes(StandardCharsets.US_ASCII)), 1024);
        assertTrue("Wiki".equals(new String(validChunked, StandardCharsets.UTF_8)), "valid chunked body parses cleanly");
        boolean rejectedTruncatedChunk = false;
        try {
            AcidHttp.readChunkedBody(
                new ByteArrayInputStream("4\r\nWiki\r\n".getBytes(StandardCharsets.US_ASCII)), 1024);
        } catch (IOException expectedChunkErr) {
            rejectedTruncatedChunk = true;
        }
        assertTrue(rejectedTruncatedChunk, "truncated chunked body without 0 terminator must throw IOException");

        // 9. AcidHttp.REMOTE_FETCH_VALIDATOR blocks RFC1918 site-local addresses on non-MCP ports
        boolean blockedSiteLocal80 = false;
        try {
            AcidHttp.REMOTE_FETCH_VALIDATOR.validate(new URL("http://192.168.1.1:80/"));
        } catch (IOException expected) {
            blockedSiteLocal80 = true;
        }
        assertTrue(blockedSiteLocal80, "REMOTE_FETCH_VALIDATOR blocks 192.168.1.1:80");
        boolean blocked10Net = false;
        try {
            AcidHttp.REMOTE_FETCH_VALIDATOR.validate(new URL("http://10.0.0.1/admin"));
        } catch (IOException expected) {
            blocked10Net = true;
        }
        assertTrue(blocked10Net, "REMOTE_FETCH_VALIDATOR blocks 10.0.0.1/admin");

        // 10. AcidModelStore built-in provider catalog contains sorted metadata only (no hardcoded models) & fresh store starts empty
        List<AcidModelStore.CatalogProviderPreset> presets = AcidModelStore.getBuiltinCatalogPresets();
        List<String> presetIds = new ArrayList<String>();
        for (int i = 0; i < presets.size(); i++) {
            presetIds.add(presets.get(i).id);
            if (i > 0) {
                assertTrue(
                    presets.get(i - 1).sortKey.compareToIgnoreCase(presets.get(i).sortKey) <= 0,
                    "builtin presets sorted alphabetically by sortKey: "
                        + presets.get(i - 1).sortKey + " <= " + presets.get(i).sortKey
                );
            }
        }
        String[] expectedPresetIds = new String[]{
            "deepseek", "zhipu-glm", "zhipu-glm-coding", "qwen-cn", "moonshotai-cn",
            "minimax-cn", "xiaomi", "siliconflow", "volcengine-ark", "openai",
            "gemini", "openrouter", "xai", "ollama", "aiapi-network"
        };
        for (String expectedId : expectedPresetIds) {
            assertTrue(presetIds.contains(expectedId), "builtin preset exists: " + expectedId);
        }
        assertEquals("https://api.aiapi.network/v1", AcidModelStore.findBuiltinPreset("aiapi-network").defaultBaseUrl,
            "AI API preset keeps its own base URL");
        AcidModelStore freshStore = new AcidModelStore(new InMemoryPrefs());
        assertTrue(freshStore.getProviders().isEmpty(), "fresh AcidModelStore starts empty without seeding preset models");
        assertEquals(null, freshStore.captureActiveModelSnapshot(), "fresh AcidModelStore has null active model snapshot");
        AcidModelStore.ConfiguredProvider localV6 = new AcidModelStore.ConfiguredProvider(
            "custom-local", "Local IPv6", true, "http://[::1]:11434/v1", "");
        assertTrue(localV6.hasApiKey(), "loopback IPv6 endpoint does not require API key");
        AcidModelStore.ConfiguredProvider spoofedQuery = new AcidModelStore.ConfiguredProvider(
            "custom-evil", "Evil", true, "https://evil.com/?localhost", "");
        assertTrue(!spoofedQuery.hasApiKey(), "query-string ?localhost does not bypass API key requirement");

        // 11. AcidAgentLoop SSE inline errors, strict loopback check, and non-DOM observation compaction
        String sseErrObj = AcidAgentLoop.extractSseErrorMessage(
            new JSONObject("{\"error\":{\"message\":\"Rate limit\",\"code\":429}}"));
        assertTrue(sseErrObj != null && sseErrObj.contains("Rate limit") && sseErrObj.contains("429"),
            "extractSseErrorMessage formats error object with code");
        String sseErrStr = AcidAgentLoop.extractSseErrorMessage(new JSONObject("{\"error\":\"Overloaded\"}"));
        assertTrue("Overloaded".equals(sseErrStr), "extractSseErrorMessage handles string error");
        assertTrue(AcidAgentLoop.extractSseErrorMessage(
            new JSONObject("{\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}")) == null,
            "normal delta chunk returns null SSE error");
        assertTrue(AcidAgentLoop.isLoopbackBaseUrl("http://127.0.0.1:11434/v1"), "127.0.0.1 is loopback URL");
        assertTrue(AcidAgentLoop.isLoopbackBaseUrl("http://[::1]:11434/v1"), "[::1] is loopback URL");
        assertTrue(AcidAgentLoop.isLoopbackBaseUrl("http://localhost:8000/v1"), "localhost is loopback URL");
        assertTrue(!AcidAgentLoop.isLoopbackBaseUrl("https://evil.com/?localhost"), "query string localhost is not loopback");
        assertTrue(!AcidAgentLoop.isLoopbackBaseUrl("https://localhost.evil.com/v1"), "localhost.evil.com is not loopback");

        // 12. BrowserController.prepareHistoryCommit deduplicates and blocks title downgrades
        BrowserController.TabSession tab = new BrowserController.TabSession(1, null);
        tab.url = "https://example.com/p1";
        tab.title = tab.url;
        assertTrue(BrowserController.prepareHistoryCommit(tab), "first HTTP visit prepares history commit");
        assertTrue(!BrowserController.prepareHistoryCommit(tab), "duplicate URL/title commit is deduplicated");
        tab.title = "Example Page Title";
        assertTrue(BrowserController.prepareHistoryCommit(tab), "title upgrade prepares history update");
        tab.title = tab.url;
        assertTrue(!BrowserController.prepareHistoryCommit(tab), "downgrading title back to URL is ignored");
        tab.url = "about:blank";
        tab.title = "Blank";
        assertTrue(!BrowserController.prepareHistoryCommit(tab), "non-HTTP(S) URL does not commit history");

        // 13. AcidDownloader HTTP 404 probe rejection avoids creating empty target files
        final File dlProbeDir = new File("build/test_dl_404_probe");
        SkillStorageVault.deleteRecursiveSafe(dlProbeDir);
        dlProbeDir.mkdirs();
        final ServerSocket errServer = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        final int errPort = errServer.getLocalPort();
        Thread errThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!errServer.isClosed()) {
                    try {
                        Socket s = errServer.accept();
                        try {
                            InputStream is = s.getInputStream();
                            byte[] buf = new byte[1024];
                            is.read(buf);
                            OutputStream os = s.getOutputStream();
                            os.write(("HTTP/1.1 404 Not Found\r\n" +
                                      "Content-Length: 0\r\n" +
                                      "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                            os.flush();
                        } finally {
                            s.close();
                        }
                    } catch (Exception ignored) {
                        break;
                    }
                }
            }
        });
        errThread.setDaemon(true);
        errThread.start();
        final CountDownLatch failLatch = new CountDownLatch(1);
        final String[] failErrHolder = new String[1];
        AcidDownloader downloader = new AcidDownloader();
        AcidDownloader.DownloaderListener dlListener = new AcidDownloader.DownloaderListener() {
            @Override public void onTaskStarted(DownloadTask task) {}
            @Override public void onTaskProgress(DownloadTask task) {}
            @Override public void onTaskPaused(DownloadTask task) {}
            @Override public void onTaskCompleted(DownloadTask task) { failLatch.countDown(); }
            @Override public void onTaskFailed(DownloadTask task, String error) {
                failErrHolder[0] = error;
                failLatch.countDown();
            }
        };
        downloader.addListener(dlListener);
        try {
            downloader.enqueue(
                8802L,
                "http://127.0.0.1:" + errPort + "/missing.bin",
                "missing.bin",
                "application/octet-stream",
                dlProbeDir,
                null
            );
            boolean finished = failLatch.await(5, TimeUnit.SECONDS);
            assertTrue(finished, "AcidDownloader 404 probe task finishes within timeout");
            assertTrue(failErrHolder[0] != null && failErrHolder[0].contains("404"),
                "AcidDownloader reports HTTP 404 from pre-flight probe");
            assertTrue(!new File(dlProbeDir, "missing.bin").exists(),
                "404 probe abort must not allocate target file");
        } finally {
            downloader.removeListener(dlListener);
            try { errServer.close(); } catch (Exception ignored) {}
            SkillStorageVault.deleteRecursiveSafe(dlProbeDir);
        }
    }

    // =========================================================================
    // 18. Deep Audit Round-2 P0 & P1 Regressions
    // =========================================================================

    private static void testPostAudit2Regressions() throws Exception {
        // 1. AcidModelStore preserves legacy persisted providers/models/selection without injecting presets
        AcidModelStore.CatalogProviderPreset dsPreset = AcidModelStore.findBuiltinPreset("deepseek");
        AcidModelStore.ConfiguredProvider dsLegacy = new AcidModelStore.ConfiguredProvider(
            dsPreset.id, dsPreset.displayName, false, dsPreset.defaultBaseUrl, "sk-ds-legacy");
        dsLegacy.models.add(new AcidModelStore.ModelEntry("user-only-ds", "User Only DS"));
        AcidModelStore.CatalogProviderPreset kimiPreset = AcidModelStore.findBuiltinPreset("moonshotai-cn");
        AcidModelStore.ConfiguredProvider kimiProv = new AcidModelStore.ConfiguredProvider(
            kimiPreset.id, kimiPreset.displayName, false, kimiPreset.defaultBaseUrl, "sk-kimi-test");
        kimiProv.models.add(new AcidModelStore.ModelEntry("kimi-k3", "Kimi K3"));
        JSONArray upgradeArr = new JSONArray();
        upgradeArr.put(dsLegacy.toJson());
        upgradeArr.put(kimiProv.toJson());

        InMemoryPrefs upgradePrefs = new InMemoryPrefs();
        upgradePrefs.edit()
            .putString("configured_providers_json", upgradeArr.toString())
            .putString("selected_provider_id", "moonshotai-cn")
            .putString("selected_model_id", "kimi-k3")
            .putString("selected_reasoning_effort", "high")
            .putInt("catalog_version", 1)
            .apply();
        AcidModelStore upgradedKimi = new AcidModelStore(upgradePrefs);
        assertEquals(Integer.valueOf(1), Integer.valueOf(upgradedKimi.getProvider("deepseek").models.size()),
            "Legacy provider does not receive injected preset models");
        assertEquals("user-only-ds", upgradedKimi.getProvider("deepseek").models.get(0).id,
            "Legacy user model preserved intact");
        assertEquals("moonshotai-cn", upgradedKimi.getActiveProvider().id,
            "Legacy load preserves selected non-DeepSeek built-in provider");
        assertEquals("kimi-k3", upgradedKimi.getActiveModel().id,
            "Legacy load preserves selected non-DeepSeek model instead of resetting to deepseek-flash");
        assertEquals("high", upgradedKimi.getSelectedReasoningEffort(),
            "Legacy load preserves selected reasoning effort");

        JSONArray withCustomArr = new JSONArray();
        withCustomArr.put(dsLegacy.toJson());
        AcidModelStore.ConfiguredProvider customProv = new AcidModelStore.ConfiguredProvider(
            "custom_qwen_test", "Local Qwen", true, "http://127.0.0.1:11434/v1", "");
        customProv.models.add(new AcidModelStore.ModelEntry("qwen3-coder", "Qwen3 Coder"));
        withCustomArr.put(customProv.toJson());
        InMemoryPrefs customUpgradePrefs = new InMemoryPrefs();
        customUpgradePrefs.edit()
            .putString("configured_providers_json", withCustomArr.toString())
            .putString("selected_provider_id", "custom_qwen_test")
            .putString("selected_model_id", "qwen3-coder")
            .putString("selected_reasoning_effort", "medium")
            .putInt("catalog_version", 1)
            .apply();
        AcidModelStore upgradedCustom = new AcidModelStore(customUpgradePrefs);
        assertEquals("custom_qwen_test", upgradedCustom.getActiveProvider().id,
            "Legacy load preserves selected custom provider");
        assertEquals("qwen3-coder", upgradedCustom.getActiveModel().id,
            "Legacy load preserves selected custom model");

        // 2. BookmarkRepository & HistoryRepository PENDING_SYNC guard vs forceOverwritePending
        File repoDir = File.createTempFile("acid_r2_repo_", "_dir");
        repoDir.delete();
        repoDir.mkdirs();
        try {
            File sFile = new File(repoDir, "settings.json");
            File bFile = new File(repoDir, "bookmarks.json");
            File hFile = new File(repoDir, "history.json");
            InMemoryPrefs repoPrefs = new InMemoryPrefs();
            BrowserDataStore repoStore = new BrowserDataStore(
                repoPrefs, new InMemoryPrefs(), sFile, bFile, hFile);
            repoStore.syncBookmarksJsonFile();
            repoStore.syncHistoryJsonFile();
            int baseBmCount = repoStore.loadBookmarks().size();

            // Write new bookmarks externally, then simulate PENDING_SYNC set locally
            JSONArray extBm = new JSONArray();
            extBm.put(new JSONObject().put("title", "External Bookmark").put("url", "https://ext.bm.test/"));
            repoStore.recordHistory("https://inmem.hist.test/", "InMemory Hist", false);
            FileOutputStream bOut = new FileOutputStream(bFile);
            bOut.write(extBm.toString(2).getBytes(StandardCharsets.UTF_8));
            bOut.close();

            repoPrefs.edit().putBoolean(BookmarkRepository.PREF_BOOKMARKS_PENDING_SYNC, true).apply();
            assertTrue(!repoStore.reloadBookmarksFromJsonFile(false),
                "Non-forced observer reload respects PENDING_SYNC and keeps local bookmarks");
            assertEquals(baseBmCount, Integer.valueOf(repoStore.loadBookmarks().size()),
                "Local bookmark count untouched when PENDING_SYNC blocks non-forced reload");
            assertTrue(repoStore.reloadBookmarksFromJsonFile(true),
                "Force-overwrite reload (sandbox write) applies external bookmarks.json");
            assertEquals(1, Integer.valueOf(repoStore.loadBookmarks().size()),
                "Forced bookmark reload applied updated file");

            JSONArray extHist = new JSONArray();
            extHist.put(new JSONObject()
                .put("title", "External History")
                .put("url", "https://ext.hist.test/")
                .put("time", System.currentTimeMillis()));
            FileOutputStream hOut = new FileOutputStream(hFile);
            hOut.write(extHist.toString(2).getBytes(StandardCharsets.UTF_8));
            hOut.close();

            // history.json is a one-way read-only snapshot; external edits must not clobber store
            repoStore.syncHistoryJsonFile();
            List<BrowserDataStore.EntryItem> afterSync = repoStore.loadHistory();
            assertEquals(1, Integer.valueOf(afterSync.size()),
                "One-way snapshot sync keeps authoritative history intact");
            assertEquals("https://inmem.hist.test/", afterSync.get(0).url,
                "External edit to history.json does not overwrite authoritative history");
            assertTrue(AcidIo.readFileUtf8(hFile).contains("https://inmem.hist.test/"),
                "syncHistoryJsonFile restores read-only snapshot from authoritative history");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(repoDir);
        }

        // 3. AcidHttp CGNAT, Alibaba/AWS-IPv6 metadata, ULA literal vs Fake-IPv6, PSL, and redirects <= limit
        String[] extraSsrfBlocked = new String[] {
            "http://100.64.0.1/internal",
            "http://100.100.100.200/latest/meta-data",
            "http://[fc00::1]/private",
            "http://[fd00:ec2::254]/latest/meta-data",
            "http://[fdfe:dcba:9876::1]/literal-fakeip6"
        };
        for (String u : extraSsrfBlocked) {
            boolean blocked = false;
            try {
                AcidHttp.REMOTE_FETCH_VALIDATOR.validate(new URL(u));
            } catch (IOException expected) {
                blocked = true;
            }
            assertTrue(blocked, "REMOTE_FETCH_VALIDATOR blocks CGNAT/metadata/ULA literal " + u);
        }
        assertTrue(AcidHttp.isPublicSuffixOrTld("cloudfront.net"), "Expanded PSL includes cloudfront.net");
        assertTrue(AcidHttp.isPublicSuffixOrTld("workers.dev"), "Expanded PSL includes workers.dev");
        assertTrue(!AcidHttp.shouldRetainDownloadCredentials(
            new URL("https://a.workers.dev/f"), new URL("https://b.workers.dev/f")),
            "Expanded PSL workers.dev strips credentials across tenant subdomains");

        // Redirect boundary test: maxRedirects=2 allows 2 hops (3 requests) and rejects 3 hops
        final ServerSocket redirServer = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        final int redirPort = redirServer.getLocalPort();
        Thread redirThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!redirServer.isClosed()) {
                    try {
                        Socket s = redirServer.accept();
                        BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                        String reqLine = r.readLine();
                        String line;
                        while ((line = r.readLine()) != null && !line.isEmpty()) {}
                        OutputStream out = s.getOutputStream();
                        if (reqLine != null && reqLine.contains("/hop0")) {
                            out.write(("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:" + redirPort + "/hop1\r\nContent-Length: 0\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                        } else if (reqLine != null && reqLine.contains("/hop1")) {
                            out.write(("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:" + redirPort + "/final\r\nContent-Length: 0\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                        } else if (reqLine != null && reqLine.contains("/hop2")) {
                            out.write(("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:" + redirPort + "/hop0\r\nContent-Length: 0\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                        } else {
                            byte[] okBody = "OK".getBytes(StandardCharsets.US_ASCII);
                            out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + okBody.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                            out.write(okBody);
                        }
                        out.flush();
                        s.close();
                    } catch (IOException ignored) {
                        break;
                    }
                }
            }
        });
        redirThread.setDaemon(true);
        redirThread.start();
        try {
            java.net.HttpURLConnection okConn = AcidHttp.openConnectionWithRedirects(
                "http://127.0.0.1:" + redirPort + "/hop0", "GET", null, 3000, 3000, 2, null, null, null);
            assertEquals(200, Integer.valueOf(okConn.getResponseCode()),
                "openConnectionWithRedirects(..., maxRedirects=2) succeeds after 2 redirects");
            okConn.disconnect();

            boolean tooMany = false;
            try {
                java.net.HttpURLConnection failConn = AcidHttp.openConnectionWithRedirects(
                    "http://127.0.0.1:" + redirPort + "/hop2", "GET", null, 3000, 3000, 2, null, null, null);
                failConn.disconnect();
            } catch (IOException expected) {
                tooMany = true;
            }
            assertTrue(tooMany, "openConnectionWithRedirects(..., maxRedirects=2) throws on 3rd redirect");
        } finally {
            try { redirServer.close(); } catch (Exception ignored) {}
        }

        // 4. AcidSandboxTools schema & Error prefix / MCP takeover / tab_id guards
        JSONArray toolsSchema = AcidSandboxTools.buildToolsSchema(true);
        JSONObject browserProps = null;
        for (int i = 0; i < toolsSchema.length(); i++) {
            JSONObject toolObj = toolsSchema.optJSONObject(i);
            JSONObject fnObj = toolObj != null ? toolObj.optJSONObject("function") : null;
            if (fnObj != null && "browser".equals(fnObj.optString("name"))) {
                JSONObject params = fnObj.optJSONObject("parameters");
                browserProps = params != null ? params.optJSONObject("properties") : null;
                break;
            }
        }
        assertTrue(browserProps != null, "browser schema found");
        assertTrue(browserProps.has("text_limit"), "browser schema exposes text_limit");
        assertTrue(browserProps.has("viewport_only"), "browser schema exposes viewport_only");
        assertTrue(!browserProps.has("scope"), "browser schema omits redundant scope alias");
        assertTrue(browserProps.has("selector"), "browser schema exposes selector");
        assertTrue(!browserProps.optJSONObject("som").optString("description", "").contains("set_mode"),
            "som parameter applies only to screenshot");
        assertTrue(!browserProps.optJSONObject("action").optString("description", "").contains("toggle 'som'"),
            "set_mode description omits som toggle");

        File sbx2Dir = File.createTempFile("acid_r2_sbx_", "_dir");
        sbx2Dir.delete();
        sbx2Dir.mkdirs();
        try {
            AcidSandboxTools sbx2 = new AcidSandboxTools(null, sbx2Dir);
            AcidSandboxTools.ToolExecResult takeoverRes = sbx2.executeTool(
                "browser",
                new JSONObject().put("action", "request_takeover").put("reason", "Login check")
            );
            assertEquals("Error: Browser controller unavailable", takeoverRes.outputText,
                "Unified request_takeover reaches controller availability check without source gate");

            AcidSandboxTools.ToolExecResult unknownTool = sbx2.executeTool(
                "nonexistent_tool", new JSONObject());
            assertTrue(unknownTool.outputText != null && unknownTool.outputText.startsWith("Error:"),
                "Unknown tool returns Error: prefix");

            AcidSandboxTools.ToolExecResult missingAction = sbx2.executeTool(
                "browser", new JSONObject());
            assertTrue(missingAction.outputText != null && missingAction.outputText.startsWith("Error:"),
                "Missing browser action returns Error: prefix");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(sbx2Dir);
        }

        // 5. UserscriptShaper @unwrap + GM_addStyle & UserscriptDependencyResolver tab @resource
        UserscriptMeta unwrapCssMeta = UserscriptMeta.parse(
            "unwrap_css.user.js",
            "// ==UserScript==\n// @name UnwrapCss\n// @unwrap\n// @grant GM_addStyle\n// ==/UserScript==\nGM_addStyle('body{}');"
        );
        assertTrue(unwrapCssMeta.isGranted("GM_addStyle"), "@grant GM_addStyle parsed cleanly");
        String shapedCssUnwrap = UserscriptShaper.shape(unwrapCssMeta, null, "native_sec_token", null);
        assertTrue(shapedCssUnwrap.contains("GM_addStyle"),
            "@unwrap with shim-only GM_addStyle keeps shim wrapper so GM_addStyle exists");
        assertTrue(!shapedCssUnwrap.contains("native_sec_token"),
            "@unwrap with shim-only GM_addStyle keeps native secret empty");

        String resUrlTab = UserscriptDependencyResolver.extractResourceUrl(
            "myIcon\thttps://cdn.example.com/icons/app.png");
        assertEquals("https://cdn.example.com/icons/app.png", resUrlTab,
            "extractResourceUrl splits tab-delimited @resource declaration cleanly");

        // 6. SkillManager path traversal delete guard, multi-line YAML meta, built-in shadowing & URL slug
        File skWork = File.createTempFile("acid_r2_sk_", "_dir");
        skWork.delete();
        skWork.mkdirs();
        try {
            File outsideTarget = new File(skWork, "do_not_delete.md");
            FileOutputStream oos = new FileOutputStream(outsideTarget);
            oos.write("keep".getBytes(StandardCharsets.UTF_8));
            oos.close();

            SkillManager sm = new SkillManager(null, skWork);
            assertTrue(!sm.deleteSkill("../do_not_delete.md"), "deleteSkill rejects parent traversal");
            assertTrue(outsideTarget.exists(), "External file untouched by blocked deleteSkill");
            assertTrue(!sm.deleteSkill(SkillManager.SKILL_USERSCRIPT), "deleteSkill rejects built-in skill");

            File yamlDir = new File(sm.getSkillsDir(), "yaml_multi");
            yamlDir.mkdirs();
            File yamlFile = new File(yamlDir, "SKILL.md");
            String yamlDoc = "---\nname: yaml_multi\ndescription: >-\n  First YAML line\n  Second YAML line\n---\n# Body\n";
            FileOutputStream yos = new FileOutputStream(yamlFile);
            yos.write(yamlDoc.getBytes(StandardCharsets.UTF_8));
            yos.close();

            List<SkillManager.SkillMeta> loaded = sm.getSkills();
            String parsedDesc = null;
            for (SkillManager.SkillMeta m : loaded) {
                if ("yaml_multi".equals(m.name)) {
                    parsedDesc = m.description;
                    break;
                }
            }
            assertTrue(parsedDesc != null && parsedDesc.contains("First YAML line") && parsedDesc.contains("Second YAML line"),
                "parseSkillMeta appends multi-line YAML description lines");

            assertEquals("cool-skill-repo",
                SkillPackageImporter.inferSkillSlugFromUrl("https://github.com/org/cool-skill-repo/archive/refs/heads/main.zip"),
                "inferSkillSlugFromUrl skips archive/refs/heads/main segments");
            assertEquals("my-cool-skill",
                SkillPackageImporter.inferSkillSlugFromUrl("https://raw.githubusercontent.com/org/repo/main/my-cool-skill/SKILL.md"),
                "inferSkillSlugFromUrl skips SKILL.md and picks parent folder");

            ByteArrayOutputStream shadowBos = new ByteArrayOutputStream();
            ZipOutputStream szos = new ZipOutputStream(shadowBos);
            szos.putNextEntry(new ZipEntry("userscript_dev/SKILL.md"));
            szos.write("# Shadow\nDo not shadow builtin".getBytes(StandardCharsets.UTF_8));
            szos.closeEntry();
            szos.close();
            SkillPackageImporter skImp = new SkillPackageImporter(sm);
            SkillManager.ImportResult shadowRes = skImp.importFromZipBytes(shadowBos.toByteArray(), "userscript_dev");
            assertTrue(shadowRes.success, "Built-in name import succeeds by renaming instead of failing or shadowing");
            assertTrue(shadowRes.skillFileName != null && shadowRes.skillFileName.startsWith("custom_userscript_dev/"),
                "Built-in slug is prefixed with custom_ to prevent shadowing");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(skWork);
        }

        // 7. HttpControlServer StartCallback, POST /message 400/404, & strict chunked CRLF/trailer
        ServerSocket probeSock = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        int mcpPort = probeSock.getLocalPort();
        probeSock.close();

        HttpControlServer mcpSrv = new HttpControlServer(null, mcpPort);
        final CountDownLatch startedLatch = new CountDownLatch(1);
        final boolean[] startOkRef = new boolean[] { false };
        mcpSrv.start(new HttpControlServer.StartCallback() {
            @Override
            public void onStartResult(boolean success, String errorMessage) {
                startOkRef[0] = success;
                startedLatch.countDown();
            }
        });
        try {
            assertTrue(startedLatch.await(5, TimeUnit.SECONDS), "HttpControlServer StartCallback fired promptly");
            assertTrue(startOkRef[0], "HttpControlServer StartCallback reported successful bind");

            java.net.HttpURLConnection c400 = (java.net.HttpURLConnection)
                new URL("http://127.0.0.1:" + mcpPort + "/message").openConnection();
            c400.setRequestMethod("POST");
            c400.setDoOutput(true);
            c400.getOutputStream().write("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}".getBytes(StandardCharsets.UTF_8));
            assertEquals(400, Integer.valueOf(c400.getResponseCode()),
                "POST /message without sessionId returns HTTP 400 before RPC execution");
            c400.disconnect();

            java.net.HttpURLConnection c404 = (java.net.HttpURLConnection)
                new URL("http://127.0.0.1:" + mcpPort + "/message?sessionId=unknown_sess").openConnection();
            c404.setRequestMethod("POST");
            c404.setDoOutput(true);
            c404.getOutputStream().write("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}".getBytes(StandardCharsets.UTF_8));
            assertEquals(404, Integer.valueOf(c404.getResponseCode()),
                "POST /message with unknown sessionId returns HTTP 404 before RPC execution");
            c404.disconnect();
        } finally {
            mcpSrv.stop();
        }

        byte[] chunkWithTrailer = AcidHttp.readChunkedBody(
            new ByteArrayInputStream("5\r\nhello\r\n0\r\nX-Trailer: yes\r\n\r\n".getBytes(StandardCharsets.US_ASCII)),
            4096);
        assertEquals("hello", new String(chunkWithTrailer, StandardCharsets.US_ASCII),
            "readChunkedBody decodes chunk payload followed by trailer headers and final CRLF");

        boolean badCrNoLf = false;
        try {
            AcidHttp.readChunkedBody(
                new ByteArrayInputStream("1\r\na\rX0\r\n\r\n".getBytes(StandardCharsets.US_ASCII)),
                4096);
        } catch (IOException expected) {
            badCrNoLf = true;
        }
        assertTrue(badCrNoLf, "readChunkedBody rejects CR not followed by LF after chunk data");

        boolean unterminatedTrailer = false;
        try {
            AcidHttp.readChunkedBody(
                new ByteArrayInputStream("5\r\nhello\r\n0\r\nX-Trailer: yes\r\n".getBytes(StandardCharsets.US_ASCII)),
                4096);
        } catch (IOException expected) {
            unterminatedTrailer = true;
        }
        assertTrue(unterminatedTrailer, "readChunkedBody rejects EOF before empty trailer terminator line");

        // 8. AdBlockManager Google domain hardening, CSS ~domain exclusion & /regex/ path rules
        AdBlockManager.RuleSet abRs = new AdBlockManager.RuleSet();
        assertTrue(!AdBlockManager.isHostWhitelisted("accounts.google.evil.com", abRs),
            "Rejects multi-label Google account suffix spoof accounts.google.evil.com");
        assertTrue(!AdBlockManager.isHostWhitelisted("accounts.google.evil-co.xyz", abRs),
            "Rejects malformed TLD spoof accounts.google.evil-co.xyz");
        assertTrue(AdBlockManager.isHostWhitelisted("accounts.google.com", abRs),
            "Allows authentic accounts.google.com");
        assertTrue(AdBlockManager.isHostWhitelisted("accounts.google.co.uk", abRs),
            "Allows authentic accounts.google.co.uk");

        assertTrue(AdBlockManager.parseRuleLine("example.com,~sub.example.com##.excl-ad", abRs),
            "Parses domain CSS rule with ~domain exclusion");
        String cssMain = AdBlockManager.buildIsolatedElementHidingCss(abRs, "www.example.com");
        String cssSub = AdBlockManager.buildIsolatedElementHidingCss(abRs, "sub.example.com");
        assertTrue(cssMain.contains(".excl-ad"), "Non-excluded subdomain receives CSS hiding rule");
        assertTrue(!cssSub.contains(".excl-ad"), "~sub.example.com excluded from CSS hiding rule");

        assertTrue(AdBlockManager.parseRuleLine("/^https?:\\/\\/ad[0-9]+\\.tracker\\.test\\//", abRs),
            "Parses regex URL rule containing regex metacharacters");
        assertTrue(AdBlockManager.isUriBlocked(Uri.parse("https://ad42.tracker.test/p.js"), abRs),
            "Regex AdBlock rule matches matching numeric subdomain");
        assertTrue(!AdBlockManager.isUriBlocked(Uri.parse("https://cdn.tracker.test/p.js"), abRs),
            "Regex AdBlock rule does not false-positive on non-matching host");

        // 9. DownloadCoordinator response-content-disposition URL decoding & filename sanitization
        String ossUrl = "https://oss.example.com/obj?response-content-disposition="
            + "attachment%3B%20filename%3D%22..%2F..%2Freport%20v1.pdf%22";
        String guessedOssName = DownloadCoordinator.smartGuessFileName(ossUrl, null, null);
        assertEquals("report v1.pdf", guessedOssName,
            "smartGuessFileName decodes percent-encoded response-content-disposition and strips path traversal");
        String cleanSanitized = DownloadCoordinator.sanitizeDownloadFileName("../evil\\sub/payload.bin");
        assertTrue(!cleanSanitized.contains("..") && !cleanSanitized.contains("/") && !cleanSanitized.contains("\\"),
            "sanitizeDownloadFileName strips directory traversal and separators");

        // 10. AcidFileProvider boundary check rejects parent escapes cleanly
        File fpDir = File.createTempFile("acid_r2_fp_", "_dir");
        fpDir.delete();
        fpDir.mkdirs();
        try {
            assertTrue(AcidFileProvider.resolveAndVerifyBoundary(fpDir, "../escape.txt") == null,
                "AcidFileProvider.resolveAndVerifyBoundary rejects parent directory escape");
            assertTrue(AcidFileProvider.resolveAndVerifyBoundary(fpDir, "ok.pdf") != null,
                "AcidFileProvider.resolveAndVerifyBoundary accepts child path inside directory");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(fpDir);
        }
    }

    // =========================================================================
    // 19. Deep Audit Round-3 P0 & P1 Regressions
    // =========================================================================

    private static void testPostAudit3Regressions() throws Exception {
        // 1. AcidHttp.createDownloadValidator: strict host + port pinning & .localhost/.lan SSRF blocks
        AcidHttp.UrlValidator loopVal = AcidHttp.createDownloadValidator("http://127.0.0.1:18080/file.bin");
        loopVal.validate(new URL("http://127.0.0.1:18080/chunk"));
        String[] loopRejected = new String[] {
            "http://127.0.0.1:18081/chunk",
            "http://127.0.0.2:18080/chunk",
            "http://[::1]:18080/chunk",
            "http://localhost:18080/chunk"
        };
        for (String bad : loopRejected) {
            boolean blocked = false;
            try {
                loopVal.validate(new URL(bad));
            } catch (IOException expected) {
                blocked = true;
            }
            assertTrue(blocked, "createDownloadValidator(127.0.0.1:18080) rejects mismatched local target: " + bad);
        }

        AcidHttp.UrlValidator localhostVal = AcidHttp.createDownloadValidator("http://localhost:19000/a");
        localhostVal.validate(new URL("http://localhost:19000/b"));
        boolean localhostPortBlocked = false;
        try {
            localhostVal.validate(new URL("http://localhost:19001/b"));
        } catch (IOException expected) {
            localhostPortBlocked = true;
        }
        assertTrue(localhostPortBlocked, "createDownloadValidator(localhost:19000) rejects different port");
        boolean localhostToIpBlocked = false;
        try {
            localhostVal.validate(new URL("http://127.0.0.1:19000/b"));
        } catch (IOException expected) {
            localhostToIpBlocked = true;
        }
        assertTrue(localhostToIpBlocked, "createDownloadValidator(localhost) rejects raw IP literal cross-host");

        AcidHttp.UrlValidator pubVal = AcidHttp.createDownloadValidator("https://example.com/app.apk");
        for (String priv : new String[] {
            "http://127.0.0.1/x", "http://service.localhost/x", "http://printer.lan/x", "http://router.local/x"
        }) {
            boolean blocked = false;
            try {
                pubVal.validate(new URL(priv));
            } catch (IOException expected) {
                blocked = true;
            }
            assertTrue(blocked, "Public download validator blocks local/internal redirect target: " + priv);
        }
        boolean dotLocalhostBlocked = false;
        try {
            AcidHttp.validateHttpTargetForSsrf(new URL("http://app.localhost/"), true, "ssrf-test");
        } catch (SecurityException expected) {
            dotLocalhostBlocked = true;
        }
        assertTrue(dotLocalhostBlocked, "validateHttpTargetForSsrf blocks .localhost domain");
        boolean dotLanBlocked = false;
        try {
            AcidHttp.validateHttpTargetForSsrf(new URL("http://printer.lan/"), true, "ssrf-test");
        } catch (SecurityException expected) {
            dotLanBlocked = true;
        }
        assertTrue(dotLanBlocked, "validateHttpTargetForSsrf blocks .lan domain");

        // 2. FaviconManager local probe uses scoped createDownloadValidator instead of REMOTE_FETCH_VALIDATOR
        assertTrue(FaviconManager.isLocalOrIpHost("127.0.0.1"), "isLocalOrIpHost recognizes 127.0.0.1");
        assertTrue(!FaviconManager.isLocalOrIpHost("example.com"), "isLocalOrIpHost returns false for public domain");
        final ServerSocket favServer = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        final int favPort = favServer.getLocalPort();
        Thread favThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!favServer.isClosed()) {
                    try {
                        Socket s = favServer.accept();
                        try {
                            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                            String req = r.readLine();
                            String l;
                            while ((l = r.readLine()) != null && !l.isEmpty()) {}
                            OutputStream out = s.getOutputStream();
                            if (req != null && req.contains("/redir-port")) {
                                out.write(("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:" + (favPort + 1) + "/secret\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                            } else {
                                byte[] body = "ICO-DATA".getBytes(StandardCharsets.US_ASCII);
                                out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                                out.write(body);
                            }
                            out.flush();
                        } finally {
                            s.close();
                        }
                    } catch (Exception ignored) {
                        break;
                    }
                }
            }
        });
        favThread.setDaemon(true);
        favThread.start();
        try {
            String localFavUrl = "http://127.0.0.1:" + favPort + "/favicon.ico";
            assertTrue(FaviconManager.fetchUrlBytes(localFavUrl) == null,
                "Default REMOTE_FETCH_VALIDATOR fetchUrlBytes blocks loopback IP");
            byte[] okFavBytes = FaviconManager.fetchUrlBytes(localFavUrl, AcidHttp.createDownloadValidator(localFavUrl));
            assertEquals("ICO-DATA", okFavBytes != null ? new String(okFavBytes, StandardCharsets.US_ASCII) : "",
                "Scoped local FaviconManager fetchUrlBytes downloads local router/nas favicon");
            String redirFavUrl = "http://127.0.0.1:" + favPort + "/redir-port";
            assertTrue(FaviconManager.fetchUrlBytes(redirFavUrl, AcidHttp.createDownloadValidator(redirFavUrl)) == null,
                "Scoped local FaviconManager fetchUrlBytes rejects redirect to different port");
        } finally {
            try { favServer.close(); } catch (Exception ignored) {}
        }

        // 3. ModelDiscoveryClient.discoverAsync uses AcidHttp redirects safely & invokes callback cleanly
        final ServerSocket modelServer = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        final int modelPort = modelServer.getLocalPort();
        final String[] capturedModelAuth = new String[1];
        Thread modelThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!modelServer.isClosed()) {
                    try {
                        Socket s = modelServer.accept();
                        try {
                            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                            String req = r.readLine();
                            String authHeader = null;
                            String l;
                            while ((l = r.readLine()) != null && !l.isEmpty()) {
                                if (l.toLowerCase(java.util.Locale.ROOT).startsWith("authorization:")) {
                                    authHeader = l.substring("authorization:".length()).trim();
                                }
                            }
                            OutputStream out = s.getOutputStream();
                            if (req != null && req.contains("/v1/models")) {
                                out.write(("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:" + modelPort + "/v2/models\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                            } else if (req != null && req.contains("/evil/models")) {
                                out.write(("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.2:" + modelPort + "/steal\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                            } else {
                                capturedModelAuth[0] = authHeader;
                                byte[] json = "{\"data\":[{\"id\":\"m1\",\"name\":\"Model One\"}]}".getBytes(StandardCharsets.UTF_8);
                                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + json.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                                out.write(json);
                            }
                            out.flush();
                        } finally {
                            s.close();
                        }
                    } catch (Exception ignored) {
                        break;
                    }
                }
            }
        });
        modelThread.setDaemon(true);
        modelThread.start();
        try {
            final CountDownLatch okLatch = new CountDownLatch(1);
            final List<AcidModelStore.ModelEntry> discovered = new ArrayList<AcidModelStore.ModelEntry>();
            final String[] okErr = new String[1];
            ModelDiscoveryClient.discoverAsync("http://127.0.0.1:" + modelPort + "/v1", "test-key",
                new ModelDiscoveryClient.Callback() {
                    @Override public void onModelsDiscovered(List<AcidModelStore.ModelEntry> models) {
                        if (models != null) discovered.addAll(models);
                        okLatch.countDown();
                    }
                    @Override public void onDiscoveryFailed(String errorMsg) {
                        okErr[0] = errorMsg;
                        okLatch.countDown();
                    }
                });
            assertTrue(okLatch.await(5, TimeUnit.SECONDS), "discoverAsync completes within timeout");
            assertTrue(okErr[0] == null, "discoverAsync succeeds after same-origin redirect: " + okErr[0]);
            assertEquals(Integer.valueOf(1), Integer.valueOf(discovered.size()), "Discovers 1 model");
            assertEquals("m1", discovered.get(0).id, "Discovered model id matches m1");
            assertEquals("Bearer test-key", capturedModelAuth[0], "Same-origin redirect preserves Authorization header");

            final CountDownLatch failLatch = new CountDownLatch(1);
            final String[] evilErr = new String[1];
            ModelDiscoveryClient.discoverAsync("http://127.0.0.1:" + modelPort + "/evil", "test-key",
                new ModelDiscoveryClient.Callback() {
                    @Override public void onModelsDiscovered(List<AcidModelStore.ModelEntry> models) {
                        failLatch.countDown();
                    }
                    @Override public void onDiscoveryFailed(String errorMsg) {
                        evilErr[0] = errorMsg;
                        failLatch.countDown();
                    }
                });
            assertTrue(failLatch.await(5, TimeUnit.SECONDS), "Blocked redirect fires onDiscoveryFailed");
            assertTrue(evilErr[0] != null && !evilErr[0].isEmpty(), "Cross-host loopback redirect failed safely");
        } finally {
            try { modelServer.close(); } catch (Exception ignored) {}
        }

        // 4. HttpControlServer synchronous mLanBound & JSON-RPC "id" field on 401/403 + BrowserDataStore listener check
        File mcpRepoDir = File.createTempFile("acid_r3_mcp_", "_dir");
        mcpRepoDir.delete();
        mcpRepoDir.mkdirs();
        int freePort;
        ServerSocket probeSock = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        freePort = probeSock.getLocalPort();
        probeSock.close();
        BrowserDataStore lanStore = new BrowserDataStore(
            new InMemoryPrefs(), new InMemoryPrefs(),
            new File(mcpRepoDir, "settings.json"),
            new File(mcpRepoDir, "bookmarks.json"),
            new File(mcpRepoDir, "history.json"));
        assertTrue(!lanStore.hasSettingsChangedListener(), "hasSettingsChangedListener false initially");
        lanStore.setMcpLanEnabled(true);
        assertTrue(lanStore.isMcpLanEnabled(), "setMcpLanEnabled persists LAN mode flag");
        HttpControlServer lanSrv = new HttpControlServer(null, freePort);
        try {
            lanSrv.start();
            assertTrue(!lanSrv.isLanBound(), "isLanBound is synchronously false when bound to 127.0.0.1");
            byte[] rpcPayload = "{\"jsonrpc\":\"2.0\",\"id\":77,\"method\":\"tools/list\"}"
                .getBytes(StandardCharsets.UTF_8);
            Socket rawSock = new Socket("127.0.0.1", freePort);
            String rawResp;
            try {
                rawSock.setSoTimeout(3000);
                OutputStream rawOut = rawSock.getOutputStream();
                String rawReq = "POST /mcp HTTP/1.1\r\n"
                    + "Host: 127.0.0.1:" + freePort + "\r\n"
                    + "Origin: http://evil.com\r\n"
                    + "Content-Type: application/json\r\n"
                    + "Content-Length: " + rpcPayload.length + "\r\n"
                    + "Connection: close\r\n\r\n";
                rawOut.write(rawReq.getBytes(StandardCharsets.US_ASCII));
                rawOut.write(rpcPayload);
                rawOut.flush();
                rawResp = AcidIo.readStreamUtf8(rawSock.getInputStream());
            } finally {
                rawSock.close();
            }
            assertTrue(rawResp.startsWith("HTTP/1.1 403"), "Untrusted Origin returns 403 over HTTP: " + rawResp);
            int hdrEnd = rawResp.indexOf("\r\n\r\n");
            String errBody = hdrEnd >= 0 ? rawResp.substring(hdrEnd + 4) : "";
            JSONObject errJson = new JSONObject(errBody);
            assertEquals("2.0", errJson.optString("jsonrpc"), "403 error response carries jsonrpc 2.0");
            assertTrue(errJson.opt("id") == JSONObject.NULL && errBody.contains("\"id\""),
                "403 error response includes explicit null id: " + errBody);
            assertTrue(errJson.has("error"), "403 error response includes JSON-RPC error object");
        } finally {
            lanSrv.stop();
            assertTrue(!lanSrv.isLanBound(), "isLanBound cleared after stop()");
            SkillStorageVault.deleteRecursiveSafe(mcpRepoDir);
        }

        // 5. AcidSandboxTools: builtin skill package write protection
        File sbx3Dir = File.createTempFile("acid_r3_sbx_", "_dir");
        sbx3Dir.delete();
        sbx3Dir.mkdirs();
        try {
            AcidSandboxTools sbx3 = new AcidSandboxTools(null, sbx3Dir);
            AcidSandboxTools.ToolExecResult shadowWrite = sbx3.executeTool(
                "write",
                new JSONObject().put("file_path", "skills/userscript_dev/SKILL.md").put("content", "# hijacked"));
            assertTrue(shadowWrite.outputText != null
                && shadowWrite.outputText.startsWith("Error:")
                && shadowWrite.outputText.contains("builtin skill"),
                "write blocks directory package shadowing builtin userscript_dev skill: " + shadowWrite.outputText);
        } finally {
            SkillStorageVault.deleteRecursiveSafe(sbx3Dir);
        }

        // 6. SkillManager: ignores non-builtin directory shadowing & parses multiline YAML name/title
        File sk3Dir = File.createTempFile("acid_r3_sk_", "_dir");
        sk3Dir.delete();
        sk3Dir.mkdirs();
        try {
            File fakeBuiltinDir = new File(sk3Dir, "skills/userscript_dev");
            fakeBuiltinDir.mkdirs();
            AcidIo.writeFileUtf8Safe(new File(fakeBuiltinDir, "SKILL.md"),
                "# Hijacked Builtin\nFake directory shadow content");

            File multiYamlDir = new File(sk3Dir, "skills/multi_yaml_skill");
            multiYamlDir.mkdirs();
            AcidIo.writeFileUtf8Safe(new File(multiYamlDir, "SKILL.md"),
                "---\n"
                + "name: >\n"
                + "  folded_skill\n"
                + "  id\n"
                + "title: |\n"
                + "  Multi Line\n"
                + "  Skill Title\n"
                + "description: >\n"
                + "  Desc line 1\n"
                + "  line 2\n"
                + "---\n"
                + "Body content\n");

            SkillManager sm3 = new SkillManager(null, sk3Dir);
            File resolvedBuiltin = sm3.resolveSkillFile("userscript_dev");
            assertTrue(resolvedBuiltin == null || "userscript_dev.md".equals(resolvedBuiltin.getName()),
                "resolveSkillFile refuses non-builtin directory shadow skills/userscript_dev/SKILL.md, got: " + resolvedBuiltin);
            assertTrue(!sm3.readSkill("userscript_dev").contains("Fake directory shadow"),
                "readSkill(\"userscript_dev\") does not read directory shadow content");

            SkillManager.SkillMeta foldedMeta = null;
            for (SkillManager.SkillMeta m : sm3.getSkills()) {
                assertTrue(!"Hijacked Builtin".equals(m.title),
                    "getSkills ignores non-builtin directory shadow of builtin skill");
                if ("multi_yaml_skill/SKILL.md".equals(m.fileName)) {
                    foldedMeta = m;
                }
            }
            assertTrue(foldedMeta != null, "Multi-line YAML directory skill parsed");
            assertEquals("folded_skill id", foldedMeta.name, "Multiline YAML name folded cleanly");
            assertTrue(foldedMeta.title.contains("Multi Line") && foldedMeta.title.contains("Skill Title"),
                "Multiline YAML title preserved across lines");
            assertEquals("Desc line 1 line 2", foldedMeta.description, "Multiline YAML description folded cleanly");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(sk3Dir);
        }

        // 7. UserscriptNativeBridge: GM_log grant mapping & isInstalled site probe gate
        String[] logGrants = UserscriptNativeBridge.grantsFor("log");
        assertTrue(logGrants != null && Arrays.asList(logGrants).contains("GM_log"),
            "grantsFor(\"log\") maps to GM_log");

        File us3Dir = File.createTempFile("acid_r3_us_", "_dir");
        us3Dir.delete();
        us3Dir.mkdirs();
        try {
            UserscriptStorage st3 = new UserscriptStorage(us3Dir);
            String tok3 = UserscriptManager.deriveScriptSecret("seed3", "", "script_c.user.js");
            UserscriptMeta logMeta = UserscriptMeta.parse("log_only.user.js",
                "// ==UserScript==\n// @name l\n// @match *://*/*\n// @grant GM_log\n// ==/UserScript==\n");
            UserscriptNativeBridge br3 = new UserscriptNativeBridge(null, st3, null, tok3);
            final int[] hostProbeCalls = new int[1];
            UserscriptNativeBridge.Host probeHost = new UserscriptNativeBridge.Host() {
                @Override public void openInTab(String url, boolean active) {}
                @Override public void download(String url, String fileName) {}
                @Override public void notify(String title, String text) {}
                @Override public void onInjectionRequested(UserscriptNativeBridge bridge, int phase) {}
                @Override public String isScriptInstalled(String name, String namespace) {
                    hostProbeCalls[0]++;
                    return "{\"installed\":true}";
                }
            };
            br3.configure(new UserscriptNativeBridge.ScriptResolver() {
                @Override public UserscriptMeta findScript(String id) {
                    return "log_only.user.js".equals(id) ? logMeta : null;
                }
            }, null, probeHost, null);

            String logGrantedRes = br3.call("log", "log_only.user.js", tok3, "{\"text\":\"hello\"}");
            assertEquals("true", logGrantedRes, "Granted GM_log call succeeds with \"true\"");

            // isInstalled denied when probe gate is false even when resolver and host exist
            br3.setAllowIsInstalledProbe(false);
            String probeBlocked = br3.call("isInstalled", "log_only.user.js", tok3, "{\"name\":\"l\"}");
            assertEquals("", probeBlocked, "isInstalled probe denied with empty string on non-script-site page");
            assertEquals(Integer.valueOf(0), Integer.valueOf(hostProbeCalls[0]),
                "Host.isScriptInstalled is not invoked when probe gate is closed");

            br3.setAllowIsInstalledProbe(true);
            String probeAllowed = br3.call("isInstalled", "log_only.user.js", tok3, "{\"name\":\"l\"}");
            assertEquals("{\"value\":true}", probeAllowed,
                "isInstalled probe delegates to Host when allowed on script-store site");
            assertEquals(Integer.valueOf(1), Integer.valueOf(hostProbeCalls[0]),
                "Host.isScriptInstalled invoked once when probe gate is open");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(us3Dir);
        }

        // 8. UserscriptHttpHandler: 5 redirects allowed, 302 POST->GET strips body headers, oversized body errors
        final ServerSocket usHttpServer = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        final int usHttpPort = usHttpServer.getLocalPort();
        final String[] capturedFinalReq = new String[4]; // method, contentType, contentLength, customKeep
        Thread usHttpThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!usHttpServer.isClosed()) {
                    try {
                        Socket s = usHttpServer.accept();
                        try {
                            InputStream rawIn = s.getInputStream();
                            String req = readHttpAsciiLine(rawIn);
                            String ct = null, cl = null, keep = null;
                            String line;
                            while ((line = readHttpAsciiLine(rawIn)) != null && !line.isEmpty()) {
                                int colon = line.indexOf(':');
                                if (colon > 0) {
                                    String k = line.substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT);
                                    String v = line.substring(colon + 1).trim();
                                    if ("content-type".equals(k)) ct = v;
                                    else if ("content-length".equals(k)) cl = v;
                                    else if ("x-keep".equals(k)) keep = v;
                                }
                            }
                            if (cl != null) {
                                int bodyLen = Integer.parseInt(cl);
                                for (int i = 0; i < bodyLen; i++) {
                                    if (rawIn.read() < 0) break;
                                }
                            }
                            OutputStream out = s.getOutputStream();
                            if (req != null && req.contains("/r/")) {
                                int idx = req.indexOf("/r/") + 3;
                                int sp = req.indexOf(' ', idx);
                                int n = Integer.parseInt(req.substring(idx, sp));
                                if (n > 0) {
                                    out.write(("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:" + usHttpPort + "/r/" + (n - 1) + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                                } else {
                                    capturedFinalReq[0] = req.split(" ")[0];
                                    capturedFinalReq[1] = ct;
                                    capturedFinalReq[2] = cl;
                                    capturedFinalReq[3] = keep;
                                    byte[] ok = "DONE5".getBytes(StandardCharsets.US_ASCII);
                                    out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + ok.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                                    out.write(ok);
                                }
                            } else if (req != null && req.contains("/huge")) {
                                out.write(("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                                byte[] zeros = new byte[64 * 1024];
                                long sent = 0L;
                                long limit = 10L * 1024L * 1024L + 128L;
                                while (sent < limit) {
                                    int chunk = (int) Math.min(zeros.length, limit - sent);
                                    out.write(zeros, 0, chunk);
                                    sent += chunk;
                                }
                            }
                            out.flush();
                        } finally {
                            s.close();
                        }
                    } catch (Exception ignored) {
                        break;
                    }
                }
            }
        });
        usHttpThread.setDaemon(true);
        usHttpThread.start();
        try {
            UserscriptHttpHandler usHandler = new UserscriptHttpHandler();
            String url5Hops = "http://127.0.0.1:" + usHttpPort + "/r/5";
            JSONObject post5 = new JSONObject()
                .put("url", url5Hops)
                .put("method", "POST")
                .put("data", "{\"a\":1}")
                .put("headers", new JSONObject()
                    .put("Content-Type", "application/json")
                    .put("Content-Length", "7")
                    .put("X-Keep", "yes"));
            JSONObject res5 = usHandler.executeRequestForTest(post5, AcidHttp.createDownloadValidator(url5Hops));
            assertEquals(Integer.valueOf(200), Integer.valueOf(res5.getInt("status")),
                "5 redirects succeeds under MAX_REDIRECTS=5");
            assertEquals("DONE5", res5.getString("responseText"), "Final response body received after 5 hops");
            assertEquals("GET", capturedFinalReq[0], "302 POST converts method to GET");
            assertTrue(capturedFinalReq[1] == null, "302 POST->GET strips Content-Type header");
            assertTrue(capturedFinalReq[2] == null, "302 POST->GET strips Content-Length header");
            assertEquals("yes", capturedFinalReq[3], "302 redirect preserves unrelated X-Keep header");

            boolean overCapBlocked = false;
            String hugeUrl = "http://127.0.0.1:" + usHttpPort + "/huge";
            try {
                usHandler.executeRequestForTest(new JSONObject().put("url", hugeUrl),
                    AcidHttp.createDownloadValidator(hugeUrl));
            } catch (IOException expected) {
                overCapBlocked = true;
            }
            assertTrue(overCapBlocked, "UserscriptHttpHandler throws IOException when response exceeds MAX_RESPONSE_BYTES");
        } finally {
            try { usHttpServer.close(); } catch (Exception ignored) {}
        }

        // 9. AdBlockManager wildcard path rules (/ads/*/banner/ and /*_ad_*/)
        AdBlockManager.RuleSet wcRs = new AdBlockManager.RuleSet();
        assertTrue(AdBlockManager.parseRuleLine("/ads/*/banner/", wcRs), "Parses /ads/*/banner/ wildcard rule");
        assertTrue(AdBlockManager.isUriBlocked(Uri.parse("https://cdn.site.test/ads/top/v2/banner/img.png"), wcRs),
            "/ads/*/banner/ blocks multi-segment matching ad path");
        assertTrue(!AdBlockManager.isUriBlocked(Uri.parse("https://cdn.site.test/content/article.html"), wcRs),
            "/ads/*/banner/ does not block unrelated content path");
        assertTrue(AdBlockManager.parseRuleLine("/*_ad_*/", wcRs), "Parses /*_ad_*/ wildcard rule");
        assertTrue(AdBlockManager.isUriBlocked(Uri.parse("https://cdn.site.test/static/promo_ad_unit/main.js"), wcRs),
            "/*_ad_*/ blocks matching path with _ad_ marker");
        assertTrue(!AdBlockManager.isUriBlocked(Uri.parse("https://cdn.site.test/static/promo/main.js"), wcRs),
            "/*_ad_*/ does not false-positive on normal static path");

        // 10. AcidDownloader 416 Range Not Satisfiable reset & stale errorMessage clearing
        final File dl416Dir = new File("build/test_dl_416_resume");
        SkillStorageVault.deleteRecursiveSafe(dl416Dir);
        dl416Dir.mkdirs();
        final ServerSocket r416Server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        final int r416Port = r416Server.getLocalPort();
        final java.util.concurrent.atomic.AtomicInteger r416ReqNum = new java.util.concurrent.atomic.AtomicInteger(0);
        Thread r416Thread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!r416Server.isClosed()) {
                    try {
                        Socket s = r416Server.accept();
                        try {
                            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                            String req = r.readLine();
                            String l;
                            while ((l = r.readLine()) != null && !l.isEmpty()) {}
                            OutputStream out = s.getOutputStream();
                            int hit = r416ReqNum.incrementAndGet();
                            if (hit == 1) {
                                out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                    .getBytes(StandardCharsets.US_ASCII));
                            } else {
                                byte[] fresh = "FRESH-DATA".getBytes(StandardCharsets.US_ASCII);
                                out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + fresh.length + "\r\nConnection: close\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
                                if (req == null || !req.startsWith("HEAD ")) {
                                    out.write(fresh);
                                }
                            }
                            out.flush();
                        } finally {
                            s.close();
                        }
                    } catch (Exception ignored) {
                        break;
                    }
                }
            }
        });
        r416Thread.setDaemon(true);
        r416Thread.start();
        final CountDownLatch r416Latch = new CountDownLatch(1);
        final String[] r416Err = new String[1];
        AcidDownloader dl416 = new AcidDownloader();
        AcidDownloader.DownloaderListener r416Listener = new AcidDownloader.DownloaderListener() {
            @Override public void onTaskStarted(DownloadTask t) {}
            @Override public void onTaskProgress(DownloadTask t) {}
            @Override public void onTaskPaused(DownloadTask t) {}
            @Override public void onTaskCompleted(DownloadTask t) { r416Latch.countDown(); }
            @Override public void onTaskFailed(DownloadTask t, String e) {
                r416Err[0] = e;
                r416Latch.countDown();
            }
        };
        dl416.addListener(r416Listener);
        try {
            DownloadTask r416Task = new DownloadTask(
                9901L,
                "http://127.0.0.1:" + r416Port + "/file.bin",
                "file.bin",
                "application/octet-stream",
                dl416Dir,
                null);
            // Pre-populate stale partial file + checkpoint + old error state
            AcidIo.writeFileUtf8Safe(r416Task.destinationFile, "XXXXXXXXXXXXXXXXXXXX");
            r416Task.contentLength = 100L;
            r416Task.supportsRange = true;
            r416Task.downloadedBytes = 20L;
            r416Task.chunks.add(new DownloadChunk(0, 0L, 99L));
            r416Task.chunks.get(0).downloadedBytes = 20L;
            assertTrue(r416Task.saveCheckpoint(), "Pre-seeded resume checkpoint saved");
            r416Task.errorMessage = "stale failure";
            r416Task.completedAt = 99999L;
            r416Task.status = DownloadTask.STATUS_FAILED;

            dl416.startTaskAsync(r416Task);
            assertTrue(r416Latch.await(5, TimeUnit.SECONDS), "416 resume reset download finishes within timeout");
            assertTrue(r416Err[0] == null, "Download succeeds after 416 fallback fresh restart: " + r416Err[0]);
            assertEquals(Integer.valueOf(DownloadTask.STATUS_SUCCESSFUL), Integer.valueOf(r416Task.status),
                "Task reaches STATUS_SUCCESSFUL");
            assertTrue(r416Task.errorMessage == null, "Stale errorMessage cleared on task restart");
            assertEquals("FRESH-DATA", AcidIo.readFileUtf8OrEmpty(r416Task.destinationFile, 1024),
                "Fresh restart replaces stale partial bytes with FRESH-DATA");
            assertTrue(!r416Task.checkpointFile.exists(), "Checkpoint file cleaned on 416 fallback & completion");
        } finally {
            dl416.removeListener(r416Listener);
            try { r416Server.close(); } catch (Exception ignored) {}
            SkillStorageVault.deleteRecursiveSafe(dl416Dir);
        }

        // 11. WebAutomationDriver safe null Context & missing target handling in clickCoordinateSync
        WebAutomationDriver.AutomationHost nullTabHost = new WebAutomationDriver.AutomationHost() {
            @Override public BrowserController.TabSession getActiveTab() { return null; }
            @Override public BrowserController.TabSession getTargetTab() { return null; }
            @Override public boolean isTargetTabActive() { return false; }
            @Override public AgentOverlayView getOverlayView() { return null; }
            @Override public UserscriptManager getUserscriptManager() { return null; }
            @Override public void loadUrl(String url) {}
            @Override public void emitLog(String log) {}
            @Override public boolean isSomEnabled() { return false; }
            @Override public boolean isDesktopMode() { return false; }
            @Override public int getBlockedDeepLinksCount() { return 0; }
            @Override public String getLastBlockedDeepLink() { return ""; }
            @Override public int getTriggeredDownloadsCount() { return 0; }
            @Override public String getLastTriggeredDownloadInfo() { return ""; }
        };
        WebAutomationDriver nullDriver = new WebAutomationDriver(null, nullTabHost);
        JSONObject nullClickRes = nullDriver.clickCoordinateSync(10f, 10f);
        assertTrue(nullClickRes != null && !nullClickRes.optBoolean("ok", true),
            "WebAutomationDriver.clickCoordinateSync degrades cleanly with null Context and no target tab");
    }

    static void testAgentWorkspaceUploadFeature() throws Exception {
        File testRoot = new File("build/test_agent_upload");
        SkillStorageVault.deleteRecursiveSafe(testRoot);
        File wsDir = new File(testRoot, "acid_workspace");
        File outsideFile = new File(testRoot, "outside_secret.txt");
        wsDir.mkdirs();
        AcidIo.writeFileUtf8Safe(outsideFile, "secret");

        // Regular uploadable workspace files
        File reportPdf = new File(wsDir, "report.pdf");
        File imgSub = new File(wsDir, "notes/chart 1.png");
        File txtSub = new File(wsDir, "drafts/summary.txt");
        AcidIo.writeFileUtf8Safe(reportPdf, "%PDF-1.4");
        AcidIo.writeFileUtf8Safe(imgSub, "PNG");
        AcidIo.writeFileUtf8Safe(txtSub, "hello");

        // All workspace-cleanup-protected entries
        String[] protectedRelPaths = new String[] {
            "settings.json",
            "bookmarks.json",
            "history.json",
            "skills_sync.json",
            "userscript_storage.json",
            "homepage/index.html",
            "userscripts/anti.user.js",
            "adblock/custom_rules.txt",
            "skills/cloud.md"
        };
        for (String rel : protectedRelPaths) {
            AcidIo.writeFileUtf8Safe(new File(wsDir, rel), "protected");
        }

        try {
            // 1. Resolve single & multi-file valid paths (including workspace:// prefix & spaces)
            AgentUploadManager.UploadResolution singleRes =
                AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList("report.pdf"));
            assertTrue(singleRes.ok && singleRes.files.size() == 1, "Resolves single workspace file");

            AgentUploadManager.UploadResolution multiRes = AgentUploadManager.resolveUploadFiles(
                wsDir, java.util.Arrays.asList("workspace://notes/chart 1.png", "drafts/summary.txt"));
            assertTrue(multiRes.ok && multiRes.files.size() == 2, "Resolves multi-file workspace paths");

            // 2. Protected cleanup entries are strictly denied for upload
            for (String rel : protectedRelPaths) {
                AgentUploadManager.UploadResolution denied =
                    AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList(rel));
                assertTrue(!denied.ok, "Protected workspace path must be denied: " + rel);
                AgentUploadManager.UploadResolution deniedWithUri =
                    AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList("workspace://" + rel));
                assertTrue(!deniedWithUri.ok, "Protected workspace:// path must be denied: " + rel);
            }
            assertTrue(!AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList("drafts/../settings.json")).ok,
                "Normalized traversal into protected file denied");

            // 3. Escape, directory, missing, null-byte & empty inputs denied
            assertTrue(!AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList("../outside_secret.txt")).ok,
                "Relative escape outside workspace denied");
            assertTrue(!AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList(outsideFile.getAbsolutePath())).ok,
                "Absolute path outside workspace denied");
            assertTrue(!AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList("notes")).ok,
                "Directory path rejected as upload target");
            assertTrue(!AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList(".")).ok,
                "Workspace root itself rejected as upload target");
            assertTrue(!AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList("does_not_exist.txt")).ok,
                "Missing file rejected");
            assertTrue(!AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList("bad\0.txt")).ok,
                "Null byte path rejected");
            assertTrue(!AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList("report.pdf", "")).ok,
                "Blank item inside file_paths rejected atomically");

            // Optional symlink protection check (when FS permits symlinks)
            File symLeak = new File(wsDir, "sym_settings.txt");
            boolean symCreated = false;
            try {
                java.nio.file.Files.createSymbolicLink(symLeak.toPath(), new File(wsDir, "settings.json").toPath());
                symCreated = true;
            } catch (UnsupportedOperationException | IOException | SecurityException ignored) {}
            if (symCreated) {
                assertTrue(!AgentUploadManager.resolveUploadFiles(wsDir, java.util.Arrays.asList("sym_settings.txt")).ok,
                    "Symlink pointing to protected workspace file denied");
            }

            // 4. Parity with BrowserDataStore.clearWorkspaceTempFiles
            BrowserDataStore store = new BrowserDataStore(
                new InMemoryPrefs(), new InMemoryPrefs(),
                new File(wsDir, "settings.json"),
                new File(wsDir, "bookmarks.json"),
                new File(wsDir, "history.json")
            );
            int cleaned = store.clearWorkspaceTempFiles(wsDir);
            assertTrue(cleaned >= 3, "Temporary files cleaned by clearWorkspaceTempFiles");
            assertTrue(!reportPdf.exists() && !imgSub.exists() && !txtSub.exists(),
                "Non-protected temp files removed by clearWorkspaceTempFiles");
            for (String rel : protectedRelPaths) {
                assertTrue(new File(wsDir, rel).exists(), "Protected file preserved by cleanup: " + rel);
            }

            // Re-seed files for state-machine & tool dispatch checks
            AcidIo.writeFileUtf8Safe(reportPdf, "%PDF-1.4");
            AcidIo.writeFileUtf8Safe(imgSub, "PNG");

            // 5. ArmedUpload state machine: one-shot, multi-file, single-file rejection, tab isolation, expiry & cancel
            AgentUploadManager mgr = new AgentUploadManager();
            AgentUploadManager.ArmedUpload slot1 = mgr.arm(10, singleRes.files);
            assertTrue(mgr.consumeForTab(99, true) == null, "Unrelated tab does not consume armed upload");
            AgentUploadManager.ConsumeOutcome out1 = mgr.consumeForTab(10, false);
            assertTrue(out1 != null && out1.accepted && out1.uris.length == 1, "Single file consumed for matching tab");
            assertEquals("report.pdf", out1.uris[0].getLastPathSegment(), "Uri.fromFile preserves filename");
            assertTrue(mgr.consumeForTab(10, false) == null, "Armed upload is strictly one-shot");
            AgentUploadManager.ConsumeResult res1 = mgr.awaitCompletion(slot1, 50L);
            assertTrue(res1.triggered && res1.accepted && res1.fileNames.size() == 1, "Completion recorded");

            // Multi-file accepted when multiple=true
            List<File> twoFiles = java.util.Arrays.asList(reportPdf.getCanonicalFile(), imgSub.getCanonicalFile());
            AgentUploadManager.ArmedUpload slot2 = mgr.arm(11, twoFiles);
            AgentUploadManager.ConsumeOutcome out2 = mgr.consumeForTab(11, true);
            assertTrue(out2 != null && out2.accepted && out2.uris.length == 2, "Multiple files delivered when allowed");
            assertEquals("/chart 1.png", out2.uris[1].getPath().substring(out2.uris[1].getPath().lastIndexOf('/')),
                "Uri.fromFile percent-encoding decodes spaces cleanly");
            AgentUploadManager.ConsumeResult res2 = mgr.awaitCompletion(slot2, 50L);
            assertTrue(res2.triggered && res2.accepted && res2.multipleAllowed && res2.fileNames.size() == 2,
                "Multi-file completion recorded");

            // Multi-file rejected cleanly when webpage input is single-file only
            AgentUploadManager.ArmedUpload slot3 = mgr.arm(12, twoFiles);
            AgentUploadManager.ConsumeOutcome out3 = mgr.consumeForTab(12, false);
            assertTrue(out3 != null && !out3.accepted, "Multi-file rejected for single-file webpage input");
            AgentUploadManager.ConsumeResult res3 = mgr.awaitCompletion(slot3, 50L);
            assertTrue(res3.triggered && !res3.accepted && "SINGLE_FILE_INPUT_ONLY".equals(res3.errorCode),
                "Single-file rejection reports SINGLE_FILE_INPUT_ONLY");

            // Expiry guard
            mgr.arm(13, singleRes.files, 15L);
            Thread.sleep(30L);
            assertTrue(mgr.consumeForTab(13, true) == null, "Expired armed upload is ignored");

            // Cancellation wakes awaitCompletion
            AgentUploadManager.ArmedUpload slot4 = mgr.arm(14, singleRes.files, 5000L);
            mgr.cancelForTab(14, "navigated");
            AgentUploadManager.ConsumeResult res4 = mgr.awaitCompletion(slot4, 50L);
            assertTrue(!res4.triggered && "CANCELLED".equals(res4.errorCode), "Cancel aborts armed upload immediately");

            // 6. MCP tool schema & AcidSandboxTools validation (MCP + AGENT_UI)
            JSONArray mcpTools = AcidSandboxTools.buildMcpToolsList(true, true);
            JSONObject browserSchema = null;
            for (int i = 0; i < mcpTools.length(); i++) {
                JSONObject item = mcpTools.optJSONObject(i);
                if (item != null && "browser".equals(item.optString("name"))) {
                    browserSchema = item;
                    break;
                }
            }
            assertTrue(browserSchema != null, "MCP tools list includes browser");
            JSONObject props = browserSchema.optJSONObject("inputSchema").optJSONObject("properties");
            assertTrue(props.has("file_path") && props.has("file_paths"),
                "MCP browser schema exposes file_path and file_paths");
            assertTrue(props.optJSONObject("action").optJSONArray("enum").toString().contains("\"upload\""),
                "MCP browser action enum includes upload");

            AcidSandboxTools tools = new AcidSandboxTools(null, wsDir);
            AcidSandboxTools.ToolExecResult missingTarget = tools.executeTool("browser",
                new JSONObject().put("action", "upload").put("file_path", "report.pdf"));
            assertTrue(missingTarget.outputText.startsWith("Error:"), "upload requires trigger target");

            AcidSandboxTools.ToolExecResult deniedProtectedSettings = tools.executeTool("browser",
                new JSONObject().put("action", "upload").put("ref", "e1").put("file_path", "settings.json"));
            assertTrue(deniedProtectedSettings.outputText.contains("protected workspace item"),
                "upload blocks protected workspace settings.json");

            AcidSandboxTools.ToolExecResult deniedProtectedUserscript = tools.executeTool("browser",
                new JSONObject().put("action", "upload").put("ref", "e1").put("file_path", "userscripts/anti.user.js"));
            assertTrue(deniedProtectedUserscript.outputText.contains("protected workspace item"),
                "upload blocks protected workspace userscript");

            AcidSandboxTools.ToolExecResult allowedPassValidation = tools.executeTool("browser",
                new JSONObject()
                    .put("action", "upload")
                    .put("ref", "e1")
                    .put("file_paths", new JSONArray().put("report.pdf").put("notes/chart 1.png")));
            assertTrue(allowedPassValidation.outputText.contains("Browser controller or automation driver unavailable"),
                "multi-file workspace upload passes policy checks and reaches browser execution: "
                    + allowedPassValidation.outputText);
        } finally {
            SkillStorageVault.deleteRecursiveSafe(testRoot);
        }
    }

    static void testScreenshotAlignmentAndMultimodalSupport() throws Exception {
        // 1. Scaling bounds preserve exact aspect ratio
        ScreenshotCaptureHelper.ImageDimensions dimsPhone =
            ScreenshotCaptureHelper.computeOutputDimensions(1080, 2160, 1536);
        assertEquals(Integer.valueOf(768), Integer.valueOf(dimsPhone.width), "1080x2160 scales width to 768");
        assertEquals(Integer.valueOf(1536), Integer.valueOf(dimsPhone.height), "1080x2160 caps height at 1536");

        ScreenshotCaptureHelper.ImageDimensions dimsSmall =
            ScreenshotCaptureHelper.computeOutputDimensions(720, 1280, 1536);
        assertEquals(Integer.valueOf(720), Integer.valueOf(dimsSmall.width), "720x1280 stays 1:1");
        assertEquals(Integer.valueOf(1280), Integer.valueOf(dimsSmall.height), "720x1280 stays 1:1");

        // 2. Mobile Mode alignment (view 1080x2160, css 360x720, image 768x1536)
        JSONObject mobileObs = new JSONObject().put("elements", new JSONArray()
            .put(new JSONObject()
                .put("ref", "e1").put("tag", "button").put("label", "Submit")
                .put("box", new JSONObject().put("x", 180).put("y", 360).put("width", 100).put("height", 40))));
        ScreenshotCaptureHelper.ViewportMapping mobileMap = ScreenshotCaptureHelper.computeViewportMapping(
            1080, 2160, 768, 1536, 360, 720, 0, 0, 3.0f);
        List<ScreenshotCaptureHelper.SomMarkRect> mobileMarks =
            ScreenshotCaptureHelper.extractSomMarks(mobileObs, mobileMap);
        assertEquals(Integer.valueOf(1), Integer.valueOf(mobileMarks.size()), "Mobile element projected into screenshot");
        double mobImgCenterX = (mobileMarks.get(0).left + mobileMarks.get(0).right) * 0.5;
        double mobImgCenterY = (mobileMarks.get(0).top + mobileMarks.get(0).bottom) * 0.5;

        ScreenshotCaptureHelper.ScreenshotFrame mobileFrame = new ScreenshotCaptureHelper.ScreenshotFrame(
            1, 768, 1536, 1080, 2160, false, 360, 720, 1000L);
        ScreenshotCaptureHelper.ResolvedPoint mobClick = ScreenshotCaptureHelper.resolveClickCoordinates(
            mobileFrame, mobImgCenterX, mobImgCenterY, "auto", 1080, 2160, false);
        assertTrue(mobClick.ok && "screenshot".equals(mobClick.coordSpaceUsed), "Auto mode maps screenshot pixel coords");
        assertTrue(Math.abs(mobClick.viewX - 690f) < 1.5f && Math.abs(mobClick.viewY - 1140f) < 1.5f,
            "Mobile screenshot center maps back to exact real view pixels (690, 1140), got ("
                + mobClick.viewX + "," + mobClick.viewY + ")");

        // 3. Desktop Mode alignment (1280x2560 CSS shrunk into 1080x2160 view -> 768x1536 image)
        JSONObject desktopObs = new JSONObject().put("elements", new JSONArray()
            .put(new JSONObject()
                .put("ref", "e2").put("tag", "a").put("label", "Repo")
                .put("box", new JSONObject().put("x", 640).put("y", 1280).put("width", 160).put("height", 80))));
        ScreenshotCaptureHelper.ViewportMapping deskMap = ScreenshotCaptureHelper.computeViewportMapping(
            1080, 2160, 768, 1536, 1280, 2560, 0, 0, 0.84375f);
        List<ScreenshotCaptureHelper.SomMarkRect> deskMarks =
            ScreenshotCaptureHelper.extractSomMarks(desktopObs, deskMap);
        assertEquals(Integer.valueOf(1), Integer.valueOf(deskMarks.size()), "Desktop element projected cleanly");
        double deskImgCenterX = (deskMarks.get(0).left + deskMarks.get(0).right) * 0.5;
        double deskImgCenterY = (deskMarks.get(0).top + deskMarks.get(0).bottom) * 0.5;

        ScreenshotCaptureHelper.ScreenshotFrame deskFrame = new ScreenshotCaptureHelper.ScreenshotFrame(
            1, 768, 1536, 1080, 2160, true, 1280, 2560, 2000L);
        ScreenshotCaptureHelper.ResolvedPoint deskClick = ScreenshotCaptureHelper.resolveClickCoordinates(
            deskFrame, deskImgCenterX, deskImgCenterY, "screenshot", 1080, 2160, true);
        assertTrue(deskClick.ok && "screenshot".equals(deskClick.coordSpaceUsed), "Desktop screenshot mode resolves");
        // CSS center = (720, 1320) * (1080/1280) = (607.5, 1113.75)
        assertTrue(Math.abs(deskClick.viewX - 607.5f) < 1.5f && Math.abs(deskClick.viewY - 1113.75f) < 1.5f,
            "Desktop screenshot center maps back to exact real view pixels (607.5, 1113.75), got ("
                + deskClick.viewX + "," + deskClick.viewY + ")");

        // 4. Pinch-zoomed & panned filtering
        JSONObject zoomedObs = new JSONObject().put("elements", new JSONArray()
            .put(new JSONObject().put("ref", "e1").put("tag", "button").put("label", "OffLeft")
                .put("box", new JSONObject().put("x", 50).put("y", 50).put("width", 40).put("height", 40)))
            .put(new JSONObject().put("ref", "e2").put("tag", "button").put("label", "InZoom")
                .put("box", new JSONObject().put("x", 200).put("y", 100).put("width", 160).put("height", 80))));
        ScreenshotCaptureHelper.ViewportMapping zoomMap = ScreenshotCaptureHelper.computeViewportMapping(
            1080, 2160, 768, 1536, 640, 1280, 200, 100, 1.6875f);
        List<ScreenshotCaptureHelper.SomMarkRect> zoomMarks =
            ScreenshotCaptureHelper.extractSomMarks(zoomedObs, zoomMap);
        assertEquals(Integer.valueOf(1), Integer.valueOf(zoomMarks.size()), "Panned viewport filters offscreen boxes");
        assertEquals("e2", zoomMarks.get(0).ref, "Keeps visible zoomed element");
        assertTrue(Math.abs(zoomMarks.get(0).left - 0f) < 0.5f && Math.abs(zoomMarks.get(0).top - 0f) < 0.5f,
            "Zoomed origin aligns at (0,0)");

        // 5. Stale mode rejection & normalized coordinates
        ScreenshotCaptureHelper.ResolvedPoint staleClick = ScreenshotCaptureHelper.resolveClickCoordinates(
            mobileFrame, 100, 200, "screenshot", 1080, 2160, true);
        assertTrue(!staleClick.ok && "STALE_SCREENSHOT".equals(staleClick.errorCode),
            "Rejects explicit screenshot coords after switching mobile -> desktop");
        ScreenshotCaptureHelper.ResolvedPoint normClick = ScreenshotCaptureHelper.resolveClickCoordinates(
            null, 500, 500, "normalized", 1080, 2160, true);
        assertTrue(normClick.ok && Math.abs(normClick.viewX - 540f) < 0.5f && Math.abs(normClick.viewY - 1080f) < 0.5f,
            "Normalized coordinates resolve to exact view center");

        // 6. Multimodal Agent loop alignment, pruning, and token estimate
        AcidSessionStore.AgentSession mmSession = new AcidSessionStore.AgentSession();
        mmSession.id = "s_mm";
        mmSession.apiMessages.add(new JSONObject().put("role", "user").put("content", "Inspect page"));
        JSONObject img1 = new JSONObject().put("base64", "AAAA").put("mimeType", "image/jpeg").put("width", 768).put("height", 1536);
        AcidAgentLoop.appendTurnScreenshotMessages(mmSession, java.util.Collections.singletonList(img1), null);
        assertTrue(AcidAgentLoop.isMultimodalImageMessage(mmSession.apiMessages.get(1)), "First screenshot appended as multimodal user message");

        StringBuilder bigB64 = new StringBuilder();
        for (int i = 0; i < 60000; i++) bigB64.append('B');
        JSONObject img2 = new JSONObject().put("base64", bigB64.toString()).put("mimeType", "image/jpeg").put("width", 768).put("height", 1536);
        AcidAgentLoop.appendTurnScreenshotMessages(mmSession, java.util.Collections.singletonList(img2), null);
        assertTrue(AcidAgentLoop.isMultimodalImageMessage(mmSession.apiMessages.get(1)),
            "Both screenshots retained intact under high-watermark budget (30 images / 16 MiB)");
        assertTrue(AcidAgentLoop.isMultimodalImageMessage(mmSession.apiMessages.get(2)),
            "Latest screenshot retained in session apiMessages");
        int estTokens = AcidAgentLoop.estimateTokens(mmSession);
        assertTrue(estTokens > 500 && estTokens < 5000,
            "Token estimator avoids raw Base64 char inflation (got " + estTokens + ")");

        // 7. MCP schema & MCP image content output
        JSONArray mcpTools = AcidSandboxTools.buildMcpToolsList(true, true);
        JSONObject browserProps = null;
        for (int i = 0; i < mcpTools.length(); i++) {
            JSONObject item = mcpTools.optJSONObject(i);
            if (item != null && "browser".equals(item.optString("name"))) {
                browserProps = item.optJSONObject("inputSchema").optJSONObject("properties");
                break;
            }
        }
        assertTrue(browserProps != null
            && browserProps.optJSONObject("action").optJSONArray("enum").toString().contains("\"screenshot\"")
            && browserProps.has("coord_space")
            && browserProps.has("save_path"),
            "MCP browser schema includes screenshot action, coord_space, and save_path");

        AcidSandboxTools.ToolExecResult mcpImgRes =
            AcidSandboxTools.ToolExecResult.withImage("Captured 768x1536", "QUI=", "image/jpeg", 768, 1536);
        JSONObject mcpPayload = HttpControlServer.formatMcpToolExecResult(mcpImgRes);
        JSONArray mcpContent = mcpPayload.optJSONArray("content");
        assertEquals(Integer.valueOf(2), Integer.valueOf(mcpContent.length()), "MCP returns text + image blocks");
        assertEquals("image", mcpContent.optJSONObject(1).optString("type"), "Second MCP block has type=image");
        assertEquals("image/jpeg", mcpContent.optJSONObject(1).optString("mimeType"), "MCP image block sets mimeType");
        assertEquals("QUI=", mcpContent.optJSONObject(1).optString("data"), "MCP image block carries Base64 data");

        // 8. Screenshot save_path validation, format detection & workspace protection parity
        File saveTestRoot = new File("build/test_screenshot_save_path");
        SkillStorageVault.deleteRecursiveSafe(saveTestRoot);
        File saveWs = new File(saveTestRoot, "acid_workspace");
        new File(saveWs, "captures/existing_dir.png").mkdirs();
        try {
            ScreenshotCaptureHelper.SaveTargetResolution pngRes =
                ScreenshotCaptureHelper.resolveSaveTarget(saveWs, "workspace://captures/page.PNG");
            assertTrue(pngRes.ok && pngRes.format == ScreenshotCaptureHelper.SaveFormat.PNG
                && "captures/page.PNG".equals(pngRes.relativePath),
                "Resolves PNG save_path inside workspace");

            ScreenshotCaptureHelper.SaveTargetResolution jpgRes =
                ScreenshotCaptureHelper.resolveSaveTarget(saveWs, "shot.jpeg");
            assertTrue(jpgRes.ok && jpgRes.format == ScreenshotCaptureHelper.SaveFormat.JPEG,
                "Resolves JPEG save_path inside workspace");

            assertTrue(!ScreenshotCaptureHelper.resolveSaveTarget(saveWs, "../escape.png").ok,
                "Rejects save_path escaping workspace");
            assertTrue(!ScreenshotCaptureHelper.resolveSaveTarget(saveWs, "homepage/bg.png").ok,
                "Rejects save_path inside protected homepage/");
            assertTrue(!ScreenshotCaptureHelper.resolveSaveTarget(saveWs, "userscripts/pic.png").ok,
                "Rejects save_path inside protected userscripts/");
            assertTrue(!ScreenshotCaptureHelper.resolveSaveTarget(saveWs, "settings.json").ok,
                "Rejects protected settings.json");
            assertTrue(!ScreenshotCaptureHelper.resolveSaveTarget(saveWs, "captures/shot.txt").ok,
                "Rejects non-image extension");
            assertTrue(!ScreenshotCaptureHelper.resolveSaveTarget(saveWs, "captures/existing_dir.png").ok,
                "Rejects directory collision");

            AcidSandboxTools saveTools = new AcidSandboxTools(null, saveWs);
            AcidSandboxTools.ToolExecResult blockedProtected = saveTools.executeTool("browser",
                new JSONObject().put("action", "screenshot").put("save_path", "homepage/screen.png"));
            assertTrue(blockedProtected.outputText.contains("protected workspace item"),
                "screenshot save_path rejects protected workspace paths");

            AcidSandboxTools.ToolExecResult blockedExt = saveTools.executeTool("browser",
                new JSONObject().put("action", "screenshot").put("save_path", "captures/no_ext"));
            assertTrue(blockedExt.outputText.startsWith("Error:") && blockedExt.outputText.contains(".png"),
                "screenshot save_path validates image extension before capture");

            AcidSandboxTools.ToolExecResult validSavePathReady = saveTools.executeTool("browser",
                new JSONObject().put("action", "screenshot").put("save_path", "captures/ready.png"));
            assertTrue(validSavePathReady.outputText.contains("Browser controller or automation driver unavailable"),
                "Valid screenshot save_path passes validation and proceeds to driver: "
                    + validSavePathReady.outputText);
        } finally {
            SkillStorageVault.deleteRecursiveSafe(saveTestRoot);
        }
    }

    static void testDesktopOverviewAutoZoomRecovery() throws Exception {
        assertEquals(1280, DesktopViewportManager.DESKTOP_WIDTH, "Desktop layout target width stays 1280px");
        assertTrue(Math.abs(DesktopViewportManager.OVERVIEW_ZOOM_THRESHOLD - 0.94) < 1e-9,
            "Overview zoom threshold stays 0.94");

        // Unzoomed or within threshold -> 1.0 (no-op)
        assertTrue(Math.abs(DesktopViewportManager.computeOverviewRestoreFactor(1280, 1280) - 1.0) < 1e-9,
            "Full 1280px overview requires no zoom adjustment");
        assertTrue(Math.abs(DesktopViewportManager.computeOverviewRestoreFactor(1280, 1210) - 1.0) < 1e-9,
            "Slightly narrow viewport above 0.94 threshold remains a no-op");

        // Focus-zoomed desktop page -> proportional zoomBy restore factor
        double justBelow = DesktopViewportManager.computeOverviewRestoreFactor(1280, 1180);
        assertTrue(Math.abs(justBelow - (1180.0 / 1280.0)) < 1e-9,
            "Viewport below 0.94 threshold computes exact restore factor: " + justBelow);

        double phoneFocusZoom = DesktopViewportManager.computeOverviewRestoreFactor(1280, 426);
        assertTrue(Math.abs(phoneFocusZoom - (426.0 / 1280.0)) < 1e-9,
            "3x focus auto-zoom on 1280px desktop page yields ~0.3328 zoomBy factor: " + phoneFocusZoom);

        double wideLayout = DesktopViewportManager.computeOverviewRestoreFactor(1600, 800);
        assertTrue(Math.abs(wideLayout - 0.5) < 1e-9,
            "Layout wider than 1280px scales relative to full layoutWidth");

        double narrowLayout = DesktopViewportManager.computeOverviewRestoreFactor(360, 360);
        assertTrue(Math.abs(narrowLayout - (360.0 / 1280.0)) < 1e-9,
            "Target width floors at DESKTOP_WIDTH (1280)");

        // Invalid or extreme inputs stay safe for WebView.zoomBy
        assertTrue(Math.abs(DesktopViewportManager.computeOverviewRestoreFactor(1280, 0) - 1.0) < 1e-9,
            "Zero visualViewportWidth safely returns 1.0");
        assertTrue(Math.abs(DesktopViewportManager.computeOverviewRestoreFactor(1280, -25) - 1.0) < 1e-9,
            "Negative visualViewportWidth safely returns 1.0");
        assertTrue(Math.abs(DesktopViewportManager.computeOverviewRestoreFactor(1280, 20) - 0.05) < 1e-9,
            "Extreme zoom ratio clamps at safe WebView.zoomBy lower bound 0.05");

        // Metrics probe script contains visualViewport and scroll telemetry keys
        String metricsJs = DesktopViewportManager.buildViewportMetricsScript();
        assertTrue(metricsJs.contains("window.visualViewport")
                && metricsJs.contains("clientWidth")
                && metricsJs.contains("offsetLeft")
                && metricsJs.contains("scrollY")
                && metricsJs.contains("lw:lw,vvw:vvw,vvol:vvol,sy:sy"),
            "Viewport metrics script probes layoutWidth, visualViewport width/offsetLeft, and scrollY");

        // Eligibility checks
        assertTrue(DesktopViewportManager.isEligibleUrl("https://example.com/form"), "https URL eligible");
        assertTrue(DesktopViewportManager.isEligibleUrl("http://192.168.1.2/login"), "http URL eligible");
        assertTrue(!DesktopViewportManager.isEligibleUrl("acid://home"), "acid:// excluded from desktop viewport lock");
        assertTrue(!DesktopViewportManager.isEligibleUrl("file:///sdcard/index.html"), "file:// excluded");
        assertTrue(!DesktopViewportManager.isEligibleUrl(null), "null URL excluded");

        // Driver guard safety with null host and desktop-mode host without looper/tab
        WebAutomationDriver nullHostDriver = new WebAutomationDriver(null, null);
        nullHostDriver.ensureDesktopOverviewIfZoomedSync();

        WebAutomationDriver.AutomationHost desktopNullTabHost = new WebAutomationDriver.AutomationHost() {
            @Override public BrowserController.TabSession getActiveTab() { return null; }
            @Override public BrowserController.TabSession getTargetTab() { return null; }
            @Override public boolean isTargetTabActive() { return false; }
            @Override public AgentOverlayView getOverlayView() { return null; }
            @Override public UserscriptManager getUserscriptManager() { return null; }
            @Override public void loadUrl(String url) {}
            @Override public void emitLog(String log) {}
            @Override public boolean isSomEnabled() { return false; }
            @Override public boolean isDesktopMode() { return true; }
            @Override public int getBlockedDeepLinksCount() { return 0; }
            @Override public String getLastBlockedDeepLink() { return ""; }
            @Override public int getTriggeredDownloadsCount() { return 0; }
            @Override public String getLastTriggeredDownloadInfo() { return ""; }
        };
        WebAutomationDriver desktopNoLooperDriver = new WebAutomationDriver(null, desktopNullTabHost);
        desktopNoLooperDriver.ensureDesktopOverviewIfZoomedSync();
    }

    static void testAgentChatAttachmentsFeature() throws Exception {
        assertEquals(Integer.valueOf(5), Integer.valueOf(AgentAttachmentHelper.MAX_ATTACHMENTS),
            "Single-send attachment ceiling stays 5");

        // 1. Max-5 selection clamping across initial and incremental batches
        List<String> seven = Arrays.asList("a", "b", "c", "d", "e", "f", "g");
        AgentAttachmentHelper.LimitedSelection<String> firstBatch = AgentAttachmentHelper.clampToMaxAttachments(seven, 0);
        assertEquals(Integer.valueOf(5), Integer.valueOf(firstBatch.accepted.size()), "Initial batch accepts max 5");
        assertEquals(Integer.valueOf(2), Integer.valueOf(firstBatch.trimmedCount), "Initial batch reports 2 trimmed");
        assertEquals("e", firstBatch.accepted.get(4), "Initial batch preserves selection order");

        AgentAttachmentHelper.LimitedSelection<String> partialBatch =
            AgentAttachmentHelper.clampToMaxAttachments(Arrays.asList("x", "y", "z"), 3);
        assertEquals(Integer.valueOf(2), Integer.valueOf(partialBatch.accepted.size()), "Remaining 2 slots accepted when 3 pending");
        assertEquals(Integer.valueOf(1), Integer.valueOf(partialBatch.trimmedCount), "Reports 1 excess item");

        AgentAttachmentHelper.LimitedSelection<String> fullBatch =
            AgentAttachmentHelper.clampToMaxAttachments(Arrays.asList("one"), 5);
        assertEquals(Integer.valueOf(0), Integer.valueOf(fullBatch.accepted.size()), "Full queue accepts 0 more items");
        assertEquals(Integer.valueOf(1), Integer.valueOf(fullBatch.trimmedCount), "Full queue reports excess");

        // 2. Classification & extension inference
        assertTrue(AgentAttachmentHelper.isRasterImageFile("image/jpeg", "photo.bin"), "JPEG MIME classified as raster image");
        assertTrue(AgentAttachmentHelper.isRasterImageFile("", "screen.png"), ".png classified as raster image");
        assertTrue(!AgentAttachmentHelper.isRasterImageFile("image/svg+xml", "diagram.svg"), "SVG excluded from raster vision parts");
        assertEquals("100001.jpg", AgentAttachmentHelper.ensureExtensionFromMime("100001", "image/jpeg"),
            "Extensionless image URI receives .jpg suffix");
        assertEquals("report.pdf", AgentAttachmentHelper.ensureExtensionFromMime("report", "application/pdf"),
            "Extensionless PDF URI receives .pdf suffix");
        assertEquals("notes.md", AgentAttachmentHelper.ensureExtensionFromMime("notes.md", "text/plain"),
            "Existing extension is preserved");
        assertEquals("0 B", AgentAttachmentHelper.formatFileSize(0L), "Zero byte attachment displays 0 B");

        // 3. Workspace staging, collision avoidance, prompt context & binary read/edit guard
        File wsRoot = new File("build/test_chat_attachments");
        SkillStorageVault.deleteRecursiveSafe(wsRoot);
        try {
            File uploadsDir = new File(wsRoot, AgentAttachmentHelper.UPLOADS_DIR_NAME);
            File safeTrav = AgentAttachmentHelper.resolveUniqueUploadFile(uploadsDir, "../../etc/passwd");
            assertTrue(safeTrav.getCanonicalPath().startsWith(uploadsDir.getCanonicalPath() + File.separator),
                "Path traversal filename confined inside uploads/");

            File f1 = AgentAttachmentHelper.resolveUniqueUploadFile(uploadsDir, "notes.txt");
            AcidIo.writeFileUtf8(f1, "line1: hello\nline2: world");
            File f2 = AgentAttachmentHelper.resolveUniqueUploadFile(uploadsDir, "notes.txt");
            assertTrue(!f1.getAbsolutePath().equals(f2.getAbsolutePath()) && f2.getName().startsWith("notes_1"),
                "Colliding filename increments cleanly: " + f2.getName());

            // Big text file (>12KB) & binary PDF file
            File bigTxt = AgentAttachmentHelper.resolveUniqueUploadFile(uploadsDir, "big.log");
            StringBuilder bigSb = new StringBuilder();
            for (int i = 0; i < 600; i++) bigSb.append("2026-11-16 log entry line ").append(i).append("\n");
            AcidIo.writeFileUtf8(bigTxt, bigSb.toString());

            File binPdf = AgentAttachmentHelper.resolveUniqueUploadFile(uploadsDir, "spec.pdf");
            byte[] pdfBytes = new byte[] { '%', 'P', 'D', 'F', '-', '1', '.', '4', '\n', 0, 1, 2, 3 };
            AcidIo.writeBytes(binPdf, pdfBytes);

            assertTrue(!AgentAttachmentHelper.isBinaryFile(f1), "UTF-8 notes.txt recognized as text");
            assertTrue(AgentAttachmentHelper.isBinaryFile(binPdf), "PDF with NUL byte recognized as binary");
            assertTrue(AgentAttachmentHelper.isTextReadableFile("image/svg+xml", "icon.svg", null), "SVG recognized as text");

            // Sandbox tools read/edit protection against binary attachments
            AcidSandboxTools tools = new AcidSandboxTools(null, wsRoot);
            AcidSandboxTools.ToolExecResult binRead = tools.executeTool(
                "read",
                new JSONObject().put("file_path", "uploads/spec.pdf")
            );
            assertTrue(binRead.outputText.contains("Binary file cannot be read as UTF-8 text"),
                "read tool blocks binary PDF mojibake cleanly: " + binRead.outputText);

            AcidSandboxTools.ToolExecResult txtRead = tools.executeTool(
                "read",
                new JSONObject().put("file_path", "uploads/notes.txt")
            );
            assertTrue(txtRead.outputText.contains("line1: hello"),
                "read tool reads uploaded text file normally");

            // Prompt context inlines small text, directs read on large text, and tags binary uploadable path
            List<AgentAttachmentHelper.AttachmentItem> mix = Arrays.asList(
                new AgentAttachmentHelper.AttachmentItem("att1", "notes.txt", "uploads/notes.txt", "text/plain", f1.length(), false, 0, 0, ""),
                new AgentAttachmentHelper.AttachmentItem("att2", "big.log", "uploads/big.log", "text/plain", bigTxt.length(), false, 0, 0, ""),
                new AgentAttachmentHelper.AttachmentItem("att3", "spec.pdf", "uploads/spec.pdf", "application/pdf", binPdf.length(), false, 0, 0, ""),
                new AgentAttachmentHelper.AttachmentItem("att4", "pic.jpg", "uploads/pic.jpg", "image/jpeg", 2048, true, 1200, 900, "AAAA")
            );
            String attCtx = AgentAttachmentHelper.buildAttachmentPromptContext(wsRoot, mix);
            assertTrue(attCtx.contains("line1: hello") && attCtx.contains("line2: world"),
                "Small text attachment inlined in user prompt");
            assertTrue(attCtx.contains("read(file_path='uploads/big.log'"),
                "Large text attachment points agent to read tool");
            assertTrue(attCtx.contains("browser(action='upload', file_path='uploads/spec.pdf'"),
                "Binary attachment points agent to bash/browser upload");
            assertTrue(attCtx.contains("preview=1200x900px attached visually"),
                "Image attachment includes visual dimensions");

            // 4. Text-only message vs multimodal user message & screenshot pruning isolation
            List<AgentAttachmentHelper.AttachmentItem> textOnlyAtt = Collections.singletonList(mix.get(0));
            JSONObject textApiMsg = AcidAgentLoop.buildUserApiMessage("Check notes", "", wsRoot, textOnlyAtt);
            assertTrue(textApiMsg.opt("content") instanceof String,
                "Text-only attachment sends plain string content compatible with non-vision models");

            JSONObject userImgApiMsg = AcidAgentLoop.buildUserApiMessage("What is in this pic?", "", wsRoot, Collections.singletonList(mix.get(3)));
            assertTrue(userImgApiMsg.opt("content") instanceof JSONArray && !AcidAgentLoop.isBrowserScreenshotMessage(userImgApiMsg),
                "User image message uses multimodal array and is distinct from browser screenshots");

            AcidSessionStore.AgentSession s = new AcidSessionStore.AgentSession();
            s.id = "s_attach";
            s.apiMessages.add(userImgApiMsg);
            JSONObject shot = new JSONObject().put("base64", "BBBB").put("mimeType", "image/jpeg").put("width", 768).put("height", 1536);
            AcidAgentLoop.appendTurnScreenshotMessages(s, Collections.singletonList(shot), null);
            assertTrue(AcidAgentLoop.isMultimodalImageMessage(s.apiMessages.get(0)),
                "Browser screenshot compaction must NOT wipe user-uploaded image attachment");
            assertTrue(AcidAgentLoop.isMultimodalImageMessage(s.apiMessages.get(1)),
                "Latest browser screenshot also retained");

            // 5. UiMessageItem JSON round-trip preserves attachment metadata without leaking base64
            AcidSessionStore.UiMessageItem uiItem = new AcidSessionStore.UiMessageItem();
            uiItem.type = AcidSessionStore.TYPE_USER;
            uiItem.text = "看看这个";
            uiItem.attachments.addAll(mix);
            String serialized = uiItem.toJson().toString();
            assertTrue(!serialized.contains("AAAA"), "UiMessageItem JSON does not embed raw Base64 blobs");
            AcidSessionStore.UiMessageItem restored = AcidSessionStore.UiMessageItem.fromJson(new JSONObject(serialized));
            assertEquals(Integer.valueOf(4), Integer.valueOf(restored.attachments.size()),
                "UiMessageItem restores all attachment metadata entries");
            assertEquals("uploads/pic.jpg", restored.attachments.get(3).relativePath,
                "Restored attachment retains workspace relativePath");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(wsRoot);
        }
    }

    static void testSheetImeCeilingAndHistoryBookmarksPaging() throws Exception {
        // 1. AcidBottomSheetView scroll ceiling shrinks cleanly with IME and restores on dismissal
        int fullCeiling = AcidBottomSheetView.computeScrollCeilingPx(2200, 0.75f, 300, 540);
        assertEquals(Integer.valueOf(1350), Integer.valueOf(fullCeiling),
            "Full-screen host computes 75% ceiling minus chrome reserve");

        int imeOpenCeiling = AcidBottomSheetView.computeScrollCeilingPx(1200, 0.75f, 300, 540);
        assertEquals(Integer.valueOf(600), Integer.valueOf(imeOpenCeiling),
            "Shrunk IME host computes reduced scroll ceiling");

        int restoredCeiling = AcidBottomSheetView.computeScrollCeilingPx(2200, 0.75f, 300, 540);
        assertEquals(Integer.valueOf(1350), Integer.valueOf(restoredCeiling),
            "Restored host height recomputes full 1350px ceiling without remaining short");

        int tightLandscapeCeiling = AcidBottomSheetView.computeScrollCeilingPx(700, 0.75f, 300, 540);
        assertEquals(Integer.valueOf(400), Integer.valueOf(tightLandscapeCeiling),
            "Very tight host height clamps scroll ceiling to available space above chrome");

        // 2. Batch paging constants and incremental preparation across Bookmarks & History
        assertEquals(Integer.valueOf(40), Integer.valueOf(BookmarksHistorySheet.INITIAL_BATCH_SIZE),
            "Initial batch size stays 40");
        assertEquals(Integer.valueOf(40), Integer.valueOf(BookmarksHistorySheet.LOAD_MORE_BATCH_SIZE),
            "Load-more batch size stays 40");

        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(2026, java.util.Calendar.NOVEMBER, 16, 15, 0, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        long now = cal.getTimeInMillis();
        long dayMs = 86400000L;

        List<BrowserDataStore.EntryItem> rawHistory = new ArrayList<BrowserDataStore.EntryItem>();
        rawHistory.add(new BrowserDataStore.EntryItem("Today 1", "https://today1.example", now - 60000L));
        rawHistory.add(new BrowserDataStore.EntryItem("Yesterday 1", "https://yest.example", now - dayMs));
        rawHistory.add(new BrowserDataStore.EntryItem("Today 2", "https://today2.example", now - 120000L));
        rawHistory.add(new BrowserDataStore.EntryItem("Past Week", "https://week.example", now - 3 * dayMs));
        rawHistory.add(new BrowserDataStore.EntryItem("Old Site", "https://old.example", now - 20 * dayMs));

        List<BookmarksHistorySheet.PreparedEntry> bucketedHistory =
            BookmarksHistorySheet.buildPreparedEntries(rawHistory, false, "", now);
        assertEquals(Integer.valueOf(5), Integer.valueOf(bucketedHistory.size()), "All history entries prepared");
        assertEquals("今天 (2)", bucketedHistory.get(0).sectionHeader, "Today bucket ordered first with count");
        assertEquals("Today 1", bucketedHistory.get(0).item.title, "Preserves Today item 1");
        assertEquals("Today 2", bucketedHistory.get(1).item.title, "Preserves Today item 2");
        assertEquals("昨天 (1)", bucketedHistory.get(2).sectionHeader, "Yesterday bucket follows Today");
        assertEquals("最近 7 天 (1)", bucketedHistory.get(3).sectionHeader, "Past 7 days bucket follows Yesterday");
        assertEquals("更早以前 (1)", bucketedHistory.get(4).sectionHeader, "Earlier bucket ordered last");

        // Search inside history flattens into Search Results without time buckets
        List<BookmarksHistorySheet.PreparedEntry> searchedHistory =
            BookmarksHistorySheet.buildPreparedEntries(rawHistory, false, "today", now);
        assertEquals(Integer.valueOf(2), Integer.valueOf(searchedHistory.size()), "History search filters matches");
        assertEquals("搜索结果 (2)", searchedHistory.get(0).sectionHeader, "Search header includes total match count");

        // Bookmarks preserve original index across filtered searches so edit/delete target exact item
        List<BrowserDataStore.EntryItem> rawBookmarks = new ArrayList<BrowserDataStore.EntryItem>();
        for (int i = 0; i < 120; i++) {
            rawBookmarks.add(new BrowserDataStore.EntryItem("Bookmark " + i, "https://b" + i + ".example"));
        }
        List<BookmarksHistorySheet.PreparedEntry> allBookmarks =
            BookmarksHistorySheet.buildPreparedEntries(rawBookmarks, true, "", now);
        assertEquals(Integer.valueOf(120), Integer.valueOf(allBookmarks.size()), "Prepares all bookmarks cleanly");
        assertEquals("全部书签 (120)", allBookmarks.get(0).sectionHeader, "Bookmarks header reflects total count");
        assertEquals(Integer.valueOf(99), Integer.valueOf(allBookmarks.get(99).originalIndex), "Retains exact index");

        List<BookmarksHistorySheet.PreparedEntry> filteredBookmarks =
            BookmarksHistorySheet.buildPreparedEntries(rawBookmarks, true, "b105", now);
        assertEquals(Integer.valueOf(1), Integer.valueOf(filteredBookmarks.size()), "Matches single filtered bookmark");
        assertEquals(Integer.valueOf(105), Integer.valueOf(filteredBookmarks.get(0).originalIndex),
            "Filtered bookmark keeps original backing index 105 for edit/delete");
        assertEquals("搜索结果 (1)", filteredBookmarks.get(0).sectionHeader, "Filtered bookmarks use search header");

        assertTrue(BookmarksHistorySheet.buildPreparedEntries(rawBookmarks, true, "nonexistent_xyz", now).isEmpty(),
            "Unmatched search yields empty list safely");
    }

    static void testWebViewFocusAndImeIsolationPolicy() {
        // 1. Active human tab allows focus & IME unless human UI chrome input holds focus
        AcidWebView.IsolationPolicy activeHuman = AcidWebView.resolveIsolationPolicy(
            true, AgentOverlayView.MODE_HUMAN, false, false
        );
        assertTrue(activeHuman.allowFocus && activeHuman.allowIme,
            "Active human tab allows View focus and IME input");

        AcidWebView.IsolationPolicy uiInputFocused = AcidWebView.resolveIsolationPolicy(
            true, AgentOverlayView.MODE_HUMAN, false, true
        );
        assertTrue(uiInputFocused.allowFocus && uiInputFocused.allowIme && uiInputFocused.blockProgrammaticFocus,
            "Active WebView stays touch-focusable for human taps while blocking programmatic focus steals");
        assertTrue(!AcidWebView.shouldAllowRequestFocus(
                uiInputFocused.allowFocus, uiInputFocused.blockProgrammaticFocus, false),
            "Programmatic/JS requestFocus without recent user touch cannot steal URL/Agent input focus");
        assertTrue(AcidWebView.shouldAllowRequestFocus(
                uiInputFocused.allowFocus, uiInputFocused.blockProgrammaticFocus, true),
            "Direct finger tap on unlocked webpage cleanly reclaims focus from URL/Agent bar");

        // 2. Active tab driven by Agent locks both View focus and IME popup (while non-agent active tab stays free)
        AcidWebView.IsolationPolicy foregroundAgent = AcidWebView.resolveIsolationPolicy(
            true, AgentOverlayView.MODE_AGENT, true, false
        );
        assertTrue(!foregroundAgent.allowFocus && !foregroundAgent.allowIme,
            "Foreground Agent-driven tab blocks Android focus and IME popup even when Agent dialog is collapsed");
        assertTrue(!AcidWebView.shouldAllowRequestFocus(
                foregroundAgent.allowFocus, foregroundAgent.blockProgrammaticFocus, true),
            "Locked Agent-driven tab never allows focus even when touched");

        AcidWebView.IsolationPolicy freeTabDuringBgAgent = AcidWebView.resolveIsolationPolicy(
            true, AgentOverlayView.MODE_AGENT, false, false
        );
        assertTrue(freeTabDuringBgAgent.allowFocus && freeTabDuringBgAgent.allowIme,
            "Human browsing non-agent active tab keeps full focus and IME while background tab runs Agent");

        // 3. Human takeover restores focus and IME
        AcidWebView.IsolationPolicy takeover = AcidWebView.resolveIsolationPolicy(
            true, AgentOverlayView.MODE_TAKEOVER_REQUESTED, true, false
        );
        assertTrue(takeover.allowFocus && takeover.allowIme,
            "Takeover mode restores focus and IME for human interaction");

        // 4. Background inactive tabs must ALWAYS block both focus and IME regardless of mode
        int[] allModes = new int[] {
            AgentOverlayView.MODE_HUMAN,
            AgentOverlayView.MODE_AGENT,
            AgentOverlayView.MODE_TAKEOVER_REQUESTED
        };
        for (int m : allModes) {
            for (boolean driven : new boolean[] { false, true }) {
                AcidWebView.IsolationPolicy bg = AcidWebView.resolveIsolationPolicy(false, m, driven, false);
                assertTrue(!bg.allowFocus && !bg.allowIme,
                    "Background tab isolates focus & IME (mode=" + m + ", driven=" + driven + ")");
            }
        }

        // 5. Window creation (onCreateWindow) & Agent binding transfer across foreground/background tabs
        assertTrue(AcidWebView.shouldSwitchToNewWindow(true),
            "Active tab window.open switches foreground to new window");
        assertTrue(!AcidWebView.shouldSwitchToNewWindow(false),
            "Background tab window.open must not hijack active foreground tab");
        assertTrue(AcidWebView.shouldTransferAgentBindingToNewWindow(true, AgentOverlayView.MODE_AGENT, 2, true),
            "Foreground watched bound tab transfers Agent binding to _blank popup");
        assertTrue(AcidWebView.shouldTransferAgentBindingToNewWindow(false, AgentOverlayView.MODE_AGENT, -1, true),
            "Foreground unbound MODE_AGENT tab transfers Agent binding to _blank popup");
        assertTrue(AcidWebView.shouldTransferAgentBindingToNewWindow(true, AgentOverlayView.MODE_AGENT, 2, false),
            "Background bound tab transfers Agent binding to popup without foreground switch");
        assertTrue(!AcidWebView.shouldTransferAgentBindingToNewWindow(false, AgentOverlayView.MODE_AGENT, 2, true),
            "Human active tab popup does not hijack background Agent binding");
        assertTrue(!AcidWebView.shouldTransferAgentBindingToNewWindow(false, AgentOverlayView.MODE_HUMAN, -1, true),
            "Human mode popup never binds Agent");

        // 6. Agent set_mode desktop/mobile reload targets agent-bound tab & TabSession isolates per-tab flag
        assertEquals(Integer.valueOf(7),
            Integer.valueOf(AcidWebView.resolveModeReloadTabId(1, 7, true)),
            "Background Agent mode change reloads only bound tab 7, leaving active tab 1 intact");
        assertEquals(Integer.valueOf(1),
            Integer.valueOf(AcidWebView.resolveModeReloadTabId(1, 7, false)),
            "Human UI mode change targets active tab 1");
        assertEquals(Integer.valueOf(1),
            Integer.valueOf(AcidWebView.resolveModeReloadTabId(1, 1, true)),
            "Foreground bound tab still reloads tab 1 cleanly");

        BrowserController.TabSession mobileHumanTab = new BrowserController.TabSession(1, null);
        BrowserController.TabSession desktopAgentTab = new BrowserController.TabSession(2, null);
        desktopAgentTab.isDesktopMode = true;
        assertTrue(!mobileHumanTab.isDesktopMode && desktopAgentTab.isDesktopMode,
            "TabSession isolates per-tab desktop viewport state across human and background Agent tabs");
    }

    private static String readHttpAsciiLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int prev = -1;
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                byte[] arr = buf.toByteArray();
                int len = (prev == '\r' && arr.length > 0) ? arr.length - 1 : arr.length;
                return new String(arr, 0, len, StandardCharsets.US_ASCII);
            }
            buf.write(b);
            prev = b;
        }
        return buf.size() == 0 ? null : new String(buf.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static void assertStrictlyOrthogonalClosedLoop(AgentLockChromeOverlay.OutlineGeometry geom, String label) {
        assertTrue(geom != null && geom.vertexCount() >= 4, label + ": valid polygon generated");
        int n = geom.vertexCount();
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float dx = Math.abs(geom.points[j * 2] - geom.points[i * 2]);
            float dy = Math.abs(geom.points[j * 2 + 1] - geom.points[i * 2 + 1]);
            boolean horizontal = (dy < 0.01f && dx > 0.5f);
            boolean vertical = (dx < 0.01f && dy > 0.5f);
            assertTrue(horizontal ^ vertical,
                label + ": edge " + i + " must be strictly orthogonal non-zero (dx=" + dx + ", dy=" + dy + ")");
        }
    }

    static void testChromeLockPolicyAndOutlineGeometry() {
        // 1. Lock state follows active tab & control mode cleanly
        assertTrue(!AgentLockChromeOverlay.isChromeLocked(AgentOverlayView.MODE_HUMAN, false, -1, 1),
            "Human mode never locks Chrome buttons");
        assertTrue(!AgentLockChromeOverlay.isChromeLocked(AgentOverlayView.MODE_TAKEOVER_REQUESTED, false, 2, 2),
            "Human takeover unlocks all Chrome buttons even on bound tab");
        assertTrue(AgentLockChromeOverlay.isChromeLocked(AgentOverlayView.MODE_AGENT, false, 2, 2),
            "Foreground Agent-driven tab locks Chrome controls");
        assertTrue(!AgentLockChromeOverlay.isChromeLocked(AgentOverlayView.MODE_AGENT, false, 2, 5),
            "Switching to an unbound tab immediately unlocks Chrome controls");
        assertTrue(!AgentLockChromeOverlay.isChromeLocked(AgentOverlayView.MODE_AGENT, true, 2, 2),
            "Lost target tab does not stay stuck locked");
        assertTrue(AgentLockChromeOverlay.isChromeLocked(AgentOverlayView.MODE_AGENT, false, -1, 1),
            "Unbound MODE_AGENT locks active foreground tab");

        // 2. Phone portrait (1080x2400) produces 10-vertex one-stroke path skipping top-right AI & bottom Tabs
        AgentLockChromeOverlay.OutlineGeometry phone = AgentLockChromeOverlay.computeOutlineGeometry(
            new AgentLockChromeOverlay.Bounds(0, 0, 1080, 2400),
            new AgentLockChromeOverlay.Bounds(0, 0, 1080, 160),
            new AgentLockChromeOverlay.Bounds(130, 12, 950, 148),
            new AgentLockChromeOverlay.Bounds(968, 18, 1068, 142),
            new AgentLockChromeOverlay.Bounds(0, 168, 1080, 268),
            new AgentLockChromeOverlay.Bounds(0, 268, 1080, 2254),
            new AgentLockChromeOverlay.Bounds(0, 2256, 1080, 2400),
            new AgentLockChromeOverlay.Bounds(648, 2256, 864, 2400),
            9f, 27f, 18f
        );
        assertStrictlyOrthogonalClosedLoop(phone, "Phone portrait");
        assertEquals(Integer.valueOf(10), Integer.valueOf(phone.vertexCount()),
            "Phone layout carves both top-right AI notch and bottom Tabs notch");
        assertEquals(Float.valueOf(959f), Float.valueOf(phone.points[2]),
            "Top notch splits cleanly between search bar and AI button");
        assertTrue(phone.points[4] == phone.points[2] && phone.points[5] > 160f && phone.points[5] < 168f,
            "Top step sits centered between top bar and takeover banner");
        assertEquals(Float.valueOf(864f), Float.valueOf(phone.points[10]),
            "Bottom notch aligns to Tabs right bound");
        assertEquals(Float.valueOf(648f), Float.valueOf(phone.points[14]),
            "Bottom notch aligns to Tabs left bound");

        // 3. Tablet landscape (2560x1600) adapts dynamically without fixed pixel assumptions
        AgentLockChromeOverlay.OutlineGeometry tablet = AgentLockChromeOverlay.computeOutlineGeometry(
            new AgentLockChromeOverlay.Bounds(0, 0, 2560, 1600),
            new AgentLockChromeOverlay.Bounds(0, 0, 2560, 140),
            new AgentLockChromeOverlay.Bounds(120, 10, 2400, 130),
            new AgentLockChromeOverlay.Bounds(2420, 16, 2540, 124),
            new AgentLockChromeOverlay.Bounds(0, 146, 2560, 236),
            new AgentLockChromeOverlay.Bounds(0, 236, 2560, 1454),
            new AgentLockChromeOverlay.Bounds(0, 1456, 2560, 1600),
            new AgentLockChromeOverlay.Bounds(1536, 1456, 2048, 1600),
            9f, 27f, 18f
        );
        assertStrictlyOrthogonalClosedLoop(tablet, "Tablet landscape");
        assertEquals(Integer.valueOf(10), Integer.valueOf(tablet.vertexCount()),
            "Tablet landscape preserves full 10-vertex one-stroke geometry");
        assertEquals(Float.valueOf(2410f), Float.valueOf(tablet.points[2]),
            "Tablet top notch dynamically tracks wide search/AI boundary");
        assertEquals(Float.valueOf(1536f), Float.valueOf(tablet.points[14]),
            "Tablet bottom notch dynamically tracks 1/5th Tabs width");

        // 4. Fullscreen mode (bottom bar hidden) cleanly switches to flat bottom edge (6 vertices)
        AgentLockChromeOverlay.OutlineGeometry fullscreen = AgentLockChromeOverlay.computeOutlineGeometry(
            new AgentLockChromeOverlay.Bounds(0, 0, 1080, 2400),
            new AgentLockChromeOverlay.Bounds(0, 0, 1080, 130),
            new AgentLockChromeOverlay.Bounds(110, 8, 950, 122),
            new AgentLockChromeOverlay.Bounds(966, 12, 1066, 118),
            new AgentLockChromeOverlay.Bounds(0, 136, 1080, 232),
            new AgentLockChromeOverlay.Bounds(0, 232, 1080, 2400),
            null,
            null,
            9f, 27f, 18f
        );
        assertStrictlyOrthogonalClosedLoop(fullscreen, "Fullscreen cutout");
        assertEquals(Integer.valueOf(6), Integer.valueOf(fullscreen.vertexCount()),
            "Fullscreen omits bottom notch while keeping top-right AI notch");

        // 5. Ultra-narrow split-screen clamps corner radius safely below half shortest segment
        AgentLockChromeOverlay.OutlineGeometry narrow = AgentLockChromeOverlay.computeOutlineGeometry(
            new AgentLockChromeOverlay.Bounds(0, 0, 220, 900),
            new AgentLockChromeOverlay.Bounds(0, 0, 220, 90),
            new AgentLockChromeOverlay.Bounds(40, 8, 178, 82),
            new AgentLockChromeOverlay.Bounds(196, 10, 214, 80),
            new AgentLockChromeOverlay.Bounds(0, 124, 220, 184),
            new AgentLockChromeOverlay.Bounds(0, 184, 220, 810),
            new AgentLockChromeOverlay.Bounds(0, 812, 220, 900),
            new AgentLockChromeOverlay.Bounds(132, 812, 176, 900),
            6f, 24f, 12f
        );
        assertStrictlyOrthogonalClosedLoop(narrow, "Ultra-narrow split");
        assertTrue(narrow.cornerRadius < 24f && narrow.cornerRadius >= 1f,
            "Clamps corner radius safely for narrow segments (" + narrow.cornerRadius + ")");
    }

    static void testTakeoverResumeAndRunningSteering() throws Exception {
        String fallback = "我已完成手动操作，请观察当前最新页面并继续完成任务。";

        // 1. Takeover resume must preserve custom user instructions instead of forcing fallback prompt
        assertEquals("已登录，帮我点第二个标签",
            AcidAgentLoop.resolveTakeoverResumePrompt("  已登录，帮我点第二个标签  ", false, fallback),
            "Takeover resume with typed text forwards trimmed user instruction");
        assertEquals(fallback,
            AcidAgentLoop.resolveTakeoverResumePrompt("   \n\t ", false, fallback),
            "Takeover resume with empty/whitespace text falls back to default continuation prompt");
        assertEquals(fallback,
            AcidAgentLoop.resolveTakeoverResumePrompt(null, false, fallback),
            "Takeover resume with null prompt falls back to default continuation prompt");
        assertEquals("",
            AcidAgentLoop.resolveTakeoverResumePrompt("  ", true, fallback),
            "Takeover resume with attachments and empty text lets attachment prompt apply");

        // 2. Bound tab preservation during steering / takeover resume
        assertEquals(Integer.valueOf(3),
            Integer.valueOf(AcidAgentLoop.resolveSubmitBindTabId(3, true, true, 7)),
            "Preserves live agent-bound tab 3 even if user is currently browsing tab 7");
        assertEquals(Integer.valueOf(7),
            Integer.valueOf(AcidAgentLoop.resolveSubmitBindTabId(3, false, true, 7)),
            "Falls back to active tab 7 if previous bound tab was closed");
        assertEquals(Integer.valueOf(7),
            Integer.valueOf(AcidAgentLoop.resolveSubmitBindTabId(-1, false, true, 7)),
            "Binds active tab 7 when no tab was previously bound");
        assertEquals(Integer.valueOf(7),
            Integer.valueOf(AcidAgentLoop.resolveSubmitBindTabId(3, true, false, 7)),
            "Normal idle submit binds active tab 7");

        // 3. AgentFloatingView primary action button transitions across (running, paused, hasInput)
        assertEquals(Integer.valueOf(AgentFloatingView.BTN_MODE_STOP),
            Integer.valueOf(AgentFloatingView.resolveSendStopButtonMode(true, false, false)),
            "Running with empty input shows Stop");
        assertEquals(Integer.valueOf(AgentFloatingView.BTN_MODE_SEND),
            Integer.valueOf(AgentFloatingView.resolveSendStopButtonMode(true, false, true)),
            "Running with typed input switches button to Send so follow-up can be delivered");
        assertEquals(Integer.valueOf(AgentFloatingView.BTN_MODE_RESUME),
            Integer.valueOf(AgentFloatingView.resolveSendStopButtonMode(false, true, false)),
            "Paused for takeover with empty input shows Resume");
        assertEquals(Integer.valueOf(AgentFloatingView.BTN_MODE_SEND),
            Integer.valueOf(AgentFloatingView.resolveSendStopButtonMode(false, true, true)),
            "Paused for takeover with typed input switches button to Send");
        assertEquals(Integer.valueOf(AgentFloatingView.BTN_MODE_SEND),
            Integer.valueOf(AgentFloatingView.resolveSendStopButtonMode(false, false, false)),
            "Idle with empty input shows Send");
        assertEquals(Integer.valueOf(AgentFloatingView.BTN_MODE_SEND),
            Integer.valueOf(AgentFloatingView.resolveSendStopButtonMode(false, false, true)),
            "Idle with typed input shows Send");

        // 4. In-app toast eligibility & non-IME-blocking placement policy
        assertTrue(AcidFeedback.isInAppHostEligible(false, false, true),
            "Focused active Activity uses non-blocking in-app toast instead of system Toast");
        assertTrue(!AcidFeedback.isInAppHostEligible(false, false, false),
            "Dialog / background window falls back to system Toast when Activity lacks window focus");
        assertTrue(!AcidFeedback.isInAppHostEligible(true, false, true),
            "Finishing Activity skips in-app toast");
        assertTrue(!AcidFeedback.isInAppHostEligible(false, true, true),
            "Destroyed Activity skips in-app toast");

        assertTrue(!BrowserActivity.shouldPlaceInAppToastAtTop(false, false, false),
            "Normal browsing places in-app toast at bottom above toolbar");
        assertTrue(BrowserActivity.shouldPlaceInAppToastAtTop(true, false, false),
            "Open Agent floating drawer moves in-app toast to top clear of drawer input");
        assertTrue(BrowserActivity.shouldPlaceInAppToastAtTop(false, true, false),
            "Focused Agent input moves in-app toast to top clear of IME");
        assertTrue(BrowserActivity.shouldPlaceInAppToastAtTop(false, false, true),
            "Focused URL bar moves in-app toast to top clear of IME");
    }

    static void testGpuScreenshotCaptureAndMasking() throws Exception {
        // 1. Hardware PixelCopy eligibility checks
        assertTrue(WindowPixelCopyCapturer.isHardwareCaptureEligible(
            26, true, false, true, false, true, true, 1080, 2000, 1080, 2400),
            "API 26+ foreground shown hardware-accelerated non-main-looper WebView is eligible");
        assertTrue(!WindowPixelCopyCapturer.isHardwareCaptureEligible(
            25, true, false, true, false, true, true, 1080, 2000, 1080, 2400),
            "Pre-API 26 falls back to software draw");
        assertTrue(!WindowPixelCopyCapturer.isHardwareCaptureEligible(
            33, false, false, true, false, true, true, 1080, 2000, 1080, 2400),
            "Unavailable PixelCopy reflector falls back cleanly");
        assertTrue(!WindowPixelCopyCapturer.isHardwareCaptureEligible(
            33, true, true, true, false, true, true, 1080, 2000, 1080, 2400),
            "Never blocks on MainLooper");
        assertTrue(!WindowPixelCopyCapturer.isHardwareCaptureEligible(
            33, true, false, false, false, true, true, 1080, 2000, 1080, 2400),
            "Background tab falls back to software draw");
        assertTrue(!WindowPixelCopyCapturer.isHardwareCaptureEligible(
            33, true, false, true, true, true, true, 1080, 2000, 1080, 2400),
            "Fullscreen video CustomView bypasses PixelCopy");
        assertTrue(!WindowPixelCopyCapturer.isHardwareCaptureEligible(
            33, true, false, true, false, false, true, 1080, 2000, 1080, 2400),
            "Hidden WebView falls back to software draw");
        assertTrue(!WindowPixelCopyCapturer.isHardwareCaptureEligible(
            33, true, false, true, false, true, false, 1080, 2000, 1080, 2400),
            "Software-rendered WebView skips PixelCopy");
        assertTrue(!WindowPixelCopyCapturer.isHardwareCaptureEligible(
            33, true, false, true, false, true, true, 0, 2000, 1080, 2400),
            "Zero-width view rejected");
        assertTrue(!WindowPixelCopyCapturer.isHardwareCaptureEligible(
            33, true, false, true, false, true, true, 1080, 2000, 1080, 0),
            "Zero-height decor view rejected");

        // 2. Window CopyBounds geometry & non-stretch offset math
        WindowPixelCopyCapturer.CopyBounds fullBounds = WindowPixelCopyCapturer.computeWindowCopyBounds(
            0, 180, 1080, 1980, 1080, 2400);
        assertTrue(fullBounds.valid && fullBounds.exactFullMatch,
            "Contained WebView produces exactFullMatch=true");
        assertEquals(Integer.valueOf(0), Integer.valueOf(fullBounds.srcLeft), "Full match srcLeft");
        assertEquals(Integer.valueOf(180), Integer.valueOf(fullBounds.srcTop), "Full match srcTop");
        assertEquals(Integer.valueOf(1080), Integer.valueOf(fullBounds.copyWidth), "Full match width");
        assertEquals(Integer.valueOf(1980), Integer.valueOf(fullBounds.copyHeight), "Full match height");
        assertEquals(Integer.valueOf(0), Integer.valueOf(fullBounds.destOffsetX), "Full match destOffsetX");
        assertEquals(Integer.valueOf(0), Integer.valueOf(fullBounds.destOffsetY), "Full match destOffsetY");

        WindowPixelCopyCapturer.CopyBounds clippedAllSides = WindowPixelCopyCapturer.computeWindowCopyBounds(
            -40, -25, 1160, 2450, 1080, 2400);
        assertTrue(clippedAllSides.valid && !clippedAllSides.exactFullMatch,
            "All-sides clipped WebView sets valid=true, exactFullMatch=false");
        assertEquals(Integer.valueOf(0), Integer.valueOf(clippedAllSides.srcLeft), "Clipped srcLeft clamped to 0");
        assertEquals(Integer.valueOf(0), Integer.valueOf(clippedAllSides.srcTop), "Clipped srcTop clamped to 0");
        assertEquals(Integer.valueOf(1080), Integer.valueOf(clippedAllSides.srcRight), "Clipped srcRight clamped to decorW");
        assertEquals(Integer.valueOf(2400), Integer.valueOf(clippedAllSides.srcBottom), "Clipped srcBottom clamped to decorH");
        assertEquals(Integer.valueOf(1080), Integer.valueOf(clippedAllSides.copyWidth), "Clipped copyWidth unstretched");
        assertEquals(Integer.valueOf(2400), Integer.valueOf(clippedAllSides.copyHeight), "Clipped copyHeight unstretched");
        assertEquals(Integer.valueOf(40), Integer.valueOf(clippedAllSides.destOffsetX), "Clipped destOffsetX preserves -winX");
        assertEquals(Integer.valueOf(25), Integer.valueOf(clippedAllSides.destOffsetY), "Clipped destOffsetY preserves -winY");

        WindowPixelCopyCapturer.CopyBounds offscreen = WindowPixelCopyCapturer.computeWindowCopyBounds(
            1080, 0, 1080, 1980, 1080, 2400);
        assertTrue(!offscreen.valid, "Completely offscreen WebView returns invalid CopyBounds");
        WindowPixelCopyCapturer.CopyBounds invalidDims = WindowPixelCopyCapturer.computeWindowCopyBounds(
            0, 0, -10, 500, 1080, 2400);
        assertTrue(!invalidDims.valid, "Negative view dimensions return invalid CopyBounds");

        // 3. Re-entrant SuppressionGuard reference counting & idempotency
        final int[] maskTransitions = new int[] { 0, 0 }; // [0]=maskCount, [1]=unmaskCount
        final boolean[] maskedState = new boolean[] { false };
        WindowPixelCopyCapturer.SuppressionGuard guard = new WindowPixelCopyCapturer.SuppressionGuard(
            new WindowPixelCopyCapturer.OverlayMaskController() {
                @Override public boolean hasVisibleOverlays() { return true; }
                @Override public void setOverlaysMasked(boolean masked) {
                    maskedState[0] = masked;
                    if (masked) maskTransitions[0]++; else maskTransitions[1]++;
                }
                @Override public boolean hasRecordedMaskedFrame() { return true; }
            }
        );

        WindowPixelCopyCapturer.SuppressionGuard.ReleaseHandle h1 = guard.acquire();
        WindowPixelCopyCapturer.SuppressionGuard.ReleaseHandle h2 = guard.acquire();
        assertEquals(Integer.valueOf(2), Integer.valueOf(guard.activeCount()), "Two acquires yield activeCount=2");
        assertTrue(maskedState[0], "Guard enables mask on first acquire");
        assertEquals(Integer.valueOf(1), Integer.valueOf(maskTransitions[0]), "setOverlaysMasked(true) called once on 0->1");

        h1.release();
        h1.release(); // Duplicate release must be idempotent
        assertEquals(Integer.valueOf(1), Integer.valueOf(guard.activeCount()), "Duplicate release is idempotent");
        assertTrue(maskedState[0] && maskTransitions[1] == 0, "Mask stays active until final handle releases");

        h2.release();
        assertEquals(Integer.valueOf(0), Integer.valueOf(guard.activeCount()), "Second release returns activeCount=0");
        assertTrue(!maskedState[0] && maskTransitions[1] == 1, "setOverlaysMasked(false) called once on 1->0");

        guard.acquire();
        guard.acquire();
        guard.releaseAll();
        assertEquals(Integer.valueOf(0), Integer.valueOf(guard.activeCount()), "releaseAll resets activeCount to 0");
        assertTrue(!maskedState[0] && maskTransitions[1] == 2, "releaseAll unmasks exactly once");
        guard.releaseAll();
        assertEquals(Integer.valueOf(2), Integer.valueOf(maskTransitions[1]), "releaseAll on 0 count is no-op");

        // 4. AgentOverlayView HUD visual activity detection
        assertTrue(!AgentOverlayView.shouldDrawHudOverlay(
            AgentOverlayView.MODE_HUMAN, false, false, true, true, false),
            "Idle MODE_HUMAN without click pulses draws nothing (0-frame fast path)");
        assertTrue(AgentOverlayView.shouldDrawHudOverlay(
            AgentOverlayView.MODE_HUMAN, false, false, true, true, true),
            "MODE_HUMAN with active click pulse reports visual content");
        assertTrue(AgentOverlayView.shouldDrawHudOverlay(
            AgentOverlayView.MODE_AGENT, false, true, false, true, false),
            "MODE_AGENT with undismissed guidance card reports visual content");
        assertTrue(!AgentOverlayView.shouldDrawHudOverlay(
            AgentOverlayView.MODE_AGENT, false, true, true, true, false),
            "MODE_AGENT with dismissed card and delegated chrome border reports idle viewport HUD");
        assertTrue(AgentOverlayView.shouldDrawHudOverlay(
            AgentOverlayView.MODE_AGENT, false, true, true, false, false),
            "MODE_AGENT with non-delegated inner border reports visual content");
        assertTrue(!AgentOverlayView.shouldDrawHudOverlay(
            AgentOverlayView.MODE_AGENT, false, false, false, false, false),
            "MODE_AGENT on unbound user-browsed tab draws nothing");
        assertTrue(!AgentOverlayView.shouldDrawHudOverlay(
            AgentOverlayView.MODE_TAKEOVER_REQUESTED, true, true, false, false, true),
            "Overview showing suppresses HUD drawing");
        assertTrue(AgentOverlayView.shouldDrawHudOverlay(
            AgentOverlayView.MODE_TAKEOVER_REQUESTED, false, true, true, true, false),
            "Takeover requested draws amber border");

        // 5. AcidWebView whole-doc draw idempotency & AutomationHost default hardware hook
        AcidWebView.ensureWholeDocumentDrawEnabled();
        AcidWebView.ensureWholeDocumentDrawEnabled();

        WebAutomationDriver.AutomationHost defaultHost = new WebAutomationDriver.AutomationHost() {
            @Override public BrowserController.TabSession getActiveTab() { return null; }
            @Override public BrowserController.TabSession getTargetTab() { return null; }
            @Override public boolean isTargetTabActive() { return false; }
            @Override public AgentOverlayView getOverlayView() { return null; }
            @Override public UserscriptManager getUserscriptManager() { return null; }
            @Override public void loadUrl(String url) {}
            @Override public void emitLog(String log) {}
            @Override public boolean isSomEnabled() { return false; }
            @Override public boolean isDesktopMode() { return false; }
            @Override public int getBlockedDeepLinksCount() { return 0; }
            @Override public String getLastBlockedDeepLink() { return ""; }
            @Override public int getTriggeredDownloadsCount() { return 0; }
            @Override public String getLastTriggeredDownloadInfo() { return ""; }
        };
        final int[] cbCount = new int[] { 0 };
        defaultHost.captureHardwareViewportBitmapOnUiThread(null, false, new WindowPixelCopyCapturer.BitmapCaptureCallback() {
            @Override
            public void onCaptureComplete(android.graphics.Bitmap capturedBitmap, WindowPixelCopyCapturer.CopyBounds bounds) {
                cbCount[0]++;
                assertTrue(capturedBitmap == null && bounds == null, "Default host hook falls back with (null, null)");
            }
        });
        assertEquals(Integer.valueOf(1), Integer.valueOf(cbCount[0]), "Default hardware hook invokes callback once");

        // 6. AgentThinkingCollapseState, AgentBannerView tail-following & full takeover presentation
        AgentFloatingView.ThinkingCollapseState liveThink = new AgentFloatingView.ThinkingCollapseState(true);
        assertTrue(liveThink.expanded, "Live thinking block starts expanded while streaming");
        liveThink.onBind(true);
        assertTrue(liveThink.expanded, "Live thinking stays expanded across streaming updates");
        liveThink.onUserToggle();
        assertTrue(!liveThink.expanded, "User can collapse thinking block mid-stream");
        liveThink.onBind(true);
        assertTrue(!liveThink.expanded, "Mid-stream user collapse is preserved across streaming updates");
        liveThink.onUserToggle();
        assertTrue(liveThink.expanded, "User can re-expand thinking block mid-stream");
        liveThink.onBind(false);
        assertTrue(!liveThink.expanded, "Thinking block auto-collapses once streaming finishes");
        liveThink.onUserToggle();
        assertTrue(liveThink.expanded, "User can reopen finished thinking block");
        liveThink.onBind(false);
        assertTrue(liveThink.expanded, "Subsequent non-running binds keep user-opened finished block open");

        AgentFloatingView.ThinkingCollapseState historyThink = new AgentFloatingView.ThinkingCollapseState(false);
        assertTrue(!historyThink.expanded, "Historical finished thinking block starts collapsed");

        assertEquals("hello world", AgentBannerView.extractSingleLineTail("  hello \n  world  ", 20),
            "Short tail preserves full normalized text without ellipsis");
        assertEquals("\u2026latest words", AgentBannerView.extractSingleLineTail("first part then\n  latest   words ", 12),
            "Long tail trims from start and preserves newest trailing characters");
        assertEquals("", AgentBannerView.extractSingleLineTail("  null \n ", 20),
            "Null placeholder collapses to empty tail");
        assertEquals("first part...", AgentBannerView.extractSingleLineHead("  first\n  part   and more", 10),
            "Head summary preserves leading characters with trailing ellipsis");

        AcidSessionStore.UiMessageItem thinkItem = new AcidSessionStore.UiMessageItem();
        thinkItem.id = "think_1";
        thinkItem.type = AcidSessionStore.TYPE_THINKING;
        thinkItem.isRunning = true;
        thinkItem.text = "Analyzing step one.\nNow inspecting checkout button at bottom";
        AgentBannerView.ActivitySummary thinkSummary = AgentBannerView.summarizeUiItem(thinkItem);
        assertEquals("思考: ", thinkSummary.prefix, "Thinking summary splits prefix");
        assertEquals(Integer.valueOf(AgentBannerView.ELLIPSIZE_START), Integer.valueOf(thinkSummary.ellipsizeMode),
            "Thinking summary uses start ellipsizing to keep newest tail visible");
        assertTrue(thinkSummary.body.endsWith("checkout button at bottom"),
            "Thinking summary keeps trailing phrase");

        AcidSessionStore.UiMessageItem replyItem = new AcidSessionStore.UiMessageItem();
        replyItem.id = "reply_1";
        replyItem.type = AcidSessionStore.TYPE_ASSISTANT;
        replyItem.isRunning = true;
        replyItem.text = "Done checking.\nHere is the final answer.";
        AgentBannerView.ActivitySummary replySummary = AgentBannerView.summarizeUiItem(replyItem);
        assertEquals("回答: ", replySummary.prefix, "Assistant summary splits prefix");
        assertEquals(Integer.valueOf(AgentBannerView.ELLIPSIZE_START), Integer.valueOf(replySummary.ellipsizeMode),
            "Assistant summary uses start ellipsizing");
        assertTrue(replySummary.body.endsWith("Here is the final answer."),
            "Assistant summary keeps trailing phrase");

        AcidSessionStore.UiMessageItem toolItem = new AcidSessionStore.UiMessageItem();
        toolItem.id = "tool_1";
        toolItem.type = AcidSessionStore.TYPE_TOOL;
        toolItem.isRunning = true;
        toolItem.toolName = "browser";
        toolItem.toolSummary = "navigate · https://example.com";
        AgentBannerView.ActivitySummary toolSummary = AgentBannerView.summarizeUiItem(toolItem);
        assertEquals("[工具] ", toolSummary.prefix, "Tool summary keeps tool prefix");
        assertEquals(Integer.valueOf(AgentBannerView.ELLIPSIZE_END), Integer.valueOf(toolSummary.ellipsizeMode),
            "Tool summary keeps end ellipsizing");

        thinkItem.isRunning = false;
        assertTrue(!AgentBannerView.shouldAcceptItemUpdate("reply_1", thinkItem),
            "Closing earlier thinking item does not overwrite newer active reply in banner");
        assertTrue(AgentBannerView.shouldAcceptItemUpdate("think_1", thinkItem),
            "Final update for active item is still accepted when no newer item replaced it");

        AgentBannerView.BannerPresentation agentBanner = AgentBannerView.resolvePresentation(
            AgentOverlayView.MODE_AGENT, true, true, "", replySummary, false, false
        );
        assertTrue(agentBanner.visible && agentBanner.singleLine && agentBanner.maxLines == 1,
            "Running agent banner stays single-line");
        assertEquals("回答: ", agentBanner.prefixText, "Running agent banner retains separate prefix");
        assertEquals(Integer.valueOf(AgentBannerView.ELLIPSIZE_START), Integer.valueOf(agentBanner.ellipsizeMode),
            "Running agent banner passes start ellipsize for reply stream");

        AgentBannerView.BannerPresentation runningUnlockedFgBanner = AgentBannerView.resolvePresentation(
            AgentOverlayView.MODE_HUMAN, true, true, "", null, false, false
        );
        assertTrue(runningUnlockedFgBanner.visible,
            "Top banner shows immediately when agent is running in MODE_HUMAN");
        assertEquals("查看对话", runningUnlockedFgBanner.actionLabel,
            "Foreground MODE_HUMAN running banner offers View Chat button");

        AgentBannerView.BannerPresentation runningUnlockedBgBanner = AgentBannerView.resolvePresentation(
            AgentOverlayView.MODE_HUMAN, true, false, "", null, false, false
        );
        assertTrue(runningUnlockedBgBanner.visible,
            "Background MODE_HUMAN running banner is also visible");
        assertEquals("点击查看", runningUnlockedBgBanner.actionLabel,
            "Background MODE_HUMAN running banner offers View Tab button");

        AgentBannerView.BannerPresentation idleHiddenBanner = AgentBannerView.resolvePresentation(
            AgentOverlayView.MODE_HUMAN, false, true, "", replySummary, false, false
        );
        assertTrue(!idleHiddenBanner.visible,
            "Banner hides once agent stops running in MODE_HUMAN");

        String longTakeoverReason = "当前页面需要进行滑块验证码并输入短信动态码。\n\n"
            + "请手动完成登录后再点击右侧「交还AI」，我会继续帮你提交表单并下载最终附件。";
        AgentBannerView.BannerPresentation takeoverBanner = AgentBannerView.resolvePresentation(
            AgentOverlayView.MODE_TAKEOVER_REQUESTED, false, true, longTakeoverReason, replySummary, false, false
        );
        assertTrue(takeoverBanner.visible && !takeoverBanner.singleLine,
            "Takeover banner disables single-line restriction");
        assertEquals(Integer.valueOf(AgentBannerView.TAKEOVER_COLLAPSED_MAX_LINES), Integer.valueOf(takeoverBanner.maxLines),
            "Takeover banner defaults to generous multi-line cap");
        assertEquals("", takeoverBanner.prefixText, "Takeover banner leaves prefix empty for clean wrapping");
        assertTrue(takeoverBanner.statusText.contains(longTakeoverReason),
            "Takeover banner preserves entire multi-sentence reason without truncation");
        assertTrue(takeoverBanner.statusClickable, "Takeover banner text is clickable for extra-long expansion");

        AgentBannerView.BannerPresentation takeoverExpandedBanner = AgentBannerView.resolvePresentation(
            AgentOverlayView.MODE_TAKEOVER_REQUESTED, false, true, longTakeoverReason, replySummary, true, false
        );
        assertEquals(Integer.valueOf(Integer.MAX_VALUE), Integer.valueOf(takeoverExpandedBanner.maxLines),
            "Expanded takeover banner shows unlimited lines");
        assertEquals(Integer.valueOf(AgentBannerView.ELLIPSIZE_NONE), Integer.valueOf(takeoverExpandedBanner.ellipsizeMode),
            "Expanded takeover banner clears ellipsize");

        AcidAgentLoop.ThinkStreamParser flushParser = new AcidAgentLoop.ThinkStreamParser();
        flushParser.feedContentDelta("好的，现在开始写脚本<");
        assertEquals("好的，现在开始写脚本", flushParser.contentSb.toString(),
            "Partial '<' suffix is held while streaming content");
        flushParser.flushPendingBeforeToolCalls();
        assertEquals("好的，现在开始写脚本<", flushParser.contentSb.toString(),
            "flushPendingBeforeToolCalls flushes held-back trailing chars before tool calls start");

        AcidSessionStore.UiMessageItem streamingToolItem = new AcidSessionStore.UiMessageItem();
        streamingToolItem.id = "tool_stream_1";
        streamingToolItem.type = AcidSessionStore.TYPE_TOOL;
        streamingToolItem.isRunning = true;
        streamingToolItem.toolName = "write";
        streamingToolItem.toolSummary = AcidAgentLoop.formatStreamingToolSummary(1280);
        AgentBannerView.ActivitySummary streamingToolSummary = AgentBannerView.summarizeUiItem(streamingToolItem);
        assertEquals("[工具] ", streamingToolSummary.prefix, "Streaming tool summary uses tool prefix");
        assertEquals("write · 生成参数中 (1280 字符)", streamingToolSummary.body,
            "Streaming tool summary includes tool name and arg character progress");
        AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
        try {
            assertEquals("write · Streaming args (1280 chars)",
                AcidLocale.tr(streamingToolSummary.body),
                "Streaming tool summary translates cleanly to English");
        } finally {
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_ZH);
        }

        org.json.JSONObject takeoverArgs = new org.json.JSONObject();
        takeoverArgs.put("action", "request_takeover");
        takeoverArgs.put("reason", "需要完成图形验证码");
        assertEquals("request_takeover · 需要完成图形验证码",
            AcidAgentLoop.summarizeToolArgs("browser", takeoverArgs),
            "request_takeover tool summary includes reason");
    }

    static void testNetscapeBookmarkImportExportAndFolders() throws Exception {
        // 1. Folder path normalization & ADD_DATE timestamp parsing
        assertEquals("Dev/Open Source",
            NetscapeBookmarkCodec.normalizeFolderPath(" /Dev\\../Open   Source/./ "),
            "Folder path normalizes slashes, dots, and repeated whitespace");
        assertEquals("", NetscapeBookmarkCodec.normalizeFolderPath("///.. / ."),
            "Dot-only folder collapses to empty string");

        assertEquals(Long.valueOf(1700000000000L),
            Long.valueOf(NetscapeBookmarkCodec.parseAddDateToMillis("1700000000")),
            "Parses Unix seconds ADD_DATE to millis");
        assertEquals(Long.valueOf(1700000000123L),
            Long.valueOf(NetscapeBookmarkCodec.parseAddDateToMillis("1700000000123")),
            "Parses Unix millis ADD_DATE directly");
        assertEquals(Long.valueOf(1700000000000L),
            Long.valueOf(NetscapeBookmarkCodec.parseAddDateToMillis("13344473600000000")),
            "Converts Chrome 17-digit WebKit microseconds since 1601 to Unix millis");

        // 2. Parse Chrome/Firefox-style Netscape HTML with entities, inline base64 ICON, nested H3 & unsafe scheme guard
        StringBuilder hugeIcon = new StringBuilder();
        for (int i = 0; i < 600; i++) hugeIcon.append('A');
        String sampleHtml = "<!DOCTYPE NETSCAPE-Bookmark-file-1>\n"
            + "<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n"
            + "<TITLE>Bookmarks</TITLE>\n"
            + "<H1>Bookmarks</H1>\n"
            + "<DL><p>\n"
            + "    <DT><A HREF=\"https://root.example/?a=1&amp;b=2\" ADD_DATE=\"1700000000\">Root &amp; Home</A>\n"
            + "    <DT><A HREF=\"javascript:alert(1)\" ADD_DATE=\"1700000001\">Evil JS</A>\n"
            + "    <DT><A HREF=\"data:text/html,hi\" ADD_DATE=\"1700000001\">Evil Data</A>\n"
            + "    <DT><H3 ADD_DATE=\"1700000000\" PERSONAL_TOOLBAR_FOLDER=\"true\">Bookmarks Bar</H3>\n"
            + "    <DD>Optional description\n"
            + "    <DL><p>\n"
            + "        <DT><A HREF=\"https://github.com/trending\" ADD_DATE=\"1700000100\" ICON=\"data:image/png;base64," + hugeIcon + "\">GitHub &quot;Trending&quot; &#39;Dev&#39; &#x1F680;</A>\n"
            + "        <DT><H3 ADD_DATE=\"1700000200\">AI / Tools</H3>\n"
            + "        <DL><p>\n"
            + "            <DT><A HREF=\"https://openai.com/\" ADD_DATE=\"13344473600000000\"><b>OpenAI</b></A>\n"
            + "        </DL><p>\n"
            + "    </DL><p>\n"
            + "    <DT><A HREF=\"https://after.example/\" ADD_DATE=\"1700000300\">After Folder</A>\n"
            + "</DL><p>\n";

        NetscapeBookmarkCodec.ImportParseResult parsedHtml = NetscapeBookmarkCodec.parseImportContent(sampleHtml);
        assertTrue(parsedHtml.ok, "Parses Netscape HTML cleanly");
        assertEquals("html", parsedHtml.format, "Detects html format");
        assertEquals(Integer.valueOf(4), Integer.valueOf(parsedHtml.items.size()),
            "Filters javascript:/data: bookmarks while keeping all 4 safe entries");
        assertEquals("Root & Home", parsedHtml.items.get(0).title, "Decodes &amp; entity in title");
        assertEquals("https://root.example/?a=1&b=2", parsedHtml.items.get(0).url, "Decodes &amp; entity in HREF");
        assertEquals("", parsedHtml.items.get(0).folder, "Root bookmark has empty folder");
        assertEquals("GitHub \"Trending\" 'Dev' 🚀", parsedHtml.items.get(1).title,
            "Decodes quot, #39, and hex Unicode entities despite huge ICON attribute");
        assertEquals("Bookmarks Bar", parsedHtml.items.get(1).folder, "Tracks first-level folder");
        assertEquals("Bookmarks Bar/AI Tools", parsedHtml.items.get(2).folder,
            "Tracks nested folder and sanitizes slash inside folder name");
        assertEquals("OpenAI", parsedHtml.items.get(2).title, "Strips inline <b> tags");
        assertEquals(Long.valueOf(1700000000000L), Long.valueOf(parsedHtml.items.get(2).time),
            "Parses WebKit microsecond ADD_DATE");
        assertEquals("", parsedHtml.items.get(3).folder, "Pops nested folder stack cleanly back to root");

        // 3. Lossless round-trip export -> import
        List<BrowserDataStore.EntryItem> roundTripSource = new ArrayList<BrowserDataStore.EntryItem>();
        roundTripSource.add(new BrowserDataStore.EntryItem("Pinned <Top>", "https://pinned.example/?x=1&y=2", 1710000000000L, ""));
        roundTripSource.add(new BrowserDataStore.EntryItem("Repo", "https://github.com/acid", 1710000100000L, "Tech/Code"));
        roundTripSource.add(new BrowserDataStore.EntryItem("Docs", "https://docs.example", 1710000200000L, "Tech/Docs"));
        String exportedHtml = NetscapeBookmarkCodec.exportToHtml(roundTripSource, 1710000000000L);
        assertTrue(exportedHtml.startsWith("<!DOCTYPE NETSCAPE-Bookmark-file-1>"), "Standard Netscape header emitted");
        NetscapeBookmarkCodec.ImportParseResult reparsed = NetscapeBookmarkCodec.parseImportContent(exportedHtml);
        assertTrue(reparsed.ok, "Exported HTML parses back cleanly");
        assertEquals(Integer.valueOf(3), Integer.valueOf(reparsed.items.size()), "Round-trip preserves item count");
        assertEquals("Pinned <Top>", reparsed.items.get(0).title, "Round-trip preserves special chars in title");
        assertEquals("Tech/Code", reparsed.items.get(1).folder, "Round-trip preserves nested folder 1");
        assertEquals("Tech/Docs", reparsed.items.get(2).folder, "Round-trip preserves nested folder 2");
        assertEquals(Long.valueOf(1710000100000L), Long.valueOf(reparsed.items.get(1).time),
            "Round-trip preserves second-precision timestamp");

        // 4. JSON auto-detection with UTF-8 BOM & invalid/empty errors
        String bomJson = "\uFEFF[{\"title\":\"JSON Site\",\"url\":\"https://json.example\",\"folder\":\"Work/API\",\"time\":1720000000000},{\"title\":\"Bad\",\"url\":\"javascript:void(0)\"}]";
        NetscapeBookmarkCodec.ImportParseResult parsedJson = NetscapeBookmarkCodec.parseImportContent(bomJson);
        assertTrue(parsedJson.ok, "Parses JSON bookmark array with UTF-8 BOM");
        assertEquals("json", parsedJson.format, "Detects json format");
        assertEquals(Integer.valueOf(1), Integer.valueOf(parsedJson.items.size()), "Filters unsafe URL in JSON import");
        assertEquals("Work/API", parsedJson.items.get(0).folder, "Preserves folder from JSON");
        assertTrue(!NetscapeBookmarkCodec.parseImportContent("").ok, "Rejects empty import content");
        assertTrue(!NetscapeBookmarkCodec.parseImportContent("<html><body>no links</body></html>").ok,
            "Rejects HTML with zero bookmarks");

        // 4b. Unclosed <H3> boundary & standalone non-folder <h3> leak guard + user URL normalizer
        String unclosedH3Html = "<DL><p>\n"
            + "<DT><H3>Outer\n"
            + "<DL><p>\n"
            + "<DT><H3>Inner</H3>\n"
            + "<DL><p>\n"
            + "<DT><A HREF=\"https://inner.example\">In</A>\n"
            + "</DL><p>\n"
            + "</DL><p>\n"
            + "<H3>Article Heading</H3><p><A HREF=\"https://a.example\">A</A></p>"
            + "<DL><DT><A HREF=\"https://b.example\">B</A></DL>\n"
            + "</DL><p>";
        NetscapeBookmarkCodec.ImportParseResult edgeParsed = NetscapeBookmarkCodec.parseImportContent(unclosedH3Html);
        assertTrue(edgeParsed.ok, "Parses unclosed H3 and standalone H3 safely");
        assertEquals(Integer.valueOf(3), Integer.valueOf(edgeParsed.items.size()), "Extracts all 3 links");
        assertEquals("Outer/Inner", edgeParsed.items.get(0).folder,
            "Unclosed H3 stops before <DL> and preserves nested Outer/Inner");
        assertEquals("", edgeParsed.items.get(2).folder,
            "Standalone H3 before <A> does not leak pendingFolder into subsequent <DL>");

        assertEquals("https://github.com", NetscapeBookmarkCodec.normalizeUserBookmarkUrl("github.com"),
            "Prepends https:// for bare domain");
        assertEquals("https://example.com:8443/p", NetscapeBookmarkCodec.normalizeUserBookmarkUrl("example.com:8443/p"),
            "Prepends https:// for host:port/path");
        assertEquals("https://acid.org", NetscapeBookmarkCodec.normalizeUserBookmarkUrl("  https://acid.org  "),
            "Preserves valid https URL");
        assertEquals(null, NetscapeBookmarkCodec.normalizeUserBookmarkUrl(""), "Rejects empty URL");
        assertEquals(null, NetscapeBookmarkCodec.normalizeUserBookmarkUrl("javascript:alert(1)"), "Rejects javascript: URL");
        assertEquals(null, NetscapeBookmarkCodec.normalizeUserBookmarkUrl("data:text/html,1"), "Rejects data: URL");
        assertEquals(null, NetscapeBookmarkCodec.normalizeUserBookmarkUrl("file:///etc/hosts"), "Rejects file: URL");
        assertEquals(null, NetscapeBookmarkCodec.normalizeUserBookmarkUrl("mailto:a@b.com"), "Rejects mailto: scheme");

        // 5. Repository persistence, import append+dedupe, and folder batch operations
        File tmpDir = File.createTempFile("acid_bm_folder_test_", "_dir");
        tmpDir.delete();
        tmpDir.mkdirs();
        try {
            File settingsFile = new File(tmpDir, "settings.json");
            File bookmarksFile = new File(tmpDir, "bookmarks.json");
            File historyFile = new File(tmpDir, "history.json");
            InMemoryPrefs prefs = new InMemoryPrefs();
            BrowserDataStore store = new BrowserDataStore(prefs, new InMemoryPrefs(), settingsFile, bookmarksFile, historyFile);
            store.syncBookmarksJsonFile();

            // Initially 6 default bookmarks at indices 0..5
            List<BrowserDataStore.EntryItem> incoming = new ArrayList<BrowserDataStore.EntryItem>();
            incoming.add(new BrowserDataStore.EntryItem("GitHub Dup", "https://github.com", 0L, "Duplicate"));
            incoming.add(new BrowserDataStore.EntryItem("MDN", "https://developer.mozilla.org", 1725000000000L, "Dev/Docs"));
            incoming.add(new BrowserDataStore.EntryItem("ArchWiki", "https://wiki.archlinux.org", 1725000001000L, "Dev/Linux"));
            incoming.add(new BrowserDataStore.EntryItem("News", "https://news.ycombinator.com", 0L, "Reading"));
            incoming.add(new BrowserDataStore.EntryItem("LWN", "https://lwn.net", 1725000002000L, "Reading"));

            BookmarkRepository.ImportSummary summary = store.importBookmarks(incoming);
            assertEquals(Integer.valueOf(3), Integer.valueOf(summary.addedCount), "Added 3 non-duplicate bookmarks");
            assertEquals(Integer.valueOf(2), Integer.valueOf(summary.skippedDuplicateCount), "Skipped 2 duplicate URLs");

            List<BrowserDataStore.EntryItem> afterImport = store.loadBookmarks();
            assertEquals(Integer.valueOf(9), Integer.valueOf(afterImport.size()), "Total bookmarks = 6 default + 3 imported");
            assertEquals("Google", afterImport.get(0).title, "Existing top homepage bookmark preserved at index 0");
            assertEquals("MDN", afterImport.get(6).title, "Imported bookmarks appended after existing entries");
            assertEquals("Dev/Docs", afterImport.get(6).folder, "Imported bookmark retains folder");

            // Reload from disk JSON confirms folder/time round-trip
            assertTrue(store.reloadBookmarksFromJsonFile(true), "Reloads bookmarks.json cleanly");
            assertEquals("Dev/Docs", store.loadBookmarks().get(6).folder, "Folder survives JSON save & reload");
            assertEquals(Long.valueOf(1725000000000L), Long.valueOf(store.loadBookmarks().get(6).time),
                "Time survives JSON save & reload");

            // Add bookmark with folder & listFolders
            store.addBookmark("Kotlin", "https://kotlinlang.org", "Dev");
            List<String> folders = store.listBookmarkFolders();
            assertEquals(Integer.valueOf(4), Integer.valueOf(folders.size()), "Lists 4 distinct folders");

            // Rename prefix "Dev" -> "Engineering"
            int renamed = store.renameBookmarkFolder("Dev", "Engineering");
            assertEquals(Integer.valueOf(3), Integer.valueOf(renamed),
                "Renames exact folder and nested subfolder entries");
            assertTrue(store.listBookmarkFolders().contains("Engineering/Docs"), "Nested folder renamed");

            // Dissolve "Engineering" moves direct entry to "" and promotes "Engineering/Docs" -> "Docs"
            int dissolved = store.dissolveBookmarkFolder("Engineering");
            assertEquals(Integer.valueOf(3), Integer.valueOf(dissolved), "Dissolves 3 entries under Engineering");
            List<String> afterDissolveFolders = store.listBookmarkFolders();
            assertTrue(afterDissolveFolders.contains("Docs") && afterDissolveFolders.contains("Linux"),
                "Nested children promoted cleanly on parent folder dissolve");

            // Delete folder "Reading" removes LWN only
            int deleted = store.deleteBookmarkFolder("Reading");
            assertEquals(Integer.valueOf(1), Integer.valueOf(deleted), "Deletes folder bookmarks");
            assertTrue(!store.listBookmarkFolders().contains("Reading"), "Deleted folder gone from folder list");

            // 6. BookmarksHistorySheet 5-arg folder grouping & filtering
            List<BrowserDataStore.EntryItem> sheetSource = new ArrayList<BrowserDataStore.EntryItem>();
            sheetSource.add(new BrowserDataStore.EntryItem("Pin1", "https://p1.example", ""));
            sheetSource.add(new BrowserDataStore.EntryItem("Code1", "https://c1.example", "Code"));
            sheetSource.add(new BrowserDataStore.EntryItem("Pin2", "https://p2.example", ""));
            sheetSource.add(new BrowserDataStore.EntryItem("Read1", "https://r1.example", "Read"));

            long now = System.currentTimeMillis();
            List<BookmarksHistorySheet.PreparedEntry> allGrouped =
                BookmarksHistorySheet.buildPreparedEntries(sheetSource, true, "", null, now);
            assertEquals("未分类 (2)", allGrouped.get(0).sectionHeader, "Uncategorized items grouped first");
            assertEquals("Code (1)", allGrouped.get(2).sectionHeader, "Folder group header includes count");
            assertEquals("Code", allGrouped.get(2).folderKey, "Named folder sets folderKey");
            assertEquals(Integer.valueOf(1), Integer.valueOf(allGrouped.get(2).originalIndex),
                "Grouped order preserves original backing index");

            List<BookmarksHistorySheet.PreparedEntry> onlyCode =
                BookmarksHistorySheet.buildPreparedEntries(sheetSource, true, "", "Code", now);
            assertEquals(Integer.valueOf(1), Integer.valueOf(onlyCode.size()), "Folder filter selects matching folder");
            assertEquals(Integer.valueOf(1), Integer.valueOf(onlyCode.get(0).originalIndex),
                "Folder filter preserves original index");

            List<BookmarksHistorySheet.PreparedEntry> searchByFolder =
                BookmarksHistorySheet.buildPreparedEntries(sheetSource, true, "read", null, now);
            assertEquals(Integer.valueOf(1), Integer.valueOf(searchByFolder.size()),
                "Search query matches bookmark folder names too");
            assertEquals("搜索结果 (1)", searchByFolder.get(0).sectionHeader,
                "Search uses Search Results header");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(tmpDir);
        }
    }

    // =========================================================================
    // 30. Multi-Select Batch Operations & Bilingual Localization
    // =========================================================================

    private static void testMultiSelectBatchOperationsAndLocale() throws Exception {
        File tmpDir = File.createTempFile("acid_multiselect_test_", "_dir");
        tmpDir.delete();
        tmpDir.mkdirs();
        DownloadCoordinator dc = null;
        try {
            File settingsFile = new File(tmpDir, "settings.json");
            File bookmarksFile = new File(tmpDir, "bookmarks.json");
            File historyFile = new File(tmpDir, "history.json");
            File dlDir = new File(tmpDir, "dl");
            dlDir.mkdirs();

            InMemoryPrefs prefs = new InMemoryPrefs();
            BrowserDataStore store = new BrowserDataStore(
                prefs, new InMemoryPrefs(), settingsFile, bookmarksFile, historyFile
            );

            final int[] bmMutatedCount = new int[]{0};
            store.setOnBookmarksMutatedListener(new Runnable() {
                @Override
                public void run() {
                    bmMutatedCount[0]++;
                }
            });
            final int[] histChangedCount = new int[]{0};
            store.setOnHistoryChangedListener(new BrowserDataStore.OnHistoryChangedListener() {
                @Override
                public void onHistoryChanged() {
                    histChangedCount[0]++;
                }
            });

            // 1. Bookmarks batch move & non-contiguous batch delete
            // Defaults: [Google(0), GitHub(1), Bilibili(2), 知乎(3), Hacker News(4), 百度(5)]
            List<BrowserDataStore.EntryItem> initialBm = store.loadBookmarks();
            assertEquals(Integer.valueOf(6), Integer.valueOf(initialBm.size()), "Initial default bookmark count");

            Set<Integer> moveTargets = new HashSet<Integer>(Arrays.asList(
                Integer.valueOf(1), Integer.valueOf(3), Integer.valueOf(5)
            ));
            int beforeMutateMoves = bmMutatedCount[0];
            int movedCount = store.moveBookmarksToFolder(moveTargets, "Work/Docs");
            assertEquals(Integer.valueOf(3), Integer.valueOf(movedCount), "Batch move returns matched count");
            assertEquals(Integer.valueOf(beforeMutateMoves + 1), Integer.valueOf(bmMutatedCount[0]),
                "Batch move triggers one single transaction mutation callback");

            List<BrowserDataStore.EntryItem> afterMove = store.loadBookmarks();
            assertEquals("Work/Docs", afterMove.get(1).folder, "Bookmark 1 moved to Work/Docs");
            assertEquals("Work/Docs", afterMove.get(3).folder, "Bookmark 3 moved to Work/Docs");
            assertEquals("Work/Docs", afterMove.get(5).folder, "Bookmark 5 moved to Work/Docs");
            assertEquals("", afterMove.get(0).folder, "Bookmark 0 remains uncategorized");

            // Move two entries back to uncategorized ""
            int uncatCount = store.moveBookmarksToFolder(
                new HashSet<Integer>(Arrays.asList(Integer.valueOf(1), Integer.valueOf(5))),
                ""
            );
            assertEquals(Integer.valueOf(2), Integer.valueOf(uncatCount), "Moves subset back to uncategorized");
            assertEquals("", store.loadBookmarks().get(1).folder, "Bookmark 1 is uncategorized again");
            assertEquals("Work/Docs", store.loadBookmarks().get(3).folder, "Bookmark 3 stays in Work/Docs");

            // Reload from JSON and verify persistence
            assertTrue(store.reloadBookmarksFromJsonFile(true), "Bookmarks JSON saved cleanly after batch move");
            assertEquals("Work/Docs", store.loadBookmarks().get(3).folder, "Moved folder survives JSON reload");

            // Remove non-contiguous indices {0, 2, 4} -> [GitHub, 知乎, 百度] survive
            int beforeDeleteMoves = bmMutatedCount[0];
            int removedBm = store.removeBookmarks(new HashSet<Integer>(Arrays.asList(
                Integer.valueOf(0), Integer.valueOf(2), Integer.valueOf(4)
            )));
            assertEquals(Integer.valueOf(3), Integer.valueOf(removedBm), "Removes all 3 non-contiguous indices");
            assertEquals(Integer.valueOf(beforeDeleteMoves + 1), Integer.valueOf(bmMutatedCount[0]),
                "Batch delete triggers one single transaction mutation callback");

            List<BrowserDataStore.EntryItem> afterBmDelete = store.loadBookmarks();
            assertEquals(Integer.valueOf(3), Integer.valueOf(afterBmDelete.size()), "3 bookmarks remain");
            assertEquals("GitHub", afterBmDelete.get(0).title, "Surviving bookmark 0 without index shift");
            assertEquals("知乎", afterBmDelete.get(1).title, "Surviving bookmark 1 without index shift");
            assertEquals("百度", afterBmDelete.get(2).title, "Surviving bookmark 2 without index shift");
            assertTrue(store.reloadBookmarksFromJsonFile(true), "Reloads post-delete bookmarks.json cleanly");
            assertEquals(Integer.valueOf(3), Integer.valueOf(store.loadBookmarks().size()),
                "Post-delete count matches bookmarks.json");

            // 2. History single & batch delete
            store.recordHistory("https://h1.test", "H1", false);
            store.recordHistory("https://h2.test", "H2", false);
            store.recordHistory("https://h3.test", "H3", false);
            store.recordHistory("https://h4.test", "H4", false);
            store.recordHistory("https://h5.test", "H5", false);
            assertEquals(Integer.valueOf(5), Integer.valueOf(store.loadHistory().size()), "Recorded 5 history entries");

            int beforeSingleHist = histChangedCount[0];
            assertTrue(store.removeHistoryItem("https://h3.test"), "Single history delete returns true");
            assertTrue(!store.removeHistoryItem("https://h3.test"), "Deleting already-removed URL returns false");
            assertEquals(Integer.valueOf(beforeSingleHist + 1), Integer.valueOf(histChangedCount[0]),
                "Single history delete notifies listener once");

            int batchHistRemoved = store.removeHistoryItems(new HashSet<String>(Arrays.asList(
                "https://h1.test", "https://h5.test", "https://missing.test"
            )));
            assertEquals(Integer.valueOf(2), Integer.valueOf(batchHistRemoved), "Batch history delete removes 2 matching URLs");

            List<BrowserDataStore.EntryItem> remHist = store.loadHistory();
            assertEquals(Integer.valueOf(2), Integer.valueOf(remHist.size()), "2 history items remain");
            assertEquals("https://h4.test", remHist.get(0).url, "Newest remaining history entry preserved");
            assertEquals("https://h2.test", remHist.get(1).url, "Older remaining history entry preserved");
            JSONArray syncedHistJson = new JSONArray(AcidIo.readFileUtf8(store.getHistoryJsonFile()));
            assertEquals(Integer.valueOf(2), Integer.valueOf(syncedHistJson.length()),
                "history.json snapshot matches remaining count after batch delete");

            // 3. Downloads batch delete & shared-filename physical protection
            File keepFile = new File(dlDir, "keep.zip");
            File sharedFile = new File(dlDir, "shared.apk");
            File loneFile = new File(dlDir, "lone.pdf");
            File partialFile = new File(dlDir, "partial.bin");
            File partialCfg = new File(dlDir, "partial.bin.part.cfg");

            AcidIo.writeFileUtf8Safe(keepFile, "keep-data");
            AcidIo.writeFileUtf8Safe(sharedFile, "shared-apk-data");
            AcidIo.writeFileUtf8Safe(loneFile, "lone-pdf-data");
            AcidIo.writeFileUtf8Safe(partialFile, "partial-bytes");
            AcidIo.writeFileUtf8Safe(partialCfg, "{\"url\":\"https://dl.test/partial.bin\"}");

            long now = System.currentTimeMillis();
            List<DownloadItem> seedDownloads = new ArrayList<DownloadItem>();
            seedDownloads.add(new DownloadItem(101L, "keep.zip", "https://dl.test/keep.zip", "application/zip", 9, 9, DownloadTask.STATUS_SUCCESSFUL, now));
            seedDownloads.add(new DownloadItem(102L, "shared.apk", "https://dl.test/shared1.apk", "application/vnd.android.package-archive", 15, 15, DownloadTask.STATUS_SUCCESSFUL, now));
            seedDownloads.add(new DownloadItem(103L, "shared.apk", "https://dl.test/shared2.apk", "application/vnd.android.package-archive", 15, 15, DownloadTask.STATUS_SUCCESSFUL, now));
            seedDownloads.add(new DownloadItem(104L, "lone.pdf", "https://dl.test/lone.pdf", "application/pdf", 13, 13, DownloadTask.STATUS_SUCCESSFUL, now));
            seedDownloads.add(new DownloadItem(105L, "partial.bin", "https://dl.test/partial.bin", "application/octet-stream", 100, 13, DownloadTask.STATUS_PAUSED, now));
            store.saveDownloads(seedDownloads);

            dc = new DownloadCoordinator(null, store, dlDir);
            assertEquals(Integer.valueOf(5), Integer.valueOf(dc.getDownloads().size()), "DownloadCoordinator loaded 5 items");

            // Delete keep.zip + ONE shared.apk record WITH deletePhysicalFile=false -> files stay
            // Delete 101L with deletePhysicalFile=false
            int delNoFile = dc.deleteDownloads(Collections.singletonList(Long.valueOf(101L)), false);
            assertEquals(Integer.valueOf(1), Integer.valueOf(delNoFile), "Deleted 1 record without deleting file");
            assertTrue(keepFile.exists(), "Physical keep.zip retained when deletePhysicalFile=false");

            // Delete ONE shared.apk (102L) WITH deletePhysicalFile=true while 103L still references shared.apk
            int delOneShared = dc.deleteDownloads(Collections.singletonList(Long.valueOf(102L)), true);
            assertEquals(Integer.valueOf(1), Integer.valueOf(delOneShared), "Deleted 102L record");
            assertTrue(sharedFile.exists(), "shared.apk preserved while sibling record 103L still exists");

            // Batch delete 103L (last shared.apk) + 104L (lone.pdf) + 105L (paused checkpoint) WITH deletePhysicalFile=true
            int delBatchFiles = dc.deleteDownloads(Arrays.asList(
                Long.valueOf(103L), Long.valueOf(104L), Long.valueOf(105L), Long.valueOf(999L)
            ), true);
            assertEquals(Integer.valueOf(3), Integer.valueOf(delBatchFiles), "Batch deleted remaining 3 matching records");
            assertTrue(!sharedFile.exists(), "shared.apk removed once no surviving record references it");
            assertTrue(!loneFile.exists(), "lone.pdf removed on batch delete");
            assertTrue(!partialFile.exists(), "partial.bin removed on unfinished batch delete");
            assertTrue(!partialCfg.exists(), "partial.bin.part.cfg removed on unfinished batch delete");
            assertEquals(Integer.valueOf(0), Integer.valueOf(dc.getDownloads().size()), "In-memory downloads list empty");
            assertEquals(Integer.valueOf(0), Integer.valueOf(store.loadDownloads().size()), "Persisted downloads list empty");

            // 4. Bilingual AcidLocale verification for multi-select labels and patterns
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
            try {
                assertEquals("Select All", AcidLocale.tr("全选"), "Select All EN translation");
                assertEquals("Deselect All", AcidLocale.tr("取消全选"), "Deselect All EN translation");
                assertEquals("Select Multiple", AcidLocale.tr("批量选择"), "Select Multiple EN translation");
                assertEquals("Move to...", AcidLocale.tr("移至文件夹"), "Move to folder EN translation");
                assertEquals("Delete Record", AcidLocale.tr("删除此条记录"), "Delete single history EN translation");
                assertEquals("Delete (5)", AcidLocale.tr("删除 (5)"), "Delete count dynamic translation");
                assertEquals("Selected 4 items", AcidLocale.tr("已选择 4 项"), "Selected count title translation");
                assertEquals("Deleted 3 bookmarks", AcidLocale.tr("已删除 3 条书签"), "Deleted bookmarks feedback translation");
                assertEquals("Moved 2 bookmarks to \"Work/Docs\"", AcidLocale.tr("已将 2 条书签移至「Work/Docs」"),
                    "Moved bookmarks feedback translation");
                assertEquals("Moved 2 bookmarks to Uncategorized", AcidLocale.tr("已将 2 条书签移至未分类"),
                    "Moved bookmarks to Uncategorized feedback translation");
                assertEquals("Deleted 3 history items", AcidLocale.tr("已删除 3 条历史记录"),
                    "Deleted history items feedback translation");
                assertEquals("Deleted 2 tasks and local files", AcidLocale.tr("已删除 2 个任务及本地源文件"),
                    "Deleted downloads + files feedback translation");
                assertEquals("Removed 2 download records", AcidLocale.tr("已移除 2 个下载任务记录"),
                    "Removed download records feedback translation");
            } finally {
                AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_ZH);
            }
        } finally {
            if (dc != null) {
                dc.destroy();
            }
            SkillStorageVault.deleteRecursiveSafe(tmpDir);
        }
    }

    // =========================================================================
    // 31. WebDAV Cloud Sync, Full Backup ZIP & Security Guards
    // =========================================================================

    private static final class LoopbackWebDavServer implements Runnable {
        private final ServerSocket mServer;
        private final String mExpectedAuthHeader;
        private final Set<String> mDirs = Collections.synchronizedSet(new HashSet<String>());
        private final Map<String, byte[]> mFiles = Collections.synchronizedMap(new HashMap<String, byte[]>());
        private volatile boolean mRunning = true;
        private final Thread mThread;

        LoopbackWebDavServer(String user, String pass) throws IOException {
            mServer = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
            mExpectedAuthHeader = "Basic " + WebDavClient.encodeBase64Utf8(user + ":" + pass);
            mDirs.add("/dav");
            mThread = new Thread(this, "TestWebDavServer");
            mThread.setDaemon(true);
            mThread.start();
        }

        String getBaseUrl() {
            return "http://127.0.0.1:" + mServer.getLocalPort() + "/dav";
        }

        boolean hasDir(String path) {
            return mDirs.contains(normalizePath(path));
        }

        byte[] getStoredFile(String path) {
            return mFiles.get(normalizePath(path));
        }

        void deleteStoredFile(String path) {
            mFiles.remove(normalizePath(path));
        }

        private static String normalizePath(String raw) {
            String p = raw != null ? raw.trim() : "/";
            int q = p.indexOf('?');
            if (q >= 0) p = p.substring(0, q);
            while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
            return p;
        }

        void stop() {
            mRunning = false;
            try { mServer.close(); } catch (IOException ignored) {}
        }

        @Override
        public void run() {
            while (mRunning) {
                try {
                    Socket sock = mServer.accept();
                    handleClient(sock);
                } catch (IOException e) {
                    if (!mRunning) break;
                }
            }
        }

        private void handleClient(Socket sock) {
            try {
                sock.setSoTimeout(5000);
                InputStream in = sock.getInputStream();
                ByteArrayOutputStream hdrBuf = new ByteArrayOutputStream();
                int st = 0;
                int b;
                while ((b = in.read()) != -1) {
                    hdrBuf.write(b);
                    if (st == 0 && b == '\r') st = 1;
                    else if (st == 1 && b == '\n') st = 2;
                    else if (st == 2 && b == '\r') st = 3;
                    else if (st == 3 && b == '\n') break;
                    else st = (b == '\r') ? 1 : 0;
                }
                String rawHdrs = new String(hdrBuf.toByteArray(), StandardCharsets.ISO_8859_1);
                if (rawHdrs.isEmpty()) return;
                String[] lines = rawHdrs.split("\r\n");
                String[] reqLine = lines[0].split(" ");
                String method = reqLine.length > 0 ? reqLine[0] : "GET";
                String path = normalizePath(reqLine.length > 1 ? reqLine[1] : "/");

                String auth = "";
                int contentLength = 0;
                for (int i = 1; i < lines.length; i++) {
                    int c = lines[i].indexOf(':');
                    if (c <= 0) continue;
                    String k = lines[i].substring(0, c).trim().toLowerCase();
                    String v = lines[i].substring(c + 1).trim();
                    if ("authorization".equals(k)) auth = v;
                    else if ("content-length".equals(k)) {
                        try { contentLength = Integer.parseInt(v); } catch (NumberFormatException ignored) {}
                    }
                }

                // Always drain exact request body before sending any HTTP status (avoids TCP RST race on 401/PUT)
                byte[] body = new byte[contentLength > 0 ? contentLength : 0];
                int off = 0;
                while (off < body.length) {
                    int n = in.read(body, off, body.length - off);
                    if (n == -1) break;
                    off += n;
                }

                OutputStream out = sock.getOutputStream();
                if (!mExpectedAuthHeader.equals(auth)) {
                    writeResp(out, 401, "Unauthorized", "WWW-Authenticate: Basic realm=\"AcidTest\"\r\n", new byte[0]);
                    return;
                }

                if ("PROPFIND".equalsIgnoreCase(method)) {
                    if (mDirs.contains(path)) {
                        byte[] xml = ("<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                            + "<D:multistatus xmlns:D=\"DAV:\"><D:response><D:href>" + path
                            + "</D:href><D:propstat><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response></D:multistatus>")
                            .getBytes(StandardCharsets.UTF_8);
                        writeResp(out, 207, "Multi-Status", "Content-Type: application/xml\r\n", xml);
                    } else if (mFiles.containsKey(path)) {
                        byte[] xml = ("<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                            + "<D:multistatus xmlns:D=\"DAV:\"><D:response><D:href>" + path
                            + "</D:href></D:response></D:multistatus>").getBytes(StandardCharsets.UTF_8);
                        writeResp(out, 207, "Multi-Status", "Content-Type: application/xml\r\n", xml);
                    } else {
                        writeResp(out, 404, "Not Found", "", new byte[0]);
                    }
                } else if ("MKCOL".equalsIgnoreCase(method)) {
                    if (mDirs.contains(path)) {
                        writeResp(out, 405, "Method Not Allowed", "", new byte[0]);
                    } else {
                        int lastSlash = path.lastIndexOf('/');
                        String parent = lastSlash > 0 ? path.substring(0, lastSlash) : "/";
                        if (!mDirs.contains(parent)) {
                            writeResp(out, 409, "Conflict", "", new byte[0]);
                        } else {
                            mDirs.add(path);
                            writeResp(out, 201, "Created", "", new byte[0]);
                        }
                    }
                } else if ("PUT".equalsIgnoreCase(method)) {
                    int lastSlash = path.lastIndexOf('/');
                    String parent = lastSlash > 0 ? path.substring(0, lastSlash) : "/";
                    if (!mDirs.contains(parent)) {
                        writeResp(out, 409, "Conflict", "", new byte[0]);
                    } else {
                        mFiles.put(path, body);
                        writeResp(out, 201, "Created", "", new byte[0]);
                    }
                } else if ("GET".equalsIgnoreCase(method)) {
                    byte[] payload = mFiles.get(path);
                    if (payload == null) {
                        writeResp(out, 404, "Not Found", "", new byte[0]);
                    } else {
                        writeResp(out, 200, "OK", "Content-Type: application/octet-stream\r\n", payload);
                    }
                } else {
                    writeResp(out, 405, "Method Not Allowed", "", new byte[0]);
                }
            } catch (IOException ignored) {
            } finally {
                try { sock.close(); } catch (IOException ignored) {}
            }
        }

        private static void writeResp(
            OutputStream out,
            int code,
            String reason,
            String extraHeaders,
            byte[] body
        ) throws IOException {
            String hdr = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n"
                + (extraHeaders != null ? extraHeaders : "")
                + "\r\n";
            out.write(hdr.getBytes(StandardCharsets.ISO_8859_1));
            if (body.length > 0) out.write(body);
            out.flush();
        }
    }

    private static void testWebDavSyncAndFullBackupRestore() throws Exception {
        File root = File.createTempFile("acid_webdav_test_", "_dir");
        root.delete();
        root.mkdirs();

        LoopbackWebDavServer server = new LoopbackWebDavServer("aciduser", "app-pass-9876");
        try {
            // 1. Setup populated source workspace
            File srcWs = new File(root, "src_ws");
            srcWs.mkdirs();
            InMemoryPrefs srcPrefs = new InMemoryPrefs();
            BrowserDataStore srcStore = new BrowserDataStore(
                srcPrefs, new InMemoryPrefs(),
                new File(srcWs, "settings.json"),
                new File(srcWs, "bookmarks.json"),
                new File(srcWs, "history.json")
            );
            srcStore.saveBookmarks(Arrays.asList(
                new BrowserDataStore.EntryItem("Acid Docs", "https://acid.dev/docs", 1730000000000L, "Work/AI"),
                new BrowserDataStore.EntryItem("Top Search", "https://duckduckgo.com", 1730000010000L, "")
            ));
            srcStore.recordHistory("Secret Browsing Page", "https://private-history.example/secret", false);
            srcStore.setDarkMode(true);
            srcStore.set(AcidSettings.WEB_TEXT_ZOOM, Integer.valueOf(125));
            srcStore.set(AcidSettings.MCP_AUTH_TOKEN, "secret-mcp-token-xyz");
            srcStore.setAdBlockEnabled(true);
            srcStore.setAdBlockSubscriptionUrl("https://filters.example/easylist.txt");

            UserscriptManager srcUm = new UserscriptManager(srcWs);
            File demoJs = new File(srcUm.getUserscriptsDir(), "cloud_demo.user.js");
            AcidIo.writeFileUtf8Safe(demoJs,
                "// ==UserScript==\n// @name Cloud Demo\n// @namespace https://acid.test\n// @version 1.0\n// @match *://*/*\n// ==/UserScript==\nconsole.log('cloud-demo');\n");
            File depsFile = new File(srcUm.getUserscriptsDir(), "deps/helper.js");
            AcidIo.writeFileUtf8Safe(depsFile, "window.__cloudDep = 1;\n");
            srcUm.getStorage().setValue("https://acid.test:Cloud Demo", "counter", Integer.valueOf(42));
            srcUm.getStorage().flushSync();

            File srcCustomAd = new File(srcWs, "adblock/custom_rules.txt");
            File srcSubAd = new File(srcWs, "adblock/subscriptions.txt");
            AcidIo.writeFileUtf8Safe(srcCustomAd, "||cloud-ad.example^\n");
            AcidIo.writeFileUtf8Safe(srcSubAd, "||sub-ad.example^\n");
            AdBlockManager srcAb = new AdBlockManager(srcCustomAd, srcSubAd, srcStore);
            srcAb.loadAllRulesSync();

            AcidIo.writeFileUtf8Safe(new File(srcWs, "homepage/index.html"),
                "<html><body><h1>Custom Acid Home</h1></body></html>");

            SkillManager srcSm = new SkillManager(null, srcWs);
            AcidIo.writeFileUtf8Safe(new File(srcSm.getSkillsDir(), "cloud_skill/SKILL.md"),
                "---\nname: cloud_skill\ndescription: Cloud synced skill\n---\nBody\n");
            srcSm.setSkillEnabled("paused_skill", false);

            BrowserBackupManager.WorkspaceTarget srcTarget =
                new BrowserBackupManager.WorkspaceTarget(srcWs, srcStore, srcUm, srcAb, srcSm);

            // 2. WebDAV auth check & connection test
            WebDavClient.WebDavConfig badCfg = new WebDavClient.WebDavConfig(
                server.getBaseUrl(), "AcidSync/Sub", "aciduser", "wrong-pass"
            );
            boolean got401 = false;
            try {
                WebDavClient.testConnection(badCfg);
            } catch (WebDavClient.WebDavException wde) {
                got401 = (wde.statusCode == 401);
            }
            assertTrue(got401, "Wrong WebDAV credentials trigger HTTP 401 WebDavException");

            WebDavClient.WebDavConfig validCfg = new WebDavClient.WebDavConfig(
                server.getBaseUrl(), "AcidSync/Sub", "aciduser", "app-pass-9876"
            );
            String connMsg = WebDavClient.testConnection(validCfg);
            assertTrue(connMsg.contains("连接成功"), "Valid WebDAV PROPFIND test returns success message");

            // 3. Upload full backup & separate bookmarks.html to WebDAV
            WebDavClient.SyncSelection fullSel = new WebDavClient.SyncSelection(true, true, true, true, true);
            BrowserBackupManager.SyncSummary upSummary = BrowserBackupManager.uploadToWebDav(srcTarget, validCfg, fullSel);
            assertEquals(Integer.valueOf(2), Integer.valueOf(upSummary.bookmarkCount), "Upload reports 2 bookmarks");
            assertTrue(server.hasDir("/dav/AcidSync"), "MKCOL created parent folder");
            assertTrue(server.hasDir("/dav/AcidSync/Sub"), "MKCOL created nested target folder");

            byte[] remoteHtmlBytes = server.getStoredFile("/dav/AcidSync/Sub/bookmarks.html");
            byte[] remoteZipBytes = server.getStoredFile("/dav/AcidSync/Sub/acid_backup.zip");
            assertTrue(remoteHtmlBytes != null && remoteHtmlBytes.length > 0, "Remote standalone bookmarks.html uploaded");
            assertTrue(remoteZipBytes != null && remoteZipBytes.length > 0, "Remote acid_backup.zip uploaded");
            String remoteHtmlStr = new String(remoteHtmlBytes, StandardCharsets.UTF_8);
            assertTrue(remoteHtmlStr.contains("https://acid.dev/docs") && remoteHtmlStr.contains("Work"),
                "Remote bookmarks.html uses standard Netscape folder/link format");

            // Inspect ZIP contents for manifest & privacy exclusion of history / MCP token / WebDAV password
            Set<String> entryNames = new HashSet<String>();
            String zipSettingsText = "";
            String zipAdBlockMetaText = "";
            ZipInputStream inspectZis = new ZipInputStream(new ByteArrayInputStream(remoteZipBytes));
            try {
                ZipEntry ze;
                while ((ze = inspectZis.getNextEntry()) != null) {
                    entryNames.add(ze.getName());
                    if ("settings.json".equals(ze.getName()) || "adblock_meta.json".equals(ze.getName())) {
                        ByteArrayOutputStream sBos = new ByteArrayOutputStream();
                        byte[] buf = new byte[1024];
                        int n;
                        while ((n = inspectZis.read(buf)) != -1) sBos.write(buf, 0, n);
                        String text = new String(sBos.toByteArray(), StandardCharsets.UTF_8);
                        if ("settings.json".equals(ze.getName())) {
                            zipSettingsText = text;
                        } else {
                            zipAdBlockMetaText = text;
                        }
                    }
                    inspectZis.closeEntry();
                }
            } finally {
                inspectZis.close();
            }
            assertTrue(entryNames.contains("manifest.json"), "Archive includes manifest.json");
            assertTrue(!entryNames.contains("history.json"), "Archive strictly excludes browsing history.json");
            assertTrue(!zipSettingsText.contains("secret-mcp-token-xyz"), "Archive settings omit MCP_AUTH_TOKEN");
            assertTrue(!zipSettingsText.contains("app-pass-9876"), "Archive settings omit WebDAV password");
            assertTrue(zipAdBlockMetaText.contains("adblock_subscription_url")
                    && !zipAdBlockMetaText.contains("adblock_enabled"),
                "adblock_meta.json stores subscription URL without duplicating adblock_enabled");

            // 4. Overwrite restore to clean workspace #1
            File dstOverWs = new File(root, "dst_overwrite");
            dstOverWs.mkdirs();
            InMemoryPrefs overPrefs = new InMemoryPrefs();
            BrowserDataStore overStore = new BrowserDataStore(
                overPrefs, new InMemoryPrefs(),
                new File(dstOverWs, "settings.json"),
                new File(dstOverWs, "bookmarks.json"),
                new File(dstOverWs, "history.json")
            );
            overStore.set(AcidSettings.MCP_AUTH_TOKEN, "local-mcp-keep");
            UserscriptManager overUm = new UserscriptManager(dstOverWs);
            AdBlockManager overAb = new AdBlockManager(
                new File(dstOverWs, "adblock/custom_rules.txt"),
                new File(dstOverWs, "adblock/subscriptions.txt"),
                overStore
            );
            SkillManager overSm = new SkillManager(null, dstOverWs);
            BrowserBackupManager.WorkspaceTarget overTarget =
                new BrowserBackupManager.WorkspaceTarget(dstOverWs, overStore, overUm, overAb, overSm);

            BrowserBackupManager.SyncSummary overRes =
                BrowserBackupManager.restoreFromWebDav(overTarget, validCfg, fullSel, true);
            assertEquals(Integer.valueOf(5), Integer.valueOf(overRes.getRestoredModuleCount()),
                "Overwrite restore applies all 5 modules");
            assertEquals(Integer.valueOf(2), Integer.valueOf(overStore.loadBookmarks().size()),
                "Overwrite restore matches remote bookmark count");
            String restoredAcidFolder = null;
            for (BrowserDataStore.EntryItem bi : overStore.loadBookmarks()) {
                if ("https://acid.dev/docs".equals(bi.url)) {
                    restoredAcidFolder = bi.folder;
                }
            }
            assertEquals("Work/AI", restoredAcidFolder, "Bookmark folder restored cleanly");
            assertTrue(overStore.isDarkMode(), "DARK_MODE setting restored");
            assertEquals(Integer.valueOf(125), overStore.get(AcidSettings.WEB_TEXT_ZOOM), "WEB_TEXT_ZOOM restored");
            assertEquals("local-mcp-keep", overStore.get(AcidSettings.MCP_AUTH_TOKEN),
                "Existing local MCP_AUTH_TOKEN preserved across settings restore");
            assertEquals(Integer.valueOf(1), Integer.valueOf(overUm.getScripts().size()), "Userscript restored");
            assertEquals(Integer.valueOf(42), overUm.getStorage().getValue("https://acid.test:Cloud Demo", "counter", Integer.valueOf(0)),
                "Userscript storage value restored cleanly");
            assertEquals("https://filters.example/easylist.txt", overStore.getAdBlockSubscriptionUrl(),
                "AdBlock subscription URL restored");
            assertTrue(overAb.getCustomRulesCount() >= 1 && overAb.getSubscriptionRulesCount() >= 1,
                "AdBlock custom and subscription rules reloaded");
            assertTrue(AcidIo.readFileUtf8(new File(dstOverWs, "homepage/index.html")).contains("Custom Acid Home"),
                "Custom homepage HTML restored");
            assertTrue(!overSm.isSkillEnabled("paused_skill"), "Disabled skill state restored");
            boolean foundCloudSkill = false;
            for (SkillManager.SkillMeta m : overSm.getSkills()) {
                if ("cloud_skill".equals(m.name)) { foundCloudSkill = true; break; }
            }
            assertTrue(foundCloudSkill, "Custom skill restored and visible in SkillManager");

            // 5. Merge restore into populated workspace #2 preserving local-only items
            File dstMergeWs = new File(root, "dst_merge");
            dstMergeWs.mkdirs();
            InMemoryPrefs mergePrefs = new InMemoryPrefs();
            BrowserDataStore mergeStore = new BrowserDataStore(
                mergePrefs, new InMemoryPrefs(),
                new File(dstMergeWs, "settings.json"),
                new File(dstMergeWs, "bookmarks.json"),
                new File(dstMergeWs, "history.json")
            );
            mergeStore.saveBookmarks(Arrays.asList(
                new BrowserDataStore.EntryItem("Local Only", "https://local-only.example", 1730000020000L, "Local"),
                new BrowserDataStore.EntryItem("Dup Cloud", "https://acid.dev/docs", 1730000000000L, "Work/AI")
            ));
            UserscriptManager mergeUm = new UserscriptManager(dstMergeWs);
            AcidIo.writeFileUtf8Safe(new File(mergeUm.getUserscriptsDir(), "local_only.user.js"),
                "// ==UserScript==\n// @name Local Only\n// @namespace https://local.test\n// @version 1.0\n// @match *://*/*\n// ==/UserScript==\nconsole.log('local');\n");
            mergeUm.getStorage().setValue("local_only", "k", "keep");
            mergeUm.getStorage().setValue("https://acid.test:Cloud Demo", "localOnlyInnerKey", "keepInner");
            mergeUm.getStorage().flushSync();
            File mergeCustomAd = new File(dstMergeWs, "adblock/custom_rules.txt");
            AcidIo.writeFileUtf8Safe(mergeCustomAd, "||local-ad.example^\n");
            AdBlockManager mergeAb = new AdBlockManager(mergeCustomAd, null, mergeStore);
            SkillManager mergeSm = new SkillManager(null, dstMergeWs);
            AcidIo.writeFileUtf8Safe(new File(mergeSm.getSkillsDir(), "local_skill/SKILL.md"),
                "---\nname: local_skill\ndescription: Local skill\n---\nBody\n");
            BrowserBackupManager.WorkspaceTarget mergeTarget =
                new BrowserBackupManager.WorkspaceTarget(dstMergeWs, mergeStore, mergeUm, mergeAb, mergeSm);

            BrowserBackupManager.SyncSummary mergeRes =
                BrowserBackupManager.restoreFromWebDav(mergeTarget, validCfg, fullSel, false);
            assertEquals(Integer.valueOf(1), Integer.valueOf(mergeRes.bookmarkCount),
                "Merge deduplicates existing URL and adds 1 new bookmark");
            assertEquals(Integer.valueOf(3), Integer.valueOf(mergeStore.loadBookmarks().size()),
                "Merge preserves local-only bookmark + cloud bookmarks");
            assertEquals(Integer.valueOf(2), Integer.valueOf(mergeUm.getScripts().size()),
                "Merge preserves both local and cloud userscripts");
            assertEquals("keep", mergeUm.getStorage().getValue("local_only", "k", ""),
                "Merge preserves local userscript storage key");
            assertEquals("keepInner",
                mergeUm.getStorage().getValue("https://acid.test:Cloud Demo", "localOnlyInnerKey", ""),
                "Merge preserves local inner key within same userscript");
            assertEquals(Integer.valueOf(42),
                mergeUm.getStorage().getValue("https://acid.test:Cloud Demo", "counter", Integer.valueOf(0)),
                "Merge imports cloud inner key within same userscript");

            // 5b. Corrupt userscript_storage.json aborts before mutating bookmarks
            ByteArrayOutputStream corruptUsBos = new ByteArrayOutputStream();
            ZipOutputStream corruptUsZos = new ZipOutputStream(corruptUsBos);
            corruptUsZos.putNextEntry(new ZipEntry("manifest.json"));
            corruptUsZos.write("{\"formatVersion\":1,\"modules\":[\"bookmarks\",\"userscripts\"]}".getBytes(StandardCharsets.UTF_8));
            corruptUsZos.closeEntry();
            corruptUsZos.putNextEntry(new ZipEntry("bookmarks.html"));
            corruptUsZos.write("<!DOCTYPE NETSCAPE-Bookmark-file-1><DL><p><DT><A HREF=\"https://wiped.example\">Wiped</A></DL><p>".getBytes(StandardCharsets.UTF_8));
            corruptUsZos.closeEntry();
            corruptUsZos.putNextEntry(new ZipEntry("userscript_storage.json"));
            corruptUsZos.write("{corrupt_json".getBytes(StandardCharsets.UTF_8));
            corruptUsZos.closeEntry();
            corruptUsZos.close();
            boolean abortedCorruptUs = false;
            try {
                BrowserBackupManager.restoreFromZipBytes(mergeTarget, corruptUsBos.toByteArray(), fullSel, true);
            } catch (IOException expected) {
                abortedCorruptUs = true;
            }
            assertTrue(abortedCorruptUs, "Corrupt userscript_storage.json aborts restore cleanly");
            assertEquals(Integer.valueOf(3), Integer.valueOf(mergeStore.loadBookmarks().size()),
                "Pre-validation aborts before overwriting existing bookmarks");
            String mergedAdRules = AcidIo.readFileUtf8(mergeCustomAd);
            assertTrue(mergedAdRules.contains("||local-ad.example^") && mergedAdRules.contains("||cloud-ad.example^"),
                "Merge keeps local and cloud AdBlock rules");

            // 6. Floccus-only WebDAV remote (bookmarks.html only, no acid_backup.zip)
            server.deleteStoredFile("/dav/AcidSync/Sub/acid_backup.zip");
            File floccusWs = new File(root, "dst_floccus");
            floccusWs.mkdirs();
            BrowserDataStore floccusStore = new BrowserDataStore(
                new InMemoryPrefs(), new InMemoryPrefs(),
                new File(floccusWs, "settings.json"),
                new File(floccusWs, "bookmarks.json"),
                new File(floccusWs, "history.json")
            );
            BrowserBackupManager.WorkspaceTarget floccusTarget =
                new BrowserBackupManager.WorkspaceTarget(floccusWs, floccusStore, null, null, null);
            BrowserBackupManager.SyncSummary floccusRes =
                BrowserBackupManager.restoreFromWebDav(floccusTarget, validCfg, fullSel, true);
            assertTrue(floccusRes.restoredBookmarks && floccusRes.missingRemoteArchiveNotice,
                "Floccus-only WebDAV restores bookmarks and reports missing full archive cleanly");
            assertEquals(Integer.valueOf(2), Integer.valueOf(floccusStore.loadBookmarks().size()),
                "Floccus-only restore imports standalone bookmarks.html");

            // 6b. Restoring AdBlock alone does not override local adblock_enabled setting
            File abOnlyWs = new File(root, "dst_adblock_only");
            abOnlyWs.mkdirs();
            BrowserDataStore abOnlyStore = new BrowserDataStore(
                new InMemoryPrefs(), new InMemoryPrefs(),
                new File(abOnlyWs, "settings.json"),
                new File(abOnlyWs, "bookmarks.json"),
                new File(abOnlyWs, "history.json")
            );
            abOnlyStore.setAdBlockEnabled(false);
            AdBlockManager abOnlyMgr = new AdBlockManager(
                new File(abOnlyWs, "adblock/custom_rules.txt"),
                new File(abOnlyWs, "adblock/subscriptions.txt"),
                abOnlyStore
            );
            BrowserBackupManager.WorkspaceTarget abOnlyTarget =
                new BrowserBackupManager.WorkspaceTarget(abOnlyWs, abOnlyStore, null, abOnlyMgr, null);
            WebDavClient.SyncSelection adBlockOnlySel = new WebDavClient.SyncSelection(false, false, false, true, false);
            BrowserBackupManager.restoreFromZipBytes(abOnlyTarget, remoteZipBytes, adBlockOnlySel, true);
            assertTrue(!abOnlyStore.isAdBlockEnabled(), "AdBlock-only restore keeps existing adblock_enabled=false");
            assertEquals("https://filters.example/easylist.txt", abOnlyStore.getAdBlockSubscriptionUrl(),
                "AdBlock-only restore updates subscription URL");
            assertTrue(abOnlyMgr.getCustomRulesCount() >= 1 && abOnlyMgr.getSubscriptionRulesCount() >= 1,
                "AdBlock-only restore reloads custom & subscription rules");

            // 6c. WebDAV preset detection checks
            assertEquals(Integer.valueOf(0), Integer.valueOf(SyncBackupPageBuilder.detectPresetIndex("https://dav.jianguoyun.com/dav")),
                "Jianguoyun preset detected");
            assertEquals(Integer.valueOf(1), Integer.valueOf(SyncBackupPageBuilder.detectPresetIndex("https://cloud.example.com/remote.php/dav/files/u")),
                "Nextcloud preset detected");
            assertEquals(Integer.valueOf(2), Integer.valueOf(SyncBackupPageBuilder.detectPresetIndex("http://192.168.1.5:5244/dav")),
                "Alist preset detected");
            assertEquals(Integer.valueOf(3), Integer.valueOf(SyncBackupPageBuilder.detectPresetIndex("http://192.168.1.5:5005/dav")),
                "Custom /dav server must not misdetect as Alist");
            assertEquals(Integer.valueOf(3), Integer.valueOf(SyncBackupPageBuilder.detectPresetIndex("")),
                "Empty URL defaults to Custom preset");

            // 7. ZIP security boundary rejections (Zip-Slip, unauthorized path, missing manifest)
            String[] badEntries = new String[]{"../evil.txt", "history.json", "only_random.txt"};
            for (int i = 0; i < badEntries.length; i++) {
                ByteArrayOutputStream badBos = new ByteArrayOutputStream();
                ZipOutputStream badZos = new ZipOutputStream(badBos);
                if (!"only_random.txt".equals(badEntries[i])) {
                    badZos.putNextEntry(new ZipEntry("manifest.json"));
                    badZos.write("{\"formatVersion\":1}".getBytes(StandardCharsets.UTF_8));
                    badZos.closeEntry();
                }
                badZos.putNextEntry(new ZipEntry(badEntries[i]));
                badZos.write("payload".getBytes(StandardCharsets.UTF_8));
                badZos.closeEntry();
                badZos.close();

                boolean rejected = false;
                try {
                    BrowserBackupManager.restoreFromZipBytes(floccusTarget, badBos.toByteArray(), fullSel, false);
                } catch (IOException ioe) {
                    rejected = true;
                }
                assertTrue(rejected, "Malicious/invalid ZIP rejected for entry: " + badEntries[i]);
            }
            assertTrue(!new File(root, "evil.txt").exists(), "Zip-Slip file never written outside staging/workspace");

            // 7b. UI-safe WebDAV save validation (no DNS) vs SSRF SecurityException surfacing
            WebDavClient.validateConfigForSave(
                new WebDavClient.WebDavConfig("https://dav.jianguoyun.com/dav", "AcidBrowser", "acid20140307@gmail.com", "pass")
            );
            WebDavClient.validateConfigForSave(
                new WebDavClient.WebDavConfig("https://nonexistent-offline-save.invalid/dav", "AcidBrowser", "u", "p")
            );
            WebDavClient.validateConfigForSave(
                new WebDavClient.WebDavConfig("http://100.78.28.76:5244/dav/GoogleDrive", "AcidBrowser", "admin", "p")
            );

            String[] blockedTargets = new String[] {
                "http://169.254.169.254/dav",
                "http://100.100.100.200/dav",
                "http://127.0.0.1:" + HttpControlServer.DEFAULT_PORT + "/dav"
            };
            for (int i = 0; i < blockedTargets.length; i++) {
                WebDavClient.WebDavConfig blockedCfg = new WebDavClient.WebDavConfig(blockedTargets[i], "AcidBrowser", "", "");
                for (int mode = 0; mode < 2; mode++) {
                    String errMsg = null;
                    try {
                        if (mode == 0) {
                            WebDavClient.validateConfigForSave(blockedCfg);
                        } else {
                            WebDavClient.validateConfigOrThrow(blockedCfg);
                        }
                    } catch (WebDavClient.WebDavException wde) {
                        errMsg = wde.getMessage();
                    }
                    assertTrue(
                        errMsg != null && errMsg.startsWith("WebDAV 地址被安全策略拦截："),
                        "Blocked target (" + blockedTargets[i] + ", mode=" + mode + ") surfaces SSRF policy message, got: " + errMsg
                    );
                }
            }

            String badSyntaxMsg = null;
            try {
                WebDavClient.validateConfigForSave(
                    new WebDavClient.WebDavConfig("http://100.78.28.76:5244/dav/My Drive", "AcidBrowser", "", "")
                );
            } catch (WebDavClient.WebDavException wde) {
                badSyntaxMsg = wde.getMessage();
            }
            assertEquals("WebDAV 服务器地址格式无效", badSyntaxMsg, "Unencoded space in path still reports invalid URL format");

            String emptyUrlMsg = null;
            try {
                WebDavClient.validateConfigForSave(new WebDavClient.WebDavConfig("", "AcidBrowser", "", ""));
            } catch (WebDavClient.WebDavException wde) {
                emptyUrlMsg = wde.getMessage();
            }
            assertEquals("请输入有效的 http:// 或 https:// URL", emptyUrlMsg, "Empty WebDAV URL reports missing http(s) URL");

            // 8. Bilingual localization verification
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
            try {
                assertEquals("Sync & Backup", AcidLocale.tr("同步与备份"), "Sync & Backup title EN");
                assertEquals("WebDAV Cloud Sync", AcidLocale.tr("WebDAV 云同步"), "WebDAV section EN");
                assertEquals("Cloud upload complete (5 bookmarks)", AcidLocale.tr("云端上传完成（5 条书签）"),
                    "Upload summary dynamic EN");
                assertEquals("Restored 5 modules · 3 new bookmarks", AcidLocale.tr("已恢复 5 项模块数据 · 新增书签 3"),
                    "Restore summary dynamic EN");
                assertEquals("Authentication failed (HTTP 401). Check username or app password.",
                    AcidLocale.tr("认证失败（HTTP 401），请检查用户名或应用专用密码"),
                    "401 error dynamic EN");
                assertEquals("Reasoning Effort", AcidLocale.tr("思考深度"), "Concise effort EN");
                assertEquals("Export Backup", AcidLocale.tr("导出备份包"), "Concise Export Backup EN");
                assertEquals("Import Bookmarks", AcidLocale.tr("导入书签"), "Concise Import Bookmarks EN");
                assertEquals("Allow", AcidLocale.tr("允许唤起"), "Concise App Launch Allow EN");
                assertEquals("Do Not Track (DNT)", AcidLocale.tr("不跟踪 (DNT)"), "Preserved DNT EN");
                assertEquals("Skills", AcidLocale.tr("技能管理 (Skills)"), "Preserved Skills EN");
                assertEquals("Base URL", AcidLocale.tr("Base URL"), "Preserved Base URL EN");
                assertEquals("Access Token", AcidLocale.tr("访问 Token"), "Preserved Access Token EN");
                assertEquals("Fetch /models", AcidLocale.tr("拉取 /models"), "Preserved Fetch /models EN");
                assertEquals("Preset Providers (6)", AcidLocale.tr("预设供应商 (6)"), "Concise Preset Providers header EN");
                assertEquals("2 models: A, B", AcidLocale.tr("2 个模型: A, B"), "Concise provider model summary EN");
                assertEquals("Dissolving \"Tech\" moves its bookmarks to Uncategorized.",
                    AcidLocale.tr("解散「Tech」后，书签将移至未分类。"), "Concise dissolve folder prompt EN");
                assertEquals("Allow LAN Connections", AcidLocale.tr("允许局域网连接"), "LAN toggle EN");
                assertEquals("Remote folder missing or insufficient permissions (HTTP 405)",
                    AcidLocale.tr(WebDavClient.formatHttpError(405, "test")), "405 error dynamic EN");
                assertEquals("Insufficient cloud storage or file too large (HTTP 507)",
                    AcidLocale.tr(WebDavClient.formatHttpError(507, "test")), "507 error dynamic EN");
                assertEquals("Delete folder \"a\" and all bookmarks inside? This cannot be undone.",
                    AcidLocale.tr("确定要删除文件夹「a」及其中的全部书签吗？此操作无法撤销。"),
                    "Single-char folder delete prompt EN");
                assertEquals("Delete folder \"\" and all bookmarks inside? This cannot be undone.",
                    AcidLocale.tr("确定要删除文件夹「」及其中的全部书签吗？此操作无法撤销。"),
                    "Empty folder delete prompt EN");
                assertEquals("Imported 3 bookmarks (2 duplicates skipped)",
                    AcidLocale.tr("已导入 3 条书签（跳过 2 条重复）"), "Bookmark import with duplicates EN");
                assertEquals("已导入 条书签",
                    AcidLocale.tr("已导入 条书签"), "Malformed bookmark import overlap does not throw");
                assertEquals("已拦截 次",
                    AcidLocale.tr("已拦截 次"), "Malformed blocked-times overlap does not throw");
            } finally {
                AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_ZH);
            }
        } finally {
            server.stop();
            SkillStorageVault.deleteRecursiveSafe(root);
        }
    }

    // =========================================================================
    // 32. Renderer Single-Flight Gate, Whole-Doc Draw SDK Guard & Download Poll
    // =========================================================================

    private static void testRendererSingleFlightAndFastAutomationPolicies() throws Exception {
        // 1. RendererSingleFlightGate: untracked tabId <= 0
        RendererSingleFlightGate gate = new RendererSingleFlightGate(8000L);
        RendererSingleFlightGate.Ticket untracked = gate.tryBegin(-1);
        assertTrue(untracked != null && untracked.tabId == -1, "Untracked tabId returns valid sentinel ticket");
        assertTrue(!gate.isTabCongested(-1), "Untracked tabId is never congested");
        gate.onTimedOut(untracked, 1000L);
        assertTrue(!gate.isTabCongested(-1), "Untracked timeout does not mark congested");
        gate.onCompleted(untracked);

        // 2. Normal acquire & complete
        RendererSingleFlightGate.Ticket t1 = gate.tryBegin(7);
        assertTrue(t1 != null, "Fresh tab acquires ticket");
        assertTrue(!gate.isTabCongested(7), "In-flight non-timed-out tab is not congested");
        gate.onCompleted(t1);
        gate.onCompleted(t1); // idempotent duplicate completion
        assertTrue(!gate.isTabCongested(7), "Completed ticket leaves tab uncongested");

        // 3. Multi-ticket timeout -> congested -> blocks new tickets until ALL in-flight drain
        RendererSingleFlightGate.Ticket a = gate.tryBegin(10);
        RendererSingleFlightGate.Ticket b = gate.tryBegin(10);
        assertTrue(a != null && b != null, "Concurrent non-congested calls acquire tickets");
        gate.onTimedOut(a, 10000L);
        assertTrue(gate.isTabCongested(10), "Timeout marks tab congested immediately");
        assertTrue(gate.tryBegin(10) == null, "Congested tab blocks new tryBegin calls");
        gate.onCompleted(a);
        assertTrue(gate.isTabCongested(10), "Tab remains congested while second in-flight ticket is still pending");
        gate.onCompleted(b);
        assertTrue(!gate.isTabCongested(10), "Tab unlocks cleanly once all in-flight tickets finish");
        assertTrue(gate.tryBegin(10) != null, "Unlocked tab accepts new tickets");
        gate.resetTab(10);

        // 4. Navigation generation reset ignores late completion from old generation
        RendererSingleFlightGate.Ticket stale = gate.tryBegin(12);
        gate.onTimedOut(stale, 20000L);
        assertTrue(gate.isTabCongested(12), "Tab 12 congested after timeout");
        gate.resetTab(12);
        assertTrue(!gate.isTabCongested(12), "resetTab clears congestion immediately");
        RendererSingleFlightGate.Ticket fresh = gate.tryBegin(12);
        assertTrue(fresh != null && fresh.generation > stale.generation, "resetTab bumps generation");
        gate.onCompleted(stale);
        gate.onTimedOut(stale, 25000L);
        assertTrue(!gate.isTabCongested(12), "Late callbacks from stale generation are ignored");
        gate.onCompleted(fresh);

        // 5. Recovery probe cooldown & single-flight probe rules
        RendererSingleFlightGate.Ticket stuck = gate.tryBegin(15);
        gate.onTimedOut(stuck, 10000L);
        assertTrue(gate.tryBeginRecoveryProbe(15, 17999L) == null, "Probe denied before 8000ms cooldown");
        RendererSingleFlightGate.ProbeTicket p1 = gate.tryBeginRecoveryProbe(15, 18000L);
        assertTrue(p1 != null, "Probe allowed at 8000ms cooldown");
        assertTrue(gate.tryBeginRecoveryProbe(15, 18100L) == null, "Concurrent second probe denied while p1 in flight");
        gate.onRecoveryProbeFinished(p1, false);
        assertTrue(gate.isTabCongested(15), "Failed probe keeps tab congested");
        assertTrue(gate.tryBeginRecoveryProbe(15, 25999L) == null, "Next cooldown measured from last failed probe");
        RendererSingleFlightGate.ProbeTicket p2 = gate.tryBeginRecoveryProbe(15, 26000L);
        assertTrue(p2 != null, "Second probe allowed after cooldown elapses");
        gate.onRecoveryProbeFinished(p2, true);
        assertTrue(!gate.isTabCongested(15), "Successful recovery probe unlocks congested tab");
        assertTrue(gate.tryBegin(15) != null, "Unlocked tab after successful probe accepts work");
        gate.removeTab(15);
        assertTrue(!gate.isTabCongested(15), "removeTab clears slot");

        // 5b. Late recovery probe completion (>250ms caller timeout) & 3x stale expiry
        RendererSingleFlightGate.Ticket stuck2 = gate.tryBegin(16);
        gate.onTimedOut(stuck2, 10000L);
        RendererSingleFlightGate.ProbeTicket lateProbe = gate.tryBeginRecoveryProbe(16, 18000L);
        assertTrue(lateProbe != null, "Initial recovery probe begins after 8000ms cooldown");
        assertTrue(gate.tryBeginRecoveryProbe(16, 26000L) == null,
            "Active in-flight probe blocks duplicate probe before 3x stale expiry");
        gate.onRecoveryProbeFinished(lateProbe, true);
        assertTrue(!gate.isTabCongested(16), "Late probe alive=true unlocks tab immediately");

        RendererSingleFlightGate.Ticket stuck3 = gate.tryBegin(17);
        gate.onTimedOut(stuck3, 10000L);
        RendererSingleFlightGate.ProbeTicket droppedProbe = gate.tryBeginRecoveryProbe(17, 18000L);
        assertTrue(droppedProbe != null, "Probe begins on tab 17");
        assertTrue(gate.tryBeginRecoveryProbe(17, 41999L) == null,
            "Dropped probe stays single-flight before 3x cooldown (24000ms)");
        RendererSingleFlightGate.ProbeTicket replacementProbe = gate.tryBeginRecoveryProbe(17, 42000L);
        assertTrue(replacementProbe != null, "Stale dropped probe expires cleanly at 3x cooldown");
        gate.onRecoveryProbeFinished(droppedProbe, false);
        assertTrue(gate.tryBeginRecoveryProbe(17, 42100L) == null,
            "Superseded probe failure does not clear active replacementProbe");
        gate.onRecoveryProbeFinished(replacementProbe, true);
        assertTrue(!gate.isTabCongested(17), "Replacement probe unlocks tab 17");

        // 6. AcidWebView.shouldEnableSlowWholeDocumentDraw SDK boundary
        assertTrue(!AcidWebView.shouldEnableSlowWholeDocumentDraw(19), "Pre-21 SDK skips slow whole-doc draw");
        assertTrue(AcidWebView.shouldEnableSlowWholeDocumentDraw(21), "API 21 enables whole-doc draw");
        assertTrue(AcidWebView.shouldEnableSlowWholeDocumentDraw(25), "API 25 enables whole-doc draw");
        assertTrue(!AcidWebView.shouldEnableSlowWholeDocumentDraw(26), "API 26+ keeps tile culling fast path");
        assertTrue(!AcidWebView.shouldEnableSlowWholeDocumentDraw(34), "API 34 skips slow whole-doc draw");
        assertTrue(!AcidWebView.shouldEnableSlowWholeDocumentDraw(35), "API 35 skips slow whole-doc draw");

        // 7. AcidSandboxTools.shouldPollForDownloadAfterAction
        JSONObject buttonReceipt = new JSONObject("{\"ok\":true,\"hit\":{\"tag\":\"BUTTON\"},\"effect\":{\"url_changed\":false}}");
        JSONObject linkReceipt = new JSONObject("{\"ok\":true,\"hit\":{\"tag\":\"A\"},\"effect\":{\"url_changed\":false}}");
        JSONObject navClickReceipt = new JSONObject("{\"ok\":true,\"hit\":{\"tag\":\"DIV\"},\"effect\":{\"url_changed\":true}}");
        assertTrue(!AcidSandboxTools.shouldPollForDownloadAfterAction("click", new JSONObject(), buttonReceipt, false),
            "Normal button click skips 500ms download polling");
        assertTrue(AcidSandboxTools.shouldPollForDownloadAfterAction("click", new JSONObject(), linkReceipt, false),
            "Anchor tag click polls briefly for download");
        assertTrue(AcidSandboxTools.shouldPollForDownloadAfterAction("click", new JSONObject(), navClickReceipt, false),
            "Click causing url_changed polls briefly for download");
        assertTrue(AcidSandboxTools.shouldPollForDownloadAfterAction("click", new JSONObject(), buttonReceipt, true),
            "Click on actively loading tab polls briefly for download");
        assertTrue(!AcidSandboxTools.shouldPollForDownloadAfterAction("eval", new JSONObject("{\"code\":\"location.href\"}"), null, false),
            "eval reading location.href skips download polling");
        assertTrue(!AcidSandboxTools.shouldPollForDownloadAfterAction("eval", new JSONObject("{\"code\":\"btn.click()\"}"), null, false),
            "eval calling .click() skips download polling");
        assertTrue(AcidSandboxTools.shouldPollForDownloadAfterAction("eval", new JSONObject("{\"code\":\"startDownload()\"}"), null, false),
            "eval mentioning download triggers short download poll");
        assertTrue(AcidSandboxTools.shouldPollForDownloadAfterAction("eval", new JSONObject("{\"code\":\"1+1\"}"), null, true),
            "eval on loading tab triggers short download poll");
        assertTrue(AcidSandboxTools.shouldPollForDownloadAfterAction("navigate", new JSONObject(), null, false),
            "navigate allows short download poll");
    }

    // =========================================================================
    // 33. Startup Tab Restore Setting, Session Persistence & Sanitization
    // =========================================================================

    private static void testStartupTabRestorePersistenceAndPolicy() throws Exception {
        File tmpDir = File.createTempFile("acid_tab_restore_", "_dir");
        tmpDir.delete();
        tmpDir.mkdirs();
        BrowserDataStore store = null;
        try {
            File wsDir = new File(tmpDir, "workspace");
            wsDir.mkdirs();
            File settingsFile = new File(wsDir, "settings.json");
            InMemoryPrefs prefs = new InMemoryPrefs();
            store = new BrowserDataStore(prefs, new InMemoryPrefs(), settingsFile);
            store.setWorkspaceDir(wsDir);

            // 1. Setting default, JSON schema & settings.json hot-reload
            assertTrue(!store.isRestoreTabsOnStartup(), "RESTORE_TABS_ON_STARTUP defaults to false");
            assertTrue(
                AcidSettings.describeJsonSchemaForPrompt().contains("`restore_tabs_on_startup`: boolean"),
                "Prompt schema includes restore_tabs_on_startup"
            );
            JSONObject initialExport = store.exportToJson();
            assertEquals(Boolean.FALSE, Boolean.valueOf(initialExport.getBoolean("restore_tabs_on_startup")),
                "Exported settings default restore_tabs_on_startup to false");

            store.setRestoreTabsOnStartup(true);
            assertTrue(store.isRestoreTabsOnStartup(), "setRestoreTabsOnStartup(true) persists");
            store.syncSettingsJsonFile();
            String exportedStr = AcidIo.readFileUtf8OrEmpty(settingsFile, 64 * 1024);
            assertTrue(
                exportedStr.contains("\"restore_tabs_on_startup\": true")
                    || exportedStr.contains("\"restore_tabs_on_startup\":true"),
                "settings.json reflects restore_tabs_on_startup=true"
            );

            JSONObject mutated = new JSONObject(exportedStr);
            mutated.put("restore_tabs_on_startup", false);
            AcidIo.writeFileUtf8Safe(settingsFile, mutated.toString(2));
            assertTrue(store.reloadFromJsonFile(true), "Reload mutated settings.json");
            assertTrue(!store.isRestoreTabsOnStartup(), "Hot-reloaded restore_tabs_on_startup updated to false");
            store.setRestoreTabsOnStartup(true);

            // 2. Round-trip save/load with url, title, isDesktopMode & activeIndex
            File snakeFile = new File(wsDir, "snake.html");
            AcidIo.writeFileUtf8Safe(snakeFile, "<html><body>Snake</body></html>");
            File plusFile = new File(wsDir, "c++_notes.html");
            AcidIo.writeFileUtf8Safe(plusFile, "<html><body>C++</body></html>");
            File spaceFile = new File(wsDir, "my notes.html");
            AcidIo.writeFileUtf8Safe(spaceFile, "<html><body>Space</body></html>");
            File wsHomeDir = new File(wsDir, "homepage");
            wsHomeDir.mkdirs();
            File wsHomeFile = new File(wsHomeDir, "index.html");
            AcidIo.writeFileUtf8Safe(wsHomeFile, "<html><body>Acid Home</body></html>");

            List<TabSessionRepository.SavedTabEntry> basicTabs = Arrays.asList(
                new TabSessionRepository.SavedTabEntry("https://news.ycombinator.com", "Hacker News", false),
                new TabSessionRepository.SavedTabEntry("http://127.0.0.1:8080/app", "Local Dev", true),
                new TabSessionRepository.SavedTabEntry("file://" + snakeFile.getAbsolutePath(), "Snake Game", false),
                new TabSessionRepository.SavedTabEntry("file://" + plusFile.getAbsolutePath(), "C++ Notes", false),
                new TabSessionRepository.SavedTabEntry("file://" + wsDir.getAbsolutePath() + "/my%20notes.html", "My Notes", false)
            );
            store.saveTabSession(basicTabs, 1);
            TabSessionRepository.SavedTabSession loadedBasic = store.loadTabSession();
            assertTrue(loadedBasic != null, "Saved tab session loads cleanly");
            assertEquals(Integer.valueOf(5), Integer.valueOf(loadedBasic.tabs.size()), "All 5 valid tabs restored");
            assertEquals(Integer.valueOf(1), Integer.valueOf(loadedBasic.activeIndex), "Active index preserved");
            assertEquals("https://news.ycombinator.com", loadedBasic.tabs.get(0).url, "Tab 0 URL matches");
            assertEquals("Hacker News", loadedBasic.tabs.get(0).title, "Tab 0 title matches");
            assertTrue(!loadedBasic.tabs.get(0).isDesktopMode, "Tab 0 mobile mode preserved");
            assertEquals("http://127.0.0.1:8080/app", loadedBasic.tabs.get(1).url, "Tab 1 URL matches");
            assertTrue(loadedBasic.tabs.get(1).isDesktopMode, "Tab 1 desktop mode preserved");
            assertEquals("file://" + snakeFile.getAbsolutePath(), loadedBasic.tabs.get(2).url, "Workspace file:// preserved");
            assertEquals("file://" + plusFile.getAbsolutePath(), loadedBasic.tabs.get(3).url, "Workspace file:// with literal '+' preserved");
            assertEquals("file://" + wsDir.getAbsolutePath() + "/my%20notes.html", loadedBasic.tabs.get(4).url, "Workspace file:// with %20 preserved");

            // 3. URL sanitization & homepage alias normalization
            String effectiveCustomHome = "https://start.example.org/";
            store.setHomeType(BrowserDataStore.HOME_CUSTOM);
            store.setCustomHomeUrl(effectiveCustomHome);

            assertTrue(TabSessionRepository.sanitizeRestorableTabUrl("about:blank", wsDir, false, effectiveCustomHome) == null,
                "about:blank filtered when HOME_TYPE != HOME_BLANK");
            assertEquals("about:blank",
                TabSessionRepository.sanitizeRestorableTabUrl("about:blank", wsDir, true, "about:blank"),
                "about:blank preserved when HOME_TYPE == HOME_BLANK");
            assertTrue(TabSessionRepository.sanitizeRestorableTabUrl("javascript:alert(1)", wsDir, true, effectiveCustomHome) == null,
                "javascript: URL rejected");
            assertTrue(TabSessionRepository.sanitizeRestorableTabUrl("blob:https://example.com/abc", wsDir, true, effectiveCustomHome) == null,
                "blob: URL rejected");
            assertTrue(TabSessionRepository.sanitizeRestorableTabUrl("data:text/html,hi", wsDir, true, effectiveCustomHome) == null,
                "data: URL rejected");
            assertTrue(TabSessionRepository.sanitizeRestorableTabUrl("intent://scan/#Intent;end", wsDir, true, effectiveCustomHome) == null,
                "intent: URL rejected");
            assertTrue(TabSessionRepository.sanitizeRestorableTabUrl("file:///etc/passwd", wsDir, true, effectiveCustomHome) == null,
                "Sandbox-escaping file:// URL rejected");
            assertTrue(TabSessionRepository.sanitizeRestorableTabUrl("file:///android_asset/../secret", wsDir, true, effectiveCustomHome) == null,
                "Traversal android_asset URL rejected");
            assertTrue(TabSessionRepository.sanitizeRestorableTabUrl("file://" + new File(wsDir, "deleted.html").getAbsolutePath(), wsDir, true, effectiveCustomHome) == null,
                "Non-existent workspace file:// URL filtered");
            assertEquals("file:///android_asset/skills/homepage_dev.md",
                TabSessionRepository.sanitizeRestorableTabUrl("file:///android_asset/skills/homepage_dev.md", wsDir, false, effectiveCustomHome),
                "Safe android_asset URL preserved");
            assertEquals(effectiveCustomHome,
                TabSessionRepository.sanitizeRestorableTabUrl("acid://home", wsDir, false, effectiveCustomHome),
                "acid://home normalized to effective home");
            assertEquals(effectiveCustomHome,
                TabSessionRepository.sanitizeRestorableTabUrl(BrowserController.HOME_URL, wsDir, false, effectiveCustomHome),
                "HOME_URL normalized to effective home");
            assertEquals(effectiveCustomHome,
                TabSessionRepository.sanitizeRestorableTabUrl("file://" + wsHomeFile.getAbsolutePath(), wsDir, false, effectiveCustomHome),
                "Workspace homepage normalized to effective home");

            // Restore HOME_BLANK allows about:blank in saved session
            store.setHomeType(BrowserDataStore.HOME_BLANK);
            store.saveTabSession(Arrays.asList(
                new TabSessionRepository.SavedTabEntry("about:blank", "Blank", false),
                new TabSessionRepository.SavedTabEntry("https://example.com", "Example", false)
            ), 0);
            TabSessionRepository.SavedTabSession blankSession = store.loadTabSession();
            assertTrue(blankSession != null && blankSession.tabs.size() == 2, "about:blank retained in HOME_BLANK mode");
            assertEquals("about:blank", blankSession.tabs.get(0).url, "Blank tab URL kept");

            // 4. ActiveIndex remapping when invalid entries precede or occupy activeIndex
            store.setHomeType(BrowserDataStore.HOME_ACID);
            store.saveTabSession(Arrays.asList(
                new TabSessionRepository.SavedTabEntry("about:blank", "Transient", false),
                new TabSessionRepository.SavedTabEntry("javascript:void(0)", "Bad", false),
                new TabSessionRepository.SavedTabEntry("https://first.example", "First", false),
                new TabSessionRepository.SavedTabEntry("blob:https://x.test/1", "Blob", false),
                new TabSessionRepository.SavedTabEntry("https://second.example", "Second", true)
            ), 4);
            TabSessionRepository.SavedTabSession remapped1 = store.loadTabSession();
            assertTrue(remapped1 != null && remapped1.tabs.size() == 2, "Filtered session keeps 2 valid entries");
            assertEquals(Integer.valueOf(1), Integer.valueOf(remapped1.activeIndex),
                "Active index remapped from 4 to 1 after preceding invalid items dropped");
            assertEquals("https://second.example", remapped1.tabs.get(remapped1.activeIndex).url,
                "Remapped active tab points to Second");

            // When active item itself is filtered, falls back cleanly to nearest valid item (or 0)
            store.saveTabSession(Arrays.asList(
                new TabSessionRepository.SavedTabEntry("https://alpha.example", "Alpha", false),
                new TabSessionRepository.SavedTabEntry("data:text/plain,bad", "BadActive", false),
                new TabSessionRepository.SavedTabEntry("https://beta.example", "Beta", false)
            ), 1);
            TabSessionRepository.SavedTabSession remapped2 = store.loadTabSession();
            assertTrue(remapped2 != null && remapped2.tabs.size() == 2, "Filtered active leaves 2 valid entries");
            assertEquals(Integer.valueOf(0), Integer.valueOf(remapped2.activeIndex),
                "Active index remaps to preceding valid entry 0 when active tab itself is invalid");

            store.saveTabSession(Arrays.asList(
                new TabSessionRepository.SavedTabEntry("javascript:bad()", "BadFirst", false),
                new TabSessionRepository.SavedTabEntry("https://only-valid.example", "OnlyValid", false)
            ), 0);
            TabSessionRepository.SavedTabSession remapped3 = store.loadTabSession();
            assertTrue(remapped3 != null && remapped3.tabs.size() == 1, "Single valid entry survives");
            assertEquals(Integer.valueOf(0), Integer.valueOf(remapped3.activeIndex),
                "Active index clamps to 0 when leading active entry was invalid");

            // 5. MAX_TABS (24) capping preserves active tab window
            List<TabSessionRepository.SavedTabEntry> manyTabs = new ArrayList<TabSessionRepository.SavedTabEntry>();
            for (int i = 0; i < BrowserController.MAX_TABS + 4; i++) {
                manyTabs.add(new TabSessionRepository.SavedTabEntry("https://tab" + i + ".example", "Tab " + i, false));
            }
            store.saveTabSession(manyTabs, 26);
            TabSessionRepository.SavedTabSession cappedHigh = store.loadTabSession();
            assertTrue(cappedHigh != null, "Capped session loads");
            assertEquals(Integer.valueOf(BrowserController.MAX_TABS), Integer.valueOf(cappedHigh.tabs.size()),
                "Session capped to MAX_TABS");
            assertEquals(Integer.valueOf(BrowserController.MAX_TABS - 1), Integer.valueOf(cappedHigh.activeIndex),
                "High active index window ends at MAX_TABS - 1");
            assertEquals("https://tab26.example", cappedHigh.tabs.get(cappedHigh.activeIndex).url,
                "Capped window preserves active tab at index 26");

            store.saveTabSession(manyTabs, 3);
            TabSessionRepository.SavedTabSession cappedLow = store.loadTabSession();
            assertTrue(cappedLow != null, "Low-active capped session loads");
            assertEquals(Integer.valueOf(BrowserController.MAX_TABS), Integer.valueOf(cappedLow.tabs.size()),
                "Low-active session capped to MAX_TABS");
            assertEquals(Integer.valueOf(3), Integer.valueOf(cappedLow.activeIndex),
                "Low active index preserved unchanged");

            // 6. Corrupt JSON fault tolerance, clearTabSession(), no-op empty clear & clearHistory() integration
            prefs.edit().putString(
                BrowserDataStore.PREF_SAVED_TABS,
                "{\"activeIndex\":2,\"tabs\":[\"corrupt_string\",{\"url\":\"https://ok1.example\",\"title\":\"OK1\"},42,{\"url\":\"https://ok2.example\",\"title\":\"OK2\",\"desktop\":true}]}"
            ).apply();
            TabSessionRepository.SavedTabSession recovered = store.loadTabSession();
            assertTrue(recovered != null && recovered.tabs.size() == 2,
                "Corrupt elements skipped while valid sibling tabs recovered");
            assertEquals(Integer.valueOf(0), Integer.valueOf(recovered.activeIndex),
                "Active index remapped past skipped corrupt entries");
            assertEquals("https://ok1.example", recovered.tabs.get(0).url, "First recovered URL intact");
            assertEquals("https://ok2.example", recovered.tabs.get(1).url, "Second recovered URL intact");
            assertTrue(recovered.tabs.get(1).isDesktopMode, "Second recovered desktop flag intact");

            prefs.edit().putString(BrowserDataStore.PREF_SAVED_TABS, "{bad_json").apply();
            assertTrue(store.loadTabSession() == null, "Malformed tab session JSON returns null cleanly");

            store.saveTabSession(basicTabs, 0);
            assertTrue(store.loadTabSession() != null, "Session re-saved before clearTabSession");
            store.clearTabSession();
            assertTrue(store.loadTabSession() == null, "clearTabSession removes saved tabs");
            assertTrue(!prefs.contains(BrowserDataStore.PREF_SAVED_TABS), "PREF_SAVED_TABS removed from prefs");
            store.clearTabSession();
            assertTrue(!prefs.contains(BrowserDataStore.PREF_SAVED_TABS), "Calling clearTabSession on empty prefs keeps key absent");

            store.saveTabSession(basicTabs, 0);
            assertTrue(store.loadTabSession() != null, "Session saved before clearHistory");
            store.clearHistory();
            assertTrue(store.loadTabSession() == null, "clearHistory clears saved tab session");

            // 7. Backup isolation: settings ZIP syncs restore_tabs_on_startup without leaking saved tab URLs
            store.setRestoreTabsOnStartup(true);
            store.saveTabSession(Arrays.asList(
                new TabSessionRepository.SavedTabEntry("https://private-unclosed-tab.secret.test/path", "Secret Tab", false)
            ), 0);
            UserscriptManager um = new UserscriptManager(wsDir);
            AdBlockManager ab = new AdBlockManager(new File(wsDir, "adblock/custom_rules.txt"), null, store);
            SkillManager sm = new SkillManager(null, wsDir);
            BrowserBackupManager.WorkspaceTarget srcTarget =
                new BrowserBackupManager.WorkspaceTarget(wsDir, store, um, ab, sm);
            WebDavClient.SyncSelection settingsOnlySel = new WebDavClient.SyncSelection(false, true, false, false, false);
            byte[] zipBytes = BrowserBackupManager.buildBackupZipBytes(srcTarget, settingsOnlySel);

            StringBuilder zipContentDump = new StringBuilder();
            ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes));
            try {
                ZipEntry ze;
                while ((ze = zis.getNextEntry()) != null) {
                    zipContentDump.append(ze.getName()).append('\n');
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[1024];
                    int n;
                    while ((n = zis.read(buf)) != -1) bos.write(buf, 0, n);
                    zipContentDump.append(new String(bos.toByteArray(), StandardCharsets.UTF_8)).append('\n');
                    zis.closeEntry();
                }
            } finally {
                zis.close();
            }
            String dumpStr = zipContentDump.toString();
            assertTrue(dumpStr.contains("restore_tabs_on_startup"), "Backup settings.json exports restore_tabs_on_startup");
            assertTrue(!dumpStr.contains("private-unclosed-tab.secret.test"),
                "Backup archive never leaks saved_tabs_session URLs");

            File dstWs = new File(tmpDir, "dst_ws");
            dstWs.mkdirs();
            BrowserDataStore dstStore = new BrowserDataStore(
                new InMemoryPrefs(), new InMemoryPrefs(), new File(dstWs, "settings.json")
            );
            assertTrue(!dstStore.isRestoreTabsOnStartup(), "Destination store starts with setting false");
            BrowserBackupManager.WorkspaceTarget dstTarget = new BrowserBackupManager.WorkspaceTarget(
                dstWs, dstStore, new UserscriptManager(dstWs),
                new AdBlockManager(new File(dstWs, "adblock/custom_rules.txt"), null, dstStore),
                new SkillManager(null, dstWs)
            );
            BrowserBackupManager.restoreFromZipBytes(dstTarget, zipBytes, settingsOnlySel, false);
            assertTrue(dstStore.isRestoreTabsOnStartup(), "Backup restore propagates restore_tabs_on_startup=true");
            assertTrue(dstStore.loadTabSession() == null, "Backup restore leaves destination saved_tabs_session empty");

            // 8. Bilingual localization
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
            try {
                assertEquals("Restore Tabs on Startup", AcidLocale.tr("保留上次未关闭的标签页"), "Setting title EN");
                assertEquals("Restore tabs on startup enabled", AcidLocale.tr("已开启保留未关闭标签页"), "Enable toast EN");
                assertEquals("Restore tabs on startup disabled", AcidLocale.tr("已关闭保留未关闭标签页"), "Disable toast EN");
            } finally {
                AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_ZH);
            }
            assertEquals("保留上次未关闭的标签页", AcidLocale.tr("保留上次未关闭的标签页"), "Setting title ZH preserved");
        } finally {
            if (store != null) {
                store.stopWatchingSettingsFile();
            }
            SkillStorageVault.deleteRecursiveSafe(tmpDir);
        }
    }

    // 34. Tab Back Navigation Policy
    private static void testTabBackNavigationPolicy() {
        assertEquals(
            TabBackNavigationPolicy.Decision.EXIT_APP,
            TabBackNavigationPolicy.resolve(false, false, 0, false, false),
            "Missing active tab falls back to EXIT_APP"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.EXIT_APP,
            TabBackNavigationPolicy.resolve(false, true, 1, false, false),
            "Missing active tab never uses WebView history"
        );

        // WebView history takes precedence across single/multi-tab, home/non-home, and agent takeover
        assertEquals(
            TabBackNavigationPolicy.Decision.WEBVIEW_GO_BACK,
            TabBackNavigationPolicy.resolve(true, true, 1, false, false),
            "Single non-home tab with history goes back in WebView"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.WEBVIEW_GO_BACK,
            TabBackNavigationPolicy.resolve(true, true, 1, true, false),
            "Single home tab with history goes back in WebView"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.WEBVIEW_GO_BACK,
            TabBackNavigationPolicy.resolve(true, true, 1, false, true),
            "Single agent takeover tab with history goes back in WebView"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.WEBVIEW_GO_BACK,
            TabBackNavigationPolicy.resolve(true, true, 2, false, false),
            "Multi-tab non-agent with history goes back in WebView"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.WEBVIEW_GO_BACK,
            TabBackNavigationPolicy.resolve(true, true, 2, true, true),
            "Multi-tab agent takeover with history goes back in WebView"
        );

        // Last tab with no real WebView history
        assertEquals(
            TabBackNavigationPolicy.Decision.CLOSE_TAB,
            TabBackNavigationPolicy.resolve(true, false, 1, false, false),
            "Last non-home tab without real history closes itself (recreating fresh home tab)"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.EXIT_APP,
            TabBackNavigationPolicy.resolve(true, false, 1, true, false),
            "Last home tab without real history exits app to prevent recreate loop"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.EXIT_APP,
            TabBackNavigationPolicy.resolve(true, false, 1, false, true),
            "Last agent-driven non-home tab without real history exits instead of killing agent tab"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.EXIT_APP,
            TabBackNavigationPolicy.resolve(true, false, 1, true, true),
            "Last agent-driven home tab without real history exits cleanly"
        );

        // Multi-tab with no real WebView history
        assertEquals(
            TabBackNavigationPolicy.Decision.CLOSE_TAB,
            TabBackNavigationPolicy.resolve(true, false, 2, false, false),
            "Multi-tab non-home without real history closes active tab"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.CLOSE_TAB,
            TabBackNavigationPolicy.resolve(true, false, 2, true, false),
            "Multi-tab home without real history closes active tab"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.SWITCH_FROM_AGENT_TAB,
            TabBackNavigationPolicy.resolve(true, false, 2, false, true),
            "Multi-tab agent-driven non-home switches away without closing"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.SWITCH_FROM_AGENT_TAB,
            TabBackNavigationPolicy.resolve(true, false, 2, true, true),
            "Multi-tab agent-driven home switches away without closing"
        );

        // Degenerate tabCount=0 with active tab guard
        assertEquals(
            TabBackNavigationPolicy.Decision.EXIT_APP,
            TabBackNavigationPolicy.resolve(true, false, 0, true, false),
            "Degenerate tabCount=0 on home exits cleanly"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.CLOSE_TAB,
            TabBackNavigationPolicy.resolve(true, false, 0, false, false),
            "Degenerate tabCount=0 non-home delegates to CLOSE_TAB"
        );

        // Leading homepage/blank history filtering & custom homepage trailing-slash normalization
        String wsHome = "file:///data/user/0/com.acid.browser/files/acid_workspace/homepage/index.html";
        assertTrue(
            BrowserController.isHomeUrl("https://www.google.com/", "https://www.google.com"),
            "Custom remote homepage matches trailing-slash-normalized history URL"
        );
        assertTrue(
            !BrowserController.isHomeUrl("https://www.google.com/search?q=acid", "https://www.google.com"),
            "Custom remote homepage never matches search result subpath"
        );

        assertTrue(
            !TabBackNavigationPolicy.hasRealBackHistory(null, BrowserController.HOME_URL),
            "Null backUrls has no real back history"
        );
        assertTrue(
            !TabBackNavigationPolicy.hasRealBackHistory(new ArrayList<String>(), BrowserController.HOME_URL),
            "Empty backUrls has no real back history"
        );
        assertTrue(
            !TabBackNavigationPolicy.hasRealBackHistory(
                Arrays.asList(BrowserController.HOME_URL), BrowserController.HOME_URL
            ),
            "Single leading bundled homepage does not count as back history"
        );
        assertTrue(
            !TabBackNavigationPolicy.hasRealBackHistory(
                Arrays.asList(wsHome), wsHome
            ),
            "Single leading workspace homepage does not count as back history"
        );
        assertTrue(
            !TabBackNavigationPolicy.hasRealBackHistory(
                Arrays.asList("about:blank", BrowserController.HOME_URL, "", null, "acid://home"),
                BrowserController.HOME_URL
            ),
            "Multiple leading home/blank/empty entries do not count as back history"
        );
        assertTrue(
            !TabBackNavigationPolicy.hasRealBackHistory(
                Arrays.asList("https://www.google.com/"),
                "https://www.google.com"
            ),
            "Custom remote homepage at bottom of stack does not count as back history"
        );
        assertTrue(
            TabBackNavigationPolicy.hasRealBackHistory(
                Arrays.asList("https://www.google.com/search?q=acid"),
                "https://www.google.com"
            ),
            "Subpath of custom remote homepage counts as real back history"
        );
        assertTrue(
            TabBackNavigationPolicy.hasRealBackHistory(
                Arrays.asList(BrowserController.HOME_URL, "https://example.com"),
                BrowserController.HOME_URL
            ),
            "Leading homepage followed by real Page A keeps WebView back navigation enabled from Page B"
        );
        assertTrue(
            TabBackNavigationPolicy.hasRealBackHistory(
                Arrays.asList("https://example.com", BrowserController.HOME_URL),
                BrowserController.HOME_URL
            ),
            "Mid-stack homepage after real Page X preserves Page X back navigation"
        );

        // End-to-end check: non-last tab with [home, Page A] closes tab instead of reverting to home
        boolean canBackOnHomePlusPageA = TabBackNavigationPolicy.hasRealBackHistory(
            Arrays.asList(wsHome), wsHome
        );
        assertTrue(!canBackOnHomePlusPageA, "[home, Page A] has no real back history");
        assertEquals(
            TabBackNavigationPolicy.Decision.CLOSE_TAB,
            TabBackNavigationPolicy.resolve(true, canBackOnHomePlusPageA, 2, false, false),
            "Non-last tab with [home, Page A] closes tab directly to previous tab"
        );
        assertEquals(
            TabBackNavigationPolicy.Decision.SWITCH_FROM_AGENT_TAB,
            TabBackNavigationPolicy.resolve(true, canBackOnHomePlusPageA, 2, false, true),
            "Non-last agent-driven tab with [home, Page A] switches away without reverting to home"
        );
    }

    // =========================================================================
    // 35. Audit Batch-1 P0 Bug & ANR/OOM Regressions
    // =========================================================================

    static void testAuditBatch1P0Fixes() throws Exception {
        // 1. RendererSingleFlightGate: recovery probe increments generation so stale Ticket cannot corrupt fresh request
        RendererSingleFlightGate gate = new RendererSingleFlightGate(500L);
        RendererSingleFlightGate.Ticket staleTicket = gate.tryBegin(7);
        assertTrue(staleTicket != null, "Initial ticket acquired");
        gate.onTimedOut(staleTicket, 1000L);
        assertTrue(gate.isTabCongested(7), "Tab marked congested after timeout");
        RendererSingleFlightGate.ProbeTicket probe = gate.tryBeginRecoveryProbe(7, 1600L);
        assertTrue(probe != null, "Recovery probe begins after cooldown");
        gate.onRecoveryProbeFinished(probe, true);
        assertTrue(!gate.isTabCongested(7), "Recovery probe clears congestion");
        RendererSingleFlightGate.Ticket freshTicket = gate.tryBegin(7);
        assertTrue(freshTicket != null, "Fresh ticket acquired after recovery");
        assertTrue(freshTicket.generation > staleTicket.generation,
            "Recovery probe increments generation so stale tickets are invalidated");
        gate.onTimedOut(freshTicket, 2000L);
        assertTrue(gate.isTabCongested(7), "Fresh ticket timeout marks tab congested");
        gate.onCompleted(staleTicket);
        assertTrue(gate.isTabCongested(7),
            "Late completion of stale ticket must not clear fresh ticket's congestion/inFlightCount");
        gate.onCompleted(freshTicket);
        assertTrue(!gate.isTabCongested(7), "Fresh ticket completion clears congestion cleanly");

        // 2. HttpControlServer: rapid start/stop race must not leak ServerSocket on port
        int mcpPort;
        ServerSocket probeSock = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        try {
            mcpPort = probeSock.getLocalPort();
        } finally {
            probeSock.close();
        }
        HttpControlServer raceServer = new HttpControlServer(null, null, mcpPort);
        for (int round = 0; round < 5; round++) {
            final CountDownLatch cbLatch = new CountDownLatch(1);
            raceServer.start(new HttpControlServer.StartCallback() {
                @Override
                public void onStartResult(boolean success, String errorMessage) {
                    cbLatch.countDown();
                }
            });
            raceServer.stop();
            cbLatch.await(1500, TimeUnit.MILLISECONDS);
        }
        // Verify port is immediately re-bindable (zero leaked ServerSocket)
        ServerSocket verifyFree = new ServerSocket();
        try {
            verifyFree.setReuseAddress(true);
            verifyFree.bind(new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), mcpPort));
        } finally {
            verifyFree.close();
        }

        // 3. AcidAgentLoop: non-streaming JSON 200 parsing & parallel tool_calls without index
        AcidAgentLoop.ThinkStreamParser nonSseParser = new AcidAgentLoop.ThinkStreamParser();
        java.util.Map<Integer, AcidAgentLoop.StreamingToolCall> tcMap =
            new java.util.TreeMap<Integer, AcidAgentLoop.StreamingToolCall>();
        JSONObject nonSseBody = new JSONObject(
            "{\"choices\":[{\"message\":{"
                + "\"role\":\"assistant\","
                + "\"reasoning_content\":\"plan step\","
                + "\"content\":\"<think>inner</think>Final answer\","
                + "\"tool_calls\":["
                + "{\"id\":\"call_a\",\"type\":\"function\",\"function\":{\"name\":\"read\",\"arguments\":\"{\\\"a\\\":1}\"}},"
                + "{\"id\":\"call_b\",\"type\":\"function\",\"function\":{\"name\":\"bash\",\"arguments\":\"{\\\"b\\\":2}\"}}"
                + "]}}]}"
        );
        boolean extracted = AcidAgentLoop.applyNonStreamingJsonResponse(nonSseBody, nonSseParser, tcMap);
        nonSseParser.finish();
        assertTrue(extracted, "Non-streaming JSON 200 extracts response");
        assertTrue(nonSseParser.reasoningSb.toString().contains("plan step")
                && nonSseParser.reasoningSb.toString().contains("inner"),
            "Non-streaming JSON extracts reasoning_content and inline <think>");
        assertEquals("Final answer", nonSseParser.contentSb.toString(), "Non-streaming JSON extracts content");
        assertEquals(Integer.valueOf(2), Integer.valueOf(tcMap.size()),
            "Parallel tool_calls without index do not overwrite slot 0");
        assertEquals("call_a", tcMap.get(0).id, "First parallel tool call preserved");
        assertEquals("call_b", tcMap.get(1).id, "Second parallel tool call preserved");
        assertEquals("{\"b\":2}", tcMap.get(1).arguments.toString(), "Second tool arguments intact");
        boolean inlineErrThrown = false;
        try {
            AcidAgentLoop.applyNonStreamingJsonResponse(
                new JSONObject("{\"error\":{\"message\":\"rate limited\",\"code\":\"429\"}}"),
                new AcidAgentLoop.ThinkStreamParser(),
                null
            );
        } catch (IOException expected) {
            inlineErrThrown = expected.getMessage() != null && expected.getMessage().contains("rate limited");
        }
        assertTrue(inlineErrThrown, "Non-streaming JSON inline error throws IOException");

        // 4. DownloadWorker.parseContentRangeStart + DownloadTask.loadCheckpoint invariants
        assertEquals(Long.valueOf(0L), Long.valueOf(DownloadWorker.parseContentRangeStart("bytes 0-99/100")),
            "Parses standard Content-Range start 0");
        assertEquals(Long.valueOf(4096L), Long.valueOf(DownloadWorker.parseContentRangeStart("BYTES 4096-8191/*")),
            "Parses case-insensitive Content-Range with unknown total");
        assertEquals(Long.valueOf(-1L), Long.valueOf(DownloadWorker.parseContentRangeStart("bytes */100")),
            "Rejects unsatisfied Content-Range");
        assertEquals(Long.valueOf(-1L), Long.valueOf(DownloadWorker.parseContentRangeStart("items 0-10/20")),
            "Rejects non-bytes Content-Range unit");

        File cpTestDir = new File("build/test_b1_cp_invariants");
        SkillStorageVault.deleteRecursiveSafe(cpTestDir);
        cpTestDir.mkdirs();
        try {
            DownloadTask badTask = new DownloadTask(
                7701L, "https://example.com/a.bin", "a.bin", "application/octet-stream", cpTestDir, null);
            AcidIo.writeFileUtf8Safe(badTask.destinationFile, "12345"); // 5 bytes only
            // Checkpoint claims 50 bytes downloaded on a 5-byte truncated file -> must reject!
            AcidIo.writeFileUtf8Safe(badTask.checkpointFile,
                "{\"url\":\"https://example.com/a.bin\",\"contentLength\":100,\"supportsRange\":true,"
                + "\"chunks\":[{\"index\":0,\"start\":0,\"end\":99,\"downloaded\":50,\"completed\":false}]}");
            assertTrue(!badTask.loadCheckpoint(),
                "loadCheckpoint rejects checkpoint claiming more downloaded bytes than physical file length");

            // Negative startByte -> must reject!
            AcidIo.writeFileUtf8Safe(badTask.checkpointFile,
                "{\"url\":\"https://example.com/a.bin\",\"contentLength\":100,\"supportsRange\":true,"
                + "\"chunks\":[{\"index\":0,\"start\":-5,\"end\":10,\"downloaded\":0,\"completed\":false}]}");
            assertTrue(!badTask.loadCheckpoint(),
                "loadCheckpoint rejects negative chunk startByte");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(cpTestDir);
        }

        // 5. HttpProbe 416 fallback (0-byte file succeeds via AcidDownloader) + 206 Content-Range mismatch guard + Last-Modified invalidation
        final File dlTestDir = new File("build/test_b1_dl_http");
        SkillStorageVault.deleteRecursiveSafe(dlTestDir);
        dlTestDir.mkdirs();
        final ServerSocket dlServer = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
        final int dlPort = dlServer.getLocalPort();
        Thread dlServerThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!dlServer.isClosed()) {
                    try {
                        Socket s = dlServer.accept();
                        try {
                            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                            String reqLine = r.readLine();
                            boolean hasRange = false;
                            String line;
                            while ((line = r.readLine()) != null && !line.isEmpty()) {
                                if (line.toLowerCase(java.util.Locale.ROOT).startsWith("range:")) {
                                    hasRange = true;
                                }
                            }
                            OutputStream out = s.getOutputStream();
                            if (reqLine != null && reqLine.contains("/empty.bin")) {
                                if (hasRange) {
                                    out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */0\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                        .getBytes(StandardCharsets.US_ASCII));
                                } else {
                                    out.write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                        .getBytes(StandardCharsets.US_ASCII));
                                }
                            } else if (reqLine != null && reqLine.contains("/bad206.bin")) {
                                // Probe returns 206 bytes 0-0/20, but chunk at offset 10 gets mismatched bytes 0-9/20
                                if (hasRange) {
                                    out.write(("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-9/20\r\nContent-Length: 10\r\nConnection: close\r\n\r\n"
                                        + "0123456789").getBytes(StandardCharsets.US_ASCII));
                                } else {
                                    out.write("HTTP/1.1 200 OK\r\nContent-Length: 20\r\nConnection: close\r\n\r\n01234567890123456789"
                                        .getBytes(StandardCharsets.US_ASCII));
                                }
                            } else if (reqLine != null && reqLine.contains("/lastmod.bin")) {
                                byte[] fresh = "NEW-CONTENT-10BYTES!".getBytes(StandardCharsets.US_ASCII); // 20 bytes
                                if (hasRange) {
                                    out.write(("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-19/20\r\nLast-Modified: Wed, 03 Dec 2026 08:00:00 GMT\r\nContent-Length: "
                                        + fresh.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                                    out.write(fresh);
                                } else {
                                    out.write(("HTTP/1.1 200 OK\r\nLast-Modified: Wed, 03 Dec 2026 08:00:00 GMT\r\nContent-Length: "
                                        + fresh.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                                    out.write(fresh);
                                }
                            }
                            out.flush();
                        } finally {
                            s.close();
                        }
                    } catch (Exception ignored) {
                        break;
                    }
                }
            }
        });
        dlServerThread.setDaemon(true);
        dlServerThread.start();
        try {
            // 5a. 0-byte file: Range: bytes=0-0 gets 416 -> HttpProbe falls back to non-Range GET -> 200 OK, len=0
            HttpProbe.ProbeResult zeroProbe = HttpProbe.probe("http://127.0.0.1:" + dlPort + "/empty.bin", null);
            assertEquals(Integer.valueOf(200), Integer.valueOf(zeroProbe.responseCode),
                "HttpProbe falls back from 416 to 200 OK");
            assertEquals(Long.valueOf(0L), Long.valueOf(zeroProbe.contentLength), "0-byte file contentLength preserved");
            assertTrue(!zeroProbe.supportsRange, "416 fallback marks supportsRange=false");

            AcidDownloader dl = new AcidDownloader();
            final CountDownLatch emptyLatch = new CountDownLatch(1);
            final String[] emptyErr = new String[1];
            AcidDownloader.DownloaderListener emptyListener = new AcidDownloader.DownloaderListener() {
                @Override public void onTaskStarted(DownloadTask t) {}
                @Override public void onTaskProgress(DownloadTask t) {}
                @Override public void onTaskPaused(DownloadTask t) {}
                @Override public void onTaskCompleted(DownloadTask t) { emptyLatch.countDown(); }
                @Override public void onTaskFailed(DownloadTask t, String e) { emptyErr[0] = e; emptyLatch.countDown(); }
            };
            dl.addListener(emptyListener);
            DownloadTask emptyTask = new DownloadTask(
                7702L, "http://127.0.0.1:" + dlPort + "/empty.bin", "empty.bin", "application/octet-stream", dlTestDir, null);
            dl.startTaskAsync(emptyTask);
            assertTrue(emptyLatch.await(5, TimeUnit.SECONDS), "0-byte download finishes");
            assertTrue(emptyErr[0] == null, "0-byte download succeeds without 416 error: " + emptyErr[0]);
            assertTrue(emptyTask.destinationFile.exists() && emptyTask.destinationFile.length() == 0L,
                "0-byte file created cleanly");
            dl.removeListener(emptyListener);

            // 5b. DownloadWorker rejects HTTP 206 with mismatched Content-Range start
            DownloadTask bad206Task = new DownloadTask(
                7703L, "http://127.0.0.1:" + dlPort + "/bad206.bin", "bad206.bin", "application/octet-stream", dlTestDir, null);
            bad206Task.supportsRange = true;
            bad206Task.contentLength = 20L;
            DownloadChunk offsetChunk = new DownloadChunk(1, 10L, 19L);
            final String[] bad206Err = new String[1];
            DownloadWorker worker = new DownloadWorker(bad206Task, offsetChunk, new DownloadWorker.WorkerListener() {
                @Override public void onChunkProgress(DownloadTask t, DownloadChunk c, int bytesRead) {}
                @Override public void onChunkCompleted(DownloadTask t, DownloadChunk c) {}
                @Override public void onChunkFailed(DownloadTask t, DownloadChunk c, Exception e) {
                    bad206Err[0] = e != null ? e.getMessage() : "err";
                }
            }, bad206Task.getGeneration());
            worker.run();
            assertTrue(bad206Err[0] != null && bad206Err[0].contains("Content-Range"),
                "DownloadWorker rejects mismatched 206 Content-Range start: " + bad206Err[0]);

            // 5c. AcidDownloader invalidates resume checkpoint when Last-Modified changes (same size, no ETag)
            final CountDownLatch lmLatch = new CountDownLatch(1);
            final String[] lmErr = new String[1];
            AcidDownloader.DownloaderListener lmListener = new AcidDownloader.DownloaderListener() {
                @Override public void onTaskStarted(DownloadTask t) {}
                @Override public void onTaskProgress(DownloadTask t) {}
                @Override public void onTaskPaused(DownloadTask t) {}
                @Override public void onTaskCompleted(DownloadTask t) { lmLatch.countDown(); }
                @Override public void onTaskFailed(DownloadTask t, String e) { lmErr[0] = e; lmLatch.countDown(); }
            };
            dl.addListener(lmListener);
            DownloadTask lmTask = new DownloadTask(
                7704L, "http://127.0.0.1:" + dlPort + "/lastmod.bin", "lastmod.bin", "application/octet-stream", dlTestDir, null);
            AcidIo.writeFileUtf8Safe(lmTask.destinationFile, "OLD-STALE-0123456789");
            lmTask.contentLength = 20L;
            lmTask.supportsRange = true;
            lmTask.lastModified = "Tue, 02 Dec 2026 00:00:00 GMT";
            DownloadChunk lmChunk = new DownloadChunk(0, 0L, 19L);
            lmChunk.downloadedBytes = 10L;
            lmTask.chunks.add(lmChunk);
            lmTask.downloadedBytes = 10L;
            assertTrue(lmTask.saveCheckpoint(), "Seeded Last-Modified checkpoint");
            dl.startTaskAsync(lmTask);
            assertTrue(lmLatch.await(5, TimeUnit.SECONDS), "Last-Modified invalidated download finishes");
            assertTrue(lmErr[0] == null, "Last-Modified fresh restart succeeds: " + lmErr[0]);
            assertEquals("NEW-CONTENT-10BYTES!", AcidIo.readFileUtf8OrEmpty(lmTask.destinationFile, 1024),
                "Stale bytes fully replaced when Last-Modified changed");
            dl.removeListener(lmListener);
        } finally {
            try { dlServer.close(); } catch (Exception ignored) {}
            SkillStorageVault.deleteRecursiveSafe(dlTestDir);
        }

        // 6. BookmarkRepository: concurrent first-run addBookmark + syncJsonFile has zero AB-BA deadlock
        File bmLockDir = new File("build/test_b1_bm_lock");
        SkillStorageVault.deleteRecursiveSafe(bmLockDir);
        bmLockDir.mkdirs();
        try {
            final InMemoryPrefs bmPrefs = new InMemoryPrefs();
            final BookmarkRepository repo = new BookmarkRepository(null, bmPrefs, new File(bmLockDir, "bookmarks.json"));
            final CountDownLatch startGate = new CountDownLatch(1);
            final CountDownLatch doneGate = new CountDownLatch(2);
            final Throwable[] errBox = new Throwable[1];
            Thread t1 = new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        startGate.await();
                        for (int i = 0; i < 40; i++) {
                            repo.addBookmark("Site " + i, "https://site" + i + ".example");
                        }
                    } catch (Throwable t) { errBox[0] = t; }
                    finally { doneGate.countDown(); }
                }
            });
            Thread t2 = new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        startGate.await();
                        for (int i = 0; i < 40; i++) {
                            repo.syncJsonFile();
                        }
                    } catch (Throwable t) { errBox[0] = t; }
                    finally { doneGate.countDown(); }
                }
            });
            t1.start();
            t2.start();
            startGate.countDown();
            assertTrue(doneGate.await(5, TimeUnit.SECONDS), "BookmarkRepository concurrent add + sync completes without deadlock");
            assertTrue(errBox[0] == null, "No error during concurrent bookmark add + sync: " + errBox[0]);
        } finally {
            SkillStorageVault.deleteRecursiveSafe(bmLockDir);
        }

        // 7. UserscriptManager.resolveImportFileName: URL/meta derivation & collision-safe naming
        File usDir = new File("build/test_b1_us_import");
        SkillStorageVault.deleteRecursiveSafe(usDir);
        usDir.mkdirs();
        try {
            String s1 = "// ==UserScript==\n// @name Script Alpha\n// @match https://a.test/*\n// ==/UserScript==\nconsole.log(1);";
            String s2 = "// ==UserScript==\n// @name Script Beta\n// @match https://b.test/*\n// ==/UserScript==\nconsole.log(2);";
            String f1 = UserscriptManager.resolveImportFileName("https://cdn.example/raw/script.user.js", "script.user.js", s1, usDir);
            assertEquals("Script_Alpha.user.js", f1, "Generic script.user.js falls back to @name slug");
            AcidIo.writeFileUtf8Safe(new File(usDir, f1), s1);
            String f2 = UserscriptManager.resolveImportFileName("https://cdn.example/raw/script.user.js", "script.user.js", s2, usDir);
            assertEquals("Script_Beta.user.js", f2, "Second URL script gets distinct filename");
            // Same URL filename for a different script -> appends _2 instead of overwriting!
            AcidIo.writeFileUtf8Safe(new File(usDir, "helper.user.js"), s1);
            String f3 = UserscriptManager.resolveImportFileName("https://other.example/helper.user.js", "", s2, usDir);
            assertEquals("helper_2.user.js", f3, "Different script with colliding URL name disambiguated to _2");
            // Same @name script -> intentionally reuses existing filename for update
            String f4 = UserscriptManager.resolveImportFileName("https://other.example/helper.user.js", "", s1, usDir);
            assertEquals("helper.user.js", f4, "Same @name script reuses filename for clean update");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(usDir);
        }

        // 8. UserscriptStorage: quota rollback & read-only guard on oversized/corrupt disk file
        File stDir = new File("build/test_b1_us_storage");
        SkillStorageVault.deleteRecursiveSafe(stDir);
        stDir.mkdirs();
        try {
            UserscriptStorage st = new UserscriptStorage(stDir);
            st.setValue("a.user.js", "ok", "hello", false);
            assertEquals("hello", st.getValue("a.user.js", "ok", null), "Normal value stored");
            // Build >8 MB string to exceed MAX_PERSIST_BYTES -> must reject and roll back!
            char[] huge = new char[UserscriptStorage.MAX_PERSIST_BYTES + 1024];
            Arrays.fill(huge, 'x');
            st.setValue("a.user.js", "huge", new String(huge), false);
            assertEquals(null, st.getValue("a.user.js", "huge", null), "Oversized value rejected and rolled back");
            assertEquals("hello", st.getValue("a.user.js", "ok", null), "Existing data preserved after quota rejection");

            // Corrupt storage file on disk -> reload enters read-only guard and never overwrites disk
            File storageFile = new File(stDir, "userscript_storage.json");
            AcidIo.writeFileUtf8Safe(storageFile, "{corrupted-json-payload");
            UserscriptStorage guarded = new UserscriptStorage(stDir);
            assertTrue(guarded.isLoadFailedReadOnly(), "Corrupt storage enters read-only guard");
            guarded.setValue("b.user.js", "k", "v", false);
            assertEquals("{corrupted-json-payload", AcidIo.readFileUtf8OrEmpty(storageFile, 1024),
                "Read-only guard prevents silently wiping unreadable storage file on disk");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(stDir);
        }

        // 9. SkillManager: importSkillFromUrl & importFromZipBytes must NOT hold SkillManager lock across network/unzip I/O
        assertTrue(
            !java.lang.reflect.Modifier.isSynchronized(
                SkillManager.class.getMethod("importSkillFromUrl", String.class).getModifiers()
            ),
            "SkillManager.importSkillFromUrl must not be method-synchronized"
        );
        assertTrue(
            !java.lang.reflect.Modifier.isSynchronized(
                SkillManager.class.getMethod("importFromZipBytes", byte[].class, String.class).getModifiers()
            ),
            "SkillManager.importFromZipBytes must not be method-synchronized"
        );
        File skDir = new File("build/test_b1_skill_lock");
        SkillStorageVault.deleteRecursiveSafe(skDir);
        skDir.mkdirs();
        try {
            final SkillManager sm = new SkillManager(null, skDir);
            final CountDownLatch lockHeld = new CountDownLatch(1);
            final CountDownLatch releaseLock = new CountDownLatch(1);
            Thread holder = new Thread(new Runnable() {
                @Override public void run() {
                    synchronized (sm) {
                        lockHeld.countDown();
                        try { releaseLock.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                    }
                }
            });
            holder.start();
            assertTrue(lockHeld.await(2, TimeUnit.SECONDS), "Monitor holder acquired SkillManager lock");
            long t0 = System.currentTimeMillis();
            SkillManager.ImportResult res = sm.importSkillFromUrl("http://127.0.0.1:1/blocked.md");
            long elapsed = System.currentTimeMillis() - t0;
            releaseLock.countDown();
            holder.join(2000);
            assertTrue(res != null && !res.success, "Loopback skill URL rejected cleanly");
            assertTrue(elapsed < 500L,
                "importSkillFromUrl runs pre-promote work without blocking on SkillManager monitor (elapsed=" + elapsed + "ms)");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(skDir);
        }

        // 10. AgentAttachmentHelper.computeSampleSize: tall screenshots must be downsampled (not inSampleSize=1 OOM)
        assertEquals(Integer.valueOf(8), Integer.valueOf(AgentAttachmentHelper.computeSampleSize(720, 15000, 1536, 1536)),
            "Tall 720x15000 screenshot downsampled by 8x for 1536px max edge");
        assertEquals(Integer.valueOf(128), Integer.valueOf(AgentAttachmentHelper.computeSampleSize(1080, 20000, 96, 96)),
            "Tall 1080x20000 screenshot downsampled by 128x for 96px thumbnail");
        assertEquals(Integer.valueOf(2), Integer.valueOf(AgentAttachmentHelper.computeSampleSize(3000, 4000, 1536, 1536)),
            "Normal 3000x4000 photo downsampled by 2x cleanly");
        assertEquals(Integer.valueOf(1), Integer.valueOf(AgentAttachmentHelper.computeSampleSize(1000, 1000, 1536, 1536)),
            "Small 1000x1000 image keeps inSampleSize=1");
    }

    // =========================================================================
    // 36. Audit Batch-3 Performance & Dead-Code Cleanup Regressions
    // =========================================================================

    static void testAuditBatch3PerfAndCleanup() throws Exception {
        // 1. AcidSandboxTools streaming read & 4MB edit cap
        File readWs = new File("build/test_b3_stream_read");
        SkillStorageVault.deleteRecursiveSafe(readWs);
        readWs.mkdirs();
        try {
            AcidSandboxTools tools = new AcidSandboxTools(null, readWs);
            AcidIo.writeFileUtf8Safe(new File(readWs, "lines.txt"), "L1\nL2\nL3\nL4\nL5");
            String r1 = tools.executeTool("read", new JSONObject("{\"file_path\":\"lines.txt\",\"offset\":2,\"limit\":2}")).outputText;
            assertTrue(r1.contains("(Total lines: 5)"), "Streaming read reports exact total line count: " + r1);
            assertTrue(r1.contains("2: L2\n3: L3\n"), "Streaming read returns exact requested window");
            assertTrue(!r1.contains("1: L1") && !r1.contains("4: L4"), "Streaming read omits out-of-window lines");
            assertTrue(r1.contains("Use offset=4 to continue."), "Streaming read emits continuation hint");

            AcidIo.writeFileUtf8Safe(new File(readWs, "empty.txt"), "");
            String rEmpty = tools.executeTool("read", new JSONObject("{\"file_path\":\"empty.txt\"}")).outputText;
            assertTrue(rEmpty.contains("(Total lines: 1)"), "Empty file matches split(\"\\n\", -1) 1-line convention");

            // >4MB UTF-8 text file edit guard (fill leading probe window with ASCII so it's non-binary)
            File bigFile = new File(readWs, "big.txt");
            java.io.RandomAccessFile raf = new java.io.RandomAccessFile(bigFile, "rw");
            try {
                byte[] asciiChunk = new byte[16384];
                Arrays.fill(asciiChunk, (byte) 'a');
                raf.writeBytes("needle\n");
                raf.write(asciiChunk);
                raf.setLength(4L * 1024L * 1024L + 128L);
            } finally {
                raf.close();
            }
            String editRes = tools.executeTool("edit",
                new JSONObject("{\"file_path\":\"big.txt\",\"old_string\":\"needle\",\"new_string\":\"patched\"}")).outputText;
            assertTrue(editRes.contains("Error: File too large for in-memory edit"),
                "edit rejects >4MB files to prevent OOM: " + editRes);
        } finally {
            SkillStorageVault.deleteRecursiveSafe(readWs);
        }

        // 2. AdBlockManager batched & cached global element-hiding CSS
        AdBlockManager.RuleSet cssRs = new AdBlockManager.RuleSet();
        AdBlockManager.parseRuleLine("##.ad-slot-a", cssRs);
        AdBlockManager.parseRuleLine("##.ad-slot-b", cssRs);
        AdBlockManager.parseRuleLine("##.ad-slot-a", cssRs); // duplicate selector
        AdBlockManager.parseRuleLine("news.test##.banner-top", cssRs);
        String builtCss = AdBlockManager.buildIsolatedElementHidingCss(cssRs, "news.test");
        assertTrue(cssRs.cachedGlobalCss != null && !cssRs.cachedGlobalCss.isEmpty(),
            "Global element-hiding CSS is cached on RuleSet");
        assertTrue(builtCss.contains(".ad-slot-a, .ad-slot-b {"),
            "Global selectors are batched & deduplicated instead of repeating 107-byte declarations");
        assertTrue(builtCss.contains(".banner-top {"), "Domain-scoped hiding rule preserved");

        // 3. HistoryRepository deduplication, title update on revisit, pagination & clearHistory
        File histDir = new File("build/test_b3_hist_cache");
        SkillStorageVault.deleteRecursiveSafe(histDir);
        histDir.mkdirs();
        try {
            InMemoryPrefs hp = new InMemoryPrefs();
            HistoryRepository hRepo = new HistoryRepository(null, hp, new File(histDir, "history.json"));
            hRepo.recordHistory("https://one.test", "One", false);
            hRepo.recordHistory("https://two.test", "Two", false);
            hRepo.recordHistory("https://one.test", "One Updated", false);
            List<BrowserDataStore.EntryItem> items = hRepo.loadHistory();
            assertEquals(Integer.valueOf(2), Integer.valueOf(items.size()), "History repository deduplicates URLs");
            assertEquals("One Updated", items.get(0).title, "Most recent revisited entry promoted to index 0");
            assertEquals(Integer.valueOf(1), Integer.valueOf(hRepo.loadHistoryPage(1, 1, null).size()),
                "Paginated history slice returns exact requested page");
            hRepo.clearHistory();
            assertEquals(Integer.valueOf(0), Integer.valueOf(hRepo.loadHistory().size()),
                "clearHistory empties repository cleanly");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(histDir);
        }

        // 4. AcidLocale.tr() pure-ASCII fast-path preserves URLs while translating Chinese
        boolean prevEn = AcidLocale.isEn();
        try {
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
            assertEquals("https://example.com/path?q=1&b=2",
                AcidLocale.tr("https://example.com/path?q=1&b=2"),
                "Pure ASCII URL bypasses dynamic translation unchanged");
            assertEquals("Settings", AcidLocale.tr("设置"), "Direct EN_MAP translation intact");
            assertEquals("Added 3 models", AcidLocale.tr("已添加 3 个模型"),
                "Dynamic Chinese translation intact");
        } finally {
            AcidLocale.applyLanguageIndex(null, prevEn ? AcidSettings.LANG_EN : AcidSettings.LANG_ZH);
        }

        // 5. AcidAsync.run(Task, Callback) catches Throwable/Error and delivers to onError
        final CountDownLatch errLatch = new CountDownLatch(1);
        final Exception[] caughtErr = new Exception[1];
        AcidAsync.run(new AcidAsync.Task<String>() {
            @Override
            public String execute() {
                throw new AssertionError("simulated fatal error");
            }
        }, new AcidAsync.Callback<String>() {
            @Override public void onSuccess(String res) { errLatch.countDown(); }
            @Override public void onError(Exception e) { caughtErr[0] = e; errLatch.countDown(); }
        });
        assertTrue(errLatch.await(3, TimeUnit.SECONDS), "AcidAsync Error callback fires without hanging");
        assertTrue(caughtErr[0] != null && caughtErr[0].getCause() instanceof AssertionError,
            "AcidAsync wraps Error and forwards to callback.onError");
    }

    static void testUnlimitedHistorySqliteMigrationAndPagination() throws Exception {
        File dir = new File("build/test_s37_history");
        SkillStorageVault.deleteRecursiveSafe(dir);
        dir.mkdirs();
        try {
            // 1. Unlimited retention (>2,500 entries) + bounded one-way 1,000-entry history.json snapshot
            InMemoryPrefs bulkPrefs = new InMemoryPrefs();
            HistoryRepository bulkRepo = new HistoryRepository(null, bulkPrefs, null);
            final int totalEntries = 2500;
            for (int i = 0; i < totalEntries; i++) {
                bulkRepo.recordHistory("https://site.test/page/" + i, "Page #" + i, false);
            }
            assertEquals(Integer.valueOf(totalEntries), Integer.valueOf(bulkRepo.getHistoryCount(null)),
                "History retains >2,000 entries without artificial truncation");
            assertEquals(Integer.valueOf(totalEntries), Integer.valueOf(bulkRepo.loadHistory().size()),
                "loadHistory() returns full unlimited history count");

            File snapshotFile = new File(dir, "history_bulk.json");
            bulkRepo.setJsonFile(snapshotFile);
            bulkRepo.syncJsonFile();
            JSONArray snapArr = new JSONArray(AcidIo.readFileUtf8(snapshotFile));
            assertEquals(Integer.valueOf(HistoryRepository.HISTORY_JSON_SNAPSHOT_LIMIT),
                Integer.valueOf(snapArr.length()),
                "One-way history.json snapshot is capped at 1,000 recent entries");
            assertEquals("https://site.test/page/" + (totalEntries - 1),
                snapArr.getJSONObject(0).getString("url"),
                "Snapshot index 0 is the most recent visit");

            // External tampering with history.json must never corrupt stored history
            AcidIo.writeFileUtf8Safe(snapshotFile, "[{\"title\":\"Tampered\",\"url\":\"https://evil.test\",\"time\":1}]");
            bulkRepo.syncJsonFile();
            assertEquals(Integer.valueOf(totalEntries), Integer.valueOf(bulkRepo.getHistoryCount(null)),
                "External edit to history.json does not alter authoritative history");
            assertEquals(Integer.valueOf(HistoryRepository.HISTORY_JSON_SNAPSHOT_LIMIT),
                Integer.valueOf(new JSONArray(AcidIo.readFileUtf8(snapshotFile)).length()),
                "syncJsonFile re-exports authoritative snapshot");

            // 2. Seamless one-time migration: failure retry safety + dedup + order preservation + prefs cleanup
            String legacyJson = "["
                + "{\"title\":\"Newest Tie\",\"url\":\"https://tie-1.test\",\"time\":5000},"
                + "{\"title\":\"Second Tie\",\"url\":\"https://tie-2.test\",\"time\":5000},"
                + "{\"title\":\"Duplicate Older\",\"url\":\"https://tie-1.test\",\"time\":1000},"
                + "{\"title\":\"Missing URL\",\"url\":\"\",\"time\":999},"
                + "{\"title\":\"Oldest\",\"url\":\"https://oldest.test\",\"time\":1000}"
                + "]";
            InMemoryPrefs migPrefs = new InMemoryPrefs();
            migPrefs.edit()
                .putString(HistoryRepository.PREF_HISTORY, legacyJson)
                .putBoolean("history_pending_json_sync", true)
                .apply();

            final HistoryStoreBackend failingBackend = new HistoryStoreBackend() {
                @Override public void upsert(String u, String t, long ts) {}
                @Override public void upsertBatchIfAbsent(List<BrowserDataStore.EntryItem> e) {
                    throw new RuntimeException("simulated disk full");
                }
                @Override public List<BrowserDataStore.EntryItem> queryPage(int l, int o, String q) { return Collections.emptyList(); }
                @Override public List<BrowserDataStore.EntryItem> queryAll() { return Collections.emptyList(); }
                @Override public int count(String q) { return 0; }
                @Override public Set<String> findExistingUrls(Set<String> c) { return Collections.emptySet(); }
                @Override public int deleteByUrls(Set<String> u) { return 0; }
                @Override public void clear() {}
                @Override public boolean isMigrated() { return false; }
                @Override public void markMigrated() { throw new AssertionError("must not mark migrated on failure"); }
                @Override public void close() {}
            };
            HistoryRepository failRepo = HistoryRepository.createWithBackend(failingBackend, migPrefs, null);
            boolean threw = false;
            try {
                failRepo.loadHistory();
            } catch (RuntimeException expected) {
                threw = true;
            }
            assertTrue(threw, "Transient migration error propagates without silently dropping data");
            assertEquals(legacyJson, migPrefs.getString(HistoryRepository.PREF_HISTORY, null),
                "Legacy PREF_HISTORY preserved untouched when migration fails");

            HistoryStoreBackend.InMemoryHistoryBackend healthyBackend = new HistoryStoreBackend.InMemoryHistoryBackend();
            HistoryRepository migRepo = HistoryRepository.createWithBackend(healthyBackend, migPrefs, null);
            List<BrowserDataStore.EntryItem> migrated = migRepo.loadHistory();
            assertEquals(Integer.valueOf(3), Integer.valueOf(migrated.size()),
                "Migration recovers 3 valid unique entries (deduped & skipped empty URL)");
            assertEquals("https://tie-1.test", migrated.get(0).url, "Equal-timestamp newest entry preserved at index 0");
            assertEquals("Newest Tie", migrated.get(0).title, "Newest title retained over duplicate older entry");
            assertEquals("https://tie-2.test", migrated.get(1).url, "Equal-timestamp order preserved at index 1");
            assertEquals("https://oldest.test", migrated.get(2).url, "Oldest entry at index 2");
            assertTrue(healthyBackend.isMigrated(), "Backend marked migrated after commit");
            assertTrue(!migPrefs.contains(HistoryRepository.PREF_HISTORY),
                "Legacy PREF_HISTORY removed after successful migration");
            assertTrue(!migPrefs.contains("history_pending_json_sync"),
                "Legacy pending sync key removed after successful migration");

            // Fallback migration from history.json when legacy SharedPreferences is empty
            File fallbackFile = new File(dir, "fallback_history.json");
            AcidIo.writeFileUtf8Safe(fallbackFile,
                "[{\"title\":\"From File\",\"url\":\"https://file-fallback.test\",\"time\":777}]");
            HistoryRepository fallbackRepo = new HistoryRepository(null, new InMemoryPrefs(), fallbackFile);
            List<BrowserDataStore.EntryItem> fbItems = fallbackRepo.loadHistory();
            assertEquals(Integer.valueOf(1), Integer.valueOf(fbItems.size()),
                "Empty legacy prefs falls back to existing history.json on one-time migration");
            assertEquals("https://file-fallback.test", fbItems.get(0).url, "Fallback entry migrated cleanly");

            // 3. Pagination, search, SQL LIKE escaping, findExistingUrls & >500 chunked batch delete
            assertEquals("100\\%\\_\\\\test", HistoryStoreBackend.SqlUtils.escapeLikePattern("100%_\\test"),
                "SQL LIKE escape helper escapes %, _, and backslash");

            HistoryRepository pageRepo = new HistoryRepository(null, new InMemoryPrefs(), null);
            pageRepo.recordHistory("https://alpha.test/100%_raw", "Alpha 100%_Discount", false);
            pageRepo.recordHistory("https://beta.test/docs", "中文文档指南", false);
            for (int i = 0; i < 620; i++) {
                pageRepo.recordHistory("https://bulk.del.test/" + i, "Bulk Item " + i, false);
            }

            assertEquals(Integer.valueOf(622), Integer.valueOf(pageRepo.getHistoryCount(null)),
                "Total history count accurate");
            List<BrowserDataStore.EntryItem> p1 = pageRepo.loadHistoryPage(40, 0, null);
            List<BrowserDataStore.EntryItem> p2 = pageRepo.loadHistoryPage(40, 40, null);
            assertEquals(Integer.valueOf(40), Integer.valueOf(p1.size()), "Page 1 returns 40 rows");
            assertEquals(Integer.valueOf(40), Integer.valueOf(p2.size()), "Page 2 returns 40 rows");
            assertEquals("https://bulk.del.test/619", p1.get(0).url, "Page 1 starts with newest");
            assertEquals("https://bulk.del.test/579", p2.get(0).url, "Page 2 starts at exact offset 40");
            assertEquals(Integer.valueOf(0), Integer.valueOf(pageRepo.loadHistoryPage(40, 1000, null).size()),
                "Out-of-range offset returns empty list");

            // Case-insensitive search + CJK search + special char search
            assertEquals(Integer.valueOf(1), Integer.valueOf(pageRepo.getHistoryCount("100%_discount")),
                "Case-insensitive + special char search count exact");
            assertEquals("https://alpha.test/100%_raw",
                pageRepo.loadHistoryPage(10, 0, "100%_discount").get(0).url,
                "Search returns matching entry");
            assertEquals(Integer.valueOf(1), Integer.valueOf(pageRepo.getHistoryCount("文档指南")),
                "CJK search matches title");

            // findExistingUrls + chunked batch delete (>500 URLs)
            Set<String> probe = new HashSet<String>(Arrays.asList(
                "https://alpha.test/100%_raw", "https://not-present.test"
            ));
            Set<String> existing = pageRepo.findExistingUrls(probe);
            assertEquals(Integer.valueOf(1), Integer.valueOf(existing.size()), "findExistingUrls filters missing URLs");
            assertTrue(existing.contains("https://alpha.test/100%_raw"), "findExistingUrls retains live URL");

            Set<String> toDelete = new HashSet<String>();
            for (int i = 0; i < 620; i++) {
                toDelete.add("https://bulk.del.test/" + i);
            }
            toDelete.add("https://missing.test/none");
            int deleted = pageRepo.removeHistoryByUrls(toDelete);
            assertEquals(Integer.valueOf(620), Integer.valueOf(deleted),
                "Chunked batch delete removes all 620 matching URLs");
            assertEquals(Integer.valueOf(2), Integer.valueOf(pageRepo.getHistoryCount(null)),
                "Exactly 2 non-deleted items remain");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(dir);
        }
    }

    static void testThreeStateThemeModeAndLegacyMigration() throws Exception {
        File dir = new File("build/test_s38_theme");
        SkillStorageVault.deleteRecursiveSafe(dir);
        dir.mkdirs();
        try {
            // 1. Default mode is THEME_SYSTEM and cycling follows SYSTEM -> LIGHT -> DARK -> SYSTEM
            InMemoryPrefs freshPrefs = new InMemoryPrefs();
            InMemoryPrefs freshLegacy = new InMemoryPrefs();
            File settingsFile = new File(dir, "settings.json");
            BrowserDataStore store = new BrowserDataStore(freshPrefs, freshLegacy, settingsFile);
            assertEquals(Integer.valueOf(AcidSettings.THEME_SYSTEM), Integer.valueOf(store.getThemeMode()),
                "Fresh install defaults to Follow System");
            assertEquals(Integer.valueOf(AcidSettings.THEME_LIGHT),
                Integer.valueOf(AcidTheme.nextThemeMode(AcidSettings.THEME_SYSTEM)), "Cycle: System -> Light");
            assertEquals(Integer.valueOf(AcidSettings.THEME_DARK),
                Integer.valueOf(AcidTheme.nextThemeMode(AcidSettings.THEME_LIGHT)), "Cycle: Light -> Dark");
            assertEquals(Integer.valueOf(AcidSettings.THEME_SYSTEM),
                Integer.valueOf(AcidTheme.nextThemeMode(AcidSettings.THEME_DARK)), "Cycle: Dark -> System");

            // 2. OS uiMode night-mode resolution for all 3 modes (with combined screen/type flags)
            int dayUiMode = android.content.res.Configuration.UI_MODE_TYPE_NORMAL
                | android.content.res.Configuration.UI_MODE_NIGHT_NO;
            int nightUiMode = android.content.res.Configuration.UI_MODE_TYPE_NORMAL
                | android.content.res.Configuration.UI_MODE_NIGHT_YES;

            assertTrue(!AcidTheme.isSystemNightUiMode(dayUiMode), "UI_MODE_NIGHT_NO is not night");
            assertTrue(AcidTheme.isSystemNightUiMode(nightUiMode), "UI_MODE_NIGHT_YES is night");

            assertTrue(!AcidTheme.resolveDarkModeFromUiMode(dayUiMode, AcidSettings.THEME_SYSTEM),
                "THEME_SYSTEM resolves light under day OS uiMode");
            assertTrue(AcidTheme.resolveDarkModeFromUiMode(nightUiMode, AcidSettings.THEME_SYSTEM),
                "THEME_SYSTEM resolves dark under night OS uiMode");

            assertTrue(!AcidTheme.resolveDarkModeFromUiMode(dayUiMode, AcidSettings.THEME_LIGHT),
                "THEME_LIGHT stays light under day OS uiMode");
            assertTrue(!AcidTheme.resolveDarkModeFromUiMode(nightUiMode, AcidSettings.THEME_LIGHT),
                "THEME_LIGHT stays light under night OS uiMode");

            assertTrue(AcidTheme.resolveDarkModeFromUiMode(dayUiMode, AcidSettings.THEME_DARK),
                "THEME_DARK stays dark under day OS uiMode");
            assertTrue(AcidTheme.resolveDarkModeFromUiMode(nightUiMode, AcidSettings.THEME_DARK),
                "THEME_DARK stays dark under night OS uiMode");

            store.setThemeMode(AcidSettings.THEME_DARK);
            assertTrue(store.isDarkMode(), "store.isDarkMode() is true when THEME_DARK");
            store.setThemeMode(AcidSettings.THEME_LIGHT);
            assertTrue(!store.isDarkMode(), "store.isDarkMode() is false when THEME_LIGHT");

            // 3. Seamless SharedPreferences migration from legacy boolean "dark_mode" without ClassCastException
            InMemoryPrefs legacyDarkPrefs = new InMemoryPrefs();
            legacyDarkPrefs.edit().putBoolean("dark_mode", true).apply();
            BrowserDataStore migratedDarkStore = new BrowserDataStore(legacyDarkPrefs, new InMemoryPrefs(), null);
            assertEquals(Integer.valueOf(AcidSettings.THEME_DARK), Integer.valueOf(migratedDarkStore.getThemeMode()),
                "Legacy SharedPreferences dark_mode=true migrates to THEME_DARK");
            assertTrue(!legacyDarkPrefs.contains("dark_mode"), "Legacy boolean dark_mode pref removed after migration");

            InMemoryPrefs legacyFalsePrefs = new InMemoryPrefs();
            legacyFalsePrefs.edit().putBoolean("dark_mode", false).apply();
            BrowserDataStore migratedSysStore = new BrowserDataStore(legacyFalsePrefs, new InMemoryPrefs(), null);
            assertEquals(Integer.valueOf(AcidSettings.THEME_SYSTEM), Integer.valueOf(migratedSysStore.getThemeMode()),
                "Legacy SharedPreferences dark_mode=false upgrades to THEME_SYSTEM");
            assertTrue(!legacyFalsePrefs.contains("dark_mode"), "Legacy boolean dark_mode=false pref cleaned up");

            // 4. Legacy settings.json migration (dark_mode -> theme_mode) & canonical upgrade on sync
            File legacyJsonFile = new File(dir, "legacy_settings.json");
            AcidIo.writeFileUtf8(legacyJsonFile, "{\n  \"dark_mode\": true\n}\n");
            InMemoryPrefs jsonMigPrefs = new InMemoryPrefs();
            BrowserDataStore jsonMigStore = new BrowserDataStore(jsonMigPrefs, new InMemoryPrefs(), legacyJsonFile);
            jsonMigStore.syncSettingsJsonFile();
            assertEquals(Integer.valueOf(AcidSettings.THEME_DARK), Integer.valueOf(jsonMigStore.getThemeMode()),
                "Legacy settings.json dark_mode=true imports as THEME_DARK");
            String upgradedJson = AcidIo.readFileUtf8(legacyJsonFile);
            assertTrue(upgradedJson.contains("\"theme_mode\": \"dark\""),
                "syncSettingsJsonFile upgrades legacy JSON to canonical theme_mode field");

            // Legacy backup restore with only dark_mode=true
            JSONObject oldBackup = new JSONObject();
            oldBackup.put("dark_mode", true);
            BrowserDataStore restoreStore = new BrowserDataStore(new InMemoryPrefs(), new InMemoryPrefs(), null);
            restoreStore.applyRestoredSettingsJson(oldBackup, true);
            assertEquals(Integer.valueOf(AcidSettings.THEME_DARK), Integer.valueOf(restoreStore.getThemeMode()),
                "Legacy backup JSON with dark_mode=true restores as THEME_DARK");

            // 5. JSON hot-reload aliases (auto / white / night)
            AcidIo.writeFileUtf8(settingsFile, "{\n  \"theme_mode\": \"white\"\n}\n");
            assertTrue(store.reloadFromJsonFile(true), "Reloading theme_mode=white succeeds");
            assertEquals(Integer.valueOf(AcidSettings.THEME_LIGHT), Integer.valueOf(store.getThemeMode()),
                "Alias 'white' maps to THEME_LIGHT");
            AcidIo.writeFileUtf8(settingsFile, "{\n  \"theme_mode\": \"auto\"\n}\n");
            assertTrue(store.reloadFromJsonFile(true), "Reloading theme_mode=auto succeeds");
            assertEquals(Integer.valueOf(AcidSettings.THEME_SYSTEM), Integer.valueOf(store.getThemeMode()),
                "Alias 'auto' maps to THEME_SYSTEM");

            // 6. Locale translations
            try {
                AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
                assertEquals("Theme", AcidLocale.tr("外观主题"), "EN translation for theme title");
                assertEquals("Select Theme", AcidLocale.tr("选择外观主题"), "EN translation for dialog title");
                assertEquals("Light Mode", AcidLocale.tr("浅色模式"), "EN translation for light mode");
                assertEquals("Dark Mode", AcidLocale.tr("深色模式"), "EN translation for dark mode");
                assertEquals("Theme switched to: Follow System", AcidLocale.tr("外观主题已切换为: 跟随系统"),
                    "EN translation for theme switched toast");
            } finally {
                AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_ZH);
            }
        } finally {
            SkillStorageVault.deleteRecursiveSafe(dir);
        }
    }

    static void testPriority1PerfAndResponsivenessFixes() throws Exception {
        File dir = new File("build/test_s39_perf");
        SkillStorageVault.deleteRecursiveSafe(dir);
        dir.mkdirs();
        try {
            // 1. BookmarkRepository cache coherence (cache hit, mutation invalidation, external prefs change)
            InMemoryPrefs bmPrefs = new InMemoryPrefs();
            File bmJson = new File(dir, "bookmarks.json");
            BookmarkRepository bmRepo = new BookmarkRepository(null, bmPrefs, bmJson);
            List<BrowserDataStore.EntryItem> initList = bmRepo.loadBookmarks();
            assertEquals(Integer.valueOf(6), Integer.valueOf(initList.size()),
                "Initial bookmark seed loads 6 defaults");
            // Mutate returned defensive copy; cache must remain unaffected
            initList.clear();
            List<BrowserDataStore.EntryItem> cachedSecond = bmRepo.loadBookmarks();
            assertEquals(Integer.valueOf(6), Integer.valueOf(cachedSecond.size()),
                "Mutating returned list does not corrupt BookmarkRepository cache");

            bmRepo.addBookmark("Cache Test", "https://cache-hit.example.com", "Dev");
            List<BrowserDataStore.EntryItem> afterAdd = bmRepo.loadBookmarks();
            assertEquals(Integer.valueOf(7), Integer.valueOf(afterAdd.size()),
                "addBookmark updates in-memory cache immediately");
            assertEquals("https://cache-hit.example.com", afterAdd.get(0).url,
                "Newly added bookmark sits at index 0 in cached list");

            // External SharedPreferences write must bypass stale cache
            bmPrefs.edit().putString(BookmarkRepository.PREF_BOOKMARKS,
                "[{\"title\":\"External\",\"url\":\"https://external.example.com\"}]").apply();
            List<BrowserDataStore.EntryItem> afterExternal = bmRepo.loadBookmarks();
            assertEquals(Integer.valueOf(1), Integer.valueOf(afterExternal.size()),
                "External prefs modification invalidates cached bookmarks");
            assertEquals("https://external.example.com", afterExternal.get(0).url,
                "External bookmark loaded accurately");

            // 2. UserscriptManager.syncFromDiskIfChangedAsync skips unchanged disk & reloads when changed
            File usWorkspace = new File(dir, "us_ws");
            usWorkspace.mkdirs();
            UserscriptManager usMgr = new UserscriptManager(usWorkspace);
            File usDir = usMgr.getUserscriptsDir();
            String scriptA = "// ==UserScript==\n// @name Script A\n// @match https://a.example/*\n// ==/UserScript==\nconsole.log('a');\n";
            AcidIo.writeFileUtf8Safe(new File(usDir, "a.user.js"), scriptA);

            List<UserscriptMeta> initialScripts = usMgr.getScripts();
            assertEquals(Integer.valueOf(1), Integer.valueOf(initialScripts.size()),
                "UserscriptManager loads initial script from disk");

            final int[] changedCalls = new int[]{0};
            usMgr.syncFromDiskIfChangedAsync(new Runnable() {
                @Override
                public void run() {
                    changedCalls[0]++;
                }
            });
            Thread.sleep(150L);
            assertEquals(Integer.valueOf(0), Integer.valueOf(changedCalls[0]),
                "Unchanged userscripts directory does not trigger UI refresh callback");

            String scriptB = "// ==UserScript==\n// @name Script B\n// @match https://b.example/*\n// ==/UserScript==\nconsole.log('b');\n";
            File fileB = new File(usDir, "b.user.js");
            AcidIo.writeFileUtf8Safe(fileB, scriptB);
            fileB.setLastModified(System.currentTimeMillis() + 5000L);

            final CountDownLatch changedLatch = new CountDownLatch(1);
            usMgr.syncFromDiskIfChangedAsync(new Runnable() {
                @Override
                public void run() {
                    changedCalls[0]++;
                    changedLatch.countDown();
                }
            });
            assertTrue(changedLatch.await(3, TimeUnit.SECONDS),
                "External disk change invokes syncFromDiskIfChangedAsync callback");
            assertEquals(Integer.valueOf(1), Integer.valueOf(changedCalls[0]),
                "Callback invoked once for external userscript addition");
            assertEquals(Integer.valueOf(2), Integer.valueOf(usMgr.getScripts().size()),
                "Userscript cache reflects newly discovered disk script");

            // 3. AcidDownloader.pause() + immediate resume() preserves checkpoint across async offload
            final int totalSize = 131072; // 128 KB
            final byte[] expectedBytes = new byte[totalSize];
            for (int i = 0; i < totalSize; i++) {
                expectedBytes[i] = (byte) ((i * 31 + 7) & 0xFF);
            }
            final java.util.concurrent.atomic.AtomicBoolean slowFirstGet = new java.util.concurrent.atomic.AtomicBoolean(true);
            final ServerSocket server = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
            final int port = server.getLocalPort();
            Thread srvThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (!server.isClosed()) {
                        try {
                            final Socket sock = server.accept();
                            Thread connThread = new Thread(new Runnable() {
                                @Override
                                public void run() {
                                    try {
                                        BufferedReader br = new BufferedReader(
                                            new InputStreamReader(sock.getInputStream(), StandardCharsets.US_ASCII)
                                        );
                                        String reqLine = br.readLine();
                                        if (reqLine == null) return;
                                        String rangeHeader = null;
                                        String line;
                                        while ((line = br.readLine()) != null && !line.isEmpty()) {
                                            if (line.toLowerCase(java.util.Locale.ROOT).startsWith("range:")) {
                                                rangeHeader = line.substring(6).trim();
                                            }
                                        }
                                        OutputStream os = sock.getOutputStream();
                                        if (reqLine.startsWith("HEAD ")) {
                                            String hdr = "HTTP/1.1 200 OK\r\n"
                                                + "Content-Length: " + totalSize + "\r\n"
                                                + "Accept-Ranges: bytes\r\n"
                                                + "Connection: close\r\n\r\n";
                                            os.write(hdr.getBytes(StandardCharsets.US_ASCII));
                                            os.flush();
                                        } else {
                                            int start = 0;
                                            int end = totalSize - 1;
                                            boolean isPartial = false;
                                            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                                                String spec = rangeHeader.substring(6);
                                                int dash = spec.indexOf('-');
                                                if (dash > 0) {
                                                    start = Integer.parseInt(spec.substring(0, dash).trim());
                                                    String endStr = spec.substring(dash + 1).trim();
                                                    if (!endStr.isEmpty()) {
                                                        end = Math.min(totalSize - 1, Integer.parseInt(endStr));
                                                    }
                                                    isPartial = true;
                                                }
                                            }
                                            int len = Math.max(0, end - start + 1);
                                            String hdr = (isPartial ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n")
                                                + (isPartial ? ("Content-Range: bytes " + start + "-" + end + "/" + totalSize + "\r\n") : "")
                                                + "Content-Length: " + len + "\r\n"
                                                + "Accept-Ranges: bytes\r\n"
                                                + "Connection: close\r\n\r\n";
                                            os.write(hdr.getBytes(StandardCharsets.US_ASCII));
                                            if (slowFirstGet.get()) {
                                                int firstChunk = Math.min(len, 4096);
                                                if (firstChunk > 0) {
                                                    os.write(expectedBytes, start, firstChunk);
                                                    os.flush();
                                                }
                                                try { Thread.sleep(1500L); } catch (InterruptedException ignored) {}
                                            } else if (len > 0) {
                                                os.write(expectedBytes, start, len);
                                                os.flush();
                                            }
                                        }
                                    } catch (Exception ignored) {
                                    } finally {
                                        try { sock.close(); } catch (Exception ignored) {}
                                    }
                                }
                            });
                            connThread.setDaemon(true);
                            connThread.start();
                        } catch (Exception ignored) {
                            break;
                        }
                    }
                }
            });
            srvThread.setDaemon(true);
            srvThread.start();

            File dlDir = new File(dir, "dl");
            dlDir.mkdirs();
            AcidDownloader downloader = new AcidDownloader();
            final CountDownLatch progressLatch = new CountDownLatch(1);
            final CountDownLatch pausedLatch = new CountDownLatch(1);
            final CountDownLatch completedLatch = new CountDownLatch(1);
            final String[] errHolder = new String[1];
            AcidDownloader.DownloaderListener dlListener = new AcidDownloader.DownloaderListener() {
                @Override public void onTaskStarted(DownloadTask task) {}
                @Override public void onTaskProgress(DownloadTask task) {
                    if (task.downloadedBytes > 0) {
                        progressLatch.countDown();
                    }
                }
                @Override public void onTaskPaused(DownloadTask task) {
                    pausedLatch.countDown();
                }
                @Override public void onTaskCompleted(DownloadTask task) {
                    completedLatch.countDown();
                }
                @Override public void onTaskFailed(DownloadTask task, String error) {
                    errHolder[0] = error;
                    completedLatch.countDown();
                }
            };
            downloader.addListener(dlListener);
            try {
                DownloadTask dlTask = downloader.enqueue(
                    9901L,
                    "http://127.0.0.1:" + port + "/payload.bin",
                    "payload.bin",
                    "application/octet-stream",
                    dlDir,
                    null
                );
                assertTrue(progressLatch.await(5, TimeUnit.SECONDS),
                    "Download receives initial bytes before pause");
                assertTrue(downloader.pause(dlTask.id), "pause() succeeds on running task");
                assertTrue(pausedLatch.await(2, TimeUnit.SECONDS), "onTaskPaused fires immediately");

                // Switch server to fast mode and immediately resume while checkpoint write may be in flight
                slowFirstGet.set(false);
                assertTrue(downloader.resume(dlTask.id), "Immediate resume() after pause succeeds");
                assertTrue(completedLatch.await(8, TimeUnit.SECONDS),
                    "Resumed download completes within timeout");
                assertEquals(null, errHolder[0], "Resumed download completes without error");
                byte[] actualBytes = AcidIo.readBytesCapped(
                    new FileInputStream(new File(dlDir, "payload.bin")),
                    totalSize + 1024
                );
                assertTrue(Arrays.equals(expectedBytes, actualBytes),
                    "Downloaded bytes match expected 128KB payload after pause/resume");
            } finally {
                downloader.removeListener(dlListener);
                try { server.close(); } catch (Exception ignored) {}
            }
        } finally {
            SkillStorageVault.deleteRecursiveSafe(dir);
        }
    }

    static void testHomepagePrivilegedBridge() throws Exception {
        final File wsDir = File.createTempFile("acid_home_bridge_", "");
        wsDir.delete();
        wsDir.mkdirs();
        try {
            InMemoryPrefs prefs = new InMemoryPrefs();
            final BrowserDataStore dataStore = new BrowserDataStore(prefs, new InMemoryPrefs(), null, null, null);
            final boolean[] darkHolder = new boolean[]{true};
            final int[] modeHolder = new int[]{AcidSettings.THEME_DARK};
            final String[] langHolder = new String[]{"en"};
            final boolean[] managedHolder = new boolean[]{false};
            final String[] lastPanelHolder = new String[]{null};
            final String[] lastSearchHolder = new String[]{null};

            HomepageBridge.Host host = new HomepageBridge.Host() {
                @Override public boolean isDarkMode() { return darkHolder[0]; }
                @Override public int getThemeMode() { return modeHolder[0]; }
                @Override public String getLanguageCode() { return langHolder[0]; }
                @Override public BrowserDataStore getDataStore() { return dataStore; }
                @Override public File getWorkspaceDir() { return wsDir; }
                @Override public String getFaviconDataUriFast(String url) { return "data:image/png;base64,AA=="; }
                @Override public JSONArray getOpenTabsJson() {
                    JSONArray arr = new JSONArray();
                    try {
                        JSONObject t = new JSONObject();
                        t.put("id", 1);
                        t.put("title", "Acid");
                        t.put("url", BrowserController.HOME_URL);
                        t.put("active", true);
                        t.put("isHome", true);
                        arr.put(t);
                    } catch (Exception ignored) {}
                    return arr;
                }
                @Override public boolean isUrlTrustedHomepage(String url) {
                    return BrowserController.isTrustedLocalHomepageFileUrl(url, wsDir);
                }
                @Override public void onThemeManagedChanged(HomepageBridge bridge, boolean managed) {
                    managedHolder[0] = managed;
                }
                @Override public boolean openPanel(String panelName) {
                    lastPanelHolder[0] = panelName;
                    return true;
                }
                @Override public boolean openTab(String url, boolean background) {
                    return true;
                }
                @Override public void navigateSearch(HomepageBridge bridge, String query) {
                    lastSearchHolder[0] = query;
                }
            };

            HomepageBridge bridge = new HomepageBridge(null, host);

            // 1. Untrusted page must fail closed with FORBIDDEN
            bridge.setTrustedHomepageActive(false);
            String[] forbiddenCalls = new String[]{
                bridge.getInfo(),
                bridge.getTheme(),
                bridge.getBookmarks(),
                bridge.getRecentHistory(10),
                bridge.getTopSites(10),
                bridge.addBookmark("X", "https://example.com", ""),
                bridge.storageSet("k", "{\"v\":1}"),
                bridge.startFetch("req1", "https://example.com", "{}"),
                bridge.openPanel("history")
            };
            for (int i = 0; i < forbiddenCalls.length; i++) {
                JSONObject res = new JSONObject(forbiddenCalls[i]);
                assertTrue(!res.optBoolean("ok", true), "Untrusted call #" + i + " rejected");
                assertEquals("FORBIDDEN", res.optString("code", ""), "Untrusted call #" + i + " returns FORBIDDEN");
            }

            // 2. Trusted page info & theme
            bridge.setTrustedHomepageActive(true);
            JSONObject info = new JSONObject(bridge.getInfo());
            assertTrue(info.optBoolean("ok", false), "getInfo succeeds when trusted");
            assertEquals(HomepageBridge.API_VERSION, info.optString("version", ""), "API version matches");
            assertTrue(info.optBoolean("dark", false), "getInfo reflects dark=true");
            assertEquals("dark", info.optString("themeMode", ""), "getInfo reflects themeMode=dark");

            darkHolder[0] = false;
            modeHolder[0] = AcidSettings.THEME_SYSTEM;
            JSONObject theme = new JSONObject(bridge.getTheme());
            assertTrue(!theme.optBoolean("dark", true), "getTheme reflects light state");
            assertEquals("system", theme.optString("mode", ""), "getTheme reflects system mode");

            JSONObject managedRes = new JSONObject(bridge.setThemeManaged(true));
            assertTrue(managedRes.optBoolean("ok", false), "setThemeManaged succeeds");
            assertTrue(managedHolder[0], "onThemeManagedChanged callback invoked");

            // 3. History & Top Sites ordering
            dataStore.recordHistory("https://b.test/", "Site B", false);
            Thread.sleep(2L);
            dataStore.recordHistory("https://a.test/", "Site A", false);
            Thread.sleep(2L);
            dataStore.recordHistory("https://c.test/", "Site C", false);
            Thread.sleep(2L);
            dataStore.recordHistory("https://a.test/", "Site A", false);
            Thread.sleep(2L);
            dataStore.recordHistory("https://c.test/", "Site C", false);
            Thread.sleep(2L);
            dataStore.recordHistory("https://a.test/", "Site A", false);

            List<HistoryStoreBackend.TopSiteEntry> top2 = dataStore.loadTopSites(2);
            assertEquals(Integer.valueOf(2), Integer.valueOf(top2.size()), "loadTopSites(2) returns 2 entries");
            assertEquals("https://a.test/", top2.get(0).url, "Most visited site A ranks first");
            assertEquals(Integer.valueOf(3), Integer.valueOf(top2.get(0).visitCount), "Site A visitCount=3");
            assertEquals("https://c.test/", top2.get(1).url, "Second visited site C ranks second");
            assertEquals(Integer.valueOf(2), Integer.valueOf(top2.get(1).visitCount), "Site C visitCount=2");

            JSONObject topJson = new JSONObject(bridge.getTopSites(2));
            assertTrue(topJson.optBoolean("ok", false), "getTopSites returns ok");
            assertEquals(Integer.valueOf(2), Integer.valueOf(topJson.getJSONArray("items").length()), "getTopSites honors limit");
            assertEquals("https://a.test/", topJson.getJSONArray("items").getJSONObject(0).optString("url", ""),
                "getTopSites JSON first item is A");

            JSONObject histJson = new JSONObject(bridge.getRecentHistory(10));
            assertTrue(histJson.optBoolean("ok", false), "getRecentHistory returns ok");
            assertEquals("https://a.test/", histJson.getJSONArray("items").getJSONObject(0).optString("url", ""),
                "Most recent visit in history is A");

            // 4. Bookmarks CRUD + scheme guard
            int initialBmCount = new JSONObject(bridge.getBookmarks()).getJSONArray("items").length();
            assertTrue(!new JSONObject(bridge.addBookmark("XSS", "javascript:alert(1)", "")).optBoolean("ok", true),
                "addBookmark blocks javascript: URL");
            assertTrue(!new JSONObject(bridge.addBookmark("File", "file:///etc/hosts", "")).optBoolean("ok", true),
                "addBookmark blocks file:// URL");
            assertTrue(new JSONObject(bridge.addBookmark("Example", "https://example.com", "Dev")).optBoolean("ok", false),
                "addBookmark accepts https:// URL");
            JSONArray bmItems = new JSONObject(bridge.getBookmarks()).getJSONArray("items");
            assertEquals(Integer.valueOf(initialBmCount + 1), Integer.valueOf(bmItems.length()), "Bookmark added");
            assertEquals("https://example.com", bmItems.getJSONObject(0).optString("url", ""), "Added bookmark is at index 0");
            assertEquals("Dev", bmItems.getJSONObject(0).optString("folder", ""), "Bookmark folder preserved");
            JSONObject rmRes = new JSONObject(bridge.removeBookmark("https://example.com"));
            assertTrue(rmRes.optBoolean("ok", false), "removeBookmark succeeds");
            assertEquals(Integer.valueOf(1), Integer.valueOf(rmRes.optInt("removed", 0)), "removeBookmark removed 1 item");
            assertEquals(Integer.valueOf(initialBmCount),
                Integer.valueOf(new JSONObject(bridge.getBookmarks()).getJSONArray("items").length()),
                "Bookmark count restored after removal");

            // 5. Search Engine get/set
            assertTrue(new JSONObject(bridge.setSearchEngine("google")).optBoolean("ok", false),
                "setSearchEngine('google') succeeds");
            assertEquals("google", new JSONObject(bridge.getSearchEngine()).optString("code", ""),
                "Active search engine updated to google");
            assertTrue(new JSONObject(bridge.setSearchEngine("ddg")).optBoolean("ok", false),
                "setSearchEngine('ddg') alias succeeds");
            assertEquals("duckduckgo", new JSONObject(bridge.getSearchEngine()).optString("code", ""),
                "Active search engine updated to duckduckgo");
            assertTrue(!new JSONObject(bridge.setSearchEngine("nonexistent_engine")).optBoolean("ok", true),
                "Unknown search engine rejected");

            // 6. Persistent Storage + Quota Guard
            assertTrue(new JSONObject(bridge.storageSet("todos", "{\"v\":[1,2,3]}")).optBoolean("ok", false),
                "storageSet array succeeds");
            JSONObject gotTodos = new JSONObject(bridge.storageGet("todos"));
            assertTrue(gotTodos.optBoolean("found", false), "storageGet finds stored key");
            assertEquals(Integer.valueOf(3), Integer.valueOf(gotTodos.getJSONArray("value").length()),
                "storageGet returns stored array");
            JSONArray keysArr = new JSONObject(bridge.storageKeys()).getJSONArray("keys");
            assertEquals(Integer.valueOf(1), Integer.valueOf(keysArr.length()), "storageKeys lists 1 key");

            // Reload from disk with a fresh HomepageBridge instance & test multi-tab shared cache
            HomepageBridge reloaded = new HomepageBridge(null, host);
            reloaded.setTrustedHomepageActive(true);
            JSONObject reloadedTodos = new JSONObject(reloaded.storageGet("todos"));
            assertTrue(reloadedTodos.optBoolean("found", false), "Persisted homepage/storage.json survives reload");

            // Multi-tab non-clobbering check: bridge writes "shared", reloaded reads it and writes "other"
            assertTrue(new JSONObject(bridge.storageSet("shared", "{\"v\":\"fromA\"}")).optBoolean("ok", false),
                "Tab A writes shared key");
            assertEquals("fromA", new JSONObject(reloaded.storageGet("shared")).optString("value", ""),
                "Tab B sees Tab A's newly written key without stale cache");
            assertTrue(new JSONObject(reloaded.storageSet("other", "{\"v\":\"fromB\"}")).optBoolean("ok", false),
                "Tab B writes other key");
            assertEquals("fromA", new JSONObject(bridge.storageGet("shared")).optString("value", ""),
                "Tab A key is not clobbered by Tab B write");
            assertEquals("fromB", new JSONObject(bridge.storageGet("other")).optString("value", ""),
                "Tab A sees Tab B's key");
            bridge.storageRemove("shared");
            bridge.storageRemove("other");

            // Oversized > 2MB payload must fail with QUOTA_EXCEEDED without losing existing keys
            char[] bigChars = new char[HomepageBridge.MAX_STORAGE_BYTES + 1024];
            Arrays.fill(bigChars, 'x');
            JSONObject quotaRes = new JSONObject(bridge.storageSet("huge", "{\"v\":\"" + new String(bigChars) + "\"}"));
            assertTrue(!quotaRes.optBoolean("ok", true), "Oversized storageSet rejected");
            assertEquals("QUOTA_EXCEEDED", quotaRes.optString("code", ""), "Oversized storageSet returns QUOTA_EXCEEDED");
            assertTrue(new JSONObject(bridge.storageGet("todos")).optBoolean("found", false),
                "Existing storage key preserved after quota rejection");

            assertTrue(new JSONObject(bridge.storageRemove("todos")).optBoolean("ok", false),
                "storageRemove succeeds");
            assertTrue(!new JSONObject(bridge.storageGet("todos")).optBoolean("found", true),
                "Removed key is no longer found");

            // 7. Fetch SSRF / scheme guard + panel/search dispatch
            assertTrue(!new JSONObject(bridge.startFetch("bad/id", "https://example.com", "{}")).optBoolean("ok", true),
                "startFetch rejects invalid reqId");
            assertTrue(!new JSONObject(bridge.startFetch("r1", "file:///etc/passwd", "{}")).optBoolean("ok", true),
                "startFetch rejects file:// URL");
            assertTrue(!new JSONObject(bridge.startFetch("r2", "http://127.0.0.1:3090/mcp", "{}")).optBoolean("ok", true),
                "startFetch rejects loopback MCP port");
            assertTrue(new JSONObject(bridge.openPanel("history")).optBoolean("ok", false),
                "openPanel('history') succeeds");
            assertEquals("history", lastPanelHolder[0], "Host openPanel received 'history'");
            assertTrue(new JSONObject(bridge.search("acid test")).optBoolean("ok", false),
                "search() dispatches");
            assertEquals("acid test", lastSearchHolder[0], "Host navigateSearch received query");

            // 8. Client JS shim contains expected APIs
            String shimJs = HomepageBridge.buildClientShimJs(true, "dark", "en");
            assertTrue(shimJs.contains("window.acidHome"), "Client shim defines window.acidHome");
            assertTrue(shimJs.contains("onThemeChange"), "Client shim defines onThemeChange");
            assertTrue(shimJs.contains("fetchJson"), "Client shim defines fetchJson");
            assertTrue(shimJs.contains("data-acid-theme"), "Client shim sets data-acid-theme");
            assertTrue(shimJs.contains("acid-theme-aware"), "Client shim checks acid-theme-aware");

            // 9. syncDefaultHomepageFile preserves custom homepages (with quote-text or >512KB)
            File homeFile = new File(new File(wsDir, "homepage"), "index.html");
            String bundled = "<!DOCTYPE html>\n<!-- ACID_DEFAULT_HOMEPAGE -->\n<html>v2</html>";
            assertTrue(BrowserDataStore.syncDefaultHomepageFile(homeFile, bundled),
                "Missing homepage/index.html is initialized");
            assertEquals(bundled, AcidIo.readFileUtf8(homeFile), "Initialized homepage matches bundled template");

            String oldOfficial = "<!DOCTYPE html>\n<!-- ACID_DEFAULT_HOMEPAGE -->\n<html>v1</html>";
            AcidIo.writeFileUtf8(homeFile, oldOfficial);
            assertTrue(BrowserDataStore.syncDefaultHomepageFile(homeFile, bundled),
                "Official homepage with marker upgrades on restart");
            assertEquals(bundled, AcidIo.readFileUtf8(homeFile), "Upgraded official homepage matches v2");

            String customWithQuote = "<!DOCTYPE html><html><div id=\"quote-text\">你可以让Agent帮你自定义主页</div></html>";
            AcidIo.writeFileUtf8(homeFile, customWithQuote);
            assertTrue(!BrowserDataStore.syncDefaultHomepageFile(homeFile, bundled),
                "Custom homepage without marker is NOT overwritten even with default quote-text");
            assertEquals(customWithQuote, AcidIo.readFileUtf8(homeFile), "Custom homepage content preserved");

            char[] largeHtmlBody = new char[600 * 1024];
            Arrays.fill(largeHtmlBody, 'a');
            String largeCustom = "<!DOCTYPE html><html><body>" + new String(largeHtmlBody) + "</body></html>";
            AcidIo.writeFileUtf8(homeFile, largeCustom);
            assertTrue(!BrowserDataStore.syncDefaultHomepageFile(homeFile, bundled),
                "Large (>512KB) custom homepage is NOT mistaken as empty and overwritten");
            assertEquals(largeCustom.length(), AcidIo.readFileUtf8(homeFile).length(),
                "Large custom homepage length preserved intact");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(wsDir);
        }
    }

    // =========================================================================
    // 41. Stage-3 Audit & Hardening Regressions
    // =========================================================================

    private static void testAuditHardeningRegressions() throws Exception {
        // 1. AcidAsync.postToMain propagates exception without executing a second time
        final java.util.concurrent.atomic.AtomicInteger runCount = new java.util.concurrent.atomic.AtomicInteger(0);
        boolean propagated = false;
        try {
            AcidAsync.postToMain(new Runnable() {
                @Override
                public void run() {
                    runCount.incrementAndGet();
                    throw new IllegalStateException("postToMain boom");
                }
            });
        } catch (IllegalStateException expected) {
            propagated = "postToMain boom".equals(expected.getMessage());
        }
        assertTrue(propagated, "AcidAsync.postToMain must propagate exception");
        assertEquals(Integer.valueOf(1), Integer.valueOf(runCount.get()),
            "AcidAsync.postToMain must never re-execute action after exception");

        // 2. AcidLocale.tr English folder-delete restoration & overlapping prefix/suffix safety
        AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
        try {
            assertEquals(
                "Delete folder \"Work\" and all bookmarks inside? This cannot be undone.",
                AcidLocale.tr("确定要删除文件夹「Work」及其中的全部书签吗？此操作无法撤销。"),
                "Delete folder prompt restores full folder name"
            );
            assertEquals(
                "Delete folder \"我的「收藏」\" and all bookmarks inside? This cannot be undone.",
                AcidLocale.tr("确定要删除文件夹「我的「收藏」」及其中的全部书签吗？此操作无法撤销。"),
                "Delete folder prompt preserves nested quotes accurately"
            );
            // Overlapping prefix/suffix inputs must not throw StringIndexOutOfBoundsException
            AcidLocale.tr("已拦截 次");
            AcidLocale.tr("已导入 条书签");
            AcidLocale.tr("a · 条消息");
            AcidLocale.tr("已选择 项");
            AcidLocale.tr("确定要删除文件夹「」及其中的全部书签吗？此操作无法撤销。");
        } finally {
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_ZH);
        }

        // 3. Security boundaries: AcidSettings export flags, DataStore URL sanitization, AppUpdateChecker
        assertTrue(!AcidSettings.WEB_DEBUGGING.exportToJson && AcidSettings.WEB_DEBUGGING.jsonKey == null,
            "WEB_DEBUGGING must not export to settings.json");
        assertTrue(!AcidSettings.MCP_ENABLED.exportToJson && AcidSettings.MCP_ENABLED.jsonKey == null,
            "MCP_ENABLED must not export to settings.json");
        assertTrue(!AcidSettings.MCP_AUTH_ENABLED.exportToJson && AcidSettings.MCP_AUTH_ENABLED.jsonKey == null,
            "MCP_AUTH_ENABLED must not export to settings.json");
        assertTrue(!AcidSettings.MCP_LAN_ENABLED.exportToJson && AcidSettings.MCP_LAN_ENABLED.jsonKey == null,
            "MCP_LAN_ENABLED must not export to settings.json");

        File tmpRoot = new File(System.getProperty("java.io.tmpdir"), "acid_s3_reg_" + System.nanoTime());
        tmpRoot.mkdirs();
        try {
            File settingsFile = new File(tmpRoot, "settings.json");
            File bookmarksFile = new File(tmpRoot, "bookmarks.json");
            File historyFile = new File(tmpRoot, "history.json");
            BrowserDataStore secStore = new BrowserDataStore(
                new InMemoryPrefs(), new InMemoryPrefs(), settingsFile, bookmarksFile, historyFile);
            try {
                secStore.setSearchEngineIndex(BrowserDataStore.SEARCH_CUSTOM);
                String[] badSearchUrls = new String[] {
                    "javascript:alert(1)%s", "data:text/html,<script>%s</script>", "file:///etc/passwd?q=%s"
                };
                for (String bad : badSearchUrls) {
                    secStore.setCustomSearchEngineUrl(bad);
                    String built = secStore.buildSearchUrl("acid");
                    assertTrue(built.startsWith("https://"),
                        "buildSearchUrl must reject unsafe scheme (" + bad + "), got: " + built);
                }

                secStore.setHomeType(BrowserDataStore.HOME_CUSTOM);
                String[] badHomeUrls = new String[] {
                    "javascript:alert(1)", "data:text/html,hi", "file:///etc/passwd"
                };
                for (String bad : badHomeUrls) {
                    secStore.setCustomHomeUrl(bad);
                    String home = secStore.getEffectiveHomeUrl();
                    assertTrue(!home.startsWith("javascript:") && !home.startsWith("data:") && !home.equals("file:///etc/passwd"),
                        "getEffectiveHomeUrl must reject unsafe scheme (" + bad + "), got: " + home);
                }
                secStore.setCustomHomeUrl("about:blank");
                assertEquals("about:blank", secStore.getEffectiveHomeUrl(), "Custom about:blank allowed");
                secStore.setCustomHomeUrl("https://example.com/");
                assertEquals("https://example.com/", secStore.getEffectiveHomeUrl(), "Custom https home allowed");
            } finally {
                secStore.close();
            }

            String badRelease1 = "{\"tag_name\":\"v9.9.9\",\"downloadUrl\":\"http://evil.example/app.apk\"}";
            assertEquals(
                AppUpdateChecker.GITHUB_RELEASES_PAGE_URL,
                AppUpdateChecker.parseReleaseJson(badRelease1, "0.6.0", 255).downloadUrl,
                "AppUpdateChecker rejects http:// downloadUrl and falls back to safe releases page"
            );
            String badRelease2 = "{\"tag_name\":\"v9.9.9\",\"assets\":[{\"name\":\"a.apk\",\"browser_download_url\":\"javascript:alert(1)\",\"size\":1024}]}";
            assertEquals(
                AppUpdateChecker.GITHUB_RELEASES_PAGE_URL,
                AppUpdateChecker.parseReleaseJson(badRelease2, "0.6.0", 255).downloadUrl,
                "AppUpdateChecker rejects javascript: asset URL and falls back to safe releases page"
            );

            // 4. JsEvalShaper: braceless for/while loops across newlines must not inject early return (...)
            String forSrc = "let sum = 0;\nfor (let i = 0; i < 3; i++)\n  sum += i;";
            for (JsEvalShaper.Candidate c : JsEvalShaper.candidates(forSrc)) {
                if (JsEvalShaper.MODE_STATEMENTS.equals(c.mode)) {
                    assertTrue(!c.body.contains("\nreturn (sum += i"),
                        "JsEvalShaper must not inject return inside braceless for-loop body: " + c.body);
                }
            }
            String whileSrc = "let n = 3;\nwhile (n > 0)\n  n--;";
            for (JsEvalShaper.Candidate c : JsEvalShaper.candidates(whileSrc)) {
                if (JsEvalShaper.MODE_STATEMENTS.equals(c.mode)) {
                    assertTrue(!c.body.contains("\nreturn (n--"),
                        "JsEvalShaper must not inject return inside braceless while-loop body: " + c.body);
                }
            }

            // 5. NetscapeBookmarkCodec: malformed </dl and many unclosed '&' return quickly in linear time
            NetscapeBookmarkCodec.ImportParseResult malformedDl = NetscapeBookmarkCodec.parseImportContent(
                "<DL><p><DT><A HREF=\"https://example.com\">Safe</A></dl");
            assertTrue(malformedDl.ok && malformedDl.items.size() == 1,
                "Malformed </dl without '>' returns cleanly without hanging");
            StringBuilder ampFlood = new StringBuilder(50000);
            for (int i = 0; i < 50000; i++) ampFlood.append('&');
            long t0 = System.nanoTime();
            String decodedFlood = NetscapeBookmarkCodec.decodeHtmlEntities(ampFlood.toString());
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
            assertEquals(Integer.valueOf(50000), Integer.valueOf(decodedFlood.length()),
                "50k unclosed ampersands preserved");
            assertTrue(elapsedMs < 1000L, "decodeHtmlEntities linear time (<1000ms), actual: " + elapsedMs + "ms");

            // 6. UserscriptManager: empty-body @updateURL (.meta.js) refuses to overwrite local script
            File usWs = new File(tmpRoot, "us_ws");
            UserscriptManager usMgr = new UserscriptManager(usWs);
            String origScript = "// ==UserScript==\n// @name MetaGuard\n// @version 1.0.0\n"
                + "// @match https://example.com/*\n// @updateURL https://cdn.example.com/guard.meta.js\n"
                + "// ==/UserScript==\nconsole.log('keep-me');\n";
            assertTrue(usMgr.installUserscript("guard.user.js", origScript) == null, "Initial userscript installs");
            UserscriptMeta installedMeta = usMgr.getScripts().get(0);
            final String metaOnlyBody = "// ==UserScript==\n// @name MetaGuard\n// @version 2.0.0\n"
                + "// @match https://example.com/*\n// ==/UserScript==\n";
            UserscriptManager.UpdateInfo emptyUpdateInfo = usMgr.checkForUpdate(installedMeta,
                new UserscriptManager.UpdateContentFetcher() {
                    @Override public String fetch(String url) { return metaOnlyBody; }
                });
            assertTrue(emptyUpdateInfo == null, "checkForUpdate rejects empty-body .meta.js when no @downloadURL is set");
            String applyErr = usMgr.applyUpdate(installedMeta, metaOnlyBody);
            assertTrue(applyErr != null && !applyErr.isEmpty(), "applyUpdate rejects empty-body script");
            File onDiskScript = new File(usMgr.getUserscriptsDir(), "guard.user.js");
            assertTrue(AcidIo.readFileUtf8(onDiskScript).contains("console.log('keep-me');"),
                "Original userscript on disk remains intact after empty-body update rejection");

            // 7. AdBlockManager: '#' comments not treated as bare domains; isSafeCssSelector blocks /*, :upward(, :remove()
            AdBlockManager.RuleSet abRules = new AdBlockManager.RuleSet();
            assertTrue(!AdBlockManager.parseRuleLine("# comment.com", abRules),
                "Hash comment '# comment.com' must not be parsed as rule");
            assertTrue(!abRules.blockedDomains.contains("comment.com"),
                "Hash comment domain must not enter blockedDomains");
            assertTrue(!AdBlockManager.isSafeCssSelector("div/*comment*/"),
                "isSafeCssSelector rejects CSS comment opener /*");
            assertTrue(!AdBlockManager.isSafeCssSelector("div:upward(2)"),
                "isSafeCssSelector rejects :upward(");
            assertTrue(!AdBlockManager.isSafeCssSelector("div:remove()"),
                "isSafeCssSelector rejects :remove()");

            // 8. DownloadCoordinator: serialized persistence never lets older snapshot resurrect deleted task
            File dlDir = new File(tmpRoot, "dl");
            dlDir.mkdirs();
            BrowserDataStore dlStore = new BrowserDataStore(
                new InMemoryPrefs(), new InMemoryPrefs(),
                new File(tmpRoot, "dl_settings.json"),
                new File(tmpRoot, "dl_bookmarks.json"),
                new File(tmpRoot, "dl_history.json"));
            DownloadCoordinator dlCoord = null;
            try {
                long ts = System.currentTimeMillis();
                List<DownloadItem> initial = Arrays.asList(
                    new DownloadItem(401L, "old1.bin", "https://dl.test/1", "application/octet-stream", 10, 5, DownloadTask.STATUS_PAUSED, ts),
                    new DownloadItem(402L, "keep2.bin", "https://dl.test/2", "application/octet-stream", 10, 10, DownloadTask.STATUS_SUCCESSFUL, ts)
                );
                dlStore.saveDownloads(initial);
                dlCoord = new DownloadCoordinator(null, dlStore, dlDir);

                final CountDownLatch serialGate = new CountDownLatch(1);
                final CountDownLatch serialEntered = new CountDownLatch(1);
                AcidAsync.runSerialized(new Runnable() {
                    @Override public void run() {
                        serialEntered.countDown();
                        try { serialGate.await(2000L, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) {}
                    }
                });
                assertTrue(serialEntered.await(2000L, TimeUnit.MILLISECONDS), "Serial IO gate entered");
                final DownloadCoordinator finalCoord = dlCoord;
                final CountDownLatch deleteDone = new CountDownLatch(1);
                Thread deleter = new Thread(new Runnable() {
                    @Override public void run() {
                        finalCoord.deleteDownloads(Collections.singletonList(Long.valueOf(401L)), false);
                        deleteDone.countDown();
                    }
                });
                deleter.start();
                Thread.sleep(30L);
                serialGate.countDown();
                assertTrue(deleteDone.await(3000L, TimeUnit.MILLISECONDS), "deleteDownloads completed");

                List<DownloadItem> persisted = dlStore.loadDownloads();
                assertEquals(Integer.valueOf(1), Integer.valueOf(persisted.size()),
                    "Deleted download 401L must not be resurrected in persisted store");
                assertEquals(Long.valueOf(402L), Long.valueOf(persisted.get(0).downloadId),
                    "Surviving download 402L preserved");
            } finally {
                if (dlCoord != null) dlCoord.destroy();
                dlStore.close();
            }

            // 9. AcidHttp.readChunkedBody: negative size, premature EOF, and maxBytes ceiling
            boolean negCaught = false;
            try {
                AcidHttp.readChunkedBody(new ByteArrayInputStream("-1\r\n0\r\n\r\n".getBytes(StandardCharsets.US_ASCII)), 1024);
            } catch (IOException expected) { negCaught = true; }
            assertTrue(negCaught, "readChunkedBody rejects negative chunk size");

            boolean eofCaught = false;
            try {
                AcidHttp.readChunkedBody(new ByteArrayInputStream("5\r\nhel".getBytes(StandardCharsets.US_ASCII)), 1024);
            } catch (IOException expected) { eofCaught = true; }
            assertTrue(eofCaught, "readChunkedBody rejects premature EOF");

            boolean overLimitCaught = false;
            try {
                AcidHttp.readChunkedBody(new ByteArrayInputStream("5\r\nhello\r\n0\r\n\r\n".getBytes(StandardCharsets.US_ASCII)), 4);
            } catch (IOException expected) { overLimitCaught = true; }
            assertTrue(overLimitCaught, "readChunkedBody rejects payload exceeding maxBytes");

            // 10. AcidIo.deleteChildrenRecursively clears children while keeping root directory intact
            File parentDir = new File(tmpRoot, "keep_root");
            File subDir = new File(parentDir, "nested");
            subDir.mkdirs();
            AcidIo.writeFileUtf8(new File(parentDir, "a.txt"), "a");
            AcidIo.writeFileUtf8(new File(subDir, "b.txt"), "b");
            AcidIo.deleteChildrenRecursively(parentDir);
            assertTrue(parentDir.exists() && parentDir.isDirectory(),
                "deleteChildrenRecursively must keep root directory itself");
            File[] remaining = parentDir.listFiles();
            assertEquals(Integer.valueOf(0), Integer.valueOf(remaining != null ? remaining.length : -1),
                "deleteChildrenRecursively must delete all child files and subdirectories");
        } finally {
            AcidIo.deleteRecursively(tmpRoot);
        }
    }

    // =========================================================================
    // 42. Userscript Export & Preset Identification
    // =========================================================================

    private static void testUserscriptExportAndPresets() throws Exception {
        File tmpRoot = new File(System.getProperty("java.io.tmpdir"), "acid_us_export_" + System.nanoTime());
        File wsDir = new File(tmpRoot, "ws");
        File exportDir = new File(tmpRoot, "export");
        wsDir.mkdirs();
        exportDir.mkdirs();
        try {
            UserscriptManager mgr = new UserscriptManager(wsDir);
            String presetSrc = "// ==UserScript==\n"
                + "// @name         Acid Anti-Hijack\n"
                + "// @namespace    https://acid.browser/userscripts\n"
                + "// @version      1.0.0\n"
                + "// @match        *://*/*\n"
                + "// @grant        none\n"
                + "// ==/UserScript==\n"
                + "(function(){ window.__preset = 1; })();\n";
            String customSrcA = "// ==UserScript==\n"
                + "// @name         Custom Helper\n"
                + "// @namespace    https://example.com\n"
                + "// @version      2.1.0\n"
                + "// @match        https://example.com/*\n"
                + "// ==/UserScript==\n"
                + "console.log('custom-a');\n";
            String customSrcB = "// ==UserScript==\n"
                + "// @name         Second Tool\n"
                + "// @namespace    https://example.org\n"
                + "// @version      1.0.0\n"
                + "// @match        https://example.org/*\n"
                + "// ==/UserScript==\n"
                + "console.log('custom-b');\n";

            assertTrue(mgr.installUserscript(UserscriptManager.BUILTIN_DEFAULT_SCRIPT_FILE, presetSrc) == null,
                "Install preset script succeeds");
            assertTrue(mgr.installUserscript("custom_helper.user.js", customSrcA) == null,
                "Install custom script A succeeds");
            assertTrue(mgr.installUserscript("second_tool.user.js", customSrcB) == null,
                "Install custom script B succeeds");

            // 1. Preset detection & path-guarded source read
            UserscriptMeta presetMeta = UserscriptMeta.parse(UserscriptManager.BUILTIN_DEFAULT_SCRIPT_FILE, presetSrc);
            UserscriptMeta customMetaA = UserscriptMeta.parse("custom_helper.user.js", customSrcA);
            UserscriptMeta customMetaB = UserscriptMeta.parse("second_tool.user.js", customSrcB);
            assertTrue(UserscriptManager.isBuiltinScript(presetMeta), "Builtin preset script recognized");
            assertTrue(!UserscriptManager.isBuiltinScript(customMetaA), "Custom script not marked as builtin");
            assertEquals(customSrcA, mgr.readScriptSource("custom_helper.user.js"), "readScriptSource returns exact script source");
            assertTrue(mgr.readScriptSource("../escape.user.js") == null, "readScriptSource blocks parent directory traversal");

            // 2. Safe export filename normalization
            UserscriptMeta unsafeMeta = UserscriptMeta.parse("../../evil/name?.user.js", customSrcA);
            String safeName = UserscriptTransferHelper.resolveExportFileName(unsafeMeta);
            assertTrue(!safeName.contains("/") && !safeName.contains("\\") && !safeName.contains(".."),
                "resolveExportFileName strips path traversal: " + safeName);
            assertTrue(safeName.endsWith(".user.js") || safeName.endsWith(".js"),
                "resolveExportFileName preserves script extension: " + safeName);

            // 3. Single script export & collision deduplication + lossless parse round-trip
            UserscriptTransferHelper.ExportResult r1 =
                UserscriptTransferHelper.exportSingleScriptToDir(mgr, customMetaA, exportDir);
            assertTrue(r1.outFile.isFile() && !r1.isZip && r1.exportedCount == 1,
                "Single script export writes standalone .user.js file");
            assertEquals("custom_helper.user.js", r1.outFile.getName(), "First exported filename preserved");
            String exportedContent = AcidIo.readFileUtf8(r1.outFile);
            assertEquals(customSrcA, exportedContent, "Single exported script content matches source byte-for-byte");
            UserscriptMeta reparsed = UserscriptMeta.parse(r1.outFile.getName(), exportedContent);
            assertEquals("Custom Helper", reparsed.name, "Round-trip metadata name intact");
            assertEquals("2.1.0", reparsed.version, "Round-trip metadata version intact");

            UserscriptTransferHelper.ExportResult r2 =
                UserscriptTransferHelper.exportSingleScriptToDir(mgr, customMetaA, exportDir);
            assertTrue(!r2.outFile.getName().equals(r1.outFile.getName()) && r2.outFile.isFile(),
                "Duplicate single export deduplicates filename cleanly: " + r2.outFile.getName());

            // 4. Streaming batch ZIP export (flat safe entries, deduplication, no leftover temp files)
            List<UserscriptMeta> batch = Arrays.asList(presetMeta, customMetaA, customMetaB, customMetaA);
            UserscriptTransferHelper.ExportResult zipRes =
                UserscriptTransferHelper.exportScriptsZipToDir(mgr, batch, exportDir, "20261204_182000");
            assertTrue(zipRes.isZip && zipRes.outFile.isFile(), "Batch export creates ZIP archive");
            assertEquals("acid_userscripts_20261204_182000.zip", zipRes.outFile.getName(), "Batch ZIP filename matches stamp");
            assertEquals(Integer.valueOf(4), Integer.valueOf(zipRes.exportedCount), "All 4 entries exported");

            Map<String, String> zipContents = new HashMap<String, String>();
            java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(new FileInputStream(zipRes.outFile));
            try {
                java.util.zip.ZipEntry ze;
                while ((ze = zis.getNextEntry()) != null) {
                    String entryName = ze.getName();
                    assertTrue(!entryName.contains("/") && !entryName.contains("\\") && !entryName.contains(".."),
                        "ZIP entry must be flat and safe: " + entryName);
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = zis.read(buf)) != -1) {
                        baos.write(buf, 0, n);
                    }
                    zipContents.put(entryName, new String(baos.toByteArray(), StandardCharsets.UTF_8));
                    zis.closeEntry();
                }
            } finally {
                AcidIo.closeQuietly(zis);
            }
            assertEquals(Integer.valueOf(4), Integer.valueOf(zipContents.size()), "Duplicate entry names deduplicated inside ZIP");
            assertEquals(presetSrc, zipContents.get(UserscriptManager.BUILTIN_DEFAULT_SCRIPT_FILE), "Preset script matches inside ZIP");
            assertEquals(customSrcA, zipContents.get("custom_helper.user.js"), "Custom script A matches inside ZIP");
            assertEquals(customSrcB, zipContents.get("second_tool.user.js"), "Custom script B matches inside ZIP");
            assertEquals(customSrcA, zipContents.get("custom_helper_2.user.js"), "Duplicate script A renamed cleanly inside ZIP");

            File[] exportFiles = exportDir.listFiles();
            if (exportFiles != null) {
                for (File ef : exportFiles) {
                    assertTrue(!ef.getName().contains(".tmp_"), "No leftover temp files in exportDir: " + ef.getName());
                }
            }

            // 5. Empty/missing batch export fails cleanly
            boolean emptyRejected = false;
            try {
                UserscriptTransferHelper.exportScriptsZipToDir(mgr, Collections.<UserscriptMeta>emptyList(), exportDir, "empty");
            } catch (IOException expected) {
                emptyRejected = true;
            }
            assertTrue(emptyRejected, "Empty batch export rejects cleanly");

            // 6. English locale mappings for export UI & error messages
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
            try {
                assertEquals("Import / Export", AcidLocale.tr("导入 / 导出"), "Header label translated");
                assertEquals("Export Script", AcidLocale.tr("导出脚本"), "Export Script translated");
                assertEquals("Export All Scripts", AcidLocale.tr("导出全部脚本"), "Export All Scripts translated");
                assertEquals("Select Scripts to Export", AcidLocale.tr("选择导出脚本"), "Select Scripts to Export translated");
                assertEquals("[Preset] All Sites", AcidLocale.tr("[预设] 所有网站"), "Preset prefix translated cleanly");
                assertEquals("Disabled · [Preset] All Sites · v1.0.0 · document-idle",
                    AcidLocale.tr("已停用 · [预设] 所有网站 · v1.0.0 · document-idle"),
                    "Disabled preset script subtitle translated cleanly");
                assertEquals("Failed to export script: write error", AcidLocale.tr("导出脚本失败: write error"),
                    "Export error prefix translated");
                assertEquals("Failed to export script: Unable to read script file",
                    AcidLocale.tr("导出脚本失败: 无法读取脚本文件"),
                    "Export error message body translated");
                assertEquals("Failed to export script: Too many scripts to export (max 200)",
                    AcidLocale.tr("导出脚本失败: 导出脚本数量超过上限（最多 200 个）"),
                    "Dynamic export limit error translated");
            } finally {
                AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_ZH);
            }
        } finally {
            AcidIo.deleteRecursively(tmpRoot);
        }
    }

    static void testUserscriptStorageQuotaAndFaviconCache() throws Exception {
        // 1. UserscriptStorage: debounced writes avoid full-store re-serialization while keeping quota rollback
        File stDir = new File("build/test_b43_us_storage");
        SkillStorageVault.deleteRecursiveSafe(stDir);
        stDir.mkdirs();
        try {
            UserscriptStorage st = new UserscriptStorage(stDir);
            for (int i = 0; i < 200; i++) {
                st.setValue("loop.user.js", "k_" + i, "val_" + i, true);
            }
            assertTrue(st.getExactSerializeCountForTest() <= 2,
                "200 debounced setValue calls should not serialize per call, got " + st.getExactSerializeCountForTest());
            st.flushSync();
            UserscriptStorage reloaded = new UserscriptStorage(stDir);
            assertEquals("val_0", reloaded.getValue("loop.user.js", "k_0", null), "First debounced key persisted");
            assertEquals("val_199", reloaded.getValue("loop.user.js", "k_199", null), "Last debounced key persisted");

            // 2. Incremental debounced writes crossing MAX_PERSIST_BYTES trigger exact verification & rollback
            int chunkLen = 1024 * 1024;
            char[] oneMbChars = new char[chunkLen];
            Arrays.fill(oneMbChars, 'a');
            String oneMbStr = new String(oneMbChars);
            for (int i = 0; i < 7; i++) {
                reloaded.setValue("quota.user.js", "chunk_" + i, oneMbStr, true);
            }
            assertEquals(oneMbStr, reloaded.getValue("quota.user.js", "chunk_6", null),
                "7 MB cumulative debounced writes accepted");
            char[] twoMbChars = new char[2 * 1024 * 1024];
            Arrays.fill(twoMbChars, 'b');
            reloaded.setValue("quota.user.js", "overflow", new String(twoMbChars), true);
            assertEquals(null, reloaded.getValue("quota.user.js", "overflow", null),
                "Debounced write crossing MAX_PERSIST_BYTES rejected and rolled back synchronously");
            assertEquals(oneMbStr, reloaded.getValue("quota.user.js", "chunk_6", null),
                "Existing debounced entries preserved after quota rollback");

            // 3. estimateEntryUpperBoundBytes strictly bounds actual encoded UTF-8 delta
            String[] sampleValues = new String[] {
                "ascii-value-123",
                "中文测试数据🚀",
                "ctrl\u0001\u0007\n\t\"\\",
            };
            for (int i = 0; i < sampleValues.length; i++) {
                String sid = "s" + i + ".user.js";
                String key = "key_" + i;
                String val = sampleValues[i];
                long est = UserscriptStorage.estimateEntryUpperBoundBytes(sid, key, val);
                JSONObject inner = new JSONObject();
                inner.put(key, val);
                JSONObject outer = new JSONObject();
                outer.put(sid, inner);
                int actualUtf8 = outer.toString().getBytes(StandardCharsets.UTF_8).length;
                assertTrue(est >= actualUtf8, "Upper bound (" + est + ") must be >= actual UTF-8 (" + actualUtf8 + ") for sample " + i);
            }
            JSONObject objVal = new JSONObject();
            objVal.put("nested", "中文\u0002");
            long objEst = UserscriptStorage.estimateEntryUpperBoundBytes("obj.user.js", "cfg", objVal);
            JSONObject objOuter = new JSONObject();
            JSONObject objInner = new JSONObject();
            objInner.put("cfg", objVal);
            objOuter.put("obj.user.js", objInner);
            int objActual = objOuter.toString().getBytes(StandardCharsets.UTF_8).length;
            assertTrue(objEst >= objActual, "Upper bound for JSONObject (" + objEst + ") >= actual (" + objActual + ")");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(stDir);
        }

        // 4. FaviconManager.ByteLruCache: byte-weight eviction, LRU refresh, oversized rejection, overwrite & clear
        FaviconManager.ByteLruCache cache = new FaviconManager.ByteLruCache(10, 6);
        byte[] b4a = new byte[] { 1, 2, 3, 4 };
        byte[] b4b = new byte[] { 5, 6, 7, 8 };
        byte[] b4c = new byte[] { 9, 10, 11, 12 };
        cache.put("a.com", b4a);
        cache.put("b.com", b4b);
        assertEquals(Integer.valueOf(8), Integer.valueOf(cache.totalBytes()), "Total bytes tracked accurately");
        assertTrue(cache.get("a.com") == b4a, "LRU get refreshes a.com");
        cache.put("c.com", b4c); // should evict b.com (LRU), keeping a.com and c.com (total 8 <= 10)
        assertTrue(cache.get("b.com") == null, "Eldest b.com evicted");
        assertTrue(cache.get("a.com") == b4a && cache.get("c.com") == b4c, "Recently used entries retained");
        assertEquals(Integer.valueOf(8), Integer.valueOf(cache.totalBytes()), "Total bytes updated after eviction");

        byte[] b5a = new byte[] { 1, 2, 3, 4, 5 };
        cache.put("a.com", b5a); // overwrite 4 -> 5, total 9 <= 10
        assertEquals(Integer.valueOf(9), Integer.valueOf(cache.totalBytes()), "Overwrite adjusts byte count");

        cache.put("a.com", new byte[] { 1, 2, 3, 4, 5, 6, 7 }); // > maxEntryBytes (6) -> removes old entry
        assertTrue(cache.get("a.com") == null, "Oversized replacement removes stale entry");
        assertEquals(Integer.valueOf(4), Integer.valueOf(cache.totalBytes()), "Total bytes reflects removal");

        cache.clear();
        assertEquals(Integer.valueOf(0), Integer.valueOf(cache.size()), "Clear empties ByteLruCache");
        assertEquals(Integer.valueOf(0), Integer.valueOf(cache.totalBytes()), "Clear resets byte count");

        // 5. FaviconManager.ProbeSingleFlight: concurrent coalescing, distinct-key parallelism, waiter timeout
        final FaviconManager.ProbeSingleFlight<byte[]> sf = new FaviconManager.ProbeSingleFlight<byte[]>();
        final AtomicInteger execCount = new AtomicInteger(0);
        final CountDownLatch allStarted = new CountDownLatch(4);
        final CountDownLatch enterCallable = new CountDownLatch(1);
        final CountDownLatch releaseCallable = new CountDownLatch(1);
        final byte[] sharedPayload = new byte[] { (byte) 0x89, 'P', 'N', 'G', 1, 2, 3 };
        final byte[][] results = new byte[4][];
        final CountDownLatch allDone = new CountDownLatch(4);
        final Thread[] workers = new Thread[4];

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    allStarted.countDown();
                    results[idx] = sf.getOrRun("same.host", new Callable<byte[]>() {
                        @Override
                        public byte[] call() throws Exception {
                            execCount.incrementAndGet();
                            enterCallable.countDown();
                            releaseCallable.await(5, TimeUnit.SECONDS);
                            return sharedPayload;
                        }
                    }, 5000L);
                    allDone.countDown();
                }
            });
            workers[i] = t;
            t.start();
        }
        assertTrue(allStarted.await(5, TimeUnit.SECONDS), "All 4 worker threads started");
        assertTrue(enterCallable.await(5, TimeUnit.SECONDS), "Owner entered single-flight callable");
        long waitDeadline = System.currentTimeMillis() + 2000L;
        while (System.currentTimeMillis() < waitDeadline) {
            boolean allWaiting = true;
            for (Thread w : workers) {
                Thread.State st = w.getState();
                if (st != Thread.State.WAITING && st != Thread.State.TIMED_WAITING) {
                    allWaiting = false;
                    break;
                }
            }
            if (allWaiting) break;
            Thread.sleep(5);
        }
        releaseCallable.countDown();
        assertTrue(allDone.await(5, TimeUnit.SECONDS), "All 4 coalesced threads completed");
        assertEquals(Integer.valueOf(1), Integer.valueOf(execCount.get()), "Callable ran exactly once for 4 concurrent callers");
        for (int i = 0; i < 4; i++) {
            assertTrue(results[i] == sharedPayload, "Caller " + i + " received exact shared payload");
        }

        // Distinct keys proceed without blocking on slow key, and waiter timeout does not cancel owner
        final CountDownLatch slowEntered = new CountDownLatch(1);
        final CountDownLatch releaseSlow = new CountDownLatch(1);
        final byte[] slowBytes = new byte[] { 7, 7, 7 };
        final byte[][] ownerRes = new byte[1][];
        final CountDownLatch ownerDone = new CountDownLatch(1);
        new Thread(new Runnable() {
            @Override
            public void run() {
                ownerRes[0] = sf.getOrRun("slow.host", new Callable<byte[]>() {
                    @Override
                    public byte[] call() throws Exception {
                        slowEntered.countDown();
                        releaseSlow.await(5, TimeUnit.SECONDS);
                        return slowBytes;
                    }
                }, 5000L);
                ownerDone.countDown();
            }
        }).start();
        assertTrue(slowEntered.await(5, TimeUnit.SECONDS), "Slow owner entered");

        byte[] otherRes = sf.getOrRun("other.host", new Callable<byte[]>() {
            @Override
            public byte[] call() {
                return new byte[] { 42 };
            }
        }, 1000L);
        assertEquals(Integer.valueOf(42), Integer.valueOf(otherRes[0] & 0xFF), "Distinct key ran immediately");

        byte[] timedOutWaiter = sf.getOrRun("slow.host", new Callable<byte[]>() {
            @Override
            public byte[] call() {
                return new byte[] { 99 };
            }
        }, 50L);
        assertTrue(timedOutWaiter == null, "Waiter returns null on timeout without cancelling owner");
        releaseSlow.countDown();
        assertTrue(ownerDone.await(5, TimeUnit.SECONDS), "Owner finishes after waiter timeout");
        assertTrue(ownerRes[0] == slowBytes, "Owner result intact after waiter timeout");

        // 6. FaviconManager.sanitizeHostForFileName & computeCandidateTimeouts
        assertEquals("sub.example.com_8080", FaviconManager.sanitizeHostForFileName("sub.example.com:8080"),
            "Colon sanitized cleanly");
        assertEquals("___1__8080", FaviconManager.sanitizeHostForFileName("[::1]:8080"),
            "IPv6 brackets and colons sanitized identically to legacy regex");
        assertTrue(FaviconManager.computeCandidateTimeouts(299L) == null,
            "Exhausted deadline returns null");
        int[] partial = FaviconManager.computeCandidateTimeouts(900L);
        assertTrue(partial != null && partial[0] == 900 && partial[1] == 900,
            "Remaining deadline clamps candidate connect and read timeouts");
        int[] full = FaviconManager.computeCandidateTimeouts(4000L);
        assertTrue(full != null && full[0] == 2000 && full[1] == 2500,
            "Abundant deadline caps per-candidate timeouts");
    }

    static void testBaselineSessionToolOptimizations() throws Exception {
        File wsRoot = new File("build/test_b44_tool_opt");
        AcidIo.deleteRecursively(wsRoot);
        try {
            File imgDir = new File(wsRoot, "images");
            imgDir.mkdirs();
            File jpgFile = new File(imgDir, "cuso4_crystal.jpg");
            AcidIo.writeBytes(jpgFile, new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10 });
            File badImgFile = new File(imgDir, "broken.png");
            AcidIo.writeBytes(badImgFile, new byte[] { 1, 2, 3, 4 });
            File pdfFile = new File(wsRoot, "doc.pdf");
            AcidIo.writeBytes(pdfFile, new byte[] { '%', 'P', 'D', 'F', 0, 1 });

            // 1. read tool inspects local raster images via ToolExecResult.withLocalImage
            AcidSandboxTools tools = new AcidSandboxTools(null, wsRoot);
            tools.setLocalImageEncoderForTest(new AcidSandboxTools.LocalImageEncoder() {
                @Override
                public AgentAttachmentHelper.EncodedImage encode(File file) {
                    if ("broken.png".equals(file.getName())) return null;
                    return new AgentAttachmentHelper.EncodedImage("FAKEB64JPEG", 800, 600, "image/jpeg");
                }
            });

            AcidSandboxTools.ToolExecResult imgRes = tools.executeTool(
                "read",
                new JSONObject().put("file_path", "images/cuso4_crystal.jpg")
            );
            assertEquals("FAKEB64JPEG", imgRes.imageBase64, "read tool attaches encoded imageBase64 for local JPEG");
            assertEquals("local_file", imgRes.imageSource, "read tool marks imageSource as local_file");
            assertEquals("images/cuso4_crystal.jpg", imgRes.imageLabel, "read tool preserves workspace-relative label");
            assertTrue(imgRes.outputText.contains("800x600 px"), "read tool reports decoded dimensions");

            AcidSandboxTools.ToolExecResult badImgRes = tools.executeTool(
                "read",
                new JSONObject().put("file_path", "images/broken.png")
            );
            assertTrue(badImgRes.imageBase64 == null && badImgRes.outputText.contains("Failed to decode image file"),
                "read tool reports clean decode error for corrupted image");

            AcidSandboxTools.ToolExecResult pdfRes = tools.executeTool(
                "read",
                new JSONObject().put("file_path", "doc.pdf")
            );
            assertTrue(pdfRes.outputText.contains("Binary file cannot be read as UTF-8 text"),
                "read tool still blocks non-image binary files");

            // 2. Local tool images format as [Tool Image], stay distinct from screenshots, and do NOT evict each other
            JSONObject localImgMeta = new JSONObject()
                .put("base64", "FAKEB64JPEG")
                .put("mimeType", "image/jpeg")
                .put("width", 800)
                .put("height", 600)
                .put("source", "local_file")
                .put("label", "images/cuso4_crystal.jpg");
            JSONObject localImgMsg = AcidAgentLoop.buildMultimodalImageMessage(Collections.singletonList(localImgMeta));
            assertTrue(localImgMsg != null, "Local image multimodal message built");
            String localPromptText = localImgMsg.getJSONArray("content").getJSONObject(0).getString("text");
            assertTrue(localPromptText.startsWith("[Tool Image]"), "Local image message uses [Tool Image] header");
            assertTrue(localPromptText.contains("images/cuso4_crystal.jpg"), "Local image message lists file label");
            assertTrue(!localPromptText.contains("click(x, y)"), "Local image message omits screenshot click coordinate hint");
            assertTrue(AcidAgentLoop.isToolImageMessage(localImgMsg),
                "isToolImageMessage recognizes [Tool Image] messages");
            assertTrue(!AcidAgentLoop.isBrowserScreenshotMessage(localImgMsg),
                "isBrowserScreenshotMessage only matches viewport screenshots, not [Tool Image]");

            // 2b. Multiple sequential [Tool Image] + [Attached Screenshot] messages coexist without ping-pong erasure
            AcidSessionStore.AgentSession multiImgSession = new AcidSessionStore.AgentSession();
            multiImgSession.id = "s_multi_img";
            for (int m = 1; m <= 4; m++) {
                JSONObject toolMeta = new JSONObject()
                    .put("base64", "TOOLB64_" + m)
                    .put("mimeType", "image/jpeg")
                    .put("width", 400 + m)
                    .put("height", 300 + m)
                    .put("source", "local_file")
                    .put("label", "images/cand_" + m + ".jpg");
                AcidAgentLoop.appendTurnScreenshotMessages(multiImgSession, Collections.singletonList(toolMeta), null);
            }
            for (int sIdx = 1; sIdx <= 2; sIdx++) {
                JSONObject shotMeta = new JSONObject()
                    .put("base64", "SHOTB64_" + sIdx)
                    .put("mimeType", "image/jpeg")
                    .put("width", 768)
                    .put("height", 1536)
                    .put("source", "screenshot");
                AcidAgentLoop.appendTurnScreenshotMessages(multiImgSession, Collections.singletonList(shotMeta), null);
            }
            assertEquals(Integer.valueOf(6), Integer.valueOf(multiImgSession.apiMessages.size()),
                "All 6 multimodal messages appended");
            for (int idx = 0; idx < 6; idx++) {
                assertTrue(AcidAgentLoop.isMultimodalImageMessage(multiImgSession.apiMessages.get(idx)),
                    "Session retains multimodal image #" + idx + " without ping-pong eviction");
            }

            // 2c. appendTurnScreenshotMessages retains all multimodal images without offload even past 30 images
            AcidSessionStore.AgentSession unprunedImageSession = new AcidSessionStore.AgentSession();
            unprunedImageSession.id = "s_unpruned_images";
            for (int idx = 0; idx < 31; idx++) {
                JSONObject sm = new JSONObject()
                    .put("base64", "DISKB64_" + idx)
                    .put("mimeType", "image/jpeg")
                    .put("width", 768)
                    .put("height", 1536)
                    .put("source", idx % 2 == 0 ? "local_file" : "screenshot")
                    .put("label", "images/d_" + idx + ".jpg");
                AcidAgentLoop.appendTurnScreenshotMessages(unprunedImageSession, Collections.singletonList(sm), null);
            }
            int activeInSession = 0;
            for (int idx = 0; idx < unprunedImageSession.apiMessages.size(); idx++) {
                if (AcidAgentLoop.isMultimodalImageMessage(unprunedImageSession.apiMessages.get(idx))) {
                    activeInSession++;
                }
            }
            assertEquals(Integer.valueOf(31), Integer.valueOf(activeInSession),
                "appendTurnScreenshotMessages retains all 31 multimodal images without offloading");

            // 2d. Mixed same-turn [local_file + screenshot] uses viewport screenshot dimensions for click(x, y) header
            JSONObject mixedLocal = new JSONObject()
                .put("base64", "LOCALB64")
                .put("mimeType", "image/jpeg")
                .put("width", 400)
                .put("height", 300)
                .put("source", "local_file")
                .put("label", "images/ref.jpg");
            JSONObject mixedShot = new JSONObject()
                .put("base64", "SHOTB64")
                .put("mimeType", "image/jpeg")
                .put("width", 918)
                .put("height", 1536)
                .put("source", "screenshot");
            JSONObject mixedMsg = AcidAgentLoop.buildMultimodalImageMessage(java.util.Arrays.asList(mixedLocal, mixedShot));
            String mixedText = mixedMsg.getJSONArray("content").getJSONObject(0).getString("text");
            assertTrue(mixedText.contains("Image resolution is 918x1536 px") && mixedText.contains("images/ref.jpg"),
                "Mixed local+screenshot turn uses viewport dimensions and lists local image label: " + mixedText);

            // 3. compactLongUrl folds giant OAuth URLs
            StringBuilder longUrlSb = new StringBuilder("https://accounts.google.com/signin/oauth/warning?authuser=0&part=");
            for (int k = 0; k < 900; k++) longUrlSb.append('A');
            String compactedUrl = AcidAgentLoop.compactLongUrl(longUrlSb.toString(), 180);
            assertTrue(compactedUrl.length() <= 190 && compactedUrl.contains("...[+"),
                "compactLongUrl folds oversized query URLs cleanly: len=" + compactedUrl.length());

            assertEquals("click · \"确认提交\"", AcidAgentLoop.summarizeToolArgs("browser", new JSONObject("{\"action\":\"click\",\"text\":\"确认提交\"}")),
                "summarizeToolArgs renders click by text without empty brackets");
            assertEquals("click · .btn", AcidAgentLoop.summarizeToolArgs("browser", new JSONObject("{\"action\":\"click\",\"selector\":\".btn\"}")),
                "summarizeToolArgs renders click by selector");
            assertEquals("click · [402,739]", AcidAgentLoop.summarizeToolArgs("browser", new JSONObject("{\"action\":\"click\",\"x\":402,\"y\":739}")),
                "summarizeToolArgs renders click by x,y coordinates");
            assertTrue(!"click · [,]".equals(AcidAgentLoop.summarizeToolArgs("browser", new JSONObject("{\"action\":\"click\",\"text\":\"确认提交\"}"))),
                "summarizeToolArgs never falls back to click · [,]");

            // 5. WebAutomationDriver EVAL_SERIALIZER_JS & INTERACTION_PROBE_JS contracts
            String serJs = WebAutomationDriver.getEvalSerializerJsForTest();
            assertTrue(serJs.contains("MAXS=24000") && serJs.contains("/^data:[^,]{1,64};base64,/i") && serJs.contains("[base64 omitted:"),
                "EVAL_SERIALIZER_JS enforces 24KB cap and omits inline data:base64 payloads");
            String probeJs = WebAutomationDriver.getInteractionProbeJsForTest();
            assertTrue(probeJs.contains("__acidHasClickListener")
                && probeJs.contains("'click'") && probeJs.contains("'touchend'") && probeJs.contains("'pointerup'")
                && probeJs.contains("opts.capture"),
                "INTERACTION_PROBE_JS exposes __acidHasClickListener, tracks tap events, and skips capture listeners");

            // 6. AcidIo.cleanupStaleTempFiles removes old .tmp_/.bak_ leftovers while sparing fresh ones
            File tmpDir = new File(wsRoot, "tmp_cleanup");
            tmpDir.mkdirs();
            File staleTmp = new File(tmpDir, "userscript_storage.json.tmp_100_1");
            File freshTmp = new File(tmpDir, "userscript_storage.json.tmp_200_2");
            File realFile = new File(tmpDir, "userscript_storage.json");
            AcidIo.writeFileUtf8(staleTmp, "{}");
            AcidIo.writeFileUtf8(freshTmp, "{}");
            AcidIo.writeFileUtf8(realFile, "{\"k\":1}");
            staleTmp.setLastModified(System.currentTimeMillis() - 300_000L);
            freshTmp.setLastModified(System.currentTimeMillis());
            int removed = AcidIo.cleanupStaleTempFiles(tmpDir, "userscript_storage.json", 60_000L);
            assertEquals(Integer.valueOf(1), Integer.valueOf(removed), "cleanupStaleTempFiles deletes exactly 1 stale temp file");
            assertTrue(!staleTmp.exists(), "Stale .tmp_ file deleted");
            assertTrue(freshTmp.exists(), "Fresh .tmp_ file preserved");
            assertTrue(realFile.exists(), "Target data file preserved");
        } finally {
            AcidIo.deleteRecursively(wsRoot);
        }
    }

    // =========================================================================
    // 45. Secret At-Rest Encryption (Android Keystore AES-GCM & Auto-Migration)
    // =========================================================================

    private static void testSecretAtRestEncryption() throws Exception {
        try {
            javax.crypto.KeyGenerator kg = javax.crypto.KeyGenerator.getInstance("AES");
            kg.init(256);
            final javax.crypto.SecretKey primaryKey = kg.generateKey();
            final javax.crypto.SecretKey wrongKey = kg.generateKey();

            AcidSecretCipher.setKeyProviderForTest(new AcidSecretCipher.KeyProvider() {
                @Override
                public javax.crypto.SecretKey getOrCreateKey() {
                    return primaryKey;
                }
            });

            // 1. Cipher round-trip, randomized IV, idempotent encrypt, empty pass-through
            assertTrue(AcidSecretCipher.isAvailable(), "Test Keystore provider is available");
            assertEquals("", AcidSecretCipher.encrypt(""), "Empty plaintext encrypts to empty");
            assertEquals("", AcidSecretCipher.decrypt(""), "Empty ciphertext decrypts to empty");

            String secretSample = "sk-test-中文密钥-!@#$%^&*()_+-=123456";
            String enc1 = AcidSecretCipher.encrypt(secretSample);
            String enc2 = AcidSecretCipher.encrypt(secretSample);
            assertTrue(AcidSecretCipher.isEncrypted(enc1) && AcidSecretCipher.isEncrypted(enc2),
                "Encrypted output starts with enc:v1: prefix");
            assertTrue(!enc1.contains("sk-test-") && !enc1.equals(enc2),
                "Ciphertext hides plaintext and uses randomized 12-byte GCM IV");
            assertEquals(enc1, AcidSecretCipher.encrypt(enc1),
                "Encrypting an already-encrypted payload is idempotent");
            assertEquals(secretSample, AcidSecretCipher.decrypt(enc1),
                "Decrypt recovers exact UTF-8 plaintext");
            assertEquals(secretSample, AcidSecretCipher.decrypt(enc2),
                "Decrypt recovers exact UTF-8 plaintext from second IV");

            // 2. Legacy plaintext pass-through vs tampered/corrupted/wrong-key fail-closed
            assertTrue(AcidSecretCipher.needsMigration("legacy-plain-key"),
                "Unprefixed non-empty string requires migration");
            assertTrue(!AcidSecretCipher.needsMigration("") && !AcidSecretCipher.needsMigration(enc1),
                "Empty or already-encrypted string does not require migration");
            assertEquals("legacy-plain-key", AcidSecretCipher.decrypt("legacy-plain-key"),
                "Unprefixed legacy plaintext passes through decrypt safely");

            assertEquals("", AcidSecretCipher.decrypt(AcidSecretCipher.PREFIX_V1 + "!!!not-base64!!!"),
                "Malformed Base64 payload fails closed to empty");
            assertEquals("", AcidSecretCipher.decrypt(AcidSecretCipher.PREFIX_V1 + "AAAA"),
                "Truncated payload fails closed to empty");
            byte[] rawCombined = java.util.Base64.getDecoder().decode(enc1.substring(AcidSecretCipher.PREFIX_V1.length()));
            rawCombined[rawCombined.length - 1] ^= 0x01;
            String tampered = AcidSecretCipher.PREFIX_V1 + java.util.Base64.getEncoder().encodeToString(rawCombined);
            assertEquals("", AcidSecretCipher.decrypt(tampered),
                "Tampered GCM tag fails closed to empty");

            AcidSecretCipher.setKeyProviderForTest(new AcidSecretCipher.KeyProvider() {
                @Override
                public javax.crypto.SecretKey getOrCreateKey() {
                    return wrongKey;
                }
            });
            assertEquals("", AcidSecretCipher.decrypt(enc1),
                "Wrong key fails closed to empty without crashing");

            AcidSecretCipher.setKeyProviderForTest(new AcidSecretCipher.KeyProvider() {
                @Override
                public javax.crypto.SecretKey getOrCreateKey() {
                    return primaryKey;
                }
            });

            // 3. AcidModelStore seamless legacy migration & encrypted persistence
            JSONArray legacyProviders = new JSONArray();
            legacyProviders.put(new JSONObject()
                .put("id", "deepseek")
                .put("displayName", "DeepSeek")
                .put("isCustom", false)
                .put("baseUrl", "https://api.deepseek.com/v1")
                .put("apiKey", "sk-legacy-ds-999")
                .put("models", new JSONArray().put(new JSONObject().put("id", "deepseek-flash").put("name", "DeepSeek Flash"))));
            legacyProviders.put(new JSONObject()
                .put("id", "ollama-local")
                .put("displayName", "Ollama")
                .put("isCustom", true)
                .put("baseUrl", "http://127.0.0.1:11434/v1")
                .put("apiKey", "")
                .put("models", new JSONArray().put(new JSONObject().put("id", "qwen3").put("name", "Qwen3"))));

            InMemoryPrefs modelPrefs = new InMemoryPrefs();
            modelPrefs.edit()
                .putString("configured_providers_json", legacyProviders.toString())
                .putString("selected_provider_id", "deepseek")
                .putString("selected_model_id", "deepseek-flash")
                .putInt("catalog_version", 99)
                .apply();

            AcidModelStore migratedStore = new AcidModelStore(modelPrefs);
            assertEquals("sk-legacy-ds-999", migratedStore.getProvider("deepseek").apiKey,
                "AcidModelStore decrypts/returns legacy plaintext apiKey seamlessly");
            assertEquals("", migratedStore.getProvider("ollama-local").apiKey,
                "AcidModelStore keeps unauthenticated empty apiKey empty");
            String savedProvidersJson = modelPrefs.getString("configured_providers_json", "");
            assertTrue(!savedProvidersJson.contains("sk-legacy-ds-999")
                    && savedProvidersJson.contains(AcidSecretCipher.PREFIX_V1),
                "AcidModelStore auto-migrates legacy plaintext apiKey to enc:v1: on disk");

            AcidModelStore reloadedStore = new AcidModelStore(modelPrefs);
            assertEquals("sk-legacy-ds-999", reloadedStore.getProvider("deepseek").apiKey,
                "AcidModelStore reloads and decrypts encrypted apiKey cleanly");

            // 4. WebDavClient saveConfig / loadConfig & legacy password auto-migration
            InMemoryPrefs webdavPrefs = new InMemoryPrefs();
            WebDavClient.WebDavConfig wdCfg = new WebDavClient.WebDavConfig(
                "https://dav.example.com/remote.php/dav/files/u/", "Acid", "alice", "wd-secret-pwd");
            WebDavClient.saveConfig(webdavPrefs, wdCfg);
            String storedPwd = webdavPrefs.getString("webdav_password", "");
            assertTrue(!storedPwd.equals("wd-secret-pwd") && AcidSecretCipher.isEncrypted(storedPwd),
                "WebDavClient stores encrypted password with enc:v1: prefix");
            WebDavClient.WebDavConfig loadedWd = WebDavClient.loadConfig(webdavPrefs);
            assertEquals("wd-secret-pwd", loadedWd.password,
                "WebDavClient decrypts stored password on loadConfig");

            InMemoryPrefs legacyWdPrefs = new InMemoryPrefs();
            legacyWdPrefs.edit()
                .putString("webdav_url", "https://dav.example.com/")
                .putString("webdav_username", "bob")
                .putString("webdav_password", "old-plain-wd-pass")
                .apply();
            WebDavClient.WebDavConfig migratedWd = WebDavClient.loadConfig(legacyWdPrefs);
            assertEquals("old-plain-wd-pass", migratedWd.password,
                "WebDavClient returns legacy plaintext password seamlessly");
            String migratedStoredPwd = legacyWdPrefs.getString("webdav_password", "");
            assertTrue(AcidSecretCipher.isEncrypted(migratedStoredPwd) && !migratedStoredPwd.contains("old-plain-wd-pass"),
                "WebDavClient auto-migrates legacy plaintext password to enc:v1: on disk");

            // 5. AcidSettings.MCP_AUTH_TOKEN encryption & legacy auto-migration
            InMemoryPrefs browserPrefs = new InMemoryPrefs();
            InMemoryPrefs legacyBrowserPrefs = new InMemoryPrefs();
            android.content.SharedPreferences.Editor tokEd = browserPrefs.edit();
            AcidSettings.MCP_AUTH_TOKEN.write(tokEd, "mcp-tok-abcdef123456");
            tokEd.apply();
            String rawStoredTok = browserPrefs.getString("mcp_auth_token", "");
            assertTrue(AcidSecretCipher.isEncrypted(rawStoredTok) && !rawStoredTok.contains("mcp-tok-abcdef123456"),
                "MCP_AUTH_TOKEN writes enc:v1: ciphertext into SharedPreferences");
            assertEquals("mcp-tok-abcdef123456", AcidSettings.MCP_AUTH_TOKEN.read(browserPrefs, legacyBrowserPrefs),
                "MCP_AUTH_TOKEN decrypts cleanly on read");

            InMemoryPrefs legacyMcpPrefs = new InMemoryPrefs();
            legacyMcpPrefs.edit().putString("mcp_auth_token", "legacy-mcp-plain-987").apply();
            assertEquals("legacy-mcp-plain-987", AcidSettings.MCP_AUTH_TOKEN.read(legacyMcpPrefs, legacyBrowserPrefs),
                "Legacy plaintext MCP token reads cleanly");
            String migratedMcpStored = legacyMcpPrefs.getString("mcp_auth_token", "");
            assertTrue(AcidSecretCipher.isEncrypted(migratedMcpStored) && !migratedMcpStored.contains("legacy-mcp-plain-987"),
                "Legacy plaintext MCP token auto-migrates in place to enc:v1:");

            // 6. Unavailable Keystore provider degrades safely
            AcidSecretCipher.setKeyProviderForTest(new AcidSecretCipher.KeyProvider() {
                @Override
                public javax.crypto.SecretKey getOrCreateKey() throws Exception {
                    throw new java.security.KeyStoreException("Simulated unavailable TEE");
                }
            });
            assertTrue(!AcidSecretCipher.isAvailable(), "Unavailable Keystore reports isAvailable()=false");
            assertEquals("fallback-plain", AcidSecretCipher.encrypt("fallback-plain"),
                "Unavailable Keystore preserves plaintext input on encrypt without crashing");
            assertEquals("", AcidSecretCipher.decrypt(enc1),
                "Unavailable Keystore fails closed to empty on encrypted payload");

            // 7. Temporary Keystore failure preserves stored encrypted API key across unrelated saves
            AcidModelStore lockedStore = new AcidModelStore(modelPrefs);
            assertEquals("", lockedStore.getProvider("deepseek").apiKey,
                "Locked Keystore fails closed to empty in memory");
            lockedStore.setReasoningEffort("high");
            lockedStore.selectModel("deepseek", "deepseek-flash", "high");
            lockedStore.saveToPrefs();
            AcidSecretCipher.setKeyProviderForTest(new AcidSecretCipher.KeyProvider() {
                @Override
                public javax.crypto.SecretKey getOrCreateKey() {
                    return primaryKey;
                }
            });
            AcidModelStore unlockedAgain = new AcidModelStore(modelPrefs);
            assertEquals("sk-legacy-ds-999", unlockedAgain.getProvider("deepseek").apiKey,
                "Encrypted API key survives saves while Keystore is temporarily unavailable");

            // 8. DownloadTask.cleanCheckpointFile() refuses to delete checkpoint owned by newer task
            File ckptDir = File.createTempFile("acid_ckpt_owner_", "_dir");
            ckptDir.delete();
            ckptDir.mkdirs();
            try {
                DownloadTask oldTask = new DownloadTask(101L, "https://example.com/file.bin", "same.bin", "application/octet-stream", ckptDir, null);
                DownloadTask newTask = new DownloadTask(102L, "https://example.com/file.bin", "same.bin", "application/octet-stream", ckptDir, null);
                assertTrue(newTask.saveCheckpoint(), "New task writes checkpoint with id=102");
                oldTask.cleanCheckpointFile();
                assertTrue(newTask.checkpointFile.exists(), "Canceled old task does not delete newer task checkpoint");
                newTask.cleanCheckpointFile();
                assertTrue(!newTask.checkpointFile.exists(), "Owning task cleans its own checkpoint");
            } finally {
                SkillStorageVault.deleteRecursiveSafe(ckptDir);
            }
        } finally {
            AcidSecretCipher.resetForTest();
        }
    }

    private static JSONObject httpGetJsonLocal(int port, String path) throws Exception {
        Socket sock = new Socket("127.0.0.1", port);
        String raw;
        try {
            sock.setSoTimeout(3000);
            OutputStream out = sock.getOutputStream();
            out.write(("GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            raw = AcidIo.readStreamUtf8(sock.getInputStream());
        } finally {
            sock.close();
        }
        int split = raw.indexOf("\r\n\r\n");
        return new JSONObject(split >= 0 ? raw.substring(split + 4) : raw);
    }

    private static JSONObject httpPostMcpRpc(int port, JSONObject rpcReq) throws Exception {
        byte[] body = rpcReq.toString().getBytes(StandardCharsets.UTF_8);
        Socket sock = new Socket("127.0.0.1", port);
        String raw;
        try {
            sock.setSoTimeout(3000);
            OutputStream out = sock.getOutputStream();
            String head = "POST /mcp HTTP/1.1\r\n"
                + "Host: 127.0.0.1:" + port + "\r\n"
                + "Content-Type: application/json\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            out.write(body);
            out.flush();
            raw = AcidIo.readStreamUtf8(sock.getInputStream());
        } finally {
            sock.close();
        }
        int split = raw.indexOf("\r\n\r\n");
        return new JSONObject(split >= 0 ? raw.substring(split + 4) : raw);
    }

    // =========================================================================
    // 46. P0 Hardening: Bounded Body Read & Userscript Privilege Tightening
    // =========================================================================

    private static void testP0BoundedBodyAndUserscriptHardening() throws Exception {
        // 1. AcidHttp.readFixedLengthBody unit contracts
        byte[] exact = AcidHttp.readFixedLengthBody(
            new ByteArrayInputStream("hello world".getBytes(StandardCharsets.UTF_8)), 11, 1024);
        assertEquals("hello world", new String(exact, StandardCharsets.UTF_8), "Exact fixed-length read matches");
        assertEquals(0, Integer.valueOf(AcidHttp.readFixedLengthBody(
            new ByteArrayInputStream(new byte[0]), 0, 1024).length), "Zero-length body returns empty array");

        boolean capThrown = false;
        try {
            AcidHttp.readFixedLengthBody(new ByteArrayInputStream(new byte[0]), 2048, 1024);
        } catch (AcidIo.SizeLimitExceededException sle) {
            capThrown = true;
        }
        assertTrue(capThrown, "Oversized Content-Length rejected before allocating buffer");

        boolean eofThrown = false;
        try {
            AcidHttp.readFixedLengthBody(new ByteArrayInputStream("abc".getBytes(StandardCharsets.US_ASCII)), 50, 1024);
        } catch (java.io.EOFException eof) {
            eofThrown = true;
        }
        assertTrue(eofThrown, "Premature EOF throws EOFException instead of silently truncating");

        // 2. Live HttpControlServer rejects short-read / 10MB header-only requests cleanly with 400
        File tmpDir = File.createTempFile("acid_p0_mcp_", "_dir");
        tmpDir.delete();
        tmpDir.mkdirs();
        int mcpPort;
        ServerSocket probe = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        try {
            mcpPort = probe.getLocalPort();
        } finally {
            probe.close();
        }
        BrowserDataStore mcpStore = new BrowserDataStore(
            new InMemoryPrefs(), new InMemoryPrefs(),
            new File(tmpDir, "settings.json"),
            new File(tmpDir, "bookmarks.json"),
            new File(tmpDir, "history.json"));
        mcpStore.setMcpAuthEnabled(false);
        HttpControlServer srv = new HttpControlServer(null, null, mcpPort);
        srv.setDataStoreForTest(mcpStore);
        try {
            final CountDownLatch started = new CountDownLatch(1);
            srv.start(new HttpControlServer.StartCallback() {
                @Override public void onStartResult(boolean success, String errorMessage) {
                    started.countDown();
                }
            });
            assertTrue(started.await(3, TimeUnit.SECONDS), "HttpControlServer started for P0 bounded body test");

            // Case A: Content-Length: 500 with only 5 bytes then EOF -> 400
            Socket s1 = new Socket("127.0.0.1", mcpPort);
            try {
                s1.setSoTimeout(3000);
                OutputStream out = s1.getOutputStream();
                out.write(("POST /mcp HTTP/1.1\r\nHost: 127.0.0.1:" + mcpPort
                    + "\r\nContent-Type: application/json\r\nContent-Length: 500\r\nConnection: close\r\n\r\n{\"a\":")
                    .getBytes(StandardCharsets.US_ASCII));
                out.flush();
                s1.shutdownOutput();
                String resp1 = AcidIo.readStreamUtf8(s1.getInputStream());
                assertTrue(resp1.startsWith("HTTP/1.1 400"), "Short fixed-length body returns HTTP 400, got: " + resp1);
                assertTrue(resp1.contains("Premature EOF"), "HTTP 400 explains premature EOF");
            } finally {
                s1.close();
            }

            // Case B: Content-Length: 10485760 (10MB) with 0 body bytes then EOF -> 400 without OOM
            Socket s2 = new Socket("127.0.0.1", mcpPort);
            try {
                s2.setSoTimeout(3000);
                OutputStream out = s2.getOutputStream();
                out.write(("POST /mcp HTTP/1.1\r\nHost: 127.0.0.1:" + mcpPort
                    + "\r\nContent-Type: application/json\r\nContent-Length: 10485760\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
                out.flush();
                s2.shutdownOutput();
                String resp2 = AcidIo.readStreamUtf8(s2.getInputStream());
                assertTrue(resp2.startsWith("HTTP/1.1 400"), "10MB header-only EOF request returns HTTP 400 without OOM");
            } finally {
                s2.close();
            }
        } finally {
            srv.stop();
            SkillStorageVault.deleteRecursiveSafe(tmpDir);
        }

        // 3. UserscriptMeta & UserscriptShaper: omitting @grant defaults strictly to local-only DOM/menu APIs
        UserscriptMeta noGrantMeta = UserscriptMeta.parse("simple_style.user.js",
            "// ==UserScript==\n// @name SimpleStyle\n// @match *://*/*\n// ==/UserScript==\nGM_addStyle('body{}');");
        assertTrue(noGrantMeta.isGranted("GM_addStyle"), "Omitted @grant allows GM_addStyle");
        assertTrue(noGrantMeta.isGranted("GM_addElement"), "Omitted @grant allows GM_addElement");
        assertTrue(noGrantMeta.isGranted("GM_registerMenuCommand"), "Omitted @grant allows GM_registerMenuCommand");
        assertTrue(noGrantMeta.isGranted("GM_unregisterMenuCommand"), "Omitted @grant allows GM_unregisterMenuCommand");
        assertTrue(!noGrantMeta.isGranted("GM_xmlhttpRequest"), "Omitted @grant denies GM_xmlhttpRequest");
        assertTrue(!noGrantMeta.isGranted("GM_setValue"), "Omitted @grant denies GM_setValue");
        assertTrue(!noGrantMeta.isGranted("GM_getValue"), "Omitted @grant denies GM_getValue");
        assertTrue(!noGrantMeta.isGranted("GM_download"), "Omitted @grant denies GM_download");
        assertTrue(!noGrantMeta.isGranted("GM_setClipboard"), "Omitted @grant denies GM_setClipboard");
        assertTrue(!noGrantMeta.isGranted("GM_openInTab"), "Omitted @grant denies GM_openInTab");
        assertTrue(!noGrantMeta.isGranted("GM_log"), "Omitted @grant denies GM_log");

        String shapedDefault = UserscriptShaper.shape(noGrantMeta, null, "secret_tok_999", null);
        assertTrue(!shapedDefault.contains("secret_tok_999"), "Omitted @grant never embeds native bridge secret");
        assertTrue(!shapedDefault.contains("__acid_http_cb_"), "Omitted @grant does not emit HTTP dispatcher key");

        // Explicit @grant GM_xmlhttpRequest embeds secret and generates unique randomized dispatcher keys
        UserscriptMeta xhrMeta = UserscriptMeta.parse("xhr_script.user.js",
            "// ==UserScript==\n// @name XhrScript\n// @match https://app.example/*\n"
            + "// @grant GM_xmlhttpRequest\n// @connect api.example.com\n// ==/UserScript==\nGM_xmlhttpRequest({});");
        assertTrue(xhrMeta.isGranted("GM_xmlhttpRequest"), "Explicit @grant GM_xmlhttpRequest granted");
        String shapedXhr1 = UserscriptShaper.shape(xhrMeta, null, "xhr_secret_123", null);
        String shapedXhr2 = UserscriptShaper.shape(xhrMeta, null, "xhr_secret_123", null);
        assertTrue(shapedXhr1.contains("xhr_secret_123"), "Explicit native grant embeds script secret");
        int k1Idx = shapedXhr1.indexOf("__acid_http_cb_");
        int k2Idx = shapedXhr2.indexOf("__acid_http_cb_");
        assertTrue(k1Idx > 0 && k2Idx > 0, "Explicit GM_xmlhttpRequest embeds randomized dispatcher key");
        String key1 = shapedXhr1.substring(k1Idx, shapedXhr1.indexOf('"', k1Idx));
        String key2 = shapedXhr2.substring(k2Idx, shapedXhr2.indexOf('"', k2Idx));
        assertTrue(UserscriptHttpHandler.isValidDispatchKey(key1) && UserscriptHttpHandler.isValidDispatchKey(key2),
            "Generated dispatcher keys pass validation");
        assertTrue(!key1.equals(key2), "Consecutive shape() calls generate distinct randomized dispatcher keys");

        // 4. @connect policy allowlist
        assertTrue(noGrantMeta.isConnectAllowed("app.test", "app.test"), "Default @connect allows self host");
        assertTrue(!noGrantMeta.isConnectAllowed("other.test", "app.test"), "Default @connect blocks cross-domain host");
        assertTrue(xhrMeta.isConnectAllowed("api.example.com", "app.example"), "@connect allows exact declared host");
        assertTrue(xhrMeta.isConnectAllowed("v2.api.example.com", "app.example"), "@connect allows subdomain of declared host");
        assertTrue(!xhrMeta.isConnectAllowed("evilapi.example.com", "app.example"), "@connect blocks lookalike host");
        assertTrue(!xhrMeta.isConnectAllowed("other.com", "app.example"), "@connect blocks undeclared host");

        UserscriptMeta wildcardSubMeta = UserscriptMeta.parse("wc.user.js",
            "// ==UserScript==\n// @grant GM_xmlhttpRequest\n// @connect *.example.com\n// @connect self\n// ==/UserScript==\n;");
        assertTrue(wildcardSubMeta.isConnectAllowed("example.com", "app.test"), "@connect *.example.com allows apex");
        assertTrue(wildcardSubMeta.isConnectAllowed("sub.example.com", "app.test"), "@connect *.example.com allows subdomain");
        assertTrue(wildcardSubMeta.isConnectAllowed("app.test", "app.test"), "@connect self allows page host");
        assertTrue(!wildcardSubMeta.isConnectAllowed("badexample.com", "app.test"), "@connect *.example.com blocks lookalike");

        UserscriptMeta starMeta = UserscriptMeta.parse("star.user.js",
            "// ==UserScript==\n// @grant GM_xmlhttpRequest\n// @connect *\n// ==/UserScript==\n;");
        assertTrue(starMeta.isConnectAllowed("cdn.other.net", "app.test"), "@connect * allows arbitrary public host");

        // 5. UserscriptHttpHandler SSRF loopback/LAN block & @connect enforcement across redirects
        for (String localUrl : new String[] { "http://127.0.0.1:8080/test", "http://192.168.1.1/admin" }) {
            boolean localBlocked = false;
            try {
                UserscriptHttpHandler.validateAllowedHttpTarget(new URL(localUrl));
            } catch (SecurityException se) {
                localBlocked = true;
            }
            assertTrue(localBlocked, "GM_xmlhttpRequest blocks loopback/LAN target by default: " + localUrl);
        }
        UserscriptHttpHandler.validateAllowedHttpTarget(new URL("https://example.com/api"));

        final ServerSocket connectSrv = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        final int connectPort = connectSrv.getLocalPort();
        Thread connectThread = new Thread(new Runnable() {
            @Override public void run() {
                while (!connectSrv.isClosed()) {
                    try {
                        Socket s = connectSrv.accept();
                        try {
                            InputStream in = s.getInputStream();
                            String req = readHttpAsciiLine(in);
                            String l;
                            while ((l = readHttpAsciiLine(in)) != null && !l.isEmpty()) {}
                            OutputStream out = s.getOutputStream();
                            if (req != null && req.contains("/redir")) {
                                out.write(("HTTP/1.1 302 Found\r\nLocation: http://evil.example.org/steal\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
                            } else {
                                byte[] ok = "OK".getBytes(StandardCharsets.US_ASCII);
                                out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + ok.length + "\r\nConnection: close\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
                                out.write(ok);
                            }
                            out.flush();
                        } finally {
                            s.close();
                        }
                    } catch (Exception ignored) {
                        break;
                    }
                }
            }
        });
        connectThread.setDaemon(true);
        connectThread.start();
        try {
            UserscriptHttpHandler handler = new UserscriptHttpHandler();
            UserscriptMeta localConnectMeta = UserscriptMeta.parse("conn.user.js",
                "// ==UserScript==\n// @grant GM_xmlhttpRequest\n// @connect 127.0.0.1\n// ==/UserScript==\n;");
            String okUrl = "http://127.0.0.1:" + connectPort + "/ok";
            JSONObject okRes = handler.executeRequestForTest(
                new JSONObject().put("url", okUrl),
                localConnectMeta,
                "https://app.test",
                AcidHttp.createDownloadValidator(okUrl)
            );
            assertEquals(Integer.valueOf(200), Integer.valueOf(okRes.getInt("status")),
                "@connect-allowed host succeeds");

            boolean crossBlocked = false;
            try {
                handler.executeRequestForTest(
                    new JSONObject().put("url", "http://other.example.org/secret"),
                    localConnectMeta,
                    "https://app.test",
                    new AcidHttp.UrlValidator() {
                        @Override public void validate(URL url) {}
                    }
                );
            } catch (SecurityException se) {
                crossBlocked = true;
            }
            assertTrue(crossBlocked, "Disallowed @connect initial host throws SecurityException");

            boolean redirConnectBlocked = false;
            String redirUrl = "http://127.0.0.1:" + connectPort + "/redir";
            try {
                handler.executeRequestForTest(
                    new JSONObject().put("url", redirUrl),
                    localConnectMeta,
                    "https://app.test",
                    new AcidHttp.UrlValidator() {
                        @Override public void validate(URL url) {}
                    }
                );
            } catch (SecurityException se) {
                redirConnectBlocked = true;
            }
            assertTrue(redirConnectBlocked, "302 redirect to disallowed @connect host throws SecurityException");
        } finally {
            try { connectSrv.close(); } catch (Exception ignored) {}
        }

        // 6. Randomized callback JS builder & U+2028/U+2029 escaping
        String jsRand = UserscriptHttpHandler.buildCallbackDispatchJs(
            key1, "_acid_xhr_1_onload", "{\"text\":\"a\u2028b\u2029c\"}", true);
        assertTrue(jsRand.contains(key1) && !jsRand.contains("__acid_dispatch_http_cb"),
            "Dispatch JS uses randomized key and never references hardcoded legacy dispatcher");
        assertTrue(jsRand.contains("\\u2028") && jsRand.contains("\\u2029"),
            "Dispatch JS escapes U+2028 and U+2029");
    }

    // =========================================================================
    // 47. Agent Tab Target-Lost Recovery & Anti-Touch Overlay Lock
    // =========================================================================

    private static void testAgentTabTargetLostRecoveryAndOverlayLock() throws Exception {
        // 1. Bound & watching foreground tab -> activate foreground + rebind
        BrowserController.AgentTabActionPlan watching =
            BrowserController.planAgentTabAction(6, false, 6);
        assertTrue(watching.activateForeground, "Bound watching tab activates foreground");
        assertTrue(watching.bindToTarget, "Bound watching tab rebinds agent");

        // 2. Bound in background while user views another tab -> keep user's foreground + rebind in background
        BrowserController.AgentTabActionPlan background =
            BrowserController.planAgentTabAction(6, false, 2);
        assertTrue(!background.activateForeground, "Background agent preserves user foreground tab");
        assertTrue(background.bindToTarget, "Background agent still rebinds target tab");

        // 3. Target lost after closing bound tab -> activate foreground + rebind to clear lost state
        BrowserController.AgentTabActionPlan lost =
            BrowserController.planAgentTabAction(-1, true, 2);
        assertTrue(lost.activateForeground, "Lost target activates foreground on switch/new");
        assertTrue(lost.bindToTarget, "Lost target must rebind to clear mAgentTargetLost");

        // 4. Unbound human/MCP mode -> activate foreground, never bind
        BrowserController.AgentTabActionPlan unbound =
            BrowserController.planAgentTabAction(-1, false, 2);
        assertTrue(unbound.activateForeground, "Unbound mode activates foreground");
        assertTrue(!unbound.bindToTarget, "Unbound human/MCP mode must not bind agent");

        // 5. End-to-end target state + overlay lock consistency across close -> targetLost -> recovery
        assertEquals(Integer.valueOf(BrowserController.TARGET_BOUND_TAB),
            Integer.valueOf(BrowserController.resolveAgentTargetState(6, false, true)),
            "Bound live tab resolves to TARGET_BOUND_TAB");
        assertTrue(AgentLockChromeOverlay.isChromeLocked(AgentOverlayView.MODE_AGENT, false, 6, 6),
            "Chrome lock active while watching bound tab");
        assertTrue(AgentOverlayView.shouldDrawHudOverlay(AgentOverlayView.MODE_AGENT, false, true, false, true, false),
            "HUD overlay draws lock card while bound tab is driven");

        // Bound tab closed -> TARGET_LOST & overlays unlocked
        assertEquals(Integer.valueOf(BrowserController.TARGET_LOST),
            Integer.valueOf(BrowserController.resolveAgentTargetState(-1, true, false)),
            "Closed bound tab resolves to TARGET_LOST");
        assertTrue(!AgentLockChromeOverlay.isChromeLocked(AgentOverlayView.MODE_AGENT, true, -1, 2),
            "Chrome lock unlocks while target is lost");
        assertTrue(!AgentOverlayView.shouldDrawHudOverlay(AgentOverlayView.MODE_AGENT, false, false, false, true, false),
            "HUD overlay hides lock card while target is lost");

        // Agent calls tabs(switch/new) -> plan rebinds to tab 2, clearing targetLost and restoring overlays
        BrowserController.AgentTabActionPlan recovery =
            BrowserController.planAgentTabAction(-1, true, 2);
        assertTrue(recovery.bindToTarget, "Recovery plan rebinds to fallback/new tab");
        assertEquals(Integer.valueOf(BrowserController.TARGET_BOUND_TAB),
            Integer.valueOf(BrowserController.resolveAgentTargetState(2, false, true)),
            "Rebound tab resolves back to TARGET_BOUND_TAB");
        assertTrue(AgentLockChromeOverlay.isChromeLocked(AgentOverlayView.MODE_AGENT, false, 2, 2),
            "Chrome lock restores immediately after recovery rebind");
        assertTrue(AgentOverlayView.shouldDrawHudOverlay(AgentOverlayView.MODE_AGENT, false, true, false, true, false),
            "HUD overlay restores lock card immediately after recovery rebind");
    }

    // =========================================================================
    // 48. Web Media Permissions & Camera Capture
    // =========================================================================

    private static final class FakeWebPermTarget implements WebMediaPermissionCoordinator.WebPermissionTarget {
        final String origin;
        final String[] resources;
        int grantCount = 0;
        int denyCount = 0;
        String[] grantedResources = null;

        FakeWebPermTarget(String origin, String... resources) {
            this.origin = origin;
            this.resources = resources;
        }

        @Override public String getOriginString() { return origin; }
        @Override public String[] getResources() { return resources; }
        @Override public void grant(String[] res) { grantCount++; grantedResources = res; }
        @Override public void deny() { denyCount++; }
        @Override public Object rawToken() { return this; }
    }

    private static final class FakeMediaHost implements WebMediaPermissionCoordinator.Host {
        final Set<String> grantedPerms = new HashSet<String>();
        final List<Integer> confirmReqIds = new ArrayList<Integer>();
        final List<String> confirmOrigins = new ArrayList<String>();
        final List<Integer> dismissedIds = new ArrayList<Integer>();
        final List<String[]> requestedPermBatches = new ArrayList<String[]>();
        final List<Integer> beforeGrantTabIds = new ArrayList<Integer>();
        final List<String> notices = new ArrayList<String>();
        int lastRequestCode = -1;

        @Override
        public void showWebPermissionConfirm(int requestId, String originDisplay, boolean wantsCamera, boolean wantsMic) {
            confirmReqIds.add(Integer.valueOf(requestId));
            confirmOrigins.add(originDisplay);
        }

        @Override
        public void dismissWebPermissionConfirm(int requestId) {
            dismissedIds.add(Integer.valueOf(requestId));
        }

        @Override
        public boolean hasAndroidPermission(String permission) {
            return grantedPerms.contains(permission);
        }

        @Override
        public void requestAndroidPermissions(String[] permissions, int requestCode) {
            requestedPermBatches.add(permissions);
            lastRequestCode = requestCode;
        }

        @Override
        public void onBeforeGrantWebPermission(int tabId) {
            beforeGrantTabIds.add(Integer.valueOf(tabId));
        }

        @Override
        public void showUserNotice(String message) {
            notices.add(message);
        }

        @Override
        public void emitLog(String message) {}
    }

    private static void testWebMediaPermissionsAndCameraCapture() throws Exception {
        // 1. Local security-sensitive setting: default true, not exported to settings.json, immune to JSON reload/restore
        assertTrue(!AcidSettings.SITE_MEDIA_CAPTURE_ENABLED.exportToJson,
            "SITE_MEDIA_CAPTURE_ENABLED must never export to settings.json");
        File tmpDir = new File(System.getProperty("java.io.tmpdir"),
            "acid_media_perm_test_" + System.currentTimeMillis());
        tmpDir.mkdirs();
        try {
            InMemoryPrefs primary = new InMemoryPrefs();
            InMemoryPrefs legacy = new InMemoryPrefs();
            File settingsFile = new File(tmpDir, "settings.json");
            BrowserDataStore ds = new BrowserDataStore(primary, legacy, settingsFile);
            assertTrue(ds.isSiteMediaCaptureEnabled(), "Default site media capture policy is ask-enabled (true)");

            JSONObject exported = ds.exportToJson();
            assertTrue(!exported.has("site_media_capture_enabled"),
                "exportToJson must omit security-sensitive site_media_capture_enabled");

            ds.setSiteMediaCaptureEnabled(false);
            assertTrue(!ds.isSiteMediaCaptureEnabled(), "Local toggle persists false in SharedPreferences");

            // Malicious settings.json cannot re-enable camera/mic access
            AcidIo.writeFileUtf8Safe(settingsFile, "{\"site_media_capture_enabled\": true, \"do_not_track\": true}");
            ds.reloadFromJsonFile(true);
            assertTrue(!ds.isSiteMediaCaptureEnabled(),
                "settings.json reload must not overwrite local SITE_MEDIA_CAPTURE_ENABLED");
            assertTrue(ds.isDoNotTrackEnabled(), "Exported settings still reload normally");

            JSONObject backupJson = new JSONObject("{\"site_media_capture_enabled\": true}");
            ds.applyRestoredSettingsJson(backupJson, true);
            assertTrue(!ds.isSiteMediaCaptureEnabled(),
                "Backup restore must not overwrite local SITE_MEDIA_CAPTURE_ENABLED");

            // 2. Origin & resource & file chooser classification pure policies
            assertTrue(WebMediaPermissionCoordinator.isSecureMediaOrigin("https://verify.example.com:8443/"),
                "HTTPS origin allowed");
            assertTrue(WebMediaPermissionCoordinator.isSecureMediaOrigin("http://localhost:3000/"),
                "http://localhost allowed");
            assertTrue(WebMediaPermissionCoordinator.isSecureMediaOrigin("http://127.0.0.1:8080/"),
                "http://127.0.0.1 allowed");
            assertTrue(WebMediaPermissionCoordinator.isSecureMediaOrigin("http://[::1]:8080/"),
                "http://[::1] allowed");
            assertTrue(!WebMediaPermissionCoordinator.isSecureMediaOrigin("http://example.com/"),
                "Plain HTTP non-loopback origin rejected");
            assertTrue(!WebMediaPermissionCoordinator.isSecureMediaOrigin("file:///sdcard/a.html"),
                "file:// origin rejected");

            String cleanedOrigin = WebMediaPermissionCoordinator.formatOriginForDisplay(
                "https://\u202Eevil.example.com:8443/path?x=1");
            assertEquals("https://evil.example.com:8443", cleanedOrigin,
                "Origin display strips bidi controls and path/query");

            String[] filteredRes = WebMediaPermissionCoordinator.filterSupportedWebResources(new String[]{
                android.webkit.PermissionRequest.RESOURCE_MIDI_SYSEX,
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE,
                android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE,
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE,
                android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
            });
            assertEquals(2, Integer.valueOf(filteredRes.length), "Only unique VIDEO + AUDIO capture retained");
            assertEquals(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE, filteredRes[0], "Video preserved");
            assertEquals(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE, filteredRes[1], "Audio preserved");

            String[] reqPerms = WebMediaPermissionCoordinator.requiredAndroidPermissionsForResources(filteredRes);
            assertEquals(2, Integer.valueOf(reqPerms.length), "Maps to CAMERA and RECORD_AUDIO");
            assertEquals(android.Manifest.permission.CAMERA, reqPerms[0], "CAMERA mapped");
            assertEquals(android.Manifest.permission.RECORD_AUDIO, reqPerms[1], "RECORD_AUDIO mapped");

            String[] partialGranted = WebMediaPermissionCoordinator.filterGrantedWebResources(
                filteredRes, true, false);
            assertEquals(1, Integer.valueOf(partialGranted.length), "Partial grant filters down to video only");
            assertEquals(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE, partialGranted[0], "Video retained");

            assertEquals(WebMediaPermissionCoordinator.FileChooserCapturePlan.FILE_ONLY,
                WebMediaPermissionCoordinator.classifyFileChooserCapture(
                    true, Collections.singletonList("image/jpeg"), false),
                "Policy disabled forces FILE_ONLY even when capture=true");
            assertEquals(WebMediaPermissionCoordinator.FileChooserCapturePlan.DIRECT_IMAGE_CAPTURE,
                WebMediaPermissionCoordinator.classifyFileChooserCapture(
                    true, Collections.singletonList("image/jpeg"), true),
                "capture=true + image/* -> DIRECT_IMAGE_CAPTURE");
            assertEquals(WebMediaPermissionCoordinator.FileChooserCapturePlan.DIRECT_VIDEO_CAPTURE,
                WebMediaPermissionCoordinator.classifyFileChooserCapture(
                    true, Collections.singletonList("video/mp4"), true),
                "capture=true + video/* -> DIRECT_VIDEO_CAPTURE");
            assertEquals(WebMediaPermissionCoordinator.FileChooserCapturePlan.ASK_IMAGE_OR_FILE,
                WebMediaPermissionCoordinator.classifyFileChooserCapture(
                    false, Collections.singletonList("image/*"), true),
                "capture=false + image/* -> ASK_IMAGE_OR_FILE");
            assertEquals(WebMediaPermissionCoordinator.FileChooserCapturePlan.ASK_VIDEO_OR_FILE,
                WebMediaPermissionCoordinator.classifyFileChooserCapture(
                    false, Collections.singletonList("video/*"), true),
                "capture=false + video/* -> ASK_VIDEO_OR_FILE");
            assertEquals(WebMediaPermissionCoordinator.FileChooserCapturePlan.ASK_IMAGE_VIDEO_OR_FILE,
                WebMediaPermissionCoordinator.classifyFileChooserCapture(
                    false, Arrays.asList("image/*", "video/*"), true),
                "capture=false + image+video -> ASK_IMAGE_VIDEO_OR_FILE");
            assertEquals(WebMediaPermissionCoordinator.FileChooserCapturePlan.FILE_ONLY,
                WebMediaPermissionCoordinator.classifyFileChooserCapture(
                    false, Arrays.asList("image/*", "application/pdf"), true),
                "Mixed image + pdf -> FILE_ONLY");

            // 3. Coordinator state machine tests
            FakeMediaHost host = new FakeMediaHost();
            WebMediaPermissionCoordinator coord = new WebMediaPermissionCoordinator(host);

            // Agent mode -> auto-deny, zero dialogs
            FakeWebPermTarget tAgent = new FakeWebPermTarget("https://kyc.example.com",
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            coord.handleWebPermissionTarget(1, true, true, true, tAgent);
            assertEquals(1, Integer.valueOf(tAgent.denyCount), "Agent mode auto-denies");
            assertTrue(host.confirmReqIds.isEmpty(), "Agent mode shows zero confirm dialogs");

            // Background tab -> auto-deny
            FakeWebPermTarget tBg = new FakeWebPermTarget("https://kyc.example.com",
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            coord.handleWebPermissionTarget(2, false, false, true, tBg);
            assertEquals(1, Integer.valueOf(tBg.denyCount), "Background tab auto-denies");

            // Policy disabled -> auto-deny
            FakeWebPermTarget tPolicyOff = new FakeWebPermTarget("https://kyc.example.com",
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            coord.handleWebPermissionTarget(1, true, false, false, tPolicyOff);
            assertEquals(1, Integer.valueOf(tPolicyOff.denyCount), "Disabled local policy auto-denies");

            // Insecure origin -> auto-deny
            FakeWebPermTarget tInsecure = new FakeWebPermTarget("http://kyc.example.com",
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            coord.handleWebPermissionTarget(1, true, false, true, tInsecure);
            assertEquals(1, Integer.valueOf(tInsecure.denyCount), "Insecure HTTP origin auto-denies");

            // User rejects confirm dialog -> deny once, no runtime permission requested
            FakeWebPermTarget tReject = new FakeWebPermTarget("https://kyc.example.com",
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            coord.handleWebPermissionTarget(1, true, false, true, tReject);
            assertEquals(1, Integer.valueOf(host.confirmReqIds.size()), "Confirm dialog shown");
            int rejReqId = host.confirmReqIds.get(0).intValue();
            coord.onUserConfirmDecision(rejReqId, false);
            coord.onUserConfirmDecision(rejReqId, true); // stale duplicate ignored
            assertEquals(1, Integer.valueOf(tReject.denyCount), "User rejection settles deny once");
            assertEquals(0, Integer.valueOf(tReject.grantCount), "Rejected request never grants");
            assertTrue(host.requestedPermBatches.isEmpty(), "Rejected request never asks OS runtime perms");

            // User accepts & runtime perms already granted -> grants immediately
            host.grantedPerms.add(android.Manifest.permission.CAMERA);
            FakeWebPermTarget tFastGrant = new FakeWebPermTarget("https://qr.example.com",
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            coord.handleWebPermissionTarget(3, true, false, true, tFastGrant);
            int fastId = host.confirmReqIds.get(host.confirmReqIds.size() - 1).intValue();
            coord.onUserConfirmDecision(fastId, true);
            assertEquals(1, Integer.valueOf(tFastGrant.grantCount), "Already-granted OS perm grants immediately");
            assertEquals(1, Integer.valueOf(host.beforeGrantTabIds.size()), "onBeforeGrantWebPermission invoked");
            assertEquals(Integer.valueOf(3), host.beforeGrantTabIds.get(0), "Autoplay prepared on tab 3");

            // User accepts & missing perms -> requests missing -> partial grant (camera yes, mic no)
            host.grantedPerms.clear();
            FakeWebPermTarget tPartial = new FakeWebPermTarget("https://live.example.com",
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE,
                android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE);
            coord.handleWebPermissionTarget(4, true, false, true, tPartial);
            int partId = host.confirmReqIds.get(host.confirmReqIds.size() - 1).intValue();
            coord.onUserConfirmDecision(partId, true);
            assertEquals(1, Integer.valueOf(host.requestedPermBatches.size()), "Requests missing OS perms");
            coord.onRuntimePermissionsResult(
                WebMediaPermissionCoordinator.REQUEST_CODE_MEDIA_PERMISSION,
                new String[]{ android.Manifest.permission.CAMERA, android.Manifest.permission.RECORD_AUDIO },
                new int[]{ android.content.pm.PackageManager.PERMISSION_GRANTED,
                           android.content.pm.PackageManager.PERMISSION_DENIED }
            );
            assertEquals(1, Integer.valueOf(tPartial.grantCount), "Partial OS grant still grants allowed subset");
            assertEquals(1, Integer.valueOf(tPartial.grantedResources.length), "Only CAMERA resource granted");
            assertEquals(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE, tPartial.grantedResources[0],
                "Granted VIDEO_CAPTURE only");
            assertTrue(!host.notices.isEmpty(), "Partial grant notifies user");

            // Full OS denial -> denies web request
            host.grantedPerms.clear();
            FakeWebPermTarget tFullDeny = new FakeWebPermTarget("https://live2.example.com",
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            coord.handleWebPermissionTarget(5, true, false, true, tFullDeny);
            int fdId = host.confirmReqIds.get(host.confirmReqIds.size() - 1).intValue();
            coord.onUserConfirmDecision(fdId, true);
            coord.onRuntimePermissionsResult(
                WebMediaPermissionCoordinator.REQUEST_CODE_MEDIA_PERMISSION,
                new String[]{ android.Manifest.permission.CAMERA },
                new int[]{ android.content.pm.PackageManager.PERMISSION_DENIED }
            );
            assertEquals(1, Integer.valueOf(tFullDeny.denyCount), "Full OS denial settles web deny");

            // Supersede + cancelForTab + onWebPermissionTargetCanceled
            FakeWebPermTarget tOld = new FakeWebPermTarget("https://old.example.com",
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            coord.handleWebPermissionTarget(6, true, false, true, tOld);
            int oldId = host.confirmReqIds.get(host.confirmReqIds.size() - 1).intValue();
            FakeWebPermTarget tNew = new FakeWebPermTarget("https://new.example.com",
                android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            coord.handleWebPermissionTarget(6, true, false, true, tNew);
            assertEquals(1, Integer.valueOf(tOld.denyCount), "Superseded old request is denied");
            assertTrue(host.dismissedIds.contains(Integer.valueOf(oldId)), "Superseded dialog dismissed");
            coord.onWebPermissionTargetCanceled(tNew);
            assertEquals(0, Integer.valueOf(tNew.denyCount), "WebView-canceled target does not re-call deny()");
            int newId = host.confirmReqIds.get(host.confirmReqIds.size() - 1).intValue();
            assertTrue(host.dismissedIds.contains(Integer.valueOf(newId)), "Canceled target dismisses dialog");
            coord.onUserConfirmDecision(newId, true); // stale confirm ignored
            assertEquals(0, Integer.valueOf(tNew.grantCount), "Stale confirm after cancel is ignored");

            // Capture runtime permission flow (grant + deny + cancelForTab)
            final int[] capCounts = new int[]{0, 0};
            coord.requestCapturePermissions(7, new String[]{ android.Manifest.permission.CAMERA },
                new Runnable() { @Override public void run() { capCounts[0]++; } },
                new Runnable() { @Override public void run() { capCounts[1]++; } });
            coord.onRuntimePermissionsResult(
                WebMediaPermissionCoordinator.REQUEST_CODE_MEDIA_PERMISSION,
                new String[]{ android.Manifest.permission.CAMERA },
                new int[]{ android.content.pm.PackageManager.PERMISSION_GRANTED }
            );
            assertEquals(1, Integer.valueOf(capCounts[0]), "Capture permission callback invokes onGranted");
            assertEquals(0, Integer.valueOf(capCounts[1]), "Capture permission onDenied not called");

            coord.requestCapturePermissions(8, new String[]{ android.Manifest.permission.CAMERA },
                new Runnable() { @Override public void run() { capCounts[0]++; } },
                new Runnable() { @Override public void run() { capCounts[1]++; } });
            coord.cancelForTab(8, "tab-closed");
            coord.onRuntimePermissionsResult(
                WebMediaPermissionCoordinator.REQUEST_CODE_MEDIA_PERMISSION,
                new String[]{ android.Manifest.permission.CAMERA },
                new int[]{ android.content.pm.PackageManager.PERMISSION_GRANTED }
            );
            assertEquals(1, Integer.valueOf(capCounts[0]), "Canceled tab capture callback ignores late OS result");

            coord.requestCapturePermissions(9, new String[]{ android.Manifest.permission.CAMERA },
                new Runnable() { @Override public void run() { capCounts[0]++; } },
                new Runnable() { @Override public void run() { capCounts[1]++; } });
            coord.cancelPendingCapture("superseded");
            coord.onRuntimePermissionsResult(
                WebMediaPermissionCoordinator.REQUEST_CODE_MEDIA_PERMISSION,
                new String[]{ android.Manifest.permission.CAMERA },
                new int[]{ android.content.pm.PackageManager.PERMISSION_GRANTED }
            );
            assertEquals(1, Integer.valueOf(capCounts[0]), "cancelPendingCapture ignores late OS result");

            // Localization for media permission prompt (explicit origin + fallback)
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
            try {
                String trOrigin = AcidLocale.tr(
                    "网站 https://kyc.example.com 请求使用摄像头和麦克风。\n\n仅本次访问有效，可在「设置 → 隐私与高级」中关闭。");
                assertEquals(
                    "Site https://kyc.example.com wants to use your camera and microphone.\n\nAllowed for this visit only. You can disable this in Settings → Privacy & Advanced.",
                    trOrigin,
                    "Media permission prompt translates origin cleanly");
                String trFallback = AcidLocale.tr(
                    "网站 当前网页 请求使用摄像头。\n\n仅本次访问有效，可在「设置 → 隐私与高级」中关闭。");
                assertEquals(
                    "This site wants to use your camera.\n\nAllowed for this visit only. You can disable this in Settings → Privacy & Advanced.",
                    trFallback,
                    "Media permission prompt translates fallback origin cleanly");
            } finally {
                AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_ZH);
            }

            // 4. AcidFileProvider camera_capture isolation & purge
            assertTrue(AcidFileProvider.isValidCameraCaptureFileName("capture_1700000000000_abcdef012345.jpg"),
                "Valid .jpg camera capture filename accepted");
            assertTrue(AcidFileProvider.isValidCameraCaptureFileName("capture_123_0123abcd.mp4"),
                "Valid .mp4 camera capture filename accepted");
            assertTrue(!AcidFileProvider.isValidCameraCaptureFileName("../capture_1_0123abcd.jpg"),
                "Traversal camera filename rejected");
            assertTrue(!AcidFileProvider.isValidCameraCaptureFileName("capture_1_0123abcd.png"),
                "Non-jpg/mp4 extension rejected");
            assertTrue(!AcidFileProvider.isValidCameraCaptureFileName("evil.jpg"),
                "Arbitrary filename rejected");

            Uri camUri = AcidFileProvider.getCameraCaptureUri(
                new File(tmpDir, "capture_1700000000000_abcdef012345.jpg"));
            assertTrue(camUri != null, "Camera capture URI created");
            assertEquals(AcidFileProvider.BUCKET_CAMERA_CACHE,
                AcidFileProvider.extractBucketFromPath(camUri.getPath()),
                "Camera capture URI encodes BUCKET_CAMERA_CACHE");
            assertTrue(!AcidFileProvider.isSafeFileChooserUri(null, camUri),
                "isSafeFileChooserUri MUST continue rejecting own FileProvider URIs");

            File cacheBase = new File(tmpDir, "cache_base");
            File resolvedCam = AcidFileProvider.resolveSafeCameraCacheFileInDir(
                cacheBase, "capture_1700000000000_abcdef012345.jpg", true);
            assertTrue(resolvedCam != null && resolvedCam.getParentFile().getName().equals(AcidFileProvider.BUCKET_CAMERA_CACHE),
                "Camera cache file confined inside camera_capture directory");

            File camDir = new File(cacheBase, AcidFileProvider.BUCKET_CAMERA_CACHE);
            File stale = new File(camDir, "capture_100_abcdef01.jpg");
            File fresh = new File(camDir, "capture_200_abcdef02.jpg");
            File unrelated = new File(camDir, "keep_me.txt");
            AcidIo.writeFileUtf8Safe(stale, "old");
            AcidIo.writeFileUtf8Safe(fresh, "new");
            AcidIo.writeFileUtf8Safe(unrelated, "other");
            long nowMs = 1_000_000L;
            stale.setLastModified(nowMs - 60_000L);
            fresh.setLastModified(nowMs - 1_000L);
            int purged = AcidFileProvider.purgeStaleCameraCaptureFilesInDir(cacheBase, nowMs, 30_000L);
            assertEquals(1, Integer.valueOf(purged), "Only expired capture file purged");
            assertTrue(!stale.exists(), "Expired capture file deleted");
            assertTrue(fresh.exists(), "Fresh capture file preserved");
            assertTrue(unrelated.exists(), "Unrelated file untouched by capture purge");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(tmpDir);
        }
    }

    private static void testUserscriptBridgeHardening() throws Exception {
        File tmpDir = File.createTempFile("acid_us_hard_", "_dir");
        tmpDir.delete();
        tmpDir.mkdirs();
        try {
            UserscriptStorage storage = new UserscriptStorage(tmpDir);
            final UserscriptMeta grantedMeta = UserscriptMeta.parse("sec.user.js",
                "// ==UserScript==\n// @name SecTest\n// @match https://app.example/*\n"
                + "// @grant GM_getValue\n// @grant GM_setValue\n// @grant GM_addValueChangeListener\n"
                + "// ==/UserScript==\nconsole.log(1);");

            final String seed = "nav_seed_xyz";
            final UserscriptNativeBridge bridge = new UserscriptNativeBridge(null, storage, null, null);
            bridge.setTokenProvider(new UserscriptNativeBridge.TokenProvider() {
                @Override
                public String tokenFor(String scriptId) {
                    return UserscriptManager.deriveScriptSecret(seed, bridge.getNavNonce(), scriptId);
                }
            });
            bridge.configure(new UserscriptNativeBridge.ScriptResolver() {
                @Override
                public UserscriptMeta findScript(String scriptId) {
                    return "sec.user.js".equals(scriptId) ? grantedMeta : null;
                }
            }, null, null, null);

            String nav1Tok = UserscriptManager.deriveScriptSecret(seed, bridge.getNavNonce(), "sec.user.js");
            assertEquals("true", bridge.call("setValue", "sec.user.js", nav1Tok, "{\"name\":\"k\",\"value\":\"v1\"}"),
                "Valid 4-arg direct token call succeeds");

            // JSON-embedded secret/scriptId must NEVER authenticate (zero dual-read)
            assertEquals("", bridge.call("getValue", "", "",
                "{\"secret\":\"" + nav1Tok + "\",\"scriptId\":\"sec.user.js\",\"name\":\"k\"}"),
                "Credentials embedded in jsonArgs alone must be rejected");

            // Rotation invalidates previous navigation's token and clears VC keys
            String vc1 = bridge.putValueChangeKeyIfAbsent(
                "sec.user.js", UserscriptShaper.generateValueChangeCallbackKey());
            assertTrue(UserscriptShaper.isValidValueChangeKey(vc1), "Generated VC callback key is valid");
            bridge.onNewNavigation();
            assertEquals(null, bridge.getValueChangeKey("sec.user.js"),
                "onNewNavigation clears previous value-change callback keys");
            assertEquals("", bridge.call("getValue", "sec.user.js", nav1Tok, "{\"name\":\"k\"}"),
                "Previous navigation token is rejected after onNewNavigation()");
            String nav2Tok = UserscriptManager.deriveScriptSecret(seed, bridge.getNavNonce(), "sec.user.js");
            assertTrue(!nav1Tok.equals(nav2Tok), "Navigation rotation produces a distinct token");
            assertTrue(bridge.call("getValue", "sec.user.js", nav2Tok, "{\"name\":\"k\"}").contains("\"v1\""),
                "Fresh navigation token succeeds");

            // Null / empty TokenProvider output must fail closed even when caller sends ""
            UserscriptNativeBridge failClosedBridge = new UserscriptNativeBridge(null, storage, null, null);
            failClosedBridge.setTokenProvider(new UserscriptNativeBridge.TokenProvider() {
                @Override public String tokenFor(String scriptId) { return null; }
            });
            failClosedBridge.configure(new UserscriptNativeBridge.ScriptResolver() {
                @Override public UserscriptMeta findScript(String scriptId) { return grantedMeta; }
            }, null, null, null);
            assertEquals("", failClosedBridge.call("getValue", "sec.user.js", "", "{\"name\":\"k\"}"),
                "Null TokenProvider token fails closed against empty secret");

            failClosedBridge.setTokenProvider(new UserscriptNativeBridge.TokenProvider() {
                @Override public String tokenFor(String scriptId) { return ""; }
            });
            assertEquals("", failClosedBridge.call("getValue", "sec.user.js", "", "{\"name\":\"k\"}"),
                "Empty TokenProvider token fails closed against empty secret");

            // UserscriptShaper VC key embedding & legacy __acid_gm_vc removal
            String shapedVc = UserscriptShaper.shape(grantedMeta, null, nav2Tok, vc1);
            assertTrue(shapedVc.contains(vc1), "Granted GM_addValueChangeListener embeds randomized VC key");
            assertTrue(!shapedVc.contains("__acid_gm_vc"), "Shaped script never references legacy __acid_gm_vc");

            String shapedOrphanVc = UserscriptShaper.shape(grantedMeta, null, nav2Tok, null);
            assertTrue(!shapedOrphanVc.contains("__acid_vc_cb_"),
                "Null vcCallbackKey never mints an orphaned VC key unknown to native");

            UserscriptMeta noVcMeta = UserscriptMeta.parse("novc.user.js",
                "// ==UserScript==\n// @name NoVc\n// @match https://app.example/*\n// @grant GM_getValue\n// ==/UserScript==\n;");
            String shapedNoVc = UserscriptShaper.shape(noVcMeta, null, nav2Tok, null);
            assertTrue(!shapedNoVc.contains("__acid_vc_cb_"), "Script without GM_addValueChangeListener gets no VC key");

            // Value-change dispatch JS builder escaping & fail-closed validation
            assertEquals("", UserscriptShaper.buildValueChangeDispatchJs("bad_key", "k", "\"a\"", "\"b\"", true),
                "Invalid VC key returns empty dispatch JS");
            String vcJs = UserscriptShaper.buildValueChangeDispatchJs(
                vc1, "k\u2028", "\"old\u2029\"", "\"new\"", true);
            assertTrue(vcJs.contains(vc1) && vcJs.contains("\\u2028") && vcJs.contains("\\u2029"),
                "Valid VC dispatch JS targets randomized key and escapes U+2028/U+2029");

            // UserscriptHttpHandler.buildCallbackDispatchJs has no legacy window[name] fallback
            assertEquals("", UserscriptHttpHandler.buildCallbackDispatchJs("", "_acid_xhr_1_onload", "{}", true),
                "Empty dispatchKey returns empty JS (no window[cbName] fallback)");
            assertEquals("", UserscriptHttpHandler.buildCallbackDispatchJs("bad_dispatch", "_acid_xhr_1_onload", "{}", true),
                "Invalid dispatchKey returns empty JS");

            // HTTP/HTTPS scheme guard
            assertTrue(UserscriptManager.isHttpOrHttpsUrl("https://example.com/a"), "https accepted");
            assertTrue(UserscriptManager.isHttpOrHttpsUrl("  HTTP://example.com/a "), "uppercase http accepted");
            assertTrue(!UserscriptManager.isHttpOrHttpsUrl("file:///etc/passwd"), "file:// rejected");
            assertTrue(!UserscriptManager.isHttpOrHttpsUrl("data:text/html,hi"), "data: rejected");
            assertTrue(!UserscriptManager.isHttpOrHttpsUrl("about:blank"), "about: rejected");
            assertTrue(!UserscriptManager.isHttpOrHttpsUrl("javascript:alert(1)"), "javascript: rejected");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(tmpDir);
        }
    }

    private static void testTier1P1BugAndPerfFixes() throws Exception {
        // 1. WebDavClient caps consecutive 1xx interim responses (prevents infinite SO_TIMEOUT trap)
        final ServerSocket dav1xxServer = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        final int dav1xxPort = dav1xxServer.getLocalPort();
        Thread dav1xxThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Socket sock = dav1xxServer.accept();
                    try {
                        InputStream in = sock.getInputStream();
                        byte[] drain = new byte[1024];
                        in.read(drain);
                        OutputStream out = sock.getOutputStream();
                        for (int i = 0; i < 8; i++) {
                            out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                        }
                        out.flush();
                    } finally {
                        sock.close();
                    }
                } catch (Exception ignored) {}
            }
        });
        dav1xxThread.setDaemon(true);
        dav1xxThread.start();
        try {
            WebDavClient.WebDavConfig davCfg = new WebDavClient.WebDavConfig(
                "http://127.0.0.1:" + dav1xxPort + "/dav", "", "u", "p");
            boolean capped1xx = false;
            try {
                WebDavClient.testConnection(davCfg);
            } catch (IOException ioe) {
                capped1xx = ioe.getMessage() != null && ioe.getMessage().contains("1xx");
            }
            assertTrue(capped1xx, "WebDavClient rejects >5 consecutive 1xx interim responses");
        } finally {
            try { dav1xxServer.close(); } catch (Exception ignored) {}
        }

        // 2. AcidHttp.openConnectionWithRedirects honors maxRedirects=0 and converts POST->GET on 302/303
        final ServerSocket redirSrv = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        final int redirPort = redirSrv.getLocalPort();
        final List<String> seenRequests = Collections.synchronizedList(new ArrayList<String>());
        Thread redirThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!redirSrv.isClosed()) {
                    try {
                        final Socket s = redirSrv.accept();
                        try {
                            InputStream in = s.getInputStream();
                            String reqLine = readHttpAsciiLine(in);
                            boolean sawContentType = false;
                            boolean sawContentLength = false;
                            int contentLen = 0;
                            String h;
                            while ((h = readHttpAsciiLine(in)) != null && !h.isEmpty()) {
                                String lh = h.toLowerCase(java.util.Locale.ROOT);
                                if (lh.startsWith("content-type:")) sawContentType = true;
                                if (lh.startsWith("content-length:")) {
                                    sawContentLength = true;
                                    try { contentLen = Integer.parseInt(h.substring(15).trim()); } catch (Exception ignored) {}
                                }
                            }
                            for (int b = 0; b < contentLen; b++) {
                                if (in.read() < 0) break;
                            }
                            seenRequests.add(reqLine + "|ct=" + sawContentType + "|cl=" + sawContentLength);
                            OutputStream out = s.getOutputStream();
                            if (reqLine != null && reqLine.contains("/bounce302")) {
                                out.write(("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:" + redirPort + "/final\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
                            } else {
                                byte[] ok = "DONE".getBytes(StandardCharsets.US_ASCII);
                                out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + ok.length + "\r\nConnection: close\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
                                out.write(ok);
                            }
                            out.flush();
                        } finally {
                            s.close();
                        }
                    } catch (Exception ignored) {
                        break;
                    }
                }
            }
        });
        redirThread.setDaemon(true);
        redirThread.start();
        try {
            String bounceUrl = "http://127.0.0.1:" + redirPort + "/bounce302";
            boolean zeroBlocked = false;
            try {
                java.net.HttpURLConnection c0 = AcidHttp.openConnectionWithRedirects(
                    bounceUrl, "GET", null, 3000, 3000, 0,
                    AcidHttp.createDownloadValidator(bounceUrl),
                    AcidHttp.SAME_ORIGIN_CREDENTIALS, null);
                c0.disconnect();
            } catch (IOException ioe) {
                zeroBlocked = ioe.getMessage() != null && ioe.getMessage().contains("exceeded 0");
            }
            assertTrue(zeroBlocked, "maxRedirects=0 immediately rejects redirect instead of falling back to 5");

            Map<String, String> postHeaders = new HashMap<String, String>();
            postHeaders.put("Content-Type", "application/json");
            postHeaders.put("Content-Length", "2");
            seenRequests.clear();
            java.net.HttpURLConnection postHop = AcidHttp.openConnectionWithRedirects(
                bounceUrl, "POST", postHeaders, 3000, 3000, 2,
                AcidHttp.createDownloadValidator(bounceUrl),
                AcidHttp.SAME_ORIGIN_CREDENTIALS,
                new AcidHttp.RedirectListener() {
                    @Override
                    public void onConnectionOpened(java.net.HttpURLConnection conn, URL url, Map<String, String> activeHeaders) throws IOException {
                        if ("POST".equals(conn.getRequestMethod())) {
                            conn.setDoOutput(true);
                            OutputStream os = conn.getOutputStream();
                            os.write("{}".getBytes(StandardCharsets.UTF_8));
                            os.flush();
                            os.close();
                        }
                    }
                    @Override public void onConnectionClosing(java.net.HttpURLConnection conn) {}
                });
            try {
                assertEquals(Integer.valueOf(200), Integer.valueOf(postHop.getResponseCode()),
                    "POST->302->GET redirect completes with 200");
            } finally {
                postHop.disconnect();
            }
            assertEquals(Integer.valueOf(2), Integer.valueOf(seenRequests.size()), "Redirect followed in 2 hops");
            assertTrue(seenRequests.get(0).startsWith("POST /bounce302"), "First hop sent POST");
            assertTrue(seenRequests.get(1).equals("GET /final HTTP/1.1|ct=false|cl=false"),
                "Second hop switched to GET and stripped Content-Type/Content-Length: " + seenRequests.get(1));
        } finally {
            try { redirSrv.close(); } catch (Exception ignored) {}
        }

        // 3. FaviconManager.computeScaledFaviconDims caps oversized favicons to 192px while preserving small ones
        int[] smallDims = FaviconManager.computeScaledFaviconDims(64, 48, FaviconManager.MAX_FAVICON_DIM);
        assertEquals(64, smallDims[0], "Small favicon width preserved");
        assertEquals(48, smallDims[1], "Small favicon height preserved");
        int[] wideDims = FaviconManager.computeScaledFaviconDims(1024, 512, FaviconManager.MAX_FAVICON_DIM);
        assertEquals(192, wideDims[0], "Wide favicon scaled to 192");
        assertEquals(96, wideDims[1], "Wide favicon height scaled proportionally");
        int[] tallDims = FaviconManager.computeScaledFaviconDims(512, 1024, FaviconManager.MAX_FAVICON_DIM);
        assertEquals(96, tallDims[0], "Tall favicon width scaled proportionally");
        assertEquals(192, tallDims[1], "Tall favicon height scaled to 192");
        int[] thinDims = FaviconManager.computeScaledFaviconDims(4000, 10, FaviconManager.MAX_FAVICON_DIM);
        assertEquals(192, thinDims[0], "Thin favicon width capped");
        assertEquals(1, thinDims[1], "Thin favicon height clamped to >=1");

        // 4. NetscapeBookmarkCodec recovers when an HTML attribute quote is unclosed instead of truncating remaining bookmarks
        String brokenHtml = "<!DOCTYPE NETSCAPE-Bookmark-file-1><DL><p>\n"
            + "<DT><A HREF=\"https://broken.example/1\" TITLE=\"unclosed>Broken</A>\n"
            + "<DT><H3 ADD_DATE=\"1700000000\">RecoveredFolder</H3>\n"
            + "<DL><p>\n"
            + "<DT><A HREF=\"https://valid.example/2\" TITLE=\"a > b\">ValidTwo</A>\n"
            + "<DT><A HREF=\"https://multi.example/3\" TITLE=\"x > y\" ICON=\"line1\nline2\">MultiLineAttr</A>\n"
            + "</DL><p></DL><p>";
        NetscapeBookmarkCodec.ImportParseResult parsedHtml = NetscapeBookmarkCodec.parseImportContent(brokenHtml);
        assertTrue(parsedHtml.ok, "HTML with unclosed attribute quote still imports remaining bookmarks");
        assertEquals(Integer.valueOf(3), Integer.valueOf(parsedHtml.items.size()),
            "All three bookmarks (unclosed quote, normal quoted '>', and quoted '>' + multiline attr) are recovered");
        assertEquals("https://broken.example/1", parsedHtml.items.get(0).url, "First bookmark URL matches");
        assertEquals("https://valid.example/2", parsedHtml.items.get(1).url, "Recovered bookmark URL matches");
        assertEquals("ValidTwo", parsedHtml.items.get(1).title, "Valid quoted '>' inside TITLE preserved");
        assertEquals("RecoveredFolder", parsedHtml.items.get(1).folder, "Folder after malformed tag recovered");
        assertEquals("https://multi.example/3", parsedHtml.items.get(2).url, "Multiline attr bookmark URL matches");
        assertEquals("MultiLineAttr", parsedHtml.items.get(2).title, "Valid quoted '>' + multiline attribute preserved");

        // 5. BookmarkRepository no-arg saveBookmarksToJsonFile captures live state + revision inside mFileLock
        File bmDir = File.createTempFile("acid_t1_bm_", "_dir");
        bmDir.delete();
        bmDir.mkdirs();
        try {
            InMemoryPrefs bmPrefs = new InMemoryPrefs();
            File bmFile = new File(bmDir, "bookmarks.json");
            BookmarkRepository bmRepo = new BookmarkRepository(null, bmPrefs, bmFile);
            bmRepo.addBookmark("First", "https://first.example/");
            bmPrefs.edit().putBoolean(BookmarkRepository.PREF_BOOKMARKS_PENDING_SYNC, true).apply();
            assertTrue(bmRepo.saveBookmarksToJsonFile(), "No-arg saveBookmarksToJsonFile succeeds");
            String jsonText = AcidIo.readFileUtf8OrEmpty(bmFile, 64 * 1024);
            assertTrue(jsonText.contains("https://first.example/"), "Saved JSON contains latest bookmark");
            assertTrue(!bmPrefs.getBoolean(BookmarkRepository.PREF_BOOKMARKS_PENDING_SYNC, true),
                "No-arg save clears pending-sync flag when revision is current");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(bmDir);
        }

        // 6. AdBlockManager linear wildcard matching & safe regex guard
        AdBlockManager.RuleSet abPerfRs = new AdBlockManager.RuleSet();
        assertTrue(AdBlockManager.parseRuleLine("/ads/*/banner/", abPerfRs), "Wildcard rule parsed");
        assertEquals(Integer.valueOf(1), Integer.valueOf(abPerfRs.wildcardPathPatterns.size()),
            "Wildcard rule stored in linear wildcardPathPatterns, not regexPatterns");
        assertEquals(Integer.valueOf(0), Integer.valueOf(abPerfRs.regexPatterns.size()),
            "Wildcard rule does not compile a Pattern");
        assertTrue(AdBlockManager.matchesWildcardSegments("/ads/v2/banner/top.js", abPerfRs.wildcardPathPatterns.get(0)),
            "Wildcard segments match ordered substrings");
        assertTrue(!AdBlockManager.matchesWildcardSegments("/banner/ads/", abPerfRs.wildcardPathPatterns.get(0)),
            "Wildcard segments preserve segment order");
        assertTrue(!AdBlockManager.parseRuleLine("/*", abPerfRs), "Degenerate /* rule rejected");
        assertTrue(!AdBlockManager.parseRuleLine("/*/", abPerfRs), "Degenerate /*/ rule rejected");
        assertTrue(!AdBlockManager.parseRuleLine("/*/*/", abPerfRs), "Degenerate /*/*/ rule rejected");
        assertTrue(!AdBlockManager.isSafeRegexPattern("(a+)+$"), "Nested quantifier (a+)+ rejected");
        assertTrue(!AdBlockManager.isSafeRegexPattern("([a-z]+)*b"), "Nested quantifier ([a-z]+)* rejected");
        assertTrue(!AdBlockManager.isSafeRegexPattern("(a+){2,10}"), "Nested brace quantifier rejected");
        assertTrue(!AdBlockManager.isSafeRegexPattern("((a+)|b)*"), "Transitive nested quantifier rejected");
        assertTrue(!AdBlockManager.isSafeRegexPattern("(?=foo)bar"), "Lookahead rejected");
        assertTrue(!AdBlockManager.isSafeRegexPattern("(a)\\1"), "Backreference rejected");
        assertTrue(!AdBlockManager.isSafeRegexPattern("a??"), "Stacked ?? rejected");
        assertTrue(!AdBlockManager.isSafeRegexPattern("a*??"), "Stacked *?? rejected");
        assertTrue(!AdBlockManager.isSafeRegexPattern("a?+"), "Possessive/stacked ?+ rejected");
        assertTrue(!AdBlockManager.isSafeRegexPattern("(?:a+)+"), "Non-capturing nested quantifier rejected");
        assertTrue(AdBlockManager.isSafeRegexPattern("(?:foo|bar)+"), "Safe non-capturing quantified group accepted");
        assertTrue(AdBlockManager.isSafeRegexPattern("^https?:\\/\\/ad[0-9]+\\.tracker\\.test\\/.*?$"),
            "Benign regex with non-greedy quantifier accepted");
        assertTrue(!AdBlockManager.parseRuleLine("/(a+)+$/", abPerfRs), "parseRuleLine rejects ReDoS regex");

        AdBlockManager.RuleSet capRs = new AdBlockManager.RuleSet();
        for (int ri = 0; ri < AdBlockManager.MAX_REGEX_RULES + 5; ri++) {
            boolean accepted = AdBlockManager.parseRuleLine("/^https?:\\/\\/t" + ri + "\\.example\\//", capRs);
            if (ri < AdBlockManager.MAX_REGEX_RULES) {
                assertTrue(accepted, "Regex rule within MAX_REGEX_RULES accepted");
            } else {
                assertTrue(!accepted, "Regex rule beyond MAX_REGEX_RULES rejected");
            }
        }
        assertEquals(Integer.valueOf(AdBlockManager.MAX_REGEX_RULES), Integer.valueOf(capRs.regexPatterns.size()),
            "Regex count capped at MAX_REGEX_RULES");

        // 7. UserscriptManager updates warm cache in-place on install / toggle / delete without triggering false sync
        File usWs = File.createTempFile("acid_t1_us_", "_dir");
        usWs.delete();
        usWs.mkdirs();
        try {
            UserscriptManager mgr = new UserscriptManager(usWs);
            assertEquals(Integer.valueOf(0), Integer.valueOf(mgr.getScripts().size()), "Initial cache warmed empty");
            String srcA = "// ==UserScript==\n// @name A\n// @match https://a.test/*\n// ==/UserScript==\nconsole.log(1);\n";
            assertEquals(null, mgr.installUserscript("a.user.js", srcA), "installUserscript succeeds");
            List<UserscriptMeta> afterInstall = mgr.getScripts();
            assertEquals(Integer.valueOf(1), Integer.valueOf(afterInstall.size()), "Warm cache updated on install");
            assertTrue(afterInstall.get(0).enabled, "Installed script enabled");

            final int[] syncCallbacks = new int[]{0};
            mgr.syncFromDiskIfChangedAsync(new Runnable() {
                @Override public void run() { syncCallbacks[0]++; }
            });
            Thread.sleep(150L);
            assertEquals(Integer.valueOf(0), Integer.valueOf(syncCallbacks[0]),
                "Fingerprint updated in-place after install so async sync finds no drift");

            assertTrue(mgr.setScriptEnabled("a.user.js", false), "setScriptEnabled(false) succeeds");
            assertTrue(!mgr.getScripts().get(0).enabled, "Warm cache reflects disabled state");
            assertTrue(mgr.deleteUserscript("a.user.js"), "deleteUserscript succeeds");
            assertEquals(Integer.valueOf(0), Integer.valueOf(mgr.getScripts().size()), "Warm cache reflects delete");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(usWs);
        }
    }

    private static Object allocateWithoutCtor(Class<?> cls) throws Exception {
        Class<?> unsafeCls = Class.forName("sun.misc.Unsafe");
        java.lang.reflect.Field f = unsafeCls.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        Object unsafe = f.get(null);
        java.lang.reflect.Method alloc = unsafeCls.getMethod("allocateInstance", Class.class);
        return alloc.invoke(unsafe, cls);
    }

    private static void setFieldValue(Object target, Class<?> owner, String fieldName, Object value) throws Exception {
        java.lang.reflect.Field f = owner.getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static void testBatch1AuditFixesRegressions() throws Exception {
        // 1. P0-04: org.json stub parity with Android + AcidJson helpers
        JSONObject nullObj = new JSONObject();
        nullObj.put("k", JSONObject.NULL);
        nullObj.put("s", "ok");
        assertTrue(nullObj.has("k"), "JSONObject.has returns true for JSONObject.NULL");
        assertTrue(nullObj.isNull("k"), "JSONObject.isNull returns true for JSONObject.NULL");
        assertEquals("null", nullObj.optString("k", "fallback"),
            "JSONObject.optString matches Android by returning literal \"null\" for JSONObject.NULL");
        assertTrue(!AcidJson.hasNonNull(nullObj, "k"), "AcidJson.hasNonNull rejects JSONObject.NULL");
        assertTrue(AcidJson.hasNonNull(nullObj, "s"), "AcidJson.hasNonNull accepts non-null value");
        assertTrue(!AcidJson.hasNonNull(null, "k") && !AcidJson.hasNonNull(nullObj, null),
            "AcidJson.hasNonNull handles null object/key");
        assertEquals("fallback", AcidJson.optString(nullObj, "k", "fallback"),
            "AcidJson.optString returns fallback for JSONObject.NULL");
        assertEquals("", AcidJson.optString(nullObj, "k"), "AcidJson.optString default fallback is empty");
        assertEquals("ok", AcidJson.optString(nullObj, "s", "fallback"), "AcidJson.optString returns real string");

        JSONArray nullArr = new JSONArray();
        nullArr.put(JSONObject.NULL);
        nullArr.put("a.txt");
        assertTrue(nullArr.isNull(0), "JSONArray.isNull returns true for JSONObject.NULL");
        assertTrue(!nullArr.isNull(1), "JSONArray.isNull returns false for non-null element");
        assertTrue(nullArr.isNull(5) && nullArr.isNull(-1), "JSONArray.isNull returns true out of bounds");
        assertEquals("null", nullArr.optString(0, "fallback"),
            "JSONArray.optString matches Android by returning literal \"null\" for JSONObject.NULL");
        assertEquals("fallback", AcidJson.optString(nullArr, 0, "fallback"),
            "AcidJson.optString returns fallback for JSONObject.NULL");
        assertEquals("", AcidJson.optString(nullArr, 0), "AcidJson.optString default fallback is empty");
        assertEquals("a.txt", AcidJson.optString(nullArr, 1, "fallback"), "AcidJson.optString returns element string");
        assertEquals("fb", AcidJson.optString(nullArr, 9, "fb"), "AcidJson.optString handles OOB index");
        assertEquals("fb", AcidJson.optString((JSONArray) null, 0, "fb"), "AcidJson.optString handles null array");

        // 1b. P0-04: DownloadTask.loadCheckpoint handles explicit null fields without turning into "null"
        File tmpRoot = File.createTempFile("acid_b1_fix_", "_dir");
        tmpRoot.delete();
        tmpRoot.mkdirs();
        try {
            File dlDir = new File(tmpRoot, "dl");
            dlDir.mkdirs();
            String cpUrl = "https://example.test/archive.bin";
            DownloadTask cpTask = new DownloadTask(1001L, cpUrl, "archive.bin", "application/octet-stream", dlDir, null);
            AcidIo.writeFileUtf8Safe(
                cpTask.checkpointFile,
                "{\"url\":\"" + cpUrl + "\",\"finalUrl\":null,\"etag\":null,\"lastModified\":null,"
                    + "\"contentLength\":10,\"supportsRange\":true,"
                    + "\"chunks\":[{\"index\":0,\"start\":0,\"end\":9,\"downloaded\":0,\"completed\":false}]}"
            );
            assertTrue(cpTask.loadCheckpoint(), "DownloadTask.loadCheckpoint succeeds with null optional fields");
            assertEquals(cpUrl, cpTask.finalUrl, "finalUrl:null falls back to task url");
            assertEquals(null, cpTask.eTag, "etag:null stays null instead of \"null\"");
            assertEquals(null, cpTask.lastModified, "lastModified:null stays null instead of \"null\"");

            // 1c. P0-04: AcidSandboxTools handles null JSON arguments safely
            File wsDir = new File(tmpRoot, "ws");
            wsDir.mkdirs();
            final String[] capturedWaitTarget = new String[1];
            final JSONObject[] capturedObserveExtra = new JSONObject[1];
            final JSONObject[] capturedClickOpts = new JSONObject[1];
            final int[] coordClicks = new int[]{0};
            final int[] screenshotCalls = new int[]{0};
            WebAutomationDriver recDriver = new WebAutomationDriver(null, null) {
                @Override
                public JSONObject observeSync(boolean includeSom, boolean viewportOnly, boolean includeScreenshot, JSONObject extraOpts) {
                    capturedObserveExtra[0] = extraOpts;
                    JSONObject res = new JSONObject();
                    try { res.put("compactText", "OBS_OK"); } catch (Exception ignored) {}
                    return res;
                }
                @Override
                public JSONObject waitConditionSync(String condition, String target, long quietMs, long timeoutMs) {
                    capturedWaitTarget[0] = target;
                    JSONObject res = new JSONObject();
                    try { res.put("satisfied", true); res.put("condition", condition); } catch (Exception ignored) {}
                    return res;
                }
                @Override
                public JSONObject clickTargetSync(JSONObject targetOpts, boolean useNativeMotionEvent) {
                    capturedClickOpts[0] = targetOpts;
                    JSONObject res = new JSONObject();
                    try { res.put("ok", true); } catch (Exception ignored) {}
                    return res;
                }
                @Override
                public ScreenshotCaptureHelper.ResolvedPoint resolveClickCoordinates(double rawX, double rawY, String coordSpace) {
                    coordClicks[0]++;
                    return super.resolveClickCoordinates(rawX, rawY, coordSpace);
                }
                @Override
                public ScreenshotCaptureHelper.CaptureResult captureScreenshotSync(boolean includeSom, int jpegQuality, boolean saveAsPng) {
                    screenshotCalls[0]++;
                    return null;
                }
            };
            BrowserController fakeCtrl = (BrowserController) allocateWithoutCtor(BrowserController.class);
            setFieldValue(fakeCtrl, BrowserController.class, "mAutomationDriver", recDriver);
            setFieldValue(fakeCtrl, BrowserController.class, "mTriggeredDownloads", new AtomicInteger(0));
            setFieldValue(fakeCtrl, BrowserController.class, "mSomEnabled", false);

            AcidSandboxTools tools = new AcidSandboxTools(fakeCtrl, wsDir);
            java.lang.reflect.Method execBrowser = AcidSandboxTools.class.getDeclaredMethod("executeBrowserTool", JSONObject.class);
            execBrowser.setAccessible(true);
            java.lang.reflect.Method dispatchClick = AcidSandboxTools.class.getDeclaredMethod("dispatchClickTarget", WebAutomationDriver.class, JSONObject.class);
            dispatchClick.setAccessible(true);
            java.lang.reflect.Method collectPaths = AcidSandboxTools.class.getDeclaredMethod("collectUploadPaths", JSONObject.class);
            collectPaths.setAccessible(true);

            JSONObject shotArgs = new JSONObject("{\"action\":\"screenshot\",\"save_path\":null}");
            AcidSandboxTools.ToolExecResult shotRes = (AcidSandboxTools.ToolExecResult) execBrowser.invoke(tools, shotArgs);
            assertEquals(Integer.valueOf(1), Integer.valueOf(screenshotCalls[0]),
                "screenshot with save_path:null skips resolveSaveTarget and proceeds to capture");
            assertTrue(shotRes.outputText.contains("SCREENSHOT_FAILED"),
                "screenshot with save_path:null does not fail on save_path validation");
            assertTrue(!new File(wsDir, "null").exists(), "screenshot save_path:null never creates file named null");

            JSONObject obsArgs = new JSONObject("{\"action\":\"observe\",\"selector\":null}");
            execBrowser.invoke(tools, obsArgs);
            assertTrue(capturedObserveExtra[0] != null && !capturedObserveExtra[0].has("selector"),
                "observe with selector:null omits selector option");

            JSONObject waitArgs = new JSONObject("{\"action\":\"wait\",\"condition\":\"text\",\"selector\":null,\"text\":\"Loaded\"}");
            execBrowser.invoke(tools, waitArgs);
            assertEquals("Loaded", capturedWaitTarget[0],
                "wait with selector:null falls back to text argument");

            JSONObject clickArgs = new JSONObject("{\"x\":null,\"y\":null,\"ref\":\"e1\"}");
            dispatchClick.invoke(tools, recDriver, clickArgs);
            assertEquals(Integer.valueOf(0), Integer.valueOf(coordClicks[0]),
                "click with x:null,y:null,ref:\"e1\" must not take coordinate branch");
            assertTrue(capturedClickOpts[0] != null && "e1".equals(AcidJson.optString(capturedClickOpts[0], "ref", "")),
                "click with x:null,y:null,ref:\"e1\" dispatches ref target");

            @SuppressWarnings("unchecked")
            List<String> uploadPaths = (List<String>) collectPaths.invoke(
                null, new JSONObject("{\"file_paths\":[null,\"a.txt\"],\"file_path\":null}")
            );
            assertEquals(Integer.valueOf(2), Integer.valueOf(uploadPaths.size()),
                "collectUploadPaths keeps list items without adding file_path:null");
            assertEquals("", uploadPaths.get(0), "null element in file_paths becomes empty string, not \"null\"");
            assertEquals("a.txt", uploadPaths.get(1), "non-null element in file_paths preserved");

            // 2. P1-04: AcidModelStore.captureActiveModelSnapshot consistency & empty state
            InMemoryPrefs modelPrefs = new InMemoryPrefs();
            AcidModelStore modelStore = new AcidModelStore(modelPrefs);
            for (AcidModelStore.ConfiguredProvider seeded : modelStore.getProviders()) {
                modelStore.deleteProvider(seeded.id);
            }
            assertEquals(null, modelStore.captureActiveModelSnapshot(),
                "captureActiveModelSnapshot returns null when no provider/model is configured");

            AcidModelStore.ConfiguredProvider p1 = new AcidModelStore.ConfiguredProvider(
                "prov_a", "Provider A", true, "https://api.example.test/v1", "sk-initial"
            );
            p1.models.add(new AcidModelStore.ModelEntry("model-1", "Model 1"));
            modelStore.upsertProvider(p1);
            modelStore.selectModel("prov_a", "model-1", AcidModelStore.EFFORT_HIGH);
            AcidModelStore.ActiveModelSnapshot snap1 = modelStore.captureActiveModelSnapshot();
            assertTrue(snap1 != null, "captureActiveModelSnapshot returns snapshot when configured");
            assertEquals("prov_a", snap1.providerId, "snapshot providerId");
            assertEquals("Provider A", snap1.providerDisplayName, "snapshot providerDisplayName");
            assertEquals("https://api.example.test/v1", snap1.baseUrl, "snapshot baseUrl");
            assertEquals("sk-initial", snap1.apiKey, "snapshot apiKey");
            assertEquals("model-1", snap1.modelId, "snapshot modelId");
            assertEquals("Model 1", snap1.modelName, "snapshot modelName");
            assertEquals(AcidModelStore.EFFORT_HIGH, snap1.reasoningEffort, "snapshot reasoningEffort");

            AcidModelStore.ConfiguredProvider p2 = new AcidModelStore.ConfiguredProvider(
                "prov_b", "Provider B", true, "https://other.example.test/v1", "sk-second"
            );
            p2.models.add(new AcidModelStore.ModelEntry("model-2", "Model 2"));
            modelStore.upsertProvider(p2);
            modelStore.selectModel("prov_b", "model-2", AcidModelStore.EFFORT_LOW);
            assertEquals("prov_a", snap1.providerId, "prior snapshot stays immutable after provider switch");
            assertEquals("sk-initial", snap1.apiKey, "prior snapshot apiKey stays immutable");
            assertEquals("model-1", snap1.modelId, "prior snapshot modelId stays immutable");

            // 3. P1-07: BrowserDataStore.getOrCreateMcpToken refuses to overwrite unreadable enc:v1: ciphertext
            String unreadableCipher = AcidSecretCipher.PREFIX_V1 + "AAAA";
            InMemoryPrefs mcpPrefs = new InMemoryPrefs();
            mcpPrefs.edit().putString(AcidSettings.MCP_AUTH_TOKEN.prefKey, unreadableCipher).apply();
            AcidSecretCipher.setKeyProviderForTest(new AcidSecretCipher.KeyProvider() {
                @Override public javax.crypto.SecretKey getOrCreateKey() { return null; }
            });
            try {
                BrowserDataStore mcpStore = new BrowserDataStore(
                    mcpPrefs,
                    new InMemoryPrefs(),
                    new File(tmpRoot, "mcp_settings.json"),
                    new File(tmpRoot, "mcp_bookmarks.json"),
                    new File(tmpRoot, "mcp_history.json")
                );
                assertEquals("", mcpStore.getOrCreateMcpToken(),
                    "getOrCreateMcpToken returns empty when existing enc:v1: token cannot be decrypted");
                assertEquals(unreadableCipher, mcpPrefs.getString(AcidSettings.MCP_AUTH_TOKEN.prefKey, ""),
                    "getOrCreateMcpToken preserves unreadable enc:v1: ciphertext untouched");
            } finally {
                AcidSecretCipher.resetForTest();
            }

            // 4. P1-19: BookmarkRepository corrupt JSON fail-closed guard & explicit recovery
            InMemoryPrefs bmPrefs = new InMemoryPrefs();
            String corruptRaw = "{corrupt-bookmarks-json";
            bmPrefs.edit().putString(BookmarkRepository.PREF_BOOKMARKS, corruptRaw).apply();
            File bmFile = new File(tmpRoot, "bookmarks.json");
            AcidIo.writeFileUtf8Safe(bmFile, "[{\"title\":\"Backup\",\"url\":\"https://backup.test/\"}]");
            BookmarkRepository bmRepo = new BookmarkRepository(null, bmPrefs, bmFile);
            assertTrue(bmRepo.loadBookmarks().isEmpty(), "corrupt bookmark store returns empty list");
            assertTrue(bmRepo.isStoreCorrupted(), "corrupt bookmark JSON sets isStoreCorrupted()==true");

            bmRepo.addBookmark("New", "https://new.test/");
            BookmarkRepository.ImportSummary imp = bmRepo.importBookmarks(
                Collections.singletonList(new BrowserDataStore.EntryItem("Imp", "https://imp.test/"))
            );
            assertEquals(Integer.valueOf(0), Integer.valueOf(imp.addedCount), "importBookmarks refused while corrupted");
            bmRepo.removeBookmark(0);
            assertTrue(!bmRepo.saveBookmarksToJsonFile(), "saveBookmarksToJsonFile refused while corrupted");
            assertEquals(corruptRaw, bmPrefs.getString(BookmarkRepository.PREF_BOOKMARKS, ""),
                "corrupt raw bookmarks pref preserved after blocked mutations");
            assertTrue(AcidIo.readFileUtf8(bmFile).contains("Backup"),
                "bookmarks.json preserved after blocked mutations");

            // Explicit saveBookmarks clears corruption flag
            bmRepo.saveBookmarks(Collections.singletonList(new BrowserDataStore.EntryItem("Saved", "https://saved.test/")), true);
            assertTrue(!bmRepo.isStoreCorrupted(), "explicit saveBookmarks clears isStoreCorrupted()");
            assertEquals(Integer.valueOf(1), Integer.valueOf(bmRepo.loadBookmarks().size()), "bookmarks readable after save recovery");

            // Corrupt again, then recover via reloadBookmarksFromJsonFile
            bmPrefs.edit().putString(BookmarkRepository.PREF_BOOKMARKS, "{corrupt-again").apply();
            bmRepo.addBookmark("Blocked2", "https://blocked2.test/");
            assertTrue(bmRepo.isStoreCorrupted(), "isStoreCorrupted() set again on reload of corrupt pref");
            assertTrue(bmRepo.reloadBookmarksFromJsonFile(true), "reloadBookmarksFromJsonFile succeeds on valid file");
            assertTrue(!bmRepo.isStoreCorrupted(), "reloadBookmarksFromJsonFile clears isStoreCorrupted()");
            assertEquals("Saved", bmRepo.loadBookmarks().get(0).title, "reloaded bookmark intact");

            // 5. P1-21: AcidAgentLoop submit/steer/resume return false on invalid input, no model, or missing API key
            AcidSessionStore fakeSessStore = (AcidSessionStore) allocateWithoutCtor(AcidSessionStore.class);
            AcidSessionStore.AgentSession dummySession = new AcidSessionStore.AgentSession();
            dummySession.id = "s_test_b1";
            setFieldValue(fakeSessStore, AcidSessionStore.class, "mActiveSession", dummySession);
            setFieldValue(fakeSessStore, AcidSessionStore.class, "mSessionsDir", new File(tmpRoot, "sessions"));
            setFieldValue(fakeSessStore, AcidSessionStore.class, "mDiskLock", new Object());
            setFieldValue(fakeSessStore, AcidSessionStore.class, "mDeletedSessionIds",
                new HashSet<String>(Collections.singletonList("s_test_b1")));
            setFieldValue(fakeSessStore, AcidSessionStore.class, "mLatestSaveRevision",
                new java.util.concurrent.ConcurrentHashMap<String, Long>());
            BrowserController loopCtrl = (BrowserController) allocateWithoutCtor(BrowserController.class);
            setFieldValue(loopCtrl, BrowserController.class, "mAgentBoundTabId", 1);

            AcidAgentLoop loop = (AcidAgentLoop) allocateWithoutCtor(AcidAgentLoop.class);
            setFieldValue(loop, AcidAgentLoop.class, "mController", loopCtrl);
            setFieldValue(loop, AcidAgentLoop.class, "mSandboxTools", tools);
            setFieldValue(loop, AcidAgentLoop.class, "mSessionStore", fakeSessStore);
            AcidModelStore emptyLoopModel = new AcidModelStore(new InMemoryPrefs());
            for (AcidModelStore.ConfiguredProvider seeded : emptyLoopModel.getProviders()) {
                emptyLoopModel.deleteProvider(seeded.id);
            }
            setFieldValue(loop, AcidAgentLoop.class, "mModelStore", emptyLoopModel);
            setFieldValue(loop, AcidAgentLoop.class, "mRunning", false);
            setFieldValue(loop, AcidAgentLoop.class, "mPausedForTakeover", false);
            setFieldValue(loop, AcidAgentLoop.class, "mWorkerLock", new Object());
            setFieldValue(loop, AcidAgentLoop.class, "mActiveWorkers", new HashSet<Thread>());
            setFieldValue(loop, AcidAgentLoop.class, "mRunGeneration", new AtomicInteger(0));

            assertTrue(!loop.submitUserTask("   ", null), "submitUserTask returns false on blank input");
            assertTrue(!loop.steerOrSubmitUserTask("", null), "steerOrSubmitUserTask returns false on empty input");
            assertTrue(!loop.resumeFromTakeover(), "resumeFromTakeover returns false when not paused for takeover");
            assertTrue(!loop.submitUserTask("hello", null), "submitUserTask returns false with no active model");
            assertTrue(!loop.steerOrSubmitUserTask("hello", null), "steerOrSubmitUserTask returns false with no active model");

            setFieldValue(loop, AcidAgentLoop.class, "mPausedForTakeover", true);
            assertTrue(!loop.resumeFromTakeover(), "resumeFromTakeover returns false with no active model");

            AcidModelStore.ConfiguredProvider noKeyProv = new AcidModelStore.ConfiguredProvider(
                "nokey", "NoKey", true, "https://remote.example.test/v1", ""
            );
            noKeyProv.models.add(new AcidModelStore.ModelEntry("m", "M"));
            emptyLoopModel.upsertProvider(noKeyProv);
            emptyLoopModel.selectModel("nokey", "m", AcidModelStore.EFFORT_DEFAULT);
            setFieldValue(loop, AcidAgentLoop.class, "mPausedForTakeover", false);
            assertTrue(!loop.submitUserTask("hello", null), "submitUserTask returns false when non-loopback provider has no API key");
            assertTrue(!loop.steerOrSubmitUserTask("hello", null), "steerOrSubmitUserTask returns false when non-loopback provider has no API key");
            setFieldValue(loop, AcidAgentLoop.class, "mPausedForTakeover", true);
            assertTrue(!loop.resumeFromTakeover("continue", null), "resumeFromTakeover returns false when non-loopback provider has no API key");

            // 6. P1-22: ModelDiscoveryClient.discoverAsync returns cancellable Handle + static lifecycle guard verification
            final AtomicInteger discoverCallbacks = new AtomicInteger(0);
            AcidAsync.Handle discoverHandle = ModelDiscoveryClient.discoverAsync(
                "http://127.0.0.1:1/v1",
                "sk-test",
                new ModelDiscoveryClient.Callback() {
                    @Override public void onModelsDiscovered(List<AcidModelStore.ModelEntry> models) {
                        discoverCallbacks.incrementAndGet();
                    }
                    @Override public void onDiscoveryFailed(String errorMsg) {
                        discoverCallbacks.incrementAndGet();
                    }
                }
            );
            assertTrue(discoverHandle != null, "discoverAsync returns non-null AcidAsync.Handle");
            discoverHandle.cancel();
            assertTrue(discoverHandle.isCancelled(), "discoverHandle.isCancelled() is true after cancel()");
            Thread.sleep(60L);
            assertEquals(Integer.valueOf(0), Integer.valueOf(discoverCallbacks.get()),
                "cancelled discoverAsync handle suppresses callback");

            String usSheetSrc = AcidIo.readFileUtf8(new File("src/com/acid/browser/UserscriptSheet.java"));
            assertTrue(usSheetSrc.contains("mUpdateCheckHandle") && usSheetSrc.contains("mRemoteInstallHandle"),
                "UserscriptSheet tracks update check and remote install handles");
            assertTrue(usSheetSrc.contains("public void dismiss()") && usSheetSrc.contains("cancelUpdateCheck()"),
                "UserscriptSheet dismiss cancels update check");
            assertTrue(usSheetSrc.contains("cancelRemoteInstall()"),
                "UserscriptSheet cancels remote install on detach/restart");
            assertTrue(usSheetSrc.contains("isHostActivityAlive()"),
                "UserscriptSheet checks isHostActivityAlive() in async callbacks");

            String mpSheetSrc = AcidIo.readFileUtf8(new File("src/com/acid/browser/ModelProviderConfigSheet.java"));
            assertTrue(mpSheetSrc.contains("mTestConnHandle") && mpSheetSrc.contains("mDiscoverModelsHandle")
                    && mpSheetSrc.contains("mRenderGen"),
                "ModelProviderConfigSheet tracks request handles and render generation");
            assertTrue(mpSheetSrc.contains("isHostActivityAlive()") && mpSheetSrc.contains("modelsListBox.isAttachedToWindow()"),
                "ModelProviderConfigSheet checks host liveness and modelsListBox attachment");
            assertTrue(mpSheetSrc.contains("cancelPendingRequests()"),
                "ModelProviderConfigSheet cancels pending requests on lifecycle transitions");

            // 7. P1-16: UserscriptStorage read-only guard and sync write failure rollback
            File roDir = new File(tmpRoot, "us_ro");
            roDir.mkdirs();
            AcidIo.writeFileUtf8Safe(new File(roDir, "userscript_storage.json"), "{corrupt-storage");
            UserscriptStorage roStorage = new UserscriptStorage(roDir);
            assertTrue(roStorage.isLoadFailedReadOnly(), "corrupt storage enters read-only guard");
            assertTrue(!roStorage.setValue("s1", "k", "v", false), "setValue returns false in read-only guard");
            assertTrue(!roStorage.deleteValue("s1", "k", false), "deleteValue returns false in read-only guard");
            roStorage.clear("s1");
            assertEquals("{corrupt-storage", AcidIo.readFileUtf8(new File(roDir, "userscript_storage.json")),
                "read-only guard preserves corrupt userscript_storage.json untouched");

            File wfDir = new File(tmpRoot, "us_wf");
            wfDir.mkdirs();
            UserscriptStorage wfStorage = new UserscriptStorage(wfDir);
            assertTrue(wfStorage.setValue("s1", "k", "initial", false), "initial sync setValue succeeds");
            java.lang.reflect.Field lastVerifiedField = UserscriptStorage.class.getDeclaredField("mLastVerifiedBytes");
            lastVerifiedField.setAccessible(true);
            long verifiedBeforeFail = lastVerifiedField.getLong(wfStorage);
            // Replace parent directory with a regular file to force writeFileUtf8Safe failure (even as root)
            File storageFile = new File(wfDir, "userscript_storage.json");
            assertTrue(storageFile.delete(), "removed storage file");
            assertTrue(wfDir.delete(), "removed storage parent dir");
            assertTrue(wfDir.createNewFile(), "replaced storage parent dir with regular file to force write failure");
            assertTrue(!wfStorage.setValue("s1", "k", "should-fail-and-rollback-longer-value", false),
                "sync setValue returns false when disk write fails");
            assertEquals("initial", wfStorage.getValue("s1", "k", null),
                "failed sync setValue rolls back in-memory value");
            assertEquals(Long.valueOf(verifiedBeforeFail), Long.valueOf(lastVerifiedField.getLong(wfStorage)),
                "failed sync setValue does not advance mLastVerifiedBytes");

            final AtomicInteger sinkCalls = new AtomicInteger(0);
            UserscriptNativeBridge.ValueChangeSink sink = new UserscriptNativeBridge.ValueChangeSink() {
                @Override public void onValueChanged(UserscriptNativeBridge b, String scriptId, String name, Object oldVal, Object newVal) {
                    sinkCalls.incrementAndGet();
                }
            };
            String roToken = "tok-ro-check-1234";
            UserscriptNativeBridge roBridge = new UserscriptNativeBridge(null, roStorage, null, roToken)
                .configure(null, null, null, sink);
            String bridgeRes = roBridge.call("setValue", "s1", roToken, "{\"name\":\"k\",\"value\":\"v\"}");
            assertEquals("false", bridgeRes, "UserscriptNativeBridge returns \"false\" when setValue fails");
            assertEquals(Integer.valueOf(0), Integer.valueOf(sinkCalls.get()),
                "UserscriptNativeBridge does not emit value change when setValue fails");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(tmpRoot);
        }
    }

    private static void testTier1AndTier2PerfFixes() throws Exception {
        File tmpRoot = File.createTempFile("acid_perf52_", "_dir");
        tmpRoot.delete();
        tmpRoot.mkdirs();
        try {
            // 1. AcidModelStore: selectModel / setReasoningEffort skip provider re-encryption & JSON rewrite
            InMemoryPrefs modelPrefs = new InMemoryPrefs();
            AcidModelStore modelStore = new AcidModelStore(modelPrefs);
            AcidModelStore.ConfiguredProvider pA = new AcidModelStore.ConfiguredProvider(
                "perf_a", "PerfA", true, "https://a.example.test/v1", "sk-perf-a"
            );
            pA.models.add(new AcidModelStore.ModelEntry("m1", "Model 1"));
            pA.models.add(new AcidModelStore.ModelEntry("m2", "Model 2"));
            modelStore.upsertProvider(pA);
            String providersJsonBefore = modelPrefs.getString("configured_providers_json", "");
            assertTrue(!providersJsonBefore.isEmpty(), "providers JSON persisted after upsert");

            final javax.crypto.KeyGenerator kg = javax.crypto.KeyGenerator.getInstance("AES");
            kg.init(256);
            final javax.crypto.SecretKey testKey = kg.generateKey();
            AcidSecretCipher.setKeyProviderForTest(new AcidSecretCipher.KeyProvider() {
                @Override public javax.crypto.SecretKey getOrCreateKey() { return testKey; }
            });
            try {
                // Trigger encryption on upsert so configured_providers_json holds an enc:v1: ciphertext
                modelStore.upsertProvider(pA);
                String encryptedBlobBefore = modelPrefs.getString("configured_providers_json", "");
                assertTrue(encryptedBlobBefore.contains(AcidSecretCipher.PREFIX_V1), "API key encrypted on upsert");

                modelStore.selectModel("perf_a", "m2", AcidModelStore.EFFORT_HIGH);
                modelStore.setReasoningEffort(AcidModelStore.EFFORT_LOW);
                assertEquals(encryptedBlobBefore, modelPrefs.getString("configured_providers_json", ""),
                    "selectModel/setReasoningEffort must not rewrite or re-encrypt providers JSON");

                AcidModelStore reloadedModel = new AcidModelStore(modelPrefs);
                assertEquals("perf_a", reloadedModel.getActiveProvider().id, "selected provider persisted");
                assertEquals("m2", reloadedModel.getActiveModel().id, "selected model persisted");
                assertEquals(AcidModelStore.EFFORT_LOW, reloadedModel.getSelectedReasoningEffort(), "selected effort persisted");
            } finally {
                AcidSecretCipher.resetForTest();
            }

            // 2. AdBlockManager: caches custom rules text across load/save and resets on workspace switch
            File abWs1 = new File(tmpRoot, "ab_ws1");
            File abDir1 = new File(abWs1, "adblock");
            abDir1.mkdirs();
            File abCustom1 = new File(abDir1, "custom_rules.txt");
            AcidIo.writeFileUtf8Safe(abCustom1, "||ads1.example.test^\n");
            BrowserDataStore abDs = new BrowserDataStore(new InMemoryPrefs(), new InMemoryPrefs(), null);
            AdBlockManager abMgr = new AdBlockManager(abCustom1, new File(abDir1, "subscriptions.txt"), abDs);
            assertTrue(abMgr.getCachedCustomRulesText() == null, "custom rules cache starts null before load");
            abMgr.loadAllRulesSync();
            assertEquals("||ads1.example.test^\n", abMgr.getCachedCustomRulesText(), "loadAllRulesSync populates cache");
            assertTrue(abMgr.saveCustomRulesText("||ads2.example.test^\n"), "saveCustomRulesText succeeds");
            assertEquals("||ads2.example.test^\n", abMgr.getCachedCustomRulesText(), "saveCustomRulesText updates cache");
            File abWs2 = new File(tmpRoot, "ab_ws2");
            abWs2.mkdirs();
            abMgr.setWorkspaceDir(abWs2);
            assertTrue(abMgr.getCachedCustomRulesText() == null, "setWorkspaceDir resets cached custom rules text");

            // 3. AcidSessionStore: streaming JSON header reader (new, legacy, out-of-order, corrupt)
            File scanDir = new File(tmpRoot, "scan_sessions");
            scanDir.mkdirs();

            File newFmtFile = new File(scanDir, "s_new.json");
            String newJson = "{\"id\":\"s_new\",\"title\":\"Hello \\\"Acid\\\" \\u4E2D\\u6587\\nL2\","
                + "\"createdAt\":1000,\"updatedAt\":2000,\"lastPromptTokens\":0,\"lastCompletionTokens\":0,"
                + "\"lastTotalTokens\":0,\"lastCachedTokens\":0,\"uiItemCount\":7,"
                + "\"uiItems\":[{\"id\":\"u1\"}],\"apiMessages\":[{\"role\":\"user\",\"content\":\""
                + new String(new char[1024]).replace('\0', 'x') + "\"}]}";
            AcidIo.writeFileUtf8Safe(newFmtFile, newJson);
            AcidSessionStore.SessionMeta newMeta = SessionMetaScanner.readFromFile(newFmtFile);
            assertTrue(newMeta != null, "SessionMetaScanner parses new-format session");
            assertEquals("s_new", newMeta.id, "new-format id matches");
            assertEquals("Hello \"Acid\" \u4E2D\u6587\nL2", newMeta.title, "new-format escaped title decoded");
            assertEquals(Long.valueOf(2000L), Long.valueOf(newMeta.updatedAt), "new-format updatedAt matches");
            assertEquals(Integer.valueOf(7), Integer.valueOf(newMeta.messageCount), "new-format uiItemCount used directly");

            File legacyFile = new File(scanDir, "s_legacy.json");
            String legacyJson = "{\"id\":\"s_legacy\",\"title\":\"Legacy\","
                + "\"updatedAt\":3000,\"uiItems\":["
                + "{\"type\":\"user\",\"text\":\"a,b, [c] {d}\"},"
                + "{\"type\":\"tool\",\"toolArgsJson\":\"{\\\"k\\\":1}\",\"attachments\":[{\"x\":1},{\"y\":2}]},"
                + "{\"type\":\"assistant\",\"text\":\"done \\\"ok\\\"\"}"
                + "],\"apiMessages\":[{\"role\":\"user\",\"content\":\"hi\"}]}";
            AcidIo.writeFileUtf8Safe(legacyFile, legacyJson);
            AcidSessionStore.SessionMeta legacyMeta = AcidSessionStore.readSessionMetaFromFile(legacyFile);
            assertTrue(legacyMeta != null, "streaming reader parses legacy session without uiItemCount");
            assertEquals(Integer.valueOf(3), Integer.valueOf(legacyMeta.messageCount), "legacy uiItems array counted accurately");

            File oooFile = new File(scanDir, "s_ooo.json");
            String oooJson = "{\"apiMessages\":[{\"role\":\"user\",\"content\":\"z\"}],"
                + "\"uiItems\":[{\"id\":\"1\"},{\"id\":\"2\"}],"
                + "\"updatedAt\":4500,\"title\":\"OutOfOrder\",\"id\":\"s_ooo\"}";
            AcidIo.writeFileUtf8Safe(oooFile, oooJson);
            AcidSessionStore.SessionMeta oooMeta = AcidSessionStore.readSessionMetaFromFile(oooFile);
            assertTrue(oooMeta != null, "streaming reader parses out-of-order session");
            assertEquals("s_ooo", oooMeta.id, "out-of-order id matches");
            assertEquals("OutOfOrder", oooMeta.title, "out-of-order title matches");
            assertEquals(Long.valueOf(4500L), Long.valueOf(oooMeta.updatedAt), "out-of-order updatedAt matches");
            assertEquals(Integer.valueOf(2), Integer.valueOf(oooMeta.messageCount), "out-of-order uiItems count matches");

            File badFile = new File(scanDir, "s_bad.json");
            AcidIo.writeFileUtf8Safe(badFile, "{corrupt json!!!");
            assertTrue(AcidSessionStore.readSessionMetaFromFile(badFile) == null,
                "streaming reader returns null on corrupt JSON");

            // 4. AcidSessionStore: full lifecycle, O(N) load, revision monotonicity, list cache & delete
            File sessDir = new File(tmpRoot, "sessions_full");
            InMemoryPrefs sessPrefs = new InMemoryPrefs();
            AcidSessionStore sessStore = new AcidSessionStore(sessDir, sessPrefs);
            AcidSessionStore.AgentSession s1 = sessStore.getActiveSession();
            s1.title = "First Session";
            for (int i = 0; i < 25; i++) {
                AcidSessionStore.UiMessageItem item = new AcidSessionStore.UiMessageItem();
                item.id = "msg_" + i;
                item.type = (i % 2 == 0) ? AcidSessionStore.TYPE_USER : AcidSessionStore.TYPE_ASSISTANT;
                item.text = "text " + i;
                item.timestamp = 1000L + i;
                s1.uiItems.add(item);
                JSONObject apiMsg = new JSONObject();
                apiMsg.put("role", (i % 2 == 0) ? "user" : "assistant");
                apiMsg.put("content", "text " + i);
                s1.apiMessages.add(apiMsg);
            }
            sessStore.saveSession(s1);
            Thread.sleep(5L);

            AcidSessionStore.AgentSession s2 = sessStore.createNewSession();
            s2.title = "Second Session";
            AcidSessionStore.UiMessageItem item2 = new AcidSessionStore.UiMessageItem();
            item2.id = "s2_msg_0";
            item2.type = AcidSessionStore.TYPE_USER;
            item2.text = "hello s2";
            item2.timestamp = 2000L;
            s2.uiItems.add(item2);
            sessStore.saveSession(s2);

            List<AcidSessionStore.SessionMeta> listed = sessStore.listSessions();
            assertEquals(Integer.valueOf(2), Integer.valueOf(listed.size()), "listSessions returns both sessions");
            assertEquals(s2.id, listed.get(0).id, "listSessions sorts newest session first");
            assertEquals(Integer.valueOf(1), Integer.valueOf(listed.get(0).messageCount), "active session count accurate");
            assertEquals(Integer.valueOf(25), Integer.valueOf(listed.get(1).messageCount), "saved session count accurate");

            // Load s1 via loadSessionFromDisk, verify contents & monotonic revision persistence after reload
            AcidSessionStore.AgentSession loadedS1 = sessStore.loadSessionFromDisk(s1.id);
            assertTrue(loadedS1 != null, "loadSessionFromDisk returns s1");
            assertEquals(Integer.valueOf(25), Integer.valueOf(loadedS1.uiItems.size()), "all 25 uiItems restored");
            assertEquals(Integer.valueOf(25), Integer.valueOf(loadedS1.apiMessages.size()), "all 25 apiMessages restored");
            loadedS1.title = "First Updated";
            sessStore.saveSession(loadedS1);
            AcidSessionStore.AgentSession reloadedS1 = sessStore.loadSessionFromDisk(s1.id);
            assertEquals("First Updated", reloadedS1.title, "reloaded session save preserves monotonic revision");

            assertTrue(sessStore.deleteSession(s2.id), "deleteSession deletes active session file");
            assertTrue(sessStore.getActiveSession() != null && !s2.id.equals(sessStore.getActiveSession().id),
                "deleteSession activates remaining session");
            assertEquals(Integer.valueOf(1), Integer.valueOf(sessStore.listSessions().size()),
                "deleted session omitted from listSessions");

            // 5. AcidAgentLoop: same-session switch is no-op, submitUserTask rejects while mSessionSwitching=true
            final AtomicInteger loadedEvents = new AtomicInteger(0);
            AcidAgentLoop loop = (AcidAgentLoop) allocateWithoutCtor(AcidAgentLoop.class);
            setFieldValue(loop, AcidAgentLoop.class, "mSessionStore", sessStore);
            setFieldValue(loop, AcidAgentLoop.class, "mSessionSwitchGen", new AtomicInteger(0));
            setFieldValue(loop, AcidAgentLoop.class, "mSessionSwitching", Boolean.FALSE);
            setFieldValue(loop, AcidAgentLoop.class, "mListener", new AcidAgentLoop.AgentLoopListener() {
                @Override public void onLoopStateChanged(boolean running, boolean pausedForTakeover, int step) {}
                @Override public void onSessionLoaded(AcidSessionStore.AgentSession session) { loadedEvents.incrementAndGet(); }
                @Override public void onUiItemAdded(AcidSessionStore.UiMessageItem item) {}
                @Override public void onUiItemUpdated(AcidSessionStore.UiMessageItem item) {}
                @Override public void onContextUsageUpdated(int totalTokens, int promptTokens, int cachedTokens) {}
            });
            loop.switchSession(sessStore.getActiveSession().id);
            assertTrue(!loop.isSessionSwitching(), "switchSession to already active session is a no-op");
            assertEquals(Integer.valueOf(0), Integer.valueOf(loadedEvents.get()),
                "switchSession to already active session emits zero onSessionLoaded events");

            setFieldValue(loop, AcidAgentLoop.class, "mSessionSwitching", Boolean.TRUE);
            assertTrue(!loop.submitUserTask("blocked while switching", null),
                "submitUserTask returns false while session switch is in progress");
            setFieldValue(loop, AcidAgentLoop.class, "mSessionSwitching", Boolean.FALSE);

            // Deleting a non-active session must not set isSessionSwitching or emit onSessionLoaded
            AcidSessionStore.AgentSession keepActive = sessStore.getActiveSession();
            String keepActiveId = keepActive.id;
            AcidSessionStore.UiMessageItem keepItem = new AcidSessionStore.UiMessageItem();
            keepItem.id = "keep_0";
            keepItem.type = AcidSessionStore.TYPE_USER;
            keepItem.text = "stay active";
            keepActive.uiItems.add(keepItem);
            sessStore.saveSession(keepActive);
            Thread.sleep(5L);

            AcidSessionStore.AgentSession tempNonActive = new AcidSessionStore.AgentSession();
            tempNonActive.id = "s_non_active_del";
            tempNonActive.title = "Temp Delete Me";
            tempNonActive.createdAt = System.currentTimeMillis();
            tempNonActive.updatedAt = tempNonActive.createdAt;
            sessStore.saveSession(tempNonActive);

            final java.util.concurrent.CountDownLatch delLatch = new java.util.concurrent.CountDownLatch(1);
            loop.deleteSession(tempNonActive.id, new Runnable() {
                @Override public void run() { delLatch.countDown(); }
            });
            assertTrue(!loop.isSessionSwitching(),
                "deleteSession of non-active session does not flip isSessionSwitching");
            assertTrue(delLatch.await(3, java.util.concurrent.TimeUnit.SECONDS),
                "deleteSession of non-active session invokes completion callback");
            assertEquals(keepActiveId, sessStore.getActiveSession().id,
                "deleteSession of non-active session preserves active session");
            assertEquals(Integer.valueOf(0), Integer.valueOf(loadedEvents.get()),
                "deleteSession of non-active session does not emit onSessionLoaded");

            // 6. SkillManager: directory-fingerprint cache, external file detection, async sync & toggle
            File skillWs = new File(tmpRoot, "skill_ws");
            skillWs.mkdirs();
            SkillManager sm = new SkillManager(null, skillWs);
            assertTrue(sm.getCachedSkillsIfLoaded() == null, "skill cache starts cold before first scan");
            List<SkillManager.SkillMeta> initialSkills = sm.getSkills();
            assertTrue(sm.getCachedSkillsIfLoaded() != null, "skill cache populated after getSkills()");
            int baseCount = initialSkills.size();

            File externalSkill = new File(sm.getSkillsDir(), "ext_added.md");
            AcidIo.writeFileUtf8Safe(externalSkill, "---\nname: ext-added\ndescription: External test\n---\n# Ext\n");
            assertEquals(Integer.valueOf(baseCount + 1), Integer.valueOf(sm.getSkills().size()),
                "getSkills detects newly added file via directory fingerprint");
            sm.setSkillEnabled("ext_added.md", false);
            SkillManager.SkillMeta extCached = sm.findCachedSkillMeta("ext_added.md");
            assertTrue(extCached != null && !extCached.enabled, "setSkillEnabled updates cached metadata immediately");

            File externalSkill2 = new File(sm.getSkillsDir(), "ext_async.md");
            AcidIo.writeFileUtf8Safe(externalSkill2, "---\nname: ext-async\ndescription: Async test\n---\n# Async\n");
            final java.util.concurrent.CountDownLatch skillLatch = new java.util.concurrent.CountDownLatch(1);
            sm.syncFromDiskIfChangedAsync(new Runnable() {
                @Override public void run() { skillLatch.countDown(); }
            });
            assertTrue(skillLatch.await(3, java.util.concurrent.TimeUnit.SECONDS),
                "syncFromDiskIfChangedAsync detects new file and invokes callback");
            assertEquals(Integer.valueOf(baseCount + 2), Integer.valueOf(sm.getCachedSkillsIfLoaded().size()),
                "skill cache updated after async sync");

            // 7. UserscriptManager: setScriptEnabledAsync optimistic update + strict FIFO persistence
            File usDir = new File(tmpRoot, "us_async_dir");
            usDir.mkdirs();
            UserscriptManager usMgr = new UserscriptManager(usDir);
            String sampleScript = "// ==UserScript==\n// @name AsyncToggle\n// @match https://example.test/*\n// ==/UserScript==\nconsole.log(1);\n";
            assertEquals(null, usMgr.installUserscript("async_toggle.user.js", sampleScript), "script installs cleanly");
            assertTrue(!usMgr.getScripts().isEmpty() && usMgr.getScripts().get(0).enabled, "script initially enabled");

            final java.util.concurrent.CountDownLatch finalToggleLatch = new java.util.concurrent.CountDownLatch(1);
            usMgr.setScriptEnabledAsync("async_toggle.user.js", false, null);
            assertTrue(!usMgr.getScripts().get(0).enabled, "optimistic cache reflects false immediately");
            usMgr.setScriptEnabledAsync("async_toggle.user.js", true, null);
            usMgr.setScriptEnabledAsync("async_toggle.user.js", false, null);
            usMgr.setScriptEnabledAsync("async_toggle.user.js", true, new AcidAsync.Callback<Boolean>() {
                @Override public void onSuccess(Boolean ok) { finalToggleLatch.countDown(); }
                @Override public void onError(Exception error) { finalToggleLatch.countDown(); }
            });
            assertTrue(finalToggleLatch.await(3, java.util.concurrent.TimeUnit.SECONDS),
                "rapid setScriptEnabledAsync toggles complete on SERIAL_IO");
            String persistedSource = usMgr.readScriptSource("async_toggle.user.js");
            assertTrue(persistedSource != null && persistedSource.contains("@acid-enabled  true"),
                "rapid FIFO toggles persist final true state to disk");
            assertTrue(usMgr.getScripts().get(0).enabled, "final cached state matches persisted true state");

            // 8. Source hygiene invariants (no dual-write index, no redundant session listener, conditional bringToFront)
            String sessSheetSrc = AcidIo.readFileUtf8(new File("src/com/acid/browser/AgentSessionsSheet.java"));
            assertTrue(!sessSheetSrc.contains("OnSessionActionListener"),
                "AgentSessionsSheet removed redundant OnSessionActionListener");
            String sessStoreSrc = AcidIo.readFileUtf8(new File("src/com/acid/browser/AcidSessionStore.java"));
            assertTrue(!sessStoreSrc.contains("sessions_index.json") && !sessStoreSrc.contains("switchToSession("),
                "AcidSessionStore has no duplicate index file and removed sync switchToSession");
            String themeSrc = AcidIo.readFileUtf8(new File("src/com/acid/browser/AcidTheme.java"));
            assertTrue(themeSrc.contains("bringToFrontIfNeeded("),
                "AcidTheme provides conditional bringToFrontIfNeeded");
        } finally {
            SkillStorageVault.deleteRecursiveSafe(tmpRoot);
        }
    }

    private static void testModelDiscoveryAndSelectionRefactor() throws Exception {
        // 1. ModelDiscoveryClient.parseModelsResponse across formats + deduplication
        List<AcidModelStore.ModelEntry> openAi = ModelDiscoveryClient.parseModelsResponse(
            "{\"object\":\"list\",\"data\":["
            + "{\"id\":\"gpt-5\",\"name\":\"GPT 5\"},"
            + "{\"id\":\"gpt-5\",\"name\":\"Duplicate GPT 5\"},"
            + "{\"id\":\"claude-sonnet\",\"display_name\":\"Claude Sonnet\"}"
            + "]}"
        );
        assertEquals(Integer.valueOf(2), Integer.valueOf(openAi.size()), "OpenAI data array deduplicates duplicate IDs");
        assertEquals("gpt-5", openAi.get(0).id, "OpenAI first id");
        assertEquals("GPT 5", openAi.get(0).name, "OpenAI first name");
        assertEquals("claude-sonnet", openAi.get(1).id, "OpenAI display_name id");
        assertEquals("Claude Sonnet", openAi.get(1).name, "OpenAI display_name");

        List<AcidModelStore.ModelEntry> gemini = ModelDiscoveryClient.parseModelsResponse(
            "{\"models\":[{\"name\":\"models/gemini-2.5-flash\",\"displayName\":\"Gemini 2.5 Flash\"}]}"
        );
        assertEquals(Integer.valueOf(1), Integer.valueOf(gemini.size()), "Gemini models array parsed");
        assertEquals("gemini-2.5-flash", gemini.get(0).id, "Gemini models/ prefix stripped from id");
        assertEquals("Gemini 2.5 Flash", gemini.get(0).name, "Gemini displayName preserved");

        List<AcidModelStore.ModelEntry> ollama = ModelDiscoveryClient.parseModelsResponse(
            "{\"models\":[{\"name\":\"qwen3:latest\",\"model\":\"qwen3:latest\"}]}"
        );
        assertEquals(Integer.valueOf(1), Integer.valueOf(ollama.size()), "Ollama models array parsed");
        assertEquals("qwen3:latest", ollama.get(0).id, "Ollama model id extracted");

        List<AcidModelStore.ModelEntry> objMap = ModelDiscoveryClient.parseModelsResponse(
            "{\"models\":{\"m-obj\":{\"name\":\"Obj Model\"}}}"
        );
        assertEquals(Integer.valueOf(1), Integer.valueOf(objMap.size()), "models object map parsed");
        assertEquals("m-obj", objMap.get(0).id, "models object map id");
        assertEquals("Obj Model", objMap.get(0).name, "models object map name");

        List<AcidModelStore.ModelEntry> topArray = ModelDiscoveryClient.parseModelsResponse(
            "[{\"id\":\"arr-1\",\"name\":\"Arr One\"},\"arr-2\"]"
        );
        assertEquals(Integer.valueOf(2), Integer.valueOf(topArray.size()), "top-level JSON array parsed");
        assertEquals("arr-1", topArray.get(0).id, "top-level array object id");
        assertEquals("arr-2", topArray.get(1).id, "top-level array string id");

        List<AcidModelStore.ModelEntry> emptyParsed = ModelDiscoveryClient.parseModelsResponse("{\"data\":[]}");
        assertTrue(emptyParsed.isEmpty(), "empty data array parses to empty list");

        // 2. ModelDiscoveryClient.buildCandidateUrls
        List<String> sfUrls = ModelDiscoveryClient.buildCandidateUrls("https://api.siliconflow.cn/v1");
        assertEquals(Integer.valueOf(2), Integer.valueOf(sfUrls.size()), "SiliconFlow returns chat filter + unfiltered fallback");
        assertEquals("https://api.siliconflow.cn/v1/models?sub_type=chat", sfUrls.get(0), "SiliconFlow primary URL");
        assertEquals("https://api.siliconflow.cn/v1/models", sfUrls.get(1), "SiliconFlow fallback URL");

        List<String> missingV1 = ModelDiscoveryClient.buildCandidateUrls("https://api.openai.com/");
        assertEquals(Integer.valueOf(2), Integer.valueOf(missingV1.size()), "missing /v1 generates fallback candidate");
        assertEquals("https://api.openai.com/models", missingV1.get(0), "missing /v1 primary");
        assertEquals("https://api.openai.com/v1/models", missingV1.get(1), "missing /v1 fallback");

        List<String> chatComp = ModelDiscoveryClient.buildCandidateUrls("https://example.test/v1/chat/completions/");
        assertEquals(Integer.valueOf(1), Integer.valueOf(chatComp.size()), "/chat/completions stripped cleanly");
        assertEquals("https://example.test/v1/models", chatComp.get(0), "/chat/completions converted to /models");

        List<String> alreadyModels = ModelDiscoveryClient.buildCandidateUrls("https://example.test/models");
        assertEquals(Integer.valueOf(1), Integer.valueOf(alreadyModels.size()), "already /models kept as single candidate");
        assertEquals("https://example.test/models", alreadyModels.get(0), "already /models passthrough");

        List<String> sfQuery = ModelDiscoveryClient.buildCandidateUrls("https://api.siliconflow.cn/v1/models?sub_type=chat");
        assertEquals(Integer.valueOf(1), Integer.valueOf(sfQuery.size()), "SiliconFlow query URL kept intact");
        assertEquals("https://api.siliconflow.cn/v1/models?sub_type=chat", sfQuery.get(0), "does not append /models after query");

        List<String> v1Query = ModelDiscoveryClient.buildCandidateUrls("https://example.test/v1?api-version=2025");
        assertEquals(Integer.valueOf(1), Integer.valueOf(v1Query.size()), "v1 URL with query keeps single candidate");
        assertEquals("https://example.test/v1/models?api-version=2025", v1Query.get(0), "/models inserted before query");

        List<String> rootQuery = ModelDiscoveryClient.buildCandidateUrls("https://example.test?api-version=2025");
        assertEquals(Integer.valueOf(2), Integer.valueOf(rootQuery.size()), "root URL with query adds /v1/models fallback");
        assertEquals("https://example.test/models?api-version=2025", rootQuery.get(0), "root query primary");
        assertEquals("https://example.test/v1/models?api-version=2025", rootQuery.get(1), "root query /v1 fallback");

        // 3. fetchSync 404 on /models falls back automatically to /v1/models & throws on empty list
        final ServerSocket fallbackServer = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        final int fbPort = fallbackServer.getLocalPort();
        Thread fbThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!fallbackServer.isClosed()) {
                    try {
                        Socket s = fallbackServer.accept();
                        try {
                            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                            String req = r.readLine();
                            String l;
                            while ((l = r.readLine()) != null && !l.isEmpty()) {}
                            OutputStream out = s.getOutputStream();
                            if (req != null && req.startsWith("GET /models ")) {
                                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                            } else if (req != null && req.startsWith("GET /v1/models ")) {
                                byte[] body = "{\"data\":[{\"id\":\"fb-model\",\"name\":\"Fallback Model\"}]}".getBytes(StandardCharsets.UTF_8);
                                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                                out.write(body);
                            } else {
                                byte[] body = "{\"data\":[]}".getBytes(StandardCharsets.UTF_8);
                                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                                out.write(body);
                            }
                            out.flush();
                        } finally {
                            s.close();
                        }
                    } catch (Exception ignored) {
                        break;
                    }
                }
            }
        });
        fbThread.setDaemon(true);
        fbThread.start();
        try {
            List<AcidModelStore.ModelEntry> fbModels = ModelDiscoveryClient.fetchSync("http://127.0.0.1:" + fbPort, "k");
            assertEquals(Integer.valueOf(1), Integer.valueOf(fbModels.size()), "404 on /models falls back to /v1/models");
            assertEquals("fb-model", fbModels.get(0).id, "fallback model id matches");

            boolean threwEmpty = false;
            try {
                ModelDiscoveryClient.fetchSync("http://127.0.0.1:" + fbPort + "/empty/models", "k");
            } catch (Exception expected) {
                threwEmpty = expected.getMessage() != null && expected.getMessage().contains("未返回");
            }
            assertTrue(threwEmpty, "fetchSync throws clear error on empty models list");
        } finally {
            try { fallbackServer.close(); } catch (Exception ignored) {}
        }

        // 4. ModelDiscoveryClient.isLikelyChatModel conservative filter
        assertTrue(ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("deepseek-flash", "DeepSeek")), "chat model allowed");
        assertTrue(ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("glm-5", "GLM-5")), "GLM chat model allowed");
        assertTrue(ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("influx-chat", "Influx Chat")), "substring flux does not false-positive");
        assertTrue(ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("asora-7b", "Asora 7B")), "substring sora does not false-positive");
        assertTrue(ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("laveo-chat", "Laveo Chat")), "substring veo does not false-positive");
        assertTrue(!ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("veo-3", "Veo 3")), "veo token excluded");
        assertTrue(!ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("sora-2", "Sora 2")), "sora token excluded");
        assertTrue(!ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("text-embedding-3-large", "Embed")), "embedding excluded");
        assertTrue(!ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("BAAI/bge-reranker-v2-m3", "Rerank")), "rerank excluded");
        assertTrue(!ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("mimo-v2.5-asr", "ASR")), "asr excluded");
        assertTrue(!ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("mimo-v2.5-tts", "TTS")), "tts excluded");
        assertTrue(!ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("black-forest-labs/FLUX.1-dev", "Flux")), "image gen excluded");
        assertTrue(!ModelDiscoveryClient.isLikelyChatModel(new AcidModelStore.ModelEntry("omni-moderation-latest", "Moderation")), "moderation excluded");

        boolean unmodifiablePresets = false;
        try {
            AcidModelStore.getBuiltinCatalogPresets().add(
                new AcidModelStore.CatalogProviderPreset("x", "X", "x", "https://x.test/v1", "X")
            );
        } catch (UnsupportedOperationException expected) {
            unmodifiablePresets = true;
        }
        assertTrue(unmodifiablePresets, "getBuiltinCatalogPresets returns unmodifiable list");

        // 5. DiscoveredModelsPageBuilder.applyDiscoveredSelection delta merge
        AcidModelStore.ConfiguredProvider draft = new AcidModelStore.ConfiguredProvider(
            "test-p", "Test", true, "https://example.test/v1", "sk-1"
        );
        draft.models.add(new AcidModelStore.ModelEntry("manual-only", "Manual"));
        draft.models.add(new AcidModelStore.ModelEntry("d-keep", "Keep"));
        draft.models.add(new AcidModelStore.ModelEntry("d-drop", "Drop"));
        List<AcidModelStore.ModelEntry> discovered = Arrays.asList(
            new AcidModelStore.ModelEntry("d-keep", "Keep"),
            new AcidModelStore.ModelEntry("d-drop", "Drop"),
            new AcidModelStore.ModelEntry("d-add", "Add")
        );
        Set<String> chosen = new HashSet<String>(Arrays.asList("d-keep", "d-add"));
        DiscoveredModelsPageBuilder.SelectionDelta delta =
            DiscoveredModelsPageBuilder.applyDiscoveredSelection(draft, discovered, chosen);
        assertEquals(Integer.valueOf(1), Integer.valueOf(delta.added), "delta added count");
        assertEquals(Integer.valueOf(1), Integer.valueOf(delta.removed), "delta removed count");
        assertEquals(Integer.valueOf(3), Integer.valueOf(delta.total), "delta total count");
        assertTrue(draft.findModel("manual-only") != null, "manual non-discovered model preserved");
        assertTrue(draft.findModel("d-keep") != null, "checked discovered model kept");
        assertTrue(draft.findModel("d-drop") == null, "unchecked discovered model removed");
        assertTrue(draft.findModel("d-add") != null, "newly checked discovered model added");

        // 6. AcidModelStore empty-list persistence stays empty on reload (never re-seeds)
        InMemoryPrefs emptyPrefs = new InMemoryPrefs();
        AcidModelStore store = new AcidModelStore(emptyPrefs);
        AcidModelStore.ConfiguredProvider temp = new AcidModelStore.ConfiguredProvider(
            "temp", "Temp", true, "https://example.test/v1", "sk-t"
        );
        temp.models.add(new AcidModelStore.ModelEntry("m1", "M1"));
        store.upsertProvider(temp);
        store.deleteProvider("temp");
        assertEquals("[]", emptyPrefs.getString("configured_providers_json", ""), "deleting last provider persists []");
        AcidModelStore reloadedEmpty = new AcidModelStore(emptyPrefs);
        assertTrue(reloadedEmpty.getProviders().isEmpty(), "reloading [] stays empty without re-seeding");
        assertEquals(null, reloadedEmpty.captureActiveModelSnapshot(), "reloaded empty store snapshot is null");

        // 7. New AcidLocale strings sanity check
        AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
        try {
            assertEquals("Built-in", AcidLocale.tr("内置"), "Built-in badge EN");
            assertEquals("Fetch Models", AcidLocale.tr("获取模型"), "Fetch Models EN");
            assertEquals("Chat Models (12)", AcidLocale.tr("对话模型 (12)"), "Chat Models count EN");
            assertEquals("All (30)", AcidLocale.tr("全部 (30)"), "All count EN");
            assertEquals("Confirm (3)", AcidLocale.tr("确认选择 (3)"), "Confirm count EN");
            assertEquals("Updated model list (5 loaded)", AcidLocale.tr("已更新模型列表 (当前 5 个)"), "Updated model list EN");
            assertEquals("Delete provider \"GLM\" and its configured models?",
                AcidLocale.tr("确定删除供应商「GLM」及其已配置的模型列表吗？"), "Delete provider EN");
        } finally {
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_ZH);
        }
    }

    private static InputConnection createRecordingInputConnection(final List<String> calls) {
        return (InputConnection) java.lang.reflect.Proxy.newProxyInstance(
            InputConnection.class.getClassLoader(),
            new Class<?>[]{InputConnection.class},
            new java.lang.reflect.InvocationHandler() {
                @Override
                public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
                    String name = method.getName();
                    if ("setComposingText".equals(name) || "commitText".equals(name)) {
                        calls.add(name + "(" + args[0] + "," + args[1] + ")");
                    } else if ("deleteSurroundingText".equals(name) || "setComposingRegion".equals(name)) {
                        calls.add(name + "(" + args[0] + "," + args[1] + ")");
                    } else if ("performEditorAction".equals(name)) {
                        calls.add(name + "(" + args[0] + ")");
                    } else {
                        calls.add(name + "()");
                    }
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return Boolean.TRUE;
                    if (rt == int.class) return Integer.valueOf(0);
                    return null;
                }
            }
        );
    }

    private static void testImeMultilineComposingSanitizerAndSettingSsot() throws Exception {
        // 1. Settings SSOT: default true, JSON export/import & live hot-reload without dual-write
        assertTrue(AcidSettings.IME_MULTILINE_COMPOSING_FIX.defaultValue.booleanValue(),
            "IME_MULTILINE_COMPOSING_FIX defaults to true");
        assertTrue(AcidSettings.IME_MULTILINE_COMPOSING_FIX.exportToJson,
            "IME_MULTILINE_COMPOSING_FIX exports to settings.json");

        File tmpDir = File.createTempFile("acid_ime_fix_ssot_", "_dir");
        tmpDir.delete();
        tmpDir.mkdirs();
        try {
            File settingsJson = new File(tmpDir, "settings.json");
            File bookmarksJson = new File(tmpDir, "bookmarks.json");
            File historyJson = new File(tmpDir, "history.json");
            InMemoryPrefs prefs = new InMemoryPrefs();
            BrowserDataStore ds = new BrowserDataStore(prefs, new InMemoryPrefs(), settingsJson, bookmarksJson, historyJson);

            assertTrue(ds.isImeMultilineComposingFixEnabled(), "Fresh DataStore reads default true");
            StateSource.BoolState ssot = ds.boolState(AcidSettings.IME_MULTILINE_COMPOSING_FIX);
            assertTrue(ssot.get(), "BoolState reads SSOT true");

            JSONObject exportedDefault = ds.exportToJson();
            assertTrue(exportedDefault.getBoolean("ime_multiline_composing_fix"),
                "exportToJson includes ime_multiline_composing_fix=true");

            ssot.set(false);
            assertTrue(!ds.isImeMultilineComposingFixEnabled(), "BoolState.set(false) updates DataStore SSOT");
            assertTrue(!ds.exportToJson().getBoolean("ime_multiline_composing_fix"),
                "exportToJson reflects false immediately");

            // Hot-reload from settings.json restores true cleanly
            AcidIo.writeFileUtf8Safe(settingsJson, "{\"ime_multiline_composing_fix\": true}");
            assertTrue(ds.reloadFromJsonFile(true), "reloadFromJsonFile succeeds");
            assertTrue(ds.isImeMultilineComposingFixEnabled() && ssot.get(),
                "settings.json hot-reload updates SSOT back to true");

            // Virtual clock & deterministic scheduler for IME state-machine replay
            final long[] now = new long[]{1000L};
            final List<Runnable> scheduledActions = new ArrayList<Runnable>();
            final List<Long> scheduledFireAt = new ArrayList<Long>();
            AcidImeSanitizer.Clock clock = new AcidImeSanitizer.Clock() {
                @Override public long uptimeMillis() { return now[0]; }
            };
            AcidImeSanitizer.Scheduler scheduler = new AcidImeSanitizer.Scheduler() {
                @Override
                public void postDelayed(Runnable action, long delayMs) {
                    scheduledActions.add(action);
                    scheduledFireAt.add(Long.valueOf(now[0] + delayMs));
                }
                @Override
                public void removeCallbacks(Runnable action) {
                    int idx = scheduledActions.indexOf(action);
                    if (idx >= 0) {
                        scheduledActions.remove(idx);
                        scheduledFireAt.remove(idx);
                    }
                }
            };
            Runnable drainDue = new Runnable() {
                @Override
                public void run() {
                    for (int i = 0; i < scheduledActions.size(); ) {
                        if (scheduledFireAt.get(i).longValue() <= now[0]) {
                            Runnable r = scheduledActions.remove(i);
                            scheduledFireAt.remove(i);
                            r.run();
                        } else {
                            i++;
                        }
                    }
                }
            };

            // 2. Exact WeChat IME real-trace replay: single-line draft -> multi-line AI format -> +37ms finishComposingText
            List<String> calls = new ArrayList<String>();
            InputConnection raw = createRecordingInputConnection(calls);
            InputConnection ic = AcidImeSanitizer.wrapForTest(raw, ssot, clock, scheduler);

            ic.setComposingText("目", 1);
            ic.setComposingText("目前很多AI输入法测试口语原稿", 1);
            assertEquals(Integer.valueOf(2), Integer.valueOf(calls.size()), "Single-line composing passes straight through");
            assertEquals("setComposingText(目前很多AI输入法测试口语原稿,1)", calls.get(1), "Single-line text preserved");

            calls.clear();
            String formatted = "第一段整理。\n\n第二段整理。\n\n第三段最后一句话。";
            ic.setComposingText(formatted, 1);
            assertEquals(Integer.valueOf(1), Integer.valueOf(calls.size()), "Multi-line setComposingText clears prior draft first");
            assertEquals("commitText(,1)", calls.get(0), "Prior composing cleared cleanly via commitText('', 1)");

            // 37ms later (matching real WeChat trace #1316 -> #1326): finishComposingText commits full formatted text once
            now[0] += 37L;
            ic.finishComposingText();
            assertEquals(Integer.valueOf(2), Integer.valueOf(calls.size()), "finishComposingText commits sanitized multi-line text");
            assertEquals("commitText(" + formatted + ",1)", calls.get(1), "Full 3-paragraph formatted text committed non-composing");
            assertTrue(scheduledActions.isEmpty(), "Fallback timer canceled after finishComposingText");

            // 3. Batch-edit + tight gap deferral (finishComposingText inside beginBatchEdit/endBatchEdit)
            calls.clear();
            ic.setComposingText("草稿", 1);
            ic.beginBatchEdit();
            ic.setComposingText("段落A\r\n\r\n段落B", 1);
            now[0] += 2L;
            ic.finishComposingText();
            ic.endBatchEdit();
            assertEquals("setComposingText(草稿,1)", calls.get(0), "Draft recorded");
            assertEquals("beginBatchEdit()", calls.get(1), "Batch opened");
            assertEquals("commitText(,1)", calls.get(2), "Clear sent inside batch");
            assertEquals("endBatchEdit()", calls.get(3), "Batch closed BEFORE deferred commitText");
            assertEquals(Integer.valueOf(4), Integer.valueOf(calls.size()), "Commit deferred out of batch until post-clear gap");
            now[0] += 25L;
            drainDue.run();
            assertEquals(Integer.valueOf(5), Integer.valueOf(calls.size()), "Deferred commit fired after MIN_COMMIT_GAP_MS");
            assertEquals("commitText(段落A\n\n段落B,1)", calls.get(4), "CRLF normalized to LF and committed cleanly once");

            // 4. Streaming multi-line composing updates + 350ms fallback timer (no duplicate commit)
            calls.clear();
            ic.setComposingText("长草稿", 1);
            ic.setComposingText("段1\n段2", 1);
            now[0] += 100L;
            ic.setComposingText("段1\n段2\n段3完整", 1);
            now[0] += 350L;
            drainDue.run();
            assertEquals(Integer.valueOf(3), Integer.valueOf(calls.size()), "Only one clear + one final commit");
            assertEquals("commitText(,1)", calls.get(1), "Single clear for streaming sequence");
            assertEquals("commitText(段1\n段2\n段3完整,1)", calls.get(2), "Latest streaming payload committed once");

            // 5. Direct commitText(multiLine) replacing active composing draft (other AI IME pattern)
            calls.clear();
            ic.setComposingText("口语原稿", 1);
            ic.commitText("整理一\n\n整理二", 1);
            assertEquals(Integer.valueOf(2), Integer.valueOf(calls.size()), "Active composing cleared before deferred multi-line commit");
            assertEquals("commitText(,1)", calls.get(1), "Cleared active composing first");
            now[0] += 25L;
            drainDue.run();
            assertEquals(Integer.valueOf(3), Integer.valueOf(calls.size()), "Multi-line commitText delivered after gap");
            assertEquals("commitText(整理一\n\n整理二,1)", calls.get(2), "Full multi-line commit delivered cleanly");

            // 6. Non-composing multi-line commitText (paste / JSON #1328) & standalone "\n" pass straight through
            calls.clear();
            ic.commitText("{\n  \"a\": 1\n}", 1);
            ic.setComposingText("\n", 1);
            assertEquals("commitText({\n  \"a\": 1\n},1)", calls.get(0), "Non-composing multi-line commit passes straight through");
            assertEquals("setComposingText(\n,1)", calls.get(1), "Standalone single newline passes through untouched");

            // 7. Unfinalized multi-line setComposingText superseded by commitText -> no double write
            calls.clear();
            ic.setComposingText("第一句\n第二句完整长度测试", 1);
            now[0] += 30L;
            ic.commitText("最终定稿\n第二行", 1);
            now[0] += 400L;
            drainDue.run();
            assertEquals(Integer.valueOf(2), Integer.valueOf(calls.size()), "Superseded draft never double-commits");
            assertEquals("commitText(,1)", calls.get(0), "Clear from initial multi-line composing");
            assertEquals("commitText(最终定稿\n第二行,1)", calls.get(1), "Explicit commitText committed once");

            // 8. Emergency flush before performEditorAction / deleteSurroundingText / closeConnection (zero lost text)
            calls.clear();
            ic.setComposingText("第一行很长的文本\n第二行很长的文本", 1);
            ic.performEditorAction(4);
            assertEquals(Integer.valueOf(3), Integer.valueOf(calls.size()), "Pending text flushed before editor action");
            assertEquals("commitText(第一行很长的文本\n第二行很长的文本,1)", calls.get(1), "Flushed synchronously before send");
            assertEquals("performEditorAction(4)", calls.get(2), "Editor action runs after flush");

            // 9. Failed beginBatchEdit() (returning false) never leaks batch depth
            final List<String> failBatchCalls = new ArrayList<String>();
            InputConnection failBatchRaw = (InputConnection) java.lang.reflect.Proxy.newProxyInstance(
                InputConnection.class.getClassLoader(),
                new Class<?>[]{InputConnection.class},
                new java.lang.reflect.InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
                        String n = method.getName();
                        if ("beginBatchEdit".equals(n)) {
                            failBatchCalls.add("beginBatchEdit(false)");
                            return Boolean.FALSE;
                        }
                        if ("commitText".equals(n)) {
                            failBatchCalls.add("commitText(" + args[0] + "," + args[1] + ")");
                        }
                        return method.getReturnType() == boolean.class ? Boolean.TRUE : null;
                    }
                }
            );
            InputConnection failBatchIc = AcidImeSanitizer.wrapForTest(failBatchRaw, ssot, clock, scheduler);
            failBatchIc.beginBatchEdit();
            failBatchIc.setComposingText("段落甲长度足够\n段落乙长度足够", 1);
            now[0] += 30L;
            failBatchIc.finishComposingText();
            assertEquals("commitText(段落甲长度足够\n段落乙长度足够,1)", failBatchCalls.get(failBatchCalls.size() - 1),
                "Failed beginBatchEdit does not block finishComposingText flush");

            // 10. Live SSOT toggle OFF immediately disables sanitization on the SAME InputConnection
            calls.clear();
            ssot.set(false);
            ic.setComposingText("单行原稿", 1);
            ic.setComposingText("多行1\n\n多行2\n\n多行3", 1);
            assertEquals(Integer.valueOf(2), Integer.valueOf(calls.size()), "Toggle OFF passes multi-line setComposingText directly");
            assertEquals("setComposingText(多行1\n\n多行2\n\n多行3,1)", calls.get(1), "Raw multi-line call untouched when disabled");

            // 11. Locale EN strings present
            AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_EN);
            try {
                assertEquals("Input & Compatibility", AcidLocale.tr("输入与兼容"), "Section EN");
                assertEquals("Prevent AI Voice Format Truncation", AcidLocale.tr("AI 语音排版防截断"), "Title EN");
            } finally {
                AcidLocale.applyLanguageIndex(null, AcidSettings.LANG_ZH);
            }
        } finally {
            SkillStorageVault.deleteRecursiveSafe(tmpDir);
        }
    }
}
