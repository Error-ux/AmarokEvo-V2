package deltazero.amarok.ui;

import static deltazero.amarok.utils.AppInfoUtil.AppInfo;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;
import deltazero.amarok.utils.SecurityUtil;

public class AppListAdapter extends ListAdapter<AppInfo, AppListAdapter.AppListHolder> {

    public interface OnAppToggleListener {
        void onAppToggled(AppInfo app);
    }

    private final OnAppToggleListener listener;
    private Set<String> hiddenAppsCache = new HashSet<>();

    public AppListAdapter(OnAppToggleListener listener) {
        super(new DiffUtil.ItemCallback<>() {
            @Override
            public boolean areItemsTheSame(@NonNull AppInfo oldItem, @NonNull AppInfo newItem) {
                return oldItem.packageName().equals(newItem.packageName());
            }

            @Override
            public boolean areContentsTheSame(@NonNull AppInfo oldItem, @NonNull AppInfo newItem) {
                return oldItem.packageName().equals(newItem.packageName())
                        && oldItem.label().equals(newItem.label());
            }
        });
        this.listener = listener;
        refreshHiddenCache();
    }

    public void refreshHiddenCache() {
        hiddenAppsCache = SecurityUtil.isDecoyMode() ? Collections.emptySet() : new HashSet<>(PrefMgr.getHideApps());
    }

    @NonNull
    @Override
    public AppListHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_hideapps, parent, false);
        return new AppListHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull AppListHolder holder, int position) {
        AppInfo app = getItem(position);
        boolean isHidden = !SecurityUtil.isDecoyMode() && hiddenAppsCache.contains(app.packageName());
        holder.bind(app, isHidden, toggledApp -> {
            if (!SecurityUtil.isDecoyMode()) {
                listener.onAppToggled(toggledApp);
                refreshHiddenCache();
            }
        });
    }

    public static class AppListHolder extends RecyclerView.ViewHolder {
        private final TextView tvAppName;
        private final TextView tvPkgName;
        private final MaterialSwitch swIsHidden;
        private final ImageView ivAppIcon;
        private AppInfo currentApp;

        AppListHolder(View view) {
            super(view);
            tvAppName = view.findViewById(R.id.hideapp_tv_appname);
            tvPkgName = view.findViewById(R.id.hideapp_tv_pkgname);
            swIsHidden = view.findViewById(R.id.hideapp_cb_ishidden);
            ivAppIcon = view.findViewById(R.id.hideapp_iv_appicon);
        }

        void bind(AppInfo app, boolean isHidden, OnAppToggleListener listener) {
            currentApp = app;
            tvAppName.setText(app.label());
            tvPkgName.setText(app.packageName());
            ivAppIcon.setImageDrawable(app.icon());

            swIsHidden.setOnCheckedChangeListener(null);
            swIsHidden.setChecked(isHidden);

            swIsHidden.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (currentApp != null && buttonView.isPressed() && !SecurityUtil.isDecoyMode()) {
                    listener.onAppToggled(currentApp);
                }
            });

            itemView.setOnClickListener(v -> {
                if (currentApp != null && !SecurityUtil.isDecoyMode()) {
                    boolean nextState = !swIsHidden.isChecked();
                    swIsHidden.setChecked(nextState);
                    listener.onAppToggled(currentApp);
                }
            });
        }
    }
}
