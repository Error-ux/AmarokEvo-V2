package deltazero.amarok.applock;

import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.R;

/**
 * Battery-conscious foreground service that monitors foreground app transitions via
 * UsageStatsManager only while the screen is interactive and AppLock has locked apps.
 */
public class AppLockMonitorService extends Service {
    private static final String TAG = "AppLockMonitorService";
    private static final String CHANNEL_ID = "AMAROK_APPLOCK_CHANNEL";
    private static final int NOTIFICATION_ID = 2042;
    private static final long ACTIVE_POLL_INTERVAL_MS = 550L;
    private static final long IDLE_POLL_INTERVAL_MS = 3000L;

    private HandlerThread monitorThread;
    private Handler monitorHandler;
    private UsageStatsManager usageStatsManager;
    private volatile boolean running = false;
    private long lastQueryTimeMs = 0L;
    private String lastForegroundPkg = null;

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (!AppLockManager.isMonitoringRequired()) {
                stopSelf();
                return;
            }

            long nextDelay = IDLE_POLL_INTERVAL_MS;
            if (AppLockManager.isScreenInteractive() && usageStatsManager != null) {
                pollForegroundApp();
                nextDelay = ACTIVE_POLL_INTERVAL_MS;
            }

            if (running && monitorHandler != null) {
                monitorHandler.postDelayed(this, nextDelay);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        usageStatsManager = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        lastQueryTimeMs = System.currentTimeMillis() - 2000L;

        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "AppLock Guard",
                    NotificationManager.IMPORTANCE_MIN
            );
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }

        monitorThread = new HandlerThread("AmarokAppLockMonitor");
        monitorThread.start();
        monitorHandler = new Handler(monitorThread.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!AppLockManager.isMonitoringRequired() || !AppLockManager.hasUsageStatsPermission(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        Intent manageIntent = new Intent(this, AppLockConfigActivity.class);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this,
                2042,
                manageIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        int count = PrefMgr.getLockedApps().size();
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.lock_black_24dp)
                .setContentTitle("Amarok AppLock Active")
                .setContentText("Protecting " + count + (count == 1 ? " app" : " apps"))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }

        if (!running) {
            running = true;
            monitorHandler.removeCallbacks(pollRunnable);
            monitorHandler.post(pollRunnable);
        }
        return START_STICKY;
    }

    private void pollForegroundApp() {
        try {
            long now = System.currentTimeMillis();
            long begin = Math.max(lastQueryTimeMs - 100L, now - 5000L);
            UsageEvents events = usageStatsManager.queryEvents(begin, now);
            if (events == null) return;

            UsageEvents.Event event = new UsageEvents.Event();
            String latestPkg = null;
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                int type = event.getEventType();
                if (type == UsageEvents.Event.ACTIVITY_RESUMED
                        || type == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    latestPkg = event.getPackageName();
                }
            }
            lastQueryTimeMs = now;

            if (latestPkg != null) {
                if (latestPkg.equals(getPackageName()) || AppLockManager.isTransientOverlayPackage(latestPkg)) {
                    lastForegroundPkg = null;
                    return;
                }
                lastForegroundPkg = latestPkg;
                AppLockManager.handleForegroundPackageDetected(this, latestPkg);
            } else if (lastForegroundPkg != null && PrefMgr.getLockedApps().contains(lastForegroundPkg)) {
                // Re-check current locked package in case lease expired while open
                AppLockManager.handleForegroundPackageDetected(this, lastForegroundPkg);
            } else {
                lastForegroundPkg = null;
            }
        } catch (Exception e) {
            Log.w(TAG, "Error polling foreground app", e);
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        if (monitorHandler != null) {
            monitorHandler.removeCallbacksAndMessages(null);
        }
        if (monitorThread != null) {
            monitorThread.quitSafely();
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
