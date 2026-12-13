package com.qiyi.board.vision;

/** Bound the source before allocating pixels, then ask the decoder for the exact aspect fit. */
final class PhotoSize {
    private static final int MAX_EDGE = 2000;
    final int width, height;

    PhotoSize(int sourceWidth, int sourceHeight) {
        int longest = Math.max(sourceWidth, sourceHeight);
        if (sourceWidth <= 0 || sourceHeight <= 0 || longest > 32768
                || (long) sourceWidth * sourceHeight > 64_000_000L) {
            throw new IllegalArgumentException("图片尺寸异常");
        }
        double scale = Math.min(1d, MAX_EDGE / (double) longest);
        width = (int) Math.round(sourceWidth * scale);
        height = (int) Math.round(sourceHeight * scale);
        // BoardReader rejects either axis below 180, including after scaling a long screenshot.
        if (width < 180 || height < 180) throw new IllegalArgumentException("图片过小或过窄");
    }
}
