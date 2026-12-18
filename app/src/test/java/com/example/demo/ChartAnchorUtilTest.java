package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 柱图视口锚点单测：位置按「左端是哪一天」换算，越界一律夹到端点，不把正在看过去的人扔回今天。
 */
public class ChartAnchorUtilTest {

    private static final long START = 20000L;
    private static final int LEN = 60;

    @Test
    public void indexFor_insideAxisKeepsThatDay() {
        assertEquals(0, ChartAnchorUtil.indexFor(START, START, LEN, 40));
        assertEquals(22, ChartAnchorUtil.indexFor(START + 22.4, START, LEN, 40));
        assertEquals(LEN - 1, ChartAnchorUtil.indexFor(START + LEN - 1, START, LEN, 40));
    }

    @Test
    public void indexFor_earlierThanAxisClampsToLeftEnd() {
        // 换到更短的题库、那边没有这么早的日子：停在它自己的最早一天，而不是今天
        assertEquals(0, ChartAnchorUtil.indexFor(START - 40, START, LEN, 40));
    }

    @Test
    public void indexFor_laterThanAxisClampsToRightEnd() {
        assertEquals(LEN - 1, ChartAnchorUtil.indexFor(START + 400, START, LEN, 40));
    }

    @Test
    public void indexFor_noAnchorFallsBackToTodayCell() {
        assertEquals(40, ChartAnchorUtil.indexFor(Double.NaN, START, LEN, 40));
        // 兜底下标本身越界也要夹住
        assertEquals(0, ChartAnchorUtil.indexFor(Double.NaN, START, LEN, -5));
        assertEquals(LEN - 1, ChartAnchorUtil.indexFor(Double.NaN, START, LEN, 999));
    }

    @Test
    public void dayAt_readsLeftEdgeDayFromPixels() {
        int chartWidth = 1200;
        assertEquals(START, ChartAnchorUtil.dayAt(0, chartWidth, START, LEN), 0.0001);
        assertEquals(START + LEN, ChartAnchorUtil.dayAt(chartWidth, chartWidth, START, LEN), 0.0001);
        assertEquals(START + 10.5, ChartAnchorUtil.dayAt(210, chartWidth, START, LEN), 0.0001);
    }

    @Test
    public void dayAt_notLaidOutYetIsNotADay() {
        assertTrue(Double.isNaN(ChartAnchorUtil.dayAt(0, 0, START, LEN)));
        assertTrue(Double.isNaN(ChartAnchorUtil.dayAt(120, 1200, START, 0)));
    }
}
