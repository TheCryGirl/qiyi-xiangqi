package com.qiyi.board.result;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.*;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class XiangqiReviewTest {
    private final XiangqiBoard board = new XiangqiBoard();
    private final SearchPick pick = new SearchPick();

    private void line(int index, String... moves) {
        pick.merge(EngineResult.builder(7).multiPvIndex(index).depth(12)
                .score(31, EngineResult.ScoreKind.PIKAFISH_CP)
                .principalVariation(Arrays.asList(moves)).build());
    }

    @Test public void variationsAreRankedSparseAndDoNotChangeBoard() {
        board.setupInitialPosition();
        board.clearHistory();
        String before = Fen.encode(board);
        line(4, "b2e2");
        assertEquals("—", XiangqiReview.of(board, pick, PickText.State.PROGRESS).move);
        line(1, "h2e2", "h9g7", "h0g2");
        line(3, "h0g2");
        XiangqiReview review = XiangqiReview.of(board, pick, PickText.State.PROGRESS);
        assertEquals("炮二平五", review.move);
        assertEquals("馬8进7  馬二进三", review.continuation);
        assertEquals("31 cp", review.score);
        assertEquals(3, review.ranks.split("\n").length);
        assertTrue(review.ranks.startsWith("1  炮二平五"));
        assertTrue(review.ranks.contains("\n4  炮八平五"));
        assertEquals(before, Fen.encode(board));
        assertFalse(board.canUndo());
    }

    @Test public void invalidSameSideContinuationIsNotReinterpretedAsOpponentMove() {
        board.setupInitialPosition();
        line(1, "h2e2", "h0g2");
        assertEquals("—", XiangqiReview.of(board, pick, PickText.State.PROGRESS).continuation);
    }

    private String panel(PickText.State state) {
        return PickText.panel(pick, BoardKind.XIANGQI, 10, 9, state, PickText.boardLabels(BoardKind.XIANGQI));
    }

    @Test public void singleCandidateShowsEntireLineWhileSearchingStoppedAndFinished() {
        line(1, "h2e2", "h9g7", "h0g2", "i9h9", "i0h0");
        String pv = "首选 PV：h2e2 h9g7 h0g2 i9h9 i0h0";
        assertTrue(panel(PickText.State.PROGRESS).contains(pv));
        assertTrue(panel(PickText.State.STOPPED).contains(pv));
        pick.merge(EngineResult.builder(7).bestMove("h2e2").finalResult(true).build());
        pick.markFinished();
        assertTrue(panel(PickText.State.FINISHED).contains(pv));
    }

    @Test public void noLegalFinalClearsEvenPreviouslyReportedArrows() {
        board.setupInitialPosition();
        line(1, "h2e2");
        line(2, "b2e2");
        pick.merge(EngineResult.builder(7).bestMove("(none)").finalResult(true).build());
        pick.markFinished();
        assertTrue(XiangqiReview.of(board, pick, PickText.State.FINISHED).ranks.isEmpty());
        assertEquals("最终：引擎没有给出合法着法（结束行为 (none)），也没有深度、分值与 PV", panel(PickText.State.FINISHED));
        assertTrue(PickText.arrows(pick, PickText.State.FINISHED, BoardKind.XIANGQI, 10, 9).isEmpty());
    }

    @Test public void changedFinalMoveCannotBorrowScoreOrContinuation() {
        board.setupInitialPosition();
        line(1, "h2e2", "h9g7");
        pick.merge(EngineResult.builder(7).bestMove("b2e2").finalResult(true).build());
        pick.markFinished();
        XiangqiReview review = XiangqiReview.of(board, pick, PickText.State.FINISHED);
        assertEquals("炮八平五", review.move);
        assertTrue(panel(PickText.State.FINISHED).contains("历史 PV（非最终着法）：h2e2 h9g7"));
        assertFalse(panel(PickText.State.FINISHED).contains("首选 PV："));
        assertEquals("—", review.score);
        assertEquals("—", review.continuation);
        assertEquals("—", review.depth);
    }
}
