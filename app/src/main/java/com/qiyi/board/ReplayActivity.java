package com.qiyi.board;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.widget.NestedScrollView;
import com.qiyi.board.engine.AbstractEngineBridge;
import com.qiyi.board.engine.EngineAssets;
import com.qiyi.board.engine.EngineBridge;
import com.qiyi.board.engine.EngineInstaller;
import com.qiyi.board.model.ArrowSet;
import com.qiyi.board.model.BoardArrow;
import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.ChineseNotation;
import com.qiyi.board.model.Fen;
import com.qiyi.board.model.Piece;
import com.qiyi.board.model.ReplayCursor;
import com.qiyi.board.model.XiangqiBoard;
import com.qiyi.board.model.XiangqiRules;
import com.qiyi.board.practice.PracticeGame;
import com.qiyi.board.practice.PracticeLoop;
import com.qiyi.board.result.PickText;
import com.qiyi.board.settings.SearchSettings;
import com.qiyi.board.settings.SearchSettingsStore;
import com.qiyi.board.view.BoardView;
import com.qiyi.board.view.Studio;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Nondestructive notation player. Navigation, trial moves and analysis all operate on the
 * cursor copy; closing this screen leaves the main game and its record untouched.
 */
public final class ReplayActivity extends AppCompatActivity {
    public static final String EXTRA_TOKENS = "replay_tokens";
    public static final String EXTRA_ROOT_FEN = "replay_root_fen";
    private static final int[] SPEEDS = {3000, 2000, 1000, 500};
    private static final int COLOR_STEP_ARROW = 0xFF9E3D2F;
    private static final int COLOR_AI_ARROW = 0xFF007668;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ArrowSet arrows = new ArrowSet();
    private final List<MoveCell> cells = new ArrayList<>();
    private final Runnable playTick = new Runnable() {
        @Override public void run() {
            if (!playing || trialMode || cursor == null) return;
            if (cursor.index() >= cursor.length()) {
                playing = false;
                updateButtons();
                if (followOn) scheduleFollowAnalysis();
                return;
            }
            seekToActive(cursor.index() + 1, true, true);
            if (cursor.index() >= cursor.length()) {
                playing = false;
                updateButtons();
                if (followOn) scheduleFollowAnalysis();
            } else {
                ui.postDelayed(this, speedMs);
            }
        }
    };

    private Studio studio;
    private ReplayCursor cursor;
    private BoardView board;
    private LinearLayout root, content, movesList, listSection;
    private NestedScrollView movesScroll;
    private NestedScrollView scroll;
    private TextView statusView, noticeView, counterView, analysisView, titleView;
    private SeekBar seek;
    private Button back, fullscreen, first, prev, play, next, last;
    private Button speed, trial, undo, analysis, follow, flip;

    private boolean playing, scrubbing, trialMode, fullscreenOn, followOn, foreground;
    private int speedMs = 2000;
    private int selectedRow = -1, selectedCol = -1;
    private BoardArrow analysisArrow;

    private EngineBridge engine;
    private boolean engineLoading;
    private int engineGeneration, analysisToken;
    private PracticeLoop analysisLoop;
    private Runnable pendingAnalysisAction, scheduledAnalysis;
    private SearchSettings settings;

    private static final class MoveCell {
        final int stepIndex;
        final TextView view;
        final View row;
        final boolean sideSwap;
        final boolean red;
        MoveCell(int stepIndex, TextView view, View row, boolean sideSwap, boolean red) {
            this.stepIndex = stepIndex;
            this.view = view;
            this.row = row;
            this.sideSwap = sideSwap;
            this.red = red;
        }
    }

    private static final class MovePair {
        ReplayCursor.Step red, black, swap;
        void add(ReplayCursor.Step step) {
            if (step.mover == Piece.Kind.RED) red = step; else black = step;
        }
        boolean full() { return red != null && black != null; }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Studio.noWindowAnimations(this);
        studio = new Studio(this);
        getWindow().setBackgroundDrawable(new ColorDrawable(studio.paper));
        setContentView(R.layout.activity_replay);
        root = findViewById(R.id.replay_root);
        titleView = findViewById(R.id.replay_title);
        statusView = findViewById(R.id.replay_status);
        noticeView = findViewById(R.id.replay_notice);
        counterView = findViewById(R.id.replay_counter);
        analysisView = findViewById(R.id.replay_analysis_text);
        movesList = findViewById(R.id.replay_moves);
        movesScroll = findViewById(R.id.replay_moves_scroll);
        listSection = findViewById(R.id.replay_list_section);
        scroll = findViewById(R.id.replay_scroll);
        content = findViewById(R.id.replay_content);
        board = findViewById(R.id.replay_board);
        seek = findViewById(R.id.replay_seek);
        back = findViewById(R.id.replay_back);
        fullscreen = findViewById(R.id.replay_fullscreen);
        first = findViewById(R.id.replay_first);
        prev = findViewById(R.id.replay_prev);
        play = findViewById(R.id.replay_play);
        next = findViewById(R.id.replay_next);
        last = findViewById(R.id.replay_last);
        speed = findViewById(R.id.replay_speed);
        trial = findViewById(R.id.replay_trial);
        undo = findViewById(R.id.replay_undo_trial);
        analysis = findViewById(R.id.replay_analysis_button);
        follow = findViewById(R.id.replay_follow);
        flip = findViewById(R.id.replay_flip);
        settings = new SearchSettingsStore(this).load().setMultiPv(5);

        setupWindow();
        arrows.setListener(s -> board.invalidate());
        board.setArrowSet(arrows);
        board.setBackgroundResource(R.drawable.bg_board_frame);
        board.setOnBoardTouchListener(this::onBoardTapped);
        back.setOnClickListener(v -> handleBack());
        fullscreen.setOnClickListener(v -> setReplayFullscreen(!fullscreenOn));

        boolean flipped = state == null ? Studio.flipped(this) : state.getBoolean("replayFlipped", Studio.flipped(this));
        followOn = state != null && state.getBoolean("replayFollow", false);
        speedMs = state != null ? state.getInt("replaySpeed", 2000) : Studio.prefs(this).getInt("replaySpeed", 2000);
        if (!contains(SPEEDS, speedMs)) speedMs = 2000;
        board.setFlipped(flipped);

        cursor = openCursor(getIntent());
        if (!cursor.ok()) {
            showCursorError();
        } else {
            int savedIndex = state == null ? 0 : state.getInt("replayIndex", 0);
            if (savedIndex > 0) cursor.seek(Math.min(savedIndex, cursor.length()));
            buildMoveList();
            seek.setMax(cursor.length());
            if (studio.dark) getWindow().getDecorView().setBackgroundColor(studio.paper);
            showPosition(false, 0, 0, 0, 0);
            if (state != null && state.getBoolean("replayFullscreen", false)) setReplayFullscreen(true);
        }
        applyTheme();
        bindControls();
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { handleBack(); }
        });
    }

    private ReplayCursor openCursor(Intent intent) {
        ArrayList<String> tokens = intent == null ? null : intent.getStringArrayListExtra(EXTRA_TOKENS);
        if (tokens == null) tokens = new ArrayList<>();
        String rootFen = intent == null ? null : intent.getStringExtra(EXTRA_ROOT_FEN);
        if (rootFen == null || rootFen.equals(Fen.initialFen())) {
            return ReplayCursor.openStandard(tokens, true);
        }
        try {
            XiangqiBoard start = new XiangqiBoard();
            Fen.decodeInto(rootFen, start);
            start.clearHistory();
            return ReplayCursor.openFrom(start, tokens, true);
        } catch (RuntimeException bad) {
            return ReplayCursor.invalid("起始局面无法读取，棋谱未打开");
        }
    }

    private void setupWindow() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets b = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(b.left, b.top, b.right, b.bottom);
            return insets;
        });
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) ViewCompat.requestApplyInsets(v);
        });
        root.setBackgroundColor(studio.paper);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(!studio.dark);
        bars.setAppearanceLightNavigationBars(!studio.dark);
        if (Build.VERSION.SDK_INT < 35) {
            getWindow().setStatusBarColor(studio.paper);
            getWindow().setNavigationBarColor(studio.surface);
        }
    }

    private void applyTheme() {
        root.setBackgroundColor(studio.paper);
        titleView.setTextColor(studio.ink);
        statusView.setTextColor(studio.ink);
        noticeView.setTextColor(studio.accent);
        counterView.setTextColor(studio.muted);
        analysisView.setTextColor(studio.ink);
        for (int id : new int[]{R.id.replay_head_round, R.id.replay_head_red, R.id.replay_head_black}) {
            ((TextView) findViewById(id)).setTextColor(studio.muted);
        }
        GradientDrawable card = studio.shape(studio.surface, 12);
        card.setStroke(Math.max(1, dp(1)), studio.divider);
        movesScroll.setBackground(card);
        movesScroll.setClipToOutline(true);
        styleButton(back, false);
        back.setTextSize(22);
        styleButton(fullscreen, fullscreenOn);
        styleButton(first, false);
        styleButton(prev, false);
        styleButton(play, playing);
        styleButton(next, false);
        styleButton(last, false);
        styleButton(speed, false);
        styleButton(trial, trialMode);
        styleButton(undo, false);
        styleButton(analysis, false);
        styleButton(follow, followOn);
        styleButton(flip, false);
        updateButtons();
    }

    private void bindControls() {
        back.setOnClickListener(v -> handleBack());
        first.setOnClickListener(v -> { if (!trialMode) seekToActive(0, false, false); });
        prev.setOnClickListener(v -> { if (!trialMode) seekToActive(cursor.index() - 1, false, true); });
        play.setOnClickListener(v -> togglePlayback());
        next.setOnClickListener(v -> { if (!trialMode) seekToActive(cursor.index() + 1, false, true); });
        last.setOnClickListener(v -> { if (!trialMode) seekToActive(cursor.length(), false, false); });
        speed.setOnClickListener(v -> cycleSpeed());
        trial.setOnClickListener(v -> { if (trialMode) exitTrialMode(); else enterTrialMode(); });
        undo.setOnClickListener(v -> undoLastTrial());
        analysis.setOnClickListener(v -> onAnalysisButton());
        follow.setOnClickListener(v -> toggleFollow());
        flip.setOnClickListener(v -> toggleFlip());
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser || trialMode || progress == cursor.index()) return;
                stopPlayback();
                seekToActive(progress, false, false);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {
                if (trialMode) return;
                scrubbing = true;
                stopPlayback();
                stopAnalysisForPosition();
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (trialMode) return;
                scrubbing = false;
                if (followOn) scheduleFollowAnalysis();
            }
        });
    }

    private void buildMoveList() {
        movesList.removeAllViews();
        cells.clear();
        List<MovePair> pairs = new ArrayList<>();
        MovePair current = null;
        for (ReplayCursor.Step step : cursor.steps()) {
            if (step.sideSwap) {
                if (current != null) {
                    pairs.add(current);
                    current = null;
                }
                MovePair pair = new MovePair();
                pair.swap = step;
                pairs.add(pair);
                continue;
            }
            if (current == null) current = new MovePair();
            if (current.full()) {
                pairs.add(current);
                current = new MovePair();
            }
            current.add(step);
        }
        if (current != null) pairs.add(current);

        int round = 0;
        for (MovePair pair : pairs) {
            if (pair.swap != null) {
                addSwapRow(pair.swap);
            } else {
                addMoveRow(++round, pair);
            }
        }
    }

    private void addMoveRow(int round, MovePair pair) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        movesList.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(numberCell(String.format(Locale.CHINA, "%02d", round)));
        row.addView(moveCell(pair.red, row));
        row.addView(moveCell(pair.black, row));
        addDivider();
    }

    private void addSwapRow(ReplayCursor.Step step) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        movesList.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(numberCell("—"));
        TextView cell = cellView(step, row, true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f);
        row.addView(cell, p);
        addDivider();
    }

    private TextView numberCell(String text) {
        TextView n = new TextView(this);
        n.setText(text);
        n.setTextSize(12);
        n.setGravity(Gravity.CENTER);
        n.setTextColor(studio.muted);
        n.setMinHeight(dp(48));
        n.setLayoutParams(new LinearLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.WRAP_CONTENT));
        return n;
    }

    private TextView moveCell(ReplayCursor.Step step, LinearLayout row) {
        if (step == null) {
            TextView empty = new TextView(this);
            empty.setText("");
            empty.setTextSize(14);
            empty.setMinHeight(dp(48));
            empty.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            empty.setClickable(false);
            empty.setFocusable(false);
            return empty;
        }
        TextView cell = cellView(step, row, false);
        cell.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return cell;
    }

    private TextView cellView(ReplayCursor.Step step, LinearLayout row, boolean swap) {
        TextView cell = new TextView(this);
        cell.setTextSize(14);
        cell.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        cell.setMinHeight(dp(48));
        cell.setPadding(dp(8), dp(6), dp(8), dp(6));
        cell.setMaxLines(2);
        cell.setClickable(true);
        cell.setFocusable(true);
        cell.setText(swap ? "（换边）" : step.token);
        cell.setContentDescription(swap ? "第 " + step.index + " 步，换边"
                : "第 " + step.index + " 手，" + (step.mover == Piece.Kind.RED ? "红方，" : "黑方，") + step.token);
        cell.setOnClickListener(v -> {
            if (trialMode) return;
            stopPlayback();
            seekToActive(step.index, false, true);
        });
        cells.add(new MoveCell(step.index, cell, row, swap, step.mover == Piece.Kind.RED));
        return cell;
    }

    private void addDivider() {
        View line = new View(this);
        line.setBackgroundColor(studio.divider);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        p.setMarginStart(dp(36));
        movesList.addView(line, p);
    }

    private void showPosition(boolean animate, int fromRow, int fromCol, int toRow, int toCol) {
        board.setSelection(false, 0, 0);
        board.setBoard(cursor.board());
        if (animate) board.animateMove(fromRow, fromCol, toRow, toCol);
        else board.cancelMoveAnimation();
        seek.setProgress(cursor.index());
        updateStatus();
        updateButtons();
        updateMoveList();
        updateArrows();
    }

    private void updateStatus() {
        if (cursor == null || !cursor.ok()) return;
        XiangqiBoard b = cursor.board();
        StringBuilder side = new StringBuilder(b.sideToMove() == Piece.Kind.RED ? "红方走" : "黑方走");
        if (XiangqiRules.isInCheck(b, b.sideToMove())) side.append(" · 将军");
        side.append("  ·  ").append(cursor.index()).append(" / ").append(cursor.length()).append(" 手");
        if (trialMode) side.append(" · 试走 ").append(cursor.trialDepth());
        statusView.setText(side);
        counterView.setText("第 " + cursor.index() + " / 共 " + cursor.length() + " 手"
                + (trialMode ? " · 试走分支" : ""));
        StringBuilder notice = new StringBuilder();
        if (cursor.hasSideSwap()) notice.append("记录含换边事件，按原顺序回放；不视为完整标准整局。");
        if (!cursor.standardRoot()) {
            if (notice.length() > 0) notice.append(' ');
            notice.append("起始局面为打开时的当前局面副本。");
        }
        if (trialMode) {
            if (notice.length() > 0) notice.append(' ');
            notice.append("试走：点棋子，再点落点；不会改动原棋谱。");
        }
        noticeView.setText(notice.toString());
        noticeView.setVisibility(notice.length() == 0 ? View.GONE : View.VISIBLE);
    }

    private void updateMoveList() {
        int current = cursor.index();
        MoveCell active = null;
        for (MoveCell cell : cells) {
            boolean selected = cell.stepIndex == current;
            if (selected) {
                cell.view.setBackground(studio.shape(studio.soft, 8));
                cell.view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                active = cell;
            } else {
                cell.view.setBackground(null);
                cell.view.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            }
            cell.view.setTextColor(cell.sideSwap ? studio.muted
                    : cell.red ? studio.accent : studio.ink);
        }
        if (movesScroll == null) return;
        final MoveCell target = active;
        movesScroll.post(() -> {
            if (movesScroll == null) return;
            if (target == null) {
                if (current == 0) movesScroll.scrollTo(0, 0);
            } else if (target.row != null) {
                int top = Math.max(0, target.row.getTop() - dp(4));
                if (ValueAnimator.areAnimatorsEnabled()) movesScroll.smoothScrollTo(0, top);
                else movesScroll.scrollTo(0, top);
            }
        });
    }

    private void updateArrows() {
        List<BoardArrow> list = new ArrayList<>();
        if (trialMode && cursor.trialDepth() > 0) {
            List<int[]> moves = cursor.trialMoves();
            int[] lastMove = moves.get(moves.size() - 1);
            list.add(new BoardArrow(lastMove[0], lastMove[1], lastMove[2], lastMove[3],
                    null, COLOR_STEP_ARROW));
        } else {
            ChineseNotation.Move move = cursor.currentMove();
            if (move != null) {
                list.add(new BoardArrow(move.fromRow, move.fromCol, move.toRow, move.toCol,
                        null, COLOR_STEP_ARROW));
            }
        }
        if (analysisArrow != null) list.add(analysisArrow);
        arrows.set(list);
    }

    private void updateButtons() {
        if (first == null || cursor == null) return;
        int length = cursor.length();
        boolean canNav = !trialMode && length > 0;
        first.setEnabled(canNav && cursor.index() > 0);
        prev.setEnabled(canNav && cursor.index() > 0);
        next.setEnabled(canNav && cursor.index() < length);
        last.setEnabled(canNav && cursor.index() < length);
        play.setEnabled(canNav);
        seek.setEnabled(canNav);
        for (Button b : new Button[]{first, prev, next, last}) {
            b.setAlpha(b.isEnabled() ? 1f : 0.4f);
            styleButton(b, false);
        }
        play.setAlpha(play.isEnabled() ? 1f : 0.4f);
        play.setText(playing ? "暂停" : (length > 0 && cursor.index() >= length ? "重播" : "播放"));
        styleButton(play, playing);
        speed.setVisibility(trialMode ? View.GONE : View.VISIBLE);
        undo.setVisibility(trialMode ? View.VISIBLE : View.GONE);
        speed.setText(speedLabel());
        speed.setContentDescription("播放速度 " + speedLabel() + "，点击切换");
        trial.setText(trialMode ? "返回原谱" : "试走");
        trial.setContentDescription(trialMode ? "退出试走，回到原棋谱位置" : "进入试走分支");
        styleButton(trial, trialMode);
        undo.setEnabled(trialMode && cursor.trialDepth() > 0);
        undo.setAlpha(undo.isEnabled() ? 1f : 0.4f);
        boolean analysisActive = analysisLoop != null && analysisLoop.active();
        analysis.setText(analysisActive ? "停止" : "AI分析");
        analysis.setContentDescription(analysisActive ? "停止 AI 分析" : "分析当前局面");
        styleButton(analysis, analysisActive);
        styleButton(follow, followOn);
        follow.setContentDescription(followOn ? "关闭跟随分析" : "开启跟随分析");
        styleButton(flip, false);
        movesScroll.setAlpha(trialMode ? 0.5f : 1f);
    }

    private void styleButton(Button b, boolean active) {
        int fill = active ? studio.accent : (studio.dark ? 0xff274439 : 0xffe2eee7);
        int color = active ? studio.onAccent : studio.jade;
        GradientDrawable shape = studio.shape(fill, 12);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(
                studio.dark ? 0x33ffffff : 0x22000000), shape, null));
        b.setTextColor(color);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setIncludeFontPadding(false);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(4), dp(4), dp(4), dp(4));
        b.setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
    }

    private void seekToActive(int target, boolean fromPlayback, boolean animate) {
        if (!cursor.ok() || trialMode || target < 0 || target > cursor.length()) return;
        int old = cursor.index();
        if (target == old) {
            if (!fromPlayback) stopPlayback();
            return;
        }
        if (!fromPlayback) stopPlayback();
        stopAnalysisForPosition();
        int fr = 0, fc = 0, tr = 0, tc = 0;
        boolean moving = false;
        if (animate && Math.abs(target - old) == 1) {
            ReplayCursor.Step step = target > old
                    ? cursor.steps().get(old) : cursor.steps().get(old - 1);
            if (step.move != null) {
                if (target > old) {
                    fr = step.move.fromRow; fc = step.move.fromCol;
                    tr = step.move.toRow; tc = step.move.toCol;
                } else {
                    fr = step.move.toRow; fc = step.move.toCol;
                    tr = step.move.fromRow; tc = step.move.fromCol;
                }
                moving = true;
            }
        }
        if (!cursor.seek(target)) return;
        showPosition(moving, fr, fc, tr, tc);
        if (followOn && !playing && !scrubbing) scheduleFollowAnalysis();
    }

    private void togglePlayback() {
        if (trialMode || cursor == null || !cursor.ok()) return;
        if (playing) {
            stopPlayback();
            if (followOn) scheduleFollowAnalysis();
            return;
        }
        if (cursor.length() == 0) return;
        cancelScheduledAnalysis();
        if (cursor.index() >= cursor.length()) seekToActive(0, false, false);
        stopAnalysisForPosition();
        cancelScheduledAnalysis();
        playing = true;
        updateButtons();
        ui.post(playTick);
    }

    private void stopPlayback() {
        playing = false;
        ui.removeCallbacks(playTick);
        if (cursor != null) updateButtons();
    }

    private void cycleSpeed() {
        int at = 1;
        for (int i = 0; i < SPEEDS.length; i++) if (SPEEDS[i] == speedMs) at = i;
        speedMs = SPEEDS[(at + 1) % SPEEDS.length];
        Studio.prefs(this).edit().putInt("replaySpeed", speedMs).apply();
        ui.removeCallbacks(playTick);
        if (playing) ui.postDelayed(playTick, speedMs);
        updateButtons();
    }

    private String speedLabel() {
        return speedMs % 1000 == 0 ? (speedMs / 1000) + "秒" : (speedMs / 1000.0) + "秒";
    }

    private void enterTrialMode() {
        if (trialMode) return;
        stopPlayback();
        trialMode = true;
        selectedRow = selectedCol = -1;
        board.setSelection(false, 0, 0);
        updateStatus();
        updateButtons();
    }

    private void exitTrialMode() {
        if (!trialMode) return;
        boolean changed = cursor.trialDepth() > 0;
        if (changed) {
            stopAnalysisForPosition();
            cursor.exitTrial();
            showPosition(false, 0, 0, 0, 0);
        }
        trialMode = false;
        selectedRow = selectedCol = -1;
        board.setSelection(false, 0, 0);
        updateStatus();
        updateButtons();
        if (changed && followOn && !playing && !scrubbing) scheduleFollowAnalysis();
    }

    private void undoLastTrial() {
        if (!trialMode || cursor.trialDepth() == 0) return;
        List<int[]> moves = cursor.trialMoves();
        int[] lastMove = moves.get(moves.size() - 1);
        stopAnalysisForPosition();
        if (cursor.undoTrial()) {
            selectedRow = selectedCol = -1;
            board.setSelection(false, 0, 0);
            showPosition(true, lastMove[2], lastMove[3], lastMove[0], lastMove[1]);
            if (followOn) scheduleFollowAnalysis();
        }
    }

    private void onBoardTapped(int row, int col) {
        if (cursor == null || !cursor.ok()) return;
        if (!trialMode) {
            toast("点“试走”后可在棋盘上推演变化");
            return;
        }
        XiangqiBoard b = cursor.board();
        Piece p = b.get(row, col);
        if (p != null && p.kind() == b.sideToMove()) {
            if (selectedRow == row && selectedCol == col) {
                selectedRow = selectedCol = -1;
                board.setSelection(false, 0, 0);
            } else {
                selectedRow = row; selectedCol = col;
                board.setSelection(true, row, col);
            }
            return;
        }
        if (selectedRow < 0) {
            toast("请先选择行棋方的棋子");
            return;
        }
        int fr = selectedRow, fc = selectedCol;
        selectedRow = selectedCol = -1;
        board.setSelection(false, 0, 0);
        if (!cursor.tryMove(fr, fc, row, col)) {
            toast("走法不合法，请重新选择");
            return;
        }
        stopAnalysisForPosition();
        showPosition(true, fr, fc, row, col);
        if (followOn) scheduleFollowAnalysis();
    }

    private void toggleFlip() {
        board.setFlipped(!board.isFlipped());
    }

    // ---- Navigation helpers -------------------------------------------------------

    private void handleBack() {
        if (fullscreenOn) {
            setReplayFullscreen(false);
        } else if (trialMode) {
            exitTrialMode();
        } else {
            finish();
        }
    }

    private void setReplayFullscreen(boolean on) {
        if (fullscreenOn == on) return;
        fullscreenOn = on;
        listSection.setVisibility(on ? View.GONE : View.VISIBLE);
        int side = on ? 0 : dp(10);
        content.setPadding(side, content.getPaddingTop(), side, content.getPaddingBottom());
        Studio.hideSystemBars(this, on);
        fullscreen.setText(on ? "退出" : "全屏");
        fullscreen.setContentDescription(on ? "退出全屏" : "进入全屏");
        if (fullscreen != null) styleButton(fullscreen, on);
        ViewCompat.requestApplyInsets(root);
        if (ValueAnimator.areAnimatorsEnabled()) {
            board.animate().cancel();
            board.setAlpha(0.78f);
            board.animate().alpha(1f).setDuration(180).start();
        } else board.setAlpha(1f);
    }

    private void showCursorError() {
        statusView.setText(cursor.message() == null ? "无法打开这份棋谱" : cursor.message());
        statusView.setTextColor(studio.accent);
        board.setVisibility(View.GONE);
        listSection.setVisibility(View.GONE);
        counterView.setVisibility(View.GONE);
        seek.setVisibility(View.GONE);
        findViewById(R.id.replay_transport).setVisibility(View.GONE);
        findViewById(R.id.replay_tools).setVisibility(View.GONE);
        analysisView.setText("棋谱未打开，原棋局未改动。");
        noticeView.setVisibility(View.GONE);
    }

    // ---- Analysis -----------------------------------------------------------------

    private void toggleFollow() {
        followOn = !followOn;
        updateButtons();
        if (followOn) {
            if (!playing && !scrubbing) scheduleFollowAnalysis();
        } else {
            cancelScheduledAnalysis();
        }
    }

    private void onAnalysisButton() {
        if (analysisLoop != null && analysisLoop.active()) {
            stopPlayback();
            stopAnalysisForPosition();
            return;
        }
        stopPlayback();
        cancelScheduledAnalysis();
        if (analysisLoop != null) {
            stopAnalysisForPosition();
        }
        beginAnalysis();
    }

    private void scheduleFollowAnalysis() {
        if (!followOn || playing || scrubbing || !foreground || cursor == null || !cursor.ok()) return;
        if (analysisLoop != null && analysisLoop.active()) return;
        cancelScheduledAnalysis();
        scheduledAnalysis = this::runScheduledAnalysis;
        ui.postDelayed(scheduledAnalysis, 220);
    }

    private void runScheduledAnalysis() {
        scheduledAnalysis = null;
        if (!followOn || playing || scrubbing || !foreground) return;
        beginAnalysis();
    }

    private void cancelScheduledAnalysis() {
        if (scheduledAnalysis != null) {
            ui.removeCallbacks(scheduledAnalysis);
            scheduledAnalysis = null;
        }
    }

    private void beginAnalysis() {
        if (!foreground || cursor == null || !cursor.ok()) return;
        if (analysisLoop != null && analysisLoop.active()) return;
        final String atFen = cursor.fen();
        Runnable launch = () -> {
            if (!foreground || cursor == null || !cursor.ok() || !atFen.equals(cursor.fen())) return;
            startAnalysisLoop(atFen);
        };
        if (engine != null) {
            if (!engine.isAvailable()) {
                analysisView.setText("AI分析：" + (engine.unavailableReason() == null ? "引擎不可用" : engine.unavailableReason()));
                updateButtons();
                return;
            }
            launch.run();
            return;
        }
        pendingAnalysisAction = launch;
        analysisView.setText("AI分析：正在准备引擎…");
        updateButtons();
        if (!engineLoading) prepareEngine();
    }

    private void prepareEngine() {
        if (engineLoading) return;
        engineLoading = true;
        final int generation = ++engineGeneration;
        final Context app = getApplicationContext();
        io.execute(() -> {
            String problem;
            EngineBridge ready = null;
            try {
                problem = new EngineAssets(app).install(null);
                if (problem == null) ready = EngineInstaller.create(app, BoardKind.XIANGQI);
            } catch (RuntimeException bad) {
                problem = bad.getMessage() == null ? "引擎准备异常" : bad.getMessage();
            }
            final String failure = problem;
            final EngineBridge bridge = ready;
            ui.post(() -> {
                if (generation != engineGeneration || isDestroyed() || isFinishing()) {
                    if (bridge instanceof AbstractEngineBridge) ((AbstractEngineBridge) bridge).shutdown();
                    return;
                }
                engineLoading = false;
                if (failure != null) {
                    pendingAnalysisAction = null;
                    analysisView.setText("AI分析：引擎数据准备失败：" + failure);
                    updateButtons();
                    return;
                }
                engine = bridge;
                if (bridge == null || !bridge.isAvailable()) {
                    pendingAnalysisAction = null;
                    analysisView.setText("AI分析：" + (bridge == null ? "引擎创建失败" : bridge.unavailableReason()));
                    updateButtons();
                    return;
                }
                Runnable action = pendingAnalysisAction;
                pendingAnalysisAction = null;
                if (action != null && foreground) action.run();
                else updateButtons();
            });
        });
    }

    private void startAnalysisLoop(String atFen) {
        PracticeGame game;
        try {
            game = new PracticeGame(atFen);
        } catch (RuntimeException bad) {
            analysisView.setText("AI分析：" + (bad.getMessage() == null ? "当前局面无法分析" : bad.getMessage()));
            return;
        }
        final PracticeLoop[] holder = new PracticeLoop[1];
        final int token = ++analysisToken;
        PracticeLoop created = new PracticeLoop(game, engine, settings,
                ui::post, r -> ui.postDelayed(r, 650),
                (message, detail) -> {
                    if (token != analysisToken || cursor == null || !atFen.equals(cursor.fen())
                            || isDestroyed() || isFinishing()) return;
                    StringBuilder text = new StringBuilder("AI分析：").append(message == null ? "" : message);
                    if (detail != null && !detail.isEmpty()) text.append('\n').append(detail);
                    analysisView.setText(text);
                    if (holder[0] != null && message != null && message.startsWith("分析完成")) {
                        analysisArrow = arrowFor(holder[0].lastMove());
                    }
                    updateArrows();
                    updateButtons();
                });
        holder[0] = created;
        analysisLoop = created;
        analysisArrow = null;
        updateArrows();
        try {
            created.start(PracticeLoop.Mode.ANALYZE, PracticeGame.Policy.BALANCED);
        } catch (RuntimeException bad) {
            analysisLoop = null;
            analysisView.setText("AI分析：" + (bad.getMessage() == null ? "分析启动失败" : bad.getMessage()));
        }
        updateButtons();
    }

    private BoardArrow arrowFor(String protocolMove) {
        int[] step = PickText.parse(BoardKind.XIANGQI, protocolMove, 10, 9);
        if (step == null) return null;
        return new BoardArrow(step[0], step[1], step[2], step[3], "AI", COLOR_AI_ARROW);
    }

    private void stopAnalysisForPosition() {
        analysisToken++;
        cancelScheduledAnalysis();
        pendingAnalysisAction = null;
        if (analysisLoop != null) {
            analysisLoop.pause();
            analysisLoop = null;
        }
        analysisArrow = null;
        if (analysisView != null) analysisView.setText("AI分析：未开始");
        updateArrows();
        updateButtons();
    }

    private void releaseEngine() {
        engineGeneration++;
        analysisToken++;
        pendingAnalysisAction = null;
        cancelScheduledAnalysis();
        if (analysisLoop != null) {
            analysisLoop.pause();
            analysisLoop = null;
        }
        if (engine instanceof AbstractEngineBridge) ((AbstractEngineBridge) engine).shutdown();
        engine = null;
        engineLoading = false;
        analysisArrow = null;
    }

    // ---- Lifecycle ----------------------------------------------------------------

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        if (fullscreenOn) Studio.hideSystemBars(this, true);
        applyTheme();
        if (followOn) scheduleFollowAnalysis();
    }

    @Override protected void onPause() {
        foreground = false;
        scrubbing = false;
        stopPlayback();
        stopAnalysisForPosition();
        selectedRow = selectedCol = -1;
        if (board != null) board.cancelMoveAnimation();
        if (board != null) board.setSelection(false, 0, 0);
        super.onPause();
    }

    @Override protected void onStop() {
        releaseEngine();
        super.onStop();
    }

    @Override protected void onDestroy() {
        releaseEngine();
        ui.removeCallbacksAndMessages(null);
        io.shutdownNow();
        super.onDestroy();
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus && fullscreenOn) Studio.hideSystemBars(this, true);
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (fullscreenOn) Studio.hideSystemBars(this, true);
        getWindow().getDecorView().requestApplyInsets();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("replayIndex", cursor == null ? 0 : cursor.index());
        state.putInt("replaySpeed", speedMs);
        state.putBoolean("replayFollow", followOn);
        state.putBoolean("replayFullscreen", fullscreenOn);
        state.putBoolean("replayFlipped", board != null && board.isFlipped());
    }

    private boolean contains(int[] values, int value) {
        for (int v : values) if (v == value) return true;
        return false;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
