package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 复习记录页状态维度筛选的口径：
 * 只有 FINISHED 算「已完成」，ACTIVE 与 ABANDONED 都算「未完成」，与卡片文案一致。
 */
public class ReviewStatusFilterTest {

    @Test
    public void anyFilterPassesEverything() {
        assertTrue(ReviewSession.matchesStatusFilter(ReviewSession.STATUS_FINISHED, ReviewSession.STATUS_FILTER_ANY));
        assertTrue(ReviewSession.matchesStatusFilter(ReviewSession.STATUS_ACTIVE, ReviewSession.STATUS_FILTER_ANY));
        assertTrue(ReviewSession.matchesStatusFilter(ReviewSession.STATUS_ABANDONED, ReviewSession.STATUS_FILTER_ANY));
    }

    @Test
    public void doneFilterKeepsOnlyFinished() {
        assertTrue(ReviewSession.matchesStatusFilter(ReviewSession.STATUS_FINISHED, ReviewSession.STATUS_FILTER_DONE));
        assertFalse(ReviewSession.matchesStatusFilter(ReviewSession.STATUS_ACTIVE, ReviewSession.STATUS_FILTER_DONE));
        assertFalse(ReviewSession.matchesStatusFilter(ReviewSession.STATUS_ABANDONED, ReviewSession.STATUS_FILTER_DONE));
    }

    @Test
    public void undoneFilterKeepsActiveAndAbandoned() {
        assertFalse(ReviewSession.matchesStatusFilter(ReviewSession.STATUS_FINISHED, ReviewSession.STATUS_FILTER_UNDONE));
        assertTrue(ReviewSession.matchesStatusFilter(ReviewSession.STATUS_ACTIVE, ReviewSession.STATUS_FILTER_UNDONE));
        assertTrue(ReviewSession.matchesStatusFilter(ReviewSession.STATUS_ABANDONED, ReviewSession.STATUS_FILTER_UNDONE));
    }

    @Test
    public void nullStatusCountsAsUndone() {
        assertTrue(ReviewSession.matchesStatusFilter(null, ReviewSession.STATUS_FILTER_UNDONE));
        assertFalse(ReviewSession.matchesStatusFilter(null, ReviewSession.STATUS_FILTER_DONE));
    }
}
