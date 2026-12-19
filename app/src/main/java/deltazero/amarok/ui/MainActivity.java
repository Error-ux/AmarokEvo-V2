package deltazero.amarok.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.navigationrail.NavigationRailView;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.slider.Slider;
import com.hjq.permissions.OnPermissionCallback;
import com.hjq.permissions.Permission;
import com.hjq.permissions.XXPermissions;
import com.skydoves.colorpickerview.ColorPickerDialog;
import com.skydoves.colorpickerview.listeners.ColorEnvelopeListener;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import deltazero.amarok.AmarokActivity;
import deltazero.amarok.Hider;
import deltazero.amarok.PrefMgr;
import deltazero.amarok.QuickHideService;
import deltazero.amarok.R;
import deltazero.amarok.StealthRule;
import deltazero.amarok.apphider.NoneAppHider;
import deltazero.amarok.applock.AppLockConfigActivity;
import deltazero.amarok.filehider.NoneFileHider;
import deltazero.amarok.mpvex.NetworkStreamBrowserActivity;
import deltazero.amarok.ui.settings.SwitchAppHiderActivity;
import deltazero.amarok.ui.settings.SwitchFileHiderActivity;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.EasterEggUtil;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.HashUtil;
import deltazero.amarok.utils.LauncherIconController;
import deltazero.amarok.utils.PermissionUtil;
import deltazero.amarok.utils.SecurityUtil;
import deltazero.amarok.utils.StealthScheduler;
import deltazero.amarok.utils.SwitchLocaleUtil;
import deltazero.amarok.utils.UpdateUtil;
import deltazero.amarok.utils.XHidePrefBridge;
import nl.dionsegijn.konfetti.xml.KonfettiView;

public class MainActivity extends AmarokActivity {

    public static final String TAG = "Main";
    private static final String STATE_ACTIVE_TAB = "state_active_tab";
    private static final String STATE_SHOWING_SETTINGS = "state_showing_settings";

    // Adaptive Navigation
    @Nullable private BottomNavigationView bottomNav;
    @Nullable private NavigationRailView navRail;
    private MaterialButton btnLockVault, btnSettings;
    private TextView tvHeaderTitle;
    private int currentNavId = R.id.nav_dashboard;
    private boolean showingSettings = false;
    private boolean isSyncingNav = false;

    // Panels
    private View panelDashboard, panelFiles, panelApps, panelScheduling, panelSecurity, panelSettings;

    // Dashboard Views
    private ImageView ivStatusImg;
    private TextView tvStatus, tvStatusInfo, tvStatusPill;
    private TextView tvDashAppsCount, tvDashAppsMode, tvDashFilesCount, tvDashFilesMode;
    private TextView tvDashScheduleStatus, tvDashScheduleDetail, tvDashSecurityStatus, tvDashSecurityDetail;
    private MaterialButton btChangeStatus, btRevealAll, btnPanicTile;
    private CircularProgressIndicator piProcessStatus;
    private KonfettiView konfettiView;
    private Hider.State lastLogicalState = null;

    // Files Panel
    private RecyclerView rvFileList;
    private FileListAdapter fileListAdapter;
    private EditText etFilesSearch;
    private TextView tvFilesHeaderCount, tvFilesHeaderSize;
    private View filesEmptyState;
    private ExtendedFloatingActionButton fabAddFolder;
    private ActivityResultLauncher<Intent> addFolderLauncher;

    // Apps Panel
    private RecyclerView rvAppList;
    private AppListAdapter appListAdapter;
    private SwipeRefreshLayout appSwipeRefresh;
    private AppListViewModel appViewModel;
    private EditText etAppsSearch;
    private Chip chipAppsAll, chipAppsUser, chipAppsSystem;

    // Stealth Scheduling Panel
    private RecyclerView rvRules;
    private ExtendedFloatingActionButton fabAddRule;
    private StealthRulesAdapter rulesAdapter;
    private List<StealthRule> rulesList;
    private TextView tvNextRuleHeadline, tvNextRuleSubtitle;
    private View scheduleEmptyState;

    // Security Panel
    private MaterialSwitch switchSecurityBiometric, switchSecurityPasscode, switchSecurityPattern,
            switchSecurityInvisPattern, switchSecurityDisguise;
    private TextView tvAppLockSummary, tvPinStatus, tvPatternStatus, tvBiometricStatus,
            tvDuressSummary, tvAppHiderInfo, tvFileHiderInfo, tvAutoRelockSummary;
    private View viewPinRow, viewPatternRow, groupInvisPattern;
    private MaterialButton btnChangeAppHider, btnChangeFileHider, btnConfigureDuress, btnArmWipe, btnConfigureAutoRelock;
    private ActivityResultLauncher<Intent> patternSetupLauncher;

    // Settings Panel
    private View labelXposed, cardXposed;
    private MaterialSwitch switchSettingsLiveStatus, switchSettingsBlockScreenshots, switchSettingsHideRecents,
            switchSettingsDisableSecurityUnhidden, switchSettingsDisableToasts, switchSettingsEnablePanicButton,
            switchSettingsEnableAutoHide, switchSettingsEnableXHide, switchSettingsDisableOnlyWithXHide,
            switchSettingsDynamicColor, switchSettingsInvertTitleColor, switchSettingsAutoUpdate;
    private MaterialButton btnPanicColor, btnSettingsDarkTheme, btnSettingsLanguage, btnSettingsCheckUpdate,
            btnSettingsUpdateChannel, btnSettingsForceUnhide, btnSettingsUsage, btnSettingsGithub,
            btnSettingsTelegram, btnSettingsParticipateTranslation;
    private Slider sliderAutoHideDelay;
    private TextView tvAutoHideDelaySummary, tvXposedStatus, tvSettingsDarkThemeSummary,
            tvSettingsVersionSummary, tvSettingsUpdateChannelSummary;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        if (savedInstanceState != null) {
            currentNavId = savedInstanceState.getInt(STATE_ACTIVE_TAB, R.id.nav_dashboard);
            showingSettings = savedInstanceState.getBoolean(STATE_SHOWING_SETTINGS, false);
        }

        registerLaunchers();
        initViews();
        applyAdaptiveInsets();
        setupNavigation();
        setupDashboardPanel();
        setupHiddenFilesPanel();
        setupHiddenAppsPanel();
        setupStealthSchedulingPanel();
        setupSecurityPanel();
        setupSettingsPanel();

        if (showingSettings) {
            openSettingsPanel();
        } else {
            showPanelForNavId(currentNavId);
        }

        // Check Hiders availability
        PrefMgr.getAppHider(this).tryToActivate((appHiderClass, succeed, msg) -> {
            if (!succeed) Hider.showNoHiderDialog(this, msg);
        });

        PrefMgr.getFileHider(this).tryToActive((fileHiderClass, succeed, msg) -> {
            if (succeed) return;
            PrefMgr.setFileHiderMode(NoneFileHider.class);
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.filehider_not_ava_title)
                    .setMessage(msg)
                    .setPositiveButton(R.string.switch_file_hider, (d, w) ->
                            startActivity(new Intent(this, SwitchFileHiderActivity.class)))
                    .setNegativeButton(R.string.ok, null)
                    .show();
        });

        if (PrefMgr.getEnableAutoUpdate()) {
            UpdateUtil.checkAndNotify(this, true);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_ACTIVE_TAB, currentNavId);
        outState.putBoolean(STATE_SHOWING_SETTINGS, showingSettings);
    }

    private void registerLaunchers() {
        addFolderLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && fileListAdapter != null) {
                        String q = etFilesSearch != null ? etFilesSearch.getText().toString() : "";
                        fileListAdapter.reloadFromPrefs(q);
                        fileListAdapter.refreshAllFolderSizesAsync(this::updateFilesSummary);
                        updateFilesSummary();
                    }
                }
        );

        patternSetupLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    boolean hasPattern = PrefMgr.getAmarokPatternHash() != null;
                    if (switchSecurityPattern != null) {
                        switchSecurityPattern.setChecked(hasPattern);
                    }
                    if (result.getResultCode() == RESULT_OK && hasPattern) {
                        SecurityUtil.unlock();
                        updateDashboardSummaries();
                    }
                    refreshSecuritySummaries();
                }
        );
    }

    private void initViews() {
        bottomNav = findViewById(R.id.main_bottom_nav);
        navRail = findViewById(R.id.main_nav_rail);
        tvHeaderTitle = findViewById(R.id.main_header_title);
        btnLockVault = findViewById(R.id.main_btn_lock_vault);
        btnSettings = findViewById(R.id.main_btn_settings);

        panelDashboard = findViewById(R.id.panel_dashboard);
        panelFiles = findViewById(R.id.panel_files);
        panelApps = findViewById(R.id.panel_apps);
        panelScheduling = findViewById(R.id.panel_scheduling);
        panelSecurity = findViewById(R.id.panel_security);
        panelSettings = findViewById(R.id.panel_settings);
        konfettiView = findViewById(R.id.main_konfetti_view);

        // Dashboard
        ivStatusImg = findViewById(R.id.main_iv_status);
        tvStatus = findViewById(R.id.main_tv_status);
        tvStatusInfo = findViewById(R.id.main_tv_statusinfo);
        tvStatusPill = findViewById(R.id.dashboard_status_pill);
        btChangeStatus = findViewById(R.id.main_bt_change_status);
        btRevealAll = findViewById(R.id.main_bt_reveal_all);
        btnPanicTile = findViewById(R.id.dashboard_btn_panic_tile);
        piProcessStatus = findViewById(R.id.main_pi_process_status);

        tvDashAppsCount = findViewById(R.id.dashboard_tv_apps_count);
        tvDashAppsMode = findViewById(R.id.dashboard_tv_apps_mode);
        tvDashFilesCount = findViewById(R.id.dashboard_tv_files_count);
        tvDashFilesMode = findViewById(R.id.dashboard_tv_files_mode);
        tvDashScheduleStatus = findViewById(R.id.dashboard_tv_schedule_status);
        tvDashScheduleDetail = findViewById(R.id.dashboard_tv_schedule_detail);
        tvDashSecurityStatus = findViewById(R.id.dashboard_tv_security_status);
        tvDashSecurityDetail = findViewById(R.id.dashboard_tv_security_detail);

        // Files
        rvFileList = findViewById(R.id.hidefiles_rv_filelist);
        etFilesSearch = findViewById(R.id.files_et_search);
        tvFilesHeaderCount = findViewById(R.id.files_tv_header_count);
        tvFilesHeaderSize = findViewById(R.id.files_tv_header_size);
        filesEmptyState = findViewById(R.id.files_empty_state);
        fabAddFolder = findViewById(R.id.hidefiles_fab_add);

        // Apps
        rvAppList = findViewById(R.id.hideapp_rv_applist);
        appSwipeRefresh = findViewById(R.id.hideapp_sr_layout);
        etAppsSearch = findViewById(R.id.apps_et_search);
        chipAppsAll = findViewById(R.id.apps_chip_all);
        chipAppsUser = findViewById(R.id.apps_chip_user);
        chipAppsSystem = findViewById(R.id.apps_chip_system);

        // Scheduling
        rvRules = findViewById(R.id.stealth_rv_rules);
        fabAddRule = findViewById(R.id.stealth_fab_add);
        tvNextRuleHeadline = findViewById(R.id.schedule_tv_next_headline);
        tvNextRuleSubtitle = findViewById(R.id.schedule_tv_next_subtitle);
        scheduleEmptyState = findViewById(R.id.schedule_empty_state);

        // Security
        tvAppLockSummary = findViewById(R.id.security_tv_applock_summary);
        viewPinRow = findViewById(R.id.security_row_pin);
        tvPinStatus = findViewById(R.id.security_tv_pin_status);
        viewPatternRow = findViewById(R.id.security_row_pattern);
        tvPatternStatus = findViewById(R.id.security_tv_pattern_status);
        groupInvisPattern = findViewById(R.id.security_group_invis_pattern);
        tvBiometricStatus = findViewById(R.id.security_tv_biometric_status);
        tvDuressSummary = findViewById(R.id.security_tv_duress_summary);
        switchSecurityBiometric = findViewById(R.id.security_switch_biometric);
        switchSecurityPasscode = findViewById(R.id.security_switch_passcode);
        switchSecurityPattern = findViewById(R.id.security_switch_pattern);
        switchSecurityInvisPattern = findViewById(R.id.security_switch_invis_pattern);
        switchSecurityDisguise = findViewById(R.id.security_switch_disguise);
        btnConfigureDuress = findViewById(R.id.security_btn_configure_duress);
        tvAutoRelockSummary = findViewById(R.id.security_tv_auto_relock_summary);
        btnConfigureAutoRelock = findViewById(R.id.security_btn_configure_auto_relock);
        tvAppHiderInfo = findViewById(R.id.security_tv_app_hider_info);
        btnChangeAppHider = findViewById(R.id.security_btn_change_app_hider);
        tvFileHiderInfo = findViewById(R.id.security_tv_file_hider_info);
        btnChangeFileHider = findViewById(R.id.security_btn_change_file_hider);
        btnArmWipe = findViewById(R.id.security_btn_arm_wipe);

        // Settings
        labelXposed = findViewById(R.id.settings_label_xposed);
        cardXposed = findViewById(R.id.settings_card_xposed);
        switchSettingsLiveStatus = findViewById(R.id.settings_switch_live_status);
        switchSettingsBlockScreenshots = findViewById(R.id.settings_switch_block_screenshots);
        switchSettingsHideRecents = findViewById(R.id.settings_switch_hide_recents);
        switchSettingsDisableSecurityUnhidden = findViewById(R.id.settings_switch_disable_security_unhidden);
        switchSettingsDisableToasts = findViewById(R.id.settings_switch_disable_toasts);
        switchSettingsEnablePanicButton = findViewById(R.id.settings_switch_enable_panic_button);
        btnPanicColor = findViewById(R.id.settings_btn_panic_button_color);
        switchSettingsEnableAutoHide = findViewById(R.id.settings_switch_enable_auto_hide);
        sliderAutoHideDelay = findViewById(R.id.settings_slider_auto_hide_delay);
        tvAutoHideDelaySummary = findViewById(R.id.settings_tv_auto_hide_delay_summary);
        tvXposedStatus = findViewById(R.id.settings_tv_xposed_status);
        switchSettingsEnableXHide = findViewById(R.id.settings_switch_enable_x_hide);
        switchSettingsDisableOnlyWithXHide = findViewById(R.id.settings_switch_disable_only_with_xhide);
        switchSettingsDynamicColor = findViewById(R.id.settings_switch_dynamic_color);
        switchSettingsInvertTitleColor = findViewById(R.id.settings_switch_invert_title_color);
        switchSettingsAutoUpdate = findViewById(R.id.settings_switch_auto_update);
        btnSettingsDarkTheme = findViewById(R.id.settings_btn_dark_theme);
        btnSettingsLanguage = findViewById(R.id.settings_btn_language);
        btnSettingsCheckUpdate = findViewById(R.id.settings_btn_check_update);
        btnSettingsUpdateChannel = findViewById(R.id.settings_btn_update_channel);
        btnSettingsForceUnhide = findViewById(R.id.settings_btn_force_unhide);
        btnSettingsUsage = findViewById(R.id.settings_btn_usage);
        btnSettingsGithub = findViewById(R.id.settings_btn_github);
        btnSettingsTelegram = findViewById(R.id.settings_btn_telegram);
        btnSettingsParticipateTranslation = findViewById(R.id.settings_btn_participate_translation);
        tvSettingsDarkThemeSummary = findViewById(R.id.settings_tv_dark_theme_summary);
        tvSettingsVersionSummary = findViewById(R.id.settings_tv_version_summary);
        tvSettingsUpdateChannelSummary = findViewById(R.id.settings_tv_update_channel_summary);
    }

    private void applyAdaptiveInsets() {
        final View topBar = findViewById(R.id.main_top_bar);
        final View panelHost = findViewById(R.id.main_panel_host);
        final int topPad = topBar != null ? topBar.getPaddingTop() : 0;
        final int leftTopPad = topBar != null ? topBar.getPaddingLeft() : 0;
        final int rightTopPad = topBar != null ? topBar.getPaddingRight() : 0;

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root), (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            if (topBar != null) {
                topBar.setPadding(
                        navRail == null ? leftTopPad + bars.left : leftTopPad,
                        topPad + bars.top,
                        rightTopPad + bars.right,
                        topBar.getPaddingBottom()
                );
            }
            if (panelHost != null) {
                panelHost.setPadding(
                        navRail == null ? bars.left : 0,
                        0,
                        bars.right,
                        bottomNav == null ? bars.bottom : 0
                );
            }
            if (bottomNav != null) {
                bottomNav.setPadding(bars.left, 0, bars.right, bars.bottom);
            }
            if (navRail != null) {
                navRail.setPadding(bars.left, bars.top, 0, bars.bottom);
            }
            return WindowInsetsCompat.CONSUMED;
        });
    }

    private void setupNavigation() {
        if (bottomNav != null) {
            bottomNav.setOnItemSelectedListener(item -> onNavItemSelected(item.getItemId()));
        }
        if (navRail != null) {
            navRail.setOnItemSelectedListener(item -> onNavItemSelected(item.getItemId()));
            View railHeader = navRail.getHeaderView();
            if (railHeader != null) {
                View railFab = railHeader.findViewById(R.id.main_rail_fab_hide);
                if (railFab != null) {
                    railFab.setOnClickListener(this::changeStatus);
                }
            }
        }

        btnSettings.setOnClickListener(v -> {
            if (showingSettings) {
                showingSettings = false;
                showPanelForNavId(currentNavId);
            } else {
                openSettingsPanel();
            }
        });

        btnLockVault.setOnClickListener(v -> handleLockVaultClick());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (showingSettings) {
                    showingSettings = false;
                    showPanelForNavId(currentNavId);
                } else if (currentNavId != R.id.nav_dashboard) {
                    selectNavTab(R.id.nav_dashboard);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
    }

    private boolean onNavItemSelected(@IdRes int itemId) {
        if (isSyncingNav) return true;
        if (itemId == R.id.nav_files) {
            if (!XXPermissions.isGranted(this, Permission.MANAGE_EXTERNAL_STORAGE)) {
                PermissionUtil.requestStoragePermission(this);
                return false;
            }
        } else if (itemId == R.id.nav_apps) {
            if (PrefMgr.getAppHider(this) instanceof NoneAppHider) {
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.apphider_not_activated_title)
                        .setMessage(R.string.apphider_not_activated_msg)
                        .setPositiveButton(R.string.switch_app_hider, (dialog, which) ->
                                startActivity(new Intent(this, SwitchAppHiderActivity.class)))
                        .setNegativeButton(R.string.cancel, null)
                        .show();
                return false;
            }
        }

        showingSettings = false;
        currentNavId = itemId;
        showPanelForNavId(itemId);
        return true;
    }

    private void selectNavTab(@IdRes int itemId) {
        if (!onNavItemSelected(itemId)) return;
        isSyncingNav = true;
        if (bottomNav != null) bottomNav.setSelectedItemId(itemId);
        if (navRail != null) navRail.setSelectedItemId(itemId);
        isSyncingNav = false;
    }

    private void showPanelForNavId(@IdRes int navId) {
        panelDashboard.setVisibility(navId == R.id.nav_dashboard ? View.VISIBLE : View.GONE);
        panelFiles.setVisibility(navId == R.id.nav_files ? View.VISIBLE : View.GONE);
        panelApps.setVisibility(navId == R.id.nav_apps ? View.VISIBLE : View.GONE);
        panelScheduling.setVisibility(navId == R.id.nav_schedule ? View.VISIBLE : View.GONE);
        panelSecurity.setVisibility(navId == R.id.nav_security ? View.VISIBLE : View.GONE);
        panelSettings.setVisibility(View.GONE);

        btnSettings.setIconTintResource(R.color.midnight_on_surface_variant);

        isSyncingNav = true;
        if (bottomNav != null) bottomNav.setSelectedItemId(navId);
        if (navRail != null) navRail.setSelectedItemId(navId);
        isSyncingNav = false;

        if (navId == R.id.nav_dashboard) {
            tvHeaderTitle.setText(R.string.app_name);
            refreshUi(Hider.getState());
            updateDashboardSummaries();
        } else if (navId == R.id.nav_files) {
            tvHeaderTitle.setText("Hidden files");
            if (fileListAdapter != null) {
                String q = etFilesSearch != null ? etFilesSearch.getText().toString() : "";
                fileListAdapter.reloadFromPrefs(q);
                updateFilesSummary();
            }
        } else if (navId == R.id.nav_apps) {
            tvHeaderTitle.setText("Hidden apps");
            if (appViewModel != null) {
                appViewModel.refreshApps();
                updateAppsHiddenChip();
            }
        } else if (navId == R.id.nav_schedule) {
            tvHeaderTitle.setText("Stealth schedule");
            refreshSchedulingUi();
        } else if (navId == R.id.nav_security) {
            tvHeaderTitle.setText("Security");
            refreshSecuritySummaries();
        }
    }

    private void openSettingsPanel() {
        showingSettings = true;
        panelDashboard.setVisibility(View.GONE);
        panelFiles.setVisibility(View.GONE);
        panelApps.setVisibility(View.GONE);
        panelScheduling.setVisibility(View.GONE);
        panelSecurity.setVisibility(View.GONE);
        panelSettings.setVisibility(View.VISIBLE);
        tvHeaderTitle.setText("Settings");
        btnSettings.setIconTintResource(R.color.midnight_primary);
    }

    private void handleLockVaultClick() {
        if (!PrefMgr.hasAnyVaultLockConfigured()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.lock_vault_now)
                    .setMessage("No 6-digit PIN or Hex Pattern has been configured yet. Set a 6-digit PIN to lock your vault.")
                    .setPositiveButton("Set 6-digit PIN", (dialog, which) -> {
                        selectNavTab(R.id.nav_security);
                        new SetPasswordFragment()
                                .setCallback(password -> {
                                    if (password != null) {
                                        PrefMgr.setAmarokPassword(HashUtil.calculateHash(password));
                                        SecurityUtil.unlock();
                                        switchSecurityPasscode.setChecked(true);
                                        refreshSecuritySummaries();
                                        updateDashboardSummaries();
                                        Toast.makeText(this, "6-digit PIN set successfully", Toast.LENGTH_SHORT).show();
                                    }
                                })
                                .show(getSupportFragmentManager(), null);
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }

        Hider.hide(this);
        SecurityUtil.lock();
        Toast.makeText(this, "Vault Locked", Toast.LENGTH_SHORT).show();
        if (SecurityUtil.isDisguiseNeeded()) {
            startActivity(new Intent(this, CalendarActivity.class));
        } else {
            startActivity(new Intent(this, SecurityAuthActivity.class));
        }
    }

    private void setupDashboardPanel() {
        refreshUi(Hider.getState());
        Hider.state.observe(this, this::refreshUi);

        btChangeStatus.setOnClickListener(this::changeStatus);
        btRevealAll.setOnClickListener(v -> Hider.unhide(this));

        btnPanicTile.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            if (PrefMgr.getEnablePanicButton()) {
                Hider.hide(this);
                if (PrefMgr.hasAnyVaultLockConfigured()) {
                    SecurityUtil.lock();
                    startActivity(new Intent(this, SecurityUtil.isDisguiseNeeded()
                            ? CalendarActivity.class : SecurityAuthActivity.class));
                }
            } else {
                PermissionUtil.requestSystemAlertPermission(this, new OnPermissionCallback() {
                    @Override
                    public void onGranted(@NonNull List<String> permissions, boolean all) {
                        PrefMgr.setEnablePanicButton(true);
                        if (switchSettingsEnablePanicButton != null) {
                            switchSettingsEnablePanicButton.setChecked(true);
                        }
                        QuickHideService.startService(MainActivity.this);
                        Toast.makeText(MainActivity.this, "Floating panic tile activated", Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onDenied(@NonNull List<String> permissions, boolean never) {
                        Toast.makeText(MainActivity.this, R.string.alert_permission_denied, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });

        findViewById(R.id.dashboard_card_apps).setOnClickListener(v -> selectNavTab(R.id.nav_apps));
        findViewById(R.id.dashboard_card_files).setOnClickListener(v -> selectNavTab(R.id.nav_files));
        findViewById(R.id.dashboard_card_schedule).setOnClickListener(v -> selectNavTab(R.id.nav_schedule));
        findViewById(R.id.dashboard_card_security).setOnClickListener(v -> selectNavTab(R.id.nav_security));

        if (PrefMgr.getShowWelcome()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.welcome_title)
                    .setMessage(R.string.welcome_msg)
                    .setPositiveButton(R.string.ok, (d, w) -> PermissionUtil.requestStoragePermission(this))
                    .setNegativeButton(R.string.view_github_repo, (d, w) -> {
                        startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/deltazefiro/Amarok-Hider")));
                        PermissionUtil.requestStoragePermission(this);
                    })
                    .setOnCancelListener(d -> PermissionUtil.requestStoragePermission(this))
                    .show();
            PrefMgr.setShowWelcome(false);
        } else {
            PermissionUtil.requestStoragePermission(this);
        }
    }

    private void updateDashboardSummaries() {
        boolean decoy = SecurityUtil.isDecoyMode();
        int hiddenAppsCount = decoy ? 0 : PrefMgr.getHideApps().size();
        tvDashAppsCount.setText(hiddenAppsCount + (hiddenAppsCount == 1 ? " app hidden" : " apps hidden"));
        String appMode = PrefMgr.getAppHider(this).getClass().getSimpleName()
                .replace("AppHider", "");
        tvDashAppsMode.setText(appMode.isEmpty() ? "None" : appMode);

        int folderCount = decoy ? 0 : PrefMgr.getHideFilePath().size();
        long totalBytes = (!decoy && fileListAdapter != null) ? fileListAdapter.getCachedTotalBytes() : 0L;
        String fileSummary = folderCount + (folderCount == 1 ? " folder" : " folders");
        if (totalBytes > 0) {
            fileSummary += " · " + FileTreeHelper.formatFileSize(totalBytes);
        }
        tvDashFilesCount.setText(fileSummary);
        String fileMode = PrefMgr.getFileHider(this).getClass().getSimpleName()
                .replace("FileHider", "");
        tvDashFilesMode.setText(fileMode.isEmpty() ? "None" : fileMode);

        StealthScheduler.NextTriggerInfo triggerInfo = StealthScheduler.getNextTriggerInfo();
        tvDashScheduleStatus.setText(triggerInfo.headline);
        tvDashScheduleDetail.setText(triggerInfo.subtitle);

        StringBuilder methods = new StringBuilder();
        if (PrefMgr.getAmarokPassword() != null) methods.append("6-digit PIN");
        if (PrefMgr.getAmarokPatternHash() != null) {
            if (methods.length() > 0) methods.append(" + ");
            methods.append("Pattern");
        }
        if (PrefMgr.getEnableAmarokBiometricAuth()) {
            if (methods.length() > 0) methods.append(" + ");
            methods.append("Bio");
        }
        tvDashSecurityStatus.setText(methods.length() == 0 ? "Unlocked (No vault lock)" : methods.toString());

        int appLockCount = SecurityUtil.isDecoyMode() ? 0 : PrefMgr.getLockedApps().size();
        if (PrefMgr.getEnableDisguise()) {
            tvDashSecurityDetail.setText(appLockCount > 0
                    ? "Calendar disguise · " + appLockCount + " locked"
                    : "Calendar disguise active");
        } else {
            boolean appLockOn = !SecurityUtil.isDecoyMode() && PrefMgr.isAppLockEnabled();
            String lockState = appLockOn ? "App Lock active" : "App Lock paused";
            tvDashSecurityDetail.setText(appLockCount > 0
                    ? lockState + " · " + appLockCount + " locked"
                    : lockState);
        }
    }

    private void setupHiddenFilesPanel() {
        fileListAdapter = new FileListAdapter(this, false);
        fileListAdapter.setOnFilesChangedListener(this::updateFilesSummary);
        rvFileList.setAdapter(fileListAdapter);
        rvFileList.setLayoutManager(new LinearLayoutManager(this));

        findViewById(R.id.hidefiles_btn_secure_all).setOnClickListener(v -> {
            Set<String> paths = PrefMgr.getHideFilePath();
            if (paths.isEmpty()) return;
            AppExecutors.io().execute(() -> {
                try {
                    PrefMgr.getFileHider(this).hide(paths);
                    AppExecutors.postToMain(() -> {
                        Set<String> currentlyHidden = PrefMgr.getCurrentlyHiddenPaths();
                        currentlyHidden.addAll(paths);
                        PrefMgr.setCurrentlyHiddenPaths(currentlyHidden);
                        fileListAdapter.notifyDataSetChanged();
                        updateFilesSummary();
                        refreshUi(Hider.getState());
                        Toast.makeText(this, "All paths secured", Toast.LENGTH_SHORT).show();
                    });
                } catch (Exception e) {
                    AppExecutors.postToMain(() ->
                            Toast.makeText(this, "Operation failed", Toast.LENGTH_SHORT).show());
                }
            });
        });

        findViewById(R.id.hidefiles_btn_reveal_all).setOnClickListener(v -> {
            Set<String> paths = PrefMgr.getHideFilePath();
            if (paths.isEmpty()) return;
            AppExecutors.io().execute(() -> {
                try {
                    PrefMgr.getFileHider(this).unhide(paths);
                    AppExecutors.postToMain(() -> {
                        Set<String> currentlyHidden = PrefMgr.getCurrentlyHiddenPaths();
                        currentlyHidden.removeAll(paths);
                        PrefMgr.setCurrentlyHiddenPaths(currentlyHidden);
                        fileListAdapter.notifyDataSetChanged();
                        updateFilesSummary();
                        refreshUi(Hider.getState());
                        Toast.makeText(this, "All paths revealed", Toast.LENGTH_SHORT).show();
                    });
                } catch (Exception e) {
                    AppExecutors.postToMain(() ->
                            Toast.makeText(this, "Operation failed", Toast.LENGTH_SHORT).show());
                }
            });
        });

        findViewById(R.id.hidefiles_btn_streams).setOnClickListener(v ->
                NetworkStreamBrowserActivity.start(this));

        fabAddFolder.setOnClickListener(v -> addHideFolder(v));
        fabAddFolder.setOnLongClickListener(v -> {
            FileListAdapter.showManualPathDialog(this, () -> {
                String q = etFilesSearch != null ? etFilesSearch.getText().toString() : "";
                fileListAdapter.reloadFromPrefs(q);
                fileListAdapter.refreshAllFolderSizesAsync(this::updateFilesSummary);
                updateFilesSummary();
            });
            return true;
        });

        etFilesSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (fileListAdapter != null) {
                    fileListAdapter.reloadFromPrefs(s != null ? s.toString() : "");
                    updateFilesSummary();
                }
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        fileListAdapter.refreshAllFolderSizesAsync(this::updateFilesSummary);
        updateFilesSummary();
    }

    private void updateFilesSummary() {
        if (fileListAdapter == null) return;
        int visibleCount = fileListAdapter.lsPath.size();
        int totalCount = SecurityUtil.isDecoyMode() ? 0 : PrefMgr.getHideFilePath().size();
        tvFilesHeaderCount.setText("Protected folders (" + totalCount + ")");
        tvFilesHeaderSize.setText(FileTreeHelper.formatFileSize(fileListAdapter.getCachedTotalBytes()));
        filesEmptyState.setVisibility(visibleCount == 0 ? View.VISIBLE : View.GONE);
        updateDashboardSummaries();
    }

    public void addHideFolder(View view) {
        AddFolderActivity.startForResult(this, addFolderLauncher);
    }

    private void setupHiddenAppsPanel() {
        appViewModel = new ViewModelProvider(this).get(AppListViewModel.class);
        appViewModel.setFilterMode(AppListViewModel.FilterMode.ALL);

        appListAdapter = new AppListAdapter(app -> {
            appViewModel.toggleAppHidden(app);
            updateAppsHiddenChip();
            updateDashboardSummaries();
        });
        rvAppList.setAdapter(appListAdapter);
        rvAppList.setLayoutManager(new LinearLayoutManager(this));

        appSwipeRefresh.setOnRefreshListener(() -> appViewModel.refreshApps());
        appViewModel.getAppList().observe(this, apps -> {
            appListAdapter.submitList(apps);
            appSwipeRefresh.setRefreshing(false);
        });
        appViewModel.isLoading().observe(this, isLoading -> appSwipeRefresh.setRefreshing(isLoading));

        etAppsSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                appViewModel.setSearchQuery(s != null ? s.toString().trim() : "");
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        ChipGroup chipGroup = findViewById(R.id.apps_chip_group);
        chipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.contains(R.id.apps_chip_user)) {
                appViewModel.setFilterMode(AppListViewModel.FilterMode.USER);
            } else if (checkedIds.contains(R.id.apps_chip_system)) {
                appViewModel.setFilterMode(AppListViewModel.FilterMode.SYSTEM);
            } else {
                appViewModel.setFilterMode(AppListViewModel.FilterMode.ALL);
            }
        });

        updateAppsHiddenChip();
    }

    private void updateAppsHiddenChip() {
        if (chipAppsAll == null) return;
        int hidden = SecurityUtil.isDecoyMode() ? 0 : PrefMgr.getHideApps().size();
        chipAppsAll.setText("All (" + hidden + " hidden)");
    }

    private void setupStealthSchedulingPanel() {
        rulesList = PrefMgr.getStealthRules();
        rvRules.setLayoutManager(new LinearLayoutManager(this));
        rulesAdapter = new StealthRulesAdapter(this, rulesList, new StealthRulesAdapter.OnRuleActionListener() {
            @Override
            public void onEditRule(@NonNull StealthRule rule) {
                openStealthRuleSheet(rule.id);
            }

            @Override
            public void onRulesUpdated() {
                refreshSchedulingUi();
                updateDashboardSummaries();
            }
        });
        rvRules.setAdapter(rulesAdapter);

        fabAddRule.setOnClickListener(v -> openStealthRuleSheet(null));
        refreshSchedulingUi();
    }

    private void openStealthRuleSheet(@Nullable String ruleId) {
        StealthRuleBottomSheet.newInstance(ruleId)
                .setOnRulesChangedListener(() -> {
                    refreshSchedulingUi();
                    updateDashboardSummaries();
                })
                .show(getSupportFragmentManager(), "stealth_rule_sheet");
    }

    private void refreshSchedulingUi() {
        rulesList = PrefMgr.getStealthRules();
        if (rulesAdapter != null) {
            rulesAdapter.updateRules(rulesList);
        }
        StealthScheduler.NextTriggerInfo info = StealthScheduler.getNextTriggerInfo();
        if (tvNextRuleHeadline != null) tvNextRuleHeadline.setText(info.headline);
        if (tvNextRuleSubtitle != null) tvNextRuleSubtitle.setText(info.subtitle);
        if (scheduleEmptyState != null) {
            scheduleEmptyState.setVisibility(rulesList.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private void setupSecurityPanel() {
        findViewById(R.id.security_card_applock).setOnClickListener(v -> AppLockConfigActivity.start(this));

        Runnable launchPinSetup = () -> deltazero.amarok.ui.PasswordAuthFragment.verifyMasterOrRun(this, () ->
                new SetPasswordFragment()
                        .setCallback(password -> {
                            if (password != null) {
                                PrefMgr.setAmarokPassword(HashUtil.calculateHash(password));
                                SecurityUtil.unlock();
                                refreshSecuritySummaries();
                                updateDashboardSummaries();
                                Toast.makeText(this, "6-digit PIN saved", Toast.LENGTH_SHORT).show();
                            }
                        })
                        .show(getSupportFragmentManager(), null));

        Runnable launchPatternSetup = () -> deltazero.amarok.ui.PasswordAuthFragment.verifyMasterOrRun(this,
                () -> PatternLockActivity.startSetup(this, patternSetupLauncher));

        if (viewPinRow != null) {
            viewPinRow.setOnClickListener(v -> launchPinSetup.run());
        }
        if (viewPatternRow != null) {
            viewPatternRow.setOnClickListener(v -> launchPatternSetup.run());
        }

        // Biometrics
        updateBiometricAvailability();
        switchSecurityBiometric.setChecked(PrefMgr.getEnableAmarokBiometricAuth());
        switchSecurityBiometric.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            PrefMgr.setEnableAmarokBiometricAuth(isChecked);
            refreshSecuritySummaries();
            updateDashboardSummaries();
            Toast.makeText(this, isChecked ? "Biometrics enabled" : "Biometrics disabled", Toast.LENGTH_SHORT).show();
        });

        // Master 6-digit PIN
        switchSecurityPasscode.setChecked(PrefMgr.getAmarokPassword() != null);
        switchSecurityPasscode.setOnClickListener(v -> {
            if (switchSecurityPasscode.isChecked()) {
                switchSecurityPasscode.setChecked(false);
                launchPinSetup.run();
            } else {
                switchSecurityPasscode.setChecked(true);
                deltazero.amarok.ui.PasswordAuthFragment.verifyMasterOrRun(this, () -> {
                    PrefMgr.setAmarokPassword(null);
                    refreshSecuritySummaries();
                    updateDashboardSummaries();
                    Toast.makeText(this, "6-digit PIN removed", Toast.LENGTH_SHORT).show();
                });
            }
        });

        // Hex Pattern Lock
        switchSecurityPattern.setChecked(PrefMgr.getAmarokPatternHash() != null);
        switchSecurityPattern.setOnClickListener(v -> {
            if (switchSecurityPattern.isChecked()) {
                switchSecurityPattern.setChecked(false);
                launchPatternSetup.run();
            } else {
                switchSecurityPattern.setChecked(true);
                deltazero.amarok.ui.PasswordAuthFragment.verifyMasterOrRun(this, () -> {
                    PrefMgr.setAmarokPatternHash(null);
                    refreshSecuritySummaries();
                    updateDashboardSummaries();
                    Toast.makeText(this, "Hex pattern removed", Toast.LENGTH_SHORT).show();
                });
            }
        });

        // Hide pattern lines
        switchSecurityInvisPattern.setChecked(PrefMgr.getEnableInvisPattern());
        switchSecurityInvisPattern.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            PrefMgr.setEnableInvisPattern(isChecked);
            Toast.makeText(this, isChecked ? "Pattern lines hidden" : "Pattern lines visible", Toast.LENGTH_SHORT).show();
        });

        // Calendar Disguise
        switchSecurityDisguise.setChecked(PrefMgr.getEnableDisguise());
        switchSecurityDisguise.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            PrefMgr.setEnableDisguise(isChecked);
            PrefMgr.setDoShowQuitDisguiseInstuct(true);
            if (isChecked) {
                SecurityUtil.lockAndDisguise();
            }
            LauncherIconController.setIconState(this,
                    isChecked ? LauncherIconController.IconState.DISGUISED : LauncherIconController.IconState.VISIBLE);
            updateDashboardSummaries();
            Toast.makeText(this, isChecked ? "Calendar disguise enabled" : "Calendar disguise disabled", Toast.LENGTH_SHORT).show();
        });

        // Duress & Decoy PINs
        btnConfigureDuress.setOnClickListener(v -> {
            String[] options = new String[]{
                    "Set Decoy Vault PIN (Unlocks benign fake vault)",
                    "Set Duress PIN (Instant emergency wipe)"
            };
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Duress & Decoy Security")
                    .setItems(options, (dialog, which) -> {
                        if (which == 0) showDecoyPinDialog();
                        else showDuressPinDialog();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });

        btnConfigureAutoRelock.setOnClickListener(v -> showAutoRelockDialog());
        btnArmWipe.setOnClickListener(v -> EmergencyWipeDialog.show(this));
        btnChangeAppHider.setOnClickListener(v -> startActivity(new Intent(this, SwitchAppHiderActivity.class)));
        btnChangeFileHider.setOnClickListener(v -> startActivity(new Intent(this, SwitchFileHiderActivity.class)));

        refreshSecuritySummaries();
    }

    private void updateBiometricAvailability() {
        boolean hasLock = PrefMgr.hasAnyVaultLockConfigured();
        if (switchSecurityBiometric != null) {
            switchSecurityBiometric.setEnabled(hasLock);
        }
        if (tvBiometricStatus != null) {
            tvBiometricStatus.setText(hasLock
                    ? "Fingerprint or face verification"
                    : "Set a 6-digit PIN or pattern first");
        }
    }

    private void refreshSecuritySummaries() {
        boolean hasPin = PrefMgr.getAmarokPassword() != null;
        boolean hasPattern = PrefMgr.getAmarokPatternHash() != null;

        updateBiometricAvailability();
        if (switchSecurityPasscode != null) switchSecurityPasscode.setChecked(hasPin);
        if (switchSecurityPattern != null) switchSecurityPattern.setChecked(hasPattern);
        if (tvPinStatus != null) {
            tvPinStatus.setText(hasPin ? "Active · Tap to change" : "Not set · Tap to configure");
        }
        if (tvPatternStatus != null) {
            tvPatternStatus.setText(hasPattern ? "Active · Tap to change" : "Not set · Tap to configure");
        }
        if (groupInvisPattern != null) {
            groupInvisPattern.setVisibility(hasPattern ? View.VISIBLE : View.GONE);
        }
        if (tvDuressSummary != null) {
            String decoyState = PrefMgr.getDecoyPasscode() != null ? "On" : "Off";
            String duressState = PrefMgr.getDuressPasscode() != null ? "On" : "Off";
            tvDuressSummary.setText("Decoy: " + decoyState + " · Duress: " + duressState);
        }

        if (tvAutoRelockSummary != null) {
            tvAutoRelockSummary.setText("Current timeout: " + PrefMgr.getAutoRelockTimeoutLabel(PrefMgr.getAutoRelockTimeout()));
        }
        if (tvAppHiderInfo != null) {
            tvAppHiderInfo.setText("Current Mode: " + PrefMgr.getAppHider(this).getClass().getSimpleName());
        }
        if (tvFileHiderInfo != null) {
            tvFileHiderInfo.setText("Current Mode: " + PrefMgr.getFileHider(this).getClass().getSimpleName());
        }
        if (tvAppLockSummary != null) {
            int lockedCount = SecurityUtil.isDecoyMode() ? 0 : PrefMgr.getLockedApps().size();
            boolean enabled = !SecurityUtil.isDecoyMode() && PrefMgr.isAppLockEnabled();
            tvAppLockSummary.setText((enabled ? "Active · " : "Paused · ")
                    + lockedCount + (lockedCount == 1 ? " app protected" : " apps protected"));
        }
    }

    private void showAutoRelockDialog() {
        final int[] timeouts = {
                PrefMgr.RELOCK_TIMEOUT_IMMEDIATELY,
                PrefMgr.RELOCK_TIMEOUT_30_SECONDS,
                PrefMgr.RELOCK_TIMEOUT_2_MINUTES,
                PrefMgr.RELOCK_TIMEOUT_5_MINUTES,
                -1
        };
        final String[] options = {
                "Immediately",
                "30 seconds",
                "2 minutes",
                "5 minutes",
                "Custom duration..."
        };

        int currentTimeout = PrefMgr.getAutoRelockTimeout();
        int selectedIndex = 4;
        for (int i = 0; i < 4; i++) {
            if (timeouts[i] == currentTimeout) {
                selectedIndex = i;
                break;
            }
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle("Automatic Relock Duration")
                .setSingleChoiceItems(options, selectedIndex, (dialog, which) -> {
                    dialog.dismiss();
                    if (which == 4) {
                        showCustomRelockTimeoutDialog();
                    } else {
                        PrefMgr.setAutoRelockTimeout(timeouts[which]);
                        refreshSecuritySummaries();
                        Toast.makeText(this, "Relock set to " + options[which], Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showCustomRelockTimeoutDialog() {
        final EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("Seconds (1 - 86400)");
        int current = PrefMgr.getAutoRelockTimeout();
        input.setText(String.valueOf(current > 0 ? current : 60));

        new MaterialAlertDialogBuilder(this)
                .setTitle("Custom Relock Duration")
                .setMessage("Enter the delay in seconds before the vault automatically relocks:")
                .setView(input)
                .setPositiveButton(R.string.confirm, (dialog, which) -> {
                    String str = input.getText().toString().trim();
                    try {
                        int sec = Integer.parseInt(str);
                        if (sec <= 0 || sec > 86400) {
                            Toast.makeText(this, "Enter between 1 and 86400 seconds.", Toast.LENGTH_LONG).show();
                            return;
                        }
                        PrefMgr.setAutoRelockTimeout(sec);
                        refreshSecuritySummaries();
                    } catch (NumberFormatException e) {
                        Toast.makeText(this, "Invalid number entered.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showDecoyPinDialog() {
        if (PrefMgr.getAmarokPassword() == null) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("6-digit PIN Required")
                    .setMessage("Please set a 6-digit vault PIN first before configuring a Decoy PIN.")
                    .setPositiveButton("Set 6-digit PIN", (dialog, which) -> new SetPasswordFragment()
                            .setCallback(password -> {
                                if (password != null) {
                                    PrefMgr.setAmarokPassword(HashUtil.calculateHash(password));
                                    SecurityUtil.unlock();
                                    refreshSecuritySummaries();
                                    updateDashboardSummaries();
                                    showDecoyPinDialog();
                                }
                            })
                            .show(getSupportFragmentManager(), null))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }

        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(SetPasswordFragment.PIN_LENGTH)});
        input.setHint("Enter 6-digit decoy PIN");

        new MaterialAlertDialogBuilder(this)
                .setTitle("Configure Decoy Vault PIN")
                .setMessage("Unlocks Amarok into an empty benign vault with no hidden files or apps revealed.")
                .setView(input)
                .setPositiveButton("Save", (dialog, which) -> {
                    String pin = input.getText().toString();
                    if (SetPasswordFragment.isValidSixDigitPin(pin)) {
                        if (HashUtil.verifyHash(pin, PrefMgr.getAmarokPassword())) {
                            Toast.makeText(this, "Decoy PIN must differ from Master PIN", Toast.LENGTH_LONG).show();
                            return;
                        }
                        if (HashUtil.verifyHash(pin, PrefMgr.getDuressPasscode())) {
                            Toast.makeText(this, "Decoy PIN must differ from Duress PIN", Toast.LENGTH_LONG).show();
                            return;
                        }
                        PrefMgr.setDecoyPasscode(HashUtil.calculateHash(pin));
                        refreshSecuritySummaries();
                        updateDashboardSummaries();
                        Toast.makeText(this, "Decoy PIN activated", Toast.LENGTH_SHORT).show();
                    } else if (pin.isEmpty()) {
                        PrefMgr.setDecoyPasscode(null);
                        refreshSecuritySummaries();
                        updateDashboardSummaries();
                        Toast.makeText(this, "Decoy PIN disabled", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, R.string.password_length_error, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton("Clear", (dialog, which) -> {
                    PrefMgr.setDecoyPasscode(null);
                    refreshSecuritySummaries();
                    updateDashboardSummaries();
                    Toast.makeText(this, "Decoy PIN removed", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showDuressPinDialog() {
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(SetPasswordFragment.PIN_LENGTH)});
        input.setHint("Enter 6-digit emergency PIN");

        new MaterialAlertDialogBuilder(this)
                .setTitle("Configure Emergency Duress PIN")
                .setMessage("Entering this PIN on the lock screen immediately purges and wipes vault data.")
                .setView(input)
                .setPositiveButton("Save", (dialog, which) -> {
                    String pin = input.getText().toString();
                    if (SetPasswordFragment.isValidSixDigitPin(pin)) {
                        if (HashUtil.verifyHash(pin, PrefMgr.getAmarokPassword())) {
                            Toast.makeText(this, "Duress PIN must differ from Master PIN", Toast.LENGTH_LONG).show();
                            return;
                        }
                        if (HashUtil.verifyHash(pin, PrefMgr.getDecoyPasscode())) {
                            Toast.makeText(this, "Duress PIN must differ from Decoy PIN", Toast.LENGTH_LONG).show();
                            return;
                        }
                        PrefMgr.setDuressPasscode(HashUtil.calculateHash(pin));
                        refreshSecuritySummaries();
                        updateDashboardSummaries();
                        Toast.makeText(this, "Duress PIN activated", Toast.LENGTH_SHORT).show();
                    } else if (pin.isEmpty()) {
                        PrefMgr.setDuressPasscode(null);
                        refreshSecuritySummaries();
                        updateDashboardSummaries();
                        Toast.makeText(this, "Duress PIN disabled", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, R.string.password_length_error, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton("Clear", (dialog, which) -> {
                    PrefMgr.setDuressPasscode(null);
                    refreshSecuritySummaries();
                    updateDashboardSummaries();
                    Toast.makeText(this, "Duress PIN removed", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void setupSettingsPanel() {
        switchSettingsLiveStatus.setChecked(PrefMgr.getEnableQuickHideService());
        switchSettingsLiveStatus.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            PrefMgr.setEnableQuickHideService(isChecked);
            if (isChecked) QuickHideService.startService(this);
            else QuickHideService.stopService(this);
        });

        switchSettingsBlockScreenshots.setChecked(PrefMgr.getBlockScreenshots());
        switchSettingsBlockScreenshots.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            PrefMgr.setBlockScreenshots(isChecked);
            if (isChecked) {
                getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
            } else {
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }
        });

        switchSettingsHideRecents.setChecked(PrefMgr.getHideFromRecents());
        switchSettingsHideRecents.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) PrefMgr.setHideFromRecents(isChecked);
        });

        switchSettingsDisableSecurityUnhidden.setChecked(PrefMgr.getDisableSecurityWhenUnhidden());
        switchSettingsDisableSecurityUnhidden.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) PrefMgr.setDisableSecurityWhenUnhidden(isChecked);
        });

        switchSettingsDisableToasts.setChecked(PrefMgr.getDisableToasts());
        switchSettingsDisableToasts.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) PrefMgr.setDisableToasts(isChecked);
        });

        switchSettingsEnablePanicButton.setChecked(PrefMgr.getEnablePanicButton());
        switchSettingsEnablePanicButton.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            if (isChecked) {
                PermissionUtil.requestSystemAlertPermission(this, new OnPermissionCallback() {
                    @Override
                    public void onGranted(@NonNull List<String> permissions, boolean all) {
                        PrefMgr.setEnablePanicButton(true);
                        QuickHideService.startService(MainActivity.this);
                        Toast.makeText(MainActivity.this, "Panic button active", Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onDenied(@NonNull List<String> permissions, boolean never) {
                        Toast.makeText(MainActivity.this, R.string.alert_permission_denied, Toast.LENGTH_LONG).show();
                        switchSettingsEnablePanicButton.setChecked(false);
                        PrefMgr.setEnablePanicButton(false);
                    }
                });
            } else {
                PrefMgr.setEnablePanicButton(false);
                PrefMgr.resetPanicButtonPosition();
                QuickHideService.stopService(this);
                if (PrefMgr.getEnableQuickHideService()) {
                    buttonView.postDelayed(() -> QuickHideService.startService(MainActivity.this), 150L);
                }
            }
        });

        btnPanicColor.setOnClickListener(v -> {
            var builder = new ColorPickerDialog.Builder(this)
                    .setTitle("Select Panic Button Color")
                    .setPreferenceName("PanicButtonColorPicker")
                    .setPositiveButton("OK", (ColorEnvelopeListener) (envelope, fromUser) -> {
                        PrefMgr.setPanicButtonColor(envelope.getColor());
                        if (PrefMgr.getEnableQuickHideService() && PrefMgr.getEnablePanicButton()) {
                            QuickHideService.startService(this);
                        }
                        Toast.makeText(this, "Color updated", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton(R.string.cancel, (d, i) -> d.dismiss())
                    .attachAlphaSlideBar(true)
                    .attachBrightnessSlideBar(true)
                    .setBottomSpace(12);
            builder.getColorPickerView().setInitialColor(PrefMgr.getPanicButtonColor());
            builder.show();
        });

        switchSettingsEnableAutoHide.setChecked(PrefMgr.getEnableAutoHide());
        switchSettingsEnableAutoHide.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) PrefMgr.setEnableAutoHide(isChecked);
        });

        sliderAutoHideDelay.setValue((float) PrefMgr.getAutoHideDelay());
        tvAutoHideDelaySummary.setText("Delay before auto lock: " + PrefMgr.getAutoHideDelay() + " seconds");
        sliderAutoHideDelay.addOnChangeListener((slider, value, fromUser) -> {
            int delay = (int) value;
            PrefMgr.setAutoHideDelay(delay);
            tvAutoHideDelaySummary.setText("Delay before auto lock: " + delay + " seconds");
        });

        boolean xposedActive = XHidePrefBridge.isAvailable;
        if (labelXposed != null) labelXposed.setVisibility(xposedActive ? View.VISIBLE : View.GONE);
        if (cardXposed != null) cardXposed.setVisibility(xposedActive ? View.VISIBLE : View.GONE);
        if (xposedActive) {
            tvXposedStatus.setText("Status: Xposed Active (v" + XHidePrefBridge.xposedVersion + ")");
            switchSettingsEnableXHide.setEnabled(true);
            switchSettingsDisableOnlyWithXHide.setEnabled(PrefMgr.isXHideEnabled());
        }

        switchSettingsEnableXHide.setChecked(PrefMgr.isXHideEnabled());
        switchSettingsEnableXHide.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            PrefMgr.setXHideEnabled(isChecked);
            switchSettingsDisableOnlyWithXHide.setEnabled(isChecked);
        });

        switchSettingsDisableOnlyWithXHide.setChecked(PrefMgr.getDisableOnlyWithXHide());
        switchSettingsDisableOnlyWithXHide.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) PrefMgr.setDisableOnlyWithXHide(isChecked);
        });

        switchSettingsDynamicColor.setChecked(PrefMgr.getEnableDynamicColor());
        switchSettingsDynamicColor.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            PrefMgr.setEnableDynamicColor(isChecked);
            Toast.makeText(this, R.string.apply_on_restart, Toast.LENGTH_SHORT).show();
        });

        final int[] NIGHT_MODES = {
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                AppCompatDelegate.MODE_NIGHT_NO,
                AppCompatDelegate.MODE_NIGHT_YES
        };
        final int[] DARK_THEME_LABELS = {
                R.string.dark_theme_follow_system,
                R.string.dark_theme_light,
                R.string.dark_theme_dark
        };

        int currentNightMode = PrefMgr.getDarkTheme();
        int idx = 0;
        for (int i = 0; i < NIGHT_MODES.length; i++) {
            if (NIGHT_MODES[i] == currentNightMode) {
                idx = i;
                break;
            }
        }
        tvSettingsDarkThemeSummary.setText(DARK_THEME_LABELS[idx]);

        btnSettingsDarkTheme.setOnClickListener(v -> {
            String[] options = new String[DARK_THEME_LABELS.length];
            for (int i = 0; i < DARK_THEME_LABELS.length; i++) options[i] = getString(DARK_THEME_LABELS[i]);
            int init = 0;
            int val = PrefMgr.getDarkTheme();
            for (int i = 0; i < NIGHT_MODES.length; i++) {
                if (NIGHT_MODES[i] == val) {
                    init = i;
                    break;
                }
            }
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.dark_theme)
                    .setSingleChoiceItems(options, init, (dialog, which) -> {
                        PrefMgr.setDarkTheme(NIGHT_MODES[which]);
                        AppCompatDelegate.setDefaultNightMode(NIGHT_MODES[which]);
                        tvSettingsDarkThemeSummary.setText(DARK_THEME_LABELS[which]);
                        dialog.dismiss();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });

        btnSettingsLanguage.setOnClickListener(v -> SwitchLocaleUtil.switchLocale(this));

        switchSettingsInvertTitleColor.setChecked(PrefMgr.getInvertTileColor());
        switchSettingsInvertTitleColor.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!buttonView.isPressed()) return;
            PrefMgr.setInvertTileColor(isChecked);
            Toast.makeText(this, R.string.apply_on_restart, Toast.LENGTH_SHORT).show();
        });

        String appVersionName = "0.10.1";
        try {
            appVersionName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignore) {}
        tvSettingsVersionSummary.setText(getString(R.string.check_update_description, appVersionName));
        btnSettingsCheckUpdate.setOnClickListener(v -> UpdateUtil.checkAndNotify(this, false));

        UpdateUtil.UpdateChannel currentChannel = PrefMgr.getUpdateChannel();
        tvSettingsUpdateChannelSummary.setText("Channel: " + (currentChannel == UpdateUtil.UpdateChannel.RELEASE ? "Stable releases" : "Beta channel"));
        btnSettingsUpdateChannel.setOnClickListener(v -> {
            String[] channels = {"Stable releases", "Beta channel"};
            UpdateUtil.UpdateChannel active = PrefMgr.getUpdateChannel();
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.update_channel)
                    .setSingleChoiceItems(channels, active == UpdateUtil.UpdateChannel.RELEASE ? 0 : 1, (dialog, which) -> {
                        String next = (which == 0) ? UpdateUtil.UpdateChannel.RELEASE.name() : UpdateUtil.UpdateChannel.BETA.name();
                        PrefMgr.getPrefs().edit().putString(PrefMgr.UPDATE_CHANNEL, next).apply();
                        tvSettingsUpdateChannelSummary.setText("Channel: " + channels[which]);
                        dialog.dismiss();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });

        switchSettingsAutoUpdate.setChecked(PrefMgr.getPrefs().getBoolean(PrefMgr.IS_ENABLE_AUTO_UPDATE, true));
        switchSettingsAutoUpdate.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                PrefMgr.getPrefs().edit().putBoolean(PrefMgr.IS_ENABLE_AUTO_UPDATE, isChecked).apply();
            }
        });

        btnSettingsForceUnhide.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.force_unhide)
                .setMessage(R.string.force_unhide_confirm_msg)
                .setPositiveButton(R.string.confirm, (d, w) -> {
                    Hider.forceUnhide(this);
                    Toast.makeText(this, R.string.performing_force_unhide, Toast.LENGTH_LONG).show();
                    finish();
                })
                .setNegativeButton(R.string.cancel, null)
                .show());

        btnSettingsUsage.setOnClickListener(v ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.doc_url)))));
        btnSettingsGithub.setOnClickListener(v ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/deltazefiro/Amarok-Hider"))));
        btnSettingsTelegram.setOnClickListener(v ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/amarok_dev"))));
        btnSettingsParticipateTranslation.setOnClickListener(v ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://hosted.weblate.org/engage/amarok-hider/"))));
    }

    public void changeStatus(View view) {
        if (SecurityUtil.isDecoyMode()) {
            Toast.makeText(this, "All items secured", Toast.LENGTH_SHORT).show();
            return;
        }
        if (view != null) {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
        }
        if (Hider.getState() == Hider.State.HIDDEN) Hider.unhide(this);
        else Hider.hide(this);
    }

    public void refreshUi(Hider.State state) {
        if (SecurityUtil.isDecoyMode()) {
            stopProcessingAnimation();
            btRevealAll.setVisibility(View.GONE);
            btChangeStatus.setEnabled(true);
            btChangeStatus.setText(R.string.hide_all);
            btChangeStatus.setIconResource(R.drawable.ic_paw);
            ivStatusImg.setImageResource(R.drawable.img_status_visible);
            ivStatusImg.setImageTintList(null);
            tvStatus.setText(R.string.visible_status);
            tvStatusInfo.setText(R.string.visible_moto);
            if (tvStatusPill != null) tvStatusPill.setText("EXPOSED");
            return;
        }

        Set<String> totalPaths = PrefMgr.getHideFilePath();
        Set<String> hiddenPaths = new java.util.HashSet<>(PrefMgr.getCurrentlyHiddenPaths());
        hiddenPaths.retainAll(totalPaths);
        boolean isPartial = state != Hider.State.PROCESSING && !hiddenPaths.isEmpty() && hiddenPaths.size() < totalPaths.size();

        if (isPartial) {
            stopProcessingAnimation();
            piProcessStatus.hide();
            btChangeStatus.setEnabled(true);
            btRevealAll.setEnabled(true);
            btRevealAll.setVisibility(View.VISIBLE);

            ivStatusImg.setImageResource(R.drawable.img_status_visible);
            ivStatusImg.setImageTintList(null);

            btChangeStatus.setText(R.string.hide_all);
            btChangeStatus.setIconResource(R.drawable.ic_paw);
            btRevealAll.setText(R.string.unhide_all);

            tvStatus.setText(R.string.vault_partially_secured);
            tvStatusInfo.setText(hiddenPaths.size() + " of " + totalPaths.size() + " folders secured");
            if (tvStatusPill != null) tvStatusPill.setText("PARTIAL");
            lastLogicalState = null;
            return;
        }

        btRevealAll.setVisibility(View.GONE);

        Hider.State logicalState = state;
        if (state != Hider.State.PROCESSING) {
            if (!totalPaths.isEmpty()) {
                if (hiddenPaths.isEmpty()) logicalState = Hider.State.VISIBLE;
                else if (hiddenPaths.size() == totalPaths.size()) logicalState = Hider.State.HIDDEN;
            }

            if (logicalState == Hider.State.HIDDEN && state != Hider.State.HIDDEN) {
                Hider.state.postValue(Hider.State.HIDDEN);
            } else if (logicalState == Hider.State.VISIBLE && state != Hider.State.VISIBLE) {
                Hider.state.postValue(Hider.State.VISIBLE);
            }
        }

        if (logicalState == Hider.State.PROCESSING) {
            startProcessingAnimation();
            return;
        }

        stopProcessingAnimation();

        boolean stateChanged = (lastLogicalState != null && lastLogicalState != logicalState);
        Hider.State prevState = lastLogicalState;
        lastLogicalState = logicalState;

        switch (logicalState) {
            case HIDDEN -> {
                btChangeStatus.setEnabled(true);
                btChangeStatus.setText(R.string.unhide_all);
                btChangeStatus.setIconResource(R.drawable.visibility_off_24dp);

                ivStatusImg.setImageResource(R.drawable.img_status_hidden);
                ivStatusImg.setImageTintList(getColorStateList(R.color.midnight_primary));
                tvStatus.setText(R.string.hidden_status);
                tvStatusInfo.setText(R.string.hidden_moto);
                if (tvStatusPill != null) tvStatusPill.setText("PROTECTED");

                if (stateChanged) {
                    ivStatusImg.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                }
            }
            case VISIBLE -> {
                btChangeStatus.setEnabled(true);
                btChangeStatus.setText(R.string.hide_all);
                btChangeStatus.setIconResource(R.drawable.ic_paw);

                ivStatusImg.setImageResource(R.drawable.img_status_visible);
                ivStatusImg.setImageTintList(null);
                tvStatus.setText(R.string.visible_status);
                tvStatusInfo.setText(R.string.visible_moto);
                if (tvStatusPill != null) tvStatusPill.setText("EXPOSED");

                if (stateChanged) {
                    ivStatusImg.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                    if (prevState == Hider.State.HIDDEN && konfettiView != null) {
                        konfettiView.start(EasterEggUtil.explodeParty);
                    }
                }
            }
        }
    }

    private void startProcessingAnimation() {
        piProcessStatus.setVisibility(View.VISIBLE);
        piProcessStatus.show();
        btChangeStatus.setEnabled(false);
        btRevealAll.setEnabled(false);
        tvStatus.setText(R.string.processing);
        tvStatusInfo.setText("Applying privacy changes…");
        if (tvStatusPill != null) tvStatusPill.setText("WORKING");
    }

    private void stopProcessingAnimation() {
        piProcessStatus.hide();
        piProcessStatus.setVisibility(View.GONE);
        btChangeStatus.setEnabled(true);
        btRevealAll.setEnabled(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (fileListAdapter != null) {
            String q = etFilesSearch != null ? etFilesSearch.getText().toString() : "";
            fileListAdapter.reloadFromPrefs(q);
            updateFilesSummary();
        }
        if (appListAdapter != null) {
            appListAdapter.refreshHiddenCache();
            appListAdapter.notifyDataSetChanged();
            updateAppsHiddenChip();
        }
        refreshSchedulingUi();
        refreshSecuritySummaries();
        refreshUi(Hider.getState());
        updateDashboardSummaries();
    }
}
