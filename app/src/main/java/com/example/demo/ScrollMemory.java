package com.example.demo;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

/**
 * 记住滚动容器的竖直位置。
 *
 * 只在配置变更（横竖屏切换、分屏等）重建后使用：把页面滚回用户原来在看的位置，
 * 而不是一刀切回到顶部。滚动位置属于「界面态」，不写进任何持久化数据。
 *
 * 存的是「处在可滚动范围的百分之几」（scrollY / 可滚总距离），不是像素偏移：
 * 横竖屏宽度不同、同一段文字换行次数也不同，像素值在两个方向之间无法通约，
 * 直接照搬会落到别的段落，且转一次偏一次。比例只描述「读到哪里」，
 * 换向后按新尺寸反算像素，位置基本对得上。范围不足一屏时比例无意义，记 0。
 */
public final class ScrollMemory {

    private ScrollMemory() {
    }

    /** 存下当前滚动位置的比例（0~1）；key 由各页面自己定义，避免互相覆盖 */
    public static void save(Bundle outState, String key, View scrollView) {
        if (outState == null || scrollView == null) return;
        outState.putFloat(key, ratioOf(scrollView));
    }

    /** 取出上次比例；没有记录、没滚动过或内容不足一屏都返回 0 */
    public static float read(Bundle state, String key) {
        return state == null ? 0f : state.getFloat(key, 0f);
    }

    /**
     * 按比例滚回上次位置。内容刚填好时还量不到最终高度，post 到下一帧、等布局完成再算再滚，
     * 否则 scrollTo 会被 ScrollView 按当时的高度夹回 0。
     */
    public static void scrollTo(View scrollView, float ratio) {
        if (scrollView == null || ratio <= 0f) return;
        final float r = Math.min(ratio, 1f);
        scrollView.post(() -> {
            int range = scrollRange(scrollView);
            if (range <= 0) return;
            scrollView.scrollTo(0, Math.round(r * range));
        });
    }

    /** 当前位置占可滚动全程的比例；内容不足一屏（无可滚动距离）返回 0 */
    private static float ratioOf(View scrollView) {
        int range = scrollRange(scrollView);
        if (range <= 0) return 0f;
        float ratio = scrollView.getScrollY() / (float) range;
        return Math.max(0f, Math.min(ratio, 1f));
    }

    /** 内容高度超出视口的部分，即 scrollTo 允许的最大值 */
    private static int scrollRange(View scrollView) {
        if (!(scrollView instanceof ViewGroup)) return 0;
        ViewGroup group = (ViewGroup) scrollView;
        if (group.getChildCount() == 0) return 0;
        int content = group.getChildAt(0).getHeight()
                + group.getPaddingTop() + group.getPaddingBottom();
        int viewport = group.getHeight() - group.getPaddingTop() - group.getPaddingBottom();
        return content - viewport;
    }
}
