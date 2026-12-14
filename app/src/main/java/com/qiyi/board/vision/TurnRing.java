package com.qiyi.board.vision;

import com.qiyi.board.model.Piece;

/** Optional turn evidence for the stone-board layout. Do not inspect or keep avatar pixels. */
public final class TurnRing {
    private TurnRing() {}
    public static Piece.Kind detect(int[] rgb,int width,int height,float[] corners,boolean blackBottom){
        if(corners==null || corners.length!=4 || rgb==null || (long)width*height!=rgb.length)return null;
        float pitch=(corners[3]-corners[1])/9f, cx=(corners[0]+corners[2])/2f;
        if(pitch<16 || !Float.isFinite(pitch))return null;
        int top=arc(rgb,width,height,cx,corners[1]-2.89f*pitch,pitch);
        int bottom=arc(rgb,width,height,cx,corners[3]+2.48f*pitch,pitch);
        if(top<0 || bottom<0 || Math.max(top,bottom)<12 || Math.min(top,bottom)>2)return null;
        return (bottom>top)==blackBottom ? Piece.Kind.BLACK:Piece.Kind.RED;
    }
    private static int arc(int[] rgb,int w,int h,float x,float y,float pitch){
        float outer=.85f*pitch;
        if(x<outer || y<outer || x+outer>=w-1 || y+outer>=h-1)return -1;
        int best=0,run=0;
        for(int i=0;i<120;i++){
            double angle=i*Math.PI/60;
            float u=(float)Math.sin(angle),v=-(float)Math.cos(angle);
            int yellow=0;
            for(int j=-7;j<=7;j++){
                float radius=pitch*(.73f+.014f*j);
                int p=rgb[Math.round(y+v*radius)*w+Math.round(x+u*radius)];
                int r=p>>16&255,g=p>>8&255,b=p&255;
                if(r>218 && g>191 && b<120 && r-b>125)yellow++;
            }
            run=yellow>=3?run+1:0;
            best=Math.max(best,run);
        }
        return best;
    }
}
