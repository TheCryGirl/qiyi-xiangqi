package com.qiyi.board.assist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ArrowGeometryTest {
    private static final float EPS = 0.001f;
    // 100 px per file, 120 px per rank. Position is relative to the display, not the window.
    private final float[] corners = {100, 400, 900, 1480};

    @Test public void redBottomMapsExtremeIntersectionsAndSubtractsBothWindowOffsets() {
        ArrowGeometry g = ArrowGeometry.map("a0i9", false, corners, 16, 74);
        assertNotNull(g);
        assertEquals(84, g.fromX, EPS);
        assertEquals(1406, g.fromY, EPS);
        assertEquals(884, g.toX, EPS);
        assertEquals(326, g.toY, EPS);
        assertEquals(100, g.cell, EPS);
    }

    @Test public void blackBottomRotatesBothEndsWithoutReversingTheMove() {
        ArrowGeometry g = ArrowGeometry.map("b2e2", true, corners, 0, 0);
        assertNotNull(g);
        assertEquals(800, g.fromX, EPS);
        assertEquals(640, g.fromY, EPS);
        assertEquals(500, g.toX, EPS);
        assertEquals(640, g.toY, EPS);
    }

    @Test public void fractionalNonSquareGridKeepsPrecisionAndUsesSmallerPitch() {
        float[] bounds = {0.5f, 2.25f, 804.5f, 816.75f};
        ArrowGeometry g = ArrowGeometry.map("h2i4", false, bounds, 0, 8);
        assertNotNull(g);
        assertEquals(704, g.fromX, EPS);
        assertEquals(627.75f, g.fromY, EPS);
        assertEquals(804.5f, g.toX, EPS);
        assertEquals(446.75f, g.toY, EPS);
        assertEquals(90.5f, g.cell, EPS);
    }

    @Test public void skipIntermediateGlyphsWithoutBreakingKnightMoves() {
        assertEquals(9, ArrowGeometry.map("a0a9", false, corners, 0, 0).intervals);
        assertEquals(5, ArrowGeometry.map("g2b2", true, corners, 0, 0).intervals);
        assertEquals(2, ArrowGeometry.map("c0e2", false, corners, 0, 0).intervals);
        assertEquals(1, ArrowGeometry.map("b0c2", true, corners, 0, 0).intervals);
    }

    @Test public void badMoveOrZeroLengthDoesNotLeaveAnArrow() {
        for (String move : new String[]{null, "", "a0", "b2e2q", "a:a2", "b1j1", "e3e3", "0000"}) {
            assertNull(move, ArrowGeometry.map(move, false, corners, 0, 0));
        }
    }

    @Test public void rejectsIncompleteNonFiniteOrCollapsedCalibration() {
        for (float[] bounds : new float[][]{null, {}, {1, 2, 3}, {1, 2, 30, 40, 50},
                {-1, 20, 30, 40}, {40, 20, 30, 40}, {0, 0, 7, 80}, {0, 0, 80, 8},
                {0, Float.NaN, 80, 90}, {0, 0, Float.POSITIVE_INFINITY, 90}}) {
            assertNull(ArrowGeometry.map("a0a1", false, bounds, 0, 0));
        }
    }

    @Test public void opacityRespectsLowerOfPlatformAndGuideLimits() {
        assertEquals(0.75f, ArrowGeometry.windowAlpha(1f), 0f);
        assertEquals(0.75f, ArrowGeometry.windowAlpha(0.8f), 0f);
        assertEquals(0.75f, ArrowGeometry.windowAlpha(0.75f), 0f);
        assertEquals(0.53f, ArrowGeometry.windowAlpha(0.53f), 0f);
        assertEquals(0f, ArrowGeometry.windowAlpha(0f), 0f);
    }

    @Test public void invalidOpacityLimitLeavesWindowTransparent() {
        assertEquals(0f, ArrowGeometry.windowAlpha(-0.1f), 0f);
        assertEquals(0f, ArrowGeometry.windowAlpha(Float.NaN), 0f);
        assertEquals(0f, ArrowGeometry.windowAlpha(Float.POSITIVE_INFINITY), 0f);
    }
}
