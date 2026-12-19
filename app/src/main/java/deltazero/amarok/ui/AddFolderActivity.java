package deltazero.amarok.ui;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import deltazero.amarok.AmarokActivity;
import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.SDCardUtil;

public class AddFolderActivity extends AmarokActivity {

    public static final String EXTRA_ADDED_PATHS = "extra_added_paths";

    private File rootDir;
    private File currentDir;
    private final Set<String> selectedPaths = new LinkedHashSet<>();
    private final Map<String, long[]> folderStatsCache = new HashMap<>(); // [fileCount, bytes]

    private TextView tvPath, tvFreeSpace, tvSelectedCount, tvSelectedStats;
    private MaterialButton btnUp, btnConfirm, btnSaf;
    private MaterialSwitch swObfuscate;
    private RecyclerView rvFolders;
    private FolderBrowserAdapter adapter;

    private ActivityResultLauncher<Uri> safLauncher;

    public static void startForResult(@NonNull Activity activity, @NonNull ActivityResultLauncher<Intent> launcher) {
        launcher.launch(new Intent(activity, AddFolderActivity.class));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_folder);
        applyEdgeToEdgeInsets(findViewById(R.id.add_folder_root));

        rootDir = Environment.getExternalStorageDirectory();
        currentDir = rootDir;

        tvPath = findViewById(R.id.add_folder_tv_path);
        tvFreeSpace = findViewById(R.id.add_folder_tv_free);
        tvSelectedCount = findViewById(R.id.add_folder_tv_selected_count);
        tvSelectedStats = findViewById(R.id.add_folder_tv_selected_stats);
        btnUp = findViewById(R.id.add_folder_btn_up);
        btnConfirm = findViewById(R.id.add_folder_btn_confirm);
        btnSaf = findViewById(R.id.add_folder_btn_saf);
        swObfuscate = findViewById(R.id.add_folder_sw_obfuscate);
        rvFolders = findViewById(R.id.add_folder_rv);

        findViewById(R.id.add_folder_btn_back).setOnClickListener(v -> finish());
        btnUp.setOnClickListener(v -> navigateUp());

        swObfuscate.setChecked(PrefMgr.getEnableObfuscateFileHeader());
        swObfuscate.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                PrefMgr.setEnableObfuscateFileHeader(isChecked);
            }
        });

        adapter = new FolderBrowserAdapter();
        rvFolders.setLayoutManager(new LinearLayoutManager(this));
        rvFolders.setAdapter(adapter);

        safLauncher = registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
            if (uri == null) return;
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {}
            String resolved = resolvePathFromTreeUri(uri);
            if (resolved == null) {
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.not_local_storage)
                        .setMessage(R.string.not_local_storage_description)
                        .setPositiveButton(R.string.ok, null)
                        .show();
                return;
            }
            commitPaths(new ArrayList<>(List.of(resolved)));
        });

        btnSaf.setOnClickListener(v -> {
            try {
                safLauncher.launch(null);
            } catch (Exception e) {
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.failed_to_open_doc_tree)
                        .setMessage(R.string.failed_to_open_doc_tree_description)
                        .setPositiveButton(R.string.ok, null)
                        .show();
            }
        });

        btnConfirm.setOnClickListener(v -> commitPaths(new ArrayList<>(selectedPaths)));

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (!navigateUp()) {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        loadFreeSpace();
        loadDirectory(currentDir);
        updateSelectionFooter();
    }

    private void loadFreeSpace() {
        AppExecutors.io().execute(() -> {
            try {
                StatFs statFs = new StatFs(rootDir.getAbsolutePath());
                long freeBytes = statFs.getAvailableBytes();
                String text = FileTreeHelper.formatFileSize(freeBytes) + " free";
                AppExecutors.postToMain(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        tvFreeSpace.setText(text);
                    }
                });
            } catch (Exception ignored) {}
        });
    }

    private void loadDirectory(@NonNull File dir) {
        currentDir = dir;
        tvPath.setText(dir.getAbsolutePath());
        boolean canGoUp = !dir.getAbsolutePath().equals(rootDir.getAbsolutePath()) && dir.getParentFile() != null;
        btnUp.setVisibility(canGoUp ? View.VISIBLE : View.GONE);

        AppExecutors.io().execute(() -> {
            File[] raw = dir.listFiles(file -> file.isDirectory() && !file.getName().startsWith("."));
            List<File> dirs = new ArrayList<>();
            if (raw != null) {
                Arrays.sort(raw, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
                dirs.addAll(Arrays.asList(raw));
            }
            AppExecutors.postToMain(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    adapter.setFolders(dirs);
                }
            });
        });
    }

    private boolean navigateUp() {
        if (currentDir != null && !currentDir.getAbsolutePath().equals(rootDir.getAbsolutePath())) {
            File parent = currentDir.getParentFile();
            if (parent != null && parent.canRead()) {
                loadDirectory(parent);
                return true;
            }
        }
        return false;
    }

    private void toggleSelection(@NonNull File dir) {
        String path = dir.getAbsolutePath();
        if (selectedPaths.contains(path)) {
            selectedPaths.remove(path);
        } else {
            selectedPaths.add(path);
        }
        adapter.notifyDataSetChanged();
        updateSelectionFooter();
    }

    private void updateSelectionFooter() {
        int count = selectedPaths.size();
        btnConfirm.setEnabled(count > 0);
        tvSelectedCount.setText(count + (count == 1 ? " folder selected" : " folders selected"));
        if (count == 0) {
            tvSelectedStats.setText("Tap check icon to select, tap row to browse");
            return;
        }
        long totalFiles = 0;
        long totalBytes = 0;
        for (String p : selectedPaths) {
            long[] stats = folderStatsCache.get(p);
            if (stats != null) {
                totalFiles += stats[0];
                totalBytes += stats[1];
            }
        }
        tvSelectedStats.setText(String.format(Locale.getDefault(), "%d files · %s",
                totalFiles, FileTreeHelper.formatFileSize(totalBytes)));
    }

    private void commitPaths(@NonNull List<String> candidates) {
        Set<String> existing = PrefMgr.getHideFilePath();
        ArrayList<String> newlyAdded = new ArrayList<>();

        for (String candidate : candidates) {
            Path p2 = normalizeAbsolutePath(candidate);
            if (p2 == null) {
                continue;
            }
            String normalizedCandidate = p2.toString();
            String conflictMsg = null;
            for (String p : existing) {
                Path p1 = normalizeAbsolutePath(p);
                if (p1 == null) continue;
                if (p1.startsWith(p2)) {
                    conflictMsg = getString(R.string.path_duplicated_description, normalizedCandidate, p);
                    break;
                } else if (p2.startsWith(p1)) {
                    conflictMsg = getString(R.string.path_duplicated_description, p, normalizedCandidate);
                    break;
                }
            }
            if (conflictMsg != null) {
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.path_duplicated)
                        .setMessage(conflictMsg)
                        .setPositiveButton(R.string.ok, null)
                        .show();
                return;
            }
            existing.add(normalizedCandidate);
            newlyAdded.add(normalizedCandidate);
        }

        PrefMgr.setHideFilePath(existing);
        Intent result = new Intent();
        result.putStringArrayListExtra(EXTRA_ADDED_PATHS, newlyAdded);
        setResult(RESULT_OK, result);
        Toast.makeText(this, newlyAdded.size() + " folder(s) added to vault", Toast.LENGTH_SHORT).show();
        finish();
    }

    @Nullable
    public static Path normalizeAbsolutePath(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            return Paths.get(raw.trim()).toAbsolutePath().normalize();
        } catch (Exception e) {
            return null;
        }
    }

    @Nullable
    public static String[] splitDocumentTreeUriPath(@Nullable String uriPath) {
        if (uriPath == null) return null;
        String[] split = uriPath.split(":", 2);
        return split.length == 2 ? split : null;
    }

    @Nullable
    private String resolvePathFromTreeUri(@NonNull Uri uri) {
        String[] splitUri = splitDocumentTreeUriPath(uri.getPath());
        if (splitUri == null) return null;
        String sdPath = SDCardUtil.getSdCardPathFromUri(this, splitUri);
        if (sdPath != null) return sdPath;
        if ("com.android.externalstorage.documents".equals(uri.getAuthority())) {
            return Environment.getExternalStorageDirectory() + File.separator + splitUri[1];
        }
        return null;
    }

    private class FolderBrowserAdapter extends RecyclerView.Adapter<FolderBrowserAdapter.VH> {
        private List<File> folders = new ArrayList<>();
        private Set<String> vaultPathsCache = new java.util.HashSet<>();

        void setFolders(List<File> list) {
            this.folders = list;
            this.vaultPathsCache = PrefMgr.getHideFilePath();
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_selectable_folder, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            File dir = folders.get(position);
            String absPath = dir.getAbsolutePath();
            String relPath = absPath.startsWith(rootDir.getAbsolutePath())
                    ? absPath.substring(rootDir.getAbsolutePath().length())
                    : absPath;
            if (relPath.isEmpty()) relPath = "/";

            boolean selected = selectedPaths.contains(absPath);
            boolean alreadyInVault = vaultPathsCache.contains(absPath);

            holder.tvName.setText(dir.getName());
            holder.boundPath = absPath;

            if (selected) {
                holder.card.setCardBackgroundColor(getColor(R.color.midnight_surface_container_high));
                holder.card.setStrokeWidth((int) (1.5f * getResources().getDisplayMetrics().density));
                holder.iconBg.setBackgroundTintList(ColorStateList.valueOf(getColor(R.color.midnight_primary_container)));
                holder.ivIcon.setImageTintList(ColorStateList.valueOf(getColor(R.color.midnight_on_primary_container)));
                holder.btnCheck.setImageTintList(ColorStateList.valueOf(getColor(R.color.midnight_primary)));
            } else {
                holder.card.setCardBackgroundColor(getColor(R.color.midnight_surface_container));
                holder.card.setStrokeWidth(0);
                holder.iconBg.setBackgroundTintList(ColorStateList.valueOf(getColor(R.color.midnight_secondary_container)));
                holder.ivIcon.setImageTintList(ColorStateList.valueOf(getColor(R.color.midnight_on_secondary_container)));
                holder.btnCheck.setImageTintList(ColorStateList.valueOf(
                        alreadyInVault ? getColor(R.color.midnight_tertiary) : getColor(R.color.midnight_outline)));
            }

            long[] cached = folderStatsCache.get(absPath);
            if (cached != null) {
                holder.tvMeta.setText(relPath + " · " + cached[0] + " items");
            } else {
                holder.tvMeta.setText(relPath);
                final String targetRel = relPath;
                AppExecutors.io().execute(() -> {
                    long[] stats = computeDirectStats(dir);
                    folderStatsCache.put(absPath, stats);
                    AppExecutors.postToMain(() -> {
                        if (absPath.equals(holder.boundPath)) {
                            holder.tvMeta.setText(targetRel + " · " + stats[0] + " items");
                            if (selectedPaths.contains(absPath)) {
                                updateSelectionFooter();
                            }
                        }
                    });
                });
            }

            holder.btnCheck.setOnClickListener(v -> toggleSelection(dir));
            holder.itemView.setOnClickListener(v -> loadDirectory(dir));
        }

        @Override
        public int getItemCount() {
            return folders.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final MaterialCardView card;
            final View iconBg;
            final ImageView ivIcon;
            final TextView tvName, tvMeta;
            final ImageButton btnCheck;
            String boundPath;

            VH(@NonNull View itemView) {
                super(itemView);
                card = itemView.findViewById(R.id.item_sel_card);
                iconBg = itemView.findViewById(R.id.item_sel_icon_bg);
                ivIcon = itemView.findViewById(R.id.item_sel_icon);
                tvName = itemView.findViewById(R.id.item_sel_name);
                tvMeta = itemView.findViewById(R.id.item_sel_meta);
                btnCheck = itemView.findViewById(R.id.item_sel_btn_check);
            }
        }
    }

    private static long[] computeDirectStats(@NonNull File dir) {
        long count = 0;
        long bytes = 0;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File c : children) {
                if (c.isDirectory()) {
                    count++;
                } else {
                    count++;
                    bytes += c.length();
                }
            }
        }
        return new long[]{count, bytes};
    }
}
