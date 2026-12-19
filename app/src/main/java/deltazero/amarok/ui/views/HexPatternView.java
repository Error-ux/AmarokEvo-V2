package deltazero.amarok.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

import deltazero.amarok.R;

/**
 * 7-node hexagonal pattern lock view (nodes 0..5 at outer hex vertices + node 6 at center).
 * Respects stealth invisPattern mode (hides path stroke and active highlights when enabled).
 */
public class HexPatternView extends View {

    public interface OnPatternListener {
        void onPatternStart();
        void onPatternComplete(@NonNull List<Integer> nodes);
    }

    private final PointF[] nodeCenters = new PointF[7];
    private final List<Integer> selectedNodes = new ArrayList<>();
    private final PointF touchPoint = new PointF();
    private boolean isDragging = false;
    private boolean invisMode = false;
    private boolean errorState = false;
    private float nodeRadiusPx;
    private float hexRadiusPx;

    private final Paint outerHexPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nodeFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nodeSelectedFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nodeStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nodeSelectedStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nodeErrorStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotSelectedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lineErrorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path hexPath = new Path();
    private final Path connectorPath = new Path();

    @Nullable
    private OnPatternListener listener;

    public HexPatternView(Context context) {
        this(context, null);
    }

    public HexPatternView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public HexPatternView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        nodeRadiusPx = 22f * density;
        if (getContentDescription() == null) {
            setContentDescription("Hexagonal pattern lock grid with 7 nodes");
        }

        for (int i = 0; i < 7; i++) {
            nodeCenters[i] = new PointF();
        }

        int outlineVariant = ContextCompat.getColor(context, R.color.midnight_outline_variant);
        int surfaceContainer = ContextCompat.getColor(context, R.color.midnight_surface_container);
        int primaryContainer = ContextCompat.getColor(context, R.color.midnight_primary_container);
        int primary = ContextCompat.getColor(context, R.color.midnight_primary);
        int onSurfaceVariant = ContextCompat.getColor(context, R.color.midnight_on_surface_variant);
        int errorColor = ContextCompat.getColor(context, R.color.midnight_error);

        outerHexPaint.setStyle(Paint.Style.STROKE);
        outerHexPaint.setStrokeWidth(1.5f * density);
        outerHexPaint.setColor(outlineVariant);
        outerHexPaint.setPathEffect(new DashPathEffect(new float[]{6f * density, 6f * density}, 0f));

        nodeFillPaint.setStyle(Paint.Style.FILL);
        nodeFillPaint.setColor(surfaceContainer);

        nodeSelectedFillPaint.setStyle(Paint.Style.FILL);
        nodeSelectedFillPaint.setColor(primaryContainer);

        nodeStrokePaint.setStyle(Paint.Style.STROKE);
        nodeStrokePaint.setStrokeWidth(2f * density);
        nodeStrokePaint.setColor(outlineVariant);

        nodeSelectedStrokePaint.setStyle(Paint.Style.STROKE);
        nodeSelectedStrokePaint.setStrokeWidth(2.5f * density);
        nodeSelectedStrokePaint.setColor(primary);

        nodeErrorStrokePaint.setStyle(Paint.Style.STROKE);
        nodeErrorStrokePaint.setStrokeWidth(2.5f * density);
        nodeErrorStrokePaint.setColor(errorColor);

        dotPaint.setStyle(Paint.Style.FILL);
        dotPaint.setColor(onSurfaceVariant);

        dotSelectedPaint.setStyle(Paint.Style.FILL);
        dotSelectedPaint.setColor(primary);

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(5f * density);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setColor(primary);

        lineErrorPaint.setStyle(Paint.Style.STROKE);
        lineErrorPaint.setStrokeWidth(5f * density);
        lineErrorPaint.setStrokeCap(Paint.Cap.ROUND);
        lineErrorPaint.setStrokeJoin(Paint.Join.ROUND);
        lineErrorPaint.setColor(errorColor);
    }

    public void setOnPatternListener(@Nullable OnPatternListener listener) {
        this.listener = listener;
    }

    public void setInvisMode(boolean invisMode) {
        this.invisMode = invisMode;
        invalidate();
    }

    public void setErrorState(boolean error) {
        this.errorState = error;
        invalidate();
    }

    public void clearPattern() {
        selectedNodes.clear();
        isDragging = false;
        errorState = false;
        invalidate();
    }

    @NonNull
    public static String serializePattern(@NonNull List<Integer> nodes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nodes.size(); i++) {
            if (i > 0) sb.append('-');
            sb.append(nodes.get(i));
        }
        return sb.toString();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float minDim = Math.min(w, h);
        nodeRadiusPx = minDim * 0.082f;
        hexRadiusPx = (minDim * 0.5f) - nodeRadiusPx - (minDim * 0.04f);

        float cx = w * 0.5f;
        float cy = h * 0.5f;

        // Nodes 0..5 clockwise starting at Top (-90 deg)
        for (int i = 0; i < 6; i++) {
            double angleRad = Math.toRadians(-90.0 + i * 60.0);
            nodeCenters[i].set(
                    cx + (float) (hexRadiusPx * Math.cos(angleRad)),
                    cy + (float) (hexRadiusPx * Math.sin(angleRad))
            );
        }
        // Node 6 is center
        nodeCenters[6].set(cx, cy);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);

        // Outer dashed reference hexagon connecting vertices 0..5
        hexPath.reset();
        for (int i = 0; i < 6; i++) {
            PointF p = nodeCenters[i];
            if (i == 0) hexPath.moveTo(p.x, p.y);
            else hexPath.lineTo(p.x, p.y);
        }
        hexPath.close();
        canvas.drawPath(hexPath, outerHexPaint);

        // Pattern connecting lines (hidden when stealth invisMode is active and not in error state)
        if (!selectedNodes.isEmpty() && (!invisMode || errorState)) {
            connectorPath.reset();
            PointF first = nodeCenters[selectedNodes.get(0)];
            connectorPath.moveTo(first.x, first.y);
            for (int i = 1; i < selectedNodes.size(); i++) {
                PointF p = nodeCenters[selectedNodes.get(i)];
                connectorPath.lineTo(p.x, p.y);
            }
            if (isDragging) {
                connectorPath.lineTo(touchPoint.x, touchPoint.y);
            }
            canvas.drawPath(connectorPath, errorState ? lineErrorPaint : linePaint);
        }

        // Draw 7 hexagonal nodes
        for (int i = 0; i < 7; i++) {
            PointF center = nodeCenters[i];
            boolean isSelected = selectedNodes.contains(i) && (!invisMode || errorState);
            buildHexagonPath(hexPath, center.x, center.y, nodeRadiusPx);

            canvas.drawPath(hexPath, isSelected ? nodeSelectedFillPaint : nodeFillPaint);
            if (errorState && selectedNodes.contains(i)) {
                canvas.drawPath(hexPath, nodeErrorStrokePaint);
            } else {
                canvas.drawPath(hexPath, isSelected ? nodeSelectedStrokePaint : nodeStrokePaint);
            }

            float innerDotR = nodeRadiusPx * (isSelected ? 0.25f : 0.16f);
            canvas.drawCircle(center.x, center.y, innerDotR, isSelected ? dotSelectedPaint : dotPaint);
        }
    }

    private void buildHexagonPath(Path outPath, float cx, float cy, float radius) {
        outPath.reset();
        for (int i = 0; i < 6; i++) {
            double angle = Math.toRadians(-90.0 + i * 60.0);
            float x = cx + (float) (radius * Math.cos(angle));
            float y = cy + (float) (radius * Math.sin(angle));
            if (i == 0) outPath.moveTo(x, y);
            else outPath.lineTo(x, y);
        }
        outPath.close();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        float x = event.getX();
        float y = event.getY();

        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN -> {
                selectedNodes.clear();
                errorState = false;
                isDragging = true;
                touchPoint.set(x, y);
                if (listener != null) listener.onPatternStart();
                detectNodeHit(x, y);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE -> {
                touchPoint.set(x, y);
                detectNodeHit(x, y);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false;
                invalidate();
                if (!selectedNodes.isEmpty() && listener != null) {
                    listener.onPatternComplete(new ArrayList<>(selectedNodes));
                }
                return true;
            }
        }
        return super.onTouchEvent(event);
    }

    public static int getIntermediateNode(int fromNode, int toNode) {
        if (fromNode < 0 || fromNode > 5 || toNode < 0 || toNode > 5) return -1;
        return Math.abs(fromNode - toNode) == 3 ? 6 : -1;
    }

    private void detectNodeHit(float x, float y) {
        float hitRadius = nodeRadiusPx * 1.45f;
        float hitSq = hitRadius * hitRadius;
        for (int i = 0; i < 7; i++) {
            if (selectedNodes.contains(i)) continue;
            float dx = x - nodeCenters[i].x;
            float dy = y - nodeCenters[i].y;
            if (dx * dx + dy * dy <= hitSq) {
                if (!selectedNodes.isEmpty()) {
                    int prev = selectedNodes.get(selectedNodes.size() - 1);
                    int mid = getIntermediateNode(prev, i);
                    if (mid >= 0 && !selectedNodes.contains(mid)) {
                        selectedNodes.add(mid);
                    }
                }
                selectedNodes.add(i);
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                break;
            }
        }
    }
}
