package com.qiyi.board.assist;

import java.nio.ByteBuffer;

/** The last row of an Image plane need not contain trailing padding. */
public final class FramePixels {
    private FramePixels() {}
    static void read(ByteBuffer rgba, int w, int h, int rowStride, int pixelStride, int[] out) {
        if (w<=0 || h<=0 || (long)w*h!=out.length || pixelStride<4 || (long)w*pixelStride>rowStride
                || (long)(h-1)*rowStride+(long)(w-1)*pixelStride+4>rgba.remaining()) {
            throw new IllegalArgumentException("Invalid RGBA frame");
        }
        int start=rgba.position(), at=0;
        for (int y=0; y<h; y++) {
            int i=start+y*rowStride;
            for (int x=0; x<w; x++, i+=pixelStride) {
                out[at++]=0xff000000 | ((rgba.get(i)&255)<<16) | ((rgba.get(i+1)&255)<<8) | (rgba.get(i+2)&255);
            }
        }
    }
    public static float[] scale(float[] bounds, int fromW, int fromH, int toW, int toH) {
        float[] result=bounds.clone();
        for(int i=0;i<4;i++) result[i]*=i%2==0?(float)toW/fromW:(float)toH/fromH;
        return result;
    }
}
