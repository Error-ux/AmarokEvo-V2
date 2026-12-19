package deltazero.amarok.mpvex;

import android.content.Context;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceHolder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

import deltazero.amarok.utils.AppExecutors;
import is.xyz.mpv.MPVLib;
import is.xyz.mpv.MPVNode;

/**
 * Core media playback engine wrapping native libmpv (io.github.marlboro-advance:mpv-android)
 * with complete mpvEx feature parity: HW/HW+/SW decoding, ASS/SSA subtitles, external subs,
 * audio/subtitle tracks & sync, speed/pitch, video/audio equalizer, zoom/pan/aspect, A-B loop,
 * chapters, frame stepping, screenshots, stats OSD, and custom mpv.conf.
 *
 * Includes a resilient Android MediaPlayer fallback only if native libmpv.so fails to load on
 * an unsupported CPU ABI.
 */
public final class MpvEngine {
    private static final String TAG = "MpvEngine";
    private volatile MPVLib MPV;

    public static class TrackInfo {
        public final int id;
        public final String type; // "audio", "sub", "video"
        public final String title;
        public final String lang;
        public final String codec;
        public final boolean selected;
        public final int channels;

        public TrackInfo(int id, String type, String title, String lang, String codec, boolean selected, int channels) {
            this.id = id;
            this.type = type;
            this.title = title;
            this.lang = lang;
            this.codec = codec;
            this.selected = selected;
            this.channels = channels;
        }

        public String displayLabel() {
            StringBuilder sb = new StringBuilder();
            if (title != null && !title.isEmpty()) {
                sb.append(title);
            } else {
                sb.append("Track #").append(id);
            }
            if (lang != null && !lang.isEmpty()) {
                sb.append(" [").append(lang.toUpperCase(Locale.ROOT)).append("]");
            }
            if (codec != null && !codec.isEmpty()) {
                sb.append(" • ").append(codec.toUpperCase(Locale.ROOT));
            }
            if (channels > 0) {
                sb.append(" ").append(channels).append("ch");
            }
            return sb.toString();
        }
    }

    public static class ChapterInfo {
        public final int index;
        public final String title;
        public final double timeSec;

        public ChapterInfo(int index, String title, double timeSec) {
            this.index = index;
            this.title = title;
            this.timeSec = timeSec;
        }
    }

    public interface Listener {
        void onTimePositionChanged(double positionSec);
        void onDurationChanged(double durationSec);
        void onPausedChanged(boolean paused);
        void onBufferingChanged(boolean buffering);
        void onFileLoaded();
        void onEndOfFile();
        void onError(String message);
    }

    private static final MpvEngine INSTANCE = new MpvEngine();

    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile boolean initialized = false;
    private volatile boolean useFallbackPlayer = false;
    private volatile boolean surfaceAttached = false;
    private volatile boolean paused = false;
    private volatile double currentPosSec = 0;
    private volatile double currentDurationSec = 0;
    private volatile String currentMediaPath = null;
    private volatile String currentMediaTitle = "";
    private volatile boolean currentAudioOnly = false;
    private volatile double abLoopA = -1;
    private volatile double abLoopB = -1;
    private volatile int statsMode = 0;
    private volatile boolean hasActiveMedia = false;
    private volatile boolean switchingMedia = false;
    private volatile boolean eofNotified = false;
    private volatile double pendingResumeSec = 0;

    // Fallback MediaPlayer if native libmpv ABI isn't present on an exotic emulator
    private MediaPlayer fallbackPlayer;
    private SurfaceHolder fallbackSurfaceHolder;
    private volatile boolean fallbackPolling = false;
    private volatile float fallbackVolume = 1.0f;
    private volatile float fallbackSpeed = 1.0f;

    private MPVLib.EventObserver mpvObserver;

    private MPVLib.EventObserver createMpvObserver() {
        return new MPVLib.EventObserver() {
        @Override
        public void eventProperty(@NonNull String property) {}

        @Override
        public void eventProperty(@NonNull String property, long value) {
            if ("time-pos".equals(property)) {
                currentPosSec = value;
                for (Listener l : listeners) l.onTimePositionChanged(value);
            } else if ("duration".equals(property)) {
                currentDurationSec = value;
                for (Listener l : listeners) l.onDurationChanged(value);
            }
        }

        @Override
        public void eventProperty(@NonNull String property, double value) {
            if ("time-pos".equals(property)) {
                currentPosSec = value;
                for (Listener l : listeners) l.onTimePositionChanged(value);
            } else if ("duration".equals(property)) {
                currentDurationSec = value;
                for (Listener l : listeners) l.onDurationChanged(value);
            }
        }

        @Override
        public void eventProperty(@NonNull String property, boolean value) {
            if ("pause".equals(property)) {
                paused = value;
                for (Listener l : listeners) l.onPausedChanged(value);
            } else if ("paused-for-cache".equals(property)) {
                for (Listener l : listeners) l.onBufferingChanged(value);
            } else if ("eof-reached".equals(property)) {
                if (handleEofReachedProperty(value)) {
                    for (Listener l : listeners) l.onEndOfFile();
                }
            }
        }

        @Override
        public void eventProperty(@NonNull String property, @NonNull String value) {}

        @Override
        public void eventProperty(@NonNull String property, @NonNull MPVNode value) {}

        @Override
        public void event(int eventId, @Nullable MPVNode data) {
            if (eventId == MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED) {
                markMediaLoaded();
                Double dur = MPV.getPropertyDouble("duration");
                if (dur != null) {
                    currentDurationSec = dur;
                    for (Listener l : listeners) l.onDurationChanged(dur);
                }
                double resume = pendingResumeSec;
                pendingResumeSec = 0;
                if (resume > 2.0 && (currentDurationSec <= 0 || resume < currentDurationSec - 2.0)) {
                    seekAbsolute(resume);
                }
                for (Listener l : listeners) l.onFileLoaded();
            } else if (eventId == MPVLib.MpvEvent.MPV_EVENT_END_FILE) {
                if (handleNativeEndFileEvent()) {
                    for (Listener l : listeners) l.onEndOfFile();
                }
            }
        }
        };
    }

    void beginMediaSwitch() {
        hasActiveMedia = false;
        switchingMedia = true;
        eofNotified = false;
    }

    void markMediaLoaded() {
        hasActiveMedia = true;
        switchingMedia = false;
        eofNotified = false;
    }

    boolean handleEofReachedProperty(boolean reached) {
        if (reached && hasActiveMedia && !switchingMedia && !eofNotified) {
            eofNotified = true;
            return true;
        }
        return false;
    }

    boolean handleNativeEndFileEvent() {
        // Ignore MPV_EVENT_END_FILE triggered by stop/loadfile replace or before file load.
        // Only treat it as natural end-of-file when near duration (e.g. if user overrode keep-open=no).
        if (!hasActiveMedia || switchingMedia || eofNotified) {
            return false;
        }
        hasActiveMedia = false;
        if (currentDurationSec > 0 && currentPosSec >= currentDurationSec - 2.0) {
            eofNotified = true;
            return true;
        }
        return false;
    }

    void setPlaybackStateForTest(boolean hasActive, boolean switching, double posSec, double durSec) {
        this.hasActiveMedia = hasActive;
        this.switchingMedia = switching;
        this.eofNotified = false;
        this.currentPosSec = posSec;
        this.currentDurationSec = durSec;
    }

    private MpvEngine() {}

    public static MpvEngine getInstance() {
        return INSTANCE;
    }

    public void addListener(@NonNull Listener listener) {
        listeners.addIfAbsent(listener);
    }

    public void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    public boolean isUsingNativeMpv() {
        return initialized && !useFallbackPlayer;
    }

    public synchronized void ensureInitialized(@NonNull Context context) {
        if (initialized) return;
        Context appCtx = context.getApplicationContext();
        try {
            MPV = MPVLib.INSTANCE;
            MPV.create(appCtx);
            File cfgDir = new File(appCtx.getFilesDir(), "mpv");
            if (!cfgDir.exists()) cfgDir.mkdirs();

            MPV.setOptionString("config", "yes");
            MPV.setOptionString("config-dir", cfgDir.getAbsolutePath());
            MPV.setOptionString("profile", "fast");
            MPV.setOptionString("vo", "gpu");
            MPV.setOptionString("gpu-context", "android");
            MPV.setOptionString("opengl-es", "yes");
            MPV.setOptionString("ao", "audiotrack,opensles");
            MPV.setOptionString("keep-open", "yes");
            MPV.setOptionString("save-position-on-quit", "no");
            MPV.setOptionString("volume-max", "200");
            MPV.setOptionString("demuxer-max-bytes", "64MiB");
            MPV.setOptionString("demuxer-max-back-bytes", "32MiB");
            MPV.setOptionString("cache", "yes");
            MPV.setOptionString("sub-auto", "fuzzy");
            MPV.setOptionString("sub-font", MpvConfigStore.getSubFont(appCtx));
            MPV.setOptionString("sub-font-size", String.valueOf(MpvConfigStore.getSubFontSize(appCtx)));
            MPV.setOptionString("audio-pitch-correction",
                    MpvConfigStore.isAudioPitchCorrection(appCtx) ? "yes" : "no");

            applyDecoderOption(MpvConfigStore.getDecoderMode(appCtx), true);
            applyCustomConfOptions(MpvConfigStore.getCustomMpvConf(appCtx), true);

            MPV.init();
            mpvObserver = createMpvObserver();
            MPVLib.addObserver(mpvObserver);
            MPV.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_INT64);
            MPV.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_INT64);
            MPV.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG);
            MPV.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG);
            MPV.observeProperty("eof-reached", MPVLib.MpvFormat.MPV_FORMAT_FLAG);

            if (MpvConfigStore.isDebandEnabled(appCtx)) {
                MPV.setPropertyString("deband", "yes");
            }
            if (MpvConfigStore.isInterpolationEnabled(appCtx)) {
                MPV.setPropertyString("interpolation", "yes");
            }

            useFallbackPlayer = false;
            initialized = true;
            Log.i(TAG, "Native libmpv engine initialized successfully.");
        } catch (Throwable t) {
            Log.w(TAG, "Native libmpv unavailable on this ABI, switching to MediaPlayer fallback", t);
            useFallbackPlayer = true;
            initialized = true;
        }
    }

    public synchronized void attachSurface(@NonNull SurfaceHolder holder) {
        Surface surface = holder.getSurface();
        if (surface == null || !surface.isValid()) return;
        fallbackSurfaceHolder = holder;
        if (!useFallbackPlayer) {
            try {
                MPV.attachSurface(surface);
                MPV.setOptionString("force-window", "yes");
                MPV.setPropertyString("vo", currentAudioOnly ? "null" : "gpu");
                surfaceAttached = true;
            } catch (Throwable t) {
                Log.w(TAG, "attachSurface error", t);
            }
        } else {
            surfaceAttached = true;
            if (fallbackPlayer != null) {
                try {
                    fallbackPlayer.setDisplay(holder);
                } catch (Exception ignored) {}
            }
        }
    }

    public synchronized void setSurfaceSize(int width, int height) {
        if (!useFallbackPlayer && surfaceAttached && width > 0 && height > 0) {
            try {
                MPV.setPropertyString("android-surface-size", width + "x" + height);
            } catch (Throwable ignored) {}
        }
    }

    public synchronized void detachSurface() {
        surfaceAttached = false;
        fallbackSurfaceHolder = null;
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyString("vo", "null");
                MPV.setOptionString("force-window", "no");
                MPV.detachSurface();
            } catch (Throwable ignored) {}
        } else if (fallbackPlayer != null) {
            try {
                fallbackPlayer.setDisplay(null);
            } catch (Exception ignored) {}
        }
    }

    public synchronized void loadMedia(@NonNull String pathOrUrl, @NonNull String title, boolean audioOnly, double resumeSec) {
        currentMediaPath = pathOrUrl;
        currentMediaTitle = title;
        currentAudioOnly = audioOnly;
        abLoopA = -1;
        abLoopB = -1;
        currentPosSec = Math.max(0, resumeSec);
        currentDurationSec = 0;
        pendingResumeSec = resumeSec > 2.0 ? resumeSec : 0;
        beginMediaSwitch();

        if (!useFallbackPlayer) {
            try {
                MPV.setPropertyString("vo", (audioOnly || !surfaceAttached) ? "null" : "gpu");
                MPV.setPropertyString("vid", audioOnly ? "no" : "auto");
                MPV.setPropertyString("ab-loop-a", "no");
                MPV.setPropertyString("ab-loop-b", "no");
                MPV.command(new String[]{"loadfile", pathOrUrl, "replace"});
                MPV.setPropertyBoolean("pause", false);
                paused = false;
            } catch (Throwable t) {
                switchingMedia = false;
                Log.e(TAG, "libmpv loadfile error, attempting MediaPlayer fallback", t);
                useFallbackPlayer = true;
                loadFallbackMedia(pathOrUrl, audioOnly, resumeSec);
            }
        } else {
            loadFallbackMedia(pathOrUrl, audioOnly, resumeSec);
        }
    }

    private void loadFallbackMedia(String pathOrUrl, boolean audioOnly, double resumeSec) {
        releaseFallback();
        final MediaPlayer mp = new MediaPlayer();
        fallbackPlayer = mp;
        try {
            if (!audioOnly && surfaceAttached && fallbackSurfaceHolder != null
                    && fallbackSurfaceHolder.getSurface() != null
                    && fallbackSurfaceHolder.getSurface().isValid()) {
                mp.setDisplay(fallbackSurfaceHolder);
            }
            mp.setDataSource(pathOrUrl);
            mp.setOnPreparedListener(prepared -> {
                if (fallbackPlayer != prepared) return;
                markMediaLoaded();
                currentDurationSec = prepared.getDuration() / 1000.0;
                if (resumeSec > 2.0 && resumeSec * 1000 < prepared.getDuration()) {
                    prepared.seekTo((int) (resumeSec * 1000));
                }
                prepared.setVolume(fallbackVolume, fallbackVolume);
                if (fallbackSpeed != 1.0f) {
                    try {
                        PlaybackParams pp = prepared.getPlaybackParams();
                        pp.setSpeed(fallbackSpeed);
                        prepared.setPlaybackParams(pp);
                    } catch (Exception ignored) {}
                }
                prepared.start();
                paused = false;
                for (Listener l : listeners) {
                    l.onDurationChanged(currentDurationSec);
                    l.onFileLoaded();
                    l.onPausedChanged(false);
                }
                startFallbackPoller(prepared);
            });
            mp.setOnCompletionListener(completed -> {
                if (fallbackPlayer != completed || switchingMedia || eofNotified) return;
                eofNotified = true;
                paused = true;
                for (Listener l : listeners) l.onEndOfFile();
            });
            mp.setOnErrorListener((errMp, what, extra) -> {
                if (fallbackPlayer != errMp) return true;
                switchingMedia = false;
                for (Listener l : listeners) l.onError("Playback failed (" + what + ")");
                return true;
            });
            mp.prepareAsync();
        } catch (Exception e) {
            switchingMedia = false;
            for (Listener l : listeners) l.onError("Failed to open media: " + e.getMessage());
        }
    }

    private void startFallbackPoller(final MediaPlayer target) {
        fallbackPolling = true;
        AppExecutors.serial().execute(() -> {
            while (fallbackPolling && fallbackPlayer == target) {
                try {
                    if (target.isPlaying()) {
                        currentPosSec = target.getCurrentPosition() / 1000.0;
                        for (Listener l : listeners) l.onTimePositionChanged(currentPosSec);
                    }
                    Thread.sleep(500);
                } catch (Exception ignored) {
                    break;
                }
            }
        });
    }

    public void setAudioOnlyMode(boolean audioOnly) {
        this.currentAudioOnly = audioOnly;
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyString("vo", (audioOnly || !surfaceAttached) ? "null" : "gpu");
                MPV.setPropertyString("vid", audioOnly ? "no" : "auto");
            } catch (Throwable ignored) {}
        }
    }

    public boolean isAudioOnlyMode() {
        return currentAudioOnly;
    }

    public void setPaused(boolean pause) {
        this.paused = pause;
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyBoolean("pause", pause);
            } catch (Throwable ignored) {}
        } else if (fallbackPlayer != null) {
            try {
                if (pause && fallbackPlayer.isPlaying()) fallbackPlayer.pause();
                else if (!pause && !fallbackPlayer.isPlaying()) fallbackPlayer.start();
                for (Listener l : listeners) l.onPausedChanged(pause);
            } catch (Exception ignored) {}
        }
    }

    public void togglePause() {
        setPaused(!paused);
    }

    public boolean isPaused() {
        return paused;
    }

    public double getPositionSec() {
        return currentPosSec;
    }

    public double getDurationSec() {
        return currentDurationSec;
    }

    public String getCurrentMediaPath() {
        return currentMediaPath;
    }

    public String getCurrentMediaTitle() {
        return currentMediaTitle;
    }

    public void seekAbsolute(double targetSec) {
        double clamped = Math.max(0, currentDurationSec > 0 ? Math.min(currentDurationSec, targetSec) : targetSec);
        currentPosSec = clamped;
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.command(new String[]{"seek", String.format(Locale.US, "%.2f", clamped), "absolute"});
            } catch (Throwable ignored) {}
        } else if (fallbackPlayer != null) {
            try {
                fallbackPlayer.seekTo((int) (clamped * 1000));
            } catch (Exception ignored) {}
        }
    }

    public void seekRelative(double deltaSec) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.command(new String[]{"seek", String.format(Locale.US, "%.2f", deltaSec), "relative"});
            } catch (Throwable ignored) {}
        } else {
            seekAbsolute(currentPosSec + deltaSec);
        }
    }

    public void setSpeed(double speed) {
        double clamped = Math.max(0.25, Math.min(4.0, speed));
        fallbackSpeed = (float) clamped;
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyDouble("speed", clamped);
            } catch (Throwable ignored) {}
        } else if (fallbackPlayer != null) {
            try {
                PlaybackParams params = fallbackPlayer.getPlaybackParams();
                params.setSpeed((float) clamped);
                fallbackPlayer.setPlaybackParams(params);
            } catch (Exception ignored) {}
        }
    }

    public double getSpeed() {
        if (!useFallbackPlayer && initialized) {
            try {
                Double s = MPV.getPropertyDouble("speed");
                if (s != null) return s;
            } catch (Throwable ignored) {}
        }
        return fallbackSpeed;
    }

    public void setAudioPitchCorrection(boolean enabled) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyString("audio-pitch-correction", enabled ? "yes" : "no");
            } catch (Throwable ignored) {}
        }
    }

    public void setVolumePercent(int percent) {
        int clamped = Math.max(0, Math.min(200, percent));
        fallbackVolume = Math.min(1.0f, clamped / 100.0f);
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyInt("volume", clamped);
            } catch (Throwable ignored) {}
        } else if (fallbackPlayer != null) {
            try {
                fallbackPlayer.setVolume(fallbackVolume, fallbackVolume);
            } catch (Exception ignored) {}
        }
    }

    public int getVolumePercent() {
        if (!useFallbackPlayer && initialized) {
            try {
                Integer v = MPV.getPropertyInt("volume");
                if (v != null) return v;
            } catch (Throwable ignored) {}
        }
        return Math.round(fallbackVolume * 100f);
    }

    public void applyDecoderOption(String mode, boolean asOption) {
        String hwdec = switch (mode) {
            case MpvConfigStore.DECODER_HW_PLUS -> "mediacodec-copy";
            case MpvConfigStore.DECODER_SW -> "no";
            default -> "mediacodec";
        };
        try {
            if (asOption) {
                MPV.setOptionString("hwdec", hwdec);
            } else if (!useFallbackPlayer && initialized) {
                MPV.setPropertyString("hwdec", hwdec);
            }
        } catch (Throwable ignored) {}
    }

    public void setAspectMode(int modeIndex) {
        if (useFallbackPlayer || !initialized) return;
        try {
            // 0: Fit, 1: Fill/Crop, 2: Stretch, 3: 16:9, 4: 4:3, 5: Original
            MPV.setPropertyDouble("video-zoom", 0.0);
            MPV.setPropertyDouble("video-pan-x", 0.0);
            MPV.setPropertyDouble("video-pan-y", 0.0);
            switch (modeIndex) {
                case 0 -> {
                    MPV.setPropertyString("video-aspect-override", "-1");
                    MPV.setPropertyDouble("panscan", 0.0);
                    MPV.setPropertyString("keepaspect", "yes");
                }
                case 1 -> {
                    MPV.setPropertyString("video-aspect-override", "-1");
                    MPV.setPropertyDouble("panscan", 1.0);
                    MPV.setPropertyString("keepaspect", "yes");
                }
                case 2 -> {
                    MPV.setPropertyDouble("panscan", 0.0);
                    MPV.setPropertyString("keepaspect", "no");
                }
                case 3 -> {
                    MPV.setPropertyDouble("panscan", 0.0);
                    MPV.setPropertyString("keepaspect", "yes");
                    MPV.setPropertyString("video-aspect-override", "16:9");
                }
                case 4 -> {
                    MPV.setPropertyDouble("panscan", 0.0);
                    MPV.setPropertyString("keepaspect", "yes");
                    MPV.setPropertyString("video-aspect-override", "4:3");
                }
                default -> {
                    MPV.setPropertyDouble("panscan", 0.0);
                    MPV.setPropertyString("keepaspect", "yes");
                    MPV.setPropertyString("video-aspect-override", "-1");
                }
            }
        } catch (Throwable ignored) {}
    }

    public void setVideoZoom(double zoom) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyDouble("video-zoom", Math.max(-1.0, Math.min(3.0, zoom)));
            } catch (Throwable ignored) {}
        }
    }

    public void setVideoPan(double panX, double panY) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyDouble("video-pan-x", Math.max(-1.0, Math.min(1.0, panX)));
                MPV.setPropertyDouble("video-pan-y", Math.max(-1.0, Math.min(1.0, panY)));
            } catch (Throwable ignored) {}
        }
    }

    public void setVideoFilter(String property, int value) {
        // brightness, contrast, saturation, gamma, hue (-100..100)
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyInt(property, Math.max(-100, Math.min(100, value)));
            } catch (Throwable ignored) {}
        }
    }

    public int getVideoFilter(String property) {
        if (!useFallbackPlayer && initialized) {
            try {
                Integer v = MPV.getPropertyInt(property);
                if (v != null) return v;
            } catch (Throwable ignored) {}
        }
        return 0;
    }

    public void setAudioDelaySec(double seconds) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyDouble("audio-delay", seconds);
            } catch (Throwable ignored) {}
        }
    }

    public double getAudioDelaySec() {
        if (!useFallbackPlayer && initialized) {
            try {
                Double v = MPV.getPropertyDouble("audio-delay");
                if (v != null) return v;
            } catch (Throwable ignored) {}
        }
        return 0.0;
    }

    public void setSubDelaySec(double seconds) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyDouble("sub-delay", seconds);
            } catch (Throwable ignored) {}
        }
    }

    public double getSubDelaySec() {
        if (!useFallbackPlayer && initialized) {
            try {
                Double v = MPV.getPropertyDouble("sub-delay");
                if (v != null) return v;
            } catch (Throwable ignored) {}
        }
        return 0.0;
    }

    public void setSubFontSize(int size) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyInt("sub-font-size", size);
            } catch (Throwable ignored) {}
        }
    }

    public void setAudioTrack(int id) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyString("aid", id <= 0 ? "no" : String.valueOf(id));
            } catch (Throwable ignored) {}
        }
    }

    public void setSubtitleTrack(int id) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyString("sid", id <= 0 ? "no" : String.valueOf(id));
            } catch (Throwable ignored) {}
        }
    }

    public void setSecondarySubtitleTrack(int id) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyString("secondary-sid", id <= 0 ? "no" : String.valueOf(id));
            } catch (Throwable ignored) {}
        }
    }

    public void addExternalSubtitle(@NonNull String path) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.command(new String[]{"sub-add", path, "select"});
            } catch (Throwable ignored) {}
        }
    }

    public void setAudioEqualizer(int bassDb, int trebleDb) {
        if (useFallbackPlayer || !initialized) return;
        try {
            if (bassDb == 0 && trebleDb == 0) {
                MPV.setPropertyString("af", "");
            } else {
                String filter = String.format(Locale.US,
                        "lavfi=[bass=g=%d:f=100,treble=g=%d:f=3000]", bassDb, trebleDb);
                MPV.setPropertyString("af", filter);
            }
        } catch (Throwable ignored) {}
    }

    public void setDeband(boolean enabled) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyString("deband", enabled ? "yes" : "no");
            } catch (Throwable ignored) {}
        }
    }

    public void setInterpolation(boolean enabled) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.setPropertyString("interpolation", enabled ? "yes" : "no");
            } catch (Throwable ignored) {}
        }
    }

    public void frameStep(boolean forward) {
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.command(new String[]{forward ? "frame-step" : "frame-back-step"});
            } catch (Throwable ignored) {}
        }
    }

    public String cycleAbLoop() {
        if (useFallbackPlayer || !initialized) return "A-B Loop requires libmpv";
        try {
            if (abLoopA < 0) {
                abLoopA = currentPosSec;
                MPV.setPropertyDouble("ab-loop-a", abLoopA);
                return "A-B Loop: A set";
            } else if (abLoopB < 0) {
                abLoopB = currentPosSec;
                MPV.setPropertyDouble("ab-loop-b", abLoopB);
                return "A-B Loop: Active";
            } else {
                abLoopA = -1;
                abLoopB = -1;
                MPV.setPropertyString("ab-loop-a", "no");
                MPV.setPropertyString("ab-loop-b", "no");
                return "A-B Loop: Cleared";
            }
        } catch (Throwable ignored) {
            return "A-B Loop unavailable";
        }
    }

    public boolean takeScreenshot(@NonNull File destFile) {
        if (useFallbackPlayer || !initialized) return false;
        try {
            MPV.command(new String[]{"screenshot-to-file", destFile.getAbsolutePath(), "subtitles"});
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "Screenshot failed", t);
            return false;
        }
    }

    public void toggleStatsOverlay() {
        if (useFallbackPlayer || !initialized) return;
        try {
            statsMode = (statsMode + 1) % 3;
            if (statsMode == 0) {
                MPV.command(new String[]{"show-text", "", "1"});
            } else {
                String vCodec = safeProp("video-codec");
                String aCodec = safeProp("audio-codec-name");
                String hwdec = safeProp("hwdec-current");
                String w = safeProp("width");
                String h = safeProp("height");
                String fps = safeProp("estimated-vf-fps");
                String cache = safeProp("demuxer-cache-duration");
                String info = String.format(Locale.US,
                        "mpvEx Stats\nVideo: %s (%sx%s @ %s fps)\nDecoder: %s\nAudio: %s\nCache: %ss",
                        vCodec, w, h, fps, hwdec, aCodec, cache);
                MPV.command(new String[]{"show-text", info, "8000"});
            }
        } catch (Throwable ignored) {}
    }

    private String safeProp(String prop) {
        try {
            String v = MPV.getPropertyString(prop);
            return v != null ? v : "-";
        } catch (Throwable t) {
            return "-";
        }
    }

    @NonNull
    public List<TrackInfo> getTracks(@NonNull String type) {
        List<TrackInfo> tracks = new ArrayList<>();
        if (useFallbackPlayer || !initialized) return tracks;
        try {
            String json = MPV.getPropertyString("track-list");
            if (json == null || json.isEmpty()) return tracks;
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (type.equals(o.optString("type"))) {
                    tracks.add(new TrackInfo(
                            o.optInt("id", -1),
                            type,
                            o.optString("title", ""),
                            o.optString("lang", ""),
                            o.optString("codec", ""),
                            o.optBoolean("selected", false),
                            o.optInt("demux-channel-count", 0)
                    ));
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed reading track-list", t);
        }
        return tracks;
    }

    @NonNull
    public List<ChapterInfo> getChapters() {
        List<ChapterInfo> chapters = new ArrayList<>();
        if (useFallbackPlayer || !initialized) return chapters;
        try {
            String json = MPV.getPropertyString("chapter-list");
            if (json == null || json.isEmpty()) return chapters;
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                chapters.add(new ChapterInfo(
                        i,
                        o.optString("title", "Chapter " + (i + 1)),
                        o.optDouble("time", 0)
                ));
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed reading chapter-list", t);
        }
        return chapters;
    }

    public void applyCustomConfOptions(@Nullable String conf, boolean asOption) {
        if (conf == null || conf.isEmpty()) return;
        for (String rawLine : conf.split("\n")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String key = line.substring(0, eq).trim();
            String val = line.substring(eq + 1).trim();
            try {
                if (asOption) {
                    MPV.setOptionString(key, val);
                } else if (!useFallbackPlayer && initialized) {
                    MPV.setPropertyString(key, val);
                }
            } catch (Throwable ignored) {}
        }
    }

    public synchronized void stopPlayback() {
        beginMediaSwitch();
        currentMediaPath = null;
        currentPosSec = 0;
        currentDurationSec = 0;
        pendingResumeSec = 0;
        if (!useFallbackPlayer && initialized) {
            try {
                MPV.command(new String[]{"stop"});
            } catch (Throwable ignored) {}
        } else {
            releaseFallback();
        }
    }

    private void releaseFallback() {
        fallbackPolling = false;
        MediaPlayer mp = fallbackPlayer;
        fallbackPlayer = null;
        if (mp != null) {
            try {
                mp.setOnPreparedListener(null);
                mp.setOnCompletionListener(null);
                mp.setOnErrorListener(null);
                mp.stop();
            } catch (Exception ignored) {}
            try {
                mp.release();
            } catch (Exception ignored) {}
        }
    }
}
