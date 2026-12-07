package com.example.demo;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * 系统栏避让。
 *
 * targetSdk 35 起系统强制 edge-to-edge，窗口内容会一直画到状态栏和导航栏下面，
 * Android 15+ 上必须由应用自己读取 insets 让出空间。
 *
 * 用法：页面 setContentView 之后调用一次 {@link #apply(Activity)}。
 * - 页面上有统一顶栏（id = R.id.top_bar）时：状态栏高度加到顶栏高度和顶部内边距上，
 *   顶栏背景延伸到状态栏，栏目内容仍居中在原来 56dp 的视觉高度里；
 * - 没有顶栏时：状态栏高度加到根视图顶部内边距，整页内容下移。
 * 导航栏/手势条高度统一加到根视图底部内边距，左右间距同时跟随横屏时的侧边导航栏。
 */
final class UiInsets {

    private UiInsets() {
    }

    static void apply(Activity activity) {
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null || content.getChildCount() == 0) {
            return;
        }
        final View root = content.getChildAt(0);
        final View topBar = root.findViewById(R.id.top_bar);

        // insets 会随旋转、状态栏显隐变化反复回调，基准值只在注册时取一次，避免逐次累加
        final int rootLeft = root.getPaddingLeft();
        final int rootTop = root.getPaddingTop();
        final int rootRight = root.getPaddingRight();
        final int rootBottom = root.getPaddingBottom();

        final int barHeight = topBar == null ? 0 : topBar.getLayoutParams().height;
        final int barLeft = topBar == null ? 0 : topBar.getPaddingLeft();
        final int barTop = topBar == null ? 0 : topBar.getPaddingTop();
        final int barRight = topBar == null ? 0 : topBar.getPaddingRight();
        final int barBottom = topBar == null ? 0 : topBar.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            int top = topBar == null ? bars.top : 0;
            view.setPadding(rootLeft + bars.left, rootTop + top,
                    rootRight + bars.right, rootBottom + bars.bottom);

            if (topBar != null) {
                topBar.setPadding(barLeft + bars.left, barTop + bars.top,
                        barRight + bars.right, barBottom);
                ViewGroup.LayoutParams lp = topBar.getLayoutParams();
                int want = barHeight + bars.top;
                if (lp.height != want) {
                    lp.height = want;
                    topBar.setLayoutParams(lp);
                }
            }
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }
}
