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
    public void snapshotIncludesRunningSegmentWithoutChangingState() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        assertEquals("q1=30000", t.snapshot(30_000));
        // 快照不改状态：界面继续走秒
        assertEquals(30_000, t.now(30_000));
        assertEquals(40_000, t.now(40_000));
    }

    @Test
    public void snapshotCoversAllQuestionsForSessionRestore() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        t.settle(20_000);
        t.credit(Q1, 5_000);
        t.begin(Q2, 20_000, false);
        String snap = t.snapshot(50_000);      // Q1 已结算 25 秒，Q2 当前段 30 秒
        ReviewDwellTracker back = new ReviewDwellTracker();
        back.restore(snap);
        back.begin(Q1, 0, false);
        assertEquals(25_000, back.now(0));
        back.begin(Q2, 0, false);
        assertEquals(30_000, back.now(0));
    }

    @Test
    public void resetCurrentQuestionStartsFromZeroAndKeepsRunning() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        assertEquals(80_000, t.now(80_000));
        t.reset(Q1, 80_000);
        assertEquals(0, t.now(80_000));
        assertEquals(10_000, t.now(90_000));   // 重置后继续走
    }

    @Test
    public void resetKeepsOtherQuestionsAndFrozenState() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        t.settle(30_000);
        t.begin(Q2, 30_000, false);
        t.settle(50_000);                       // 冻结在 Q2
        t.reset(Q2, 10_000);
        t.reset(null, 10_000);
        t.reset("", 10_000);
        assertEquals(0, t.now(10_000));         // 冻结态仍是 0，不会因重置开始走秒
        assertEquals(0, t.now(20_000));
        t.begin(Q1, 20_000, false);
        assertEquals(30_000, t.now(20_000));    // 别的题不受影响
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

    @Test
    public void creditAddsLeaveGapToCurrentQuestion() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        assertEquals(20_000, t.now(20_000));
        t.pause(20_000);                 // 离开页面：冻结
        t.credit(Q1, 60_000);            // 管理页待了 60 秒，补回这道题
        t.resume(20_000);
        assertEquals(80_000, t.now(20_000));
        assertEquals(90_000, t.now(30_000));
    }

    @Test
    public void creditGoesToQuestionLeftBehind() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        t.settle(30_000);
        t.begin(Q2, 30_000, false);      // 回来时已经换到第二题
        t.credit(Q1, 45_000);            // 空档仍算给了离开时的第一题
        assertEquals(0, t.now(30_000));  // 当前题是第二题，没被串上
        t.begin(Q1, 30_000, false);
        assertEquals(75_000, t.now(30_000));
    }

    @Test
    public void creditIgnoresEmptyOrNonPositive() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.begin(Q1, 0, false);
        t.credit(null, 60_000);
        t.credit("", 60_000);
        t.credit(Q1, 0);
        t.credit(Q1, -5);
        assertEquals(10_000, t.now(10_000));
    }

    // ===== 重做副本单独计时：同一道题的第二遍不带首遍累计 =====

    @Test
    public void keyOfDefaultsToQuestionIdAndSuffixesRedoCopy() {
        assertEquals(Q1, ReviewDwellTracker.keyOf(Q1, false));
        assertEquals(Q1 + ReviewDwellTracker.REDO_SUFFIX, ReviewDwellTracker.keyOf(Q1, true));
        assertEquals(null, ReviewDwellTracker.keyOf(null, false));
        assertEquals(null, ReviewDwellTracker.keyOf(null, true));
    }

    @Test
    public void redoCopyStartsFromZeroWhileOriginalKeepsItsTotal() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        String first = ReviewDwellTracker.keyOf(Q1, false);
        String copy = ReviewDwellTracker.keyOf(Q1, true);

        t.begin(first, 0, false);
        assertEquals(200_000, t.now(200_000));      // 首遍看了 200 秒，答「不会」
        t.begin(Q2, 200_000, false);                 // 换到别的题，首遍结算
        t.begin(copy, 300_000, false);               // 队尾的重做副本
        assertEquals(0, t.now(300_000));             // 副本从 0 起，不带首遍的 200 秒
        assertEquals(30_000, t.now(330_000));

        t.begin(first, 330_000, false);              // 「上一题」退回原题仍接自己的累计
        assertEquals(200_000, t.now(330_000));
    }

    @Test
    public void redoCopyKeySurvivesSerializeRestore() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        String first = ReviewDwellTracker.keyOf(Q1, false);
        String copy = ReviewDwellTracker.keyOf(Q1, true);
        t.begin(first, 0, false);
        t.settle(180_000);
        t.begin(copy, 180_000, false);
        t.settle(210_000);                            // 副本第二遍 30 秒

        ReviewDwellTracker back = new ReviewDwellTracker();
        back.restore(t.serialize());                   // 形如 q1=180000;q1#2=30000
        back.begin(first, 0, false);
        assertEquals(180_000, back.now(0));
        back.begin(copy, 0, false);
        assertEquals(30_000, back.now(0));
    }

    @Test
    public void resetOnRedoCopyLeavesOriginalTotal() {
        ReviewDwellTracker t = new ReviewDwellTracker();
        String first = ReviewDwellTracker.keyOf(Q1, false);
        String copy = ReviewDwellTracker.keyOf(Q1, true);
        t.begin(first, 0, false);
        t.settle(120_000);
        t.begin(copy, 120_000, false);
        assertEquals(20_000, t.now(140_000));

        t.reset(copy, 140_000);                        // 长按只清当前这一遍
        assertEquals(0, t.now(140_000));
        t.begin(first, 140_000, false);
        assertEquals(120_000, t.now(140_000));         // 首遍不受影响
    }
}
