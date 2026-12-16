package com.qiyi.board.view;

/** Layout decision for an option row, kept pure so the narrow-screen rule can be unit tested. */
public final class RowFit {
    private RowFit() {}

    /**
     * True when title and value belong on one line. Otherwise the value is laid out
     * below as a whole block, never by splitting the last character off a short value.
     */
    public static boolean sideBySide(int available, int titleWidth, int valueWidth, int gap) {
        if (available <= 0 || titleWidth < 0 || valueWidth < 0) return false;
        if (valueWidth == 0) return titleWidth <= available;
        return (long) titleWidth + gap + valueWidth <= available;
    }
}
