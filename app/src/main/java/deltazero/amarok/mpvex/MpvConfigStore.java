package deltazero.amarok.mpvex;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Persistent preferences, playback resume history, mpv.conf/shader settings, and saved
 * SMB/FTP/WebDAV server profiles for the embedded mpvEx media suite.
 */
public final class MpvConfigStore {
    private static final String TAG = "MpvConfigStore";
    private static final String PREF_NAME = "deltazero.amarok.mpvex_prefs";

    private static final String KEY_DECODER_MODE = "decoder_mode"; // HW, HW+, SW
    private static final String KEY_DOUBLE_TAP_SEEK = "double_tap_seek_sec";
    private static final String KEY_LONG_PRESS_SPEED = "long_press_speed";
    private static final String KEY_BACKGROUND_PLAY = "background_play";
    private static final String KEY_REMEMBER_POS = "remember_position";
    private static final String KEY_SUB_FONT_SIZE = "sub_font_size";
    private static final String KEY_SUB_FONT = "sub_font";
    private static final String KEY_CUSTOM_MPV_CONF = "custom_mpv_conf";
    private static final String KEY_DEBAND = "shader_deband";
    private static final String KEY_INTERPOLATION = "shader_interpolation";
    private static final String KEY_GESTURE_BRIGHTNESS = "gesture_brightness";
    private static final String KEY_GESTURE_VOLUME = "gesture_volume";
    private static final String KEY_GESTURE_SEEK = "gesture_seek";
    private static final String KEY_GESTURE_ZOOM = "gesture_zoom";
    private static final String KEY_AUDIO_PITCH_CORRECTION = "audio_pitch_correction";
    private static final String KEY_HISTORY_JSON = "playback_history";
    private static final String KEY_SERVERS_JSON = "network_servers";

    public static final String DECODER_HW = "HW";
    public static final String DECODER_HW_PLUS = "HW+";
    public static final String DECODER_SW = "SW";

    private static final int MAX_HISTORY_ITEMS = 60;

    private MpvConfigStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static String getDecoderMode(Context ctx) {
        return prefs(ctx).getString(KEY_DECODER_MODE, DECODER_HW);
    }

    public static void setDecoderMode(Context ctx, String mode) {
        prefs(ctx).edit().putString(KEY_DECODER_MODE, mode).apply();
    }

    public static int getDoubleTapSeekSeconds(Context ctx) {
        return prefs(ctx).getInt(KEY_DOUBLE_TAP_SEEK, 10);
    }

    public static void setDoubleTapSeekSeconds(Context ctx, int seconds) {
        prefs(ctx).edit().putInt(KEY_DOUBLE_TAP_SEEK, Math.max(3, Math.min(60, seconds))).apply();
    }

    public static float getLongPressSpeed(Context ctx) {
        return prefs(ctx).getFloat(KEY_LONG_PRESS_SPEED, 2.0f);
    }

    public static void setLongPressSpeed(Context ctx, float speed) {
        prefs(ctx).edit().putFloat(KEY_LONG_PRESS_SPEED, Math.max(1.25f, Math.min(4.0f, speed))).apply();
    }

    public static boolean isBackgroundPlayEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_BACKGROUND_PLAY, true);
    }

    public static void setBackgroundPlayEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_BACKGROUND_PLAY, enabled).apply();
    }

    public static boolean isRememberPositionEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_REMEMBER_POS, true);
    }

    public static void setRememberPositionEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_REMEMBER_POS, enabled).apply();
    }

    public static int getSubFontSize(Context ctx) {
        return prefs(ctx).getInt(KEY_SUB_FONT_SIZE, 48);
    }

    public static void setSubFontSize(Context ctx, int size) {
        prefs(ctx).edit().putInt(KEY_SUB_FONT_SIZE, Math.max(20, Math.min(96, size))).apply();
    }

    public static String getSubFont(Context ctx) {
        return prefs(ctx).getString(KEY_SUB_FONT, "Roboto");
    }

    public static void setSubFont(Context ctx, String font) {
        prefs(ctx).edit().putString(KEY_SUB_FONT, font).apply();
    }

    public static String getCustomMpvConf(Context ctx) {
        return prefs(ctx).getString(KEY_CUSTOM_MPV_CONF,
                "# Custom mpvEx options (key=value per line)\n# Example:\n# deband=yes\n# volume-max=200\n");
    }

    public static void setCustomMpvConf(Context ctx, String conf) {
        prefs(ctx).edit().putString(KEY_CUSTOM_MPV_CONF, conf == null ? "" : conf).apply();
    }

    public static boolean isDebandEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_DEBAND, false);
    }

    public static void setDebandEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_DEBAND, enabled).apply();
    }

    public static boolean isInterpolationEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_INTERPOLATION, false);
    }

    public static void setInterpolationEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_INTERPOLATION, enabled).apply();
    }

    public static boolean isBrightnessGestureEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_GESTURE_BRIGHTNESS, true);
    }

    public static boolean isVolumeGestureEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_GESTURE_VOLUME, true);
    }

    public static boolean isSeekGestureEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_GESTURE_SEEK, true);
    }

    public static boolean isZoomGestureEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_GESTURE_ZOOM, true);
    }

    public static boolean isAudioPitchCorrection(Context ctx) {
        return prefs(ctx).getBoolean(KEY_AUDIO_PITCH_CORRECTION, true);
    }

    public static void setAudioPitchCorrection(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_AUDIO_PITCH_CORRECTION, enabled).apply();
    }

    // --- Playback History & Position Resume ---

    public static class HistoryEntry {
        public final String mediaKey;
        public final String title;
        public final double positionSec;
        public final double durationSec;
        public final long lastPlayedMs;
        public final boolean audioOnly;

        public HistoryEntry(String mediaKey, String title, double positionSec, double durationSec, long lastPlayedMs, boolean audioOnly) {
            this.mediaKey = mediaKey;
            this.title = title;
            this.positionSec = positionSec;
            this.durationSec = durationSec;
            this.lastPlayedMs = lastPlayedMs;
            this.audioOnly = audioOnly;
        }
    }

    public static synchronized void saveResumePosition(
            Context ctx, String mediaKey, String title, double positionSec, double durationSec, boolean audioOnly) {
        if (mediaKey == null || mediaKey.isEmpty() || !isRememberPositionEnabled(ctx)) return;
        // If within last 3% of track, treat as completed and reset resume point to 0
        double savedPos = (durationSec > 10 && positionSec >= durationSec * 0.97) ? 0 : Math.max(0, positionSec);
        List<HistoryEntry> list = getHistory(ctx);
        list.removeIf(e -> mediaKey.equals(e.mediaKey));
        list.add(0, new HistoryEntry(mediaKey, title == null ? mediaKey : title, savedPos, durationSec, System.currentTimeMillis(), audioOnly));
        while (list.size() > MAX_HISTORY_ITEMS) {
            list.remove(list.size() - 1);
        }
        persistHistory(ctx, list);
    }

    public static double getResumePosition(Context ctx, String mediaKey) {
        if (mediaKey == null || !isRememberPositionEnabled(ctx)) return 0;
        for (HistoryEntry entry : getHistory(ctx)) {
            if (mediaKey.equals(entry.mediaKey)) {
                return entry.positionSec;
            }
        }
        return 0;
    }

    @NonNull
    public static List<HistoryEntry> getHistory(Context ctx) {
        List<HistoryEntry> result = new ArrayList<>();
        String raw = prefs(ctx).getString(KEY_HISTORY_JSON, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                result.add(new HistoryEntry(
                        o.optString("key"),
                        o.optString("title"),
                        o.optDouble("pos", 0),
                        o.optDouble("dur", 0),
                        o.optLong("ts", 0),
                        o.optBoolean("audio", false)
                ));
            }
        } catch (Exception e) {
            Log.w(TAG, "Error loading playback history", e);
        }
        return result;
    }

    public static void clearHistory(Context ctx) {
        prefs(ctx).edit().putString(KEY_HISTORY_JSON, "[]").apply();
    }

    private static void persistHistory(Context ctx, List<HistoryEntry> list) {
        JSONArray arr = new JSONArray();
        for (HistoryEntry e : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("key", e.mediaKey);
                o.put("title", e.title);
                o.put("pos", e.positionSec);
                o.put("dur", e.durationSec);
                o.put("ts", e.lastPlayedMs);
                o.put("audio", e.audioOnly);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs(ctx).edit().putString(KEY_HISTORY_JSON, arr.toString()).apply();
    }

    // --- Saved Network Servers (SMB, FTP, WebDAV) ---

    public static class NetworkServer {
        public String id;
        public String name;
        public String protocol; // "SMB", "FTP", "WEBDAV"
        public String host;
        public int port;
        public String shareOrPath;
        public String username;
        public String password;
        public boolean useHttps;

        public NetworkServer() {
            this.id = UUID.randomUUID().toString();
        }
    }

    @NonNull
    public static List<NetworkServer> getServers(Context ctx) {
        List<NetworkServer> servers = new ArrayList<>();
        String raw = prefs(ctx).getString(KEY_SERVERS_JSON, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                NetworkServer s = new NetworkServer();
                s.id = o.optString("id", UUID.randomUUID().toString());
                s.name = o.optString("name", "");
                s.protocol = o.optString("protocol", "WEBDAV");
                s.host = o.optString("host", "");
                s.port = o.optInt("port", 0);
                s.shareOrPath = o.optString("path", "/");
                s.username = o.optString("user", "");
                s.password = o.optString("pass", "");
                s.useHttps = o.optBoolean("https", false);
                servers.add(s);
            }
        } catch (Exception e) {
            Log.w(TAG, "Error loading network servers", e);
        }
        return servers;
    }

    public static void saveServer(Context ctx, @NonNull NetworkServer server) {
        List<NetworkServer> list = getServers(ctx);
        list.removeIf(s -> server.id.equals(s.id));
        list.add(server);
        persistServers(ctx, list);
    }

    public static void deleteServer(Context ctx, @Nullable String serverId) {
        if (serverId == null) return;
        List<NetworkServer> list = getServers(ctx);
        list.removeIf(s -> serverId.equals(s.id));
        persistServers(ctx, list);
    }

    public static void clearServers(Context ctx) {
        prefs(ctx).edit().putString(KEY_SERVERS_JSON, "[]").apply();
    }

    public static void clearAllUserData(Context ctx) {
        prefs(ctx).edit()
                .remove(KEY_HISTORY_JSON)
                .remove(KEY_SERVERS_JSON)
                .apply();
    }

    private static void persistServers(Context ctx, List<NetworkServer> servers) {
        JSONArray arr = new JSONArray();
        for (NetworkServer s : servers) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("name", s.name);
                o.put("protocol", s.protocol);
                o.put("host", s.host);
                o.put("port", s.port);
                o.put("path", s.shareOrPath);
                o.put("user", s.username);
                o.put("pass", s.password);
                o.put("https", s.useHttps);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs(ctx).edit().putString(KEY_SERVERS_JSON, arr.toString()).apply();
    }
}
