package com.qiyi.board.assist;

import java.util.Arrays;

/** Per-session colour descriptors sampled on a user-confirmed standard opening. */
public final class TemplateBoard {
    private static final String OPENING="rnbakabnr........."+".c.....c."+"p.p.p.p.p"+
            ".................."+"P.P.P.P.P"+".C.....C."+".........RNBAKABNR";
    private static final int N=13;
    private final int[][] refs=new int[90][N*N];
    private final float[] box;
    private final int width,height;
    private final String labels;
    private final int[] query=new int[N*N];
    private final long[] cost=new long[128];
    private final float dx,dy;

    private TemplateBoard(int[] rgb,int w,int h,float[] corners,boolean flipped) {
        if(w<180 || h<180 || (long)w*h!=rgb.length || corners==null || corners.length!=4
                || !(corners[0]>=0 && corners[1]>=0 && corners[2]<w && corners[3]<h))
            throw new IllegalArgumentException("图像范围异常");
        box=corners.clone();width=w;height=h;
        dx=(box[2]-box[0])/8;dy=(box[3]-box[1])/9;
        if(dx<18 || dy<18 || dx/dy<.7f || dx/dy>1.35f)throw new IllegalArgumentException("请重新对齐棋盘");
        labels=flipped?new StringBuilder(OPENING).reverse().toString():OPENING;
        for(int i=0;i<90;i++) sample(rgb,i,0,0,1,refs[i]);
        // A uniform image must not become an opening merely because the user tapped 'learn'.
        for(int i=0;i<90;i++)if(labels.charAt(i)!='.') {
            if(distance(refs[i],refs[13],Long.MAX_VALUE)<N*N*650L)
                throw new IllegalArgumentException("棋子与空格无法区分，请使用清晰、完整的标准开局");
        }
    }
    public static TemplateBoard learn(int[] rgb,int w,int h,float[] corners,boolean flipped) {
        TemplateBoard trained=new TemplateBoard(rgb,w,h,corners,flipped);
        if(!trained.labels.equals(trained.read(rgb,w,h)))
            throw new IllegalArgumentException("无法可靠区分该开局的棋子，请重新校准");
        return trained;
    }
    public float[] corners(){return box.clone();}
    public boolean blackBottom(){return labels.charAt(0)=='R';}

    private void sample(int[] rgb,int i,float ox,float oy,float scale,int[] dst) {
        float cx=box[0]+dx*(i%9+ox),cy=box[1]+dy*(i/9+oy);
        int at=0;
        for(int r=-6;r<=6;r++){
            int y=Math.min(height-1,Math.max(0,Math.round(cy+r*dy*.055f*scale)));
            for(int c=-6;c<=6;c++){
                int x=Math.min(width-1,Math.max(0,Math.round(cx+c*dx*.055f*scale)));
                // Average a small cross: a single sample on a thin glyph edge is resolution-sensitive.
                if(c*c+r*r>45){dst[at++]=0;continue;}
                int k=y*width+x;
                if(x==0 || y==0 || x==width-1 || y==height-1){dst[at++]=rgb[k];continue;}
                int left=rgb[k-1],right=rgb[k+1],top=rgb[k-width],bottom=rgb[k+width];
                int rb=((left&0xff00ff)+(right&0xff00ff)+(top&0xff00ff)+(bottom&0xff00ff))>>>2;
                int g=((left&0xff00)+(right&0xff00)+(top&0xff00)+(bottom&0xff00))>>>2;
                dst[at++]=(rb&0xff00ff)|(g&0xff00);
            }
        }
    }
    private static long distance(int[] a,int[] b,long limit){
        long score=0;
        for(int i=0;i<a.length;i++) {
            int r=((a[i]>>>16)&255)-((b[i]>>>16)&255), g=((a[i]>>>8)&255)-((b[i]>>>8)&255), blue=(a[i]&255)-(b[i]&255);
            score+=Math.min(42000,r*r+g*g+blue*blue);
            if(score>limit)break;
        }
        return score;
    }
    private long minimumPieceCost(){
        long min=Long.MAX_VALUE;
        for(int j=0;j<labels.length();j++) if(labels.charAt(j)!='.')min=Math.min(min,cost[labels.charAt(j)]);
        return min;
    }
    private void comparePieces() {
        // Keep enough margin for the runner-up confidence test. A worse candidate cannot win.
        long limit=8500L*N*N*15/14+1;
        for(int j=0;j<90;j++) {
            int label=labels.charAt(j);
            if(label=='.')continue;
            long d=distance(query,refs[j],Math.min(limit,cost[label]));
            if(d<cost[label])cost[label]=d;
            limit=Math.min(limit,cost[label]+cost[label]/14+1);
        }
    }
    /** Null denotes a dubious frame, never an invented position. Use only on the vision thread. */
    public String read(int[] rgb,int w,int h){
        if(w!=width || h!=height || rgb.length!=w*h)return null;
        char[] cells=new char[90];
        for(int i=0;i<90;i++){
            if(Thread.currentThread().isInterrupted())return null;
            Arrays.fill(cost,Long.MAX_VALUE);
            sample(rgb,i,0,0,1,query);
            for(int j=0;j<90;j++) if(labels.charAt(j)=='.')
                cost['.']=Math.min(cost['.'],distance(query,refs[j],cost['.']));
            if(cost['.']<N*N*1700L){cells[i]='.';continue;}
            comparePieces();
            for(int shift=-2;shift<=2;shift++)for(int vertical=-2;vertical<=2;vertical++){
                if(shift==0 && vertical==0)continue;
                sample(rgb,i,shift*.035f,vertical*.035f,1,query);comparePieces();
            }
            // The template can come from the opposite viewpoint; perspective shifts the file
            // by up to 0.08 cell. Refine both axes for lifted faces, not just their size.
            if(minimumPieceCost()>N*N*3200L){
                // Opposite ends of the same board can differ slightly in projected size.
                for(float scale:new float[]{.96f,1.04f}){
                    for(int u=-4;u<=4;u++)for(int v=-4;v<=4;v++){
                        sample(rgb,i,u*.023f,v*.023f,scale,query);comparePieces();
                    }
                }
            }
            if(minimumPieceCost()>N*N*1400L){
                for(int shift=-3;shift<=3;shift++)for(int v=-13;v<=-5;v++){
                    sample(rgb,i,shift*.027f,v*.031f,1.16f,query);comparePieces();
                }
            }
            long best=Long.MAX_VALUE,second=Long.MAX_VALUE;char found='.';
            for(char c=0;c<128;c++) {
                if(cost[c]<best){second=best;best=cost[c];found=c;}
                else if(cost[c]<second)second=cost[c];
            }
            if(best>8500L*N*N || second-best<best/14)return null;
            cells[i]=found;
        }
        return new String(cells);
    }
}
