package com.qiyi.board.practice;

import com.qiyi.board.engine.*;
import com.qiyi.board.model.*;
import com.qiyi.board.result.*;
import com.qiyi.board.settings.SearchSettings;
import java.util.function.Consumer;

/** UI-thread state machine; only the local model can be changed by a completed search. */
public final class PracticeLoop {
    public enum Mode { ANALYZE, ONE_MOVE, HUMAN_RED, HUMAN_BLACK, BOTH }
    public interface Listener { void changed(String status, String detail); }
    private final PracticeGame game;
    private final EngineBridge engine;
    private final SearchSettings settings;
    private final Consumer<Runnable> post, delay;
    private final Listener listener;
    private final RoundGate gate = new RoundGate();
    private int epoch;
    private Mode mode;
    private PracticeGame.Policy policy;
    private StopToken handle;
    private String report = "";
    private String lastMove;
    private PracticeGame.Decision recommendation;
    /** Present only on a successful, completed analysis-only round. */
    public PracticeGame.Decision recommendation() { return recommendation; }

    public PracticeLoop(PracticeGame game, EngineBridge engine, SearchSettings settings,
                        Consumer<Runnable> post, Consumer<Runnable> delay, Listener listener) {
        this.game=game; this.engine=engine; this.settings=settings.copy();
        this.post=post; this.delay=delay; this.listener=listener;
    }
    public boolean active() { return mode != null; }
    public String lastMove() { return lastMove; }
    public boolean humanTurn() {
        if(mode!=Mode.HUMAN_RED && mode!=Mode.HUMAN_BLACK) return false;
        return game.board().sideToMove()==(mode==Mode.HUMAN_RED?Piece.Kind.RED:Piece.Kind.BLACK);
    }
    public void pause() {
        epoch++; mode=null; gate.cancel();
        StopToken previous=handle; handle=null;
        if(previous!=null) previous.stop();
    }
    public void start(Mode mode, PracticeGame.Policy policy) {
        pause(); this.mode=mode; this.policy=policy; report=""; lastMove=null; recommendation=null;
        next();
    }
    public boolean humanMove(String move) {
        if(!humanTurn() || !game.play(move)) return false;
        lastMove=move; report="你走了  "+lastNotation();
        if(!repeated()) next();
        return true;
    }
    private boolean repeated() {
        if(game.repetitions()<3) return false;
        pause(); listener.changed("同一局面第三次出现，已暂停",report);return true;
    }
    private String lastNotation() {
        java.util.List<String> log=game.notation(); return log.get(log.size()-1);
    }
    private static boolean canMove(XiangqiBoard board) {
        for (int from=0;from<90;from++) {
            Piece p=board.get(from/9,from%9);
            if (p==null || p.kind()!=board.sideToMove()) continue;
            for (int to=0;to<90;to++) {
                if (XiangqiRules.isValidMove(board,from/9,from%9,to/9,to%9)) return true;
            }
        }
        return false;
    }
    private void next() {
        if(!active()) return;
        XiangqiBoard board=game.board();
        if(humanTurn()) {
            if (!canMove(board)) {
                pause();
                listener.changed(XiangqiRules.isInCheck(board,board.sideToMove())?"已将死 · 对练结束":"已困毙 · 对练结束",report);
            } else listener.changed("轮到你 · 先点棋子，再点落点", report);
            return;
        }
        PositionValidator.Result valid=PositionValidator.validateXiangqi(board);
        if(!valid.ok() || !engine.isAvailable()) {
            pause();listener.changed("分析暂停",valid.ok()?engine.unavailableReason():valid.message());return;
        }
        int round=epoch;
        String fen=game.fen(); long id=gate.begin(fen);
        SearchPick pick=new SearchPick();
        boolean depth=settings.mode()==SearchSettings.Mode.DEPTH;
        SearchRequest req=SearchRequest.builder(board,fen,id).byDepth(depth).depth(settings.depth())
                .moveTimeMillis(settings.moveTimeMs()).threads(settings.threads()).hashMb(settings.hashMb())
                .multiPv(5).watchdogMillis(depth?Math.max(60000L,15000L*settings.depth()):settings.moveTimeMs()+10000L).build();
        listener.changed("Pikafish 分析中…",report);
        try {
            StopToken started=engine.search(req,new EngineCallback(){
                private int depthShown;
                @Override public void onProgress(EngineResult info) {
                    if(info==null || info.requestToken()!=id)return;
                    post.accept(()->{
                        if(!gate.matches(id,game.fen()))return;
                        pick.merge(info);
                        if(info.depth()>depthShown && pick.firstMove()!=null) {
                            depthShown=info.depth();
                            listener.changed("分析中 · 深度 "+depthShown,report);
                        }
                    });
                }
                @Override public void onFinished(EngineResult result,boolean failed,String message) {
                    post.accept(()->{
                        if(round!=epoch || !gate.matches(id,fen))return;
                        handle=null;
                        if(!gate.finish(id,game.fen(),result==null?id:result.requestToken())) {
                            pause();listener.changed("局面变化，已暂停","旧结果已丢弃");return;
                        }
                        if(failed || result==null || !result.finalResult()) {
                            pause();listener.changed("分析未完成",message==null?"没有收到最终着法":message);return;
                        }
                        pick.merge(result);pick.markFinished();
                        finish(board,pick,round);
                    });
                }
            });
            if(gate.matches(id,fen)) handle=started;
        } catch(RuntimeException e) {
            pause();listener.changed("引擎启动失败","请停止后重试");
        }
    }
    private void finish(XiangqiBoard root, SearchPick pick, int round) {
        PracticeGame.Decision choice=game.choose(pick,policy);
        if(choice.move==null) {pause();listener.changed("已停止",choice.reason);return;}
        XiangqiReview review=XiangqiReview.of(root,pick,PickText.State.FINISHED);
        String first="一选  "+review.move+"   ·   深度 "+review.depth+"   ·   "+review.score;
        String ranks=review.ranks.isEmpty()?"":"\n\n候选变化（走子前）\n"+review.ranks;
        if(mode==Mode.ANALYZE) {
            recommendation=choice;
            lastMove=choice.move;
            report=first+"\n建议  "+notation(root,choice.move)+"   ·   "+choice.reason+ranks;
            pause(); listener.changed("分析完成 · 未落子",report);return;
        }
        if(!game.play(choice.move)) {pause();listener.changed("已暂停","落子校验失败");return;}
        lastMove=choice.move;
        report=first+"\n实走  "+lastNotation()+"   ·   "+choice.reason+ranks;
        if(repeated())return;
        if(mode==Mode.ONE_MOVE) {pause();listener.changed("已走一步",report);return;}
        if(humanTurn()){next();return;}
        listener.changed("已行棋 · 等待下一轮",report);
        delay.accept(()->{if(round==epoch && active()) next();});
    }
    private static String notation(XiangqiBoard board,String move) {
        int[] s=PickText.parse(BoardKind.XIANGQI,move,10,9);
        if(s==null)return move;
        String text=ChineseNotation.toNotation(board,s[0],s[1],s[2],s[3]);
        return text==null?move:text;
    }
}
