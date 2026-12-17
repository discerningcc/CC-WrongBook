package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** 复习页顶部提示条的文案：一条最多两个数字，不留负数、不重复进度行 */
public class ReviewBannerTextTest {

    @Test
    public void firstRound_withRemaining_showsBothNumbers() {
        assertEquals("本轮 20 道 · 另有 63 道留到下一轮", ReviewBannerText.firstRound(20, 63));
    }

    @Test
    public void firstRound_withoutRemaining_staysSilent() {
        assertEquals("", ReviewBannerText.firstRound(20, 0));
        // 已完成超过目标时旧算法会算成负数，这里必须当成"没有剩余"而不是显示 -30
        assertEquals("", ReviewBannerText.firstRound(20, -30));
    }

    @Test
    public void extraRound_withRemaining() {
        assertEquals("加练 20 道 · 另有 63 道留到下一轮", ReviewBannerText.extraRound(20, 63, false));
    }

    @Test
    public void extraRound_quietAppendsTodayDone() {
        assertEquals("加练 20 道 · 今日目标已完成", ReviewBannerText.extraRound(20, 0, true));
        assertEquals("加练 20 道 · 另有 5 道留到下一轮 · 今日目标已完成",
                ReviewBannerText.extraRound(20, 5, true));
    }

    @Test
    public void resume_showsHowManyLeft() {
        assertEquals("接着上次做：还剩 17 道", ReviewBannerText.resume(17));
        assertEquals("接着上次做：还剩 0 道", ReviewBannerText.resume(-3));
    }
}
