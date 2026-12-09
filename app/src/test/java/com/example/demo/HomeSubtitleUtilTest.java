package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** 主页待复习副标题口径：0 道时不能再出现「可继续多做」 */
public class HomeSubtitleUtilTest {

    @Test
    public void dueLine_zeroOnlyStatesFact() {
        assertEquals("待复习 0 道", HomeSubtitleUtil.dueLine(0));
        assertEquals("待复习 0 道", HomeSubtitleUtil.dueLine(-1));
    }

    @Test
    public void dueLine_positiveOffersMore() {
        assertEquals("待复习还剩 5 道，可继续多做", HomeSubtitleUtil.dueLine(5));
        assertEquals("待复习还剩 1 道，可继续多做", HomeSubtitleUtil.dueLine(1));
    }
}
