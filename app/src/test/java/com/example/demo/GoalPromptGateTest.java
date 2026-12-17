package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 「今日目标已完成」询问的一天一次规则 */
public class GoalPromptGateTest {

    @Test
    public void shouldAsk_whenNeverAskedOrDayChanged() {
        assertTrue(GoalPromptGate.shouldAsk(null, "2026-12-17"));
        assertTrue(GoalPromptGate.shouldAsk("", "2026-12-17"));
        assertTrue(GoalPromptGate.shouldAsk("2026-12-16", "2026-12-17"));
    }

    @Test
    public void shouldNotAsk_whenAlreadyAskedToday() {
        assertFalse(GoalPromptGate.shouldAsk("2026-12-17", "2026-12-17"));
    }
}
