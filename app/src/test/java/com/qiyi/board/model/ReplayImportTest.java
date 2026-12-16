package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Paste import validates on a copy, labels its root and never touches the main board. */
public class ReplayImportTest {
    @Test public void standardImportReturnsTheWholeRecordAndInitialRoot() {
        ReplayImport.Result result = ReplayImport.prepare(null,
                "1. 炮二平五 马8进7 2. 马二进三 车9平8", true);
        assertTrue(result.ok);
        assertEquals(4, result.tokens.size());
        assertEquals("炮二平五", result.tokens.get(0));
        assertEquals("车9平8", result.tokens.get(3));
        assertEquals(Fen.initialFen(), result.rootFen);
        assertTrue(result.standardRoot);
    }

    @Test public void currentImportUsesItsSnapshotAndLeavesTheSourceBoardAlone() {
        XiangqiBoard current = new XiangqiBoard();
        current.setupInitialPosition();
        assertTrue(ChineseNotation.apply(current, "炮二平五").ok);
        String before = Fen.encode(current);
        ReplayImport.Result result = ReplayImport.prepare(current, "马8进7", false);
        assertTrue(result.ok);
        assertEquals(before, result.rootFen);
        assertEquals(before, Fen.encode(current));
        assertEquals(1, result.tokens.size());
        assertFalse(result.standardRoot);
    }

    @Test public void invalidMiddleMoveFailsWithIndexAndKeepsTheSourceUntouched() {
        XiangqiBoard current = new XiangqiBoard();
        current.setupInitialPosition();
        String before = Fen.encode(current);
        ReplayImport.Result result = ReplayImport.prepare(current,
                "炮二平五 马三进四 马8进7", true);
        assertFalse(result.ok);
        assertTrue(result.message.contains("第 2 手"));
        assertTrue(result.message.contains("马三进四"));
        assertTrue(result.tokens.isEmpty());
        assertEquals(before, Fen.encode(current));
    }

    @Test public void blankRecordIsRejectedOnce() {
        assertFalse(ReplayImport.prepare(null, "   \n", true).ok);
        assertFalse(ReplayImport.prepare(null, null, true).ok);
    }

    @Test public void sideSwapIsAcceptedInBothStartModesWithinThePlayer() {
        ReplayImport.Result standard = ReplayImport.prepare(null, "（换边） 马8进7", true);
        assertTrue(standard.ok);
        assertTrue(standard.tokens.contains(ChineseNotation.SIDE_SWAP));
        XiangqiBoard current = new XiangqiBoard();
        current.setupInitialPosition();
        ReplayImport.Result fromCurrent = ReplayImport.prepare(current, "（换边） 马8进7", false);
        assertTrue(fromCurrent.ok);
        assertEquals(Fen.initialFen(), fromCurrent.rootFen);
    }

    @Test public void sideSwapOnlyRecordIsNotAcceptedAsAGame() {
        ReplayImport.Result result = ReplayImport.prepare(null, "（换边）", true);
        assertFalse(result.ok);
    }
}
