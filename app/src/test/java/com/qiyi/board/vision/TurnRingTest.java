package com.qiyi.board.vision;

import com.qiyi.board.model.Piece;
import org.junit.Test;
import static org.junit.Assert.*;

public class TurnRingTest {
    private final int[] frame=new int[640*1400];
    private final float[] grid={40,400,600,1030};
    private void ring(int cy){
        for(int dy=-56;dy<=56;dy++)for(int dx=-56;dx<=56;dx++){
            double r=Math.hypot(dx,dy);
            if(r>48 && r<55)frame[(cy+dy)*640+320+dx]=0xffffdf10;
        }
    }
    @Test public void bottomColourDependsOnViewpointNotAlwaysRed(){
        ring(1204);
        assertEquals(Piece.Kind.RED,TurnRing.detect(frame,640,1400,grid,false));
        assertEquals(Piece.Kind.BLACK,TurnRing.detect(frame,640,1400,grid,true));
    }
    @Test public void ambiguousMissingAndOffscreenIndicatorsHaveNoVote(){
        assertNull(TurnRing.detect(frame,640,1400,grid,true));
        ring(198);ring(1204);
        assertNull(TurnRing.detect(frame,640,1400,grid,false));
        assertNull(TurnRing.detect(frame,640,1400,new float[]{40,10,600,640},false));
    }
}
