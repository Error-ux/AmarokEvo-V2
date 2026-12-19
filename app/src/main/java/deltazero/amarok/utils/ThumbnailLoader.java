package deltazero.amarok.utils;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ThumbnailUtils;
import android.os.Build;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.exifinterface.media.ExifInterface;

import java.io.File;

import deltazero.amarok.R;

/**
 * Memory-safe, EXIF-aware asynchronous thumbnail loader for both videos and images.
 * Backed by a bounded 1/8-heap LruCache and shared AppExecutors.decode() pool.
 */
public class ThumbnailLoader {
    private static final int CACHE_SIZE_KB = Math.max(4096, (int) (Runtime.getRuntime().maxMemory() / 1024 / 8));
    private static final int THUMB_PX = 160;

    private static final LruCache<String, Bitmap> memoryCache = new LruCache<>(CACHE_SIZE_KB) {
        @Override
        protected int sizeOf(@NonNull String key, @NonNull Bitmap bitmap) {
            return Math.max(1, bitmap.getByteCount() / 1024);
        }
    };

    public static void loadVideoThumbnail(File file, ImageView targetView) {
        if (file == null || !file.exists()) {
            targetView.setImageResource(R.drawable.ic_movie);
            targetView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            return;
        }

        String key = "v:" + file.getAbsolutePath() + ":" + file.lastModified();
        Bitmap cached = memoryCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            targetView.setImageBitmap(cached);
            targetView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            return;
        }

        targetView.setImageResource(R.drawable.ic_movie);
        targetView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        targetView.setTag(key);

        AppExecutors.decode().execute(() -> {
            if (!key.equals(targetView.getTag())) return;
            Bitmap thumb = null;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    thumb = ThumbnailUtils.createVideoThumbnail(file, new Size(THUMB_PX, THUMB_PX), null);
                }
                if (thumb == null) {
                    // noinspection deprecation
                    thumb = ThumbnailUtils.createVideoThumbnail(
                            file.getAbsolutePath(), MediaStore.Images.Thumbnails.MICRO_KIND);
                }
            } catch (Exception ignored) {}

            if (thumb != null) {
                memoryCache.put(key, thumb);
                Bitmap finalThumb = thumb;
                AppExecutors.postToMain(() -> {
                    if (key.equals(targetView.getTag())) {
                        targetView.setImageBitmap(finalThumb);
                        targetView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    }
                });
            }
        });
    }

    public static void loadImageThumbnail(File file, ImageView targetView) {
        if (file == null || !file.exists()) {
            targetView.setImageResource(R.drawable.ic_image);
            targetView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            return;
        }

        String key = "i:" + file.getAbsolutePath() + ":" + file.lastModified();
        Bitmap cached = memoryCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            targetView.setImageBitmap(cached);
            targetView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            return;
        }

        targetView.setImageResource(R.drawable.ic_image);
        targetView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        targetView.setTag(key);

        AppExecutors.decode().execute(() -> {
            if (!key.equals(targetView.getTag())) return;
            Bitmap thumb = decodeSampledBitmap(file, THUMB_PX, THUMB_PX);
            if (thumb != null) {
                memoryCache.put(key, thumb);
                AppExecutors.postToMain(() -> {
                    if (key.equals(targetView.getTag())) {
                        targetView.setImageBitmap(thumb);
                        targetView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    }
                });
            }
        });
    }

    public static Bitmap decodeSampledBitmap(File file, int reqWidth, int reqHeight) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;

            opts.inSampleSize = calculateInSampleSize(opts.outWidth, opts.outHeight, reqWidth, reqHeight);
            opts.inJustDecodeBounds = false;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;

            Bitmap raw = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (raw == null) return null;
            return applyExifOrientation(file, raw);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static int calculateInSampleSize(int width, int height, int reqWidth, int reqHeight) {
        int inSampleSize = 1;
        if (height > reqHeight || width > reqWidth) {
            int halfHeight = height / 2;
            int halfWidth = width / 2;
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2;
            }
        }
        return inSampleSize;
    }

    public static Bitmap applyExifOrientation(File file, Bitmap bitmap) {
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            int orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            Matrix matrix = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90);
                case ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180);
                case ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270);
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1, 1);
                case ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1, -1);
                default -> { return bitmap; }
            }
            Bitmap rotated = Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap) {
                bitmap.recycle();
            }
            return rotated;
        } catch (Exception ignored) {
            return bitmap;
        }
    }

    public static void clearCache() {
        memoryCache.evictAll();
    }
}
