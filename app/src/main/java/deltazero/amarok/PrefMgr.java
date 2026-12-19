package deltazero.amarok;

import static android.content.Context.MODE_PRIVATE;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import deltazero.amarok.apphider.BaseAppHider;
import deltazero.amarok.apphider.DhizukuAppHider;
import deltazero.amarok.apphider.DsmAppHider;
import deltazero.amarok.apphider.NoneAppHider;
import deltazero.amarok.apphider.RootAppHider;
import deltazero.amarok.apphider.ShizukuAppHider;
import deltazero.amarok.applock.PerAppLockRule;
import deltazero.amarok.filehider.BaseFileHider;
import deltazero.amarok.filehider.ChmodFileHider;
import deltazero.amarok.filehider.NoMediaFileHider;
import deltazero.amarok.filehider.NoneFileHider;
import deltazero.amarok.filehider.ObfuscateFileHider;
import deltazero.amarok.utils.SecurityUtil;
import deltazero.amarok.utils.StealthScheduler;
import deltazero.amarok.utils.UpdateUtil;

/**
 * Thread-safe SharedPreferences manager for Amarok.
 * Every mutation creates an isolated SharedPreferences.Editor to eliminate cross-thread race conditions.
 */
public final class PrefMgr {
    private static final String TAG = "PrefMgr";
    private static volatile SharedPreferences mPrefs;
    public static final String MAIN_PREF_FILENAME = "deltazero.amarok.prefs";
    public static volatile boolean initialized = false;

    public static void init(Context context) {
        mPrefs = context.getApplicationContext().getSharedPreferences(MAIN_PREF_FILENAME, MODE_PRIVATE);
        initialized = true;
    }

    public static SharedPreferences getPrefs() {
        return mPrefs;
    }

    public static final String HIDE_FILE_PATH = "hideFilePath";
    public static final String IS_HIDDEN = "isHidden";
    public static final String HIDE_PKG_NAMES = "hidePkgNames";
    public static final String APP_HIDER_MODE = "appHiderMode";
    public static final String FILE_HIDER_MODE = "fileHiderMode";
    public static final String IS_ENABLE_AUTO_UPDATE = "isEnableAutoUpdate";
    public static final String ENABLE_OBFUSCATE_FILE_HEADER = "enableObfuscateFileHeader";
    public static final String ENABLE_OBFUSCATE_TEXT_FILE = "enableObfuscateTextFile";
    public static final String ENABLE_OBFUSCATE_TEXT_FILE_ENHANCED = "enableObfuscateTextFileEnhanced";
    public static final String ENABLE_QUICK_HIDE_SERVICE = "enableQuickHideService";
    public static final String ENABLE_PANIC_BUTTON = "enablePanicButton";
    public static final String AMAROK_PASSWORD = "amarokPassword";
    public static final String AMAROK_PATTERN_HASH = "amarokPatternHash";
    public static final String ENABLE_AMAROK_BIOMETRIC_AUTH = "enableAmarokBiometricAuth";
    public static final String ENABLE_DYNAMIC_COLOR = "enableDynamicColor";
    public static final String ENABLE_DISGUISE = "enableDisguise";
    public static final String DO_SHOW_QUIT_DISGUISE_INSTRUCT = "doShowQuitDisguiseInstuct";
    public static final String SHOW_WELCOME = "showWelcome";
    public static final String ENABLE_AUTO_HIDE = "enableAutoHide";
    public static final String AUTO_HIDE_DELAY = "autoHideDelay";
    public static final String AUTO_RELOCK_TIMEOUT = "autoRelockTimeout";
    public static final int RELOCK_TIMEOUT_IMMEDIATELY = 0;
    public static final int RELOCK_TIMEOUT_30_SECONDS = 30;
    public static final int RELOCK_TIMEOUT_2_MINUTES = 120;
    public static final int RELOCK_TIMEOUT_5_MINUTES = 300;
    public static final String BLOCK_SCREENSHOTS = "blockScreenshots";
    public static final String ENABLE_X_HIDE = "enableXHide";
    public static final String DISABLE_ONLY_WITH_XHIDE = "disableOnlyWithXHide";
    public static final String DISABLE_TOASTS = "disableToasts";
    public static final String INVERT_TILE_COLOR = "invertTileColor";
    public static final String DISABLE_SECURITY_WHEN_UNHIDDEN = "disableSecurityWhenUnhidden";
    public static final String HIDE_FROM_RECENTS = "hideFromRecents";
    public static final String UPDATE_CHANNEL = "updateChannel";
    public static final String PANIC_BUTTON_COLOR = "panicButtonColor";
    public static final String PANIC_BUTTON_Y = "panicButtonY";
    public static final String PANIC_BUTTON_LEFT_EDGE = "panicButtonLeftEdge";
    public static final String DARK_THEME = "darkTheme";
    public static final String CURRENTLY_HIDDEN_PATHS = "currentlyHiddenPaths";
    public static final String SCHEDULED_RULE_IDS = "scheduledStealthRuleIds";

    // AppLock keys
    public static final String APPLOCK_ENABLED = "applock_enabled";
    public static final String APPLOCK_PACKAGES = "applock_packages";
    public static final String APPLOCK_RELOCK_MODE = "applock_relock_mode";
    public static final String APPLOCK_BIOMETRIC = "applock_biometric";
    public static final String APPLOCK_PER_APP_RULES = "applock_per_app_rules";

    // Calendar disguise local agenda storage
    public static final String CALENDAR_EVENTS_JSON = "calendar_events_json";

    public static final int APPLOCK_RELOCK_IMMEDIATE = 0;
    public static final int APPLOCK_RELOCK_SCREEN_OFF = -1;
    public static final int APPLOCK_RELOCK_30S = 30;
    public static final int APPLOCK_RELOCK_60S = 60;
    public static final int APPLOCK_RELOCK_300S = 300;

    @NonNull
    public static Set<String> getHideFilePath() {
        return new HashSet<>(mPrefs.getStringSet(HIDE_FILE_PATH, new HashSet<>()));
    }

    public static void setHideFilePath(Set<String> path) {
        mPrefs.edit().putStringSet(HIDE_FILE_PATH, path == null ? new HashSet<>() : new HashSet<>(path)).apply();
    }

    @NonNull
    public static Set<String> getCurrentlyHiddenPaths() {
        return new HashSet<>(mPrefs.getStringSet(CURRENTLY_HIDDEN_PATHS, new HashSet<>()));
    }

    public static void setCurrentlyHiddenPaths(Set<String> paths) {
        mPrefs.edit().putStringSet(CURRENTLY_HIDDEN_PATHS, paths == null ? new HashSet<>() : new HashSet<>(paths)).apply();
    }

    @NonNull
    public static Set<String> getScheduledRuleIds() {
        return new HashSet<>(mPrefs.getStringSet(SCHEDULED_RULE_IDS, new HashSet<>()));
    }

    public static void setScheduledRuleIds(Set<String> ids) {
        mPrefs.edit().putStringSet(SCHEDULED_RULE_IDS, ids == null ? new HashSet<>() : new HashSet<>(ids)).apply();
    }

    @NonNull
    public static List<StealthRule> getStealthRules() {
        String jsonStr = mPrefs.getString("stealthRules", "[]");
        List<StealthRule> rules = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(jsonStr);
            for (int i = 0; i < arr.length(); i++) {
                StealthRule rule = StealthRule.fromJsonObject(arr.getJSONObject(i));
                if (rule != null) {
                    rules.add(rule);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed parsing stealthRules JSON", e);
        }
        return rules;
    }

    public static void setStealthRules(List<StealthRule> rules) {
        JSONArray arr = new JSONArray();
        if (rules != null) {
            for (StealthRule rule : rules) {
                JSONObject obj = rule.toJsonObject();
                if (obj != null) {
                    arr.put(obj);
                }
            }
        }
        mPrefs.edit().putString("stealthRules", arr.toString()).apply();
    }

    public static boolean getIsHidden() {
        return mPrefs.getBoolean(IS_HIDDEN, false);
    }

    public static void setIsHidden(boolean isHidden) {
        mPrefs.edit().putBoolean(IS_HIDDEN, isHidden).apply();
    }

    @NonNull
    public static Set<String> getHideApps() {
        return new HashSet<>(mPrefs.getStringSet(HIDE_PKG_NAMES, new HashSet<>()));
    }

    public static void setHideApps(Set<String> pkgNames) {
        mPrefs.edit().putStringSet(HIDE_PKG_NAMES, pkgNames == null ? new HashSet<>() : new HashSet<>(pkgNames)).apply();
    }

    // --- AppLock preferences ---

    public static boolean isAppLockEnabled() {
        return mPrefs.getBoolean(APPLOCK_ENABLED, false);
    }

    public static void setAppLockEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(APPLOCK_ENABLED, enabled).apply();
    }

    @NonNull
    public static Set<String> getLockedApps() {
        return new HashSet<>(mPrefs.getStringSet(APPLOCK_PACKAGES, new HashSet<>()));
    }

    public static void setLockedApps(Set<String> packages) {
        mPrefs.edit().putStringSet(APPLOCK_PACKAGES, packages == null ? new HashSet<>() : new HashSet<>(packages)).apply();
    }

    public static int getAppLockRelockMode() {
        return mPrefs.getInt(APPLOCK_RELOCK_MODE, APPLOCK_RELOCK_SCREEN_OFF);
    }

    public static void setAppLockRelockMode(int mode) {
        mPrefs.edit().putInt(APPLOCK_RELOCK_MODE, mode).apply();
    }

    public static boolean isAppLockBiometricEnabled() {
        return mPrefs.getBoolean(APPLOCK_BIOMETRIC, true);
    }

    public static void setAppLockBiometricEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(APPLOCK_BIOMETRIC, enabled).apply();
    }

    @NonNull
    public static Map<String, PerAppLockRule> getAllPerAppLockRules() {
        Map<String, PerAppLockRule> map = new HashMap<>();
        String jsonStr = mPrefs.getString(APPLOCK_PER_APP_RULES, "[]");
        try {
            JSONArray arr = new JSONArray(jsonStr);
            for (int i = 0; i < arr.length(); i++) {
                PerAppLockRule r = PerAppLockRule.fromJsonObject(arr.optJSONObject(i));
                if (r != null) {
                    map.put(r.packageName, r);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed parsing perAppLockRules JSON", e);
        }
        return map;
    }

    @NonNull
    public static PerAppLockRule getPerAppLockRule(@NonNull String packageName) {
        PerAppLockRule existing = getAllPerAppLockRules().get(packageName);
        return existing != null ? existing : new PerAppLockRule(packageName);
    }

    public static void setPerAppLockRule(@NonNull PerAppLockRule rule) {
        Map<String, PerAppLockRule> map = getAllPerAppLockRules();
        if (rule.isCustomized()) {
            map.put(rule.packageName, rule);
        } else {
            map.remove(rule.packageName);
        }
        JSONArray arr = new JSONArray();
        for (PerAppLockRule r : map.values()) {
            JSONObject obj = r.toJsonObject();
            if (obj != null) arr.put(obj);
        }
        mPrefs.edit().putString(APPLOCK_PER_APP_RULES, arr.toString()).apply();
    }

    public static BaseAppHider getAppHider(Context context) {
        return switch (mPrefs.getInt(APP_HIDER_MODE, 0)) {
            case 0 -> new NoneAppHider(context);
            case 1 -> new RootAppHider(context);
            case 2 -> new DsmAppHider(context);
            case 3 -> new ShizukuAppHider(context);
            case 4 -> new DhizukuAppHider(context);
            default -> new NoneAppHider(context);
        };
    }

    public static void setAppHiderMode(Class<? extends BaseAppHider> mode) {
        int modeCode;
        if (mode == NoneAppHider.class) modeCode = 0;
        else if (mode == RootAppHider.class) modeCode = 1;
        else if (mode == DsmAppHider.class) modeCode = 2;
        else if (mode == ShizukuAppHider.class) modeCode = 3;
        else if (mode == DhizukuAppHider.class) modeCode = 4;
        else throw new IllegalArgumentException("Unknown AppHider mode: " + mode);
        mPrefs.edit().putInt(APP_HIDER_MODE, modeCode).apply();
    }

    public static BaseFileHider getFileHider(Context context) {
        return switch (mPrefs.getInt(FILE_HIDER_MODE, 1)) {
            case 0 -> new NoneFileHider(context);
            case 1 -> new ObfuscateFileHider(context);
            case 2 -> new NoMediaFileHider(context);
            case 3 -> new ChmodFileHider(context);
            default -> new ObfuscateFileHider(context);
        };
    }

    public static void setFileHiderMode(Class<? extends BaseFileHider> mode) {
        int modeCode;
        if (mode == NoneFileHider.class) modeCode = 0;
        else if (mode == ObfuscateFileHider.class) modeCode = 1;
        else if (mode == NoMediaFileHider.class) modeCode = 2;
        else if (mode == ChmodFileHider.class) modeCode = 3;
        else throw new IllegalArgumentException("Unknown FileHider mode: " + mode);
        mPrefs.edit().putInt(FILE_HIDER_MODE, modeCode).apply();
    }

    public static boolean getEnableAutoUpdate() {
        return mPrefs.getBoolean(IS_ENABLE_AUTO_UPDATE, true);
    }

    public static void setEnableAutoUpdate(boolean isEnable) {
        mPrefs.edit().putBoolean(IS_ENABLE_AUTO_UPDATE, isEnable).apply();
    }

    public static boolean getEnableObfuscateFileHeader() {
        return mPrefs.getBoolean(ENABLE_OBFUSCATE_FILE_HEADER, false);
    }

    public static void setEnableObfuscateFileHeader(boolean ifObfuscateFileHeader) {
        mPrefs.edit().putBoolean(ENABLE_OBFUSCATE_FILE_HEADER, ifObfuscateFileHeader).apply();
    }

    public static boolean getEnableObfuscateTextFile() {
        return mPrefs.getBoolean(ENABLE_OBFUSCATE_TEXT_FILE, false);
    }

    public static void setEnableObfuscateTextFile(boolean ifObfuscateTextFile) {
        mPrefs.edit().putBoolean(ENABLE_OBFUSCATE_TEXT_FILE, ifObfuscateTextFile).apply();
    }

    public static boolean getEnableObfuscateTextFileEnhanced() {
        return mPrefs.getBoolean(ENABLE_OBFUSCATE_TEXT_FILE_ENHANCED, false);
    }

    public static void setEnableObfuscateTextFileEnhanced(boolean ifObfuscateTextFileEnhanced) {
        mPrefs.edit().putBoolean(ENABLE_OBFUSCATE_TEXT_FILE_ENHANCED, ifObfuscateTextFileEnhanced).apply();
    }

    public static boolean getEnableQuickHideService() {
        return mPrefs.getBoolean(ENABLE_QUICK_HIDE_SERVICE, false);
    }

    public static void setEnableQuickHideService(boolean isEnableQuickHideService) {
        mPrefs.edit().putBoolean(ENABLE_QUICK_HIDE_SERVICE, isEnableQuickHideService).apply();
    }

    public static boolean getEnablePanicButton() {
        return mPrefs.getBoolean(ENABLE_PANIC_BUTTON, false);
    }

    public static void setEnablePanicButton(boolean isEnablePanicButton) {
        mPrefs.edit().putBoolean(ENABLE_PANIC_BUTTON, isEnablePanicButton).apply();
    }

    @Nullable
    public static String getAmarokPassword() {
        return mPrefs.getString(AMAROK_PASSWORD, null);
    }

    public static void setAmarokPassword(@Nullable String password) {
        mPrefs.edit().putString(AMAROK_PASSWORD, password).apply();
    }

    @Nullable
    public static String getAmarokPatternHash() {
        return mPrefs.getString(AMAROK_PATTERN_HASH, null);
    }

    public static void setAmarokPatternHash(@Nullable String patternHash) {
        mPrefs.edit().putString(AMAROK_PATTERN_HASH, patternHash).apply();
    }

    public static boolean hasAnyVaultLockConfigured() {
        return getAmarokPassword() != null
                || getAmarokPatternHash() != null
                || getDecoyPasscode() != null;
    }

    public static boolean getEnableAmarokBiometricAuth() {
        return mPrefs.getBoolean(ENABLE_AMAROK_BIOMETRIC_AUTH, false);
    }

    public static void setEnableAmarokBiometricAuth(boolean enableAmarokBiometricAuth) {
        mPrefs.edit().putBoolean(ENABLE_AMAROK_BIOMETRIC_AUTH, enableAmarokBiometricAuth).apply();
    }

    public static boolean getEnableDynamicColor() {
        return mPrefs.getBoolean(ENABLE_DYNAMIC_COLOR, Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU);
    }

    public static void setEnableDynamicColor(boolean enableDynamicColor) {
        mPrefs.edit().putBoolean(ENABLE_DYNAMIC_COLOR, enableDynamicColor).apply();
    }

    public static boolean getEnableDisguise() {
        return mPrefs.getBoolean(ENABLE_DISGUISE, false);
    }

    public static void setEnableDisguise(boolean enableDisguise) {
        mPrefs.edit().putBoolean(ENABLE_DISGUISE, enableDisguise).apply();
    }

    public static boolean getDoShowQuitDisguiseInstuct() {
        return mPrefs.getBoolean(DO_SHOW_QUIT_DISGUISE_INSTRUCT, true);
    }

    public static void setDoShowQuitDisguiseInstuct(boolean doShowQuitDisguiseInstuct) {
        mPrefs.edit().putBoolean(DO_SHOW_QUIT_DISGUISE_INSTRUCT, doShowQuitDisguiseInstuct).apply();
    }

    public static boolean getShowWelcome() {
        return mPrefs.getBoolean(SHOW_WELCOME, true);
    }

    public static void setShowWelcome(boolean showWelcome) {
        mPrefs.edit().putBoolean(SHOW_WELCOME, showWelcome).apply();
    }

    public static boolean getEnableAutoHide() {
        return mPrefs.getBoolean(ENABLE_AUTO_HIDE, false);
    }

    public static void setEnableAutoHide(boolean enableAutoHide) {
        mPrefs.edit().putBoolean(ENABLE_AUTO_HIDE, enableAutoHide).apply();
    }

    public static int getAutoHideDelay() {
        return mPrefs.getInt(AUTO_HIDE_DELAY, 0);
    }

    public static void setAutoHideDelay(int autoHideDelay) {
        mPrefs.edit().putInt(AUTO_HIDE_DELAY, autoHideDelay).apply();
    }

    public static int getAutoRelockTimeout() {
        return mPrefs.getInt(AUTO_RELOCK_TIMEOUT, RELOCK_TIMEOUT_IMMEDIATELY);
    }

    public static void setAutoRelockTimeout(int seconds) {
        mPrefs.edit().putInt(AUTO_RELOCK_TIMEOUT, seconds).apply();
    }

    public static String getAutoRelockTimeoutLabel(int seconds) {
        if (seconds == RELOCK_TIMEOUT_IMMEDIATELY) return "Immediately";
        if (seconds == RELOCK_TIMEOUT_30_SECONDS) return "30 seconds";
        if (seconds == RELOCK_TIMEOUT_2_MINUTES) return "2 minutes";
        if (seconds == RELOCK_TIMEOUT_5_MINUTES) return "5 minutes";
        if (seconds < 60) return seconds + " seconds";
        return (seconds / 60) + " min" + (seconds % 60 > 0 ? (" " + (seconds % 60) + "s") : "");
    }

    public static boolean getBlockScreenshots() {
        return mPrefs.getBoolean(BLOCK_SCREENSHOTS, false);
    }

    public static void setBlockScreenshots(boolean blockScreenshots) {
        mPrefs.edit().putBoolean(BLOCK_SCREENSHOTS, blockScreenshots).apply();
    }

    public static boolean isXHideEnabled() {
        return mPrefs.getBoolean(ENABLE_X_HIDE, false);
    }

    public static void setXHideEnabled(boolean enableXHide) {
        mPrefs.edit().putBoolean(ENABLE_X_HIDE, enableXHide).apply();
    }

    public static boolean getDisableOnlyWithXHide() {
        return mPrefs.getBoolean(DISABLE_ONLY_WITH_XHIDE, false);
    }

    public static void setDisableOnlyWithXHide(boolean disableOnlyWithXHide) {
        mPrefs.edit().putBoolean(DISABLE_ONLY_WITH_XHIDE, disableOnlyWithXHide).apply();
    }

    public static boolean getDisableToasts() {
        return mPrefs.getBoolean(DISABLE_TOASTS, false);
    }

    public static void setDisableToasts(boolean disableToasts) {
        mPrefs.edit().putBoolean(DISABLE_TOASTS, disableToasts).apply();
    }

    public static boolean getInvertTileColor() {
        return mPrefs.getBoolean(INVERT_TILE_COLOR, false);
    }

    public static void setInvertTileColor(boolean invertTileColor) {
        mPrefs.edit().putBoolean(INVERT_TILE_COLOR, invertTileColor).apply();
    }

    public static boolean getDisableSecurityWhenUnhidden() {
        return mPrefs.getBoolean(DISABLE_SECURITY_WHEN_UNHIDDEN, false);
    }

    public static void setDisableSecurityWhenUnhidden(boolean disableSecurityWhenUnhidden) {
        mPrefs.edit().putBoolean(DISABLE_SECURITY_WHEN_UNHIDDEN, disableSecurityWhenUnhidden).apply();
    }

    public static boolean getHideFromRecents() {
        return mPrefs.getBoolean(HIDE_FROM_RECENTS, false);
    }

    public static void setHideFromRecents(boolean hideFromRecents) {
        mPrefs.edit().putBoolean(HIDE_FROM_RECENTS, hideFromRecents).apply();
    }

    public static UpdateUtil.UpdateChannel getUpdateChannel() {
        String value = mPrefs.getString(UPDATE_CHANNEL, UpdateUtil.UpdateChannel.RELEASE.name());
        return UpdateUtil.UpdateChannel.fromString(value);
    }

    public static void setUpdateChannel(UpdateUtil.UpdateChannel channel) {
        mPrefs.edit().putString(UPDATE_CHANNEL, channel.name()).apply();
    }

    public static int getPanicButtonColor() {
        return mPrefs.getInt(PANIC_BUTTON_COLOR, 0xFFD1D1D1);
    }

    public static void setPanicButtonColor(int color) {
        mPrefs.edit().putInt(PANIC_BUTTON_COLOR, color).apply();
    }

    public static int getPanicButtonY() {
        return mPrefs.getInt(PANIC_BUTTON_Y, 300);
    }

    public static void setPanicButtonY(int y) {
        mPrefs.edit().putInt(PANIC_BUTTON_Y, y).apply();
    }

    public static boolean isPanicButtonLeftEdge() {
        return mPrefs.getBoolean(PANIC_BUTTON_LEFT_EDGE, false);
    }

    public static void setPanicButtonLeftEdge(boolean isLeftEdge) {
        mPrefs.edit().putBoolean(PANIC_BUTTON_LEFT_EDGE, isLeftEdge).apply();
    }

    public static void resetPanicButtonPosition() {
        mPrefs.edit().remove(PANIC_BUTTON_Y).remove(PANIC_BUTTON_LEFT_EDGE).apply();
    }

    public static int getDarkTheme() {
        return mPrefs.getInt(DARK_THEME, -1);
    }

    public static void setDarkTheme(int mode) {
        mPrefs.edit().putInt(DARK_THEME, mode).apply();
    }

    public static boolean getEnableInvisPattern() {
        return mPrefs.getBoolean("enable_invis_pattern", false);
    }

    public static void setEnableInvisPattern(boolean enable) {
        mPrefs.edit().putBoolean("enable_invis_pattern", enable).apply();
    }

    @Nullable
    public static String getDuressPasscode() {
        return mPrefs.getString("duress_passcode", null);
    }

    public static void setDuressPasscode(@Nullable String code) {
        mPrefs.edit().putString("duress_passcode", code).apply();
    }

    @Nullable
    public static String getDecoyPasscode() {
        return mPrefs.getString("decoy_passcode", null);
    }

    public static void setDecoyPasscode(@Nullable String code) {
        mPrefs.edit().putString("decoy_passcode", code).apply();
    }

    @NonNull
    public static String getCalendarEventsJson() {
        return mPrefs.getString(CALENDAR_EVENTS_JSON, "[]");
    }

    public static void setCalendarEventsJson(@NonNull String json) {
        mPrefs.edit().putString(CALENDAR_EVENTS_JSON, json).apply();
    }

    public static void executeWipe(Context context) {
        Context appCtx = context != null ? context.getApplicationContext() : null;
        Set<String> files = getHideFilePath();
        for (String path : files) {
            try {
                File file = new File(path);
                if (file.exists()) {
                    if (file.isDirectory()) {
                        deleteDirRecursively(file);
                    } else {
                        // noinspection ResultOfMethodCallIgnored
                        file.delete();
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Wipe failed for path: " + path, e);
            }
        }
        setHideFilePath(new HashSet<>());
        setCurrentlyHiddenPaths(new HashSet<>());
        setHideApps(new HashSet<>());
        setLockedApps(new HashSet<>());
        setAppLockEnabled(false);
        setAmarokPassword(null);
        setAmarokPatternHash(null);
        setDecoyPasscode(null);
        setDuressPasscode(null);
        setEnableDisguise(false);
        setEnableQuickHideService(false);
        setEnablePanicButton(false);
        setIsHidden(false);
        setCalendarEventsJson("[]");
        setStealthRules(new ArrayList<>());
        deltazero.amarok.applock.AppLockManager.clearAllUnlocks();
        if (appCtx != null) {
            try {
                deltazero.amarok.utils.ProtectedMediaManager.restoreAll(appCtx, true);
            } catch (Exception e) {
                Log.w(TAG, "Failed restoring protected media during wipe", e);
            }
            try {
                deleteDirRecursively(new File(appCtx.getCacheDir(), "mpv_tmp"));
                deleteDirRecursively(new File(appCtx.getCacheDir(), "zip_preview"));
            } catch (Exception e) {
                Log.w(TAG, "Failed deleting temp caches during wipe", e);
            }
            try {
                deltazero.amarok.mpvex.LocalStreamProxy.getInstance().clearRoutes();
                deltazero.amarok.mpvex.MpvConfigStore.clearAllUserData(appCtx);
            } catch (Exception e) {
                Log.w(TAG, "Failed clearing media data during wipe", e);
            }
            try {
                deltazero.amarok.utils.LauncherIconController.setIconState(
                        appCtx, deltazero.amarok.utils.LauncherIconController.IconState.VISIBLE);
            } catch (Exception e) {
                Log.w(TAG, "Failed resetting launcher icon during wipe", e);
            }
            try {
                appCtx.stopService(new android.content.Intent(appCtx, QuickHideService.class));
            } catch (Exception ignored) {}
            try {
                StealthScheduler.updateAlarms(appCtx);
            } catch (Exception ignored) {}
            try {
                deltazero.amarok.applock.AppLockManager.syncMonitorService(appCtx);
            } catch (Exception ignored) {}
        }
        mPrefs.edit().remove(APPLOCK_PER_APP_RULES).commit();
        SecurityUtil.lock();
    }

    private static void deleteDirRecursively(File fileOrDirectory) {
        if (fileOrDirectory.isDirectory()) {
            File[] children = fileOrDirectory.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteDirRecursively(child);
                }
            }
        }
        // noinspection ResultOfMethodCallIgnored
        fileOrDirectory.delete();
    }
}
