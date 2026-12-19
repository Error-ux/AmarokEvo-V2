package deltazero.amarok.filehider;

import static java.nio.charset.StandardCharsets.UTF_8;
import static deltazero.amarok.filehider.BaseFileHider.ProcessMethod.HIDE;
import static deltazero.amarok.filehider.BaseFileHider.ProcessMethod.UNHIDE;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.utils.FileHiderUtil;
import deltazero.amarok.utils.MediaStoreHelper;

public class ObfuscateFileHider extends BaseFileHider {
    private static final String TAG = "FileHider";
    public static final long MAX_PROCESS_WHOLE_FILE_SIZE_KB = 10L * 1024L;
    public static final long MAX_PROCESS_ENHANCED_WHOLE_FILE_SIZE_KB = 30L * 1024L;
    private static final int WHOLE_FILE_CHUNK_SIZE = 64 * 1024; // 64KB chunk buffer

    public static final int BASE64_TAG = Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING;
    public static final String FILENAME_NO_PROCESS_MARK = "!amk";
    public static final String FILENAME_FULL_PROCESS_MARK = "!amk1";
    public static final String FILENAME_HEADER_PROCESS_MARK = "!amk2";

    public boolean processHeader;
    public boolean processTextFile;
    public boolean processTextFileEnhanced;

    public ObfuscateFileHider(Context context) {
        super(context);
        processHeader = PrefMgr.getEnableObfuscateFileHeader();
        processTextFile = PrefMgr.getEnableObfuscateTextFile();
        processTextFileEnhanced = PrefMgr.getEnableObfuscateTextFileEnhanced();
    }

    @Override
    protected void process(Set<String> targetDirs, ProcessMethod method) throws InterruptedException {
        for (var dir : targetDirs) {
            try {
                processTree(Paths.get(dir), method);
            } catch (InterruptedException e) {
                throw new InterruptedException();
            } catch (Exception e) {
                Log.w(TAG, String.format("Failed to process %s: ", dir), e);
            }
        }
        MediaStoreHelper.scan(context, targetDirs);
    }

    @Override
    public void tryToActive(ActivationCallbackListener activationCallbackListener) {
        activationCallbackListener.onActivateCallback(this.getClass(), true, 0);
    }

    @Override
    public String getName() {
        return "Obfuscate";
    }

    private void processTree(Path targetDir, ProcessMethod method) throws InterruptedException {
        Log.i(TAG, "Start to process file tree: " + targetDir);

        try {
            Files.walkFileTree(targetDir, new SimpleFileVisitor<>() {

                @Override
                public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) {
                    if (Thread.currentThread().isInterrupted()) {
                        Log.w(TAG, "File process interrupted.");
                        return FileVisitResult.TERMINATE;
                    }

                    if (path.getFileName().toString().equals(".nomedia")) {
                        return FileVisitResult.CONTINUE;
                    }

                    boolean shouldProcessHeader = checkShouldProcessHeader(path, method);
                    boolean shouldProcessWhole = checkShouldProcessWhole(path, method);

                    String endingMark = FILENAME_NO_PROCESS_MARK;
                    if (shouldProcessHeader) {
                        endingMark = FILENAME_HEADER_PROCESS_MARK;
                    }
                    if (shouldProcessWhole) {
                        endingMark = FILENAME_FULL_PROCESS_MARK;
                    }

                    try {
                        Path newPath = processFilename(path, method, endingMark);
                        if (newPath != null) {
                            boolean contentOk = true;
                            if (shouldProcessWhole) {
                                contentOk = processWholeFile(newPath);
                            } else if (shouldProcessHeader) {
                                contentOk = processFileHeader(newPath);
                            }
                            // If content transformation failed after rename, roll back filename so state stays consistent
                            if (!contentOk) {
                                try {
                                    Files.move(newPath, path, StandardCopyOption.REPLACE_EXISTING);
                                } catch (IOException rollbackErr) {
                                    Log.e(TAG, "Failed rolling back rename for " + newPath, rollbackErr);
                                }
                            }
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "Failed processing file " + path + ", skipping...", e);
                    }

                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    Log.w(TAG, "Failed visiting file " + file + ", skipping...", exc);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException e) {
                    if (e != null) {
                        Log.w(TAG, "Error encountered while walking dir " + dir + ": " + e);
                    }
                    if (!dir.equals(targetDir)) {
                        try {
                            processFilename(dir, method, FILENAME_NO_PROCESS_MARK);
                        } catch (Exception ex) {
                            Log.w(TAG, "Failed processing dir name " + dir + ", skipping...", ex);
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }
            });

        } catch (IOException e) {
            Log.w(TAG, String.format("While processing '%s': %s", targetDir.getFileName(), e));
        }

        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
    }

    public static final int MAX_FILENAME_BYTES = 255;

    public static boolean isValidFilenameLength(String name) {
        return name != null && !name.isEmpty() && name.getBytes(UTF_8).length <= MAX_FILENAME_BYTES;
    }

    @Nullable
    public static Path processFilename(Path path, ProcessMethod method, String extraEndingMark) {
        String filename = path.getFileName().toString();
        String newFilename = null;
        boolean hasEncoded = FileHiderUtil.checkIsMarkInFilename(filename);

        if (method == HIDE) {
            if (hasEncoded) {
                Log.d(TAG, "Found encoded name: " + filename + ", skip...");
                return null;
            }
            newFilename = "." + Base64.encodeToString(filename.getBytes(UTF_8), BASE64_TAG) + extraEndingMark;
            if (!isValidFilenameLength(newFilename)) {
                Log.w(TAG, "Encoded filename exceeds " + MAX_FILENAME_BYTES + " UTF-8 bytes, skipping: " + filename);
                return null;
            }
            Log.d(TAG, "Encode: " + path + " -> " + newFilename);
        } else if (method == UNHIDE) {
            if (!hasEncoded) {
                Log.w(TAG, "Found not coded name: " + filename + ", skip...");
                return null;
            }
            try {
                newFilename = new String(
                        Base64.decode(FileHiderUtil.stripFilenameExtras(filename), BASE64_TAG), UTF_8
                );
            } catch (IllegalArgumentException e) {
                Log.w(TAG, "Unable to decode: " + filename);
                return null;
            }
            if (!isValidFilenameLength(newFilename)) {
                Log.w(TAG, "Decoded filename exceeds " + MAX_FILENAME_BYTES + " UTF-8 bytes, skipping: " + filename);
                return null;
            }
            Log.d(TAG, "Decode: " + path + " -> " + newFilename);
        }

        if (newFilename == null) {
            return null;
        }

        Path parent = path.getParent();
        Path newPath = (parent != null) ? parent.resolve(newFilename) : Paths.get(newFilename);
        if (Files.exists(newPath) && !newPath.equals(path)) {
            Log.w(TAG, "Destination already exists, skipping rename to avoid data loss: " + newPath);
            return null;
        }

        try {
            return Files.move(path, newPath);
        } catch (IOException e) {
            if (Files.exists(newPath)) {
                Log.w(TAG, "Rename collision avoided for " + newPath, e);
                return null;
            }
            boolean renamed = path.toFile().renameTo(newPath.toFile());
            if (!renamed) {
                Log.w(TAG, "Error when renaming file: " + path + " -> " + newPath, e);
                return null;
            }
            return newPath;
        }
    }

    public static boolean processFileHeader(Path path) {
        Log.d(TAG, "Processing file header: " + path);
        try {
            File file = path.toFile();
            long lastModified = file.lastModified();
            try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
                byte[] bytes = new byte[8];
                int numBytesRead = raf.read(bytes);
                if (numBytesRead > 0) {
                    int numBytesToReplace = Math.min(numBytesRead, 8);
                    for (int i = 0; i < numBytesToReplace; i++) {
                        bytes[i] = (byte) ~bytes[i];
                    }
                    raf.seek(0);
                    raf.write(bytes, 0, numBytesToReplace);
                }
            }
            // noinspection ResultOfMethodCallIgnored
            file.setLastModified(lastModified);
            return true;
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "processFileHeader failed: ", e);
            return false;
        }
    }

    public static boolean processWholeFile(Path path) {
        Log.d(TAG, "Processing whole file: " + path);
        byte[] buffer = new byte[WHOLE_FILE_CHUNK_SIZE];
        try {
            File file = path.toFile();
            long lastModified = file.lastModified();
            try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
                long offset = 0L;
                int numBytesRead;
                while ((numBytesRead = raf.read(buffer)) != -1) {
                    if (numBytesRead == 0) break;
                    for (int i = 0; i < numBytesRead; i++) {
                        buffer[i] = (byte) ~buffer[i];
                    }
                    raf.seek(offset);
                    raf.write(buffer, 0, numBytesRead);
                    offset += numBytesRead;
                    raf.seek(offset);
                }
            }
            // noinspection ResultOfMethodCallIgnored
            file.setLastModified(lastModified);
            return true;
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "processWholeFile failed: ", e);
            return false;
        }
    }

    private boolean checkShouldProcessWhole(Path path, ProcessMethod method) {
        if ((!processHeader) || (!processTextFile)) {
            return false;
        }
        String filename = path.getFileName().toString();
        if (method == HIDE) {
            if (processTextFileEnhanced) {
                return FileHiderUtil.checkIsTextFileEnhanced(path)
                        && FileHiderUtil.getFileSizeKB(path) <= MAX_PROCESS_ENHANCED_WHOLE_FILE_SIZE_KB;
            } else {
                return FileHiderUtil.checkIsTextFile(filename)
                        && FileHiderUtil.getFileSizeKB(path) <= MAX_PROCESS_WHOLE_FILE_SIZE_KB;
            }
        } else {
            return filename.endsWith(FILENAME_FULL_PROCESS_MARK);
        }
    }

    private boolean checkShouldProcessHeader(Path path, ProcessMethod method) {
        String filename = path.getFileName().toString();
        if (method == HIDE) return processHeader;
        else return filename.endsWith(FILENAME_HEADER_PROCESS_MARK);
    }
}
