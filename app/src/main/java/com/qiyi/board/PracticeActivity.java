package com.qiyi.board;

import android.content.Intent;
import android.os.*;
import android.view.View;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.qiyi.board.engine.*;
import com.qiyi.board.model.*;
import com.qiyi.board.practice.PracticeGame;
import com.qiyi.board.practice.PracticeLoop;
import com.qiyi.board.result.PickText;
import com.qiyi.board.result.PvTrail;
import com.qiyi.board.settings.*;
import com.qiyi.board.view.BoardView;
import com.qiyi.board.view.PracticePanel;
import com.qiyi.board.vision.PhotoReview;
import java.util.*;
import java.util.concurrent.*;

/** Private, local practice workspace. It never writes to the regular table's game or search settings. */
public final class PracticeActivity extends AppCompatActivity {
    static final String POSITION="position", DARK="dark", FLIP="flip";
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ArrowSet arrows=new ArrowSet();
    private final ActivityResultLauncher<Intent> picker=registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), this::selectedPhoto);
    private void selectedPhoto(androidx.activity.result.ActivityResult result) {
        Intent data=result.getData();
        if(result.getResultCode()==RESULT_OK && data!=null && data.getData()!=null) photos.open(data.getData());
        else status("已取消选图，练习局面未变");
    }
    private BoardView board;
    private TextView status, detail, turn, options;
    private PracticeGame game;
    private PracticeLoop loop;
    private PhotoReview photos;
    private EngineBridge engine;
    private SearchSettings settings;
    private boolean loading, foreground;
    private int source=-1;
    private final String[] players={"我执红","我执黑","双 AI"};
    private final String[] policies={"保守","均衡","积极"};
    private int player, policy=1;
    private static final PracticeLoop.Mode[] MODES={PracticeLoop.Mode.HUMAN_RED,PracticeLoop.Mode.HUMAN_BLACK,PracticeLoop.Mode.BOTH};

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);setContentView(R.layout.activity_practice);
        new PracticePanel(this,getIntent().getBooleanExtra(DARK,false));
        settings=new SearchSettingsStore(this).load().setMultiPv(5);
        board=findViewById(R.id.practice_board);status=findViewById(R.id.status);
        detail=findViewById(R.id.line_detail);turn=findViewById(R.id.turn);options=findViewById(R.id.options);
        board.setArrowSet(arrows);arrows.setListener(s->board.invalidate());
        board.setOnBoardTouchListener(this::tap);
        String initial=getIntent().getStringExtra(POSITION);
        boolean flip=getIntent().getBooleanExtra(FLIP,false);
        try {game=new PracticeGame(initial);} catch(IllegalArgumentException bad) {
            game=new PracticeGame(Fen.initialFen());
            detail.setText(getString(R.string.practice_bad_start,bad.getMessage()));
        }
        if(state!=null){
            String saved=state.getString("root");ArrayList<String> history=state.getStringArrayList("moves");
            if(saved!=null && history!=null){
                PracticeGame restored=new PracticeGame(saved);
                for(String move:history)if(!restored.play(move))break;
                game=restored;
            }
            flip=state.getBoolean(FLIP);player=state.getInt("player");policy=state.getInt("policy",1);
        }
        board.setFlipped(flip);player=state==null && flip?1:player;
        photos=new PhotoReview(this,io,new PhotoReview.Callback(){
            @Override public void ready(String fen,boolean flipped){acceptPhoto(fen,flipped);}
            @Override public void status(String text){PracticeActivity.this.status(text);}
        });
        action(R.id.back,v->finish());
        action(R.id.guide_entry,v->{
            interrupt();releaseEngine();
            startActivity(new Intent(this,com.qiyi.board.assist.GuideActivity.class));
        });
        action(R.id.photo,v->{
            interrupt();status("请选择一张赛后截图");
            Intent open=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true);
            try {picker.launch(open);}catch(android.content.ActivityNotFoundException e){status("系统未提供文件选择器");}
        });
        action(R.id.standard,v->{interrupt();replace(Fen.initialFen(),false,"从标准开局重新练习");});
        action(R.id.flip,v->board.setFlipped(!board.isFlipped()));
        action(R.id.undo,v->{
            interrupt();boolean undone=game.undo();refresh(null);
            status(undone?"已撤销一步，自动行棋已暂停":"已到练习起点");detail.setText(R.string.practice_details);
        });
        action(R.id.settings,v->{interrupt();configure();});
        action(R.id.record,v->{interrupt();record();});
        action(R.id.analyze,v->start(PracticeLoop.Mode.ANALYZE));
        action(R.id.play_one,v->start(PracticeLoop.Mode.ONE_MOVE));
        action(R.id.start,v->start(MODES[player]));
        action(R.id.pause,v->{interrupt();status("已暂停 · 点开始继续");});
        action(R.id.stop,v->{interrupt();releaseEngine();arrows.clear();status("已停止 · 引擎已释放");});
        refresh(null); showOptions();prepare();
    }
    private void action(int id,View.OnClickListener listener){findViewById(id).setOnClickListener(listener);}
    private void status(String message){status.setText(message);}
    private void showOptions(){
        String budget=settings.mode()==SearchSettings.Mode.DEPTH?getString(R.string.budget_depth,settings.depth()):getString(R.string.budget_time,settings.moveTimeMs());
        options.setText(getString(R.string.practice_mode,players[player],policies[policy],budget));
    }
    private void prepare(){
        if(loading)return;
        loading=true;status.setText(R.string.practice_busy);
        android.content.Context app=getApplicationContext();
        io.execute(()->{
            try {
                String problem=new EngineAssets(app).install(null);
                EngineBridge ready=problem==null?EngineInstaller.create(app,BoardKind.XIANGQI):null;
                ui.post(()->{
                    if(isDestroyed()||isFinishing())return;
                    loading=false;engine=ready;
                    if(problem!=null)status(problem);
                    else if(!ready.isAvailable())status(ready.unavailableReason());
                    else if(status.getText().toString().equals(getString(R.string.practice_busy)))status.setText(R.string.practice_idle);
                });
            } catch(RuntimeException e){ui.post(()->{if(!isDestroyed()){loading=false;status("校验失败，点开始重新准备");}});}
        });
    }
    private void releaseEngine(){ if(engine instanceof AbstractEngineBridge e)e.shutdown(); }
    private void interrupt(){
        photos.cancel(); if(loop!=null)loop.pause();loop=null;
        source=-1;board.setSelection(false,-1,-1);
    }
    private void start(PracticeLoop.Mode mode){
        if(!foreground || !hasWindowFocus())return;
        interrupt();
        if(loading){status.setText(R.string.practice_busy);return;}
        if(engine==null || !engine.isAvailable()){prepare();return;}
        arrows.clear();
        loop=new PracticeLoop(game,engine,settings,ui::post,r->ui.postDelayed(r,650),(message,report)->{
            if(!foreground || isFinishing() || isDestroyed())return;
            status(message);detail.setText(report.isEmpty()?getString(R.string.practice_details):report);
            if(loop!=null)refresh(loop.lastMove());
        });
        loop.start(mode, PracticeGame.Policy.values()[policy]);
    }
    private void refresh(String move){
        XiangqiBoard b=game.board(); board.setBoard(b);
        String side=b.sideToMove()==Piece.Kind.RED?"红方":"黑方";
        if(XiangqiRules.isInCheck(b,b.sideToMove()))side+="应将 · ";
        turn.setText(getString(R.string.practice_turn,side,game.notation().size(),game.repetitions()));
        int[] step=move==null?null:PickText.parse(BoardKind.XIANGQI,move,10,9);
        if(step==null)arrows.clear();else arrows.set(Collections.singletonList(
                new BoardArrow(step[0],step[1],step[2],step[3],null,0xffad3826)));
    }
    private void tap(int row,int col){
        if(photos.busy() || !foreground || (loop!=null && loop.active() && !loop.humanTurn()))return;
        XiangqiBoard b=game.board();Piece piece=b.get(row,col);
        if(piece!=null && piece.kind()==b.sideToMove()) {
            source=source==row*9+col?-1:row*9+col;
            board.setSelection(source>=0,row,col);return;
        }
        if(source<0){status("请先选择行棋方的棋子");return;}
        String uci=PvTrail.protocolMove(BoardKind.XIANGQI,source/9,source%9,row,col);
        source=-1;board.setSelection(false,-1,-1);
        if(loop!=null && loop.active()) {
            if(!loop.humanMove(uci))status("走法不合法，请重新选择");
        } else if(game.play(uci)) {
            refresh(uci);status("已记录 · 可继续走子或分析");detail.setText(R.string.practice_details);
        } else status("走法不合法，请重新选择");
    }
    private void acceptPhoto(String fen,boolean flipped){
        interrupt();
        if(fen.equals(game.fen())){
            orientPhoto(flipped);refresh(null);status("局面相同，未重复记谱");return;
        }
        String next=game.singleStepTo(fen);
        if(next!=null && game.play(next)) {
            orientPhoto(flipped);refresh(next);status("识别到相邻着法，已追加棋谱");detail.setText(R.string.practice_details);return;
        }
        replace(fen,flipped,"截图与当前盘面不是连续一步，将作为新的练习起点");
    }
    private void orientPhoto(boolean flipped){
        board.setFlipped(flipped);player=flipped?1:0;showOptions();
    }
    private void replace(String fen,boolean flip,String reason){
        Runnable apply=()->{
            game=new PracticeGame(fen);orientPhoto(flip);refresh(null);
            status("已载入 · 请选择练习方式");detail.setText(R.string.practice_details);
        };
        if(game.notation().isEmpty() && Fen.initialFen().equals(game.fen())){apply.run();return;}
        status("练习已暂停");
        new AlertDialog.Builder(this).setTitle("替换练习局面？").setMessage(reason+"。本桌记录将清空，原棋桌不受影响。")
                .setPositiveButton("替换",(d,w)->apply.run()).setNegativeButton("保留",null).show();
    }
    private void configure(){
        String[] entries={"对练方式 · "+players[player],"防循环 · "+policies[policy],"思考时间或深度"};
        new AlertDialog.Builder(this).setTitle("练习设置 · 最多 5 个候选").setItems(entries,(d,i)->{
            if(i==0) select("对练方式",players,player,n->{player=n;if(n!=2)board.setFlipped(n==1);});
            if(i==1) select("允许分差（厘兵）",new String[]{"保守 · 10 cp","均衡 · 25 cp","积极 · 50 cp"},policy,n->policy=n);
            if(i==2) select("每步预算",new String[]{"1 秒","3 秒","5 秒","10 秒","沿用主棋桌的时间或深度"},-1,n->{
                if(n==4)settings=new SearchSettingsStore(this).load().setMultiPv(5);
                else settings.setMode(SearchSettings.Mode.TIME).setMoveTimeMs(new int[]{1000,3000,5000,10000}[n]);
            });
        }).setNegativeButton("关闭",null).show();status("已暂停 · 设置仅用于练习桌");
    }
    private void select(String title,String[] entries,int current,java.util.function.IntConsumer change){
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(entries,current,(d,i)->{
            change.accept(i);showOptions();d.dismiss();
        }).setNegativeButton("取消",null).show();
    }
    private void record(){
        List<String> moves=game.notation();
        TextView text=new TextView(this);text.setTextColor(getColor(R.color.cream_text));text.setBackgroundColor(getColor(R.color.panel_bg));
        text.setTextSize(16);text.setPadding(32,24,32,24);text.setTextIsSelectable(true);
        text.setText(moves.isEmpty()?"还没有记录。静态截图不会推断手顺。":String.join("  ",moves));
        ScrollView scroll=new ScrollView(this);scroll.addView(text);
        new AlertDialog.Builder(this).setTitle("自练习起点起 · 长按复制").setView(scroll).setPositiveButton("关闭",null).show();
        status("已暂停 · 可查看本局棋谱");
    }
    @Override protected void onResume(){super.onResume();foreground=true;}
    @Override protected void onPause(){
        foreground=false;
        if(loop!=null && loop.active()){loop.pause();status("切到后台，自动行棋已暂停");}
        super.onPause();
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus && loop!=null && loop.active()){loop.pause();status("窗口失焦，自动行棋已暂停");}
    }
    @Override protected void onStop(){releaseEngine();super.onStop();}
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putString("root",game.initialFen());out.putStringArrayList("moves",new ArrayList<>(game.protocolMoves()));
        out.putBoolean(FLIP,board.isFlipped());out.putInt("player",player);out.putInt("policy",policy);
    }
    @Override protected void onDestroy(){interrupt();releaseEngine();io.shutdownNow();ui.removeCallbacksAndMessages(null);super.onDestroy();}
}
