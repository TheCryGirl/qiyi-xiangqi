package com.qiyi.board.practice;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.engine.PositionValidator;
import com.qiyi.board.model.ChineseNotation;
import com.qiyi.board.model.Fen;
import com.qiyi.board.model.Piece;
import com.qiyi.board.model.XiangqiBoard;
import com.qiyi.board.model.XiangqiRules;
import com.qiyi.board.result.PickText;
import com.qiyi.board.result.PvTrail;
import com.qiyi.board.result.SearchPick;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** 本地练习的一条实走分支；每个局面键包含行棋方，不继承导入前的历史。 */
public final class PracticeGame {
    private final List<String> positions = new ArrayList<>();
    private final List<String> moves = new ArrayList<>();
    private final List<String> protocol = new ArrayList<>();

    public String initialFen() { return positions.get(0); }
    public List<String> protocolMoves() { return Collections.unmodifiableList(new ArrayList<>(protocol)); }

    public PracticeGame(String initialFen) {
        XiangqiBoard initial;
        try {
            initial = decode(initialFen);
        } catch (Fen.FenFormatException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
        PositionValidator.Result validation = PositionValidator.validateXiangqi(initial);
        if (!validation.ok()) throw new IllegalArgumentException(validation.message());
        positions.add(Fen.encode(initial));
    }

    private static XiangqiBoard decode(String fen) {
        // 通用 Fen 允许缺省为红先，练习截图不能据此猜测行棋方。
        if (fen == null || fen.trim().split("\\s+", 2).length < 2) {
            throw new Fen.FenFormatException("请先确认行棋方");
        }
        XiangqiBoard board = new XiangqiBoard();
        Fen.decodeInto(fen, board);
        board.clearHistory();
        return board;
    }

    /** 仅返回快照，视图编辑或试走不会改动实战历史。 */
    public XiangqiBoard board() {
        return decode(fen());
    }

    public String fen() {
        return positions.get(positions.size() - 1);
    }

    public List<String> notation() {
        return Collections.unmodifiableList(new ArrayList<>(moves));
    }

    public int repetitions() {
        return Collections.frequency(positions, fen());
    }

    public boolean play(String uci) {
        XiangqiBoard next = board();
        int[] step = legalStep(next, uci);
        if (step == null) return false;
        String text = ChineseNotation.toNotation(next, step[0], step[1], step[2], step[3]);
        if (text == null) return false;
        apply(next, step);
        positions.add(Fen.encode(next));
        moves.add(text);
        protocol.add(uci);
        return true;
    }

    public boolean undo() {
        if (moves.isEmpty()) return false;
        positions.remove(positions.size() - 1);
        moves.remove(moves.size() - 1);
        protocol.remove(protocol.size() - 1);
        return true;
    }

    /** 截图必须能由当前局面合法走一步得到，包括吃子和换手；不猜测缺失的中间手。 */
    public String singleStepTo(String nextFen) {
        XiangqiBoard next;
        try {
            next = decode(nextFen);
        } catch (Fen.FenFormatException e) {
            return null;
        }
        XiangqiBoard probe = board();
        if (probe.sideToMove() == next.sideToMove()) return null;
        int fromRow = -1, fromCol = -1, toRow = -1, toCol = -1;
        for (int row = 0; row < probe.rows(); row++) {
            for (int col = 0; col < probe.cols(); col++) {
                Piece after = next.get(row, col);
                if (Objects.equals(probe.get(row, col), after)) continue;
                if (after == null) {
                    if (fromRow != -1) return null;
                    fromRow = row;
                    fromCol = col;
                } else {
                    if (toRow != -1) return null;
                    toRow = row;
                    toCol = col;
                }
            }
        }
        String uci = PvTrail.protocolMove(probe.kind(), fromRow, fromCol, toRow, toCol);
        int[] step = legalStep(probe, uci);
        if (step == null) return null;
        apply(probe, step);
        return Fen.encode(probe).equals(Fen.encode(next)) ? uci : null;
    }

    /**
     * Only a single friendly piece can leave its square during two plies. Try its legal
     * destinations and derive the reply from the remaining diff, including recaptures
     * which restore an identical piece at the destination. Never commit a partial path.
     */
    public boolean recoverPair(String targetFen) {
        XiangqiBoard root=board(), target;
        try { target=decode(targetFen); }
        catch (Fen.FenFormatException e) { return false; }
        if(root.sideToMove()!=target.sideToMove() || !PositionValidator.validateXiangqi(target).ok())return false;
        int from=-1, changes=0;
        for(int i=0;i<90;i++) {
            Piece before=root.get(i/9,i%9), after=target.get(i/9,i%9);
            if(Objects.equals(before,after))continue;
            if(++changes>4)return false;
            if(before!=null && before.kind()==root.sideToMove()) {
                // The reply may capture a second friendly piece. Only an emptied
                // square or the reply's destination can be the first origin.
                if(after==null) {
                    if(from!=-1)return false;
                    from=i;
                }
            }
        }
        if(changes<2)return false;
        String goal=Fen.encode(target);
        PracticeGame unique=null;
        for(int start=0;start<90;start++) {
            if(from>=0 && from!=start)continue;
            Piece p=root.get(start/9,start%9);
            if(p==null || p.kind()!=root.sideToMove() || Objects.equals(p,target.get(start/9,start%9)))continue;
            for(int end=0;end<90;end++) {
                Piece dest=target.get(end/9,end%9);
                if(dest==null || (dest.kind()==p.kind() && !dest.equals(p)))continue;
                if(!XiangqiRules.isValidMove(root,start/9,start%9,end/9,end%9))continue;
                PracticeGame probe=new PracticeGame(fen());
                if(!probe.play(PvTrail.protocolMove(root.kind(),start/9,start%9,end/9,end%9)))continue;
                String reply=probe.singleStepTo(goal);
                if(reply==null || !probe.play(reply) || !goal.equals(probe.fen()))continue;
                if(unique!=null)return false;
                unique=probe;
            }
        }
        if(unique==null)return false;
        positions.addAll(unique.positions.subList(1,3));
        moves.addAll(unique.moves);
        protocol.addAll(unique.protocol);
        return true;
    }

    public enum Policy {
        CONSERVATIVE(10), BALANCED(25), ACTIVE(50);

        private final int maxLossCp;

        Policy(int maxLossCp) {
            this.maxLossCp = maxLossCp;
        }
    }

    public static final class Decision {
        public final String best;
        public final String move;
        public final String reason;

        private Decision(String best, String move, String reason) {
            this.best = best;
            this.move = move;
            this.reason = reason;
        }
    }

    /** 只给建议；控制器须先核对本次搜索所属的会话与根 FEN，落子另调 play。 */
    public Decision choose(SearchPick pick, Policy policy) {
        String best = pick == null ? null : pick.finalMove();
        if (best == null) {
            String reason = pick != null && pick.finalWasNoLegalMove() ? "引擎无合法着法" : "未收到最终着法";
            return new Decision(null, null, reason);
        }
        // 结束行可能复制了另一手的评分。只用明确指向最终着法的 info 行。
        EngineResult root = null;
        for (int rank = 1; rank <= 5; rank++) {
            EngineResult info = pick.candidate(rank);
            if (best.equals(infoMove(info))) {
                root = info;
                break;
            }
        }
        int visits = previousVisits(best, root);
        if (visits < 0) {
            // 预测应手失效时，不丢掉合法的最终着法，也不用该条 PV 的分值变招。
            visits = previousVisits(best, null);
            if (visits < 0) return new Decision(best, null, "最终着法不符合当前局面或行棋方");
            String risk = visits > 0 ? "存在重复风险，" : "";
            return new Decision(best, best, risk + "预测应手非法，保留合法一选");
        }
        if (visits == 0) return new Decision(best, best, "采用引擎一选");
        if (visits == 1) return new Decision(best, best, "预测局面将重复出现第 2 次，保留一选");
        if (!exactCp(root) || root.scoreValue() < 0) {
            return new Decision(best, best, "存在重复风险，杀棋、劣势或评分不可比较，保留一选");
        }

        int budget = policy == null ? Policy.CONSERVATIVE.maxLossCp : policy.maxLossCp;
        EngineResult alternative = null;
        for (int rank = 1; rank <= 5; rank++) {
            EngineResult line = pick.candidate(rank);
            if (!exactCp(line) || line.scoreValue() < 0 || line.depth() != root.depth()
                    || line.requestToken() != root.requestToken()) {
                continue;
            }
            String move = infoMove(line);
            if (move == null || best.equals(move) || !move.equals(pick.moveOf(rank))) continue;
            if (Math.abs((long) root.scoreValue() - line.scoreValue()) > budget) continue;
            if (previousVisits(move, line) != 0) continue;
            if (alternative == null || line.scoreValue() > alternative.scoreValue()) alternative = line;
        }
        if (alternative == null) return new Decision(best, best, "存在重复风险，无合适变招，保留一选");
        int gap = Math.abs(root.scoreValue() - alternative.scoreValue());
        return new Decision(best, infoMove(alternative), "避免局面重复第 " + (visits + 1)
                + " 次，改走同深度候选（分差 " + gap + " cp）");
    }

    private static String infoMove(EngineResult info) {
        if (info == null) return null;
        if (info.principalVariation().isEmpty()) return info.bestMove();
        String first = info.principalVariation().get(0);
        return info.bestMove() == null || info.bestMove().equals(first) ? first : null;
    }

    private static boolean exactCp(EngineResult info) {
        if (info == null || info.depth() <= 0 || info.scoreKind() != EngineResult.ScoreKind.PIKAFISH_CP
                || info.scoreValue() == EngineResult.UNKNOWN) return false;
        // 协议解析器只保存数值，单边上下界仍在原始 info 中，不能当成精确分差。
        String raw = info.rawLine();
        return raw == null || (!raw.contains("lowerbound") && !raw.contains("upperbound"));
    }

    /** 试走本手和 PV 给出的第一应手，取两者历史出现次数的最大值；-1 表示非法。 */
    private int previousVisits(String move, EngineResult info) {
        XiangqiBoard probe = board();
        int[] step = legalStep(probe, move);
        if (step == null) return -1;
        apply(probe, step);
        int visits = Collections.frequency(positions, Fen.encode(probe));
        if (info == null || info.principalVariation().size() < 2) return visits;
        int[] reply = legalStep(probe, info.principalVariation().get(1));
        if (reply == null) return -1;
        apply(probe, reply);
        return Math.max(visits, Collections.frequency(positions, Fen.encode(probe)));
    }

    private static int[] legalStep(XiangqiBoard board, String uci) {
        int[] step = PickText.parse(board.kind(), uci, board.rows(), board.cols());
        if (step == null) return null;
        Piece piece = board.get(step[0], step[1]);
        if (piece == null || piece.kind() != board.sideToMove()) return null;
        return XiangqiRules.isValidMove(board, step[0], step[1], step[2], step[3]) ? step : null;
    }

    private static void apply(XiangqiBoard board, int[] step) {
        Piece piece = board.get(step[0], step[1]);
        board.set(step[0], step[1], null);
        board.set(step[2], step[3], piece);
        board.setSideToMove(piece.kind() == Piece.Kind.RED ? Piece.Kind.BLACK : Piece.Kind.RED);
    }
}
