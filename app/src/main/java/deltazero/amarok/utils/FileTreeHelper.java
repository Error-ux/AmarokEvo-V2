package deltazero.amarok.utils;

import static java.nio.charset.StandardCharsets.UTF_8;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.util.Base64;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.filehider.BaseFileHider;
import deltazero.amarok.filehider.ObfuscateFileHider;
import deltazero.amarok.mpvex.MpvPlayerActivity;

public class FileTreeHelper {

    private static final String TAG = "FileTreeHelper";

    public interface OnTreeChangeListener {
        void onTreeChanged();
    }

    private static final CopyOnWriteArrayList<OnTreeChangeListener> listeners = new CopyOnWriteArrayList<>();

    public static void registerListener(OnTreeChangeListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public static void unregisterListener(OnTreeChangeListener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    public static void notifyTreeChanged() {
        for (OnTreeChangeListener listener : listeners) {
            try {
                listener.onTreeChanged();
            } catch (Exception ignored) {
            }
        }
    }

    private static final String[] VIDEO_EXTENSIONS = new String[]{
            ".mp4", ".mkv", ".webm", ".avi", ".mov", ".3gp", ".flv",
            ".ts", ".wmv", ".m4v", ".mpg", ".mpeg", ".vob", ".ogv", ".rmvb", ".f4v", ".m2ts"
    };

    private static final String[] AUDIO_EXTENSIONS = new String[]{
            ".mp3", ".m4a", ".aac", ".flac", ".wav", ".ogg", ".opus", ".wma", ".alac", ".aiff", ".ape", ".mka"
    };

    private static final String[] IMAGE_EXTENSIONS = new String[]{
            ".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp", ".svg", ".heic", ".heif", ".avif"
    };

    private static final String[] TEXT_EXTENSIONS = new String[]{
            ".txt", ".log", ".md", ".json", ".xml", ".html", ".htm", ".css", ".js",
            ".java", ".kt", ".py", ".c", ".cpp", ".h", ".sh", ".yaml", ".yml",
            ".ini", ".conf", ".cfg", ".csv", ".tsv", ".properties"
    };

    private static final String[] ZIP_EXTENSIONS = new String[]{
            ".zip", ".apk", ".jar", ".cbz", ".tar", ".gz"
    };

    public static class FileTreeNode {
        public File file;
        public String displayName;
        public boolean isDirectory;
        public boolean isHidden;
        public boolean isVideo;
        public boolean isAudio;
        public boolean isImage;
        public boolean isText;
        public boolean isZip;
        public long size;
        public int depth;
        public boolean isExpanded;
        public List<FileTreeNode> children = new ArrayList<>();
        @Nullable public FileTreeNode parent;

        public int recursiveVideoCount = 0;
        public int recursiveAudioCount = 0;
        public int recursiveImageCount = 0;
        public int recursiveFileCount = 0;

        public FileTreeNode(File file, String displayName, boolean isDirectory, boolean isHidden, int depth) {
            this.file = file;
            this.displayName = displayName;
            this.isDirectory = isDirectory;
            this.isHidden = isHidden;
            this.depth = depth;
            this.size = isDirectory ? 0 : file.length();

            if (!isDirectory) {
                this.isVideo = isVideoFile(displayName);
                this.isAudio = isAudioFile(displayName);
                this.isImage = isImageFile(displayName);
                this.isText = isTextFile(displayName);
                this.isZip = isZipFile(displayName);
            } else {
                this.isVideo = false;
                this.isAudio = false;
                this.isImage = false;
                this.isText = false;
                this.isZip = false;
            }
        }
    }

    public static boolean isHiddenItem(@NonNull File file) {
        String name = file.getName();
        return name.startsWith(".") && FileHiderUtil.checkIsMarkInFilename(name);
    }

    @NonNull
    public static String getDecodedItemName(@NonNull File file) {
        String name = file.getName();
        if (isHiddenItem(file)) {
            try {
                String stripped = FileHiderUtil.stripFilenameExtras(name);
                return new String(Base64.decode(stripped, ObfuscateFileHider.BASE64_TAG), UTF_8);
            } catch (Exception e) {
                Log.w(TAG, "Failed to decode name: " + name, e);
                return name;
            }
        }
        return name;
    }

    public static boolean isVideoFile(@Nullable String filename) {
        if (filename == null) return false;
        String lower = filename.toLowerCase(Locale.ROOT);
        for (String ext : VIDEO_EXTENSIONS) {
            if (lower.endsWith(ext)) return true;
        }
        return false;
    }

    public static boolean isAudioFile(@Nullable String filename) {
        if (filename == null) return false;
        String lower = filename.toLowerCase(Locale.ROOT);
        for (String ext : AUDIO_EXTENSIONS) {
            if (lower.endsWith(ext)) return true;
        }
        return false;
    }

    public static boolean isImageFile(@Nullable String filename) {
        if (filename == null) return false;
        String lower = filename.toLowerCase(Locale.ROOT);
        for (String ext : IMAGE_EXTENSIONS) {
            if (lower.endsWith(ext)) return true;
        }
        return false;
    }

    public static boolean isTextFile(@Nullable String filename) {
        if (filename == null) return false;
        String lower = filename.toLowerCase(Locale.ROOT);
        for (String ext : TEXT_EXTENSIONS) {
            if (lower.endsWith(ext)) return true;
        }
        return false;
    }

    public static boolean isZipFile(@Nullable String filename) {
        if (filename == null) return false;
        String lower = filename.toLowerCase(Locale.ROOT);
        for (String ext : ZIP_EXTENSIONS) {
            if (lower.endsWith(ext)) return true;
        }
        return false;
    }

    public static String formatSize(long bytes) {
        return formatFileSize(bytes);
    }

    public static String formatFileSize(long bytes) {
        if (bytes <= 0) return "0 B";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) {
            return String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0);
        }
        if (bytes < 1024 * 1024 * 1024) {
            return String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format(Locale.getDefault(), "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    /**
     * Unhide only a single file or subfolder.
     */
    @NonNull
    public static File unhideSingleItem(@NonNull Context context, @NonNull File file) {
        if (!file.exists()) return file;

        boolean useObfuscate = PrefMgr.getFileHider(context) instanceof ObfuscateFileHider;

        if (file.isDirectory()) {
            File targetDir = file;
            if (useObfuscate && isHiddenItem(file)) {
                Path renamedPath = ObfuscateFileHider.processFilename(file.toPath(), BaseFileHider.ProcessMethod.UNHIDE, "");
                if (renamedPath != null) {
                    targetDir = renamedPath.toFile();
                }
            }

            try {
                PrefMgr.getFileHider(context).unhide(Collections.singleton(targetDir.getAbsolutePath()));
            } catch (Exception e) {
                Log.w(TAG, "Failed to unhide directory contents: " + targetDir, e);
            }

            MediaStoreHelper.scan(context, Collections.singleton(targetDir.getAbsolutePath()));
            notifyTreeChanged();
            return targetDir;
        }

        if (!isHiddenItem(file)) {
            return file;
        }

        String rawName = file.getName();
        boolean wasHeaderProcessed = rawName.endsWith(ObfuscateFileHider.FILENAME_HEADER_PROCESS_MARK);
        boolean wasFullProcessed = rawName.endsWith(ObfuscateFileHider.FILENAME_FULL_PROCESS_MARK);

        Path newPath = ObfuscateFileHider.processFilename(file.toPath(), BaseFileHider.ProcessMethod.UNHIDE, "");
        if (newPath != null) {
            boolean contentOk = true;
            if (wasFullProcessed) {
                contentOk = ObfuscateFileHider.processWholeFile(newPath);
            } else if (wasHeaderProcessed) {
                contentOk = ObfuscateFileHider.processFileHeader(newPath);
            }
            if (!contentOk) {
                try {
                    java.nio.file.Files.move(newPath, file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception rollbackErr) {
                    Log.e(TAG, "Failed rolling back unhide rename for " + newPath, rollbackErr);
                }
                return file;
            }
            MediaStoreHelper.scan(context, Collections.singleton(newPath.toAbsolutePath().toString()));
            notifyTreeChanged();
            return newPath.toFile();
        }

        return file;
    }

    /**
     * Hide only a single file or subfolder.
     */
    @NonNull
    public static File hideSingleItem(@NonNull Context context, @NonNull File file) {
        if (!file.exists()) return file;

        boolean useObfuscate = PrefMgr.getFileHider(context) instanceof ObfuscateFileHider;

        if (file.isDirectory()) {
            try {
                PrefMgr.getFileHider(context).hide(Collections.singleton(file.getAbsolutePath()));
            } catch (Exception e) {
                Log.w(TAG, "Failed to hide directory contents: " + file, e);
            }

            File targetDir = file;
            if (useObfuscate && !isHiddenItem(file)) {
                Path renamedPath = ObfuscateFileHider.processFilename(file.toPath(), BaseFileHider.ProcessMethod.HIDE, ObfuscateFileHider.FILENAME_NO_PROCESS_MARK);
                if (renamedPath != null) {
                    targetDir = renamedPath.toFile();
                }
            }

            MediaStoreHelper.scan(context, Collections.singleton(targetDir.getAbsolutePath()));
            notifyTreeChanged();
            return targetDir;
        }

        if (!useObfuscate || isHiddenItem(file)) {
            if (!useObfuscate) {
                Log.i(TAG, "Single-file hide skipped: active file hider is not Obfuscate mode");
            }
            return file;
        }

        String endingMark = resolveSingleFileHideMark(
                file.toPath(),
                PrefMgr.getEnableObfuscateFileHeader(),
                PrefMgr.getEnableObfuscateTextFile(),
                PrefMgr.getEnableObfuscateTextFileEnhanced()
        );

        Path newPath = ObfuscateFileHider.processFilename(file.toPath(), BaseFileHider.ProcessMethod.HIDE, endingMark);
        if (newPath != null) {
            boolean contentOk = true;
            if (endingMark.equals(ObfuscateFileHider.FILENAME_FULL_PROCESS_MARK)) {
                contentOk = ObfuscateFileHider.processWholeFile(newPath);
            } else if (endingMark.equals(ObfuscateFileHider.FILENAME_HEADER_PROCESS_MARK)) {
                contentOk = ObfuscateFileHider.processFileHeader(newPath);
            }
            if (!contentOk) {
                try {
                    java.nio.file.Files.move(newPath, file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception rollbackErr) {
                    Log.e(TAG, "Failed rolling back hide rename for " + newPath, rollbackErr);
                }
                return file;
            }
            MediaStoreHelper.scan(context, Collections.singleton(newPath.toAbsolutePath().toString()));
            notifyTreeChanged();
            return newPath.toFile();
        }

        return file;
    }

    public static String resolveSingleFileHideMark(@NonNull Path path,
                                                   boolean processHeader,
                                                   boolean processText,
                                                   boolean processTextEnhanced) {
        if (!processHeader) {
            return ObfuscateFileHider.FILENAME_NO_PROCESS_MARK;
        }
        if (processText) {
            long sizeKB = FileHiderUtil.getFileSizeKB(path);
            if (processTextEnhanced) {
                if (FileHiderUtil.checkIsTextFileEnhanced(path)
                        && sizeKB <= ObfuscateFileHider.MAX_PROCESS_ENHANCED_WHOLE_FILE_SIZE_KB) {
                    return ObfuscateFileHider.FILENAME_FULL_PROCESS_MARK;
                }
            } else {
                String name = path.getFileName() != null ? path.getFileName().toString() : "";
                if (FileHiderUtil.checkIsTextFile(name)
                        && sizeKB <= ObfuscateFileHider.MAX_PROCESS_WHOLE_FILE_SIZE_KB) {
                    return ObfuscateFileHider.FILENAME_FULL_PROCESS_MARK;
                }
            }
        }
        return ObfuscateFileHider.FILENAME_HEADER_PROCESS_MARK;
    }

    /**
     * Build the recursive tree nodes for a directory.
     */
    public static List<FileTreeNode> buildTree(@NonNull File rootDir, int depth) {
        List<FileTreeNode> list = new ArrayList<>();
        if (!rootDir.exists() || !rootDir.isDirectory()) return list;

        File[] files = rootDir.listFiles();
        if (files == null || files.length == 0) return list;

        List<FileTreeNode> dirNodes = new ArrayList<>();
        List<FileTreeNode> fileNodes = new ArrayList<>();

        for (File f : files) {
            String name = f.getName();
            if (name.equals(".nomedia")) continue;

            boolean hidden = isHiddenItem(f);
            String displayName = getDecodedItemName(f);
            boolean isDir = f.isDirectory();

            FileTreeNode node = new FileTreeNode(f, displayName, isDir, hidden, depth);
            if (isDir) {
                node.children = buildTree(f, depth + 1);
                for (FileTreeNode child : node.children) {
                    child.parent = node;
                    node.recursiveVideoCount += child.isVideo ? 1 : child.recursiveVideoCount;
                    node.recursiveAudioCount += child.isAudio ? 1 : child.recursiveAudioCount;
                    node.recursiveImageCount += child.isImage ? 1 : child.recursiveImageCount;
                    node.recursiveFileCount += (!child.isDirectory ? 1 : 0) + child.recursiveFileCount;
                }
                dirNodes.add(node);
            } else {
                fileNodes.add(node);
            }
        }

        Collections.sort(dirNodes, (a, b) -> a.displayName.compareToIgnoreCase(b.displayName));
        Collections.sort(fileNodes, (a, b) -> {
            if (a.isVideo != b.isVideo) return a.isVideo ? -1 : 1;
            return a.displayName.compareToIgnoreCase(b.displayName);
        });

        list.addAll(dirNodes);
        list.addAll(fileNodes);
        return list;
    }

    public static final int FILTER_ALL = 0;
    public static final int FILTER_VIDEOS = 1;
    public static final int FILTER_IMAGES = 2;
    public static final int FILTER_DOCS = 3;
    public static final int FILTER_ARCHIVES = 4;

    public static List<FileTreeNode> flattenTree(List<FileTreeNode> rootNodes, boolean videosOnly) {
        return flattenTree(rootNodes, videosOnly ? FILTER_VIDEOS : FILTER_ALL);
    }

    public static List<FileTreeNode> flattenTree(List<FileTreeNode> rootNodes, int filterMode) {
        List<FileTreeNode> visibleList = new ArrayList<>();
        for (FileTreeNode node : rootNodes) {
            addNodeToFlatList(visibleList, node, filterMode);
        }
        return visibleList;
    }

    private static void addNodeToFlatList(List<FileTreeNode> list, FileTreeNode node, int filterMode) {
        if (filterMode == FILTER_VIDEOS) {
            if (!node.isDirectory && !node.isVideo && !node.isAudio) return;
            if (node.isDirectory && node.recursiveVideoCount == 0 && node.recursiveAudioCount == 0) return;
        } else if (filterMode == FILTER_IMAGES) {
            if (!node.isDirectory && !node.isImage) return;
            if (node.isDirectory && node.recursiveImageCount == 0) return;
        } else if (filterMode == FILTER_DOCS) {
            if (!node.isDirectory && !node.isText) return;
        } else if (filterMode == FILTER_ARCHIVES) {
            if (!node.isDirectory && !node.isZip) return;
        }

        list.add(node);
        if (node.isDirectory && node.isExpanded) {
            for (FileTreeNode child : node.children) {
                addNodeToFlatList(list, child, filterMode);
            }
        }
    }

    public static final int INTENT_PLAYLIST_THRESHOLD = 150;
    private static final java.util.Map<String, PlaylistPayload> PLAYLIST_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    public record PlaylistPayload(ArrayList<String> paths, ArrayList<String> titles) {}

    public static String stashPlaylist(@NonNull ArrayList<String> paths, @Nullable ArrayList<String> titles) {
        String token = java.util.UUID.randomUUID().toString();
        PLAYLIST_CACHE.put(token, new PlaylistPayload(new ArrayList<>(paths),
                titles != null ? new ArrayList<>(titles) : null));
        return token;
    }

    @Nullable
    public static PlaylistPayload consumePlaylist(@Nullable String token) {
        if (token == null || token.isEmpty()) return null;
        return PLAYLIST_CACHE.remove(token);
    }

    public static void openVideoPlayer(@NonNull Context context, @NonNull File file, @Nullable List<File> playlistFiles) {
        ArrayList<String> paths = new ArrayList<>();
        ArrayList<String> titles = new ArrayList<>();
        int startIndex = 0;
        if (playlistFiles != null && !playlistFiles.isEmpty()) {
            for (File f : playlistFiles) {
                if (f.getAbsolutePath().equals(file.getAbsolutePath())) {
                    startIndex = paths.size();
                }
                paths.add(f.getAbsolutePath());
                titles.add(getDecodedItemName(f));
            }
        }
        if (paths.isEmpty()) {
            paths.add(file.getAbsolutePath());
            titles.add(getDecodedItemName(file));
        }
        MpvPlayerActivity.start(context, paths, titles, startIndex, isAudioFile(getDecodedItemName(file)));
    }

    public static void openAudioPlayer(@NonNull Context context, @NonNull File file, @Nullable List<File> playlistFiles) {
        ArrayList<String> paths = new ArrayList<>();
        ArrayList<String> titles = new ArrayList<>();
        int startIndex = 0;
        if (playlistFiles != null && !playlistFiles.isEmpty()) {
            for (File f : playlistFiles) {
                if (f.getAbsolutePath().equals(file.getAbsolutePath())) {
                    startIndex = paths.size();
                }
                paths.add(f.getAbsolutePath());
                titles.add(getDecodedItemName(f));
            }
        }
        if (paths.isEmpty()) {
            paths.add(file.getAbsolutePath());
            titles.add(getDecodedItemName(file));
        }
        MpvPlayerActivity.start(context, paths, titles, startIndex, true);
    }

    /**
     * Open media or documents in-app (videos, audio, images, texts, zips) with continuous folder browsing.
     */
    public static void openFileInApp(@NonNull Context context, @NonNull FileTreeNode node, @NonNull List<FileTreeNode> siblings) {
        if (node.isDirectory) return;

        if (node.isVideo) {
            ArrayList<String> videoPaths = new ArrayList<>();
            ArrayList<String> videoTitles = new ArrayList<>();
            int startIndex = 0;
            for (FileTreeNode sibling : siblings) {
                if (!sibling.isDirectory && sibling.isVideo) {
                    if (sibling.file.getAbsolutePath().equals(node.file.getAbsolutePath())) {
                        startIndex = videoPaths.size();
                    }
                    videoPaths.add(sibling.file.getAbsolutePath());
                    videoTitles.add(sibling.displayName);
                }
            }
            if (videoPaths.isEmpty()) {
                videoPaths.add(node.file.getAbsolutePath());
                videoTitles.add(node.displayName);
            }
            MpvPlayerActivity.start(context, videoPaths, videoTitles, startIndex, false);
        } else if (node.isAudio) {
            ArrayList<String> audioPaths = new ArrayList<>();
            ArrayList<String> audioTitles = new ArrayList<>();
            int startIndex = 0;
            for (FileTreeNode sibling : siblings) {
                if (!sibling.isDirectory && sibling.isAudio) {
                    if (sibling.file.getAbsolutePath().equals(node.file.getAbsolutePath())) {
                        startIndex = audioPaths.size();
                    }
                    audioPaths.add(sibling.file.getAbsolutePath());
                    audioTitles.add(sibling.displayName);
                }
            }
            if (audioPaths.isEmpty()) {
                audioPaths.add(node.file.getAbsolutePath());
                audioTitles.add(node.displayName);
            }
            MpvPlayerActivity.start(context, audioPaths, audioTitles, startIndex, true);
        } else if (node.isImage) {
            ArrayList<String> imagePaths = new ArrayList<>();
            int startIndex = 0;
            for (FileTreeNode sibling : siblings) {
                if (!sibling.isDirectory && sibling.isImage) {
                    if (sibling.file.getAbsolutePath().equals(node.file.getAbsolutePath())) {
                        startIndex = imagePaths.size();
                    }
                    imagePaths.add(sibling.file.getAbsolutePath());
                }
            }
            if (imagePaths.isEmpty()) imagePaths.add(node.file.getAbsolutePath());
            deltazero.amarok.ui.ImageViewerActivity.start(context, imagePaths, startIndex);
        } else if (node.isText) {
            ArrayList<String> textPaths = new ArrayList<>();
            int startIndex = 0;
            for (FileTreeNode sibling : siblings) {
                if (!sibling.isDirectory && sibling.isText) {
                    if (sibling.file.getAbsolutePath().equals(node.file.getAbsolutePath())) {
                        startIndex = textPaths.size();
                    }
                    textPaths.add(sibling.file.getAbsolutePath());
                }
            }
            if (textPaths.isEmpty()) textPaths.add(node.file.getAbsolutePath());
            deltazero.amarok.ui.TextViewerActivity.start(context, textPaths, startIndex);
        } else if (node.isZip) {
            deltazero.amarok.ui.ZipViewerActivity.start(context, node.file.getAbsolutePath());
        } else {
            openFileWithNativeChooser(context, node.file, null);
        }
    }

    public static Uri getFileUri(@NonNull Context context, @NonNull File file) {
        return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
    }

    @NonNull
    public static String getMimeType(@NonNull File file) {
        String name = file.getName();
        if (isHiddenItem(file)) {
            name = getDecodedItemName(file);
        }
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (mime != null) return mime;
        }
        if (isVideoFile(name)) return "video/*";
        if (isAudioFile(name)) return "audio/*";
        if (isImageFile(name)) return "image/*";
        if (isTextFile(name)) return "text/plain";
        if (isZipFile(name)) return "application/zip";
        return "*/*";
    }

    public static void openFileWithNativeChooser(@NonNull Context context, @NonNull File file, @Nullable String explicitMime) {
        final Context appCtx = context.getApplicationContext();
        ProtectedMediaManager.executeSerialized(() -> {
            try {
                boolean wasProtected = ProtectedMediaManager.isProtected(file);
                File readyFile = ProtectedMediaManager.prepareOrResolveForPlayback(appCtx, file);
                if (wasProtected && ProtectedMediaManager.isProtected(readyFile)) {
                    throw new IOException("Could not decode protected file");
                }
                if (wasProtected || ProtectedMediaManager.findActiveCleanFile(appCtx, file) != null) {
                    // Hold a lease so transient lifecycle restores don't wipe/re-hide while external app reads it
                    ProtectedMediaManager.acquireLease(readyFile);
                }
                Uri uri = getFileUri(appCtx, readyFile);
                String mime = explicitMime != null ? explicitMime : getMimeType(readyFile);

                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, mime);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);

                Intent chooser = Intent.createChooser(intent, "Open with");
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                AppExecutors.postToMain(() -> {
                    try {
                        context.startActivity(chooser);
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to launch native Open With chooser", e);
                        Toast.makeText(appCtx, "No application available to open this file", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Failed preparing file for Open With chooser", e);
                AppExecutors.postToMain(() ->
                        Toast.makeText(appCtx, "No application available to open this file", Toast.LENGTH_SHORT).show());
            }
        });
    }

    public static void playVideoExternal(@NonNull Context context, @NonNull File videoFile) {
        openFileWithNativeChooser(context, videoFile, "video/*");
    }

    public static boolean openFolderInFileManager(@NonNull Context context, @NonNull File folder) {
        if (!folder.exists()) {
            Toast.makeText(context, "Folder does not exist", Toast.LENGTH_SHORT).show();
            return false;
        }

        String path = folder.getAbsolutePath();
        String primaryPrefix = Environment.getExternalStorageDirectory().getAbsolutePath();
        try {
            String rel = path.startsWith(primaryPrefix) ? path.substring(primaryPrefix.length()) : "";
            if (rel.startsWith("/")) rel = rel.substring(1);
            String docId = "primary:" + rel;

            Uri docUri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", docId);
            Intent docIntent = new Intent(Intent.ACTION_VIEW);
            docIntent.setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR);
            docIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(docIntent);
            return true;
        } catch (Exception e) {
            Log.d(TAG, "DocumentsUI docUri attempt failed: " + e.getMessage());
        }

        try {
            String rel = path.startsWith(primaryPrefix) ? path.substring(primaryPrefix.length()) : "";
            if (rel.startsWith("/")) rel = rel.substring(1);
            String docId = "primary:" + rel;

            Uri treeUri = DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", docId);
            Intent treeIntent = new Intent(Intent.ACTION_VIEW);
            treeIntent.setDataAndType(treeUri, DocumentsContract.Document.MIME_TYPE_DIR);
            treeIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(treeIntent);
            return true;
        } catch (Exception e) {
            Log.d(TAG, "DocumentsUI treeUri attempt failed: " + e.getMessage());
        }

        try {
            Uri fpUri = getFileUri(context, folder);
            Intent fpIntent = new Intent(Intent.ACTION_VIEW);
            fpIntent.setDataAndType(fpUri, "vnd.android.document/directory");
            fpIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(Intent.createChooser(fpIntent, "Open Folder With"));
            return true;
        } catch (Exception e) {
            Log.d(TAG, "FileProvider directory attempt failed: " + e.getMessage());
        }

        try {
            Uri fpUri = getFileUri(context, folder);
            Intent fpIntent = new Intent(Intent.ACTION_VIEW);
            fpIntent.setDataAndType(fpUri, "*/*");
            fpIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(Intent.createChooser(fpIntent, "Open Folder With"));
            return true;
        } catch (Exception e) {
            Log.d(TAG, "FileProvider */* attempt failed: " + e.getMessage());
        }

        Toast.makeText(context, "No external file manager found. Opening built-in explorer.", Toast.LENGTH_SHORT).show();
        deltazero.amarok.ui.FileTreeActivity.start(context, folder.getAbsolutePath());
        return false;
    }
}
