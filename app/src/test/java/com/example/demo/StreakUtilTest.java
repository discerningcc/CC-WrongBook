package com.example.demo;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * streak 驱动的间隔阶梯单测：阶梯数值、等级投影、旧数据反推、S 之后的抖动。
 * 纯静态计算，不依赖 Context。
 */
public class StreakUtilTest {

    // ==================== 阶梯 ====================

    @Test
    public void baseInterval_matchesLegacyLadderUpToS() {
        // 前六档必须与旧版固定阶梯逐档一致，否则改版当天全库节奏会突变
        assertEquals(0, StreakUtil.baseInterval(0));
        assertEquals(1, StreakUtil.baseInterval(1));
        assertEquals(3, StreakUtil.baseInterval(2));
        assertEquals(7, StreakUtil.baseInterval(3));
        assertEquals(15, StreakUtil.baseInterval(4));
        assertEquals(30, StreakUtil.baseInterval(5));
    }

    @Test
    public void baseInterval_keepsGrowingAfterS_andCapsAt120() {
        assertEquals(60, StreakUtil.baseInterval(6));
        assertEquals(120, StreakUtil.baseInterval(7));
        // 封顶：再多次成功也不再往后推
        assertEquals(120, StreakUtil.baseInterval(8));
        assertEquals(120, StreakUtil.baseInterval(200));
    }

    @Test
    public void baseInterval_negativeFallsBackToE() {
        assertEquals(0, StreakUtil.baseInterval(-3));
    }

    // ==================== 等级投影 ====================

    @Test
    public void statusOf_projectsStreakOntoLevels() {
        assertEquals("E", StreakUtil.statusOf(0));
        assertEquals("D", StreakUtil.statusOf(1));
        assertEquals("C", StreakUtil.statusOf(2));
        assertEquals("B", StreakUtil.statusOf(3));
        assertEquals("A", StreakUtil.statusOf(4));
        assertEquals("S", StreakUtil.statusOf(5));
        // S 之后不再换等级
        assertEquals("S", StreakUtil.statusOf(6));
        assertEquals("S", StreakUtil.statusOf(99));
    }

    @Test
    public void streakOfStatus_isInverseOfStatusOf() {
        for (int s = 0; s <= 5; s++) {
            String level = StreakUtil.statusOf(s);
            assertEquals(s, StreakUtil.streakOfStatus(level));
        }
        // S 对应最小 S 档，之后的 60/120 天要靠继续答对才能走到
        assertEquals(5, StreakUtil.streakOfStatus("S"));
        assertEquals(0, StreakUtil.streakOfStatus(null));
        assertEquals(0, StreakUtil.streakOfStatus("X"));
    }

    // ==================== 模糊退一档 ====================

    @Test
    public void lowerInterval_stepsDownOneGrade() {
        assertEquals(15, StreakUtil.lowerInterval(5));   // S 模糊 -> A 的 15 天
        assertEquals(7, StreakUtil.lowerInterval(4));    // A 模糊 -> B
        assertEquals(1, StreakUtil.lowerInterval(2));    // C 模糊 -> D
        assertEquals(0, StreakUtil.lowerInterval(1));    // D 模糊 -> E
        assertEquals(0, StreakUtil.lowerInterval(0));    // E 不会更短
    }

    // ==================== 抖动（7 天档起） ====================

    @Test
    public void intervalOf_shortIntervalsAreNotFuzzed() {
        // 3 天及以下不抖动：15% 不足半天，取整后恒为 0
        for (int s = 0; s <= 2; s++) {
            assertEquals(StreakUtil.baseInterval(s), StreakUtil.intervalOf(s, "20261203_120000_123"));
        }
    }

    @Test
    public void intervalOf_sevenAndFifteenAreSpreadyByAtMostTwoDays() {
        String id = "20261203_120000_123";
        int b = StreakUtil.intervalOf(3, id);    // B 档 7 天
        assertTrue("7 天档抖动越界：" + b, b >= 7 && b <= 8);
        int a = StreakUtil.intervalOf(4, id);    // A 档 15 天
        assertTrue("15 天档抖动越界：" + a, a >= 15 && a <= 17);
    }

    @Test
    public void intervalOf_fifteenTierActuallySpreads() {
        // 同一天批量升到 A 的题，不该全部落在同一天
        List<Integer> days = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            days.add(StreakUtil.intervalOf(4, "20261203_120000_" + (100 + i)));
        }
        boolean spread = false;
        for (int d : days) {
            if (d != days.get(0)) spread = true;
        }
        assertTrue("20 道 A 档题应至少落在两天", spread);
    }

    @Test
    public void intervalOf_longIntervalsStayWithinFuzzRange() {
        String id = "20261203_120000_123";
        for (int s = 5; s <= 7; s++) {            int base = StreakUtil.baseInterval(s);
            int actual = StreakUtil.intervalOf(s, id);
            assertTrue("streak " + s + " 抖动越界：" + actual,
                    actual >= base && actual <= base + (int) (base * 0.15f));
        }
    }

    @Test
    public void intervalOf_isDeterministicPerQuestion() {
        // 同一道题每次算出来必须一样，否则到期日会来回跳、单测也不可复现
        String id = "20261203_120000_456";
        assertEquals(StreakUtil.intervalOf(6, id), StreakUtil.intervalOf(6, id));
        assertEquals(StreakUtil.intervalOf(7, id), StreakUtil.intervalOf(7, id));
    }

    @Test
    public void intervalOf_spreadsDifferentQuestionsAcrossDays() {
        // 一批题同时升到 S，靠题号把它们摊到不同天；至少不能全部落在同一天
        List<Integer> days = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            days.add(StreakUtil.intervalOf(5, "20261203_120000_" + (100 + i)));
        }
        boolean spread = false;
        for (int d : days) {
            if (d != days.get(0)) spread = true;
        }
        assertTrue("20 道题应至少落在两天", spread);
    }

    @Test
    public void intervalOf_nullIdStillReturnsBase() {
        assertEquals(30, StreakUtil.intervalOf(5, null));
        assertEquals(120, StreakUtil.intervalOf(8, null));
    }

    // ==================== 旧数据补齐 ====================

    @Test
    public void normalizeStreaks_backfillsFromLegacyStatus() {
        QuestionBank bank = new QuestionBank();
        Question s = new Question("S 题", "答");
        s.status = "S";
        s.streak = 0;
        Question a = new Question("A 题", "答");
        a.status = "A";
        Question e = new Question("E 题", "答");
        e.status = "E";
        bank.questions.add(s);
        bank.questions.add(a);
        bank.questions.add(e);

        QuestionStorage.normalizeStreaks(bank);

        assertEquals(5, s.streak);
        assertEquals(4, a.streak);
        assertEquals(0, e.streak);
        // 等级仍与 streak 一致（旧代码回退时只读 status）
        assertEquals("S", s.status);
        assertEquals("A", a.status);
        assertEquals("E", e.status);
    }

    @Test
    public void normalizeStreaks_keepsConsistentPairUntouched() {
        QuestionBank bank = new QuestionBank();
        Question q = new Question("已升到 60 天档", "答");
        q.streak = 6;
        q.status = "S";
        bank.questions.add(q);

        QuestionStorage.normalizeStreaks(bank);

        assertEquals(6, q.streak);      // 不会被 S 反推回 5
        assertEquals("S", q.status);
        assertNotEquals(5, q.streak);
    }

    @Test
    public void normalizeStreaks_handlesNullBankAndNullEntries() {
        QuestionStorage.normalizeStreaks(null);
        QuestionBank bank = new QuestionBank();
        bank.questions.add(null);
        QuestionStorage.normalizeStreaks(bank);   // 不抛异常即可
    }
}
