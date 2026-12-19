package deltazero.amarok.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import deltazero.amarok.R;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.FileTreeHelper.FileTreeNode;
import deltazero.amarok.utils.ThumbnailLoader;

public class FileTreeAdapter extends RecyclerView.Adapter<FileTreeAdapter.ViewHolder> {

    public interface OnTreeModifiedListener {
        void onTreeModified();
    }

    private final Context context;
    private final List<FileTreeNode> items = new ArrayList<>();
    private final OnTreeModifiedListener modifyListener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean isBatchMode = false;
    private final Set<FileTreeNode> selectedNodes = new HashSet<>();

    public FileTreeAdapter(Context context, OnTreeModifiedListener modifyListener) {
        this.context = context;
        this.modifyListener = modifyListener;
    }

    private record NodeSnapshot(String path, boolean isHidden, boolean isExpanded, String displayName) {
        static NodeSnapshot from(FileTreeNode n) {
            return new NodeSnapshot(n.file.getAbsolutePath(), n.isHidden, n.isExpanded, n.displayName);
        }
    }

    private final List<NodeSnapshot> snapshots = new ArrayList<>();

    public void setItems(List<FileTreeNode> newItems) {
        List<NodeSnapshot> oldSnaps = new ArrayList<>(snapshots);
        List<NodeSnapshot> newSnaps = new ArrayList<>(newItems.size());
        for (FileTreeNode n : newItems) {
            newSnaps.add(NodeSnapshot.from(n));
        }
        DiffUtil.DiffResult diffResult = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return oldSnaps.size();
            }

            @Override
            public int getNewListSize() {
                return newSnaps.size();
            }

            @Override
            public boolean areItemsTheSame(int oldItemPosition, int newItemPosition) {
                return Objects.equals(oldSnaps.get(oldItemPosition).path, newSnaps.get(newItemPosition).path);
            }

            @Override
            public boolean areContentsTheSame(int oldItemPosition, int newItemPosition) {
                return Objects.equals(oldSnaps.get(oldItemPosition), newSnaps.get(newItemPosition));
            }
        });
        items.clear();
        items.addAll(newItems);
        snapshots.clear();
        snapshots.addAll(newSnaps);
        diffResult.dispatchUpdatesTo(this);
    }

    public void setBatchMode(boolean active) {
        this.isBatchMode = active;
        if (!active) {
            selectedNodes.clear();
        }
        notifyDataSetChanged();
    }

    public boolean isBatchMode() {
        return isBatchMode;
    }

    public Set<FileTreeNode> getSelectedNodes() {
        return selectedNodes;
    }

    public void selectAll() {
        selectedNodes.addAll(items);
        notifyDataSetChanged();
    }

    public void clearSelection() {
        selectedNodes.clear();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_file_tree_node, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        FileTreeNode node = items.get(position);

        int indentDp = Math.min(node.depth * 10, 40);
        int indentPx = (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                indentDp,
                context.getResources().getDisplayMetrics()
        );
        holder.viewIndent.getLayoutParams().width = indentPx;
        holder.viewIndent.requestLayout();

        holder.tvName.setText(node.displayName);

        if (isBatchMode) {
            holder.cbSelect.setVisibility(View.VISIBLE);
            holder.cbSelect.setChecked(selectedNodes.contains(node));
            View.OnClickListener toggleSelect = v -> {
                if (selectedNodes.contains(node)) {
                    selectedNodes.remove(node);
                } else {
                    selectedNodes.add(node);
                }
                holder.cbSelect.setChecked(selectedNodes.contains(node));
                if (modifyListener != null) modifyListener.onTreeModified();
            };
            holder.cbSelect.setOnClickListener(toggleSelect);
            holder.itemView.setOnClickListener(toggleSelect);
            holder.llContainer.setOnClickListener(toggleSelect);
            holder.btnPlay.setVisibility(View.GONE);
            holder.btnOpen.setVisibility(View.GONE);
            holder.btnVisibility.setVisibility(View.GONE);
        } else {
            holder.cbSelect.setVisibility(View.GONE);
            holder.btnVisibility.setVisibility(View.VISIBLE);
        }

        if (node.isHidden) {
            holder.tvStatusBadge.setText("LOCKED");
            holder.tvStatusBadge.setTextColor(context.getColor(R.color.midnight_secondary));
            holder.tvStatusBadge.setBackgroundTintList(ColorStateList.valueOf(0x33D4BBFF));
            holder.btnVisibility.setIconResource(R.drawable.lock_black_24dp);
            holder.btnVisibility.setIconTint(ColorStateList.valueOf(context.getColor(R.color.midnight_secondary)));
        } else {
            holder.tvStatusBadge.setText("VISIBLE");
            holder.tvStatusBadge.setTextColor(context.getColor(R.color.midnight_on_surface));
            holder.tvStatusBadge.setBackgroundTintList(ColorStateList.valueOf(0x22FFFFFF));
            holder.btnVisibility.setIconResource(R.drawable.visibility_off_24dp);
            holder.btnVisibility.setIconTint(ColorStateList.valueOf(context.getColor(R.color.midnight_on_surface_variant)));
        }

        if (node.isDirectory) {
            holder.ivChevron.setVisibility(View.VISIBLE);
            holder.ivChevron.setImageResource(node.isExpanded ? R.drawable.ic_chevron_down : R.drawable.ic_chevron_right);
            holder.ivIcon.setImageResource(R.drawable.ic_folder);
            holder.ivIcon.setImageTintList(ColorStateList.valueOf(context.getColor(R.color.midnight_primary)));
            holder.ivIcon.setPadding(8, 8, 8, 8);
            holder.flIconContainer.setBackgroundTintList(ColorStateList.valueOf(0x26EDE1FF));

            int vidCount = node.recursiveVideoCount;
            int childCount = node.children.size();
            String details = "";
            if (vidCount > 0) {
                details += vidCount + " " + (vidCount == 1 ? "video" : "videos") + " • ";
            }
            details += childCount + " " + (childCount == 1 ? "item" : "items");
            holder.tvDetails.setText(details);

            holder.btnPlay.setVisibility(View.GONE);
            holder.btnOpen.setVisibility(isBatchMode ? View.GONE : View.VISIBLE);
            holder.btnOpen.setOnClickListener(v -> FileTreeHelper.openFolderInFileManager(context, node.file));
            androidx.appcompat.widget.TooltipCompat.setTooltipText(holder.btnOpen, "Open in File Manager");

            if (!isBatchMode) {
                View.OnClickListener toggleExpand = v -> {
                    node.isExpanded = !node.isExpanded;
                    if (modifyListener != null) modifyListener.onTreeModified();
                };
                holder.itemView.setOnClickListener(toggleExpand);
                holder.llContainer.setOnClickListener(toggleExpand);
                holder.ivChevron.setOnClickListener(toggleExpand);

                View.OnLongClickListener folderLongClick = v -> {
                    new MaterialAlertDialogBuilder(context)
                            .setTitle(node.displayName)
                            .setItems(new String[]{"Open in System File Manager", node.isExpanded ? "Collapse Folder" : "Expand Folder"}, (dialog, which) -> {
                                if (which == 0) {
                                    FileTreeHelper.openFolderInFileManager(context, node.file);
                                } else {
                                    node.isExpanded = !node.isExpanded;
                                    if (modifyListener != null) modifyListener.onTreeModified();
                                }
                            })
                            .show();
                    return true;
                };
                holder.itemView.setOnLongClickListener(folderLongClick);
                holder.llContainer.setOnLongClickListener(folderLongClick);

                holder.btnVisibility.setOnClickListener(v -> toggleItemVisibility(node));
            }

        } else {
            holder.ivChevron.setVisibility(View.GONE);

            if (node.isVideo || node.isAudio) {
                holder.btnPlay.setVisibility(isBatchMode ? View.GONE : View.VISIBLE);
                holder.flIconContainer.setBackgroundTintList(ColorStateList.valueOf(0x33D4BBFF));

                if (node.isVideo && !node.isHidden) {
                    holder.ivIcon.setImageTintList(null);
                    holder.ivIcon.setPadding(0, 0, 0, 0);
                    ThumbnailLoader.loadVideoThumbnail(node.file, holder.ivIcon);
                } else {
                    holder.ivIcon.setPadding(8, 8, 8, 8);
                    holder.ivIcon.setImageResource(node.isAudio ? R.drawable.ic_play_circle : R.drawable.ic_movie);
                    holder.ivIcon.setImageTintList(ColorStateList.valueOf(context.getColor(R.color.midnight_secondary)));
                }

                if (!isBatchMode) {
                    View.OnClickListener playAction = v -> openFileWithCheck(node);
                    holder.btnPlay.setOnClickListener(playAction);
                    holder.itemView.setOnClickListener(playAction);
                    holder.llContainer.setOnClickListener(playAction);
                }
            } else {
                holder.ivIcon.setPadding(8, 8, 8, 8);
                if (node.isImage) {
                    holder.flIconContainer.setBackgroundTintList(ColorStateList.valueOf(0x26EDE1FF));
                    if (!node.isHidden) {
                        holder.ivIcon.setImageTintList(null);
                        holder.ivIcon.setPadding(0, 0, 0, 0);
                        ThumbnailLoader.loadImageThumbnail(node.file, holder.ivIcon);
                    } else {
                        holder.ivIcon.setImageResource(R.drawable.ic_image);
                        holder.ivIcon.setImageTintList(ColorStateList.valueOf(context.getColor(R.color.midnight_primary)));
                    }
                } else if (node.isText) {
                    holder.ivIcon.setImageResource(R.drawable.ic_text_snippet);
                    holder.ivIcon.setImageTintList(ColorStateList.valueOf(context.getColor(R.color.midnight_secondary)));
                    holder.flIconContainer.setBackgroundTintList(ColorStateList.valueOf(0x26D4BBFF));
                } else if (node.isZip) {
                    holder.ivIcon.setImageResource(R.drawable.ic_folder_zip);
                    holder.ivIcon.setImageTintList(ColorStateList.valueOf(context.getColor(R.color.midnight_primary)));
                    holder.flIconContainer.setBackgroundTintList(ColorStateList.valueOf(0x26EDE1FF));
                } else {
                    holder.ivIcon.setImageResource(R.drawable.ic_file);
                    holder.ivIcon.setImageTintList(ColorStateList.valueOf(context.getColor(R.color.midnight_on_surface_variant)));
                    holder.flIconContainer.setBackgroundTintList(ColorStateList.valueOf(0x19FFFFFF));
                }

                holder.btnPlay.setVisibility(View.GONE);
                holder.btnOpen.setVisibility(View.GONE);

                if (!isBatchMode) {
                    View.OnClickListener fileClick = v -> openFileWithCheck(node);
                    holder.itemView.setOnClickListener(fileClick);
                    holder.llContainer.setOnClickListener(fileClick);
                }
            }

            holder.tvDetails.setText(FileTreeHelper.formatFileSize(node.size));

            if (!isBatchMode) {
                holder.btnVisibility.setOnClickListener(v -> toggleItemVisibility(node));

                View.OnLongClickListener fileLongClick = v -> {
                    String[] options = new String[]{
                            "Open in Amarok",
                            "Open with... (External App)",
                            node.isHidden ? "Unlock / Reveal File" : "Lock / Hide File"
                    };
                    new MaterialAlertDialogBuilder(context)
                            .setTitle(node.displayName)
                            .setItems(options, (dialog, which) -> {
                                if (which == 0) {
                                    FileTreeHelper.openFileInApp(context, node, items);
                                } else if (which == 1) {
                                    FileTreeHelper.openFileWithNativeChooser(context, node.file, null);
                                } else {
                                    toggleItemVisibility(node);
                                }
                            })
                            .show();
                    return true;
                };
                holder.itemView.setOnLongClickListener(fileLongClick);
                holder.llContainer.setOnLongClickListener(fileLongClick);
            }
        }
    }

    private void openFileWithCheck(FileTreeNode node) {
        FileTreeHelper.openFileInApp(context, node, items);
    }

    private void toggleItemVisibility(FileTreeNode node) {
        AppExecutors.io().execute(() -> {
            try {
                if (node.isHidden) {
                    File updated = FileTreeHelper.unhideSingleItem(context, node.file);
                    mainHandler.post(() -> {
                        node.file = updated;
                        node.displayName = FileTreeHelper.getDecodedItemName(updated);
                        node.isHidden = false;
                        Toast.makeText(context, "Unhidden: " + node.displayName, Toast.LENGTH_SHORT).show();
                        if (modifyListener != null) modifyListener.onTreeModified();
                    });
                } else {
                    File updated = FileTreeHelper.hideSingleItem(context, node.file);
                    mainHandler.post(() -> {
                        node.file = updated;
                        node.displayName = FileTreeHelper.getDecodedItemName(updated);
                        node.isHidden = true;
                        Toast.makeText(context, "Hidden: " + node.displayName, Toast.LENGTH_SHORT).show();
                        if (modifyListener != null) modifyListener.onTreeModified();
                    });
                }
            } catch (Exception e) {
                mainHandler.post(() -> Toast.makeText(context, "Operation failed", Toast.LENGTH_SHORT).show());
            }
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        public View viewIndent, llContainer;
        public MaterialCheckBox cbSelect;
        public ImageView ivChevron, ivIcon;
        public FrameLayout flIconContainer;
        public TextView tvName, tvDetails, tvStatusBadge;
        public MaterialButton btnPlay, btnVisibility, btnOpen;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            viewIndent = itemView.findViewById(R.id.node_view_indent);
            llContainer = itemView.findViewById(R.id.node_ll_container);
            cbSelect = itemView.findViewById(R.id.node_cb_select);
            ivChevron = itemView.findViewById(R.id.node_iv_chevron);
            ivIcon = itemView.findViewById(R.id.node_iv_icon);
            flIconContainer = itemView.findViewById(R.id.node_fl_icon_container);
            tvName = itemView.findViewById(R.id.node_tv_name);
            tvDetails = itemView.findViewById(R.id.node_tv_details);
            tvStatusBadge = itemView.findViewById(R.id.node_tv_status_badge);
            btnPlay = itemView.findViewById(R.id.node_btn_play);
            btnVisibility = itemView.findViewById(R.id.node_btn_visibility);
            btnOpen = itemView.findViewById(R.id.node_btn_open);
        }
    }
}
