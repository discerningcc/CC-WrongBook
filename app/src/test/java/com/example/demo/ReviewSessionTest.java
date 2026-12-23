package com.example.demo;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * ReviewSession 会话口径单测：完成计数、重做上限去重、最优结果归属、剩余题数。
 * 纯 Java 集合逻辑，不依赖 Android 框架。
 */
public class ReviewSessionTest {

    private static ReviewSession.Item item(String qid, String result, long answeredAt) {
        ReviewSession.Item it = new ReviewSession.Item();
        it.questionId = qid;
        it.result = result;
        it.answeredAt = answeredAt;
        return it;
    }

    private static ReviewSession session(ReviewSession.Item... items) {
        ReviewSession s = new ReviewSession();
        s.items = new ArrayList<>();
        for (ReviewSession.Item it : items) s.items.add(it);
        s.originalCount = s.items.size();
        return s;
    }

    @Test
    public void answeredCount_countsOnlyAnsweredItems() {
        ReviewSession s = session(
                item("q1", ReviewSession.RESULT_KNOW, 100),
                item("q2", null, 0),
                item("q3", ReviewSession.RESULT_SKIP, 300));
        assertEquals(2, s.answeredCount());
    }

    @Test
    public void answeredCount_nullItemsIsZero() {
        ReviewSession s = new ReviewSession();
        s.items = null;
        assertEquals(0, s.answeredCount());
    }

    @Test
    public void countOfResult_andSkippedCount() {
        ReviewSession s = session(
                item("q1", ReviewSession.RESULT_KNOW, 1),
                item("q2", ReviewSession.RESULT_KNOW, 2),
                item("q3", ReviewSession.RESULT_FORGET, 3),
                item("q4", ReviewSession.RESULT_SKIP, 4));
        assertEquals(2, s.countOfResult(ReviewSession.RESULT_KNOW));
        assertEquals(1, s.countOfResult(ReviewSession.RESULT_FORGET));
        assertEquals(1, s.skippedCount());
        assertEquals(0, s.countOfResult(null));
    }

    @Test
    public void remainingCount_clampsAtZero() {
        ReviewSession s = session(item("q1", ReviewSession.RESULT_KNOW, 1));
        s.currentIndex = 1;
        assertEquals(0, s.remainingCount());

        ReviewSession s2 = session(
                item("q1", ReviewSession.RESULT_KNOW, 1),
                item("q2", null, 0),
                item("q3", null, 0));
        s2.currentIndex = 1;
        assertEquals(2, s2.remainingCount());
    }

    @Test
    public void originalTotal_prefersOriginalCount_fallsBackToItemsSize() {
        ReviewSession s = session(item("q1", ReviewSession.RESULT_KNOW, 1));
        s.originalCount = 10;
        assertEquals(10, s.originalTotal());

        ReviewSession legacy = session(item("q1", ReviewSession.RESULT_KNOW, 1));
        legacy.originalCount = 0;
        assertEquals(1, legacy.originalTotal());
    }

    @Test
    public void closedOriginalCount_closesPositiveAndSkipAndExcluded() {
        ReviewSession s = session(
                item("know", ReviewSession.RESULT_KNOW, 1),
                item("vague", ReviewSession.RESULT_VAGUE, 2),
                item("skip", ReviewSession.RESULT_SKIP, 3),
                item("excl", ReviewSession.RESULT_EXCLUDED, 4));
        assertEquals(4, s.closedOriginalCount());
    }

    @Test
    public void closedOriginalCount_forgetStaysOpenUntilRedoCapExhausted() {
        // 首遍不会：occ=1 < 1+REDO_CAP，仍挂起未完成
        ReviewSession once = session(item("f", ReviewSession.RESULT_FORGET, 1));
        assertEquals(0, once.closedOriginalCount());

        // 重做副本又不会：occ=2 达到上限，算完成
        ReviewSession twice = session(
                item("f", ReviewSession.RESULT_FORGET, 1),
                item("f", ReviewSession.RESULT_FORGET, 2));
        assertEquals(1, twice.closedOriginalCount());
    }

    @Test
    public void pendingRedoCount_onlyUnansweredCopies() {
        ReviewSession.Item a = item("f", ReviewSession.RESULT_FORGET, 1);
        ReviewSession.Item b = item("f", null, 0);
        b.redo = true;
        ReviewSession.Item c = item("g", null, 0);
        c.redo = true;
        ReviewSession.Item d = item("g", ReviewSession.RESULT_KNOW, 3);
        d.redo = true;
        ReviewSession s = session(a, b, c, d);
        assertEquals(2, s.pendingRedoCount());
    }

    @Test
    public void closedOriginalCount_pendingForgetCountsImmediatelyWhenCapped() {
        // 页头显示用：首遍不会已落盘、第二遍不会还在缓冲里，进度应立刻算这道题完成
        ReviewSession s = session(
                item("f", ReviewSession.RESULT_FORGET, 1),
                item("f", null, 0),
                item("k", ReviewSession.RESULT_KNOW, 3));
        assertEquals(1, s.closedOriginalCount());
        assertEquals(2, s.closedOriginalCount(1, ReviewSession.RESULT_FORGET));
        // 缓冲若换成记得，也是完成，不会重复算成两道
        assertEquals(2, s.closedOriginalCount(1, ReviewSession.RESULT_KNOW));
        // 缓冲仍是首遍不会（occ=1）：不提前算完成
        ReviewSession first = session(item("f", null, 0));
        assertEquals(0, first.closedOriginalCount(0, ReviewSession.RESULT_FORGET));
    }

    @Test
    public void closedOriginalCount_redoCopyDoesNotCreateSecondOriginal() {
        ReviewSession s = session(
                item("f", ReviewSession.RESULT_FORGET, 1),
                item("f", ReviewSession.RESULT_FORGET, 2),
                item("k", ReviewSession.RESULT_KNOW, 3));
        // f 达到上限算 1 道，k 算 1 道；副本不重复计数
        assertEquals(2, s.closedOriginalCount());
    }

    @Test
    public void uniqueStats_bucketsByBestResultPerQuestion() {
        ReviewSession s = session(
                item("know", ReviewSession.RESULT_KNOW, 1),
                item("vague", ReviewSession.RESULT_VAGUE, 2),
                item("forget", ReviewSession.RESULT_FORGET, 3),
                item("skip", ReviewSession.RESULT_SKIP, 4),
                item("excl", ReviewSession.RESULT_EXCLUDED, 5),
                // 同一题先不会后模糊：按最优归到模糊
                item("improved", ReviewSession.RESULT_FORGET, 6),
                item("improved", ReviewSession.RESULT_VAGUE, 7));
        int[] stats = s.uniqueStats();
        // 顺序：记得、模糊、不会、跳过、斩题
        assertEquals(1, stats[0]);
        assertEquals(2, stats[1]);
        assertEquals(1, stats[2]);
        assertEquals(1, stats[3]);
        assertEquals(1, stats[4]);
    }

    @Test
    public void uniqueStats_precedenceKnowBeatsEverything() {
        ReviewSession s = session(
                item("q", ReviewSession.RESULT_EXCLUDED, 1),
                item("q", ReviewSession.RESULT_SKIP, 2),
                item("q", ReviewSession.RESULT_VAGUE, 3),
                item("q", ReviewSession.RESULT_KNOW, 4));
        int[] stats = s.uniqueStats();
        assertEquals(1, stats[0]);
        assertEquals(0, stats[1]);
        assertEquals(0, stats[2]);
        assertEquals(0, stats[3]);
        assertEquals(0, stats[4]);
    }

    @Test
    public void lastAnsweredAt_takesMaxTimestamp() {
        ReviewSession s = session(
                item("q1", ReviewSession.RESULT_KNOW, 100),
                item("q2", ReviewSession.RESULT_VAGUE, 42),
                item("q3", null, 0));
        assertEquals(100, s.lastAnsweredAt());

        ReviewSession empty = new ReviewSession();
        empty.items = new ArrayList<>();
        assertEquals(0, empty.lastAnsweredAt());
    }

    @Test
    public void countsEncounter_includesKnowVagueForget() {
        assertTrue(ReviewSession.countsEncounter(ReviewSession.RESULT_KNOW, false));
        assertTrue(ReviewSession.countsEncounter(ReviewSession.RESULT_VAGUE, false));
        assertTrue(ReviewSession.countsEncounter(ReviewSession.RESULT_FORGET, false));
    }

    @Test
    public void countsEncounter_excludesSkipExcludedAndNull() {
        assertFalse(ReviewSession.countsEncounter(ReviewSession.RESULT_SKIP, false));
        assertFalse(ReviewSession.countsEncounter(ReviewSession.RESULT_EXCLUDED, false));
        assertFalse(ReviewSession.countsEncounter(null, false));
    }

    @Test
    public void countsEncounter_redoCopyNeverCounts() {
        assertFalse(ReviewSession.countsEncounter(ReviewSession.RESULT_KNOW, true));
        assertFalse(ReviewSession.countsEncounter(ReviewSession.RESULT_VAGUE, true));
        assertFalse(ReviewSession.countsEncounter(ReviewSession.RESULT_FORGET, true));
    }

    @Test
    public void skipBecauseExcluded_onlySkipsUnanswered() {
        // 会话中被斩：这条还没答，越过并按斩题收尾
        assertTrue(ReviewSession.skipBecauseExcluded(true, false));
        // 已作答的条目（例如斩前答过）只越过，不把结果改写成斩题
        assertFalse(ReviewSession.skipBecauseExcluded(true, true));
        // 没斩的题照常显示
        assertFalse(ReviewSession.skipBecauseExcluded(false, false));
    }

    @Test
    public void redoableSkipCount_countsOnlySkipsStillInBank() {
        ReviewSession s = session(
                item("live", ReviewSession.RESULT_SKIP, 1),
                item("deleted", ReviewSession.RESULT_SKIP, 2),
                item("know", ReviewSession.RESULT_KNOW, 3),
                // 跳过之后又做到记得：按最优归属不算跳过，也不该再提示重做
                item("later", ReviewSession.RESULT_SKIP, 4),
                item("later", ReviewSession.RESULT_KNOW, 5));
        assertEquals(1, s.redoableSkipCount(id -> !"deleted".equals(id)));
        // 题库里都还在时与 uniqueStats 跳过数同口径
        assertEquals(2, s.redoableSkipCount(id -> true));
    }

    @Test
    public void redoableSkipCount_zeroWhenOnlyDeletedSkips() {
        ReviewSession s = session(item("gone", ReviewSession.RESULT_SKIP, 1));
        assertEquals(0, s.redoableSkipCount(id -> false));
        // 不传过滤时只按结果统计，保持旧口径
        assertEquals(1, s.redoableSkipCount(null));
    }

    @Test
    public void isFinished_onlyFinishedStatusCounts() {
        ReviewSession active = session(item("q1", ReviewSession.RESULT_KNOW, 1));
        active.status = ReviewSession.STATUS_ACTIVE;
        assertFalse(active.isFinished());

        ReviewSession finished = session(item("q1", ReviewSession.RESULT_KNOW, 1));
        finished.status = ReviewSession.STATUS_FINISHED;
        assertTrue(finished.isFinished());

        ReviewSession abandoned = session(item("q1", ReviewSession.RESULT_KNOW, 1));
        abandoned.status = ReviewSession.STATUS_ABANDONED;
        assertFalse(abandoned.isFinished());
    }
}
