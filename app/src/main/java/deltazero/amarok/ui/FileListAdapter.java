package deltazero.amarok.ui;

import android.content.Context;
import android.os.Environment;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.TooltipCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textview.MaterialTextView;

import java.io.File;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;
import deltazero.amarok.filehider.ChmodFileHider;
import deltazero.amarok.filehider.NoMediaFileHider;
import deltazero.amarok.filehider.ObfuscateFileHider;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.SecurityUtil;

public class FileListAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public interface OnFilesChangedListener {
        void onFilesChanged();
    }

    public final LinkedList<String> lsPath;
    private final LayoutInflater inflater;
    private final Context context;
    private final boolean showFooter;
    private final Map<String, Long> sizeCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final Set<String> inFlightSizePaths = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Nullable
    private OnFilesChangedListener onFilesChangedListener;

    private static final int TYPE_FILE_ITEM = 0;
    private static final int TYPE_FOOTAGE = 1;

    public FileListAdapter(Context context) {
        this(context, true);
    }

    public FileListAdapter(Context context, boolean showFooter) {
        this.inflater = LayoutInflater.from(context);
        this.showFooter = showFooter;
        this.context = context;
        this.lsPath = new LinkedList<>(SecurityUtil.isDecoyMode()
                ? Collections.emptyList()
                : PrefMgr.getHideFilePath());
    }

    public void setOnFilesChangedListener(@Nullable OnFilesChangedListener listener) {
        this.onFilesChangedListener = listener;
    }

    public void reloadFromPrefs(@Nullable String query) {
        lsPath.clear();
        if (!SecurityUtil.isDecoyMode()) {
            String lower = query == null ? "" : query.trim().toLowerCase();
            for (String path : PrefMgr.getHideFilePath()) {
                if (lower.isEmpty() || path.toLowerCase().contains(lower)) {
                    lsPath.add(path);
                }
            }
        }
        notifyDataSetChanged();
    }

    public long getCachedTotalBytes() {
        long sum = 0;
        for (String p : lsPath) {
            Long s = sizeCache.get(p);
            if (s != null) sum += s;
        }
        return sum;
    }

    public void refreshAllFolderSizesAsync(@NonNull Runnable onComplete) {
        AppExecutors.io().execute(() -> {
            Set<String> all = SecurityUtil.isDecoyMode() ? Collections.emptySet() : PrefMgr.getHideFilePath();
            for (String p : all) {
                sizeCache.put(p, computeFolderSize(new File(p), 0));
            }
            AppExecutors.postToMain(onComplete);
        });
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == TYPE_FOOTAGE)
            return new FootageHolder(inflater.inflate(R.layout.item_hidefiles_footage, parent, false), this);
        return new FileListHolder(inflater.inflate(R.layout.item_hidefiles, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (position >= lsPath.size()) return;
        String currPath = lsPath.get(position);
        FileListHolder fileHolder = (FileListHolder) holder;
        fileHolder.boundPath = currPath;

        String name = currPath;
        if (name.endsWith(File.separator) && name.length() > 1) {
            name = name.substring(0, name.length() - 1);
        }
        int lastSlash = name.lastIndexOf(File.separator);
        if (lastSlash != -1 && lastSlash < name.length() - 1) {
            name = name.substring(lastSlash + 1);
        }
        final String displayFolderName = name;
        fileHolder.tvFolderName.setText(displayFolderName);

        Long cachedSize = sizeCache.get(currPath);
        if (cachedSize != null) {
            fileHolder.tvPath.setText(currPath + " · " + FileTreeHelper.formatFileSize(cachedSize));
        } else {
            fileHolder.tvPath.setText(currPath);
            if (inFlightSizePaths.add(currPath)) {
                AppExecutors.io().execute(() -> {
                    try {
                        long computed = computeFolderSize(new File(currPath), 0);
                        sizeCache.put(currPath, computed);
                        AppExecutors.postToMain(() -> {
                            if (currPath.equals(fileHolder.boundPath)) {
                                fileHolder.tvPath.setText(currPath + " · " + FileTreeHelper.formatFileSize(computed));
                            }
                            if (onFilesChangedListener != null) {
                                onFilesChangedListener.onFilesChanged();
                            }
                        });
                    } finally {
                        inFlightSizePaths.remove(currPath);
                    }
                });
            }
        }

        fileHolder.llPathItem.setOnClickListener(v -> FileTreeActivity.start(context, currPath));
        fileHolder.btnSubfolders.setOnClickListener(v -> FileTreeActivity.start(context, currPath));
        TooltipCompat.setTooltipText(fileHolder.btnSubfolders, "Explore files");

        boolean isFolderHidden = PrefMgr.getCurrentlyHiddenPaths().contains(currPath);
        if (!isFolderHidden) {
            fileHolder.btnVisibility.setIconResource(R.drawable.visibility_off_24dp);
            fileHolder.btnVisibility.setIconTint(context.getColorStateList(R.color.midnight_on_surface_variant));
        } else {
            fileHolder.btnVisibility.setIconResource(R.drawable.lock_black_24dp);
            fileHolder.btnVisibility.setIconTint(context.getColorStateList(R.color.midnight_primary));
        }

        fileHolder.btnOpen.setVisibility(View.VISIBLE);
        fileHolder.btnDelete.setVisibility(View.VISIBLE);
        TooltipCompat.setTooltipText(fileHolder.btnOpen, "Open in File Manager");
        TooltipCompat.setTooltipText(fileHolder.btnVisibility, isFolderHidden ? "Unlock / Show" : "Lock / Hide");
        TooltipCompat.setTooltipText(fileHolder.btnDelete, "Remove from Amarok");

        fileHolder.btnOpen.setOnClickListener(v -> {
            String[] options = {"Explore in Amarok", "Open with External App"};
            new MaterialAlertDialogBuilder(context)
                    .setTitle(displayFolderName)
                    .setItems(options, (dialog, which) -> {
                        if (which == 0) {
                            FileTreeActivity.start(context, currPath);
                        } else {
                            FileTreeHelper.openFolderInFileManager(context, new File(currPath));
                        }
                    })
                    .show();
        });

        fileHolder.btnDelete.setOnClickListener(v -> new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.remove_hide_path)
                .setMessage(context.getString(R.string.remove_hide_path_description, currPath))
                .setPositiveButton(R.string.confirm, (dialog, which) -> {
                    Set<String> hideFilePath = PrefMgr.getHideFilePath();
                    hideFilePath.remove(currPath);
                    PrefMgr.setHideFilePath(hideFilePath);

                    Set<String> currentlyHidden = PrefMgr.getCurrentlyHiddenPaths();
                    currentlyHidden.remove(currPath);
                    PrefMgr.setCurrentlyHiddenPaths(currentlyHidden);

                    lsPath.remove(currPath);
                    sizeCache.remove(currPath);
                    notifyDataSetChanged();
                    if (onFilesChangedListener != null) {
                        onFilesChangedListener.onFilesChanged();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show());

        fileHolder.btnVisibility.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            boolean isHidden = PrefMgr.getCurrentlyHiddenPaths().contains(currPath);
            AppExecutors.io().execute(() -> {
                try {
                    if (!isHidden) {
                        PrefMgr.getFileHider(context).hide(Collections.singleton(currPath));
                        AppExecutors.postToMain(() -> {
                            Set<String> currentlyHidden = PrefMgr.getCurrentlyHiddenPaths();
                            currentlyHidden.add(currPath);
                            PrefMgr.setCurrentlyHiddenPaths(currentlyHidden);
                            notifyDataSetChanged();
                            if (onFilesChangedListener != null) onFilesChangedListener.onFilesChanged();
                            Toast.makeText(context, "Path hidden", Toast.LENGTH_SHORT).show();
                        });
                    } else {
                        PrefMgr.getFileHider(context).unhide(Collections.singleton(currPath));
                        AppExecutors.postToMain(() -> {
                            Set<String> currentlyHidden = PrefMgr.getCurrentlyHiddenPaths();
                            currentlyHidden.remove(currPath);
                            PrefMgr.setCurrentlyHiddenPaths(currentlyHidden);
                            notifyDataSetChanged();
                            if (onFilesChangedListener != null) onFilesChangedListener.onFilesChanged();
                            Toast.makeText(context, "Path revealed", Toast.LENGTH_SHORT).show();
                        });
                    }
                } catch (Exception e) {
                    Log.e("FileListAdapter", "Visibility toggle failed", e);
                    AppExecutors.postToMain(() ->
                            Toast.makeText(context, "Operation failed", Toast.LENGTH_SHORT).show());
                }
            });
        });
    }

    @Override
    public int getItemCount() {
        return showFooter ? (lsPath.size() + 1) : lsPath.size();
    }

    @Override
    public int getItemViewType(int position) {
        if (showFooter && position == lsPath.size())
            return TYPE_FOOTAGE;
        return TYPE_FILE_ITEM;
    }

    public static long computeFolderSize(@Nullable File file, int depth) {
        if (file == null || !file.exists() || depth > 8) return 0;
        if (!file.isDirectory()) return file.length();
        long sum = 0;
        File[] children = file.listFiles();
        if (children != null) {
            for (File c : children) {
                sum += c.isDirectory() ? computeFolderSize(c, depth + 1) : c.length();
            }
        }
        return sum;
    }

    public static void showManualPathDialog(@NonNull Context context, @Nullable Runnable onPathAdded) {
        MaterialAlertDialogBuilder alertBuilder = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.manually_set_path)
                .setMessage(R.string.manually_set_path_description)
                .setNeutralButton(R.string.cancel, null);

        View dlPathInput = LayoutInflater.from(alertBuilder.getContext()).inflate(R.layout.dialog_path_input, null);
        EditText etPathInput = dlPathInput.findViewById(R.id.dialog_path_input_et_input);
        etPathInput.setHint(Environment.getExternalStorageDirectory().getPath() + "/...");

        alertBuilder.setView(dlPathInput)
                .setPositiveButton(R.string.confirm, (dialog, which) -> {
                    String input = Objects.requireNonNull(etPathInput.getText()).toString();

                    switch (input) {
                        case "#nomedia-filehider" -> {
                            PrefMgr.setFileHiderMode(NoMediaFileHider.class);
                            Toast.makeText(context, "NoMedia filehider activated.", Toast.LENGTH_LONG).show();
                            return;
                        }
                        case "#obfuscate-filehider" -> {
                            PrefMgr.setFileHiderMode(ObfuscateFileHider.class);
                            Toast.makeText(context, "Obfuscate filehider activated.", Toast.LENGTH_LONG).show();
                            return;
                        }
                        case "#chmod-filehider" -> {
                            PrefMgr.setFileHiderMode(ChmodFileHider.class);
                            Toast.makeText(context, "Chmod filehider activated.", Toast.LENGTH_LONG).show();
                            return;
                        }
                    }

                    String trimmed = input.trim();
                    String normalized = validateManualPath(trimmed, PrefMgr.getHideFilePath());
                    if (normalized == null) {
                        Toast.makeText(context, R.string.invalid_path, Toast.LENGTH_SHORT).show();
                        return;
                    }

                    Set<String> hideFilePaths = PrefMgr.getHideFilePath();
                    hideFilePaths.add(normalized);
                    PrefMgr.setHideFilePath(hideFilePaths);
                    if (onPathAdded != null) onPathAdded.run();
                })
                .show();
    }

    @Nullable
    public static String validateManualPath(@Nullable String rawInput, @NonNull Set<String> existingPaths) {
        if (rawInput == null) return null;
        String trimmed = rawInput.trim();
        if (trimmed.isEmpty()) return null;
        try {
            java.nio.file.Path p = Paths.get(trimmed);
            if (!p.isAbsolute()) return null;
            java.nio.file.Path normalized = p.normalize();
            String normalizedStr = normalized.toString();
            File f = normalized.toFile();
            if (!f.exists()) return null;
            for (String existing : existingPaths) {
                try {
                    java.nio.file.Path ex = Paths.get(existing).toAbsolutePath().normalize();
                    if (ex.equals(normalized) || normalized.startsWith(ex) || ex.startsWith(normalized)) {
                        return null;
                    }
                } catch (Exception ignored) {}
            }
            return normalizedStr;
        } catch (Exception e) {
            return null;
        }
    }

    public static class FileListHolder extends RecyclerView.ViewHolder {
        public final MaterialTextView tvFolderName, tvPath;
        public final LinearLayout llPathItem;
        public final MaterialButton btnVisibility, btnOpen, btnSubfolders, btnDelete, btnMore;
        String boundPath;

        public FileListHolder(@NonNull View itemView) {
            super(itemView);
            tvFolderName = itemView.findViewById(R.id.hidefile_tv_foldername);
            tvPath = itemView.findViewById(R.id.hidefile_tv_path);
            llPathItem = itemView.findViewById(R.id.hideapp_ll_pathitem);
            btnVisibility = itemView.findViewById(R.id.hidefile_btn_visibility);
            btnOpen = itemView.findViewById(R.id.hidefile_btn_open);
            btnSubfolders = itemView.findViewById(R.id.hidefile_btn_subfolders);
            btnDelete = itemView.findViewById(R.id.hidefile_btn_delete);
            btnMore = itemView.findViewById(R.id.hidefile_btn_more);
        }
    }

    public class FootageHolder extends RecyclerView.ViewHolder {
        public FootageHolder(@NonNull View itemView, FileListAdapter adapter) {
            super(itemView);
            MaterialButton btAddFolder = itemView.findViewById(R.id.hidefiles_bt_add_folder);
            btAddFolder.setOnLongClickListener(v -> {
                showManualPathDialog(context, () -> {
                    adapter.reloadFromPrefs(null);
                    if (adapter.onFilesChangedListener != null) {
                        adapter.onFilesChangedListener.onFilesChanged();
                    }
                });
                return true;
            });
        }
    }
}
