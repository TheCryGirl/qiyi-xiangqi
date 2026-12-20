package com.qiyi.board.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Read-only view of a notation record for the replay player.
 *
 * <p>Keep the FEN at each validated step so backward seeks during a drag cost the same
 * as forward seeks. The private board's undo stack only contains the trial branch.
 */
public final class ReplayCursor {
    /** One recorded step, including a side-swap event. */
    public static final class Step {
        /** 1-based position in the full record (side-swap events count as a step). */
        public final int index;
        public final String token;
        public final boolean sideSwap;
        /** Side to move before the step; null for a side-swap event. */
        public final Piece.Kind mover;
        /** The movable step, or null for a side-swap event. */
        public final ChineseNotation.Move move;
        private final String fenAfter;

        private Step(int index, String token, boolean sideSwap,
                     Piece.Kind mover, ChineseNotation.Move move, String fenAfter) {
            this.index = index;
            this.token = token;
            this.sideSwap = sideSwap;
            this.mover = mover;
            this.move = move;
            this.fenAfter = fenAfter;
        }
    }

    /** A red move and its black reply, a lone move, or a side-swap event. */
    public static final class Row {
        public final Step red, black, swap;

        private Row(Step red, Step black, Step swap) {
            this.red = red;
            this.black = black;
            this.swap = swap;
        }
    }

    private final List<String> tokens;
    private final List<Step> steps;
    private final String rootFen;
    private final boolean standardRoot;
    private final boolean hasSideSwap;
    private final XiangqiBoard board = new XiangqiBoard();
    private final List<int[]> trials = new ArrayList<>();
    private int index;
    private boolean ok;
    private int failedIndex;
    private String failedToken;
    private String message;

    private ReplayCursor(List<String> tokens, String rootFen, boolean standardRoot,
                         List<Step> steps, boolean ok, int failedIndex, String failedToken,
                         String message, boolean hasSideSwap) {
        this.tokens = Collections.unmodifiableList(new ArrayList<>(tokens));
        this.rootFen = rootFen;
        this.standardRoot = standardRoot;
        this.steps = Collections.unmodifiableList(new ArrayList<>(steps));
        this.ok = ok;
        this.failedIndex = failedIndex;
        this.failedToken = failedToken;
        this.message = message;
        this.hasSideSwap = hasSideSwap;
        Fen.decodeInto(rootFen, board);
        board.clearHistory();
    }

    /** Replay a complete record from the standard initial position. */
    public static ReplayCursor openStandard(List<String> tokens, boolean allowSideChanges) {
        List<String> copy = copyTokens(tokens);
        XiangqiBoard probe = new XiangqiBoard();
        probe.setupInitialPosition();
        probe.clearHistory();
        return build(copy, Fen.initialFen(), true, probe, allowSideChanges);
    }

    /** Continue a record from a copy of the current position. */
    public static ReplayCursor openFrom(XiangqiBoard start, List<String> tokens,
                                        boolean allowSideChanges) {
        List<String> copy = copyTokens(tokens);
        if (start == null) {
            return new ReplayCursor(copy, Fen.initialFen(), false, Collections.emptyList(),
                    false, 0, null, "没有可用的起始局面", false);
        }
        String root = Fen.encode(start);
        XiangqiBoard probe = new XiangqiBoard();
        Fen.decodeInto(root, probe);
        probe.clearHistory();
        return build(copy, root, false, probe, allowSideChanges);
    }

    /** An unusable-start error that can still be shown by the player screen. */
    public static ReplayCursor invalid(String message) {
        return new ReplayCursor(Collections.emptyList(), Fen.initialFen(), false,
                Collections.emptyList(), false, 0, null,
                message == null ? "无法打开这份棋谱" : message, false);
    }

    private static List<String> copyTokens(List<String> tokens) {
        return tokens == null ? new ArrayList<>() : new ArrayList<>(tokens);
    }

    private static ReplayCursor build(List<String> tokens, String rootFen, boolean standardRoot,
                                      XiangqiBoard probe, boolean allowSideChanges) {
        List<Step> steps = new ArrayList<>();
        boolean swaps = false;
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            int at = i + 1;
            if (token == null) {
                return new ReplayCursor(tokens, rootFen, standardRoot, steps, false, at, null,
                        "第 " + at + " 手为空", swaps);
            }
            boolean swap = ChineseNotation.isSideSwap(token);
            if (swap && !allowSideChanges) {
                return new ReplayCursor(tokens, rootFen, standardRoot, steps, false, at, token,
                        "第 " + at + " 手「" + token + "」是换边事件；这里需要连续着法", swaps);
            }
            Piece.Kind before = probe.sideToMove();
            ChineseNotation.Result one = ChineseNotation.apply(probe, token);
            if (!one.ok) {
                String reason = one.message == null ? "走法不合法" : one.message;
                return new ReplayCursor(tokens, rootFen, standardRoot, steps, false, at, token,
                        "第 " + at + " 手「" + token + "」失败：" + reason, swaps);
            }
            boolean appliedSwap = one.move == null;
            swaps |= appliedSwap;
            steps.add(new Step(at, token, appliedSwap,
                    appliedSwap ? null : before, one.move, Fen.encode(probe)));
            probe.clearHistory();
        }
        return new ReplayCursor(tokens, rootFen, standardRoot, steps, true, 0, null, null, swaps);
    }

    public boolean ok() { return ok; }
    public String message() { return message; }
    public int failedIndex() { return failedIndex; }
    public String failedToken() { return failedToken; }
    public List<String> tokens() { return tokens; }
    public List<Step> steps() { return steps; }
    /** Never put a red move to the left of a black move that preceded it. */
    public List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            if (step.sideSwap) {
                rows.add(new Row(null, null, step));
            } else if (step.mover == Piece.Kind.BLACK) {
                rows.add(new Row(null, step, null));
            } else {
                Step reply = i + 1 < steps.size() && steps.get(i + 1).mover == Piece.Kind.BLACK
                        ? steps.get(++i) : null;
                rows.add(new Row(step, reply, null));
            }
        }
        return rows;
    }
    public String rootFen() { return rootFen; }
    public boolean standardRoot() { return standardRoot; }
    public boolean hasSideSwap() { return hasSideSwap; }
    public int index() { return index; }
    public int length() { return ok ? tokens.size() : 0; }
    public XiangqiBoard board() { return board; }
    public String fen() { return Fen.encode(board); }
    public boolean inTrial() { return !trials.isEmpty(); }
    public int trialDepth() { return trials.size(); }
    public int[] lastTrialMove() {
        return trials.isEmpty() ? null : trials.get(trials.size() - 1).clone();
    }
    public List<int[]> trialMoves() {
        List<int[]> copy = new ArrayList<>();
        for (int[] m : trials) copy.add(m.clone());
        return copy;
    }
    public Step currentStep() { return index > 0 && index <= steps.size() ? steps.get(index - 1) : null; }
    public ChineseNotation.Move currentMove() {
        Step step = currentStep();
        return step == null ? null : step.move;
    }
    public String currentToken() {
        return index > 0 && index <= tokens.size() ? tokens.get(index - 1) : null;
    }

    /** Jump to a recorded step. Trial moves are discarded; the record is never changed. */
    public boolean seek(int target) {
        if (!ok || target < 0 || target > tokens.size()) return false;
        if (target == index && !inTrial()) return true;
        Fen.decodeInto(target == 0 ? rootFen : steps.get(target - 1).fenAfter, board);
        board.clearHistory();
        trials.clear();
        index = target;
        return true;
    }

    /** Try a legal move on the current copy. It never changes the source record. */
    public boolean tryMove(int fromRow, int fromCol, int toRow, int toCol) {
        if (!ok || !applyTrial(board, fromRow, fromCol, toRow, toCol)) return false;
        trials.add(new int[]{fromRow, fromCol, toRow, toCol});
        return true;
    }

    /** Each trial move has a merged undo entry (source, destination and turn). */
    public boolean undoTrial() {
        if (trials.isEmpty()) return false;
        board.undo();
        trials.remove(trials.size() - 1);
        return true;
    }

    /** Discard the trial branch and return to the exact recorded step. */
    public void exitTrial() {
        seek(index);
    }

    /** Two square numbers (0..89) per move for Android instance state. */
    public byte[] saveTrial() {
        byte[] data = new byte[trials.size() * 2];
        int i = 0;
        for (int[] move : trials) {
            data[i++] = (byte) (move[0] * board.cols() + move[1]);
            data[i++] = (byte) (move[2] * board.cols() + move[3]);
        }
        return data;
    }

    /** Replay only a complete, legal branch at the restored index. Roll back on error. */
    public boolean restoreTrial(byte[] data) {
        if (!ok || inTrial() || data == null || data.length % 2 != 0) return false;
        int cols = board.cols();
        for (int i = 0; i < data.length; i += 2) {
            int from = data[i], to = data[i + 1];
            if (!tryMove(from / cols, from % cols, to / cols, to % cols)) {
                exitTrial();
                return false;
            }
        }
        return true;
    }

    private static boolean applyTrial(XiangqiBoard target, int fromRow, int fromCol,
                                      int toRow, int toCol) {
        if (!XiangqiRules.isValidMove(target, fromRow, fromCol, toRow, toCol)) return false;
        Piece piece = target.get(fromRow, fromCol);
        if (piece.kind() != target.sideToMove()) return false;
        Piece.Kind side = target.sideToMove();
        target.set(fromRow, fromCol, null);
        target.set(toRow, toCol, piece);
        target.setSideToMove(side == Piece.Kind.RED ? Piece.Kind.BLACK : Piece.Kind.RED);
        target.mergeLastChanges(3);
        return true;
    }
}
