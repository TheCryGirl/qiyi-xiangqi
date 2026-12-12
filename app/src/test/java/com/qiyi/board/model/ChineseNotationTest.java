package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * 中文记谱：标准开局着法、前后/中消歧、非法与无法解析、整段棋谱重放与失败定位，
 * 以及换边事件与「正式着法 / 自由编辑」的区分。
 *
 * <p>断言全部落在现有的棋盘坐标、FEN 与行棋方上，不引入新依赖；本类只测
 * {@link ChineseNotation} 与 {@link XiangqiRules} 的契约，不碰视图与引擎。
 * 末尾一条用例读 MainActivity.java 的源码，确认界面只用这里给出的两个入口
 * （正式着法记谱、换边事件常量）往棋谱里写东西，不自己拼 token。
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

    // ------------------------------------------------------------ 换边事件

    /** 黑方走马后的标准开局：棋子照旧摆着，只是黑马到了 (2,6)，轮到红方。 */
    private static final String BLACK_HORSE_MOVED_FEN =
            "rnbakab1r/9/1c4nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR w - - 0 1";

    @Test
    public void 换边事件让黑先走马且不误走红马() {
        XiangqiBoard board = initial();   // 标准开局，红先
        ChineseNotation.Result result =
                ChineseNotation.replay(board, "（换边） 馬8进7", true);

        assertTrue(result.message, result.ok);
        assertEquals(2, result.appliedCount);   // 一步事件 + 一步着法
        assertEquals(Arrays.asList(ChineseNotation.SIDE_SWAP, "馬8进7"), result.appliedTokens);
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertEquals(BLACK_HORSE_MOVED_FEN, Fen.encode(board));

        // 旧实现会把「馬8进7」当红方记谱解析成 (9,1)→(7,2)：这几处都必须没动
        assertNull("黑马已经离开 (0,7)", board.get(0, 7));
        assertPiece(board, 2, 6, Piece.Kind.BLACK, Piece.XiangqiType.HORSE);
        assertPiece(board, 9, 1, Piece.Kind.RED, Piece.XiangqiType.HORSE);
        assertNull("红马不能动", board.get(7, 2));
    }

    @Test
    public void 换边事件的回放可逐步撤销到标准开局() {
        XiangqiBoard board = initial();
        ChineseNotation.Result result =
                ChineseNotation.replay(board, "（换边） 馬8进7", true);
        assertTrue(result.message, result.ok);

        // 第 1 次撤销：退掉黑马（棋子回到原位），行棋方回到黑方
        board.undo();
        assertEquals("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR b - - 0 1",
                Fen.encode(board));
        // 第 2 次撤销：退掉换边事件，回到标准开局
        board.undo();
        assertEquals(INITIAL_FEN, Fen.encode(board));
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertFalse("换边必须只占一次撤销", board.canUndo());
    }

    @Test
    public void 换边只占一次撤销且单步也能用() {
        XiangqiBoard board = initial();
        ChineseNotation.Result swapped = ChineseNotation.apply(board, "（换边）");

        assertTrue(swapped.message, swapped.ok);
        assertNull("换边不是一步着法", swapped.move);
        assertEquals(1, swapped.appliedCount);
        assertEquals(Arrays.asList(ChineseNotation.SIDE_SWAP), swapped.appliedTokens);
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertEquals("换边不动棋子", INITIAL_FEN.replace(" w - - ", " b - - "), Fen.encode(board));

        board.undo();
        assertEquals(INITIAL_FEN, Fen.encode(board));
        assertFalse(board.canUndo());
    }

    @Test
    public void 只有明确标记才算换边其余括号仍是注释() {
        XiangqiBoard board = new XiangqiBoard();
        ChineseNotation.Result result = ChineseNotation.replay(board,
                "（红先）1. 炮二平五（中炮） 马8进7 【黑方】", true);
        assertTrue(result.message, result.ok);
        assertEquals(Arrays.asList("炮二平五", "马8进7"), result.appliedTokens);
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertEquals("rnbakab1r/9/1c4nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR w - - 0 1",
                Fen.encode(board));

        // 「（换边中）」只是注释，不能当事件；否则行棋方会被悄悄翻掉
        XiangqiBoard other = initial();
        ChineseNotation.Result next =
                ChineseNotation.replay(other, "（换边中） 炮二平五", false);
        assertTrue(next.message, next.ok);
        assertEquals(Arrays.asList("炮二平五"), next.appliedTokens);
        assertEquals(Piece.Kind.BLACK, other.sideToMove());

        // 括号里带空白、或用「换手」这种同义写法，仍算明确标记：走的是黑炮
        XiangqiBoard spaced = initial();
        ChineseNotation.Result alias =
                ChineseNotation.replay(spaced, "（ 换手 ）炮二平五", false);
        assertTrue(alias.message, alias.ok);
        assertEquals(Arrays.asList(ChineseNotation.SIDE_SWAP, "炮二平五"), alias.appliedTokens);
        assertPiece(spaced, 2, 4, Piece.Kind.BLACK, Piece.XiangqiType.CANNON);
        assertPiece(spaced, 7, 7, Piece.Kind.RED, Piece.XiangqiType.CANNON);

        // 和着法粘在一起、没有任何空白的「（换边）」也必须切成独立事件
        XiangqiBoard glued = initial();
        ChineseNotation.Result tight =
                ChineseNotation.replay(glued, "炮二平五（换边）馬8进7", false);
        assertTrue(tight.message, tight.ok);
        assertEquals(Arrays.asList("炮二平五", ChineseNotation.SIDE_SWAP, "馬8进7"),
                tight.appliedTokens);
    }

    @Test
    public void 记录里的换边按顺序复现且可逐条撤销() {
        XiangqiBoard board = initial();
        String transcript = "1. 炮二平五 马8进7 （换边） 车9平8";
        ChineseNotation.Result result = ChineseNotation.replay(board, transcript, true);

        assertTrue(result.message, result.ok);
        assertEquals(4, result.appliedCount);
        assertEquals(Arrays.asList("炮二平五", "马8进7",
                ChineseNotation.SIDE_SWAP, "车9平8"), result.appliedTokens);
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertEquals("rnbakabr1/9/1c4nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR w - - 0 1",
                Fen.encode(board));

        for (int i = 0; i < 4; i++) {
            board.undo();
        }
        assertEquals(INITIAL_FEN, Fen.encode(board));
        assertFalse(board.canUndo());
    }

    @Test
    public void 换边后第一手不合法时整份棋谱一行都不写() {
        XiangqiBoard board = initial();
        String before = Fen.encode(board);

        // 换边之后轮到黑方，「帅」是红方棋子：真正的第一手（第 2 个 token）就错了
        ChineseNotation.Result result =
                ChineseNotation.replay(board, "（换边） 帅五平四 马8进7", true);

        assertFalse(result.ok);
        assertEquals(0, result.appliedCount);
        assertTrue(result.appliedTokens.isEmpty());
        assertEquals(2, result.failedIndex);
        assertEquals("帅五平四", result.failedToken);
        assertNotNull(result.message);
        assertTrue(result.message, result.message.contains("第 2 手"));
        assertEquals("第一手着法就失败，盘面与行棋方都不许动", before, Fen.encode(board));
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertFalse("换边前缀也不能留在撤销栈里", board.canUndo());
    }

    @Test
    public void 重放追加时换边接在原有前缀之后() {
        XiangqiBoard board = initial();
        assertTrue(ChineseNotation.replay(board, "炮二平五 马8进7", true).ok);
        String before = Fen.encode(board);

        ChineseNotation.Result result =
                ChineseNotation.replay(board, "（换边） 车9平8", false);
        assertTrue(result.message, result.ok);
        assertEquals(Arrays.asList(ChineseNotation.SIDE_SWAP, "车9平8"), result.appliedTokens);
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertEquals("rnbakabr1/9/1c4nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR w - - 0 1",
                Fen.encode(board));
        assertFalse("接续重放必须真的继续走子", before.equals(Fen.encode(board)));

        board.undo();
        board.undo();
        assertEquals(before, Fen.encode(board));
    }

    @Test
    public void 追加时换边后的首着失败不动原有棋谱() {
        XiangqiBoard board = initial();
        assertTrue(ChineseNotation.apply(board, "炮二平五").ok);
        String before = Fen.encode(board);

        // 炮二平五之后轮到黑方，换边又交回红方：「士4进5」是黑方着法，真正的第一手就错了
        ChineseNotation.Result result =
                ChineseNotation.replay(board, "（换边） 士4进5", false);

        assertFalse(result.ok);
        assertEquals(0, result.appliedCount);
        assertTrue(result.appliedTokens.isEmpty());
        assertEquals(2, result.failedIndex);
        assertEquals("士4进5", result.failedToken);
        assertEquals("原有局面原样保留", before, Fen.encode(board));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertTrue("原来的撤销历史不能被动过", board.canUndo());
    }

    @Test
    public void 记录文本复制回去重放得到同一局面() {
        XiangqiBoard board = initial();
        ChineseNotation.Result first = ChineseNotation.replay(board, "（换边） 馬8进7", true);
        assertTrue(first.message, first.ok);

        // 复制「当前记录」文本框里的内容（token 之间用空格）再重放
        String copied = String.join(" ", first.appliedTokens);
        assertTrue("复制出来的文本本身必须带着非标准起点的标记",
                copied.startsWith(ChineseNotation.SIDE_SWAP));

        XiangqiBoard again = initial();
        ChineseNotation.Result second = ChineseNotation.replay(again, copied, true);
        assertTrue(second.message, second.ok);
        assertEquals(first.appliedTokens, second.appliedTokens);
        assertEquals("复制前后的回放必须得到同一局面", Fen.encode(board), Fen.encode(again));
    }

    @Test
    public void 自由摆棋模式下重放同样不跳过合法性() {
        XiangqiBoard board = initial();
        board.setPlayMode(PlayMode.FREE_SETUP);   // 摆出来的局面临时切到自由模式

        // 炮二平九被己方炮挡住：自由摆棋模式也不许重放"走通"它
        ChineseNotation.Result result = ChineseNotation.replay(board, "炮二平九", true);
        assertFalse("导入/重放不得跳过合法性", result.ok);
        assertTrue(result.message, result.message.contains("不符合象棋规则"));
        assertEquals(INITIAL_FEN, Fen.encode(board));

        // 合法着法照常重放
        ChineseNotation.Result legal = ChineseNotation.replay(board, "炮二平五", true);
        assertTrue(legal.message, legal.ok);
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
    }

    // ------------------------------------------------------------ 整谱导入：换边开关

    @Test
    public void 不允许换边时整段拒绝且不动盘面与撤销历史() {
        XiangqiBoard board = initial();
        assertTrue(ChineseNotation.apply(board, "炮二平五").ok);
        String before = Fen.encode(board);

        ChineseNotation.Result result =
                ChineseNotation.replay(board, "马8进7 （换边） 车9平8", true, false);

        assertFalse(result.ok);
        assertEquals(0, result.appliedCount);
        assertTrue(result.appliedTokens.isEmpty());
        assertEquals("整段被拒：盘面一行都不写", before, Fen.encode(board));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertTrue("原有撤销历史保留", board.canUndo());
        assertNotNull(result.message);
        assertTrue(result.message, result.message.contains("换边"));
        assertTrue(result.message, result.message.contains("不允许换边"));
        assertEquals("整段被拒时没有具体哪一手出错", 0, result.failedIndex);
    }

    @Test
    public void 不允许换边不影响标准谱导入() {
        XiangqiBoard board = initial();
        ChineseNotation.Result result =
                ChineseNotation.replay(board, "1. 炮二平五 马8进7 2. 马二进三", true, false);

        assertTrue(result.message, result.ok);
        assertEquals(3, result.appliedCount);
        assertEquals(Arrays.asList("炮二平五", "马8进7", "马二进三"), result.appliedTokens);
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
    }

    @Test
    public void 只有换边没有着法时整谱导入被拒绝且不重置棋盘() {
        XiangqiBoard board = initial();
        assertTrue(ChineseNotation.apply(board, "炮二平五").ok);
        String before = Fen.encode(board);

        for (String text : new String[]{"（换边）", "（换边） （换手）", "换边"}) {
            ChineseNotation.Result result = ChineseNotation.replay(board, text, true);
            assertFalse(text, result.ok);
            assertEquals(text, 0, result.appliedCount);
            assertTrue(text, result.appliedTokens.isEmpty());
            assertNotNull(text, result.message);
            assertTrue(text + " → " + result.message, result.message.contains("只有换边"));
            assertEquals(text + "：整谱导入不能为了换边就把棋盘重置成标准开局",
                    before, Fen.encode(board));
            assertEquals(text, Piece.Kind.BLACK, board.sideToMove());
            assertTrue(text + "：撤销历史不受影响", board.canUndo());
        }
        // 接续模式同样拒绝：一段没有着法的「棋谱」不是棋谱
        assertFalse(ChineseNotation.replay(board, "（换边）", false).ok);
        assertEquals(before, Fen.encode(board));
    }

    @Test
    public void 真实黑先完整谱可以整段重放() {
        String transcript = "（换边） 馬8进7 炮二平五 马2进3";

        XiangqiBoard board = initial();
        ChineseNotation.Result result = ChineseNotation.replay(board, transcript, true, true);
        assertTrue(result.message, result.ok);
        assertEquals(4, result.appliedCount);
        assertEquals(Arrays.asList(ChineseNotation.SIDE_SWAP, "馬8进7", "炮二平五", "马2进3"),
                result.appliedTokens);
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertEquals("r1bakab1r/9/1cn3nc1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR w - - 0 1",
                Fen.encode(board));
        String finalFen = Fen.encode(board);

        for (int i = 0; i < 4; i++) {
            board.undo();
        }
        assertEquals(INITIAL_FEN, Fen.encode(board));
        assertFalse(board.canUndo());

        // 三参数 API 等于「允许换边」，行为必须一致
        XiangqiBoard compat = initial();
        assertTrue(ChineseNotation.replay(compat, transcript, true).ok);
        assertEquals("三参数重载等价于允许换边", finalFen, Fen.encode(compat));

        // 同一份棋谱在「不允许换边」的导入里整段拒绝，盘面保持标准开局
        XiangqiBoard strict = initial();
        assertFalse(ChineseNotation.replay(strict, transcript, true, false).ok);
        assertEquals(INITIAL_FEN, Fen.encode(strict));
    }

    @Test
    public void 控制字符不会被当成换边() {
        assertFalse(ChineseNotation.isSideSwap("\u0001"));
        assertFalse(ChineseNotation.isSideSwap("（\u0001）"));

        XiangqiBoard board = initial();
        ChineseNotation.Result result =
                ChineseNotation.replay(board, "炮二平五\u0001 马8进7", true, false);

        assertTrue("不允许换边的导入里，控制字符不能触发换边事件：" + result.message, result.ok);
        assertEquals(Arrays.asList("炮二平五", "马8进7"), result.appliedTokens);
        assertEquals(Piece.Kind.RED, board.sideToMove());

        // 单独一个控制字符只是垃圾字符，忽略即可，不是事件
        XiangqiBoard other = initial();
        ChineseNotation.Result junk =
                ChineseNotation.replay(other, "炮二平五 \u0001 马8进7", true, false);
        assertTrue(junk.message, junk.ok);
        assertEquals(Arrays.asList("炮二平五", "马8进7"), junk.appliedTokens);
    }

    // ------------------------------------------------------------ 正式着法 / 自由编辑

    @Test
    public void 自由摆棋里红车越兵只是编辑不算正式着法() {
        XiangqiBoard board = emptyBoard(Piece.Kind.RED);
        put(board, 9, 0, Piece.Kind.RED, Piece.XiangqiType.CHARIOT);
        put(board, 6, 0, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        board.clearHistory();
        board.setPlayMode(PlayMode.FREE_SETUP);

        // 显示用记谱照旧生成（自由摆棋本来就能摆出任何局面）
        assertEquals("車九进六", ChineseNotation.toNotation(board, 9, 0, 3, 0));
        // 但正式记录只收真正成立的着法：越过己方兵的车不是着法
        assertNull("越子编辑不能进正式棋谱",
                ChineseNotation.toRecordedNotation(board, 9, 0, 3, 0));
        // 合法的自由摆棋走子仍是可记录的着法，且与显示记谱一致
        assertEquals("車九进二", ChineseNotation.toRecordedNotation(board, 9, 0, 7, 0));
        assertEquals(ChineseNotation.toNotation(board, 9, 0, 7, 0),
                ChineseNotation.toRecordedNotation(board, 9, 0, 7, 0));
        // 规则对局里的同一手也必须可记录
        board.setPlayMode(PlayMode.RULE_BASED);
        assertEquals("車九进二", ChineseNotation.toRecordedNotation(board, 9, 0, 7, 0));
    }

    @Test
    public void 正式着法必须是行棋方走子() {
        XiangqiBoard board = initial();   // 红先
        // 黑马这一步在几何上成立，但此刻不是黑方走棋：只能显示，不能写进正式棋谱
        assertNotNull(ChineseNotation.toNotation(board, 0, 7, 2, 6));
        assertNull(ChineseNotation.toRecordedNotation(board, 0, 7, 2, 6));
        // 越界、原地不动、起点无子一概不是正式着法
        assertNull(ChineseNotation.toRecordedNotation(board, 7, 7, 7, 7));
        assertNull(ChineseNotation.toRecordedNotation(board, 5, 5, 4, 5));
        assertNull(ChineseNotation.toRecordedNotation(board, -1, 0, 0, 0));
        assertNull(ChineseNotation.toRecordedNotation(null, 9, 0, 8, 0));
        // 红方合法着法照常可记录
        assertEquals("炮二平五", ChineseNotation.toRecordedNotation(board, 7, 7, 7, 4));
    }

    @Test
    public void 主界面记录只用正式着法与换边事件() throws IOException {
        String source = mainActivitySource();
        String capture = methodRegion(source, "private void captureXiangqiMoveCandidate(",
                "private void clearTapCandidate()");
        assertTrue("走子写记录必须过正式着法闸门", capture.contains("pendingNotation = ChineseNotation.toRecordedNotation("));
        assertTrue("摆棋触控不能写入正式棋谱", capture.contains("if (isRuleBased())")
                && capture.indexOf("if (isRuleBased())") < capture.indexOf("ChineseNotation.toRecordedNotation("));
        String swap = methodRegion(source, "private void onSwapSide()", "private void refreshHints()");
        assertTrue("换边必须写进棋谱，否则记录与盘面脱节", swap.contains("moveLog.add(ChineseNotation.SIDE_SWAP)"));
        String dialog = methodRegion(source, "private void showNotationDialog()", "private void replayNotation(");
        assertTrue("单步输入也要认换边事件", dialog.contains("ChineseNotation.isSideSwap(text)"));
        assertTrue("单步换边必须限定在摆棋模式", dialog.contains("!allowBoardEditing()"));
        String replay = methodRegion(source, "private void replayNotation(", "private void showNotationError(");
        assertTrue("规则对局接续不能绕过换边限制", replay.contains("fromInitial || !isRuleBased()"));
        assertTrue("单步输入应直接使用已验证的着法，不得重新消费触控状态",
                dialog.contains("finishBoardChange(PvTrail.protocolMove(") && !dialog.contains("onBoardChanged("));
        String restore = methodRegion(source, "private void restoreState()", "private GomokuRule ruleFromName(");
        assertTrue("未验证的历史应明确告知撤销边界",
                restore.contains("!RecordArchive.restoreHistory(") && restore.contains("R.string.partial_restore"));

        String consume = methodRegion(source, "private String consumeAppliedMove(",
                "private Piece manualGomokuPiece(");
        assertTrue("没有正式记谱的一击只能算编辑，不能当成着法推进",
                consume.contains("notation == null"));
        assertFalse("编辑不能留下记录", consume.contains("moveLog.addAll("));
    }

    // ------------------------------------------------------------ 辅助

    /** 读 MainActivity.java（沿 user.dir 向上找仓库根，与 UiContrastCheckTest 同一种做法）。 */
    private static String mainActivitySource() throws IOException {
        File dir = new File(System.getProperty("qiyi.project.root",
                System.getProperty("user.dir", "."))).getAbsoluteFile();
        for (int i = 0; i < 8 && dir != null; i++) {
            File source = new File(dir, "app/src/main/java/com/qiyi/board/MainActivity.java");
            if (source.isFile()) {
                return new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);
            }
            dir = dir.getParentFile();
        }
        throw new IOException("找不到 MainActivity.java（user.dir="
                + System.getProperty("user.dir") + "）");
    }

    /** 取 {@code signature} 到下一个 {@code next} 之间的源码；找不到签名直接失败。 */
    private static String methodRegion(String source, String signature, String next) {
        int start = source.indexOf(signature);
        assertTrue("源码里找不到 " + signature, start >= 0);
        int end = source.indexOf(next, start);
        assertTrue("源码里找不到 " + next, end > start);
        return source.substring(start, end);
    }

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