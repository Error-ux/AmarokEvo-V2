package deltazero.amarok.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.CircularProgressIndicator;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

import deltazero.amarok.AmarokActivity;
import deltazero.amarok.R;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.ProtectedMediaManager;

public class TextViewerActivity extends AmarokActivity {

    private static final String TAG = "TextViewerActivity";
    public static final String EXTRA_TEXT_LIST = "extra_text_list";
    public static final String EXTRA_CURRENT_INDEX = "extra_current_index";
    private static final int MAX_READ_BYTES = 1024 * 1024; // 1 MB limit

    private MaterialToolbar toolbar;
    private View searchBar;
    private EditText etSearch;
    private TextView tvSearchCount;
    private NestedScrollView scrollView;
    private TextView textContentView;
    private HorizontalScrollView horizontalScrollView;
    private CircularProgressIndicator loadingIndicator;
    private MaterialButton btnPrev, btnNext;
    private TextView tvCounter;

    private ArrayList<String> textList = new ArrayList<>();
    private final List<Integer> matchOffsets = new ArrayList<>();
    private int currentMatchIndex = -1;
    private int currentIndex = 0;
    private boolean isWordWrap = false;
    private boolean isMonospace = true;
    private boolean showLineNumbers = false;
    private float fontSizeSp = 13f;
    private String rawContent = "";
    private String renderedContent = "";
    private final AtomicLong loadGeneration = new AtomicLong(0);
    private File workerActivePlaybackFile = null;
    private volatile File activePlaybackFile = null;

    public static final String EXTRA_PLAYLIST_TOKEN = "extra_playlist_token";

    public static void start(@NonNull Context context, @NonNull ArrayList<String> texts, int startIndex) {
        Intent intent = new Intent(context, TextViewerActivity.class);
        if (texts.size() > FileTreeHelper.INTENT_PLAYLIST_THRESHOLD) {
            intent.putExtra(EXTRA_PLAYLIST_TOKEN, FileTreeHelper.stashPlaylist(texts, null));
        } else {
            intent.putStringArrayListExtra(EXTRA_TEXT_LIST, texts);
        }
        intent.putExtra(EXTRA_CURRENT_INDEX, startIndex);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_text_viewer);
        applyEdgeToEdgeInsets(findViewById(R.id.text_root));

        toolbar = findViewById(R.id.text_toolbar);
        searchBar = findViewById(R.id.text_search_bar);
        etSearch = findViewById(R.id.et_text_search);
        tvSearchCount = findViewById(R.id.tv_search_count);
        scrollView = findViewById(R.id.text_scroll_view);
        textContentView = findViewById(R.id.text_content_view);
        horizontalScrollView = findViewById(R.id.text_horizontal_scroll);
        loadingIndicator = findViewById(R.id.text_loading);
        btnPrev = findViewById(R.id.text_btn_prev);
        btnNext = findViewById(R.id.text_btn_next);
        tvCounter = findViewById(R.id.text_tv_counter);

        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.inflateMenu(R.menu.menu_text_viewer);
        toolbar.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.menu_text_search) {
                toggleSearchBar();
                return true;
            } else if (id == R.id.menu_text_line_numbers) {
                showLineNumbers = !showLineNumbers;
                renderDisplayContent();
                return true;
            } else if (id == R.id.menu_text_zoom_in) {
                adjustFontSize(2f);
                return true;
            } else if (id == R.id.menu_text_zoom_out) {
                adjustFontSize(-2f);
                return true;
            } else if (id == R.id.menu_text_wrap) {
                toggleWordWrap();
                return true;
            } else if (id == R.id.menu_text_font) {
                toggleFont();
                return true;
            } else if (id == R.id.menu_text_copy) {
                copyTextToClipboard();
                return true;
            } else if (id == R.id.menu_text_share) {
                shareCurrentFile();
                return true;
            } else if (id == R.id.menu_text_external) {
                openCurrentInExternal();
                return true;
            }
            return false;
        });

        findViewById(R.id.btn_search_next).setOnClickListener(v -> jumpToNextMatch());
        findViewById(R.id.btn_search_close).setOnClickListener(v -> {
            etSearch.setText("");
            searchBar.setVisibility(View.GONE);
            renderDisplayContent();
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                performSearch(s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        String token = getIntent().getStringExtra(EXTRA_PLAYLIST_TOKEN);
        FileTreeHelper.PlaylistPayload payload = FileTreeHelper.consumePlaylist(token);
        ArrayList<String> list = payload != null ? payload.paths() : getIntent().getStringArrayListExtra(EXTRA_TEXT_LIST);
        if (list != null && !list.isEmpty()) {
            textList = list;
        }
        currentIndex = getIntent().getIntExtra(EXTRA_CURRENT_INDEX, 0);
        if (currentIndex < 0 || currentIndex >= textList.size()) {
            currentIndex = 0;
        }

        btnPrev.setOnClickListener(v -> showPrevious());
        btnNext.setOnClickListener(v -> showNext());

        loadCurrentTextFile();
    }

    private void toggleSearchBar() {
        boolean show = searchBar.getVisibility() != View.VISIBLE;
        searchBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            etSearch.requestFocus();
        } else {
            etSearch.setText("");
            renderDisplayContent();
        }
    }

    private void adjustFontSize(float deltaSp) {
        fontSizeSp = Math.max(9f, Math.min(30f, fontSizeSp + deltaSp));
        textContentView.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp);
    }

    private void performSearch(String query) {
        matchOffsets.clear();
        currentMatchIndex = -1;
        if (query == null || query.isEmpty() || renderedContent.isEmpty()) {
            tvSearchCount.setText("0/0");
            textContentView.setText(renderedContent);
            return;
        }
        String lowerText = renderedContent.toLowerCase(Locale.ROOT);
        String lowerQuery = query.toLowerCase(Locale.ROOT);
        int idx = 0;
        while ((idx = lowerText.indexOf(lowerQuery, idx)) >= 0) {
            matchOffsets.add(idx);
            idx += lowerQuery.length();
            if (matchOffsets.size() >= 500) break;
        }

        SpannableString spannable = new SpannableString(renderedContent);
        for (int i = 0; i < matchOffsets.size(); i++) {
            int start = matchOffsets.get(i);
            int end = Math.min(renderedContent.length(), start + lowerQuery.length());
            spannable.setSpan(new BackgroundColorSpan(Color.parseColor("#66FFB300")),
                    start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        textContentView.setText(spannable);
        if (!matchOffsets.isEmpty()) {
            currentMatchIndex = 0;
            tvSearchCount.setText("1/" + matchOffsets.size());
            scrollToOffset(matchOffsets.get(0));
        } else {
            tvSearchCount.setText("0/0");
        }
    }

    private void jumpToNextMatch() {
        if (matchOffsets.isEmpty()) return;
        currentMatchIndex = (currentMatchIndex + 1) % matchOffsets.size();
        tvSearchCount.setText((currentMatchIndex + 1) + "/" + matchOffsets.size());
        scrollToOffset(matchOffsets.get(currentMatchIndex));
    }

    private void scrollToOffset(int charOffset) {
        Layout layout = textContentView.getLayout();
        if (layout == null) return;
        int line = layout.getLineForOffset(Math.min(charOffset, renderedContent.length()));
        int y = layout.getLineTop(line);
        scrollView.smoothScrollTo(0, Math.max(0, y - 80));
    }

    private void showPrevious() {
        if (textList.isEmpty()) return;
        if (currentIndex > 0) {
            currentIndex--;
            loadCurrentTextFile();
        } else {
            Toast.makeText(this, "First text file in folder", Toast.LENGTH_SHORT).show();
        }
    }

    private void showNext() {
        if (textList.isEmpty()) return;
        if (currentIndex < textList.size() - 1) {
            currentIndex++;
            loadCurrentTextFile();
        } else {
            Toast.makeText(this, "Last text file in folder", Toast.LENGTH_SHORT).show();
        }
    }

    private void loadCurrentTextFile() {
        if (textList.isEmpty() || currentIndex < 0 || currentIndex >= textList.size()) {
            Toast.makeText(this, "No text file to display", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        String path = textList.get(currentIndex);
        File rawFile = new File(path);
        String decodedName = FileTreeHelper.getDecodedItemName(rawFile);

        toolbar.setTitle(decodedName);
        tvCounter.setText(String.format(Locale.getDefault(), "%d / %d", currentIndex + 1, textList.size()));

        btnPrev.setEnabled(currentIndex > 0);
        btnNext.setEnabled(currentIndex < textList.size() - 1);
        btnPrev.setAlpha(currentIndex > 0 ? 1f : 0.35f);
        btnNext.setAlpha(currentIndex < textList.size() - 1 ? 1f : 0.35f);

        loadingIndicator.setVisibility(View.VISIBLE);
        textContentView.setText("");
        matchOffsets.clear();
        currentMatchIndex = -1;
        tvSearchCount.setText("0/0");

        final long reqId = loadGeneration.incrementAndGet();
        final Context appCtx = getApplicationContext();

        ProtectedMediaManager.executeSerialized(() -> {
            if (reqId != loadGeneration.get()) return;
            if (workerActivePlaybackFile != null
                    && !ProtectedMediaManager.isSameTarget(appCtx, workerActivePlaybackFile, rawFile)) {
                ProtectedMediaManager.finishPlayback(appCtx, workerActivePlaybackFile);
                workerActivePlaybackFile = null;
                activePlaybackFile = null;
            }
            File readyFile = ProtectedMediaManager.prepareOrResolveForPlayback(appCtx, rawFile);
            workerActivePlaybackFile = readyFile;
            activePlaybackFile = readyFile;
            if (reqId != loadGeneration.get()) return;

            StringBuilder sb = new StringBuilder();
            int lineCount = 0;
            boolean truncated = false;

            try (FileInputStream fis = new FileInputStream(readyFile)) {
                java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int bytesRead;
                int totalBytes = 0;

                while ((bytesRead = fis.read(buffer, 0, Math.min(buffer.length, MAX_READ_BYTES - totalBytes))) != -1) {
                    if (bytesRead == 0) continue;
                    baos.write(buffer, 0, bytesRead);
                    totalBytes += bytesRead;
                    if (totalBytes >= MAX_READ_BYTES) {
                        if (fis.read() != -1) {
                            truncated = true;
                        }
                        break;
                    }
                }

                sb.append(baos.toString(StandardCharsets.UTF_8.name()));
                for (int i = 0; i < sb.length(); i++) {
                    if (sb.charAt(i) == '\n') lineCount++;
                }
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                    lineCount++;
                }

                if (truncated) {
                    sb.append("\n\n--- [TRUNCATED: File exceeds 1 MB preview limit] ---");
                }
            } catch (Exception e) {
                Log.e(TAG, "Error reading text file: " + path, e);
                sb.append("Error reading file: ").append(e.getMessage());
            }

            final String result = sb.toString();
            final int finalLines = lineCount;
            final boolean wasTruncated = truncated;
            final long len = readyFile.length();

            AppExecutors.postToMain(() -> {
                if (isFinishing() || isDestroyed() || reqId != loadGeneration.get()) return;
                loadingIndicator.setVisibility(View.GONE);
                rawContent = result;
                renderDisplayContent();

                String sizeFormatted = FileTreeHelper.formatSize(len);
                String info = String.format(Locale.getDefault(), "%s • %d lines%s",
                        sizeFormatted, finalLines, wasTruncated ? " (partial)" : "");
                toolbar.setSubtitle(info);
            });
        });
    }

    private void renderDisplayContent() {
        if (!showLineNumbers) {
            renderedContent = rawContent;
        } else {
            String[] lines = rawContent.split("\n", -1);
            StringBuilder sb = new StringBuilder(rawContent.length() + lines.length * 6);
            for (int i = 0; i < lines.length; i++) {
                sb.append(String.format(Locale.US, "%4d │ ", i + 1)).append(lines[i]);
                if (i < lines.length - 1) sb.append('\n');
            }
            renderedContent = sb.toString();
        }
        String q = etSearch.getText() == null ? "" : etSearch.getText().toString();
        if (!q.isEmpty() && searchBar.getVisibility() == View.VISIBLE) {
            performSearch(q);
        } else {
            textContentView.setText(renderedContent);
        }
    }

    private void toggleWordWrap() {
        isWordWrap = !isWordWrap;
        horizontalScrollView.setFillViewport(isWordWrap);
        ViewGroup.LayoutParams params = textContentView.getLayoutParams();
        params.width = isWordWrap ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
        textContentView.setLayoutParams(params);
        Toast.makeText(this, isWordWrap ? "Word wrap enabled" : "Word wrap disabled", Toast.LENGTH_SHORT).show();
    }

    private void toggleFont() {
        isMonospace = !isMonospace;
        textContentView.setTypeface(isMonospace ? Typeface.MONOSPACE : Typeface.DEFAULT);
        Toast.makeText(this, isMonospace ? "Monospace font" : "Default font", Toast.LENGTH_SHORT).show();
    }

    private void copyTextToClipboard() {
        if (rawContent.isEmpty()) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("AmarokEvo Text", rawContent);
        if (clipboard != null) {
            clipboard.setPrimaryClip(clip);
            Toast.makeText(this, "Text copied to clipboard", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareCurrentFile() {
        if (textList.isEmpty() || currentIndex >= textList.size()) return;
        File raw = new File(textList.get(currentIndex));
        final Context appCtx = getApplicationContext();
        ProtectedMediaManager.executeSerialized(() -> {
            File file = ProtectedMediaManager.prepareOrResolveForPlayback(appCtx, raw);
            if (!ProtectedMediaManager.isProtected(file) && file.exists()) {
                ProtectedMediaManager.acquireLease(file);
            }
            AppExecutors.postToMain(() -> {
                if (isFinishing() || isDestroyed()) return;
                try {
                    Uri uri = FileTreeHelper.getFileUri(this, file);
                    Intent shareIntent = new Intent(Intent.ACTION_SEND);
                    shareIntent.setType("text/*");
                    shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
                    shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(shareIntent, "Share Text File"));
                } catch (Exception e) {
                    ProtectedMediaManager.releaseLease(appCtx, file);
                    Log.e(TAG, "Share failed", e);
                    Toast.makeText(this, "Failed to share text file", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void openCurrentInExternal() {
        if (textList.isEmpty() || currentIndex >= textList.size()) return;
        File file = new File(textList.get(currentIndex));
        FileTreeHelper.openFileWithNativeChooser(this, file, "text/plain");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        loadGeneration.incrementAndGet();
        final Context appCtx = getApplicationContext();
        ProtectedMediaManager.executeSerialized(() -> {
            if (workerActivePlaybackFile != null) {
                ProtectedMediaManager.finishPlayback(appCtx, workerActivePlaybackFile);
                workerActivePlaybackFile = null;
                activePlaybackFile = null;
            }
        });
    }
}
