package deltazero.amarok.applock;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import deltazero.amarok.AmarokActivity;
import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;
import deltazero.amarok.receivers.AdminReceiver;
import deltazero.amarok.ui.PasswordAuthFragment;
import deltazero.amarok.ui.SetPasswordFragment;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.AppInfoUtil;
import deltazero.amarok.utils.AppInfoUtil.AppInfo;
import deltazero.amarok.utils.HashUtil;

/**
 * Material 3 App Lock manager featuring Admin Guard, per-app 6-digit PIN/Pattern/Biometric rules,
 * clean filter chips, and streamlined permission onboarding.
 */
public class AppLockConfigActivity extends AmarokActivity {

    public static void start(@NonNull Context context) {
        context.startActivity(new Intent(context, AppLockConfigActivity.class));
    }

    private MaterialSwitch swMasterEnable;
    private MaterialSwitch swBiometric;
    private MaterialButton btnAdminGuard;
    private TextView tvStatusSummary;
    private TextView tvRelockPolicy;
    private MaterialCardView cardPermissions;
    private MaterialButton btnGrantUsage;
    private MaterialButton btnGrantOverlay;
    private MaterialButton btnGrantA11y;
    private MaterialButton btnSetPasscode;
    private Chip chipLockedOnly;
    private Chip chipShowSystem;
    private TextInputEditText etSearch;
    private CircularProgressIndicator progressBar;
    private View emptyState;
    private RecyclerView recyclerView;

    private AppInfoUtil appInfoUtil;
    private AppLockAdapter adapter;
    private boolean showSystemApps = false;
    private boolean lockedOnlyFilter = false;
    private String searchQuery = "";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_applock_config);
        applyEdgeToEdgeInsets(findViewById(android.R.id.content));

        appInfoUtil = new AppInfoUtil(getApplicationContext());
        initViews();
        loadInstalledApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshPermissionCards();
        refreshAdminGuardBadge();
        updateHeaderSummary();
    }

    private void initViews() {
        MaterialToolbar toolbar = findViewById(R.id.applock_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        swMasterEnable = findViewById(R.id.applock_sw_master);
        swBiometric = findViewById(R.id.applock_sw_biometric);
        btnAdminGuard = findViewById(R.id.applock_btn_admin_guard);
        tvStatusSummary = findViewById(R.id.applock_tv_summary);
        tvRelockPolicy = findViewById(R.id.applock_tv_relock_value);
        cardPermissions = findViewById(R.id.applock_card_permissions);
        btnGrantUsage = findViewById(R.id.applock_btn_usage);
        btnGrantOverlay = findViewById(R.id.applock_btn_overlay);
        btnGrantA11y = findViewById(R.id.applock_btn_a11y);
        btnSetPasscode = findViewById(R.id.applock_btn_set_passcode);
        chipLockedOnly = findViewById(R.id.applock_chip_locked);
        chipShowSystem = findViewById(R.id.applock_chip_system);
        etSearch = findViewById(R.id.applock_et_search);
        progressBar = findViewById(R.id.applock_progress);
        emptyState = findViewById(R.id.applock_empty_state);
        recyclerView = findViewById(R.id.applock_rv_apps);

        btnAdminGuard.setOnClickListener(v -> toggleDeviceAdmin());

        swMasterEnable.setChecked(PrefMgr.isAppLockEnabled());
        swMasterEnable.setOnCheckedChangeListener((btn, checked) -> {
            if (!btn.isPressed()) return;
            if (checked && !PrefMgr.hasAnyVaultLockConfigured()) {
                btn.setChecked(false);
                Toast.makeText(this, "Set a 6-digit PIN first to enable App Lock", Toast.LENGTH_LONG).show();
                new SetPasswordFragment().setCallback(password -> {
                    if (password != null && !password.isEmpty()) {
                        PrefMgr.setAmarokPassword(HashUtil.calculateHash(password));
                        PrefMgr.setAppLockEnabled(true);
                        swMasterEnable.setChecked(true);
                        AppLockManager.syncMonitorService(this);
                        updateHeaderSummary();
                        refreshPermissionCards();
                    }
                }).show(getSupportFragmentManager(), "applock_set_pwd");
                return;
            }
            PrefMgr.setAppLockEnabled(checked);
            if (!checked) {
                AppLockManager.clearAllUnlocks();
            }
            AppLockManager.syncMonitorService(this);
            updateHeaderSummary();
        });

        swBiometric.setChecked(PrefMgr.isAppLockBiometricEnabled());
        swBiometric.setOnCheckedChangeListener((btn, checked) -> {
            if (!btn.isPressed()) return;
            PrefMgr.setAppLockBiometricEnabled(checked);
        });

        findViewById(R.id.applock_row_relock).setOnClickListener(v -> showRelockPolicyDialog());

        btnGrantUsage.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (Exception e) {
                Toast.makeText(this, "Unable to open Usage Access settings", Toast.LENGTH_SHORT).show();
            }
        });

        btnGrantOverlay.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                Toast.makeText(this, "Unable to open Overlay settings", Toast.LENGTH_SHORT).show();
            }
        });

        btnGrantA11y.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Exception e) {
                Toast.makeText(this, "Unable to open Accessibility settings", Toast.LENGTH_SHORT).show();
            }
        });

        btnSetPasscode.setOnClickListener(v ->
                PasswordAuthFragment.verifyMasterOrRun(this, () ->
                        new SetPasswordFragment().setCallback(password -> {
                            if (password != null && !password.isEmpty()) {
                                PrefMgr.setAmarokPassword(HashUtil.calculateHash(password));
                                refreshPermissionCards();
                            }
                        }).show(getSupportFragmentManager(), "applock_pwd")));

        chipLockedOnly.setOnCheckedChangeListener((btn, checked) -> {
            lockedOnlyFilter = checked;
            filterApps();
        });

        chipShowSystem.setOnCheckedChangeListener((btn, checked) -> {
            showSystemApps = checked;
            filterApps();
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null ? s.toString().trim() : "";
                filterApps();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        adapter = new AppLockAdapter(this::toggleAppLocked, app ->
                PerAppLockBottomSheet.newInstance(app.packageName(), app.label())
                        .setListener(rule -> {
                            adapter.refreshCaches();
                            adapter.notifyDataSetChanged();
                        })
                        .show(getSupportFragmentManager(), "per_app_rule"));
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setAdapter(adapter);
    }

    private void refreshAdminGuardBadge() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        ComponentName comp = new ComponentName(this, AdminReceiver.class);
        boolean active = dpm != null && dpm.isAdminActive(comp);
        btnAdminGuard.setText(active ? "Uninstall Protection Active" : "Enable Uninstall Protection");
        btnAdminGuard.setBackgroundTintList(getColorStateList(
                active ? R.color.midnight_primary_container : R.color.midnight_surface_container));
        btnAdminGuard.setTextColor(getColor(
                active ? R.color.midnight_on_primary_container : R.color.midnight_on_surface));
    }

    private void toggleDeviceAdmin() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        ComponentName comp = new ComponentName(this, AdminReceiver.class);
        if (dpm != null && dpm.isAdminActive(comp)) {
            PasswordAuthFragment.verifyMasterOrRun(this, () -> {
                dpm.removeActiveAdmin(comp);
                Toast.makeText(this, "Device Admin Guard disabled", Toast.LENGTH_SHORT).show();
                refreshAdminGuardBadge();
            });
        } else {
            Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, comp);
            intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Prevents unauthorized uninstall of amarokEvo while App Lock is protecting your apps.");
            try {
                startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(this, "Device Admin unsupported on this device", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void refreshPermissionCards() {
        boolean hasUsage = AppLockManager.hasUsageStatsPermission(this);
        boolean hasOverlay = AppLockManager.hasOverlayPermission(this);
        boolean hasLockSecret = PrefMgr.hasAnyVaultLockConfigured();

        btnSetPasscode.setVisibility(hasLockSecret ? View.GONE : View.VISIBLE);
        btnGrantUsage.setVisibility(hasUsage ? View.GONE : View.VISIBLE);
        btnGrantOverlay.setVisibility(hasOverlay ? View.GONE : View.VISIBLE);

        // Collapse entire checklist once all required permissions and lock credential are ready
        boolean allRequiredReady = hasUsage && hasOverlay && hasLockSecret;
        cardPermissions.setVisibility(allRequiredReady ? View.GONE : View.VISIBLE);

        if (hasUsage && PrefMgr.isAppLockEnabled()) {
            AppLockManager.syncMonitorService(this);
        }
    }

    private void updateHeaderSummary() {
        int lockedCount = PrefMgr.getLockedApps().size();
        boolean active = PrefMgr.isAppLockEnabled();
        tvStatusSummary.setText(String.format(
                Locale.getDefault(),
                "%s · %d %s protected",
                active ? "Active" : "Paused",
                lockedCount,
                lockedCount == 1 ? "app" : "apps"
        ));
        tvRelockPolicy.setText(formatRelockPolicy(PrefMgr.getAppLockRelockMode()));
    }

    private String formatRelockPolicy(int mode) {
        return switch (mode) {
            case PrefMgr.APPLOCK_RELOCK_IMMEDIATE -> "Immediately on leave";
            case PrefMgr.APPLOCK_RELOCK_30S -> "After 30 seconds";
            case PrefMgr.APPLOCK_RELOCK_60S -> "After 1 minute";
            case PrefMgr.APPLOCK_RELOCK_300S -> "After 5 minutes";
            default -> "When screen turns off";
        };
    }

    private void showRelockPolicyDialog() {
        String[] labels = {
                "When screen turns off (Recommended)",
                "Immediately on leave",
                "After 30 seconds",
                "After 1 minute",
                "After 5 minutes"
        };
        int[] values = {
                PrefMgr.APPLOCK_RELOCK_SCREEN_OFF,
                PrefMgr.APPLOCK_RELOCK_IMMEDIATE,
                PrefMgr.APPLOCK_RELOCK_30S,
                PrefMgr.APPLOCK_RELOCK_60S,
                PrefMgr.APPLOCK_RELOCK_300S
        };
        int current = PrefMgr.getAppLockRelockMode();
        int checked = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == current) {
                checked = i;
                break;
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("App Lock Relock Policy")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    PrefMgr.setAppLockRelockMode(values[which]);
                    AppLockManager.clearAllUnlocks();
                    updateHeaderSummary();
                    adapter.refreshCaches();
                    adapter.notifyDataSetChanged();
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void loadInstalledApps() {
        progressBar.setVisibility(View.VISIBLE);
        emptyState.setVisibility(View.GONE);
        AppExecutors.io().execute(() -> {
            appInfoUtil.refresh();
            filterAppsSync();
        });
    }

    private void filterApps() {
        AppExecutors.io().execute(this::filterAppsSync);
    }

    private void filterAppsSync() {
        List<AppInfo> raw = appInfoUtil.getFilteredApps(
                searchQuery.isEmpty() ? null : searchQuery,
                showSystemApps,
                false
        );
        String selfPkg = getPackageName();
        Set<String> locked = PrefMgr.getLockedApps();

        List<AppInfo> result = new ArrayList<>();
        List<AppInfo> unlockedList = new ArrayList<>();
        for (AppInfo app : raw) {
            if (selfPkg.equals(app.packageName())) continue;
            boolean isLocked = locked.contains(app.packageName());
            if (lockedOnlyFilter && !isLocked) continue;
            if (isLocked) {
                result.add(app);
            } else {
                unlockedList.add(app);
            }
        }
        result.addAll(unlockedList);

        AppExecutors.postToMain(() -> {
            if (isFinishing() || isDestroyed()) return;
            progressBar.setVisibility(View.GONE);
            emptyState.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
            adapter.refreshCaches();
            adapter.submitList(result);
        });
    }

    private void toggleAppLocked(AppInfo app, boolean locked) {
        Set<String> lockedSet = PrefMgr.getLockedApps();
        if (locked) {
            lockedSet.add(app.packageName());
        } else {
            lockedSet.remove(app.packageName());
        }
        PrefMgr.setLockedApps(lockedSet);
        AppLockManager.syncMonitorService(this);
        updateHeaderSummary();
        if (lockedOnlyFilter) {
            filterApps();
        }
    }

    private static class AppLockAdapter extends ListAdapter<AppInfo, AppLockAdapter.VH> {
        interface OnToggle {
            void onToggle(AppInfo app, boolean locked);
        }

        interface OnCustomize {
            void onCustomize(AppInfo app);
        }

        private final OnToggle onToggle;
        private final OnCustomize onCustomize;
        private Set<String> lockedCache;
        private Map<String, PerAppLockRule> ruleMap;
        private int globalRelock;

        AppLockAdapter(OnToggle onToggle, OnCustomize onCustomize) {
            super(new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(@NonNull AppInfo o, @NonNull AppInfo n) {
                    return o.packageName().equals(n.packageName());
                }

                @Override
                public boolean areContentsTheSame(@NonNull AppInfo o, @NonNull AppInfo n) {
                    return false;
                }
            });
            this.onToggle = onToggle;
            this.onCustomize = onCustomize;
            refreshCaches();
        }

        void refreshCaches() {
            lockedCache = PrefMgr.getLockedApps();
            ruleMap = PrefMgr.getAllPerAppLockRules();
            globalRelock = PrefMgr.getAppLockRelockMode();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_applock_app, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            AppInfo app = getItem(position);
            boolean isLocked = lockedCache.contains(app.packageName());
            PerAppLockRule rule = ruleMap.get(app.packageName());
            if (rule == null) rule = new PerAppLockRule(app.packageName());

            holder.ivIcon.setImageDrawable(app.icon());
            holder.tvName.setText(app.label());
            holder.tvRuleSummary.setText(rule.getSummaryLine(globalRelock));

            holder.swLock.setOnCheckedChangeListener(null);
            holder.swLock.setChecked(isLocked);
            holder.swLock.setOnCheckedChangeListener((btn, checked) -> {
                if (checked) lockedCache.add(app.packageName());
                else lockedCache.remove(app.packageName());
                onToggle.onToggle(app, checked);
            });

            holder.btnTune.setOnClickListener(v -> onCustomize.onCustomize(app));
            holder.itemView.setOnClickListener(v -> holder.swLock.toggle());
        }

        static class VH extends RecyclerView.ViewHolder {
            final ImageView ivIcon;
            final TextView tvName;
            final TextView tvRuleSummary;
            final MaterialButton btnTune;
            final MaterialSwitch swLock;

            VH(@NonNull View itemView) {
                super(itemView);
                ivIcon = itemView.findViewById(R.id.applock_item_iv_icon);
                tvName = itemView.findViewById(R.id.applock_item_tv_name);
                tvRuleSummary = itemView.findViewById(R.id.applock_item_tv_pkg);
                btnTune = itemView.findViewById(R.id.applock_item_btn_tune);
                swLock = itemView.findViewById(R.id.applock_item_sw_lock);
            }
        }
    }
}
