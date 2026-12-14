package com.qiyi.board.assist;

import com.qiyi.board.model.Fen;
import com.qiyi.board.model.Piece;
import com.qiyi.board.practice.PracticeGame;
import com.qiyi.board.vision.BoardReader;

/** 连续练习只记录两帧确认的实走，不以引擎建议代替实际着法。 */
public final class PositionTracker {
    public enum State { UNSTABLE, MY_TURN, WAITING, PAUSED }

    /** 实时层容错观察结果：状态、连续异常帧数、可读原因与是否属于“未识别到棋盘”。 */
    public static final class Observation {
        public final State state;
        public final int anomalies;
        public final String detail;
        public final boolean missing;

        Observation(State state, int anomalies, String detail, boolean missing) {
            this.state = state;
            this.anomalies = anomalies;
            this.detail = detail;
            this.missing = missing;
        }
    }

    /** 提交/建局失败：完整说明进 detail，短原因进超限诊断，不靠标点截断。 */
    private static final class Failure {
        final String reason;
        final String cause;

        Failure(String reason, String cause) {
            this.reason = reason;
            this.cause = cause;
        }
    }

    static final int MAX_ANOMALIES = 8;
    private static final String MOVE_MISMATCH = "局面与当前行棋方的唯一合法一步不符";
    private static final String CANNOT_CONFIRM = "局面无法确认";
    private static final String SUSPECT = "画面短暂不一致";

    private Piece.Kind turn, player;
    private PracticeGame game;
    private String previous, confirmed, lockedCandidate;
    private int stableFrames, consecutive;
    private boolean recoverable;
    private Piece.Kind lockedClock;
    private boolean blackBottom, lost;
    private float[] anchor;
    private String reason;
    private int anomalies;

    public PositionTracker(Piece.Kind initialTurn, Piece.Kind player) {
        reset(initialTurn, player);
    }

    /** 重新同步从指定行棋方开始；未指定己方时，以首次确认的下方为准。 */
    public void reset(Piece.Kind initialTurn, Piece.Kind player) {
        if (initialTurn == null || initialTurn == Piece.Kind.WHITE || player == Piece.Kind.WHITE) {
            throw new IllegalArgumentException("请指定象棋红方或黑方行棋");
        }
        turn = initialTurn;
        this.player = player;
        game = null;
        previous = confirmed = lockedCandidate = null;
        stableFrames = consecutive = 0;
        recoverable = false;
        anchor = null;
        lost = false;
        reason = "";
        anomalies = 0;
    }

    /** cells 按屏幕顺序排列，corners 为棋盘左上、右下交叉点的 x、y。 */
    public State accept(String cells, boolean blackBottom, float[] corners) {
        if (!reason.isEmpty()) return State.PAUSED;
        if (cells == null || cells.length() != 90 || !validCorners(corners)) return missing();
        lost = false;
        if (game != null) {
            if (this.blackBottom != blackBottom) return pause("棋盘方向已翻转，请重新同步");
            if (moved(corners)) return pause("棋盘位置变化过大，请重新同步");
        }
        if (!cells.equals(previous) || (game == null && (this.blackBottom != blackBottom || moved(corners)))) {
            previous = cells;
            if (game == null) {
                this.blackBottom = blackBottom;
                anchor = corners.clone();
            }
            return State.UNSTABLE;
        }
        if (cells.equals(confirmed)) return turnState();

        Failure failure = game == null ? buildGame(cells, blackBottom) : submit(cells, blackBottom);
        if (failure != null) return pause(failure.reason + "，请重新同步");
        confirmed = cells;
        return turnState();
    }

    void discardPartial() { previous = null; lockedCandidate = null; stableFrames=consecutive=0; lost = false; anomalies = 0; }
    boolean recovering() { return recoverable; }
    boolean needsTurn() { return recoverable && stableFrames>=5; }

    /** No board has been acquired yet (e.g. switching away from the consent screen). */
    void awaitingFirstBoard() {
        if (game == null) { previous = null; lost = false; anomalies = 0; }
    }

    public State missing() {
        if (!reason.isEmpty()) return State.PAUSED;
        previous = null;
        if (lost) return pause("连续未识别到棋盘，请重新同步");
        lost = true;
        return State.UNSTABLE;
    }

    /**
     * 实时层容错观察：方向或位置突变立即暂停；短暂不一致、暂时失焦与移动动画帧只累计异常，
     * 保留已确认历史。重新核对到原盘或两帧一致的唯一合法一步才提交，从不猜测漏步，
     * 也绝不在未确认局面上搜索。连续 {@value #MAX_ANOMALIES} 帧异常后暂停，并带上最后一帧的短原因。
     */
    public Observation observe(String cells, boolean blackBottom, float[] corners) {
        return observe(cells,blackBottom,corners,null,false);
    }

    Observation observe(String cells, boolean blackBottom, float[] corners, Piece.Kind clock, boolean live) {
        if (!reason.isEmpty()) {
            if (!recoverable) return new Observation(State.PAUSED, anomalies, reason, false);
            if (cells == null || cells.length() != 90 || !validCorners(corners)) return observeMissing();
            if (this.blackBottom != blackBottom || moved(corners)) {
                recoverable = false;
                return stop("棋盘方向或位置变化过大，请重新同步", false);
            }
            if (!cells.equals(lockedCandidate) || lockedClock!=clock) {
                lockedCandidate=cells; lockedClock=clock; stableFrames=0;
            }
            if (++stableFrames == 3) return tryResync(cells,blackBottom,clock,live);
            return new Observation(State.PAUSED, anomalies, reason, false);
        }
        if (cells == null || cells.length() != 90 || !validCorners(corners)) return lost(null);
        if (game != null) {
            if (this.blackBottom != blackBottom) return stop("棋盘方向已翻转，请重新同步", false);
            if (moved(corners)) return stop("棋盘位置变化过大，请重新同步", false);
        }
        if (game == null) return firstBoard(cells, blackBottom, corners);
        // 暂停/失焦后必须先用新的一帧重新配对，不能拿暂停前的候选直接复用。
        if (!cells.equals(previous)) {
            previous = cells;
            consecutive = 1;
            lost = false;
            if (cells.equals(confirmed)) {
                // 回到已确认原盘：清零异常，但仍要下一帧确认后才恢复显示。
                anomalies = 0;
                return new Observation(State.UNSTABLE, 0, "已重新核对到原盘，等待下一帧确认。", false);
            }
            // 首帧就是可核实的合法后继时只记候选，不凭一帧提交，也不误触上限。
            if (anomalies + 1 >= MAX_ANOMALIES && stepPossible(cells, blackBottom)) {
                anomalies = 0;
                return new Observation(State.UNSTABLE, 0, "已核对到合法着法，等待下一帧确认。", false);
            }
            return anomaly(SUSPECT, "画面短暂不一致，等待再次核对", false);
        }
        if (cells.equals(confirmed)) {
            lost = false;
            anomalies = 0;
            return new Observation(turnState(), 0, "", false);
        }
        Failure failure = clock==turn ? new Failure("正在核对行棋方",MOVE_MISMATCH) : submit(cells, blackBottom);
        if (failure != null) {
            // A fast response may hide the intermediate board. Never search each animation frame.
            if (++consecutive != 3 || (clock!=null && clock!=turn) || !recoverPair(cells))
                return anomaly(failure.reason, failure.cause, false);
        }
        confirmed = cells;
        previous = cells;
        lost = false;
        anomalies = 0;
        return new Observation(turnState(), 0, "", false);
    }

    /** 短暂失焦、切后台或缺帧：只累计异常，恢复原盘或唯一合法一步后自动继续。 */
    public Observation observeMissing() { return observeMissing(null); }

    /** problem 为视觉层给出的具体原因，如“未定位到棋盘”“方向不确定，共 3 格”。 */
    public Observation observeMissing(String problem) {
        lockedCandidate=null; stableFrames=0;
        if (!reason.isEmpty()) return new Observation(State.PAUSED, anomalies, reason, false);
        return lost(problem);
    }

    private Observation firstBoard(String cells, boolean blackBottom, float[] corners) {
        if (!cells.equals(previous) || this.blackBottom != blackBottom || moved(corners)) {
            previous = cells;
            this.blackBottom = blackBottom;
            anchor = corners.clone();
            return new Observation(State.UNSTABLE, anomalies, "正在确认开局，请保持棋盘完整可见。", false);
        }
        Failure failure = buildGame(cells, blackBottom);
        if (failure != null) return anomaly(failure.reason, failure.cause, false);
        confirmed = cells;
        anomalies = 0;
        return new Observation(turnState(), 0, "", false);
    }

    private Observation lost(String problem) {
        previous = null;
        lost = game != null;
        String base = game == null ? "等待识别到完整棋盘" : "暂时未识别到棋盘";
        String note = problem == null || problem.trim().isEmpty() ? "" : "（" + problem.trim() + "）";
        if (game == null) {
            return new Observation(State.UNSTABLE, anomalies, base + note + "。", true);
        }
        return anomaly(base + note + "。已保留已确认局面，恢复后自动继续。",
                base + note, true);
    }

    /** 两帧确认后提交唯一合法一步；成功返回 null。严格与容错路径共用。 */
    private Failure submit(String cells, boolean blackBottom) {
        Piece.Kind next = turn == Piece.Kind.RED ? Piece.Kind.BLACK : Piece.Kind.RED;
        try {
            String fen = Fen.encode(BoardReader.position(cells, blackBottom, next));
            String move = game.singleStepTo(fen);
            if (move == null || !game.play(move)) {
                return new Failure(MOVE_MISMATCH, "不是当前行棋方的唯一合法一步");
            }
            turn = next;
            return null;
        } catch (IllegalArgumentException invalid) {
            return new Failure(CANNOT_CONFIRM + "：" + invalid.getMessage(), invalid.getMessage());
        }
    }

    /** 由首帧建立对局；成功返回 null。严格与容错路径共用。 */
    private Failure buildGame(String cells, boolean blackBottom) {
        try {
            game = new PracticeGame(Fen.encode(BoardReader.position(cells, blackBottom, turn)));
            if (player == null) player = blackBottom ? Piece.Kind.BLACK : Piece.Kind.RED;
            return null;
        } catch (IllegalArgumentException invalid) {
            return new Failure(CANNOT_CONFIRM + "：" + invalid.getMessage(), invalid.getMessage());
        }
    }

    /** 三张新帧相同后再核实：原盘、合法一步或唯一的连续两手。 */
    private Observation tryResync(String cells, boolean blackBottom, Piece.Kind clock, boolean live) {
        boolean verified;
        if (cells.equals(confirmed)) verified=clock==null || clock==turn;
        else if (live && clock==null) verified=false;
        else if (clock==turn) verified=recoverPair(cells);
        else verified=submit(cells,blackBottom)==null || (clock==null && recoverPair(cells));
        if (!verified) {
            return new Observation(State.PAUSED,anomalies,reason,false);
        }
        recoverable=false; reason=""; discardPartial(); previous=confirmed=cells;
        return new Observation(turnState(),0,"已自动同步",false);
    }

    private boolean recoverPair(String cells) {
        try { return game.recoverPair(Fen.encode(BoardReader.position(cells,blackBottom,turn))); }
        catch (IllegalArgumentException invalid) { return false; }
    }

    /** 只读核对：该帧是否是当前行棋方可核实的一步，不落子、不改历史。 */
    private boolean stepPossible(String cells, boolean blackBottom) {
        Piece.Kind next = turn == Piece.Kind.RED ? Piece.Kind.BLACK : Piece.Kind.RED;
        try {
            return game.singleStepTo(Fen.encode(BoardReader.position(cells, blackBottom, next))) != null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private Observation anomaly(String detail, String cause, boolean missing) {
        anomalies++;
        if (anomalies >= MAX_ANOMALIES) {
            recoverable=game!=null;
            lockedCandidate=null;stableFrames=0;
            return stop("连续 " + MAX_ANOMALIES + " 帧异常（" + cause + "），请重新同步", missing);
        }
        return new Observation(State.UNSTABLE, anomalies, detail, missing);
    }

    private Observation stop(String message, boolean missing) {
        reason = message;
        return new Observation(State.PAUSED, anomalies, message, missing);
    }

    /** 尚未确认时为 null；调用方只读取历史或请求建议，走子由追踪器统一提交。 */
    public PracticeGame game() { return game; }
    public String reason() { return reason; }

    private State pause(String message) {
        reason = message;
        return State.PAUSED;
    }

    private State turnState() {
        return turn == player ? State.MY_TURN : State.WAITING;
    }

    private static boolean validCorners(float[] corners) {
        return corners != null && corners.length == 4 && corners[0] >= 0 && corners[1] >= 0
                && Float.isFinite(corners[2]) && Float.isFinite(corners[3])
                && corners[2] > corners[0] && corners[3] > corners[1];
    }

    // 相对首次定位而非上一帧比较，避免小幅漂移累积。任一轴超过三分之一格即失配。
    private boolean moved(float[] corners) {
        float dx = (anchor[2] - anchor[0]) / 8f / 3f;
        float dy = (anchor[3] - anchor[1]) / 9f / 3f;
        return Math.abs(corners[0] - anchor[0]) > dx || Math.abs(corners[2] - anchor[2]) > dx
                || Math.abs(corners[1] - anchor[1]) > dy || Math.abs(corners[3] - anchor[3]) > dy;
    }
}
