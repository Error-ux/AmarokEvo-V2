package deltazero.amarok.applock;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import deltazero.amarok.PrefMgr;

/**
 * Coordinates Amarok's system-wide AppLock state, temporary unlock leases, relock policies
 * (both global and per-app), and power-aware monitoring lifecycle.
 */
public final class AppLockManager {
    private static final String TAG = "AppLockManager";

    private static final ConcurrentHashMap<String, Long> unlockedUntilMap = new ConcurrentHashMap<>();
    private static final AtomicBoolean screenInteractive = new AtomicBoolean(true);
    private static volatile String activeUnlockedForegroundPkg = null;
    private static volatile String pendingPromptPkg = null;

    private AppLockManager() {}

    public static boolean isScreenInteractive() {
        return screenInteractive.get();
    }

    public static boolean isMonitoringRequired() {
        return PrefMgr.initialized
                && PrefMgr.isAppLockEnabled()
                && !PrefMgr.getLockedApps().isEmpty();
    }

    public static boolean hasUsageStatsPermission(@NonNull Context context) {
        AppOpsManager appOps = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
        if (appOps == null) return false;
        int mode;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mode = appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.getPackageName());
        } else {
            // noinspection deprecation
            mode = appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.getPackageName());
        }
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    public static boolean hasOverlayPermission(@NonNull Context context) {
        return Settings.canDrawOverlays(context);
    }

    public static void syncMonitorService(@NonNull Context context) {
        Context appCtx = context.getApplicationContext();
        Intent serviceIntent = new Intent(appCtx, AppLockMonitorService.class);
        if (isMonitoringRequired() && hasUsageStatsPermission(appCtx)) {
            try {
                appCtx.startForegroundService(serviceIntent);
            } catch (Exception e) {
                Log.w(TAG, "Unable to start AppLockMonitorService", e);
            }
        } else {
            try {
                appCtx.stopService(serviceIntent);
            } catch (Exception ignored) {}
        }
    }

    public static void onScreenOff(@NonNull Context context) {
        screenInteractive.set(false);
        clearAllUnlocks();
    }

    public static void onScreenOn(@NonNull Context context) {
        screenInteractive.set(true);
        if (isMonitoringRequired()) {
            syncMonitorService(context);
        }
    }

    public static int resolveEffectiveRelockMode(@NonNull String packageName, int globalMode) {
        if (!PrefMgr.initialized) return globalMode;
        PerAppLockRule rule = PrefMgr.getPerAppLockRule(packageName);
        return (rule.relockMode != PerAppLockRule.RELOCK_GLOBAL) ? rule.relockMode : globalMode;
    }

    public static void markPackageUnlocked(@NonNull String packageName) {
        int effective = resolveEffectiveRelockMode(packageName, PrefMgr.getAppLockRelockMode());
        markPackageUnlocked(packageName, SystemClock.elapsedRealtime(), effective);
    }

    private static final Object STATE_LOCK = new Object();
    private static final Set<String> TRANSIENT_SYSTEM_PACKAGES = Set.of(
            "com.android.systemui",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.google.android.inputmethod.latin",
            "com.samsung.android.honeyboard",
            "com.android.inputmethod.latin"
    );

    public static boolean isTransientOverlayPackage(@Nullable String pkg) {
        if (pkg == null) return false;
        return TRANSIENT_SYSTEM_PACKAGES.contains(pkg)
                || pkg.contains(".inputmethod");
    }

    public static void markPackageUnlocked(@NonNull String packageName, long nowElapsedMs, int relockMode) {
        synchronized (STATE_LOCK) {
            pendingPromptPkg = null;
            activeUnlockedForegroundPkg = packageName;
            long expiry;
            if (relockMode == PrefMgr.APPLOCK_RELOCK_SCREEN_OFF) {
                expiry = Long.MAX_VALUE;
            } else if (relockMode == PrefMgr.APPLOCK_RELOCK_IMMEDIATE) {
                expiry = nowElapsedMs;
            } else {
                expiry = nowElapsedMs + (relockMode * 1000L);
            }
            unlockedUntilMap.put(packageName, expiry);
        }
    }

    public static void clearAllUnlocks() {
        synchronized (STATE_LOCK) {
            unlockedUntilMap.clear();
            activeUnlockedForegroundPkg = null;
            pendingPromptPkg = null;
        }
    }

    public static void clearPendingPrompt(@Nullable String packageName) {
        synchronized (STATE_LOCK) {
            if (packageName == null || packageName.equals(pendingPromptPkg)) {
                pendingPromptPkg = null;
            }
        }
    }

    public static void onPromptDismissedHome() {
        synchronized (STATE_LOCK) {
            pendingPromptPkg = null;
            activeUnlockedForegroundPkg = null;
        }
    }

    public static boolean evaluateForegroundPackage(
            @NonNull String selfPackage,
            @Nullable String foregroundPackage,
            @NonNull Set<String> lockedPackages,
            int relockMode,
            long nowElapsedMs
    ) {
        synchronized (STATE_LOCK) {
            if (foregroundPackage == null || foregroundPackage.isEmpty()) return false;
            if (foregroundPackage.equals(selfPackage)) return false;
            if (isTransientOverlayPackage(foregroundPackage)) return false;

            String prev = activeUnlockedForegroundPkg;
            if (prev != null && !prev.equals(foregroundPackage)) {
                int prevRelock = resolveEffectiveRelockMode(prev, relockMode);
                if (prevRelock == PrefMgr.APPLOCK_RELOCK_IMMEDIATE) {
                    unlockedUntilMap.remove(prev);
                }
                activeUnlockedForegroundPkg = null;
            }

            if (!lockedPackages.contains(foregroundPackage)) {
                pendingPromptPkg = null;
                return false;
            }

            if (foregroundPackage.equals(pendingPromptPkg)) {
                return false;
            }

            int effectiveRelock = resolveEffectiveRelockMode(foregroundPackage, relockMode);
            Long unlockedUntil = unlockedUntilMap.get(foregroundPackage);
            if (unlockedUntil != null) {
                if (effectiveRelock == PrefMgr.APPLOCK_RELOCK_IMMEDIATE) {
                    if (foregroundPackage.equals(activeUnlockedForegroundPkg)) {
                        return false;
                    }
                    unlockedUntilMap.remove(foregroundPackage);
                } else if (nowElapsedMs <= unlockedUntil) {
                    activeUnlockedForegroundPkg = foregroundPackage;
                    return false;
                } else {
                    unlockedUntilMap.remove(foregroundPackage);
                }
            }

            pendingPromptPkg = foregroundPackage;
            return true;
        }
    }

    public static void handleForegroundPackageDetected(@NonNull Context context, @Nullable String foregroundPkg) {
        if (!isMonitoringRequired() || !screenInteractive.get()) return;
        boolean shouldLock = evaluateForegroundPackage(
                context.getPackageName(),
                foregroundPkg,
                PrefMgr.getLockedApps(),
                PrefMgr.getAppLockRelockMode(),
                SystemClock.elapsedRealtime()
        );
        if (shouldLock && foregroundPkg != null) {
            launchLockPrompt(context, foregroundPkg);
        }
    }

    public static void launchLockPrompt(@NonNull Context context, @NonNull String targetPackage) {
        Intent intent = new Intent(context, AppLockPromptActivity.class);
        intent.putExtra(AppLockPromptActivity.EXTRA_TARGET_PACKAGE, targetPackage);
        intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION
        );
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            Log.w(TAG, "Failed launching AppLockPromptActivity for " + targetPackage, e);
            clearPendingPrompt(targetPackage);
        }
    }
}
