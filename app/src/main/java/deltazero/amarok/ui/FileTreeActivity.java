package deltazero.amarok.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import deltazero.amarok.AmarokActivity;
import deltazero.amarok.R;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.FileTreeHelper.FileTreeNode;

public class FileTreeActivity extends AmarokActivity {

    public static final String EXTRA_ROOT_PATH = "extra_root_path";

    private MaterialToolbar toolbar;
    private EditText etSearch;
    private TextView tvStats;
    private Chip chipFilterVideos;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvTree;
    private View llEmpty;
    private TextView tvEmptyTitle, tvEmptyDesc;
    private ProgressBar progressBar;

    private MaterialCardView cardBatchBar;
    private TextView tvBatchCount;
    private MaterialButton btnBatchSelectAll, btnBatchHide, btnBatchUnhide, btnBatchClose;

    private String rootPath;
    private List<FileTreeNode> rootNodes = new ArrayList<>();
    private FileTreeAdapter adapter;
    private int currentFilterMode = FileTreeHelper.FILTER_ALL;
    private String currentSearchQuery = "";
    private boolean areAllExpanded = false;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static void start(Context context, String rootPath) {
        Intent intent = new Intent(context, FileTreeActivity.class);
        intent.putExtra(EXTRA_ROOT_PATH, rootPath);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_file_tree);

        rootPath = getIntent().getStringExtra(EXTRA_ROOT_PATH);
        if (rootPath == null || rootPath.isEmpty()) {
            Toast.makeText(this, "No folder specified", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        initViews();
        loadTree();
    }

    private void initViews() {
        toolbar = findViewById(R.id.tree_toolbar);
        etSearch = findViewById(R.id.tree_et_search);
        tvStats = findViewById(R.id.tree_tv_stats);
        chipFilterVideos = findViewById(R.id.tree_chip_filter_videos);
        swipeRefresh = findViewById(R.id.tree_swipe_refresh);
        rvTree = findViewById(R.id.tree_rv_list);
        llEmpty = findViewById(R.id.tree_ll_empty);
        tvEmptyTitle = findViewById(R.id.tree_tv_empty_title);
        tvEmptyDesc = findViewById(R.id.tree_tv_empty_desc);
        progressBar = findViewById(R.id.tree_progress);

        cardBatchBar = findViewById(R.id.tree_batch_bar);
        tvBatchCount = findViewById(R.id.tree_tv_batch_count);
        btnBatchSelectAll = findViewById(R.id.tree_btn_batch_select_all);
        btnBatchHide = findViewById(R.id.tree_btn_batch_hide);
        btnBatchUnhide = findViewById(R.id.tree_btn_batch_unhide);
        btnBatchClose = findViewById(R.id.tree_btn_batch_close);

        File rootFile = new File(rootPath);
        String folderName = rootFile.getName();
        if (folderName.isEmpty() && rootPath.endsWith(File.separator)) {
            String trimmed = rootPath.substring(0, rootPath.length() - 1);
            folderName = trimmed.substring(trimmed.lastIndexOf(File.separator) + 1);
        }
        toolbar.setTitle(folderName.isEmpty() ? "Vault Tree" : folderName);
        toolbar.setSubtitle(rootPath);
        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.setOnMenuItemClickListener(this::handleMenuClick);

        rvTree.setLayoutManager(new LinearLayoutManager(this));
        adapter = new FileTreeAdapter(this, this::refreshVisibleNodes);
        rvTree.setAdapter(adapter);

        swipeRefresh.setOnRefreshListener(this::loadTree);
        swipeRefresh.setColorSchemeColors(getColor(R.color.midnight_secondary));

        Chip chipAll = findViewById(R.id.tree_chip_filter_all);
        Chip chipVideos = findViewById(R.id.tree_chip_filter_videos);
        Chip chipImages = findViewById(R.id.tree_chip_filter_images);
        Chip chipDocs = findViewById(R.id.tree_chip_filter_docs);
        Chip chipZips = findViewById(R.id.tree_chip_filter_zips);

        if (chipAll != null) chipAll.setOnClickListener(v -> { currentFilterMode = FileTreeHelper.FILTER_ALL; refreshVisibleNodes(); });
        if (chipVideos != null) chipVideos.setOnClickListener(v -> { currentFilterMode = FileTreeHelper.FILTER_VIDEOS; refreshVisibleNodes(); });
        if (chipImages != null) chipImages.setOnClickListener(v -> { currentFilterMode = FileTreeHelper.FILTER_IMAGES; refreshVisibleNodes(); });
        if (chipDocs != null) chipDocs.setOnClickListener(v -> { currentFilterMode = FileTreeHelper.FILTER_DOCS; refreshVisibleNodes(); });
        if (chipZips != null) chipZips.setOnClickListener(v -> { currentFilterMode = FileTreeHelper.FILTER_ARCHIVES; refreshVisibleNodes(); });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                currentSearchQuery = s != null ? s.toString().trim().toLowerCase(Locale.ROOT) : "";
                refreshVisibleNodes();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        btnBatchSelectAll.setOnClickListener(v -> {
            adapter.selectAll();
            refreshVisibleNodes();
        });

        btnBatchClose.setOnClickListener(v -> {
            adapter.setBatchMode(false);
            refreshVisibleNodes();
        });

        btnBatchHide.setOnClickListener(v -> executeBatchOperation(true));
        btnBatchUnhide.setOnClickListener(v -> executeBatchOperation(false));
    }

    private void executeBatchOperation(boolean hide) {
        Set<FileTreeNode> selected = new HashSet<>(adapter.getSelectedNodes());
        if (selected.isEmpty()) {
            Toast.makeText(this, "No items selected", Toast.LENGTH_SHORT).show();
            return;
        }

        progressBar.setVisibility(View.VISIBLE);
        AppExecutors.io().execute(() -> {
            int count = 0;
            for (FileTreeNode node : selected) {
                try {
                    if (hide && !node.isHidden) {
                        File updated = FileTreeHelper.hideSingleItem(this, node.file);
                        node.file = updated;
                        node.displayName = FileTreeHelper.getDecodedItemName(updated);
                        node.isHidden = true;
                        count++;
                    } else if (!hide && node.isHidden) {
                        File updated = FileTreeHelper.unhideSingleItem(this, node.file);
                        node.file = updated;
                        node.displayName = FileTreeHelper.getDecodedItemName(updated);
                        node.isHidden = false;
                        count++;
                    }
                } catch (Exception ignored) {}
            }

            int finalCount = count;
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                progressBar.setVisibility(View.GONE);
                adapter.clearSelection();
                adapter.setBatchMode(false);
                loadTree();
                Toast.makeText(this, (hide ? "Locked " : "Unlocked ") + finalCount + " items", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private boolean handleMenuClick(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_filter_videos) {
            currentFilterMode = (currentFilterMode == FileTreeHelper.FILTER_VIDEOS) ? FileTreeHelper.FILTER_ALL : FileTreeHelper.FILTER_VIDEOS;
            Chip chipVideos = findViewById(R.id.tree_chip_filter_videos);
            if (chipVideos != null) chipVideos.setChecked(currentFilterMode == FileTreeHelper.FILTER_VIDEOS);
            refreshVisibleNodes();
            Toast.makeText(this, currentFilterMode == FileTreeHelper.FILTER_VIDEOS ? "Showing videos only" : "Showing all files", Toast.LENGTH_SHORT).show();
            return true;
        } else if (id == R.id.action_toggle_expand) {
            areAllExpanded = !areAllExpanded;
            setExpansionStateRecursive(rootNodes, areAllExpanded);
            refreshVisibleNodes();
            Toast.makeText(this, areAllExpanded ? "All folders expanded" : "All folders collapsed", Toast.LENGTH_SHORT).show();
            return true;
        } else if (id == R.id.action_batch_mode) {
            boolean newMode = !adapter.isBatchMode();
            adapter.setBatchMode(newMode);
            refreshVisibleNodes();
            Toast.makeText(this, newMode ? "Batch mode enabled: select items" : "Batch mode closed", Toast.LENGTH_SHORT).show();
            return true;
        } else if (id == R.id.action_refresh) {
            loadTree();
            return true;
        } else if (id == R.id.action_open_external) {
            FileTreeHelper.openFolderInFileManager(this, new File(rootPath));
            return true;
        }
        return false;
    }

    private void setExpansionStateRecursive(List<FileTreeNode> nodes, boolean expanded) {
        for (FileTreeNode node : nodes) {
            if (node.isDirectory) {
                node.isExpanded = expanded;
                setExpansionStateRecursive(node.children, expanded);
            }
        }
    }

    private void loadTree() {
        progressBar.setVisibility(View.VISIBLE);
        AppExecutors.io().execute(() -> {
            File rootFile = new File(rootPath);
            List<FileTreeNode> nodes = FileTreeHelper.buildTree(rootFile, 0);

            for (FileTreeNode n : nodes) {
                if (n.isDirectory) n.isExpanded = true;
            }

            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                progressBar.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                rootNodes = nodes;
                refreshVisibleNodes();
            });
        });
    }

    private void refreshVisibleNodes() {
        List<FileTreeNode> flatList = FileTreeHelper.flattenTree(rootNodes, currentFilterMode);

        List<FileTreeNode> filteredList = new ArrayList<>();
        if (!currentSearchQuery.isEmpty()) {
            for (FileTreeNode node : flatList) {
                if (node.displayName.toLowerCase(Locale.ROOT).contains(currentSearchQuery)) {
                    filteredList.add(node);
                }
            }
        } else {
            filteredList = flatList;
        }

        adapter.setItems(filteredList);

        if (adapter.isBatchMode()) {
            cardBatchBar.setVisibility(View.VISIBLE);
            tvBatchCount.setText(adapter.getSelectedNodes().size() + " selected");
        } else {
            cardBatchBar.setVisibility(View.GONE);
        }

        int totalVideos = 0;
        int totalImages = 0;
        int totalTexts = 0;
        int totalZips = 0;
        int totalFiles = 0;
        int totalDirs = 0;
        long totalBytes = 0;

        for (FileTreeNode n : flatList) {
            if (n.isDirectory) {
                totalDirs++;
            } else {
                totalFiles++;
                totalBytes += n.size;
                if (n.isVideo) totalVideos++;
                if (n.isImage) totalImages++;
                if (n.isText) totalTexts++;
                if (n.isZip) totalZips++;
            }
        }

        String stats;
        if (currentFilterMode == FileTreeHelper.FILTER_VIDEOS) {
            stats = String.format(Locale.getDefault(), "%d videos (%s)", totalVideos, FileTreeHelper.formatFileSize(totalBytes));
        } else if (currentFilterMode == FileTreeHelper.FILTER_IMAGES) {
            stats = String.format(Locale.getDefault(), "%d photos/images (%s)", totalImages, FileTreeHelper.formatFileSize(totalBytes));
        } else if (currentFilterMode == FileTreeHelper.FILTER_DOCS) {
            stats = String.format(Locale.getDefault(), "%d documents (%s)", totalTexts, FileTreeHelper.formatFileSize(totalBytes));
        } else if (currentFilterMode == FileTreeHelper.FILTER_ARCHIVES) {
            stats = String.format(Locale.getDefault(), "%d archives (%s)", totalZips, FileTreeHelper.formatFileSize(totalBytes));
        } else {
            stats = String.format(Locale.getDefault(), "%d folders • %d files (%s)", totalDirs, totalFiles, FileTreeHelper.formatFileSize(totalBytes));
        }
        tvStats.setText(stats);

        if (filteredList.isEmpty()) {
            llEmpty.setVisibility(View.VISIBLE);
            if (!currentSearchQuery.isEmpty()) {
                tvEmptyTitle.setText("No results for \"" + currentSearchQuery + "\"");
                tvEmptyDesc.setText("Try searching with a different name or clear the search filter.");
            } else if (currentFilterMode == FileTreeHelper.FILTER_VIDEOS) {
                tvEmptyTitle.setText("No videos found");
                tvEmptyDesc.setText("No video files exist in this folder or its subfolders.");
            } else if (currentFilterMode == FileTreeHelper.FILTER_IMAGES) {
                tvEmptyTitle.setText("No images found");
                tvEmptyDesc.setText("No photo or image files exist in this folder or its subfolders.");
            } else if (currentFilterMode == FileTreeHelper.FILTER_DOCS) {
                tvEmptyTitle.setText("No documents found");
                tvEmptyDesc.setText("No text or document files exist in this folder or its subfolders.");
            } else if (currentFilterMode == FileTreeHelper.FILTER_ARCHIVES) {
                tvEmptyTitle.setText("No archives found");
                tvEmptyDesc.setText("No zip or archive files exist in this folder or its subfolders.");
            } else {
                tvEmptyTitle.setText("Folder is empty");
                tvEmptyDesc.setText("No files or subfolders found inside " + rootPath);
            }
        } else {
            llEmpty.setVisibility(View.GONE);
        }
    }
}
