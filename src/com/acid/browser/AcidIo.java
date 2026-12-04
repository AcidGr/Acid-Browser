package com.acid.browser;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Shared UTF-8 file/stream/asset I/O and system clipboard utility.
 *
 * <p>Eliminates duplicated byte-buffer loops and {@link ClipboardManager} boilerplate across
 * stores, managers, sandbox tools, and UI sheets.
 */
public final class AcidIo {

    private static final String TAG = "AcidIo";

    private AcidIo() {}

    public static void closeQuietly(Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (IOException ignored) {}
    }

    public static String readStreamUtf8(InputStream is) throws IOException {
        if (is == null) return "";
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            closeQuietly(is);
        }
    }

    public static String readFileUtf8(File file) throws IOException {
        if (file == null) throw new IOException("File is null");
        return readStreamUtf8(new FileInputStream(file));
    }

    public static String readFileUtf8OrEmpty(File file, long maxBytes) {
        if (file == null || !file.exists() || !file.isFile()) return "";
        long len = file.length();
        if (maxBytes > 0 && len > maxBytes) {
            Log.w(TAG, "File exceeds size cap (" + len + " > " + maxBytes + "): " + file.getAbsolutePath());
            return "";
        }
        try {
            return readFileUtf8(file);
        } catch (Exception e) {
            Log.w(TAG, "Failed to read file: " + file.getAbsolutePath(), e);
            return "";
        }
    }

    /** Thrown by {@link #readBytesCapped(InputStream, int)} when an input stream exceeds its limit. */
    public static final class SizeLimitExceededException extends IOException {
        public SizeLimitExceededException(String message) {
            super(message);
        }
    }

    public static byte[] readBytesCapped(InputStream in, int maxBytes) throws IOException {
        if (in == null) return new byte[0];
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                if (maxBytes > 0 && bos.size() + n > maxBytes) {
                    throw new SizeLimitExceededException(
                        "文件体积超过安全限制（最大 " + (maxBytes / (1024 * 1024)) + " MB）"
                    );
                }
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } finally {
            closeQuietly(in);
        }
    }

    public static void writeFileUtf8(File file, String content) throws IOException {
        byte[] bytes = (content != null ? content : "").getBytes(StandardCharsets.UTF_8);
        writeBytes(file, bytes);
    }

    public static boolean writeFileUtf8Safe(File file, String content) {
        try {
            writeFileUtf8(file, content);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to write file: " + (file != null ? file.getAbsolutePath() : "null"), e);
            return false;
        }
    }

    public static void writeBytes(File file, byte[] bytes) throws IOException {
        if (file == null) throw new IOException("Target file is null");
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create parent directory: " + parent.getAbsolutePath());
        }
        File destDir = parent != null ? parent : new File(".");
        File tmpFile = new File(destDir, file.getName() + ".tmp_" + System.currentTimeMillis() + "_" + (int)(Math.random() * 10000));
        FileOutputStream fos = new FileOutputStream(tmpFile);
        boolean success = false;
        try {
            if (bytes != null && bytes.length > 0) {
                fos.write(bytes);
            }
            fos.flush();
            try {
                fos.getFD().sync();
            } catch (Throwable ignored) {}
            success = true;
        } finally {
            try {
                fos.close();
            } catch (IOException ignored) {}
            if (!success) {
                try { tmpFile.delete(); } catch (Throwable ignored) {}
            }
        }

        replaceFileSafely(tmpFile, file);
    }

    /**
     * Atomically replaces {@code target} with {@code tmpFile}.
     *
     * <p>Tries direct {@link File#renameTo(File)} first. When rename fails (for example on
     * filesystems that forbid overwriting an existing file or across mount boundaries), moves any
     * existing {@code target} aside to a sibling backup before retrying rename or falling back to a
     * copy, restoring the backup if replacement fails so existing data is never lost or truncated
     * (e.g. on disk full). Always cleans up {@code tmpFile} on failure or copy fallback.
     */
    public static void replaceFileSafely(File tmpFile, File target) throws IOException {
        if (tmpFile == null || target == null) {
            throw new IOException("Source or target file is null");
        }
        if (tmpFile.equals(target)) {
            return;
        }
        boolean targetExistedBefore = target.exists();
        boolean replaced = false;
        boolean movedByRename = false;
        File backupFile = null;
        try {
            if (tmpFile.renameTo(target)) {
                replaced = true;
                movedByRename = true;
                return;
            }

            File parent = target.getParentFile();
            File backupDir = parent != null ? parent : new File(".");
            if (target.exists()) {
                File candidateBackup = new File(
                    backupDir,
                    target.getName() + ".bak_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 10000)
                );
                if (target.renameTo(candidateBackup)) {
                    backupFile = candidateBackup;
                }
            }

            if (tmpFile.renameTo(target)) {
                replaced = true;
                movedByRename = true;
                return;
            }

            if (target.exists() && backupFile == null) {
                throw new IOException(
                    "Failed to replace target file safely without risking data loss: " + target.getAbsolutePath()
                );
            }
            copyFile(tmpFile, target);
            replaced = true;
        } catch (IOException e) {
            if (backupFile != null) {
                restoreBackupQuietly(backupFile, target);
            } else if (!targetExistedBefore && target.exists()) {
                try { target.delete(); } catch (Throwable ignored) {}
            }
            throw e;
        } catch (RuntimeException e) {
            if (backupFile != null) {
                restoreBackupQuietly(backupFile, target);
            } else if (!targetExistedBefore && target.exists()) {
                try { target.delete(); } catch (Throwable ignored) {}
            }
            throw e;
        } finally {
            if (replaced && backupFile != null && backupFile.exists()) {
                try { backupFile.delete(); } catch (Throwable ignored) {}
            }
            if (!movedByRename && tmpFile.exists()) {
                try { tmpFile.delete(); } catch (Throwable ignored) {}
            }
        }
    }

    private static void restoreBackupQuietly(File backupFile, File target) {
        if (backupFile == null || !backupFile.exists()) return;
        try {
            if (target.exists()) {
                target.delete();
            }
            backupFile.renameTo(target);
        } catch (Throwable ignored) {}
    }

    public static boolean writeBytesSafe(File file, byte[] bytes) {
        try {
            writeBytes(file, bytes);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to write bytes: " + (file != null ? file.getAbsolutePath() : "null"), e);
            return false;
        }
    }

    public static void copyFile(File src, File dst) throws IOException {
        if (src == null || dst == null) throw new IOException("Source or destination file is null");
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create parent directory: " + parent.getAbsolutePath());
        }
        FileInputStream fis = new FileInputStream(src);
        try {
            FileOutputStream fos = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = fis.read(buf)) != -1) {
                    fos.write(buf, 0, n);
                }
                fos.flush();
            } finally {
                closeQuietly(fos);
            }
        } finally {
            closeQuietly(fis);
        }
    }

    public static String readAssetUtf8OrEmpty(Context context, String assetPath) {
        if (context == null || assetPath == null) return "";
        try {
            return readStreamUtf8(context.getAssets().open(assetPath));
        } catch (Exception e) {
            Log.w(TAG, "Failed to read asset: " + assetPath, e);
            return "";
        }
    }

    public static boolean copyToClipboard(Context context, String label, String text, String successMessage) {
        if (context == null || text == null || text.isEmpty()) return false;
        try {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label != null ? label : "text", text));
                if (successMessage != null && !successMessage.isEmpty()) {
                    AcidFeedback.ok(context, successMessage);
                }
                return true;
            }
        } catch (Exception e) {
            AcidFeedback.error(context, "复制失败: " + e.getMessage());
        }
        return false;
    }
}
