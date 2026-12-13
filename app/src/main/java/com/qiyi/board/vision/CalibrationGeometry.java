package com.qiyi.board.vision;

/** Only the projection and touch radius use view units. All four bounds are bitmap pixels. */
final class CalibrationGeometry {
    static final int LAST_COL = 8, LAST_ROW = 9;
    private final int width, height;
    private final float[] bounds = new float[4]; // left, top, right, bottom
    private float scale, dx, dy;
    private boolean pickBottomRight;
    private float[] before;
    private int xIndex, yIndex;
    private float offsetX, offsetY;
    private boolean handle;

    CalibrationGeometry(int width, int height) {
        if (width <= LAST_COL || height <= LAST_ROW) throw new IllegalArgumentException("图片过小");
        this.width = width;
        this.height = height;
        float cx = (width - 1) / 2f, cy = (height - 1) / 2f;
        float step = Math.max(1f, Math.min((width - 1) / 9f, (height - 1) / 10f));
        setCorners(cx - 4 * step, cy - 4.5f * step, cx + 4 * step, cy + 4.5f * step);
    }

    void fit(int viewWidth, int viewHeight) {
        cancel();
        scale = Math.min(viewWidth / (float) width, viewHeight / (float) height);
        dx = (viewWidth - width * scale) / 2;
        dy = (viewHeight - height * scale) / 2;
    }

    void setCorners(float left, float top, float right, float bottom) {
        // Positive comparisons also reject NaN. Every intersection needs a distinct pixel.
        if (!(left >= 0 && top >= 0 && right < width && bottom < height
                && right - left >= LAST_COL && bottom - top >= LAST_ROW)) {
            throw new IllegalArgumentException("棋盘范围无效");
        }
        before = null;
        pickBottomRight = false;
        bounds[0] = left;
        bounds[1] = top;
        bounds[2] = right;
        bounds[3] = bottom;
    }

    float[] corners() { return bounds.clone(); }
    float viewX(float pixel) { return dx + pixel * scale; }
    float viewY(float pixel) { return dy + pixel * scale; }
    float column(int col) { return viewX(bounds[0] + (bounds[2] - bounds[0]) * col / LAST_COL); }
    float row(int row) { return viewY(bounds[1] + (bounds[3] - bounds[1]) * row / LAST_ROW); }
    boolean pickingBottomRight() { return pickBottomRight; }
    float focusX() { return viewX(bounds[xIndex]); }
    float focusY() { return viewY(bounds[yIndex]); }

    boolean begin(float x, float y, float radius) {
        if (scale <= 0 || x < dx || y < dy || x > viewX(width) || y > viewY(height)) return false;
        before = corners();
        xIndex = x < (column(0) + column(LAST_COL)) / 2 ? 0 : 2;
        yIndex = y < (row(0) + row(LAST_ROW)) / 2 ? 1 : 3;
        offsetX = x - focusX();
        offsetY = y - focusY();
        handle = offsetX * offsetX + offsetY * offsetY <= radius * radius;
        if (!handle) pick(x, y);
        return true;
    }

    void move(float x, float y) {
        if (!handle) {
            pick(x, y);
            return;
        }
        float px = (x - offsetX - dx) / scale, py = (y - offsetY - dy) / scale;
        bounds[xIndex] = xIndex == 0 ? clamp(px, 0, before[2] - LAST_COL)
                : clamp(px, before[0] + LAST_COL, width - 1);
        bounds[yIndex] = yIndex == 1 ? clamp(py, 0, before[3] - LAST_ROW)
                : clamp(py, before[1] + LAST_ROW, height - 1);
    }

    void finish(float x, float y, boolean drag) {
        // A tap near a handle still picks the requested center, not the old handle location.
        if (drag && handle) {
            move(x, y);
        } else if (pick(x, y)) {
            pickBottomRight = !pickBottomRight;
        }
        before = null;
    }

    private boolean pick(float x, float y) {
        System.arraycopy(before, 0, bounds, 0, 4);
        float px = clamp((x - dx) / scale, 0, width - 1);
        float py = clamp((y - dy) / scale, 0, height - 1);
        xIndex = pickBottomRight ? 2 : 0;
        yIndex = xIndex + 1;
        if (pickBottomRight) {
            if (px - bounds[0] < LAST_COL || py - bounds[1] < LAST_ROW) return false;
            bounds[2] = px;
            bounds[3] = py;
        } else {
            if (px + LAST_COL > width - 1 || py + LAST_ROW > height - 1) return false;
            bounds[0] = px;
            bounds[1] = py;
            // The new board may be wholly outside the previous selection.
            bounds[2] = Math.max(before[2], px + LAST_COL);
            bounds[3] = Math.max(before[3], py + LAST_ROW);
        }
        return true;
    }

    void cancel() {
        if (before != null) System.arraycopy(before, 0, bounds, 0, 4);
        before = null;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(value, max));
    }
}
