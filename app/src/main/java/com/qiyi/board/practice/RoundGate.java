package com.qiyi.board.practice;

/** Main-thread gate. A final response may be consumed once, only against its exact root. */
public final class RoundGate {
    private long serial;
    private String root;

    public long begin(String fen) {
        root = fen;
        return ++serial;
    }

    public void cancel() { root = null; }

    public boolean matches(long id, String fen) {
        return root != null && serial == id && root.equals(fen);
    }

    public boolean finish(long id, String fen, long resultToken) {
        if (serial != id) return false;
        boolean valid = resultToken == id && matches(id, fen);
        cancel();
        return valid;
    }
}
