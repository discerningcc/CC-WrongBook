package com.example.demo;

/**
 * 主页「今日进度」副标题里待复习那半句。
 *
 * <p>完成目标后还剩 0 道时不能再说「可继续多做」——已经没有可做的题了，
 * 读起来自相矛盾；0 道回落到最平的「待复习 0 道」。
 */
public final class HomeSubtitleUtil {

    private HomeSubtitleUtil() {
    }

    /** 待复习 N 道：有剩余时劝继续多做，清零时只陈述事实 */
    public static String dueLine(int due) {
        if (due <= 0) return "待复习 0 道";
        return "待复习还剩 " + due + " 道，可继续多做";
    }
}
