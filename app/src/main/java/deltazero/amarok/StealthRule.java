package deltazero.amarok;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.Serializable;
import java.util.Locale;

public class StealthRule implements Serializable {
    public static final int TRIGGER_TIME = 0;
    public static final int TRIGGER_SCREEN_OFF = 1;

    public static final int ACTION_HIDE = 0;
    public static final int ACTION_UNHIDE = 1;

    public static final String MODE_SINGLE = "SINGLE";
    public static final String MODE_RANGE = "RANGE";

    public String id;
    public String name;
    public int startHour;
    public int startMinute;
    public int endHour;
    public int endMinute;
    public boolean[] weekdays; // Index 0 = Sunday, 1 = Monday, ..., 6 = Saturday
    public boolean enabled;

    // Extended Stitch M3 fields (backward compatible with legacy JSON rules)
    public String ruleMode;       // "SINGLE" (new default) or "RANGE" (legacy start/end pair)
    public int triggerType;       // TRIGGER_TIME or TRIGGER_SCREEN_OFF
    public int actionType;        // ACTION_HIDE or ACTION_UNHIDE
    public int screenOffDelaySec; // Used when triggerType == TRIGGER_SCREEN_OFF
    public boolean includeApps;
    public boolean includeFiles;

    public StealthRule() {
        this.id = String.valueOf(System.currentTimeMillis());
        this.name = "";
        this.startHour = 23;
        this.startMinute = 0;
        this.endHour = 7;
        this.endMinute = 0;
        this.weekdays = new boolean[]{true, true, true, true, true, true, true}; // Every day
        this.enabled = true;
        this.ruleMode = MODE_SINGLE;
        this.triggerType = TRIGGER_TIME;
        this.actionType = ACTION_HIDE;
        this.screenOffDelaySec = 0;
        this.includeApps = true;
        this.includeFiles = true;
    }

    public boolean isScreenOffTrigger() {
        return MODE_SINGLE.equals(ruleMode) && triggerType == TRIGGER_SCREEN_OFF;
    }

    public boolean isSingleMode() {
        return MODE_SINGLE.equals(ruleMode);
    }

    @NonNull
    public String getPrimaryTimeText() {
        if (isScreenOffTrigger()) {
            return screenOffDelaySec <= 0 ? "Screen Off" : ("Off +" + screenOffDelaySec + "s");
        }
        if (MODE_RANGE.equals(ruleMode)) {
            return String.format(Locale.getDefault(), "%02d:%02d – %02d:%02d",
                    startHour, startMinute, endHour, endMinute);
        }
        return String.format(Locale.getDefault(), "%02d:%02d", startHour, startMinute);
    }

    @NonNull
    public String getActionBadgeText() {
        if (MODE_RANGE.equals(ruleMode)) {
            return "Hide → Unhide";
        }
        return actionType == ACTION_UNHIDE ? "Auto-Unhide" : "Auto-Hide";
    }

    @NonNull
    public String getScopeText() {
        if (includeApps && includeFiles) return "Apps & Files";
        if (includeApps) return "Apps only";
        if (includeFiles) return "Files only";
        return "Apps & Files";
    }

    @NonNull
    public String formatWeekdays() {
        if (weekdays == null || weekdays.length != 7) return "Every day";
        int activeCount = 0;
        for (boolean day : weekdays) {
            if (day) activeCount++;
        }
        if (activeCount == 7) return "Every day";
        if (activeCount == 5 && !weekdays[0] && !weekdays[6]) return "Mon – Fri";
        if (activeCount == 2 && weekdays[0] && weekdays[6]) return "Weekends";
        if (activeCount == 0) return "Every day";

        StringBuilder sb = new StringBuilder();
        String[] dayNames = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};
        for (int i = 0; i < 7; i++) {
            if (weekdays[i]) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(dayNames[i]);
            }
        }
        return sb.toString();
    }

    public JSONObject toJsonObject() {
        try {
            JSONObject json = new JSONObject();
            json.put("id", id);
            json.put("name", name);
            json.put("startHour", startHour);
            json.put("startMinute", startMinute);
            json.put("endHour", endHour);
            json.put("endMinute", endMinute);
            json.put("enabled", enabled);
            json.put("ruleMode", ruleMode);
            json.put("triggerType", triggerType);
            json.put("actionType", actionType);
            json.put("screenOffDelaySec", screenOffDelaySec);
            json.put("includeApps", includeApps);
            json.put("includeFiles", includeFiles);

            JSONArray days = new JSONArray();
            if (weekdays != null) {
                for (boolean d : weekdays) {
                    days.put(d);
                }
            }
            json.put("weekdays", days);
            return json;
        } catch (JSONException e) {
            return null;
        }
    }

    public static StealthRule fromJsonObject(JSONObject json) {
        try {
            StealthRule rule = new StealthRule();
            rule.id = json.getString("id");
            rule.name = json.optString("name", "");
            rule.startHour = json.optInt("startHour", 23);
            rule.startMinute = json.optInt("startMinute", 0);
            rule.endHour = json.optInt("endHour", 7);
            rule.endMinute = json.optInt("endMinute", 0);
            rule.enabled = json.optBoolean("enabled", true);

            // Backward compatibility: if ruleMode was never stored, legacy rules were start-to-end RANGE
            rule.ruleMode = json.optString("ruleMode", MODE_RANGE);
            rule.triggerType = json.optInt("triggerType", TRIGGER_TIME);
            rule.actionType = json.optInt("actionType", ACTION_HIDE);
            rule.screenOffDelaySec = json.optInt("screenOffDelaySec", 0);
            rule.includeApps = json.optBoolean("includeApps", true);
            rule.includeFiles = json.optBoolean("includeFiles", true);

            JSONArray days = json.optJSONArray("weekdays");
            rule.weekdays = new boolean[7];
            if (days != null) {
                for (int i = 0; i < 7 && i < days.length(); i++) {
                    rule.weekdays[i] = days.getBoolean(i);
                }
            } else {
                rule.weekdays = new boolean[]{true, true, true, true, true, true, true};
            }
            return rule;
        } catch (JSONException e) {
            return null;
        }
    }
}
