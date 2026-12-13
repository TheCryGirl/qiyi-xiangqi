package com.qiyi.board.practice;

import com.qiyi.board.engine.*;
import com.qiyi.board.model.*;
import com.qiyi.board.settings.SearchSettings;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PracticeLoopTest {
    private final List<Runnable> queue=new ArrayList<>();
    private final PracticeGame game=new PracticeGame(Fen.initialFen());
    private final TestBridge bridge=new TestBridge();
    private final PracticeLoop loop=new PracticeLoop(game,bridge,new SearchSettings(),queue::add,queue::add,(s,d)->{});
    private void runNext(){queue.remove(0).run();}
    @Test public void singleAnalysisNeverMovesAndLateFinalIsIgnored() {
        loop.start(PracticeLoop.Mode.ANALYZE,PracticeGame.Policy.BALANCED);
        assertEquals(5,bridge.req.multiPv());
        bridge.reply("b0c2"); runNext(); assertEquals(Fen.initialFen(),game.fen());
        loop.start(PracticeLoop.Mode.BOTH,PracticeGame.Policy.BALANCED);
        bridge.reply("b0c2"); loop.pause(); runNext();
        assertEquals(Fen.initialFen(),game.fen()); assertFalse(loop.active());
    }
    @Test public void humanRedGetsOneResponseAndOnlyAfterAValidMove() {
        loop.start(PracticeLoop.Mode.HUMAN_RED,PracticeGame.Policy.BALANCED);
        assertNull(bridge.req); assertTrue(loop.humanTurn());
        assertFalse(loop.humanMove("a0b1")); assertNull(bridge.req);
        assertTrue(loop.humanMove("b0c2")); assertNotNull(bridge.req);
        assertFalse(loop.humanMove("b9c7"));
        bridge.reply("b9c7"); runNext(); assertTrue(loop.humanTurn());
        assertEquals(2,game.notation().size()); assertTrue(queue.isEmpty());
    }
    @Test public void delayedNextRoundCannotSurvivePauseAndRestart() {
        loop.start(PracticeLoop.Mode.BOTH,PracticeGame.Policy.ACTIVE);
        bridge.reply("b0c2");runNext(); assertEquals(1,game.notation().size());
        loop.pause();loop.start(PracticeLoop.Mode.HUMAN_BLACK,PracticeGame.Policy.ACTIVE);
        runNext(); assertEquals(1,bridge.calls);assertTrue(loop.humanTurn());
    }
    @Test public void invalidTerminalOrChangedPositionDoesNotExecute() {
        loop.start(PracticeLoop.Mode.BOTH,PracticeGame.Policy.ACTIVE);
        bridge.reply("b9c7"); runNext(); assertFalse(loop.active());assertTrue(game.notation().isEmpty());
        loop.start(PracticeLoop.Mode.BOTH,PracticeGame.Policy.ACTIVE);
        bridge.reply("b0c2");game.play("h0g2");runNext();assertEquals(1,game.notation().size());assertFalse(loop.active());
    }
    @Test public void multiPvIsCollectedBeforeFinalAndDisplayedWithTheActualDiversion() {
        for(String s:new String[]{"b0c2","b9c7","c2b0","c7b9","b0c2","b9c7","c2b0"}) assertTrue(game.play(s));
        List<String> reports=new ArrayList<>();
        PracticeLoop one=new PracticeLoop(game,bridge,new SearchSettings(),queue::add,queue::add,(s,d)->reports.add(d));
        one.start(PracticeLoop.Mode.ONE_MOVE,PracticeGame.Policy.BALANCED);
        for(String pv:new String[]{"1 score cp 40 pv c7b9", "2 score cp 35 pv h9g7"}) {
            bridge.cb.onProgress(com.qiyi.board.engine.protocol.PikafishProtocol.parseLine(
                    "info depth 14 multipv "+pv,bridge.req.requestToken()).info());
            runNext();assertEquals(7,game.notation().size());
        }
        bridge.reply("c7b9"); runNext();
        assertEquals("h9g7",one.lastMove());assertEquals(8,game.notation().size());
        String report=reports.get(reports.size()-1);
        assertTrue(report.contains("一选"));assertTrue(report.contains("实走  馬8进7"));assertTrue(report.contains("分差 5 cp"));
        assertFalse(one.active());
    }
    @Test public void trappedHumanNeverWaitsForeverForImpossibleInput() {
        PracticeGame trapped=new PracticeGame("4k4/3R1R3/9/9/9/9/9/9/9/3K5 b");
        PracticeLoop test=new PracticeLoop(trapped,bridge,new SearchSettings(),queue::add,queue::add,(s,d)->{});
        test.start(PracticeLoop.Mode.HUMAN_BLACK,PracticeGame.Policy.BALANCED);
        assertFalse(test.active()); assertNull(bridge.req);
    }
    @Test public void noSafeAlternativeStopsOnThirdOccurrence() {
        loop.start(PracticeLoop.Mode.BOTH,PracticeGame.Policy.BALANCED);
        for(int i=0;i<8;i++) {
            bridge.reply(new String[]{"b0c2","b9c7","c2b0","c7b9"}[i%4]);runNext();
            if(i<7)runNext();
        }
        assertEquals(3,game.repetitions());assertFalse(loop.active());assertTrue(queue.isEmpty());
    }
    private static class TestBridge implements EngineBridge {
        int calls; SearchRequest req; EngineCallback cb;
        public String engineId(){return "test";} public BoardKind boardKind(){return BoardKind.XIANGQI;}
        public String engineVersion(){return "test";} public boolean isAvailable(){return true;}
        public String unavailableReason(){return null;} public EngineLimits limits(){return EngineLimits.unknown();}
        public void clearHash(){}
        public StopToken search(SearchRequest request,EngineCallback callback){
            calls++;req=request;cb=callback;
            return new StopToken(){boolean stopped;
                public void stop(){stopped=true;}public boolean isRunning(){return !stopped;}
                public long requestToken(){return request.requestToken();}};
        }
        void reply(String move){cb.onFinished(EngineResult.builder(req.requestToken()).finalResult(true).bestMove(move).build(),false,null);}
    }
}
