package com.qiyi.board.vision;

import com.qiyi.board.model.*;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class BoardReaderTest {
    @Test public void rejectPlainPhotoAndBadCorners() {
        int[] plain=new int[400*600];
        Arrays.fill(plain,0xffacb598);
        assertFalse(BoardReader.read(plain,400,600,null).located);
        assertThrows(IllegalArgumentException.class, () -> BoardReader.read(plain,400,600,new float[]{10,20,5,6}));
        assertThrows(IllegalArgumentException.class, () -> BoardReader.read(plain,400,600,new float[]{Float.NaN,20,300,360}));
        assertThrows(IllegalArgumentException.class, () -> BoardReader.read(plain,400,100,null));
    }
    @Test public void blackBottomInvertsBothAxesButNeverTheSideToMove() {
        String cells="R...KAB../....A..../....B..../...r....P/P...R..../......p../p.......p/bc......./....a..../r...kab..".replace("/", "");
        XiangqiBoard board=BoardReader.position(cells,true,Piece.Kind.BLACK);
        assertEquals("2bak3r/4a4/7cb/p7p/2p6/4R3P/P4r3/4B4/4A4/2BAK3R b - - 0 1",Fen.encode(board));
        assertEquals(Fen.encode(board),Fen.encode(BoardReader.position(new StringBuilder(cells).reverse().toString(),false,Piece.Kind.BLACK)));
        assertFalse(board.canUndo());
    }
}
