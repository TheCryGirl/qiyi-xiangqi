package com.qiyi.board.vision;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class DiscLocatorTest {
    private static final int W=640,H=1200;
    private static void disc(int[] img,int x,int y,int radius){
        for(int v=-radius;v<=radius;v++)for(int u=-radius;u<=radius;u++){
            if(u*u+v*v>radius*radius)continue;
            img[(y+v)*W+x+u]=Math.abs(u)<radius/4 || Math.abs(v)<radius/5?0xff201808:0xffffcc81;
        }
    }
    @Test public void lineFreeBoardWithRaisedDiscFitsPhysicalGridNotTheFloatingCentre(){
        int[] img=new int[W*H];Arrays.fill(img,0xff394961);
        for(int r:new int[]{0,2,6,9})for(int c:new int[]{0,2,4,8})disc(img,48+c*68,250+r*66,29);
        disc(img,388,492,34);
        DiscLocator locator=new DiscLocator(img,W,H);
        assertArrayEquals(new float[]{48,250,592,844},locator.grid(),5);
        DiscLocator.Face raised=locator.at(388,514,68,66);
        assertNotNull(raised);assertEquals(492,raised.y,3);
        assertNull(locator.at(388,448,68,66));
    }
    @Test public void externalBadgeOnAnEmptyRankMustNotStretchGridHalfAFile(){
        int[] img=new int[W*H];Arrays.fill(img,0xff394961);
        for(int r:new int[]{0,2,6,9})for(int c:new int[]{0,2,4,6,8})disc(img,80+c*60,250+r*59,26);
        disc(img,50,486,26);
        assertArrayEquals(new float[]{80,250,560,781},new DiscLocator(img,W,H).grid(),5);
    }
    @Test public void unconfirmedOrientationAndUnknownSquaresHaveDifferentReasons(){
        int[] img=new int[W*H];Arrays.fill(img,0xff394961);
        disc(img,48,250,29);disc(img,592,844,29);
        BoardReader.Result r=BoardReader.read(img,W,H,new float[]{48,250,592,844});
        assertTrue(r.located);assertFalse(r.oriented);assertTrue(r.problem().contains("朝向"));
    }
    @Test public void sparseOrUniformFrameDoesNotInventABoard(){
        int[] img=new int[W*H];Arrays.fill(img,0xff394961);
        assertTrue(BoardReader.read(img,W,H,null).problem().contains("棋盘"));
        disc(img,48,250,29);disc(img,592,844,29);
        assertNull(new DiscLocator(img,W,H).grid());
    }
    @Test public void gridRemainsUnambiguousEvenWhenNoOuterFilesAreOccupied(){
        int[] img=new int[W*H];Arrays.fill(img,0xff394961);
        for(int r:new int[]{0,2,6,9})for(int c:new int[]{1,3,5,7})disc(img,48+c*68,250+r*66,29);
        assertNull(new DiscLocator(img,W,H).grid());
    }
}
