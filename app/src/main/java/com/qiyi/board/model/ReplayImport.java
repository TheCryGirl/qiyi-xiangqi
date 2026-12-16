package com.qiyi.board.model;

import java.util.Collections;
import java.util.List;

/**
 * Validates a pasted record on a private copy before any player screen is opened.
 * The current game board is only read for Fen.encode; it is never modified.
 */
public final class ReplayImport {
    public static final class Result {
        public final boolean ok;
        public final String message;
        public final List<String> tokens;
        public final String rootFen;
        public final boolean standardRoot;

        private Result(boolean ok, String message, List<String> tokens,
                       String rootFen, boolean standardRoot) {
            this.ok = ok;
            this.message = message;
            this.tokens = tokens;
            this.rootFen = rootFen;
            this.standardRoot = standardRoot;
        }
    }

    private ReplayImport() {}

    public static Result prepare(XiangqiBoard current, String transcript, boolean fromStandard) {
        if (transcript == null || transcript.trim().isEmpty()) {
            return fail("先粘贴一段棋谱");
        }
        XiangqiBoard copy = new XiangqiBoard();
        String rootFen;
        if (fromStandard) {
            rootFen = Fen.initialFen();
            copy.setupInitialPosition();
        } else {
            if (current == null) return fail("当前局面无法作为回放起点");
            rootFen = Fen.encode(current);
            try {
                Fen.decodeInto(rootFen, copy);
            } catch (RuntimeException bad) {
                return fail("当前局面无法作为回放起点");
            }
        }
        copy.clearHistory();
        ChineseNotation.Result result = ChineseNotation.replay(copy, transcript, fromStandard, true);
        if (!result.ok) {
            return fail(result.message == null ? "没有可回放的着法" : result.message);
        }
        if (result.appliedTokens == null || result.appliedTokens.isEmpty()) {
            return fail("没有可回放的着法");
        }
        return new Result(true, null, result.appliedTokens, rootFen, fromStandard);
    }

    private static Result fail(String message) {
        return new Result(false, message, Collections.emptyList(), null, false);
    }
}
