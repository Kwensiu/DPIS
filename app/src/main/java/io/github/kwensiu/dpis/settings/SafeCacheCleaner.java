package io.github.kwensiu.dpis.settings;

import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache;
import io.github.kwensiu.dpis.fonts.diagnostics.DebugStatsFileBridge;
import io.github.kwensiu.dpis.fonts.diagnostics.DebugStatsStore;

import io.github.kwensiu.dpis.updates.ui.UpdatePackageInstaller;

import io.github.kwensiu.dpis.updates.ReleaseNotesCacheStore;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;

public final class SafeCacheCleaner {
    private SafeCacheCleaner() {
    }

    public static String formatCacheUsage(Context context) {
        long bytes = calculateCacheBytes(context);
        return formatBytes(bytes);
    }

    public static boolean clearAll(Context context) {
        if (context == null) {
            return false;
        }
        boolean success = deleteChildren(context.getCacheDir());
        success = deleteChildren(context.getExternalCacheDir()) && success;
        success = clearFontDebugCaches(context) && success;
        DebugStatsStore.clearStats(context);
        success = UpdatePackageInstaller.clearUpdateCache(context) && success;
        return new ReleaseNotesCacheStore(context).clear() && success;
    }

    public static boolean hasLegacyPublicFontDebugCache() {
        File legacyFile = legacyFontDebugFile();
        return legacyFile != null && legacyFile.isFile();
    }

    private static boolean clearFontDebugCaches(Context context) {
        File appSpecificDir = DebugStatsFileBridge.resolveAppSpecificStatsFile(
                context.getExternalFilesDir(null));
        boolean success = deleteRecursively(appSpecificDir == null ? null : appSpecificDir.getParentFile());
        File legacyFile = legacyFontDebugFile();
        File legacyDir = legacyFile == null ? null : legacyFile.getParentFile();
        if (legacyDir != null && legacyDir.exists() && legacyDir.list() != null
                && legacyDir.list().length == 0) {
            success = legacyDir.delete() && success;
        }
        return success;
    }

    private static long calculateCacheBytes(Context context) {
        long total = 0L;
        total += folderSize(context.getCacheDir());
        total += folderSize(context.getExternalCacheDir());
        total += folderSize(appSpecificFontDebugDir(context));
        total += DebugStatsStore.estimateStatsBytes(context);
        total += fileSize(legacyFontDebugFile());
        total += folderSize(updateCacheDir(context));
        total += new ReleaseNotesCacheStore(context).estimateCacheBytes();
        return total;
    }

    private static File appSpecificFontDebugDir(Context context) {
        File file = DebugStatsFileBridge.resolveAppSpecificStatsFile(
                context.getExternalFilesDir(null));
        return file == null ? null : file.getParentFile();
    }

    private static File legacyFontDebugFile() {
        // Historical builds wrote this debug cache into public Downloads. Current
        // builds only report it and ask the user to delete it manually because
        // scoped storage makes silent removal unreliable across install UIDs.
        return DebugStatsFileBridge.resolveLegacyPublicStatsFile(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS));
    }

    private static File updateCacheDir(Context context) {
        File externalDownloadsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (externalDownloadsDir == null) {
            return new File(context.getFilesDir(), "updates");
        }
        return new File(externalDownloadsDir, "updates");
    }

    private static long folderSize(File dir) {
        if (dir == null || !dir.exists()) {
            return 0L;
        }
        if (dir.isFile()) {
            return dir.length();
        }
        long total = 0L;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                total += folderSize(child);
            }
        }
        return total;
    }

    private static long fileSize(File file) {
        return file != null && file.isFile() ? file.length() : 0L;
    }

    static boolean deleteChildren(File dir) {
        if (dir == null) {
            return true;
        }
        Path path = dir.toPath();
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            return true;
        }
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        boolean success = new DiagnosticPackageCache().clearOwnedFiles(dir);
        File[] children = dir.listFiles();
        if (children == null) {
            return false;
        }
        for (File child : children) {
            if (DiagnosticPackageCache.isWorkingFile(child)
                    || DiagnosticPackageCache.isDiagnosticShareDirectory(child)
                    || DiagnosticPackageCache.isDiagnosticPackageFile(child)) {
                if (DiagnosticPackageCache.isWorkingFile(child)) {
                    success = false;
                }
                continue;
            }
            success = deleteRecursively(child) && success;
        }
        return success;
    }

    private static boolean deleteRecursively(File target) {
        if (target == null) {
            return true;
        }
        Path path = target.toPath();
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            return true;
        }
        if (Files.isSymbolicLink(path)) {
            return false;
        }
        boolean success = true;
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            File[] children = target.listFiles();
            if (children == null) {
                return false;
            }
            for (File child : children) {
                success = deleteRecursively(child) && success;
            }
        }
        try {
            return Files.deleteIfExists(path) && success;
        } catch (IOException failure) {
            return false;
        }
    }

    static String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double kb = bytes / 1024d;
        if (kb < 1024d) {
            return String.format(Locale.US, "%.1f KB", kb);
        }
        return String.format(Locale.US, "%.1f MB", kb / 1024d);
    }
}
