package com.qiyi.board.model;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArchiveRecordTest {
    @Test public void exactReplayRestoresUndoAndSwapWithoutGuessing() {
        XiangqiBoard b = new XiangqiBoard(); b.setupInitialPosition();
        ChineseNotation.replay(b, "（换边） 馬8进7", true);
        b.clearHistory();
        assertTrue(RecordArchive.restoreHistory(b, Arrays.asList("（换边）", "馬8进7")));
        assertTrue(b.canUndo()); b.undo();
        assertEquals(Piece.Kind.BLACK, b.sideToMove());
        b.undo(); assertEquals(Piece.Kind.RED, b.sideToMove());
        assertFalse(b.canUndo());
    }
    @Test public void aSetupRecordCannotSilentlyBecomeAStandardGame() {
        XiangqiBoard b = new XiangqiBoard(); b.setupInitialPosition();
        b.set(9,0,null); ChineseNotation.apply(b, "炮二平五"); b.clearHistory();
        String fen = Fen.encode(b);
        assertFalse(RecordArchive.restoreHistory(b, Arrays.asList("炮二平五")));
        assertFalse(RecordArchive.matchesStandard(b, Arrays.asList("炮二平五")));
        assertEquals(fen, Fen.encode(b)); assertFalse(b.canUndo());
    }
}
