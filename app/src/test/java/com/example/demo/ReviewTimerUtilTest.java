package com.example.demo;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** 复习计时：离开页面再回来的空档结算 */
public class ReviewTimerUtilTest {

    private static final long LIMIT = 30L * 60 * 1000;

    @Test
    public void shortGapIsCharged() {
        long leave = 1_000_000L;
        assertEquals(3 * 60 * 1000L,
                ReviewTimerUtil.chargeableGapMs(false, leave, leave + 3 * 60 * 1000L, LIMIT));
    }

    @Test
    public void gapExactlyAtLimitIsCharged() {
        long leave = 1_000_000L;
        assertEquals(LIMIT, ReviewTimerUtil.chargeableGapMs(false, leave, leave + LIMIT, LIMIT));
    }

    @Test
    public void gapOverLimitIsDropped() {
        long leave = 1_000_000L;
        assertEquals(0, ReviewTimerUtil.chargeableGapMs(false, leave, leave + LIMIT + 1, LIMIT));
    }

    @Test
    public void pausedGapIsNotCharged() {
        long leave = 1_000_000L;
        assertEquals(0,
                ReviewTimerUtil.chargeableGapMs(true, leave, leave + 60_000L, LIMIT));
    }

    @Test
    public void neverLeftIsZero() {
        assertEquals(0, ReviewTimerUtil.chargeableGapMs(false, 0, 1_000_000L, LIMIT));
    }

    @Test
    public void clockRollbackIsZero() {
        long leave = 1_000_000L;
        assertEquals(0, ReviewTimerUtil.chargeableGapMs(false, leave, leave - 5_000L, LIMIT));
    }
}
