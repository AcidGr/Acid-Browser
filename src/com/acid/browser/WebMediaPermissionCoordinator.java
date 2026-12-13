package com.acid.browser;

import android.Manifest;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.webkit.PermissionRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Single Source of Truth for web camera/microphone permission policies and lifecycle state.
 *
 * <p>Owns two tightly coupled flows without duplicating state in {@link BrowserActivity} or
 * {@link BrowserController}:
 * <ul>
 *   <li>WebRTC {@link PermissionRequest} authorization ({@code getUserMedia}): enforces origin
 *       security, local policy switch, foreground-tab check, Agent auto-deny, one-time domain
 *       confirmation, and on-demand Android runtime permissions;</li>
 *   <li>HTML {@code <input type="file">} camera/video capture classification and runtime permission
 *       gating before launching {@code ACTION_IMAGE_CAPTURE} / {@code ACTION_VIDEO_CAPTURE}.</li>
 * </ul>
 */
public final class WebMediaPermissionCoordinator {

    public static final int REQUEST_CODE_MEDIA_PERMISSION = 0x4647;

    public static final int FILE_SOURCE_CANCEL = 0;
    public static final int FILE_SOURCE_DOCUMENT = 1;
    public static final int FILE_SOURCE_IMAGE_CAPTURE = 2;
    public static final int FILE_SOURCE_VIDEO_CAPTURE = 3;

    public enum FileChooserCapturePlan {
        FILE_ONLY,
        DIRECT_IMAGE_CAPTURE,
        DIRECT_VIDEO_CAPTURE,
        ASK_IMAGE_OR_FILE,
        ASK_VIDEO_OR_FILE,
        ASK_IMAGE_VIDEO_OR_FILE
    }

    /**
     * Thin abstraction over {@link PermissionRequest} so the state machine can be unit-tested in
     * headless JVM without triggering Android framework {@code Stub!} exceptions.
     */
    interface WebPermissionTarget {
        String getOriginString();
        String[] getResources();
        void grant(String[] resources);
        void deny();
        Object rawToken();
    }

    public interface Host {
        void showWebPermissionConfirm(int requestId, String originDisplay, boolean wantsCamera, boolean wantsMic);
        void dismissWebPermissionConfirm(int requestId);
        boolean hasAndroidPermission(String permission);
        void requestAndroidPermissions(String[] permissions, int requestCode);
        void onBeforeGrantWebPermission(int tabId);
        void showUserNotice(String message);
        void emitLog(String message);
    }

    private static final class PendingWebPerm {
        final int requestId;
        final int tabId;
        final String originDisplay;
        final String[] supportedResources;
        final WebPermissionTarget target;
        boolean waitingRuntimePermission = false;
        boolean settled = false;

        PendingWebPerm(int requestId, int tabId, String originDisplay, String[] supportedResources, WebPermissionTarget target) {
            this.requestId = requestId;
            this.tabId = tabId;
            this.originDisplay = originDisplay;
            this.supportedResources = supportedResources;
            this.target = target;
        }
    }

    private static final class PendingCapturePerm {
        final int tabId;
        final Runnable onGranted;
        final Runnable onDenied;
        boolean settled = false;

        PendingCapturePerm(int tabId, Runnable onGranted, Runnable onDenied) {
            this.tabId = tabId;
            this.onGranted = onGranted;
            this.onDenied = onDenied;
        }
    }

    private final Host mHost;
    private int mNextRequestId = 0;
    private PendingWebPerm mPendingWebPerm = null;
    private PendingCapturePerm mPendingCapturePerm = null;

    public WebMediaPermissionCoordinator(Host host) {
        if (host == null) {
            throw new IllegalArgumentException("Host must not be null");
        }
        mHost = host;
    }

    static WebPermissionTarget wrap(final PermissionRequest req) {
        if (req == null) return null;
        return new WebPermissionTarget() {
            @Override
            public String getOriginString() {
                Uri origin = req.getOrigin();
                return origin != null ? origin.toString() : null;
            }

            @Override
            public String[] getResources() {
                return req.getResources();
            }

            @Override
            public void grant(String[] resources) {
                req.grant(resources);
            }

            @Override
            public void deny() {
                req.deny();
            }

            @Override
            public Object rawToken() {
                return req;
            }
        };
    }

    // =========================================================================
    // Pure Static Policy Helpers
    // =========================================================================

    /**
     * Allows {@code https://} with a non-empty host or {@code http://} strictly on loopback
     * ({@code localhost}, {@code 127.0.0.1}, {@code ::1}, {@code [::1]}).
     */
    public static boolean isSecureMediaOrigin(String rawOrigin) {
        if (rawOrigin == null) return false;
        String trimmed = rawOrigin.trim();
        if (trimmed.isEmpty()) return false;
        Uri parsed;
        try {
            parsed = Uri.parse(trimmed);
        } catch (Exception e) {
            return false;
        }
        String scheme = parsed.getScheme() != null ? parsed.getScheme().toLowerCase(Locale.ROOT).trim() : "";
        String host = parsed.getHost() != null ? parsed.getHost().toLowerCase(Locale.ROOT).trim() : "";
        if (host.isEmpty()) return false;
        if ("https".equals(scheme)) {
            return true;
        }
        if ("http".equals(scheme)) {
            return "localhost".equals(host)
                || "127.0.0.1".equals(host)
                || "::1".equals(host)
                || "[::1]".equals(host);
        }
        return false;
    }

    public static String formatOriginForDisplay(String rawOrigin) {
        if (rawOrigin == null) return "";
        String cleaned = stripControlAndBidiChars(rawOrigin).trim();
        if (cleaned.isEmpty()) return "";
        try {
            Uri parsed = Uri.parse(cleaned);
            String scheme = parsed.getScheme();
            String host = parsed.getHost();
            int port = parsed.getPort();
            if (scheme != null && !scheme.isEmpty() && host != null && !host.isEmpty()) {
                String out = scheme.toLowerCase(Locale.ROOT) + "://" + host
                    + (port > 0 ? (":" + port) : "");
                return truncateSafe(out, 120);
            }
        } catch (Exception ignored) {}
        return truncateSafe(cleaned, 120);
    }

    private static String stripControlAndBidiChars(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c < 0x20 || c == 0x7F) continue;
            if ((c >= '\u200E' && c <= '\u200F')
                || (c >= '\u202A' && c <= '\u202E')
                || (c >= '\u2066' && c <= '\u2069')) {
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String truncateSafe(String s, int maxLen) {
        if (s == null || s.length() <= maxLen) return s != null ? s : "";
        return s.substring(0, maxLen - 3) + "...";
    }

    /**
     * Filters WebView {@link PermissionRequest} resources strictly down to supported camera and
     * microphone capture capabilities, deduplicated in order.
     */
    public static String[] filterSupportedWebResources(String[] rawResources) {
        if (rawResources == null || rawResources.length == 0) {
            return new String[0];
        }
        List<String> out = new ArrayList<String>(2);
        for (int i = 0; i < rawResources.length; i++) {
            String r = rawResources[i];
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)
                || PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) {
                if (!out.contains(r)) {
                    out.add(r);
                }
            }
        }
        return out.toArray(new String[out.size()]);
    }

    public static String[] requiredAndroidPermissionsForResources(String[] webResources) {
        if (webResources == null || webResources.length == 0) {
            return new String[0];
        }
        List<String> perms = new ArrayList<String>(2);
        for (int i = 0; i < webResources.length; i++) {
            String r = webResources[i];
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) {
                if (!perms.contains(Manifest.permission.CAMERA)) {
                    perms.add(Manifest.permission.CAMERA);
                }
            } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) {
                if (!perms.contains(Manifest.permission.RECORD_AUDIO)) {
                    perms.add(Manifest.permission.RECORD_AUDIO);
                }
            }
        }
        return perms.toArray(new String[perms.size()]);
    }

    public static String[] filterGrantedWebResources(
        String[] requestedWebResources,
        boolean cameraGranted,
        boolean micGranted
    ) {
        if (requestedWebResources == null || requestedWebResources.length == 0) {
            return new String[0];
        }
        List<String> out = new ArrayList<String>(requestedWebResources.length);
        for (int i = 0; i < requestedWebResources.length; i++) {
            String r = requestedWebResources[i];
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r) && cameraGranted) {
                if (!out.contains(r)) out.add(r);
            } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r) && micGranted) {
                if (!out.contains(r)) out.add(r);
            }
        }
        return out.toArray(new String[out.size()]);
    }

    private static boolean containsResource(String[] resources, String target) {
        if (resources == null || target == null) return false;
        for (int i = 0; i < resources.length; i++) {
            if (target.equals(resources[i])) return true;
        }
        return false;
    }

    public static FileChooserCapturePlan classifyFileChooserCapture(
        boolean captureEnabled,
        List<String> normalizedMimes,
        boolean policyEnabled
    ) {
        if (!policyEnabled) {
            return FileChooserCapturePlan.FILE_ONLY;
        }
        boolean hasImage = false;
        boolean hasVideo = false;
        boolean hasOther = false;
        if (normalizedMimes != null) {
            for (int i = 0; i < normalizedMimes.size(); i++) {
                String mime = normalizedMimes.get(i);
                if (mime == null) continue;
                String lower = mime.trim().toLowerCase(Locale.ROOT);
                if (lower.startsWith("image/")) {
                    hasImage = true;
                } else if (lower.startsWith("video/")) {
                    hasVideo = true;
                } else if (!lower.isEmpty()) {
                    hasOther = true;
                }
            }
        }

        if (captureEnabled) {
            if (hasVideo && !hasImage && !hasOther) {
                return FileChooserCapturePlan.DIRECT_VIDEO_CAPTURE;
            }
            if (hasImage || normalizedMimes == null || normalizedMimes.isEmpty()) {
                return FileChooserCapturePlan.DIRECT_IMAGE_CAPTURE;
            }
            return FileChooserCapturePlan.FILE_ONLY;
        }

        if (normalizedMimes != null && !normalizedMimes.isEmpty() && !hasOther) {
            if (hasImage && hasVideo) {
                return FileChooserCapturePlan.ASK_IMAGE_VIDEO_OR_FILE;
            }
            if (hasImage) {
                return FileChooserCapturePlan.ASK_IMAGE_OR_FILE;
            }
            if (hasVideo) {
                return FileChooserCapturePlan.ASK_VIDEO_OR_FILE;
            }
        }
        return FileChooserCapturePlan.FILE_ONLY;
    }

    // =========================================================================
    // WebRTC Permission State Machine
    // =========================================================================

    public void handleWebPermissionRequest(
        int tabId,
        boolean isActiveTab,
        boolean isAgentDriven,
        boolean policyEnabled,
        PermissionRequest request
    ) {
        handleWebPermissionTarget(tabId, isActiveTab, isAgentDriven, policyEnabled, wrap(request));
    }

    void handleWebPermissionTarget(
        int tabId,
        boolean isActiveTab,
        boolean isAgentDriven,
        boolean policyEnabled,
        WebPermissionTarget target
    ) {
        if (target == null) return;
        String[] supported = filterSupportedWebResources(target.getResources());
        if (supported.length == 0) {
            mHost.emitLog("[MEDIA_PERM] 拒绝不支持的网页权限请求");
            safeDeny(target);
            return;
        }
        if (isAgentDriven) {
            mHost.emitLog("[MEDIA_PERM] Agent 自动化运行期间自动拒绝摄像头/麦克风权限（请接管后手动操作）");
            safeDeny(target);
            return;
        }
        if (!policyEnabled) {
            mHost.emitLog("[MEDIA_PERM] 已根据本地隐私设置拒绝网页请求摄像头/麦克风");
            safeDeny(target);
            return;
        }
        if (!isActiveTab) {
            mHost.emitLog("[MEDIA_PERM] 拒绝后台标签页请求摄像头/麦克风");
            safeDeny(target);
            return;
        }
        String rawOrigin = target.getOriginString();
        if (!isSecureMediaOrigin(rawOrigin)) {
            mHost.emitLog("[MEDIA_PERM] 拒绝非安全来源请求摄像头/麦克风: " + formatOriginForDisplay(rawOrigin));
            safeDeny(target);
            return;
        }

        // Supersede any existing pending web permission request before opening the new confirm dialog.
        cancelPendingWebPerm("superseded", true);

        String originDisplay = formatOriginForDisplay(rawOrigin);
        int reqId = ++mNextRequestId;
        PendingWebPerm pending = new PendingWebPerm(reqId, tabId, originDisplay, supported, target);
        mPendingWebPerm = pending;

        boolean wantsCam = containsResource(supported, PermissionRequest.RESOURCE_VIDEO_CAPTURE);
        boolean wantsMic = containsResource(supported, PermissionRequest.RESOURCE_AUDIO_CAPTURE);
        mHost.emitLog("[MEDIA_PERM] 询问用户是否允许 " + originDisplay
            + " 使用" + describeDevices(wantsCam, wantsMic));
        mHost.showWebPermissionConfirm(reqId, originDisplay, wantsCam, wantsMic);
    }

    public void onUserConfirmDecision(int requestId, boolean approved) {
        PendingWebPerm pending = mPendingWebPerm;
        if (pending == null || pending.requestId != requestId || pending.settled) {
            return;
        }
        if (!approved) {
            mPendingWebPerm = null;
            pending.settled = true;
            mHost.emitLog("[MEDIA_PERM] 用户拒绝了 " + pending.originDisplay + " 的设备权限请求");
            safeDeny(pending.target);
            return;
        }

        String[] needed = requiredAndroidPermissionsForResources(pending.supportedResources);
        String[] missing = collectMissingPermissions(needed);
        if (missing.length == 0) {
            mPendingWebPerm = null;
            pending.settled = true;
            mHost.onBeforeGrantWebPermission(pending.tabId);
            mHost.emitLog("[MEDIA_PERM] 已授权 " + pending.originDisplay + " 访问所选设备");
            safeGrant(pending.target, pending.supportedResources);
            return;
        }

        // Only one system runtime permission flow should wait for REQUEST_CODE_MEDIA_PERMISSION at a time.
        cancelPendingCapturePerm("superseded-by-web-perm", true);
        pending.waitingRuntimePermission = true;
        mHost.requestAndroidPermissions(missing, REQUEST_CODE_MEDIA_PERMISSION);
    }

    public void requestCapturePermissions(
        int tabId,
        String[] androidPerms,
        Runnable onGranted,
        Runnable onDenied
    ) {
        if (mPendingWebPerm != null && mPendingWebPerm.waitingRuntimePermission) {
            cancelPendingWebPerm("superseded-by-capture", true);
        }
        cancelPendingCapturePerm("superseded", true);

        String[] missing = collectMissingPermissions(androidPerms);
        if (missing.length == 0) {
            if (onGranted != null) {
                onGranted.run();
            }
            return;
        }
        mPendingCapturePerm = new PendingCapturePerm(tabId, onGranted, onDenied);
        mHost.requestAndroidPermissions(missing, REQUEST_CODE_MEDIA_PERMISSION);
    }

    public void onRuntimePermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode != REQUEST_CODE_MEDIA_PERMISSION) return;

        boolean camGranted = isPermissionGrantedAfterCallback(
            Manifest.permission.CAMERA, permissions, grantResults
        );
        boolean micGranted = isPermissionGrantedAfterCallback(
            Manifest.permission.RECORD_AUDIO, permissions, grantResults
        );

        PendingWebPerm webPending = mPendingWebPerm;
        if (webPending != null && webPending.waitingRuntimePermission && !webPending.settled) {
            mPendingWebPerm = null;
            webPending.settled = true;
            String[] grantedResources = filterGrantedWebResources(
                webPending.supportedResources, camGranted, micGranted
            );
            if (grantedResources.length > 0) {
                mHost.onBeforeGrantWebPermission(webPending.tabId);
                safeGrant(webPending.target, grantedResources);
                if (grantedResources.length < webPending.supportedResources.length) {
                    mHost.emitLog("[MEDIA_PERM] 部分系统权限未授予，仅放行已允许的设备");
                    mHost.showUserNotice("部分权限未授予，已仅开启已允许的设备");
                } else {
                    mHost.emitLog("[MEDIA_PERM] 已授权 " + webPending.originDisplay + " 访问所选设备");
                }
            } else {
                safeDeny(webPending.target);
                mHost.emitLog("[MEDIA_PERM] 系统摄像头/麦克风权限被拒绝");
                mHost.showUserNotice("未授予系统摄像头或麦克风权限");
            }
            return;
        }

        PendingCapturePerm capPending = mPendingCapturePerm;
        if (capPending != null && !capPending.settled) {
            mPendingCapturePerm = null;
            capPending.settled = true;
            if (camGranted) {
                if (capPending.onGranted != null) {
                    capPending.onGranted.run();
                }
            } else {
                if (capPending.onDenied != null) {
                    capPending.onDenied.run();
                }
            }
        }
    }

    public void onWebPermissionRequestCanceled(PermissionRequest request) {
        if (request == null) return;
        onWebPermissionTargetCanceled(request);
    }

    void onWebPermissionTargetCanceled(Object rawToken) {
        PendingWebPerm pending = mPendingWebPerm;
        if (pending == null || rawToken == null) return;
        if (pending.target.rawToken() == rawToken) {
            mPendingWebPerm = null;
            pending.settled = true;
            mHost.dismissWebPermissionConfirm(pending.requestId);
            mHost.emitLog("[MEDIA_PERM] 网页已取消设备权限请求");
        }
    }

    public void cancelPendingCapture(String reason) {
        cancelPendingCapturePerm(reason, false);
    }

    public void cancelForTab(int tabId, String reason) {
        if (mPendingWebPerm != null && mPendingWebPerm.tabId == tabId) {
            cancelPendingWebPerm(reason, true);
        }
        if (mPendingCapturePerm != null && mPendingCapturePerm.tabId == tabId) {
            cancelPendingCapturePerm(reason, false);
        }
    }

    public void cancelAll(String reason) {
        cancelPendingWebPerm(reason, true);
        cancelPendingCapturePerm(reason, false);
    }

    private void cancelPendingWebPerm(String reason, boolean denyWebRequest) {
        PendingWebPerm pending = mPendingWebPerm;
        if (pending == null) return;
        mPendingWebPerm = null;
        if (pending.settled) return;
        pending.settled = true;
        mHost.dismissWebPermissionConfirm(pending.requestId);
        if (denyWebRequest) {
            safeDeny(pending.target);
        }
        mHost.emitLog("[MEDIA_PERM] 取消挂起权限请求: " + reason);
    }

    private void cancelPendingCapturePerm(String reason, boolean invokeDenied) {
        PendingCapturePerm pending = mPendingCapturePerm;
        if (pending == null) return;
        mPendingCapturePerm = null;
        if (pending.settled) return;
        pending.settled = true;
        if (invokeDenied && pending.onDenied != null) {
            pending.onDenied.run();
        }
        mHost.emitLog("[MEDIA_PERM] 取消挂起拍照权限等待: " + reason);
    }

    private String[] collectMissingPermissions(String[] needed) {
        if (needed == null || needed.length == 0) {
            return new String[0];
        }
        List<String> missing = new ArrayList<String>(needed.length);
        for (int i = 0; i < needed.length; i++) {
            String perm = needed[i];
            if (perm != null && !perm.isEmpty() && !mHost.hasAndroidPermission(perm)) {
                if (!missing.contains(perm)) {
                    missing.add(perm);
                }
            }
        }
        return missing.toArray(new String[missing.size()]);
    }

    private boolean isPermissionGrantedAfterCallback(
        String perm,
        String[] permissions,
        int[] grantResults
    ) {
        if (permissions != null && grantResults != null) {
            int n = Math.min(permissions.length, grantResults.length);
            for (int i = 0; i < n; i++) {
                if (perm.equals(permissions[i])) {
                    return grantResults[i] == PackageManager.PERMISSION_GRANTED;
                }
            }
        }
        return mHost.hasAndroidPermission(perm);
    }

    private static void safeGrant(WebPermissionTarget target, String[] resources) {
        try {
            target.grant(resources);
        } catch (Throwable ignored) {}
    }

    private static void safeDeny(WebPermissionTarget target) {
        try {
            target.deny();
        } catch (Throwable ignored) {}
    }

    static String describeDevices(boolean wantsCam, boolean wantsMic) {
        if (wantsCam && wantsMic) return "摄像头和麦克风";
        if (wantsCam) return "摄像头";
        if (wantsMic) return "麦克风";
        return "媒体设备";
    }
}
