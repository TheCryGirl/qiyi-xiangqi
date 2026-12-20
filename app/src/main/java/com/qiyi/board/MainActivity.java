package com.qiyi.board;

import android.content.Context;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.tabs.TabLayout;
import com.qiyi.board.engine.AbstractEngineBridge;
import com.qiyi.board.engine.EngineAssets;
import com.qiyi.board.engine.EngineBridge;
import com.qiyi.board.engine.EngineCallback;
import com.qiyi.board.engine.EngineInstaller;
import com.qiyi.board.engine.UnavailableEngine;
import com.qiyi.board.result.AnalysisFrames;
import com.qiyi.board.view.TableChrome;
import com.qiyi.board.view.Studio;
import com.qiyi.board.view.StudioSettings;
import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.engine.SearchRequest;
import com.qiyi.board.engine.PositionValidator;
import com.qiyi.board.model.ArrowSet;
import com.qiyi.board.model.Board;
import com.qiyi.board.model.BoardArrow;
import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.ChineseNotation;
import com.qiyi.board.model.RecordArchive;
import com.qiyi.board.model.ReplayImport;
import com.qiyi.board.model.Fen;
import com.qiyi.board.model.GomokuBoard;
import com.qiyi.board.model.GomokuPlacement;
import com.qiyi.board.model.GomokuRule;
import com.qiyi.board.model.PlayMode;
import com.qiyi.board.model.Piece;
import com.qiyi.board.model.XiangqiBoard;
import com.qiyi.board.model.XiangqiHint;
import com.qiyi.board.model.XiangqiInteraction;
import com.qiyi.board.result.FollowSession;
import com.qiyi.board.result.FollowText;
import com.qiyi.board.result.PickText;
import com.qiyi.board.result.PvTrail;
import com.qiyi.board.result.SearchPick;
import com.qiyi.board.result.XiangqiReview;
import com.qiyi.board.settings.SearchSettings;
import com.qiyi.board.settings.SearchSettingsStore;
import com.qiyi.board.view.BoardFrame;
import com.qiyi.board.view.BoardView;
import com.qiyi.board.view.OptionRow;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 唯一的 Activity。负责摆棋交互、棋种切换、搜索设置、FEN 导入导出与引擎分析编排。
 *
 * <p>所有棋类逻辑都在 {@code model} 包（纯 Java，可单测），引擎调用都在 {@code engine} 包，
 * 本类只做界面编排：不判断走子合法性、不计算分值、不生成任何引擎结果。
 * 引擎没给出的数字一律显示为「—」。
 */
public class MainActivity extends AppCompatActivity implements BoardView.OnBoardTouchListener {

    /** 摆棋工具：放置 / 擦除。 */
    private enum Tool { PLACE, ERASE }

    private final GomokuBoard gomoku = new GomokuBoard();
    private final XiangqiBoard xiangqi = new XiangqiBoard();
    /** 本局中文棋谱记录（每步一条，如 炮二平五）。编辑局面后清空。 */
    private final List<String> moveLog = new ArrayList<>();
    private boolean protectArchive;
    /** 点击时预生成的记谱，落子核对通过后才写入记录。 */
    private String pendingNotation;
    /** 撤销过程中不要清空整份棋谱记录（只退掉最后一步）。 */
    private boolean undoing;
    private final ArrowSet arrows = new ArrowSet();

    /** 两步操作的状态机：选中/预选都在这里，视图只按它高亮。 */
    private final GomokuPlacement gomokuPlacement = new GomokuPlacement(gomoku);
    private final XiangqiInteraction xiangqiInteraction = new XiangqiInteraction(xiangqi);

    private BoardView boardView;
    private TextView statusText;
    private TextView engineText;
    private TextView resultTitle;
    private TextView resultText;
    private TextView summaryText;
    private TextView nextText;
    private boolean dark;
    private int ink, accent;
    private boolean followRequested;
    private Button analyzeXiangqiButton;
    private Button analyzeGomokuButton;
    private Button stopXiangqiButton;
    private Button stopGomokuButton;
    private LinearLayout palette;
    private RadioGroup kindGroup;
    private RadioGroup paletteGroup;
    private Button paletteToggleButton;
    private TextView titleText;
    private AlertDialog dialog;

    /** 素材栏是否展开。默认收起，符合「传统棋桌」主界面。 */
    private boolean paletteExpanded;

    /** 面板按钮列表（含「移动」与「擦除」），用于刷新选中态。 */
    private final List<Button> paletteButtons = new ArrayList<>();

    /** 「移动」按钮的标记，用来区分它是模式而不是某种棋子素材。 */
    private static final String PALETTE_MODE_TAG = "mode:move";

    private SearchSettingsStore store;
    private SearchSettings settings;

    /** 本应用只提供一种棋盘：不读取存档里的棋种，也不提供切换。 */
    private static final BoardKind SUPPORTED_KIND = BoardKind.XIANGQI;
    private BoardKind currentKind = SUPPORTED_KIND;
    private Tool tool = Tool.PLACE;

    /** 当前选中的摆棋素材：五子棋为黑/白子，象棋为某个棋子。 */
    private Piece palettePiece = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);

    /**
     * 五子棋是否由用户手动挑过颜色。
     *
     * <p>默认 false：落子颜色按行棋方自动切换。用户明确点过黑/白子后为 true，
     * 但自动换色仍然是主路径（需求要求确认后按 sideToMove 自动换色）。
     */
    private boolean manualGomokuColor;

    /** 正在进行的搜索句柄。 */
    private com.qiyi.board.engine.StopToken runningSearch;
    private long requestToken;
    private TableChrome tableChrome;
    private Studio studio;
    private StudioSettings settingsPage;
    private boolean inSettings, editingEngine, boardFullscreen;
    private TextView scoreText;
    private AnalysisFrames analysisFrames;
    private EngineBridge engine = new UnavailableEngine(SUPPORTED_KIND);
    private boolean preparingEngine;
    private String engineFailure;

    /** 引擎数据安装用的单线程池（复制权重不该占用主线程，也不该并发）。 */
    private final ExecutorService backgroundExecutor = Executors.newSingleThreadExecutor();

    /**
     * 本次搜索的候选聚合与首选判定（纯 Java，逻辑在 {@link SearchPick}，可单测）。
     * 只保留「当前这一轮」的结果 —— 换局面即整体清空，避免把旧局面的候选显示到新局面。
     */
    private final SearchPick pick = new SearchPick();

    /** 用户点了「停止」：结果可能不完整，展示时要说明。 */
    private boolean searchStopped;

    /**
     * 连续分析（跟随）：用户手动开始一轮之后，规则对局里每走一步就自动续算新盘面。
     *
     * <p>状态与判定都在 {@link FollowSession}（纯 Java，可单测）：本类只负责在正确的时机
     * 把「手动开始 / 一选上报 / 真正落子 / 停止」交给它，并把它的结论画到界面上。
     */
    private final FollowSession follow = new FollowSession();

    /** 独立的连续分析入口，手动分析不自动跟随。 */
    private Button stopFollowButton;

    /** 「上轮预测」箭头的颜色：与一选的红、候选的灰都不同，一眼能分开。 */
    private static final int COLOR_PREDICTION = 0xFF6A1B9A;

    // —— 这一击可能落在盘上的那一步棋：点击前记下真实起终点/落点，落子后再核对 ——

    /** 起点（象棋）或 -1（五子棋/未形成一条从起点到终点的着法）。 */
    private int tapFromRow = -1;
    private int tapFromCol = -1;
    /** 终点（两种棋都是落点）。 */
    private int tapToRow = -1;
    private int tapToCol = -1;
    /** 点击前轮到谁走；落子后必须换手才算「真正的一步」。 */
    private Piece.Kind sideBeforeTap;
    /** 这一步的引擎协议串（{@link PvTrail#protocolMove}）；{@code null} 表示这一击不可能成着。 */
    private String tappedMove;

    /** 本轮搜索起算时刻（仅用于 logcat 记录首个一选花了多久）。 */
    private long roundStartElapsedMs;
    /** 本轮是否已经记录过首个真实一选。 */
    private boolean firstPickLogged;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Studio.noWindowAnimations(this);
        LinearLayout shell=new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        View table=getLayoutInflater().inflate(R.layout.activity_main,shell,false);
        shell.addView(table,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
        setContentView(shell);
        studio=new Studio(this);
        studio.attach(shell,0,"设置",null);
        settingsPage=new StudioSettings(this,studio,this::toggleTheme,
                ()->openPanel(true),()->{selectTab(0);openPanel(false);},this::saveSearchSettings);
        shell.addView(settingsPage.view(),2,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
        settingsPage.view().setVisibility(View.GONE);
        studio.boardTabs(this::selectTab,findViewById(R.id.btn_practice));
        studio.showTab(0);
        getWindow().setBackgroundDrawable(null);

        store = new SearchSettingsStore(this);
        settings = store.load();

        boardView = findViewById(R.id.board_view);
        tableChrome = new TableChrome(this);
        tableChrome.adapt(1.16f, () -> {
            boardView.setReviewMode(!boardFullscreen && tableChrome.expanded() && !tableChrome.wide());
            resizeBoardFrame(tableChrome.expanded());
        });
        tableChrome.updateBudget(settings);
        analysisFrames = new AnalysisFrames(boardView::postOnAnimation, () -> {
            renderCandidates();
            updateArrows();
        });
        statusText = findViewById(R.id.text_status);
        engineText = findViewById(R.id.text_engine);
        summaryText = findViewById(R.id.text_summary);
        scoreText = findViewById(R.id.studio_score);
        nextText = findViewById(R.id.text_next);
        dark = Studio.dark(this);
        findViewById(R.id.btn_theme).setOnClickListener(v -> toggleTheme());
        resultTitle = findViewById(R.id.text_result_title);
        resultText = findViewById(R.id.text_result);
        palette = findViewById(R.id.palette);
        kindGroup = findViewById(R.id.group_kind);
        titleText = findViewById(R.id.text_title);
        analyzeXiangqiButton = findViewById(R.id.btn_analyze);
        analyzeGomokuButton = findViewById(R.id.btn_analyze_gomoku);
        stopXiangqiButton = findViewById(R.id.btn_stop);
        stopGomokuButton = findViewById(R.id.btn_stop_gomoku);

        boardView.setOnBoardTouchListener(this);
        boardView.setArrowSet(arrows);
        arrows.setListener(set -> boardView.invalidate());

        applyEdgeToEdgeInsets();
        findViewById(R.id.table_scroll).addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if ((r - l != oldR - oldL || b - t != oldB - oldT)
                    && findViewById(R.id.scroll_result).getVisibility() == View.VISIBLE) {
                resizeBoardFrame(true);
            }
        });

        findViewById(R.id.btn_undo).setOnClickListener(v -> onUndo());
        findViewById(R.id.btn_flip).setOnClickListener(v -> boardView.setFlipped(!boardView.isFlipped()));
        findViewById(R.id.btn_notation).setOnClickListener(v -> showNotationCenter());
        findViewById(R.id.btn_fullscreen).setOnClickListener(v -> setBoardFullscreen(!boardFullscreen));
        findViewById(R.id.btn_clear).setOnClickListener(v -> onClear());
        findViewById(R.id.btn_reset).setOnClickListener(v -> onReset());
        findViewById(R.id.btn_swap_side).setOnClickListener(v -> onSwapSide());
        findViewById(R.id.btn_settings).setOnClickListener(v -> openPanel(false));
        findViewById(R.id.btn_toggle_result).setOnClickListener(v -> toggleResultPanel());
        paletteToggleButton = findViewById(R.id.btn_palette_toggle);
        paletteToggleButton.setOnClickListener(v -> togglePalette());
        stopXiangqiButton.setOnClickListener(v -> onStopSearch());
        stopGomokuButton.setOnClickListener(v -> onStopSearch());
        // 桌面上「分析」是唯一入口：搜索中它变成「停止」，避免多一个常驻按钮
        analyzeXiangqiButton.setOnClickListener(v -> onPrimaryAction());
        analyzeGomokuButton.setOnClickListener(v -> onAnalyze());

        stopFollowButton = findViewById(R.id.btn_follow);
        stopFollowButton.setOnClickListener(v -> {
            if (follow.active()) {
                onStopFollow();
            } else if (!isRuleBased()) {
                toast("请先退出摆棋，再开启连续分析");
            } else {
                followRequested = true;
                startSearch(true);
            }
        });
        applyTableTheme();

        kindGroup.setOnCheckedChangeListener((group, checkedId) -> {
            BoardKind kind = checkedId == R.id.radio_xiangqi ? BoardKind.XIANGQI : BoardKind.GOMOKU;
            switchKind(kind);
        });

        restoreState();
        applyKindUi();
        setPaletteExpanded(!isRuleBased());
        invalidateAll();

        // 引擎数据（权重/配置）与本棋种引擎的装配放到后台线程，绝不占用主线程解压大权重
        prepareEngines();
        int entryTab=(savedInstanceState!=null && savedInstanceState.getBoolean("settingsTab"))?3
                : getIntent().getIntExtra(Studio.TAB,0);
        int entryDirection=getIntent().getIntExtra(Studio.DIRECTION,0);
        if(entryTab==3)selectTab(3,false);
        getIntent().removeExtra(Studio.TAB);
        if(entryDirection!=0)studio.animateContentIn(entryDirection);
        getOnBackPressedDispatcher().addCallback(this,new androidx.activity.OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){
                if(boardFullscreen)setBoardFullscreen(false);
                else if(inSettings)selectTab(0);
                else moveTaskToBack(true);
            }
        });
    }

    private void selectTab(int tab){
        selectTab(tab,true);
    }

    private void selectTab(int tab,boolean animate){
        if(tab<0 || tab>3)return;
        if(tab==1 || tab==2){studio.open(tab);return;}
        if(boardFullscreen)setBoardFullscreen(false);
        inSettings=tab==3;
        if(inSettings && (runningSearch!=null || follow.active()))onStopSearch();
        findViewById(R.id.root_layout).setVisibility(inSettings?View.GONE:View.VISIBLE);
        settingsPage.view().setVisibility(inSettings?View.VISIBLE:View.GONE);
        if(inSettings)settingsPage.render(settings);
        studio.showTab(tab);
        if(animate)studio.animateContentIn(tab==3?1:-1);
    }

    @Override protected void onNewIntent(android.content.Intent intent){
        super.onNewIntent(intent);
        int tab=intent.getIntExtra(Studio.TAB,0);
        int direction=intent.getIntExtra(Studio.DIRECTION,0);
        selectTab(tab,false);
        if(direction!=0 && (tab==0 || tab==3))studio.animateContentIn(direction);
    }

    @Override protected void onResume(){
        super.onResume();
        if(boardFullscreen)Studio.hideSystemBars(this,true);
        if(inSettings)settingsPage.render(settings);
    }

    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(focus && boardFullscreen)Studio.hideSystemBars(this,true);
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig){
        super.onConfigurationChanged(newConfig);
        if(boardFullscreen)Studio.hideSystemBars(this,true);
        getWindow().getDecorView().requestApplyInsets();
    }

    @Override protected void onSaveInstanceState(Bundle state){
        state.putBoolean("settingsTab",inSettings);
        super.onSaveInstanceState(state);
    }

    private void openPanel(boolean advanced){
        editingEngine=advanced;
        showSettingsDialog();
    }

    private void saveSearchSettings(SearchSettings next){
        if(engine.isAvailable())next.clampToEngineLimits(engine.limits().maxThreads(),engine.limits().maxHashMb(),engine.limits().maxDepth());
        settings=next;store.save(settings);tableChrome.updateBudget(settings);
        stopRunningSearch();arrows.clear();follow.abort();updateEngineText();renderCandidates();updateFollowControls();
        if(inSettings)settingsPage.render(settings);
        else prewarmEngine();
    }

    private void toggleTheme() {
        dark = !dark;
        getSharedPreferences(com.qiyi.board.settings.StudioPreferences.themeFile(getPackageName(),MainActivity.class.getName()),MODE_PRIVATE)
                .edit().putBoolean("dark", dark).apply();
        studio.refreshTheme();
        applyTableTheme();
        if(inSettings)settingsPage.render(settings);
        updateStatus();
    }

    private void applyTableTheme() {
        ink = getColor(dark ? R.color.night_ink : R.color.day_ink);
        accent = getColor(dark ? R.color.night_accent : R.color.day_accent);
        View root = findViewById(R.id.root_layout);
        findViewById(R.id.studio_heading).setBackground(studio.peaks());
        int table = getColor(dark ? R.color.night_table : R.color.day_table);
        root.setBackgroundColor(table);
        if (android.os.Build.VERSION.SDK_INT < 35) {
            getWindow().setStatusBarColor(table);
            getWindow().setNavigationBarColor(table);
        }
        androidx.core.view.WindowInsetsControllerCompat bars =
                androidx.core.view.WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(!dark);
        bars.setAppearanceLightNavigationBars(!dark);
        Button nightSwitch=findViewById(R.id.btn_theme);
        nightSwitch.setText(null);nightSwitch.setContentDescription(dark?"切换日间":"切换夜间");
        nightSwitch.setPadding(dp(14),0,dp(14),0);
        nightSwitch.setCompoundDrawables(studio.icon(dark?R.drawable.studio_ic_sun:R.drawable.studio_ic_moon,ink,20),null,null,null);
        android.widget.ImageButton more=findViewById(R.id.btn_settings);
        more.setImageDrawable(studio.icon(R.drawable.studio_ic_dots,ink,21));
        more.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        more.setPadding(dp(12),dp(12),dp(12),dp(12));
        more.setContentDescription("棋谱与局面管理");
        for (int id : new int[]{R.id.text_title, R.id.text_mode, R.id.btn_theme, R.id.btn_flip,
                R.id.btn_undo, R.id.btn_palette_toggle, R.id.btn_notation, R.id.text_result_title,
                R.id.text_next, R.id.text_result}) {
            TextView view = findViewById(id);
            view.setTextColor(ink);
        }
        summaryText.setTextColor(ink);
        scoreText.setTextColor(studio.jade);
        engineText.setTextColor(accent);
        tableChrome.apply(dark, R.id.btn_notation, R.id.text_mode, R.id.text_next);
        applyPrimaryButtonState(runningSearch != null);
        updateFollowControls();
    }

    // —— 引擎准备 ——

    /**
     * targetSdk 35 起系统强制 edge-to-edge：内容会画到状态栏/导航栏底下，
     * 顶部棋种选项与底部按钮都会被遮住。这里按系统上报的 insets 给根布局加内边距，
     * 只改本 App 的布局，不动系统字体或主题。
     */
    private void applyEdgeToEdgeInsets() {
        // 显式开启 edge-to-edge：Android 15 强制生效，这里同时兼容 14 及以下，
        // 保证「顶部棋种选项 / 底部按钮被状态栏与导航栏遮住」的问题在所有版本上一致修复。
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        // The studio shell applies system insets once, including beneath the fixed tabs.
        applyBoardRootPadding();
    }

    private void applyBoardRootPadding() {
        View root = findViewById(R.id.root_layout);
        if (boardFullscreen) root.setPadding(0, 0, 0, 0);
        else root.setPadding(dp(12), 0, dp(12), dp(6));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /**
     * 核验并修复本应用的引擎数据，仅在当前界面仍有效时接管引擎。
     *
     * <p>失败时明确显示原因，不静默回退、也不假装引擎可用。
     * 注意：引擎二进制在 nativeLibraryDir（可执行），数据在 filesDir（只读数据），
     * <b>不会</b>从 filesDir 执行任何东西。
     */
    private void prepareEngines() {
        if (preparingEngine || isDestroyed() || isFinishing()) return;
        preparingEngine = true;
        engineFailure = null;
        showEngineNotice("正在准备引擎数据……");
        android.content.Context app = getApplicationContext();
        backgroundExecutor.execute(() -> {
            String error = new EngineAssets(app).install((name, index, total) -> runOnUiThread(() -> {
                if (!isDestroyed() && !isFinishing()) showEngineNotice("正在更新引擎资源  " + index + "/" + total);
            }));
            if (Thread.currentThread().isInterrupted()) return;
            EngineBridge ready = error == null ? EngineInstaller.create(app, SUPPORTED_KIND) : null;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                preparingEngine = false;
                if (ready == null) {
                    engineFailure = "引擎数据准备失败：" + error;
                } else {
                    engine = ready;
                    engineFailure = ready.unavailableReason();
                }
                updateEngineText();
                if (engineFailure == null) prewarmEngine();
            });
        });
    }

    // —— 状态恢复与持久化 ——

    /**
     * 预热引擎：用当前局面发起一次极短搜索，只为让子进程完成握手并加载 NNUE。
     * 结果不进入界面；真正分析时直接复用同一个进程。失败只记日志，不影响后续手动分析。
     */
    private void prewarmEngine() {
        if (preparingEngine || engineFailure != null
                || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                || runningSearch != null || follow.active()) return;
        EngineBridge bridge = engine;
        if (!bridge.isAvailable()) {
            return;
        }
        try {
            // 自由摆棋的存档可能不满足引擎约束；预热只使用标准开局。
            XiangqiBoard initial = new XiangqiBoard();
            initial.setupInitialPosition();
            SearchRequest request = SearchRequest.builder(initial, Fen.encode(initial), -1L)
                    .byDepth(false)
                    .moveTimeMillis(1)
                    .threads(settings.threads())
                    .hashMb(settings.hashMb())
                    .multiPv(1)
                    .watchdogMillis(20_000)
                    .build();
            bridge.search(request, new EngineCallback() {
                @Override
                public void onProgress(EngineResult result) {
                    // 预热结果不展示
                }

                @Override
                public void onFinished(EngineResult result, boolean failed, String errorMessage) {
                    if (failed) {
                        android.util.Log.i("MainActivity", "引擎预热未完成：" + errorMessage);
                    }
                }
            });
        } catch (RuntimeException e) {
            android.util.Log.w("MainActivity", "引擎预热失败", e);
        }
    }

    private void restoreState() {
        currentKind = SUPPORTED_KIND;
        String fen = store.xiangqiFen();
        protectArchive = store.needsXiangqiArchiveProtection();
        boolean restored = false;
        if (!TextUtils.isEmpty(fen)) {
            try {
                Fen.decodeInto(fen, xiangqi);
                restored = true;
                xiangqi.clearHistory();
            } catch (Fen.FenFormatException e) {
                protectArchive = true;
            }
        }
        if (!restored) {
            xiangqi.setupInitialPosition();
            xiangqi.clearHistory();
        }
        String saved = store.xiangqiNotation();
        if (protectArchive) {
            Studio.prompt(this).setTitle("棋盘存档异常")
                    .setMessage("已保留原档，自动保存已暂停。请在「设置」的「棋谱与局面管理」中核对后再决定是否替换。")
                    .setPositiveButton("知道了", null).show();
        }
        if (restored && saved != null && !saved.isEmpty()) {
            for (String line : saved.split("\n")) {
                if (!line.trim().isEmpty()) {
                    moveLog.add(line.trim());
                }
            }
            if (!moveLog.isEmpty() && !RecordArchive.restoreHistory(xiangqi, moveLog)) {
                toast(getString(R.string.partial_restore));
            }
        }
        String cells = store.gomokuCells();
        if (!TextUtils.isEmpty(cells)) {
            decodeGomoku(cells);
        }
        gomoku.clearHistory();
        // 规则必须在任何渲染/分析之前恢复：分析请求会按 board.rule() 自动快照
        gomoku.setRule(ruleFromName(store.gomokuRuleName()));
        // 对局模式恢复
        xiangqi.setPlayMode(playModeFromName(store.xiangqiPlayModeName()));
        gomoku.setPlayMode(playModeFromName(store.gomokuPlayModeName()));
        kindGroup.check(currentKind == BoardKind.XIANGQI ? R.id.radio_xiangqi : R.id.radio_gomoku);
    }

    /** 持久化的规则名 → 规则对象；未知/缺失值一律回落到默认（无禁手）。 */
    private GomokuRule ruleFromName(String name) {
        if (name == null) {
            return GomokuRule.FREESTYLE;
        }
        try {
            return GomokuRule.valueOf(name);
        } catch (IllegalArgumentException e) {
            return GomokuRule.FREESTYLE;
        }
    }

    /** 持久化的对局模式名 → 对局模式对象；未知/缺失值回落到默认（规则对局）。 */
    private PlayMode playModeFromName(String name) {
        if (name == null) {
            return PlayMode.RULE_BASED;
        }
        try {
            return PlayMode.valueOf(name);
        } catch (IllegalArgumentException e) {
            return PlayMode.RULE_BASED;
        }
    }

    /** 五子棋盘面编码：150 个字符，'b' 黑、'w' 白、'.' 空，另附行棋方。 */
    private String encodeGomoku() {
        StringBuilder sb = new StringBuilder(gomoku.rows() * gomoku.cols() + 2);
        for (int r = 0; r < gomoku.rows(); r++) {
            for (int c = 0; c < gomoku.cols(); c++) {
                Piece p = gomoku.get(r, c);
                if (p == null) {
                    sb.append('.');
                } else {
                    sb.append(p.kind() == Piece.Kind.BLACK ? 'b' : 'w');
                }
            }
        }
        sb.append('|').append(gomoku.sideToMove() == Piece.Kind.BLACK ? 'b' : 'w');
        return sb.toString();
    }

    private void decodeGomoku(String encoded) {
        int sep = encoded.indexOf('|');
        String cells = sep >= 0 ? encoded.substring(0, sep) : encoded;
        if (cells.length() != gomoku.rows() * gomoku.cols()) {
            return;
        }
        for (int i = 0; i < cells.length(); i++) {
            char ch = cells.charAt(i);
            int row = i / gomoku.cols();
            int col = i % gomoku.cols();
            if (ch == 'b') {
                gomoku.set(row, col, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
            } else if (ch == 'w') {
                gomoku.set(row, col, Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE));
            }
        }
        if (sep >= 0 && sep + 1 < encoded.length()) {
            gomoku.setSideToMove(encoded.charAt(sep + 1) == 'b' ? Piece.Kind.BLACK : Piece.Kind.WHITE);
        }
    }

    private void persistBoard() {
        if (protectArchive) return;
        SearchSettingsStore.BoardWrite snapshot = store.boardWrite(currentKind.name());
        if (currentKind == BoardKind.XIANGQI) {
            snapshot.saveXiangqiFen(Fen.encode(xiangqi));
            snapshot.saveXiangqiPlayModeName(xiangqi.playMode().name());
            snapshot.saveXiangqiNotation(String.join("\n", moveLog));
        } else {
            snapshot.saveGomokuCells(encodeGomoku());
            snapshot.saveGomokuRuleName(gomoku.rule().name());
            snapshot.saveGomokuPlayModeName(gomoku.playMode().name());
        }
        snapshot.apply();
    }

    /**
     * 切换五子棋规则。
     *
     * <p>规则影响走子合法性与引擎配置，因此：停掉在跑的搜索、清掉预选与旧箭头、
     * 清掉分析结果，但**不动盘面**（用户摆好的局面要保留）。同时持久化规则名并刷新标题。
     */
    private void applyGomokuRule(GomokuRule rule) {
        if (gomoku.rule() == rule) {
            return;
        }
        stopRunningSearch();
        follow.abort();
        gomokuPlacement.clearPending();
        arrows.clear();
        gomoku.setRule(rule);
        // 规则变了，引擎的配置（禁手/规则）也随之变化：放掉常驻会话，下一轮按新规则冷启动
        shutdownEngine(BoardKind.GOMOKU);
        store.saveGomokuRuleName(rule.name());
        updateTitle();
        syncHighlights();
        renderCandidates();
        updateFollowControls();
        toast("已切换规则：" + rule.label());
    }

    /** 切换当前棋盘的对局模式（自由摆棋 / 规则对局）。 */
    private void applyPlayMode(PlayMode mode) {
        if (currentKind == BoardKind.XIANGQI) {
            if (xiangqi.playMode() == mode) {
                return;
            }
            stopRunningSearch();
            follow.abort();
            xiangqiInteraction.clearSelection();
            arrows.clear();
            xiangqi.setPlayMode(mode);
            persistBoard();
            toast("象棋已切换模式：" + mode.label());
        } else {
            if (gomoku.playMode() == mode) {
                return;
            }
            stopRunningSearch();
            follow.abort();
            gomokuPlacement.clearPending();
            arrows.clear();
            gomoku.setPlayMode(mode);
            store.saveGomokuPlayModeName(mode.name());
            toast("五子棋已切换模式：" + mode.label());
        }
        if (mode == PlayMode.RULE_BASED) setPaletteExpanded(false);
        syncHighlights();
        renderCandidates();
        updateFollowControls();
    }

    /** 顶部标题：棋种 + 五子棋规则标注。 */
    private void updateTitle() {
        if (titleText == null) {
            return;
        }
        if (currentKind == BoardKind.XIANGQI) {
            titleText.setText(getString(R.string.table_title_format,
                    getString(R.string.kind_short_xiangqi)));
        } else {
            titleText.setText(getString(R.string.table_title_rule_format,
                    getString(R.string.kind_short_gomoku), gomoku.rule().label()));
        }
    }

    // —— 棋种切换 ——

    private void switchKind(BoardKind kind) {
        if (kind != SUPPORTED_KIND || kind == currentKind) {
            return;
        }
        persistBoard();
        // 换棋种就放掉旧棋种的常驻引擎：两个引擎各带一份 ~128MB 权重，没有理由同时挂在内存里
        shutdownEngine(currentKind);
        currentKind = kind;
        stopRunningSearch();
        // 棋种变了：上一局的连续分析不该跟到另一副棋盘上
        follow.abort();
        arrows.clear();
        tool = Tool.PLACE;
        clearBoardSelection();
        if (kind == BoardKind.GOMOKU) {
            palettePiece = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
        } else {
            palettePiece = Piece.of(Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
            // 象棋进入时默认是「移动已有棋子」模式：点棋子选中、再点目标落子
            xiangqiInteraction.clearPalette();
        }
        applyKindUi();
        invalidateAll();
    }

    /** 切换棋种时刷新面板、按钮与引擎状态提示。 */
    private void applyKindUi() {
        boardView.setBoard(currentBoard());
        boolean xiangqiKind = currentKind == BoardKind.XIANGQI;
        // btn_analyze 是桌面唯一主入口，必须始终可见；隐藏的只是旧的第二组按钮
        analyzeXiangqiButton.setVisibility(View.VISIBLE);
        analyzeGomokuButton.setVisibility(View.GONE);
        findViewById(R.id.panel_gomoku_actions).setVisibility(View.GONE);
        updateTitle();
        if (paletteToggleButton != null) {
            paletteToggleButton.setText(paletteExpanded
                    ? R.string.action_setup_hide : R.string.action_setup);
        }
        buildPalette();
        updateEngineText();
        updateStatus();
        renderCandidates();
        // 主按钮文字/样式随棋种与搜索状态刷新
        updateActionButtons(runningSearch != null);
    }

    /** 「摆子」：展开素材栏并进入自由摆棋；再点收起，回到规则对局。 */
    private void togglePalette() {
        if (paletteExpanded) {
            setPaletteExpanded(false);
            applyPlayMode(PlayMode.RULE_BASED);
        } else {
            applyPlayMode(PlayMode.FREE_SETUP);
            setPaletteExpanded(true);
        }
    }

    /**
     * 展开/收起素材栏。
     *
     * <p>收起时要清掉选中与预选并回到「移动已有棋子」模式：素材栏看不见了，
     * 若还留着某种素材，下一步点击会默默覆盖目标格、用户无法察觉。
     */
    private void setPaletteExpanded(boolean expanded) {
        paletteExpanded = expanded;
        View scroll = findViewById(R.id.scroll_palette);
        if (scroll != null) {
            scroll.setVisibility(expanded ? View.VISIBLE : View.GONE);
        }
        if (!expanded) {
            clearBoardSelection();
            tool = Tool.PLACE;
            xiangqiInteraction.clearPalette();
            if (currentKind == BoardKind.XIANGQI) {
                palettePiece = Piece.of(Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
            }
        }
        if (paletteToggleButton != null) {
            paletteToggleButton.setText(expanded
                    ? R.string.action_setup_hide : R.string.action_setup);
            paletteToggleButton.setSelected(expanded);
        }
        refreshPaletteSelection();
        syncHighlights();
    }

    private Board currentBoard() {
        return currentKind == BoardKind.XIANGQI ? xiangqi : gomoku;
    }

    /** 按棋种重建摆棋素材面板。 */
    private void buildPalette() {
        palette.removeAllViews();
        paletteGroup = new RadioGroup(this);
        paletteGroup.setOrientation(RadioGroup.HORIZONTAL);
        palette.addView(paletteGroup, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        paletteButtons.clear();

        if (currentKind == BoardKind.GOMOKU) {
            // 五子棋落子颜色由轮次自动决定，面板只显示「下一手颜色」，不提供手动选色
            palette.addView(paletteHint());
        } else {
            // 象棋默认是「移动已有棋子」，第一项必须能明确回到移动模式
            addModeOption();
            addPaletteOption(Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
            addPaletteOption(Piece.of(Piece.Kind.RED, Piece.XiangqiType.ADVISOR));
            addPaletteOption(Piece.of(Piece.Kind.RED, Piece.XiangqiType.ELEPHANT));
            addPaletteOption(Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE));
            addPaletteOption(Piece.of(Piece.Kind.RED, Piece.XiangqiType.CHARIOT));
            addPaletteOption(Piece.of(Piece.Kind.RED, Piece.XiangqiType.CANNON));
            addPaletteOption(Piece.of(Piece.Kind.RED, Piece.XiangqiType.SOLDIER));
            addPaletteOption(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
            addPaletteOption(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.ADVISOR));
            addPaletteOption(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.ELEPHANT));
            addPaletteOption(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.HORSE));
            addPaletteOption(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT));
            addPaletteOption(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.CANNON));
            addPaletteOption(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER));
        }
        Button erase = new Button(this);
        erase.setText("擦除");
        stylePaletteButton(erase);
        erase.setOnClickListener(v -> {
            if (!allowBoardEditing()) return;
            tool = Tool.ERASE;
            // 换工具即清选择，避免上一件工具留下的预选/选中被误确认
            clearBoardSelection();
            refreshPaletteSelection();
            syncHighlights();
        });
        paletteButtons.add(erase);
        palette.addView(erase);
        refreshPaletteSelection();
    }

    /** 五子棋面板提示：说明颜色随轮次自动切换。 */
    private android.widget.TextView paletteHint() {
        android.widget.TextView tv = new android.widget.TextView(this);
        tv.setText("自动按轮次落子");
        tv.setTextColor(getResources().getColor(R.color.text_primary, getTheme()));
        tv.setTextSize(14f);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundResource(R.drawable.bg_button);
        int pad = dp(12);
        tv.setPadding(pad, dp(8), pad, dp(8));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        tv.setLayoutParams(params);
        return tv;
    }

    /** 象棋的「移动」入口：清掉摆棋素材，回到点棋子选中、再点目标落子。 */
    private void addModeOption() {
        Button move = new Button(this);
        move.setText("移动");
        stylePaletteButton(move);
        move.setTag(PALETTE_MODE_TAG);
        move.setOnClickListener(v -> {
            tool = Tool.PLACE;
            xiangqiInteraction.clearPalette();
            clearBoardSelection();
            refreshPaletteSelection();
            syncHighlights();
        });
        paletteButtons.add(move);
        palette.addView(move);
    }

    /** 面板按钮统一外观：不透明底 + 描边，与布局按钮保持一致。 */
    private void stylePaletteButton(Button button) {
        // 程序化创建的 Button 会继承主题 backgroundTint，把 shape 底盖成主题色；显式清空
        button.setBackgroundTintList(null);
        button.setBackgroundResource(R.drawable.bg_button);
        button.setTextColor(getResources().getColor(R.color.btn_text, getTheme()));
        button.setMinWidth(dp(64));
        button.setMinHeight(dp(44));
        int pad = dp(10);
        button.setPadding(pad, dp(6), pad, dp(6));
        button.setTextSize(14f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        button.setLayoutParams(params);
    }

    private void addPaletteOption(final Piece piece) {
        Button button = new Button(this);
        button.setText(piece.displayName());
        stylePaletteButton(button);
        button.setTag(piece);
        button.setOnClickListener(v -> {
            if (!allowBoardEditing()) return;
            palettePiece = piece;
            tool = Tool.PLACE;
            if (currentKind == BoardKind.XIANGQI) {
                xiangqiInteraction.setPalette(piece);
            } else {
                // 五子棋仍以自动换色为主：这里只记下手动偏好，落子时若与轮次冲突以自动为准
                manualGomokuColor = true;
                gomokuPlacement.clearPending();
            }
            refreshPaletteSelection();
            syncHighlights();
        });
        paletteButtons.add(button);
        palette.addView(button);
    }

    /**
     * 刷新面板选中态：当前素材/工具用 bg_button_selected 高亮。
     *
     * <p>纯视觉状态，只依赖 {@code tool} 与当前素材，不碰盘面，可重复调用。
     */
    private void refreshPaletteSelection() {
        for (Button button : paletteButtons) {
            Object tag = button.getTag();
            boolean active;
            if (PALETTE_MODE_TAG.equals(tag)) {
                active = tool == Tool.PLACE && currentKind == BoardKind.XIANGQI
                        && !xiangqiInteraction.hasPalette();
            } else if (tag instanceof Piece) {
                active = tool == Tool.PLACE && tag.equals(xiangqiInteraction.palette());
            } else {
                active = tool == Tool.ERASE;
            }
            button.setSelected(active);
            button.setBackgroundResource(active
                    ? R.drawable.bg_button_selected : R.drawable.bg_button);
            button.setBackgroundTintList(null);
            // 底色跟着选中态变，文字色必须一起变：深棕选中底配白字、米色底配近黑字，
            // 否则会出现「深底 + 近黑字」这类低对比组合。
            button.setTextColor(getResources().getColor(
                    active ? R.color.btn_primary_text : R.color.btn_text, getTheme()));
        }
    }

    // —— 摆棋交互 ——

    @Override
    public void onPointTapped(int row, int col) {
        // 每一击都重新记：上一击留下的「可能的一步」绝不能带到这一击上
        clearTapCandidate();
        if (tool == Tool.ERASE) {
            if (currentKind == BoardKind.GOMOKU) {
                if (gomokuPlacement.eraseTap(row, col).boardChanged()) {
                    onBoardChanged(null);
                } else {
                    syncHighlights();
                }
            } else {
                if (xiangqiInteraction.eraseTap(row, col).boardChanged()) {
                    onBoardChanged(null);
                } else {
                    syncHighlights();
                }
            }
            return;
        }
        if (currentKind == BoardKind.GOMOKU) {
            // 两步落子：第一下只预选，第二下同一点才落子并换手。
            // 颜色不传固定值，交给状态机按 sideToMove 自动取色，保证「确认后自动换色」。
            // 落点与点击前轮次先记下来：真落了子再核对「盘中确实多了一枚行棋方的子且已换手」。
            sideBeforeTap = gomoku.sideToMove();
            tapToRow = row;
            tapToCol = col;
            tappedMove = PvTrail.protocolMove(BoardKind.GOMOKU, -1, -1, row, col);
            Piece manual = manualGomokuPiece();
            GomokuPlacement.Result result = gomokuPlacement.tap(row, col, manual);
            if (result.kind() == GomokuPlacement.Result.Kind.FORBIDDEN) {
                // 禁手：盘面没变、也没换手，只提示原因并把高亮同步回去
                clearTapCandidate();
                String reason = result.forbiddenReason();
                toast(reason == null || reason.isEmpty()
                        ? getString(R.string.rule_forbidden_generic) : reason);
                syncHighlights();
                return;
            }
            if (result.boardChanged()) {
                onBoardChanged(tappedMove);
            } else {
                syncHighlights();
            }
            return;
        }
        if (xiangqiInteraction.hasPalette() || tool == Tool.ERASE) {
            XiangqiInteraction.Result result = tool == Tool.ERASE
                    ? xiangqiInteraction.eraseTap(row, col)
                    : xiangqiInteraction.tap(row, col);
            // 检查规则对局模式下的非法移动
            if (result.isInvalidMove()) {
                String reason = result.invalidReason();
                toast(reason == null || reason.isEmpty() ? "不符合象棋规则" : reason);
                syncHighlights();
                return;
            }
            if (result.boardChanged()) {
                onBoardChanged(null);
            } else {
                syncHighlights();
            }
            return;
        }
        // 走子模式：点击前选中点就是起点、被点的格就是终点，先记下真实起终点
        captureXiangqiMoveCandidate(row, col);
        XiangqiInteraction.Result result = xiangqiInteraction.tap(row, col);
        // 检查规则对局模式下的非法移动
        if (result.isInvalidMove()) {
            clearTapCandidate();
            String reason = result.invalidReason();
            toast(reason == null || reason.isEmpty() ? "不符合象棋规则" : reason);
            syncHighlights();
            return;
        }
        if (result.boardChanged()) {
            onBoardChanged(tappedMove);
        } else {
            syncHighlights();
        }
    }

    /**
     * 记下这一击可能形成的象棋着法：起点是点击前的选中点（盘上有子才算），终点是点击的格。
     *
     * <p>只记坐标，不做判断 —— 是否真的成着，由落子后的 {@link #consumeAppliedMove} 按盘面核对。
     */
    private void captureXiangqiMoveCandidate(int toRow, int toCol) {
        sideBeforeTap = xiangqi.sideToMove();
        if (!xiangqiInteraction.hasSelection()) {
            return;
        }
        int fromRow = xiangqiInteraction.selectedRow();
        int fromCol = xiangqiInteraction.selectedCol();
        if (xiangqi.get(fromRow, fromCol) == null) {
            return;
        }
        tapFromRow = fromRow;
        tapFromCol = fromCol;
        tapToRow = toRow;
        tapToCol = toCol;
        tappedMove = PvTrail.protocolMove(BoardKind.XIANGQI, fromRow, fromCol, toRow, toCol);
        // 走子前生成记谱：落子后盘面已变，起点就没有棋子了。
        // 只有「行棋方的合法着法」才拿得到记谱 —— 自由摆棋里拖子越过己方棋子（如红车越兵）
        // 是编辑局面，不是可重演的着法，不能写进正式棋谱。
        pendingNotation = null;
        if (isRuleBased()) {
            pendingNotation = ChineseNotation.toRecordedNotation(xiangqi, fromRow, fromCol, toRow, toCol);
        }
    }

    /** 丢掉「这一击可能的一步棋」，避免撤销/换边之后再被当成一步着法。 */
    private void clearTapCandidate() {
        tapFromRow = -1;
        tapFromCol = -1;
        tapToRow = -1;
        tapToCol = -1;
        sideBeforeTap = null;
        tappedMove = null;
        pendingNotation = null;
    }

    /**
     * 核对这一击是否真的在盘上落下了一步合法着法。
     *
     * <p>只认事实：盘面确实按记录的起终点/落点变了、落点是行棋方的子、并且已经换手。
     * 三条缺一条就返回 {@code null} —— 宁可这一次不推进预测，也不把编辑动作当成一步棋。
     *
     * @param appliedMove 这一击记录的协议串；{@code null} 表示这一击不该成着
     * @return 真正发生的着法协议串；不是一步棋时返回 {@code null}
     */
    private String consumeAppliedMove(@Nullable String appliedMove) {
        int fromRow = tapFromRow;
        int fromCol = tapFromCol;
        int toRow = tapToRow;
        int toCol = tapToCol;
        String notation = pendingNotation;
        Piece.Kind side = sideBeforeTap;
        clearTapCandidate();
        if (appliedMove == null || side == null) {
            return null;
        }
        if (toRow < 0 || toCol < 0) {
            // 只有真的记下了落点才可能成着：坐标缺失一律按「不是一步棋」处理（防御性检查）
            return null;
        }
        Board board = currentBoard();
        if (board.sideToMove() == side) {
            // 没换手：不是一步棋（撤除、摆子、擦除都可能不换手）
            return null;
        }
        if (currentKind == BoardKind.GOMOKU) {
            Piece placed = board.get(toRow, toCol);
            return placed != null && placed.kind() == side ? appliedMove : null;
        }
        if (fromRow < 0 || fromCol < 0) {
            return null;
        }
        if (board.get(fromRow, fromCol) != null) {
            // 起点还占着：棋子没有真的移走
            return null;
        }
        Piece moved = board.get(toRow, toCol);
        if (moved != null && moved.kind() == side) {
            if (notation == null) {
                // 没有正式记谱：这一击是自由摆棋里的编辑（越子、拐弯、摆出来的局面），
                // 不是可重演的着法 —— 返回 null 让记录随盘面一起作废，别伪造一步棋。
                return null;
            }
            moveLog.add(notation);
            return appliedMove;
        }
        return null;
    }

    /**
     * 五子棋落子颜色：默认按行棋方自动决定（{@code null} 表示让状态机取自 sideToMove）。
     *
     * <p>只有用户明确在面板上挑过黑/白子时才尊重手动选择；手动色与当前轮次不同时，
     * 仍然以状态机的自动取色为准，避免盘面颜色与轮次脱节。
     *
     * <p>规则对局模式下，强制按 sideToMove 自动取色，禁用手动颜色选择。
     */
    private Piece manualGomokuPiece() {
        // 规则对局模式下禁用手动颜色选择，确保严格轮次交替
        if (gomoku.playMode() == PlayMode.RULE_BASED) {
            return null;
        }
        if (!manualGomokuColor) {
            return null;
        }
        return palettePiece;
    }

    /**
     * 把状态机的选中点 / 预选点同步给棋盘视图并刷新。
     *
     * <p>第一击只改高亮，不碰局面：不触发搜索作废、不写盘，避免「点一下选中」把
     * 分析结果与持久化状态一起打乱。
     */
    private void syncHighlights() {
        if (currentKind == BoardKind.GOMOKU) {
            boardView.setPending(gomokuPlacement.hasPending(),
                    gomokuPlacement.pendingRow(), gomokuPlacement.pendingCol());
            boardView.setSelection(false, -1, -1);
        } else {
            boardView.setSelection(xiangqiInteraction.hasSelection(),
                    xiangqiInteraction.selectedRow(), xiangqiInteraction.selectedCol());
            boardView.setPending(xiangqiInteraction.hasPending(),
                    xiangqiInteraction.pendingRow(), xiangqiInteraction.pendingCol());
        }
        refreshHints();
        refreshPaletteSelection();
        updateStatus();
        boardView.invalidate();
    }

    /** 清掉两侧的选择 / 预选状态（切换棋种、清空、导入、换边等场合）。 */
    private void clearBoardSelection() {
        gomokuPlacement.clearPending();
        xiangqiInteraction.onExternalBoardChange();
    }

    /**
     * 棋盘被用户改动后的统一收尾：作废进行中的搜索、清除旧的箭头标注、
     * 持久化盘面并刷新界面。
     *
     * <p>箭头必须在这里清掉 —— 引擎给的是<b>旧局面</b>的推荐着法，
     * 局面一变它就不再有效，继续显示会误导。
     */
    private void onBoardEdited() {
        onBoardChanged(null);
    }

    /**
     * 盘面变化的唯一收尾入口。
     *
     * <p>分两条路：
     * <ul>
     *   <li>跟随生效 + 这一击确实在盘上落下了一步合法着法（{@code appliedMove} 核对通过）：
     *       命中时先给出续着，偏离时清掉旧线；两者都自动搜索实际新盘面；</li>
     *   <li>其它盘面变化（撤销、清空、标准开局、换边、摆子、擦除）：局面被编辑，
     *       跟随到此结束 —— 编辑出来的是「我想看的局面」，不是对局里走出的一步。</li>
     * </ul>
     *
     * @param appliedMove 这一击记录的协议着法；{@code null} 表示这次变化不是一步棋
     */
    private void onBoardChanged(@Nullable String appliedMove) {
        finishBoardChange(consumeAppliedMove(appliedMove));
    }

    private void finishBoardChange(@Nullable String legalMove) {
        // 摆子/擦除/清空等编辑动作会让记录与盘面脱节；撤销由 onUndo 自己维护记录
        if (legalMove == null && currentKind == BoardKind.XIANGQI && !undoing) {
            moveLog.clear();
        }
        stopRunningSearch();
        arrows.clear();
        syncHighlights();
        persistBoard();
        updateStatus();
        if (!follow.active()) {
            follow.abort(); // 盘面已变，同盘重搜的历史提示不再适用。
            boardView.invalidate();
            return;
        }
        if (legalMove == null) {
            follow.abort();
            updateStatus();
            renderCandidates();
            updateArrows();
            updateFollowControls();
            boardView.invalidate();
            return;
        }
        if (follow.onLegalMove(currentKind, legalMove, positionTextFor(currentBoard()))) {
            // 起算时会立刻渲染续着，不必等引擎给出当前局面的一选。
            startSearch(false);
        }
        boardView.invalidate();
    }
    private void onUndo() {
        boolean wasUndoing = undoing;
        undoing = true;
        try {
        if (currentKind == BoardKind.XIANGQI) {
            // 一次撤销即还原源点、目标点与行棋方
            if (!xiangqiInteraction.undoTap()) {
                // 无可撤销内容时也要同步高亮：undoTap 已经清掉了选中态
                syncHighlights();
                toast("没有可撤销的操作");
                return;
            }
            if (!moveLog.isEmpty()) {
                moveLog.remove(moveLog.size() - 1);
            }
        } else {
            gomokuPlacement.clearPending();
            if (!gomoku.canUndo()) {
                syncHighlights();
                toast("没有可撤销的操作");
                return;
            }
            gomoku.undo();
        }
        onBoardEdited();
        } finally {
            undoing = wasUndoing;
        }
    }

    private void onClear() {
        Studio.prompt(this)
                .setTitle("清空棋盘")
                .setMessage(currentKind == BoardKind.XIANGQI
                        ? "将移除全部棋子（可撤销）。" : "将移除全部落子（可撤销）。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    if (!allowBoardEditing()) return;
                    clearBoardSelection();
                    if (currentKind == BoardKind.XIANGQI) {
                        xiangqi.clearAll();
                        moveLog.clear();
                    } else {
                        gomoku.reset();
                    }
                    onBoardEdited();
                })
                .show();
    }

    private void onReset() {
        clearBoardSelection();
        if (currentKind == BoardKind.XIANGQI) {
            xiangqi.setupInitialPosition();
            moveLog.clear();
        } else {
            gomoku.reset();
        }
        onBoardEdited();
    }

    private boolean allowBoardEditing() {
        PlayMode mode = currentKind == BoardKind.XIANGQI ? xiangqi.playMode() : gomoku.playMode();
        if (mode == PlayMode.FREE_SETUP) return true;
        toast("现在是对局。要摆棋，点下面的「摆棋」。");
        return false;
    }

    private void onSwapSide() {
        if (!allowBoardEditing()) return;
        Board board = currentBoard();
        clearBoardSelection();
        if (currentKind == BoardKind.XIANGQI) {
            board.setSideToMove(board.sideToMove() == Piece.Kind.RED
                    ? Piece.Kind.BLACK : Piece.Kind.RED);
            // 换边是一次可重演的事件：写进棋谱，撤销/恢复才与记录一一对应
            moveLog.add(ChineseNotation.SIDE_SWAP);
        } else {
            board.setSideToMove(board.sideToMove() == Piece.Kind.BLACK
                    ? Piece.Kind.WHITE : Piece.Kind.BLACK);
        }
        // 轮次变了，旧一轮的分析结果与箭头都已失效（与 onBoardEdited 一致）
        stopRunningSearch();
        follow.abort();
        arrows.clear();
        persistBoard();
        // clearBoardSelection() 清的是模型层选择态，必须 syncHighlights 才能把
        // BoardView 里缓存的高亮一并清掉，否则画面上的选区与实际状态不一致。
        syncHighlights();
        renderCandidates();
        updateFollowControls();
    }

    /** 刷新象棋局势提示缓存并与当前盘面绑定；五子棋或无提示时清空，避免画到别棋种上。 */
    private void refreshHints() {
        if (currentKind == BoardKind.XIANGQI) {
            xiangqiInteraction.refreshHints();
            XiangqiHint hint = xiangqiInteraction.hints();
            boardView.setHints(hint.isEmpty() ? null : hint);
        } else {
            boardView.setHints(null);
        }
    }

    /**
     * 状态行只说轮到谁。模式、选子进度不写在这里；被将军时补一句。
     */
    private void updateStatus() {
        Board board = currentBoard();
        boolean red = currentKind == BoardKind.XIANGQI && board.sideToMove() == Piece.Kind.RED;
        boolean black = board.sideToMove() == Piece.Kind.BLACK;
        String side = currentKind == BoardKind.XIANGQI ? (red ? "红方" : "黑方") : (black ? "黑方" : "白方");
        StringBuilder sb = new StringBuilder(side).append("走");
        if (currentKind == BoardKind.XIANGQI && xiangqiInteraction.hints().inCheck()) {
            sb.append("，被将军");
        }
        statusText.setText(getString(R.string.side_status, sb));
        statusText.setTextColor(red ? accent : ink);
        String mode=!isRuleBased()?"自由摆棋":moveLog.isEmpty() && Fen.initialFen().equals(Fen.encode(xiangqi))?"标准开局":"规则对局";
        ((TextView) findViewById(R.id.text_mode)).setText(mode);
    }

    /** 当前工具模式短语，必须与真实状态一致。 */
    private String modeText() {
        if (tool == Tool.ERASE) {
            return "擦除";
        }
        if (currentKind == BoardKind.XIANGQI) {
            return xiangqiInteraction.hasPalette()
                    ? "摆「" + palettePiece.displayName() + "」" : "移动棋子";
        }
        Piece next = gomokuPlacement.nextPiece();
        return "落子 " + (next == null ? "—" : next.displayName());
    }

    /** 两步操作的当前进度短句；空闲时返回空串，不占显示行。 */
    private String stepHint() {
        if (currentKind == BoardKind.XIANGQI) {
            if (xiangqiInteraction.hasPending()) {
                return "已选 " + boardView.coordinateLabel(xiangqiInteraction.pendingRow(),
                        xiangqiInteraction.pendingCol(), xiangqi) + " · 再点确认";
            }
            if (xiangqiInteraction.hasSelection()) {
                return "已选 " + boardView.coordinateLabel(xiangqiInteraction.selectedRow(),
                        xiangqiInteraction.selectedCol(), xiangqi) + " · 点目标移动";
            }
            return "";
        }
        if (gomokuPlacement.hasPending()) {
            return "已选 " + (char) ('A' + gomokuPlacement.pendingCol())
                    + (gomokuPlacement.pendingRow() + 1) + " · 再点落子";
        }
        return "";
    }

    /**
     * 引擎提示的唯一显示出口：{@code text == null} 隐藏，非 null 显示。
     *
     * <p>传统棋桌主界面不常驻引擎握手信息，只有「准备中 / 未接入 / 出错」才需要占位提示。
     * 引擎的真实状态改由「分析」时的对话框说明。
     */
    private void showEngineNotice(String text) {
        if (engineText == null) {
            return;
        }
        if (text == null) {
            engineText.setText("");
            engineText.setVisibility(View.GONE);
            return;
        }
        engineText.setText(text);
        engineText.setVisibility(View.VISIBLE);
    }

    /**
     * 引擎状态刷新：无论可用与否都不在桌面上常驻引擎说明。
     *
     * <p>桌面底部原来会挂一行「引擎未接入：…」的长描述，视觉上是一条常驻小字。
     * 现在改为一律隐藏 —— 引擎的真实状态改为在需要时（点「分析」）用对话框说明。
     * 引擎本身与许可资源不受影响。
     */
    private void updateEngineText() {
        if (preparingEngine) return;
        if (engineFailure != null) showEngineNotice(engineFailure);
        else showEngineNotice(null);
    }

    private void invalidateAll() {
        boardView.setBoard(currentBoard());
        syncHighlights();
        boardView.invalidate();
        updateStatus();
    }

    // —— 搜索 / 设置 ——

    private void onAnalyze() {
        startSearch(true);
    }

    /**
     * 起一轮搜索。
     *
     * @param manual {@code true} = 用户点「分析」；{@code false} = 连续分析在落子后自动续算。
     *               只有手动那一轮可能开启跟随，并且只在规则对局里开启；自动续算不会改变
     *               跟随状态，因此「没点分析」绝不会被自动算下去。
     */
    private void startSearch(boolean manual) {
        boolean continuous = manual && followRequested;
        followRequested = false;
        Board board = currentBoard();
        EngineBridge bridge = engine;

        // 1) 局面自检：非法局面绝不送进原生引擎
        PositionValidator.Result valid = PositionValidator.validate(board);
        if (!valid.ok()) {
            if (manual) {
                Studio.prompt(this)
                        .setTitle("这个局面无法分析")
                        .setMessage(valid.message())
                        .setPositiveButton("知道了", null)
                        .show();
            } else {
                // 自动续算失败不弹窗打断对局，但必须说清为什么停下，并丢掉旧的 PV/深度
                showFollowStopped("这个局面无法分析：" + valid.message());
            }
            return;
        }
        // 2) 引擎可用性：不可用就明确说清楚，不显示任何着法或分数
        if (preparingEngine) {
            if (manual) toast("引擎校验中，请稍后再试");
            else showFollowStopped("引擎尚未就绪");
            return;
        }
        if (engineFailure != null || !bridge.isAvailable()) {
            String reason = engineFailure != null ? engineFailure : bridge.unavailableReason();
            if (manual) {
                Studio.prompt(this)
                        .setTitle("引擎不可用")
                        .setMessage(reason
                                + "\n\n因此不会显示着法、分数或胜率。摆棋功能不受影响。"
                                + "\n\n当前搜索参数：" + settings.summary())
                        .setNegativeButton("关闭", null)
                        .setPositiveButton("重新校验", (d, w) -> {
                            stopRunningSearch();
                            follow.abort();
                            arrows.clear();
                            shutdownEngine(SUPPORTED_KIND);
                            prepareEngines();
                        })
                        .show();
            } else {
                showFollowStopped("引擎不可用：" + reason);
            }
            return;
        }

        // 3) 记录本轮根局面：同一局面重搜时保留上一轮的一选与已完成深度
        String position = positionTextFor(board);
        if (manual) {
            follow.startManual(position, continuous && isRuleBased());
        } else {
            follow.beginAutoRound(position);
        }

        // 4) 起新一轮：token 自增让所有旧回调作废
        stopRunningSearch();
        requestToken++;
        final long token = requestToken;
        arrows.clear();
        pick.reset();
        searchStopped = false;
        roundStartElapsedMs = SystemClock.elapsedRealtime();
        firstPickLogged = false;
        // 预测（上轮预测）与上一轮历史在下面 renderCandidates 里立刻补回来，不留在「分析中…」
        resultText.setText("");
        updateActionButtons(true);

        com.qiyi.board.engine.SearchRequest request = com.qiyi.board.engine.SearchRequest
                .builder(board, position, token)
                .byDepth(settings.mode() == SearchSettings.Mode.DEPTH)
                .depth(settings.depth())
                .moveTimeMillis(settings.moveTimeMs())
                .threads(settings.threads())
                .hashMb(settings.hashMb())
                .multiPv(settings.multiPv())
                // 深度模式下用户不会主动点停止，给一个兜底墙钟期限：
                // 深度 N 至少 60 秒、每级再给 15 秒上限（深度 12 → 180 秒），避免引擎卡死后界面永远停在「分析中…」。
                // 期限不能给太紧：手机上深度 20+ 的正常搜索会跑很久，误杀比等更糟。
                // 按时间模式则是「用户设定时间 + 余量」。
                .watchdogMillis(settings.mode() == SearchSettings.Mode.DEPTH
                        ? Math.max(60_000L, settings.depth() * 15_000L)
                        : settings.moveTimeMs() + 10_000L)
                .build();

        com.qiyi.board.engine.StopToken launched = bridge.search(request, new EngineCallback() {
            @Override
            public void onProgress(EngineResult result) {
                if (result == null || isStale(result.requestToken(), token)) {
                    return;
                }
                runOnUiThread(() -> {
                    if (isStale(token, requestToken)) {
                        return;
                    }
                    pick.merge(result);
                    // 只有当前一选（序号 1）的上报能替换预测；候选 2 起交给 SearchPick 归位
                    follow.noteFirstPick(currentKind, pick.firstMove(), pick.firstDepth(),
                            pvOfFirstCandidate());
                    logFirstPickOnce();
                    analysisFrames.request();
                });
            }

            @Override
            public void onFinished(EngineResult result, boolean failed, String errorMessage) {
                if (result != null && isStale(result.requestToken(), token)) {
                    return;
                }
                runOnUiThread(() -> {
                    if (isStale(token, requestToken)) {
                        return;
                    }
                    analysisFrames.cancel();
                    requestToken++; // 终止后迟到的同轮进度也不能覆盖最终结果
                    runningSearch = null;
                    updateActionButtons(false);
                    if (failed) {
                        // 失败就是没有可信结果：旧的首选箭头必须一起清掉，
                        // 否则棋盘上还留着上一轮的箭头，和「未得到结果」的说明互相矛盾。
                        // 这一轮的 PV 也一个 token 都不留：结束跟随，下次不能拿它当续着依据。
                        follow.abort();
                        arrows.clear();
                        pick.reset();
                        resetSummary();
                        resultTitle.setText("分析结束（未得到结果）");
                        String reason = TextUtils.isEmpty(errorMessage) ? "引擎未返回可用结果" : errorMessage;
                        scoreText.setText(null);
                        summaryText.setText("分析未完成，可重新尝试");
                        nextText.setVisibility(View.VISIBLE);
                        nextText.setText(reason);
                        resultText.setText(getString(R.string.search_error, reason));
                        updateStatus();
                        updateFollowControls();
                        return;
                    }
                    if (result != null) {
                        pick.merge(result);
                    }
                    // 以结束行（bestmove / Rapfi 裸坐标）为准显示最终着法
                    pick.markFinished();
                    if (pick.finalWasNoLegalMove()) {
                        // 引擎说这个局面没有合法着法：这一局已经走不下去，跟随到此结束
                        follow.abort();
                    } else {
                        // 结束行确认的着法同样是「当前一选」：有 PV 就记进变例，裸坐标一致则保留旧变例
                        follow.noteFirstPick(currentKind,
                                pick.hasFinalMove() ? pick.finalMove() : pick.firstMove(),
                                pick.finalMatchesPvFirst() ? pick.finalDepth() : EngineResult.UNKNOWN,
                                pvOfFirstCandidate());
                    }
                    logFirstPickOnce();
                    renderCandidates();
                    updateArrows();
                    updateStatus();
                    updateFollowControls();
                });
            }
        });
        if (isStale(token, requestToken)) return;
        runningSearch = launched;
        renderCandidates();
        updateArrows();
        updateFollowControls();
        if (manual && follow.active()) {
            toast("已开启连续分析");
        }
    }

    /** 当前是否规则对局（跟随只在这种模式下有意义：有轮次、有合法性）。 */
    private boolean isRuleBased() {
        PlayMode mode = currentKind == BoardKind.XIANGQI ? xiangqi.playMode() : gomoku.playMode();
        return mode == PlayMode.RULE_BASED;
    }

    /** 候选 1 的 PV（原始 token）；没有时为 {@code null}。候选 2 起永远不会被当变例。 */
    private List<String> pvOfFirstCandidate() {
        EngineResult first = pick.candidate(1);
        return first == null ? null : first.principalVariation();
    }

    /**
     * 只输出一行 logcat：首个真实一选的深度与从本轮起算的毫秒数。
     *
     * <p>用于手机实测冷/热路径，不进界面、不影响展示；不把上轮预测算进这个数。
     */
    private void logFirstPickOnce() {
        if (firstPickLogged || pick.firstMove() == null) {
            return;
        }
        firstPickLogged = true;
        long elapsed = SystemClock.elapsedRealtime() - roundStartElapsedMs;
        android.util.Log.i("MainActivity", "首个一选 depth=" + unknownAsDash(pick.firstDepth())
                + " selDepth=" + unknownAsDash(pick.firstSelDepth())
                + " 起算 " + elapsed + " ms");
    }

    /** 用户点「停止」：立即返回，实际回收在后台线程完成。 */
    private void onStopSearch() {
        analysisFrames.cancel();
        com.qiyi.board.engine.StopToken token = runningSearch;
        // 停止就是结束这一轮连续分析：之后的落子不再自动续算
        follow.stop();
        if (token == null) {
            renderCandidates();
            updateArrows();
            updateFollowControls();
            return;
        }
        // 先作废 token，保证任何在途回调都被丢弃
        requestToken++;
        token.stop();
        runningSearch = null;
        searchStopped = true;
        updateActionButtons(false);
        // 停止也是「有结果但不完整」：保留已经拿到的首选，并说明它不完整
        renderCandidates();
        updateArrows();
        updateFollowControls();
    }

    /**
     * 渲染结果面板。
     *
     * <p>文字与箭头都由 {@link PickText} 从同一份 {@link SearchPick} 生成：进度阶段只说
     * 候选 1 的首选（棋盘坐标 + 已搜深度），结束阶段只认结束行给的最终着法。
     */
    private void renderCandidates() {
        PickText.State state = resultState();
        // 跟随中、有预测、或有上一轮历史时，面板本身就是「连续分析」的说明与停止入口，不能藏
        boolean followInfo = follow.active() || follow.prediction() != null
                || follow.previousFirstMove() != null;
        if (pick.isEmpty() && state == PickText.State.PROGRESS && !followInfo) {
            // 空盘也保留摘要和展开入口。
            resultText.setText("（尚无结果）");
            resetSummary();
            return;
        }
        // 停止/结束即使一条结果都没有也要显示：「已停止（还没有首选）」「无最终着法」
        // 这类说明只有在这里才看得到，藏起面板等于什么也没说。
        BoardKind kind = currentKind;
        int rows = currentBoard().rows();
        int cols = currentBoard().cols();
        PickText.Labeler labels = coordinateLabels();
        String followTitle = FollowText.title(follow, pick, state, kind, rows, cols, labels);
        String next = follow.prediction();
        if (kind == BoardKind.XIANGQI && next != null) {
            // 保留象棋预测的中文记谱；新一轮同时在分析，不把旧评分或深度带过来。
            int[] step = PickText.parse(kind, next, rows, cols);
            String notation = step == null ? null : ChineseNotation.toNotation(xiangqi,
                    step[0], step[1], step[2], step[3]);
            followTitle = FollowText.PREDICTION_LABEL + "：" + (notation == null || notation.isEmpty()
                    ? PickText.shortMove(kind, next, rows, cols, labels) : notation)
                    + (runningSearch != null ? " ｜ 本轮分析中" : "");
        }
        boolean expanded = tableChrome.expanded();
        XiangqiReview review = expanded ? XiangqiReview.of(xiangqi, pick, state)
                : XiangqiReview.summary(xiangqi, pick, state);
        String phase = searchStopped ? " · 已停止（不完整）" : runningSearch != null ? " · 分析中" : "";
        resultTitle.setText(getString(R.string.depth_header, review.depth, phase));
        String headline = review.move;
        if (pick.finalWasNoLegalMove()) headline = "无合法着法";
        else if (state == PickText.State.FINISHED && !pick.hasFinalMove()) headline = "无最终着法";
        summaryText.setText(followTitle == null ? headline : followTitle);
        scoreText.setText(followTitle==null && !pick.finalWasNoLegalMove()?review.score:null);
        nextText.setText(getString(R.string.continuation, review.continuation));
        nextText.setVisibility(expanded?View.VISIBLE:View.GONE);
        if (!expanded) return;
        StringBuilder body = new StringBuilder();
        if (!review.ranks.isEmpty()) {
            if (pick.hasFinalMove() && !pick.finalMatchesPvFirst()) body.append("搜索过程候选（非最终评分）\n");
            body.append(review.ranks).append("\n\n");
        }
        if (!pick.isEmpty()) body.append(PickText.panel(pick, kind, rows, cols, state, labels));
        String notes = FollowText.notes(follow, kind, rows, cols, labels);
        if (!notes.isEmpty()) {
            if (body.length() > 0) {
                body.append("\n\n");
            }
            body.append(notes);
        }
        if (body.length() == 0) {
            // 既没有结果也没有连续分析说明：把正在用的参数写在正文里（原来写在标题上）
            body.append(searchStopped ? "已停止（尚无结果）" : "分析中…（" + settings.summary() + "）");
        }
        resultText.setText(body.toString());
    }

    /** 面板状态：搜索中 / 用户停止 / 已结束。 */
    private PickText.State resultState() {
        if (runningSearch != null) {
            return PickText.State.PROGRESS;
        }
        if (searchStopped) {
            return PickText.State.STOPPED;
        }
        return pick.finished() ? PickText.State.FINISHED : PickText.State.PROGRESS;
    }

    /**
     * 坐标文字直接用棋盘自己的标注（{@link BoardFrame#labelFor}），
     * 保证面板上写的坐标与棋盘边上画的一字不差。
     */
    private PickText.Labeler coordinateLabels() {
        Board board = currentBoard();
        return (row, col) -> BoardFrame.labelFor(row, col, board);
    }

    /**
     * 把首选/最终着法与其余候选画成棋盘箭头：首选用红色，其余灰色，标签为候选序号。
     *
     * <p>箭头与面板文字出自同一份 {@link PickText#arrows}，红箭头指的就是文字里写的那一步；
     * 没有首选时一个红箭头都不画（候选 2 起只以灰箭头出现），坐标对不上棋盘的着法不画。
     */
    private void updateArrows() {
        List<BoardArrow> list = new ArrayList<>();
        BoardKind kind = currentKind;
        int rows = currentBoard().rows();
        int cols = currentBoard().cols();
        for (PickText.ArrowMove move : PickText.arrows(pick, resultState(), kind, rows, cols)) {
            int[] seg = PickText.parse(kind, move.move(), rows, cols);
            if (seg == null) {
                continue;
            }
            list.add(new BoardArrow(seg[0], seg[1], seg[2], seg[3],
                    tableChrome.expanded()?String.valueOf(move.index()):null,
                    move.primary() ? 0xff007668 : 0xFF756E62));
        }
        addPredictionArrow(list, kind, rows, cols);
        arrows.set(list);
    }

    /**
     * 把「上轮预测」画成一条与一选明显不同的箭头：紫色 + 标签「上轮预测」。
     *
     * <p>没有预测（本轮一选已经到达、变例已偏离、或不在跟随）时一条都不画；
     * 与已有箭头落在同一处时也不重复画，避免把一选的红箭头压住。
     */
    private void addPredictionArrow(List<BoardArrow> list, BoardKind kind, int rows, int cols) {
        String predicted = follow.prediction();
        if (predicted == null) {
            return;
        }
        int[] seg = PickText.parse(kind, predicted, rows, cols);
        if (seg == null) {
            return;
        }
        for (java.util.Iterator<BoardArrow> it = list.iterator(); it.hasNext();) {
            BoardArrow arrow = it.next();
            boolean sameTarget = arrow.toRow() == seg[2] && arrow.toCol() == seg[3]
                    && (kind == BoardKind.GOMOKU
                    || (arrow.fromRow() == seg[0] && arrow.fromCol() == seg[1]));
            if (sameTarget) {
                // prediction() 只在当前一选尚未出现时非空；灰色候选不能遮住预测标记。
                it.remove();
            }
        }
        list.add(new BoardArrow(seg[0], seg[1], seg[2], seg[3],
                FollowText.PREDICTION_LABEL, COLOR_PREDICTION));
    }

    private void resetSummary() {
        scoreText.setText(null);
        nextText.setVisibility(tableChrome.expanded()?View.VISIBLE:View.GONE);
        resultTitle.setText(runningSearch == null ? "Pikafish   深度 —" : "Pikafish   分析中…");
        summaryText.setText(runningSearch==null?"等待分析":"正在计算首选…");
        nextText.setText("行棋方视角   ·   后续变化  —");
    }

    /**
     * 折叠/展开结果内容。
     *
     * <p>只隐藏滚动区、保留标题行：否则「收起」按钮本身也在被隐藏的容器里，
     * 折起来之后就再也没有展开入口，用户会以为结果丢了。
     */
    private void toggleResultPanel() {
        View scroll = findViewById(R.id.scroll_result);
        boolean visible = scroll.getVisibility() == View.VISIBLE;
        boardView.setReviewMode(!visible && !tableChrome.wide() && !boardFullscreen);
        scroll.setVisibility(visible ? View.GONE : View.VISIBLE);
        // Recompute from the current model, never from cached text from another round.
        // A failure has no pick; keep its explanation when opening the panel.
        if (!pick.isEmpty() || runningSearch != null || pick.finished() || searchStopped) {
            analysisFrames.cancel();
            renderCandidates();
            updateArrows();
        }
        findViewById(R.id.text_budget).setVisibility(visible?View.GONE:View.VISIBLE);
        resizeBoardFrame(!visible);
        ((Button) findViewById(R.id.btn_toggle_result))
                .setText(visible ? R.string.expand : R.string.collapse);
    }

    /** The board is width-driven; review mode narrows it in the view, not via leftover height. */
    private void resizeBoardFrame(boolean expanded) {
        if (tableChrome.wide()) return;
        View frame = findViewById(R.id.board_frame);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) frame.getLayoutParams();
        int height = ViewGroup.LayoutParams.WRAP_CONTENT;
        float weight = 0f;
        if (params.height == height && params.weight == weight) return;
        params.height = height;
        params.weight = weight;
        frame.setLayoutParams(params);
    }

    private void setBoardFullscreen(boolean on) {
        if (boardFullscreen == on) return;
        boardFullscreen = on;
        findViewById(R.id.studio_heading).setVisibility(on ? View.GONE : View.VISIBLE);
        studio.setFullscreen(on);
        applyBoardRootPadding();
        Button toggle = findViewById(R.id.btn_fullscreen);
        toggle.setText(on ? "退出" : "全屏");
        toggle.setContentDescription(on ? "退出全屏" : "进入全屏");
        boardView.setReviewMode(on ? false : tableChrome.expanded() && !tableChrome.wide());
        Studio.hideSystemBars(this, on);
        resizeBoardFrame(tableChrome.expanded());
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            boardView.animate().cancel();
            boardView.setAlpha(0.78f);
            boardView.animate().alpha(1f).setDuration(180).start();
        } else {
            boardView.setAlpha(1f);
        }
    }

    /** 桌面唯一的主操作按钮：不搜索时「分析」，搜索中变成「停止」。 */
    private void onPrimaryAction() {
        if (runningSearch != null) {
            onStopSearch();
        } else {
            onAnalyze();
        }
        updateActionButtons(runningSearch != null);
    }

    /**
     * 搜索状态变化时刷新主按钮与（隐藏的）旧按钮。
     *
     * <p>桌面只有一个主按钮（btn_analyze），两种棋种共用它，所以它的文字/样式
     * 在两种棋种下都要按搜索状态刷新，且搜索中必须保持可点（要能停止）。
     */
    private void updateActionButtons(boolean searching) {
        tableChrome.searching(searching);
        boolean xiangqiKind = currentKind == BoardKind.XIANGQI;
        stopXiangqiButton.setEnabled(searching && xiangqiKind);
        stopGomokuButton.setEnabled(searching && !xiangqiKind);
        analyzeXiangqiButton.setEnabled(!searching);
        analyzeGomokuButton.setEnabled(!searching);
        applyPrimaryButtonState(searching);
        updateFollowControls();
    }

    private void updateFollowControls() {
        boolean active = follow.active();
        stopFollowButton.setText(active ? "停止跟随" : getString(R.string.follow));
        stopFollowButton.setSelected(active);
        if(active)studio.primary(stopFollowButton);else studio.secondary(stopFollowButton);
    }

    /**
     * 用户点「停止跟随」：结束连续分析，连带停掉正在跑的那一轮。
     *
     * <p>已经拿到的结果一个都不删（面板照旧显示），之后仍可以点「分析」再手动开始一轮。
     */
    private void onStopFollow() {
        if (!follow.active()) {
            return;
        }
        follow.stop();
        if (runningSearch != null) {
            // 走停止的既有路径：保留已拿到的首选并说明结果不完整
            onStopSearch();
        } else {
            renderCandidates();
            updateArrows();
        }
        updateFollowControls();
        updateStatus();
        toast("已停止连续分析");
    }

    /**
     * 自动续算没能开始（局面非法 / 引擎不可用 / 这一轮作废）：结束跟随，并在结果区说清原因。
     *
     * <p>不弹对话框打断对局，但绝不沿用旧的 PV 与深度继续显示下一步 —— 那一轮没有结果。
     */
    private void showFollowStopped(String reason) {
        follow.abort();
        arrows.clear();
        renderCandidates();
        updateArrows();
        updateFollowControls();
        updateStatus();
        resultTitle.setText("连续分析已停止");
        scoreText.setText(null);
        summaryText.setText(reason);
        resultText.setText(getString(R.string.follow_error, reason));
        toast("连续分析已停止");
    }

    /**
     * 主按钮状态：空闲「分析」、搜索中「停止」。
     *
     * <p>搜索中仍然 enabled —— 否则用户没有任何停止入口。
     */
    private void applyPrimaryButtonState(boolean searching) {
        if (analyzeXiangqiButton == null) {
            return;
        }
        analyzeXiangqiButton.setText(searching ? R.string.action_stop : R.string.action_analyze);
        if (searching) {
            analyzeXiangqiButton.setCompoundDrawables(null,null,null,null);
            analyzeXiangqiButton.setGravity(Gravity.CENTER);
            analyzeXiangqiButton.setPadding(dp(8),dp(9),dp(8),dp(9));
            analyzeXiangqiButton.setBackgroundResource(R.drawable.bg_button_stop);
            analyzeXiangqiButton.setTextColor(getColor(R.color.btn_stop_text));
        } else {
            studio.primary(analyzeXiangqiButton);
        }
        analyzeXiangqiButton.setEnabled(true);
    }

    /** 结果是否已经过期（token 不一致即视为过期，必须丢弃）。 */
    private boolean isStale(long resultToken, long expectedToken) {
        return resultToken != expectedToken;
    }

    /**
     * 把引擎真实上报的字段拼成一行说明。
     * 引擎没给的字段显示为「—」，不做任何推算或美化；分值写法由
     * {@link EngineResult#scoreText()} 按量纲决定（不把 Rapfi 的值当厘兵）。
     */
    private String describeProgress(EngineResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append("深度 ").append(unknownAsDash(r.depth()));
        if (r.selDepth() != EngineResult.UNKNOWN) {
            sb.append("/").append(r.selDepth());
        }
        sb.append(" ｜ 分值 ").append(r.scoreText());
        if (r.nodes() != EngineResult.UNKNOWN) {
            sb.append(" ｜ 节点 ").append(r.nodes());
        }
        if (r.timeMillis() != EngineResult.UNKNOWN) {
            sb.append(" ｜ ").append(r.timeMillis()).append(" ms");
        }
        if (!r.principalVariation().isEmpty()) {
            sb.append(" ｜ PV ").append(String.join(" ", r.principalVariation()));
        }
        return sb.toString();
    }

    private String unknownAsDash(int value) {
        return value == EngineResult.UNKNOWN ? "—" : String.valueOf(value);
    }

    /** 象棋与五子棋各自的局面文本，供引擎适配器使用。 */
    private String positionTextFor(Board board) {
        if (board.kind() == BoardKind.XIANGQI) {
            return Fen.encode(xiangqi);
        }
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                Piece p = board.get(r, c);
                if (p == null) {
                    continue;
                }
                sb.append(p.kind() == Piece.Kind.BLACK ? 'b' : 'w')
                        .append(c).append(',').append(r).append(';');
            }
        }
        sb.append(board.sideToMove() == Piece.Kind.BLACK ? "turn=b" : "turn=w");
        return sb.toString();
    }

    private void stopRunningSearch() {
        analysisFrames.cancel();
        requestToken++;
        if (runningSearch != null) {
            runningSearch.stop();
        }
        runningSearch = null;
        pick.reset();
        searchStopped = false;
        resultText.setText("");
        // 隐式停止（局面已变化）也要复位按钮与标题，否则界面停留在「分析中…」
        updateActionButtons(false);
        resetSummary();
    }

    /**
     * 右上「设置」：棋种切换、对局操作、搜索参数、FEN、引擎信息全部收在这里。
     *
     * <p>内容整体放进 ScrollView —— 字体放大或键盘弹出时依旧可以滚动到任意一项。
     * 每一项都复用原有 handler，不新增业务逻辑。
     *
     * <p><b>配色</b>：AppCompat 的 AlertDialog 标题条/按钮栏用的是系统 dialog 主题，
     * 不受本 App colorSurface 影响，深色 App 里会出现「白底 + 浅金标题」看不清。
     * 因此这里不依赖主题推断，而是把标题与按钮区自己接管：三个区域都显式用深木背景，
     * 并把标题/按钮文字设成可读色。动态 view 一律用对话框自己的 themed context 创建，
     * 避免 activity context 注入白面。
     */
    private void showSettingsDialog() {
        final SearchSettings draft = settings.copy();
        // 先用对话框自己的主题构造，再拿它的 context 建内容视图
        AlertDialog.Builder builder = Studio.prompt(this)
                .setTitle(editingEngine?"引擎高级参数":"棋谱与局面管理")
                .setNegativeButton("关闭", (d, w) -> dialog = null)
                .setPositiveButton("保存参数", null);
        final AlertDialog alert = builder.create();
        Context dialogContext = alert.getContext();
        // 字段必须在建内容视图之前赋值：sectionLabel(String)/settingsButton(String)
        // 的无参重载经 dialogContext() 读这个字段，晚赋值会让它们退回 Activity context。
        dialog = alert;

        LinearLayout container = new LinearLayout(dialogContext);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        container.setPadding(pad, pad, pad, pad);
        // 显式深木底：所有动态视图的文字色都按这个底色选，不依赖系统对话框是深是浅
        container.setBackgroundColor(studio.surface);

        if (!editingEngine) {
        if (protectArchive) {
            String original = store.xiangqiNotation();
            if (!TextUtils.isEmpty(original)) {
                Button copyOriginal = settingsButton("复制原存档棋谱");
                copyOriginal.setOnClickListener(v -> copyRecordText(original));
                container.addView(copyOriginal, fullWidth());
            }
            Button replace = settingsButton("用当前局面替换异常存档");
            replace.setOnClickListener(v -> Studio.prompt(this)
                    .setTitle("确认替换原局面和棋谱？")
                    .setMessage("原来的异常记录将被覆盖，并恢复自动保存。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("替换", (d, w) -> {
                        protectArchive = false;
                        persistBoard();
                        dismissDialog();
                    }).show());
            container.addView(replace, fullWidth());
        }
        // 摆棋由工具栏直接进入。

        // —— 局面 ——
        container.addView(sectionLabel("局面"));
        LinearLayout flowRow = new LinearLayout(dialogContext);
        flowRow.setOrientation(LinearLayout.HORIZONTAL);
        Button swapBtn = settingsButton(getString(R.string.action_switch_side));
        swapBtn.setOnClickListener(v -> {
            onSwapSide();
            dismissDialog();
        });
        flowRow.addView(swapBtn, weighted());
        Button resetBtn = settingsButton("标准开局");
        resetBtn.setOnClickListener(v -> {
            dismissDialog();
            Studio.prompt(this).setTitle("回到标准开局？").setMessage("将重新开始并清空当前棋谱。")
                    .setNegativeButton("取消",null).setPositiveButton("重新开始",(d,w)->onReset()).show();
        });
        flowRow.addView(resetBtn, weighted());
        container.addView(flowRow);
        // 竖排单项：必须用 MATCH_PARENT，不能复用横向行的 0dp+weight 参数，否则宽度为 0 看不见
        Button clearBtn = settingsButton("清空棋盘");
        clearBtn.setOnClickListener(v -> {
            dismissDialog();
            onClear();
        });
        container.addView(clearBtn, fullWidth());

        // —— 棋谱 ——
        container.addView(sectionLabel("棋谱"));
        Button notationBtn = settingsButton("棋谱输入 / 重放");
        notationBtn.setOnClickListener(v -> {
            dismissDialog();
            showNotationDialog();
        });
        container.addView(notationBtn, fullWidth());
        TextView notationHint = new TextView(dialogContext);
        notationHint.setText(R.string.notation_hint);
        notationHint.setTextColor(studio.muted);
        notationHint.setTextSize(12f);
        container.addView(notationHint, fullWidth());

        android.widget.ScrollView actions=new android.widget.ScrollView(dialogContext);
        actions.addView(container);alert.setView(actions);
        alert.setButton(AlertDialog.BUTTON_POSITIVE,"返回棋盘",(d,w)->{dialog=null;selectTab(0);});
        alert.show();styleDialogChrome(alert);return;
        }

        // 局面（FEN）的输入 / 导入 / 导出入口已整块移除：内部仍用 Fen 编码
        // （持久化、引擎局面文本、测试），只是不再暴露给用户操作。

        // —— 搜索参数 ——
        final TextView modeValue = new TextView(dialogContext);
        modeValue.setTextColor(studio.muted);
        final TabLayout modeTabs = new TabLayout(dialogContext);
        // TabLayout 自带浅色背景，深木底上会变成一条浅色带；必须显式给真实背景色
        modeTabs.setBackgroundColor(studio.surface);
        // TabLayout 默认文字色来自主题，深木底上可能不可见：显式指定选中/未选中色
        modeTabs.setSelectedTabIndicatorColor(studio.accent);
        modeTabs.setTabTextColors(studio.ink,studio.accent);
        modeTabs.addTab(modeTabs.newTab().setText("按时间"));
        modeTabs.addTab(modeTabs.newTab().setText("按深度"));
        modeTabs.selectTab(modeTabs.getTabAt(
                draft.mode() == SearchSettings.Mode.DEPTH ? 1 : 0));
        modeTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                draft.setMode(tab.getPosition() == 1
                        ? SearchSettings.Mode.DEPTH : SearchSettings.Mode.TIME);
                modeValue.setText(draft.summary());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });
        modeValue.setText(draft.summary());

        final EditText depthInput = numberInput(dialogContext, String.valueOf(draft.depth()));
        final EditText timeInput = numberInput(dialogContext, String.valueOf(draft.moveTimeMs()));
        final EditText threadInput = numberInput(dialogContext, String.valueOf(draft.threads()));
        final EditText hashInput = numberInput(dialogContext, String.valueOf(draft.hashMb()));
        final EditText multiPvInput = numberInput(dialogContext, String.valueOf(draft.multiPv()));

        container.addView(sectionLabel("搜索模式"));
        container.addView(modeTabs, fullWidth());
        container.addView(modeValue, fullWidth());
        container.addView(sectionLabel("思考时间 ms（" + SearchSettings.MIN_MOVETIME_MS + "~"
                + SearchSettings.MAX_MOVETIME_MS + "）"));
        container.addView(timeInput, fullWidth());
        container.addView(sectionLabel("搜索深度（" + SearchSettings.MIN_DEPTH + "~"
                + SearchSettings.MAX_DEPTH + "）"));
        container.addView(depthInput, fullWidth());
        container.addView(sectionLabel("线程数（" + SearchSettings.MIN_THREADS + "~"
                + SearchSettings.MAX_THREADS + "）"));
        container.addView(threadInput, fullWidth());
        container.addView(sectionLabel("Hash MB（" + SearchSettings.MIN_HASH_MB + "~"
                + SearchSettings.MAX_HASH_MB + "）"));
        container.addView(hashInput, fullWidth());
        container.addView(sectionLabel("多候选条数（" + SearchSettings.MIN_MULTI_PV + "~"
                + SearchSettings.MAX_MULTI_PV + "）"));
        container.addView(multiPvInput, fullWidth());

        // 引擎信息块已按需求移除：设置页底部不再常驻引擎说明小字。
        // 引擎真实状态在点「分析」时用对话框给出（不可用时说明原因），许可资源不受影响。

        android.widget.ScrollView scroll = new android.widget.ScrollView(dialogContext);
        scroll.addView(container);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(studio.surface);

        alert.setView(scroll);
        alert.setButton(AlertDialog.BUTTON_NEGATIVE, "关闭", (d, w) -> dialog = null);
        alert.show();
        alert.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            for(EditText field:new EditText[]{depthInput,timeInput,threadInput,hashInput,multiPvInput}){
                if(parseInt(field,-1)<0){field.setError("请输入有效整数");field.requestFocus();return;}
            }
            String error = SearchSettings.validate(
                    parseInt(depthInput, draft.depth()),
                    parseInt(timeInput, draft.moveTimeMs()),
                    parseInt(threadInput, draft.threads()),
                    parseInt(hashInput, draft.hashMb()),
                    parseInt(multiPvInput, draft.multiPv()));
            if (!error.isEmpty()) {
                toast("未保存：" + error + "请按提示范围填写");
                return;
            }
            draft.setDepth(parseInt(depthInput, draft.depth()))
                    .setMoveTimeMs(parseInt(timeInput, draft.moveTimeMs()))
                    .setThreads(parseInt(threadInput, draft.threads()))
                    .setHashMb(parseInt(hashInput, draft.hashMb()))
                    .setMultiPv(parseInt(multiPvInput, draft.multiPv()));
            saveSearchSettings(draft);
            dismissDialog();
            toast("已保存：" + settings.summary());
        });
        // 显示后再接管真实存在的标题/按钮视图：这三个区域用的是系统 dialog 主题，
        // 不受本 App colorSurface 影响，必须显式上色，否则就是白底浅金字。
        styleDialogChrome(alert);
    }

    /**
     * 给对话框真实存在的标题与按钮区上色。
     *
     * <p>不依赖 colorSurface 推断：直接拿到真实 View 设置背景与文字色，
     * 找不到的视图按名字兜底查找，缺失时忽略（不影响功能）。
     */
    private void styleDialogChrome(AlertDialog alert) {
        int panel=studio.surface, gold=studio.ink, cream=studio.jade;
        if(alert.getWindow()!=null)alert.getWindow().setBackgroundDrawable(studio.shape(panel,22));

        TextView title = alert.findViewById(androidx.appcompat.R.id.alertTitle);
        if (title == null) {
            title = alert.findViewById(android.R.id.title);
        }
        if (title != null) {
            title.setTextColor(gold);
            if (title.getParent() instanceof View) {
                ((View) title.getParent()).setBackgroundColor(panel);
            }
        }
        for (int id : new int[]{android.R.id.button1, android.R.id.button2, android.R.id.button3}) {
            Button button = alert.findViewById(id);
            if (button != null) {
                button.setTextColor(cream);
                if (button.getParent() instanceof View) {
                    ((View) button.getParent()).setBackgroundColor(panel);
                }
            }
        }
        View content = alert.findViewById(android.R.id.content);
        if (content != null && content.getParent() instanceof View) {
            ((View) content.getParent()).setBackgroundColor(panel);
        }
    }

    /** 棋谱中心：底部面板，默认只显示入口，不把所有输入框堆在一起。 */
    private void showNotationCenter() {
        Dialog sheet = new Dialog(this, Studio.dark(this) ? R.style.StudioNightDialog : R.style.StudioDayDialog);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        GradientDrawable bg = studio.shape(studio.surface, 22);
        int corner = dp(22);
        bg.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(8), dp(14), dp(16));
        View grip = new View(this);
        grip.setBackground(studio.shape(studio.divider, 2));
        LinearLayout.LayoutParams gripLp = new LinearLayout.LayoutParams(dp(36), dp(4));
        gripLp.gravity = Gravity.CENTER_HORIZONTAL;
        gripLp.topMargin = dp(4);
        gripLp.bottomMargin = dp(8);
        content.addView(grip, gripLp);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("棋谱中心");
        title.setTextSize(18f);
        title.setTextColor(studio.ink);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = new TextView(this);
        close.setText("关闭");
        close.setTextSize(14f);
        close.setTextColor(studio.jade);
        close.setGravity(Gravity.CENTER);
        close.setMinHeight(dp(48));
        close.setPadding(dp(12), 0, dp(12), 0);
        close.setClickable(true);
        close.setOnClickListener(v -> sheet.dismiss());
        head.addView(close);
        content.addView(head);

        String[] labels = {"复盘当前棋局", "粘贴棋谱复盘", "输入单步走法", "复制当前棋谱"};
        String[] symbols = {"play", "book", "setup", "info"};
        Runnable[] actions = {this::openCurrentReplay, this::showReplayPasteDialog,
                this::showSingleMoveDialog, this::copyRecord};
        for (int i = 0; i < labels.length; i++) {
            if (i > 0) addNotationDivider(content);
            OptionRow row = new OptionRow(this);
            studio.row(row, labels[i], "", symbols[i]);
            Runnable action = actions[i];
            row.setOnClickListener(v -> {
                sheet.dismiss();
                action.run();
            });
            content.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        addNotationDivider(content);
        TextView clear = new TextView(this);
        clear.setText("清空棋谱记录");
        clear.setTextSize(15f);
        clear.setTextColor(studio.accent);
        clear.setGravity(Gravity.CENTER);
        clear.setMinHeight(dp(52));
        clear.setClickable(true);
        clear.setOnClickListener(v -> {
            sheet.dismiss();
            confirmClearRecord();
        });
        content.addView(clear, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        CappedScrollView scroll = new CappedScrollView(this,
                Math.round(getResources().getDisplayMetrics().heightPixels * 0.78f));
        scroll.setBackground(bg);
        scroll.setClipToOutline(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(content, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.setContentView(scroll, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Window win = sheet.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.BOTTOM;
            lp.dimAmount = 0.45f;
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setAttributes(lp);
        }
        sheet.show();
    }

    private void addNotationDivider(LinearLayout group) {
        View line = new View(this);
        line.setBackgroundColor(studio.divider);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        p.setMargins(dp(49), 0, 0, 0);
        group.addView(line, p);
    }

    private void openCurrentReplay() {
        if (moveLog.isEmpty()) {
            toast("还没有可回放的着法");
            return;
        }
        if (!RecordArchive.matchesStandard(xiangqi, moveLog)) {
            showNotationError("当前记录不是从标准开局连续走成的完整棋局，缺少可验证的起始局面，无法安全回放。\n"
                    + "原棋局和棋谱均未改动。可以改用「粘贴棋谱复盘」，或继续当前对局。");
            return;
        }
        android.content.Intent next = new android.content.Intent(this, ReplayActivity.class);
        next.putStringArrayListExtra(ReplayActivity.EXTRA_TOKENS, new ArrayList<>(moveLog));
        startActivity(next);
    }

    private void showReplayPasteDialog() {
        final AlertDialog alert = Studio.prompt(this)
                .setTitle("粘贴棋谱复盘")
                .setMessage("先在副本上校验整段棋谱；打开播放器后默认停在起点，原棋局不会被改动。")
                .setPositiveButton("标准开局", null)
                .setNeutralButton("当前局面", null)
                .setNegativeButton("取消", null)
                .create();
        Context dc = alert.getContext();
        LinearLayout box = new LinearLayout(dc);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        final EditText input = new EditText(dc);
        input.setHint("1. 炮二平五 马8进7 …");
        input.setTextColor(studio.ink);
        input.setHintTextColor(studio.muted);
        input.setMinLines(4);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setBackground(studio.shape(studio.paper, 12));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(input, fullWidth());
        TextView legacy = new TextView(dc);
        legacy.setText("改用旧版输入（直接落盘）");
        legacy.setTextSize(13f);
        legacy.setTextColor(studio.jade);
        legacy.setMinHeight(dp(48));
        legacy.setGravity(Gravity.CENTER_VERTICAL);
        legacy.setClickable(true);
        legacy.setOnClickListener(v -> {
            alert.dismiss();
            showNotationDialog();
        });
        box.addView(legacy, fullWidth());
        alert.setView(box);
        alert.show();
        alert.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (launchReplayPreview(input.getText().toString(), true)) alert.dismiss();
        });
        alert.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (launchReplayPreview(input.getText().toString(), false)) alert.dismiss();
        });
    }

    /** Validate the whole record on a copy and open the player only when it is fully valid. */
    private boolean launchReplayPreview(String text, boolean fromStandard) {
        ReplayImport.Result prepared = ReplayImport.prepare(xiangqi, text, fromStandard);
        if (!prepared.ok) {
            showNotationError(prepared.message);
            return false;
        }
        android.content.Intent next = new android.content.Intent(this, ReplayActivity.class);
        next.putStringArrayListExtra(ReplayActivity.EXTRA_TOKENS, new ArrayList<>(prepared.tokens));
        if (!fromStandard) next.putExtra(ReplayActivity.EXTRA_ROOT_FEN, prepared.rootFen);
        startActivity(next);
        return true;
    }

    private void showSingleMoveDialog() {
        final AlertDialog alert = Studio.prompt(this)
                .setTitle("输入单步走法")
                .setPositiveButton("走这一步", null)
                .setNegativeButton("取消", null)
                .create();
        Context dc = alert.getContext();
        LinearLayout box = new LinearLayout(dc);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        final EditText input = new EditText(dc);
        input.setHint("单步：马三进四");
        input.setTextColor(studio.ink);
        input.setHintTextColor(studio.muted);
        input.setBackground(studio.shape(studio.paper, 12));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(input, fullWidth());
        alert.setView(box);
        alert.show();
        alert.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            if (ChineseNotation.isSideSwap(text) && !allowBoardEditing()) {
                showNotationError("换边只用于摆棋（自由编辑）：对局中请直接走子");
                return;
            }
            ChineseNotation.Result result = ChineseNotation.apply(xiangqi, text);
            if (!result.ok) {
                showNotationError(result.message);
                return;
            }
            moveLog.addAll(result.appliedTokens);
            alert.dismiss();
            clearTapCandidate();
            clearBoardSelection();
            ChineseNotation.Move played = result.move;
            if (played == null) {
                refreshAfterNotation();
                toast("已换边");
                return;
            }
            finishBoardChange(PvTrail.protocolMove(BoardKind.XIANGQI, played.fromRow,
                    played.fromCol, played.toRow, played.toCol));
            toast("已走：" + text);
        });
    }

    private void copyRecord() {
        if (moveLog.isEmpty()) {
            toast("还没有可复制的棋谱");
            return;
        }
        copyRecordText(recordText());
    }

    private void copyRecordText(String text) {
        android.content.ClipboardManager clipboard =
                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        try {
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("棋谱", text));
            toast("棋谱已复制");
        } catch (RuntimeException unavailable) {
            toast("未能复制棋谱，请检查剪贴板或稍后重试");
        }
    }

    private void confirmClearRecord() {
        if (moveLog.isEmpty()) {
            toast("还没有棋谱记录");
            return;
        }
        Studio.prompt(this).setTitle("清空棋谱记录")
                .setMessage("只删除棋谱文字，不会悔棋或改变当前局面。")
                .setPositiveButton("清空", (d, w) -> {
                    moveLog.clear();
                    refreshAfterNotation();
                    toast("棋谱记录已清空");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** Cap the panel height so long rows scroll instead of running off small screens. */
    private static final class CappedScrollView extends ScrollView {
        private final int maxHeight;
        CappedScrollView(Context context, int maxHeight) {
            super(context);
            this.maxHeight = maxHeight;
            setFillViewport(false);
        }
        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST));
        }
    }

    /** 棋谱对话框：单步走子、整段重放、查看/清空记录。 */
    private void showNotationDialog() {
        int cream=studio.ink, hint=studio.muted;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, pad);
        box.setBackgroundColor(studio.surface);

        TextView record = new TextView(this);
        if (!moveLog.isEmpty() && !RecordArchive.matchesStandard(xiangqi, moveLog)) {
            TextView origin = new TextView(this);
            origin.setText(R.string.partial_record);
            origin.setTextColor(studio.accent);
            box.addView(origin, fullWidth());
        }
        record.setText(recordText());
        record.setTextColor(cream);
        record.setTextSize(13f);
        record.setTextIsSelectable(true);
        box.addView(record, fullWidth());

        final EditText single = new EditText(this);
        single.setHint("单步：马三进四");
        single.setTextColor(cream);
        single.setHintTextColor(hint);
        box.addView(single, fullWidth());
        Button move = settingsButton("走这一步");
        move.setOnClickListener(v -> {
            String text = single.getText().toString().trim();
            // 换边只属于摆棋编辑：对局中直接翻行棋方会造出不可信的棋谱，先拒绝
            if (ChineseNotation.isSideSwap(text) && !allowBoardEditing()) {
                showNotationError("换边只用于摆棋（自由编辑）：对局中请直接走子");
                return;
            }
            ChineseNotation.Result result = ChineseNotation.apply(xiangqi, text);
            if (!result.ok) {
                showNotationError(result.message);
                return;
            }
            moveLog.addAll(result.appliedTokens);
            dismissDialog();
            clearTapCandidate();
            clearBoardSelection();
            ChineseNotation.Move played = result.move;
            if (played == null) {
                // 换边事件：只换行棋方、不动棋子，按「编辑后刷新」收尾，刚写下的记录要留着
                refreshAfterNotation();
                toast("已换边");
                return;
            }
            finishBoardChange(PvTrail.protocolMove(BoardKind.XIANGQI, played.fromRow,
                    played.fromCol, played.toRow, played.toCol));
            toast("已走：" + text);
        });
        box.addView(move, fullWidth());

        final EditText transcript = new EditText(this);
        transcript.setHint("粘贴整段棋谱：1. 炮二平五 马8进7 …");
        transcript.setTextColor(cream);
        transcript.setHintTextColor(hint);
        transcript.setMinLines(4);
        transcript.setGravity(Gravity.TOP | Gravity.START);
        box.addView(transcript, fullWidth());
        Button fromStart = settingsButton("从标准开局重放");
        fromStart.setOnClickListener(v -> replayNotation(transcript.getText().toString(), true));
        box.addView(fromStart, fullWidth());
        Button append = settingsButton("接在当前局面之后");
        append.setOnClickListener(v -> replayNotation(transcript.getText().toString(), false));
        box.addView(append, fullWidth());
        Button clear = settingsButton("清空记录");
        clear.setOnClickListener(v -> {
            moveLog.clear();
            dismissDialog();
            refreshAfterNotation();
            toast("棋谱记录已清空");
        });
        box.addView(clear, fullWidth());

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(box);
        AlertDialog notationDialog = Studio.prompt(this)
                .setTitle("棋谱")
                .setView(scroll)
                .setNegativeButton("关闭", (d, w) -> dialog = null)
                .create();
        dialog = notationDialog;
        notationDialog.show();
        styleDialogChrome(notationDialog);
    }

    private void replayNotation(String transcript, boolean fromInitial) {
        // A complete game can describe a black-first opening; appending edits in play mode cannot.
        ChineseNotation.Result result = ChineseNotation.replay(xiangqi, transcript, fromInitial,
                fromInitial || !isRuleBased());
        if (result.appliedTokens.isEmpty()) {
            showNotationError(result.ok ? "没有可重放的着法" : result.message);
            return;
        }
        if (fromInitial) moveLog.clear();
        moveLog.addAll(result.appliedTokens);
        dismissDialog();
        refreshAfterNotation();
        if (result.ok) {
            toast("已重放 " + result.appliedCount + " 步（含换边）");
        } else {
            showNotationError(result.message);
        }
    }

    private void showNotationError(String message) {
        Studio.prompt(this)
                .setTitle("棋谱无法应用")
                .setMessage(message == null ? "无法解析或走法不合法" : message)
                .setPositiveButton("知道了", null)
                .show();
    }

    private String recordText() {
        if (moveLog.isEmpty()) {
            return "（还没有走子）";
        }
        StringBuilder sb = new StringBuilder();
        for (String move : moveLog) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(move);
        }
        return sb.toString();
    }

    /** 棋谱走子或重放后统一收尾：作废旧搜索、清箭头与选择、刷新并持久化。 */
    private void refreshAfterNotation() {
        stopRunningSearch();
        arrows.clear();
        follow.abort();
        clearBoardSelection();
        syncHighlights();
        renderCandidates();
        updateFollowControls();
        persistBoard();
        updateStatus();
        boardView.invalidate();
    }

    private void dismissDialog() {
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
        dialog = null;
    }

    private Button settingsButton(String text) {
        // 设置里的按钮一律用对话框自己的 themed context，避免 activity context 注入白面
        return settingsButton(dialogContext(), text);
    }

    private Button settingsButton(Context context, String text) {
        Button button = new Button(context);
        button.setText(text);
        studio.secondary(button);
        button.setMinHeight(dp(48));
        button.setTextSize(14f);
        return button;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        return params;
    }

    /** 竖排容器里的整行控件：必须显式 MATCH_PARENT，不能用横向行的 0dp+weight。 */
    private LinearLayout.LayoutParams fullWidth() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        return params;
    }

    private EditText numberInput(Context context, String value) {
        EditText edit = new EditText(context);
        edit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        edit.setText(value);
        edit.setGravity(Gravity.START);
        // 深木底对话框里必须显式给字色，否则系统默认深字在深底上看不见
        edit.setTextColor(studio.ink);
        edit.setBackground(studio.shape(studio.paper,12));
        edit.setPadding(dp(14),dp(9),dp(14),dp(9));edit.setMinHeight(dp(48));
        return edit;
    }

    private TextView sectionLabel(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setTextColor(studio.jade);
        int pad = (int) (getResources().getDisplayMetrics().density * 6);
        tv.setPadding(0, pad, 0, 0);
        return tv;
    }

    /** 无参重载：默认走设置对话框自己的 themed context。 */
    private TextView sectionLabel(String text) {
        return sectionLabel(dialogContext(), text);
    }

    /** 当前设置对话框的 themed context；对话框未创建时退回 Activity。 */
    private Context dialogContext() {
        return dialog == null ? this : dialog.getContext();
    }

    private int parseInt(EditText edit, int fallback) {
        try {
            return Integer.parseInt(edit.getText().toString().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 切到后台就结束连续分析，并且真的要停掉在跑的那一轮：
        // 只清跟随状态而让搜索继续跑，会在用户看不见的时候白烧 CPU。
        if (runningSearch != null || follow.active()) {
            // 搜索已完成、没有句柄时，也要结束仍然生效的跟随。
            onStopSearch();
        }
        persistBoard();
        Studio.prefs(this).edit().putBoolean("mainFlip",boardView.isFlipped()).apply();
        store.save(settings);
    }

    /**
     * Activity 销毁时回收本 App 起的一切资源：进行中的搜索、两个引擎进程、后台线程池。
     * 引擎是原生进程，不回收会一直驻留并占着 CPU。
     */
    @Override
    protected void onDestroy() {
        super.onDestroy();
        follow.stop();
        stopRunningSearch();
        shutdownEngine(BoardKind.XIANGQI);
        shutdownEngine(BoardKind.GOMOKU);
        backgroundExecutor.shutdownNow();
    }

    /**
     * 退到后台（看不见之后）：停掉搜索，并释放两个常驻引擎进程。
     *
     * <p>{@link #onPause()} 里已经停过搜索；这里再把进程放掉 —— 每个引擎都带一份
     * ~128MB 的权重，留在后台纯占内存。{@code AbstractEngineBridge.shutdown()} 不阻塞、
     * 之后还能再次 {@code search}（按需冷启动），所以不需要额外的「重启」逻辑。
     */
    @Override
    protected void onStop() {
        super.onStop();
        follow.stop();
        if (runningSearch != null) {
            onStopSearch();
        }
        shutdownEngine(BoardKind.XIANGQI);
        shutdownEngine(BoardKind.GOMOKU);
    }

    /** 引擎适配器有 {@link AbstractEngineBridge#shutdown()} 就调用，其余（如占位实现）忽略。 */
    private void shutdownEngine(BoardKind kind) {
        if (kind != SUPPORTED_KIND) return;
        EngineBridge bridge = engine;
        if (bridge instanceof AbstractEngineBridge) {
            ((AbstractEngineBridge) bridge).shutdown();
        }
    }
}
