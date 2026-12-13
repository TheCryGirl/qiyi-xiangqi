package com.qiyi.board.assist;

import com.qiyi.board.engine.EngineBridge;
import com.qiyi.board.model.Piece;
import com.qiyi.board.practice.PracticeGame;
import com.qiyi.board.practice.PracticeLoop;
import com.qiyi.board.settings.SearchSettings;
import java.util.function.Consumer;

/** Main-thread coordinator. Decisions never mutate the tracked game; only observed moves do. */
public final class ScreenCoach {
    public interface Display {
        void clear();
        void status(String text, boolean paused);
        void arrow(String uci, boolean blackBottom, float[] corners, boolean alternate);
    }
    private final PositionTracker tracker;
    private final EngineBridge engine;
    private final SearchSettings settings;
    private final Consumer<Runnable> post;
    private final Display display;
    private final PracticeGame.Policy policy;
    private PracticeLoop round;
    private boolean paused, flipped;
    private float[] bounds;
    private long epoch;
    private String status, cachedRoot;
    private PracticeGame.Decision cached;
    private int retries;
    private boolean drawn, confirming;
    public boolean needsConfirmation(){return !paused && confirming;}

    public ScreenCoach(EngineBridge engine, SearchSettings settings, Consumer<Runnable> post,
                       Display display, Piece.Kind turn, Piece.Kind player, PracticeGame.Policy policy) {
        this.engine=engine; this.settings=settings.copy(); this.post=post; this.display=display;
        this.policy=policy; tracker=new PositionTracker(turn,player);
    }
    public boolean paused(){return paused;}
    public String reason(){return tracker.reason();}
    private void tell(String text) {
        if(!text.equals(status)){status=text;display.status(text,paused);}
    }
    private void invalidate() {
        epoch++;
        if(round!=null){round.pause();round=null;}
        if(drawn){display.clear();drawn=false;}
    }
    private void draw(PracticeGame.Decision choice){
        boolean alternate=!choice.move.equals(choice.best);
        display.arrow(choice.move,flipped,bounds.clone(),alternate);
        drawn=true;
        tell(alternate?"变招":"请走棋");
    }
    public void pause(){halt("已暂停");}
    private void halt(String message){
        paused=true;invalidate();tracker.discardPartial();cached=null;retries=0;status=null;tell(message);
    }
    public void resume(){
        if(!tracker.reason().isEmpty()){halt("请重新同步");return;}
        paused=false;status=null;tell("等待棋盘");
    }
    public void missing(){
        if(paused)return;
        if(tracker.game()==null){confirming=false;tracker.awaitingFirstBoard();tell("等待棋盘");return;}
        handle(tracker.missing());
    }
    public void frame(String cells,boolean blackBottom,float[] corners){
        if(paused)return;
        flipped=blackBottom; bounds=corners.clone();
        handle(tracker.accept(cells,blackBottom,corners));
    }
    private void handle(PositionTracker.State state){
        confirming=state==PositionTracker.State.UNSTABLE;
        if(state==PositionTracker.State.PAUSED){halt("请重新同步");return;}
        if(state==PositionTracker.State.UNSTABLE){invalidate();tell("核对局面");return;}
        PracticeGame game=tracker.game();
        if(game.repetitions()>=3){halt("三次重复");return;}
        if(state==PositionTracker.State.WAITING){
            if(round!=null || drawn)invalidate();
            cached=null; retries=0;
            tell("等待对方");return;
        }
        if(round!=null || drawn)return;
        String root=game.fen();
        if(cached!=null && root.equals(cachedRoot)){
            if(++retries>=3){halt("画面不稳");return;}
            draw(cached);return;
        }
        long generation=++epoch;
        round=new PracticeLoop(game,engine,settings,post,post,(message,details)->{
            if(paused || generation!=epoch || round==null || !game.fen().equals(root))return;
            if(round.active()){tell("分析中");return;}
            PracticeGame.Decision choice=round.recommendation();
            if(choice==null || choice.move==null){halt("无结果");return;}
            cachedRoot=root;cached=choice;retries=0;
            draw(choice);
        });
        round.start(PracticeLoop.Mode.ANALYZE,policy);
    }
}
