package com.example.demo;

/**
 * 主页「今日进度」副标题里待复习那半句。
 *
 * <p>这行现在是「查看清单」的入口：点击跳到题目列表并预选「待复习」，所以有剩余时
 * 直接写「点此查看」，不再说「可继续多做」——多做一道的入口是「开始复习」。
 * 清零时只陈述事实、不加后缀，免得诱导用户点进一个空列表。
 */
public final class HomeSubtitleUtil {

    private HomeSubtitleUtil() {
    }

    /** 待复习 N 道：有剩余时提示可点开查看，清零时只陈述事实 */
    public static String dueLine(int due) {
        if (due <= 0) return "待复习 0 道";
        return "待复习 " + due + " 道 · 点此查看";
    }
}
