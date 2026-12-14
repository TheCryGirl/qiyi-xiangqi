package com.qiyi.board.assist;

import com.qiyi.board.engine.protocol.PikafishProtocol;
import com.qiyi.board.model.Fen;
import com.qiyi.board.practice.PracticeGame;
import com.qiyi.board.result.SearchPick;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static com.qiyi.board.assist.PositionTracker.State.*;
import static com.qiyi.board.model.Piece.Kind.BLACK;
import static com.qiyi.board.model.Piece.Kind.RED;
import static org.junit.Assert.*;

public class PositionTrackerTest {
    private static final String START = "rnbakabnr" + "........." + ".c.....c." + "p.p.p.p.p" + "........."
            + "........." + "P.P.P.P.P" + ".C.....C." + "........." + "RNBAKABNR";
    private static final String RED_OUT = START.replace("RNBA", "R.BA").replace(".C.....C.", ".CN....C.");
    private static final String BLACK_OUT = START.replace("rnba", "r.ba").replace(".c.....c.", ".cn....c.");
    private static final String BOTH_OUT = RED_OUT.replace("rnba", "r.ba").replace(".c.....c.", ".cn....c.");
    private static final float[] GRID = {40, 120, 840, 1020};
    private final PositionTracker tracker = new PositionTracker(RED, null);

    private PositionTracker.State frame(String cells) {
        return tracker.accept(cells, false, GRID);
    }

    private void confirm(String cells, PositionTracker.State expected) {
        assertEquals(UNSTABLE, frame(cells));
        assertEquals(expected, frame(cells));
    }

    private static String flipped(String cells) {
        return new StringBuilder(cells).reverse().toString();
    }

    @Test public void needsTwoMatchingFramesAndDoesNotCountDuplicatesAsMoves() {
        assertEquals(UNSTABLE, frame(RED_OUT));
        assertEquals(UNSTABLE, frame(START));
        assertNull(tracker.game());
        assertEquals(MY_TURN, frame(START));
        assertEquals(MY_TURN, frame(START));
        assertEquals(Fen.initialFen(), tracker.game().fen());
        assertTrue(tracker.game().protocolMoves().isEmpty());
        assertEquals(1, tracker.game().repetitions());
    }

    @Test public void followsActualMoveInsteadOfRecommendationAndKeepsHistoryAcrossReplies() {
        confirm(START, MY_TURN);
        SearchPick pick = new SearchPick();
        pick.merge(PikafishProtocol.parseLine("bestmove h0g2", 1).info());
        assertEquals("h0g2", tracker.game().choose(pick, PracticeGame.Policy.BALANCED).move);
        assertEquals(UNSTABLE, frame(RED_OUT));
        assertEquals(Fen.initialFen(), tracker.game().fen());
        assertEquals(WAITING, frame(RED_OUT));
        assertEquals(WAITING, frame(RED_OUT));
        assertEquals(Collections.singletonList("b0c2"), tracker.game().protocolMoves());
        confirm(BOTH_OUT, MY_TURN);
        confirm(BLACK_OUT, WAITING);
        confirm(START, MY_TURN);
        assertEquals(Arrays.asList("b0c2", "b9c7", "c2b0", "c7b9"), tracker.game().protocolMoves());
        assertEquals(Fen.initialFen(), tracker.game().fen());
        assertEquals(2, tracker.game().repetitions());
    }

    @Test public void blackBottomChangesPlayerAndCoordinatesNotTurn() {
        assertEquals(UNSTABLE, tracker.accept(flipped(START), true, GRID));
        assertEquals(WAITING, tracker.accept(flipped(START), true, GRID));
        assertEquals(Fen.initialFen(), tracker.game().fen());
        assertEquals(UNSTABLE, tracker.accept(flipped(RED_OUT), true, GRID));
        assertEquals(MY_TURN, tracker.accept(flipped(RED_OUT), true, GRID));
        assertEquals(Collections.singletonList("b0c2"), tracker.game().protocolMoves());
        assertEquals(BLACK, tracker.game().board().sideToMove());
    }

    @Test public void explicitPlayerCanBeOnTopAndBlackCanMoveFirst() {
        tracker.reset(BLACK, BLACK);
        confirm(START, MY_TURN);
        confirm(BLACK_OUT, WAITING);
        assertEquals(Collections.singletonList("b9c7"), tracker.game().protocolMoves());
        assertEquals(RED, tracker.game().board().sideToMove());
    }

    @Test public void confirmedCaptureIsRecordedOnlyOnce() {
        confirm(START, MY_TURN);
        String capture = START.replace("rnba", "rCba").replace(".C.....C.", ".......C.");
        confirm(capture, WAITING);
        assertEquals(WAITING, frame(capture));
        assertEquals(Collections.singletonList("b2b9"), tracker.game().protocolMoves());
        assertEquals(Fen.initialFen(), tracker.game().initialFen());
    }

    @Test public void lossBreaksThePairButOneLostFrameDoesNotDiscardHistory() {
        confirm(START, MY_TURN);
        assertEquals(UNSTABLE, frame(RED_OUT));
        assertEquals(UNSTABLE, tracker.missing());
        assertEquals(UNSTABLE, frame(RED_OUT));
        assertEquals(Fen.initialFen(), tracker.game().fen());
        assertEquals(WAITING, frame(RED_OUT));
        assertEquals(UNSTABLE, tracker.missing());
        confirm(RED_OUT, WAITING);
        assertEquals(Collections.singletonList("b0c2"), tracker.game().protocolMoves());
    }

    @Test public void repeatedLossLocksUntilResetAndRetainsTheOriginalGame() {
        confirm(START, MY_TURN);
        confirm(RED_OUT, WAITING);
        PracticeGame original = tracker.game();
        assertEquals(UNSTABLE, tracker.missing());
        assertEquals(PAUSED, tracker.missing());
        String reason = tracker.reason();
        assertFalse(reason.isEmpty());
        assertEquals(PAUSED, frame(BOTH_OUT));
        assertEquals(PAUSED, frame(BOTH_OUT));
        assertEquals(PAUSED, tracker.missing());
        assertEquals(reason, tracker.reason());
        tracker.reset(RED, RED);
        assertNull(tracker.game());
        assertTrue(tracker.reason().isEmpty());
        confirm(BOTH_OUT, MY_TURN);
        assertTrue(tracker.game().protocolMoves().isEmpty());
        assertEquals(Collections.singletonList("b0c2"), original.protocolMoves());
        assertEquals(BLACK, original.board().sideToMove());
    }

    @Test public void wrongSideOrSkippedReplyCannotAdvanceOrReplaceGame() {
        for (String unexpected : new String[]{BLACK_OUT, BOTH_OUT, START.replace('K', '.'),
                START.replace(".........RNBA", ".N.......R.BA")}) {
            tracker.reset(RED, null);
            confirm(START, MY_TURN);
            confirm(unexpected, PAUSED);
            assertFalse(tracker.reason().isEmpty());
            assertEquals(PAUSED, frame(START));
            assertEquals(PAUSED, frame(START));
            assertEquals(Fen.initialFen(), tracker.game().fen());
            assertTrue(tracker.game().protocolMoves().isEmpty());
        }
    }

    @Test public void singleBadReadingDoesNotCommitOrLock() {
        confirm(START, MY_TURN);
        assertEquals(UNSTABLE, frame(START.replace('K', '?')));
        confirm(START, MY_TURN);
        assertEquals(UNSTABLE, frame(BLACK_OUT));
        confirm(RED_OUT, WAITING);
        assertEquals(Collections.singletonList("b0c2"), tracker.game().protocolMoves());
    }

    @Test public void invalidInitialScreensNeverCreateAGame() {
        for (String invalid : new String[]{START.replace('k', '.'), START.replace('r', '?'), "", null}) {
            tracker.reset(RED, null);
            confirm(invalid, PAUSED);
            assertNull(tracker.game());
            assertFalse(tracker.reason().isEmpty());
        }
    }

    @Test public void flipEvenWithIdenticalNormalizedBoardLocksUntilRecalibrated() {
        confirm(START, MY_TURN);
        assertEquals(PAUSED, tracker.accept(flipped(START), true, GRID));
        assertEquals(PAUSED, frame(START));
        tracker.reset(BLACK, null);
        assertEquals(UNSTABLE, tracker.accept(flipped(START), true, GRID));
        assertEquals(MY_TURN, tracker.accept(flipped(START), true, GRID));
    }

    @Test public void toleratesJitterButDetectsMovementEvenWithReusedCornerArray() {
        float[] corners = GRID.clone();
        assertEquals(UNSTABLE, tracker.accept(START, false, corners));
        corners[1] += 2;
        assertEquals(MY_TURN, tracker.accept(START, false, corners));
        corners[0] += 3;
        assertEquals(MY_TURN, tracker.accept(START, false, corners));
        corners[1] += 90;
        corners[3] += 90;
        assertEquals(PAUSED, tracker.accept(START, false, corners));
        assertEquals(PAUSED, frame(START));
        assertEquals(Fen.initialFen(), tracker.game().fen());
    }

    @Test public void cannotStartWithoutAnExplicitXiangqiTurn() {
        assertThrows(IllegalArgumentException.class, () -> new PositionTracker(null, null));
        assertThrows(IllegalArgumentException.class, () -> tracker.reset(RED, com.qiyi.board.model.Piece.Kind.WHITE));
    }

    @Test public void firstPairMustAgreeOnGeometryAsWellAsCells() {
        float[] shifted = {140, 120, 940, 1020};
        assertEquals(UNSTABLE, frame(START));
        assertEquals(UNSTABLE, tracker.accept(START, false, shifted));
        assertNull(tracker.game());
        assertEquals(MY_TURN, tracker.accept(START, false, shifted));
    }

    @Test public void malformedCornersCountAsMissingNotAsAStableBoard() {
        assertEquals(UNSTABLE, tracker.accept(START, false, null));
        assertEquals(PAUSED, tracker.accept(START, false, new float[]{0, 0, Float.NaN, 900}));
        assertNull(tracker.game());
    }

    private PositionTracker.Observation look(String cells) {
        return tracker.observe(cells, false, GRID);
    }

    @Test public void observeToleratesIllegalFramesAndResumesFromTheConfirmedBoard() {
        assertEquals(UNSTABLE, look(START).state);
        assertEquals(MY_TURN, look(START).state);
        String misread = START.replaceFirst("r", "p");
        PositionTracker.Observation first = look(misread);
        PositionTracker.Observation second = look(misread);
        assertEquals(UNSTABLE, first.state);
        assertEquals(UNSTABLE, second.state);
        assertTrue(second.anomalies > first.anomalies);
        assertTrue(tracker.reason().isEmpty());
        assertEquals(Fen.initialFen(), tracker.game().fen());
        assertTrue(tracker.game().protocolMoves().isEmpty());
        assertEquals(UNSTABLE, look(START).state);
        PositionTracker.Observation back = look(START);
        assertEquals(MY_TURN, back.state);
        assertEquals(0, back.anomalies);
    }

    @Test public void observeCommitsOnlyAConfirmedSingleLegalStep() {
        look(START);
        assertEquals(MY_TURN, look(START).state);
        assertEquals(UNSTABLE, look(RED_OUT).state);
        PositionTracker.Observation committed = look(RED_OUT);
        assertEquals(WAITING, committed.state);
        assertEquals(0, committed.anomalies);
        assertEquals(Collections.singletonList("b0c2"), tracker.game().protocolMoves());
        assertEquals(BLACK, tracker.game().board().sideToMove());
    }

    @Test public void uniqueTwoPlyGapResumesAfterTheLimitWithoutGuessingTheReply() {
        look(START); look(START);
        for (int i = 0; i < 8; i++) tracker.observeMissing();
        assertEquals(PAUSED, tracker.observeMissing().state);
        assertEquals(PAUSED, look(BOTH_OUT).state);
        assertEquals(PAUSED, look(BOTH_OUT).state);
        PositionTracker.Observation resumed = look(BOTH_OUT);
        assertEquals(resumed.detail, MY_TURN, resumed.state);
        assertEquals(0, resumed.anomalies);
        assertTrue(tracker.reason().isEmpty());
        assertEquals(Arrays.asList("b0c2", "b9c7"), tracker.game().protocolMoves());
        assertEquals(RED, tracker.game().board().sideToMove());
    }

    @Test public void onePlyWaitsForFreshFramesAndMalformedBoardNeverCommits() {
        look(START); look(START);
        for (int i = 0; i < 8; i++) tracker.observeMissing();
        assertEquals(PAUSED, tracker.observeMissing().state);
        assertEquals(PAUSED, look(RED_OUT).state);
        assertEquals(PAUSED, look(RED_OUT).state);
        assertTrue(tracker.game().protocolMoves().isEmpty());
        assertEquals(WAITING,look(RED_OUT).state);
        assertEquals(Collections.singletonList("b0c2"),tracker.game().protocolMoves());
        tracker.reset(RED, null);
        look(START); look(START);
        String fork = START.replace("RNBAKABNR", "R1BAKABNR").replace(".C.....C.", ".CN...NC.");
        for (int i = 0; i < 8; i++) tracker.observeMissing();
        assertEquals(PAUSED, tracker.observeMissing().state);
        assertEquals(PAUSED, look(fork).state);
        assertEquals(PAUSED, look(fork).state);
        assertEquals(PAUSED, look(fork).state);
        assertTrue(tracker.game().protocolMoves().isEmpty());
    }

    @Test public void missingDuringRecoveryBreaksTheCandidateStreak() {
        look(START);look(START);
        for(int i=0;i<8;i++)tracker.observeMissing();
        look(BOTH_OUT);look(BOTH_OUT);tracker.observeMissing();
        assertEquals(PAUSED,look(BOTH_OUT).state);
        assertEquals(PAUSED,look(BOTH_OUT).state);
        assertTrue(tracker.game().notation().isEmpty());
        assertEquals(MY_TURN,look(BOTH_OUT).state);
        assertEquals(MY_TURN,look(BOTH_OUT).state);
        assertEquals(2,tracker.game().protocolMoves().size());
    }

    @Test public void observePausesAfterEightConsecutiveAnomaliesAndKeepsTheGame() {
        look(START);
        look(START);
        String first = START.replaceFirst("r", "p");
        String second = START.replaceFirst("n", "b");
        PositionTracker.Observation last = null;
        for (int i = 0; i < 8; i++) {
            last = look(i % 2 == 0 ? first : second);
            if (i < 7) assertEquals(UNSTABLE, last.state);
        }
        assertEquals(PAUSED, last.state);
        assertFalse(tracker.reason().isEmpty());
        assertEquals(PAUSED, look(START).state);
        assertEquals(Fen.initialFen(), tracker.game().fen());
    }

    @Test public void observeStillPausesImmediatelyOnFlipOrLargeShift() {
        look(START);
        look(START);
        assertEquals(PAUSED, tracker.observe(START, true, GRID).state);
        assertTrue(tracker.reason().contains("翻转"));
        tracker.reset(RED, null);
        look(START);
        look(START);
        float[] far = {400, 900, 1500, 2200};
        assertEquals(PAUSED, tracker.observe(START, false, far).state);
        assertTrue(tracker.reason().contains("位置变化"));
    }

    @Test public void observeMissingToleratesBriefLossWithoutLosingHistory() {
        look(START);
        look(START);
        assertEquals(UNSTABLE, tracker.observeMissing().state);
        assertEquals(UNSTABLE, tracker.observeMissing().state);
        assertTrue(tracker.reason().isEmpty());
        assertEquals(Fen.initialFen(), tracker.game().fen());
        assertEquals(UNSTABLE, look(START).state);
        assertEquals(MY_TURN, look(START).state);
    }

    @Test public void observeWaitsForAStableOpeningAndToleratesBadFirstReadings() {
        String invalid = START.replace('K', '?');
        assertEquals(UNSTABLE, look(invalid).state);
        assertEquals(UNSTABLE, look(invalid).state);
        assertTrue(tracker.reason().isEmpty());
        assertNull(tracker.game());
        assertEquals(UNSTABLE, look(START).state);
        assertEquals(MY_TURN, look(START).state);
        assertEquals(Fen.initialFen(), tracker.game().fen());
    }

    @Test public void observeKeepsWaitingWhenTheBoardIsStillMissing() {
        PositionTracker.Observation waiting = tracker.observeMissing();
        assertEquals(UNSTABLE, waiting.state);
        assertTrue(waiting.detail.contains("等待"));
        assertTrue(waiting.missing);
        assertTrue(tracker.reason().isEmpty());
        assertNull(tracker.game());
    }

    @Test public void invalidOpeningReasonIncludesTheSpecificPieceCount(){
        String sixth=START.replaceFirst("r", "p");
        for(int i=0;i<9;i++)look(sixth);
        assertTrue(tracker.reason(),tracker.reason().contains("6"));
        assertTrue(tracker.reason(),tracker.reason().contains("卒"));
        assertNull(tracker.game());
    }

    @Test public void observeLimitReasonCarriesTheLastSpecificAnomaly() {
        look(START);
        look(START);
        String misread = START.replaceFirst("r", "p");
        for (int i = 0; i < 8; i++) look(misread);
        assertTrue(tracker.reason(), tracker.reason().contains("连续 8 帧"));
        assertTrue(tracker.reason(), tracker.reason().contains("唯一合法一步"));
        assertEquals(PAUSED, look(START).state);
    }

    @Test public void observeMissingCarriesTheRecognitionProblem() {
        look(START);
        look(START);
        PositionTracker.Observation first = tracker.observeMissing("方向不确定");
        assertEquals(UNSTABLE, first.state);
        assertTrue(first.missing);
        assertTrue(first.detail.contains("方向不确定"));
        for (int i = 0; i < 7; i++) tracker.observeMissing("方向不确定");
        assertTrue(tracker.reason(), tracker.reason().contains("方向不确定"));
        assertTrue(tracker.reason(), tracker.reason().contains("连续 8 帧"));
    }

    @Test public void observeSevenAnomaliesThenTheConfirmedBoardDoesNotLockOnTheFirstFrame() {
        look(START);
        look(START);
        for (int i = 0; i < 7; i++) tracker.observeMissing();
        assertTrue(tracker.reason().isEmpty());
        PositionTracker.Observation back = look(START);
        assertEquals(UNSTABLE, back.state);
        assertEquals(0, back.anomalies);
        assertTrue(tracker.reason().isEmpty());
        assertEquals(MY_TURN, look(START).state);
    }

    @Test public void observeFirstFrameOfALegalStepResetsAnomaliesWithoutCommitting() {
        look(START);
        look(START);
        for (int i = 0; i < 7; i++) tracker.observeMissing();
        PositionTracker.Observation first = look(RED_OUT);
        assertEquals(UNSTABLE, first.state);
        assertEquals(0, first.anomalies);
        assertTrue(tracker.game().protocolMoves().isEmpty());
        assertTrue(tracker.reason().isEmpty());
        assertEquals(WAITING, look(RED_OUT).state);
        assertEquals(Collections.singletonList("b0c2"), tracker.game().protocolMoves());
    }

    @Test public void observeMissingKeepsProblemPunctuationInTheLimitReason() {
        look(START);
        look(START);
        String problem = "未定位到棋盘，共 3 格。";
        for (int i = 0; i < 8; i++) tracker.observeMissing(problem);
        assertTrue(tracker.reason(), tracker.reason().contains(problem));
        assertTrue(tracker.reason(), tracker.reason().contains("连续 8 帧"));
    }
}
