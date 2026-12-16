package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Replay cursor: arbitrary navigation and a trial branch isolated from the source record. */
public class ReplayCursorTest {
    private static List<String> fourMoves() {
        return new ArrayList<>(Arrays.asList("炮二平五", "马8进7", "马二进三", "车9平8"));
    }

    @Test public void standardRecordStartsAtZeroAndLeavesTheInputAlone() {
        List<String> source = fourMoves();
        ReplayCursor cursor = ReplayCursor.openStandard(source, false);
        assertTrue(cursor.ok());
        assertEquals(0, cursor.index());
        assertEquals(4, cursor.length());
        assertEquals(Fen.initialFen(), cursor.fen());
        assertEquals(Piece.Kind.RED, cursor.board().sideToMove());
        assertEquals("炮二平五", cursor.steps().get(0).token);
        assertEquals(Piece.Kind.RED, cursor.steps().get(0).mover);
        assertTrue(cursor.seek(3));
        assertEquals("马二进三", cursor.currentToken());
        assertEquals(Piece.Kind.BLACK, cursor.board().sideToMove());
        assertTrue(cursor.seek(0));
        assertEquals(fourMoves(), source);
        assertEquals(Fen.initialFen(), cursor.fen());
    }

    @Test public void arbitrarySeekRestoresCapturedPieces() {
        ReplayCursor cursor = ReplayCursor.openStandard(
                Arrays.asList("炮二平五", "马8进7", "炮五进四"), false);
        assertTrue(cursor.seek(3));
        assertEquals(Piece.Kind.RED, cursor.board().get(3, 4).kind());
        assertNull(cursor.board().get(7, 4));
        assertTrue(cursor.seek(1));
        assertEquals(Piece.Kind.BLACK, cursor.board().get(3, 4).kind());
        assertEquals(Piece.Kind.RED, cursor.board().get(7, 4).kind());
        assertTrue(cursor.seek(3));
        assertEquals(Piece.Kind.RED, cursor.board().get(3, 4).kind());
    }

    @Test public void trialMoveIsIsolatedAndUndoRestoresTheCursor() {
        ReplayCursor cursor = ReplayCursor.openStandard(fourMoves(), false);
        assertTrue(cursor.seek(1));
        String base = cursor.fen();
        assertTrue(cursor.tryMove(0, 7, 2, 6));
        assertEquals(1, cursor.index());
        assertEquals(1, cursor.trialDepth());
        assertEquals(Piece.Kind.RED, cursor.board().sideToMove());
        assertFalse(base.equals(cursor.fen()));
        assertEquals(Collections.singletonList("炮二平五"), cursor.tokens().subList(0, 1));
        assertTrue(cursor.undoTrial());
        assertEquals(0, cursor.trialDepth());
        assertEquals(base, cursor.fen());
        assertTrue(cursor.seek(2));
        assertEquals("马8进7", cursor.currentToken());
    }

    @Test public void exitTrialReturnsToTheRecordedStepAndNextStillWorks() {
        ReplayCursor cursor = ReplayCursor.openStandard(fourMoves(), false);
        assertTrue(cursor.seek(2));
        String base = cursor.fen();
        assertTrue(cursor.tryMove(6, 0, 5, 0));
        assertTrue(cursor.inTrial());
        cursor.exitTrial();
        assertFalse(cursor.inTrial());
        assertEquals(2, cursor.index());
        assertEquals(base, cursor.fen());
        assertTrue(cursor.seek(3));
        assertEquals("马二进三", cursor.currentToken());
    }

    @Test public void illegalOrWrongSideTrialMovesAreRejected() {
        ReplayCursor cursor = ReplayCursor.openStandard(fourMoves(), false);
        assertFalse("Black piece on Red's turn", cursor.tryMove(0, 0, 1, 0));
        assertFalse("Rook cannot move diagonally", cursor.tryMove(9, 0, 8, 4));
        assertEquals(0, cursor.trialDepth());
        assertEquals(Fen.initialFen(), cursor.fen());
    }

    @Test public void invalidTokenFailsWithItsIndexAndDoesNotStartPlayback() {
        ReplayCursor cursor = ReplayCursor.openStandard(
                Arrays.asList("炮二平五", "马三进四", "马8进7"), false);
        assertFalse(cursor.ok());
        assertEquals(2, cursor.failedIndex());
        assertEquals("马三进四", cursor.failedToken());
        assertTrue(cursor.message().contains("第 2 手"));
        assertTrue(cursor.message().contains("马三进四"));
        assertEquals(0, cursor.length());
        assertEquals(Fen.initialFen(), cursor.fen());
    }

    @Test public void sideSwapIsLabelledAndRejectedByAStrictStandardImport() {
        List<String> record = Arrays.asList("（换边）", "马8进7");
        ReplayCursor rejected = ReplayCursor.openStandard(record, false);
        assertFalse(rejected.ok());
        assertEquals(1, rejected.failedIndex());
        ReplayCursor cursor = ReplayCursor.openStandard(record, true);
        assertTrue(cursor.ok());
        assertTrue(cursor.hasSideSwap());
        assertTrue(cursor.steps().get(0).sideSwap);
        assertNull(cursor.steps().get(0).move);
        assertEquals(Piece.Kind.BLACK, cursor.steps().get(1).mover);
        assertTrue(cursor.seek(1));
        assertEquals(Piece.Kind.BLACK, cursor.board().sideToMove());
        assertNull(cursor.currentMove());
        assertTrue(cursor.seek(2));
        assertEquals(Piece.Kind.RED, cursor.board().sideToMove());
        assertEquals("马8进7", cursor.currentToken());
    }

    @Test public void currentPositionRootIsCopiedAndNavDoesNotTouchTheSourceBoard() {
        XiangqiBoard start = new XiangqiBoard();
        start.setupInitialPosition();
        assertTrue(ChineseNotation.apply(start, "炮二平五").ok);
        String startFen = Fen.encode(start);
        ReplayCursor cursor = ReplayCursor.openFrom(start, Collections.singletonList("马8进7"), true);
        assertTrue(cursor.ok());
        assertFalse(cursor.standardRoot());
        assertEquals(startFen, cursor.rootFen());
        assertEquals(startFen, cursor.fen());
        assertTrue(cursor.seek(1));
        assertEquals(Piece.Kind.RED, cursor.board().sideToMove());
        assertEquals(startFen, Fen.encode(start));
    }

    @Test public void emptyRecordIsValidButHasNoMoves() {
        ReplayCursor cursor = ReplayCursor.openStandard(Collections.emptyList(), false);
        assertTrue(cursor.ok());
        assertEquals(0, cursor.length());
        assertNull(cursor.currentToken());
        assertFalse(cursor.seek(1));
    }

    @Test public void stepDataCarriesMoverSideAndCoordinates() {
        ReplayCursor cursor = ReplayCursor.openStandard(fourMoves(), false);
        ChineseNotation.Move move = cursor.steps().get(3).move;
        assertNotNull(move);
        assertEquals(0, move.fromRow);
        assertEquals(8, move.fromCol);
        assertEquals(0, move.toRow);
        assertEquals(7, move.toCol);
        assertEquals(Piece.Kind.BLACK, cursor.steps().get(3).mover);
    }
}
