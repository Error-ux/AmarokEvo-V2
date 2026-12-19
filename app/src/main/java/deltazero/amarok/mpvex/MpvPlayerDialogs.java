package deltazero.amarok.mpvex;

import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Modular Material 3 sheets and dialogs for MpvPlayerActivity:
 * Audio/Subtitle tracks + sync, Speed/Pitch, Video/Audio Equalizer & Shaders,
 * Chapters, Playlist Queue (with Repeat/Shuffle), Sleep Timer, and custom mpv.conf editor.
 */
final class MpvPlayerDialogs {

    interface Callbacks {
        void onRequestExternalSubtitle();
        void onSpeedChanged(double speed);
        void onSelectPlaylistIndex(int index);
        void onToggleRepeatMode();
        void onToggleShuffle();
        void onSetSleepTimerMinutes(int minutes);
        void onFrameStep(boolean forward);
        void onTakeScreenshot();
        void onToggleStats();
        void onOpenExternalPlayer();
        void onShowOsd(String text);
        String getRepeatModeLabel();
        boolean isShuffleEnabled();
    }

    private MpvPlayerDialogs() {}

    static void showAudioTracksDialog(@NonNull Context ctx, @NonNull MpvEngine engine, @NonNull Callbacks cb) {
        List<MpvEngine.TrackInfo> tracks = engine.getTracks("audio");
        List<String> labels = new ArrayList<>();
        List<Integer> ids = new ArrayList<>();
        labels.add("Disable Audio");
        ids.add(0);
        int checked = 0;
        for (MpvEngine.TrackInfo t : tracks) {
            labels.add(t.displayLabel());
            ids.add(t.id);
            if (t.selected) checked = labels.size() - 1;
        }
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Audio Track & Sync")
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (d, which) -> {
                    engine.setAudioTrack(ids.get(which));
                    cb.onShowOsd("Audio: " + labels.get(which));
                    d.dismiss();
                })
                .setNeutralButton("Audio Delay…", (d, w) -> showDelayDialog(ctx, "Audio Delay (ms)",
                        (int) Math.round(engine.getAudioDelaySec() * 1000.0),
                        ms -> {
                            engine.setAudioDelaySec(ms / 1000.0);
                            cb.onShowOsd("Audio delay: " + ms + " ms");
                        }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    static void showSubtitleDialog(@NonNull Context ctx, @NonNull MpvEngine engine, @NonNull Callbacks cb) {
        List<MpvEngine.TrackInfo> tracks = engine.getTracks("sub");
        List<String> labels = new ArrayList<>();
        List<Integer> ids = new ArrayList<>();
        labels.add("Off");
        ids.add(0);
        int checked = 0;
        for (MpvEngine.TrackInfo t : tracks) {
            labels.add(t.displayLabel());
            ids.add(t.id);
            if (t.selected) checked = labels.size() - 1;
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Subtitles (ASS / SSA / SRT / VTT)")
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (d, which) -> {
                    engine.setSubtitleTrack(ids.get(which));
                    cb.onShowOsd("Subtitle: " + labels.get(which));
                    d.dismiss();
                })
                .setPositiveButton("Load External…", (d, w) -> cb.onRequestExternalSubtitle())
                .setNeutralButton("Sync & Style…", (d, w) -> showSubtitleStyleDialog(ctx, engine, cb))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void showSubtitleStyleDialog(Context ctx, MpvEngine engine, Callbacks cb) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 16);

        int initDelayMs = (int) Math.round(engine.getSubDelaySec() * 1000.0);
        TextView tvDelay = new TextView(ctx);
        tvDelay.setText("Subtitle Delay: " + initDelayMs + " ms");
        SeekBar sbDelay = new SeekBar(ctx);
        sbDelay.setMax(200); // -5000ms .. +5000ms in 50ms steps
        sbDelay.setProgress(Math.max(0, Math.min(200, (initDelayMs + 5000) / 50)));
        sbDelay.setOnSeekBarChangeListener(simpleSeek(p -> {
            int ms = (p - 100) * 50;
            tvDelay.setText("Subtitle Delay: " + ms + " ms");
            engine.setSubDelaySec(ms / 1000.0);
        }));

        int initSize = MpvConfigStore.getSubFontSize(ctx);
        TextView tvSize = new TextView(ctx);
        tvSize.setText("Subtitle Font Size: " + initSize);
        tvSize.setPadding(0, 24, 0, 0);
        SeekBar sbSize = new SeekBar(ctx);
        sbSize.setMax(76); // 20..96
        sbSize.setProgress(Math.max(0, Math.min(76, initSize - 20)));
        sbSize.setOnSeekBarChangeListener(simpleSeek(p -> {
            int sz = p + 20;
            tvSize.setText("Subtitle Font Size: " + sz);
            MpvConfigStore.setSubFontSize(ctx, sz);
            engine.setSubFontSize(sz);
        }));

        box.addView(tvDelay);
        box.addView(sbDelay);
        box.addView(tvSize);
        box.addView(sbSize);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Subtitle Sync & Appearance")
                .setView(box)
                .setNeutralButton("Secondary Sub…", (d, w) -> showSecondarySubDialog(ctx, engine, cb))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static void showSecondarySubDialog(Context ctx, MpvEngine engine, Callbacks cb) {
        List<MpvEngine.TrackInfo> tracks = engine.getTracks("sub");
        List<String> labels = new ArrayList<>();
        List<Integer> ids = new ArrayList<>();
        labels.add("None");
        ids.add(0);
        for (MpvEngine.TrackInfo t : tracks) {
            labels.add(t.displayLabel());
            ids.add(t.id);
        }
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Secondary Subtitle Track")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    engine.setSecondarySubtitleTrack(ids.get(which));
                    cb.onShowOsd("Secondary sub: " + labels.get(which));
                })
                .show();
    }

    static void showSpeedDialog(@NonNull Context ctx, @NonNull MpvEngine engine, @NonNull Callbacks cb) {
        double[] presets = {0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0, 4.0};
        String[] labels = new String[presets.length];
        double cur = engine.getSpeed();
        int checked = 3;
        for (int i = 0; i < presets.length; i++) {
            labels[i] = String.format(Locale.US, "%.2gx", presets[i]);
            if (Math.abs(presets[i] - cur) < 0.05) checked = i;
        }
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Playback Speed")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    engine.setSpeed(presets[which]);
                    cb.onSpeedChanged(presets[which]);
                    d.dismiss();
                })
                .setNeutralButton(
                        MpvConfigStore.isAudioPitchCorrection(ctx) ? "Pitch Lock: ON" : "Pitch Lock: OFF",
                        (d, w) -> {
                            boolean next = !MpvConfigStore.isAudioPitchCorrection(ctx);
                            MpvConfigStore.setAudioPitchCorrection(ctx, next);
                            engine.setAudioPitchCorrection(next);
                            cb.onShowOsd("Audio pitch correction: " + (next ? "ON" : "OFF"));
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    static void showEqualizerAndShadersDialog(@NonNull Context ctx, @NonNull MpvEngine engine, @NonNull Callbacks cb) {
        ScrollView sv = new ScrollView(ctx);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 16);
        sv.addView(box);

        addFilterSlider(ctx, box, "Brightness", "brightness", engine);
        addFilterSlider(ctx, box, "Contrast", "contrast", engine);
        addFilterSlider(ctx, box, "Saturation", "saturation", engine);
        addFilterSlider(ctx, box, "Gamma", "gamma", engine);
        addFilterSlider(ctx, box, "Hue", "hue", engine);

        final int[] eqState = {0, 0};
        TextView tvBass = new TextView(ctx);
        tvBass.setText("Audio Bass Boost: 0 dB");
        tvBass.setPadding(0, 20, 0, 0);
        SeekBar sbBass = new SeekBar(ctx);
        sbBass.setMax(24);
        sbBass.setProgress(12);
        sbBass.setOnSeekBarChangeListener(simpleSeek(p -> {
            eqState[0] = p - 12;
            tvBass.setText("Audio Bass Boost: " + eqState[0] + " dB");
            engine.setAudioEqualizer(eqState[0], eqState[1]);
        }));
        box.addView(tvBass);
        box.addView(sbBass);

        TextView tvTreble = new TextView(ctx);
        tvTreble.setText("Audio Treble Boost: 0 dB");
        tvTreble.setPadding(0, 12, 0, 0);
        SeekBar sbTreble = new SeekBar(ctx);
        sbTreble.setMax(24);
        sbTreble.setProgress(12);
        sbTreble.setOnSeekBarChangeListener(simpleSeek(p -> {
            eqState[1] = p - 12;
            tvTreble.setText("Audio Treble Boost: " + eqState[1] + " dB");
            engine.setAudioEqualizer(eqState[0], eqState[1]);
        }));
        box.addView(tvTreble);
        box.addView(sbTreble);

        CheckBox cbDeband = new CheckBox(ctx);
        cbDeband.setText("Debanding Shader (reduce color banding)");
        cbDeband.setChecked(MpvConfigStore.isDebandEnabled(ctx));
        cbDeband.setOnCheckedChangeListener((b, checked) -> {
            MpvConfigStore.setDebandEnabled(ctx, checked);
            engine.setDeband(checked);
        });
        box.addView(cbDeband);

        CheckBox cbInterp = new CheckBox(ctx);
        cbInterp.setText("Temporal Interpolation (smooth frame pacing)");
        cbInterp.setChecked(MpvConfigStore.isInterpolationEnabled(ctx));
        cbInterp.setOnCheckedChangeListener((b, checked) -> {
            MpvConfigStore.setInterpolationEnabled(ctx, checked);
            engine.setInterpolation(checked);
        });
        box.addView(cbInterp);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Video & Audio Equalizer / Shaders")
                .setView(sv)
                .setNeutralButton("Reset All", (d, w) -> {
                    for (String p : new String[]{"brightness", "contrast", "saturation", "gamma", "hue"}) {
                        engine.setVideoFilter(p, 0);
                    }
                    engine.setAudioEqualizer(0, 0);
                    cb.onShowOsd("Video & Audio EQ reset");
                })
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static void addFilterSlider(Context ctx, LinearLayout parent, String label, String prop, MpvEngine engine) {
        int val = engine.getVideoFilter(prop);
        TextView tv = new TextView(ctx);
        tv.setText(label + ": " + val);
        tv.setPadding(0, 12, 0, 0);
        SeekBar sb = new SeekBar(ctx);
        sb.setMax(200);
        sb.setProgress(val + 100);
        sb.setOnSeekBarChangeListener(simpleSeek(p -> {
            int v = p - 100;
            tv.setText(label + ": " + v);
            engine.setVideoFilter(prop, v);
        }));
        parent.addView(tv);
        parent.addView(sb);
    }

    static void showChaptersDialog(@NonNull Context ctx, @NonNull MpvEngine engine, @NonNull Callbacks cb) {
        List<MpvEngine.ChapterInfo> chapters = engine.getChapters();
        if (chapters.isEmpty()) {
            Toast.makeText(ctx, "No chapters found in this media", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = new String[chapters.size()];
        for (int i = 0; i < chapters.size(); i++) {
            MpvEngine.ChapterInfo c = chapters.get(i);
            items[i] = formatTime(c.timeSec) + "  •  " + c.title;
        }
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Chapters")
                .setItems(items, (d, which) -> {
                    MpvEngine.ChapterInfo c = chapters.get(which);
                    engine.seekAbsolute(c.timeSec);
                    cb.onShowOsd("Chapter: " + c.title);
                })
                .show();
    }

    static void showPlaylistDialog(
            @NonNull Context ctx,
            @NonNull List<String> titles,
            int currentIndex,
            @NonNull Callbacks cb
    ) {
        String[] items = new String[titles.size()];
        for (int i = 0; i < titles.size(); i++) {
            items[i] = (i == currentIndex ? "▶ " : "") + (i + 1) + ". " + titles.get(i);
        }
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Playlist Queue (" + titles.size() + ")")
                .setSingleChoiceItems(items, currentIndex, (d, which) -> {
                    cb.onSelectPlaylistIndex(which);
                    d.dismiss();
                })
                .setNeutralButton("Repeat: " + cb.getRepeatModeLabel(), (d, w) -> cb.onToggleRepeatMode())
                .setPositiveButton("Shuffle: " + (cb.isShuffleEnabled() ? "ON" : "OFF"), (d, w) -> cb.onToggleShuffle())
                .show();
    }

    static void showMoreToolsDialog(@NonNull Context ctx, @NonNull MpvEngine engine, @NonNull Callbacks cb) {
        String[] actions = {
                "Frame Step Forward (+1 frame)",
                "Frame Step Backward (-1 frame)",
                "Take Screenshot (with subtitles)",
                "Toggle Stats for Nerds OSD",
                "Sleep Timer",
                "Background Playback: " + (MpvConfigStore.isBackgroundPlayEnabled(ctx) ? "ON" : "OFF"),
                "Double-Tap Seek: " + MpvConfigStore.getDoubleTapSeekSeconds(ctx) + "s",
                "Edit Custom mpv.conf",
                "Open in External Player"
        };
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("mpvEx Tools & Settings")
                .setItems(actions, (d, which) -> {
                    switch (which) {
                        case 0 -> cb.onFrameStep(true);
                        case 1 -> cb.onFrameStep(false);
                        case 2 -> cb.onTakeScreenshot();
                        case 3 -> cb.onToggleStats();
                        case 4 -> showSleepTimerDialog(ctx, cb);
                        case 5 -> {
                            boolean next = !MpvConfigStore.isBackgroundPlayEnabled(ctx);
                            MpvConfigStore.setBackgroundPlayEnabled(ctx, next);
                            cb.onShowOsd("Background play: " + (next ? "ON" : "OFF"));
                        }
                        case 6 -> showDoubleTapSeekDialog(ctx, cb);
                        case 7 -> showMpvConfEditor(ctx, engine, cb);
                        case 8 -> cb.onOpenExternalPlayer();
                    }
                })
                .show();
    }

    private static void showSleepTimerDialog(Context ctx, Callbacks cb) {
        String[] labels = {"Off", "15 minutes", "30 minutes", "45 minutes", "60 minutes", "90 minutes"};
        int[] mins = {0, 15, 30, 45, 60, 90};
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Sleep Timer")
                .setItems(labels, (d, which) -> cb.onSetSleepTimerMinutes(mins[which]))
                .show();
    }

    private static void showDoubleTapSeekDialog(Context ctx, Callbacks cb) {
        String[] labels = {"5 seconds", "10 seconds", "15 seconds", "30 seconds"};
        int[] vals = {5, 10, 15, 30};
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Double-Tap Seek Interval")
                .setItems(labels, (d, which) -> {
                    MpvConfigStore.setDoubleTapSeekSeconds(ctx, vals[which]);
                    cb.onShowOsd("Double-tap seek: ±" + vals[which] + "s");
                })
                .show();
    }

    static void showMpvConfEditor(@NonNull Context ctx, @NonNull MpvEngine engine, @NonNull Callbacks cb) {
        EditText et = new EditText(ctx);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setGravity(Gravity.TOP | Gravity.START);
        et.setMinLines(8);
        et.setPadding(40, 24, 40, 24);
        et.setText(MpvConfigStore.getCustomMpvConf(ctx));
        et.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Custom mpv.conf")
                .setView(et)
                .setPositiveButton("Save & Apply", (d, w) -> {
                    String conf = et.getText().toString();
                    MpvConfigStore.setCustomMpvConf(ctx, conf);
                    engine.applyCustomConfOptions(conf, false);
                    cb.onShowOsd("mpv.conf applied");
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private interface IntConsumer { void accept(int value); }

    private static void showDelayDialog(Context ctx, String title, int initMs, IntConsumer onChange) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 16);
        TextView tv = new TextView(ctx);
        tv.setText(initMs + " ms");
        SeekBar sb = new SeekBar(ctx);
        sb.setMax(200);
        sb.setProgress(Math.max(0, Math.min(200, (initMs + 5000) / 50)));
        sb.setOnSeekBarChangeListener(simpleSeek(p -> {
            int ms = (p - 100) * 50;
            tv.setText(ms + " ms");
            onChange.accept(ms);
        }));
        box.addView(tv);
        box.addView(sb);
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setView(box)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static SeekBar.OnSeekBarChangeListener simpleSeek(IntConsumer onProgress) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) onProgress.accept(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        };
    }

    static String formatTime(double totalSeconds) {
        long sec = Math.max(0, Math.round(totalSeconds));
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        long s = sec % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }
}
