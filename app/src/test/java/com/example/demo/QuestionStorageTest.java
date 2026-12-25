package com.example.demo;

import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * QuestionStorage 纯静态口径单测：到期文案口径、等级颜色、模型拷贝。
 * 这些方法不依赖 Context / SharedPreferences，可在宿主机 JVM 直接运行。
 * 间隔阶梯本身在 {@link StreakUtilTest} 里测。
 */
public class QuestionStorageTest {

    @Test
    public void copy_preservesStreak() {
        Question q = new Question("题干", "答案");
        q.streak = 4;
        q.status = StreakUtil.statusOf(4);

        Question c = q.copy();
        assertEquals(4, c.streak);
        assertEquals("A", c.status);

        // 副本独立：改副本不影响原对象
        c.streak = 0;
        assertEquals(4, q.streak);
    }

    @Test
    public void statusColorRes_mapsEachLevelToOwnColor() {
        assertEquals(R.color.level_s, QuestionStorage.statusColorRes("S"));
        assertEquals(R.color.level_a, QuestionStorage.statusColorRes("A"));
        assertEquals(R.color.level_b, QuestionStorage.statusColorRes("B"));
        assertEquals(R.color.level_c, QuestionStorage.statusColorRes("C"));
        assertEquals(R.color.level_d, QuestionStorage.statusColorRes("D"));
        assertEquals(R.color.level_e, QuestionStorage.statusColorRes("E"));
        // 空值与未知等级都落回 E 的灰色
        assertEquals(R.color.level_e, QuestionStorage.statusColorRes(null));
        assertEquals(R.color.level_e, QuestionStorage.statusColorRes("X"));

        // 各等级互不相同
        assertNotEquals(QuestionStorage.statusColorRes("S"), QuestionStorage.statusColorRes("A"));
        assertNotEquals(QuestionStorage.statusColorRes("A"), QuestionStorage.statusColorRes("B"));
        assertNotEquals(QuestionStorage.statusColorRes("B"), QuestionStorage.statusColorRes("C"));
        assertNotEquals(QuestionStorage.statusColorRes("C"), QuestionStorage.statusColorRes("D"));
    }

    @Test
    public void copy_preservesFavoriteAndExcludedFlags() {
        Question q = new Question("题干", "答案");
        assertFalse(q.favorite);
        assertFalse(q.excluded);

        q.favorite = true;
        q.excluded = true;
        q.encounterCount = 3;
        q.streak = 2;
        Question c = q.copy();

        assertTrue(c.favorite);
        assertTrue(c.excluded);
        assertEquals(3, c.encounterCount);
        assertEquals(2, c.streak);
        // 副本与原对象独立：改副本不回写原对象
        c.favorite = false;
        c.encounterCount = 0;
        assertTrue(q.favorite);
        assertEquals(3, q.encounterCount);
    }

    // ==================== 上次结果：跨会话取最近一次 ====================

    @Test
    public void copy_preservesLastResult() {
        Question q = new Question("题干", "答案");
        assertNull(q.lastResult);
        q.lastResult = ReviewSession.RESULT_VAGUE;
        assertEquals(ReviewSession.RESULT_VAGUE, q.copy().lastResult);
    }

    @Test
    public void latestResults_takesNewestAcrossSessions() {
        ReviewSession a = session(item("q1", ReviewSession.RESULT_KNOW, 100),
                item("q2", ReviewSession.RESULT_SKIP, 120));
        ReviewSession b = session(item("q1", ReviewSession.RESULT_VAGUE, 200));

        java.util.Map<String, String> m = QuestionStorage.latestResultsByQuestion(java.util.Arrays.asList(a, b));

        assertEquals(ReviewSession.RESULT_VAGUE, m.get("q1"));   // 100 的记得被 200 的模糊盖掉
        assertEquals(ReviewSession.RESULT_SKIP, m.get("q2"));
    }

    @Test
    public void latestResults_ignoresUnansweredAndExcluded() {
        ReviewSession s = session(
                item("q1", null, 0),                              // 未作答
                item("q2", ReviewSession.RESULT_KNOW, 0),         // 有结果没时间戳：不算
                item("q3", ReviewSession.RESULT_EXCLUDED, 300),   // 斩题不是作答结果
                item("q4", ReviewSession.RESULT_FORGET, 400));

        java.util.Map<String, String> m = QuestionStorage.latestResultsByQuestion(java.util.Collections.singletonList(s));

        assertNull(m.get("q1"));
        assertNull(m.get("q2"));
        assertNull(m.get("q3"));
        assertEquals(ReviewSession.RESULT_FORGET, m.get("q4"));
    }

    @Test
    public void latestResults_emptyInputIsEmpty() {
        assertTrue(QuestionStorage.latestResultsByQuestion(null).isEmpty());
        assertTrue(QuestionStorage.latestResultsByQuestion(java.util.Collections.emptyList()).isEmpty());
    }

    private static ReviewSession session(ReviewSession.Item... items) {
        ReviewSession s = new ReviewSession();
        s.id = "s" + System.nanoTime();
        for (ReviewSession.Item it : items) s.items.add(it);
        return s;
    }

    private static ReviewSession.Item item(String questionId, String result, long answeredAt) {
        ReviewSession.Item it = new ReviewSession.Item();
        it.questionId = questionId;
        it.result = result;
        it.answeredAt = answeredAt;
        return it;
    }

    @Test
    public void nextTodayDone_sameDayAccumulates() {
        assertEquals(6, QuestionStorage.nextTodayDone(100, 5, 100));
        assertEquals(1, QuestionStorage.nextTodayDone(100, 0, 100));
    }

    @Test
    public void nextTodayDone_crossDayResetsToOne() {
        // 跨自然日：昨日残留不计入，从 1 重新起算
        assertEquals(1, QuestionStorage.nextTodayDone(99, 32, 100));
        // 首次使用（无记录日戳 -1）同样从 1 起算
        assertEquals(1, QuestionStorage.nextTodayDone(-1, 0, 100));
    }

    // ==================== 恢复斩题：保留进度，不动时间 ====================

    /** 连续答对模式：等级按 streak 重投影，连对次数与更新时间都不动 */
    @Test
    public void restoreInPlace_keepsStreakAndProjectsStatus() {
        ReviewSchedule.setMode(ReviewSchedule.MODE_STREAK);
        Question q = new Question("题干", "答案");
        q.streak = 5;
        q.status = "A";          // 模拟在等级优先模式下被模糊降过级
        q.excluded = true;
        q.updateTime = 1000L;

        QuestionStorage.restoreInPlace(q);

        assertFalse(q.excluded);
        assertEquals(5, q.streak);
        assertEquals("S", q.status);
        assertEquals(1000L, q.updateTime);
    }

    /** 等级优先模式：等级是独立真值，恢复时原样保留 */
    @Test
    public void restoreInPlace_levelModeKeepsStatus() {
        ReviewSchedule.setMode(ReviewSchedule.MODE_LEVEL);
        try {
            Question q = new Question("题干", "答案");
            q.streak = 1;
            q.status = "B";
            q.excluded = true;
            q.updateTime = 1000L;

            QuestionStorage.restoreInPlace(q);

            assertFalse(q.excluded);
            assertEquals("B", q.status);
            assertEquals(1, q.streak);
            assertEquals(1000L, q.updateTime);
        } finally {
            ReviewSchedule.setMode(ReviewSchedule.MODE_STREAK);
        }
    }

    /** 等级优先模式下空等级兜底为 E，避免恢复后收到 null */
    @Test
    public void restoreInPlace_levelModeFallsBackToE() {
        ReviewSchedule.setMode(ReviewSchedule.MODE_LEVEL);
        try {
            Question q = new Question("题干", "答案");
            q.status = null;
            q.excluded = true;

            QuestionStorage.restoreInPlace(q);

            assertEquals("E", q.status);
        } finally {
            ReviewSchedule.setMode(ReviewSchedule.MODE_STREAK);
        }
    }

    // ==================== 到期偏移：模糊不再伪造更新时间 ====================

    @Test
    public void dueShift_survivesCopyAndResetsOnRestudy() {
        Question q = new Question("题干", "答案");
        q.dueShiftDays = -15;
        assertEquals(-15, q.copy().dueShiftDays);

        q.updateStatus("E");     // 重学：偏移作废，从今天按新等级排
        assertEquals(0, q.dueShiftDays);
    }

    @Test
    public void effectiveInterval_appliesShiftAndFloorsAtZero() {
        ReviewSchedule.setMode(ReviewSchedule.MODE_STREAK);
        try {
            Question q = new Question("题干", "答案");
            q.id = null;          // 哈希 0 → 不抖动，读到 base
            q.streak = 5;
            q.dueShiftDays = -15;
            assertEquals(30, QuestionStorage.intervalDaysOf(q));
            assertEquals(15, QuestionStorage.effectiveIntervalOf(q));

            q.dueShiftDays = -999;  // 极端偏移不出现负间隔
            assertEquals(0, QuestionStorage.effectiveIntervalOf(q));
        } finally {
            ReviewSchedule.setMode(ReviewSchedule.MODE_STREAK);
        }
    }

    // ==================== 逾期判定与倍率排序 ====================

    @Test
    public void isOverdue_countsOnlyPastDue() {
        assertFalse(QuestionStorage.isOverdue(3, 3));    // 正好今天到期
        assertFalse(QuestionStorage.isOverdue(2, 3));
        assertTrue(QuestionStorage.isOverdue(4, 3));
        assertFalse(QuestionStorage.isOverdue(99, 0));   // E 没有到期日，不算逾期
    }

    @Test
    public void overdueRatio_shortIntervalOverdueWins() {
        // D 拖 5 天（倍率 5）比 A 拖 5 天（倍率 1.33）更急
        assertTrue(QuestionStorage.overdueRatio(5, 1) > QuestionStorage.overdueRatio(20, 15));
        assertEquals(2f, QuestionStorage.overdueRatio(14, 7), 0.0001f);
        assertEquals(0f, QuestionStorage.overdueRatio(10, 0), 0.0001f);
    }

    // ==================== 今日队列额度切分 ====================

    @Test
    public void allocate_keepsLastSlotForYoungQuestions() {
        // 只剩 1 个额度：不给 S，留给该补的题
        int[] t = QuestionStorage.allocate(1, 3, 5, 2);
        assertEquals(1, t[0]);
        assertEquals(0, t[1]);
        assertEquals(0, t[2]);
    }

    @Test
    public void allocate_capsEOldDebtAtSixtyPercent() {
        // 20 额度、S 拿 1 → 19 给年轻题，E 最多 12（60%），其余 7 给非 E
        int[] t = QuestionStorage.allocate(20, 50, 10, 5);
        assertEquals(12, t[0]);
        assertEquals(7, t[1]);
        assertEquals(1, t[2]);
    }

    @Test
    public void allocate_returnsSpareToEWhenOthersAreFew() {
        // 非 E 只有 2 道，剩下的额度还给 E，不浪费
        int[] t = QuestionStorage.allocate(20, 50, 2, 0);
        assertEquals(18, t[0]);
        assertEquals(2, t[1]);
        assertEquals(0, t[2]);
    }

    @Test
    public void allocate_givesEverythingToSWhenNothingElseIsDue() {
        int[] t = QuestionStorage.allocate(3, 0, 0, 10);
        assertEquals(0, t[0]);
        assertEquals(0, t[1]);
        assertEquals(3, t[2]);
    }

    @Test
    public void allocate_sNeverExceedsFivePercent() {
        int[] t = QuestionStorage.allocate(100, 5, 5, 50);
        assertEquals(5, t[2]);
        assertEquals(5, t[0]);
        assertEquals(5, t[1]);
    }

    @Test
    public void allocate_zeroBudgetTakesNothing() {
        int[] t = QuestionStorage.allocate(0, 9, 9, 9);
        assertEquals(0, t[0]);
        assertEquals(0, t[1]);
        assertEquals(0, t[2]);
    }

    @Test
    public void planTake_FitsAllKeepsEveryDueIncludingManyS() {
        // 12-25 现场：额度 20、到期 19（两条 S 同日到期）→ 全进，不该被 5% 抽位砍成 18
        int[] t = QuestionStorage.planTake(20, 0, 17, 2);
        assertEquals(0, t[0]);
        assertEquals(17, t[1]);
        assertEquals(2, t[2]);
    }

    @Test
    public void planTake_ExactFitIsNotTrimmed() {
        // 刚好装下：一道都不裁
        int[] t = QuestionStorage.planTake(19, 1, 16, 2);
        assertEquals(1, t[0]);
        assertEquals(16, t[1]);
        assertEquals(2, t[2]);
    }

    @Test
    public void planTake_OverCapacityStillUsesQuota() {
        // 装不下：回到配额，S 仍只拿 5%（10 条 S 只给 1 条），一道不超额度
        int[] t = QuestionStorage.planTake(20, 8, 6, 10);
        assertEquals(8, t[0]);
        assertEquals(6, t[1]);
        assertEquals(1, t[2]);
    }

    @Test
    public void planTake_SFloodStillCappedWhenOverCapacity() {
        // 30 到期 / 额度 20：S 洪峰日仍只进 1 条（防洪规则没被短路破坏）
        int[] t = QuestionStorage.planTake(20, 5, 15, 10);
        assertEquals(1, t[2]);
        assertEquals(20, t[0] + t[1] + t[2]);
    }

    @Test
    public void planTake_UnlimitedTakesEverything() {
        int[] t = QuestionStorage.planTake(0, 3, 4, 5);
        assertEquals(3, t[0]);
        assertEquals(4, t[1]);
        assertEquals(5, t[2]);
    }

    // ==================== 解压路径校验（Zip Slip） ====================

    @Test
    public void isInsideDir_acceptsNormalEntries() {
        File dir = tempDir("normal");
        assertTrue(QuestionStorage.isInsideDir(dir, new File(dir, "questions.json")));
        assertTrue(QuestionStorage.isInsideDir(dir, new File(dir, "images/a.jpg")));
        assertTrue(QuestionStorage.isInsideDir(dir, new File(dir, "images/2026/11/a.jpg")));
    }

    @Test
    public void isInsideDir_rejectsParentTraversal() {
        File dir = tempDir("traversal");
        assertFalse(QuestionStorage.isInsideDir(dir, new File(dir, "../evil.json")));
        assertFalse(QuestionStorage.isInsideDir(dir, new File(dir, "images/../../evil.json")));
        assertFalse(QuestionStorage.isInsideDir(dir, new File(dir, "..")));
    }

    @Test
    public void isInsideDir_rejectsSiblingWithSamePrefix() {
        File dir = tempDir("prefix");
        File sibling = new File(dir.getParentFile(), dir.getName() + "_evil/x.json");
        assertFalse(QuestionStorage.isInsideDir(dir, sibling));
    }

    /** 每个用例一个独立临时目录，避免相互干扰 */
    private static File tempDir(String tag) {
        File dir = new File(System.getProperty("java.io.tmpdir"),
                "zipslip_" + tag + "_" + System.nanoTime());
        assertTrue(dir.isDirectory() || dir.mkdirs());
        return dir;
    }
}
