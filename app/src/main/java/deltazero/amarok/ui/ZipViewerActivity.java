package deltazero.amarok.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.CircularProgressIndicator;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import deltazero.amarok.AmarokActivity;
import deltazero.amarok.R;
import deltazero.amarok.mpvex.MpvPlayerActivity;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.ProtectedMediaManager;
import deltazero.amarok.utils.ZipPreviewRegistry;

public class ZipViewerActivity extends AmarokActivity {

    private static final String TAG = "ZipViewerActivity";
    public static final String EXTRA_ZIP_PATH = "extra_zip_path";

    private MaterialToolbar toolbar;
    private RecyclerView recyclerView;
    private CircularProgressIndicator loadingIndicator;
    private TextView tvEmpty;

    private String zipPath;
    private volatile File zipFile;
    private volatile File activePlaybackFile = null;
    private final List<ZipItem> entriesList = new ArrayList<>();
    private ZipEntryAdapter adapter;

    public static void start(@NonNull Context context, @NonNull String path) {
        Intent intent = new Intent(context, ZipViewerActivity.class);
        intent.putExtra(EXTRA_ZIP_PATH, path);
        context.startActivity(intent);
    }

    /**
     * Resolves a zip entry path against a destination directory and throws SecurityException
     * if path traversal ("Zip Slip") escapes the destination canonical root.
     */
    @NonNull
    public static File resolveSafeZipDestination(@NonNull File destDir, @NonNull String entryName)
            throws IOException {
        return ZipPreviewRegistry.resolveSafeDestination(destDir, entryName);
    }

    public static class ZipItem {
        public final String name;
        public final long size;
        public final long compressedSize;
        public final boolean isDirectory;

        public ZipItem(String name, long size, long compressedSize, boolean isDirectory) {
            this.name = name;
            this.size = size;
            this.compressedSize = compressedSize;
            this.isDirectory = isDirectory;
        }
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_zip_viewer);
        applyEdgeToEdgeInsets(findViewById(R.id.zip_appbar));

        toolbar = findViewById(R.id.zip_toolbar);
        recyclerView = findViewById(R.id.zip_recycler_view);
        loadingIndicator = findViewById(R.id.zip_loading);
        tvEmpty = findViewById(R.id.zip_tv_empty);

        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.inflateMenu(R.menu.menu_zip_viewer);
        toolbar.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.menu_zip_extract_all) {
                confirmExtractAll();
                return true;
            } else if (id == R.id.menu_zip_share) {
                shareArchive();
                return true;
            }
            return false;
        });

        zipPath = getIntent().getStringExtra(EXTRA_ZIP_PATH);
        if (zipPath == null || zipPath.isEmpty()) {
            Toast.makeText(this, "Invalid archive path", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        File rawZip = new File(zipPath);
        toolbar.setTitle(FileTreeHelper.getDecodedItemName(rawZip));

        adapter = new ZipEntryAdapter();
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setAdapter(adapter);

        loadZipEntriesAsync(rawZip);
    }

    private void loadZipEntriesAsync(File rawZip) {
        loadingIndicator.setVisibility(View.VISIBLE);
        recyclerView.setVisibility(View.GONE);
        tvEmpty.setVisibility(View.GONE);

        final Context appCtx = getApplicationContext();
        ProtectedMediaManager.executeSerialized(() -> {
            File prepared = ProtectedMediaManager.prepareOrResolveForPlayback(appCtx, rawZip);
            boolean decodeFailed = ProtectedMediaManager.isProtected(prepared);
            List<ZipItem> items = new ArrayList<>();
            if (!decodeFailed && prepared.exists()) {
                ProtectedMediaManager.acquireLease(prepared);
                zipFile = prepared;
                activePlaybackFile = prepared;
                try (ZipFile zf = new ZipFile(prepared)) {
                    Enumeration<? extends ZipEntry> entries = zf.entries();
                    while (entries.hasMoreElements()) {
                        ZipEntry entry = entries.nextElement();
                        items.add(new ZipItem(
                                entry.getName(),
                                Math.max(0, entry.getSize()),
                                Math.max(0, entry.getCompressedSize()),
                                entry.isDirectory()
                        ));
                    }

                    Collections.sort(items, (a, b) -> {
                        if (a.isDirectory != b.isDirectory) return a.isDirectory ? -1 : 1;
                        return a.name.compareToIgnoreCase(b.name);
                    });
                } catch (Exception e) {
                    Log.e(TAG, "Failed reading zip file: " + zipPath, e);
                }
            } else {
                zipFile = null;
                activePlaybackFile = null;
            }

            final long zipLen = zipFile != null ? zipFile.length() : 0;
            AppExecutors.postToMain(() -> {
                if (isFinishing() || isDestroyed()) return;
                loadingIndicator.setVisibility(View.GONE);
                adapter.submitList(items);

                if (decodeFailed) {
                    tvEmpty.setVisibility(View.VISIBLE);
                    Toast.makeText(ZipViewerActivity.this, "Failed to decode protected archive", Toast.LENGTH_SHORT).show();
                } else if (items.isEmpty()) {
                    tvEmpty.setVisibility(View.VISIBLE);
                } else {
                    recyclerView.setVisibility(View.VISIBLE);
                    String sizeFormatted = FileTreeHelper.formatSize(zipLen);
                    toolbar.setSubtitle(String.format(Locale.getDefault(), "%s • %d items", sizeFormatted, items.size()));
                }
            });
        });
    }

    public enum MediaCategory { VIDEO, AUDIO, IMAGE, TEXT, ZIP, OTHER }

    private static MediaCategory categorizeEntry(@NonNull String entryName) {
        String name = new File(entryName).getName();
        if (FileTreeHelper.isVideoFile(name)) return MediaCategory.VIDEO;
        if (FileTreeHelper.isAudioFile(name)) return MediaCategory.AUDIO;
        if (FileTreeHelper.isImageFile(name)) return MediaCategory.IMAGE;
        if (FileTreeHelper.isTextFile(name)) return MediaCategory.TEXT;
        if (FileTreeHelper.isZipFile(name)) return MediaCategory.ZIP;
        return MediaCategory.OTHER;
    }

    /**
     * Collects all sibling entries of the same media category, registers them for lazy
     * on-demand extraction, and returns the playlist plus start index.
     */
    public static int buildCategoryPlaylist(@NonNull File sourceZip,
                                            @NonNull File previewDir,
                                            @NonNull List<ZipItem> allEntries,
                                            @NonNull ZipItem selected,
                                            @NonNull MediaCategory category,
                                            @NonNull ArrayList<String> outPaths,
                                            @NonNull ArrayList<String> outTitles) {
        int startIndex = 0;
        for (ZipItem entry : allEntries) {
            if (entry.isDirectory || categorizeEntry(entry.name) != category) continue;
            try {
                File dest = resolveSafeZipDestination(previewDir, entry.name);
                ZipPreviewRegistry.register(dest, sourceZip, previewDir, entry.name);
                if (Objects.equals(entry.name, selected.name)) {
                    startIndex = outPaths.size();
                }
                outPaths.add(dest.getAbsolutePath());
                outTitles.add(new File(entry.name).getName());
            } catch (Exception e) {
                Log.w(TAG, "Skipping unsafe archive entry: " + entry.name, e);
            }
        }
        return startIndex;
    }

    private void openZipEntry(ZipItem item) {
        if (item.isDirectory || zipFile == null) {
            Toast.makeText(this, "Folder: " + item.name, Toast.LENGTH_SHORT).show();
            return;
        }

        final File currentZip = zipFile;
        final List<ZipItem> snapshotEntries = new ArrayList<>(entriesList);
        final MediaCategory category = categorizeEntry(item.name);

        loadingIndicator.setVisibility(View.VISIBLE);

        AppExecutors.io().execute(() -> {
            File previewDir = new File(getCacheDir(), "zip_preview");
            File target = null;
            ArrayList<String> siblingPaths = new ArrayList<>();
            ArrayList<String> siblingTitles = new ArrayList<>();
            int startIndex = 0;

            try {
                if (!previewDir.exists() && !previewDir.mkdirs()) {
                    throw new IOException("Failed creating preview directory");
                }
                File safeTarget = resolveSafeZipDestination(previewDir, item.name);
                ZipPreviewRegistry.register(safeTarget, currentZip, previewDir, item.name);
                if (ZipPreviewRegistry.ensureExtracted(safeTarget)) {
                    target = safeTarget;
                }

                if (target != null && (category == MediaCategory.VIDEO
                        || category == MediaCategory.AUDIO
                        || category == MediaCategory.IMAGE
                        || category == MediaCategory.TEXT)) {
                    startIndex = buildCategoryPlaylist(
                            currentZip, previewDir, snapshotEntries, item, category, siblingPaths, siblingTitles);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to open zip entry: " + item.name, e);
                target = null;
            }

            final File finalTarget = target;
            final int finalStartIndex = startIndex;
            AppExecutors.postToMain(() -> {
                if (isFinishing() || isDestroyed()) return;
                loadingIndicator.setVisibility(View.GONE);

                if (finalTarget == null || !finalTarget.exists()) {
                    Toast.makeText(ZipViewerActivity.this, "Failed to open entry", Toast.LENGTH_SHORT).show();
                    return;
                }

                String targetPath = finalTarget.getAbsolutePath();
                if (siblingPaths.isEmpty()) {
                    siblingPaths.add(targetPath);
                    siblingTitles.add(finalTarget.getName());
                }

                if (category == MediaCategory.VIDEO) {
                    MpvPlayerActivity.start(ZipViewerActivity.this, siblingPaths, siblingTitles, finalStartIndex, false);
                } else if (category == MediaCategory.AUDIO) {
                    MpvPlayerActivity.start(ZipViewerActivity.this, siblingPaths, siblingTitles, finalStartIndex, true);
                } else if (category == MediaCategory.IMAGE) {
                    ImageViewerActivity.start(ZipViewerActivity.this, siblingPaths, finalStartIndex);
                } else if (category == MediaCategory.TEXT) {
                    TextViewerActivity.start(ZipViewerActivity.this, siblingPaths, finalStartIndex);
                } else if (category == MediaCategory.ZIP) {
                    ZipViewerActivity.start(ZipViewerActivity.this, targetPath);
                } else {
                    try {
                        Uri uri = FileTreeHelper.getFileUri(ZipViewerActivity.this, finalTarget);
                        Intent intent = new Intent(Intent.ACTION_VIEW);
                        intent.setDataAndType(uri, "*/*");
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(Intent.createChooser(intent, "Open file with"));
                    } catch (Exception ex) {
                        Toast.makeText(ZipViewerActivity.this, "No app found to open this file", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        });
    }

    private void confirmExtractAll() {
        if (zipFile == null) return;
        File rawZip = new File(zipPath);
        String baseName = FileTreeHelper.getDecodedItemName(rawZip);
        int dot = baseName.lastIndexOf('.');
        if (dot > 0) baseName = baseName.substring(0, dot);
        File destDir = new File(rawZip.getParentFile(), baseName + "_extracted");

        new MaterialAlertDialogBuilder(this)
                .setTitle("Extract Archive")
                .setMessage("Extract all files to:\n" + destDir.getAbsolutePath())
                .setPositiveButton("Extract", (dialog, which) -> extractAllTo(destDir))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void extractAllTo(File destDir) {
        String[] existingEntries = destDir.exists() ? destDir.list() : null;
        if (existingEntries != null && existingEntries.length > 0) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Folder not empty")
                    .setMessage("The destination folder already contains files. Matching files may be overwritten. Continue?")
                    .setPositiveButton(R.string.confirm, (d, w) -> performExtractAllTo(destDir))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        performExtractAllTo(destDir);
    }

    private void performExtractAllTo(File destDir) {
        if (!destDir.exists() && !destDir.mkdirs()) {
            Toast.makeText(this, "Failed to create destination folder", Toast.LENGTH_SHORT).show();
            return;
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setPadding(56, 48, 56, 48);
        ProgressBar pb = new ProgressBar(this);
        TextView tv = new TextView(this);
        tv.setText("Extracting archive safely…");
        tv.setPadding(36, 12, 0, 0);
        box.addView(pb);
        box.addView(tv);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setView(box)
                .setCancelable(false)
                .create();
        dialog.show();

        AppExecutors.io().execute(() -> {
            boolean success = true;
            try (ZipFile zf = new ZipFile(zipFile)) {
                byte[] buffer = new byte[64 * 1024];
                Enumeration<? extends ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    File outFile = resolveSafeZipDestination(destDir, entry.getName());
                    if (entry.isDirectory()) {
                        if (!outFile.exists() && !outFile.mkdirs()) {
                            throw new IOException("Failed creating directory: " + outFile.getAbsolutePath());
                        }
                    } else {
                        File parent = outFile.getParentFile();
                        if (parent != null && !parent.exists() && !parent.mkdirs()) {
                            throw new IOException("Failed creating parent directory: " + parent.getAbsolutePath());
                        }
                        try (InputStream is = zf.getInputStream(entry);
                             FileOutputStream fos = new FileOutputStream(outFile)) {
                            int read;
                            while ((read = is.read(buffer)) != -1) {
                                fos.write(buffer, 0, read);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Extract all failed", e);
                success = false;
            }

            final boolean res = success;
            AppExecutors.postToMain(() -> {
                if (!isFinishing() && !isDestroyed() && dialog.isShowing()) {
                    dialog.dismiss();
                }
                Toast.makeText(
                        ZipViewerActivity.this,
                        res ? "Extraction complete!" : "Extraction blocked or failed",
                        res ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT
                ).show();
            });
        });
    }

    private void shareArchive() {
        File shareTarget = activePlaybackFile != null && activePlaybackFile.exists()
                ? activePlaybackFile
                : new File(zipPath);
        ProtectedMediaManager.acquireLease(shareTarget);
        try {
            Uri uri = FileTreeHelper.getFileUri(this, shareTarget);
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("application/zip");
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(shareIntent, "Share Archive"));
        } catch (Exception e) {
            ProtectedMediaManager.releaseLease(this, shareTarget);
            Log.e(TAG, "Share failed", e);
            Toast.makeText(this, "Failed to share archive", Toast.LENGTH_SHORT).show();
        }
    }

    private class ZipEntryAdapter extends RecyclerView.Adapter<ZipEntryAdapter.ViewHolder> {

        void submitList(List<ZipItem> newItems) {
            List<ZipItem> oldItems = new ArrayList<>(entriesList);
            DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
                @Override public int getOldListSize() { return oldItems.size(); }
                @Override public int getNewListSize() { return newItems.size(); }
                @Override
                public boolean areItemsTheSame(int oldPos, int newPos) {
                    return Objects.equals(oldItems.get(oldPos).name, newItems.get(newPos).name);
                }
                @Override
                public boolean areContentsTheSame(int oldPos, int newPos) {
                    ZipItem a = oldItems.get(oldPos);
                    ZipItem b = newItems.get(newPos);
                    return a.size == b.size && a.compressedSize == b.compressedSize && a.isDirectory == b.isDirectory;
                }
            });
            entriesList.clear();
            entriesList.addAll(newItems);
            diff.dispatchUpdatesTo(this);
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_zip_entry, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            ZipItem item = entriesList.get(position);
            holder.tvName.setText(item.name);

            if (item.isDirectory) {
                holder.ivIcon.setImageResource(R.drawable.ic_folder);
                holder.tvDetails.setText("Directory");
            } else {
                if (FileTreeHelper.isVideoFile(item.name)) {
                    holder.ivIcon.setImageResource(R.drawable.ic_movie);
                } else if (FileTreeHelper.isAudioFile(item.name)) {
                    holder.ivIcon.setImageResource(R.drawable.ic_audiotrack);
                } else if (FileTreeHelper.isImageFile(item.name)) {
                    holder.ivIcon.setImageResource(R.drawable.ic_image);
                } else if (FileTreeHelper.isTextFile(item.name)) {
                    holder.ivIcon.setImageResource(R.drawable.ic_text_snippet);
                } else if (FileTreeHelper.isZipFile(item.name)) {
                    holder.ivIcon.setImageResource(R.drawable.ic_folder_zip);
                } else {
                    holder.ivIcon.setImageResource(R.drawable.ic_file);
                }

                String uncompressed = FileTreeHelper.formatSize(item.size);
                String compressed = FileTreeHelper.formatSize(item.compressedSize);
                holder.tvDetails.setText(String.format("%s • %s compressed", uncompressed, compressed));
            }

            holder.itemView.setOnClickListener(v -> openZipEntry(item));
        }

        @Override
        public int getItemCount() {
            return entriesList.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            final ImageView ivIcon;
            final TextView tvName, tvDetails;

            ViewHolder(@NonNull View itemView) {
                super(itemView);
                ivIcon = itemView.findViewById(R.id.zip_entry_iv_icon);
                tvName = itemView.findViewById(R.id.zip_entry_tv_name);
                tvDetails = itemView.findViewById(R.id.zip_entry_tv_details);
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        final File toRestore = activePlaybackFile;
        activePlaybackFile = null;
        final Context appCtx = getApplicationContext();
        ProtectedMediaManager.executeSerialized(() -> {
            if (toRestore != null) {
                ProtectedMediaManager.releaseLease(appCtx, toRestore);
            }
            if (!isChangingConfigurations() && !ProtectedMediaManager.hasActivePlaybackLease()) {
                ProtectedMediaManager.wipeZipPreviewCache(appCtx);
            }
        });
    }
}
