package com.example.demo;

import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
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
