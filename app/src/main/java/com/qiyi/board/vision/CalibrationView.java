package com.qiyi.board.vision;

import static com.qiyi.board.vision.CalibrationGeometry.LAST_COL;
import static com.qiyi.board.vision.CalibrationGeometry.LAST_ROW;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Fit-center screenshot preview. Corners are the two extreme intersection centers, not tile edges. */
public final class CalibrationView extends View {
    private static final int INK = 0xDB10202A;
    private static final int GRID = 0xFF5FFFE3;
    private static final int ACTIVE = 0xFFFFCE54;
    private final Bitmap bitmap;
    private final CalibrationGeometry grid;
    private final RectF destination = new RectF();
    private final Paint photo = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final int slop;
    private float downX, downY;
    private boolean touching, dragging;

    public CalibrationView(Context context, Bitmap bitmap) {
        super(context);
        this.bitmap = bitmap;
        grid = new CalibrationGeometry(bitmap.getWidth(), bitmap.getHeight());
        dp = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        pen.setStyle(Paint.Style.STROKE);
        setClickable(true);
        updateHint();
    }

    /** Restore a calibration in the supplied bitmap's pixels, including before layout. */
    public void setCorners(float left, float top, float right, float bottom) {
        grid.setCorners(left, top, right, bottom);
        stopTouch();
        updateHint();
        invalidate();
    }

    /** Returns a snapshot of {left, top, right, bottom} in the supplied bitmap's pixels. */
    public float[] corners() { return grid.corners(); }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        stopTouch();
        grid.fit(w, h);
        destination.set(grid.viewX(0), grid.viewY(0), grid.viewX(bitmap.getWidth()),
                grid.viewY(bitmap.getHeight()));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(0xFF101B23);
        canvas.drawBitmap(bitmap, null, destination, photo);
        float left = grid.column(0), right = grid.column(LAST_COL);
        float top = grid.row(0), bottom = grid.row(LAST_ROW);
        // Two passes keep lines legible on both pale boards and dark screenshot backgrounds.
        for (int pass = 0; pass < 2; pass++) {
            stroke(pass == 0 ? INK : GRID, pass == 0 ? 2.4f : 1f);
            for (int col = 0; col <= LAST_COL; col++) {
                float x = grid.column(col);
                canvas.drawLine(x, top, x, bottom, pen);
            }
            for (int row = 0; row <= LAST_ROW; row++) {
                float y = grid.row(row);
                canvas.drawLine(left, y, right, y, pen);
            }
        }
        handle(canvas, left, top, !grid.pickingBottomRight());
        handle(canvas, right, bottom, grid.pickingBottomRight());
        handle(canvas, right, top, false);
        handle(canvas, left, bottom, false);
        if (touching) drawLoupe(canvas);
    }

    private void stroke(int color, float widthDp) {
        pen.setColor(color);
        pen.setStrokeWidth(widthDp * dp);
    }

    private void handle(Canvas canvas, float x, float y, boolean active) {
        float radius = (active ? 11 : 8) * dp;
        stroke(INK, 5);
        canvas.drawCircle(x, y, radius, pen);
        stroke(active ? ACTIVE : GRID, 3);
        canvas.drawCircle(x, y, radius, pen);
    }

    private void drawLoupe(Canvas canvas) {
        float half = Math.min(52 * dp, Math.min(getWidth(), getHeight()) * 0.21f);
        float x = grid.focusX(), y = grid.focusY();
        float cx = x < getWidth() / 2f ? getWidth() - half * 1.15f : half * 1.15f;
        float cy = y < getHeight() / 2f ? getHeight() - half * 1.15f : half * 1.15f;
        int save = canvas.save();
        canvas.clipRect(cx - half, cy - half, cx + half, cy + half);
        canvas.drawColor(INK);
        canvas.translate(cx, cy);
        canvas.scale(3, 3);
        canvas.translate(-x, -y);
        canvas.drawBitmap(bitmap, null, destination, photo);
        canvas.restoreToCount(save);
        for (int pass = 0; pass < 2; pass++) {
            stroke(pass == 0 ? INK : ACTIVE, pass == 0 ? 3 : 1.25f);
            canvas.drawRect(cx - half, cy - half, cx + half, cy + half, pen);
            canvas.drawLine(cx - half, cy, cx + half, cy, pen);
            canvas.drawLine(cx, cy - half, cx, cy + half, pen);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        float x = event.getX(), y = event.getY();
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (!grid.begin(x, y, 24 * dp)) return false;
            downX = x;
            downY = y;
            touching = true;
            dragging = false;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        } else if (!touching) {
            return false;
        } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            if (Math.hypot(x - downX, y - downY) > slop) dragging = true;
            if (action == MotionEvent.ACTION_UP) {
                grid.finish(x, y, dragging);
                stopTouch();
                updateHint();
                if (!dragging) performClick();
            } else if (dragging) {
                grid.move(x, y);
            }
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
            grid.cancel();
            stopTouch();
        }
        invalidate();
        return true;
    }

    private void updateHint() {
        setContentDescription(grid.pickingBottomRight()
                ? "点选右下角棋子中心，或拖动四角圆环微调"
                : "点选左上角棋子中心，再点右下角，或拖动四角圆环微调");
    }

    private void stopTouch() {
        if (touching && getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        touching = false;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
