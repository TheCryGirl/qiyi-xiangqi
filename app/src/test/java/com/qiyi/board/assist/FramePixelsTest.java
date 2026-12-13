package com.qiyi.board.assist;

import java.nio.ByteBuffer;
import org.junit.Test;
import static org.junit.Assert.*;

public class FramePixelsTest {
    @Test public void respectsPaddedStrideAndLastRowWithoutTail() {
        ByteBuffer rgba=ByteBuffer.wrap(new byte[]{0,1,2,3,4,5,6,7,8,0,0,0,0,9,10,11,12,13,14,15,16});
        rgba.position(1);int[] pixels=new int[4];
        FramePixels.read(rgba,2,2,12,4,pixels);
        assertArrayEquals(new int[]{0xff010203,0xff050607,0xff090a0b,0xff0d0e0f},pixels);
        assertEquals(1,rgba.position());
    }
    @Test public void refusesTruncatedFramesWithoutChangingDestination() {
        int[] dst={3,4,5,6};
        assertThrows(IllegalArgumentException.class,()->FramePixels.read(ByteBuffer.allocate(12),2,2,8,4,dst));
        assertThrows(IllegalArgumentException.class,()->FramePixels.read(ByteBuffer.allocate(16),2,2,4,4,dst));
        assertArrayEquals(new int[]{3,4,5,6},dst);
    }
    @Test public void mappedIntersectionsRoundTripAcrossSamplingScale() {
        float[] corners={90,814,1190,2018};
        float[] small=FramePixels.scale(corners,1280,2844,640,1422);
        assertArrayEquals(new float[]{45,407,595,1009},small,.001f);
        assertArrayEquals(corners,FramePixels.scale(small,640,1422,1280,2844),.001f);
    }
}
