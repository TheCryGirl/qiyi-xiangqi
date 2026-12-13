package com.qiyi.board.vision;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CalibrationGeometryTest {
    private static final float EPS = 0.001f;
    private final CalibrationGeometry grid = new CalibrationGeometry(1000, 2000);

    @Test public void fitCenterChangesOnlyProjectionAndDividesIntoEightByNineIntervals() {
        grid.setCorners(100, 400, 900, 1480);
        grid.fit(800, 1000); // 500 × 1000，左右各留 150
        assertEquals(150, grid.viewX(0), EPS);
        assertEquals(650, grid.viewX(1000), EPS);
        assertEquals(200, grid.column(0), EPS);
        assertEquals(400, grid.column(4), EPS);
        assertEquals(600, grid.column(8), EPS);
        assertEquals(200, grid.row(0), EPS);
        assertEquals(500, grid.row(5), EPS);
        assertEquals(740, grid.row(9), EPS);
        grid.fit(0, 0);
        assertFalse(grid.begin(0, 0, 24));
        grid.fit(400, 1000); // 400 × 800，上下各留 100
        assertEquals(40, grid.column(0), EPS);
        assertEquals(260, grid.row(0), EPS);
        assertEquals(692, grid.row(9), EPS);
        assertArrayEquals(new float[]{100, 400, 900, 1480}, grid.corners(), EPS);
    }

    @Test public void cornersAreDefensiveAndInvalidInputCannotPoisonState() {
        grid.setCorners(1.25f, 4, 970, 1900.75f);
        grid.corners()[0] = 42;
        assertThrows(IllegalArgumentException.class, () -> grid.setCorners(Float.NaN, 1, 900, 900));
        assertThrows(IllegalArgumentException.class, () -> grid.setCorners(4, 5, 3, 10));
        assertThrows(IllegalArgumentException.class, () -> grid.setCorners(4, 5, 900, 2100));
        assertArrayEquals(new float[]{1.25f, 4, 970, 1900.75f}, grid.corners(), EPS);
    }

    @Test public void acceptsFractionalCentersInsideLastPixelFromReader() {
        grid.setCorners(5, 400, 999.25f, 1999.125f);
        assertArrayEquals(new float[]{5, 400, 999.25f, 1999.125f}, grid.corners(), EPS);
        assertThrows(IllegalArgumentException.class, () -> grid.setCorners(5, 400, 1000, 1999));
    }

    @Test public void tapsIgnoreLetterboxAndRetainSelectionAcrossResize() {
        grid.fit(800, 1000);
        assertFalse(grid.begin(40, 450, 24));
        tap(210, 180);
        grid.fit(400, 1000);
        assertFalse(grid.begin(200, 20, 24));
        tap(340, 780);
        assertArrayEquals(new float[]{120, 360, 850, 1700}, grid.corners(), EPS);
        tap(80, 300);
        assertArrayEquals(new float[]{200, 500, 850, 1700}, grid.corners(), EPS);
    }

    @Test public void newBoardCanBeEntirelyBelowPreviousBoard() {
        grid.fit(1000, 2000);
        grid.setCorners(10, 80, 650, 800);
        tap(100, 1000);
        tap(900, 1900);
        assertArrayEquals(new float[]{100, 1000, 900, 1900}, grid.corners(), EPS);
    }

    @Test public void fourHandlesKeepOppositeCornerAndFingerOffset() {
        grid.fit(800, 1000);
        grid.setCorners(100, 400, 900, 1480);
        drag(205, 210, 230, 190);
        assertArrayEquals(new float[]{150, 360, 900, 1480}, grid.corners(), EPS);
        drag(600, 180, 575, 190);
        assertArrayEquals(new float[]{150, 380, 850, 1480}, grid.corners(), EPS);
        drag(225, 740, 200, 720);
        assertArrayEquals(new float[]{100, 380, 850, 1440}, grid.corners(), EPS);
        drag(575, 720, 700, 1200);
        assertArrayEquals(new float[]{100, 380, 999, 1999}, grid.corners(), EPS);
    }

    @Test public void crossingDragStaysOrderedAndCancelRollsBackPreview() {
        grid.fit(1000, 2000);
        grid.setCorners(100, 400, 900, 1480);
        assertTrue(grid.begin(100, 400, 24));
        grid.move(950, 1600);
        float[] preview = grid.corners();
        assertTrue(preview[0] > 100 && preview[0] < 900);
        assertTrue(preview[1] > 400 && preview[1] < 1480);
        grid.cancel();
        assertArrayEquals(new float[]{100, 400, 900, 1480}, grid.corners(), EPS);
        tap(150, 350);
        assertArrayEquals(new float[]{150, 350, 900, 1480}, grid.corners(), EPS);
    }

    private void tap(float x, float y) {
        assertTrue(grid.begin(x, y, 24));
        grid.finish(x, y, false);
    }

    private void drag(float x, float y, float endX, float endY) {
        assertTrue(grid.begin(x, y, 24));
        grid.move(endX, endY);
        grid.finish(endX, endY, true);
    }
}
