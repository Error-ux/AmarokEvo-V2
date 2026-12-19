package deltazero.amarok;

import android.app.Application;
import android.content.ComponentCallbacks2;
import android.content.Intent;
import android.content.IntentFilter;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;

import com.google.android.material.color.DynamicColors;

import deltazero.amarok.apphider.DhizukuAppHider;
import deltazero.amarok.applock.AppLockManager;
import deltazero.amarok.receivers.ScreenStatusReceiver;
import deltazero.amarok.utils.ProtectedMediaManager;
import deltazero.amarok.utils.SessionManager;
import deltazero.amarok.utils.ThumbnailLoader;
import deltazero.amarok.utils.XHidePrefBridge;
import deltazero.amarok.widget.ToggleWidget;
import jonathanfinerty.once.Once;

public class AmarokApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();

        // WARNING: Preserve initialization order.
        XHidePrefBridge.migratePrefsIfNeeded(this);
        PrefMgr.init(this);
        Hider.init();
        QSTileService.init(getApplicationContext());
        ToggleWidget.init(getApplicationContext());

        // Apply dark theme & dynamic color
        AppCompatDelegate.setDefaultNightMode(PrefMgr.getDarkTheme());
        if (PrefMgr.getEnableDynamicColor()) {
            DynamicColors.applyToActivitiesIfAvailable(this);
        }

        // Register ScreenStatusReceiver with explicit Android 14+ export flag
        IntentFilter screenStatusIntentFilter = new IntentFilter();
        screenStatusIntentFilter.addAction(Intent.ACTION_SCREEN_ON);
        screenStatusIntentFilter.addAction(Intent.ACTION_SCREEN_OFF);
        ContextCompat.registerReceiver(
                this,
                new ScreenStatusReceiver(),
                screenStatusIntentFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED
        );

        XHidePrefBridge.init(this);
        QuickHideService.startService(this);
        DhizukuAppHider.initIfInstalled(this);
        Once.initialise(this);

        // Initialize SessionManager, AppLock monitor, and async watchdog restore
        SessionManager.init(this);
        AppLockManager.syncMonitorService(this);
        ProtectedMediaManager.executeSerialized(() -> {
            ProtectedMediaManager.restoreAll(this, true);
            deltazero.amarok.utils.FileTreeHelper.notifyTreeChanged();
        });
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            ThumbnailLoader.clearCache();
        }
    }
}
