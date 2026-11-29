package com.example.demo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 复习页等级遮盖状态机：设置开隐藏才遮、揭示后只对本题有效、换题必须回到遮盖 */
public class ReviewLevelMaskTest {

    @Test
    public void masksOnlyWhenSettingOnAndNotRevealed() {
        assertTrue(ReviewLevelMask.masked(true, false));
        assertFalse(ReviewLevelMask.masked(true, true));
        assertFalse(ReviewLevelMask.masked(false, false));
        assertFalse(ReviewLevelMask.masked(false, true));
    }

    @Test
    public void tapRevealsOnlyWhileMasked() {
        assertTrue(ReviewLevelMask.tapReveals(true, false));
        assertFalse(ReviewLevelMask.tapReveals(true, true));
        assertFalse(ReviewLevelMask.tapReveals(false, false));
        assertEquals(ReviewLevelMask.masked(true, false), ReviewLevelMask.tapReveals(true, false));
        assertEquals(ReviewLevelMask.masked(true, true), ReviewLevelMask.tapReveals(true, true));
    }

    @Test
    public void questionChangeResetsReveal() {
        assertTrue(ReviewLevelMask.differsFromRendered(null, "q1"));
        assertFalse(ReviewLevelMask.differsFromRendered("q1", "q1"));
        assertTrue(ReviewLevelMask.differsFromRendered("q1", "q2"));
    }
}
