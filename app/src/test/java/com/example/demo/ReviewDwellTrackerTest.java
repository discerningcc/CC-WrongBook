package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 本题停留计时的口径单测：按题目 id 归属，同题反复进入累积、换题归零、回来续上、暂停冻结、重建序列化。
 * 这层是纯运算，时间戳全部由调用方传入，测试里直接喂毫秒。
 */
public class ReviewDwellTrackerTest {

    private static final String Q1 = "q1";
    private static final String Q2 = "q2";
    private static final String Q3 = "q3";

    @Test
    public void sameQuestionAcrossEntries_keepsTotal() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        assertEquals(60_000, t.now(60_000));
        // 同一道题再进入（例如从详情页返回）：只换段起点，累计不丢
        t.begin(Q1, 60_000, false);
        assertEquals(90_000, t.now(90_000));
    }

    @Test
    public void switchToAnotherQuestion_startsFromZero() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        t.now(60_000);
        t.begin(Q2, 60_000, false);
        assertEquals(0, t.now(60_000));
        assertEquals(10_000, t.now(70_000));
    }

    @Test
    public void returnToPreviousQuestion_resumesExistingTotal() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        t.now(60_000);              // 第一题看了 60 秒
        t.begin(Q2, 60_000, false); // 换第二题，第一题结算为 60 秒
        assertEquals(10_000, t.now(70_000));
        t.begin(Q1, 70_000, false); // 菜单「上一题」退回第一题
        assertEquals(60_000, t.now(70_000));
        assertEquals(70_000, t.now(80_000));
    }

    @Test
    public void pauseFreezesAndResumeContinues() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        assertEquals(30_000, t.now(30_000));
        t.pause(30_000);
        assertEquals(30_000, t.now(90_000));   // 暂停期间不走秒
        t.resume(90_000);
        assertEquals(60_000, t.now(120_000));
    }

    @Test
    public void beginWhilePausedStaysFrozen() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        assertEquals(20_000, t.now(20_000));
        t.begin(Q1, 20_000, true);             // 暂停态下重绘
        assertEquals(20_000, t.now(80_000));
        t.resume(80_000);
        assertEquals(30_000, t.now(90_000));
    }

    @Test
    public void settleIsIdempotent() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        t.settle(40_000);
        t.settle(40_000);
        t.settle(90_000);
        assertEquals(40_000, t.now(100_000));
    }

    @Test
    public void serializeRoundTripsTotals() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        t.settle(60_000);
        t.begin(Q2, 60_000, false);
        t.settle(65_000);

        ReviewDwellTracker restored = new ReviewDwellTracker();
        restored.restore(t.serialize());
        restored.begin(Q1, 100_000, false);
        assertEquals(60_000, restored.now(100_000));
        restored.begin(Q2, 100_000, false);
        assertEquals(5_000, restored.now(100_000));

        restored.begin(Q1, 100_000, false);
        assertEquals(70_000, restored.now(110_000));
    }

    @Test
    public void restoreIgnoresMalformedSegments() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.restore(null);
        assertEquals(0, t.now(0));

        t.restore("broken;q1=;=5;q2=abc;q3=1200");
        t.begin(Q3, 0, false);
        assertEquals(1_200, t.now(0));
    }

    @Test
    public void nullQuestionIdNeverCounts() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(null, 0, false);
        assertEquals(0, t.now(10_000));
        t.resume(10_000);
        assertEquals(0, t.now(20_000));
    }

    @Test
    public void clearDropsEverything() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        t.settle(50_000);
        t.clear();
        assertEquals(null, t.currentQuestionId());
        t.begin(Q1, 50_000, false);
        assertEquals(0, t.now(50_000));
        assertEquals(10_000, t.now(60_000));
        assertTrue(t.serialize().isEmpty());
    }
}
