package deltazero.amarok.mpvex;

import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.IBinder;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.media.app.NotificationCompat.MediaStyle;

import deltazero.amarok.R;

/**
 * Foreground MediaSession service powering mpvEx background playback and audio-only mode
 * with lockscreen controls, audio focus handling, and headphone-disconnect pause.
 */
public class MediaPlaybackService extends Service {
    private static final String TAG = "MediaPlaybackService";
    private static final String CHANNEL_ID = "AMAROK_MPVEX_MEDIA";
    private static final int NOTIFICATION_ID = 3088;

    public static final String ACTION_PLAY_PAUSE = "deltazero.amarok.mpvex.PLAY_PAUSE";
    public static final String ACTION_NEXT = "deltazero.amarok.mpvex.NEXT";
    public static final String ACTION_PREV = "deltazero.amarok.mpvex.PREV";
    public static final String ACTION_STOP = "deltazero.amarok.mpvex.STOP";
    public static final String EXTRA_TITLE = "extra_title";
    public static final String EXTRA_IS_PLAYING = "extra_is_playing";

    public interface TransportDelegate {
        void onNextTrack();
        void onPreviousTrack();
        void onStopRequested();
    }

    private static volatile TransportDelegate transportDelegate;

    private MediaSessionCompat mediaSession;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private String currentTitle = "Amarok mpvEx";
    private boolean isPlaying = true;

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                MpvEngine.getInstance().setPaused(true);
                isPlaying = false;
                updateNotification();
            }
        }
    };

    private final AudioManager.OnAudioFocusChangeListener focusListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            MpvEngine.getInstance().setPaused(true);
            isPlaying = false;
            updateNotification();
        } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            MpvEngine.getInstance().setVolumePercent(30);
        } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
            MpvEngine.getInstance().setVolumePercent(100);
        }
    };

    public static void setTransportDelegate(@Nullable TransportDelegate delegate) {
        transportDelegate = delegate;
    }

    public static void startOrUpdate(Context context, String title, boolean playing) {
        Intent intent = new Intent(context.getApplicationContext(), MediaPlaybackService.class);
        intent.putExtra(EXTRA_TITLE, title);
        intent.putExtra(EXTRA_IS_PLAYING, playing);
        try {
            context.getApplicationContext().startForegroundService(intent);
        } catch (Exception e) {
            Log.w(TAG, "Unable to start MediaPlaybackService", e);
        }
    }

    public static void stop(Context context) {
        try {
            context.getApplicationContext().stopService(
                    new Intent(context.getApplicationContext(), MediaPlaybackService.class));
        } catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);

        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "mpvEx Media Playback",
                    NotificationManager.IMPORTANCE_LOW
            );
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }

        mediaSession = new MediaSessionCompat(this, "AmarokMpvExSession");
        mediaSession.setCallback(new MediaSessionCompat.Callback() {
            @Override
            public void onPlay() {
                requestAudioFocus();
                MpvEngine.getInstance().setPaused(false);
                isPlaying = true;
                updateNotification();
            }

            @Override
            public void onPause() {
                MpvEngine.getInstance().setPaused(true);
                isPlaying = false;
                updateNotification();
            }

            @Override
            public void onSkipToNext() {
                if (transportDelegate != null) transportDelegate.onNextTrack();
            }

            @Override
            public void onSkipToPrevious() {
                if (transportDelegate != null) transportDelegate.onPreviousTrack();
            }

            @Override
            public void onStop() {
                handleStop();
            }
        });
        mediaSession.setActive(true);

        ContextCompat.registerReceiver(
                this,
                noisyReceiver,
                new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
        );
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            if (ACTION_PLAY_PAUSE.equals(action)) {
                MpvEngine.getInstance().togglePause();
                isPlaying = !MpvEngine.getInstance().isPaused();
            } else if (ACTION_NEXT.equals(action)) {
                if (transportDelegate != null) transportDelegate.onNextTrack();
                String engTitle = MpvEngine.getInstance().getCurrentMediaTitle();
                if (engTitle != null && !engTitle.isEmpty()) currentTitle = engTitle;
            } else if (ACTION_PREV.equals(action)) {
                if (transportDelegate != null) transportDelegate.onPreviousTrack();
                String engTitle = MpvEngine.getInstance().getCurrentMediaTitle();
                if (engTitle != null && !engTitle.isEmpty()) currentTitle = engTitle;
            } else if (ACTION_STOP.equals(action)) {
                handleStop();
                return START_NOT_STICKY;
            } else {
                String t = intent.getStringExtra(EXTRA_TITLE);
                if (t != null && !t.isEmpty()) currentTitle = t;
                isPlaying = intent.getBooleanExtra(EXTRA_IS_PLAYING, !MpvEngine.getInstance().isPaused());
                if (isPlaying) requestAudioFocus();
            }
        }

        try {
            Notification notification = buildNotification();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to enter foreground for MediaPlaybackService", e);
        }
        updateMediaSessionState();
        return START_NOT_STICKY;
    }

    private void handleStop() {
        MpvEngine.getInstance().stopPlayback();
        TransportDelegate delegate = transportDelegate;
        if (delegate != null) {
            delegate.onStopRequested();
        } else {
            deltazero.amarok.utils.ProtectedMediaManager.restoreAllAsync(getApplicationContext(), true);
        }
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (Exception ignored) {}
        stopSelf();
    }

    private void requestAudioFocus() {
        if (audioManager == null) return;
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build();
        focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(focusListener)
                .build();
        audioManager.requestAudioFocus(focusRequest);
    }

    private void updateNotification() {
        updateMediaSessionState();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification());
        }
    }

    private void updateMediaSessionState() {
        if (mediaSession == null) return;
        mediaSession.setMetadata(new MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, currentTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "Amarok mpvEx")
                .build());
        int state = isPlaying ? PlaybackStateCompat.STATE_PLAYING : PlaybackStateCompat.STATE_PAUSED;
        mediaSession.setPlaybackState(new PlaybackStateCompat.Builder()
                .setActions(PlaybackStateCompat.ACTION_PLAY
                        | PlaybackStateCompat.ACTION_PAUSE
                        | PlaybackStateCompat.ACTION_PLAY_PAUSE
                        | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                        | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                        | PlaybackStateCompat.ACTION_STOP)
                .setState(state, (long) (MpvEngine.getInstance().getPositionSec() * 1000L), 1.0f)
                .build());
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MpvPlayerActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        PendingIntent contentPi = PendingIntent.getActivity(
                this, 10, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent prevPi = serviceActionPi(ACTION_PREV, 11);
        PendingIntent playPausePi = serviceActionPi(ACTION_PLAY_PAUSE, 12);
        PendingIntent nextPi = serviceActionPi(ACTION_NEXT, 13);
        PendingIntent stopPi = serviceActionPi(ACTION_STOP, 14);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_movie)
                .setContentTitle(currentTitle)
                .setContentText(isPlaying ? "Playing in background (mpvEx)" : "Paused")
                .setContentIntent(contentPi)
                .setOngoing(isPlaying)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .addAction(android.R.drawable.ic_media_previous, "Previous", prevPi)
                .addAction(isPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        isPlaying ? "Pause" : "Play", playPausePi)
                .addAction(android.R.drawable.ic_media_next, "Next", nextPi)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPi)
                .setStyle(new MediaStyle()
                        .setMediaSession(mediaSession.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    private PendingIntent serviceActionPi(String action, int reqCode) {
        Intent i = new Intent(this, MediaPlaybackService.class);
        i.setAction(action);
        return PendingIntent.getService(
                this, reqCode, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onDestroy() {
        try {
            unregisterReceiver(noisyReceiver);
        } catch (Exception ignored) {}
        if (audioManager != null && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
        if (mediaSession != null) {
            mediaSession.setActive(false);
            mediaSession.release();
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
