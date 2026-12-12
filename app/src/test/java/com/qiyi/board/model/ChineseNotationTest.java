package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 中文记谱：标准开局着法、前后/中消歧、非法与无法解析、整段棋谱重放与失败定位。
 *
 * <p>断言全部落在现有的棋盘坐标、FEN 与行棋方上，不引入新依赖；本类只测
 * {@link ChineseNotation} 与 {@link XiangqiRules} 的契约，不碰视图与引擎。
 */
public class ChineseNotationTest {

    /** 标准开局 FEN（与 XiangqiBoardTest 的摆法一致）。 */
    private static final String INITIAL_FEN =
            "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR w - - 0 1";

    // ------------------------------------------------------------ 标准开局四例

    @Test
    public void 标准开局炮二平五走子换手且只需一次撤销() {
        XiangqiBoard board = initial();
        // 红炮在 (7,7)：纵线 9-7=2；平五 → 列 9-5=4
        assertEquals("炮二平五", ChineseNotation.toNotation(board, 7, 7, 7, 4));
        assertEquals(new ChineseNotation.Move(7, 7, 7, 4),
                ChineseNotation.parse(board, "炮二平五"));

        ChineseNotation.Result result = ChineseNotation.apply(board, "炮二平五");
        assertTrue(result.message, result.ok);
        assertNull(result.message);
        assertEquals(1, result.appliedCount);
        assertEquals(0, result.failedIndex);
        assertNull(result.failedToken);
        assertEquals(new ChineseNotation.Move(7, 7, 7, 4), result.move);

        assertNull(board.get(7, 7));
        assertPiece(board, 7, 4, Piece.Kind.RED, Piece.XiangqiType.CANNON);
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertEquals("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR b - - 0 1",
                Fen.encode(board));

        // 源点 + 目标点 + 换手合并成一次撤销
        board.undo();
        assertEquals(INITIAL_FEN, Fen.encode(board));
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertFalse(board.canUndo());
    }

    @Test
    public void 标准开局马8进7按黑方记法走子() {
        XiangqiBoard board = initial();
        assertTrue(ChineseNotation.apply(board, "炮二平五").ok);
        // 黑马在 (0,7)：纵线 7+1=8；进七 → 列 7-1=6，黑方向行号增大 → 2
        assertEquals("馬8进7", ChineseNotation.toNotation(board, 0, 7, 2, 6));
        assertEquals(new ChineseNotation.Move(0, 7, 2, 6),
                ChineseNotation.parse(board, "马8进7"));

        ChineseNotation.Result result = ChineseNotation.apply(board, "马8进7");
        assertTrue(result.message, result.ok);
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertPiece(board, 2, 6, Piece.Kind.BLACK, Piece.XiangqiType.HORSE);
        assertEquals("rnbakab1r/9/1c4nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR w - - 0 1",
                Fen.encode(board));
    }

    @Test
    public void 黑车2退3向本方底线退三行() {
        XiangqiBoard board = emptyBoard(Piece.Kind.BLACK);
        put(board, 5, 1, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        board.clearHistory();
        // 黑车在 (5,1)：纵线 1+1=2；退三 → 行号减小 3
        assertEquals("車2退3", ChineseNotation.toNotation(board, 5, 1, 2, 1));
        assertEquals(new ChineseNotation.Move(5, 1, 2, 1),
                ChineseNotation.parse(board, "车2退3"));

        ChineseNotation.Result result = ChineseNotation.apply(board, "车2退3");
        assertTrue(result.message, result.ok);
        assertNull(board.get(5, 1));
        assertPiece(board, 2, 1, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        assertEquals(Piece.Kind.RED, board.sideToMove());
    }

    @Test
    public void 红马三进四用目标纵线表示() {
        XiangqiBoard board = emptyBoard(Piece.Kind.RED);
        put(board, 9, 6, Piece.Kind.RED, Piece.XiangqiType.HORSE);
        board.clearHistory();
        // 红马在 (9,6)：纵线 9-6=3；进四 → 目标列 9-4=5，马走日 → 行号减小 2
        assertEquals("馬三进四", ChineseNotation.toNotation(board, 9, 6, 7, 5));
        assertEquals(new ChineseNotation.Move(9, 6, 7, 5),
                ChineseNotation.parse(board, "马三进四"));

        ChineseNotation.Result result = ChineseNotation.apply(board, "马三进四");
        assertTrue(result.message, result.ok);
        assertPiece(board, 7, 5, Piece.Kind.RED, Piece.XiangqiType.HORSE);
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
    }

    // ------------------------------------------------------------ 前后消歧

    @Test
    public void 同线两马用前后区分() {
        XiangqiBoard board = twoRedHorsesOnFileFour();
        // 红四路（列 5）两个马：行号更小的那个算「前马」
        assertEquals("前馬退六", ChineseNotation.toNotation(board, 6, 5, 7, 3));
        assertEquals("后馬进六", ChineseNotation.toNotation(board, 9, 5, 8, 3));
        assertEquals(new ChineseNotation.Move(6, 5, 7, 3),
                ChineseNotation.parse(board, "前马退六"));
        assertEquals(new ChineseNotation.Move(9, 5, 8, 3),
                ChineseNotation.parse(board, "后马进六"));

        ChineseNotation.Result front = ChineseNotation.apply(board, "前马退六");
        assertTrue(front.message, front.ok);
        assertPiece(board, 7, 3, Piece.Kind.RED, Piece.XiangqiType.HORSE);
        assertNull(board.get(6, 5));

        XiangqiBoard second = twoRedHorsesOnFileFour();
        ChineseNotation.Result back = ChineseNotation.apply(second, "后马进六");
        assertTrue(back.message, back.ok);
        assertPiece(second, 8, 3, Piece.Kind.RED, Piece.XiangqiType.HORSE);
        assertNull(second.get(9, 5));
    }

    @Test
    public void 同线两炮用前后区分() {
        XiangqiBoard board = twoRedCannonsOnFileFive();
        assertEquals("前炮退二", ChineseNotation.toNotation(board, 3, 4, 5, 4));
        assertEquals("后炮进三", ChineseNotation.toNotation(board, 7, 4, 4, 4));
        assertEquals(new ChineseNotation.Move(3, 4, 5, 4),
                ChineseNotation.parse(board, "前炮退二"));
        assertEquals(new ChineseNotation.Move(7, 4, 4, 4),
                ChineseNotation.parse(board, "后炮进三"));

        ChineseNotation.Result front = ChineseNotation.apply(board, "前炮退二");
        assertTrue(front.message, front.ok);
        assertPiece(board, 5, 4, Piece.Kind.RED, Piece.XiangqiType.CANNON);

        XiangqiBoard second = twoRedCannonsOnFileFive();
        ChineseNotation.Result back = ChineseNotation.apply(second, "后炮进三");
        assertTrue(back.message, back.ok);
        assertPiece(second, 4, 4, Piece.Kind.RED, Piece.XiangqiType.CANNON);
    }

    @Test
    public void 同线多子未写前后视为无法解析() {
        XiangqiBoard board = twoRedCannonsOnFileFive();
        assertNull(ChineseNotation.parse(board, "炮五进三"));
        ChineseNotation.Result result = ChineseNotation.apply(board, "炮五进三");
        assertFalse(result.ok);
        assertNotNull(result.message);
        assertTrue(result.message, result.message.contains("前/后"));
        assertEquals(0, result.appliedCount);
        assertEquals(1, result.failedIndex);
        assertEquals("炮五进三", result.failedToken);
    }

    // ------------------------------------------------------------ 兵卒多子

    @Test
    public void 同线三兵用前中后() {
        XiangqiBoard board = threeRedSoldiersOnFileFive();
        assertEquals("前兵进一", ChineseNotation.toNotation(board, 2, 4, 1, 4));
        assertEquals("中兵平四", ChineseNotation.toNotation(board, 4, 4, 4, 5));
        assertEquals("后兵进一", ChineseNotation.toNotation(board, 6, 4, 5, 4));
        assertEquals(new ChineseNotation.Move(2, 4, 1, 4),
                ChineseNotation.parse(board, "前兵进一"));
        assertEquals(new ChineseNotation.Move(4, 4, 4, 5),
                ChineseNotation.parse(board, "中兵平四"));
        assertEquals(new ChineseNotation.Move(6, 4, 5, 4),
                ChineseNotation.parse(board, "后兵进一"));

        ChineseNotation.Result front = ChineseNotation.apply(board, "前兵进一");
        assertTrue(front.message, front.ok);
        assertPiece(board, 1, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);

        XiangqiBoard second = threeRedSoldiersOnFileFive();
        ChineseNotation.Result middle = ChineseNotation.apply(second, "中兵平四");
        assertTrue(middle.message, middle.ok);
        assertPiece(second, 4, 5, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);

        XiangqiBoard third = threeRedSoldiersOnFileFive();
        ChineseNotation.Result back = ChineseNotation.apply(third, "后兵进一");
        assertTrue(back.message, back.ok);
        assertPiece(third, 5, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
    }

    @Test
    public void 同线三卒用前中后且数字用阿拉伯数字() {
        XiangqiBoard board = threeBlackSoldiersOnFileFive();
        // 黑方「前」是靠近红方的那一个（行号更大）
        assertEquals("前卒进1", ChineseNotation.toNotation(board, 7, 4, 8, 4));
        assertEquals("中卒平4", ChineseNotation.toNotation(board, 5, 4, 5, 3));
        assertEquals("后卒进1", ChineseNotation.toNotation(board, 3, 4, 4, 4));
        assertEquals(new ChineseNotation.Move(7, 4, 8, 4),
                ChineseNotation.parse(board, "前卒进1"));
        assertEquals(new ChineseNotation.Move(5, 4, 5, 3),
                ChineseNotation.parse(board, "中卒平4"));
        assertEquals(new ChineseNotation.Move(3, 4, 4, 4),
                ChineseNotation.parse(board, "后卒进1"));
        // 黑方也接受汉字数字
        assertEquals(new ChineseNotation.Move(7, 4, 8, 4),
                ChineseNotation.parse(board, "前卒进一"));

        ChineseNotation.Result front = ChineseNotation.apply(board, "前卒进1");
        assertTrue(front.message, front.ok);
        assertPiece(board, 8, 4, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);

        XiangqiBoard second = threeBlackSoldiersOnFileFive();
        ChineseNotation.Result middle = ChineseNotation.apply(second, "中卒平4");
        assertTrue(middle.message, middle.ok);
        assertPiece(second, 5, 3, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);

        XiangqiBoard third = threeBlackSoldiersOnFileFive();
        ChineseNotation.Result back = ChineseNotation.apply(third, "后卒进1");
        assertTrue(back.message, back.ok);
        assertPiece(third, 4, 4, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
    }

    @Test
    public void 同线四兵用前二三四() {
        XiangqiBoard board = emptyBoard(Piece.Kind.RED);
        put(board, 8, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        put(board, 6, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        put(board, 4, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        put(board, 2, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        board.clearHistory();

        assertEquals("前兵进一", ChineseNotation.toNotation(board, 2, 4, 1, 4));
        assertEquals("二兵进一", ChineseNotation.toNotation(board, 4, 4, 3, 4));
        assertEquals("三兵进一", ChineseNotation.toNotation(board, 6, 4, 5, 4));
        assertEquals("四兵进一", ChineseNotation.toNotation(board, 8, 4, 7, 4));
        assertEquals(new ChineseNotation.Move(4, 4, 3, 4),
                ChineseNotation.parse(board, "二兵进一"));
        assertEquals(new ChineseNotation.Move(8, 4, 7, 4),
                ChineseNotation.parse(board, "四兵进一"));
    }

    // ------------------------------------------------------------ 失败原因

    @Test
    public void 解析成功但走法非法时报告不符合规则() {
        XiangqiBoard board = initial();
        // 解析只看记谱指向哪一步：炮二平九能算出坐标
        assertEquals(new ChineseNotation.Move(7, 7, 7, 0),
                ChineseNotation.parse(board, "炮二平九"));

        ChineseNotation.Result result = ChineseNotation.apply(board, "炮二平九");
        assertFalse(result.ok);
        assertNotNull(result.message);
        assertTrue(result.message, result.message.contains("不符合象棋规则"));
        assertEquals(0, result.appliedCount);
        assertEquals(1, result.failedIndex);
        assertEquals("炮二平九", result.failedToken);
        assertEquals(INITIAL_FEN, Fen.encode(board));
        assertEquals(Piece.Kind.RED, board.sideToMove());
    }

    @Test
    public void 无法解析的记谱给出原因且不动盘面() {
        String[] texts = {"炮二平十", "炮二平", "炮二", "xyz", "炮二平五子"};
        for (String text : texts) {
            XiangqiBoard board = initial();
            assertNull(text, ChineseNotation.parse(board, text));
            ChineseNotation.Result result = ChineseNotation.apply(board, text);
            assertFalse(text, result.ok);
            assertNotNull(text, result.message);
            assertTrue(text + " → " + result.message, result.message.contains("无法解析"));
            assertEquals(text, 0, result.appliedCount);
            assertEquals(text, 1, result.failedIndex);
            assertEquals(text, text, result.failedToken);
            assertEquals(text, INITIAL_FEN, Fen.encode(board));
        }
    }

    @Test
    public void 记谱棋子与行棋方不符时报轮到谁() {
        XiangqiBoard board = initial();
        ChineseNotation.Result result = ChineseNotation.apply(board, "卒7进1");
        assertFalse(result.ok);
        assertNotNull(result.message);
        assertTrue(result.message, result.message.contains("轮到红方"));
        assertTrue(result.message, result.message.contains("黑方"));
        assertEquals(INITIAL_FEN, Fen.encode(board));

        XiangqiBoard blackToMove = initial();
        assertTrue(ChineseNotation.apply(blackToMove, "炮二平五").ok);
        ChineseNotation.Result wrong = ChineseNotation.apply(blackToMove, "帅五平四");
        assertFalse(wrong.ok);
        assertTrue(wrong.message, wrong.message.contains("轮到黑方"));
        assertTrue(wrong.message, wrong.message.contains("红方"));
    }

    @Test
    public void 上下是进退的别称() {
        XiangqiBoard board = initial();
        assertEquals(new ChineseNotation.Move(7, 7, 4, 7),
                ChineseNotation.parse(board, "炮二上三"));
        ChineseNotation.Result result = ChineseNotation.apply(board, "炮二上三");
        assertTrue(result.message, result.ok);
        assertPiece(board, 4, 7, Piece.Kind.RED, Piece.XiangqiType.CANNON);

        XiangqiBoard second = emptyBoard(Piece.Kind.RED);
        put(second, 3, 7, Piece.Kind.RED, Piece.XiangqiType.CANNON);
        second.clearHistory();
        assertEquals(new ChineseNotation.Move(3, 7, 6, 7),
                ChineseNotation.parse(second, "炮二下三"));
        ChineseNotation.Result down = ChineseNotation.apply(second, "炮二下三");
        assertTrue(down.message, down.ok);
        assertPiece(second, 6, 7, Piece.Kind.RED, Piece.XiangqiType.CANNON);
    }

    @Test
    public void 生成记谱无法表示时返回null() {
        XiangqiBoard board = initial();
        assertNull(ChineseNotation.toNotation(board, 5, 5, 4, 4));  // 起点无子
        assertNull(ChineseNotation.toNotation(board, 7, 7, 7, 7));  // 原地不动
        assertNull(ChineseNotation.toNotation(board, -1, 0, 0, 0)); // 越界
        assertNull(ChineseNotation.toNotation(board, 9, 0, 7, 1));  // 车走斜线
        assertNull(ChineseNotation.toNotation(null, 9, 0, 8, 0));
    }

    @Test public void 注释和回合号不进入实际成功前缀() {
        XiangqiBoard board = initial();
        ChineseNotation.Result result = ChineseNotation.replay(board,
                "1. 炮二平五 [旁注] {注} 马8进7 2、炮五进五 马2进3", true);
        assertFalse(result.ok);
        assertEquals(3, result.failedIndex);
        assertEquals(java.util.Arrays.asList("炮二平五", "马8进7"), result.appliedTokens);
        String saved = Fen.encode(board);
        board.setSideToMove(Piece.Kind.BLACK);
        board.undo();
        assertEquals(saved, Fen.encode(board));
        board.undo();
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        board.undo();
        assertEquals(INITIAL_FEN, Fen.encode(board));
        assertFalse(board.canUndo());
    }

    @Test public void 空谱与非法首手不改变已恢复的局面() throws Exception {
        XiangqiBoard board = initial();
        String saved = "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR b - - 0 1";
        Fen.decodeInto(saved, board);
        board.clearHistory();
        for (String text : new String[]{"1. [注] {旁注}", "炮二平九"}) {
            assertTrue(ChineseNotation.replay(board, text, true).appliedTokens.isEmpty());
            assertEquals(saved, Fen.encode(board));
            assertFalse(board.canUndo());
        }
        assertEquals(java.util.Collections.singletonList("马8进7"),
                ChineseNotation.replay(board, "【续】马8进7", false).appliedTokens);
        board.undo();
        assertEquals(saved, Fen.encode(board));
    }

    // ------------------------------------------------------------ 整段重放

    @Test
    public void 整段棋谱从标准开局重放() {
        XiangqiBoard board = new XiangqiBoard();
        String transcript = "1. 炮二平五 马8进7\n"
                + "2. 马二进三 车9平8\n"
                + "3. 车一平二 马2进3\n";
        ChineseNotation.Result result = ChineseNotation.replay(board, transcript, true);
        assertTrue(result.message, result.ok);
        assertEquals(6, result.appliedCount);
        assertEquals(0, result.failedIndex);
        assertNull(result.message);
        assertNull(result.failedToken);
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertEquals("r1bakabr1/9/1cn3nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C1N2/9/RNBAKABR1 w - - 0 1",
                Fen.encode(board));
    }

    @Test
    public void 接续重放接在当前局面上() {
        XiangqiBoard board = new XiangqiBoard();
        assertTrue(ChineseNotation.replay(board,
                "1. 炮二平五 马8进7 2. 马二进三 车9平8 3. 车一平二 马2进3", true).ok);
        String before = Fen.encode(board);

        ChineseNotation.Result result = ChineseNotation.replay(board, "炮五进四 炮8平9", false);
        assertTrue(result.message, result.ok);
        assertEquals(2, result.appliedCount);
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertEquals("r1bakabr1/9/1cn3n1c/p1p1C1p1p/9/9/P1P1P1P1P/1C4N2/9/RNBAKABR1 w - - 0 1",
                Fen.encode(board));
        assertFalse("接续重放必须真的继续走子", before.equals(Fen.encode(board)));
    }

    @Test
    public void 整段棋谱失败定位到具体第几手() {
        XiangqiBoard board = new XiangqiBoard();
        String transcript = "1. 炮二平五 马8进7\n2. 炮五进五 马2进3";
        ChineseNotation.Result result = ChineseNotation.replay(board, transcript, true);
        assertFalse(result.ok);
        assertEquals(2, result.appliedCount);
        assertEquals(3, result.failedIndex);
        assertEquals("炮五进五", result.failedToken);
        assertNotNull(result.message);
        assertTrue(result.message, result.message.contains("第 3 手"));
        // 已走成的两手保留在盘面上，不整体回滚
        assertEquals("rnbakab1r/9/1c4nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR w - - 0 1",
                Fen.encode(board));
    }

    @Test
    public void 第一手就失败时定位为一() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        board.clearHistory();
        ChineseNotation.Result result = ChineseNotation.replay(board, "1. 炮二平十 马8进7", true);
        assertFalse(result.ok);
        assertEquals(0, result.appliedCount);
        assertEquals(1, result.failedIndex);
        assertEquals("炮二平十", result.failedToken);
        assertEquals(INITIAL_FEN, Fen.encode(board));
    }

    @Test
    public void 重放忽略回合号与括号注释() {
        XiangqiBoard board = new XiangqiBoard();
        String transcript = "（红先）1、炮二平五（中炮） 马8进7\n"
                + "2．马二进三 【黑方】车9平8";
        ChineseNotation.Result result = ChineseNotation.replay(board, transcript, true);
        assertTrue(result.message, result.ok);
        assertEquals(4, result.appliedCount);
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertEquals("rnbakabr1/9/1c4nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C1N2/9/RNBAKAB1R w - - 0 1",
                Fen.encode(board));
    }

    @Test
    public void 空棋谱重放视为成功且清空撤销历史() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();   // 压入一条整盘快照，撤销历史非空
        assertTrue(board.canUndo());

        ChineseNotation.Result result = ChineseNotation.replay(board, "  \n ", true);
        assertTrue(result.message, result.ok);
        assertEquals(0, result.appliedCount);
        assertEquals(INITIAL_FEN, Fen.encode(board));
        assertTrue("空棋谱不得清掉原局的撤销历史", board.canUndo());
    }

    @Test
    public void 首手失败时原局原样保留() {
        XiangqiBoard board = initial();
        ChineseNotation.apply(board, "炮二平五");
        String before = Fen.encode(board);
        assertTrue("原局确实走过一手", board.canUndo());

        ChineseNotation.Result result = ChineseNotation.replay(board, "马三进四", true);
        assertFalse(result.ok);
        assertEquals(0, result.appliedCount);
        assertEquals(1, result.failedIndex);
        assertEquals(before, Fen.encode(board));
        assertTrue("第一手没走成，原局撤销历史仍在", board.canUndo());
    }

    @Test
    public void 同线五兵用前二三四五() {
        XiangqiBoard board = emptyBoard(Piece.Kind.RED);
        for (int row = 0; row <= 8; row += 2) {
            put(board, row, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        }
        board.clearHistory();
        board.setPlayMode(PlayMode.FREE_SETUP);

        // 红方「进」是行号减小：只有最前面那个兵无处可进，其余都往行号小的一侧走
        assertEquals("前兵退一", ChineseNotation.toNotation(board, 0, 4, 1, 4));
        assertEquals("二兵进一", ChineseNotation.toNotation(board, 2, 4, 1, 4));
        assertEquals("三兵进一", ChineseNotation.toNotation(board, 4, 4, 3, 4));
        assertEquals("四兵进一", ChineseNotation.toNotation(board, 6, 4, 5, 4));
        assertEquals("五兵进一", ChineseNotation.toNotation(board, 8, 4, 7, 4));
        assertEquals(new ChineseNotation.Move(8, 4, 7, 4),
                ChineseNotation.parse(board, "五兵进一"));
        assertEquals(new ChineseNotation.Move(2, 4, 1, 4),
                ChineseNotation.parse(board, "二兵进一"));
        // 五个子里没有「后」这一写法
        assertNull(ChineseNotation.parse(board, "后兵进一"));
    }

    // ------------------------------------------------------------ 辅助

    private static XiangqiBoard initial() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        board.clearHistory();
        return board;
    }

    private static XiangqiBoard emptyBoard(Piece.Kind side) {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.setSideToMove(side);
        board.clearHistory();
        return board;
    }

    private static XiangqiBoard twoRedHorsesOnFileFour() {
        XiangqiBoard board = emptyBoard(Piece.Kind.RED);
        put(board, 6, 5, Piece.Kind.RED, Piece.XiangqiType.HORSE);
        put(board, 9, 5, Piece.Kind.RED, Piece.XiangqiType.HORSE);
        board.clearHistory();
        return board;
    }

    private static XiangqiBoard twoRedCannonsOnFileFive() {
        XiangqiBoard board = emptyBoard(Piece.Kind.RED);
        put(board, 3, 4, Piece.Kind.RED, Piece.XiangqiType.CANNON);
        put(board, 7, 4, Piece.Kind.RED, Piece.XiangqiType.CANNON);
        board.clearHistory();
        return board;
    }

    private static XiangqiBoard threeRedSoldiersOnFileFive() {
        XiangqiBoard board = emptyBoard(Piece.Kind.RED);
        put(board, 2, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        put(board, 4, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        put(board, 6, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        board.clearHistory();
        return board;
    }

    private static XiangqiBoard threeBlackSoldiersOnFileFive() {
        XiangqiBoard board = emptyBoard(Piece.Kind.BLACK);
        put(board, 3, 4, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
        put(board, 5, 4, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
        put(board, 7, 4, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
        board.clearHistory();
        return board;
    }

    private static void put(XiangqiBoard board, int row, int col,
                            Piece.Kind side, Piece.XiangqiType type) {
        board.set(row, col, Piece.of(side, type));
    }

    private static void assertPiece(XiangqiBoard board, int row, int col,
                                    Piece.Kind kind, Piece.XiangqiType type) {
        Piece piece = board.get(row, col);
        assertNotNull("位置 (" + row + "," + col + ") 上没有棋子", piece);
        assertEquals("位置 (" + row + "," + col + ") 的棋子归属不符", kind, piece.kind());
        assertEquals("位置 (" + row + "," + col + ") 的棋子类型不符", type, piece.type());
    }
}