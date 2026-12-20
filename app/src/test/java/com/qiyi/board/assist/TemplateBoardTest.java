package com.qiyi.board.assist;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class TemplateBoardTest {
    private static final String START="rnbakabnr........."+".c.....c."+"p.p.p.p.p"+
            ".................."+"P.P.P.P.P"+".C.....C."+".........RNBAKABNR";
    private static final int W=500,H=560,STONE=0xffacb598,NIGHT=0xff26334a,WOOD=0xffeabe79;
    private static final float[] BOX={50,50,450,500};

    /** A calibrated grid with independent board and line colours, and 14 distinct disc faces. */
    private static int[] frame(String cells,int board){
        int[] image=new int[W*H];
        int line=board==NIGHT?0xffc9d3df:0xff553824;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            int grain=((x/8+y/4)%9-4)*0x10101;
            image[y*W+x]=x%50==0 || y%50==0?line:board+grain;
        }
        for(int i=0;i<90;i++){
            char piece=cells.charAt(i);
            if(piece=='.')continue;
            int code="rnbakcp".indexOf(Character.toLowerCase(piece))+1;
            int cx=50+i%9*50,cy=50+i/9*50;
            for(int y=-21;y<=21;y++)for(int x=-21;x<=21;x++){
                if(x*x+y*y>21*21)continue;
                boolean ink=Math.abs(y+7)<=2 && Math.abs(x)<=10
                        || Math.abs(y)<=10 && (Math.abs(x+9)<=2 && (code&1)!=0
                        || Math.abs(x)<=2 && (code&2)!=0 || Math.abs(x-9)<=2 && (code&4)!=0);
                image[(cy+y)*W+cx+x]=ink?(piece<'a'?0xffb42a21:0xff251810):0xffffce82;
            }
        }
        return image;
    }

    @Test public void changedBackgroundAndLineContrastPreserveMovesWithoutRetraining(){
        TemplateBoard template=TemplateBoard.learn(frame(START,STONE),W,H,BOX,false);
        char[] moved=START.toCharArray();
        moved[67]=moved[70];moved[70]='.';
        String cells=new String(moved);
        for(int board:new int[]{NIGHT,WOOD,STONE}){
            assertEquals(cells,template.read(frame(cells,board),W,H));
        }
    }

    @Test public void flippedCalibrationSurvivesARecolourAndSparsePosition(){
        String reversed=new StringBuilder(START).reverse().toString();
        TemplateBoard template=TemplateBoard.learn(frame(reversed,NIGHT),W,H,BOX,true);
        char[] end=new char[90];
        Arrays.fill(end,'.');
        end[4]='K';end[85]='k';end[49]='P';end[48]='r';
        assertTrue(template.blackBottom());
        assertEquals(new String(end),template.read(frame(new String(end),STONE),W,H));
    }

    @Test public void obstructionOrUnrecognisedFaceDoesNotBecomeAnEmptyIntersection(){
        TemplateBoard template=TemplateBoard.learn(frame(START,STONE),W,H,BOX,false);
        for(int cell:new int[]{40,70})for(int patch:new int[]{0xff00c5f9,NIGHT,STONE}){
            int[] image=frame(START,NIGHT);
            int cx=50+cell%9*50,cy=50+cell/9*50;
            for(int y=cy-20;y<=cy+20;y++)Arrays.fill(image,y*W+cx-20,y*W+cx+21,patch);
            assertNull(template.read(image,W,H));
        }
        assertEquals(START,template.read(frame(START,NIGHT),W,H));
    }

    @Test public void aCrossOnAnUnknownWoodenDiscIsNotAnEmptyGridIntersection(){
        TemplateBoard template=TemplateBoard.learn(frame(START,STONE),W,H,BOX,false);
        int[] image=frame(START,WOOD);
        for(int y=-18;y<=18;y++)for(int x=-18;x<=18;x++)
            image[(400+y)*W+400+x]=Math.abs(x)<2 || Math.abs(y)<2?0xffb42a21:0xffffce82;
        assertNull(template.read(image,W,H));
    }

    @Test public void duplicatedPieceOrOneRecolouredSquareCannotRedefineTheBoard(){
        TemplateBoard template=TemplateBoard.learn(frame(START,STONE),W,H,BOX,false);
        char[] duplicate=START.toCharArray();
        duplicate[40]='P';
        assertNull(template.read(frame(new String(duplicate),WOOD),W,H));
        int[] frame=frame(START,STONE), patch=frame(START,NIGHT);
        for(int y=230;y<=270;y++)System.arraycopy(patch,y*W+230,frame,y*W+230,41);
        assertNull(template.read(frame,W,H));
    }

    @Test public void missingKingAndEmptyOrIncompleteFramesAreRejected(){
        TemplateBoard template=TemplateBoard.learn(frame(START,STONE),W,H,BOX,false);
        assertNull(template.read(frame(START.replace('k','.'),STONE),W,H));
        assertNull(template.read(frame(START.replace('K','.'),NIGHT),W,H));
        assertNull(template.read(frame(".".repeat(90),NIGHT),W,H));
        assertNull(template.read(new int[W*H],W,H));
        assertNull(template.read(new int[1],W,H));
    }

    @Test public void nearBlankPiecesMayNotBecomeAnOpening() {
        int[] rgb=new int[500*560];
        for(int i=0;i<90;i++)if(START.charAt(i)!='.') {
            int cx=50+i%9*50,cy=50+i/9*50;
            for(int y=cy-20;y<=cy+20;y++)for(int x=cx-20;x<=cx+20;x++)rgb[y*500+x]=0xff141414;
        }
        assertThrows(IllegalArgumentException.class,()->TemplateBoard.learn(rgb,500,560,new float[]{50,50,450,500},false));
    }
}
