package com.qiyi.board.assist;

import com.qiyi.board.engine.*;
import com.qiyi.board.model.*;
import com.qiyi.board.practice.PracticeGame;
import com.qiyi.board.settings.SearchSettings;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ScreenCoachTest implements ScreenCoach.Display, EngineBridge {
    private static final String START="rnbakabnr/........./.c.....c./p.p.p.p.p/........./........./P.P.P.P.P/.C.....C./........./RNBAKABNR".replace("/", "");
    private static final String RED=START.replace(".C.....C.",".C..C....");
    private static final String BOTH=RED.replace("rnbakabnr","rnbakab.r").replace(".c.....c.",".c....nc.");
    private final float[] box={90,810,1190,2016};
    private String arrow;
    private int searches;
    private EngineCallback callback;
    private long id;
    private final List<String> statuses=new ArrayList<>();
    private String detail;
    private int detailCalls;
    private final ScreenCoach coach=new ScreenCoach(this,new SearchSettings(),Runnable::run,this,Piece.Kind.RED,null,PracticeGame.Policy.BALANCED);
    public void clear(){arrow=null;}
    public void status(String text,boolean paused){statuses.add(text);}
    public void detail(String text){detail=text;detailCalls++;}
    public void arrow(String move, boolean flip,float[] bounds, boolean alternate){arrow=move;}
    private void frame(String cells){coach.frame(cells,false,box);}
    private String lastStatus(){return statuses.isEmpty()?"":statuses.get(statuses.size()-1);}
    private static String blackRookAsPawn(String cells){return cells.replaceFirst("r","p");}
    private static String blackHorseAsElephant(String cells){return cells.replaceFirst("n","b");}
    private void reply(String uci){ callback.onFinished(EngineResult.builder(id).finalResult(true).bestMove(uci).build(),false,null); }
    @Test public void clearsImmediatelyThenTracksActualMoveNotSuggestion(){
        frame(START);assertEquals(0,searches);frame(START);reply("b0c2");
        assertEquals("b0c2",arrow);frame(START);assertEquals(1,searches);
        frame(RED);assertNull(arrow);frame(RED);assertEquals(1,searches);
        frame(BOTH);frame(BOTH);assertEquals(2,searches);reply("b0c2");assertEquals("b0c2",arrow);
    }
    @Test public void staleCallbackAndPauseCannotRestoreOldArrow(){
        frame(START);frame(START);frame(RED);reply("b0c2");assertNull(arrow);
        frame(RED);frame(BOTH);frame(BOTH);coach.pause();reply("b0c2");assertNull(arrow);
        frame(BOTH);frame(BOTH);assertEquals(2,searches);
    }
    @Test public void noArrowUntilCurrentRoundIsFinalAndNotMissing(){
        frame(START);frame(START);
        callback.onProgress(EngineResult.builder(id).depth(12).multiPvIndex(1).principalVariation(Collections.singletonList("b0c2")).build());
        assertNull(arrow);coach.missing();reply("b0c2");assertNull(arrow);
    }
    @Test public void waitForUserToSwitchToBoardWithoutLockingBeforeFirstFrame(){
        coach.missing();coach.missing();coach.missing();frame(START);frame(START);
        assertFalse(coach.paused());assertEquals(1,searches);
    }
    @Test public void resumeRequiresFreshPairAndCannotReusePrePauseCandidate(){
        frame(START);coach.pause();coach.resume();frame(START);assertEquals(0,searches);
        frame(START);assertEquals(1,searches);
        coach.pause();coach.resume();frame(START);assertEquals(1,searches);
        frame(START);assertEquals(2,searches);
    }
    @Test public void recapturedArrowDoesNotCauseAnEndlessSearchLoop(){
        frame(START);frame(START);reply("b0c2");
        for(int i=0;i<4;i++){coach.missing();frame(START);frame(START);}
        assertEquals(1,searches);assertTrue(coach.paused());assertNull(arrow);
    }
    @Test public void thirdOccurrenceFromScreenPausesEvenWhenPlayerIgnoresAnAlternative(){
        String a=START.replace("RNBA","R.BA").replace(".C.....C.",".CN....C.");
        String b=a.replace("rnba","r.ba").replace(".c.....c.",".cn....c.");
        String c=START.replace("rnba","r.ba").replace(".c.....c.",".cn....c.");
        for(String cells:new String[]{START,a,b,c,START,a,b,c,START}) {frame(cells);frame(cells);}
        assertEquals(4,searches);assertTrue(coach.paused());assertNull(arrow);
    }
    @Test public void badResultDoesNotTriggerInfiniteRetries(){
        frame(START);frame(START);reply("0000");frame(START);frame(START);
        assertTrue(coach.paused());assertEquals(1,searches);assertNull(arrow);
    }
    @Test public void twoMissesBeforeTheOpeningNeverLockTheSession(){
        coach.missing();coach.missing();assertFalse(coach.paused());
        frame(START);frame(START);assertFalse(coach.paused());assertEquals(1,searches);
    }
    @Test public void briefLossRetractsTheArrowThenRecoversTheSameBoard(){
        frame(START);frame(START);reply("b0c2");assertEquals("b0c2",arrow);
        coach.missing();coach.missing();
        assertFalse(coach.paused());assertNull(arrow);
        frame(START);frame(START);
        assertFalse(coach.paused());assertEquals("b0c2",arrow);assertEquals(1,searches);
    }
    @Test public void twoStableMisreadingsDoNotPauseOrPolluteHistory(){
        frame(START);frame(START);reply("b0c2");assertEquals("b0c2",arrow);
        String misread=blackRookAsPawn(START);
        frame(misread);frame(misread);
        assertFalse(coach.paused());assertNull(arrow);
        frame(START);frame(START);
        assertFalse(coach.paused());assertEquals("b0c2",arrow);assertEquals(1,searches);
    }
    @Test public void misreadBeforeTheOnlyLegalStepKeepsTheTrackedGame(){
        frame(START);frame(START);reply("b0c2");
        frame(BOTH);frame(BOTH);
        assertFalse(coach.paused());assertNull(arrow);
        frame(RED);frame(RED);
        assertFalse(coach.paused());assertEquals(1,searches);
        frame(BOTH);frame(BOTH);
        assertEquals(2,searches);
        reply("b0c2");assertEquals("b0c2",arrow);
    }
    @Test public void selectionOnTheSameBoardKeepsTheArrow(){
        frame(START);frame(START);reply("b0c2");
        String shown=detail;
        frame(START);frame(START);frame(START);
        assertFalse(coach.paused());assertEquals("b0c2",arrow);assertEquals(1,searches);
        assertEquals(shown,detail);
    }
    @Test public void repeatedInstabilityIsReportedOnlyOnce(){
        frame(START);frame(START);reply("b0c2");
        int statusesBefore=statuses.size(), detailsBefore=detailCalls;
        coach.missing();coach.missing();coach.missing();
        assertFalse(coach.paused());
        assertEquals(statusesBefore+1,statuses.size());
        assertEquals(detailsBefore+1,detailCalls);
        assertEquals("重识别",lastStatus());
    }
    @Test public void persistentInstabilityPausesAfterEightFrames(){
        frame(START);frame(START);reply("b0c2");
        String first=blackRookAsPawn(START), second=blackHorseAsElephant(START);
        for(int i=0;i<7;i++){frame(i%2==0?first:second);assertFalse(coach.paused());}
        frame(first);
        assertTrue(coach.paused());assertNull(arrow);assertEquals(1,searches);
        assertTrue(coach.reason().contains("8"));
        assertTrue(detail!=null && detail.contains("重新同步"));
        assertTrue(lastStatus().length()<=4);
    }
    @Test public void flipPausesWithShortStatusAndChineseReason(){
        frame(START);frame(START);
        coach.frame(START,true,box);
        assertTrue(coach.paused());
        assertTrue(coach.reason().contains("翻转"));
        assertTrue(detail!=null && detail.contains("翻转"));
        assertTrue(lastStatus().length()<=4);
        assertNull(arrow);
    }
    @Test public void largeDisplacementPausesWithChineseReason(){
        frame(START);frame(START);
        coach.frame(START,false,new float[]{400,900,1500,2200});
        assertTrue(coach.paused());
        assertTrue(coach.reason().contains("位置变化"));
        assertTrue(detail!=null && detail.contains("位置变化"));
    }
    @Test public void manualPauseKeepsTheReportedReason(){
        frame(START);frame(START);frame(blackRookAsPawn(START));
        String reported=detail;
        assertNotNull(reported);
        coach.pause();
        assertTrue(coach.paused());
        assertEquals(reported,detail);
        assertTrue(lastStatus().length()<=4);
    }
    @Test public void staleEngineResultAfterTheFailureLimitIsIgnored(){
        frame(START);frame(START);
        String first=blackRookAsPawn(START), second=blackHorseAsElephant(START);
        for(int i=0;i<8;i++)frame(i%2==0?first:second);
        assertTrue(coach.paused());assertNull(arrow);
        reply("b0c2");
        assertNull(arrow);assertEquals(1,searches);
        frame(START);frame(START);
        assertTrue(coach.paused());assertNull(arrow);
    }
    @Test public void animationFramesSuspendTheRoundUntilTheMoveSettles(){
        frame(START);frame(START);reply("b0c2");
        frame(BOTH);frame(RED);
        assertFalse(coach.paused());assertNull(arrow);assertEquals(1,searches);
        frame(RED);
        assertFalse(coach.paused());assertEquals(1,searches);
        frame(BOTH);frame(BOTH);
        assertEquals(2,searches);
        reply("b0c2");assertEquals("b0c2",arrow);
    }
    @Test public void missingReasonReachesTheMenuAndTheLimit(){
        frame(START);frame(START);reply("b0c2");
        coach.missing("存疑格");
        assertFalse(coach.paused());
        assertTrue(detail!=null && detail.contains("存疑格"));
        assertEquals("重识别",lastStatus());
        for(int i=0;i<7;i++)coach.missing("存疑格");
        assertTrue(coach.paused());
        assertTrue(coach.reason(),coach.reason().contains("存疑格"));
        assertTrue(coach.reason().contains("连续 8 帧"));
        assertEquals("需同步",lastStatus());
    }
    @Test public void liveShortStatusVocabulary(){
        coach.missing();
        assertEquals("等棋盘",lastStatus());
        frame(START);frame(START);reply("b0c2");
        frame(RED);frame(RED);
        assertEquals("等对方",lastStatus());
        coach.missing();
        assertEquals("重识别",lastStatus());
        frame(blackRookAsPawn(START));
        assertEquals("核对中",lastStatus());
        coach.frame(START,true,box);
        assertEquals("需同步",lastStatus());
        assertTrue(coach.paused());
    }
    @Test public void sevenMissesThenTheCorrectBoardStillNeedsTwoFrames(){
        frame(START);frame(START);reply("b0c2");
        for(int i=0;i<7;i++){coach.missing();assertFalse(coach.paused());}
        frame(START);
        assertFalse(coach.paused());assertNull(arrow);
        frame(START);
        assertFalse(coach.paused());assertEquals("b0c2",arrow);assertEquals(1,searches);
    }
    @Test public void firstFrameOfALegalMoveAtTheLimitDoesNotPauseOrCommit(){
        frame(START);frame(START);reply("b0c2");
        for(int i=0;i<7;i++)coach.missing();
        assertFalse(coach.paused());
        frame(RED);
        assertFalse(coach.paused());assertNull(arrow);assertEquals(1,searches);
        frame(RED);
        assertFalse(coach.paused());assertEquals(1,searches);
    }
    @Test public void missingProblemWithPunctuationReachesMenuAndLimit(){
        frame(START);frame(START);
        String problem="方向不确定，共 2 格。";
        coach.missing(problem);
        assertTrue(detail!=null && detail.contains(problem));
        for(int i=0;i<7;i++)coach.missing(problem);
        assertTrue(coach.paused());
        assertTrue(coach.reason(),coach.reason().contains(problem));
        assertEquals("需同步",lastStatus());
    }
    private void sample(String cells){coach.capture(cells,false,box,cells==null?"遮挡":null);}
    @Test public void liveCaptureRestartsAfterLongOcclusionWithoutStaleResult(){
        sample(START);sample(START);EngineCallback old=callback;
        for(int i=0;i<12;i++)sample(null);
        assertTrue(coach.syncing());assertFalse(coach.paused());assertNull(arrow);
        sample(START);sample(START);assertEquals(1,searches);
        sample(START);assertEquals(2,searches);assertFalse(coach.syncing());
        old.onFinished(EngineResult.builder(1).finalResult(true).bestMove("b0c2").build(),false,null);
        assertNull(arrow);reply("h0g2");assertEquals("h0g2",arrow);
    }
    @Test public void skippedPairIsRecoveredBeforeTheEightFrameAlarm(){
        sample(START);sample(START);reply("b0c2");
        sample(BOTH);sample(BOTH);assertNull(arrow);assertEquals(1,searches);
        sample(BOTH);assertEquals(2,searches);assertFalse(coach.paused());
        reply("b0c2");assertEquals("b0c2",arrow);
        sample(BOTH);assertEquals(2,searches);
    }
    @Test public void manualPauseStopsSamplingAndResumeNeedsFreshEvidence(){
        sample(START);sample(START);for(int i=0;i<8;i++)sample(null);
        sample(BOTH);sample(BOTH);coach.pause();
        for(int i=0;i<5;i++)sample(BOTH);
        assertTrue(coach.paused());assertFalse(coach.syncing());assertEquals(1,searches);
        coach.resume();
        for(int i=0;i<2;i++)coach.capture(BOTH,false,box,null,Piece.Kind.RED);
        assertEquals(1,searches);
        coach.capture(BOTH,false,box,null,Piece.Kind.RED);assertEquals(2,searches);
    }
    @Test public void unresolvedBoardCanBeRebasedWithExplicitTurnAndOriginalPlayer(){
        sample(START);sample(START);
        for(int i=0;i<8;i++)sample(null);
        String other=BOTH.replace("P.P.P.P.P","..P.P.P.P");
        for(int i=0;i<6;i++)sample(other);
        assertTrue(coach.paused());assertFalse(coach.syncing());assertNull(arrow);
        coach.chooseTurn(Piece.Kind.BLACK);sample(other);sample(other);
        assertEquals("等对方",lastStatus());assertEquals(1,searches);
        coach.pause();coach.chooseTurn(Piece.Kind.RED);sample(other);assertEquals(1,searches);
        sample(other);assertEquals(2,searches);
    }
    @Test public void autoSyncCannotOverrideFlipOrUnlimitedFailure(){
        sample(START);sample(START);coach.capture(START,true,box,null);
        assertTrue(coach.paused());assertFalse(coach.syncing());
        coach.chooseTurn(Piece.Kind.RED);sample(START);sample(START);
        for(int i=0;i<50;i++)sample(null);
        assertFalse(coach.syncing());assertTrue(coach.paused());assertNull(arrow);
    }
    @Test public void threePliesCanLookLikeTwoSoContradictoryClockMustVeto(){
        PracticeGame pair=new PracticeGame(Fen.initialFen()),triple=new PracticeGame(Fen.initialFen());
        for(String m:new String[]{"b2f2","b9c7"})assertTrue(pair.play(m));
        for(String m:new String[]{"b2e2","b9c7","e2f2"})assertTrue(triple.play(m));
        assertEquals(pair.fen().split(" ")[0],triple.fen().split(" ")[0]);
        assertNotEquals(pair.board().sideToMove(),triple.board().sideToMove());
        String end=START.replace(".C.....C.",".....C.C.").replace("rnba","r.ba").replace(".c.....c.",".cn....c.");
        sample(START);sample(START);reply("b0c2");
        for(int i=0;i<8;i++)sample(null);
        for(int i=0;i<6;i++)coach.capture(end,false,box,null,Piece.Kind.BLACK);
        assertEquals(1,searches);assertNull(arrow);assertTrue(coach.paused());assertEquals("选轮次",lastStatus());
    }
    @Test public void missingTurnEvidenceCannotInventTwoPliesAfterLongGap(){
        sample(START);sample(START);for(int i=0;i<8;i++)sample(null);
        for(int i=0;i<6;i++)coach.capture(BOTH,false,box,null,null);
        assertTrue(coach.paused());assertEquals(1,searches);assertEquals("选轮次",lastStatus());
    }
    @Test public void agreeingClockAllowsRecoveryAfterLongGap(){
        sample(START);sample(START);for(int i=0;i<8;i++)sample(null);
        for(int i=0;i<3;i++)coach.capture(BOTH,false,box,null,Piece.Kind.RED);
        assertFalse(coach.paused());assertEquals(2,searches);
    }
    @Test public void recoveredOnePlyWaitsForOpponentInsteadOfDrawingOldArrow(){
        sample(START);sample(START);reply("b0c2");for(int i=0;i<8;i++)sample(null);
        for(int i=0;i<3;i++)coach.capture(RED,false,box,null,Piece.Kind.BLACK);
        assertFalse(coach.paused());assertFalse(coach.syncing());assertNull(arrow);
        assertEquals(1,searches);assertEquals("等对方",lastStatus());
        for(int i=0;i<2;i++)coach.capture(BOTH,false,box,null,Piece.Kind.RED);
        assertEquals(2,searches);
    }
    @Test public void rapidThreePlyAliasDoesNotAdvanceOnAContradictoryClock(){
        sample(START);sample(START);reply("b0c2");
        for(int i=0;i<4;i++)coach.capture(BOTH,false,box,null,Piece.Kind.BLACK);
        assertEquals(1,searches);assertNull(arrow);
    }
    @Test public void everyCoachStatusFitsInsideFourCharacters(){
        frame(START);frame(START);reply("b0c2");
        coach.frame(START,true,box);
        assertTrue(coach.paused());
        for(String status:statuses) assertTrue(status,status.length()<=4);
    }
    public String engineId(){return "test";} public BoardKind boardKind(){return BoardKind.XIANGQI;}
    public String engineVersion(){return "test";} public boolean isAvailable(){return true;}
    public String unavailableReason(){return null;} public EngineLimits limits(){return EngineLimits.unknown();}
    public void clearHash(){}
    public StopToken search(SearchRequest req,EngineCallback cb){
        searches++;callback=cb;id=req.requestToken();assertEquals(5,req.multiPv());
        return new StopToken(){public void stop(){}public boolean isRunning(){return true;}
            public long requestToken(){return req.requestToken();}};
    }
}
