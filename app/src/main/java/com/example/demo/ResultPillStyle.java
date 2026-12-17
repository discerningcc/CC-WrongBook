package com.example.demo;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.widget.TextView;

/**
 * 结果小胶囊的统一样式：复习记录的行、题目详情的作答历史、复习页的「上次」三处共用一套
 * 尺寸与语义色，避免各写一份后走样。
 *
 * <p>记得 = 绿，模糊 = 橙，不会 = 红，跳过 / 斩题 / 重学 / 未答 = 中性灰（字色按是否有语义再分）。
 */
public final class ResultPillStyle {

    /** 胶囊左右内边距 */
    public static final int PAD_H_DP = 6;
    /** 胶囊上下内边距 */
    public static final int PAD_V_DP = 1;
    /** 圆角 */
    public static final int RADIUS_DP = 4;

    private ResultPillStyle() {
    }

    /** 底色：只有三种结果有彩色底，其它一律中性 */
    public static int bgRes(String result) {
        if (ReviewSession.RESULT_KNOW.equals(result)) return R.color.state_success_bg;
        if (ReviewSession.RESULT_VAGUE.equals(result)) return R.color.state_warn_bg;
        if (ReviewSession.RESULT_FORGET.equals(result)) return R.color.state_danger_bg;
        return R.color.pill_neutral_bg;
    }

    /** 文字色：跳过 / 斩题 用常规次要色，重学与未答再浅一档 */
    public static int fgRes(String result) {
        if (ReviewSession.RESULT_KNOW.equals(result)) return R.color.state_success_text;
        if (ReviewSession.RESULT_VAGUE.equals(result)) return R.color.state_warn_text;
        if (ReviewSession.RESULT_FORGET.equals(result)) return R.color.state_danger_text;
        if (ReviewSession.RESULT_SKIP.equals(result)
                || ReviewSession.RESULT_EXCLUDED.equals(result)) return R.color.text_secondary;
        return R.color.text_hint;
    }

    /** 建一颗现成的胶囊控件（复习记录、作答历史这类能放独立控件的行用） */
    public static TextView create(Context context, String label, String result) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                context.getResources().getDimension(R.dimen.text_size_caption));
        tv.setIncludeFontPadding(false);
        int h = dp(context, PAD_H_DP);
        int v = dp(context, PAD_V_DP);
        tv.setPadding(h, v, h, v);
        tv.setSingleLine(true);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(context.getColor(bgRes(result)));
        shape.setCornerRadius(dp(context, RADIUS_DP));
        tv.setBackground(shape);
        tv.setTextColor(context.getColor(fgRes(result)));
        return tv;
    }

    public static int dp(Context context, int v) {
        return (int) (v * context.getResources().getDisplayMetrics().density);
    }
}
