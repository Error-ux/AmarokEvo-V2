package deltazero.amarok.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.exifinterface.media.ExifInterface;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.CircularProgressIndicator;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

import deltazero.amarok.AmarokActivity;
import deltazero.amarok.R;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.FileTreeHelper;
import deltazero.amarok.utils.ProtectedMediaManager;
import deltazero.amarok.utils.ThumbnailLoader;

public class ImageViewerActivity extends AmarokActivity {

    private static final String TAG = "ImageViewerActivity";
    public static final String EXTRA_IMAGE_LIST = "extra_image_list";
    public static final String EXTRA_CURRENT_INDEX = "extra_current_index";

    private AppBarLayout appBar;
    private MaterialToolbar toolbar;
    private ViewPager2 viewPager;
    private CircularProgressIndicator loadingIndicator;
    private MaterialCardView controlsCard;
    private MaterialButton btnPrev, btnNext;
    private TextView tvCounter;

    private ArrayList<String> imageList = new ArrayList<>();
    private int currentIndex = 0;
    private boolean hudVisible = true;
    private boolean slideshowActive = false;
    private int slideshowIntervalMs = 3000;
    private volatile File activePlaybackFile = null;

    private final SparseArray<ZoomableImageView> activePageViews = new SparseArray<>();

    private final Runnable slideshowTask = new Runnable() {
        @Override
        public void run() {
            if (!slideshowActive || imageList.isEmpty()) return;
            int next = (currentIndex + 1) % imageList.size();
            viewPager.setCurrentItem(next, true);
            AppExecutors.mainHandler().postDelayed(this, slideshowIntervalMs);
        }
    };

    public static final String EXTRA_PLAYLIST_TOKEN = "extra_playlist_token";

    public static void start(@NonNull Context context, @NonNull ArrayList<String> images, int startIndex) {
        Intent intent = new Intent(context, ImageViewerActivity.class);
        if (images.size() > FileTreeHelper.INTENT_PLAYLIST_THRESHOLD) {
            intent.putExtra(EXTRA_PLAYLIST_TOKEN, FileTreeHelper.stashPlaylist(images, null));
        } else {
            intent.putStringArrayListExtra(EXTRA_IMAGE_LIST, images);
        }
        intent.putExtra(EXTRA_CURRENT_INDEX, startIndex);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_image_viewer);
        applyEdgeToEdgeInsets(findViewById(R.id.img_root));

        appBar = findViewById(R.id.img_appbar);
        toolbar = findViewById(R.id.img_toolbar);
        viewPager = findViewById(R.id.img_view_pager);
        loadingIndicator = findViewById(R.id.img_loading);
        controlsCard = findViewById(R.id.img_controls_card);
        btnPrev = findViewById(R.id.img_btn_prev);
        btnNext = findViewById(R.id.img_btn_next);
        tvCounter = findViewById(R.id.img_tv_counter);

        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.inflateMenu(R.menu.menu_image_viewer);
        toolbar.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.menu_img_rotate) {
                ZoomableImageView ziv = activePageViews.get(currentIndex);
                if (ziv != null) ziv.rotateBy90();
                return true;
            } else if (id == R.id.menu_img_slideshow) {
                toggleSlideshowDialog();
                return true;
            } else if (id == R.id.menu_img_share) {
                shareCurrentImage();
                return true;
            } else if (id == R.id.menu_img_external) {
                openCurrentInExternal();
                return true;
            } else if (id == R.id.menu_img_info) {
                showImageInfo();
                return true;
            }
            return false;
        });

        String token = getIntent().getStringExtra(EXTRA_PLAYLIST_TOKEN);
        FileTreeHelper.PlaylistPayload payload = FileTreeHelper.consumePlaylist(token);
        ArrayList<String> list = payload != null ? payload.paths() : getIntent().getStringArrayListExtra(EXTRA_IMAGE_LIST);
        if (list != null && !list.isEmpty()) {
            imageList = list;
        }
        currentIndex = getIntent().getIntExtra(EXTRA_CURRENT_INDEX, 0);
        if (currentIndex < 0 || currentIndex >= imageList.size()) {
            currentIndex = 0;
        }

        if (imageList.isEmpty()) {
            Toast.makeText(this, "No image to display", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        btnPrev.setOnClickListener(v -> {
            if (currentIndex > 0) viewPager.setCurrentItem(currentIndex - 1, true);
        });
        btnNext.setOnClickListener(v -> {
            if (currentIndex < imageList.size() - 1) viewPager.setCurrentItem(currentIndex + 1, true);
        });

        ImagePagerAdapter pagerAdapter = new ImagePagerAdapter();
        viewPager.setAdapter(pagerAdapter);
        viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                currentIndex = position;
                updateHeaderForPosition(position);
                ZoomableImageView cur = activePageViews.get(position);
                if (cur != null && cur.getDrawable() != null) {
                    loadingIndicator.setVisibility(View.GONE);
                }
            }
        });
        viewPager.setCurrentItem(currentIndex, false);
        updateHeaderForPosition(currentIndex);
    }

    private void updateHeaderForPosition(int position) {
        if (position < 0 || position >= imageList.size()) return;
        File rawFile = new File(imageList.get(position));
        String decodedName = FileTreeHelper.getDecodedItemName(rawFile);
        toolbar.setTitle(decodedName);
        long rawLen = rawFile.length();
        if (rawLen > 0) {
            toolbar.setSubtitle(String.format(Locale.getDefault(), "%s • %d of %d",
                    FileTreeHelper.formatSize(rawLen), position + 1, imageList.size()));
        } else {
            toolbar.setSubtitle(String.format(Locale.getDefault(), "%d of %d",
                    position + 1, imageList.size()));
        }
        tvCounter.setText(String.format(Locale.getDefault(), "%d / %d", position + 1, imageList.size()));

        btnPrev.setEnabled(position > 0);
        btnNext.setEnabled(position < imageList.size() - 1);
        btnPrev.setAlpha(position > 0 ? 1f : 0.35f);
        btnNext.setAlpha(position < imageList.size() - 1 ? 1f : 0.35f);
    }

    private void toggleHud() {
        hudVisible = !hudVisible;
        appBar.setVisibility(hudVisible ? View.VISIBLE : View.GONE);
        controlsCard.setVisibility(hudVisible ? View.VISIBLE : View.GONE);
    }

    private void toggleSlideshowDialog() {
        if (slideshowActive) {
            slideshowActive = false;
            AppExecutors.mainHandler().removeCallbacks(slideshowTask);
            Toast.makeText(this, "Slideshow stopped", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] options = {"Every 2 seconds", "Every 3 seconds", "Every 5 seconds", "Every 8 seconds"};
        int[] intervals = {2000, 3000, 5000, 8000};
        new MaterialAlertDialogBuilder(this)
                .setTitle("Start Slideshow")
                .setItems(options, (d, which) -> {
                    slideshowIntervalMs = intervals[which];
                    slideshowActive = true;
                    AppExecutors.mainHandler().postDelayed(slideshowTask, slideshowIntervalMs);
                    Toast.makeText(this, "Slideshow started", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void shareCurrentImage() {
        if (imageList.isEmpty() || currentIndex >= imageList.size()) return;
        File raw = new File(imageList.get(currentIndex));
        ProtectedMediaManager.prepareForPlaybackAsync(this, raw, ready -> {
            if (isFinishing() || isDestroyed()) return;
            ProtectedMediaManager.acquireLease(ready);
            try {
                Uri uri = FileTreeHelper.getFileUri(this, ready);
                Intent shareIntent = new Intent(Intent.ACTION_SEND);
                shareIntent.setType("image/*");
                shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
                shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(shareIntent, "Share Image"));
            } catch (Exception e) {
                ProtectedMediaManager.releaseLease(this, ready);
                Log.e(TAG, "Share failed", e);
                Toast.makeText(this, "Failed to share image", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void openCurrentInExternal() {
        if (imageList.isEmpty() || currentIndex >= imageList.size()) return;
        File raw = new File(imageList.get(currentIndex));
        FileTreeHelper.openFileWithNativeChooser(this, raw, "image/*");
    }

    private void showImageInfo() {
        if (imageList.isEmpty() || currentIndex >= imageList.size()) return;
        File raw = new File(imageList.get(currentIndex));
        ProtectedMediaManager.prepareForPlaybackAsync(this, raw, file -> {
            File prev = activePlaybackFile;
            activePlaybackFile = file;
            if (prev != null && !ProtectedMediaManager.isSameTarget(this, prev, file)) {
                ProtectedMediaManager.finishPlaybackIfUnleased(this, prev);
            }
            AppExecutors.io().execute(() -> {
                String decodedName = FileTreeHelper.getDecodedItemName(raw);
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getAbsolutePath(), opts);

                StringBuilder exifBuilder = new StringBuilder();
                try {
                    ExifInterface exif = new ExifInterface(file);
                    appendExif(exifBuilder, "Camera", exif.getAttribute(ExifInterface.TAG_MODEL));
                    appendExif(exifBuilder, "Make", exif.getAttribute(ExifInterface.TAG_MAKE));
                    appendExif(exifBuilder, "Date Taken", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL));
                    appendExif(exifBuilder, "ISO", exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY));
                    appendExif(exifBuilder, "Exposure", exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME));
                    appendExif(exifBuilder, "Aperture", exif.getAttribute(ExifInterface.TAG_F_NUMBER));
                    appendExif(exifBuilder, "Focal Length", exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH));
                } catch (Exception ignored) {}

                String dateStr = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                        .format(new Date(raw.lastModified()));
                String message = String.format(Locale.getDefault(),
                        "File: %s\nPath: %s\nResolution: %d × %d px\nMIME: %s\nSize: %s\nModified: %s%s",
                        decodedName, raw.getAbsolutePath(), opts.outWidth, opts.outHeight,
                        opts.outMimeType != null ? opts.outMimeType : "image/*",
                        FileTreeHelper.formatSize(raw.length()), dateStr,
                        exifBuilder.length() > 0 ? "\n\nEXIF Metadata:" + exifBuilder : "");

                runOnUiThread(() -> new MaterialAlertDialogBuilder(this)
                        .setTitle("Image & EXIF Details")
                        .setMessage(message)
                        .setPositiveButton("Close", null)
                        .show());
            });
        });
    }

    private void appendExif(StringBuilder sb, String label, @Nullable String value) {
        if (value != null && !value.trim().isEmpty()) {
            sb.append("\n• ").append(label).append(": ").append(value.trim());
        }
    }

    private class ImagePagerAdapter extends RecyclerView.Adapter<ImagePagerAdapter.PageVH> {

        @NonNull
        @Override
        public PageVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ZoomableImageView ziv = new ZoomableImageView(parent.getContext());
            ziv.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ziv.setOnSingleTapListener(ImageViewerActivity.this::toggleHud);
            return new PageVH(ziv);
        }

        @Override
        public void onBindViewHolder(@NonNull PageVH holder, int position) {
            activePageViews.put(position, holder.imageView);
            holder.imageView.setImageDrawable(null);
            final String path = imageList.get(position);
            holder.boundPath = path;

            if (position == currentIndex) {
                loadingIndicator.setVisibility(View.VISIBLE);
            }

            DisplayMetrics dm = getResources().getDisplayMetrics();
            int targetW = Math.max(1080, dm.widthPixels);
            int targetH = Math.max(1920, dm.heightPixels);

            ProtectedMediaManager.executeSerialized(() -> {
                File raw = new File(path);
                File prepared = ProtectedMediaManager.prepareOrResolveForPlayback(ImageViewerActivity.this, raw);
                Bitmap bmp = ThumbnailLoader.decodeSampledBitmap(prepared, targetW, targetH);
                if (!prepared.equals(raw)) {
                    ProtectedMediaManager.finishPlaybackIfUnleased(ImageViewerActivity.this, prepared);
                }
                final long preparedLen = prepared.exists() ? prepared.length() : 0L;
                AppExecutors.postToMain(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (position == currentIndex) {
                        loadingIndicator.setVisibility(View.GONE);
                        if (preparedLen > 0) {
                            toolbar.setSubtitle(String.format(Locale.getDefault(), "%s • %d of %d",
                                    FileTreeHelper.formatSize(preparedLen), position + 1, imageList.size()));
                        }
                    }
                    if (path.equals(holder.boundPath) && bmp != null) {
                        holder.imageView.setImageBitmap(bmp);
                    }
                });
            });
        }

        @Override
        public void onViewRecycled(@NonNull PageVH holder) {
            super.onViewRecycled(holder);
            int idx = activePageViews.indexOfValue(holder.imageView);
            if (idx >= 0) {
                activePageViews.removeAt(idx);
            }
            holder.boundPath = null;
            holder.imageView.setImageDrawable(null);
        }

        @Override
        public int getItemCount() {
            return imageList.size();
        }

        class PageVH extends RecyclerView.ViewHolder {
            final ZoomableImageView imageView;
            String boundPath;

            PageVH(@NonNull ZoomableImageView itemView) {
                super(itemView);
                this.imageView = itemView;
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        slideshowActive = false;
        AppExecutors.mainHandler().removeCallbacks(slideshowTask);
        final File toRestore = activePlaybackFile;
        activePlaybackFile = null;
        if (toRestore != null) {
            ProtectedMediaManager.finishPlaybackAsync(this, toRestore);
        }
    }
}
