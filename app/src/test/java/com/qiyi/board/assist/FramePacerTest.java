package com.qiyi.board.assist;

import org.junit.Test;
import static org.junit.Assert.*;

public class FramePacerTest {
    @Test public void retainsLastFrameAndOnlySchedulesOneReadForABurst(){
        FramePacer p=new FramePacer(240);
        assertEquals(0,p.onAvailable(1000));p.onRead(1000);
        assertEquals(210,p.onAvailable(1030));
        assertEquals(-1,p.onAvailable(1040));assertEquals(-1,p.onAvailable(1239));
        p.onRead(1240);assertEquals(0,p.onAvailable(1500));
    }
    @Test public void resetCancelsPendingAndRemovesStaleThrottle(){
        FramePacer p=new FramePacer(240);p.onRead(4990);
        assertEquals(230,p.onAvailable(5000));p.reset();assertEquals(0,p.onAvailable(5010));
    }
}
