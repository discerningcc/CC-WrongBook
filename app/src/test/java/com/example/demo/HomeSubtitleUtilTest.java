package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** 主页待复习副标题口径：0 道只陈述事实，有剩余时才挂「点此查看」 */
public class HomeSubtitleUtilTest {

    @Test
    public void dueLine_zeroOnlyStatesFact() {
        assertEquals("待复习 0 道", HomeSubtitleUtil.dueLine(0));
        assertEquals("待复习 0 道", HomeSubtitleUtil.dueLine(-1));
    }

    @Test
    public void dueLine_positivePointsAtList() {
        assertEquals("待复习 5 道 · 点此查看", HomeSubtitleUtil.dueLine(5));
        assertEquals("待复习 1 道 · 点此查看", HomeSubtitleUtil.dueLine(1));
    }
}
