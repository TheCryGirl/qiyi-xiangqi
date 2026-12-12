package com.qiyi.board.model;

import java.util.List;

/** Never rebuild undo from an unverified transcript or a position-only archive. */
public final class RecordArchive {
    private RecordArchive() {}

    public static boolean matchesStandard(XiangqiBoard board, List<String> log) {
        // Bound work during startup. Longer records are preserved as text, not discarded.
        if (log.isEmpty() || log.size() > 512) return false;
        for (String token : log) if (token == null || token.length() > 32) return false;
        XiangqiBoard copy = new XiangqiBoard();
        copy.setupInitialPosition();
        for (String token : log) {
            if (!ChineseNotation.apply(copy, token).ok) return false;
        }
        return Fen.encode(copy).equals(Fen.encode(board));
    }

    public static boolean restoreHistory(XiangqiBoard board, List<String> log) {
        if (!matchesStandard(board, log)) return false;
        board.setupInitialPosition();
        board.clearHistory();
        for (String token : log) ChineseNotation.apply(board, token);
        return true;
    }
}
