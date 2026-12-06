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
    public void formatTime_matchesMinutePattern() {
        String s = AttemptStore.formatTime(0L);
        assertTrue(s.matches("\\d{2}-\\d{2} \\d{2}:\\d{2}"));
    }
}
