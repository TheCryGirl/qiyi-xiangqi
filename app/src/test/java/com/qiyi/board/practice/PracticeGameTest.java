package com.qiyi.board.practice;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.engine.protocol.PikafishProtocol;
import com.qiyi.board.model.Fen;
import com.qiyi.board.model.Piece;
import com.qiyi.board.practice.PracticeGame.Decision;
import com.qiyi.board.practice.PracticeGame.Policy;
import com.qiyi.board.result.SearchPick;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class PracticeGameTest {
    private static final String START = Fen.initialFen();
    private static final String RED_HORSE =
            "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1CN4C1/9/R1BAKABNR b - - 0 1";
    private static final String BOTH_HORSES =
            "r1bakabnr/9/1cn4c1/p1p1p1p1p/9/9/P1P1P1P1P/1CN4C1/9/R1BAKABNR w - - 0 1";
    private static final String[] CYCLE = {"b0c2", "b9c7", "c2b0", "c7b9"};

    private static PracticeGame after(int plies) {
        PracticeGame game = new PracticeGame(START);
        for (int i = 0; i < plies; i++) {
            String move = CYCLE[i % CYCLE.length];
            assertTrue(move, game.play(move));
        }
        return game;
    }

    @Test public void missedPairCommitsBothMovesAndCanUndoIndividually() {
        PracticeGame game=after(0);
        assertTrue(game.recoverPair(BOTH_HORSES));
        assertEquals(Arrays.asList("b0c2","b9c7"),game.protocolMoves());
        assertEquals(BOTH_HORSES,game.fen());
        assertTrue(game.undo());assertEquals(RED_HORSE,game.fen());
        assertTrue(game.undo());assertEquals(START,game.fen());
    }

    @Test public void impossibleOrWrongTurnDoesNotChangeHistory() {
        PracticeGame game=after(4);
        for(String target:new String[]{START,RED_HORSE,BOTH_HORSES.replace(" w "," b "),"bad fen",null}) {
            assertFalse(game.recoverPair(target));assertEquals(START,game.fen());
            assertEquals(4,game.notation().size());assertEquals(2,game.repetitions());
        }
    }

    @Test public void indistinguishablePawnRecapturesDoNotInventHistory() {
        String start="3k5/9/9/9/9/9/2ppp4/9/3N5/5K3 w";
        PracticeGame left=new PracticeGame(start),right=new PracticeGame(start);
        assertTrue(left.play("d1c3"));assertTrue(left.play("d3c3"));
        assertTrue(right.play("d1e3"));assertTrue(right.play("d3e3"));
        assertEquals(left.fen(),right.fen());
        PracticeGame observed=new PracticeGame(start);
        assertFalse(observed.recoverPair(left.fen()));assertTrue(observed.notation().isEmpty());
        assertEquals(new PracticeGame(start).fen(),observed.fen());
    }

    @Test public void hiddenRecaptureDestinationCanBeUnchanged() {
        String start="3k5/9/9/9/9/9/2pp5/9/3N5/5K3 w";
        PracticeGame actual=new PracticeGame(start),observed=new PracticeGame(start);
        assertTrue(actual.play("d1c3"));assertTrue(actual.play("d3c3"));
        assertTrue(observed.recoverPair(actual.fen()));assertEquals(actual.protocolMoves(),observed.protocolMoves());
    }

    @Test public void oneUndoRestoresTurnAndNotationNotTheEmptyBoardBeforeImport() {
        PracticeGame game = after(1);
        assertEquals(RED_HORSE, game.fen());
        assertEquals(Piece.Kind.BLACK, game.board().sideToMove());
        assertFalse(game.play("h0g2"));
        assertTrue(game.play("b9c7"));
        assertEquals(Arrays.asList("馬八进七", "馬2进3"), game.notation());
        assertTrue(game.undo());
        assertEquals(RED_HORSE, game.fen());
        assertEquals(Collections.singletonList("馬八进七"), game.notation());
        assertTrue(game.undo());
        assertEquals(START, game.fen());
        assertTrue(game.notation().isEmpty());
        assertFalse(game.undo());
    }

    @Test public void resumeRetainsOnlyThePlayedBranchAndRepetitionCounts() {
        PracticeGame game=after(5); game.undo();
        PracticeGame copy=new PracticeGame(game.initialFen());
        for(String uci:game.protocolMoves()) assertTrue(copy.play(uci));
        assertEquals(START,copy.fen());assertEquals(2,copy.repetitions());
        assertEquals(4,copy.notation().size());assertTrue(copy.undo());
        assertNotEquals(copy.fen(),game.fen());
    }

    @Test public void malformedOrIllegalMovesCannotChangeHistory() {
        PracticeGame game = after(0);
        for (String move : new String[]{null, "", "b0b0", "a0a0", "j0b1", "0000", "b0c2!",
                "a0a4", "b9c7", "b0b2", "a1a2"}) {
            assertFalse(move, game.play(move));
        }
        assertEquals(START, game.fen());
        assertFalse(game.undo());
        assertEquals(1, game.repetitions());
    }

    @Test public void invalidInitialPositionDoesNotStartPractice() {
        assertThrows(IllegalArgumentException.class, () -> new PracticeGame("bad fen"));
        assertThrows(IllegalArgumentException.class, () -> new PracticeGame(START.split(" ")[0]));
        assertThrows(IllegalArgumentException.class,
                () -> new PracticeGame("4k4/9/9/9/9/9/9/9/9/4K4 w"));
    }

    @Test public void callerCannotEditTheRecordedGameThroughSnapshots() {
        PracticeGame game = after(1);
        game.board().clearAll();
        assertEquals(RED_HORSE, game.fen());
        assertThrows(UnsupportedOperationException.class, () -> game.notation().clear());
        assertTrue(game.undo());
        assertEquals(START, game.fen());
    }

    @Test public void undoAndBranchDiscardFutureOccurrences() {
        PracticeGame game = after(8);
        assertEquals(3, game.repetitions());
        assertTrue(game.undo());
        assertEquals(2, game.repetitions());
        assertTrue(game.play("h9g7"));
        assertEquals(1, game.repetitions());
        assertTrue(game.undo());
        assertTrue(game.play("c7b9"));
        assertEquals(3, game.repetitions());
        assertEquals(8, game.notation().size());
    }

    @Test public void inferOnlyAdjacentScreensWithCorrectTurnWithoutPlaying() {
        PracticeGame game = after(0);
        assertEquals("b0c2", game.singleStepTo(RED_HORSE));
        assertNull(game.singleStepTo(RED_HORSE.replace(" b ", " w ")));
        assertNull(game.singleStepTo(START));
        assertNull(game.singleStepTo(BOTH_HORSES));
        assertNull(game.singleStepTo(BOTH_HORSES.replace(" w ", " b ")));
        assertNull(game.singleStepTo(RED_HORSE.replace("1CN4C1/9", "1C5C1/2N6")));
        assertNull(game.singleStepTo("bad fen"));
        assertNull(game.singleStepTo(null));
        assertEquals(START, game.fen());
        assertFalse(game.undo());
        assertTrue(game.play("b0c2"));
        assertEquals("b9c7", game.singleStepTo(BOTH_HORSES.replace("0 1", "1 2")));
        assertEquals(RED_HORSE, game.fen());
    }

    private static SearchPick search(String best, String... lines) {
        SearchPick pick = new SearchPick();
        for (String line : lines) {
            pick.merge(PikafishProtocol.parseLine("info " + line, 7).info());
        }
        if (best != null) pick.merge(PikafishProtocol.parseLine("bestmove " + best, 7).info());
        return pick;
    }

    private static final String RETURN = "depth 14 multipv 1 score cp 40 pv c7b9";
    private static final String ESCAPE = "depth 14 multipv 2 score cp 35 pv h9g7";

    @Test public void requiresALegalFinalMoveEvenIfPvOneIsPlayable() {
        PracticeGame game = after(7);
        assertNull(game.choose(null, Policy.ACTIVE).move);
        for (String best : new String[]{null, "0000", "(none)", "c7c7", "c7c8", "b0c2", "z9a5"}) {
            SearchPick pick = search(best, RETURN, ESCAPE);
            pick.markFinished();
            assertNull(best, game.choose(pick, Policy.ACTIVE).move);
        }
        assertEquals("c7b9", game.choose(search("c7b9"), Policy.ACTIVE).move);
        assertEquals(7, game.notation().size());
    }

    @Test public void warnsOnSecondOccurrenceThenDivertsBeforeThirdWithoutMutatingHistory() {
        SearchPick pick = search("c7b9", RETURN, ESCAPE);
        Decision warning = after(3).choose(pick, Policy.BALANCED);
        assertEquals("c7b9", warning.move);
        assertTrue(warning.reason.contains("重复"));
        PracticeGame game = after(7);
        String before = game.fen();
        Decision decision = game.choose(pick, Policy.BALANCED);
        assertEquals("c7b9", decision.best);
        assertEquals("h9g7", decision.move);
        assertTrue(decision.reason.contains("重复"));
        assertEquals(before, game.fen());
        assertEquals(7, game.notation().size());
        assertEquals(2, game.repetitions());
        assertTrue(game.play(decision.move));
        assertEquals("馬8进7", game.notation().get(7));
        assertEquals(1, game.repetitions());
        assertTrue(game.undo());
        assertTrue(game.undo());
        assertNull(game.choose(pick, Policy.ACTIVE).move);
    }

    @Test public void respectsFinalMoveInsteadOfBorrowingScoreFromDifferentPv() {
        PracticeGame game = after(7);
        SearchPick mismatch = search("c7b9", "depth 14 multipv 1 score cp 40 pv a6a5", ESCAPE);
        assertEquals("c7b9", game.choose(mismatch, Policy.ACTIVE).move);
        SearchPick differentIndex = search("c7b9", "depth 14 multipv 1 score cp 40 pv h9g7",
                "depth 14 multipv 2 score cp 40 pv c7b9");
        assertEquals("h9g7", game.choose(differentIndex, Policy.BALANCED).move);
        assertEquals("h9g7", game.choose(search("h9g7", RETURN, ESCAPE), Policy.ACTIVE).move);
    }

    @Test public void skipsIllegalWrongSideAndStaleMovesAndLimitsRanksToFive() {
        PracticeGame game = after(7);
        SearchPick pick = search("c7b9", RETURN,
                "depth 14 multipv 2 score cp 39 pv c7c7",
                "depth 14 multipv 3 score cp 38 pv b0c2",
                "depth 14 multipv 4 score cp 37 pv a9a5",
                "depth 14 multipv 6 score cp 35 pv h9g7");
        assertEquals("c7b9", game.choose(pick, Policy.BALANCED).move);
        pick.merge(PikafishProtocol.parseLine("info depth 14 multipv 5 score cp 36 pv a6a5", 6).info());
        assertEquals("c7b9", game.choose(pick, Policy.BALANCED).move);
        pick.merge(PikafishProtocol.parseLine("info depth 14 multipv 5 score cp 36 pv a6a5", 7).info());
        assertEquals("a6a5", game.choose(pick, Policy.BALANCED).move);
    }

    @Test public void rejectsUnknownBoundedMismatchedOrExpensiveAlternatives() {
        PracticeGame game = after(7);
        for (String bad : new String[]{"depth 14 multipv 2 pv h9g7", "multipv 2 score cp 39 pv h9g7",
                "depth 13 multipv 2 score cp 39 pv h9g7", "depth 14 multipv 2 score mate 2 pv h9g7",
                "depth 14 multipv 2 score cp 39 upperbound pv h9g7", "depth 14 multipv 2 score cp -500 pv h9g7",
                "depth 14 multipv 2 score cp 39 pv h9g7 a6a5", "depth 14 multipv 2 score cp 39 pv h9g7 a0a0"}) {
            assertEquals(bad, "c7b9", game.choose(search("c7b9", RETURN, bad), Policy.ACTIVE).move);
        }
        SearchPick mixed = search("c7b9", RETURN);
        mixed.merge(EngineResult.builder(7).multiPvIndex(2).depth(14).score(39, EngineResult.ScoreKind.RAPFI_EVAL)
                .principalVariation(Collections.singletonList("h9g7")).build());
        assertEquals("c7b9", game.choose(mixed, Policy.ACTIVE).move);
    }

    @Test public void mateDisadvantageOrNoComparableRootKeepsTheFinalMove() {
        PracticeGame game = after(7);
        for (String score : new String[]{"score mate 3", "score mate -3", "score cp -300", "",
                "score cp 0 lowerbound"}) {
            SearchPick pick = search("c7b9", "depth 14 multipv 1 " + score + " pv c7b9",
                    "depth 14 multipv 2 " + score + " pv h9g7", "depth 14 multipv 3 score cp 0 pv a6a5");
            assertEquals(score, "c7b9", game.choose(pick, Policy.ACTIVE).move);
        }
        assertEquals("c7b9", game.choose(search("c7b9", RETURN), Policy.ACTIVE).move);
    }

    @Test public void malformedReplyDoesNotHideARealFirstPlyRepetition() {
        SearchPick pick = search("c7b9", RETURN + " c7c7", ESCAPE);
        Decision decision = after(7).choose(pick, Policy.BALANCED);
        assertEquals("c7b9", decision.move);
        assertTrue(decision.reason.contains("重复"));
    }

    @Test public void doNotTradeAnEvenRepetitionForANegativeAlternative() {
        PracticeGame game=after(7);
        SearchPick pick=search("c7b9", "depth 14 multipv 1 score cp 0 pv c7b9",
                "depth 14 multipv 2 score cp -20 pv h9g7");
        assertEquals("c7b9",game.choose(pick,Policy.BALANCED).move);
    }

    @Test public void unknownScoreIsNotAnEqualAlternativeAtZeroCp() {
        SearchPick pick = search("c7b9", "depth 12 multipv 1 score cp 0 pv c7b9",
                "depth 12 multipv 2 pv h9g7");
        PracticeGame game = after(7);
        assertEquals("c7b9", game.choose(pick, Policy.CONSERVATIVE).move);
        pick.merge(PikafishProtocol.parseLine("info depth 12 multipv 2 score cp 0 pv h9g7", 7).info());
        assertEquals("h9g7", game.choose(pick, Policy.CONSERVATIVE).move);
    }

    @Test public void riskBudgetChangesWithPolicyButNeverDivertsFromAFreshLine() {
        SearchPick pick = search("c7b9", RETURN, "depth 14 multipv 2 score cp 5 pv h9g7");
        PracticeGame game = after(7);
        assertEquals("c7b9", game.choose(pick, Policy.CONSERVATIVE).move);
        assertEquals("h9g7", game.choose(pick, Policy.ACTIVE).move);
        assertEquals("h9g7", game.choose(search("h9g7", "depth 14 multipv 1 score cp 40 pv h9g7",
                "depth 14 multipv 2 score cp 40 pv a6a5"), Policy.ACTIVE).move);
    }

    @Test public void legalReplyCanCloseTheThirdCycleBeforeTheFirstPlyDoes() {
        PracticeGame game = after(6);
        String second = "depth 14 multipv 2 score cp 10 pv h0g2 h9g7";
        SearchPick pick = search("c2b0", "depth 14 multipv 1 score cp 12 pv c2b0 c7b9", second);
        assertEquals("h0g2", game.choose(pick, Policy.BALANCED).move);
        SearchPick truncated = search("c2b0", "depth 14 multipv 1 score cp 12 pv c2b0", second);
        assertEquals("c2b0", game.choose(truncated, Policy.BALANCED).move);
        assertEquals(BOTH_HORSES, game.fen());
    }

    @Test public void anAlternativeCannotReturnToHistoryThroughItsReply() {
        PracticeGame game = after(2);
        for (String move : new String[]{"h0g2", "c7e8", "g2h0", "e8c7", "c2b0"}) {
            assertTrue(move, game.play(move));
        }
        // 黑马退回后再走一轮，黑 c7e8 本身是新局面，红 b0c2 却还原了第 5 手。
        for (String move : new String[]{"c7b9", "b0c2", "b9c7", "c2b0"}) {
            assertTrue(move, game.play(move));
        }
        SearchPick pick = search("c7b9", RETURN, "depth 14 multipv 2 score cp 39 pv c7e8 b0c2",
                "depth 14 multipv 3 score cp 35 pv h9g7");
        assertEquals("h9g7", game.choose(pick, Policy.BALANCED).move);
    }

    @Test public void captureScreenAndUndoPreserveTheCapturedPiece() {
        PracticeGame game = after(0);
        String captured = "rCbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/7C1/9/RNBAKABNR b - - 0 1";
        assertEquals("b2b9", game.singleStepTo(captured));
        assertTrue(game.play("b2b9"));
        assertEquals(captured, game.fen());
        assertTrue(game.undo());
        assertEquals(START, game.fen());
    }
}
