package com.qiyi.board.assist;

import com.qiyi.board.model.BoardKind;
import com.qiyi.board.result.PickText;

/** Intersection centers in overlay-local pixels; no Android or window dependencies. */
final class ArrowGeometry {
    final float fromX, fromY, toX, toY, cell;
    final int intervals;

    private ArrowGeometry(float fromX, float fromY, float toX, float toY, float cell, int intervals) {
        this.fromX = fromX;
        this.fromY = fromY;
        this.toX = toX;
        this.toY = toY;
        this.cell = cell;
        this.intervals = intervals;
    }

    static ArrowGeometry map(String uci, boolean blackBottom, float[] corners, int originX, int originY) {
        if (corners == null || corners.length != 4) return null;
        for (float value : corners) {
            if (!Float.isFinite(value) || value < 0) return null;
        }
        float dx = (corners[2] - corners[0]) / 8f;
        float dy = (corners[3] - corners[1]) / 9f;
        if (dx < 1 || dy < 1) return null;
        int[] move = PickText.parse(BoardKind.XIANGQI, uci, 10, 9);
        if (move == null || (move[0] == move[2] && move[1] == move[3])) return null;

        // Flip around the physical board, never around the screen or the window.
        float x = (blackBottom ? corners[2] : corners[0]) - originX;
        float y = (blackBottom ? corners[3] : corners[1]) - originY;
        float cell = Math.min(dx, dy);
        if (blackBottom) {
            dx = -dx;
            dy = -dy;
        }
        // The GCD counts intervals between lattice points on the line, even on a stretched board.
        int intervals = Math.abs(move[2] - move[0]);
        int columns = Math.abs(move[3] - move[1]);
        while (columns != 0) {
            int remainder = intervals % columns;
            intervals = columns;
            columns = remainder;
        }
        return new ArrowGeometry(x + move[1] * dx, y + move[0] * dy,
                x + move[3] * dx, y + move[2] * dy, cell, intervals);
    }

    /** Cap LayoutParams.alpha itself, not just the paint or the View alpha. */
    static float windowAlpha(float systemLimit) {
        return systemLimit > 0 && systemLimit <= 1 ? Math.min(0.75f, systemLimit) : 0f;
    }
}
