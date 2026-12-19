package deltazero.amarok.utils;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Tracks archive preview entries so viewers (Image, Text, Video/Audio) can lazily extract
 * sibling entries on demand when the user navigates Next / Previous inside a ZIP archive.
 */
public final class ZipPreviewRegistry {

    private static final String TAG = "ZipPreviewRegistry";

    public static final class EntryRef {
        public final File sourceZip;
        public final File previewRoot;
        public final String entryName;

        EntryRef(@NonNull File sourceZip, @NonNull File previewRoot, @NonNull String entryName) {
            this.sourceZip = sourceZip;
            this.previewRoot = previewRoot;
            this.entryName = entryName;
        }
    }

    private static final ConcurrentHashMap<String, EntryRef> ENTRIES = new ConcurrentHashMap<>();

    private ZipPreviewRegistry() {}

    public static void register(@NonNull File targetFile,
                                @NonNull File sourceZip,
                                @NonNull File previewRoot,
                                @NonNull String entryName) {
        ENTRIES.put(targetFile.getAbsolutePath(), new EntryRef(sourceZip, previewRoot, entryName));
    }

    @Nullable
    public static EntryRef get(@NonNull File targetFile) {
        return ENTRIES.get(targetFile.getAbsolutePath());
    }

    public static boolean isRegistered(@NonNull File targetFile) {
        return ENTRIES.containsKey(targetFile.getAbsolutePath());
    }

    public static void clear() {
        ENTRIES.clear();
    }

    /**
     * Resolves a zip entry path against a destination directory and throws SecurityException
     * if path traversal ("Zip Slip") escapes the destination canonical root.
     */
    @NonNull
    public static File resolveSafeDestination(@NonNull File destDir, @NonNull String entryName)
            throws IOException {
        String destCanonical = destDir.getCanonicalPath();
        File target = new File(destDir, entryName);
        String targetCanonical = target.getCanonicalPath();
        String requiredPrefix = destCanonical.endsWith(File.separator)
                ? destCanonical
                : destCanonical + File.separator;
        if (!targetCanonical.equals(destCanonical) && !targetCanonical.startsWith(requiredPrefix)) {
            throw new SecurityException("Blocked Zip-Slip path traversal entry: " + entryName);
        }
        return target;
    }

    /**
     * Extracts the requested entry on demand if it is registered and not already extracted.
     * Writes to a temp sibling file and renames atomically to avoid partially-written previews.
     */
    public static synchronized boolean ensureExtracted(@NonNull File targetFile) {
        if (targetFile.exists() && targetFile.length() > 0) {
            return true;
        }
        EntryRef ref = ENTRIES.get(targetFile.getAbsolutePath());
        if (ref == null || !ref.sourceZip.exists()) {
            return targetFile.exists();
        }

        File tmp = null;
        try (ZipFile zf = new ZipFile(ref.sourceZip)) {
            ZipEntry entry = zf.getEntry(ref.entryName);
            if (entry == null || entry.isDirectory()) {
                return false;
            }
            if (!ref.previewRoot.exists() && !ref.previewRoot.mkdirs()) {
                throw new IOException("Failed creating preview directory");
            }
            File safeDest = resolveSafeDestination(ref.previewRoot, ref.entryName);
            File parent = safeDest.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new IOException("Failed creating entry parent directory");
            }

            tmp = new File(parent, safeDest.getName() + ".part");
            try (InputStream is = zf.getInputStream(entry);
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = is.read(buffer)) != -1) {
                    fos.write(buffer, 0, read);
                }
            }
            if (safeDest.exists()) {
                //noinspection ResultOfMethodCallIgnored
                safeDest.delete();
            }
            if (!tmp.renameTo(safeDest)) {
                throw new IOException("Failed moving extracted entry into place");
            }
            tmp = null;
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Lazy archive extraction failed for " + ref.entryName, e);
            return false;
        } finally {
            if (tmp != null && tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }
}
