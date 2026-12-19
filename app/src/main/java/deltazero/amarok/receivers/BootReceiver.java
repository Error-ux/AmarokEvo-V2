package deltazero.amarok.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import deltazero.amarok.applock.AppLockManager;
import deltazero.amarok.utils.StealthScheduler;

public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "BootReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        Log.i(TAG, "Boot completed broadcast received! Action: " + action);

        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            Context appCtx = context.getApplicationContext();
            try {
                StealthScheduler.updateAlarms(appCtx);
            } catch (Exception e) {
                Log.w(TAG, "Failed to update stealth alarms on boot", e);
            }
            try {
                AppLockManager.syncMonitorService(appCtx);
            } catch (IllegalStateException | SecurityException e) {
                Log.w(TAG, "Cannot start AppLock monitor service from boot broadcast on this OS version", e);
            }
        }
    }
}
