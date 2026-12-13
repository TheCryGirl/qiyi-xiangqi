package com.qiyi.board.assist;

/** Vision thread only. Coalesce events, not images: acquireLatestImage runs at the deadline. */
final class FramePacer {
    private final long interval;
    private boolean pending;
    private long due;
    FramePacer(long interval){this.interval=interval;}
    long onAvailable(long now){
        if(pending)return -1;
        pending=true;
        return Math.max(0,due-now);
    }
    void onRead(long now){pending=false;due=now+interval;}
    void reset(){pending=false;due=0;}
}
