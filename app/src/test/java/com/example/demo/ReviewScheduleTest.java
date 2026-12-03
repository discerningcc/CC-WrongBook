package com.example.demo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * 两种复习节奏的口径：阶梯、作答落点、读盘对齐。
 * 连续答对优先（默认）与等级优先（旧版）前六档必须逐档一致，只有 S 之后才分叉。
 */
public class ReviewScheduleTest {

    private static final long DAY = 24L * 3600 * 1000;

    @Before
    public void setUp() {
        ReviewSchedule.setMode(ReviewSchedule.MODE_STREAK);
    }

    @After
    public void tearDown() {
        ReviewSchedule.setMode(ReviewSchedule.MODE_STREAK);
    }

    private Question q(String id, String status, int streak) {
        Question question = new Question("题干", "答案");
        question.id = id;
        question.status = status;
        question.streak = streak;
        question.updateTime = 1000L;
        return question;
    }

    // ==================== 等级优先：阶梯 ====================

    @Test
    public void levelMode_ladderMatchesOldVersion() {
        ReviewSchedule schedule = levelSchedule();
        // id 为空 → 哈希 0 → 抖动为 0，正好读到 base
        assertEquals(0, schedule.intervalDays(q(null, "E", 0)));
        assertEquals(1, schedule.intervalDays(q(null, "D", 1)));
        assertEquals(3, schedule.intervalDays(q(null, "C", 2)));
        assertEquals(7, schedule.intervalDays(q(null, "B", 3)));
        assertEquals(15, schedule.intervalDays(q(null, "A", 4)));
        assertEquals(30, schedule.intervalDays(q(null, "S", 5)));
    }

    @Test
    public void levelMode_sCappedAtThirtyAndKeepsFuzz() {
        ReviewSchedule schedule = levelSchedule();
        // 等级优先下 S 不再拉长：streak 涨到 9 也还是 30 天那档
        assertEquals(30, schedule.intervalDays(q(null, "S", 9)));
        int fuzzed = schedule.intervalDays(q("20261203_164444_415", "S", 5));
        assertTrue(fuzzed >= 30 && fuzzed <= 34);
    }

    @Test
    public void levelMode_unknownStatusFallsBackToZero() {
        ReviewSchedule schedule = levelSchedule();
        assertEquals(0, schedule.intervalDays(q(null, null, 0)));
        assertEquals(0, schedule.intervalDays(q(null, "X", 0)));
    }

    // ==================== 等级优先：作答落点 ====================

    @Test
    public void levelMode_knowRaisesLevelAndKeepsStreakTrue() {
        ReviewSchedule schedule = levelSchedule();
        Question question = q("q1", "D", 1);
        long now = 5000L;
        ReviewSchedule.Outcome out = schedule.apply(ReviewSession.RESULT_KNOW, question, now);
        assertEquals("C", out.status);
        assertEquals(2, out.streak);          // streak 照常记录真实连对
        assertEquals(now, out.updateTime);
        assertFalse(out.redoCopy);
    }

    @Test
    public void levelMode_sStaysSOnKnow() {
        ReviewSchedule schedule = levelSchedule();
        ReviewSchedule.Outcome out = schedule.apply(
                ReviewSession.RESULT_KNOW, q("q1", "S", 7), 5000L);
        assertEquals("S", out.status);
        assertEquals(8, out.streak);
    }

    @Test
    public void levelMode_vagueKeepsLevelAndShortensInterval() {
        ReviewSchedule schedule = levelSchedule();
        long now = 5000L;
        ReviewSchedule.Outcome out = schedule.apply(
                ReviewSession.RESULT_VAGUE, q("q1", "S", 5), now);
        assertEquals("S", out.status);        // 模糊不动等级
        assertEquals(5, out.streak);          // 也不动 streak
        assertEquals(now, out.updateTime);
        // 有效间隔落回低一档（15 天），与「连续答对优先」同一口径
        int own = StreakUtil.fuzz(30, "q1");
        assertEquals(15 - own, out.dueShift);
        assertEquals(15, own + out.dueShift);
    }

    @Test
    public void levelMode_vagueAtEDoesNotGoNegative() {
        ReviewSchedule schedule = levelSchedule();
        ReviewSchedule.Outcome out = schedule.apply(
                ReviewSession.RESULT_VAGUE, q("q1", "E", 0), 5000L);
        assertEquals("E", out.status);
    }

    @Test
    public void levelMode_forgetResetsToE() {
        ReviewSchedule schedule = levelSchedule();
        ReviewSchedule.Outcome out = schedule.apply(
                ReviewSession.RESULT_FORGET, q("q1", "B", 3), 5000L);
        assertEquals("E", out.status);
        assertEquals(0, out.streak);
        assertTrue(out.redoCopy);
    }

    @Test
    public void levelMode_skipAndExcludedReturnNull() {
        ReviewSchedule schedule = levelSchedule();
        assertNull(schedule.apply(ReviewSession.RESULT_SKIP, q("q1", "S", 5), 5000L));
        assertNull(schedule.apply(ReviewSession.RESULT_EXCLUDED, q("q1", "S", 5), 5000L));
    }

    // ==================== 连续答对优先：与旧口径一致的前六档 + S 之后继续放宽 ====================

    @Test
    public void streakMode_ladderStillGrowsAfterS() {
        ReviewSchedule schedule = streakSchedule();
        assertEquals(60, schedule.intervalDays(q(null, "S", 6)));
        assertEquals(120, schedule.intervalDays(q(null, "S", 7)));
        assertEquals(120, schedule.intervalDays(q(null, "S", 20)));
    }

    @Test
    public void streakMode_knowAddsOneAndProjectsLevel() {
        ReviewSchedule schedule = streakSchedule();
        ReviewSchedule.Outcome out = schedule.apply(
                ReviewSession.RESULT_KNOW, q("q1", "A", 4), 5000L);
        assertEquals(5, out.streak);
        assertEquals("S", out.status);
    }

    @Test
    public void streakMode_vagueKeepsStreakAndPullsDateBack() {
        ReviewSchedule schedule = streakSchedule();
        long now = 10L * DAY;
        ReviewSchedule.Outcome out = schedule.apply(
                ReviewSession.RESULT_VAGUE, q(null, "S", 5), now);
        assertEquals(5, out.streak);
        assertEquals("S", out.status);
        // 时间戳照实写「现在」，靠 -15 天偏移把有效间隔从 30 拉回 15
        assertEquals(now, out.updateTime);
        assertEquals(-15, out.dueShift);
    }

    @Test
    public void streakMode_vagueAtEDoesNotShift() {
        ReviewSchedule schedule = streakSchedule();
        ReviewSchedule.Outcome out = schedule.apply(
                ReviewSession.RESULT_VAGUE, q("q1", "E", 0), 5000L);
        assertEquals("E", out.status);
        assertEquals(0, out.dueShift);
        assertEquals(5000L, out.updateTime);
    }

    @Test
    public void streakMode_knowAndForgetClearShift() {
        ReviewSchedule schedule = streakSchedule();
        assertEquals(0, schedule.apply(ReviewSession.RESULT_KNOW, q("q1", "S", 6), 5000L).dueShift);
        assertEquals(0, schedule.apply(ReviewSession.RESULT_FORGET, q("q1", "S", 6), 5000L).dueShift);
    }

    // ==================== 读盘对齐：两种模式的差别 ====================

    @Test
    public void streakModeNormalizeBackfillsAndProjectsStatus() {
        QuestionBank bank = new QuestionBank();
        bank.questions = new java.util.ArrayList<>();
        Question legacy = q("q1", "C", 0);
        bank.questions.add(legacy);

        streakSchedule().normalize(bank);

        assertEquals(2, legacy.streak);
        assertEquals("C", legacy.status);
    }

    @Test
    public void levelModeNormalizeBackfillsStreakButNeverTouchesStatus() {
        QuestionBank bank = new QuestionBank();
        bank.questions = new java.util.ArrayList<>();
        // 等级优先期间模糊降过级：等级 B、streak 仍是 4（历史上连对过 4 次）
        Question demoted = q("q1", "B", 4);
        Question noStatus = q("q2", null, 0);
        bank.questions.add(demoted);
        bank.questions.add(noStatus);

        levelSchedule().normalize(bank);

        assertEquals("B", demoted.status);   // 关键：不得被 streak 抹平
        assertEquals(4, demoted.streak);
        assertEquals("E", noStatus.status);  // 空等级兜底
    }

    @Test
    public void levelModeNormalizeKeepsLegacyLevelWhenStreakMissing() {
        QuestionBank bank = new QuestionBank();
        bank.questions = new java.util.ArrayList<>();
        Question legacy = q("q1", "S", 0);
        bank.questions.add(legacy);

        levelSchedule().normalize(bank);

        assertEquals("S", legacy.status);
        assertEquals(5, legacy.streak);
    }

    private ReviewSchedule levelSchedule() {
        ReviewSchedule.setMode(ReviewSchedule.MODE_LEVEL);
        return ReviewSchedule.current();
    }

    private ReviewSchedule streakSchedule() {
        ReviewSchedule.setMode(ReviewSchedule.MODE_STREAK);
        return ReviewSchedule.current();
    }
}
