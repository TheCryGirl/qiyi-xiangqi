package com.qiyi.board.view;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RowFitTest {
    @Test public void normalWidthKeepsTitleAndValueOnOneLine() {
        assertTrue(RowFit.sideBySide(320, 110, 80, 12));
    }

    @Test public void narrowWidthMovesWholeValueBelowInsteadOfBreakingCharacters() {
        assertFalse(RowFit.sideBySide(180, 120, 80, 12));
    }

    @Test public void exactFitStillUsesOneLine() {
        assertTrue(RowFit.sideBySide(202, 110, 80, 12));
    }

    @Test public void longTitleOrNoWidthDoesNotClaimASideBySideFit() {
        assertFalse(RowFit.sideBySide(120, 200, 20, 12));
        assertFalse(RowFit.sideBySide(0, 10, 10, 12));
    }

    @Test public void emptyValueAlwaysFits() {
        assertTrue(RowFit.sideBySide(50, 45, 0, 12));
    }
}
