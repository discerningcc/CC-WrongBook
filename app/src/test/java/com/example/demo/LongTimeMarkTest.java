package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 超长用时判定：严格大于阈值才算，正好等于不算；开关关闭或阈值非法一律不算。
 */
public class LongTimeMarkTest {

    private static final long TEN_MIN = 10L * 60 * 1000;

    @Test
    public void overThresholdIsMarked() {
        assertTrue(LongTimeMark.isOver(TEN_MIN + 1, true, TEN_MIN));
        assertTrue(LongTimeMark.isOver(86L * 60 * 1000, true, TEN_MIN));
    }

    @Test
    public void equalOrLessIsNotMarked() {
        assertFalse(LongTimeMark.isOver(TEN_MIN, true, TEN_MIN));
        assertFalse(LongTimeMark.isOver(TEN_MIN - 1, true, TEN_MIN));
        assertFalse(LongTimeMark.isOver(0, true, TEN_MIN));
    }

    @Test
    public void disabledNeverMarks() {
        assertFalse(LongTimeMark.isOver(3L * 60 * 60 * 1000, false, TEN_MIN));
    }

    @Test
    public void invalidThresholdNeverMarks() {
        assertFalse(LongTimeMark.isOver(3L * 60 * 60 * 1000, true, 0));
        assertFalse(LongTimeMark.isOver(3L * 60 * 60 * 1000, true, -1));
    }
}
