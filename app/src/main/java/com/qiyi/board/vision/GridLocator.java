package com.qiyi.board.vision;

import java.util.concurrent.CancellationException;

/** 从局部明暗或色差提取水平、竖直细线。只处理正视图，不推断朝向或棋子。 */
final class GridLocator {
    private final int[] pixels;
    private final int w, h, size, reach, stride;

    private GridLocator(int[] pixels, int w, int h) {
        this.pixels = pixels;
        this.w = w;
        this.h = h;
        size = Math.min(w, h);
        reach = Math.max(2, Math.round(size / 150f));
        stride = Math.max(1, size / 144);
    }

    /** 与手动校准共用左上、右下交叉点的像素坐标。 */
    static float[] locate(int[] pixels, int w, int h) {
        if (pixels == null || w < 180 || h < 180 || (long) w * h != pixels.length
                || Math.max(w, h) > 5L * Math.min(w, h)) return null;
        return new GridLocator(pixels, w, h).find();
    }

    // 中心在同一通道上同时亮于或暗于两侧，排除背景渐变和大色块的单边轮廓。
    private boolean stroke(int at, int offset) {
        int a = pixels[at - offset], b = pixels[at + offset], p = pixels[at];
        if (p == a || p == b) return false;
        return distinct(p >> 8 & 255, a >> 8 & 255, b >> 8 & 255)
                || distinct(p >> 16 & 255, a >> 16 & 255, b >> 16 & 255)
                || distinct(p & 255, a & 255, b & 255);
    }

    private static boolean distinct(int p, int a, int b) {
        return p >= Math.max(a, b) + 14 || p <= Math.min(a, b) - 14;
    }

    private float[] find() {
        // 沿线抽样、垂直于线逐像素扫描，单像素棋线也不会因缩放丢失。
        int[] files = new int[w], ranks = new int[h];
        for (int y = 0; y < h; y++) {
            if ((y & 63) == 0 && Thread.currentThread().isInterrupted()) throw new CancellationException();
            int base = y * w;
            if (y % stride == 0) {
                for (int x = reach; x < w - reach; x++) if (stroke(base + x, reach)) files[x]++;
            }
            if (y >= reach && y < h - reach) {
                for (int x = 0; x < w; x += stride) if (stroke(base + x, reach * w)) ranks[y]++;
            }
        }
        Axis x = fit(files, null);
        if (x == null) return null;
        Axis y = fit(ranks, x);
        return y == null ? null : new float[]{x.start, y.start, x.at(8), y.at(9)};
    }

    private static final class Axis {
        final float start, step;
        Axis(float start, float step) { this.start = start; this.step = step; }
        float at(float i) { return start + i * step; }
    }

    private Axis fit(int[] profile, Axis files) {
        int total = 0;
        for (int n : profile) total += n;
        int threshold = total / profile.length + size / (5 * stride);
        float[] peaks = new float[96];
        int n = 0;
        for (int i = 0; i < profile.length; i++) {
            if (profile[i] < threshold) continue;
            int start = i;
            // 浮雕棋线的明暗两侧可能隔一个像素。合并后取中心，避免交替对齐两边。
            while (i + 1 < profile.length) {
                if (profile[i + 1] >= threshold) i++;
                else if (i + 2 < profile.length && profile[i + 2] >= threshold) i += 2;
                else break;
            }
            if (i - start > 2 * reach) continue;
            if (n == peaks.length) return null; // 密集条纹，没有可辨认的单一棋盘
            peaks[n++] = (start + i) * .5f;
        }
        if (n < 8) return null;

        // 两端底线可能被整排棋子挡住，另用次外侧两行拟合，再以河界位置消除错行。
        int last = files == null ? 8 : 9;
        Axis best = null;
        float bestScore = -1;
        for (int inset = 0; inset <= (files == null ? 0 : 1); inset++) {
            for (int i = 0; i < n; i++) for (int j = i + 6; j < n; j++) {
                float pitch = (peaks[j] - peaks[i]) / (last - 2 * inset);
                if (pitch < Math.max(16, size * .067f) || pitch > size * .13f) continue;
                if (files != null && (files.step < pitch * .83f || files.step > pitch * 1.2f)) continue;
                float start = peaks[i] - inset * pitch;
                float tolerance = Math.max(1.5f, pitch * .06f);
                int matches = 0, k = 0;
                float error = 0;
                for (int line = 0; line <= last; line++) {
                    float expected = start + line * pitch;
                    while (k + 1 < n && peaks[k] + peaks[k + 1] < 2 * expected) k++;
                    float d = Math.abs(peaks[k] - expected);
                    if (d > tolerance) continue;
                    matches++;
                    error += d;
                }
                float score = matches - error / (tolerance * 10);
                if (matches < 8 || score <= bestScore || start < 0 || start + last * pitch > profile.length - 1) continue;
                Axis candidate = new Axis(start, pitch);
                if (files != null && !verify(files, candidate)) continue;
                best = candidate;
                bestScore = score;
            }
        }
        return best;
    }

    // 在相邻交点的中间取样，避免棋子、交叉点和宫线产生的孤立响应。
    private boolean verify(Axis files, Axis ranks) {
        int rows = 0, cols = 0, acrossRiver = 0;
        for (int r = 0; r < 10; r++) {
            int hits = 0;
            for (int c = 0; c < 8; c++) {
                if (line(files.at(c + .5f), ranks.at(r), false)) hits++;
            }
            if (hits >= 4) rows++;
        }
        if (rows < 8) return false;
        for (int c = 0; c < 9; c++) {
            int hits = 0;
            float x = files.at(c);
            for (int r = 0; r < 9; r++) {
                if (r != 4 && line(x, ranks.at(r + .5f), true)) hits++;
            }
            if (hits >= 4) cols++;
            if (c > 0 && c < 8 && line(x, ranks.at(4.5f), true)
                    && line(x, ranks.at(4.3f), true) && line(x, ranks.at(4.7f), true)) acrossRiver++;
        }
        // 普通表格、棋盘格没有楚河汉界的竖线断口。
        return cols >= 8 && acrossRiver <= 3;
    }

    private boolean line(float x, float y, boolean vertical) {
        int near = Math.max(1, reach / 2);
        int at = Math.round(vertical ? x : y);
        int limit = vertical ? w : h;
        int base = vertical ? Math.round(y) * w : Math.round(x);
        int step = vertical ? 1 : w;
        for (int i = Math.max(reach, at - near); i <= Math.min(limit - reach - 1, at + near); i++) {
            if (stroke(base + i * step, reach * step)) return true;
        }
        return false;
    }
}
