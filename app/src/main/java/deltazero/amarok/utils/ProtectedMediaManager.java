package deltazero.amarok.utils;

import static java.nio.charset.StandardCharsets.UTF_8;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import deltazero.amarok.filehider.ObfuscateFileHider;

/**
 * Manages reliable temporary playback sessions for protected (hidden/obfuscated) media files.
 * Supports serialized async I/O preparation and playback leases so playlist switching,
 * background audio, and PiP stay playable while strictly restoring protection afterward
 * or on crash/kill/relock.
 */
public class ProtectedMediaManager {
    private static final String TAG = "ProtectedMediaManager";
    private static final String PREF_SESSIONS = "deltazero.amarok.temp_playback_sessions";
    private static final ConcurrentHashMap<String, AtomicInteger> activeLeases = new ConcurrentHashMap<>();
    private static final AtomicInteger globalPlaybackLeases = new AtomicInteger(0);
    private static final ExecutorService PROTECTED_IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "amarok-protected-io");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });

    /**
     * Runs a protected-media task strictly in FIFO order, isolated from AppExecutors.serial()
     * so long-lived polling loops can never block file decode/restore operations.
     */
    public static void executeSerialized(@NonNull Runnable task) {
        PROTECTED_IO_EXECUTOR.execute(task);
    }

    public static boolean isProtected(@Nullable File file) {
        if (file == null || !file.exists()) return false;
        String name = file.getName();
        return name.startsWith(".") && FileHiderUtil.checkIsMarkInFilename(name);
    }

    public static boolean hasActivePlaybackLease() {
        if (globalPlaybackLeases.get() > 0) return true;
        for (AtomicInteger count : activeLeases.values()) {
            if (count.get() > 0) return true;
        }
        return false;
    }

    public static void acquireLease() {
        globalPlaybackLeases.incrementAndGet();
    }

    public static void releaseLease() {
        if (globalPlaybackLeases.decrementAndGet() < 0) {
            globalPlaybackLeases.set(0);
        }
    }

    public static void acquireLease(@Nullable File cleanFile) {
        if (cleanFile == null) return;
        activeLeases.computeIfAbsent(cleanFile.getAbsolutePath(), k -> new AtomicInteger(0)).incrementAndGet();
    }

    public static void releaseLease(@NonNull Context context, @Nullable File cleanFile) {
        if (cleanFile == null) return;
        String key = cleanFile.getAbsolutePath();
        AtomicInteger counter = activeLeases.get(key);
        if (counter != null && counter.decrementAndGet() <= 0) {
            activeLeases.remove(key);
            finishPlaybackAsync(context, cleanFile);
        }
    }

    public static boolean hasFileLease(@Nullable File cleanFile) {
        if (cleanFile == null) return false;
        AtomicInteger counter = activeLeases.get(cleanFile.getAbsolutePath());
        return counter != null && counter.get() > 0;
    }

    /**
     * Looks up an active temporary decoded file corresponding to a protected original path.
     * Prevents "Media file not found" when the same protected entry is referenced again while
     * temporarily decoded for playback.
     */
    @Nullable
    public static synchronized File findActiveCleanFile(@NonNull Context context, @NonNull File rawOrOriginalFile) {
        String targetPath = rawOrOriginalFile.getAbsolutePath();
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREF_SESSIONS, Context.MODE_PRIVATE);
        Map<String, ?> all = sp.getAll();
        if (all.containsKey(targetPath) && rawOrOriginalFile.exists()) {
            return rawOrOriginalFile;
        }
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            Object val = entry.getValue();
            if (!(val instanceof String sessionData)) continue;
            String[] parts = sessionData.split("\\|", 2);
            String originalPath = parts.length > 1 ? parts[1] : null;
            if (targetPath.equals(originalPath)) {
                File clean = new File(entry.getKey());
                if (clean.exists()) {
                    return clean;
                }
            }
        }
        return null;
    }

    /**
     * Returns true when an active decoded clean file corresponds to the same underlying file
     * as rawTarget (either directly or via the session registry).
     */
    public static synchronized boolean isSameTarget(@NonNull Context context, @Nullable File cleanFile, @NonNull File rawTarget) {
        if (cleanFile == null) return false;
        String cleanPath = cleanFile.getAbsolutePath();
        String rawPath = rawTarget.getAbsolutePath();
        if (cleanPath.equals(rawPath)) return true;

        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREF_SESSIONS, Context.MODE_PRIVATE);
        String sessionData = sp.getString(cleanPath, null);
        if (sessionData != null) {
            String[] parts = sessionData.split("\\|", 2);
            if (parts.length > 1 && rawPath.equals(parts[1])) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves an already-decoded active session file if present, or prepares a protected file
     * for playback.
     */
    @NonNull
    public static synchronized File prepareOrResolveForPlayback(@NonNull Context context, @NonNull File file) {
        if (ZipPreviewRegistry.isRegistered(file)) {
            ZipPreviewRegistry.ensureExtracted(file);
            return file;
        }
        if (file.exists()) {
            return prepareForPlayback(context, file);
        }
        File activeClean = findActiveCleanFile(context, file);
        if (activeClean != null && activeClean.exists()) {
            return activeClean;
        }
        return file;
    }

    /**
     * Asynchronous non-blocking prepare for UI callers (Viewers & mpvEx Player).
     */
    public static void prepareForPlaybackAsync(
            @NonNull Context context,
            @NonNull File file,
            @NonNull Consumer<File> onReadyMainThread
    ) {
        Context appCtx = context.getApplicationContext();
        PROTECTED_IO_EXECUTOR.execute(() -> {
            File prepared = prepareOrResolveForPlayback(appCtx, file);
            AppExecutors.postToMain(() -> onReadyMainThread.accept(prepared));
        });
    }

    public static void finishPlaybackAsync(@NonNull Context context, @Nullable File cleanFile) {
        if (cleanFile == null) return;
        Context appCtx = context.getApplicationContext();
        PROTECTED_IO_EXECUTOR.execute(() -> finishPlayback(appCtx, cleanFile));
    }

    public static synchronized void finishPlaybackIfUnleased(@NonNull Context context, @Nullable File cleanFile) {
        if (cleanFile == null || hasFileLease(cleanFile)) return;
        finishPlayback(context, cleanFile);
    }

    public static void restoreAllAsync(@NonNull Context context, boolean force) {
        Context appCtx = context.getApplicationContext();
        PROTECTED_IO_EXECUTOR.execute(() -> restoreAll(appCtx, force));
    }

    @NonNull
    public static synchronized File prepareForPlayback(@NonNull Context context, @NonNull File file) {
        if (!file.exists()) {
            File activeClean = findActiveCleanFile(context, file);
            if (activeClean != null && activeClean.exists()) {
                return activeClean;
            }
            return file;
        }

        if (!isProtected(file)) {
            return file;
        }

        String rawName = file.getName();
        String mark = "";
        if (rawName.endsWith(ObfuscateFileHider.FILENAME_FULL_PROCESS_MARK)) {
            mark = ObfuscateFileHider.FILENAME_FULL_PROCESS_MARK;
        } else if (rawName.endsWith(ObfuscateFileHider.FILENAME_HEADER_PROCESS_MARK)) {
            mark = ObfuscateFileHider.FILENAME_HEADER_PROCESS_MARK;
        } else if (rawName.endsWith(ObfuscateFileHider.FILENAME_NO_PROCESS_MARK)) {
            mark = ObfuscateFileHider.FILENAME_NO_PROCESS_MARK;
        }

        String decodedName = FileTreeHelper.getDecodedItemName(file);
        File parent = file.getParentFile();
        File cleanFile = resolveAvailableCleanFile(parent, decodedName);

        boolean decodedOk = true;
        if (mark.equals(ObfuscateFileHider.FILENAME_HEADER_PROCESS_MARK)) {
            decodedOk = ObfuscateFileHider.processFileHeader(file.toPath());
        } else if (mark.equals(ObfuscateFileHider.FILENAME_FULL_PROCESS_MARK)) {
            decodedOk = ObfuscateFileHider.processWholeFile(file.toPath());
        }
        if (!decodedOk) {
            return file;
        }

        boolean renamed = moveFile(file, cleanFile);
        if (!renamed) {
            Log.e(TAG, "Failed to rename protected file to clean file: " + file.getAbsolutePath());
            if (mark.equals(ObfuscateFileHider.FILENAME_HEADER_PROCESS_MARK)) {
                ObfuscateFileHider.processFileHeader(file.toPath());
            } else if (mark.equals(ObfuscateFileHider.FILENAME_FULL_PROCESS_MARK)) {
                ObfuscateFileHider.processWholeFile(file.toPath());
            }
            return file;
        }

        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREF_SESSIONS, Context.MODE_PRIVATE);
        sp.edit().putString(cleanFile.getAbsolutePath(), mark + "|" + file.getAbsolutePath()).commit();
        Log.i(TAG, "Prepared protected file for playback: " + cleanFile.getAbsolutePath());
        return cleanFile;
    }

    public static synchronized void finishPlayback(@NonNull Context context, @Nullable File cleanFile) {
        if (cleanFile == null) return;
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREF_SESSIONS, Context.MODE_PRIVATE);
        String key = cleanFile.getAbsolutePath();
        String sessionData = sp.getString(key, null);
        if (sessionData == null) {
            return;
        }

        String[] parts = sessionData.split("\\|", 2);
        String mark = parts[0];
        String originalPath = parts.length > 1 ? parts[1] : null;

        if (cleanFile.exists()) {
            boolean contentOk = true;
            if (mark.equals(ObfuscateFileHider.FILENAME_HEADER_PROCESS_MARK)) {
                contentOk = ObfuscateFileHider.processFileHeader(cleanFile.toPath());
            } else if (mark.equals(ObfuscateFileHider.FILENAME_FULL_PROCESS_MARK)) {
                contentOk = ObfuscateFileHider.processWholeFile(cleanFile.toPath());
            }
            if (!contentOk) {
                Log.e(TAG, "Failed to re-obfuscate content for: " + key + "; retaining session record");
                return;
            }

            File targetProtectedFile;
            if (originalPath != null) {
                targetProtectedFile = new File(originalPath);
            } else {
                String encodedName = "." + Base64.encodeToString(cleanFile.getName().getBytes(UTF_8), ObfuscateFileHider.BASE64_TAG) + mark;
                targetProtectedFile = new File(cleanFile.getParentFile(), encodedName);
            }

            boolean renamed = moveFile(cleanFile, targetProtectedFile);
            if (renamed) {
                Log.i(TAG, "Restored file to protected state: " + targetProtectedFile.getAbsolutePath());
            } else {
                Log.e(TAG, "Failed to restore protected file name for: " + key + "; rolling back content");
                if (mark.equals(ObfuscateFileHider.FILENAME_HEADER_PROCESS_MARK)) {
                    ObfuscateFileHider.processFileHeader(cleanFile.toPath());
                } else if (mark.equals(ObfuscateFileHider.FILENAME_FULL_PROCESS_MARK)) {
                    ObfuscateFileHider.processWholeFile(cleanFile.toPath());
                }
                return;
            }
        }

        activeLeases.remove(key);
        sp.edit().remove(key).commit();
    }

    @NonNull
    private static File resolveAvailableCleanFile(@Nullable File parent, @NonNull String decodedName) {
        File candidate = new File(parent, decodedName);
        if (!candidate.exists()) {
            return candidate;
        }
        int dot = decodedName.lastIndexOf('.');
        String base = dot > 0 ? decodedName.substring(0, dot) : decodedName;
        String ext = dot > 0 ? decodedName.substring(dot) : "";
        for (int i = 1; i <= 999; i++) {
            File alt = new File(parent, base + " (" + i + ")" + ext);
            if (!alt.exists()) {
                return alt;
            }
        }
        return new File(parent, base + "_" + System.currentTimeMillis() + ext);
    }

    private static boolean moveFile(@NonNull File src, @NonNull File dst) {
        if (src.getAbsolutePath().equals(dst.getAbsolutePath())) return true;
        try {
            Files.move(src.toPath(), dst.toPath());
            return true;
        } catch (IOException | SecurityException e) {
            return src.renameTo(dst);
        }
    }

    public static synchronized void restoreAll(@NonNull Context context) {
        restoreAll(context, true);
    }

    public static synchronized void restoreAll(@NonNull Context context, boolean force) {
        if (!force && globalPlaybackLeases.get() > 0) {
            return;
        }
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREF_SESSIONS, Context.MODE_PRIVATE);
        Map<String, ?> all = sp.getAll();
        if (all.isEmpty()) {
            if (force || !hasActivePlaybackLease()) {
                wipeZipPreviewCache(context);
            }
            return;
        }

        Log.i(TAG, "Watchdog: Restoring protected playback files (count=" + all.size() + ", force=" + force + ")");
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String cleanPath = entry.getKey();
            if (!force) {
                AtomicInteger lease = activeLeases.get(cleanPath);
                if (lease != null && lease.get() > 0) {
                    continue;
                }
            }
            finishPlayback(context, new File(cleanPath));
        }

        // Also wipe any temporary zip preview extracts only when safe
        if (force || !hasActivePlaybackLease()) {
            wipeZipPreviewCache(context);
        }
    }

    public static void wipeZipPreviewCache(@NonNull Context context) {
        ZipPreviewRegistry.clear();
        File previewDir = new File(context.getApplicationContext().getCacheDir(), "zip_preview");
        if (previewDir.exists()) {
            deleteRecursively(previewDir);
        }
    }

    private static void deleteRecursively(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        // noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
