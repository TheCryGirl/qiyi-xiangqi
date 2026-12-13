package com.qiyi.board.practice;

import org.junit.Test;
import static org.junit.Assert.*;

public class RoundGateTest {
    @Test public void pauseAndNewSearchInvalidatePendingMovesEvenOnSameBoard() {
        RoundGate gate = new RoundGate();
        long first = gate.begin("A w"); gate.cancel();
        assertFalse(gate.finish(first, "A w", first));
        long second = gate.begin("A w");
        assertFalse(gate.finish(first, "A w", first));
        assertTrue(gate.finish(second, "A w", second));
        assertFalse(gate.finish(second, "A w", second));
    }
    @Test public void wrongTurnOrTokenRejectsMove() {
        RoundGate gate = new RoundGate();
        long t = gate.begin("A w"); assertFalse(gate.finish(t, "A b", t));
        t = gate.begin("A w"); assertFalse(gate.finish(t, "A w", t+1));
        assertFalse(gate.matches(t,"A w"));
    }
}
