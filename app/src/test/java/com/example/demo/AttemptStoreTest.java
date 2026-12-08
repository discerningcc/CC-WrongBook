package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * AttemptStore 纯静态口径单测：结果文案与用时展示。
 * 文件读写依赖 Context，走真机走查，这里只钉展示口径，避免以后改文案误伤。
 */
public class AttemptStoreTest {

    @Test
    public void label_mapsAllResults() {
        assertEquals("记得", AttemptStore.label(ReviewSession.RESULT_KNOW));
        assertEquals("模糊", AttemptStore.label(ReviewSession.RESULT_VAGUE));
        assertEquals("不会", AttemptStore.label(ReviewSession.RESULT_FORGET));
        assertEquals("跳过", AttemptStore.label(ReviewSession.RESULT_SKIP));
        assertEquals("斩题", AttemptStore.label(ReviewSession.RESULT_EXCLUDED));
    }

    @Test
    public void label_unknownFallsBackToFirstReview() {
        assertEquals("首次复习", AttemptStore.label(null));
        assertEquals("首次复习", AttemptStore.label("SOMETHING_NEW"));
    }

    @Test
    public void formatMs_zeroOrNegativeShowsDash() {
        // 计时关闭 / 老会话没记用时：不写 0 秒，显示破折号
        assertEquals("—", AttemptStore.formatMs(0));
        assertEquals("—", AttemptStore.formatMs(-1));
    }

    @Test
    public void formatMs_underOneMinuteShowsSeconds() {
        assertEquals("1秒", AttemptStore.formatMs(500));
        assertEquals("12秒", AttemptStore.formatMs(12_000));
        assertEquals("59秒", AttemptStore.formatMs(59_999));
    }

    @Test
    public void formatMs_minutesAndSeconds() {
        assertEquals("1分", AttemptStore.formatMs(60_000));
        assertEquals("1分30秒", AttemptStore.formatMs(90_000));
        assertEquals("59分59秒", AttemptStore.formatMs(3_599_000));
    }

    @Test
    public void formatMs_hours() {
        assertEquals("1小时", AttemptStore.formatMs(3_600_000));
        assertEquals("1小时5分", AttemptStore.formatMs(3_900_000));
        assertEquals("2小时", AttemptStore.formatMs(7_200_000));
    }

    @Test
    public void lastAnswerLine_joinsResultAndTime() {
        // 取整为向下截断：40822ms → 40 秒，104761ms → 1 分 44 秒
        assertEquals("上次：记得 · 用时 40秒", AttemptStore.lastAnswerLine(ReviewSession.RESULT_KNOW, 40_822));
        assertEquals("上次：不会 · 用时 1分44秒", AttemptStore.lastAnswerLine(ReviewSession.RESULT_FORGET, 104_761));
    }

    @Test
    public void lastAnswerLine_omitsTimeWhenZero() {
        // 计时关闭时 dwellMs 按 0 落盘，只出结果，不写「用时 —」
        assertEquals("上次：模糊", AttemptStore.lastAnswerLine(ReviewSession.RESULT_VAGUE, 0));
        assertEquals("上次：模糊", AttemptStore.lastAnswerLine(ReviewSession.RESULT_VAGUE, -1));
    }

    @Test
    public void lastAnswerLine_nullResultIsFirstReview() {
        assertEquals("上次：首次复习", AttemptStore.lastAnswerLine(null, 0));
    }

    @Test
    public void formatTime_matchesMinutePattern() {
        String s = AttemptStore.formatTime(0L);
        assertTrue(s.matches("\\d{2}-\\d{2} \\d{2}:\\d{2}"));
    }

    // ==================== 备份包文本口径 ====================

    private static final String LINE_A =
            "{\"qid\":\"q1\",\"t\":1000,\"r\":\"KNOW\",\"ms\":7000,\"redo\":false}";
    private static final String LINE_B =
            "{\"qid\":\"q2\",\"t\":2000,\"r\":\"VAGUE\",\"ms\":0,\"redo\":false}";

    @Test
    public void parseText_skipsBadAndSortsByTime() {
        // 坏行、半行、缺字段一律跳过；输出统一按时间正序
        String text = LINE_B + "\n" + "{broken" + "\n" + "\"qid\":\"q3\"}" + "\n" + LINE_A + "\n";
        java.util.List<AttemptStore.Attempt> list = AttemptStore.parseText(text, null);
        assertEquals(2, list.size());
        assertEquals("q1", list.get(0).qid);
        assertEquals("q2", list.get(1).qid);
        assertEquals(2, AttemptStore.countOf(text));
    }

    @Test
    public void parseText_filtersByAllowedQids() {
        String text = LINE_A + "\n" + LINE_B + "\n";
        java.util.Set<String> allowed = new java.util.HashSet<>();
        allowed.add("q2");
        java.util.List<AttemptStore.Attempt> list = AttemptStore.parseText(text, allowed);
        // 已删题的历史不跟着包走
        assertEquals(1, list.size());
        assertEquals("q2", list.get(0).qid);
    }

    @Test
    public void parseText_emptyTextIsEmpty() {
        assertEquals(0, AttemptStore.parseText(null, null).size());
        assertEquals(0, AttemptStore.parseText("", null).size());
        assertEquals(0, AttemptStore.parseText("\n \n", null).size());
    }
}
