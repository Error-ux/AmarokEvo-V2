package deltazero.amarok.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.util.Calendar;

import deltazero.amarok.Hider;
import deltazero.amarok.PrefMgr;
import deltazero.amarok.StealthRule;
import deltazero.amarok.applock.AppLockManager;
import deltazero.amarok.utils.AutoHideUtil;
import deltazero.amarok.utils.SessionManager;

public class ScreenStatusReceiver extends BroadcastReceiver {
    private static final String TAG = "ScreenStatusReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        switch (intent.getAction()) {
            case Intent.ACTION_SCREEN_ON -> {
                Log.i(TAG, "Screen unlocked / turned on.");
                AutoHideUtil.cancelAutoHide(context);
                SessionManager sm = SessionManager.getInstance();
                if (sm != null) {
                    sm.onScreenOn(context);
                }
                AppLockManager.onScreenOn(context);
            }
            case Intent.ACTION_SCREEN_OFF -> {
                Log.i(TAG, "Screen locked / turned off.");
                SessionManager sm = SessionManager.getInstance();
                if (sm != null) {
                    sm.onScreenOff(context);
                }
                AppLockManager.onScreenOff(context);
                AutoHideUtil.setAutoHide(context);
                evaluateScreenOffRules(context);
            }
        }
    }

    private void evaluateScreenOffRules(Context context) {
        int todayIdx = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1; // 0 = Sun..6 = Sat
        Context appCtx = context.getApplicationContext();
        for (StealthRule rule : PrefMgr.getStealthRules()) {
            if (!rule.enabled || !rule.isScreenOffTrigger()) continue;
            if (rule.weekdays != null && rule.weekdays.length == 7) {
                boolean anyDay = false;
                for (boolean d : rule.weekdays) {
                    if (d) { anyDay = true; break; }
                }
                if (anyDay && !rule.weekdays[todayIdx]) continue;
            }
            if (rule.actionType == StealthRule.ACTION_UNHIDE) {
                Hider.unhide(appCtx, rule.includeApps, rule.includeFiles);
            } else {
                if (rule.screenOffDelaySec <= 0) {
                    Hider.hide(appCtx, rule.includeApps, rule.includeFiles);
                } else {
                    String workName = ruleWorkName(rule.id);
                    AutoHideUtil.scheduleDelayedHide(appCtx, workName,
                            rule.screenOffDelaySec, rule.includeApps, rule.includeFiles);
                }
            }
        }
    }

    public static String ruleWorkName(String ruleId) {
        return "deltazero.amarok.AUTO_HIDE_RULE_" + (ruleId != null ? ruleId : "default");
    }
}
