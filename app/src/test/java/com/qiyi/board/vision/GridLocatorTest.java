package com.qiyi.board.vision;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class GridLocatorTest {
    private static final int W = 640, H = 1320;
    private static final float[] BOX = {43, 297, 589, 881};
    private static final int WOOD = 0xffe9be81, INK = 0xff684028, NIGHT = 0xff182842;

    // 非整数格距。线的两侧有细微纹理，盘外还有宽于棋盘的分隔线。
    private static int[] fixture(int surface, int stroke, int radius, boolean river) {
        int[] image = new int[W * H];
        Arrays.fill(image, 0xff7788aa);
        for (int y = 250; y < 930; y++) for (int x = 12; x < 628; x++) {
            image[y * W + x] = surface + ((x / 5 + y / 7) % 11 - 5) * 0x10101;
        }
        for (int r = 0; r < 10; r++) {
            int y = Math.round(BOX[1] + r * (BOX[3] - BOX[1]) / 9);
            for (int v = y - radius; v <= y + radius; v++) {
                Arrays.fill(image, v * W + 43, v * W + 590, stroke);
            }
        }
        for (int c = 0; c < 9; c++) {
            int x = Math.round(BOX[0] + c * (BOX[2] - BOX[0]) / 8);
            for (int y = 297; y <= 881; y++) {
                if (river && c != 0 && c != 8 && y > 557 && y < 621) continue;
                Arrays.fill(image, y * W + x - radius, y * W + x + radius + 1, stroke);
            }
        }
        for (int y : new int[]{30, 102, 174, 965, 1163}) Arrays.fill(image, y * W, y * W + W, INK);
        return image;
    }

    private static void disc(int[] pixels, int cx, int cy) {
        for (int v = -29; v <= 29; v++) for (int u = -29; u <= 29; u++) {
            if (u * u + v * v > 29 * 29) continue;
            pixels[(cy + v) * W + cx + u] = Math.abs(u) < 4 || Math.abs(v) < 4 ? INK : WOOD;
        }
    }

    @Test public void sparsePositionWithSinglePixelDarkStrokes() {
        int[] pixels = fixture(WOOD, INK, 0, true);
        disc(pixels, 316, 297);
        disc(pixels, 248, 881);
        assertArrayEquals(BOX, GridLocator.locate(pixels, W, H), 1f);
    }

    @Test public void brightStrokesOnDarkBoardWithPiecesAcrossTheRiver() {
        int[] pixels = fixture(NIGHT, 0xfff3ecd4, 1, true);
        for (int x : new int[]{111, 248, 453, 521}) {
            disc(pixels, x, 557);
            disc(pixels, x, 621);
        }
        assertArrayEquals(BOX, GridLocator.locate(pixels, W, H), 1f);
    }

    @Test public void blueChannelAloneCanDefineTheLines() {
        int[] pixels = fixture(0xff664490, 0xff6644b0, 1, true);
        assertArrayEquals(BOX, GridLocator.locate(pixels, W, H), 1f);
    }

    @Test public void obscuredBackRanksAreRecoveredFromInteriorRanks() {
        int[] pixels = fixture(WOOD, INK, 1, true);
        Arrays.fill(pixels, W * 284, W * 312, NIGHT);
        Arrays.fill(pixels, W * 867, W * 893, NIGHT);
        assertArrayEquals(BOX, GridLocator.locate(pixels, W, H), 1f);
    }

    @Test public void embossedLinesUseTheCentreBetweenHighlightAndShadow() {
        int[] strokes = fixture(WOOD, INK, 0, true);
        int[] pixels = new int[W * H];
        Arrays.fill(pixels, WOOD);
        for (int y = 297; y <= 881; y++) for (int x = 43; x <= 589; x++) {
            int p = y * W + x;
            if (strokes[p] != INK) continue;
            if (strokes[p - 1] == INK && strokes[p + 1] == INK) {
                pixels[p - W] = INK;
                pixels[p + W] = 0xffffffff;
            }
            if (strokes[p - W] == INK && strokes[p + W] == INK) {
                pixels[p - 1] = INK;
                pixels[p + 1] = 0xffffffff;
            }
        }
        assertArrayEquals(BOX, GridLocator.locate(pixels, W, H), .5f);
    }

    @Test public void extrapolationMustStayInsideTheLastPixel() {
        int w = 180, h = 185;
        int[] pixels = new int[w * h];
        Arrays.fill(pixels, WOOD);
        for (int y = 24; y <= 164; y += 20) Arrays.fill(pixels, y * w + 9, y * w + 170, INK);
        for (int x = 9; x <= 169; x += 20) for (int y = 4; y < h; y++) {
            if (x == 9 || x == 169 || y <= 84 || y >= 104) pixels[y * w + x] = INK;
        }
        assertArrayEquals(new float[]{9, 4, 169, 184}, GridLocator.locate(pixels, w, h), .1f);
        assertNull(GridLocator.locate(Arrays.copyOf(pixels, w * (h - 1)), w, h - 1));
    }

    @Test public void rejectsNonXiangqiGridAndUnrelatedRowsAndColumns() {
        assertNull(GridLocator.locate(fixture(WOOD, INK, 1, false), W, H));
        int[] ui = new int[W * H];
        for (int x = 30; x <= 590; x += 70) for (int y = 50; y <= 612; y++) ui[y * W + x] = WOOD;
        for (int y = 670; y < H; y += 70) Arrays.fill(ui, W * y, W * y + W, WOOD);
        assertNull(GridLocator.locate(ui, W, H));
    }

    @Test public void rejectsBlankFramesStripesAndInvalidInputs() {
        int[] ui = new int[W * H];
        Arrays.fill(ui, WOOD);
        assertNull(GridLocator.locate(ui, W, H));
        for (int y = 50; y < H; y += 64) Arrays.fill(ui, W * y, W * (y + 1), INK);
        assertNull(GridLocator.locate(ui, W, H));
        assertNull(GridLocator.locate(ui, W, H + 1));
        assertNull(GridLocator.locate(null, W, H));
    }
}
