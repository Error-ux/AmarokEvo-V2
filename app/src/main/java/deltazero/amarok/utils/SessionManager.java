package deltazero.amarok.utils;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import deltazero.amarok.Hider;
import deltazero.amarok.PrefMgr;

/**
 * Manages the application-wide authentication session and background auto-relock timers.
 * Respects active mpvEx background/PiP media leases while guaranteeing secure async restore on relock.
 */
public class SessionManager implements Application.ActivityLifecycleCallbacks {
    private static final String TAG = "SessionManager";
    private static SessionManager instance;

    private int startedActivityCount = 0;
    private long lastBackgroundTimestamp = 0;
    private boolean isScreenOff = false;

    private SessionManager() {}

    public static synchronized void init(@NonNull Application application) {
        if (instance == null) {
            instance = new SessionManager();
            application.registerActivityLifecycleCallbacks(instance);
        }
    }

    public static synchronized SessionManager getInstance() {
        return instance;
    }

    public boolean isAppInForeground() {
        return startedActivityCount > 0 && !isScreenOff;
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
        startedActivityCount++;
        if (startedActivityCount == 1 && !isScreenOff) {
            onAppForegrounded(activity);
        }
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
        startedActivityCount = Math.max(0, startedActivityCount - 1);
        if (startedActivityCount == 0 && !activity.isChangingConfigurations()) {
            onAppBackgrounded(activity);
        }
    }

    private void onAppForegrounded(@NonNull Activity activity) {
        Log.d(TAG, "App entered foreground.");
        if (!PrefMgr.hasAnyVaultLockConfigured()) return;

        int timeoutSec = PrefMgr.getAutoRelockTimeout();
        if (lastBackgroundTimestamp > 0 && timeoutSec > 0) {
            long elapsedSec = (SystemClock.elapsedRealtime() - lastBackgroundTimestamp) / 1000L;
            if (elapsedSec >= timeoutSec) {
                Log.i(TAG, "Auto-relock timeout reached. Locking vault.");
                SecurityUtil.lock();
                ProtectedMediaManager.restoreAllAsync(activity, false);
                if (PrefMgr.getEnableAutoHide()) {
                    Hider.hide(activity);
                }
            }
        }
        lastBackgroundTimestamp = 0;
    }

    private void onAppBackgrounded(@NonNull Context context) {
        Log.d(TAG, "App entered background.");
        lastBackgroundTimestamp = SystemClock.elapsedRealtime();

        int timeoutSec = PrefMgr.getAutoRelockTimeout();
        if (timeoutSec == PrefMgr.RELOCK_TIMEOUT_IMMEDIATELY) {
            Log.i(TAG, "Immediate auto-relock triggered.");
            SecurityUtil.lock();
            // Only restore files without active PiP/background-audio lease
            ProtectedMediaManager.restoreAllAsync(context, false);
            if (PrefMgr.getEnableAutoHide() && !ProtectedMediaManager.hasActivePlaybackLease()) {
                Hider.hide(context);
            }
        }
    }

    public void onScreenOff(@NonNull Context context) {
        Log.i(TAG, "Screen off event received.");
        isScreenOff = true;
        lastBackgroundTimestamp = SystemClock.elapsedRealtime();

        int timeoutSec = PrefMgr.getAutoRelockTimeout();
        if (timeoutSec == PrefMgr.RELOCK_TIMEOUT_IMMEDIATELY) {
            if (ProtectedMediaManager.hasActivePlaybackLease()) {
                SecurityUtil.lock();
            } else {
                SecurityUtil.lockAndDisguise();
            }
            ProtectedMediaManager.restoreAllAsync(context, false);
        }
    }

    public void onScreenOn(@NonNull Context context) {
        Log.i(TAG, "Screen on event received.");
        isScreenOff = false;

        if (startedActivityCount > 0) {
            if (!PrefMgr.hasAnyVaultLockConfigured()) return;

            int timeoutSec = PrefMgr.getAutoRelockTimeout();
            if (lastBackgroundTimestamp > 0 && timeoutSec > 0) {
                long elapsedSec = (SystemClock.elapsedRealtime() - lastBackgroundTimestamp) / 1000L;
                if (elapsedSec >= timeoutSec) {
                    Log.i(TAG, "Screen-on timeout reached. Locking vault.");
                    SecurityUtil.lockAndDisguise();
                    ProtectedMediaManager.restoreAllAsync(context, false);
                }
            }
            lastBackgroundTimestamp = 0;
        }
    }

    public static void lockNow(@NonNull Context context) {
        SecurityUtil.lock();
        Context appCtx = context.getApplicationContext();
        ProtectedMediaManager.executeSerialized(() -> {
            ProtectedMediaManager.restoreAll(appCtx, true);
            AppExecutors.postToMain(() -> {
                if (PrefMgr.getEnableAutoHide()) {
                    Hider.hide(appCtx);
                }
            });
        });
    }

    @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {}
    @Override public void onActivityResumed(@NonNull Activity activity) {}
    @Override public void onActivityPaused(@NonNull Activity activity) {}
    @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {}
    @Override public void onActivityDestroyed(@NonNull Activity activity) {}
}
