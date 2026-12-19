package deltazero.amarok.mpvex;

import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;
import android.util.Rational;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

import deltazero.amarok.AmarokActivity;
import deltazero.amarok.R;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.ProtectedMediaManager;

/**
 * Full-featured embedded mpvEx video/audio/network player Activity powered by libmpv.
 * Supports hardware/software decoding, ASS/SSA & external subtitles, rich touch gestures,
 * PiP with remote actions, background audio service, equalizer/shaders, A-B loop, chapters,
 * playlist queue (repeat/shuffle), sleep timer, and seamless Amarok protected vault playback.
 */
public class MpvPlayerActivity extends AmarokActivity
        implements SurfaceHolder.Callback, MpvEngine.Listener, MpvPlayerDialogs.Callbacks {

    public static final String EXTRA_PLAYLIST = "extra_playlist";
    public static final String EXTRA_PLAYLIST_TITLES = "extra_playlist_titles";
    public static final String EXTRA_PLAYLIST_TOKEN = "extra_playlist_token";
    public static final String EXTRA_CURRENT_INDEX = "extra_current_index";
    public static final String EXTRA_AUDIO_ONLY = "extra_audio_only";

    private static final String ACTION_PIP_CONTROL = "deltazero.amarok.mpvex.PIP_CONTROL";
    private static final String EXTRA_PIP_CMD = "pip_cmd";
    private static final int PIP_PLAY_PAUSE = 1;
    private static final int PIP_NEXT = 2;
    private static final int PIP_PREV = 3;

    private static final String[] ASPECT_LABELS = {"Fit", "Fill / Crop", "Stretch", "16:9", "4:3", "Original"};
    private static final String[] REPEAT_LABELS = {"Off", "All", "One"};

    private final MpvEngine engine = MpvEngine.getInstance();
    private final ArrayList<String> playlist = new ArrayList<>();
    private final ArrayList<String> playlistTitles = new ArrayList<>();
    private final Random random = new Random();

    private SurfaceView surfaceView;
    private View audioOnlyContainer;
    private ImageView ivAlbumArt;
    private TextView tvAudioTitle, tvAudioSubtitle;
    private TextView tvGestureOsd, tvTitle, tvEngineBadge, tvPosition, tvDuration;
    private ProgressBar loadingIndicator;
    private View controlsOverlay;
    private MaterialButton btnUnlock, btnDecoder, btnSpeed;
    private ImageButton btnPlayPause;
    private SeekBar seekBar;

    private AudioManager audioManager;
    private GestureDetector gestureDetector;
    private ScaleGestureDetector scaleGestureDetector;

    private int currentIndex = 0;
    private boolean audioOnlyMode = false;
    private boolean controlsVisible = true;
    private boolean screenLocked = false;
    private boolean showRemainingTime = false;
    private boolean userSeeking = false;
    private int aspectModeIndex = 0;
    private int repeatMode = 0; // 0=Off, 1=All, 2=One
    private boolean shuffleEnabled = false;

    private float videoZoom = 0f;
    private float videoPanX = 0f;
    private float videoPanY = 0f;
    private boolean longPressSpeedActive = false;
    private double speedBeforeLongPress = 1.0;

    // Gesture drag state
    private enum DragMode { NONE, BRIGHTNESS, VOLUME, SEEK, PAN }
    private DragMode dragMode = DragMode.NONE;
    private float dragStartX, dragStartY;
    private float lastPanX, lastPanY;
    private float initialBrightness = 0.5f;
    private int initialVolumePercent = 100;
    private double initialSeekPosSec = 0;

    private final AtomicLong loadGeneration = new AtomicLong(0);
    private File workerActiveProtectedFile = null; // Accessed only on ProtectedMediaManager serial executor
    private volatile File activeProtectedFile = null;
    private String currentSourcePath = null;
    private String currentMediaTitle = "";
    private boolean hasProtectedLease = false;
    private boolean keepingBackgroundService = false;

    private final Runnable hideControlsTask = () -> setControlsVisible(false);
    private final Runnable hideOsdTask = () -> {
        if (tvGestureOsd != null) tvGestureOsd.setVisibility(View.GONE);
    };
    private final Runnable sleepTimerTask = () -> {
        engine.setPaused(true);
        showOsd("Sleep timer paused playback");
    };

    private final BroadcastReceiver pipActionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!ACTION_PIP_CONTROL.equals(intent.getAction())) return;
            int cmd = intent.getIntExtra(EXTRA_PIP_CMD, 0);
            if (cmd == PIP_PLAY_PAUSE) {
                engine.togglePause();
                updatePipParams();
            } else if (cmd == PIP_NEXT) {
                playNext();
            } else if (cmd == PIP_PREV) {
                playPrevious();
            }
        }
    };

    private final ActivityResultLauncher<String[]> externalSubLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) return;
                AppExecutors.io().execute(() -> {
                    File copied = copyContentUriToCache(uri, "sub_");
                    if (copied != null) {
                        engine.addExternalSubtitle(copied.getAbsolutePath());
                        runOnUiThread(() -> showOsd("Loaded subtitle: " + copied.getName()));
                    }
                });
            });

    public static void start(
            @NonNull Context context,
            @NonNull ArrayList<String> paths,
            @Nullable ArrayList<String> titles,
            int startIndex,
            boolean audioOnly
    ) {
        Intent intent = new Intent(context, MpvPlayerActivity.class);
        if (paths.size() > FileTreeHelper.INTENT_PLAYLIST_THRESHOLD) {
            intent.putExtra(EXTRA_PLAYLIST_TOKEN, FileTreeHelper.stashPlaylist(paths, titles));
        } else {
            intent.putStringArrayListExtra(EXTRA_PLAYLIST, paths);
            if (titles != null) intent.putStringArrayListExtra(EXTRA_PLAYLIST_TITLES, titles);
        }
        intent.putExtra(EXTRA_CURRENT_INDEX, startIndex);
        intent.putExtra(EXTRA_AUDIO_ONLY, audioOnly);
        context.startActivity(intent);
    }

    public static void startSingle(@NonNull Context context, @NonNull String pathOrUrl, @NonNull String title, boolean audioOnly) {
        ArrayList<String> paths = new ArrayList<>();
        paths.add(pathOrUrl);
        ArrayList<String> titles = new ArrayList<>();
        titles.add(title);
        start(context, paths, titles, 0, audioOnly);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mpv_player);
        enterImmersiveMode();

        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        engine.ensureInitialized(this);
        engine.addListener(this);

        bindViews();
        parseIntent(getIntent());

        if (playlist.isEmpty()) {
            Toast.makeText(this, "No media specified", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        setupGestures();
        setupControls();
        surfaceView.getHolder().addCallback(this);

        ProtectedMediaManager.acquireLease();
        hasProtectedLease = true;

        MediaPlaybackService.setTransportDelegate(new MediaPlaybackService.TransportDelegate() {
            @Override public void onNextTrack() { runOnUiThread(MpvPlayerActivity.this::playNext); }
            @Override public void onPreviousTrack() { runOnUiThread(MpvPlayerActivity.this::playPrevious); }
            @Override public void onStopRequested() { runOnUiThread(() -> finish()); }
        });

        ContextCompat.registerReceiver(
                this, pipActionReceiver, new IntentFilter(ACTION_PIP_CONTROL), ContextCompat.RECEIVER_NOT_EXPORTED);

        loadTrackAtIndex(currentIndex);
    }

    private void bindViews() {
        surfaceView = findViewById(R.id.mpv_surface);
        audioOnlyContainer = findViewById(R.id.audio_only_container);
        ivAlbumArt = findViewById(R.id.iv_album_art);
        tvAudioTitle = findViewById(R.id.tv_audio_title);
        tvAudioSubtitle = findViewById(R.id.tv_audio_subtitle);
        tvGestureOsd = findViewById(R.id.tv_gesture_osd);
        tvTitle = findViewById(R.id.tv_title);
        tvEngineBadge = findViewById(R.id.tv_engine_badge);
        tvPosition = findViewById(R.id.tv_position);
        tvDuration = findViewById(R.id.tv_duration);
        loadingIndicator = findViewById(R.id.mpv_loading);
        controlsOverlay = findViewById(R.id.controls_overlay);
        btnUnlock = findViewById(R.id.btn_unlock_screen);
        btnDecoder = findViewById(R.id.btn_decoder);
        btnSpeed = findViewById(R.id.btn_speed);
        btnPlayPause = findViewById(R.id.btn_play_pause);
        seekBar = findViewById(R.id.seek_bar);

        tvEngineBadge.setText(engine.isUsingNativeMpv() ? "mpvEx • libmpv" : "mpvEx • fallback");
        btnDecoder.setText(MpvConfigStore.getDecoderMode(this));
    }

    private void parseIntent(@Nullable Intent intent) {
        playlist.clear();
        playlistTitles.clear();
        if (intent == null) return;

        String token = intent.getStringExtra(EXTRA_PLAYLIST_TOKEN);
        FileTreeHelper.PlaylistPayload payload = FileTreeHelper.consumePlaylist(token);
        ArrayList<String> list = payload != null ? payload.paths() : intent.getStringArrayListExtra(EXTRA_PLAYLIST);
        ArrayList<String> titles = payload != null ? payload.titles() : intent.getStringArrayListExtra(EXTRA_PLAYLIST_TITLES);
        currentIndex = Math.max(0, intent.getIntExtra(EXTRA_CURRENT_INDEX, 0));
        audioOnlyMode = intent.getBooleanExtra(EXTRA_AUDIO_ONLY, false);

        if (list != null && !list.isEmpty()) {
            playlist.addAll(list);
            if (titles != null && titles.size() == list.size()) {
                playlistTitles.addAll(titles);
            } else {
                for (String p : list) {
                    playlistTitles.add(deriveDisplayTitle(p));
                }
            }
        } else if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            Uri uri = intent.getData();
            String scheme = uri.getScheme();
            String mime = intent.getType();
            if (mime != null && mime.startsWith("audio/")) audioOnlyMode = true;
            if ("file".equalsIgnoreCase(scheme) && uri.getPath() != null) {
                playlist.add(uri.getPath());
                playlistTitles.add(new File(uri.getPath()).getName());
            } else if ("content".equalsIgnoreCase(scheme)) {
                playlist.add(uri.toString());
                playlistTitles.add(queryUriDisplayName(uri));
            } else {
                playlist.add(uri.toString());
                playlistTitles.add(uri.getLastPathSegment() != null ? uri.getLastPathSegment() : uri.toString());
            }
        }
        if (currentIndex >= playlist.size()) currentIndex = 0;
    }

    private String deriveDisplayTitle(String path) {
        if (path.startsWith("content://")) {
            return queryUriDisplayName(Uri.parse(path));
        }
        if (path.startsWith("http://") || path.startsWith("https://")
                || path.startsWith("rtsp://") || path.startsWith("rtmp://")) {
            Uri u = Uri.parse(path);
            return u.getLastPathSegment() != null ? u.getLastPathSegment() : path;
        }
        return FileTreeHelper.getDecodedItemName(new File(path));
    }

    private String queryUriDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Exception ignored) {}
        return uri.getLastPathSegment() != null ? uri.getLastPathSegment() : "Media";
    }

    private void setupControls() {
        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        btnPlayPause.setOnClickListener(v -> {
            engine.togglePause();
            scheduleAutoHide();
        });
        findViewById(R.id.btn_prev).setOnClickListener(v -> playPrevious());
        findViewById(R.id.btn_next).setOnClickListener(v -> playNext());

        btnDecoder.setOnClickListener(v -> {
            String cur = MpvConfigStore.getDecoderMode(this);
            String next = switch (cur) {
                case MpvConfigStore.DECODER_HW -> MpvConfigStore.DECODER_HW_PLUS;
                case MpvConfigStore.DECODER_HW_PLUS -> MpvConfigStore.DECODER_SW;
                default -> MpvConfigStore.DECODER_HW;
            };
            MpvConfigStore.setDecoderMode(this, next);
            engine.applyDecoderOption(next, false);
            btnDecoder.setText(next);
            showOsd("Decoder: " + next);
        });

        findViewById(R.id.btn_audio_only).setOnClickListener(v -> {
            audioOnlyMode = !audioOnlyMode;
            applyAudioOnlyUi();
            engine.setAudioOnlyMode(audioOnlyMode);
            showOsd(audioOnlyMode ? "Audio-only mode" : "Video mode");
        });

        findViewById(R.id.btn_pip).setOnClickListener(v -> enterPipIfSupported());
        findViewById(R.id.btn_rotate).setOnClickListener(v -> {
            int orient = getResources().getConfiguration().orientation;
            setRequestedOrientation(orient == Configuration.ORIENTATION_LANDSCAPE
                    ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        });
        findViewById(R.id.btn_more).setOnClickListener(v -> MpvPlayerDialogs.showMoreToolsDialog(this, engine, this));

        findViewById(R.id.btn_lock).setOnClickListener(v -> {
            screenLocked = true;
            setControlsVisible(false);
            btnUnlock.setVisibility(View.VISIBLE);
            showOsd("Controls locked");
        });
        btnUnlock.setOnClickListener(v -> {
            screenLocked = false;
            btnUnlock.setVisibility(View.GONE);
            setControlsVisible(true);
        });

        findViewById(R.id.btn_audio_tracks).setOnClickListener(v -> MpvPlayerDialogs.showAudioTracksDialog(this, engine, this));
        findViewById(R.id.btn_subtitles).setOnClickListener(v -> MpvPlayerDialogs.showSubtitleDialog(this, engine, this));
        btnSpeed.setOnClickListener(v -> MpvPlayerDialogs.showSpeedDialog(this, engine, this));

        findViewById(R.id.btn_aspect).setOnClickListener(v -> {
            aspectModeIndex = (aspectModeIndex + 1) % ASPECT_LABELS.length;
            videoZoom = 0f;
            videoPanX = 0f;
            videoPanY = 0f;
            engine.setAspectMode(aspectModeIndex);
            showOsd("Aspect: " + ASPECT_LABELS[aspectModeIndex]);
        });

        findViewById(R.id.btn_filters).setOnClickListener(v -> MpvPlayerDialogs.showEqualizerAndShadersDialog(this, engine, this));
        findViewById(R.id.btn_playlist).setOnClickListener(v ->
                MpvPlayerDialogs.showPlaylistDialog(this, playlistTitles, currentIndex, this));
        findViewById(R.id.btn_ab_loop).setOnClickListener(v -> showOsd(engine.cycleAbLoop()));
        findViewById(R.id.btn_chapters).setOnClickListener(v -> MpvPlayerDialogs.showChaptersDialog(this, engine, this));

        tvDuration.setOnClickListener(v -> {
            showRemainingTime = !showRemainingTime;
            updateTimeLabels(engine.getPositionSec(), engine.getDurationSec());
        });

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser) return;
                double dur = engine.getDurationSec();
                if (dur > 0) {
                    double target = (progress / 1000.0) * dur;
                    tvPosition.setText(MpvPlayerDialogs.formatTime(target));
                    showOsd(MpvPlayerDialogs.formatTime(target) + " / " + MpvPlayerDialogs.formatTime(dur));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                userSeeking = true;
                AppExecutors.mainHandler().removeCallbacks(hideControlsTask);
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                double dur = engine.getDurationSec();
                if (dur > 0) {
                    engine.seekAbsolute((sb.getProgress() / 1000.0) * dur);
                }
                scheduleAutoHide();
            }
        });
    }

    private void setupGestures() {
        scaleGestureDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(@NonNull ScaleGestureDetector detector) {
                if (screenLocked || !MpvConfigStore.isZoomGestureEnabled(MpvPlayerActivity.this)) return false;
                float delta = (detector.getScaleFactor() - 1f) * 1.5f;
                videoZoom = Math.max(-0.5f, Math.min(2.5f, videoZoom + delta));
                engine.setVideoZoom(videoZoom);
                int pct = (int) Math.round(Math.pow(2.0, videoZoom) * 100.0);
                showOsd("Zoom: " + pct + "%");
                return true;
            }
        });

        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                if (screenLocked) {
                    btnUnlock.setVisibility(btnUnlock.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                    return true;
                }
                setControlsVisible(!controlsVisible);
                return true;
            }

            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                if (screenLocked) return true;
                int width = surfaceView.getWidth();
                int seekSec = MpvConfigStore.getDoubleTapSeekSeconds(MpvPlayerActivity.this);
                if (e.getX() < width * 0.33f) {
                    engine.seekRelative(-seekSec);
                    showOsd("-" + seekSec + "s");
                } else if (e.getX() > width * 0.67f) {
                    engine.seekRelative(seekSec);
                    showOsd("+" + seekSec + "s");
                } else {
                    engine.togglePause();
                    showOsd(engine.isPaused() ? "Paused" : "Playing");
                }
                return true;
            }

            @Override
            public void onLongPress(@NonNull MotionEvent e) {
                if (screenLocked) return;
                speedBeforeLongPress = engine.getSpeed();
                float boost = MpvConfigStore.getLongPressSpeed(MpvPlayerActivity.this);
                engine.setSpeed(boost);
                longPressSpeedActive = true;
                showOsd(String.format(Locale.US, "▶▶ %.1fx Speed", boost));
            }
        });

        View root = findViewById(R.id.mpv_root);
        root.setOnTouchListener((v, event) -> {
            scaleGestureDetector.onTouchEvent(event);
            gestureDetector.onTouchEvent(event);

            if (screenLocked || scaleGestureDetector.isInProgress()) {
                if (event.getActionMasked() == MotionEvent.ACTION_UP) dragMode = DragMode.NONE;
                return true;
            }

            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    dragMode = DragMode.NONE;
                    dragStartX = event.getX();
                    dragStartY = event.getY();
                    lastPanX = dragStartX;
                    lastPanY = dragStartY;
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    initialBrightness = lp.screenBrightness < 0 ? 0.5f : lp.screenBrightness;
                    initialVolumePercent = engine.getVolumePercent();
                    initialSeekPosSec = engine.getPositionSec();
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (longPressSpeedActive || event.getPointerCount() > 1) return true;
                    float curX = event.getX();
                    float curY = event.getY();
                    float dx = curX - dragStartX;
                    float dy = dragStartY - curY;
                    float stepX = curX - lastPanX;
                    float stepY = curY - lastPanY;
                    lastPanX = curX;
                    lastPanY = curY;
                    float threshold = 32f;

                    if (dragMode == DragMode.NONE && (Math.abs(dx) > threshold || Math.abs(dy) > threshold)) {
                        if (videoZoom > 0.15f) {
                            dragMode = DragMode.PAN;
                        } else if (Math.abs(dx) > Math.abs(dy)) {
                            if (MpvConfigStore.isSeekGestureEnabled(this)) dragMode = DragMode.SEEK;
                        } else {
                            if (dragStartX < v.getWidth() * 0.5f) {
                                if (MpvConfigStore.isBrightnessGestureEnabled(this)) dragMode = DragMode.BRIGHTNESS;
                            } else {
                                if (MpvConfigStore.isVolumeGestureEnabled(this)) dragMode = DragMode.VOLUME;
                            }
                        }
                    }

                    if (dragMode == DragMode.BRIGHTNESS) {
                        float nextB = Math.max(0.01f, Math.min(1.0f, initialBrightness + (dy / (v.getHeight() * 0.65f))));
                        WindowManager.LayoutParams lp = getWindow().getAttributes();
                        lp.screenBrightness = nextB;
                        getWindow().setAttributes(lp);
                        showOsd("Brightness: " + Math.round(nextB * 100) + "%");
                    } else if (dragMode == DragMode.VOLUME) {
                        int deltaPct = Math.round((dy / (v.getHeight() * 0.65f)) * 150f);
                        int nextVol = Math.max(0, Math.min(200, initialVolumePercent + deltaPct));
                        engine.setVolumePercent(nextVol);
                        showOsd(nextVol > 100 ? "Volume Boost: " + nextVol + "%" : "Volume: " + nextVol + "%");
                    } else if (dragMode == DragMode.SEEK) {
                        double deltaSec = (dx / v.getWidth()) * 120.0;
                        double target = Math.max(0, initialSeekPosSec + deltaSec);
                        String sign = deltaSec >= 0 ? "+" : "-";
                        showOsd(MpvPlayerDialogs.formatTime(target) + " (" + sign + Math.round(Math.abs(deltaSec)) + "s)");
                    } else if (dragMode == DragMode.PAN) {
                        float w = Math.max(1f, v.getWidth());
                        float h = Math.max(1f, v.getHeight());
                        videoPanX = Math.max(-0.5f, Math.min(0.5f, videoPanX + (stepX / w)));
                        videoPanY = Math.max(-0.5f, Math.min(0.5f, videoPanY + (stepY / h)));
                        engine.setVideoPan(videoPanX, videoPanY);
                    }
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (longPressSpeedActive) {
                        longPressSpeedActive = false;
                        engine.setSpeed(speedBeforeLongPress);
                        showOsd(String.format(Locale.US, "%.2gx", speedBeforeLongPress));
                    } else if (dragMode == DragMode.SEEK) {
                        float dx = event.getX() - dragStartX;
                        double deltaSec = (dx / v.getWidth()) * 120.0;
                        engine.seekAbsolute(initialSeekPosSec + deltaSec);
                    }
                    dragMode = DragMode.NONE;
                }
            }
            return true;
        });
    }

    private void loadTrackAtIndex(int index) {
        if (index < 0 || index >= playlist.size()) return;
        saveCurrentResumePosition();

        final long reqId = loadGeneration.incrementAndGet();
        // Stop active playback before touching protected files on disk so libmpv/MediaPlayer
        // stops reading the outgoing file and suppresses any outgoing END_FILE event.
        engine.stopPlayback();

        currentIndex = index;
        currentSourcePath = playlist.get(index);
        currentMediaTitle = index < playlistTitles.size() ? playlistTitles.get(index) : deriveDisplayTitle(currentSourcePath);

        String header = playlist.size() > 1
                ? "[" + (index + 1) + "/" + playlist.size() + "] " + currentMediaTitle
                : currentMediaTitle;
        tvTitle.setText(header);
        tvAudioTitle.setText(currentMediaTitle);
        tvAudioSubtitle.setText(audioOnlyMode ? "Audio Playback • mpvEx" : "mpvEx");
        loadingIndicator.setVisibility(View.VISIBLE);
        applyAudioOnlyUi();

        final Context appCtx = getApplicationContext();
        final String source = currentSourcePath;
        final String title = currentMediaTitle;
        final boolean isAudio = audioOnlyMode;

        ProtectedMediaManager.executeSerialized(() -> {
            if (reqId != loadGeneration.get()) {
                return;
            }

            final boolean isRemote = isNetworkUrl(source);
            final boolean isContent = source.startsWith("content://");
            final File nextRawFile = (!isRemote && !isContent) ? new File(source) : null;

            if (workerActiveProtectedFile != null
                    && (nextRawFile == null || !ProtectedMediaManager.isSameTarget(appCtx, workerActiveProtectedFile, nextRawFile))) {
                ProtectedMediaManager.finishPlayback(appCtx, workerActiveProtectedFile);
                workerActiveProtectedFile = null;
                activeProtectedFile = null;
            }

            String playableUri = source;
            if (isContent) {
                File cached = copyContentUriToCache(Uri.parse(source), "media_");
                if (cached == null) {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || reqId != loadGeneration.get()) return;
                        loadingIndicator.setVisibility(View.GONE);
                        Toast.makeText(this, "Unable to read media stream", Toast.LENGTH_SHORT).show();
                    });
                    return;
                }
                playableUri = cached.getAbsolutePath();
            } else if (nextRawFile != null) {
                File prepared = ProtectedMediaManager.prepareOrResolveForPlayback(appCtx, nextRawFile);
                if (!prepared.exists()) {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || reqId != loadGeneration.get()) return;
                        loadingIndicator.setVisibility(View.GONE);
                        Toast.makeText(this, "Media file not found: " + title, Toast.LENGTH_SHORT).show();
                    });
                    return;
                }
                if (ProtectedMediaManager.isProtected(prepared)) {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || reqId != loadGeneration.get()) return;
                        loadingIndicator.setVisibility(View.GONE);
                        Toast.makeText(this, "Unable to unlock hidden media for playback", Toast.LENGTH_SHORT).show();
                    });
                    return;
                }
                workerActiveProtectedFile = prepared;
                activeProtectedFile = prepared;
                playableUri = prepared.getAbsolutePath();
                if (reqId != loadGeneration.get()) {
                    return;
                }
                if (isAudio) {
                    loadAlbumArtAsync(prepared, reqId);
                }
            }

            double resumeSec = MpvConfigStore.getResumePosition(appCtx, source);
            final String finalPlayable = playableUri;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || reqId != loadGeneration.get()) return;
                engine.loadMedia(finalPlayable, title, isAudio, resumeSec);
                if (isAudio || MpvConfigStore.isBackgroundPlayEnabled(this)) {
                    MediaPlaybackService.startOrUpdate(this, title, true);
                }
                scheduleAutoHide();
            });
        });
    }

    private void loadAlbumArtAsync(File file, long reqId) {
        AppExecutors.decode().execute(() -> {
            if (reqId != loadGeneration.get()) return;
            Bitmap art = null;
            String artist = null;
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try {
                mmr.setDataSource(file.getAbsolutePath());
                byte[] bytes = mmr.getEmbeddedPicture();
                if (bytes != null) {
                    art = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                }
                artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            } catch (Exception ignored) {
            } finally {
                try { mmr.release(); } catch (Exception ignored) {}
            }
            final Bitmap finalArt = art;
            final String finalArtist = artist;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || reqId != loadGeneration.get()) return;
                if (finalArt != null) {
                    ivAlbumArt.setImageBitmap(finalArt);
                } else {
                    ivAlbumArt.setImageResource(R.drawable.ic_audiotrack);
                }
                if (finalArtist != null && !finalArtist.isEmpty()) {
                    tvAudioSubtitle.setText(finalArtist);
                }
            });
        });
    }

    private boolean isNetworkUrl(String s) {
        return s.startsWith("http://") || s.startsWith("https://")
                || s.startsWith("rtsp://") || s.startsWith("rtmp://") || s.startsWith("mms://");
    }

    @Nullable
    private File copyContentUriToCache(Uri uri, String prefix) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            File dir = new File(getCacheDir(), "mpv_tmp");
            if (!dir.exists()) dir.mkdirs();
            String safeName = prefix + System.currentTimeMillis() + "_" + queryUriDisplayName(uri).replaceAll("[^a-zA-Z0-9._-]", "_");
            File out = new File(dir, safeName);
            try (FileOutputStream fos = new FileOutputStream(out)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = is.read(buf)) != -1) fos.write(buf, 0, n);
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private void applyAudioOnlyUi() {
        audioOnlyContainer.setVisibility(audioOnlyMode ? View.VISIBLE : View.GONE);
        surfaceView.setVisibility(audioOnlyMode ? View.INVISIBLE : View.VISIBLE);
        View btnAudio = findViewById(R.id.btn_audio_only);
        if (btnAudio != null) {
            btnAudio.setAlpha(audioOnlyMode ? 1.0f : 0.6f);
        }
    }

    private void cleanupMpvTempCache() {
        AppExecutors.io().execute(() -> {
            try {
                File dir = new File(getCacheDir(), "mpv_tmp");
                File[] files = dir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        // noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
            } catch (Exception ignored) {}
        });
    }

    private void playNext() {
        if (playlist.isEmpty()) return;
        if (repeatMode == 2) {
            engine.seekAbsolute(0);
            engine.setPaused(false);
            return;
        }
        if (shuffleEnabled && playlist.size() > 1) {
            int next;
            do { next = random.nextInt(playlist.size()); } while (next == currentIndex);
            loadTrackAtIndex(next);
            return;
        }
        if (currentIndex < playlist.size() - 1) {
            loadTrackAtIndex(currentIndex + 1);
        } else if (repeatMode == 1) {
            loadTrackAtIndex(0);
        } else {
            showOsd("End of playlist");
        }
    }

    private void playPrevious() {
        if (engine.getPositionSec() > 4.0) {
            engine.seekAbsolute(0);
            return;
        }
        if (currentIndex > 0) {
            loadTrackAtIndex(currentIndex - 1);
        } else if (repeatMode == 1 && !playlist.isEmpty()) {
            loadTrackAtIndex(playlist.size() - 1);
        } else {
            engine.seekAbsolute(0);
        }
    }

    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        controlsOverlay.setVisibility(visible ? View.VISIBLE : View.GONE);
        AppExecutors.mainHandler().removeCallbacks(hideControlsTask);
        if (visible && !audioOnlyMode && !engine.isPaused()) {
            scheduleAutoHide();
        }
    }

    private void scheduleAutoHide() {
        AppExecutors.mainHandler().removeCallbacks(hideControlsTask);
        if (!audioOnlyMode && !userSeeking) {
            AppExecutors.mainHandler().postDelayed(hideControlsTask, 4000);
        }
    }

    private void showOsd(String msg) {
        runOnUiThread(() -> {
            tvGestureOsd.setText(msg);
            tvGestureOsd.setVisibility(View.VISIBLE);
            AppExecutors.mainHandler().removeCallbacks(hideOsdTask);
            AppExecutors.mainHandler().postDelayed(hideOsdTask, 1400);
        });
    }

    private void enterImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.hide(WindowInsetsCompat.Type.systemBars());
            controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    private void enterPipIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                enterPictureInPictureMode(buildPipParams());
            } catch (Exception e) {
                Toast.makeText(this, "Picture-in-Picture unavailable", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private PictureInPictureParams buildPipParams() {
        ArrayList<RemoteAction> actions = new ArrayList<>();
        actions.add(makePipAction(R.drawable.ic_skip_previous, "Previous", PIP_PREV));
        actions.add(makePipAction(
                engine.isPaused() ? R.drawable.ic_play_arrow : R.drawable.ic_pause,
                engine.isPaused() ? "Play" : "Pause",
                PIP_PLAY_PAUSE));
        actions.add(makePipAction(R.drawable.ic_skip_next, "Next", PIP_NEXT));

        return new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(16, 9))
                .setActions(actions)
                .build();
    }

    private RemoteAction makePipAction(int iconRes, String title, int cmd) {
        Intent i = new Intent(ACTION_PIP_CONTROL).setPackage(getPackageName()).putExtra(EXTRA_PIP_CMD, cmd);
        PendingIntent pi = PendingIntent.getBroadcast(
                this, cmd, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new RemoteAction(Icon.createWithResource(this, iconRes), title, title, pi);
    }

    private void updatePipParams() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode()) {
            try {
                setPictureInPictureParams(buildPipParams());
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, @NonNull Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        controlsOverlay.setVisibility(isInPictureInPictureMode ? View.GONE : (controlsVisible ? View.VISIBLE : View.GONE));
        if (isInPictureInPictureMode) {
            btnUnlock.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (!audioOnlyMode && !engine.isPaused() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            enterPipIfSupported();
        }
    }

    private void saveCurrentResumePosition() {
        if (currentSourcePath != null && engine.getDurationSec() > 5.0
                && !currentSourcePath.startsWith("http://127.0.0.1:")) {
            MpvConfigStore.saveResumePosition(
                    this, currentSourcePath, currentMediaTitle,
                    engine.getPositionSec(), engine.getDurationSec(), audioOnlyMode);
        }
    }

    // --- SurfaceHolder.Callback ---

    @Override
    public void surfaceCreated(@NonNull SurfaceHolder holder) {
        engine.attachSurface(holder);
        engine.setSurfaceSize(surfaceView.getWidth(), surfaceView.getHeight());
    }

    @Override
    public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
        engine.setSurfaceSize(width, height);
    }

    @Override
    public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
        engine.detachSurface();
    }

    // --- MpvEngine.Listener ---

    @Override
    public void onTimePositionChanged(double positionSec) {
        runOnUiThread(() -> {
            if (userSeeking) return;
            double dur = engine.getDurationSec();
            updateTimeLabels(positionSec, dur);
            if (dur > 0) {
                seekBar.setProgress((int) Math.round((positionSec / dur) * 1000.0));
            }
        });
    }

    @Override
    public void onDurationChanged(double durationSec) {
        runOnUiThread(() -> updateTimeLabels(engine.getPositionSec(), durationSec));
    }

    private void updateTimeLabels(double pos, double dur) {
        tvPosition.setText(MpvPlayerDialogs.formatTime(pos));
        if (showRemainingTime && dur > 0) {
            tvDuration.setText("-" + MpvPlayerDialogs.formatTime(Math.max(0, dur - pos)));
        } else {
            tvDuration.setText(MpvPlayerDialogs.formatTime(dur));
        }
    }

    @Override
    public void onPausedChanged(boolean paused) {
        runOnUiThread(() -> {
            btnPlayPause.setImageResource(paused ? R.drawable.ic_play_arrow : R.drawable.ic_pause);
            updatePipParams();
            if (audioOnlyMode || MpvConfigStore.isBackgroundPlayEnabled(this)) {
                MediaPlaybackService.startOrUpdate(this, currentMediaTitle, !paused);
            }
        });
    }

    @Override
    public void onBufferingChanged(boolean buffering) {
        runOnUiThread(() -> loadingIndicator.setVisibility(buffering ? View.VISIBLE : View.GONE));
    }

    @Override
    public void onFileLoaded() {
        runOnUiThread(() -> loadingIndicator.setVisibility(View.GONE));
    }

    @Override
    public void onEndOfFile() {
        runOnUiThread(this::playNext);
    }

    @Override
    public void onError(String message) {
        runOnUiThread(() -> {
            loadingIndicator.setVisibility(View.GONE);
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

    // --- MpvPlayerDialogs.Callbacks ---

    @Override
    public void onRequestExternalSubtitle() {
        externalSubLauncher.launch(new String[]{"*/*"});
    }

    @Override
    public void onSpeedChanged(double speed) {
        btnSpeed.setText(String.format(Locale.US, "%.2gx", speed));
        showOsd("Speed: " + String.format(Locale.US, "%.2gx", speed));
    }

    @Override
    public void onSelectPlaylistIndex(int index) {
        loadTrackAtIndex(index);
    }

    @Override
    public void onToggleRepeatMode() {
        repeatMode = (repeatMode + 1) % REPEAT_LABELS.length;
        showOsd("Repeat: " + REPEAT_LABELS[repeatMode]);
    }

    @Override
    public void onToggleShuffle() {
        shuffleEnabled = !shuffleEnabled;
        showOsd("Shuffle: " + (shuffleEnabled ? "ON" : "OFF"));
    }

    @Override
    public void onSetSleepTimerMinutes(int minutes) {
        AppExecutors.mainHandler().removeCallbacks(sleepTimerTask);
        if (minutes <= 0) {
            showOsd("Sleep timer off");
        } else {
            AppExecutors.mainHandler().postDelayed(sleepTimerTask, minutes * 60_000L);
            showOsd("Sleep timer: " + minutes + " min");
        }
    }

    @Override
    public void onFrameStep(boolean forward) {
        engine.frameStep(forward);
        showOsd(forward ? "Frame +1" : "Frame -1");
    }

    @Override
    public void onTakeScreenshot() {
        File dir = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), "AmarokScreenshots");
        if (!dir.exists()) dir.mkdirs();
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File dest = new File(dir, "mpvex_" + ts + ".png");
        boolean ok = engine.takeScreenshot(dest);
        showOsd(ok ? "Screenshot saved: " + dest.getName() : "Screenshot requires libmpv");
    }

    @Override
    public void onToggleStats() {
        engine.toggleStatsOverlay();
    }

    @Override
    public void onOpenExternalPlayer() {
        if (currentSourcePath == null || isNetworkUrl(currentSourcePath)) {
            Toast.makeText(this, "External open available for local files", Toast.LENGTH_SHORT).show();
            return;
        }
        File target = activeProtectedFile != null ? activeProtectedFile : new File(currentSourcePath);
        FileTreeHelper.openFileWithNativeChooser(this, target, audioOnlyMode ? "audio/*" : "video/*");
    }

    @Override
    public void onShowOsd(String text) {
        showOsd(text);
    }

    @Override
    public String getRepeatModeLabel() {
        return REPEAT_LABELS[repeatMode];
    }

    @Override
    public boolean isShuffleEnabled() {
        return shuffleEnabled;
    }

    // --- Lifecycle ---

    @Override
    protected void onStart() {
        super.onStart();
        keepingBackgroundService = false;
    }

    @Override
    protected void onStop() {
        super.onStop();
        saveCurrentResumePosition();
        boolean inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode();
        if (!inPip && !isChangingConfigurations()) {
            if (!isFinishing() && (audioOnlyMode || MpvConfigStore.isBackgroundPlayEnabled(this)) && !engine.isPaused()) {
                keepingBackgroundService = true;
                MediaPlaybackService.startOrUpdate(this, currentMediaTitle, true);
            } else {
                keepingBackgroundService = false;
                engine.setPaused(true);
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        AppExecutors.mainHandler().removeCallbacks(hideControlsTask);
        AppExecutors.mainHandler().removeCallbacks(hideOsdTask);
        AppExecutors.mainHandler().removeCallbacks(sleepTimerTask);
        engine.removeListener(this);
        try { unregisterReceiver(pipActionReceiver); } catch (Exception ignored) {}

        if (!isChangingConfigurations() && (isFinishing() || !keepingBackgroundService)) {
            loadGeneration.incrementAndGet();
            engine.stopPlayback();
            MediaPlaybackService.setTransportDelegate(null);
            MediaPlaybackService.stop(this);
            cleanupMpvTempCache();
            final Context appCtx = getApplicationContext();
            final boolean shouldReleaseLease = hasProtectedLease;
            hasProtectedLease = false;
            ProtectedMediaManager.executeSerialized(() -> {
                if (workerActiveProtectedFile != null) {
                    ProtectedMediaManager.finishPlayback(appCtx, workerActiveProtectedFile);
                    workerActiveProtectedFile = null;
                    activeProtectedFile = null;
                }
                if (shouldReleaseLease) {
                    ProtectedMediaManager.releaseLease();
                }
            });
        }
    }
}
