package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;

/**
 * 「今日完成去向」分桶单测：E 级回炉落今天、1..window-1 按天落格、窗口外丢弃、空输入全 0。
 */
public class TodayDestUtilTest {

    @Test
    public void bucketOf_eLevelBackToToday() {
        assertEquals(0, TodayDestUtil.bucketOf(0, 8));      // 答「不会」→ 间隔 0，今天回炉
        assertEquals(0, TodayDestUtil.bucketOf(-3, 8));     // 负偏移（模糊退过档）也不会掉到未来格
    }

    @Test
    public void bucketOf_mapsByLeftDays() {
        assertEquals(1, TodayDestUtil.bucketOf(1, 8));      // D 级：明天
        assertEquals(3, TodayDestUtil.bucketOf(3, 8));      // C 级
        assertEquals(7, TodayDestUtil.bucketOf(7, 8));      // B 级，正好落在窗口最后一格
    }

    @Test
    public void bucketOf_outOfWindow() {
        assertEquals(-1, TodayDestUtil.bucketOf(8, 8));     // 窗口是 0..7，第 8 天已经看不到
        assertEquals(-1, TodayDestUtil.bucketOf(30, 8));
    }

    @Test
    public void buckets_groupsAndDrops() {
        long[] left = {0, 1, 1, 3, 7, 30};                  // 6 道今日完成
        int[] out = TodayDestUtil.buckets(left, 8);
        assertEquals(1, out[0]);                            // 1 道回炉
        assertEquals(2, out[1]);                            // 2 道明天
        assertEquals(1, out[3]);
        assertEquals(1, out[7]);
        int sum = 0;
        for (int c : out) sum += c;
        assertEquals(5, sum);                               // 30 天那道被窗口丢掉，不该偷偷并进别格
    }

    @Test
    public void buckets_emptyAndDegenerateWindow() {
        assertArrayEquals(new int[8], TodayDestUtil.buckets(null, 8));
        assertArrayEquals(new int[8], TodayDestUtil.buckets(new long[0], 8));
        // 窗口小于 2 时按 2 处理：0 与 1 两格，至少不会越界
        int[] tiny = TodayDestUtil.buckets(new long[]{0, 1, 1}, 1);
        assertEquals(2, tiny.length);
        assertEquals(1, tiny[0]);
        assertEquals(2, tiny[1]);
    }
}
