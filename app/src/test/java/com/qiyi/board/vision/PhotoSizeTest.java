package com.qiyi.board.vision;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class PhotoSizeTest {
    @Test public void preservesDetailWithoutUpscalingOrPowerOfTwoRounding() {
        size(720, 1280, 720, 1280);
        size(1080, 2400, 900, 2000);
        size(2400, 1080, 2000, 900);
        size(1440, 3201, 900, 2000);
        size(8000, 6000, 2000, 1500);
    }

    @Test public void decodedImageMustMeetReaderMinimumOnBothAxes() {
        size(360, 4000, 180, 2000);
        assertThrows(IllegalArgumentException.class, () -> new PhotoSize(358, 4000));
        assertThrows(IllegalArgumentException.class, () -> new PhotoSize(300, 179));
    }

    @Test public void rejectsBadOrExcessiveDimensionsBeforeDecodeIncludingOverflow() {
        assertThrows(IllegalArgumentException.class, () -> new PhotoSize(-1, 100));
        assertThrows(IllegalArgumentException.class, () -> new PhotoSize(100, 0));
        assertThrows(IllegalArgumentException.class, () -> new PhotoSize(1, 2000));
        assertThrows(IllegalArgumentException.class, () -> new PhotoSize(16000, 16000));
        assertThrows(IllegalArgumentException.class, () -> new PhotoSize(65536, 65536));
        assertThrows(IllegalArgumentException.class, () -> new PhotoSize(Integer.MAX_VALUE, 100));
    }

    private void size(int width, int height, int expectedWidth, int expectedHeight) {
        PhotoSize target = new PhotoSize(width, height);
        assertEquals(expectedWidth, target.width);
        assertEquals(expectedHeight, target.height);
    }
}
