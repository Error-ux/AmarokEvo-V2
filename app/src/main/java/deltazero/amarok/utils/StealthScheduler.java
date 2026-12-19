package deltazero.amarok.utils;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.annotation.NonNull;

import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.StealthRule;
import deltazero.amarok.receivers.StealthSchedulerReceiver;

public class StealthScheduler {
    private static final String TAG = "StealthScheduler";

    public static class NextTriggerInfo {
        public final int armedCount;
        public final int pausedCount;
        public final boolean hasTimeTrigger;
        public final boolean hasScreenOffTrigger;
        public final String headline;
        public final String subtitle;

        public NextTriggerInfo(int armedCount, int pausedCount, boolean hasTimeTrigger,
                               boolean hasScreenOffTrigger, String headline, String subtitle) {
            this.armedCount = armedCount;
            this.pausedCount = pausedCount;
            this.hasTimeTrigger = hasTimeTrigger;
            this.hasScreenOffTrigger = hasScreenOffTrigger;
            this.headline = headline;
            this.subtitle = subtitle;
        }
    }

    private static int stableHash31(String value) {
        if (value == null) return 0;
        int h = 0x811c9dc5;
        for (int i = 0; i < value.length(); i++) {
            h ^= value.charAt(i);
            h *= 0x01000193;
        }
        return h & 0x3FFFFFFF;
    }

    public static int startRequestCode(String ruleId) {
        return stableHash31(ruleId) * 2;
    }

    public static int endRequestCode(String ruleId) {
        return stableHash31(ruleId) * 2 + 1;
    }

    public static void updateAlarms(Context context) {
        Context appCtx = context.getApplicationContext();
        AlarmManager alarmManager = (AlarmManager) appCtx.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;

        List<StealthRule> rules = PrefMgr.getStealthRules();
        Set<String> previouslyScheduledIds = PrefMgr.getScheduledRuleIds();
        Set<String> currentIds = new HashSet<>();
        for (StealthRule r : rules) {
            if (r.id != null) currentIds.add(r.id);
        }

        // Cancel orphaned alarms from rules that were deleted
        for (String oldId : previouslyScheduledIds) {
            if (!currentIds.contains(oldId)) {
                cancelAlarmsForRuleId(appCtx, alarmManager, oldId);
                Log.i(TAG, "Cancelled orphaned alarms for deleted rule: " + oldId);
            }
        }

        Log.i(TAG, "Updating alarms. Total rules: " + rules.size());
        Set<String> activeScheduledIds = new HashSet<>();

        for (StealthRule rule : rules) {
            if (rule.id == null) continue;
            PendingIntent startPI = buildPendingIntent(appCtx, rule.id, StealthSchedulerReceiver.ACTION_TRIGGER_HIDE, startRequestCode(rule.id));
            PendingIntent endPI = buildPendingIntent(appCtx, rule.id, StealthSchedulerReceiver.ACTION_TRIGGER_UNHIDE, endRequestCode(rule.id));

            alarmManager.cancel(startPI);
            alarmManager.cancel(endPI);

            if (!rule.enabled) {
                Log.i(TAG, "Rule " + rule.name + " is disabled, alarms cancelled.");
                continue;
            }

            if (rule.isScreenOffTrigger()) {
                // Handled dynamically by ScreenStatusReceiver on ACTION_SCREEN_OFF
                activeScheduledIds.add(rule.id);
                Log.i(TAG, "Rule " + rule.name + " armed for Screen Off event.");
                continue;
            }

            if (rule.isSingleMode()) {
                String action = rule.actionType == StealthRule.ACTION_UNHIDE
                        ? StealthSchedulerReceiver.ACTION_TRIGGER_UNHIDE
                        : StealthSchedulerReceiver.ACTION_TRIGGER_HIDE;
                int reqCode = rule.actionType == StealthRule.ACTION_UNHIDE
                        ? endRequestCode(rule.id)
                        : startRequestCode(rule.id);
                PendingIntent pi = buildPendingIntent(appCtx, rule.id, action, reqCode);
                long nextTriggerMillis = getNextTriggerTimeMillis(rule.startHour, rule.startMinute, rule.weekdays);
                scheduleAlarm(alarmManager, nextTriggerMillis, pi);
                activeScheduledIds.add(rule.id);
                Log.i(TAG, "Scheduled SINGLE alarm (" + rule.getActionBadgeText() + ") for " + rule.name + " at " + formatMillis(nextTriggerMillis));
            } else {
                long nextStartMillis = getNextTriggerTimeMillis(rule.startHour, rule.startMinute, rule.weekdays);
                scheduleAlarm(alarmManager, nextStartMillis, startPI);

                boolean[] endWeekdays = getEffectiveEndWeekdays(
                        rule.startHour, rule.startMinute, rule.endHour, rule.endMinute, rule.weekdays);
                long nextEndMillis = getNextTriggerTimeMillis(rule.endHour, rule.endMinute, endWeekdays);
                scheduleAlarm(alarmManager, nextEndMillis, endPI);
                activeScheduledIds.add(rule.id);
                Log.i(TAG, "Scheduled RANGE alarms for " + rule.name);
            }
        }

        PrefMgr.setScheduledRuleIds(activeScheduledIds);
    }

    @NonNull
    public static NextTriggerInfo getNextTriggerInfo() {
        List<StealthRule> rules = PrefMgr.getStealthRules();
        int armed = 0;
        int paused = 0;
        long earliestMillis = Long.MAX_VALUE;
        String earliestAction = "auto-hide";
        String earliestTimeStr = "";
        boolean hasScreenOff = false;

        Calendar now = Calendar.getInstance();
        for (StealthRule r : rules) {
            if (!r.enabled) {
                paused++;
                continue;
            }
            armed++;
            if (r.isScreenOffTrigger()) {
                hasScreenOff = true;
                continue;
            }
            if (r.isSingleMode()) {
                long t = getNextTriggerTimeMillis(now, r.startHour, r.startMinute, r.weekdays);
                if (t < earliestMillis) {
                    earliestMillis = t;
                    earliestAction = r.actionType == StealthRule.ACTION_UNHIDE ? "auto-unhide" : "auto-hide";
                    earliestTimeStr = String.format(Locale.getDefault(), "%02d:%02d", r.startHour, r.startMinute);
                }
            } else {
                long tStart = getNextTriggerTimeMillis(now, r.startHour, r.startMinute, r.weekdays);
                if (tStart < earliestMillis) {
                    earliestMillis = tStart;
                    earliestAction = "auto-hide";
                    earliestTimeStr = String.format(Locale.getDefault(), "%02d:%02d", r.startHour, r.startMinute);
                }
                boolean[] endWeekdays = getEffectiveEndWeekdays(
                        r.startHour, r.startMinute, r.endHour, r.endMinute, r.weekdays);
                long tEnd = getNextTriggerTimeMillis(now, r.endHour, r.endMinute, endWeekdays);
                if (tEnd < earliestMillis) {
                    earliestMillis = tEnd;
                    earliestAction = "auto-unhide";
                    earliestTimeStr = String.format(Locale.getDefault(), "%02d:%02d", r.endHour, r.endMinute);
                }
            }
        }

        if (armed == 0) {
            return new NextTriggerInfo(0, paused, false, false,
                    "No active schedule",
                    paused > 0 ? paused + " paused rule" + (paused == 1 ? "" : "s") : "Tap Add rule to automate hiding");
        }

        String subtitle = armed + " active rule" + (armed == 1 ? "" : "s")
                + " · " + paused + " paused";
        if (earliestMillis < Long.MAX_VALUE) {
            return new NextTriggerInfo(armed, paused, true, hasScreenOff,
                    "Next " + earliestAction + " at " + earliestTimeStr, subtitle);
        } else {
            return new NextTriggerInfo(armed, paused, false, true,
                    "Armed for Screen Off", subtitle);
        }
    }

    private static void cancelAlarmsForRuleId(Context context, AlarmManager alarmManager, String ruleId) {
        PendingIntent startPI = buildPendingIntent(context, ruleId, StealthSchedulerReceiver.ACTION_TRIGGER_HIDE, startRequestCode(ruleId));
        PendingIntent endPI = buildPendingIntent(context, ruleId, StealthSchedulerReceiver.ACTION_TRIGGER_UNHIDE, endRequestCode(ruleId));
        alarmManager.cancel(startPI);
        alarmManager.cancel(endPI);
        startPI.cancel();
        endPI.cancel();
    }

    private static PendingIntent buildPendingIntent(Context context, String ruleId, String action, int requestCode) {
        Intent intent = new Intent(context, StealthSchedulerReceiver.class);
        intent.setAction(action);
        intent.putExtra(StealthSchedulerReceiver.EXTRA_RULE_ID, ruleId);
        return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static void scheduleAlarm(AlarmManager alarmManager, long triggerAtMillis, PendingIntent pendingIntent) {
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent);
        } catch (SecurityException e) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent);
        }
    }

    public static long getNextTriggerTimeMillis(int hour, int minute, boolean[] weekdays) {
        return getNextTriggerTimeMillis(Calendar.getInstance(), hour, minute, weekdays);
    }

    public static long getNextTriggerTimeMillis(Calendar now, int hour, int minute, boolean[] weekdays) {
        Calendar target = (Calendar) now.clone();
        target.set(Calendar.HOUR_OF_DAY, hour);
        target.set(Calendar.MINUTE, minute);
        target.set(Calendar.SECOND, 0);
        target.set(Calendar.MILLISECOND, 0);

        boolean hasActiveDay = false;
        if (weekdays != null && weekdays.length == 7) {
            for (boolean day : weekdays) {
                if (day) {
                    hasActiveDay = true;
                    break;
                }
            }
        }

        boolean[] activeWeekdays = hasActiveDay
                ? weekdays
                : new boolean[]{true, true, true, true, true, true, true};

        for (int i = 0; i < 8; i++) {
            int dayOfWeek = target.get(Calendar.DAY_OF_WEEK); // 1 = Sun .. 7 = Sat
            int arrayIndex = dayOfWeek - 1;
            if (activeWeekdays[arrayIndex] && target.after(now)) {
                return target.getTimeInMillis();
            }
            target.add(Calendar.DAY_OF_YEAR, 1);
        }

        return target.getTimeInMillis();
    }

    /**
     * For overnight range rules (e.g., 22:00–07:00 Mon–Fri), shift end-day mask forward by 1 day
     * so unhide fires Tue–Sat morning instead of Mon–Fri morning.
     */
    @NonNull
    public static boolean[] getEffectiveEndWeekdays(int startHour, int startMinute,
                                                    int endHour, int endMinute,
                                                    boolean[] weekdays) {
        if (weekdays == null || weekdays.length != 7) {
            return new boolean[]{true, true, true, true, true, true, true};
        }
        int startTotal = startHour * 60 + startMinute;
        int endTotal = endHour * 60 + endMinute;
        if (endTotal > startTotal) {
            return weekdays.clone();
        }
        boolean[] shifted = new boolean[7];
        for (int i = 0; i < 7; i++) {
            if (weekdays[i]) {
                shifted[(i + 1) % 7] = true;
            }
        }
        return shifted;
    }

    private static String formatMillis(long millis) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(millis);
        return String.format(Locale.US, "%04d-%02d-%02d %02d:%02d:%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
                cal.get(Calendar.HOUR_OF_DAY),
                cal.get(Calendar.MINUTE),
                cal.get(Calendar.SECOND)
        );
    }
}
