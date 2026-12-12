package com.qiyi.board.result;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.XiangqiBoard;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class DailyReviewTest {
    @Test public void dailyReviewLeavesHiddenRanksUnbuiltButPreservesContinuation() {
        XiangqiBoard board = new XiangqiBoard(); board.setupInitialPosition();
        SearchPick pick = new SearchPick();
        for (int i = 1; i <= 3; i++) {
            pick.merge(EngineResult.builder(2).multiPvIndex(i).depth(14)
                    .principalVariation(Arrays.asList(i == 1 ? "h2e2" : "b2e2", "h9g7", "h0g2")).build());
        }
        XiangqiReview full = XiangqiReview.of(board, pick, PickText.State.PROGRESS);
        XiangqiReview daily = XiangqiReview.summary(board, pick, PickText.State.PROGRESS);
        assertEquals("炮二平五", daily.move);
        assertEquals("馬8进7  馬二进三", daily.continuation);
        assertEquals(full.continuation, daily.continuation);
        assertEquals("14", daily.depth);
        assertEquals("", daily.ranks);
        assertEquals(3, full.ranks.split("\n").length);
    }
}
