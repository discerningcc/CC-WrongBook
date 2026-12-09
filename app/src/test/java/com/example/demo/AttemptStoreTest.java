package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
    public void label_restudyIsLifecycleEventNotFirstReview() {
        // 重学写进流水，历史里必须显示成「重学」，不能落进未知值的兜底
        assertEquals("重学", AttemptStore.label(AttemptStore.RESULT_RESTUDY));
    }

    @Test
    public void isAnswer_onlyRestudyIsNotAnswer() {
        // 「上次用时」的索引只认作答，重学记录要跳过；旧记录缺 r 仍按作答处理
        assertFalse(AttemptStore.isAnswer(AttemptStore.RESULT_RESTUDY));
        assertTrue(AttemptStore.isAnswer(ReviewSession.RESULT_KNOW));
        assertTrue(AttemptStore.isAnswer(ReviewSession.RESULT_EXCLUDED));
        assertTrue(AttemptStore.isAnswer(null));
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
    public void indexAnswers_skipsRestudyRows() {
        // 流水时间倒序：重学最新，但「上次用时」要取上一条真正的作答
        java.util.Map<String, AttemptStore.Attempt> map = AttemptStore.indexAnswers(
                java.util.Arrays.asList(
                        attempt("q1", 3000, AttemptStore.RESULT_RESTUDY, 0),
                        attempt("q1", 2000, ReviewSession.RESULT_KNOW, 1000),
                        attempt("q2", 1500, ReviewSession.RESULT_VAGUE, 500)));
        assertEquals(2, map.size());
        assertEquals(1000, map.get("q1").ms);
        assertEquals(500, map.get("q2").ms);
    }

    private static AttemptStore.Attempt attempt(String qid, long t, String r, long ms) {
        AttemptStore.Attempt a = new AttemptStore.Attempt();
        a.qid = qid;
        a.t = t;
        a.r = r;
        a.ms = ms;
        return a;
    }

    @Test
    public void parseText_keepsRestudyRows() {
        // 重学条目随导出/导入往返，不能被当成未知结果丢掉
        String line = "{\"qid\":\"q1\",\"t\":3000,\"r\":\"RESTUDY\",\"ms\":0,\"redo\":false}";
        java.util.List<AttemptStore.Attempt> list = AttemptStore.parseText(LINE_A + "\n" + line + "\n", null);
        assertEquals(2, list.size());
        assertEquals(AttemptStore.RESULT_RESTUDY, list.get(1).r);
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
