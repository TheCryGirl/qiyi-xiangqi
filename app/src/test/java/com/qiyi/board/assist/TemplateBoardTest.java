package com.qiyi.board.assist;

import org.junit.Test;
import static org.junit.Assert.*;

public class TemplateBoardTest {
    @Test public void nearBlankPiecesMayNotBecomeAnOpening() {
        int[] rgb=new int[500*560];
        String labels="rnbakabnr........."+".c.....c."+"p.p.p.p.p"+".................."+"P.P.P.P.P"+".C.....C."+".........RNBAKABNR";
        for(int i=0;i<90;i++)if(labels.charAt(i)!='.') {
            int cx=50+i%9*50,cy=50+i/9*50;
            for(int y=cy-20;y<=cy+20;y++)for(int x=cx-20;x<=cx+20;x++)rgb[y*500+x]=0xff141414;
        }
        assertThrows(IllegalArgumentException.class,()->TemplateBoard.learn(rgb,500,560,new float[]{50,50,450,500},false));
    }
}
