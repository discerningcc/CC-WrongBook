package com.example.demo;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import java.util.HashMap;
import java.util.Map;

/**
 * 记住滚动容器的竖直位置。
 *
 * 只在配置变更（横竖屏切换、分屏等）重建后使用：把页面滚回用户原来在看的位置，
 * 而不是一刀切回到顶部。滚动位置属于「界面态」，不写进任何持久化数据。
 *
 * 存的是「处在可滚动范围的百分之几」（scrollY / 可滚总距离），不是像素偏移：
 * 横竖屏宽度不同、同一段文字换行次数也不同，像素值在两个方向之间无法通约，
 * 直接照搬会落到别的段落，且转一次偏一次。比例只描述「读到哪里」，
 * 换向后按新尺寸反算像素，位置基本对得上。
 *
 * 某一方向内容不足一屏时没有「读到哪儿」可言，此时沿用上一次的比例而不是记 0：
 * 否则从可滚方向转过去再转回来，位置会丢回顶部（横屏图片缩小、换行变少常触发）。
 */
public final class ScrollMemory {

    /** 每个 key 最近一次有效比例；仅进程内有效，不落盘 */
    private static final Map<String, Float> lastRatios = new HashMap<>();

    private ScrollMemory() {
    }

    /** 存下当前滚动位置的比例（0~1）；key 由各页面自己定义，避免互相覆盖 */
    public static void save(Bundle outState, String key, View scrollView) {
        if (outState == null || scrollView == null) return;
        int range = scrollRange(scrollView);
        float ratio;
        if (range > 0) {
            ratio = clamp(scrollView.getScrollY() / (float) range);
            lastRatios.put(key, ratio);
        } else {
            // 当前方向内容不足一屏，没有「读到哪儿」可言：沿用上一次的比例，
            // 否则转回宽方向时会把位置丢回顶部（横屏图片缩小、文本换行变少正是这种情况）
            Float prev = lastRatios.get(key);
            ratio = prev == null ? 0f : prev;
        }
        outState.putFloat(key, ratio);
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

    /** 把比例收进 0~1，避免脏值把位置甩到首尾之外 */
    private static float clamp(float ratio) {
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
