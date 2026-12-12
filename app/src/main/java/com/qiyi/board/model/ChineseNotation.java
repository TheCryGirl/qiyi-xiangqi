package com.qiyi.board.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Collections;
import java.util.regex.Pattern;

/**
 * 中国象棋中文记谱（四字谱）的解析、走子与生成。
 *
 * <p>纯 Java，不依赖 Android，可直接在 JVM 单元测试中验证。本类只读写
 * {@link XiangqiBoard} 的局面与行棋方，<b>不复制走子规则</b>：合法性一律交给
 * {@link XiangqiRules#isValidMove}，解析阶段只看「这四字在记谱上指哪一步」。
 * 因此一个记谱可以解析成功但走不动（如「炮二平九」被己子挡住），
 * 调用方据此可以得到「无法解析」与「非法走法」两类不同的原因。
 *
 * <p>坐标沿用 {@link XiangqiBoard} 的约定：行 0 是黑方底线、行 9 是红方底线，
 * 列 0..8 自左向右。纵线号：红方 {@code 9 - col}（一..九），黑方 {@code col + 1}（1..9）。
 * 红方用汉字数字，黑方用阿拉伯数字；解析时黑方也接受汉字，生成时按行棋方取用。
 * 方向以行棋方为准：进 = 朝对方底线（红方行号减小、黑方行号增大），退相反，平 = 同一行横走。
 *
 * <p>记谱形式（都是 4 个字符）：
 * <ul>
 *   <li>{@code 炮二平五}：棋子 + 起点纵线 + 方向 + 数字。直行子（车/炮/兵/卒/帅/将）的
 *       进/退后面是<b>步数</b>；斜行子（马/相/象/仕/士）与所有「平」后面是<b>目标纵线</b>。</li>
 *   <li>{@code 前马退六}：同一条纵线上有两个同类子时，用 前/后 代替起点纵线，
 *       以「靠近对方底线」为前（红方行号更小、黑方行号更大）。</li>
 *   <li>同线三个兵/卒用 前/中/后，四个用 前/二/三/四，五个用 前/二/三/四/五。</li>
 * </ul>
 *
 * <p>「上/下」是「进/退」的别称，解析时接受，生成时统一写作进/退。
 *
 * <p>棋谱里还可以出现<b>换边事件</b> {@link #SIDE_SWAP}（写成 {@code （换边）} 或 {@code （换手）}）：
 * 它只把行棋方交给另一方，不动任何棋子，并且同样只占一次撤销，所以「事件 + 着法」与撤销栈
 * 一一对应，可以逐步撤销、也可以接在当前局面之后重放。
 *
 * <p>换边只在<b>明确标记</b>处生效：只有括号里恰好是「换边 / 换手」才算事件，其余括号
 * （如 {@code （红先）}、{@code （中炮）}）仍是注释。这一点是必须的 —— 车马炮两边同字，
 * 没有标记的 {@code 馬8进7} 只能按当前行棋方解析；黑先的局面不先写换边，就会被当成红方着法
 * 走成完全不同的棋。因此含换边事件的棋谱不是「红先的标准谱」：事件会原样留在
 * {@link Result#appliedTokens} 里，调用方据此显示与持久化，把黑先起的非标准起点讲清楚，
 * 而不是冒充完整标准谱。整谱导入若要求「连续不换边的对局」，用
 * {@link #replay(XiangqiBoard, String, boolean, boolean)} 的 {@code allowSideChanges=false}
 * 把含换边的棋谱整段拒掉；整段只有换边、没有着法的「棋谱」也不会被拿来重置棋盘。
 *
 * <p>「正式着法」与「自由编辑」是两件事：{@link #toNotation} 只负责把一步走法写成四字谱
 * （自由摆棋也要能显示），{@link #toRecordedNotation} 才是写进正式棋谱的闸门 ——
 * 它要求这一步本来就是行棋方的合法着法，因此自由摆棋里拖着红车越过己方兵、
 * 把棋子拖成拐弯走法这类编辑拿不到记谱，不会混进可重演的棋谱里。
 *
 * <p>已知边界（都是有意为之）：
 * <ul>
 *   <li>生成只认「子 + 纵线/前后 + 方向 + 数字」，不会补写吃子标记、将军符号、
 *       回合号，也不做「同一局面重复」之类判定。</li>
 *   <li>解析不判断局面是否合法（谁被将军、是否自陷将军），这些留给
 *       {@link XiangqiRules#isValidMove}；只有「这一步在棋盘上根本无法表示」
 *       （纵线上没有该子、目标越界、同线多子却没写前后）才算解析失败。</li>
 *   <li>同一纵线上出现的同类子超过 5 个时没有公认写法，解析与生成都按失败处理。</li>
 * </ul>
 */
public final class ChineseNotation {

    /**
     * 换边事件的规范文本：棋谱里一次「只换行棋方、不动棋子」的可重演事件。
     *
     * <p>识别时接受 {@code （换边）}、{@code （换手）} 以及裸写的「换边 / 换手」；
     * 写进记录时统一用它，撤销步数与记录条目才对得上。
     */
    public static final String SIDE_SWAP = "（换边）";

    /** 一着棋的起止坐标。 */
    public static final class Move {
        public final int fromRow;
        public final int fromCol;
        public final int toRow;
        public final int toCol;

        public Move(int fromRow, int fromCol, int toRow, int toCol) {
            this.fromRow = fromRow;
            this.fromCol = fromCol;
            this.toRow = toRow;
            this.toCol = toCol;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Move)) {
                return false;
            }
            Move other = (Move) o;
            return fromRow == other.fromRow && fromCol == other.fromCol
                    && toRow == other.toRow && toCol == other.toCol;
        }

        @Override
        public int hashCode() {
            return ((fromRow * 31 + fromCol) * 31 + toRow) * 31 + toCol;
        }

        @Override
        public String toString() {
            return "(" + fromRow + "," + fromCol + ")→(" + toRow + "," + toCol + ")";
        }
    }

    /**
     * 一次 {@link #apply} / {@link #replay} 的结果。
     *
     * <p>成功时 {@code ok == true}、{@code message == null}：单步的 {@code appliedCount} 为 1；
     * 整段棋谱的 {@code appliedCount} 为真正落地的步骤数（<b>含换边事件</b>），等于
     * {@code appliedTokens} 的长度，也等于这段棋谱留下的撤销次数；{@code failedIndex} 为 0、
     * {@code failedToken} 为 null。
     *
     * <p>失败时 {@code message} 是可直接展示的中文原因。{@code appliedCount}
     * <b>永远是 {@code appliedTokens} 的长度</b>（成功失败都一样）：{@code appliedTokens} 只装
     * 真正写进盘面的前缀，所以 {@code appliedCount == 0} 表示一步都没写 —— 整段被拒、
     * 第一手着法就失败，或者棋盘为空；中途失败才有非空前缀，
     * <b>且失败不会回滚已经走成的步骤</b>。
     *
     * <p>{@code failedIndex} 是出错那一步<b>在整段棋谱里的序号</b>（从 1 起，换边事件也算一步），
     * 因此它<b>不一定等于 {@code appliedCount + 1}</b>：整段被拒时没有「具体哪一手出错」，
     * {@code failedIndex} 为 0、{@code failedToken} 为 null（棋盘为空时同样如此）；
     * 只有「逐手走到某一步才失败」时，{@code failedIndex} 才等于前缀长度 + 1。
     */
    public static final class Result {
        public final boolean ok;
        public final String message;
        public final Move move;
        public final int appliedCount;
        public final List<String> appliedTokens;
        public final int failedIndex;
        public final String failedToken;

        private Result(boolean ok, String message, Move move, List<String> appliedTokens,
                       int failedIndex, String failedToken) {
            this.ok = ok;
            this.message = message;
            this.move = move;
            this.appliedTokens = Collections.unmodifiableList(new ArrayList<>(appliedTokens));
            this.appliedCount = appliedTokens.size();
            this.failedIndex = failedIndex;
            this.failedToken = failedToken;
        }

        private static Result applied(Move move, List<String> tokens) {
            return new Result(true, null, move, tokens, 0, null);
        }

        private static Result failed(String message, Move move,
                                     int failedIndex, String failedToken) {
            return new Result(false, message, move, Collections.emptyList(), failedIndex, failedToken);
        }
    }

    private static final int FORWARD = 0;
    private static final int BACKWARD = 1;
    private static final int LEVEL = 2;

    private static final String RED_DIGITS = "一二三四五六七八九";
    private static final String BLACK_DIGITS = "123456789";
    private static final String NUMBER_SEPARATORS = ".、．,，:：)）";

    /** 换边词的正则：整段文字恰好命中它才算事件，别的括号内容一律还是注释。 */
    private static final Pattern SIDE_SWAP_PATTERN = Pattern.compile("换边|换手");

    private ChineseNotation() {
    }

    // ---------------------------------------------------------------- 公开接口

    /**
     * 解析一条四字谱，返回它指向的那一步；解析不出来或有歧义时返回 {@code null}。
     *
     * <p>只看当前行棋方的记法、盘面棋子位置与走法几何（步数/目标纵线），<b>不校验合法性</b>，
     * 也不修改 {@code board}。想知道具体为什么失败，请用 {@link #apply}。
     */
    public static Move parse(XiangqiBoard board, String text) {
        return attempt(board, text).move;
    }

    /**
     * 这段文字是不是换边事件的明确标记（{@code （换边）}、{@code （换手）}、{@code 换边} 等）。
     *
     * <p>只认「整段文字就是换边词」这一种写法：括号里是别的字（{@code （红先）}、
     * {@code （换边中）}）时仍是注释，不会被偷偷当成换边。
     */
    public static boolean isSideSwap(String text) {
        return text != null && isSideSwapWord(normalize(text));
    }

    /**
     * 解析一条四字谱，用 {@link XiangqiRules#isValidMove} 校验后真正走子。
     *
     * <p>走子沿用视图层的手感：清空源点、写入目标点（吃子即覆盖）、换手，
     * 再把这 3 条底层记录合并成一次撤销，因此一次 {@link XiangqiBoard#undo()}
     * 就能同时还原源点、目标点与行棋方。
     *
     * <p>失败原因分三类：无法解析（含歧义）、不符合象棋规则、以及记谱的棋子不属于
     * 当前行棋方（「轮到红方却写黑方棋子」）。
     */
    public static Result apply(XiangqiBoard board, String text) {
        if (board == null) {
            return Result.failed("棋盘为空，无法走子", null, 1, text);
        }
        if (isSideSwap(text)) {
            return applySideSwap(board, text);
        }
        Piece.Kind side = board.sideToMove();
        if (side != Piece.Kind.RED && side != Piece.Kind.BLACK) {
            return Result.failed("没有设定轮到哪一方走棋", null, 1, text);
        }
        Attempt attempt = attempt(board, text);
        if (attempt.move == null) {
            return Result.failed("无法解析记谱：" + attempt.reason, null, 1, text);
        }
        Move move = attempt.move;
        if (!XiangqiRules.isValidMove(board, move.fromRow, move.fromCol,
                move.toRow, move.toCol)) {
            return Result.failed("不符合象棋规则：" + describeMove(board, move),
                    move, 1, text);
        }
        Piece moving = board.get(move.fromRow, move.fromCol);
        board.set(move.fromRow, move.fromCol, null);
        board.set(move.toRow, move.toCol, moving);
        board.setSideToMove(opposite(side));
        // 3 条底层记录（源点、目标点、行棋方）合并为一次撤销
        board.mergeLastChanges(3);
        return Result.applied(move, Collections.singletonList(normalize(text)));
    }

    /**
     * 换边事件：只把行棋方交给另一方，不动棋子。
     *
     * <p>{@link XiangqiBoard#setSideToMove} 会压入一条「行棋方变更」记录，因此换边和一步走子
     * 一样只占一次撤销，撤销后行棋方回到原处；{@code appliedTokens} 里保留规范写法
     * {@link #SIDE_SWAP}，记录与撤销栈一一对应。
     */
    private static Result applySideSwap(XiangqiBoard board, String text) {
        Piece.Kind side = board.sideToMove();
        if (side != Piece.Kind.RED && side != Piece.Kind.BLACK) {
            return Result.failed("没有设定轮到哪一方走棋，无法换边", null, 1, text);
        }
        board.setSideToMove(opposite(side));
        return Result.applied(null, Collections.singletonList(SIDE_SWAP));
    }

    /**
     * 重放整段棋谱（等价于允许换边事件）。
     *
     * @see #replay(XiangqiBoard, String, boolean, boolean)
     */
    public static Result replay(XiangqiBoard board, String transcript,
                                boolean fromInitialPosition) {
        return replay(board, transcript, fromInitialPosition, true);
    }

    /**
     * 重放整段棋谱。
     *
     * @param fromInitialPosition {@code true} 时先回到标准开局并清空撤销历史（整谱导入）；
     *                            {@code false} 时接在当前局面上续走
     * @param allowSideChanges    {@code false} 表示这份棋谱必须是「不换边」的连续对局：
     *                            只要出现换边事件就整段拒绝，盘面、行棋方与撤销历史都不动。
     *                            {@code true} 时换边事件照实执行（黑先等非标准起点、自己录下来的
     *                            含换边的记录都能重放）
     * @param transcript          棋谱文本，按空白/换行（以及中文逗号、顿号、分号）切分；
     *                            回合号（{@code 1.}、{@code 1、}、{@code 1．} 等）与括号注释会被忽略；
     *                            括号里恰好写「换边 / 换手」时按 {@link #SIDE_SWAP} 事件处理
     *
     * <p>逐着调用 {@link #apply}，所以换边事件与真实着法一样，走成多少步就留下多少次撤销。
     * 下列情况<b>整段拒绝、一步都不写</b>（盘面、行棋方、撤销历史原样）：
     * <ul>
     *   <li>{@code allowSideChanges == false} 且棋谱里出现换边事件；</li>
     *   <li>整段只有换边事件、没有任何真实着法 —— 一段没有着法的「棋谱」不是棋谱，
     *       不能借它把棋桌重置成「标准摆法 + 对方先走」；单步 {@link #apply} 仍可换边；</li>
     *   <li>第一手着法就失败（含它前面的换边事件）。</li>
     * </ul>
     * 空棋谱视为成功且什么都不做；中途失败则保留已走成的前缀，并用
     * {@code appliedCount} / {@code failedIndex} / {@code failedToken} 指明断在哪一手。
     *
     * <p>从标准开局重放时，以换边开头的棋谱表示「黑先」这类非标准起点：它会照实复现，
     * 事件也留在 {@code appliedTokens} 里，因此不会被当成红先的完整标准谱。
     */
    public static Result replay(XiangqiBoard board, String transcript,
                                boolean fromInitialPosition, boolean allowSideChanges) {
        if (board == null) {
            return Result.failed("棋盘为空，无法重放棋谱", null, 0, null);
        }
        List<String> tokens = tokenize(transcript);
        if (tokens.isEmpty()) {
            return Result.applied(null, tokens);
        }
        // 先做整段体检：拒绝时一步都不写，盘面与撤销历史保持原样
        int firstSwap = 0;
        boolean hasMove = false;
        for (int i = 0; i < tokens.size(); i++) {
            if (isSideSwap(tokens.get(i))) {
                if (firstSwap == 0) {
                    firstSwap = i + 1;
                }
            } else {
                hasMove = true;
            }
        }
        if (firstSwap > 0 && !allowSideChanges) {
            return Result.failed("第 " + firstSwap + " 手是换边事件，而这次导入不允许换边："
                    + "整段被拒绝，盘面没有改动", null, 0, null);
        }
        if (!hasMove) {
            return Result.failed("这段棋谱只有换边事件、没有可重放的着法："
                    + "整谱导入不会为了换边去重置棋盘（单步「走这一步」仍可换边）", null, 0, null);
        }
        // 先在副本上试到「第一手着法」：换边是事件，真正的第一手是它后面的第一个着法。
        // 失败就绝不碰原盘（行棋方也不动），序号仍按整段棋谱里的位置给出。
        XiangqiBoard probe = copyOf(board, fromInitialPosition);
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            Result one = apply(probe, token);
            if (!one.ok) {
                int index = i + 1;
                return Result.failed("第 " + index + " 手「" + token + "」失败：" + one.message,
                        one.move, index, token);
            }
            if (!isSideSwap(token)) {
                break;   // 预演到第一手真实着法就够了，后面的失败按「保留前缀」处理
            }
        }
        if (fromInitialPosition) {
            board.setupInitialPosition();
            board.clearHistory();
        }
        int applied = 0;
        for (String token : tokens) {
            Result one = apply(board, token);
            if (!one.ok) {
                int index = applied + 1;
                return new Result(false, "第 " + index + " 手「" + token + "」失败：" + one.message,
                        one.move, tokens.subList(0, applied), index, token);
            }
            applied++;
        }
        return Result.applied(null, tokens);
    }

    /** 复制当前棋子与行棋方，供重放预演；不带撤销历史。 */
    private static XiangqiBoard copyOf(XiangqiBoard source, boolean fromInitial) {
        XiangqiBoard copy = new XiangqiBoard();
        if (fromInitial) {
            copy.setupInitialPosition();
            copy.clearHistory();
            return copy;
        }
        Piece[][] cells = new Piece[source.rows()][source.cols()];
        for (int r = 0; r < source.rows(); r++) {
            for (int c = 0; c < source.cols(); c++) {
                cells[r][c] = source.get(r, c);
            }
        }
        copy.replacePosition(cells, source.sideToMove());
        copy.clearHistory();
        return copy;
    }

    /**
     * 生成四字中文谱，用于记录显示。
     *
     * <p>按棋子自己的阵营选红/黑写法（不看 {@code board.sideToMove()}，因此也能给
     * 复盘里的对方着法记谱）；同线同类多子时自动改用前/后（兵卒多子用前/中/后等）。
     *
     * @return 记谱；起点无子、坐标越界、同线同类子超过 5 个，或这一步的方向根本无法
     *         用四字谱表示（如车走斜线）时返回 {@code null}
     */
    public static String toNotation(XiangqiBoard board, int fromRow, int fromCol,
                                    int toRow, int toCol) {
        if (board == null
                || fromRow < 0 || fromRow >= board.rows()
                || toRow < 0 || toRow >= board.rows()
                || fromCol < 0 || fromCol >= board.cols()
                || toCol < 0 || toCol >= board.cols()) {
            return null;
        }
        if (fromRow == toRow && fromCol == toCol) {
            return null;
        }
        Piece piece = board.get(fromRow, fromCol);
        if (piece == null) {
            return null;
        }
        Piece.Kind side = piece.kind();
        if (side != Piece.Kind.RED && side != Piece.Kind.BLACK) {
            return null;
        }
        Piece.XiangqiType type = piece.type();
        if (type == null || type == Piece.XiangqiType.NONE) {
            return null;
        }
        char glyph = pieceChar(side, type);
        if (glyph == 0) {
            return null;
        }
        int dr = toRow - fromRow;
        int dc = toCol - fromCol;
        boolean straight = isStraight(type);
        if (straight && dr != 0 && dc != 0) {
            // 车/炮/兵/将不走斜线，四字谱无法表示这种「步数 + 换纵线」的走法
            return null;
        }
        if (!straight && (dr == 0 || dc == 0)) {
            // 马/相/仕既不能原地不动也不能只换行不换列（进退后面写的是目标纵线）
            return null;
        }

        String direction;
        int number;
        if (dr == 0) {
            direction = "平";
            number = fileOfColumn(side, toCol);
        } else {
            int step = side == Piece.Kind.RED ? -1 : 1;
            direction = dr * step > 0 ? "进" : "退";
            number = straight ? Math.abs(dr) : fileOfColumn(side, toCol);
        }
        if (number < 1 || number > 9) {
            return null;
        }

        int[] sameFile = rowsOf(board, side, type, fromCol);
        String prefix = "";
        if (board.playMode() == PlayMode.RULE_BASED
                && !XiangqiRules.isValidMove(board, fromRow, fromCol, toRow, toCol)) {
            return null;
        }
        if (sameFile.length >= 2) {
            int groups = countGroups(board, side, type);
            // 两条及以上纵线都有叠子时，「前/二/三」本身说不清是哪一路，改用带纵线的写法
            if (groups < 2) {
                String labels = rankLabels(sameFile.length);
                int index = indexOf(sameFile, fromRow);
                if (labels == null || index < 0) {
                    return null;
                }
                prefix = String.valueOf(labels.charAt(index));
            }
        }

        StringBuilder notation = new StringBuilder(4);
        notation.append(prefix).append(glyph);
        if (prefix.isEmpty()) {
            notation.append(digitChar(side, fileOfColumn(side, fromCol)));
        }
        notation.append(direction).append(digitChar(side, number));
        return notation.toString();
    }

    /**
     * 正式棋谱用的记谱：只有「行棋方真正走得成的一着」才返回文本，否则返回 {@code null}。
     *
     * <p>与 {@link #toNotation} 的唯一区别是多一道闸门：先要求这一步是行棋方的合法着法
     * （{@link XiangqiRules#isValidMove}），再生成四字谱。自由摆棋里把红车拖过己方兵、
     * 把车拖成拐弯走法这类动作只是编辑局面，拿不到记谱，因此不会写进可重演的棋谱。
     * 显示（复盘、预测、局面说明）仍用 {@link #toNotation}，摆出来的任何走法都能标注。
     *
     * @return 正式记谱；棋盘为空、起点不是行棋方的子、这一步不合法，
     *         或四字谱根本无法表示时返回 {@code null}
     */
    public static String toRecordedNotation(XiangqiBoard board, int fromRow, int fromCol,
                                            int toRow, int toCol) {
        if (board == null
                || fromRow < 0 || fromRow >= board.rows()
                || toRow < 0 || toRow >= board.rows()
                || fromCol < 0 || fromCol >= board.cols()
                || toCol < 0 || toCol >= board.cols()) {
            return null;
        }
        Piece moving = board.get(fromRow, fromCol);
        if (moving == null || moving.kind() != board.sideToMove()) {
            return null;
        }
        if (!XiangqiRules.isValidMove(board, fromRow, fromCol, toRow, toCol)) {
            return null;
        }
        return toNotation(board, fromRow, fromCol, toRow, toCol);
    }

    // ---------------------------------------------------------------- 解析内部实现

    /** 解析结果：要么是 {@link #move}，要么是 {@link #reason}。 */
    private static final class Attempt {
        final Move move;
        final String reason;

        Attempt(Move move) {
            this.move = move;
            this.reason = null;
        }

        Attempt(String reason) {
            this.move = null;
            this.reason = reason;
        }

        static Attempt fail(String reason) {
            return new Attempt(reason);
        }
    }

    /** 解析出来的一个盘面点；失败时 {@code reason} 非 null。 */
    private static final class Point {
        final int row;
        final int col;
        final String reason;

        Point(int row, int col) {
            this.row = row;
            this.col = col;
            this.reason = null;
        }

        Point(String reason) {
            this.row = -1;
            this.col = -1;
            this.reason = reason;
        }

        static Point error(String reason) {
            return new Point(reason);
        }
    }

    private static Attempt attempt(XiangqiBoard board, String text) {
        if (board == null) {
            return Attempt.fail("棋盘为空");
        }
        Piece.Kind side = board.sideToMove();
        if (side != Piece.Kind.RED && side != Piece.Kind.BLACK) {
            return Attempt.fail("没有设定轮到哪一方走棋");
        }
        String token = normalize(text);
        if (token.isEmpty()) {
            return Attempt.fail("记谱为空");
        }
        if (token.length() != 4) {
            return Attempt.fail("四字谱应为 4 个字符（如 炮二平五），实际 "
                    + token.length() + " 个");
        }
        char first = token.charAt(0);
        char second = token.charAt(1);
        char third = token.charAt(2);
        char fourth = token.charAt(3);

        String rank = null;
        char glyph;
        int file = -1;
        if (typeOf(first) != null) {
            glyph = first;
            file = numeral(second);
            if (file < 1) {
                return Attempt.fail("起点纵线号无法识别：'" + second + "'");
            }
        } else {
            rank = rankLabel(first);
            if (rank == null) {
                return Attempt.fail("无法识别的棋子或前缀：'" + first + "'");
            }
            if (typeOf(second) == null) {
                return Attempt.fail("前缀「" + first + "」后面不是棋子：'" + second + "'");
            }
            glyph = second;
        }
        Piece.XiangqiType type = typeOf(glyph);
        Piece.Kind namedSide = exclusiveSide(glyph);
        if (namedSide != null && namedSide != side) {
            return Attempt.fail("现在轮到" + sideName(side) + "走棋，记谱写的是"
                    + sideName(namedSide) + "的「" + glyph + "」");
        }
        int direction;
        switch (third) {
            case '进':
            case '上':
                direction = FORWARD;
                break;
            case '退':
            case '下':
                direction = BACKWARD;
                break;
            case '平':
                direction = LEVEL;
                break;
            default:
                return Attempt.fail("无法识别的方向：'" + third + "'（应为 进/退/平 或 上/下）");
        }
        int number = numeral(fourth);
        if (number < 1) {
            return Attempt.fail("方向后的数字无法识别：'" + fourth + "'");
        }

        Point source = rank == null
                ? sourceByFile(board, side, type, file, third, number)
                : sourceByRank(board, side, type, rank);
        if (source.reason != null) {
            return Attempt.fail(source.reason);
        }
        Point target = destination(side, type, source.row, source.col, direction, number);
        if (target.reason != null) {
            return Attempt.fail(target.reason);
        }
        return new Attempt(new Move(source.row, source.col, target.row, target.col));
    }

    /** 「炮二」形式：起点纵线直接给出，该纵线上必须恰好有一个同类子。 */
    private static Point sourceByFile(XiangqiBoard board, Piece.Kind side,
                                      Piece.XiangqiType type, int file,
                                      char directionChar, int number) {
        int col = columnOfFile(side, file);
        if (col < 0) {
            return Point.error("纵线号越界：" + file);
        }
        int found = -1;
        int count = 0;
        List<Integer> rows = new ArrayList<>();
        for (int row = 0; row < board.rows(); row++) {
            Piece piece = board.get(row, col);
            if (piece != null && piece.kind() == side && piece.type() == type) {
                rows.add(row);
                count++;
            }
        }
        String name = sideName(side) + pieceChar(side, type);
        if (count == 0) {
            return Point.error(name + "不在第 " + file + " 条纵线上");
        }
        if (count == 1) {
            return new Point(rows.get(0), col);
        }
        // 同线多子但只有一枚能走出这一步（如叠仕只有后仕能「进五」）：按方向消歧
        List<Integer> legal = new ArrayList<>();
        for (int row : rows) {
            Point target = destination(side, type, row, col, directionOf(directionChar), number);
            if (target.reason == null
                    && XiangqiRules.isValidMove(board, row, col, target.row, target.col)) {
                legal.add(row);
            }
        }
        if (legal.size() == 1) {
            return new Point(legal.get(0), col);
        }
        if (legal.size() > 1) {
            return Point.error("第 " + file + " 条纵线上有 " + legal.size() + " 个" + name
                    + "都能走出这一步，请用 " + rankHint(count) + " 区分");
        }
        return Point.error("第 " + file + " 条纵线上有 " + count + " 个" + name
                + "，请用 " + rankHint(count) + " 区分");
    }

    private static int directionOf(char directionChar) {
        switch (directionChar) {
            case '退':
            case '下':
                return BACKWARD;
            case '平':
                return LEVEL;
            default:
                return FORWARD;
        }
    }

    /** 「前马」形式：找那条「同类子成组」的纵线，再按前后顺序取其中一个。 */
    private static Point sourceByRank(XiangqiBoard board, Piece.Kind side,
                                      Piece.XiangqiType type, String rank) {
        String name = sideName(side) + pieceChar(side, type);
        List<int[]> groups = new ArrayList<>();
        for (int col = 0; col < board.cols(); col++) {
            int count = 0;
            for (int row = 0; row < board.rows(); row++) {
                Piece piece = board.get(row, col);
                if (piece != null && piece.kind() == side && piece.type() == type) {
                    count++;
                }
            }
            if (count >= 2) {
                groups.add(new int[]{col, count});
            }
        }
        if (groups.isEmpty()) {
            return Point.error("棋盘上没有同线的两个" + name + "，不能用「" + rank + "」");
        }
        List<int[]> fits = new ArrayList<>();
        for (int[] group : groups) {
            if (rankIndex(rank, group[1]) >= 0) {
                fits.add(group);
            }
        }
        if (fits.isEmpty()) {
            return Point.error("同线 " + groups.get(0)[1] + " 个" + name
                    + " 时没有「" + rank + "」这一写法");
        }
        if (fits.size() > 1) {
            return Point.error("有多条纵线都是多个" + name + "，前缀「" + rank + "」有歧义");
        }
        int col = fits.get(0)[0];
        int[] rows = rowsOf(board, side, type, col);
        int index = rankIndex(rank, rows.length);
        if (index < 0) {
            return Point.error("「" + rank + "」无法定位第 " + fileOfColumn(side, col)
                    + " 条纵线上的" + name);
        }
        return new Point(rows[index], col);
    }

    /** 按记谱的「方向 + 数字」算落点；数字对直行子是步数、对斜行子与「平」是目标纵线。 */
    private static Point destination(Piece.Kind side, Piece.XiangqiType type,
                                     int fromRow, int fromCol, int direction, int number) {
        int toRow;
        int toCol;
        if (direction == LEVEL) {
            toRow = fromRow;
            toCol = columnOfFile(side, number);
            if (toCol == fromCol) {
                return Point.error("「平」的目标纵线与起点相同");
            }
        } else {
            int step = side == Piece.Kind.RED ? -1 : 1;
            if (direction == BACKWARD) {
                step = -step;
            }
            if (isStraight(type)) {
                toRow = fromRow + step * number;
                toCol = fromCol;
            } else {
                toCol = columnOfFile(side, number);
                int columns = Math.abs(toCol - fromCol);
                int rows;
                switch (type) {
                    case HORSE:
                        if (columns == 1) {
                            rows = 2;
                        } else if (columns == 2) {
                            rows = 1;
                        } else {
                            return Point.error("马的目标纵线应相隔 1 或 2 条，实际相隔 "
                                    + columns + " 条");
                        }
                        break;
                    case ELEPHANT:
                        if (columns != 2) {
                            return Point.error("相/象的目标纵线应相隔 2 条，实际相隔 "
                                    + columns + " 条");
                        }
                        rows = 2;
                        break;
                    case ADVISOR:
                        if (columns != 1) {
                            return Point.error("仕/士的目标纵线应相隔 1 条，实际相隔 "
                                    + columns + " 条");
                        }
                        rows = 1;
                        break;
                    default:
                        return Point.error("该棋子无法用进/退记谱");
                }
                toRow = fromRow + step * rows;
            }
        }
        if (toRow < 0 || toRow >= GameRules.XIANGQI_ROWS
                || toCol < 0 || toCol >= GameRules.XIANGQI_COLS) {
            return Point.error("目标位置越出棋盘（行 " + toRow + "、列 " + toCol + "）");
        }
        return new Point(toRow, toCol);
    }

    // ---------------------------------------------------------------- 文本切分

    /**
     * 切分棋谱：括号注释被丢掉，括号里恰好是换边词时换成 {@link #SIDE_SWAP} 事件，
     * 其余按空白与中文标点切成着法，并剔除回合号。
     *
     * <p>一次扫描搞定，不用占位符（占位符会和控制字符撞车：输入里真的带 {@code U+0001}
     * 就可能被误认成换边）。
     */
    private static List<String> tokenize(String transcript) {
        List<String> tokens = new ArrayList<>();
        if (transcript == null) {
            return tokens;
        }
        StringBuilder plain = new StringBuilder(transcript.length());
        int index = 0;
        while (index < transcript.length()) {
            char open = transcript.charAt(index);
            char close = closingBracket(open);
            int end = close == 0 ? -1 : transcript.indexOf(close, index + 1);
            if (end < 0) {
                // 普通字符，或没有配对右括号：原样留着，交给解析给出原因
                plain.append(open);
                index++;
                continue;
            }
            if (isSideSwapWord(transcript.substring(index + 1, end))) {
                // 先把事件前面的着法结算掉，顺序才不会乱
                addTokens(tokens, plain);
                plain.setLength(0);
                tokens.add(SIDE_SWAP);
            } else {
                plain.append(' ');   // 其它括号仍是注释
            }
            index = end + 1;
        }
        addTokens(tokens, plain);
        return tokens;
    }

    /** 左括号对应的右括号；不是括号返回 0。 */
    private static char closingBracket(char open) {
        switch (open) {
            case '（':
                return '）';
            case '(':
                return ')';
            case '【':
                return '】';
            case '[':
                return ']';
            case '{':
                return '}';
            default:
                return 0;
        }
    }

    /** 去掉空白后整段就是换边词（{@code （换边）}、{@code （ 换手 ）} 都算）。 */
    private static boolean isSideSwapWord(String text) {
        return SIDE_SWAP_PATTERN.matcher(stripBlank(text)).matches();
    }

    /** 把一段普通文本切成 token 追加到 {@code tokens}；裸写的「换边 / 换手」也是事件。 */
    private static void addTokens(List<String> tokens, CharSequence text) {
        for (String raw : text.toString().split("[\\s，,、；;]+")) {
            String token = normalize(raw);
            if (token.isEmpty() || isMoveNumber(token)) {
                continue;
            }
            tokens.add(isSideSwap(token) ? SIDE_SWAP : token);
        }
    }

    private static String stripBlank(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c) && c != '\u3000') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** 去空白、去控制字符、去首尾标点、去掉可能粘在前面的回合号（如 {@code 1.炮二平五}）。 */
    private static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String token = stripEdges(stripControl(raw.trim()));
        token = stripMoveNumber(token);
        token = stripEdges(token);
        return token.replaceAll("\\s+", "");
    }

    /** 粘进来的控制字符（复制粘贴常见）既不是着法也不是事件，直接丢掉。 */
    private static String stripControl(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isISOControl(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String stripEdges(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isEdgePunctuation(text.charAt(start))) {
            start++;
        }
        while (end > start && isEdgePunctuation(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    private static boolean isEdgePunctuation(char c) {
        return "，,、;；。.．：:！!？?()（）[]【】<>《》「」『』\"'“”‘’".indexOf(c) >= 0;
    }

    /** 剥掉 {@code 1.}、{@code 1、}、{@code 12．} 这类粘在着法前的回合号。 */
    private static String stripMoveNumber(String text) {
        int index = 0;
        while (index < text.length() && isDigit(text.charAt(index))) {
            index++;
        }
        if (index == 0 || index == text.length()) {
            return text;
        }
        if (NUMBER_SEPARATORS.indexOf(text.charAt(index)) >= 0) {
            return text.substring(index + 1);
        }
        return text;
    }

    /** 纯回合号（去标点后只剩数字）在重放时直接丢弃。 */
    private static boolean isMoveNumber(String text) {
        if (text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!isDigit(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isDigit(char c) {
        return (c >= '0' && c <= '9') || (c >= '０' && c <= '９');
    }

    // ---------------------------------------------------------------- 棋子与数字

    private static Piece.XiangqiType typeOf(char c) {
        switch (c) {
            case '帅':
            case '将':
                return Piece.XiangqiType.GENERAL;
            case '仕':
            case '士':
                return Piece.XiangqiType.ADVISOR;
            case '相':
            case '象':
                return Piece.XiangqiType.ELEPHANT;
            case '马':
            case '馬':
                return Piece.XiangqiType.HORSE;
            case '车':
            case '車':
                return Piece.XiangqiType.CHARIOT;
            case '炮':
            case '砲':
                return Piece.XiangqiType.CANNON;
            case '兵':
            case '卒':
                return Piece.XiangqiType.SOLDIER;
            default:
                return null;
        }
    }

    /** 只在某一方使用的字（帅/仕/相/兵 属红，将/士/象/卒 属黑）；车马炮两边通用。 */
    private static Piece.Kind exclusiveSide(char c) {
        switch (c) {
            case '帅':
            case '仕':
            case '相':
            case '兵':
                return Piece.Kind.RED;
            case '将':
            case '士':
            case '象':
            case '卒':
                return Piece.Kind.BLACK;
            default:
                return null;
        }
    }

    private static char pieceChar(Piece.Kind side, Piece.XiangqiType type) {
        boolean red = side == Piece.Kind.RED;
        switch (type) {
            case GENERAL:
                return red ? '帅' : '将';
            case ADVISOR:
                return red ? '仕' : '士';
            case ELEPHANT:
                return red ? '相' : '象';
            case HORSE:
                return '馬';
            case CHARIOT:
                return '車';
            case CANNON:
                return '炮';
            case SOLDIER:
                return red ? '兵' : '卒';
            default:
                return 0;
        }
    }

    /** 解析单个数字字符：汉字、半角、全角都认；认不出返回 -1。 */
    private static int numeral(char c) {
        int index = RED_DIGITS.indexOf(c);
        if (index >= 0) {
            return index + 1;
        }
        if (c >= '1' && c <= '9') {
            return c - '0';
        }
        if (c >= '１' && c <= '９') {
            return c - '１' + 1;
        }
        return -1;
    }

    private static char digitChar(Piece.Kind side, int number) {
        String digits = side == Piece.Kind.RED ? RED_DIGITS : BLACK_DIGITS;
        return digits.charAt(number - 1);
    }

    /** 纵线号（1..9）→ 列号：红方从右往左数，黑方从左往右数。 */
    private static int columnOfFile(Piece.Kind side, int file) {
        if (file < 1 || file > GameRules.XIANGQI_COLS) {
            return -1;
        }
        return side == Piece.Kind.RED ? GameRules.XIANGQI_COLS - file : file - 1;
    }

    private static int fileOfColumn(Piece.Kind side, int col) {
        return side == Piece.Kind.RED ? GameRules.XIANGQI_COLS - col : col + 1;
    }

    /** 棋盘上「同线同类子不少于 2 个」的纵线有几条。 */
    private static int countGroups(XiangqiBoard board, Piece.Kind side, Piece.XiangqiType type) {
        int groups = 0;
        for (int col = 0; col < board.cols(); col++) {
            if (rowsOf(board, side, type, col).length >= 2) {
                groups++;
            }
        }
        return groups;
    }

    /** 同一条纵线上该方同类子的行号，按「前 → 后」排序。 */
    private static int[] rowsOf(XiangqiBoard board, Piece.Kind side,
                                Piece.XiangqiType type, int col) {
        List<Integer> rows = new ArrayList<>();
        for (int row = 0; row < board.rows(); row++) {
            Piece piece = board.get(row, col);
            if (piece != null && piece.kind() == side && piece.type() == type) {
                rows.add(row);
            }
        }
        int[] result = new int[rows.size()];
        for (int i = 0; i < result.length; i++) {
            // 红方前方是行号更小的一侧，升序即前 → 后；黑方相反
            result[i] = side == Piece.Kind.RED
                    ? rows.get(i)
                    : rows.get(rows.size() - 1 - i);
        }
        return result;
    }

    /** 同线多子的前缀写法：2 个、3 个、4 个、5 个。 */
    private static String rankLabels(int count) {
        switch (count) {
            case 2:
                return "前后";
            case 3:
                return "前中后";
            case 4:
                return "前二三四";
            case 5:
                return "前二三四五";
            default:
                return null;
        }
    }

    /** 前缀字符：前/后/中 或 二/三/四/五（也接受半角 2..5）；不是前缀返回 null。 */
    private static String rankLabel(char c) {
        switch (c) {
            case '前':
            case '后':
            case '中':
                return String.valueOf(c);
            case '二':
            case '三':
            case '四':
            case '五':
                return String.valueOf(c);
            case '2':
            case '3':
            case '4':
            case '5':
                return String.valueOf(c);
            default:
                return null;
        }
    }

    /** 提示里用的「前/后」「前/中/后」这类写法列表。 */
    private static String rankHint(int count) {
        String labels = rankLabels(count);
        if (labels == null) {
            return "其他写法";
        }
        StringBuilder hint = new StringBuilder();
        for (int i = 0; i < labels.length(); i++) {
            if (i > 0) {
                hint.append('/');
            }
            hint.append(labels.charAt(i));
        }
        return hint.toString();
    }

    /** 前缀在同组前缀串里的下标；该前缀对这个子数不成立时返回 -1。 */
    private static int rankIndex(String label, int count) {
        String labels = rankLabels(count);
        if (labels == null) {
            return -1;
        }
        // 半角数字前缀（黑方写法）按同位置换算成汉字再匹配
        int index = labels.indexOf(label);
        if (index >= 0) {
            return index;
        }
        int numeric = numeral(label.charAt(0));
        if (numeric >= 2 && numeric <= labels.length()) {
            return numeric - 1;
        }
        return -1;
    }

    private static int indexOf(int[] values, int value) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] == value) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isStraight(Piece.XiangqiType type) {
        return type == Piece.XiangqiType.CHARIOT
                || type == Piece.XiangqiType.CANNON
                || type == Piece.XiangqiType.SOLDIER
                || type == Piece.XiangqiType.GENERAL;
    }

    private static String sideName(Piece.Kind side) {
        return side == Piece.Kind.RED ? "红方" : "黑方";
    }

    private static Piece.Kind opposite(Piece.Kind side) {
        return side == Piece.Kind.RED ? Piece.Kind.BLACK : Piece.Kind.RED;
    }

    private static String describeMove(XiangqiBoard board, Move move) {
        String notation = toNotation(board, move.fromRow, move.fromCol,
                move.toRow, move.toCol);
        String coords = "(" + move.fromRow + "," + move.fromCol + ") → ("
                + move.toRow + "," + move.toCol + ")";
        return notation == null ? coords : notation + " " + coords;
    }
}