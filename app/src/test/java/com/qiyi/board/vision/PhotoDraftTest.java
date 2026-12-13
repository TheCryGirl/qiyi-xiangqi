package com.qiyi.board.vision;

import com.qiyi.board.model.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhotoDraftTest {
    private static final String START="RNBAKABNR/........./.C.....C./P.P.P.P.P/........./........./p.p.p.p.p/.c.....c./........./rnbakabnr".replace("/", "");
    @Test public void suspectSquareAndUnknownTurnMustBeResolvedBeforeUse() {
        boolean[] flags=new boolean[90];flags[4]=true;
        PhotoDraft draft=new PhotoDraft(START,true,flags);
        assertEquals(1,draft.remaining());
        assertThrows(IllegalStateException.class,draft::confirm);
        draft.turn(Piece.Kind.RED);
        assertThrows(IllegalStateException.class,draft::confirm);
        draft.edit(0,4,'K');assertEquals(Fen.initialFen(),draft.confirm());
        draft.flip();assertThrows(IllegalStateException.class,draft::confirm);
        draft.flip();draft.edit(9,4,'.');assertThrows(IllegalStateException.class,draft::confirm);
    }
    @Test public void blackCheckOnlyAcceptsBlackToMove() {
        String cells="RNBAKABNR/........./.C......./P.P.P.P.P/........./........./p.p.C.p.p/.c..c..../........./rnbakabnr".replace("/", "");
        PhotoDraft draft=new PhotoDraft(cells,true,new boolean[90]);
        draft.turn(Piece.Kind.RED);assertThrows(IllegalStateException.class,draft::confirm);
        draft.turn(Piece.Kind.BLACK);assertTrue(draft.confirm().contains(" b "));
    }
}
