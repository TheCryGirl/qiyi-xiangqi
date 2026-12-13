package com.qiyi.board.vision;

import com.qiyi.board.engine.PositionValidator;
import com.qiyi.board.model.*;

/** An editable screen-order draft; never mutate the real game before explicit confirmation. */
public final class PhotoDraft {
    private final char[] cells;
    private final boolean[] uncertain;
    private boolean blackBottom;
    private Piece.Kind turn;

    public PhotoDraft(String cells, boolean blackBottom, boolean[] flags) {
        if (cells.length()!=90 || flags.length!=90) throw new IllegalArgumentException("棋盘尺寸错误");
        this.cells=cells.toCharArray(); this.blackBottom=blackBottom; this.uncertain=flags.clone();
    }
    public void turn(Piece.Kind side) { turn=side; }
    public boolean blackBottom() { return blackBottom; }
    public void flip() { blackBottom=!blackBottom; }
    public void edit(int row,int col,char piece) {
        int i=row*9+col;cells[i]=piece;uncertain[i]=false;
    }
    public int remaining() { int n=0; for(boolean b:uncertain) if(b)n++;return n; }
    public int firstUnknown() { for(int i=0;i<90;i++) if(uncertain[i])return i; return -1; }
    public XiangqiBoard preview() {
        return BoardReader.position(new String(cells),blackBottom,turn==null?Piece.Kind.RED:turn);
    }
    public String confirm() {
        if(turn==null)throw new IllegalStateException("请选择轮到红方还是黑方行棋");
        if(remaining()!=0)throw new IllegalStateException("请点选并核对标记位置");
        XiangqiBoard position=preview();
        PositionValidator.Result check=PositionValidator.validateXiangqi(position);
        if(!check.ok())throw new IllegalStateException(check.message());
        return Fen.encode(position);
    }
}
