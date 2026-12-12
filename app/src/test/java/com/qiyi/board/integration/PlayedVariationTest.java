package com.qiyi.board.integration;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.*;
import com.qiyi.board.result.*;
import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

/** A real alternating sequence on the standard Xiangqi board; protocol squares are not screen squares. */
public class PlayedVariationTest {
    private String play(XiangqiBoard b, XiangqiInteraction game,int r,int c,int toR,int toC){
        Piece.Kind mover=b.sideToMove();game.tap(r,c);assertTrue(game.hasSelection());
        String uci=PvTrail.protocolMove(BoardKind.XIANGQI,game.selectedRow(),game.selectedCol(),toR,toC);
        assertTrue("fixture must be a legal move: "+uci,game.tap(toR,toC).boardChanged()); assertNotEquals(mover,b.sideToMove());return uci;
    }
    @Test public void matchingMovesImmediatelyPredictAndRequestSearchAtEveryNewPosition() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        XiangqiInteraction game = new XiangqiInteraction(board);
        FollowSession follow = new FollowSession();
        follow.startManual(Fen.encode(board), true);
        follow.noteFirstPick(board.kind(), "h2e2", 18, Arrays.asList("h2e2", "h9g7", "b0c2"));

        String cannon = play(board, game, 7, 7, 7, 4);
        String afterCannon = Fen.encode(board);
        assertEquals("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR b - - 0 1",
                afterCannon);
        assertTrue("红炮命中时仍要搜索实际新盘面", follow.onLegalMove(board.kind(), cannon, afterCannon));
        assertEquals("起算前就能提示黑方应着", "h9g7", follow.prediction());
        follow.beginAutoRound(afterCannon);
        assertEquals("起算不能清掉预测", "h9g7", follow.prediction());

        String blackHorse = play(board, game, 0, 7, 2, 6);
        String afterBlackHorse = Fen.encode(board);
        assertEquals("rnbakab1r/9/1c4nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR w - - 0 1",
                afterBlackHorse);
        assertTrue("前一轮尚未返回时，第二次命中也要续算",
                follow.onLegalMove(board.kind(), blackHorse, afterBlackHorse));
        follow.beginAutoRound(afterBlackHorse);
        assertEquals("b0c2", follow.prediction());

        assertTrue("变例末尾也要续算", follow.onLegalMove(board.kind(),
                play(board, game, 9, 1, 7, 2), Fen.encode(board)));
        assertNull(follow.prediction());
    }

    @Test public void differentBlackReplyDiscardsOldRedContinuation() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        FollowSession follow = new FollowSession();
        follow.startManual(Fen.encode(board), true);
        follow.noteFirstPick(board.kind(), "h2e2", 18, Arrays.asList("h2e2", "h9g7", "b0c2"));
        for (String notation : Arrays.asList("炮二平五", "卒3进1")) {
            ChineseNotation.Result played = ChineseNotation.apply(board, notation);
            assertTrue(played.message, played.ok);
            ChineseNotation.Move step = played.move;
            String actual = PvTrail.protocolMove(board.kind(), step.fromRow, step.fromCol, step.toRow, step.toCol);
            boolean needsSearch = follow.onLegalMove(board.kind(), actual, Fen.encode(board));
            if ("炮二平五".equals(notation)) {
                assertTrue("红炮命中后也必须自动分析", needsSearch);
                follow.beginAutoRound(Fen.encode(board));
                assertEquals("h9g7", follow.prediction());
            } else {
                assertTrue("黑方走卒而不是跳马，必须重算", needsSearch);
                assertNull("不能继续提示原先的红马", follow.prediction());
                follow.beginAutoRound(Fen.encode(board));
                assertNull("启动新一轮不会让旧线复活", follow.prediction());
                assertTrue(follow.active());
            }
        }
    }

    @Test public void bothSidesPlayFirstLineThenPredictionBecomesFreshFirstPick(){
        XiangqiBoard b=new XiangqiBoard();b.setupInitialPosition();XiangqiInteraction input=new XiangqiInteraction(b);
        BoardKind kind=b.kind(); FollowSession f=new FollowSession(); f.startManual(Fen.encode(b),true);
        // Red cannon h2e2, black horse h9g7, red horse b0c2, black rook i9h9.
        f.noteFirstPick(kind,"h2e2",18,Arrays.asList("h2e2","h9g7","b0c2","i9h9"));
        String a=play(b,input,7,7,7,4);assertEquals("h2e2",a); assertTrue(f.onLegalMove(kind,a,Fen.encode(b)));
        f.beginAutoRound(Fen.encode(b));
        assertEquals("h9g7",f.prediction());
        assertEquals(EngineResult.UNKNOWN,f.roundDepth());
        f.noteFirstPick(kind,"h9g7",1,Arrays.asList("h9g7")); // shallow reply shouldn't truncate a still matching forecast
        assertNull("同一着的本轮结果接替预测，而不是重叠两根箭头", f.prediction());
        String reply=play(b,input,0,7,2,6);assertEquals("h9g7",reply);assertTrue(f.onLegalMove(kind,reply,Fen.encode(b)));
        f.beginAutoRound(Fen.encode(b));assertEquals("b0c2",f.prediction());assertEquals(EngineResult.UNKNOWN,f.roundDepth());
        f.noteFirstPick(kind,"b0a2",4,Arrays.asList("b0a2","a9a8"));assertNull(f.prediction());assertEquals("b0a2",f.roundFirstMove());assertEquals(4,f.roundDepth());
        String different=play(b,input,9,1,7,2);assertTrue(f.onLegalMove(kind,different,Fen.encode(b)));assertNull(f.prediction());assertTrue(f.active());
    }
}
