package com.qiyi.board.vision;

import com.qiyi.board.model.Piece;
import com.qiyi.board.model.XiangqiBoard;
import java.util.Arrays;

/** Reads an upright board from a photo or a live frame. Cells are in screen order. */
public final class BoardReader {
    public static final class Result {
        public final String cells;
        public final boolean blackBottom, oriented, located;
        public final float[] corners;
        public final boolean[] uncertain;

        private Result(String cells, float[] corners, boolean[] uncertain, boolean located) {
            this.cells = cells;
            this.corners = corners.clone();
            this.uncertain = uncertain;
            this.located = located;
            int k = cells.indexOf('k'), r = cells.indexOf('K');
            oriented = k >= 0 && r >= 0 && k == cells.lastIndexOf('k') && r == cells.lastIndexOf('K')
                    && ((k < 27 && r >= 63) || (r < 27 && k >= 63));
            blackBottom = oriented && k > r;
        }
        /** Coordinates for a human reading the picture, not canonical FEN coordinates. */
        public String problem() {
            if (!located) return "没有找到完整棋盘，请检查遮挡或校准网格";
            if (!oriented) return "将帅位置不清，无法确定棋盘朝向";
            for (int i=0;i<uncertain.length;i++) if (uncertain[i]) {
                return "从左上数第 "+(i/9+1)+" 行第 "+(i%9+1)+" 列存疑，共 "+unknown()+" 格";
            }
            return null;
        }
        public int unknown() {
            int count = 0;
            for (boolean b : uncertain) if (b) count++;
            return count;
        }
    }

    private final int[] pixels;
    private final int width, height;
    private final long[] bits = new long[4];
    private final int[] costs = new int[128];

    private BoardReader(int[] pixels, int w, int h) {
        this.pixels = pixels; width = w; height = h;
    }

    public static Result read(int[] pixels, int w, int h, float[] manual) {
        if (w < 180 || h < 180 || pixels == null || (long)w*h != pixels.length)
            throw new IllegalArgumentException("图片过小或数据不完整");
        return new BoardReader(pixels, w, h).scan(manual);
    }

    private int pixel(float x, float y) {
        int i = Math.round(x), j = Math.round(y);
        return i < 0 || j < 0 || i >= width || j >= height ? 0 : pixels[j*width+i];
    }
    private static int green(int rgb) { return (rgb >>> 8) & 255; }
    private static int red(int rgb) { return (rgb >>> 16) & 255; }
    private static boolean wood(int rgb) {
        int r=red(rgb), g=green(rgb);
        return r>205 && r-(rgb&255)>54 && g>130 && r-g>11;
    }
    private static boolean stone(int rgb) {
        int g=green(rgb), d=g-(rgb&255);
        return g>=118 && Math.abs(red(rgb)-g)<18 && d>=8 && d<43;
    }

    // Longest contiguous stone/wood band. Bridge thin dark grid lines and occupied ranks.
    private static int[] band(int[] counts, int threshold, int gap) {
        int first=-1, last=-1, bestStart=0, bestEnd=0;
        for (int i=0;i<counts.length;i++) if (counts[i]>=threshold) {
            if (first<0 || i-last>gap) first=i;
            last=i;
            if (last-first>bestEnd-bestStart) {bestStart=first; bestEnd=last;}
        }
        return new int[]{bestStart,bestEnd};
    }
    private float[] locate() {
        int[] ys=new int[height], xs=new int[width];
        int step=Math.max(1,width/320);
        for (int y=0;y<height;y++) for (int x=0;x<width;x+=step) {
            int p=pixels[y*width+x];
            if (stone(p) || wood(p)) ys[y]++;
        }
        int[] vertical=band(ys, Math.max(1,Math.round(.48f*width/step)), Math.round(.086f*width));
        int span=vertical[1]-vertical[0];
        if (span<width*.68f || span>width*1.15f) return null;
        int from=vertical[0]+span/7, to=vertical[1]-span/7;
        for (int x=0;x<width;x++) for (int y=from;y<to;y+=step) {
            int p=pixels[y*width+x]; if (stone(p) || wood(p)) xs[x]++;
        }
        int[] horizontal=band(xs,Math.max(1,(to-from)/step/2),Math.max(3,width/50));
        int across=horizontal[1]-horizontal[0];
        if (across<width*.65f || across>width || Math.abs(span-across)>across*.19f) return null;
        float mid=(horizontal[0]+horizontal[1])*.5f, dx=across*.1138f, dy=across*.1105f;
        // Detect horizontal grid strokes using their contrast instead of assuming a screen ratio.
        float approx=vertical[0]+across*.044f, top=approx, best=-1;
        for(int y=Math.max(0,Math.round(approx-dy*.8f));y<=approx+dy*.8f;y++) {
            float score=0;
            for (int row=1;row<=8;row++) {
                float yy=y+row*dy;
                for(int col=-15;col<=15;col+=2) {
                    float x=mid+col*dx*.25f;
                    int line=green(pixel(x,yy));
                    int contrast=Math.min(green(pixel(x,yy-dy*.06f)),green(pixel(x,yy+dy*.06f)))-line;
                    score+=Math.min(65,Math.max(0,contrast));
                }
            }
            if(score>best){best=score;top=y;}
        }
        if (best<800 || top+9*dy>=height || 8*dx<128 || 9*dy<144) return null;
        return new float[]{mid-4*dx,top,mid+4*dx,top+9*dy};
    }

    private Result scan(float[] manual) {
        DiscLocator discs=new DiscLocator(pixels,width,height);
        if(manual!=null)return scanGrid(manual.clone(),discs);
        float[] fitted=discs.grid();
        Result primary=fitted==null?null:scanGrid(fitted,discs);
        if(primary!=null && primary.problem()==null)return primary;
        float[] band=locate();
        if(band!=null){
            Result fallback=scanGrid(band,discs);
            if(fallback.problem()==null)return fallback;
            if(primary==null)primary=fallback;
        }
        // With a new surface the colour band may disappear, especially late in the game.
        float[] lines=GridLocator.locate(pixels,width,height);
        if(lines!=null){
            Result byLines=scanGrid(lines,discs);
            if(primary==null || byLines.problem()==null)return byLines;
            // Use the better aligned draft for manual correction. A dubious draft is
            // still rejected by the live guide, even when it has fewer unknown cells.
            if(byLines.located && !primary.located)return byLines;
            if(byLines.located && byLines.oriented && (!primary.oriented || byLines.unknown()<primary.unknown()))
                return byLines;
        }
        return primary!=null?primary:scanGrid(null,discs);
    }

    private Result scanGrid(float[] c,DiscLocator discs) {
        boolean[] uncertain=new boolean[90];
        if(c==null) {
            float side=Math.min(width*.86f,height*.78f);
            return new Result(new String(new char[90]).replace('\0','.'),new float[]{(width-side)/2,(height-side*1.09f)/2,
                    (width+side)/2,(height+side*1.09f)/2},uncertain,false);
        }
        if(c.length!=4 || !(c[0]>=0 && c[1]>=0 && c[2]<width && c[3]<height && c[2]-c[0]>=128 && c[3]-c[1]>=144))
            throw new IllegalArgumentException("请将两个校准点放在棋盘左上和右下的交叉点");
        float dx=(c[2]-c[0])/8f, dy=(c[3]-c[1])/9f;
        if(dx/dy<.73f || dx/dy>1.35f) throw new IllegalArgumentException("校准区域比例异常");
        // Cell centres lie between four possible faces, including during the opening.
        // Measure the current frame only. Never keep a palette from the previous board.
        int warm=0;
        for(int row=0;row<9;row++)for(int col=0;col<8;col++){
            int p=pixel(c[0]+(col+.5f)*dx,c[1]+(row+.5f)*dy);
            // Include the shaded side of a grain pattern that crosses the face-colour threshold.
            if(red(p)>160 && green(p)>108 && red(p)-(p&255)>42 && red(p)-green(p)>11)warm++;
        }
        boolean woodBoard=warm>=12;
        char[] cells=new char[90]; int found=0;
        for(int i=0;i<90;i++) {
            if(Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            float x=c[0]+i%9*dx,y=c[1]+i/9*dy;
            DiscLocator.Face face=discs.at(x,y,dx,dy);
            cells[i]=classify(x,y,dx,dy,uncertain,i,face,woodBoard);
            if(uncertain[i] && face!=null && face.y>=y-dy*.16f){
                // The contour can be asymmetric under highlights. Require agreement with an
                // independent grid-centred read at the same confidence threshold.
                uncertain[i]=false;
                char other=classify(x,y,dx,dy,uncertain,i,null,woodBoard);
                if(other!=cells[i])uncertain[i]=true;
            }
            if(cells[i]!='.') found++;
        }
        return new Result(new String(cells),c,uncertain,found>=2 && found<=36);
    }

    private char classify(float x,float y,float dx,float dy,boolean[] flags,int index,DiscLocator.Face face,
                          boolean woodBoard) {
        if(face!=null){
            // A check halo also grows the box, but unlike a selected disc it does not lift its centre.
            boolean raised=face.y<y-dy*.16f;
            // Grain may connect to one edge of the disc. Constrain stationary faces
            // to the lattice. A selected face moves well above it or grows in size.
            if(woodBoard && face.diameter<=dy*1.02f && face.y>=y-dy*.22f)raised=false;
            if(!woodBoard || raised || Math.abs(face.x-x)<=dx*.08f)x=face.x;
            if(raised || (face.diameter<dy*1.02f && (!woodBoard || Math.abs(face.y-y)<=dy*.10f)))y=face.y;
            float scale=Math.min(1.19f,Math.max(1f,face.diameter/(dy*.90f)));
            if(raised && scale>1.08f){dx*=scale;dy*=scale;}
        }
        int tan=0, redInk=0, darkInk=0, sx=0, sy=0, offAxis=0, rim=0, outside=0, light=0;
        int rimQuadrants=0;
        int row=index/9,col=index%9;
        boolean palace=(row<=2 || row>=7) && col>=3 && col<=5;
        for(int iy=-12;iy<=12;iy++) for(int ix=-12;ix<=12;ix++) {
            int p=pixel(x+ix*dx/25,y+iy*dy/25);
            int radius=ix*ix+iy*iy;
            if(wood(p)){
                tan++;sx+=ix;sy+=iy;
                if(radius>=169)outside++;
            }
            if(green(p)<104 && radius<=64) {
                if(red(p)-green(p)>50) redInk++;
                else if(red(p)<110) darkInk++;
            }
            if(radius<=64 && red(p)>216 && green(p)>=165)light++;
            if(green(p)<92 && Math.abs(ix)>1 && Math.abs(iy)>1
                    && (!palace || Math.abs(Math.abs(ix)-Math.abs(iy))>1)){
                if(radius<=64)offAxis++;
                if(radius>=90 && radius<=132){
                    rim++;
                    rimQuadrants|=1<<((ix<0?1:0)+(iy<0?2:0));
                }
            }
        }
        // On a warm board, colour alone can label all 90 intersections as occupied.
        // Only skip bare intersections. Retain ink or a visible rim for the glyph confidence check.
        boolean warm=woodBoard || outside>=24;
        boolean border=rim>=12 && Integer.bitCount(rimQuadrants)>=3;
        if(warm && face==null && !border){
            // A shadow on a brown board can also be dark, but lacks the surrounding light face.
            if(offAxis<6 || (light<24 && offAxis<14))return '.';
        }
        // A lifted piece can protrude into the neighbouring square, but its rim is far off-centre.
        if(tan>0 && (Math.abs(sx)>tan*8 || Math.abs(sy)>tan*8)) return '.';
        if(tan<62) {flags[index]=tan>24;return '.';}
        boolean isRed=redInk>darkInk;
        // Surrounding wood pulls the colour centroid away from the glyph.
        float cx=x+(warm?0:sx*dx/(25f*tan)), cy=y+(warm?0:sy*dy/(25f*tan))-dy*.045f;
        Arrays.fill(costs,256);
        // Selected pieces float above the grid and grow. Compare multiple centres and scales.
        for(int scale=0;scale<3;scale++) {
            float step=(.0411f+scale*.004f)*dx;
            for(int yo=-3;yo<=2;yo++) for(int xo=-2;xo<=2;xo++) {
                Arrays.fill(bits,0L);
                for(int k=0;k<256;k++) {
                    float u=k%16-7.5f, v=k/16-7.5f;
                    if(u*u+v*v>65) continue;
                    float px=cx+(u+xo*.6f)*step, py=cy+(v+yo*.6f)*step, d=step*.2f;
                    if(green(pixel(px-d,py))+green(pixel(px+d,py))+green(pixel(px,py-d))+green(pixel(px,py+d))<456)
                        bits[k>>>6]|=1L<<(k&63);
                }
                for(int i=0;i<Glyphs.PIECES.length();i++) {
                    char ch=Glyphs.PIECES.charAt(i);
                    if((ch<'a')!=isRed) continue;
                    long[] ref=Glyphs.STROKES[i];int cost=0;
                    for(int k=0;k<4;k++) cost+=Long.bitCount(bits[k]^ref[k]);
                    if(cost<costs[ch]) costs[ch]=cost;
                }
            }
        }
        int best=256, second=256;char result='.';
        for(char ch=0;ch<128;ch++) {
            if(costs[ch]<best) {second=best;best=costs[ch];result=ch;}
            else if(costs[ch]<second) second=costs[ch];
        }
        flags[index]=best>48 || second-best<7 || Math.max(redInk,darkInk)<13;
        return result;
    }

    public static XiangqiBoard position(String cells, boolean blackBottom, Piece.Kind turn) {
        if(cells==null || cells.length()!=90) throw new IllegalArgumentException("棋盘须有 90 个位置");
        XiangqiBoard board=new XiangqiBoard();
        for(int i=0;i<90;i++) {
            char c=cells.charAt(blackBottom?89-i:i); if(c=='.') continue;
            Piece.XiangqiType type=switch(Character.toLowerCase(c)) {
                case 'r' -> Piece.XiangqiType.CHARIOT;
                case 'n' -> Piece.XiangqiType.HORSE;
                case 'b' -> Piece.XiangqiType.ELEPHANT;
                case 'a' -> Piece.XiangqiType.ADVISOR;
                case 'k' -> Piece.XiangqiType.GENERAL;
                case 'c' -> Piece.XiangqiType.CANNON;
                case 'p' -> Piece.XiangqiType.SOLDIER;
                default -> throw new IllegalArgumentException("未知棋子");
            };
            board.set(i/9,i%9,Piece.of(Character.isUpperCase(c)?Piece.Kind.RED:Piece.Kind.BLACK,type));
        }
        board.setSideToMove(turn); board.clearHistory(); return board;
    }
}
