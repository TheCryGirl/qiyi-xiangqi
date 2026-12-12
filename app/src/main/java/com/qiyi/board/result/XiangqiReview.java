package com.qiyi.board.result;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.ChineseNotation;
import com.qiyi.board.model.Piece;
import com.qiyi.board.model.XiangqiBoard;
import com.qiyi.board.model.XiangqiRules;

import java.util.List;

/** 同一轮 Pikafish 输出的摘要和前三条变化；完整协议详情仍由 PickText 提供。 */
public final class XiangqiReview {
    public final String move, depth, score, continuation, ranks;

    public static XiangqiReview of(XiangqiBoard board, SearchPick pick, PickText.State state) {
        return new XiangqiReview(board, pick, state, true);
    }

    /** Daily play only needs the current line, not the hidden alternatives. */
    public static XiangqiReview summary(XiangqiBoard board, SearchPick pick, PickText.State state) {
        return new XiangqiReview(board, pick, state, false);
    }

    private XiangqiReview(XiangqiBoard board, SearchPick pick, PickText.State state, boolean expanded) {
        String primary = PickText.primaryMove(pick, state);
        move = notation(board, primary);
        boolean matched = primary != null && primary.equals(pick.firstPvMove());
        depth = matched && pick.firstDepth() != EngineResult.UNKNOWN ? String.valueOf(pick.firstDepth()) : "—";
        score = matched ? scoreOf(pick.candidate(1)) : "—";
        if (!expanded) {
            String next = matched ? variation(board, pick.candidate(1).principalVariation()) : "";
            continuation = next.isEmpty() ? "—" : next;
            ranks = "";
            return;
        }
        String tail = "—";
        StringBuilder lines = new StringBuilder();
        int count = 0;
        for (int index : pick.indices()) {
            String raw = pick.moveOf(index);
            if (raw == null || pick.finalWasNoLegalMove()) continue;
            EngineResult info = pick.candidate(index);
            List<String> pv = info.principalVariation();
            boolean aligned = !pv.isEmpty() && raw.equals(pv.get(0));
            String next = aligned ? variation(board, pv) : "";
            if (index == 1 && matched && !next.isEmpty()) tail = next;
            if (lines.length() > 0) lines.append('\n');
            lines.append(index).append("  ").append(notation(board, raw));
            if (!next.isEmpty()) lines.append("  ").append(next);
            lines.append("    ").append(aligned ? scoreOf(info) : "—");
            if (++count == 3) break;
        }
        ranks = lines.toString();
        continuation = tail;
    }

    private static String scoreOf(EngineResult info) {
        return info.scoreText().replace("（行棋方视角）", "");
    }

    private static String notation(XiangqiBoard board, String raw) {
        int[] m = PickText.parse(BoardKind.XIANGQI, raw, board.rows(), board.cols());
        if (m == null) return "—";
        String text = ChineseNotation.toNotation(board, m[0], m[1], m[2], m[3]);
        return text == null ? raw : text;
    }

    /** 逐着推进独立快照，不能拿根局面翻译后续着法。 */
    private static String variation(XiangqiBoard root, List<String> pv) {
        if (pv.size() < 2) return "";
        Piece[][] cells = new Piece[root.rows()][root.cols()];
        for (int r = 0; r < root.rows(); r++) {
            for (int c = 0; c < root.cols(); c++) cells[r][c] = root.get(r, c);
        }
        XiangqiBoard copy = new XiangqiBoard();
        copy.replacePosition(cells, root.sideToMove());
        StringBuilder tail = new StringBuilder();
        for (int i = 0; i < Math.min(3, pv.size()); i++) {
            // 直接走协议坐标，避免把中文着法反向解析成另一方的同名棋子。
            int[] m = PickText.parse(BoardKind.XIANGQI, pv.get(i), copy.rows(), copy.cols());
            if (m == null) break;
            Piece piece = copy.get(m[0], m[1]);
            if (piece == null || piece.kind() != copy.sideToMove()
                    || !XiangqiRules.isValidMove(copy, m[0], m[1], m[2], m[3])) break;
            if (i > 1) tail.append("  ");
            if (i > 0) tail.append(notation(copy, pv.get(i)));
            if (i == 2 || i + 1 == pv.size()) break;
            copy.set(m[0], m[1], null);
            copy.set(m[2], m[3], piece);
            copy.setSideToMove(piece.kind() == Piece.Kind.RED ? Piece.Kind.BLACK : Piece.Kind.RED);
        }
        return tail.toString();
    }
}
