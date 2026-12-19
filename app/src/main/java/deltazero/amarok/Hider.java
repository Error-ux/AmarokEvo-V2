package deltazero.amarok;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;
import androidx.lifecycle.MutableLiveData;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import deltazero.amarok.ui.settings.SwitchAppHiderActivity;
import deltazero.amarok.utils.SecurityUtil;

public class Hider {
    private static final String TAG = "Hider";
    public static boolean initialized = false;

    public enum State {
        HIDDEN,
        VISIBLE,
        PROCESSING
    }

    private static HandlerThread hiderThread;
    private static Handler threadHandler;
    private static final AtomicBoolean isProcessing = new AtomicBoolean(false);
    private static final AtomicBoolean channelCreated = new AtomicBoolean(false);
    public static MutableLiveData<State> state = new MutableLiveData<>();

    private static boolean canPostNotifications(Context context) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            return androidx.core.content.ContextCompat.checkSelfPermission(
                    context, android.Manifest.permission.POST_NOTIFICATIONS)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private static void postProcessNotification(Context appCtx, NotificationManager nm, String text) {
        if (nm == null || !canPostNotifications(appCtx)) return;
        if (channelCreated.compareAndSet(false, true)) {
            NotificationChannel channel = new NotificationChannel(NOTIFICATION_CHANNEL_ID,
                    "Hider Process", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(channel);
        }
        Notification n = new NotificationCompat.Builder(appCtx, NOTIFICATION_CHANNEL_ID)
                .setContentTitle("Amarok")
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_paw)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
        nm.notify(NOTIFICATION_ID, n);
    }

    public static void init() {
        if (!PrefMgr.initialized) {
            throw new IllegalStateException("PrefMgr must be initialized before Hider.init()");
        }
        if (initialized) return;

        hiderThread = new HandlerThread("hider_thread");
        hiderThread.start();
        threadHandler = new Handler(hiderThread.getLooper());

        state.setValue(PrefMgr.getIsHidden() ? State.HIDDEN : State.VISIBLE);
        state.observeForever(s -> {
            if (s == State.HIDDEN || s == State.VISIBLE) {
                PrefMgr.setIsHidden(s == State.HIDDEN);
            }
        });

        initialized = true;
    }

    public static State getState() {
        return isProcessing.get() ? State.PROCESSING : state.getValue();
    }

    public static void hide(Context context) {
        hide(context, true, true);
    }

    public static void hide(Context context, boolean includeApps, boolean includeFiles) {
        if (isProcessing.get()) {
            Log.w(TAG, "Hider is already processing; ignoring duplicate hide request.");
            return;
        }
        if (!includeApps && !includeFiles) return;

        if (includeApps) {
            PrefMgr.getAppHider(context).tryToActivate((appHiderClass, succeed, msg) -> {
                if (succeed) {
                    processHide(context, true, includeFiles);
                    return;
                }
                if (includeFiles) {
                    // Still secure files if only app hider failed and caller requested files too
                    processHide(context, false, true);
                } else if (context instanceof Activity) {
                    showNoHiderDialog(context, msg);
                } else {
                    showNoHiderToast(context, msg);
                }
            });
        } else {
            processHide(context, false, true);
        }
    }

    private static final String NOTIFICATION_CHANNEL_ID = "AMAROK_HIDER_PROCESS";
    private static final int NOTIFICATION_ID = 999;

    private static final java.util.concurrent.atomic.AtomicLong taskGeneration = new java.util.concurrent.atomic.AtomicLong(0);

    public static Set<String> intersectWithConfiguredPaths(Set<String> hiddenPaths, Set<String> configuredPaths) {
        Set<String> result = new java.util.HashSet<>(hiddenPaths);
        result.retainAll(configuredPaths);
        return result;
    }

    public static boolean shouldMarkGlobalHidden(boolean includeApps, boolean includeFiles,
                                                 int configuredAppCount, int configuredFileCount,
                                                 Set<String> currentlyHiddenFiles) {
        if (includeApps && includeFiles) return true;
        if (includeFiles && configuredAppCount == 0) return true;
        if (includeApps && configuredFileCount == 0) return true;
        if (includeApps && !includeFiles) {
            return configuredFileCount == 0 || intersectWithConfiguredPaths(currentlyHiddenFiles, PrefMgr.getHideFilePath()).size() == configuredFileCount;
        }
        return false;
    }

    private static void processHide(Context context, boolean includeApps, boolean includeFiles) {
        if (!isProcessing.compareAndSet(false, true)) return;
        final long gen = taskGeneration.incrementAndGet();
        final Context appCtx = context.getApplicationContext();

        threadHandler.post(() -> {
            Thread.interrupted();
            if (gen != taskGeneration.get()) {
                return;
            }
            Log.i(TAG, "Process 'hide' start. apps=" + includeApps + ", files=" + includeFiles);
            state.postValue(State.PROCESSING);

            PowerManager powerManager = (PowerManager) appCtx.getSystemService(Context.POWER_SERVICE);
            PowerManager.WakeLock wakeLock = null;
            if (powerManager != null) {
                wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Amarok:HideWakeLock");
                wakeLock.acquire(15 * 60 * 1000L);
            }

            NotificationManager nm = appCtx.getSystemService(NotificationManager.class);
            postProcessNotification(appCtx, nm, "Securing your files and apps...");

            try {
                if (includeApps) {
                    boolean disableOnly = PrefMgr.isXHideEnabled() && PrefMgr.getDisableOnlyWithXHide();
                    PrefMgr.getAppHider(appCtx).hide(PrefMgr.getHideApps(), disableOnly);
                }
                Set<String> updatedHidden = new java.util.HashSet<>(PrefMgr.getCurrentlyHiddenPaths());
                Set<String> configuredFiles = PrefMgr.getHideFilePath();
                if (includeFiles) {
                    Set<String> existingTargets = new java.util.HashSet<>();
                    for (String p : configuredFiles) {
                        if (new java.io.File(p).exists()) {
                            existingTargets.add(p);
                        }
                    }
                    PrefMgr.getFileHider(appCtx).hide(existingTargets);
                    updatedHidden.addAll(existingTargets);
                    updatedHidden.retainAll(configuredFiles);
                    PrefMgr.setCurrentlyHiddenPaths(updatedHidden);
                }

                if (gen == taskGeneration.get()) {
                    Log.i(TAG, "Process 'hide' finish.");
                    boolean markHidden = shouldMarkGlobalHidden(
                            includeApps, includeFiles,
                            PrefMgr.getHideApps().size(), configuredFiles.size(), updatedHidden);
                    if (markHidden) {
                        PrefMgr.setIsHidden(true);
                        state.postValue(State.HIDDEN);
                    } else {
                        state.postValue(PrefMgr.getIsHidden() ? State.HIDDEN : State.VISIBLE);
                    }

                    if (!PrefMgr.getDisableToasts()) {
                        new Handler(Looper.getMainLooper()).post(() ->
                                Toast.makeText(appCtx, R.string.hidden_toast, Toast.LENGTH_SHORT).show());
                    }

                    if (markHidden) {
                        new Handler(Looper.getMainLooper()).post(() -> QuickHideService.stopService(appCtx));
                    }
                }
            } catch (InterruptedException e) {
                Log.w(TAG, "Process 'hide' interrupted.");
                if (gen == taskGeneration.get()) {
                    state.postValue(PrefMgr.getIsHidden() ? State.HIDDEN : State.VISIBLE);
                }
            } catch (Exception e) {
                Log.e(TAG, "Process 'hide' error", e);
                if (gen == taskGeneration.get()) {
                    state.postValue(PrefMgr.getIsHidden() ? State.HIDDEN : State.VISIBLE);
                }
            } finally {
                if (gen == taskGeneration.get()) {
                    isProcessing.set(false);
                    if (nm != null) {
                        nm.cancel(NOTIFICATION_ID);
                    }
                }
                if (wakeLock != null && wakeLock.isHeld()) {
                    wakeLock.release();
                }
            }
        });
    }

    public static void unhide(Context context) {
        unhide(context, true, true);
    }

    public static void unhide(Context context, boolean includeApps, boolean includeFiles) {
        if (isProcessing.get()) {
            Log.w(TAG, "Hider is already processing; ignoring duplicate unhide request.");
            return;
        }
        if (!includeApps && !includeFiles) return;

        if (includeApps) {
            PrefMgr.getAppHider(context).tryToActivate((appHiderClass, succeed, msg) -> {
                if (succeed) {
                    processUnhide(context, true, includeFiles);
                    return;
                }
                if (includeFiles) {
                    processUnhide(context, false, true);
                } else if (context instanceof Activity) {
                    showNoHiderDialog(context, msg);
                } else {
                    showNoHiderToast(context, msg);
                }
            });
        } else {
            processUnhide(context, false, true);
        }
    }

    private static void processUnhide(Context context, boolean includeApps, boolean includeFiles) {
        if (!isProcessing.compareAndSet(false, true)) return;
        final long gen = taskGeneration.incrementAndGet();
        final Context appCtx = context.getApplicationContext();

        threadHandler.post(() -> {
            Thread.interrupted();
            if (gen != taskGeneration.get()) {
                return;
            }
            Log.i(TAG, "Process 'unhide' start. apps=" + includeApps + ", files=" + includeFiles);
            state.postValue(State.PROCESSING);

            PowerManager powerManager = (PowerManager) appCtx.getSystemService(Context.POWER_SERVICE);
            PowerManager.WakeLock wakeLock = null;
            if (powerManager != null) {
                wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Amarok:UnhideWakeLock");
                wakeLock.acquire(15 * 60 * 1000L);
            }

            NotificationManager nm = appCtx.getSystemService(NotificationManager.class);
            postProcessNotification(appCtx, nm, "Unhiding files and apps...");

            try {
                if (includeApps) {
                    PrefMgr.getAppHider(appCtx).unhide(PrefMgr.getHideApps());
                }
                Set<String> configuredFiles = PrefMgr.getHideFilePath();
                Set<String> updatedHidden = new java.util.HashSet<>(PrefMgr.getCurrentlyHiddenPaths());
                if (includeFiles) {
                    Set<String> existingTargets = new java.util.HashSet<>();
                    for (String p : configuredFiles) {
                        if (new java.io.File(p).exists()) {
                            existingTargets.add(p);
                        }
                    }
                    PrefMgr.getFileHider(appCtx).unhide(existingTargets);
                    updatedHidden.removeAll(existingTargets);
                    updatedHidden.retainAll(configuredFiles);
                    PrefMgr.setCurrentlyHiddenPaths(updatedHidden);
                }

                if (gen == taskGeneration.get()) {
                    Log.i(TAG, "Process 'unhide' finish.");
                    boolean allFilesRevealed = updatedHidden.isEmpty();
                    boolean markVisible = (includeApps && includeFiles)
                            || (includeFiles && PrefMgr.getHideApps().isEmpty() && allFilesRevealed)
                            || (includeApps && configuredFiles.isEmpty())
                            || (includeApps && allFilesRevealed);
                    if (markVisible) {
                        PrefMgr.setIsHidden(false);
                        state.postValue(State.VISIBLE);
                        if (PrefMgr.getDisableSecurityWhenUnhidden()) {
                            SecurityUtil.unlock();
                            SecurityUtil.dismissDisguise();
                        }
                        new Handler(Looper.getMainLooper()).post(
                                () -> QuickHideService.startService(appCtx));
                    } else {
                        state.postValue(PrefMgr.getIsHidden() ? State.HIDDEN : State.VISIBLE);
                    }

                    if (!PrefMgr.getDisableToasts()) {
                        new Handler(Looper.getMainLooper()).post(() ->
                                Toast.makeText(appCtx, R.string.unhidden_toast, Toast.LENGTH_SHORT).show());
                    }
                }
            } catch (InterruptedException e) {
                Log.w(TAG, "Process 'unhide' interrupted.");
                if (gen == taskGeneration.get()) {
                    state.postValue(PrefMgr.getIsHidden() ? State.HIDDEN : State.VISIBLE);
                }
            } catch (Exception e) {
                Log.e(TAG, "Process 'unhide' error", e);
                if (gen == taskGeneration.get()) {
                    state.postValue(PrefMgr.getIsHidden() ? State.HIDDEN : State.VISIBLE);
                }
            } finally {
                if (gen == taskGeneration.get()) {
                    isProcessing.set(false);
                    if (nm != null) {
                        nm.cancel(NOTIFICATION_ID);
                    }
                }
                if (wakeLock != null && wakeLock.isHeld()) {
                    wakeLock.release();
                }
            }
        });
    }

    public static void forceUnhide(Context context) {
        final Context appCtx = context.getApplicationContext();
        if (hiderThread != null && threadHandler != null) {
            // Bump generation and interrupt any running task; enqueue handoff after it exits on hiderThread
            taskGeneration.incrementAndGet();
            hiderThread.interrupt();
            threadHandler.post(() -> {
                isProcessing.set(false);
                PrefMgr.setIsHidden(true);
                new Handler(Looper.getMainLooper()).post(() -> unhide(appCtx));
            });
        } else {
            PrefMgr.setIsHidden(true);
            unhide(appCtx);
        }
    }

    public static void showNoHiderDialog(Context context, int message) {
        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.apphider_not_ava_title)
                .setMessage(message)
                .setPositiveButton(R.string.switch_app_hider, (dialog, which)
                        -> context.startActivity(new Intent(context, SwitchAppHiderActivity.class)))
                .setNegativeButton(context.getString(R.string.ok), null)
                .show();
    }

    private static void showNoHiderToast(Context context, int message) {
        new Handler(Looper.getMainLooper()).post(() ->
                Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_LONG).show());
    }
}
