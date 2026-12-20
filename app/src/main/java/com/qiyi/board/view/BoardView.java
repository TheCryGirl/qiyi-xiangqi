package com.qiyi.board.view;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;

import com.qiyi.board.model.ArrowSet;
import com.qiyi.board.model.Board;
import com.qiyi.board.model.BoardArrow;
import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.Piece;
import com.qiyi.board.model.XiangqiHint;

/**
 * 棋盘绘制视图。同一份代码支持五子棋（15×15 交叉点）与象棋（9×10 交叉点 + 九宫斜线 + 河界）。
 *
 * <p>职责只有三件：画棋盘、画棋子、画箭头标注。棋子与箭头的数据都来自模型层，
 * 本视图不参与任何规则或搜索判断。
 *
 * <p>坐标标注：五子棋标 A~O 与 1~15；象棋列标 1~9（自左向右）、行标 0~9（自上而下），
 * 与 {@code XiangqiBoard} 内部行列索引完全一致，FEN 第 1 段即行 0。
 *
 * <p>{@link #setFlipped(boolean)} 是 180° 视角（黑方在下）：所有像素换算都集中在
 * {@link BoardFrame} 里，视图本身只按行列号画，因此棋子、棋线、选中/预选、提示、箭头、
 * 盘边标与触摸命中天然共用同一套映射。视图不做任何 canvas 旋转——文字与棋子始终直立，
 * 棋盘位置与尺寸也不因翻转而改变；翻转只 invalidate，不动棋盘数据与引擎。
 */
public final class BoardView extends View implements BoardGeometry {

    /** 交互回调。坐标一律为模型层的行列号。 */
    public interface OnBoardTouchListener {
        void onPointTapped(int row, int col);
    }

    /** Real grid and pieces are drawn independently of the wood grain. */
    private static final int COLOR_BOARD_BG = 0xFFFFE9C5;
    private static final int COLOR_LINE = 0xFF84603F;
    private static final int COLOR_COORD = 0xFF704D31;
    private static final int COLOR_BLACK_PIECE = 0xFF192E29;
    private static final int COLOR_WHITE_PIECE = 0xFFFAFAFA;
    private static final int COLOR_PIECE_RING = 0xFF3C3C3C;
    private static final int COLOR_RED_PIECE = 0xFFA33320;
    private static final int COLOR_ARROW = 0xFF1565C0;
    /** 选中/预选高亮：与木色棋盘面对比明显，且不改变系统主题。 */
    private static final int COLOR_HIGHLIGHT = 0xFFB03A0F;
    /** 安全吃子标记：绿色 = 我方能安全吃，红色 = 我方正被对方安全吃。 */
    private static final int COLOR_SAFE_TARGET = 0xFF1B7F3B;
    private static final int COLOR_UNDER_ATTACK = 0xFFC62828;

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coordPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint piecePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pieceTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float dashSize;
    private android.graphics.DashPathEffect selectionDash;
    private final Paint.FontMetrics pieceMetrics = new Paint.FontMetrics();
    private static final String[] LETTERS = "A B C D E F G H I J K L M N O".split(" ");
    private static final String[] NUMBERS = "1 2 3 4 5 6 7 8 9 10 11 12 13 14 15".split(" ");
    private static final String[] RED_FILES = "九 八 七 六 五 四 三 二 一".split(" ");
    private static final int[] starIndex = {3, 7, 11};
    private final Paint left = new Paint();
    private final Paint river = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint star = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrowPath = new Path();

    private Board board;
    private ArrowSet arrows;
    private OnBoardTouchListener touchListener;
    private final BoardTap tap;
    private XiangqiHint hints;

    /** 第一击选中的点（象棋移动的起点）。 */
    private boolean hasSelection;
    private int selectedRow = -1;
    private int selectedCol = -1;

    /** 预选点（五子棋待落子、象棋摆棋待放置/待擦除）。 */
    private boolean hasPending;
    private int pendingRow = -1;
    private int pendingCol = -1;

    /** 当前尺寸 / 棋盘 / 翻转状态对应的像素映射；三者任一变化才重建。 */
    private BoardFrame frame;

    /** 180° 视角（黑方在下）。只影响映射，不影响棋盘数据。 */
    private boolean flipped;
    private boolean reviewMode;
    private ValueAnimator moveAnimator;
    private boolean moveAnimating;
    private int moveAnimFromRow, moveAnimFromCol, moveAnimToRow, moveAnimToCol;
    private float moveAnimProgress;

    public void setReviewMode(boolean review) {
        reviewMode = review;
        requestLayout();
    }

    /**
     * Draw the piece now sitting at toRow/toCol on a short path from its previous square.
     * The caller must have applied the move already; this view never changes the model.
     */
    public void animateMove(int fromRow, int fromCol, int toRow, int toCol) {
        if (moveAnimator != null) {
            moveAnimator.cancel();
            moveAnimator = null;
        }
        moveAnimating = false;
        if (board == null || !inside(fromRow, fromCol) || !inside(toRow, toCol)
                || board.get(toRow, toCol) == null || !ValueAnimator.areAnimatorsEnabled()) {
            invalidate();
            return;
        }
        moveAnimFromRow = fromRow;
        moveAnimFromCol = fromCol;
        moveAnimToRow = toRow;
        moveAnimToCol = toCol;
        moveAnimProgress = 0f;
        moveAnimating = true;
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(190);
        animator.setInterpolator(new DecelerateInterpolator(1.6f));
        animator.addUpdateListener(a -> {
            moveAnimProgress = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (moveAnimator == animation) {
                    moveAnimator = null;
                    moveAnimating = false;
                    invalidate();
                }
            }
        });
        moveAnimator = animator;
        animator.start();
    }

    /** Stop any in-flight move animation and draw the already-applied board state. */
    public void cancelMoveAnimation() {
        if (moveAnimator != null) {
            moveAnimator.cancel();
            moveAnimator = null;
        }
        moveAnimating = false;
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        tap.cancel();
        if (moveAnimator != null) {
            moveAnimator.cancel();
            moveAnimator = null;
        }
        moveAnimating = false;
        super.onDetachedFromWindow();
    }

    public BoardView(Context context) {
        this(context, null);
    }

    public BoardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        tap = new BoardTap(ViewConfiguration.get(context).getScaledTouchSlop());
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setColor(COLOR_LINE);

        coordPaint.setColor(COLOR_COORD);
        coordPaint.setTextAlign(Paint.Align.CENTER);

        piecePaint.setStyle(Paint.Style.FILL);

        pieceTextPaint.setTextAlign(Paint.Align.CENTER);
        pieceTextPaint.setTypeface(android.graphics.Typeface.SERIF);
        river.setTypeface(android.graphics.Typeface.SERIF);
        setClipToOutline(true);

        arrowPaint.setStyle(Paint.Style.STROKE);
        arrowPaint.setStrokeCap(Paint.Cap.ROUND);

        markPaint.setStyle(Paint.Style.STROKE);
        markPaint.setStrokeCap(Paint.Cap.ROUND);

        hintPaint.setStyle(Paint.Style.STROKE);


    }

    /** 设置「第一击选中」的点；{@code has} 为 false 时清除。 */
    public void setSelection(boolean has, int row, int col) {
        tap.cancel();
        this.hasSelection = has;
        this.selectedRow = row;
        this.selectedCol = col;
        invalidate();
    }

    /** 设置「预选（待第二击确认）」的点；{@code has} 为 false 时清除。 */
    public void setPending(boolean has, int row, int col) {
        tap.cancel();
        this.hasPending = has;
        this.pendingRow = row;
        this.pendingCol = col;
        invalidate();
    }

    public void setBoard(Board board) {
        tap.cancel();
        this.board = board;
        invalidate();
    }

    public void setArrowSet(ArrowSet arrows) {
        this.arrows = arrows;
        invalidate();
    }

    /**
     * 设置象棋局势提示（安全吃子标记）。{@code null} 表示不画任何提示。
     *
     * <p>提示由模型层按局面算好并缓存，视图只负责画，不在绘制时做任何判定。
     */
    public void setHints(XiangqiHint hints) {
        this.hints = hints;
        invalidate();
    }

    public void setOnBoardTouchListener(OnBoardTouchListener listener) {
        tap.cancel();
        this.touchListener = listener;
    }

    /**
     * 切换 180° 视角（五子棋、象棋通用）。
     *
     * <p>只改映射并重绘：不碰棋盘数据、不碰引擎、不触发任何回调，也不改变棋盘的
     * 位置与尺寸（{@link BoardFrame} 的边距、格距都只由视口与棋盘规模决定）。
     */
    public void setFlipped(boolean flipped) {
        if (this.flipped == flipped) {
            return;
        }
        tap.cancel();
        this.flipped = flipped;
        invalidate();
    }

    /** 当前是否为 180° 视角。 */
    public boolean isFlipped() {
        return flipped;
    }

    public Board board() {
        return board;
    }

    /**
     * 当前尺寸 / 棋盘 / 翻转状态对应的映射；只有输入真的变了才重建。
     *
     * <p>绘制与命中都从这里取，保证同一次交互里「画在哪」与「点在哪」用的是同一份几何。
     */
    private BoardFrame frame() {
        int rows = board == null ? 1 : board.rows();
        int cols = board == null ? 1 : board.cols();
        BoardFrame f = frame;
        if (f == null || f.width() != getWidth() || f.height() != getHeight()
                || f.rows() != Math.max(1, rows) || f.cols() != Math.max(1, cols)
                || f.flipped() != flipped) {
            f = BoardFrame.of(getWidth(), getHeight(), rows, cols, flipped);
            frame = f;
        }
        return f;
    }

    @Override
    public float centerX(int col) {
        return frame().centerX(col);
    }

    @Override
    public float centerY(int row) {
        return frame().centerY(row);
    }

    @Override
    public float cellSize() {
        return frame().cellSize();
    }

    @Override
    public int[] locate(float x, float y) {
        if (board == null) {
            return null;
        }
        return frame().locate(x, y);
    }

    @Override
    public String coordinateLabel(int row, int col, Board target) {
        return BoardFrame.labelFor(row, col, target);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        int modeW = MeasureSpec.getMode(widthMeasureSpec);
        int modeH = MeasureSpec.getMode(heightMeasureSpec);
        if (modeW == MeasureSpec.UNSPECIFIED) width = getSuggestedMinimumWidth();
        if (modeH == MeasureSpec.UNSPECIFIED) height = Math.round(width * 1.16f);
        // wrap_content 的 FrameLayout 提供上限；木面与棋线一起等比缩放。
        int widthLimit = reviewMode ? Math.round(width * 0.84f) : width;
        int w = Math.min(widthLimit, Math.round(height / 1.16f));
        setMeasuredDimension(modeW == MeasureSpec.EXACTLY ? width : w,
                modeH == MeasureSpec.EXACTLY ? height : Math.min(height, Math.round(w * 1.16f)));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (board == null) {
            return;
        }
        computeGeometry();
        if (board.kind() == BoardKind.XIANGQI) {
            drawXiangqiGrid(canvas);
        } else {
            drawGomokuGrid(canvas);
        }
        drawCoordinates(canvas);
        drawPieces(canvas);
        drawHintMarks(canvas);
        drawSelectionMark(canvas, hasSelection, selectedRow, selectedCol, false);
        drawSelectionMark(canvas, hasPending, pendingRow, pendingCol, true);
        drawArrows(canvas);
    }

    /**
     * 画选中/预选高亮。
     *
     * @param dashed true 表示预选（尚未生效，虚线 + 小方点），false 表示已选中（实线粗环）
     */
    private void drawSelectionMark(Canvas canvas, boolean show, int row, int col, boolean dashed) {
        if (!show || !inside(row, col)) {
            return;
        }
        float cell = cellSize();
        float cx = centerX(col);
        float cy = centerY(row);
        markPaint.setColor(COLOR_HIGHLIGHT);
        markPaint.setStrokeWidth(Math.max(2f, cell * 0.08f));
        if (dashed) {
            if (dashSize != cell && cell > 0f) {
                dashSize = cell;
                selectionDash = new android.graphics.DashPathEffect(
                        new float[]{cell * 0.16f, cell * 0.12f}, 0f);
            }
            markPaint.setPathEffect(selectionDash);
            markPaint.setStyle(Paint.Style.STROKE);
            canvas.drawCircle(cx, cy, cell * 0.48f, markPaint);
            markPaint.setPathEffect(null);
            canvas.drawCircle(cx, cy, Math.max(2.5f, cell * 0.07f), markPaint);
            return;
        }
        markPaint.setPathEffect(null);
        markPaint.setStyle(Paint.Style.STROKE);
        canvas.drawCircle(cx, cy, cell * 0.47f, markPaint);
        float arm = cell * 0.16f;
        canvas.drawLine(cx - arm, cy, cx + arm, cy, markPaint);
        canvas.drawLine(cx, cy - arm, cx, cy + arm, markPaint);
    }

    /**
     * 画安全吃子标记：绿框 = 我方能安全吃、红框 = 我方正被对方安全吃。
     *
     * <p>固定为贴着棋子外沿的细描边：半径与线宽都不随棋子类型或箭头状态变化，
     * 保证相邻棋子的框不会互相压到、也不会盖住棋子文字。
     */
    private void drawHintMarks(Canvas canvas) {
        if (hints == null || hints.isEmpty() || board == null) {
            return;
        }
        float cell = cellSize();
        float radius = cell * 0.43f;
        float width = Math.max(1.5f, cell * 0.04f);
        hintPaint.setStrokeWidth(width);
        for (int row = 0; row < board.rows(); row++) {
            for (int col = 0; col < board.cols(); col++) {
                int kind = hints.kindAt(row, col);
                if (kind == XiangqiHint.NONE || board.get(row, col) == null) {
                    continue;
                }
                hintPaint.setColor(kind == XiangqiHint.SAFE_TARGET
                        ? COLOR_SAFE_TARGET : COLOR_UNDER_ATTACK);
                canvas.drawCircle(centerX(col), centerY(row), radius, hintPaint);
            }
        }
    }

    private void computeGeometry() {
        BoardFrame f = frame();
        linePaint.setStrokeWidth(Math.max(1.3f, f.cellSize() * 0.022f));
        coordPaint.setTextSize(f.labelTextSize());
        arrowPaint.setStrokeWidth(Math.max(3f, f.cellSize() * 0.09f));
    }

    private void drawGomokuGrid(Canvas canvas) {
        BoardFrame f = frame();
        float right = f.right();
        float bottom = f.bottom();
        for (int r = 0; r < board.rows(); r++) {
            canvas.drawLine(f.left(), f.centerY(r), right, f.centerY(r), linePaint);
        }
        for (int c = 0; c < board.cols(); c++) {
            canvas.drawLine(f.centerX(c), f.top(), f.centerX(c), bottom, linePaint);
        }
        // 星位：五子棋 15×15 的 5 个标准星位
        star.setColor(COLOR_LINE);
        star.setStyle(Paint.Style.FILL);
        float radius = Math.max(2f, f.cellSize() * 0.09f);
        for (int r : starIndex) {
            for (int c : starIndex) {
                canvas.drawCircle(f.centerX(c), f.centerY(r), radius, star);
            }
        }
    }

    private void drawXiangqiGrid(Canvas canvas) {
        BoardFrame f = frame();
        float cell = f.cellSize();
        float right = f.right();
        float bottom = f.bottom();
        // 横线：10 条
        float framePad=cell*.072f;
        linePaint.setStyle(Paint.Style.STROKE);
        canvas.drawRect(f.left()-framePad,f.top()-framePad,right+framePad,bottom+framePad,linePaint);
        for (int r = 0; r < board.rows(); r++) {
            canvas.drawLine(f.left(), f.centerY(r), right, f.centerY(r), linePaint);
        }
        // 竖线：两侧贯通，中间在河界处断开。
        // 断口按物理上下取（riverGap），翻转后第 4/5 行的上下位置互换，断口仍在正中。
        float[] gap = f.riverGap(4);
        for (int c = 0; c < board.cols(); c++) {
            float x = f.centerX(c);
            if (c == 0 || c == board.cols() - 1) {
                canvas.drawLine(x, f.top(), x, bottom, linePaint);
            } else {
                canvas.drawLine(x, f.top(), x, gap[0], linePaint);
                canvas.drawLine(x, gap[1], x, bottom, linePaint);
            }
        }
        // 九宫斜线
        canvas.drawLine(f.centerX(3), f.centerY(0), f.centerX(5), f.centerY(2), linePaint);
        canvas.drawLine(f.centerX(5), f.centerY(0), f.centerX(3), f.centerY(2), linePaint);
        canvas.drawLine(f.centerX(3), f.centerY(7), f.centerX(5), f.centerY(9), linePaint);
        canvas.drawLine(f.centerX(5), f.centerY(7), f.centerX(3), f.centerY(9), linePaint);
        for(int rank=2;rank<=7;rank++){
            if(rank==4 || rank==5)continue;
            boolean cannon=rank==2 || rank==7;
            for(int file=cannon?1:0;file<9;file+=cannon?6:2){
                float x=f.centerX(file),y=f.centerY(rank);
                for(int dx=-1;dx<=1;dx+=2)for(int dy=-1;dy<=1;dy+=2){
                    if(x+dx*cell*.16f<f.left() || x+dx*cell*.16f>right)continue;
                    float cornerX=x+dx*cell*.055f,cornerY=y+dy*cell*.055f;
                    canvas.drawLine(cornerX,cornerY,x+dx*cell*.16f,cornerY,linePaint);
                    canvas.drawLine(cornerX,cornerY,cornerX,y+dy*cell*.16f,linePaint);
                }
            }
        }
        // 河界文字：钉在物理左右两半，不随视角镜像；字形本身不旋转，始终直立
        river.setColor(COLOR_COORD);
        river.setTextAlign(Paint.Align.CENTER);
        river.setTextSize(Math.max(12f, cell * 0.52f));
        float riverY = (f.centerY(4) + f.centerY(5)) / 2f + river.getTextSize() * 0.35f;
        canvas.drawText("楚 河", f.riverLeftTextX(), riverY, river);
        canvas.drawText("汉 界", f.riverRightTextX(), riverY, river);
    }

    private void drawCoordinates(Canvas canvas) {
        BoardFrame f = frame();
        boolean isGomoku = board.kind() == BoardKind.GOMOKU;
        if (!isGomoku) {
            coordPaint.setTextSize(f.cellSize() * 0.25f);
            for (int c = 0; c < board.cols(); c++) {
                String red = RED_FILES[c];
                String black = NUMBERS[c];
                canvas.drawText(flipped ? red : black, f.centerX(c), f.top() - f.cellSize() * 0.5f, coordPaint);
                canvas.drawText(flipped ? black : red, f.centerX(c), f.columnLabelBaselineY() - 2f, coordPaint);
            }
            return;
        }
        // 列标：贴在物理下边（锚点与视角无关，翻转后不会跑到棋盘顶上）
        float y = f.columnLabelBaselineY();
        for (int c = 0; c < board.cols(); c++) {
            canvas.drawText(isGomoku ? LETTERS[c] : NUMBERS[c],
                    f.centerX(c), y, coordPaint);
        }
        // 行标：贴在物理左边，右对齐；数字随行号镜像
        left.set(coordPaint);
        left.setTextAlign(Paint.Align.RIGHT);
        for (int r = 0; r < board.rows(); r++) {
            canvas.drawText(isGomoku ? NUMBERS[r] : String.valueOf(r),
                    f.rowLabelRightX(),
                    f.centerY(r) + coordPaint.getTextSize() * 0.35f, left);
        }
    }

    private void drawPieces(Canvas canvas) {
        float cell = cellSize();
        boolean isGomoku = board.kind() == BoardKind.GOMOKU;
        float radius = cell * (isGomoku ? 0.44f : 0.43f);
        pieceTextPaint.setTextSize(radius * 1.23f);
        pieceTextPaint.getFontMetrics(pieceMetrics);
        float baselineOffset = (pieceMetrics.ascent + pieceMetrics.descent) / 2f;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Math.max(1.2f, cell * 0.03f));
        ring.setColor(COLOR_PIECE_RING);

        Piece moving = null;
        if (moveAnimating) moving = board.get(moveAnimToRow, moveAnimToCol);
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                Piece p = board.get(r, c);
                if (p == null) {
                    continue;
                }
                if (moving != null && r == moveAnimToRow && c == moveAnimToCol) {
                    continue;
                }
                drawPieceGlyph(canvas, p, centerX(c), centerY(r), cell, radius,
                        isGomoku, baselineOffset);
            }
        }
        if (moving != null) {
            float x1 = centerX(moveAnimFromCol);
            float y1 = centerY(moveAnimFromRow);
            float x2 = centerX(moveAnimToCol);
            float y2 = centerY(moveAnimToRow);
            float progress = Math.max(0f, Math.min(1f, moveAnimProgress));
            drawPieceGlyph(canvas, moving, x1 + (x2 - x1) * progress,
                    y1 + (y2 - y1) * progress, cell, radius, isGomoku, baselineOffset);
        }
    }

    private void drawPieceGlyph(Canvas canvas, Piece p, float cx, float cy, float cell,
                                float radius, boolean isGomoku, float baselineOffset) {
        if (isGomoku) {
            piecePaint.setColor(p.kind() == Piece.Kind.BLACK
                    ? COLOR_BLACK_PIECE : COLOR_WHITE_PIECE);
            canvas.drawCircle(cx, cy, radius, piecePaint);
            ring.setColor(COLOR_PIECE_RING);
            canvas.drawCircle(cx, cy, radius, ring);
            return;
        }
        int ink = p.kind() == Piece.Kind.BLACK ? COLOR_BLACK_PIECE : COLOR_RED_PIECE;
        piecePaint.setColor(0x4D61370F);
        canvas.drawCircle(cx, cy + cell * 0.072f, radius, piecePaint);
        piecePaint.setColor(0xFFC29151);
        canvas.drawCircle(cx, cy + cell * 0.037f, radius, piecePaint);
        piecePaint.setColor(COLOR_BOARD_BG);
        canvas.drawCircle(cx, cy, radius, piecePaint);
        ring.setColor(0xFFB6844B);
        ring.setStrokeWidth(Math.max(1f, cell * 0.014f));
        canvas.drawCircle(cx, cy, radius, ring);
        ring.setColor(ink);
        canvas.drawCircle(cx, cy, radius * 0.84f, ring);
        pieceTextPaint.setColor(ink);
        float baseline = cy - baselineOffset;
        canvas.drawText(p.displayName(), cx, baseline, pieceTextPaint);
    }

    private void drawArrows(Canvas canvas) {
        if (arrows == null || arrows.isEmpty() || board == null) {
            return;
        }
        float cell = cellSize();
        for (BoardArrow a : arrows.arrows()) {
            if (!inside(a.fromRow(), a.fromCol()) || !inside(a.toRow(), a.toCol())) {
                continue;
            }
            float x1 = centerX(a.fromCol());
            float y1 = centerY(a.fromRow());
            float x2 = centerX(a.toCol());
            float y2 = centerY(a.toRow());
            arrowPaint.setColor(a.colorArgb() == 0 ? COLOR_ARROW : a.colorArgb());
            float dx = x2 - x1;
            float dy = y2 - y1;
            float len = (float) Math.hypot(dx, dy);
            if (len < 1f) {
                continue;
            }
            float ux = dx / len;
            float uy = dy / len;
            float head = Math.max(cell * 0.28f, 12f);
            if(a.colorArgb()==0xff007668){
                ring.setStyle(Paint.Style.STROKE);ring.setColor(a.colorArgb());
                ring.setStrokeWidth(Math.max(1f,cell*.04f));
                canvas.drawCircle(x1,y1,cell*.47f,ring);
                canvas.drawCircle(x2,y2,cell*.25f,ring);
            }
            float startX = x1 + ux * cell * 0.47f;
            float startY = y1 + uy * cell * 0.47f;
            float endX = x2 - ux * cell * 0.20f;
            float endY = y2 - uy * cell * 0.20f;
            canvas.drawLine(startX, startY, endX, endY, arrowPaint);
            arrowPath.reset();
            arrowPath.moveTo(endX, endY);
            arrowPath.lineTo(endX - ux * head + uy * head * 0.5f,
                    endY - uy * head - ux * head * 0.5f);
            arrowPath.lineTo(endX - ux * head - uy * head * 0.5f,
                    endY - uy * head + ux * head * 0.5f);
            arrowPath.close();
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(arrowPaint.getColor());
            canvas.drawPath(arrowPath, fill);

            if (a.label() != null && !a.label().isEmpty()) {
                label.setColor(arrowPaint.getColor());
                label.setTextAlign(Paint.Align.CENTER);
                label.setTextSize(Math.max(11f, cell * 0.42f));
                canvas.drawText(a.label(), endX, endY - cell * 0.25f, label);
            }
        }
    }

    private boolean inside(int row, int col) {
        return row >= 0 && row < board.rows() && col >= 0 && col < board.cols();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (board == null || !isEnabled()) {
            tap.cancel();
            return false;
        }
        int action = event.getActionMasked();
        if (event.getPointerCount() != 1 || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            tap.cancel();
            return true;
        }
        int id = event.getPointerId(0);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                tap.down(frame(), id, event.getX(), event.getY());
                return true;
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_UP:
                // 系统可能合并连续采样，不能漏掉抬手前已经滑出过的轨迹。
                for (int i = 0; i < event.getHistorySize(); i++) {
                    tap.move(id, event.getHistoricalX(i), event.getHistoricalY(i));
                }
                if (action == MotionEvent.ACTION_MOVE) {
                    tap.move(id, event.getX(), event.getY());
                    return true;
                }
                int[] hit = tap.up(frame(), id, event.getX(), event.getY());
                if (hit != null) {
                    performClick();
                    if (touchListener != null) {
                        touchListener.onPointTapped(hit[0], hit[1]);
                    }
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
