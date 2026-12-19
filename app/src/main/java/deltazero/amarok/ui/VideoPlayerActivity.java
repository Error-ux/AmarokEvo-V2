package deltazero.amarok.ui;

import android.content.Context;
import android.os.Bundle;

import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;

import deltazero.amarok.AmarokActivity;
import deltazero.amarok.mpvex.MpvPlayerActivity;
import deltazero.amarok.utils.FileTreeHelper;

/**
 * Compatibility facade preserving all legacy VideoPlayerActivity entry points while delegating
 * playback to the embedded mpvEx (libmpv) media engine.
 */
public class VideoPlayerActivity extends AmarokActivity {

    public static final String EXTRA_VIDEO_PATH = MpvPlayerActivity.EXTRA_PLAYLIST;
    public static final String EXTRA_VIDEO_TITLE = MpvPlayerActivity.EXTRA_PLAYLIST_TITLES;
    public static final String EXTRA_PLAYLIST = MpvPlayerActivity.EXTRA_PLAYLIST;
    public static final String EXTRA_PLAYLIST_TITLES = MpvPlayerActivity.EXTRA_PLAYLIST_TITLES;
    public static final String EXTRA_CURRENT_INDEX = MpvPlayerActivity.EXTRA_CURRENT_INDEX;

    public static void start(Context context, String videoPath, String videoTitle) {
        MpvPlayerActivity.startSingle(context, videoPath, videoTitle, false);
    }

    public static void start(Context context, ArrayList<String> videoPaths, int startIndex) {
        start(context, videoPaths, startIndex, false);
    }

    public static void start(Context context, ArrayList<String> videoPaths, int startIndex, boolean audioOnly) {
        ArrayList<String> titles = new ArrayList<>();
        for (String p : videoPaths) {
            titles.add(FileTreeHelper.getDecodedItemName(new File(p)));
        }
        MpvPlayerActivity.start(context, videoPaths, titles, startIndex, audioOnly);
    }

    public static void start(Context context, ArrayList<String> videoPaths, ArrayList<String> videoTitles, int startIndex) {
        MpvPlayerActivity.start(context, videoPaths, videoTitles, startIndex, false);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ArrayList<String> list = getIntent().getStringArrayListExtra(EXTRA_PLAYLIST);
        ArrayList<String> titles = getIntent().getStringArrayListExtra(EXTRA_PLAYLIST_TITLES);
        int idx = getIntent().getIntExtra(EXTRA_CURRENT_INDEX, 0);
        boolean audioOnly = getIntent().getBooleanExtra(MpvPlayerActivity.EXTRA_AUDIO_ONLY, false);
        if (list != null && !list.isEmpty()) {
            MpvPlayerActivity.start(this, list, titles, idx, audioOnly);
        }
        finish();
    }
}
