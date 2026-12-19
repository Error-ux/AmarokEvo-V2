package deltazero.amarok.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import deltazero.amarok.Hider;
import deltazero.amarok.PrefMgr;
import deltazero.amarok.StealthRule;
import deltazero.amarok.utils.StealthScheduler;

public class StealthSchedulerReceiver extends BroadcastReceiver {
    private static final String TAG = "StealthSchedulerRcvr";

    public static final String ACTION_TRIGGER_HIDE = "deltazero.amarok.action.STEALTH_TRIGGER_HIDE";
    public static final String ACTION_TRIGGER_UNHIDE = "deltazero.amarok.action.STEALTH_TRIGGER_UNHIDE";
    public static final String EXTRA_RULE_ID = "extra_rule_id";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;

        Context appCtx = context.getApplicationContext();
        String action = intent.getAction();
        String ruleId = intent.getStringExtra(EXTRA_RULE_ID);
        Log.i(TAG, "Stealth schedule alarm triggered! Action: " + action + ", Rule ID: " + ruleId);

        StealthRule matched = null;
        if (ruleId != null) {
            for (StealthRule r : PrefMgr.getStealthRules()) {
                if (ruleId.equals(r.id)) {
                    matched = r;
                    break;
                }
            }
        }
        if (matched == null || !matched.enabled) {
            Log.i(TAG, "Skipping alarm for missing or disabled rule: " + ruleId);
            StealthScheduler.updateAlarms(appCtx);
            return;
        }
        boolean includeApps = matched.includeApps;
        boolean includeFiles = matched.includeFiles;

        if (ACTION_TRIGGER_HIDE.equals(action)) {
            Log.i(TAG, "Triggering automatic HIDE (apps=" + includeApps + ", files=" + includeFiles + ").");
            Hider.hide(appCtx, includeApps, includeFiles);
        } else if (ACTION_TRIGGER_UNHIDE.equals(action)) {
            Log.i(TAG, "Triggering automatic UNHIDE (apps=" + includeApps + ", files=" + includeFiles + ").");
            Hider.unhide(appCtx, includeApps, includeFiles);
        }

        // Reschedule alarms for the next day/cycle
        StealthScheduler.updateAlarms(appCtx);
    }
}
