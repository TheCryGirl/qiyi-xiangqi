package com.qiyi.board;

import android.content.Intent;
import android.os.*;
import android.view.View;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import com.qiyi.board.engine.*;
import com.qiyi.board.model.*;
import com.qiyi.board.practice.PracticeGame;
import com.qiyi.board.practice.PracticeLoop;
import com.qiyi.board.result.PickText;
import com.qiyi.board.result.PvTrail;
import com.qiyi.board.settings.*;
import com.qiyi.board.view.BoardView;
import com.qiyi.board.view.OptionRow;
import com.qiyi.board.view.PracticePanel;
import com.qiyi.board.view.Studio;
import com.qiyi.board.vision.PhotoReview;
import java.util.*;
import java.util.concurrent.*;

/** Private, local practice workspace. It never writes to the regular table's game or search settings. */
public final class PracticeActivity extends AppCompatActivity {
    static final String FLIP="flip";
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
    private boolean loading, foreground, setup=true, photoSource, standardSource;
    private PracticeLoop.Mode pendingMode;
    private int source=-1;
    private final String[] players={"我执红","我执黑","双 AI"};
    private final String[] policies={"保守","均衡","积极"};
    private int player, policy=1, think=4;
    private static final int[] THINK={1000,3000,5000,10000};
    private static final PracticeLoop.Mode[] MODES={PracticeLoop.Mode.HUMAN_RED,PracticeLoop.Mode.HUMAN_BLACK,PracticeLoop.Mode.BOTH};
    private Studio studio;
    private PracticePanel panel;
    private LinearLayout host, modeGroup;
    private View setupView, playView;
    private OptionRow setupStandard, setupPhoto, setupThink, setupPolicy;
    private Button setupStart;
    private Button practiceFullscreen;
    private boolean fullscreen;
    private final Map<Integer,Integer> fullscreenSavedVisibilities = new HashMap<>();
    private int fullscreenBaseLeft, fullscreenBaseRight;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Studio.noWindowAnimations(this);
        studio=new Studio(this);
        host=new LinearLayout(this);
        host.setOrientation(LinearLayout.VERTICAL);
        setContentView(host);
        setupView=getLayoutInflater().inflate(R.layout.practice_setup,host,false);
        playView=getLayoutInflater().inflate(R.layout.activity_practice,host,false);
        host.addView(setupView);
        host.addView(playView);
        studio.attach(host,2,"人机对练",()->studio.dialog(getString(R.string.practice_help_title),getString(R.string.practice_help)));
        panel=new PracticePanel(this,studio.dark);
        settings=new SearchSettingsStore(this).load().setMultiPv(5);
        board=findViewById(R.id.practice_board);status=findViewById(R.id.status);
        detail=findViewById(R.id.line_detail);turn=findViewById(R.id.turn);options=findViewById(R.id.options);
        board.setArrowSet(arrows);arrows.setListener(s->board.invalidate());
        board.setOnBoardTouchListener(this::tap);
        String initial=Studio.position(this);
        boolean flip=Studio.flipped(this);
        try {game=new PracticeGame(initial);} catch(IllegalArgumentException bad) {
            game=new PracticeGame(Fen.initialFen());
            detail.setText(getString(R.string.practice_bad_start,bad.getMessage()));
        }
        photoSource=false;
        standardSource=Fen.initialFen().equals(game.fen());
        if(state!=null){
            String saved=state.getString("root");ArrayList<String> history=state.getStringArrayList("moves");
            if(saved!=null && history!=null){
                PracticeGame restored=new PracticeGame(saved);
                for(String move:history)if(!restored.play(move))break;
                game=restored;
            }
            flip=state.getBoolean(FLIP);player=state.getInt("player");policy=state.getInt("policy",1);
            think=state.getInt("think",1);setup=state.getBoolean("setup",true);
            photoSource=state.getBoolean("photo");standardSource=state.getBoolean("standard",standardSource);
            if(think<0||think>THINK.length)think=1;
        }
        board.setFlipped(flip);player=state==null && flip?1:player;
        photos=new PhotoReview(this,io,new PhotoReview.Callback(){
            @Override public void ready(String fen,boolean flipped){acceptPhoto(fen,flipped);}
            @Override public void status(String text){PracticeActivity.this.status(text);}
        });
        action(R.id.back,v->{if(fullscreen)setPracticeFullscreen(false);else showSetup();});
        action(R.id.photo,v->pickPhoto());
        action(R.id.standard,v->{interrupt();loadSource(Fen.initialFen(),false,true,false);});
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
        bindSetup();
        refresh(null); showOptions();
        show(setup);
        getOnBackPressedDispatcher().addCallback(this,new androidx.activity.OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){
                if(fullscreen)setPracticeFullscreen(false);
                else if(!setup)showSetup();else studio.open(0);
            }
        });
        int direction=getIntent().getIntExtra(Studio.DIRECTION,0);
        if(direction!=0)studio.animateContentIn(direction);
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        int direction=intent.getIntExtra(Studio.DIRECTION,0);
        if(direction!=0)studio.animateContentIn(direction);
    }
    private void bindSetup(){
        modeGroup=setupView.findViewById(R.id.practice_mode);
        setupStandard=setupView.findViewById(R.id.setup_standard);
        setupPhoto=setupView.findViewById(R.id.setup_photo);
        setupThink=setupView.findViewById(R.id.setup_think);
        setupPolicy=setupView.findViewById(R.id.setup_policy);
        setupStart=setupView.findViewById(R.id.setup_start);
        practiceFullscreen=findViewById(R.id.practice_fullscreen);
        practiceFullscreen.setOnClickListener(v->setPracticeFullscreen(!fullscreen));
        setupStandard.setOnClickListener(v->chooseSource());
        setupPhoto.setOnClickListener(v->pickPhoto());
        setupThink.setOnClickListener(v->chooseThink());
        setupPolicy.setOnClickListener(v->choosePolicy());
        setupStart.setOnClickListener(v->beginPractice());
        View hero=setupView.findViewById(R.id.practice_hero);
        hero.setBackground(studio.shape(0xffebeee3,20));hero.setClipToOutline(true);
        paintSetup();
    }
    private void paintSetup(){
        studio.card(setupView.findViewById(R.id.practice_source));
        studio.card(setupView.findViewById(R.id.practice_options_card));
        studio.primary(setupStart);
        setupView.findViewById(R.id.practice_rule_source).setBackgroundColor(studio.divider);
        setupView.findViewById(R.id.practice_rule_think).setBackgroundColor(studio.divider);
        setupStart.setText(game.notation().isEmpty()?"开始对练":"继续对练");
        studio.segments(modeGroup,players,player,n->{
            player=n;if(n!=2)board.setFlipped(n==1);showOptions();paintSetup();
        });
        studio.row(setupStandard,sourceLabel(),getString(R.string.practice_change),"board");
        studio.row(setupPhoto,"导入赛后截图",photoSource?getString(R.string.practice_source_photo):getString(R.string.practice_import),"photo");
        studio.row(setupThink,getString(R.string.practice_think),thinkLabel(),"clock");
        studio.row(setupPolicy,getString(R.string.practice_loop),policies[policy],"loop");
        for(int id:new int[]{R.id.practice_mode_title,R.id.practice_start_title,R.id.practice_option_title})
            studio.label(setupView.findViewById(id),true);
    }
    private String sourceLabel(){
        if(photoSource)return getString(R.string.practice_source_photo);
        if(standardSource)return getString(R.string.practice_source_standard);
        return getString(R.string.practice_source_main);
    }
    private String thinkLabel(){
        if(think==THINK.length)return Studio.budget(settings);
        return (THINK[think]/1000)+" 秒";
    }
    private void chooseSource(){
        String[] entries={getString(R.string.practice_source_standard),getString(R.string.practice_source_main)};
        select("起始局面",entries,photoSource?-1:(standardSource?0:1),n->{
            interrupt();
            if(n==0)loadSource(Fen.initialFen(),player==1,true,false);
            else {
                String main=Studio.position(this);
                loadSource(main==null||main.isEmpty()?Fen.initialFen():main,Studio.flipped(this),false,false);
            }
        });
    }
    private void chooseThink(){
        select("每步思考",new String[]{"1 秒","3 秒","5 秒","10 秒",getString(R.string.practice_think_follow)},think,n->{
            think=n;
            reloadBudget();
            showOptions();paintSetup();
        });
    }
    private void choosePolicy(){
        select("允许分差（厘兵）",new String[]{"保守 · 10 cp","均衡 · 25 cp","积极 · 50 cp"},policy,n->{
            policy=n;showOptions();paintSetup();
        });
    }
    private void beginPractice(){
        if(player!=2)board.setFlipped(player==1);
        show(false);showOptions();start(MODES[player]);
    }
    private void showSetup(){
        if(fullscreen)setPracticeFullscreen(false);
        interrupt();releaseEngine();show(true);status(getString(R.string.practice_setup_status));paintSetup();
    }
    private void show(boolean preparing){
        setup=preparing;
        setupView.setVisibility(preparing?View.VISIBLE:View.GONE);
        playView.setVisibility(preparing?View.GONE:View.VISIBLE);
    }
    private void pickPhoto(){
        interrupt();status("请选择一张赛后截图");
        Intent open=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        try {picker.launch(open);}catch(android.content.ActivityNotFoundException e){status("系统未提供文件选择器");}
    }
    private void action(int id,View.OnClickListener listener){findViewById(id).setOnClickListener(listener);}
    private void status(String message){
        status.setText(message);
        if(setup && !message.equals(getString(R.string.practice_setup_status)))Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
    }
    private void showOptions(){
        String budget=think==THINK.length
                ?(settings.mode()==SearchSettings.Mode.DEPTH?getString(R.string.budget_depth,settings.depth()):getString(R.string.budget_time,settings.moveTimeMs()))
                :thinkLabel();
        options.setText(getString(R.string.practice_mode,players[player],policies[policy],budget));
    }
    private void prepare(){
        if(loading || setup)return;
        loading=true;status.setText(R.string.practice_busy);
        android.content.Context app=getApplicationContext();
        io.execute(()->{
            try {
                String problem=new EngineAssets(app).install(null);
                EngineBridge ready=problem==null?EngineInstaller.create(app,BoardKind.XIANGQI):null;
                ui.post(()->{
                    if(isDestroyed()||isFinishing())return;
                    loading=false;engine=ready;
                    PracticeLoop.Mode requested=pendingMode;pendingMode=null;
                    if(problem!=null)status(problem);
                    else if(!ready.isAvailable())status(ready.unavailableReason());
                    else if(requested!=null && foreground && hasWindowFocus() && !setup)start(requested);
                    else if(status.getText().toString().equals(getString(R.string.practice_busy)))status.setText(R.string.practice_idle);
                });
            } catch(RuntimeException e){ui.post(()->{if(!isDestroyed()){loading=false;pendingMode=null;status("校验失败，点开始重新准备");}});}
        });
    }
    private void releaseEngine(){ if(engine instanceof AbstractEngineBridge e)e.shutdown(); }
    private void interrupt(){
        pendingMode=null;
        photos.cancel(); if(loop!=null)loop.pause();loop=null;
        source=-1;board.setSelection(false,-1,-1);
    }
    private void start(PracticeLoop.Mode mode){
        if(!foreground || !hasWindowFocus() || setup)return;
        interrupt();
        if(loading || engine==null || !engine.isAvailable()){pendingMode=mode;prepare();return;}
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
        if(photos.busy() || pendingMode!=null || !foreground || setup || (loop!=null && loop.active() && !loop.humanTurn()))return;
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
            markPhoto();orientPhoto(flipped);refresh(null);status("局面相同，未重复记谱");enterReview();return;
        }
        String next=game.singleStepTo(fen);
        if(next!=null && game.play(next)) {
            markPhoto();orientPhoto(flipped);refresh(next);status("识别到相邻着法，已追加棋谱");detail.setText(R.string.practice_details);enterReview();return;
        }
        confirmReplace(fen,flipped,true,false,"截图与当前盘面不是连续一步，将作为新的练习起点");
    }
    private void markPhoto(){photoSource=true;standardSource=false;}
    private void enterReview(){
        pendingMode=null;show(false);paintSetup();
    }
    private void loadSource(String fen,boolean flip,boolean standard,boolean photo){
        confirmReplace(fen,flip,photo,standard,standard?"从标准开局重新练习":"改用进入对练时的主盘");
    }
    private void orientPhoto(boolean flipped){
        board.setFlipped(flipped);player=flipped?1:0;showOptions();
    }
    private void confirmReplace(String fen,boolean flip,boolean photo,boolean standard,String reason){
        Runnable apply=()->{
            try {game=new PracticeGame(fen);} catch(IllegalArgumentException bad){
                status(getString(R.string.practice_bad_start,bad.getMessage()));paintSetup();return;
            }
            photoSource=photo;standardSource=standard && !photo;
            if(photo)orientPhoto(flip);else board.setFlipped(player==2?flip:player==1);
            refresh(null);
            status("已载入 · 请核对后开始对练");detail.setText(R.string.practice_details);
            if(photo)enterReview();else paintSetup();
        };
        if(game.notation().isEmpty() && (fen.equals(game.fen()) || Fen.initialFen().equals(game.fen()))){apply.run();return;}
        status("练习已暂停");
        Studio.prompt(this).setTitle("替换练习局面？")
                .setMessage(reason+"。本桌记录将清空，原棋桌不受影响。")
                .setPositiveButton("替换",(d,w)->apply.run()).setNegativeButton("保留",(d,w)->paintSetup()).show();
    }
    private void configure(){
        String[] entries={"对练方式 · "+players[player],"防循环 · "+policies[policy],"思考时间或深度"};
        select("练习设置 · 最多 5 个候选",entries,-1,i->{
            if(i==0) select("对练方式",players,player,n->{player=n;if(n!=2)board.setFlipped(n==1);showOptions();paintSetup();});
            if(i==1) choosePolicy();
            if(i==2) chooseThink();
        });status("已暂停 · 设置仅用于练习桌");
    }
    private void select(String title,String[] entries,int current,java.util.function.IntConsumer change){
        Studio.prompt(this).setTitle(title)
                .setSingleChoiceItems(entries,current,(d,i)->{d.dismiss();change.accept(i);})
                .setNegativeButton("取消",null).show();
    }
    private void record(){
        List<String> moves=game.notation();
        TextView text=new TextView(this);text.setTextColor(studio.ink);text.setBackgroundColor(studio.surface);
        text.setTextSize(16);text.setPadding(32,24,32,24);text.setTextIsSelectable(true);
        text.setText(moves.isEmpty()?"还没有记录。静态截图不会推断手顺。":String.join("  ",moves));
        ScrollView scroll=new ScrollView(this);scroll.addView(text);
        Studio.prompt(this).setTitle("自练习起点起 · 长按复制").setView(scroll).setPositiveButton("关闭",null).show();
        status("已暂停 · 可查看本局棋谱");
    }
    private void reloadBudget(){
        settings=StudioPreferences.budget(new SearchSettingsStore(this).load(),think<THINK.length?THINK[think]:0).setMultiPv(5);
    }
    /** Fullscreen hides setup/analysis rows and shared chrome; the practice session is untouched. */
    private void setPracticeFullscreen(boolean on){
        if(fullscreen==on)return;
        fullscreen=on;
        studio.setFullscreen(on);
        Studio.hideSystemBars(this,on);
        View content=playView.findViewById(R.id.practice_scroll_content);
        if(on){
            fullscreenSavedVisibilities.clear();
            for(int id:new int[]{R.id.privacy,R.id.photo,R.id.standard,R.id.analyze,R.id.play_one,R.id.record,R.id.report_card}){
                View v=playView.findViewById(id);
                if(v!=null){fullscreenSavedVisibilities.put(id,v.getVisibility());v.setVisibility(View.GONE);}
            }
            fullscreenBaseLeft=content.getPaddingLeft();fullscreenBaseRight=content.getPaddingRight();
            content.setPadding(0,content.getPaddingTop(),0,content.getPaddingBottom());
        }else{
            for(Map.Entry<Integer,Integer> e:fullscreenSavedVisibilities.entrySet()){
                View v=playView.findViewById(e.getKey());
                if(v!=null)v.setVisibility(e.getValue());
            }
            fullscreenSavedVisibilities.clear();
            content.setPadding(fullscreenBaseLeft,content.getPaddingTop(),fullscreenBaseRight,content.getPaddingBottom());
        }
        practiceFullscreen.setText(on?"退出":"全屏");
        practiceFullscreen.setContentDescription(on?"退出全屏":"进入全屏");
        host.requestApplyInsets();
        if(android.animation.ValueAnimator.areAnimatorsEnabled()){
            board.animate().cancel();board.setAlpha(0.78f);
            board.animate().alpha(1f).setDuration(180).start();
        }else board.setAlpha(1f);
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;
        if(fullscreen)Studio.hideSystemBars(this,true);
        studio.refreshTheme();if(panel!=null)panel.theme(studio.dark);
        reloadBudget();
        showOptions();
        paintSetup();
    }
    @Override protected void onPause(){
        foreground=false;
        if(pendingMode!=null)status("已暂停 · 点开始继续");
        pendingMode=null;
        if(loop!=null && loop.active()){loop.pause();status("切到后台，自动行棋已暂停");}
        super.onPause();
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(focus&&fullscreen)Studio.hideSystemBars(this,true);
        if(!focus)pendingMode=null;
        if(!focus && loop!=null && loop.active()){loop.pause();status("窗口失焦，自动行棋已暂停");}
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig){
        super.onConfigurationChanged(newConfig);
        if(fullscreen)Studio.hideSystemBars(this,true);
        getWindow().getDecorView().requestApplyInsets();
    }
    @Override protected void onStop(){releaseEngine();super.onStop();}
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putString("root",game.initialFen());out.putStringArrayList("moves",new ArrayList<>(game.protocolMoves()));
        out.putBoolean(FLIP,board.isFlipped());out.putInt("player",player);out.putInt("policy",policy);
        out.putInt("think",think);out.putBoolean("setup",setup);
        out.putBoolean("photo",photoSource);out.putBoolean("standard",standardSource);
    }
    @Override protected void onDestroy(){interrupt();releaseEngine();io.shutdownNow();ui.removeCallbacksAndMessages(null);super.onDestroy();}
}
