package com.example.demo;

import android.app.Activity;
import android.content.res.Configuration;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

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

        // 手机状态栏本身就有 47dp 左右（挖孔屏），顶栏再撑满 56dp，顶部纯白区会高到 100dp 以上，
        // 看着上方空一大块。窄屏把顶栏内容区收到 44dp，标题仍在栏内垂直居中；平板保持 56dp 不动。
        final int barHeight;
        if (topBar == null) {
            barHeight = 0;
        } else if (activity.getResources().getConfiguration().screenWidthDp < 600) {
            barHeight = Math.round(44 * activity.getResources().getDisplayMetrics().density);
        } else {
            barHeight = topBar.getLayoutParams().height;
        }
        final int barLeft = topBar == null ? 0 : topBar.getPaddingLeft();
        final int barTop = topBar == null ? 0 : topBar.getPaddingTop();
        final int barRight = topBar == null ? 0 : topBar.getPaddingRight();
        final int barBottom = topBar == null ? 0 : topBar.getPaddingBottom();

        final boolean narrow =
                activity.getResources().getConfiguration().screenWidthDp < 600;

        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            // 窄屏顶栏页：状态栏那一条让给页面底色，白色顶栏从状态栏下方开始。
            // 手机上状态栏本身就有 47dp，再和白顶栏连成一片，顶部会是一整块 90dp 以上的白；
            // 拆成「灰的状态栏 + 白色工具栏一条」后，白块减半，观感接近平板的系统栏分层。
            final boolean barBelowStatus = topBar != null && narrow;
            int top = (topBar == null || barBelowStatus) ? bars.top : 0;
            view.setPadding(rootLeft + bars.left, rootTop + top,
                    rootRight + bars.right, rootBottom + bars.bottom);

            if (topBar != null) {
                int padTop = barBelowStatus ? barTop : barTop + bars.top;
                topBar.setPadding(barLeft + bars.left, padTop,
                        barRight + bars.right, barBottom);
                ViewGroup.LayoutParams lp = topBar.getLayoutParams();
                int want = barHeight + (barBelowStatus ? 0 : bars.top);
                if (lp.height != want) {
                    lp.height = want;
                    topBar.setLayoutParams(lp);
                }
            }
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    /**
     * 顶栏标题在窄屏（手机竖屏）改为左对齐。
     *
     * 顶栏标题原本居中于整栏，右侧还有不等宽的动作区；屏幕宽到 600dp 以上（平板）完全放得下，
     * 手机只有 390dp 左右时居中标题会和动作叠在一起。这里只在窄屏改版面，
     * 同时限制标题最大宽度给右侧动作让位，宽屏不做任何修改。
     */
    static void leftAlignOnNarrow(View title) {
        Configuration cfg = title.getContext().getResources().getConfiguration();
        if (cfg.screenWidthDp >= 600) {
            return;
        }
        if (!(title.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            return;
        }
        float density = title.getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) title.getLayoutParams();
        lp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        lp.setMarginStart(Math.round(56 * density));
        title.setLayoutParams(lp);

        if (title instanceof TextView) {
            // 56dp 左让位 + 约 180dp 右侧动作区，剩余部分给标题，超出省略
            int maxDp = Math.max(80, cfg.screenWidthDp - 236);
            ((TextView) title).setMaxWidth(Math.round(maxDp * density));
        }
    }
}
