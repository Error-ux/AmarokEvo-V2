package deltazero.amarok.applock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Per-package customization rule for AppLock unlock engine, relock grace timing, and privacy flags.
 */
public class PerAppLockRule {

    public static final String METHOD_GLOBAL = "GLOBAL";
    public static final String METHOD_PATTERN = "PATTERN";
    public static final String METHOD_PIN = "PIN";
    public static final String METHOD_BIOMETRIC = "BIOMETRIC";

    public static final int RELOCK_GLOBAL = -99;
    public static final int RELOCK_IMMEDIATE = 0;
    public static final int RELOCK_30S = 30;
    public static final int RELOCK_SCREEN_OFF = -1;

    @NonNull
    public String packageName;
    @NonNull
    public String method = METHOD_GLOBAL;
    public int relockMode = RELOCK_GLOBAL;
    public boolean hideFromRecents = false;
    public boolean blurPreview = true;

    public PerAppLockRule(@NonNull String packageName) {
        this.packageName = packageName;
    }

    public boolean isCustomized() {
        return !METHOD_GLOBAL.equals(method)
                || relockMode != RELOCK_GLOBAL
                || hideFromRecents
                || !blurPreview;
    }

    @NonNull
    public String getMethodLabel() {
        return switch (method) {
            case METHOD_PATTERN -> "Hex Pattern";
            case METHOD_PIN -> "6-digit PIN";
            case METHOD_BIOMETRIC -> "Biometric";
            default -> "Default";
        };
    }

    @NonNull
    public String getRelockLabel(int globalRelockMode) {
        int effective = (relockMode == RELOCK_GLOBAL) ? globalRelockMode : relockMode;
        String suffix = switch (effective) {
            case 0 -> "Immediate";
            case 30 -> "30s delay";
            case 60 -> "1m delay";
            case 300 -> "5m delay";
            default -> "Screen off";
        };
        return relockMode == RELOCK_GLOBAL ? suffix : suffix;
    }

    @NonNull
    public String getSummaryLine(int globalRelockMode) {
        return getMethodLabel() + " · " + getRelockLabel(globalRelockMode);
    }

    @Nullable
    public JSONObject toJsonObject() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("packageName", packageName);
            obj.put("method", method);
            obj.put("relockMode", relockMode);
            obj.put("hideFromRecents", hideFromRecents);
            obj.put("blurPreview", blurPreview);
            return obj;
        } catch (JSONException e) {
            return null;
        }
    }

    @Nullable
    public static PerAppLockRule fromJsonObject(@Nullable JSONObject obj) {
        if (obj == null) return null;
        String pkg = obj.optString("packageName", "");
        if (pkg.isEmpty()) return null;
        PerAppLockRule rule = new PerAppLockRule(pkg);
        rule.method = obj.optString("method", METHOD_GLOBAL);
        rule.relockMode = obj.optInt("relockMode", RELOCK_GLOBAL);
        rule.hideFromRecents = obj.optBoolean("hideFromRecents", false);
        rule.blurPreview = obj.optBoolean("blurPreview", true);
        return rule;
    }
}
