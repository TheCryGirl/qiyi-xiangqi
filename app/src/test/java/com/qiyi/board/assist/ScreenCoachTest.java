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
    private final ScreenCoach coach=new ScreenCoach(this,new SearchSettings(),Runnable::run,this,Piece.Kind.RED,null,PracticeGame.Policy.BALANCED);
    public void clear(){arrow=null;}
    public void status(String text,boolean paused){}
    public void arrow(String move, boolean flip,float[] bounds, boolean alternate){arrow=move;}
    private void frame(String cells){coach.frame(cells,false,box);}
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
