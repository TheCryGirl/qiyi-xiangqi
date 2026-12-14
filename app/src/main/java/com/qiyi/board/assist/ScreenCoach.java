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
        /** 菜单用的中文说明；旧版实现可不覆盖。 */
        default void detail(String text) {}
    }
    private final PositionTracker tracker;
    private final EngineBridge engine;
    private final SearchSettings settings;
    private final Consumer<Runnable> post;
    private final Display display;
    private final PracticeGame.Policy policy;
    private final Piece.Kind player;
    private boolean syncing;
    private int syncSamples;
    private static final int MAX_SYNC_SAMPLES=24;
    private PracticeLoop round;
    private boolean paused, flipped;
    private float[] bounds;
    private long epoch;
    private String status, cachedRoot, explain;
    private PracticeGame.Decision cached;
    private int retries;
    private boolean drawn, confirming;
    public boolean needsConfirmation(){return !paused && confirming;}

    public ScreenCoach(EngineBridge engine, SearchSettings settings, Consumer<Runnable> post,
                       Display display, Piece.Kind turn, Piece.Kind player, PracticeGame.Policy policy) {
        this.engine=engine; this.settings=settings.copy(); this.post=post; this.display=display;
        this.policy=policy; this.player=player; tracker=new PositionTracker(turn,player);
    }
    public boolean paused(){return paused;}
    public boolean syncing(){return syncing;}
    public String reason(){return tracker.reason();}
    /** 当前给菜单展示的详细说明；暂停前写入，手动暂停不覆盖已报原因。 */
    public String detail(){return explain==null?"":explain;}
    private void tell(String text) {
        if(!text.equals(status)){status=text;display.status(text,paused);}
    }
    private void explain(String text) {
        if(text==null || text.isEmpty() || text.equals(explain))return;
        explain=text;display.detail(text);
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
        explain("已显示当前建议；按实际落子继续即可。");
        tell(alternate?"变招":"请走棋");
    }
    public void pause(){
        String reported=!tracker.reason().isEmpty()?tracker.reason():explain;
        halt("已暂停",reported!=null && !reported.isEmpty()?reported:"已手动暂停；点悬浮窗继续识别。");
    }
    private void halt(String message, String why){
        paused=true;syncing=false;invalidate();tracker.discardPartial();cached=null;retries=0;status=null;
        explain(why);
        tell(message);
    }
    public void resume(){
        if(tracker.recovering()){beginSync();return;}
        if(!tracker.reason().isEmpty()){halt("需同步",tracker.reason());return;}
        paused=false;status=null;explain("已继续识别，等待棋盘稳定。");tell("等棋盘");
    }
    public void missing(){missing(null);}
    /** problem 为视觉层给出的具体原因，如“未定位到棋盘”“方向不确定”“存疑格”。 */
    public void missing(String problem){
        if(paused)return;
        if(tracker.game()==null){
            confirming=false;tracker.awaitingFirstBoard();
            explain(waitingText(problem));
            tell("等棋盘");
            return;
        }
        handle(tracker.observeMissing(problem));
    }
    private static String waitingText(String problem){
        String base="等待识别到完整棋盘";
        return problem==null || problem.trim().isEmpty() ? base+"。" : base+"（"+problem.trim()+"）。";
    }
    public void frame(String cells,boolean blackBottom,float[] corners){
        if(paused)return;
        flipped=blackBottom; bounds=corners.clone();
        handle(tracker.observe(cells,blackBottom,corners));
    }

    /** The foreground guide, unlike a static reader, can keep sampling while analysis is locked. */
    public void capture(String cells,boolean blackBottom,float[] corners,String problem){
        capture(cells,blackBottom,corners,problem,null);
    }
    public void capture(String cells,boolean blackBottom,float[] corners,String problem,Piece.Kind clock){
        if(paused)return;
        if(!syncing){
            if(cells==null)missing(problem);
            else {
                flipped=blackBottom; bounds=corners.clone();
                handle(tracker.observe(cells,blackBottom,corners,clock,true));
            }
            if(paused && tracker.recovering())beginSync();
            return;
        }
        PositionTracker.Observation observation;
        if(cells==null)observation=tracker.observeMissing(problem);
        else {
            flipped=blackBottom;bounds=corners.clone();
            observation=tracker.observe(cells,blackBottom,corners,clock,true);
        }
        if(!tracker.recovering()){
            syncing=false;handle(observation);return;
        }
        if(tracker.needsTurn() || ++syncSamples>=MAX_SYNC_SAMPLES){
            halt("选轮次","未能唯一接续。点继续可重试；确认棋盘稳定后，选红走或黑走从当前盘重新记谱。");
        }
    }
    private void beginSync(){
        paused=false;syncing=true;syncSamples=0;confirming=true;
        tracker.discardPartial();status=null;
        explain("正在重新定位并核对最近的棋局，不必退出。轻点可暂停。" );tell("同步中");
    }
    /** Only an explicit user action may discard unverifiable history. */
    public void chooseTurn(Piece.Kind turn){
        if(!paused || (turn!=Piece.Kind.RED && turn!=Piece.Kind.BLACK))return;
        tracker.reset(turn,player);
        resume();
    }
    private void handle(PositionTracker.Observation observation){
        PositionTracker.State state=observation.state;
        confirming=state==PositionTracker.State.UNSTABLE;
        if(state==PositionTracker.State.PAUSED){halt("需同步",observation.detail);return;}
        if(state==PositionTracker.State.UNSTABLE){
            invalidate();explain(observation.detail);
            tell(observation.missing?"重识别":"核对中");
            return;
        }
        PracticeGame game=tracker.game();
        if(game.repetitions()>=3){halt("三次重复","同一局面已出现三次，为避免循环已暂停；请重新同步。");return;}
        if(state==PositionTracker.State.WAITING){
            if(round!=null || drawn)invalidate();
            cached=null; retries=0;
            explain("已记录实际着法，等待对方继续落子。");
            tell("等对方");return;
        }
        if(round!=null || drawn)return;
        String root=game.fen();
        if(cached!=null && root.equals(cachedRoot)){
            if(++retries>=3){halt("画面不稳","连续 3 次核对到同一已确认局面却无法重新显示建议，已暂停。");return;}
            draw(cached);return;
        }
        explain("已确认当前局面，正在分析建议。");
        long generation=++epoch;
        round=new PracticeLoop(game,engine,settings,post,post,(message,details)->{
            if(paused || generation!=epoch || round==null || !game.fen().equals(root))return;
            if(round.active()){tell("分析中");return;}
            PracticeGame.Decision choice=round.recommendation();
            if(choice==null || choice.move==null){halt("无结果","引擎未返回可用着法，已暂停；请检查资源与行棋方后重新同步。");return;}
            cachedRoot=root;cached=choice;retries=0;
            draw(choice);
        });
        round.start(PracticeLoop.Mode.ANALYZE,policy);
    }
}
