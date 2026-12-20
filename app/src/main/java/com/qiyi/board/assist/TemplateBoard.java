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
    private final int openingTint;
    private final boolean visibleGrid;
    private final int[] translated=new int[N*N];
    private final long[][] emptyMarks=new long[90][3];
    private final long[] marks=new long[3];

    private TemplateBoard(int[] rgb,int w,int h,float[] corners,boolean flipped) {
        if(w<180 || h<180 || rgb==null || (long)w*h!=rgb.length || corners==null || corners.length!=4
                || !(corners[0]>=0 && corners[1]>=0 && corners[2]<w && corners[3]<h))
            throw new IllegalArgumentException("图像范围异常");
        box=corners.clone();width=w;height=h;
        dx=(box[2]-box[0])/8;dy=(box[3]-box[1])/9;
        if(dx<18 || dy<18 || dx/dy<.7f || dx/dy>1.35f)throw new IllegalArgumentException("请重新对齐棋盘");
        labels=flipped?new StringBuilder(OPENING).reverse().toString():OPENING;
        openingTint=background(rgb);
        boolean grid=openingTint>=0;
        for(int i=0;i<90;i++){
            sample(rgb,i,0,0,1,refs[i]);
            if(openingTint>=0 && labels.charAt(i)=='.' && markPattern(refs[i],openingTint,emptyMarks[i])<8)
                grid=false;
        }
        visibleGrid=grid;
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

    private static int colourDistance(int a,int b){
        int r=((a>>>16)&255)-((b>>>16)&255),g=((a>>>8)&255)-((b>>>8)&255),blue=(a&255)-(b&255);
        return r*r+g*g+blue*blue;
    }

    /** Sample the 56 gaps away from discs, palace diagonals and the river inscription. */
    private int background(int[] rgb){
        int[] gaps=new int[56],channel=new int[56];
        int n=0;
        for(int r=0;r<9;r++)for(int c=0;c<8;c++){
            if(r==4 || ((r<2 || r>6) && (c==3 || c==4)))continue;
            int x=Math.round(box[0]+(c+.5f)*dx),y=Math.round(box[1]+(r+.5f)*dy);
            gaps[n++]=rgb[y*width+x];
        }
        int tint=0;
        for(int shift=0;shift<=16;shift+=8){
            for(int i=0;i<n;i++)channel[i]=(gaps[i]>>>shift)&255;
            Arrays.sort(channel);
            tint|=channel[n/2]<<shift;
        }
        int near=0;
        for(int gap:gaps){
            // Grain tends to shift all three channels together. Opposite hue shifts
            // (bad alignment or a different screen) do not get this extra tolerance.
            int common=((gap>>16&255)-(tint>>16)+(gap>>8&255)-(tint>>8&255)
                    +(gap&255)-(tint&255))/3;
            if(colourDistance(gap,tint)-common*common<=36*36)near++;
        }
        return near*4>=3*n?tint:-1;
    }

    private static int markPattern(int[] face,int tint,long[] bits){
        Arrays.fill(bits,0);
        int count=0;
        for(int k=0;k<face.length;k++){
            int u=k%N-6,v=k/N-6;
            if(u*u+v*v>45 || colourDistance(face[k],tint)<=24*24)continue;
            bits[k>>>6]|=1L<<(k&63);
            count++;
        }
        return count;
    }

    private static int clamp(int c){return Math.max(0,Math.min(255,c));}

    /** Only empty points may change palette. Piece comparisons always see the original RGB. */
    private boolean recolouredEmpty(int tint,int ink){
        int dr=(openingTint>>>16)-(tint>>>16);
        int dg=((openingTint>>>8)&255)-((tint>>>8)&255);
        int db=(openingTint&255)-(tint&255);
        for(int k=0;k<query.length;k++){
            int u=k%N-6,v=k/N-6;
            if(u*u+v*v>45)continue;
            int p=query[k];
            translated[k]=(clamp(((p>>>16)&255)+dr)<<16)|(clamp(((p>>>8)&255)+dg)<<8)|clamp((p&255)+db);
        }
        for(int j=0;j<90;j++)if(labels.charAt(j)=='.'){
            long[] ref=emptyMarks[j];
            int mismatch=Long.bitCount(ref[0]^marks[0])+Long.bitCount(ref[1]^marks[1])
                    +Long.bitCount(ref[2]^marks[2]);
            // A pale grid can become dark or vice versa. Accept contrast inversion only
            // on mostly bare squares with the same sparse strokes as a learned empty.
            if(ink<=45 && mismatch<=9)return true;
            // Grain can move many pixels just across the mark threshold. A close RGB
            // match after translating only the board colour is independent evidence.
            if(distance(translated,refs[j],N*N*1100L)<N*N*1100L)return true;
        }
        return false;
    }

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
            score+=Math.min(42000,colourDistance(a[i],b[i]));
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
        if(w!=width || h!=height || rgb==null || rgb.length!=w*h)return null;
        int tint=openingTint<0?-1:background(rgb);
        boolean changed=tint>=0 && colourDistance(tint,openingTint)>1700;
        char[] cells=new char[90];
        int[] remaining=new int[128];
        for(int i=0;i<90;i++)remaining[labels.charAt(i)]++;
        for(int i=0;i<90;i++){
            if(Thread.currentThread().isInterrupted())return null;
            Arrays.fill(cost,Long.MAX_VALUE);
            sample(rgb,i,0,0,1,query);
            int ink=tint<0?-1:markPattern(query,tint,marks);
            // A solid patch cannot hide every grid stroke on a previously lined board.
            if(visibleGrid && ink==0)return null;
            for(int j=0;j<90;j++) if(labels.charAt(j)=='.')
                cost['.']=Math.min(cost['.'],distance(query,refs[j],cost['.']));
            if(!changed && cost['.']<N*N*1700L){cells[i]='.';continue;}
            comparePieces();
            if(changed && minimumPieceCost()>N*N*1700L && recolouredEmpty(tint,ink)){
                cells[i]='.';
                continue;
            }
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
            if(best>8500L*N*N || second-best<best/14 || (changed && found=='.'))return null;
            if(found!='.' && --remaining[found]<0)return null;
            cells[i]=found;
        }
        return remaining['K']==0 && remaining['k']==0?new String(cells):null;
    }
}
