package deltazero.amarok;

import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.os.Build;
import android.util.Log;
import android.view.Gravity;
import android.widget.ImageView;

import androidx.annotation.MainThread;
import androidx.core.app.NotificationCompat;
import androidx.lifecycle.LifecycleService;

import com.hjq.permissions.Permission;
import com.hjq.permissions.XXPermissions;
import com.hjq.window.EasyWindow;
import com.hjq.window.draggable.SpringBackDraggable;

import deltazero.amarok.receivers.ActionReceiver;

public class QuickHideService extends LifecycleService {
    private static final String TAG = "QuickHideService";
    private static final String CHANNEL_ID = "QUICK_HIDE_CHANNEL";
    private static final int NOTIFICATION_ID = 1;

    private EasyWindow<?> panicButton;
    private ImageView ivPanicButton;
    private PendingIntent activityPendingIntent;
    private boolean observerAttached = false;
    private int initialWindowX = 0;
    private int initialWindowY = 0;
    private boolean hasInitialCoords = false;

    private static volatile boolean isServiceRunning = false;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    getString(R.string.notification_channel_name), NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(channel);
        }

        Intent actionIntent = new Intent(this, ActionReceiver.class);
        actionIntent.setAction(ActionReceiver.ACTION_HIDE);
        activityPendingIntent = PendingIntent.getBroadcast(
                this, 1, actionIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        cancelPanicButton();
        panicButton = null;
        ivPanicButton = null;
        isServiceRunning = false;
        Log.i(TAG, "Service stopped.");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);

        Notification notification =
                new NotificationCompat.Builder(this, CHANNEL_ID)
                        .setContentTitle(getText(R.string.quick_hide_notification_title))
                        .setContentText(getText(R.string.quick_hide_notification_content))
                        .setSmallIcon(R.drawable.ic_paw)
                        .setContentIntent(activityPendingIntent)
                        .setOngoing(true)
                        .build();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        isServiceRunning = true;

        // Avoid leaking previous EasyWindow instances if onStartCommand is invoked again
        cancelPanicButton();
        panicButton = null;
        ivPanicButton = null;

        if (PrefMgr.getEnablePanicButton()
                && XXPermissions.isGranted(getApplication(), Permission.SYSTEM_ALERT_WINDOW)) {
            panicButton = new EasyWindow<>(getApplication())
                    .setContentView(R.layout.dialog_panic_button)
                    .setGravity(Gravity.TOP | Gravity.START)
                    .setDraggable(new SpringBackDraggable())
                    .setOnClickListener(R.id.dialog_iv_panic_button,
                            (EasyWindow.OnClickListener<ImageView>) (xToast, view) -> Hider.hide(this));

            ivPanicButton = panicButton.findViewById(R.id.dialog_iv_panic_button);
            if (ivPanicButton != null) {
                ivPanicButton.setColorFilter(PrefMgr.getPanicButtonColor(), PorterDuff.Mode.SRC_IN);
            }

            restorePanicButtonPosition();
        }

        if (!observerAttached && Hider.state != null) {
            Hider.state.observe(this, state -> updatePanicButton());
            observerAttached = true;
        }
        updatePanicButton();

        Log.i(TAG, "Service start.");
        return START_STICKY;
    }

    @MainThread
    public static void startService(Context context) {
        if (!PrefMgr.initialized) return;

        if (!PrefMgr.getEnableQuickHideService()) {
            Log.i(TAG, "QuickHideService is disabled. Skip starting service.");
            if (isServiceRunning) stopService(context);
            return;
        }
        if (Hider.getState() == Hider.State.HIDDEN) {
            Log.i(TAG, "Current state is hidden. Skip starting service.");
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && androidx.core.content.ContextCompat.checkSelfPermission(
                        context, android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Permission denied: POST_NOTIFICATIONS. Skip starting service without mutating saved preference.");
            return;
        }

        try {
            context.startForegroundService(new Intent(context, QuickHideService.class));
        } catch (Exception e) {
            Log.w(TAG, "Failed to start QuickHideService", e);
        }
    }

    public static void stopService(Context context) {
        context.stopService(new Intent(context, QuickHideService.class));
    }

    private void updatePanicButton() {
        if (panicButton == null || ivPanicButton == null) return;
        if (!PrefMgr.getEnablePanicButton()) {
            cancelPanicButton();
            return;
        }

        if (!XXPermissions.isGranted(getApplication(), Permission.SYSTEM_ALERT_WINDOW)) {
            Log.w(TAG, "Failed to show PanicButton: Permission denied: SYSTEM_ALERT_WINDOW");
            PrefMgr.setEnablePanicButton(false);
            cancelPanicButton();
            return;
        }

        if (Hider.getState() == Hider.State.PROCESSING) {
            ivPanicButton.setColorFilter(
                    getApplication().getColor(com.google.android.material.R.color.design_default_color_error),
                    PorterDuff.Mode.SRC_IN);
            ivPanicButton.setEnabled(false);
        } else {
            if (Hider.getState() == Hider.State.HIDDEN) {
                cancelPanicButton();
            } else {
                showPanicButton();
            }
            ivPanicButton.setColorFilter(PrefMgr.getPanicButtonColor(), PorterDuff.Mode.SRC_IN);
            ivPanicButton.setEnabled(true);
        }
    }

    private void showPanicButton() {
        if (panicButton != null && !panicButton.isShowing()) {
            panicButton.show();
        }
    }

    private void cancelPanicButton() {
        if (panicButton != null && panicButton.isShowing()) {
            savePanicButtonPosition();
            panicButton.cancel();
        }
    }

    private void savePanicButtonPosition() {
        if (hasInitialCoords && panicButton != null && panicButton.getWindowParams() != null) {
            var params = panicButton.getWindowParams();
            if (params.x == initialWindowX && params.y == initialWindowY) {
                return;
            }
            int screenWidth = getResources().getDisplayMetrics().widthPixels;
            PrefMgr.setPanicButtonY(params.y);
            PrefMgr.setPanicButtonLeftEdge(params.x < screenWidth / 2);
            initialWindowX = params.x;
            initialWindowY = params.y;
        }
    }

    private void restorePanicButtonPosition() {
        if (panicButton != null) {
            int screenWidth = getResources().getDisplayMetrics().widthPixels;
            initialWindowY = PrefMgr.getPanicButtonY();
            initialWindowX = PrefMgr.isPanicButtonLeftEdge() ? 0 : Math.max(0, screenWidth);
            hasInitialCoords = true;
            panicButton.setYOffset(initialWindowY);
            panicButton.setXOffset(initialWindowX);
        }
    }
}
