package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 「超时」筛选的判定：会话里只要有一道已答题的用时严格超过阈值就算命中。
 */
public class OvertimeFilterTest {

    private static final long TEN_MIN = 10L * 60 * 1000;

    private static ReviewSession.Item item(long dwellMs) {
        ReviewSession.Item it = new ReviewSession.Item();
        it.dwellMs = dwellMs;
        return it;
    }

    private static ReviewSession session(ReviewSession.Item... items) {
        ReviewSession s = new ReviewSession();
        for (ReviewSession.Item it : items) s.items.add(it);
        return s;
    }

    @Test
    public void oneOvertimeItemHits() {
        assertTrue(session(item(1000), item(TEN_MIN + 1)).hasOvertimeItem(TEN_MIN));
    }

    @Test
    public void equalOrLessDoesNotHit() {
        assertFalse(session(item(TEN_MIN), item(1000)).hasOvertimeItem(TEN_MIN));
        assertFalse(session(item(0), item(0)).hasOvertimeItem(TEN_MIN));
    }

    @Test
    public void unansweredDoesNotHit() {
        // 未答 / 正在计时：dwellMs 仍是 0，不该被算成超时
        ReviewSession.Item pending = new ReviewSession.Item();
        pending.questionId = "q1";
        assertFalse(session(pending).hasOvertimeItem(TEN_MIN));
    }

    @Test
    public void emptyOrInvalidNeverHits() {
        assertFalse(session().hasOvertimeItem(TEN_MIN));
        assertFalse(session(item(TEN_MIN * 3)).hasOvertimeItem(0));
        assertFalse(session(item(TEN_MIN * 3)).hasOvertimeItem(-1));
        ReviewSession noItems = new ReviewSession();
        noItems.items = null;
        assertFalse(noItems.hasOvertimeItem(TEN_MIN));
    }
}
