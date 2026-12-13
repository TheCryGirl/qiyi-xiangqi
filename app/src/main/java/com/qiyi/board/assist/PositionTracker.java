package com.qiyi.board.assist;

import com.qiyi.board.model.Fen;
import com.qiyi.board.model.Piece;
import com.qiyi.board.practice.PracticeGame;
import com.qiyi.board.vision.BoardReader;

/** 连续练习只记录两帧确认的实走，不以引擎建议代替实际着法。 */
public final class PositionTracker {
    public enum State { UNSTABLE, MY_TURN, WAITING, PAUSED }

    private Piece.Kind turn, player;
    private PracticeGame game;
    private String previous, confirmed;
    private boolean blackBottom, lost;
    private float[] anchor;
    private String reason;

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
        previous = confirmed = null;
        anchor = null;
        lost = false;
        reason = "";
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

        try {
            if (game == null) {
                game = new PracticeGame(Fen.encode(BoardReader.position(cells, blackBottom, turn)));
                if (player == null) player = blackBottom ? Piece.Kind.BLACK : Piece.Kind.RED;
            } else {
                Piece.Kind next = turn == Piece.Kind.RED ? Piece.Kind.BLACK : Piece.Kind.RED;
                String fen = Fen.encode(BoardReader.position(cells, blackBottom, next));
                String move = game.singleStepTo(fen);
                if (move == null || !game.play(move)) {
                    return pause("局面与当前行棋方的合法一步不符，请重新同步");
                }
                turn = next;
            }
        } catch (IllegalArgumentException invalid) {
            return pause("局面无法确认：" + invalid.getMessage());
        }
        confirmed = cells;
        return turnState();
    }

    void discardPartial() { previous = null; lost = false; }

    /** No board has been acquired yet (e.g. switching away from the consent screen). */
    void awaitingFirstBoard() {
        if (game == null) { previous = null; lost = false; }
    }

    public State missing() {
        if (!reason.isEmpty()) return State.PAUSED;
        previous = null;
        if (lost) return pause("连续未识别到棋盘，请重新同步");
        lost = true;
        return State.UNSTABLE;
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
