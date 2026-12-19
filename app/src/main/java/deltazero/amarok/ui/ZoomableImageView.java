package deltazero.amarok.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.ViewParent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

/**
 * High-performance pinch-to-zoom, double-tap zoom, pan, and 90-degree rotation ImageView
 * with automatic ViewPager2 parent touch-interception coordination.
 */
public class ZoomableImageView extends AppCompatImageView {

    public interface OnSingleTapListener {
        void onSingleTap();
    }

    private final Matrix baseMatrix = new Matrix();
    private final Matrix suppMatrix = new Matrix();
    private final Matrix drawMatrix = new Matrix();
    private final float[] matrixValues = new float[9];

    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;
    private OnSingleTapListener singleTapListener;

    private float minScale = 1.0f;
    private float midScale = 2.5f;
    private float maxScale = 6.0f;
    private int rotationDegrees = 0;

    private float lastTouchX;
    private float lastTouchY;
    private boolean isDragging = false;

    public ZoomableImageView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public ZoomableImageView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public ZoomableImageView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        setScaleType(ScaleType.MATRIX);

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(@NonNull ScaleGestureDetector detector) {
                float scaleFactor = detector.getScaleFactor();
                if (Float.isNaN(scaleFactor) || Float.isInfinite(scaleFactor)) return false;
                float currentScale = getCurrentScale();
                if ((currentScale < maxScale || scaleFactor < 1f) && (currentScale > minScale || scaleFactor > 1f)) {
                    if (currentScale * scaleFactor < minScale) {
                        scaleFactor = minScale / currentScale;
                    } else if (currentScale * scaleFactor > maxScale) {
                        scaleFactor = maxScale / currentScale;
                    }
                    suppMatrix.postScale(scaleFactor, scaleFactor, detector.getFocusX(), detector.getFocusY());
                    checkAndDisplayMatrix();
                }
                return true;
            }
        });

        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                if (singleTapListener != null) singleTapListener.onSingleTap();
                return true;
            }

            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                float scale = getCurrentScale();
                float x = e.getX();
                float y = e.getY();
                if (scale < midScale * 0.9f) {
                    setScale(midScale, x, y);
                } else {
                    resetZoom();
                }
                return true;
            }
        });
    }

    public void setOnSingleTapListener(@Nullable OnSingleTapListener listener) {
        this.singleTapListener = listener;
    }

    public void rotateBy90() {
        rotationDegrees = (rotationDegrees + 90) % 360;
        resetZoom();
    }

    public void resetZoom() {
        suppMatrix.reset();
        updateBaseMatrix(getDrawable());
        checkAndDisplayMatrix();
    }

    private void setScale(float targetScale, float focalX, float focalY) {
        float current = getCurrentScale();
        if (current <= 0) return;
        float factor = targetScale / current;
        suppMatrix.postScale(factor, factor, focalX, focalY);
        checkAndDisplayMatrix();
    }

    public float getCurrentScale() {
        suppMatrix.getValues(matrixValues);
        float scaleX = matrixValues[Matrix.MSCALE_X];
        float skewY = matrixValues[Matrix.MSKEW_Y];
        return (float) Math.sqrt(scaleX * scaleX + skewY * skewY);
    }

    @Override
    public void setImageBitmap(Bitmap bm) {
        super.setImageBitmap(bm);
        rotationDegrees = 0;
        suppMatrix.reset();
        updateBaseMatrix(getDrawable());
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateBaseMatrix(getDrawable());
    }

    private void updateBaseMatrix(@Nullable Drawable d) {
        if (d == null) return;
        float viewW = getWidth() - getPaddingLeft() - getPaddingRight();
        float viewH = getHeight() - getPaddingTop() - getPaddingBottom();
        if (viewW <= 0 || viewH <= 0) return;

        int dW = d.getIntrinsicWidth();
        int dH = d.getIntrinsicHeight();
        if (dW <= 0 || dH <= 0) return;

        baseMatrix.reset();
        boolean swapped = (rotationDegrees % 180) != 0;
        float effW = swapped ? dH : dW;
        float effH = swapped ? dW : dH;
        float scale = Math.min(viewW / effW, viewH / effH);

        baseMatrix.postTranslate(-dW / 2f, -dH / 2f);
        if (rotationDegrees != 0) {
            baseMatrix.postRotate(rotationDegrees);
        }
        baseMatrix.postScale(scale, scale);
        baseMatrix.postTranslate(viewW / 2f, viewH / 2f);
        checkAndDisplayMatrix();
    }

    private void checkAndDisplayMatrix() {
        if (checkMatrixBounds()) {
            setImageMatrix(getDrawMatrix());
        }
    }

    private Matrix getDrawMatrix() {
        drawMatrix.set(baseMatrix);
        drawMatrix.postConcat(suppMatrix);
        return drawMatrix;
    }

    private boolean checkMatrixBounds() {
        RectF rect = getDisplayRect(getDrawMatrix());
        if (rect == null) return false;

        float height = rect.height();
        float width = rect.width();
        float deltaX = 0, deltaY = 0;

        int viewHeight = getHeight();
        if (height <= viewHeight) {
            deltaY = (viewHeight - height) / 2 - rect.top;
        } else if (rect.top > 0) {
            deltaY = -rect.top;
        } else if (rect.bottom < viewHeight) {
            deltaY = viewHeight - rect.bottom;
        }

        int viewWidth = getWidth();
        if (width <= viewWidth) {
            deltaX = (viewWidth - width) / 2 - rect.left;
        } else if (rect.left > 0) {
            deltaX = -rect.left;
        } else if (rect.right < viewWidth) {
            deltaX = viewWidth - rect.right;
        }

        suppMatrix.postTranslate(deltaX, deltaY);
        return true;
    }

    @Nullable
    private RectF getDisplayRect(Matrix matrix) {
        Drawable d = getDrawable();
        if (d == null) return null;
        RectF rect = new RectF(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        matrix.mapRect(rect);
        return rect;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);

        float scale = getCurrentScale();
        ViewParent parent = getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(scale > 1.05f || event.getPointerCount() > 1);
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                isDragging = false;
            }
            case MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress() && event.getPointerCount() == 1 && scale > 1.02f) {
                    float dx = event.getX() - lastTouchX;
                    float dy = event.getY() - lastTouchY;
                    if (!isDragging && Math.hypot(dx, dy) > 8) {
                        isDragging = true;
                    }
                    if (isDragging) {
                        suppMatrix.postTranslate(dx, dy);
                        checkAndDisplayMatrix();
                        RectF r = getDisplayRect(getDrawMatrix());
                        if (parent != null && r != null) {
                            boolean atLeftEdge = dx > 0 && r.left >= -2f;
                            boolean atRightEdge = dx < 0 && r.right <= getWidth() + 2f;
                            if (atLeftEdge || atRightEdge) {
                                parent.requestDisallowInterceptTouchEvent(false);
                            }
                        }
                    }
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                }
            }
            case MotionEvent.ACTION_POINTER_UP -> {
                int upIndex = event.getActionIndex();
                int remainIndex = (upIndex == 0 && event.getPointerCount() > 1) ? 1 : 0;
                if (remainIndex < event.getPointerCount()) {
                    lastTouchX = event.getX(remainIndex);
                    lastTouchY = event.getY(remainIndex);
                }
                isDragging = false;
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (getCurrentScale() < minScale) {
                    resetZoom();
                }
                isDragging = false;
            }
        }
        return true;
    }
}
