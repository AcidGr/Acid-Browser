package com.acid.browser;

import android.app.Activity;
import android.util.Log;

import com.acid.browser.download.DownloadCoordinator;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Handles exporting installed userscripts as individual {@code .user.js} files or streaming
 * {@code .zip} archives into the Download directory and prompting system share, keeping
 * {@link UserscriptSheet} free of filesystem/Activity coupling and {@link UserscriptManager}
 * focused on script domain management.
 */
public final class UserscriptTransferHelper {

    private static final String TAG = "AcidUserscriptTransfer";

    public static final int MAX_EXPORT_ZIP_SCRIPTS = 200;
    public static final long MAX_EXPORT_ZIP_BYTES = 32L * 1024L * 1024L;

    public static final class ExportResult {
        public final File outFile;
        public final int exportedCount;
        public final long sizeBytes;
        public final boolean isZip;

        public ExportResult(File outFile, int exportedCount, long sizeBytes, boolean isZip) {
            this.outFile = outFile;
            this.exportedCount = exportedCount;
            this.sizeBytes = sizeBytes;
            this.isZip = isZip;
        }
    }

    private UserscriptTransferHelper() {}

    /**
     * Resolves a flat, safe {@code .user.js} / {@code .js} export filename from {@code meta},
     * stripping any directory components or illegal characters.
     */
    public static String resolveExportFileName(UserscriptMeta meta) {
        if (meta == null) return "script.user.js";
        String raw = meta.fileName != null ? meta.fileName.trim() : "";
        if (raw.isEmpty() && meta.name != null) {
            raw = meta.name.trim();
        }
        int slash = Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\'));
        if (slash >= 0) {
            raw = raw.substring(slash + 1);
        }
        return UserscriptManager.safeFileName(raw);
    }

    /**
     * Pure JVM-testable single-script export into {@code destDir}, automatically deduplicating
     * colliding filenames.
     */
    public static ExportResult exportSingleScriptToDir(
        UserscriptManager manager,
        UserscriptMeta meta,
        File destDir
    ) throws IOException {
        if (manager == null || meta == null) {
            throw new IOException("无法读取脚本信息");
        }
        if (destDir == null || (!destDir.exists() && !destDir.mkdirs() && !destDir.isDirectory())) {
            throw new IOException("无法定位本地下载目录");
        }
        String source = manager.readScriptSource(meta.fileName);
        if (source == null || source.trim().isEmpty()) {
            throw new IOException("无法读取脚本文件");
        }
        String candidate = resolveExportFileName(meta);
        String uniqueName = DownloadCoordinator.resolveUniqueFileName(destDir, candidate);
        File outFile = new File(destDir, uniqueName);
        AcidIo.writeFileUtf8(outFile, source);
        long size = outFile.length();
        return new ExportResult(outFile, 1, size, false);
    }

    /**
     * Pure JVM-testable streaming ZIP export of {@code scripts} into {@code destDir}. Writes into
     * a temporary file first and promotes atomically via {@link AcidIo#replaceFileSafely} so
     * partial archives are never left behind on failure.
     */
    public static ExportResult exportScriptsZipToDir(
        UserscriptManager manager,
        List<UserscriptMeta> scripts,
        File destDir,
        String stamp
    ) throws IOException {
        if (manager == null || scripts == null || scripts.isEmpty()) {
            throw new IOException("当前没有可导出的用户脚本");
        }
        if (destDir == null || (!destDir.exists() && !destDir.mkdirs() && !destDir.isDirectory())) {
            throw new IOException("无法定位本地下载目录");
        }
        String safeStamp = (stamp != null && !stamp.trim().isEmpty())
            ? stamp.trim().replaceAll("[^a-zA-Z0-9._-]", "_")
            : new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String zipName = DownloadCoordinator.resolveUniqueFileName(
            destDir,
            "acid_userscripts_" + safeStamp + ".zip"
        );
        File outFile = new File(destDir, zipName);
        File tmpFile = new File(destDir, "." + zipName + ".tmp_" + System.nanoTime());

        int exported = 0;
        long totalSourceBytes = 0L;
        Set<String> usedEntryNames = new HashSet<String>();
        ZipOutputStream zos = null;
        boolean promoted = false;
        try {
            zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmpFile), 8192));
            for (int i = 0; i < scripts.size(); i++) {
                UserscriptMeta meta = scripts.get(i);
                if (meta == null) {
                    continue;
                }
                String source = manager.readScriptSource(meta.fileName);
                if (source == null || source.trim().isEmpty()) {
                    continue;
                }
                if (exported >= MAX_EXPORT_ZIP_SCRIPTS) {
                    throw new IOException("导出脚本数量超过上限（最多 " + MAX_EXPORT_ZIP_SCRIPTS + " 个）");
                }
                byte[] bytes = source.getBytes(StandardCharsets.UTF_8);
                if (totalSourceBytes + bytes.length > MAX_EXPORT_ZIP_BYTES) {
                    throw new IOException("导出脚本总体积超过 32 MB 安全上限");
                }
                totalSourceBytes += bytes.length;

                String entryName = uniqueZipEntryName(resolveExportFileName(meta), usedEntryNames);
                ZipEntry entry = new ZipEntry(entryName);
                zos.putNextEntry(entry);
                zos.write(bytes);
                zos.closeEntry();
                exported++;
            }
            if (exported == 0) {
                throw new IOException("当前没有可导出的用户脚本");
            }
            zos.finish();
            zos.close();
            zos = null;

            AcidIo.replaceFileSafely(tmpFile, outFile);
            promoted = true;
            return new ExportResult(outFile, exported, outFile.length(), true);
        } finally {
            AcidIo.closeQuietly(zos);
            if (!promoted && tmpFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmpFile.delete();
            }
        }
    }

    private static String uniqueZipEntryName(String baseName, Set<String> usedNames) {
        String clean = baseName;
        if (clean == null || clean.isEmpty() || ".".equals(clean) || "..".equals(clean)) {
            clean = "script.user.js";
        }
        if (usedNames.add(clean)) {
            return clean;
        }
        String stem;
        String ext;
        String lower = clean.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".user.js")) {
            stem = clean.substring(0, clean.length() - 8);
            ext = ".user.js";
        } else if (lower.endsWith(".js")) {
            stem = clean.substring(0, clean.length() - 3);
            ext = ".js";
        } else {
            stem = clean;
            ext = ".user.js";
        }
        for (int n = 2; n <= 999; n++) {
            String candidate = stem + "_" + n + ext;
            if (usedNames.add(candidate)) {
                return candidate;
            }
        }
        String fallback = stem + "_" + System.nanoTime() + ext;
        usedNames.add(fallback);
        return fallback;
    }

    public static void exportSingleAndPromptShare(
        final Activity activity,
        final BrowserController controller,
        final UserscriptManager manager,
        final UserscriptMeta meta,
        final boolean isDarkMode
    ) {
        if (activity == null || manager == null || meta == null) return;
        AcidAsync.run(new Runnable() {
            @Override
            public void run() {
                try {
                    File destDir = BookmarkTransferHelper.resolveExportDir(activity, controller);
                    final ExportResult res = exportSingleScriptToDir(manager, meta, destDir);
                    BookmarkTransferHelper.runIfAlive(activity, new Runnable() {
                        @Override
                        public void run() {
                            String body = AcidLocale.tr("已导出脚本「")
                                + meta.name
                                + AcidLocale.tr("」（")
                                + AcidIo.formatFileSize(res.sizeBytes)
                                + AcidLocale.tr("）至：")
                                + "\n" + res.outFile.getAbsolutePath();
                            BookmarkTransferHelper.promptExportShare(
                                activity,
                                isDarkMode,
                                "脚本导出成功",
                                body,
                                res.outFile,
                                "text/javascript",
                                "分享用户脚本"
                            );
                        }
                    });
                } catch (final Exception e) {
                    Log.w(TAG, "Failed to export userscript", e);
                    BookmarkTransferHelper.runIfAlive(activity, new Runnable() {
                        @Override
                        public void run() {
                            AcidFeedback.error(
                                activity,
                                "导出脚本失败: " + (e.getMessage() != null ? e.getMessage() : "写入错误")
                            );
                        }
                    });
                }
            }
        });
    }

    public static void exportBatchAndPromptShare(
        final Activity activity,
        final BrowserController controller,
        final UserscriptManager manager,
        final List<UserscriptMeta> scripts,
        final boolean isDarkMode
    ) {
        if (activity == null || manager == null) return;
        if (scripts == null || scripts.isEmpty()) {
            AcidFeedback.warn(activity, "当前没有可导出的用户脚本");
            return;
        }
        if (scripts.size() == 1) {
            exportSingleAndPromptShare(activity, controller, manager, scripts.get(0), isDarkMode);
            return;
        }
        final List<UserscriptMeta> snapshot = new ArrayList<UserscriptMeta>(scripts);
        AcidAsync.run(new Runnable() {
            @Override
            public void run() {
                try {
                    File destDir = BookmarkTransferHelper.resolveExportDir(activity, controller);
                    String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                    final ExportResult res = exportScriptsZipToDir(manager, snapshot, destDir, stamp);
                    BookmarkTransferHelper.runIfAlive(activity, new Runnable() {
                        @Override
                        public void run() {
                            String body = AcidLocale.tr("已打包导出 ")
                                + res.exportedCount
                                + AcidLocale.tr(" 个用户脚本（")
                                + AcidIo.formatFileSize(res.sizeBytes)
                                + AcidLocale.tr("）至：")
                                + "\n" + res.outFile.getAbsolutePath();
                            BookmarkTransferHelper.promptExportShare(
                                activity,
                                isDarkMode,
                                "脚本导出成功",
                                body,
                                res.outFile,
                                "application/zip",
                                "分享脚本压缩包"
                            );
                        }
                    });
                } catch (final Exception e) {
                    Log.w(TAG, "Failed to export userscripts zip", e);
                    BookmarkTransferHelper.runIfAlive(activity, new Runnable() {
                        @Override
                        public void run() {
                            AcidFeedback.error(
                                activity,
                                "导出脚本失败: " + (e.getMessage() != null ? e.getMessage() : "写入错误")
                            );
                        }
                    });
                }
            }
        });
    }
}
