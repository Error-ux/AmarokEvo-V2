package deltazero.amarok.utils;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.util.List;
import java.util.concurrent.TimeUnit;

import deltazero.amarok.Hider;
import deltazero.amarok.PrefMgr;

public class AutoHideUtil {
    private static final String AUTO_HIDE_WORK_NAME = "deltazero.amarok.AUTO_HIDE_WORK";
    private static final String KEY_INCLUDE_APPS = "includeApps";
    private static final String KEY_INCLUDE_FILES = "includeFiles";
    private static final String TAG = "AutoHideUtil";

    public static class AutoHideWorker extends Worker {
        public AutoHideWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
            super(context, workerParams);
        }

        @NonNull
        @Override
        public Result doWork() {
            boolean apps = getInputData().getBoolean(KEY_INCLUDE_APPS, true);
            boolean files = getInputData().getBoolean(KEY_INCLUDE_FILES, true);
            Log.i(TAG, "Auto hide triggered. Start hiding (apps=" + apps + ", files=" + files + ").");
            Hider.hide(getApplicationContext(), apps, files);
            return Result.success();
        }
    }

    public static void setAutoHide(Context context) {
        if (!PrefMgr.getEnableAutoHide() || Hider.getState() == Hider.State.HIDDEN) return;
        scheduleDelayedHide(context, PrefMgr.getAutoHideDelay(), true, true);
    }

    public static final String AUTO_HIDE_WORK_TAG = "deltazero.amarok.AUTO_HIDE_TAG";

    public static void scheduleDelayedHide(Context context, int delaySec, boolean includeApps, boolean includeFiles) {
        scheduleDelayedHide(context, AUTO_HIDE_WORK_NAME, delaySec, includeApps, includeFiles);
    }

    public static void scheduleDelayedHide(Context context, @NonNull String uniqueWorkName,
                                             int delaySec, boolean includeApps, boolean includeFiles) {
        Context appCtx = context.getApplicationContext();
        if (delaySec <= 0) {
            Log.i(TAG, "Immediate auto hide triggered on screen off.");
            Hider.hide(appCtx, includeApps, includeFiles);
            return;
        }

        Log.i(TAG, "Auto hide set (" + uniqueWorkName + "). Delay: " + delaySec + " seconds.");
        Data input = new Data.Builder()
                .putBoolean(KEY_INCLUDE_APPS, includeApps)
                .putBoolean(KEY_INCLUDE_FILES, includeFiles)
                .build();
        WorkManager.getInstance(appCtx).enqueueUniqueWork(
                uniqueWorkName,
                ExistingWorkPolicy.REPLACE,
                new OneTimeWorkRequest.Builder(AutoHideWorker.class)
                        .addTag(AUTO_HIDE_WORK_TAG)
                        .setInitialDelay(delaySec, TimeUnit.SECONDS)
                        .setInputData(input)
                        .build()
        );
    }

    /**
     * Cancels pending auto-hide work asynchronously without ever blocking the main thread.
     */
    public static void cancelAutoHide(Context context) {
        Context appCtx = context.getApplicationContext();
        AppExecutors.io().execute(() -> {
            try {
                WorkManager workManager = WorkManager.getInstance(appCtx);
                List<WorkInfo> globalInfos = workManager.getWorkInfosForUniqueWork(AUTO_HIDE_WORK_NAME).get();
                if (globalInfos != null) {
                    for (WorkInfo info : globalInfos) {
                        if (info.getState() != WorkInfo.State.RUNNING) {
                            workManager.cancelWorkById(info.getId());
                        }
                    }
                }
                List<WorkInfo> ruleInfos = workManager.getWorkInfosByTag(AUTO_HIDE_WORK_TAG).get();
                if (ruleInfos != null) {
                    for (WorkInfo info : ruleInfos) {
                        if (info.getState() != WorkInfo.State.RUNNING) {
                            workManager.cancelWorkById(info.getId());
                        }
                    }
                }
                Log.i(TAG, "Auto hide work cancelled.");
            } catch (Exception e) {
                Log.w(TAG, "Failed to inspect/cancel auto hide work", e);
            }
        });
    }
}
