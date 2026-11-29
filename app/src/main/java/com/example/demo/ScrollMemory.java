package com.example.demo;

import android.os.Bundle;
import android.view.View;

/**
 * 记住滚动容器的竖直位置。
 *
 * 只在配置变更（横竖屏切换、分屏等）重建后使用：把页面滚回用户原来在看的位置，
 * 而不是一刀切回到顶部。滚动位置属于「界面态」，不写进任何持久化数据。
 */
public final class ScrollMemory {

    private ScrollMemory() {
    }

    /** 存下当前滚动位置；key 由各页面自己定义，避免互相覆盖 */
    public static void save(Bundle outState, String key, View scrollView) {
        if (outState == null || scrollView == null) return;
        outState.putInt(key, scrollView.getScrollY());
    }

    /** 取出上次位置；没有记录或没滚动过都返回 0 */
    public static int read(Bundle state, String key) {
        return state == null ? 0 : state.getInt(key, 0);
    }

    /**
     * 滚回上次位置。内容刚填好时还量不到最终高度，post 到下一帧、等布局完成再滚，
     * 否则 scrollTo 会被 ScrollView 按当时的高度夹回 0。
     */
    public static void scrollTo(View scrollView, int y) {
        if (scrollView == null || y <= 0) return;
        scrollView.post(() -> scrollView.scrollTo(0, y));
    }
}
