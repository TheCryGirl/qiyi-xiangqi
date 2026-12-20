package com.qiyi.board.vision;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

/** Paired frames with identical strokes and coordinates. No screenshots or user data. */
public class BackgroundRecognitionTest {
    private static final int W=720, H=1190, X=64, Y=220, DX=74, DY=72;
    private static final float[] BOX={X,Y,X+8*DX,Y+9*DY};
    private static final int STONE=0xffacb598, WOOD=0xffeabe79, NIGHT=0xff26334a, INK=0xff553824;
    private static final String START="rnbakabnr........."+".c.....c."+"p.p.p.p.p"+
            ".................."+"P.P.P.P.P"+".C.....C."+".........RNBAKABNR";
    private static final String END="....k...."+"........."+"..b......"+"..p......"+".....R..."+
            "........."+"......P.."+"....C...."+"........."+"....K....";

    private static int[] frame(String cells,int board,int outside,int line) {
        int[] pixels=new int[W*H];
        Arrays.fill(pixels,outside);
        for(int y=Y-40;y<=Y+9*DY+40;y++)for(int x=X-40;x<=X+8*DX+40;x++){
            int u=x-X,v=y-Y;
            boolean rank=u>=0 && u<=8*DX && Math.abs(Math.IEEEremainder(v,DY))<=1;
            boolean file=v>=0 && v<=9*DY && Math.abs(Math.IEEEremainder(u,DX))<=1
                    && (v<=4*DY || v>=5*DY || u<=1 || u>=8*DX-1);
            boolean palace=Math.abs(u-4*DX)<=DX && Math.abs(Math.abs(u-4*DX)/(float)DX-
                    Math.min(Math.abs(v-DY),Math.abs(v-8*DY))/(float)DY)<.02f;
            int grain=((x/8+y/4)%9-4)*0x10101;
            pixels[y*W+x]=rank || file || palace?line:board+grain;
        }
        for(int i=0;i<90;i++)if(cells.charAt(i)!='.')
            disc(pixels,i,cells.charAt(i));
        return pixels;
    }
    private static void disc(int[] pixels,int index,char piece){
        int cx=X+index%9*DX,cy=Y+index/9*DY-2;
        long[] glyph=Glyphs.STROKES[Glyphs.PIECES.indexOf(piece)];
        for(int v=-32;v<=32;v++)for(int u=-32;u<=32;u++){
            int d=u*u+v*v;
            if(d>32*32)continue;
            int x=(int)Math.floor(8+u/(.0411f*DX)),y=(int)Math.floor(8+(v+3)/(.0411f*DX));
            int k=y*16+x;
            boolean ink=x>=0 && x<16 && y>=0 && y<16 && (glyph[k/64]&(1L<<(k%64)))!=0;
            pixels[(cy+v)*W+cx+u]=ink?(piece<'a'?0xffb42a21:0xff251810):d>30*30?0xff885624:0xffffce82;
        }
    }
    private static void verify(String cells,int[] pixels,float[] corners){
        BoardReader.Result result=BoardReader.read(pixels,W,H,corners);
        assertNull(result.cells+" "+Arrays.toString(result.corners),result.problem());
        assertEquals(cells,result.cells);
        assertArrayEquals(BOX,result.corners,4f);
    }
    @Test public void baselineOpeningAndOnlyWallpaperChange(){
        verify(START,frame(START,STONE,NIGHT,INK),null);
        verify(START,frame(START,STONE,WOOD,INK),null);
    }
    @Test public void warmGridMustNotFillCalibratedEmptySquares(){
        verify(START,frame(START,WOOD,NIGHT,INK),BOX);
    }
    @Test public void openingWithSameColourBoardAndWallpaper(){
        verify(START,frame(START,WOOD,WOOD,INK),null);
    }
    @Test public void endgameWithNoOuterFilesAndInvertedLineContrast(){
        verify(END,frame(END,NIGHT,WOOD,0xffc9d3df),null);
    }
    @Test public void endgameWithWoodenBoardAndPalaceDiagonals(){
        verify(END,frame(END,WOOD,STONE,INK),null);
    }
    @Test public void changingGrainAndMovingACannonDoesNotLeaveAGhost(){
        char[] next=START.toCharArray();
        next[67]=next[70];next[70]='.';
        String moved=new String(next);
        verify(START,frame(START,STONE,NIGHT,INK),null);
        for(int tint:new int[]{0xffc98f61,WOOD,NIGHT}){
            int[] pixels=frame(moved,tint,STONE,INK);
            for(int y=Y-36;y<=Y+9*DY+36;y++)for(int x=X-36;x<=X+8*DX+36;x++){
                int i=y*W+x;
                if(Math.abs((pixels[i]&255)-(tint&255))<=4 && pixels[i]!=INK)
                    pixels[i]+=(int)(14*Math.sin(.3*y+.02*x))*0x10101;
            }
            verify(moved,pixels,null);
            verify(moved,pixels,BOX);
        }
    }
    @Test public void coveredFaceOrUnreadableInkMustNotBecomeAnEmptySquare(){
        for(int paint:new int[]{0xff222222,0xff00c4ef,0xffffce82}){
            int[] pixels=frame(START,WOOD,NIGHT,INK);
            int cx=X+7*DX,cy=Y+7*DY-2;
            for(int v=-30;v<=30;v++)for(int u=-30;u<=30;u++){
                if(u*u+v*v<=30*30)pixels[(cy+v)*W+cx+u]=paint;
            }
            for(float[] corners:new float[][]{BOX,null}){
                BoardReader.Result check=BoardReader.read(pixels,W,H,corners);
                assertNotNull(Integer.toHexString(paint)+" "+check.cells,check.problem());
            }
        }
    }
    @Test public void emptyGridAndLostGeneralNeverConfirmAnOpening(){
        for(String position:new String[]{".".repeat(90),START.replace('K','.'),START.replace('k','.')}){
            assertNotNull(BoardReader.read(frame(position,WOOD,WOOD,INK),W,H,null).problem());
        }
    }
    @Test public void raisedPieceOnTheOldSurfaceRemainsReadableAndWarmFramesCannotInventAMove(){
        int target=70, cx=X+7*DX,cy=Y+7*DY;
        char[] missing=START.toCharArray();
        missing[target]='.';
        int[] normal=frame(START,STONE,NIGHT,INK);
        for(int board:new int[]{STONE,WOOD}){
            int[] raised=frame(new String(missing),board,NIGHT,INK);
            for(int y=-37;y<=37;y++)for(int x=-37;x<=37;x++){
                int u=Math.round(x/1.15f),v=Math.round(y/1.15f);
                if(u*u+v*v<=32*32)raised[(cy+y-22)*W+cx+x]=normal[(cy+v-2)*W+cx+u];
            }
            BoardReader.Result check=BoardReader.read(raised,W,H,null);
            if(board==STONE)assertNull(check.problem());
            if(check.problem()==null)assertEquals(START,check.cells);
            verify(START,frame(START,board,NIGHT,INK),null);
        }
    }
}
